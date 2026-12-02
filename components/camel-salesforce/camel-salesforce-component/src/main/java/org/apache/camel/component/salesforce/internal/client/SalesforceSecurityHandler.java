/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.component.salesforce.internal.client;

import java.io.InputStream;
import java.util.Collections;
import java.util.List;

import org.apache.camel.component.salesforce.SalesforceHttpClient;
import org.apache.camel.component.salesforce.api.SalesforceException;
import org.apache.camel.component.salesforce.api.dto.RestError;
import org.apache.camel.component.salesforce.internal.SalesforceSession;
import org.eclipse.jetty.client.BufferingResponseListener;
import org.eclipse.jetty.client.ContentResponse;
import org.eclipse.jetty.client.ProtocolHandler;
import org.eclipse.jetty.client.Request;
import org.eclipse.jetty.client.Response;
import org.eclipse.jetty.client.Result;
import org.eclipse.jetty.client.internal.HttpContentResponse;
import org.eclipse.jetty.client.internal.TunnelRequest;
import org.eclipse.jetty.client.transport.HttpConversation;
import org.eclipse.jetty.client.transport.HttpRequest;
import org.eclipse.jetty.client.transport.ResponseListeners;
import org.eclipse.jetty.http.HttpField;
import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.http.HttpStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

public class SalesforceSecurityHandler implements ProtocolHandler {

    static final String CLIENT_ATTRIBUTE = SalesforceSecurityHandler.class.getName().concat("camel-salesforce-client");
    static final String AUTHENTICATION_REQUEST_ATTRIBUTE = SalesforceSecurityHandler.class.getName().concat(".request");

    private static final String SESSION_REQUEST_ATTRIBUTE
            = SalesforceSecurityHandler.class.getName().concat(".session-request");

    private static final Logger LOG = LoggerFactory.getLogger(SalesforceSecurityHandler.class);

    private static final String AUTHENTICATION_RETRIES_ATTRIBUTE = SalesforceSecurityHandler.class.getName().concat(".retries");
    private static final String EXPIRED_PASSWORD_CODE = "INVALID_OPERATION_WITH_EXPIRED_PASSWORD";

    private final SalesforceHttpClient httpClient;
    private final SalesforceSession session;
    private final int maxAuthenticationRetries;
    private final int maxContentLength;
    private final ObjectMapper objectMapper = JsonMapper.builderWithJackson2Defaults().build();

    public SalesforceSecurityHandler(SalesforceHttpClient httpClient) {

        this.httpClient = httpClient;
        this.session = httpClient.getSession();

        this.maxAuthenticationRetries = httpClient.getMaxRetries();
        this.maxContentLength = httpClient.getMaxContentLength();
    }

    /**
     * Marks a login or logout request of the session, which must not trigger another login: the session waits for the
     * response while it holds the lock that login needs.
     */
    public static void markSessionRequest(Request request) {
        if (request instanceof HttpRequest httpRequest) {
            httpRequest.getConversation().setAttribute(SESSION_REQUEST_ATTRIBUTE, Boolean.TRUE);
        }
    }

    @Override
    public boolean accept(Request request, Response response) {
        // if using an HTTP proxy, this will be a TunnelRequest, which we're not interested in.
        if (request instanceof TunnelRequest) {
            return false;
        }

        HttpConversation conversation = ((HttpRequest) request).getConversation();
        Integer retries = (Integer) conversation.getAttribute(AUTHENTICATION_RETRIES_ATTRIBUTE);

        // is this an authentication response for a previously handled
        // conversation?
        if (conversation.getAttribute(AUTHENTICATION_REQUEST_ATTRIBUTE) != null
                && (retries == null || retries <= maxAuthenticationRetries)) {
            return true;
        }

        final int status = response.getStatus();
        // handle UNAUTHORIZED and BAD_REQUEST for Bulk API,
        // the actual InvalidSessionId Bulk API error is checked and handled in
        // the listener
        // also check retries haven't exceeded maxAuthenticationRetries
        return (status == HttpStatus.UNAUTHORIZED_401 || status == HttpStatus.BAD_REQUEST_400)
                && (retries == null || retries <= maxAuthenticationRetries);
    }

    @Override
    public Response.Listener getResponseListener() {
        return new SecurityListener(maxContentLength);
    }

    private class SecurityListener extends BufferingResponseListener {

        SecurityListener(int maxLength) {
            super(maxLength);
        }

        @Override
        public void onComplete(Result result) {
            HttpRequest request = (HttpRequest) result.getRequest();
            ContentResponse response
                    = new HttpContentResponse(result.getResponse(), getContent(), getMediaType(), getEncoding());

            // get number of retries
            HttpConversation conversation = request.getConversation();
            Integer retries = (Integer) conversation.getAttribute(AUTHENTICATION_RETRIES_ATTRIBUTE);
            if (retries == null) {
                retries = 0;
            }

            // get AbstractClientBase if request originated from one, for
            // updating token and setting auth header
            final AbstractClientBase client = (AbstractClientBase) conversation.getAttribute(CLIENT_ATTRIBUTE);

            // exception response
            if (result.isFailed()) {
                Throwable failure = result.getFailure();
                retryOnFailure(request, conversation, retries, client, failure);
                return;
            }

            // response to a re-login request
            HttpRequest origRequest
                    = (HttpRequest) conversation.getAttribute(AUTHENTICATION_REQUEST_ATTRIBUTE);
            if (origRequest != null) {

                // parse response
                try {
                    session.parseLoginResponse(response, response.getContentAsString());
                } catch (SalesforceException e) {
                    // retry login request on error if we have login attempts
                    // left
                    if (retries < maxAuthenticationRetries) {
                        retryOnFailure(request, conversation, retries, client, e);
                    } else {
                        forwardFailureComplete(origRequest, null, response, e);
                    }
                    return;
                }

                // retry original request on success
                conversation.removeAttribute(AUTHENTICATION_REQUEST_ATTRIBUTE);
                retryRequest(origRequest, client, retries, conversation, true);
                return;
            }

            // response to an original request
            final int status = response.getStatus();
            final String reason = response.getReason();

            // check if login retries left, the session handles the responses of its own requests
            if (conversation.getAttribute(SESSION_REQUEST_ATTRIBUTE) != null || retries >= maxAuthenticationRetries) {
                // forward current response
                forwardSuccessComplete(request, response);
                return;
            }

            // request failed authentication?
            if (status == HttpStatus.UNAUTHORIZED_401) {

                // Salesforce will allow successful login with an expired password, but any subsequent
                // API calls will fail with a 401 and message about expired password.
                // It's fatal. User must reset password.
                // Note: client may be null for CometD streaming requests
                if (client != null) {
                    List<RestError> errors = Collections.emptyList();
                    try {
                        errors = client.readErrorsFrom(getContentAsInputStream(), objectMapper);
                    } catch (JacksonException e) {
                        LOG.warn("Unable to deserialize errors from response body.");
                    }
                    if (errors.stream().anyMatch(error -> EXPIRED_PASSWORD_CODE.equals(error.getErrorCode()))) {
                        SalesforceException salesforceException = createSalesforceException(client, status);
                        forwardFailureComplete(request, null, response, salesforceException);
                        return;
                    }
                }

                // REST token expiry
                LOG.warn("Retrying on Salesforce authentication error [{}]: [{}]", status, reason);

                // coordinated re-login and retry via session.login() on worker pool
                retryLogin(request, response, retries, client);

            } else if (status < HttpStatus.OK_200 || status >= HttpStatus.MULTIPLE_CHOICES_300) {

                // HTTP failure status
                // get detailed cause, if request comes from an
                // AbstractClientBase
                final InputStream inputStream = getContent().length == 0 ? null : getContentAsInputStream();
                final SalesforceException cause = client != null ? client.createRestException(response, inputStream) : null;

                if (status == HttpStatus.BAD_REQUEST_400 && cause != null && isInvalidSessionError(cause)) {

                    // retry Bulk API call
                    LOG.warn("Retrying on Bulk API Salesforce authentication error [{}]: [{}]", status, reason);
                    retryLogin(request, response, retries, client);

                } else {

                    // forward Salesforce HTTP failure!
                    forwardSuccessComplete(request, response);
                }
            }
        }

        private SalesforceException createSalesforceException(AbstractClientBase client, int statusCode) {
            List<RestError> restErrors = Collections.emptyList();
            if (client != null) {
                try {
                    restErrors = client.readErrorsFrom(getContentAsInputStream(), objectMapper);
                } catch (JacksonException e) {
                    LOG.warn("Unable to deserialize errors from response body.");
                }
            }
            return new SalesforceException(restErrors, statusCode);
        }

        protected void retryOnFailure(
                HttpRequest request, HttpConversation conversation, Integer retries, AbstractClientBase client,
                Throwable failure) {
            LOG.warn("Retrying on Salesforce authentication failure {}", failure.getMessage(), failure);

            // retry request
            retryRequest(request, client, retries, conversation, true);
        }

        private boolean isInvalidSessionError(SalesforceException e) {
            return e.getErrors() != null && e.getErrors().size() == 1
                    && "InvalidSessionId".equals(e.getErrors().get(0).getErrorCode());
        }

        private void retryLogin(HttpRequest request, Response response, Integer retries, AbstractClientBase client) {
            final HttpConversation conversation = request.getConversation();

            // use session.login() on worker pool for single-flight coordination:
            // concurrent 401s share one login instead of each firing its own
            httpClient.getWorkerPool().execute(() -> {
                try {
                    session.login(session.getAccessToken());
                } catch (Exception e) {
                    // also unchecked exceptions, otherwise the request never completes
                    LOG.error("Login failed during authentication retry", e);
                    forwardFailureComplete(request, null, response, e);
                    return;
                }
                try {
                    retryRequest(request, client, retries, conversation, true);
                } catch (Exception e) {
                    LOG.error("Retrying the request after login failed", e);
                    forwardFailureComplete(request, null, response, e);
                }
            });
        }

        private void retryRequest(
                HttpRequest request, AbstractClientBase client, Integer retries, HttpConversation conversation,
                boolean copy) {
            // copy the request to resend
            // TODO handle a change in Salesforce instanceUrl, right now we
            // retry with the same destination
            final Request newRequest;
            if (copy) {
                newRequest = httpClient.copyRequest(request, request.getURI());
                final Request.Content body = newRequest.getBody();
                if (body != null && !body.rewind()) {
                    LOG.warn("Request body cannot be replayed for authentication retry (content type: {})",
                            body.getContentType());
                }
                newRequest.method(request.getMethod());
                newRequest.headers(headers -> {
                    // copy cookies and host for subscriptions to avoid
                    // '403::Unknown Client' errors
                    for (HttpField field : request.getHeaders()) {
                        HttpHeader header = field.getHeader();
                        if (HttpHeader.COOKIE.equals(header) || HttpHeader.HOST.equals(header)) {
                            headers.add(header, field.getValue());
                        }
                    }
                });
            } else {
                newRequest = request;
            }

            conversation.setAttribute(AUTHENTICATION_RETRIES_ATTRIBUTE, ++retries);

            Object originalRequest = conversation.getAttribute(AUTHENTICATION_REQUEST_ATTRIBUTE);
            LOG.debug("Retry attempt {} on authentication error for {}", retries,
                    originalRequest != null ? originalRequest : newRequest);

            // update currentToken for original request
            if (originalRequest == null) {

                String currentToken = session.getAccessToken();
                if (client != null) {
                    // update client cache for this and future requests
                    client.setAccessToken(currentToken);
                    client.setInstanceUrl(session.getInstanceUrl());
                    client.setAccessToken(newRequest);
                } else {
                    // plain request not made by an AbstractClientBase
                    newRequest.headers(h -> h.add(HttpHeader.AUTHORIZATION, "OAuth " + currentToken));
                }
            }

            // send new async request with a new delegate
            conversation.updateResponseListeners(null);
            newRequest.onRequestBegin(getRequestAbortListener(request));
            newRequest.send(null);
        }

        private Request.BeginListener getRequestAbortListener(final HttpRequest request) {
            return new Request.BeginListener() {
                @Override
                public void onBegin(Request redirect) {
                    Throwable cause = request.getAbortCause();
                    if (cause != null) {
                        redirect.abort(cause);
                    }
                }
            };
        }

        private void forwardSuccessComplete(HttpRequest request, Response response) {
            HttpConversation conversation = request.getConversation();
            conversation.updateResponseListeners(null);
            ResponseListeners responseListeners = conversation.getResponseListeners();
            responseListeners.emitSuccessComplete(new Result(request, response));
        }

        private void forwardFailureComplete(
                HttpRequest request, Throwable requestFailure, Response response, Throwable responseFailure) {
            HttpConversation conversation = request.getConversation();
            conversation.updateResponseListeners(null);
            ResponseListeners responseListeners = conversation.getResponseListeners();
            if (responseFailure == null) {
                responseListeners.emitSuccess(response);
            } else {
                responseListeners.emitFailure(response, responseFailure);
            }
            responseListeners.notifyComplete(new Result(request, requestFailure, response, responseFailure));
        }
    }

    @Override
    public String getName() {
        return "CamelSalesforceSecurityHandler";
    }
}
