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
package org.apache.camel.component.telegram;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

/**
 * Useful constants for the Telegram component.
 */
public final class TelegramConstants {

    /**
     * The identifier of the chat. The consumer sets it for a received message or channel post, and for a callback query
     * from a button of a message. The producer sends to this chat when the message in the body has no chat id, and uses
     * the chatId option when this header is not set either.
     */
    @Metadata(description = "The identifier of the chat. The consumer sets it for a received message or channel post, and"
                            + " for a callback query from a button of a message. The producer sends to this chat when the"
                            + " message in the body has no chat id, and uses the chatId option when this header is not set"
                            + " either.",
              javaType = "Object")
    public static final String TELEGRAM_CHAT_ID = "CamelTelegramChatId";
    /**
     * The type of the media that the producer sends from a body of binary data, such as a byte array, a stream or a
     * file: TEXT, PHOTO_PNG, PHOTO_JPG, AUDIO, VIDEO or DOCUMENT, as a TelegramMediaType or its name. Without this
     * header, a byte array fails, and a stream or a file is sent as text.
     */
    @Metadata(label = "producer",
              description = "The type of the media that the producer sends from a body of binary data, such as a byte array, a"
                            + " stream or a file: TEXT, PHOTO_PNG, PHOTO_JPG, AUDIO, VIDEO or DOCUMENT, as a TelegramMediaType"
                            + " or its name. Without this header, a byte array fails, and a stream or a file is sent as text.",
              javaType = "org.apache.camel.component.telegram.TelegramMediaType or String")
    public static final String TELEGRAM_MEDIA_TYPE = "CamelTelegramMediaType";
    /**
     * The caption of a photo, video or document, or the title of an audio, that the producer sends from a body of
     * binary data as the CamelTelegramMediaType header sets.
     */
    @Metadata(label = "producer",
              description = "The caption of a photo, video or document, or the title of an audio, that the producer sends from a"
                            + " body of binary data as the CamelTelegramMediaType header sets.",
              javaType = "String")
    public static final String TELEGRAM_MEDIA_TITLE_CAPTION = "CamelTelegramMediaTitleCaption";
    /**
     * The reply markup, such as an inline keyboard, of a photo, audio, video or document that the producer sends from a
     * body of binary data. It is not used for a text message.
     */
    @Metadata(label = "producer",
              description = "The reply markup, such as an inline keyboard, of a photo, audio, video or document that the producer"
                            + " sends from a body of binary data. It is not used for a text message.",
              javaType = "org.apache.camel.component.telegram.model.ReplyMarkup")
    public static final String TELEGRAM_MEDIA_MARKUP = "CamelTelegramMediaMarkup";
    /**
     * The parse mode, HTML or MARKDOWN, of a text message that the producer creates from the body, as a
     * TelegramParseMode or its name. MARKDOWN is the legacy Markdown style of Telegram, not MarkdownV2. It is not used
     * when the body is already a Telegram message, such as an OutgoingTextMessage.
     */
    @Metadata(label = "producer",
              description = "The parse mode, HTML or MARKDOWN, of a text message that the producer creates from the body, as a"
                            + " TelegramParseMode or its name. MARKDOWN is the legacy Markdown style of Telegram, not"
                            + " MarkdownV2. It is not used when the body is already a Telegram message, such as an"
                            + " OutgoingTextMessage.",
              javaType = "org.apache.camel.component.telegram.TelegramParseMode")
    public static final String TELEGRAM_PARSE_MODE = "CamelTelegramParseMode";
    /**
     * The date of a received message or channel post, in milliseconds since the epoch. The consumer sets it.
     */
    @Metadata(label = "consumer",
              description = "The date of a received message or channel post, in milliseconds since the epoch. The consumer"
                            + " sets it.",
              javaType = "long")
    public static final String MESSAGE_TIMESTAMP = Exchange.MESSAGE_TIMESTAMP;
    /**
     * The bot command at the start of a received message or channel post, such as /start, with the name of the bot
     * after it when the command has one. The consumer sets it from the first bot_command entity of the message; the
     * arguments of the command are in the text of the message.
     */
    @Metadata(label = "consumer",
              description = "The bot command at the start of a received message or channel post, such as /start, with the"
                            + " name of the bot after it when the command has one. The consumer sets it from the first"
                            + " bot_command entity of the message; the arguments of the command are in the text of the"
                            + " message.",
              javaType = "String")
    public static final String TELEGRAM_COMMAND = "CamelTelegramCommand";
    /**
     * The secret token that Telegram sends with each webhook request, an HTTP header. The webhook consumer compares it
     * with the webhookSecretToken when the token is enabled, and removes the header before the route gets the update.
     */
    @Metadata(label = "consumer",
              description = "The secret token that Telegram sends with each webhook request, an HTTP header. The webhook"
                            + " consumer compares it with the webhookSecretToken when the token is enabled, and removes the"
                            + " header before the route gets the update.",
              javaType = "String")
    public static final String WEBHOOK_SECRET_TOKEN = "X-Telegram-Bot-Api-Secret-Token";
    /**
     * The HTTP status code of the webhook response. The webhook consumer sets it to 403 when a request has a missing or
     * wrong secret token, and does not route that request.
     */
    @Metadata(label = "consumer",
              description = "The HTTP status code of the webhook response. The webhook consumer sets it to 403 when a"
                            + " request has a missing or wrong secret token, and does not route that request.",
              javaType = "Integer")
    public static final String HTTP_RESPONSE_CODE = Exchange.HTTP_RESPONSE_CODE;

    private TelegramConstants() {
    }

}
