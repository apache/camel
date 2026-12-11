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
package org.apache.camel.component.jira.oauth;

import java.net.URI;
import java.util.regex.Pattern;

import com.atlassian.httpclient.apache.httpcomponents.DefaultRequest;
import com.atlassian.httpclient.api.HttpClient;
import com.atlassian.httpclient.api.Request;
import com.atlassian.httpclient.api.ResponsePromise;
import com.atlassian.httpclient.api.ResponseTransformation;
import com.atlassian.jira.rest.client.api.AuthenticationHandler;
import com.atlassian.jira.rest.client.internal.async.DisposableHttpClient;
import org.apache.camel.util.ObjectHelper;

/**
 * Similar to AtlassianHttpClientDecorator, except this class exposes the URI and HTTP Method to the request builder,
 * and applies the authentication handler only to the requests for the Jira server: the requests with the same scheme,
 * host and port as the server URI.
 */
public abstract class OAuthHttpClientDecorator implements DisposableHttpClient {

    private final HttpClient httpClient;
    private final AuthenticationHandler authenticationHandler;
    private final URI serverUri;

    /**
     * @param httpClient            the HTTP client that sends the requests
     * @param authenticationHandler the handler that adds the authentication to a request, or null for none
     * @param serverUri             the URI of the Jira server, the only server whose requests get the authentication
     */
    protected OAuthHttpClientDecorator(HttpClient httpClient, AuthenticationHandler authenticationHandler,
                                       URI serverUri) {
        this.httpClient = httpClient;
        this.authenticationHandler = authenticationHandler;
        this.serverUri = ObjectHelper.notNull(serverUri, "serverUri");
    }

    @Override
    public void flushCacheByUriPattern(Pattern urlPattern) {
        httpClient.flushCacheByUriPattern(urlPattern);
    }

    @Override
    public Request.Builder newRequest() {
        return new OAuthAuthenticatedRequestBuilder();
    }

    @Override
    public Request.Builder newRequest(URI uri) {
        final Request.Builder builder = new OAuthAuthenticatedRequestBuilder();
        builder.setUri(uri);
        return builder;
    }

    @Override
    public Request.Builder newRequest(URI uri, String contentType, String entity) {
        final Request.Builder builder = new OAuthAuthenticatedRequestBuilder();
        builder.setUri(uri);
        builder.setContentType(contentType);
        builder.setEntity(entity);
        return builder;
    }

    @Override
    public Request.Builder newRequest(String uri) {
        final Request.Builder builder = new OAuthAuthenticatedRequestBuilder();
        builder.setUri(URI.create(uri));
        return builder;
    }

    @Override
    public Request.Builder newRequest(String uri, String contentType, String entity) {
        final Request.Builder builder = new OAuthAuthenticatedRequestBuilder();
        builder.setUri(URI.create(uri));
        builder.setContentType(contentType);
        builder.setEntity(entity);
        return builder;
    }

    @Override
    public <A> ResponseTransformation.Builder<A> transformation() {
        return httpClient.transformation();
    }

    @Override
    public ResponsePromise execute(Request request) {
        return httpClient.execute(request);
    }

    /**
     * Whether the request goes to the Jira server: the same scheme, host and port as the server URI, where a URI
     * without a port has the default port of its scheme.
     */
    private boolean isForJiraServer(URI requestUri) {
        return requestUri != null
                && requestUri.getScheme() != null && requestUri.getScheme().equalsIgnoreCase(serverUri.getScheme())
                && requestUri.getHost() != null && requestUri.getHost().equalsIgnoreCase(serverUri.getHost())
                && port(requestUri) == port(serverUri);
    }

    private static int port(URI uri) {
        if (uri.getPort() != -1) {
            return uri.getPort();
        }
        if ("https".equalsIgnoreCase(uri.getScheme())) {
            return 443;
        }
        if ("http".equalsIgnoreCase(uri.getScheme())) {
            return 80;
        }
        return -1;
    }

    public class OAuthAuthenticatedRequestBuilder extends DefaultRequest.DefaultRequestBuilder {

        Request.Method method;
        private URI uri;

        OAuthAuthenticatedRequestBuilder() {
            super(httpClient);
        }

        @Override
        public DefaultRequest.DefaultRequestBuilder setUri(URI uri) {
            this.uri = uri;
            return super.setUri(uri);
        }

        @Override
        public ResponsePromise execute(Request.Method method) {
            if (authenticationHandler != null && isForJiraServer(uri)) {
                this.setMethod(method);
                this.method = method;
                authenticationHandler.configure(this);
            }
            return super.execute(method);
        }

        public URI getUri() {
            return uri;
        }

    }
}
