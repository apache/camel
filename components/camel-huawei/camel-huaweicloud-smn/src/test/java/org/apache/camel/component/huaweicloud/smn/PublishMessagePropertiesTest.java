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
package org.apache.camel.component.huaweicloud.smn;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.huaweicloud.sdk.smn.v2.SmnClient;
import com.huaweicloud.sdk.smn.v2.model.PublishMessageRequest;
import com.huaweicloud.sdk.smn.v2.model.PublishMessageResponse;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.TypeConversionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.huaweicloud.smn.constants.SmnProperties;
import org.apache.camel.component.huaweicloud.smn.models.ClientConfigurations;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The TTL and the template tags exchange properties of other types than Integer and HashMap, and the creation of the
 * client by concurrent first messages.
 */
class PublishMessagePropertiesTest extends CamelTestSupport {

    TestConfiguration testConfiguration = new TestConfiguration();

    @BindToRegistry("smnClient")
    RecordingSmnClient client = new RecordingSmnClient();

    private String options(boolean withClient) {
        return "&accessKey=" + testConfiguration.getProperty("accessKey")
               + "&secretKey=" + testConfiguration.getProperty("secretKey")
               + "&projectId=" + testConfiguration.getProperty("projectId")
               + "&region=" + testConfiguration.getProperty("region")
               + (withClient ? "&smnClient=#smnClient" : "");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:text")
                        .setProperty(SmnProperties.NOTIFICATION_TOPIC_NAME, constant(testConfiguration.getProperty("topic")))
                        .to("hwcloud-smn:publishMessageService?operation=publishAsTextMessage" + options(true));

                from("direct:templated")
                        .setProperty(SmnProperties.NOTIFICATION_TOPIC_NAME, constant(testConfiguration.getProperty("topic")))
                        .setProperty(SmnProperties.TEMPLATE_NAME, constant("hello-template"))
                        .to("hwcloud-smn:publishMessageService?operation=publishAsTemplatedMessage" + options(true));

                from("direct:templatedNoName")
                        .setProperty(SmnProperties.NOTIFICATION_TOPIC_NAME, constant(testConfiguration.getProperty("topic")))
                        .to("hwcloud-smn:publishMessageService?operation=publishAsTemplatedMessage" + options(true));
            }
        };
    }

    @Test
    void ttlAsStringIsConverted() {
        template.send("direct:text", e -> {
            e.getMessage().setBody("Hello");
            e.setProperty(SmnProperties.NOTIFICATION_TTL, "60");
        });

        assertEquals("60", client.request.getBody().getTimeToLive());
    }

    @Test
    void ttlAsLongIsConverted() {
        template.send("direct:text", e -> {
            e.getMessage().setBody("Hello");
            e.setProperty(SmnProperties.NOTIFICATION_TTL, 120L);
        });

        assertEquals("120", client.request.getBody().getTimeToLive());
    }

    @Test
    void ttlNotANumberFails() {
        Exchange exchange = template.send("direct:text", e -> {
            e.getMessage().setBody("Hello");
            e.setProperty(SmnProperties.NOTIFICATION_TTL, "one hour");
        });

        assertInstanceOf(TypeConversionException.class, exchange.getException());
    }

    @Test
    void ttlDefaultsToOption() {
        template.sendBody("direct:text", "Hello");

        assertEquals("3600", client.request.getBody().getTimeToLive());
    }

    @Test
    void subjectNotAStringIsConverted() {
        template.send("direct:text", e -> {
            e.getMessage().setBody("Hello");
            e.setProperty(SmnProperties.NOTIFICATION_SUBJECT, new StringBuilder("Order shipped"));
        });

        assertEquals("Order shipped", client.request.getBody().getSubject());
    }

    @Test
    void operationNotAStringIsConverted() {
        template.send("direct:templated", e -> {
            e.getMessage().setBody("Hello");
            e.setProperty(SmnProperties.SMN_OPERATION, new StringBuilder("publishAsTextMessage"));
        });

        // the text operation sends no template name
        assertNull(client.request.getBody().getMessageTemplateName());
        assertEquals("Hello", client.request.getBody().getMessage());
    }

    @Test
    void templateNameNotAStringIsConverted() {
        template.send("direct:templatedNoName",
                e -> e.setProperty(SmnProperties.TEMPLATE_NAME, new StringBuilder("order-template")));

        assertEquals("order-template", client.request.getBody().getMessageTemplateName());
    }

    @Test
    void immutableMapOfTagsIsPublished() {
        template.send("direct:templated", e -> e.setProperty(SmnProperties.TEMPLATE_TAGS, Map.of("name", "reji")));

        assertEquals(Map.of("name", "reji"), client.request.getBody().getTags());
    }

    @Test
    void treeMapOfTagsIsPublished() {
        Map<String, String> tags = new TreeMap<>(Map.of("name", "reji", "phone", "1234567890"));

        template.send("direct:templated", e -> e.setProperty(SmnProperties.TEMPLATE_TAGS, tags));

        assertEquals(tags, client.request.getBody().getTags());
    }

    @Test
    void concurrentFirstMessagesCreateOneClient() throws Exception {
        SimpleNotificationEndpoint endpoint = context.getEndpoint(
                "hwcloud-smn:publishMessageService?operation=publishAsTextMessage&endpoint=https://smn.example.com"
                                                                  + options(false),
                SimpleNotificationEndpoint.class);
        AtomicInteger created = new AtomicInteger();
        CountDownLatch bothCreating = new CountDownLatch(2);
        SimpleNotificationProducer producer = new SimpleNotificationProducer(endpoint) {
            @Override
            SmnClient initializeClient(ClientConfigurations clientConfigurations) {
                created.incrementAndGet();
                bothCreating.countDown();
                try {
                    // without a guard the other first message creates a client meanwhile
                    bothCreating.await(2, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return new RecordingSmnClient();
            }
        };

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> first = executor.submit(() -> send(producer));
            Future<?> second = executor.submit(() -> send(producer));
            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertEquals(1, created.get());
    }

    private Void send(SimpleNotificationProducer producer) throws Exception {
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody("Hello");
        exchange.setProperty(SmnProperties.NOTIFICATION_TOPIC_NAME, testConfiguration.getProperty("topic"));
        producer.process(exchange);
        return null;
    }

    static final class RecordingSmnClient extends SmnClient {

        volatile PublishMessageRequest request;

        RecordingSmnClient() {
            super(null);
        }

        @Override
        public PublishMessageResponse publishMessage(PublishMessageRequest request) {
            this.request = request;
            return new PublishMessageResponse().withRequestId("request").withMessageId("message");
        }
    }
}
