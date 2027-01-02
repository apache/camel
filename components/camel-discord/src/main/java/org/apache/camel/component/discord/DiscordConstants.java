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

import org.apache.camel.spi.Metadata;

public final class DiscordConstants {

    private static final String HEADER_PREFIX = "CamelDiscord";

    /**
     * The ID of the message.
     */
    @Metadata(label = "common", description = "The ID of the message.", javaType = "String")
    public static final String MESSAGE_ID = HEADER_PREFIX + "MessageId";
    /**
     * The ID of the channel of the message.
     */
    @Metadata(label = "consumer", description = "The ID of the channel of the message.", javaType = "String")
    public static final String CHANNEL_ID = HEADER_PREFIX + "ChannelId";
    /**
     * The ID of the guild (server) of the message.
     */
    @Metadata(label = "consumer", description = "The ID of the guild (server) of the message.", javaType = "String")
    public static final String GUILD_ID = HEADER_PREFIX + "GuildId";
    /**
     * The ID of the author of the message.
     */
    @Metadata(label = "consumer", description = "The ID of the author of the message.", javaType = "String")
    public static final String AUTHOR_ID = HEADER_PREFIX + "AuthorId";
    /**
     * The display name of the author of the message, or the user name when there is none.
     */
    @Metadata(label = "consumer",
              description = "The display name of the author of the message, or the user name when there is none.",
              javaType = "String")
    public static final String AUTHOR_NAME = HEADER_PREFIX + "AuthorName";
    /**
     * Whether the author of the message is a bot.
     */
    @Metadata(label = "consumer", description = "Whether the author of the message is a bot.", javaType = "Boolean")
    public static final String AUTHOR_IS_BOT = HEADER_PREFIX + "AuthorIsBot";
    /**
     * When the message was created (ISO 8601).
     */
    @Metadata(label = "consumer", description = "When the message was created (ISO 8601).", javaType = "String")
    public static final String TIMESTAMP = HEADER_PREFIX + "Timestamp";
    /**
     * The ID of the message that the posted message replies to.
     */
    @Metadata(label = "producer", description = "The ID of the message that the posted message replies to.",
              javaType = "String")
    public static final String REPLY_TO_MESSAGE_ID = HEADER_PREFIX + "ReplyToMessageId";
    /**
     * The ID of the channel to post to, instead of the channel of the endpoint.
     */
    @Metadata(label = "producer", description = "The ID of the channel to post to, instead of the channel of the endpoint.",
              javaType = "String")
    public static final String OVERRIDE_CHANNEL_ID = HEADER_PREFIX + "OverrideChannelId";

    /**
     * The exchange property with the message as Discord sent it.
     */
    public static final String RAW_MESSAGE = HEADER_PREFIX + "RawMessage";

    private DiscordConstants() {
    }
}
