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
package org.apache.camel.component.microsoft.teams;

import java.net.http.HttpClient;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

public class MicrosoftTeamsProducerTest {

    private MockGraphServer server;
    private CamelContext context;
    private ProducerTemplate template;

    @BeforeEach
    public void start() throws Exception {
        server = new MockGraphServer();
        server.respondWith(201, "{\"id\":\"m1\"}");
        context = new DefaultCamelContext();
        context.start();
        template = context.createProducerTemplate();
        template.start();
    }

    @AfterEach
    public void stop() throws Exception {
        template.stop();
        context.stop();
        server.close();
    }

    private String graphUri(String options) {
        return "microsoft-teams:team1/chan1?graphBaseUrl=" + server.graphBaseUrl() + "&" + options;
    }

    private Exchange send(String uri, Object body, String contentTypeHeader) {
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(body);
        if (contentTypeHeader != null) {
            exchange.getIn().setHeader(MicrosoftTeamsConstants.CONTENT_TYPE, contentTypeHeader);
        }
        return template.send(uri, exchange);
    }

    private static JsonObject messageBody(MockGraphServer.Request request) throws Exception {
        return (JsonObject) ((JsonObject) Jsoner.deserialize(request.body())).get("body");
    }

    @Test
    public void postsTextViaGraph() throws Exception {
        Exchange exchange = send(graphUri("accessToken=tok"), "hello", null);

        assertThat(exchange.getException()).isNull();
        assertThat(server.requests()).hasSize(1);
        MockGraphServer.Request request = server.requests().get(0);
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.uri()).isEqualTo("/v1.0/teams/team1/channels/chan1/messages");
        assertThat(request.headers().getFirst("Authorization")).isEqualTo("Bearer tok");
        JsonObject body = messageBody(request);
        assertThat(body.getString("contentType")).isEqualTo("text");
        assertThat(body.getString("content")).isEqualTo("hello");
        assertThat(exchange.getMessage().getHeader(MicrosoftTeamsConstants.MESSAGE_ID)).isEqualTo("m1");
        assertThat(exchange.getMessage().getBody()).isEqualTo("hello");
    }

    @Test
    public void postsHtmlWhenHeaderSet() throws Exception {
        send(graphUri("accessToken=tok"), "<b>hi</b>", "HTML");

        JsonObject body = messageBody(server.requests().get(0));
        assertThat(body.getString("contentType")).isEqualTo("html");
        assertThat(body.getString("content")).isEqualTo("<b>hi</b>");
    }

    @Test
    public void rejectsUnknownContentType() {
        Exchange exchange = send(graphUri("accessToken=tok"), "hi", "markdown");

        assertThat(exchange.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("markdown");
        assertThat(server.requests()).isEmpty();
    }

    @Test
    public void emptyBodyFails() {
        assertThat(send(graphUri("accessToken=tok"), null, null).getException())
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(send(graphUri("accessToken=tok"), "   ", null).getException())
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(server.requests()).isEmpty();
    }

    private String webhookUri() {
        return "microsoft-teams:team1/chan1?webhookUrl=RAW(" + server.origin() + "/hook)";
    }

    @Test
    public void postsTextToWebhookAsAdaptiveCard() throws Exception {
        server.respondWith(202, "");
        Exchange exchange = send(webhookUri(), "say \"hi\"", null);

        assertThat(exchange.getException()).isNull();
        MockGraphServer.Request request = server.requests().get(0);
        assertThat(request.uri()).isEqualTo("/hook");
        assertThat(request.headers().getFirst("Authorization")).isNull();
        assertThat(Jsoner.deserialize(request.body())).isEqualTo(Jsoner.deserialize("""
                {"type":"message","attachments":[{
                  "contentType":"application/vnd.microsoft.card.adaptive",
                  "content":{"$schema":"http://adaptivecards.io/schemas/adaptive-card.json",
                    "type":"AdaptiveCard","version":"1.2",
                    "body":[{"type":"TextBlock","text":"say \\"hi\\"","wrap":true}]}}]}"""));
    }

    @Test
    public void postsJsonBodyToWebhookUnchanged() {
        String payload = "{\"type\": \"message\", \"attachments\": []}";

        Exchange exchange = send(webhookUri(), payload, "JSON");

        assertThat(exchange.getException()).isNull();
        assertThat(server.requests().get(0).body()).isEqualTo(payload);
    }

    @Test
    public void webhookRejectsBodyThatIsNotAJsonObject() {
        assertThat(send(webhookUri(), "not json SECRETBODY", "json").getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("JSON object")
                .hasMessageNotContaining("SECRETBODY");
        assertThat(send(webhookUri(), "[1, 2]", "json").getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("JSON object");
        assertThat(server.requests()).isEmpty();
    }

    @Test
    public void webhookRejectsUnsupportedContentType() {
        assertThat(send(webhookUri(), "<b>hi</b>", "html").getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("html")
                .hasMessageContaining("json");
        assertThat(server.requests()).isEmpty();
    }

    @Test
    public void graphWinsWhenBothConfigured() {
        send(graphUri("accessToken=tok&webhookUrl=RAW(" + server.origin() + "/hook)"), "hi", null);

        assertThat(server.requests().get(0).uri()).isEqualTo("/v1.0/teams/team1/channels/chan1/messages");
    }

    @Test
    public void failsAtStartWithNoCredentialsAndNoWebhook() {
        assertThatThrownBy(() -> template.sendBody("microsoft-teams:team1/chan1", "hi"))
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .rootCause().hasMessageContaining("accessToken").hasMessageContaining("webhookUrl");
    }

    @Test
    public void graphErrorBecomesException() {
        server.respondWith(403, "{\"error\":{\"code\":\"Forbidden\",\"message\":\"no\"}}");
        Exchange exchange = send(graphUri("accessToken=tok"), "hi", null);

        assertThat(exchange.getException()).isInstanceOfSatisfying(MicrosoftTeamsException.class,
                e -> assertThat(e.getStatus()).isEqualTo(403));
    }

    @Test
    public void invalidWebhookUrlFailsAtStartWithoutRevealingIt() {
        Throwable failure = catchThrowable(() -> send(
                "microsoft-teams:team1/chan1?webhookUrl=RAW(https://h.example/invoke?sig=SECRETSIG &x=1)", "hi", null));

        assertThat(failure).isNotNull();
        for (Throwable t = failure; t != null; t = t.getCause()) {
            assertThat(String.valueOf(t.getMessage())).doesNotContain("SECRETSIG");
        }
        assertThat(server.requests()).isEmpty();
    }

    @Test
    public void stopClosesOnlyTheHttpClientThatTheProducerCreated() throws Exception {
        try (CamelContext camel = new DefaultCamelContext(); HttpClient own = HttpClient.newHttpClient()) {
            camel.getRegistry().bind("own", own);
            camel.start();
            MicrosoftTeamsProducer created = (MicrosoftTeamsProducer) camel
                    .getEndpoint("microsoft-teams:t/c?accessToken=x").createProducer();
            MicrosoftTeamsProducer supplied = (MicrosoftTeamsProducer) camel
                    .getEndpoint("microsoft-teams:t/c2?accessToken=x&httpClient=#own").createProducer();
            created.start();
            supplied.start();
            HttpClient http = created.getHttpClient();

            created.stop();
            supplied.stop();

            assertThat(http.isTerminated()).isTrue();
            assertThat(own.isTerminated()).isFalse();
        }
    }
}
