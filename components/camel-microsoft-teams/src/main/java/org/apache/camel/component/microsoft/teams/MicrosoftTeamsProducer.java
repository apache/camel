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
import java.util.List;
import java.util.Locale;

import org.apache.camel.Exchange;
import org.apache.camel.component.microsoft.teams.auth.TokenProvider;
import org.apache.camel.component.microsoft.teams.auth.TokenProviders;
import org.apache.camel.component.microsoft.teams.client.GraphClient;
import org.apache.camel.component.microsoft.teams.client.GraphPaths;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * Posts the body of the message to the channel through Microsoft Graph, or, when there are no Graph credentials, to a
 * Teams webhook.
 */
public class MicrosoftTeamsProducer extends DefaultProducer {

    private final MicrosoftTeamsEndpoint endpoint;
    private GraphClient client;
    private HttpClient httpClient;
    private boolean graphMode;

    public MicrosoftTeamsProducer(MicrosoftTeamsEndpoint endpoint) {
        super(endpoint);
        this.endpoint = endpoint;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        MicrosoftTeamsConfiguration configuration = endpoint.getConfiguration();
        TokenProvider tokens = TokenProviders.from(configuration);
        if (tokens == null && ObjectHelper.isEmpty(configuration.getWebhookUrl())) {
            throw new IllegalArgumentException(
                    "The producer needs credentials for Microsoft Graph (accessToken, or clientId, tenantId and"
                                               + " clientSecret or refreshToken) or a webhookUrl");
        }
        if (tokens == null) {
            GraphClient.parseWebhookUrl(configuration.getWebhookUrl());
        }
        graphMode = tokens != null;
        httpClient = configuration.getHttpClient() != null ? configuration.getHttpClient() : HttpClient.newHttpClient();
        client = new GraphClient(httpClient, configuration.getGraphBaseUrl(), tokens);
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        if (httpClient != null && httpClient != endpoint.getConfiguration().getHttpClient()) {
            httpClient.close();
        }
        httpClient = null;
    }

    HttpClient getHttpClient() {
        return httpClient;
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        String text = exchange.getIn().getBody(String.class);
        if (ObjectHelper.isEmpty(text) || text.isBlank()) {
            throw new IllegalArgumentException("The message body is empty: there is nothing to post to Teams");
        }
        if (graphMode) {
            postViaGraph(exchange, text);
        } else {
            postViaWebhook(exchange, text);
        }
    }

    private void postViaWebhook(Exchange exchange, String text) {
        String contentType = contentType(exchange);
        String payload = switch (contentType) {
            case "text" -> adaptiveCardMessage(text);
            case "json" -> requireJsonObject(text);
            default -> throw new IllegalArgumentException(
                    "Unsupported content type '" + contentType + "' for a webhook: use text or json");
        };
        client.postWebhook(endpoint.getConfiguration().getWebhookUrl(), payload);
    }

    private static String contentType(Exchange exchange) {
        return exchange.getIn().getHeader(MicrosoftTeamsConstants.CONTENT_TYPE, "text", String.class)
                .toLowerCase(Locale.ROOT);
    }

    /**
     * The message that a Teams Workflows webhook expects: the text in an Adaptive Card.
     */
    private static String adaptiveCardMessage(String text) {
        JsonObject block = new JsonObject();
        block.put("type", "TextBlock");
        block.put("text", text);
        block.put("wrap", true);
        JsonObject card = new JsonObject();
        card.put("$schema", "http://adaptivecards.io/schemas/adaptive-card.json");
        card.put("type", "AdaptiveCard");
        card.put("version", "1.2");
        card.put("body", new JsonArray(List.of(block)));
        JsonObject attachment = new JsonObject();
        attachment.put("contentType", "application/vnd.microsoft.card.adaptive");
        attachment.put("content", card);
        JsonObject message = new JsonObject();
        message.put("type", "message");
        message.put("attachments", new JsonArray(List.of(attachment)));
        return Jsoner.serialize(message);
    }

    private static String requireJsonObject(String text) {
        try {
            if (Jsoner.deserialize(text) instanceof JsonObject) {
                return text;
            }
        } catch (DeserializationException e) {
            // fall through: the message of this exception can hold the body
        }
        throw new IllegalArgumentException("With the content type json, the message body must be a JSON object");
    }

    private void postViaGraph(Exchange exchange, String text) {
        String contentType = contentType(exchange);
        if (!"text".equals(contentType) && !"html".equals(contentType)) {
            throw new IllegalArgumentException(
                    "Unsupported content type '" + contentType + "': use text or html");
        }
        JsonObject body = new JsonObject();
        body.put("contentType", contentType);
        body.put("content", text);
        JsonObject payload = new JsonObject();
        payload.put("body", body);
        MicrosoftTeamsConfiguration configuration = endpoint.getConfiguration();
        JsonObject result = client.post(
                GraphPaths.channelMessages(configuration.getTeamId(), configuration.getChannelId()),
                Jsoner.serialize(payload));
        String id = result.get("id") instanceof String s ? s : null;
        if (id != null) {
            exchange.getMessage().setHeader(MicrosoftTeamsConstants.MESSAGE_ID, id);
        }
    }
}
