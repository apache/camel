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
package org.apache.camel.component.workday.producer;

import org.apache.camel.Exchange;
import org.apache.camel.NoTypeConversionAvailableException;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.workday.WorkdayConfiguration;
import org.apache.camel.component.workday.WorkdayEndpoint;
import org.apache.camel.component.workday.auth.AuthClientForIntegration;
import org.apache.camel.component.workday.auth.AuthenticationClient;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.support.OAuthHelper;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.http.HttpStatus;
import org.apache.hc.core5.http.message.StatusLine;

/**
 * The Workday Default producer.
 */
public abstract class WorkdayDefaultProducer extends DefaultProducer {

    /**
     * The URL that the producer called: the report URL with its query parameters, or the URL of the REST API resource.
     */
    @Metadata(description = "The URL that the producer called: the report URL with its query parameters, or the URL"
                            + " of the REST API resource.",
              javaType = "String")
    public static final String WORKDAY_URL_HEADER = "CamelWorkdayURL";

    private final WorkdayEndpoint endpoint;

    private final AuthenticationClient authenticationClient;

    private CloseableHttpClient httpClient;

    protected WorkdayDefaultProducer(WorkdayEndpoint endpoint) {
        super(endpoint);
        this.endpoint = endpoint;
        this.authenticationClient = new AuthClientForIntegration(this.endpoint.getWorkdayConfiguration());
    }

    @Override
    public WorkdayEndpoint getEndpoint() {
        return (WorkdayEndpoint) super.getEndpoint();
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        // one client for all exchanges
        HttpClientBuilder builder = HttpClientBuilder.create();
        PoolingHttpClientConnectionManager pool = endpoint.getWorkdayConfiguration().getHttpConnectionManager();
        if (pool != null) {
            // the connection pool belongs to the endpoint (or the user), so the client must not close it
            builder.setConnectionManager(pool).setConnectionManagerShared(true);
        }
        if (ObjectHelper.isNotEmpty(endpoint.getWorkdayConfiguration().getOauthProfile())) {
            // the profile can act on behalf of the caller of each exchange, so no session is shared between them
            builder.disableCookieManagement();
        }
        httpClient = builder.build();
    }

    @Override
    protected void doStop() throws Exception {
        IOHelper.close(httpClient);
        httpClient = null;
        super.doStop();
    }

    public void process(Exchange exchange) throws Exception {
        String workdayUri = prepareUri(endpoint.getWorkdayConfiguration());

        String oauthProfile = endpoint.getWorkdayConfiguration().getOauthProfile();
        if (ObjectHelper.isEmpty(oauthProfile)) {
            HttpGet httpGet = new HttpGet(workdayUri);
            this.authenticationClient.configure(httpClient, httpGet);
            execute(exchange, workdayUri, httpGet, false);
            return;
        }

        String token = resolveToken(exchange, oauthProfile);
        if (!execute(exchange, workdayUri, bearerRequest(workdayUri, token), true)) {
            // the cached token was refused before it expires, for example as it was revoked: try once with a new one
            OAuthHelper.invalidateOAuthToken(exchange.getContext(), token);
            token = resolveToken(exchange, oauthProfile);
            execute(exchange, workdayUri, bearerRequest(workdayUri, token), false);
        }
    }

    private static String resolveToken(Exchange exchange, String oauthProfile) throws Exception {
        String token = OAuthHelper.resolveOAuthToken(exchange, oauthProfile);
        if (ObjectHelper.isEmpty(token)) {
            throw new IllegalStateException("The OAuth profile " + oauthProfile + " gave no access token");
        }
        return token;
    }

    private static HttpGet bearerRequest(String workdayUri, String token) {
        HttpGet httpGet = new HttpGet(workdayUri);
        httpGet.setHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        return httpGet;
    }

    /**
     * Sends the request and sets the response on the message.
     *
     * @return false when acceptUnauthorized is true and the answer is HTTP 401: the message is then not changed
     */
    private boolean execute(Exchange exchange, String workdayUri, HttpGet httpGet, boolean acceptUnauthorized)
            throws Exception {
        try {
            return httpClient.execute(
                    httpGet,
                    httpResponse -> {
                        if (acceptUnauthorized && httpResponse.getCode() == HttpStatus.SC_UNAUTHORIZED) {
                            return false;
                        }
                        if (httpResponse.getCode() != HttpStatus.SC_OK) {
                            throw new IllegalStateException(
                                    "Got the invalid http status value '" + new StatusLine(httpResponse)
                                                            + "' as the result of the RAAS '"
                                                            + workdayUri + "'");
                        }

                        try {
                            String report = getEndpoint().getCamelContext().getTypeConverter().mandatoryConvertTo(String.class,
                                    httpResponse.getEntity().getContent());

                            if (report.isEmpty()) {
                                throw new IllegalStateException(
                                        "Got the unexpected value '" + report + "' as the result of the report '" + workdayUri
                                                                + "'");
                            }

                            exchange.getIn().setBody(report);
                            exchange.getIn().setHeader(WORKDAY_URL_HEADER, workdayUri);
                            return true;
                        } catch (NoTypeConversionAvailableException e) {
                            throw new RuntimeCamelException(e);
                        }
                    });
        } catch (RuntimeCamelException e) {
            if (e.getCause() instanceof Exception ex) {
                throw ex;
            }
            throw e;
        }
    }

    public abstract String prepareUri(WorkdayConfiguration configuration) throws Exception;

}
