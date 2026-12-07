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

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.google.protobuf.ByteString;
import com.salesforce.eventbus.protobuf.ProducerEvent;
import com.salesforce.eventbus.protobuf.PubSubGrpc;
import com.salesforce.eventbus.protobuf.PublishRequest;
import com.salesforce.eventbus.protobuf.PublishResponse;
import com.salesforce.eventbus.protobuf.PublishResult;
import com.salesforce.eventbus.protobuf.SchemaInfo;
import com.salesforce.eventbus.protobuf.SchemaRequest;
import com.salesforce.eventbus.protobuf.TopicInfo;
import com.salesforce.eventbus.protobuf.TopicRequest;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.stub.StreamObserver;
import org.apache.avro.Schema;
import org.apache.avro.SchemaBuilder;
import org.apache.avro.generic.GenericDatumReader;
import org.apache.avro.generic.GenericRecord;
import org.apache.avro.io.DecoderFactory;
import org.apache.avro.specific.SpecificRecord;
import org.apache.avro.specific.SpecificRecordBase;
import org.apache.camel.component.salesforce.internal.SalesforceSession;
import org.apache.camel.component.salesforce.internal.client.PubSubApiClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class PubSubApiPublishTest {

    private static final String SCHEMA_ID = "schema-1";

    // named after the classes, like the schema of a generated class, so Avro can resolve them by name
    private static final Schema PLAIN_SCHEMA = schema("PlainSpecificEvent");
    private static final Schema GENERATED_SCHEMA = schema("GeneratedEvent");

    private final PublishServer server = new PublishServer();
    private Server grpcServer;
    private PubSubApiClient client;

    private static Schema schema(String name) {
        return SchemaBuilder.record(name)
                .namespace(PubSubApiPublishTest.class.getName())
                .fields()
                .requiredString("Message__c")
                .name("Color__c").type().enumeration("Color").namespace(PubSubApiPublishTest.class.getName())
                .symbols("RED", "GREEN").noDefault()
                .endRecord();
    }

    @BeforeEach
    public void startServer() throws IOException {
        grpcServer = ServerBuilder.forPort(0).addService(server).build().start();

        SalesforceSession session = mock(SalesforceSession.class);
        when(session.getAccessToken()).thenReturn("faketoken");
        when(session.getInstanceUrl()).thenReturn("https://myinstance");
        when(session.getOrgId()).thenReturn("00D123123123");

        client = new PubSubApiClient(
                session, new SalesforceLoginConfig(), "localhost", grpcServer.getPort(), 1000, 10000, true);
        client.setUsePlainTextConnection(true);
        client.start();
    }

    @AfterEach
    public void stopServer() throws IOException {
        if (client != null) {
            client.close();
        }
        if (grpcServer != null) {
            grpcServer.shutdownNow();
        }
    }

    @Test
    public void publishesSpecificRecord() throws IOException {
        PlainSpecificEvent event = new PlainSpecificEvent();
        event.put(0, "hello");
        event.put(1, Color.GREEN);

        publishAndAssert(event, "hello", "GREEN");
    }

    @Test
    public void publishesGeneratedEventClass() throws IOException {
        GeneratedEvent event = new GeneratedEvent();
        event.put(0, "hello");
        event.put(1, Color.RED);

        publishAndAssert(event, "hello", "RED");
    }

    private void publishAndAssert(SpecificRecord event, String message, String color) throws IOException {
        server.schema = event.getSchema();
        client.publishMessage("/event/PublishEvent__e", List.of(event));

        assertEquals(1, server.events.size());
        ProducerEvent published = server.events.get(0);
        assertEquals(SCHEMA_ID, published.getSchemaId());
        GenericRecord record = new GenericDatumReader<GenericRecord>(server.schema)
                .read(null, DecoderFactory.get().binaryDecoder(published.getPayload().toByteArray(), null));
        assertEquals(message, record.get("Message__c").toString());
        assertEquals(color, record.get("Color__c").toString());
    }

    public enum Color {
        RED,
        GREEN
    }

    /**
     * A {@link SpecificRecord} that is not a {@link GenericRecord}.
     */
    public static class PlainSpecificEvent implements SpecificRecord {
        private CharSequence message;
        private Color color;

        @Override
        public void put(int i, Object v) {
            switch (i) {
                case 0 -> message = (CharSequence) v;
                case 1 -> color = (Color) v;
                default -> throw new IndexOutOfBoundsException(i);
            }
        }

        @Override
        public Object get(int i) {
            return switch (i) {
                case 0 -> message;
                case 1 -> color;
                default -> throw new IndexOutOfBoundsException(i);
            };
        }

        @Override
        public Schema getSchema() {
            return PLAIN_SCHEMA;
        }
    }

    /**
     * Like a class generated by the Avro compiler.
     */
    public static class GeneratedEvent extends SpecificRecordBase {
        private CharSequence message;
        private Color color;

        @Override
        public void put(int i, Object v) {
            switch (i) {
                case 0 -> message = (CharSequence) v;
                case 1 -> color = (Color) v;
                default -> throw new IndexOutOfBoundsException(i);
            }
        }

        @Override
        public Object get(int i) {
            return switch (i) {
                case 0 -> message;
                case 1 -> color;
                default -> throw new IndexOutOfBoundsException(i);
            };
        }

        @Override
        public Schema getSchema() {
            return GENERATED_SCHEMA;
        }
    }

    private static class PublishServer extends PubSubGrpc.PubSubImplBase {
        private final List<ProducerEvent> events = new CopyOnWriteArrayList<>();
        private volatile Schema schema;

        @Override
        public void getTopic(TopicRequest request, StreamObserver<TopicInfo> observer) {
            observer.onNext(TopicInfo.newBuilder()
                    .setTopicName(request.getTopicName())
                    .setSchemaId(SCHEMA_ID)
                    .setCanPublish(true)
                    .build());
            observer.onCompleted();
        }

        @Override
        public void getSchema(SchemaRequest request, StreamObserver<SchemaInfo> observer) {
            observer.onNext(SchemaInfo.newBuilder()
                    .setSchemaId(request.getSchemaId())
                    .setSchemaJson(schema.toString())
                    .build());
            observer.onCompleted();
        }

        @Override
        public void publish(PublishRequest request, StreamObserver<PublishResponse> observer) {
            events.addAll(request.getEventsList());
            PublishResponse.Builder response = PublishResponse.newBuilder().setSchemaId(SCHEMA_ID);
            for (int i = 0; i < request.getEventsCount(); i++) {
                response.addResults(PublishResult.newBuilder().setReplayId(ByteString.copyFromUtf8("r" + i)));
            }
            observer.onNext(response.build());
            observer.onCompleted();
        }
    }
}
