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
package org.apache.camel.component.telegram;

import java.io.InputStream;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.telegram.util.TelegramTestSupport;
import org.apache.camel.component.webhook.WebhookConfiguration;
import org.apache.camel.component.webhook.WebhookEndpoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests the webhook endpoint that receives the updates from Telegram.
 */
public class TelegramWebhookCallTest extends TelegramTestSupport {

    private static final String CONFIGURED_SECRET_TOKEN = "configured_Secret-token-42";

    @Test
    public void testWebhookCall() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:endpoint");
        mock.expectedBodiesReceived("aho");
        mock.message(0).header(TelegramWebhookProcessor.SECRET_TOKEN_HEADER).isNull();

        Exchange response = call("webhook", TelegramEndpoint.deriveWebhookSecretToken("mock-token"));

        assertEquals(204, response.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE, Integer.class));
        mock.assertIsSatisfied();
    }

    @Test
    void testWebhookCallWithConfiguredSecretToken() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:endpoint");
        mock.expectedBodiesReceived("aho");

        Exchange response = call("webhook-configured-token", CONFIGURED_SECRET_TOKEN);

        assertEquals(204, response.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE, Integer.class));
        mock.assertIsSatisfied();
    }

    @Test
    void testWebhookCallWithoutSecretTokenIsRejected() throws Exception {
        Exchange response = call("webhook", null);

        assertEquals(403, response.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE, Integer.class));
        assertEquals(0, getMockEndpoint("mock:endpoint").getReceivedCounter());
    }

    @Test
    void testWebhookCallWithWrongSecretTokenIsRejected() throws Exception {
        Exchange response = call("webhook", CONFIGURED_SECRET_TOKEN);

        assertEquals(403, response.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE, Integer.class));
        assertEquals(0, getMockEndpoint("mock:endpoint").getReceivedCounter());
    }

    @Test
    void testWebhookCallWithoutSecretTokenWhenDisabled() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:endpoint");
        mock.expectedBodiesReceived("aho");

        Exchange response = call("webhook-secret-token-disabled", null);

        assertEquals(204, response.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE, Integer.class));
        mock.assertIsSatisfied();
    }

    private Exchange call(String routeId, String secretToken) throws Exception {
        WebhookConfiguration config
                = ((WebhookEndpoint) context().getRoute(routeId).getConsumer().getEndpoint()).getConfiguration();
        String url = config.computeFullExternalUrl();

        try (InputStream content = getClass().getClassLoader().getResourceAsStream("messages/webhook-call.json")) {
            return template().request(url + "?throwExceptionOnFailure=false", exchange -> {
                exchange.getIn().setBody(content);
                exchange.getIn().setHeader(Exchange.CONTENT_TYPE, "application/json");
                if (secretToken != null) {
                    exchange.getIn().setHeader(TelegramWebhookProcessor.SECRET_TOKEN_HEADER, secretToken);
                }
            });
        }
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        startHttpServer(context, port.getPort());
        return context;
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                restConfiguration()
                        .host("localhost")
                        .port(port.getPort());

                from("webhook:telegram:bots?authorizationToken=mock-token&webhookAutoRegister=false")
                        .id("webhook")
                        .convertBodyTo(String.class)
                        .to("mock:endpoint");

                from("webhook:telegram:bots?authorizationToken=mock-token&webhookAutoRegister=false&webhookSecretToken="
                     + CONFIGURED_SECRET_TOKEN)
                        .id("webhook-configured-token")
                        .convertBodyTo(String.class)
                        .to("mock:endpoint");

                from("webhook:telegram:bots?authorizationToken=mock-token&webhookAutoRegister=false"
                     + "&webhookSecretTokenEnabled=false")
                        .id("webhook-secret-token-disabled")
                        .convertBodyTo(String.class)
                        .to("mock:endpoint");
            }
        };
    }
}
