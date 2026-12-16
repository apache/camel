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
package org.apache.camel.component.odata;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.http.base.HttpOperationFailedException;
import org.apache.camel.http.base.cookie.ExchangeCookieHandler;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * A service that binds its CSRF token to a session cookie: the token is fetched with one OData endpoint and the write
 * is sent with it through another, so the session cookie must follow the exchange from one endpoint to the other.
 */
public class ODataCookieHandlerTest extends CamelTestSupport {

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @BindToRegistry("exchangeCookies")
    private final ExchangeCookieHandler exchangeCookies = new ExchangeCookieHandler();

    @Override
    protected RouteBuilder createRouteBuilder() {
        String products = "odata:http://localhost:" + wireMock.getPort() + "/odata/Products";
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:create")
                        .setHeader("x-csrf-token", constant("Fetch"))
                        .to(products + "?operation=READ_SET&top=1&cookieHandler=#exchangeCookies")
                        .setBody(constant("{\"Name\":\"Laptop\"}"))
                        .to(products + "?operation=CREATE&cookieHandler=#exchangeCookies");

                from("direct:failedFetchThenWrite")
                        .doTry()
                            .setHeader("x-csrf-token", constant("Fetch"))
                            .to(products + "?operation=READ_SET&top=1&cookieHandler=#exchangeCookies")
                        .doCatch(HttpOperationFailedException.class)
                            .setProperty("fetchStatus", simple("${exception.statusCode}"))
                        .end()
                        .setHeader("x-csrf-token", constant("token-1"))
                        .setBody(constant("{\"Name\":\"Laptop\"}"))
                        .to(products + "?operation=CREATE&cookieHandler=#exchangeCookies");
            }
        };
    }

    @Test
    void theWriteThroughAnotherEndpointSendsTheSessionOfTheFetch() {
        stubFetch(200);
        stubCreate();

        Exchange first = template.send("direct:create", e -> {
        });
        Exchange second = template.send("direct:create", e -> {
        });

        assertNull(first.getException());
        assertNull(second.getException());
        assertEquals(201, second.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        wireMock.verify(2, postRequestedFor(urlPathEqualTo("/odata/Products"))
                .withHeader("Cookie", equalTo("SESSION=abc"))
                .withHeader("x-csrf-token", equalTo("token-1")));
        // Each exchange starts without cookies: the second fetch does not send the first exchange's session.
        wireMock.verify(2, getRequestedFor(urlPathEqualTo("/odata/Products")).withHeader("Cookie", absent()));
    }

    @Test
    void theSessionOfAFailedResponseStaysWithTheExchange() {
        stubFetch(403);
        stubCreate();

        Exchange exchange = template.send("direct:failedFetchThenWrite", e -> {
        });

        assertEquals(403, exchange.getProperty("fetchStatus", Integer.class));
        assertNull(exchange.getException());
        assertEquals(201, exchange.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE));
        wireMock.verify(postRequestedFor(urlPathEqualTo("/odata/Products")).withHeader("Cookie", equalTo("SESSION=abc")));
    }

    private static void stubFetch(int status) {
        wireMock.stubFor(get(urlPathEqualTo("/odata/Products"))
                .willReturn(aResponse()
                        .withStatus(status)
                        .withHeader("Content-Type", "application/json")
                        .withHeader("Set-Cookie", "SESSION=abc; Path=/")
                        .withHeader("x-csrf-token", "token-1")
                        .withBody("{\"value\":[]}")));
    }

    private static void stubCreate() {
        wireMock.stubFor(post(urlPathEqualTo("/odata/Products"))
                .withHeader("Cookie", equalTo("SESSION=abc"))
                .withHeader("x-csrf-token", equalTo("token-1"))
                .willReturn(aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"ID\":1,\"Name\":\"Laptop\"}")));
    }
}
