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
package org.apache.camel.component.discord;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.discord.client.DiscordRestClient;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.health.HealthCheckHelper;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the component against the real Discord. It runs only when the environment variables {@code DISCORD_TOKEN} (the
 * token of a test bot, with the Message Content intent turned on) and {@code DISCORD_CHANNEL_ID} (a test channel that
 * the bot can view and post in) are set, and it leaves a few messages in that channel.
 * <p>
 * The bot ignores its own messages, so the consumer cannot receive what the producer posts here. The test shows that
 * the consumer starts, connects and reports UP, not that it receives messages: that needs a message of another user.
 */
// (?s): without it a value with a line break does not match, and JUnit prints it as the reason for the skip
@EnabledIfEnvironmentVariable(named = "DISCORD_TOKEN", matches = "(?s).+")
@EnabledIfEnvironmentVariable(named = "DISCORD_CHANNEL_ID", matches = "(?s).+")
@Timeout(value = 3, unit = TimeUnit.MINUTES)
class DiscordLiveManualTest {

    private static final String ROUTE = "live";
    private static final Duration WAIT = Duration.ofSeconds(30);
    private static final int NONCE_LENGTH = 25;

    @Test
    void connectsPostsRepliesAndDoesNotPostANonceTwice() throws Exception {
        String channelId = System.getenv("DISCORD_CHANNEL_ID");
        String run = UUID.randomUUID().toString().replace("-", "");

        try (DefaultCamelContext context = new DefaultCamelContext()) {
            // on the component, so that no endpoint URI holds the token
            DiscordComponent component = new DiscordComponent();
            component.setToken(System.getenv("DISCORD_TOKEN"));
            context.addComponent("discord", component);
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("discord:" + channelId + "?messageContent=true").routeId(ROUTE).to("mock:received");
                }
            });
            context.start();

            assertConsumerIsUp(context);

            try (ProducerTemplate template = context.createProducerTemplate()) {
                String posted = post(template, channelId, "camel-discord live test " + run, null);
                String reply = post(template, channelId, "camel-discord live test reply " + run, posted);
                assertIsReplyTo(context, component, channelId, reply, posted);
            }

            assertSameNonceIsPostedOnce(context, component, channelId, run);
        }
    }

    private static void assertConsumerIsUp(DefaultCamelContext context) {
        assertThat(context.getRouteController().getRouteStatus(ROUTE)).isEqualTo(ServiceStatus.Started);
        Awaitility.await().atMost(WAIT).untilAsserted(() -> assertThat(HealthCheckHelper.invokeReadiness(context))
                .filteredOn(result -> result.getCheck().getId().equals("consumer:" + ROUTE))
                .singleElement()
                .extracting(HealthCheck.Result::getState)
                .isEqualTo(HealthCheck.State.UP));

        // the readiness of a route has a result without a check of the component too
        HealthCheck check = ((DiscordConsumer) context.getRoute(ROUTE).getConsumer()).getHealthCheck();
        assertThat(check).isInstanceOf(DiscordConsumerHealthCheck.class);
        assertThat(check.call().getState()).isEqualTo(HealthCheck.State.UP);
    }

    private static String post(ProducerTemplate template, String channelId, String text, String replyTo) throws Exception {
        Exchange exchange = template.asyncSend("discord:" + channelId, request -> {
            request.getMessage().setBody(text);
            if (replyTo != null) {
                request.getMessage().setHeader(DiscordConstants.REPLY_TO_MESSAGE_ID, replyTo);
            }
        }).get(WAIT.toSeconds(), TimeUnit.SECONDS);

        assertThat(exchange.getException()).isNull();
        String id = exchange.getMessage().getHeader(DiscordConstants.MESSAGE_ID, String.class);
        assertThat(id).isNotBlank();
        return id;
    }

    // with a request of its own: the component does not read single messages
    private static void assertIsReplyTo(
            DefaultCamelContext context, DiscordComponent component, String channelId, String replyId, String originalId)
            throws Exception {
        DiscordConfiguration configuration = component.getConfiguration();
        String baseUrl = configuration.getRestBaseUrl();
        if (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/channels/" + channelId + "/messages/" + replyId))
                .timeout(WAIT)
                .header("Authorization", "Bot " + configuration.requireToken())
                .header("User-Agent", "DiscordBot (https://camel.apache.org, " + context.getVersion() + ")")
                .build();

        try (HttpClient http = HttpClient.newHttpClient()) {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

            assertThat(response.statusCode()).isEqualTo(200);
            JsonObject reply = (JsonObject) Jsoner.deserialize(response.body());
            assertThat(reply.get("type")).asString().isEqualTo("19");
            assertThat(reply.get("message_reference"))
                    .isInstanceOfSatisfying(JsonObject.class,
                            reference -> assertThat(reference.get("message_id")).isEqualTo(originalId));
        }
    }

    private static void assertSameNonceIsPostedOnce(
            DefaultCamelContext context, DiscordComponent component, String channelId, String run)
            throws Exception {
        try (HttpClient http = HttpClient.newHttpClient()) {
            DiscordConfiguration configuration = component.getConfiguration();
            DiscordRestClient client = new DiscordRestClient(
                    http, configuration.getRestBaseUrl(), configuration.requireToken(), context.getVersion(),
                    configuration.getMaxRetries());
            JsonObject message = new JsonObject();
            message.put("content", "camel-discord live test nonce " + run);
            message.put("nonce", run.substring(0, NONCE_LENGTH));

            JsonObject first = client.createMessage(channelId, message).get(WAIT.toSeconds(), TimeUnit.SECONDS);
            JsonObject second = client.createMessage(channelId, message).get(WAIT.toSeconds(), TimeUnit.SECONDS);

            assertThat(first.get("id")).isNotNull();
            assertThat(second.get("id")).isEqualTo(first.get("id"));
        }
    }
}
