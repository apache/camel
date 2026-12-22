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
package org.apache.camel.component.ibm.watson.language;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import com.ibm.cloud.sdk.core.security.NoAuthAuthenticator;
import com.ibm.watson.natural_language_understanding.v1.NaturalLanguageUnderstanding;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the producer against a local HTTP server that answers like the Natural Language Understanding service.
 */
public class WatsonLanguageProducerTest extends CamelTestSupport {

    private final Queue<String> responses = new ConcurrentLinkedQueue<>();
    private HttpServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", this::answer);
        server.start();
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    private void answer(HttpExchange http) throws IOException {
        http.getRequestBody().readAllBytes();
        String json = responses.poll();
        byte[] bytes = (json != null ? json : "{}").getBytes(StandardCharsets.UTF_8);
        http.getResponseHeaders().add("Content-Type", "application/json");
        http.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = http.getResponseBody()) {
            out.write(bytes);
        }
    }

    private WatsonLanguageEndpoint createEndpoint(String uri) {
        WatsonLanguageComponent component = context.getComponent("ibm-watson-language", WatsonLanguageComponent.class);
        WatsonLanguageConfiguration config = new WatsonLanguageConfiguration();
        config.setApiKey("dummy");
        config.setServiceUrl("http://localhost:" + server.getAddress().getPort());
        config.setOperation(WatsonLanguageOperations.analyzeText);
        return new WatsonLanguageEndpoint(uri, component, config) {
            @Override
            NaturalLanguageUnderstanding createNluClient() {
                NaturalLanguageUnderstanding nlu = new NaturalLanguageUnderstanding("2022-04-07", new NoAuthAuthenticator());
                nlu.setServiceUrl(getConfiguration().getServiceUrl());
                return nlu;
            }
        };
    }

    @Test
    public void testResultHeadersOfEarlierCallAreRemoved() throws Exception {
        responses.add("{\"language\":\"en\",\"sentiment\":{\"document\":{\"score\":0.9,\"label\":\"positive\"}}}");
        responses.add("{\"keywords\":[{\"text\":\"camel\",\"relevance\":0.8}]}");

        context.addEndpoint("ibm-watson-language:local", createEndpoint("ibm-watson-language:local"));
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:twice")
                        .to("ibm-watson-language:local")
                        .to("mock:first")
                        .setHeader(WatsonLanguageConstants.ANALYZE_SENTIMENT, constant(false))
                        .setBody(constant("The second text"))
                        .to("ibm-watson-language:local")
                        .to("mock:second");
            }
        });

        MockEndpoint first = getMockEndpoint("mock:first");
        first.expectedMessageCount(1);
        first.expectedHeaderReceived(WatsonLanguageConstants.SENTIMENT_SCORE, 0.9);
        first.expectedHeaderReceived(WatsonLanguageConstants.SENTIMENT_LABEL, "positive");
        first.expectedHeaderReceived(WatsonLanguageConstants.LANGUAGE, "en");
        MockEndpoint second = getMockEndpoint("mock:second");
        second.expectedMessageCount(1);

        template.sendBody("direct:twice", "The first text");

        MockEndpoint.assertIsSatisfied(context);

        Map<String, Object> headers = second.getReceivedExchanges().get(0).getMessage().getHeaders();
        assertFalse(headers.containsKey(WatsonLanguageConstants.SENTIMENT_SCORE));
        assertFalse(headers.containsKey(WatsonLanguageConstants.SENTIMENT_LABEL));
        assertFalse(headers.containsKey(WatsonLanguageConstants.LANGUAGE));
    }

    @Test
    public void testEndpointNotStarted() {
        WatsonLanguageEndpoint endpoint = createEndpoint("ibm-watson-language:notStarted");
        WatsonLanguageProducer producer = new WatsonLanguageProducer(endpoint);

        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody("Some text");

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> producer.process(exchange));
        assertTrue(e.getMessage().contains("endpoint is not started"), e.getMessage());

        exchange.getMessage().setHeader(WatsonLanguageConstants.OPERATION, "analyzeUrl");
        exchange.getMessage().setBody("https://camel.apache.org");
        e = assertThrows(IllegalStateException.class, () -> producer.process(exchange));
        assertEquals("The NLU client is not created, as the endpoint is not started", e.getMessage());
    }
}
