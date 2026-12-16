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

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

@UriParams
public class ClickUpConfiguration {

    @UriPath(description = "The ID of the ClickUp Workspace whose events are received, called team_id in the ClickUp API.")
    @Metadata(required = true)
    private Long workspaceId;

    @UriParam(description = "The base URL of the ClickUp API, used to register, list and delete the webhook."
                            + " If not set, https://api.clickup.com/api/v2 is used. Set it to use another server, for"
                            + " example a mock of the ClickUp API in tests.",
              label = "advanced", defaultValue = ClickUpEndpoint.API_BASE_URL)
    private String baseUrl;

    @UriParam(description = "The token that is sent as is in the Authorization header of the ClickUp API calls that"
                            + " register, list and delete the webhook, for example a personal API token (pk_...). The"
                            + " endpoint cannot be created without it.",
              label = "security", security = "secret")
    @Metadata(required = true)
    private String authorizationToken;

    @UriParam(description = "The shared secret of the webhook, which ClickUp returns when the webhook is created. Set it"
                            + " when the webhook is created outside Camel (webhookAutoRegister=false). When Camel"
                            + " registers the webhook, it uses the secret of the registration response instead.",
              label = "security", security = "secret")
    private String webhookSecret;

    @UriParam(description = "The comma-separated list of the ClickUp events that the webhook subscribes to. Values are"
                            + " trimmed, so spaces around commas are accepted. Only taskTimeTrackedUpdated is supported:"
                            + " the endpoint cannot be created with any other event.")
    @Metadata(required = true)
    private String events;

    public Long getWorkspaceId() {
        return workspaceId;
    }

    /**
     * The ID of the ClickUp Workspace whose events are received, called team_id in the ClickUp API.
     */
    public void setWorkspaceId(Long workspaceId) {
        this.workspaceId = workspaceId;
    }

    public String getWebhookSecret() {
        return webhookSecret;
    }

    /**
     * The shared secret of the webhook, which ClickUp returns when the webhook is created. Set it when the webhook is
     * created outside Camel (webhookAutoRegister=false). When Camel registers the webhook, it uses the secret of the
     * registration response instead.
     */
    public void setWebhookSecret(String webhookSecret) {
        this.webhookSecret = webhookSecret;
    }

    public String getAuthorizationToken() {
        return authorizationToken;
    }

    /**
     * The token that is sent as is in the Authorization header of the ClickUp API calls that register, list and delete
     * the webhook, for example a personal API token (pk_...). The endpoint cannot be created without it.
     */
    public void setAuthorizationToken(String authorizationToken) {
        this.authorizationToken = authorizationToken;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    /**
     * The base URL of the ClickUp API, used to register, list and delete the webhook. If not set,
     * https://api.clickup.com/api/v2 is used. Set it to use another server, for example a mock of the ClickUp API in
     * tests.
     */
    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public Set<String> getEvents() {
        if (events == null) {
            throw new IllegalArgumentException("events parameter is required");
        }
        Set<String> eventSet = Arrays.stream(events.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
        if (eventSet.isEmpty()) {
            throw new IllegalArgumentException("events parameter must contain at least one event");
        }
        return eventSet;
    }

    /**
     * The comma-separated list of the ClickUp events that the webhook subscribes to. Values are trimmed, so spaces
     * around commas are accepted. Only taskTimeTrackedUpdated is supported: the endpoint cannot be created with any
     * other event.
     */
    public void setEvents(String events) {
        this.events = events;
    }

    @Override
    public String toString() {
        return "ClickUpConfiguration{" +
               "workspaceId=" + workspaceId +
               ", webhookSecret='" + mask(webhookSecret) + '\'' +
               ", authorizationToken='" + mask(authorizationToken) + '\'' +
               ", baseUrl='" + baseUrl + '\'' +
               '}';
    }

    /**
     * Masks a credential so that logging this configuration cannot leak it. {@code xxxxxx} is the mask Camel uses when
     * it sanitizes a URI, and whether the value was set at all is still visible.
     */
    private static String mask(Object secret) {
        return secret != null ? "xxxxxx" : "null";
    }
}
