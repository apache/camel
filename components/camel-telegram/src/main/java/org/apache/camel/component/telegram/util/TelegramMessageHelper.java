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
package org.apache.camel.component.telegram.util;

import java.util.List;

import org.apache.camel.Exchange;
import org.apache.camel.component.telegram.TelegramConstants;
import org.apache.camel.component.telegram.model.IncomingCallbackQuery;
import org.apache.camel.component.telegram.model.IncomingMessage;
import org.apache.camel.component.telegram.model.IncomingMessageEntity;
import org.apache.camel.component.telegram.model.Update;

public final class TelegramMessageHelper {

    private TelegramMessageHelper() {
    }

    public static void populateExchange(Exchange exchange, Update update) {
        if (update.getMessage() != null) {
            exchange.getMessage().setBody(update.getMessage());

            if (update.getMessage().getChat() != null) {
                exchange.getMessage().setHeader(TelegramConstants.TELEGRAM_CHAT_ID, update.getMessage().getChat().getId());
            }
            if (update.getMessage().getDate() != null) {
                // convert seconds to millis
                exchange.getMessage().setHeader(TelegramConstants.MESSAGE_TIMESTAMP,
                        update.getMessage().getDate().getEpochSecond() * 1000);
            }
            populateCommand(exchange, update.getMessage());
        } else if (update.getChannelPost() != null) {
            exchange.getMessage().setBody(update.getChannelPost());

            if (update.getChannelPost().getChat() != null) {
                exchange.getMessage().setHeader(TelegramConstants.TELEGRAM_CHAT_ID, update.getChannelPost().getChat().getId());
            }
            if (update.getChannelPost().getDate() != null) {
                // convert seconds to millis
                exchange.getMessage().setHeader(TelegramConstants.MESSAGE_TIMESTAMP,
                        update.getChannelPost().getDate().getEpochSecond() * 1000);
            }
            populateCommand(exchange, update.getChannelPost());
        } else if (update.getCallbackQuery() != null) {
            IncomingCallbackQuery callbackQuery = update.getCallbackQuery();
            exchange.getMessage().setBody(callbackQuery);

            // the message with the button, which a callback query from an inline message does not have
            if (callbackQuery.getMessage() != null && callbackQuery.getMessage().getChat() != null) {
                exchange.getMessage().setHeader(TelegramConstants.TELEGRAM_CHAT_ID,
                        callbackQuery.getMessage().getChat().getId());
            }
        } else if (update.getIncomingInlineQuery() != null) {
            exchange.getMessage().setBody(update.getIncomingInlineQuery());
        } else if (update.getPreCheckoutQuery() != null) {
            exchange.getMessage().setBody(update.getPreCheckoutQuery());
        } else if (update.getShippingQuery() != null) {
            exchange.getMessage().setBody(update.getShippingQuery());
        } else if (update.getPurchasedPaidMedia() != null) {
            exchange.getMessage().setBody(update.getPurchasedPaidMedia());
        }

    }

    /**
     * Sets the bot command at the start of the message, such as /start, as a header.
     */
    private static void populateCommand(Exchange exchange, IncomingMessage message) {
        String text = message.getText();
        List<IncomingMessageEntity> entities = message.getEntities();
        if (text == null || entities == null) {
            return;
        }
        for (IncomingMessageEntity entity : entities) {
            // the offset and length count UTF-16 code units, as the indexes of a Java String do
            if ("bot_command".equals(entity.getType()) && entity.getOffset() != null && entity.getOffset() == 0
                    && entity.getLength() != null && entity.getLength() > 0 && entity.getLength() <= text.length()) {
                exchange.getMessage().setHeader(TelegramConstants.TELEGRAM_COMMAND, text.substring(0, entity.getLength()));
                return;
            }
        }
    }

}
