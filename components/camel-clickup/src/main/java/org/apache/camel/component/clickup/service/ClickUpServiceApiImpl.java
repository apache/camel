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
package org.apache.camel.component.clickup.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Set;

import org.apache.camel.component.clickup.model.Webhook;
import org.apache.camel.component.clickup.model.WebhookCreationCommand;
import org.apache.camel.component.clickup.model.WebhookCreationResult;
import org.apache.camel.component.clickup.model.WebhooksReadResult;
import org.apache.camel.component.clickup.model.errors.WebhookAlreadyExistsException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

public class ClickUpServiceApiImpl implements ClickUpService {

    private static final Logger LOG = LoggerFactory.getLogger(ClickUpServiceApiImpl.class);

    private static final ObjectMapper MAPPER = JsonMapper.builderWithJackson2Defaults().build();

    private static final String WEBHOOK_CREATION_ERROR_WEBHOOK_ALREADY_EXISTS = "OAUTH_171";

    private final HttpClient httpClient;
    private final String baseUrl;
    private final String authorizationToken;

    public ClickUpServiceApiImpl(HttpClient httpClient, String baseUrl, String authorizationToken) {
        this.httpClient = httpClient;
        this.baseUrl = baseUrl;
        this.authorizationToken = authorizationToken;
    }

    @Override
    public Webhook createWebhook(Long workspaceId, WebhookCreationCommand command) {
        String payload;
        try {
            payload = MAPPER.writeValueAsString(command);
        } catch (JacksonException e) {
            throw new RuntimeException(e);
        }

        var pathname = "/team/" + workspaceId + "/webhook";
        var request = HttpRequest.newBuilder()
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .uri(URI.create(this.baseUrl + pathname))
                .header("Content-Type", "application/json")
                .header("Authorization", this.authorizationToken)
                .build();

        HttpResponse<String> response;
        try {
            response = this.httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new RuntimeException(e);
        }

        // Parse the body first — ClickUp may return a known ECODE (e.g. OAUTH_171) with a non-2xx
        // status code. We must handle recognised ECODEs before failing on the HTTP status.
        WebhookCreationResult result;
        try {
            result = MAPPER.readValue(response.body(), WebhookCreationResult.class);
        } catch (JacksonException e) {
            // Body is not valid JSON — fall through to the HTTP status check below
            int statusCode = response.statusCode();
            if (statusCode < 200 || statusCode >= 300) {
                throw new RuntimeException(
                        "ClickUp API returned status " + statusCode + " for webhook creation: " + response.body());
            }
            throw new RuntimeException("Unexpected response body for webhook creation", e);
        }

        if (result.isError()) {
            String ecode = result.getErrorCode();
            if (ecode == null) {
                // ClickUp may return {"err":"..."} without an ECODE field; switch(null) would throw NPE
                throw new RuntimeException(
                        "ClickUp API error during webhook registration: " + result.getError());
            }
            switch (ecode) {
                case WEBHOOK_CREATION_ERROR_WEBHOOK_ALREADY_EXISTS:
                    throw new WebhookAlreadyExistsException();
                default:
                    throw new RuntimeException(
                            "The error " + ecode + " has occurred during the webhook registration: "
                                               + result.getError());
            }
        }

        int statusCode = response.statusCode();
        if (statusCode < 200 || statusCode >= 300) {
            throw new RuntimeException(
                    "ClickUp API returned status " + statusCode + " for webhook creation: " + response.body());
        }

        return result.getWebhook();
    }

    @Override
    public Set<Webhook> getWebhooks(Long workspaceId) {
        var pathname = "/team/" + workspaceId + "/webhook";
        var request = HttpRequest.newBuilder()
                .GET()
                .uri(URI.create(this.baseUrl + pathname))
                .header("Authorization", this.authorizationToken)
                .build();

        HttpResponse<String> response;
        try {
            response = this.httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new RuntimeException(e);
        }

        int statusCode = response.statusCode();
        if (statusCode < 200 || statusCode >= 300) {
            throw new RuntimeException(
                    "ClickUp API returned status " + statusCode + " for webhook list: " + response.body());
        }

        WebhooksReadResult result;
        try {
            String body = response.body();

            result = MAPPER.readValue(body, WebhooksReadResult.class);
        } catch (JacksonException e) {
            throw new RuntimeException(e);
        }

        Set<Webhook> webhooks = result.getWebhooks();
        return webhooks != null ? webhooks : Set.of();
    }

    @Override
    public void deleteWebhook(String webhookId) {
        var pathname = "/webhook/" + webhookId;
        var request = HttpRequest.newBuilder()
                .DELETE()
                .uri(URI.create(this.baseUrl + pathname))
                .header("Authorization", this.authorizationToken)
                .build();

        HttpResponse<String> response;
        try {
            response = this.httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new RuntimeException(e);
        }

        int statusCode = response.statusCode();
        if (statusCode == 404) {
            LOG.debug("Webhook already deleted (HTTP 404)");
            return;
        }
        if (statusCode < 200 || statusCode >= 300) {
            throw new RuntimeException(
                    "ClickUp API returned status " + statusCode + " for webhook deletion: " + response.body());
        }
    }
}
