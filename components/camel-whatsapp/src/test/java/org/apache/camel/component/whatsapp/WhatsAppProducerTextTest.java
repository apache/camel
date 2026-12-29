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

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.CamelContext;
import org.apache.camel.Converter;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.whatsapp.model.BaseMessage;
import org.apache.camel.component.whatsapp.model.TextMessage;
import org.apache.camel.component.whatsapp.model.TextMessageRequest;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WhatsAppProducerTextTest extends CamelTestSupport {

    private final AtomicReference<BaseMessage> lastMessage = new AtomicReference<>();
    private final AtomicInteger sendCount = new AtomicInteger();

    private final WhatsAppService recordingService = (exchange, callback, message) -> {
        lastMessage.set(message);
        sendCount.incrementAndGet();
        callback.done(false);
    };

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        WhatsAppComponent component = new WhatsAppComponent();
        component.setAuthorizationToken("test-token");
        context.addComponent("whatsapp", component);
        context.getTypeConverterRegistry().addTypeConverters(new CustomBodyConverter());
        return context;
    }

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("recordingWhatsAppService", recordingService);
    }

    @Test
    void sendsPlainTextToConfiguredRecipient() {
        template.requestBody("direct:configured", "Hello Camel");

        TextMessageRequest request = assertTextMessage("15550001111", "Hello Camel");
        assertThat(request.getMessagingProduct()).isEqualTo("whatsapp");
        assertThat(request.getType()).isEqualTo("text");
    }

    @Test
    void sendsPlainTextToHeaderRecipientWithoutEndpointOption() {
        template.requestBodyAndHeader("direct:headerOnly", "Hello from header",
                WhatsAppConstants.WHATSAPP_RECIPIENT_PHONE_NUMBER_ID, "15550002222");

        assertTextMessage("15550002222", "Hello from header");
    }

    @Test
    void recipientHeaderOverridesEndpointOption() {
        template.requestBodyAndHeader("direct:configured", "Override recipient",
                WhatsAppConstants.WHATSAPP_RECIPIENT_PHONE_NUMBER_ID, "15550003333");

        assertTextMessage("15550003333", "Override recipient");
    }

    @Test
    void blankHeaderFallsBackToEndpointOption() {
        template.requestBodyAndHeader("direct:configured", "Fallback recipient",
                WhatsAppConstants.WHATSAPP_RECIPIENT_PHONE_NUMBER_ID, " ");

        assertTextMessage("15550001111", "Fallback recipient");
    }

    @Test
    void convertsBytesToTextWhenRecipientIsConfigured() {
        template.requestBody("direct:configured",
                "Converted body".getBytes(StandardCharsets.UTF_8));

        assertTextMessage("15550001111", "Converted body");
    }

    @Test
    void convertsCharSequenceToTextWhenRecipientIsConfigured() {
        template.requestBody("direct:configured", new StringBuilder("StringBuilder body"));

        assertTextMessage("15550001111", "StringBuilder body");
    }

    @Test
    void convertsInputStreamToTextWhenRecipientIsConfigured() {
        ByteArrayInputStream input = new ByteArrayInputStream(
                "InputStream body".getBytes(StandardCharsets.UTF_8));

        template.requestBody("direct:configured", input);

        assertTextMessage("15550001111", "InputStream body");
    }

    @Test
    void convertsReaderToTextWhenRecipientIsConfigured() {
        template.requestBody("direct:configured", new StringReader("Reader body"));

        assertTextMessage("15550001111", "Reader body");
    }

    @Test
    void rejectsEmptyTextAndDoesNotSend() throws Exception {
        Exchange exchange = template.asyncSend("direct:configured",
                e -> e.getIn().setBody("")).get(10, TimeUnit.SECONDS);

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be empty");
        assertThat(sendCount.get()).isZero();
        assertThat(lastMessage.get()).isNull();
    }

    @Test
    void rejectsMapBodyAndDoesNotSend() throws Exception {
        Exchange exchange = template.asyncSend("direct:configured",
                e -> e.getIn().setBody(Map.of("key", "value")))
                .get(10, TimeUnit.SECONDS);

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("body must be text content");
        assertThat(sendCount.get()).isZero();
        assertThat(lastMessage.get()).isNull();
    }

    @Test
    void rejectsUnrelatedPojoAndDoesNotSend() throws Exception {
        Exchange exchange = template.asyncSend("direct:configured",
                e -> e.getIn().setBody(new Object()))
                .get(10, TimeUnit.SECONDS);

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("java.lang.Object");
        assertThat(sendCount.get()).isZero();
        assertThat(lastMessage.get()).isNull();
    }

    @Test
    void convertsCustomPojoToStructuredMessage() {
        CustomBody body = new CustomBody("15550006666", "Converted custom POJO");

        template.requestBodyAndHeader("direct:configured", body,
                WhatsAppConstants.WHATSAPP_RECIPIENT_PHONE_NUMBER_ID, "15550007777");

        assertTextMessage("15550006666", "Converted custom POJO");
    }

    @Test
    void failsClearlyWithoutRecipientAndDoesNotSend() throws Exception {
        Exchange exchange = template.asyncSend("direct:headerOnly",
                e -> e.getIn().setBody("Hello"))
                .get(10, TimeUnit.SECONDS);

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("recipient endpoint option")
                .hasMessageContaining(
                        WhatsAppConstants.WHATSAPP_RECIPIENT_PHONE_NUMBER_ID);
        assertThat(sendCount.get()).isZero();
        assertThat(lastMessage.get()).isNull();
    }

    @Test
    void nullBodyDoesNotSend() throws Exception {
        Exchange exchange = template.asyncSend("direct:configured",
                e -> e.getIn().setBody(null))
                .get(10, TimeUnit.SECONDS);

        assertThat(exchange.getException()).isNull();
        assertThat(sendCount.get()).isZero();
        assertThat(lastMessage.get()).isNull();
    }

    @Test
    void preservesStructuredMessageAndItsRecipient() {
        TextMessageRequest existing = new TextMessageRequest();
        existing.setTo("15550004444");

        TextMessage text = new TextMessage();
        text.setBody("Existing request");
        existing.setText(text);

        template.requestBodyAndHeader("direct:configured", existing,
                WhatsAppConstants.WHATSAPP_RECIPIENT_PHONE_NUMBER_ID,
                "15550005555");

        assertThat(lastMessage.get()).isSameAs(existing);
        assertThat(existing.getTo()).isEqualTo("15550004444");
        assertThat(existing.getText().getBody()).isEqualTo("Existing request");
        assertThat(sendCount.get()).isEqualTo(1);
    }

    private TextMessageRequest assertTextMessage(String recipient, String text) {
        assertThat(sendCount.get()).isEqualTo(1);
        assertThat(lastMessage.get()).isInstanceOf(TextMessageRequest.class);

        TextMessageRequest request = (TextMessageRequest) lastMessage.get();

        assertThat(request.getTo()).isEqualTo(recipient);
        assertThat(request.getText()).isNotNull();
        assertThat(request.getText().getBody()).isEqualTo(text);

        return request;
    }

    @Converter
    public static final class CustomBodyConverter {

        @Converter
        public BaseMessage toBaseMessage(CustomBody body) {
            TextMessage text = new TextMessage();
            text.setBody(body.text());

            TextMessageRequest request = new TextMessageRequest();
            request.setTo(body.recipient());
            request.setText(text);
            return request;
        }
    }

    public record CustomBody(String recipient, String text) {
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:configured")
                        .to("whatsapp:123?recipient=15550001111&whatsappService=#recordingWhatsAppService");

                from("direct:headerOnly")
                        .to("whatsapp:123?whatsappService=#recordingWhatsAppService");
            }
        };
    }
}
