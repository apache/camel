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
package org.apache.camel.component.clickup;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.apache.camel.Exchange;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.clickup.model.GenericEvent;
import org.apache.camel.component.clickup.model.TaskTimeTrackedUpdatedEvent;
import org.apache.camel.component.clickup.util.ClickUpTestSupport;
import org.apache.camel.component.clickup.util.Utils;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.webhook.WebhookConfiguration;
import org.apache.camel.component.webhook.WebhookEndpoint;
import org.junit.jupiter.api.Test;

import static java.util.List.of;
import static org.assertj.core.api.Assertions.assertThat;

class ClickUpWebhookCallTest extends ClickUpTestSupport {

    private static final Set<String> EVENTS = new HashSet<>(of("taskTimeTrackedUpdated"));
    private static final String TIME_TRACKING_CREATED_RESOURCE = "messages/events/time-tracking-created.json";
    private static final String TIME_TRACKING_CREATED_SIGNATURE
            = "ac99f10017e28db6839941c184964890ec3262b1d6b1756d33ff53d972d5a361";
    private static final String TASK_CREATED_RESOURCE = "messages/events/task-created.json";

    @Test
    void testWebhookCall() throws Exception {
        WebhookConfiguration config
                = ((WebhookEndpoint) context().getRoute("webhook").getConsumer().getEndpoint()).getConfiguration();
        String url = config.computeFullExternalUrl();

        MockEndpoint mock = getMockEndpoint("mock:endpoint");
        mock.expectedMessageCount(1);
        mock.expectedMessagesMatches(exchange -> exchange.getIn().getBody() instanceof TaskTimeTrackedUpdatedEvent);

        try (InputStream content = getClass().getClassLoader().getResourceAsStream(TIME_TRACKING_CREATED_RESOURCE)) {
            Map<String, Object> headers = new HashMap<>();
            headers.put(Exchange.HTTP_METHOD, "POST");
            headers.put(Exchange.CONTENT_TYPE, "application/json");
            headers.put("x-signature", TIME_TRACKING_CREATED_SIGNATURE);
            template().sendBodyAndHeaders(url, content, headers);
        }

        mock.assertIsSatisfied();
    }

    @Test
    void testWebhookCallWithEventOfAnotherKind() throws Exception {
        WebhookConfiguration config
                = ((WebhookEndpoint) context().getRoute("webhook").getConsumer().getEndpoint()).getConfiguration();
        String url = config.computeFullExternalUrl();

        MockEndpoint mock = getMockEndpoint("mock:endpoint");
        mock.expectedMessageCount(1);

        String body;
        try (InputStream content = getClass().getClassLoader().getResourceAsStream(TASK_CREATED_RESOURCE)) {
            body = new String(content.readAllBytes(), StandardCharsets.UTF_8);
        }

        Map<String, Object> headers = new HashMap<>();
        headers.put(Exchange.HTTP_METHOD, "POST");
        headers.put(Exchange.CONTENT_TYPE, "application/json");
        headers.put("x-signature", Utils.computeMessageHMAC(body, WEBHOOK_SECRET));
        Exchange reply = template().request(url + "?throwExceptionOnFailure=false", exchange -> {
            exchange.getIn().setBody(body);
            exchange.getIn().setHeaders(headers);
        });

        mock.assertIsSatisfied();

        assertThat(reply.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE, Integer.class)).isEqualTo(204);

        Object received = mock.getReceivedExchanges().get(0).getIn().getBody();
        assertThat(received).isInstanceOf(GenericEvent.class);
        GenericEvent event = (GenericEvent) received;
        assertThat(event.getEvent()).isEqualTo("taskCreated");
        assertThat(event.getWebhookId()).isEqualTo("7fa3ec74-69a8-4530-a251-8a13730bd204");
        assertThat(event.getProperties()).containsEntry("task_id", "1vj37mc").containsKey("history_items")
                .doesNotContainKeys("event", "webhook_id");
    }

    @Override
    protected int getWebhookPort() {
        return port.getPort();
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                restConfiguration()
                        .host("localhost")
                        .port(port.getPort());

                fromF("webhook:clickup:%s?authorizationToken=%s&webhookSecret=%s&events=%s&webhookAutoRegister=false",
                        WORKSPACE_ID, AUTHORIZATION_TOKEN, WEBHOOK_SECRET, String.join(",", EVENTS))
                        .id("webhook")
                        .to("mock:endpoint");
            }
        };
    }
}
