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

import org.apache.camel.spi.Metadata;

public final class MicrosoftTeamsConstants {

    private static final String HEADER_PREFIX = "CamelMicrosoftTeams";

    /**
     * The ID of the message.
     */
    @Metadata(label = "common", description = "The ID of the message.", javaType = "String")
    public static final String MESSAGE_ID = HEADER_PREFIX + "MessageId";
    /**
     * The ID of the team of the message.
     */
    @Metadata(label = "consumer", description = "The ID of the team of the message.", javaType = "String")
    public static final String TEAM_ID = HEADER_PREFIX + "TeamId";
    /**
     * The ID of the channel of the message.
     */
    @Metadata(label = "consumer", description = "The ID of the channel of the message.", javaType = "String")
    public static final String CHANNEL_ID = HEADER_PREFIX + "ChannelId";
    /**
     * The display name of the author of the message.
     */
    @Metadata(label = "consumer", description = "The display name of the author of the message.", javaType = "String")
    public static final String FROM = HEADER_PREFIX + "From";
    /**
     * The ID of the author of the message. Unlike the display name, it is unique and the author cannot change it.
     */
    @Metadata(label = "consumer",
              description = "The ID of the author of the message. Unlike the display name, it is unique and the author"
                            + " cannot change it.",
              javaType = "String")
    public static final String FROM_ID = HEADER_PREFIX + "FromId";
    /**
     * When the message was last modified, as sent by Microsoft Graph (ISO 8601).
     */
    @Metadata(label = "consumer",
              description = "When the message was last modified, as sent by Microsoft Graph (ISO 8601).",
              javaType = "String")
    public static final String LAST_MODIFIED_DATE_TIME = HEADER_PREFIX + "LastModifiedDateTime";
    /**
     * When the message was created, as sent by Microsoft Graph (ISO 8601).
     */
    @Metadata(label = "consumer", description = "When the message was created, as sent by Microsoft Graph (ISO 8601).",
              javaType = "String")
    public static final String CREATED_DATE_TIME = HEADER_PREFIX + "CreatedDateTime";
    /**
     * The content type of the message to post: text or html through Microsoft Graph; text or json to a webhook.
     */
    @Metadata(label = "producer",
              description = "The content type of the message to post: text or html through Microsoft Graph; text or"
                            + " json to a webhook.",
              javaType = "String", defaultValue = "text")
    public static final String CONTENT_TYPE = HEADER_PREFIX + "ContentType";
    /**
     * The content of the message body, as text or HTML.
     */
    @Metadata(label = "consumer", description = "The content of the message body, as text or HTML.", javaType = "String")
    public static final String MESSAGE_TEXT = HEADER_PREFIX + "MessageText";

    private MicrosoftTeamsConstants() {
    }
}
