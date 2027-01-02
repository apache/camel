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
package org.apache.camel.component.salesforce;

import java.io.IOException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import mockwebserver3.Dispatcher;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import okhttp3.HttpUrl;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.salesforce.api.SalesforceException;
import org.apache.camel.component.salesforce.dto.generated.Merchandise__c;
import org.eclipse.jetty.http.HttpField;
import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.util.ssl.SslContextFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the HTTP client that the REST and raw operations use, and the headers of the raw operation, against a mock
 * Salesforce server.
 */
public class ProducerHttpClientTest extends AbstractSalesforceTestBase {

    private static final String OAUTH2_TOKEN_PATH = "/services/oauth2/token";
    private static final String CUSTOM_USER_AGENT = "custom-client";

    private static final LinkedBlockingQueue<RecordedRequest> REQUESTS = new LinkedBlockingQueue<>();

    private static MockWebServer server;
    private static HttpUrl loginUrl;

    @BeforeAll
    public static void startServer() throws IOException {
        server = new MockWebServer();
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest recordedRequest) {
                final String path = recordedRequest.getUrl().encodedPath();
                if (path.equals(OAUTH2_TOKEN_PATH)) {
                    return new MockResponse.Builder()
                            .code(200)
                            .body("{ \"access_token\": \"mock_token\", \"id\": \"https://login.salesforce.com/id/00D4100000xxxxxxxx/0054100000xxxxxxxx\", \"instance_url\": \""
                                  + loginUrl + "\"}")
                            .build();
                }
                if (path.startsWith("/services/data/")) {
                    REQUESTS.add(recordedRequest);
                }
                return new MockResponse.Builder()
                        .code(200)
                        .addHeader("Content-Type", "application/json")
                        .body("{}")
                        .build();
            }
        });
        server.start();
        loginUrl = server.url("");
    }

    @AfterAll
    public static void shutDownServer() {
        if (server != null) {
            server.close();
        }
    }

    @BeforeEach
    public void clearRequests() {
        REQUESTS.clear();
    }

    @Override
    protected void createComponent() {
        component = new SalesforceComponent();
        component.setClientId("ignored");
        component.setClientSecret("ignored");
        component.setRefreshToken("ignored");
        component.setLoginUrl(loginUrl.toString());
        component.setPackages(Merchandise__c.class.getPackage().getName());

        context().addComponent("salesforce", component);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "salesforce:limits?rawPayload=true",
            "salesforce:raw?format=JSON&rawMethod=GET&rawPath=/services/data/v64.0/limits" })
    public void httpClientOfEndpointShouldBeUsed(String uri) throws Exception {
        final SalesforceHttpClient custom = new SalesforceHttpClient(
                context(), context().getExecutorServiceManager().newFixedThreadPool(this, "CustomClient", 2),
                new SslContextFactory.Client());
        custom.setUserAgentField(new HttpField(HttpHeader.USER_AGENT, CUSTOM_USER_AGENT));
        custom.setSession(component.getSession());
        context().getRegistry().bind("customClient", custom);

        assertThat(userAgentOf(uri + "&httpClient=#customClient")).isEqualTo(CUSTOM_USER_AGENT);
        assertThat(userAgentOf(uri)).isNotEqualTo(CUSTOM_USER_AGENT);
    }

    private String userAgentOf(String uri) throws Exception {
        final Exchange exchange = template().request(uri, e -> {
        });
        assertThat(exchange.getException()).isNull();
        final RecordedRequest request = REQUESTS.poll(10, TimeUnit.SECONDS);
        assertThat(request).isNotNull();
        return request.getHeaders().get("User-Agent");
    }

    @Test
    public void requestShouldWorkAfterRestartOfComponent() throws Exception {
        assertThat(requestLimits()).isEqualTo("{}");

        context().getRouteController().stopAllRoutes();
        component.stop();
        component.start();
        context().getRouteController().startAllRoutes();

        assertThat(requestLimits()).isEqualTo("{}");
    }

    private String requestLimits() throws Exception {
        return template().asyncRequestBody("direct:limits", null, String.class).get(20, TimeUnit.SECONDS);
    }

    @Test
    public void rawShouldSendHttpHeaders() throws Exception {
        final Exchange exchange = template().request("direct:raw", e -> {
            e.getIn().setHeader("X-First", "1");
            e.getIn().setHeader("X-Second", "2");
        });

        assertThat(exchange.getException()).isNull();
        final RecordedRequest request = REQUESTS.poll(10, TimeUnit.SECONDS);
        assertThat(request).isNotNull();
        assertThat(request.getHeaders().get("X-First")).isEqualTo("1");
        assertThat(request.getHeaders().get("X-Second")).isEqualTo("2");
    }

    @Test
    public void rawShouldFailWithMissingHttpHeader() {
        final Exchange exchange = template().request("direct:raw", e -> e.getIn().setHeader("X-First", "1"));

        assertThat(exchange.getException()).isInstanceOf(SalesforceException.class)
                .hasMessageContaining("Missing header with key: X-Second");
        assertThat(REQUESTS).isEmpty();
    }

    @Override
    protected RouteBuilder doCreateRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:limits").to("salesforce:limits?rawPayload=true");
                from("direct:raw").to("salesforce:raw?format=JSON&rawMethod=GET&rawPath=/services/data/v64.0/limits"
                                      + "&rawHttpHeaders=X-First,X-Second");
            }
        };
    }
}
