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
package org.apache.camel.component.telegram.service;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.telegram.TelegramException;
import org.apache.camel.component.telegram.TelegramMessage;
import org.apache.camel.component.telegram.TelegramService;
import org.apache.camel.component.telegram.model.EditMessageCaptionMessage;
import org.apache.camel.component.telegram.model.EditMessageDelete;
import org.apache.camel.component.telegram.model.EditMessageLiveLocationMessage;
import org.apache.camel.component.telegram.model.EditMessageMediaMessage;
import org.apache.camel.component.telegram.model.EditMessageReplyMarkupMessage;
import org.apache.camel.component.telegram.model.EditMessageTextMessage;
import org.apache.camel.component.telegram.model.MessageResult;
import org.apache.camel.component.telegram.model.MessageResultGameScores;
import org.apache.camel.component.telegram.model.MessageResultString;
import org.apache.camel.component.telegram.model.OutgoingAnswerInlineQuery;
import org.apache.camel.component.telegram.model.OutgoingAudioMessage;
import org.apache.camel.component.telegram.model.OutgoingCallbackQueryMessage;
import org.apache.camel.component.telegram.model.OutgoingDocumentMessage;
import org.apache.camel.component.telegram.model.OutgoingGameMessage;
import org.apache.camel.component.telegram.model.OutgoingGetGameHighScoresMessage;
import org.apache.camel.component.telegram.model.OutgoingPhotoMessage;
import org.apache.camel.component.telegram.model.OutgoingSetGameScoreMessage;
import org.apache.camel.component.telegram.model.OutgoingStickerMessage;
import org.apache.camel.component.telegram.model.OutgoingTextMessage;
import org.apache.camel.component.telegram.model.OutgoingVideoMessage;
import org.apache.camel.component.telegram.model.SendChatActionMessage;
import org.apache.camel.component.telegram.model.SendLocationMessage;
import org.apache.camel.component.telegram.model.SendVenueMessage;
import org.apache.camel.component.telegram.model.StopMessageLiveLocationMessage;
import org.apache.camel.component.telegram.model.UpdateResult;
import org.apache.camel.component.telegram.model.WebhookResult;
import org.apache.camel.component.telegram.model.payments.AnswerPreCheckoutQueryMessage;
import org.apache.camel.component.telegram.model.payments.AnswerShippingQueryMessage;
import org.apache.camel.component.telegram.model.payments.CreateInvoiceLinkMessage;
import org.apache.camel.component.telegram.model.payments.EditUserStarSubscriptionMessage;
import org.apache.camel.component.telegram.model.payments.GetMyStarBalanceMessage;
import org.apache.camel.component.telegram.model.payments.GetStarTransactionsMessage;
import org.apache.camel.component.telegram.model.payments.MessageResultStarAmount;
import org.apache.camel.component.telegram.model.payments.MessageResultStarTransactions;
import org.apache.camel.component.telegram.model.payments.RefundStarPaymentMessage;
import org.apache.camel.component.telegram.model.payments.SendInvoiceMessage;
import org.apache.camel.util.URISupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Adapts the {@code RestBotAPI} to the {@code TelegramService} interface.
 */
public class TelegramServiceRestBotAPIAdapter implements TelegramService {
    private static final Logger LOG = LoggerFactory.getLogger(TelegramServiceRestBotAPIAdapter.class);

    private final TelegramHandlerRegistry handlerRegistry;
    private final HttpClient client;

    @Deprecated
    private final ObjectMapper mapper;
    private final String baseUri;

    public TelegramServiceRestBotAPIAdapter(HttpClient client, String telegramBaseUri,
                                            String authorizationToken, int bufferSize) {
        this.client = client;

        this.baseUri = telegramBaseUri + "/bot" + authorizationToken;
        this.mapper = JsonMapper.builderWithJackson2Defaults().build();
        final TelegramApiClient apiClient = new TelegramApiClient(client, mapper, baseUri, bufferSize);
        this.handlerRegistry = TelegramHandlerRegistry.builder(apiClient)
                // Media handlers (require custom addBody logic)
                .register(OutgoingPhotoMessage.class, new OutgoingPhotoMessageHandler(apiClient))
                .register(OutgoingAudioMessage.class, new OutgoingAudioMessageHandler(apiClient))
                .register(OutgoingVideoMessage.class, new OutgoingVideoMessageHandler(apiClient))
                .register(OutgoingDocumentMessage.class, new OutgoingDocumentMessageHandler(apiClient))
                .register(OutgoingStickerMessage.class, new OutgoingStickerMessageHandler(apiClient))
                // JSON handlers (simple JSON serialization)
                .register(OutgoingTextMessage.class, "sendMessage")
                .register(OutgoingGameMessage.class, "sendGame")
                .register(SendLocationMessage.class, "sendLocation")
                .register(EditMessageLiveLocationMessage.class, "editMessageLiveLocation")
                .register(StopMessageLiveLocationMessage.class, "stopMessageLiveLocation")
                .register(SendVenueMessage.class, "sendVenue")
                .register(EditMessageTextMessage.class, "editMessageText")
                .register(EditMessageCaptionMessage.class, "editMessageCaption")
                .register(EditMessageMediaMessage.class, "editMessageMedia")
                .register(EditMessageDelete.class, "deleteMessage")
                .register(EditMessageReplyMarkupMessage.class, "editMessageReplyMarkup")
                .register(OutgoingCallbackQueryMessage.class, "answerCallbackQuery")
                .register(OutgoingSetGameScoreMessage.class, "setGameScore")
                .register(OutgoingGetGameHighScoresMessage.class, "getGameHighScores", MessageResultGameScores.class)
                .register(OutgoingAnswerInlineQuery.class, "answerInlineQuery")
                .register(SendInvoiceMessage.class, "sendInvoice")
                .register(CreateInvoiceLinkMessage.class, "createInvoiceLink", MessageResultString.class)
                .register(AnswerPreCheckoutQueryMessage.class, "answerPreCheckoutQuery")
                .register(AnswerShippingQueryMessage.class, "answerShippingQuery")
                .register(SendChatActionMessage.class, "sendChatAction")
                .register(GetMyStarBalanceMessage.class, "getMyStarBalance", MessageResultStarAmount.class)
                .register(GetStarTransactionsMessage.class, "getStarTransactions", MessageResultStarTransactions.class)
                .register(RefundStarPaymentMessage.class, "refundStarPayment")
                .register(EditUserStarSubscriptionMessage.class, "editUserStarSubscription")
                .build();
    }

    @Override
    public UpdateResult getUpdates(Long offset, Integer limit, Integer timeoutSeconds) {
        Map<String, Object> parameters = new HashMap<>();
        if (offset != null) {
            parameters.put("offset", String.valueOf(offset));
        }
        if (limit != null) {
            parameters.put("limit", String.valueOf(limit));
        }
        if (timeoutSeconds != null) {
            parameters.put("timeout", String.valueOf(timeoutSeconds));
        }

        try {
            String uri = URISupport.appendParametersToURI(baseUri + "/getUpdates", parameters);

            final HttpRequest request = HttpRequest.newBuilder().uri(URI.create(uri)).GET().build();
            return sendSyncRequest(request, UpdateResult.class);
        } catch (URISyntaxException e) {
            throw new RuntimeException(e);
        }
    }

    <T> T sendSyncRequest(final HttpRequest request, Class<T> resultType) {
        final String description = describe(request.method(), request.uri());
        try {
            final HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

            int code = response.statusCode();
            if (code >= 200 && code < 300) {
                final String responseBody = response.body();
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Received body for {}: {}", description, responseBody);
                }
                return mapper.readValue(responseBody, resultType);
            } else {
                throw new TelegramException(
                        "Could not " + description + ": " + response.statusCode() + " " + response.body(),
                        response.statusCode(), response.body());
            }
        } catch (JacksonException e) {
            throw new RuntimeCamelException("Could not parse the response from " + description, e);
        } catch (IOException e) {
            throw new RuntimeCamelException("Could not request " + description, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeCamelException(e);
        }
    }

    /**
     * Describes a request to the Bot API in logs and exception messages by its HTTP method and the method of the Bot
     * API, such as {@code GET getUpdates}. The request URI is not used, as it contains the authorization token.
     */
    static String describe(String httpMethod, URI uri) {
        String path = uri.getPath();
        return httpMethod + " " + path.substring(path.lastIndexOf('/') + 1);
    }

    @Override
    public boolean setWebhook(String url) {
        return setWebhook(url, null);
    }

    @Override
    public boolean setWebhook(String url, String secretToken) {
        String uri = baseUri + "/setWebhook?url=" + URLEncoder.encode(url, StandardCharsets.UTF_8);
        if (secretToken != null) {
            uri += "&secret_token=" + URLEncoder.encode(secretToken, StandardCharsets.UTF_8);
        }

        final HttpRequest.Builder request = HttpRequest.newBuilder().uri(URI.create(uri)).GET();

        WebhookResult res = sendSyncRequest(request.build(), WebhookResult.class);
        return res.isOk() && res.isResult();
    }

    @Override
    public boolean removeWebhook() {
        final String uri = baseUri + "/deleteWebhook";

        final HttpRequest.Builder request = HttpRequest.newBuilder().uri(URI.create(uri)).GET();

        WebhookResult res = sendSyncRequest(request.build(), WebhookResult.class);
        return res.isOk() && res.isResult();
    }

    @Override
    public void sendMessage(Exchange exchange, AsyncCallback callback, TelegramMessage message) {
        @SuppressWarnings("unchecked")
        final TelegramMessageHandler<TelegramMessage> handler
                = (TelegramMessageHandler<TelegramMessage>) handlerRegistry.get(message.getClass());
        if (handler == null) {
            throw new IllegalArgumentException(
                    "Unsupported message type " + (message.getClass().getName()));
        }
        handler.sendMessage(exchange, callback, message);
    }

    static class OutgoingAudioMessageHandler extends OutgoingMessageHandler<OutgoingAudioMessage> {

        public OutgoingAudioMessageHandler(TelegramApiClient apiClient) {
            super(apiClient, apiClient.baseUri() + "/sendAudio", null, MessageResult.class);
        }

        @Override
        protected void addBody(TelegramBodyPublisher bodyPublisher, OutgoingAudioMessage message) {
            fillCommonMediaParts(bodyPublisher, message);
            buildMediaPart(bodyPublisher, "audio", message.getFilenameWithExtension(), message.getAudio());
            buildTextPart(bodyPublisher, "title", message.getTitle());
            buildTextPart(bodyPublisher, "duration", message.getDurationSeconds());
            buildTextPart(bodyPublisher, "performer", message.getPerformer());
            buildTextPart(bodyPublisher, "reply_markup", message.replyMarkupJson());
        }

    }

    static class OutgoingVideoMessageHandler extends OutgoingMessageHandler<OutgoingVideoMessage> {

        public OutgoingVideoMessageHandler(TelegramApiClient apiClient) {
            super(apiClient, apiClient.baseUri() + "/sendVideo", null, MessageResult.class);
        }

        @Override
        protected void addBody(TelegramBodyPublisher bodyPublisher, OutgoingVideoMessage message) {
            fillCommonMediaParts(bodyPublisher, message);
            buildMediaPart(bodyPublisher, "video", message.getFilenameWithExtension(), message.getVideo());
            buildTextPart(bodyPublisher, "caption", message.getCaption());
            buildTextPart(bodyPublisher, "duration", message.getDurationSeconds());
            buildTextPart(bodyPublisher, "width", message.getWidth());
            buildTextPart(bodyPublisher, "height", message.getHeight());
            buildTextPart(bodyPublisher, "reply_markup", message.replyMarkupJson());
        }
    }

    static class OutgoingDocumentMessageHandler extends OutgoingMessageHandler<OutgoingDocumentMessage> {

        public OutgoingDocumentMessageHandler(TelegramApiClient apiClient) {
            super(apiClient, apiClient.baseUri() + "/sendDocument", null, MessageResult.class);
        }

        @Override
        protected void addBody(TelegramBodyPublisher bodyPublisher, OutgoingDocumentMessage message) {
            fillCommonMediaParts(bodyPublisher, message);
            buildMediaPart(bodyPublisher, "document", message.getFilenameWithExtension(), message.getDocument());
            buildTextPart(bodyPublisher, "caption", message.getCaption());
            buildTextPart(bodyPublisher, "reply_markup", message.replyMarkupJson());
        }

    }

    static class OutgoingPhotoMessageHandler extends OutgoingMessageHandler<OutgoingPhotoMessage> {

        public OutgoingPhotoMessageHandler(TelegramApiClient apiClient) {
            super(apiClient, apiClient.baseUri() + "/sendPhoto", null, MessageResult.class);
        }

        @Override
        protected void addBody(TelegramBodyPublisher bodyPublisher, OutgoingPhotoMessage message) {
            fillCommonMediaParts(bodyPublisher, message);
            if (message.getPhotoUrl() != null) {
                // an HTTP URL or the file_id of a photo on the Telegram servers
                buildTextPart(bodyPublisher, "photo", message.getPhotoUrl());
            } else {
                buildMediaPart(bodyPublisher, "photo", message.getFilenameWithExtension(), message.getPhoto());
            }
            buildTextPart(bodyPublisher, "caption", message.getCaption());
            buildTextPart(bodyPublisher, "reply_markup", message.replyMarkupJson());
        }

    }

    static class OutgoingStickerMessageHandler extends OutgoingMessageHandler<OutgoingStickerMessage> {
        public OutgoingStickerMessageHandler(TelegramApiClient apiClient) {
            super(apiClient, apiClient.baseUri() + "/sendSticker", null, MessageResult.class);
        }

        @Override
        protected void addBody(TelegramBodyPublisher bodyPublisher, OutgoingStickerMessage message) {
            fillCommonMediaParts(bodyPublisher, message);
            if (message.getSticker() != null) {
                buildTextPart(bodyPublisher, "sticker", message.getSticker());
            } else {
                buildMediaPart(bodyPublisher, "sticker", message.getFilenameWithExtension(), message.getStickerImage());
            }
        }
    }

}
