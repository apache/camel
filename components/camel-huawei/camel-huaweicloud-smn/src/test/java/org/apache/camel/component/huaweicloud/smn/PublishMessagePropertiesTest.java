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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The TTL and the template tags exchange properties of other types than Integer and HashMap, the subject, and the
 * creation of the client when the producer starts.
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
    void noSubjectSendsNone() {
        template.sendBody("direct:text", "Hello");

        assertNull(client.request.getBody().getSubject());
    }

    @Test
    void clientCreatedOnceAtStart() throws Exception {
        SimpleNotificationEndpoint endpoint = context.getEndpoint(
                "hwcloud-smn:publishMessageService?operation=publishAsTextMessage&endpoint=https://smn.example.com"
                                                                  + options(false),
                SimpleNotificationEndpoint.class);
        AtomicInteger created = new AtomicInteger();
        RecordingSmnClient created1 = new RecordingSmnClient();
        SimpleNotificationProducer producer = new SimpleNotificationProducer(endpoint) {
            @Override
            SmnClient initializeClient(ClientConfigurations clientConfigurations) {
                created.incrementAndGet();
                return created1;
            }
        };

        producer.start();
        try {
            assertEquals(1, created.get());
            send(producer);
            send(producer);
        } finally {
            producer.stop();
        }

        assertEquals(1, created.get());
        assertEquals("Hello", created1.request.getBody().getMessage());
    }

    @Test
    void noCredentialsFailsAtStart() {
        SimpleNotificationEndpoint endpoint = context.getEndpoint(
                "hwcloud-smn:publishMessageService?operation=publishAsTextMessage&projectId="
                                                                  + testConfiguration.getProperty("projectId")
                                                                  + "&region=" + testConfiguration.getProperty("region"),
                SimpleNotificationEndpoint.class);
        SimpleNotificationProducer producer = new SimpleNotificationProducer(endpoint);

        Exception e = assertThrows(Exception.class, producer::start);
        assertTrue(hasCause(e, IllegalArgumentException.class), "expected an IllegalArgumentException, got: " + e);
    }

    @Test
    void unknownRegionFailsAtStart() {
        SimpleNotificationEndpoint endpoint = context.getEndpoint(
                "hwcloud-smn:publishMessageService?operation=publishAsTextMessage&accessKey=ak&secretKey=sk&projectId="
                                                                  + testConfiguration.getProperty("projectId")
                                                                  + "&region=no-such-region",
                SimpleNotificationEndpoint.class);
        SimpleNotificationProducer producer = new SimpleNotificationProducer(endpoint);

        Exception e = assertThrows(Exception.class, producer::start);
        assertTrue(hasCause(e, IllegalArgumentException.class), "expected an IllegalArgumentException, got: " + e);
    }

    @Test
    void routeWithoutCredentialsFailsAtStartup() throws Exception {
        RouteBuilder routes = new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:noCredentials").routeId("noCredentials")
                        .to("hwcloud-smn:publishMessageService?operation=publishAsTextMessage&projectId="
                            + testConfiguration.getProperty("projectId") + "&region="
                            + testConfiguration.getProperty("region"));
            }
        };

        Exception e = assertThrows(Exception.class, () -> context.addRoutes(routes));
        assertTrue(hasCause(e, IllegalArgumentException.class), "expected an IllegalArgumentException, got: " + e);
    }

    private static boolean hasCause(Throwable e, Class<? extends Throwable> type) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (type.isInstance(t)) {
                return true;
            }
        }
        return false;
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
