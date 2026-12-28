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

import java.util.regex.Pattern;

import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

@UriParams
public class DiscordConfiguration implements Cloneable {

    public static final String DEFAULT_REST_BASE_URL = "https://discord.com/api/v10";

    private static final Pattern PRINTABLE_ASCII = Pattern.compile("[\\x21-\\x7E]+");

    @UriPath(description = "The ID of the channel to read messages from and post messages to.")
    @Metadata(required = true)
    private String channelId;

    @UriParam(label = "security", security = "secret", description = "The token of the Discord bot, without the 'Bot ' prefix.")
    private String token;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer drops the messages of bots and webhooks.")
    private boolean ignoreBots = true;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer asks for the privileged message content intent. It "
                            + "must also be enabled for the bot in the Discord developer portal.")
    private boolean messageContent = true;
    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether the mentions in a posted message notify nobody.")
    private boolean suppressMentions = true;
    @UriParam(label = "producer", defaultValue = "3",
              description = "The maximum number of times that a message is sent again after HTTP 429, 500, 502, 503 or "
                            + "504. 0 turns the retries off.")
    private int maxRetries = 3;
    @UriParam(label = "advanced", defaultValue = DEFAULT_REST_BASE_URL, description = "The base URL of the Discord REST API.")
    private String restBaseUrl = DEFAULT_REST_BASE_URL;
    @UriParam(label = "consumer,advanced",
              description = "The gateway URL to use instead of the one that Discord returns, for a proxy or for testing. "
                            + "The REST API is still asked for the login limit.")
    private String gatewayUrl;

    public String getChannelId() {
        return channelId;
    }

    /**
     * The ID of the channel to read messages from and post messages to.
     */
    public void setChannelId(String channelId) {
        this.channelId = channelId;
    }

    public String getToken() {
        return token;
    }

    /**
     * The token of the Discord bot, without the 'Bot ' prefix.
     */
    public void setToken(String token) {
        this.token = token;
    }

    public boolean isIgnoreBots() {
        return ignoreBots;
    }

    /**
     * Whether the consumer drops the messages of bots and webhooks.
     */
    public void setIgnoreBots(boolean ignoreBots) {
        this.ignoreBots = ignoreBots;
    }

    public boolean isMessageContent() {
        return messageContent;
    }

    /**
     * Whether the consumer asks for the privileged message content intent. It must also be enabled for the bot in the
     * Discord developer portal.
     */
    public void setMessageContent(boolean messageContent) {
        this.messageContent = messageContent;
    }

    public boolean isSuppressMentions() {
        return suppressMentions;
    }

    /**
     * Whether the mentions in a posted message notify nobody.
     */
    public void setSuppressMentions(boolean suppressMentions) {
        this.suppressMentions = suppressMentions;
    }

    public int getMaxRetries() {
        return maxRetries;
    }

    /**
     * The maximum number of times that a message is sent again after HTTP 429, 500, 502, 503 or 504. 0 turns the
     * retries off.
     */
    public void setMaxRetries(int maxRetries) {
        this.maxRetries = maxRetries;
    }

    public String getRestBaseUrl() {
        return restBaseUrl;
    }

    /**
     * The base URL of the Discord REST API.
     */
    public void setRestBaseUrl(String restBaseUrl) {
        this.restBaseUrl = restBaseUrl;
    }

    public String getGatewayUrl() {
        return gatewayUrl;
    }

    /**
     * The gateway URL to use instead of the one that Discord returns, for a proxy or for testing. The REST API is still
     * asked for the login limit.
     */
    public void setGatewayUrl(String gatewayUrl) {
        this.gatewayUrl = gatewayUrl;
    }

    /**
     * The token to authenticate with. The value of the token is never part of an error message.
     *
     * @return                          the token, without surrounding whitespace
     * @throws IllegalArgumentException if the token is missing or cannot be a bot token
     */
    public String requireToken() {
        String value = token == null ? "" : token.strip();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("The option token is required");
        }
        if (value.regionMatches(true, 0, "Bot ", 0, 4)) {
            throw new IllegalArgumentException("The option token must be set without the 'Bot ' prefix");
        }
        if (!PRINTABLE_ASCII.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    "The option token can only contain printable ASCII characters, without spaces");
        }
        return value;
    }

    public DiscordConfiguration copy() {
        try {
            return (DiscordConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException(e);
        }
    }
}
