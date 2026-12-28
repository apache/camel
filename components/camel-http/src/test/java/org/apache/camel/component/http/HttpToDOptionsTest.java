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
package org.apache.camel.component.http;

import java.net.SocketTimeoutException;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.http.common.DefaultHttpBinding;
import org.apache.hc.core5.http.HttpStatus;
import org.apache.hc.core5.http.impl.bootstrap.HttpServer;
import org.apache.hc.core5.http.impl.bootstrap.ServerBootstrap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The options that {@link HttpComponent} reads itself must work in the same way with to and with the optimized toD:
 * they configure the endpoint, and are not sent to the server as query parameters.
 */
public class HttpToDOptionsTest extends BaseHttpTest {

    private final BlockingQueue<String> requestUris = new LinkedBlockingQueue<>();

    private final CountDownLatch done = new CountDownLatch(1);

    private HttpServer localServer;
    private String baseUrl;

    @Override
    public void setupResources() throws Exception {
        localServer = ServerBootstrap.bootstrap()
                .setCanonicalHostName("localhost").setHttpProcessor(getBasicHttpProcessor())
                .setConnectionReuseStrategy(getConnectionReuseStrategy()).setResponseFactory(getHttpResponseFactory())
                .register("/options", (request, response, context) -> {
                    requestUris.add(request.getRequestUri());
                    response.setCode(HttpStatus.SC_OK);
                })
                .register("/slow", (request, response, context) -> {
                    try {
                        // answers only when the test is done, or later than the timeout of the client
                        done.await(20, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    response.setCode(HttpStatus.SC_OK);
                })
                .create();
        localServer.start();

        baseUrl = "http://localhost:" + localServer.getLocalPort();
    }

    @Override
    public void cleanupResources() {
        done.countDown();
        if (localServer != null) {
            localServer.stop();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "connectionRequestTimeout=5000", "connectTimeout=5000", "soTimeout=5000", "responseTimeout=5000",
            "maxTotalConnections=5", "connectionsPerRoute=5", "hostnameVerificationPolicy=BOTH",
            "httpMethodRestrict=GET", "muteException=true", "httpBinding=#myBinding" })
    public void optionIsNotSentToTheServer(String option) throws Exception {
        assertThat(send("to", option)).isEqualTo("/options?id=1");
        assertThat(send("toD", option)).isEqualTo("/options?id=1");
    }

    @Test
    public void unknownOptionIsSentToTheServer() throws Exception {
        assertThat(send("to", "page=2")).isEqualTo("/options?id=1&page=2");
        assertThat(send("toD", "page=2")).isEqualTo("/options?id=1&page=2");
    }

    @Test
    public void timeoutsConfigureTheEndpoint() throws Exception {
        send("toD", "connectionRequestTimeout=5001&connectTimeout=5002&soTimeout=5003&responseTimeout=5004");

        HttpEndpoint endpoint = null;
        for (Endpoint e : context.getEndpoints()) {
            if (e instanceof HttpEndpoint he) {
                endpoint = he;
            }
        }
        assertThat(endpoint).isNotNull();
        assertThat(endpoint.getConnectionRequestTimeout()).isEqualTo(5001);
        assertThat(endpoint.getConnectTimeout()).isEqualTo(5002);
        assertThat(endpoint.getSoTimeout()).isEqualTo(5003);
        assertThat(endpoint.getResponseTimeout()).isEqualTo(5004);
    }

    @ParameterizedTest
    @ValueSource(strings = { "responseTimeout=500", "soTimeout=500" })
    public void readTimeoutIsApplied(String option) {
        Exchange exchange = template.request("direct:slow", e -> e.getMessage().setHeader("option", option));

        assertThat(exchange.getException()).isInstanceOf(SocketTimeoutException.class);
    }

    private String send(String kind, String option) throws Exception {
        Exchange exchange = template.request("direct:" + kind, e -> e.getMessage().setHeader("option", option));
        assertThat(exchange.getException()).isNull();
        return requestUris.poll(10, TimeUnit.SECONDS);
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                context.getRegistry().bind("myBinding", new DefaultHttpBinding());

                // the scheme and host must be static, or toD is not optimized
                String uri = baseUrl + "/options?id=1&${header.option}";
                from("direct:to").toD().allowOptimisedComponents(false).uri(uri);
                from("direct:toD").toD(uri);
                from("direct:slow").toD(baseUrl + "/slow?${header.option}");
            }
        };
    }
}
