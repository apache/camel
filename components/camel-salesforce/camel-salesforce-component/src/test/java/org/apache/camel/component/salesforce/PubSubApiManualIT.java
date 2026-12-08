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
package org.apache.camel.component.salesforce;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import com.google.protobuf.ByteString;
import com.salesforce.eventbus.protobuf.ProducerEvent;
import com.sforce.eventbus.CamelEventMessage__e;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericRecord;
import org.apache.avro.generic.GenericRecordBuilder;
import org.apache.avro.io.BinaryEncoder;
import org.apache.avro.io.EncoderFactory;
import org.apache.avro.specific.SpecificDatumWriter;
import org.apache.camel.Exchange;
import org.apache.camel.LoggingLevel;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.salesforce.internal.client.PubSubApiClient;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@Tag("standalone")
public class PubSubApiManualIT extends AbstractSalesforceTestBase {

    private final Logger LOG = LoggerFactory.getLogger(getClass());

    final Schema camelEventSchema = new Schema.Parser().parse(
            """
                    {
                        "type": "record",
                        "name": "CamelEventMessage__e",
                        "namespace": "com.sforce.eventbus",
                        "fields": [
                            {
                                "name": "CreatedDate",
                                "type": "long",
                                "doc": "CreatedDate:DateTime"
                            },
                            {
                                "name": "CreatedById",
                                "type": "string",
                                "doc": "CreatedBy:EntityId"
                            },
                            {
                                "name": "Message__c",
                                "type": [
                                    "null",
                                    "string"
                                ],
                                "doc": "Data:Text:00NDS00000mES97",
                                "default": null
                            }
                        ]
                    }
                    """);

    final Schema camelEvent2Schema = new Schema.Parser().parse(
            """
                    {
                        "type": "record",
                        "name": "CamelEventNote__e",
                        "namespace": "com.sforce.eventbus",
                        "fields": [
                            {
                                "name": "CreatedDate",
                                "type": "long",
                                "doc": "CreatedDate:DateTime"
                            },
                            {
                                "name": "CreatedById",
                                "type": "string",
                                "doc": "CreatedBy:EntityId"
                            },
                            {
                                "name": "Note__c",
                                "type": [
                                    "null",
                                    "string"
                                ],
                                "doc": "Data:Text:00NDS00000mZSIr",
                                "default": null
                            }
                        ]
                    }
                    """);

    private GenericRecord record() {
        return record("hello world");
    }

    @Test
    public void receiveEventsOverTime() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() throws Exception {
                // no repeatCount: events published before the subscription is live are lost
                from("timer:timer1?period=1000")
                        .setBody(exchange -> List.of(record()))
                        .to("salesforce:pubSubPublish:/event/CamelEventMessage__e");
            }
        });

        MockEndpoint mock = getMockEndpoint("mock:CamelTestTopic");
        mock.expectedMinimumMessageCount(3);
        mock.assertIsSatisfied(30000);
    }

    @Test
    public void canPublishAndReceivePojoEvents() throws InterruptedException {
        PojoEvent record = new PojoEvent();
        record.setMessage__c("hello world");
        record.setCreatedDate(System.currentTimeMillis() / 1000);
        record.setCreatedById("123");

        CamelEventMessage__e expectedRecord = new CamelEventMessage__e();
        expectedRecord.setMessageC(record.getMessage__c());
        expectedRecord.setCreatedDate(record.getCreatedDate());
        expectedRecord.setCreatedById(record.getCreatedById());

        MockEndpoint mock = getMockEndpoint("mock:CamelTestTopic");
        mock.expectedMinimumMessageCount(1);
        mock.message(0).body().isEqualTo(expectedRecord);

        publishUntilReceived("direct:publishCamelEventMessage", List.of(record), mock, 1);

        mock.assertIsSatisfied();
    }

    @Test
    public void canReceiveJsonEvent() throws InterruptedException {
        PojoEvent record = new PojoEvent();
        record.setMessage__c("hello world");
        record.setCreatedDate(System.currentTimeMillis() / 1000);
        record.setCreatedById("123");

        MockEndpoint mock = getMockEndpoint("mock:CamelTestTopicJson");
        mock.expectedMinimumMessageCount(1);

        publishUntilReceived("direct:publishCamelEventMessage", List.of(record), mock, 1);

        mock.assertIsSatisfied();
    }

    @Test
    public void canReceivePojoEvent() throws InterruptedException {
        PubSubPojoEvent record = new PubSubPojoEvent();
        record.setMessage__c("hello world");
        record.setCreatedDate(System.currentTimeMillis() / 1000);
        record.setCreatedById("123");

        MockEndpoint mock = getMockEndpoint("mock:CamelTestTopicPojo");
        mock.expectedMinimumMessageCount(1);
        mock.message(0).body().isEqualTo(record);

        publishUntilReceived("direct:publishCamelEventMessage", List.of(record), mock, 1);

        mock.assertIsSatisfied();
    }

    @Test
    public void canPublishJsonEvents() throws InterruptedException {
        String record = """
                {
                    "Message__c": "hello world",
                    "CreatedDate": 123,
                    "CreatedById": "123"
                }
                """;

        CamelEventMessage__e expectedRecord = new CamelEventMessage__e();
        expectedRecord.setMessageC("hello world");
        expectedRecord.setCreatedDate(123);
        expectedRecord.setCreatedById("123");

        MockEndpoint mock = getMockEndpoint("mock:CamelTestTopic");
        mock.expectedMinimumMessageCount(1);
        mock.message(0).body().isEqualTo(expectedRecord);

        publishUntilReceived("direct:publishCamelEventMessage", List.of(record), mock, 1);

        mock.assertIsSatisfied();
    }

    @Test
    public void canPublishProducerEvent() throws InterruptedException, IOException {
        CamelEventMessage__e record = new CamelEventMessage__e();
        record.setMessageC("hello world");
        record.setCreatedDate(123);
        record.setCreatedById("123");

        try (PubSubApiClient client = new PubSubApiClient(
                component.getSession(), new SalesforceLoginConfig(),
                "api.pubsub.salesforce.com", 7443, 0, 0, true)) {
            client.start();

            byte[] bytes;
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            BinaryEncoder encoder = EncoderFactory.get().directBinaryEncoder(buffer, null);
            final SpecificDatumWriter<CamelEventMessage__e> writer = new SpecificDatumWriter<>(CamelEventMessage__e.class);
            writer.write(record, encoder);
            bytes = buffer.toByteArray();

            ProducerEvent.newBuilder()
                    .setSchemaId(client.getTopicInfo("/event/CamelEventMessage__e").getSchemaId())
                    .setPayload(ByteString.copyFrom(bytes))
                    .build();

            MockEndpoint mock = getMockEndpoint("mock:CamelTestTopic");
            mock.expectedMinimumMessageCount(1);
            mock.message(0).body().isEqualTo(record);

            publishUntilReceived("direct:publishCamelEventMessage", List.of(record), mock, 1);

            mock.assertIsSatisfied();
        }
    }

    @Test
    public void canPublishAndReceiveGenericEvents() throws InterruptedException {
        final long createdDate = System.currentTimeMillis() / 1000;
        CamelEventMessage__e expectedRecord = new CamelEventMessage__e();
        expectedRecord.setMessageC("hello world");
        expectedRecord.setCreatedDate(createdDate);
        expectedRecord.setCreatedById("123");

        final GenericRecord record = new GenericRecordBuilder(camelEventSchema)
                .set("Message__c", "hello world")
                .set("CreatedDate", createdDate)
                .set("CreatedById", "123")
                .build();

        final GenericRecord record2 = new GenericRecordBuilder(camelEvent2Schema)
                .set("Note__c", "hello world2")
                .set("CreatedDate", record.get("CreatedDate"))
                .set("CreatedById", "123")
                .build();

        MockEndpoint mock = getMockEndpoint("mock:CamelTestTopic");
        mock.expectedMinimumMessageCount(1);
        mock.message(0).body().isEqualTo(expectedRecord);

        MockEndpoint mock2 = getMockEndpoint("mock:CamelTestTopicEventNote");
        mock2.expectedMinimumMessageCount(1);
        mock2.message(0).body().isEqualTo(record2);

        publishUntilReceived("direct:publishCamelEventMessage", List.of(record), mock, 1);
        publishUntilReceived("direct:publishCamelEventNote", List.of(record2), mock2, 1);

        mock.assertIsSatisfied();
        mock2.assertIsSatisfied();
    }

    @Test
    public void canPublishAndReceiveSpecificEvents() throws InterruptedException {
        CamelEventMessage__e record = new CamelEventMessage__e();
        record.setMessageC("hello world");
        record.setCreatedDate(System.currentTimeMillis() / 1000);
        record.setCreatedById("123");

        MockEndpoint mock = getMockEndpoint("mock:CamelTestTopic");
        mock.expectedMinimumMessageCount(1);
        mock.whenAnyExchangeReceived(exchange -> {
            LOG.debug(exchange.getIn().getBody().toString());
            LOG.debug(exchange.getIn().getBody().getClass().getName());
        });

        publishUntilReceived("direct:publishCamelEventMessage", List.of(record), mock, 1);

        mock.assertIsSatisfied();
    }

    @Test
    public void canPublishAndReceiveABatchOfEvents() throws InterruptedException {
        final GenericRecord record = new GenericRecordBuilder(camelEventSchema)
                .set("Message__c", "hello world")
                .set("CreatedDate", System.currentTimeMillis() / 1000)
                .set("CreatedById", "123")
                .build();

        MockEndpoint mock = getMockEndpoint("mock:CamelTestTopic");
        mock.expectedMinimumMessageCount(3);

        publishUntilReceived("direct:publishCamelEventMessage", List.of(record, record, record), mock, 3);
        mock.assertIsSatisfied();
    }

    @Test
    public void canSubscribeWithReplayId() throws Exception {
        final String suffix = UUID.randomUUID().toString();
        final String firstMessage = "first " + suffix;
        final String secondMessage = "second " + suffix;

        MockEndpoint mock = getMockEndpoint("mock:CamelTestTopic");

        // publish an event and take its replay id
        publishUntil("direct:publishCamelEventMessage", List.of(record(firstMessage)),
                () -> !withMessage(mock, firstMessage).isEmpty());
        final String replayId = withMessage(mock, firstMessage).get(0)
                .getIn().getHeader("CamelSalesforcePubSubReplayId", String.class);
        assertNotNull(replayId);
        LOG.debug("replayId: {}", replayId);

        // publish a second event, before the route with the replay id is started
        publishUntil("direct:publishCamelEventMessage", List.of(record(secondMessage)),
                () -> !withMessage(mock, secondMessage).isEmpty());

        context.getPropertiesComponent().addOverrideProperty("pubSubReplayId", replayId);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() throws Exception {
                from("salesforce:pubSubSubscribe:/event/CamelEventMessage__e" +
                     "?replayPreset=CUSTOM" +
                     "&pubSubReplayId=RAW({{pubSubReplayId}})")
                        .routeId("r.subscriberWithReplayId")
                        .to("mock:SubscriberWithReplayId");
            }
        });

        // the second event is replayed, the event of the replay id itself is not
        MockEndpoint replayMock = getMockEndpoint("mock:SubscriberWithReplayId");
        await().atMost(30, TimeUnit.SECONDS)
                .until(() -> !withMessage(replayMock, secondMessage).isEmpty());
        for (Exchange exchange : replayMock.getReceivedExchanges()) {
            assertNotEquals(replayId, exchange.getIn().getHeader("CamelSalesforcePubSubReplayId", String.class));
        }
    }

    private GenericRecord record(String message) {
        return new GenericRecordBuilder(camelEventSchema)
                .set("Message__c", message)
                .set("CreatedDate", System.currentTimeMillis() / 1000)
                .set("CreatedById", "123")
                .build();
    }

    private static List<Exchange> withMessage(MockEndpoint mock, String message) {
        return mock.getReceivedExchanges().stream()
                .filter(exchange -> message.equals(
                        String.valueOf(exchange.getIn().getBody(GenericRecord.class).get("Message__c"))))
                .toList();
    }

    @Test
    public void canHandleInvalidReplayIdExceptions() throws Exception {
        context.getPropertiesComponent().addOverrideProperty("invalidPubSubReplayId", getInvalidReplayId());

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() throws Exception {
                onException(InvalidReplayIdException.class)
                        .handled(true)
                        .to("mock:HandleInvalidReplayIdException");

                from("salesforce:pubSubSubscribe:/event/CamelEventMessage__e" +
                     "?replayPreset=CUSTOM" +
                     "&pubSubReplayId=RAW({{invalidPubSubReplayId}})" +
                     "&bridgeErrorHandler=true")
                        .routeId("r.subscriberWithInvalidReplayId")
                        .autoStartup(false)
                        .to("mock:SubscriberWithInvalidReplayId");
            }
        });

        MockEndpoint errorHandlerMock = getMockEndpoint("mock:HandleInvalidReplayIdException");
        errorHandlerMock.expectedMessageCount(1);

        MockEndpoint subscriberMock = getMockEndpoint("mock:SubscriberWithInvalidReplayId");
        subscriberMock.expectedMessageCount(0);

        context.getRouteController().startRoute("r.subscriberWithInvalidReplayId");
        final GenericRecord record = new GenericRecordBuilder(camelEventSchema)
                .set("Message__c", "hello world")
                .set("CreatedDate", System.currentTimeMillis() / 1000)
                .set("CreatedById", "123")
                .build();
        template.requestBody("direct:publishCamelEventMessage", List.of(record));

        errorHandlerMock.assertIsSatisfied();
        subscriberMock.assertIsSatisfied();
    }

    @Test
    public void fallsBackToLatestReplayId() throws Exception {
        context.getPropertiesComponent().addOverrideProperty("invalidPubSubReplayId", getInvalidReplayId());

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() throws Exception {
                from("salesforce:pubSubSubscribe:/event/CamelEventMessage__e" +
                     "?replayPreset=CUSTOM" +
                     "&pubSubReplayId=RAW({{invalidPubSubReplayId}})" +
                     "&fallbackToLatestReplayId=true")
                        .routeId("r.subscriberWithFallbackToLatestReplayId")
                        .to("mock:SubscriberWithFallbackToLatestReplayId");
            }
        });

        MockEndpoint mock = getMockEndpoint("mock:SubscriberWithFallbackToLatestReplayId");
        mock.expectedMinimumMessageCount(1);

        // events published before the subscriber has fallen back to LATEST are not delivered to it
        final GenericRecord record = new GenericRecordBuilder(camelEventSchema)
                .set("Message__c", "hello world")
                .set("CreatedDate", System.currentTimeMillis() / 1000)
                .set("CreatedById", "123")
                .build();
        publishUntilReceived("direct:publishCamelEventMessage", List.of(record), mock, 1);

        mock.assertIsSatisfied();
    }

    /**
     * Publishes the events again until the mock has received the given count. A subscription with the LATEST replay
     * preset only gets the events published once the server has set it up, and the server does not confirm that, so an
     * event published right after the route started can be lost.
     */
    private void publishUntilReceived(String uri, List<?> events, MockEndpoint mock, int count) {
        publishUntil(uri, events, () -> mock.getReceivedCounter() >= count);
    }

    private void publishUntil(String uri, List<?> events, BooleanSupplier received) {
        await().atMost(30, TimeUnit.SECONDS)
                .pollDelay(0, TimeUnit.SECONDS)
                .pollInterval(2, TimeUnit.SECONDS)
                .until(() -> {
                    if (received.getAsBoolean()) {
                        return true;
                    }
                    template.requestBody(uri, events);
                    return false;
                });
    }

    private String getInvalidReplayId() {
        // behind the scenes a replay id is just the index
        // of an event in a topic, hopefully creating a huge, random replay id
        // is enough to make it invalid
        long replayId = 100000000000L + new Random().nextLong(100000000000L);
        ByteBuffer buffer = ByteBuffer.allocate(Long.BYTES);
        buffer.putLong(replayId);
        return Base64.getEncoder().encodeToString(buffer.array());
    }

    @Override
    protected RouteBuilder doCreateRouteBuilder() throws Exception {
        return new RouteBuilder() {
            @Override
            public void configure() throws Exception {

                from("direct:publishCamelEventMessage")
                        .to("salesforce:pubSubPublish:/event/CamelEventMessage__e");

                from("direct:publishCamelEventNote")
                        .to("salesforce:pubSubPublish:/event/CamelEventNote__e");

                from("salesforce:pubSubSubscribe:/event/CamelEventMessage__e?pubSubBatchSize=10")
                        .routeId("org.apache.camel.component.salesforce.sub1")
                        .log(LoggingLevel.DEBUG, "${body}")
                        .to("mock:CamelTestTopic");

                from("salesforce:pubSubSubscribe:/event/CamelEventMessage__e" +
                     "?pubSubBatchSize=10" +
                     "&pubSubDeserializeType=JSON")
                        .routeId("org.apache.camel.component.salesforce.sub3")
                        .log(LoggingLevel.DEBUG, "${body}")
                        .to("mock:CamelTestTopicJson");

                from("salesforce:pubSubSubscribe:/event/CamelEventMessage__e" +
                     "?pubSubBatchSize=10" +
                     "&pubSubDeserializeType=POJO" +
                     "&pubSubPojoClass=org.apache.camel.component.salesforce.PubSubPojoEvent")
                        .routeId("org.apache.camel.component.salesforce.sub4")
                        .log(LoggingLevel.DEBUG, "${body}")
                        .to("mock:CamelTestTopicPojo");

                from("salesforce:pubSubSubscribe:/event/CamelEventNote__e?pubSubBatchSize=10")
                        .routeId("org.apache.camel.component.salesforce.sub2")
                        .log(LoggingLevel.DEBUG, "${body}")
                        .to("mock:CamelTestTopicEventNote");
            }
        };
    }

    public static class PojoEvent {
        private String Message__c;
        private long CreatedDate;
        private String CreatedById;

        @Override
        public String toString() {
            return "PojoEvent{" +
                   "Message__c='" + Message__c + '\'' +
                   ", CreatedDate=" + CreatedDate +
                   ", CreatedById='" + CreatedById + '\'' +
                   '}';
        }

        public String getMessage__c() {
            return Message__c;
        }

        public void setMessage__c(String message__c) {
            this.Message__c = message__c;
        }

        public long getCreatedDate() {
            return CreatedDate;
        }

        public void setCreatedDate(long createdDate) {
            this.CreatedDate = createdDate;
        }

        public String getCreatedById() {
            return CreatedById;
        }

        public void setCreatedById(String createdById) {
            this.CreatedById = createdById;
        }
    }
}
