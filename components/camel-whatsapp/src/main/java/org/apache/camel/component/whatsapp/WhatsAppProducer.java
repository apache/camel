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
package org.apache.camel.component.whatsapp;

import java.io.InputStream;
import java.io.Reader;

import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.StreamCache;
import org.apache.camel.component.whatsapp.model.BaseMessage;
import org.apache.camel.component.whatsapp.model.TextMessage;
import org.apache.camel.component.whatsapp.model.TextMessageRequest;
import org.apache.camel.support.DefaultAsyncProducer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A producer that sends messages to WhatsApp through the Business Cloud API.
 */
public class WhatsAppProducer extends DefaultAsyncProducer {
    private static final Logger LOG = LoggerFactory.getLogger(WhatsAppProducer.class);

    private WhatsAppEndpoint endpoint;

    public WhatsAppProducer(WhatsAppEndpoint endpoint) {
        super(endpoint);
        this.endpoint = endpoint;
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        Object rawBody = exchange.getIn().getBody();

        if (rawBody == null) {
            LOG.debug("Received exchange with empty body, skipping");
            callback.done(true);
            return true;
        }

        // Preserve structured requests and custom conversions to BaseMessage.
        // Never convert arbitrary objects to String using their toString().
        BaseMessage message = rawBody instanceof BaseMessage bm ? bm : null;

        boolean isText = rawBody instanceof CharSequence
                || rawBody instanceof byte[]
                || rawBody instanceof InputStream
                || rawBody instanceof Reader
                || rawBody instanceof StreamCache;

        if (message == null && !isText) {
            message = exchange.getIn().getBody(BaseMessage.class);

            if (message == null) {
                exchange.setException(new IllegalArgumentException(
                        "The body must be text content or a request of org.apache.camel.component.whatsapp.model, but was "
                                                                   + rawBody.getClass().getName()));
                callback.done(true);
                return true;
            }
        }

        if (message == null) {
            String body = exchange.getIn().getBody(String.class);

            if (body == null) {
                exchange.setException(new IllegalArgumentException(
                        "Cannot convert WhatsApp text body of type "
                                                                   + rawBody.getClass().getName() + " to String"));
                callback.done(true);
                return true;
            }

            if (body.isEmpty()) {
                exchange.setException(new IllegalArgumentException(
                        "WhatsApp plain-text message body must not be empty"));
                callback.done(true);
                return true;
            }

            String recipient = exchange.getIn().getHeader(
                    WhatsAppConstants.WHATSAPP_RECIPIENT_PHONE_NUMBER_ID, String.class);

            if (recipient == null || recipient.isBlank()) {
                recipient = endpoint.getConfiguration().getRecipient();
            }

            if (recipient == null || recipient.isBlank()) {
                exchange.setException(new IllegalArgumentException(
                        "WhatsApp recipient is required for plain-text messages; set the recipient endpoint option or "
                                                                   + "the CamelWhatsAppRecipientPhoneNumberId header"));
                callback.done(true);
                return true;
            }

            TextMessage text = new TextMessage();
            text.setBody(body);

            TextMessageRequest request = new TextMessageRequest();
            request.setTo(recipient);
            request.setText(text);

            message = request;
        }

        final WhatsAppService service = endpoint.getWhatsappService();

        LOG.debug("Message being sent is: {}", message);
        LOG.debug("Headers of message being sent are: {}", exchange.getIn().getHeaders());

        service.sendMessage(exchange, callback, message);
        return false;
    }
}
