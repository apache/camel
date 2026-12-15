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

import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

@UriParams
public class MicrosoftTeamsConfiguration implements Cloneable {

    public static final String DEFAULT_AUTHORITY = "https://login.microsoftonline.com";
    public static final String DEFAULT_GRAPH_BASE_URL = "https://graph.microsoft.com/v1.0";

    @UriPath(description = "The ID of the team that owns the channel.")
    @Metadata(required = true)
    private String teamId;
    @UriPath(description = "The ID of the channel to read messages from and post messages to.")
    @Metadata(required = true)
    private String channelId;

    @UriParam(label = "security", description = "The ID of the Microsoft Entra (Azure AD) tenant.")
    private String tenantId;
    @UriParam(label = "security", description = "The client (application) ID of the app registration.")
    private String clientId;
    @UriParam(label = "security", security = "secret",
              description = "The client secret of the app registration, for the client credentials flow.")
    private String clientSecret;
    @UriParam(label = "security", security = "secret",
              description = "A delegated OAuth refresh token. Posting to a channel through Microsoft Graph needs delegated"
                            + " authentication.")
    private String refreshToken;
    @UriParam(label = "security", security = "secret",
              description = "A ready-made Microsoft Graph access token, used as is and never refreshed.")
    private String accessToken;
    @UriParam(label = "producer,security", security = "secret",
              description = "The URL of a Teams Workflows webhook that the producer posts to. It is used only when no Graph"
                            + " credentials are set.")
    private String webhookUrl;
    @UriParam(label = "security", defaultValue = DEFAULT_AUTHORITY,
              description = "The base URL of the Microsoft identity platform.")
    private String authority = DEFAULT_AUTHORITY;
    @UriParam(label = "advanced", defaultValue = DEFAULT_GRAPH_BASE_URL,
              description = "The base URL of Microsoft Graph.")
    private String graphBaseUrl = DEFAULT_GRAPH_BASE_URL;
    @UriParam(label = "consumer", defaultValue = "50",
              description = "The maximum number of messages that one poll emits. 0 or less means no limit.")
    private int maxMessagesPerPoll = 50;
    @UriParam(label = "advanced", description = "The HTTP client to use, instead of a default one.")
    private HttpClient httpClient;

    public String getTeamId() {
        return teamId;
    }

    /**
     * The ID of the team that owns the channel.
     */
    public void setTeamId(String teamId) {
        this.teamId = teamId;
    }

    public String getChannelId() {
        return channelId;
    }

    /**
     * The ID of the channel to read messages from and post messages to.
     */
    public void setChannelId(String channelId) {
        this.channelId = channelId;
    }

    public String getTenantId() {
        return tenantId;
    }

    /**
     * The ID of the Microsoft Entra (Azure AD) tenant.
     */
    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }

    public String getClientId() {
        return clientId;
    }

    /**
     * The client (application) ID of the app registration.
     */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public String getClientSecret() {
        return clientSecret;
    }

    /**
     * The client secret of the app registration, for the client credentials flow.
     */
    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    public String getRefreshToken() {
        return refreshToken;
    }

    /**
     * A delegated OAuth refresh token. Posting to a channel through Microsoft Graph needs delegated authentication.
     */
    public void setRefreshToken(String refreshToken) {
        this.refreshToken = refreshToken;
    }

    public String getAccessToken() {
        return accessToken;
    }

    /**
     * A ready-made Microsoft Graph access token, used as is and never refreshed.
     */
    public void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    public String getWebhookUrl() {
        return webhookUrl;
    }

    /**
     * The URL of a Teams Workflows webhook that the producer posts to. It is used only when no Graph credentials are
     * set.
     */
    public void setWebhookUrl(String webhookUrl) {
        this.webhookUrl = webhookUrl;
    }

    public String getAuthority() {
        return authority;
    }

    /**
     * The base URL of the Microsoft identity platform.
     */
    public void setAuthority(String authority) {
        this.authority = authority;
    }

    public String getGraphBaseUrl() {
        return graphBaseUrl;
    }

    /**
     * The base URL of Microsoft Graph.
     */
    public void setGraphBaseUrl(String graphBaseUrl) {
        this.graphBaseUrl = graphBaseUrl;
    }

    public int getMaxMessagesPerPoll() {
        return maxMessagesPerPoll;
    }

    /**
     * The maximum number of messages that one poll emits. 0 or less means no limit.
     */
    public void setMaxMessagesPerPoll(int maxMessagesPerPoll) {
        this.maxMessagesPerPoll = maxMessagesPerPoll;
    }

    public HttpClient getHttpClient() {
        return httpClient;
    }

    /**
     * The HTTP client to use, instead of a default one.
     */
    public void setHttpClient(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    public MicrosoftTeamsConfiguration copy() {
        try {
            return (MicrosoftTeamsConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException(e);
        }
    }
}
