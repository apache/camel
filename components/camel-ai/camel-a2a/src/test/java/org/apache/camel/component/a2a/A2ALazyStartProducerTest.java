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
package org.apache.camel.component.a2a;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * lazyStartProducer with a remote agent that is down when the route starts. The agent answers the download of its card
 * with HTTP 503 while it is down, so that its port stays its own.
 */
class A2ALazyStartProducerTest {

    private static final String SECURITY_SCHEME = """
            ,"securitySchemes":{"key":{"apiKeySecurityScheme":{"location":"header","name":"X-Agent-Key"}}}""";

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final DefaultCamelContext context = new DefaultCamelContext();
    private volatile boolean down;
    private volatile boolean secured;
    private volatile String apiKey;
    private HttpServer agent;
    private String url;

    @BeforeEach
    void startAgent() throws Exception {
        agent = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        agent.createContext("/", this::handle);
        agent.start();
        url = "http://localhost:" + agent.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        context.stop();
        agent.stop(0);
    }

    @Test
    void routeStartsWhenTheAgentIsDownAndTheNextMessageTriesAgain() throws Exception {
        down = true;
        start("a2a:" + url + "?lazyStartProducer=true");
        assertThat(requests).isEmpty();

        Exchange failed = ask();
        assertThat(failed.getException()).hasMessageContaining("Failed to fetch agent card").hasMessageContaining("503");
        assertThat(requests).containsExactly("card");

        down = false;
        assertThat(reply()).isEqualTo("hi");
        assertThat(reply()).isEqualTo("hi");
        // the card is downloaded once
        assertThat(requests).containsExactly("card", "card", "send", "send");
    }

    @Test
    void connectionRefusedIsHandledWhenRouting() throws Exception {
        agent.stop(0);
        start("a2a:" + url + "?lazyStartProducer=true");

        assertThat(ObjectHelper.getException(ConnectException.class, ask().getException())).isNotNull();
    }

    @Test
    void routeDoesNotStartWithoutLazyStartProducer() {
        down = true;

        Throwable failure = catchThrowable(() -> start("a2a:" + url));

        assertThat(ObjectHelper.getException(IllegalStateException.class, failure))
                .hasMessageContaining("Failed to fetch agent card");
    }

    @Test
    void cardIsDownloadedAtStartWithoutLazyStartProducer() throws Exception {
        start("a2a:" + url);

        assertThat(requests).containsExactly("card");
        assertThat(cardName()).isEqualTo("remote");
    }

    @Test
    void cardFunctionIsEmptyUntilTheFirstMessage() throws Exception {
        start("a2a:" + url + "?lazyStartProducer=true");
        assertThat(cardName()).isEmpty();

        ask();

        assertThat(cardName()).isEqualTo("remote");
    }

    @Test
    void securitySchemeOfTheCardIsUsedForTheFirstMessage() throws Exception {
        secured = true;
        start("a2a:" + url + "?lazyStartProducer=true&apiKey=secret");

        assertThat(reply()).isEqualTo("hi");
        assertThat(apiKey).isEqualTo("secret");
    }

    @Test
    void nothingIsSentWhenTheCardNeedsCredentialsThatAreNotConfigured() throws Exception {
        secured = true;
        start("a2a:" + url + "?lazyStartProducer=true");

        assertThat(ask().getException()).hasMessageContaining("No producer credentials configured");
        assertThat(requests).containsExactly("card");
    }

    @Test
    void cardIsDownloadedAgainAfterARestart() throws Exception {
        start("a2a:" + url + "?lazyStartProducer=true");
        ask();

        context.stop();
        context.start();
        assertThat(cardName()).isEmpty();

        assertThat(reply()).isEqualTo("hi");
        assertThat(requests).containsExactly("card", "send", "card", "send");
    }

    @Test
    void localCardIsLoadedAtStart() throws Exception {
        start("a2a:local?lazyStartProducer=true&host=" + url);

        assertThat(cardName()).isEqualTo("local");
        assertThat(requests).isEmpty();
    }

    @Test
    void consumerDownloadsTheCardWhenItStarts() throws Exception {
        context.getRegistry().bind("rest", new NoopRestConsumerFactory());
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("a2a:" + url + "?lazyStartProducer=true&validateAuth=false").to("mock:agent");
            }
        });

        down = true;
        assertThat(catchThrowable(context::start)).hasStackTraceContaining("Failed to fetch agent card");
        assertThat(requests).contains("card");
    }

    private void start(String uri) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:ask").to(uri);
            }
        });
        context.start();
    }

    private Exchange ask() {
        return context.createFluentProducerTemplate().to("direct:ask").withBody("hello").send();
    }

    private String reply() {
        Exchange exchange = ask();
        assertThat(exchange.getException()).isNull();
        return exchange.getMessage().getBody(String.class);
    }

    private String cardName() {
        Exchange exchange = context.getEndpoint("direct:ask").createExchange();
        return context.resolveLanguage("simple").createExpression("${a2a:card.name}").evaluate(exchange, String.class);
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            if (path.endsWith(A2AConstants.WELL_KNOWN_PATH)) {
                requests.add("card");
                if (down) {
                    exchange.sendResponseHeaders(503, -1);
                } else {
                    respond(exchange, """
                            {"name":"remote","supportedInterfaces":[{"url":"%s","protocolBinding":"HTTP+JSON"}]%s}
                            """.formatted(url, secured ? SECURITY_SCHEME : ""));
                }
            } else {
                requests.add("send");
                apiKey = exchange.getRequestHeaders().getFirst("X-Agent-Key");
                respond(exchange, """
                        {"message":{"messageId":"reply","role":"agent","parts":[{"text":"hi"}]}}
                        """);
            }
        }
    }

    private static void respond(HttpExchange exchange, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
    }
}
