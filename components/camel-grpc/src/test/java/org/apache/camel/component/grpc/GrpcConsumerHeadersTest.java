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
package org.apache.camel.component.grpc;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import io.grpc.InternalMetadata;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.stub.MetadataUtils;
import io.grpc.stub.StreamObserver;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.Registry;
import org.apache.camel.support.DefaultHeaderFilterStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class GrpcConsumerHeadersTest extends GrpcTestSupport {

    private final List<ManagedChannel> channels = new ArrayList<>();

    @AfterEach
    public void stopGrpcChannels() throws Exception {
        for (ManagedChannel channel : channels) {
            channel.shutdown().awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Override
    protected void bindToRegistry(Registry registry) {
        DefaultHeaderFilterStrategy customFilter = new DefaultHeaderFilterStrategy();
        customFilter.getInFilter().add("x-secret");
        registry.bind("customFilter", customFilter);
    }

    @Test
    public void testMetadataSetAsHeaders() throws Exception {
        Metadata metadata = new Metadata();
        metadata.put(asciiKey("x-request-id"), "abc");
        metadata.put(asciiKey("x-tag"), "a");
        metadata.put(asciiKey("x-tag"), "b");
        metadata.put(Metadata.Key.of("trace-bin", Metadata.BINARY_BYTE_MARSHALLER), new byte[] { 0, 1, (byte) 255 });

        MockEndpoint mock = getMockEndpoint("mock:unary");
        mock.expectedMessageCount(1);
        mock.expectedHeaderReceived("x-request-id", "abc");
        mock.expectedHeaderReceived(GrpcConstants.GRPC_METHOD_NAME_HEADER, "pingSyncSync");

        blockingStub("grpc-unary", metadata).pingSyncSync(pingRequest());

        mock.assertIsSatisfied();
        Message message = mock.getReceivedExchanges().get(0).getIn();
        assertEquals(List.of("a", "b"), message.getHeader("x-tag"));
        assertArrayEquals(new byte[] { 0, 1, (byte) 255 }, message.getHeader("trace-bin", byte[].class));
    }

    @Test
    public void testFilteredMetadataNotSetAsHeaders() throws Exception {
        Metadata metadata = new Metadata();
        metadata.put(asciiKey("camelgrpcmethodname"), "evil");
        metadata.put(asciiKey("camelfilename"), "/etc/passwd");
        metadata.put(asciiKey("jwt"), "token");
        metadata.put(asciiKey("authorization"), "Bearer token");
        metadata.put(asciiKey("x-request-id"), "abc");

        MockEndpoint mock = getMockEndpoint("mock:unary");
        mock.expectedMessageCount(1);
        mock.expectedHeaderReceived(GrpcConstants.GRPC_METHOD_NAME_HEADER, "pingSyncSync");
        mock.expectedHeaderReceived("x-request-id", "abc");
        mock.message(0).header(Exchange.FILE_NAME).isNull();
        mock.message(0).header("jwt").isNull();
        mock.message(0).header("authorization").isNull();

        blockingStub("grpc-unary", metadata).pingSyncSync(pingRequest());

        mock.assertIsSatisfied();
    }

    @Test
    public void testInvalidMetadataNameNotSetAsHeader() throws Exception {
        // Metadata.Key does not allow the name, but a client of another language can send it. InternalMetadata is an
        // @Internal API of grpc-java, so a grpc upgrade can change it: then build the invalid key another way
        Metadata metadata = InternalMetadata.newMetadata("x~y".getBytes(StandardCharsets.US_ASCII),
                "value".getBytes(StandardCharsets.US_ASCII));
        metadata.put(asciiKey("x-request-id"), "abc");

        MockEndpoint mock = getMockEndpoint("mock:unary");
        mock.expectedMessageCount(1);
        mock.expectedHeaderReceived("x-request-id", "abc");
        mock.message(0).header("x~y").isNull();

        blockingStub("grpc-unary", metadata).pingSyncSync(pingRequest());

        mock.assertIsSatisfied();
    }

    @Test
    public void testStreamingCallMetadataSetAsHeaders() throws Exception {
        Metadata metadata = new Metadata();
        metadata.put(asciiKey("x-request-id"), "abc");

        MockEndpoint mock = getMockEndpoint("mock:propagation");
        mock.expectedMessageCount(1);
        mock.expectedHeaderReceived("x-request-id", "abc");

        PingPongGrpc.PingPongStub stub = PingPongGrpc.newStub(channel("grpc-propagation"))
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(metadata));
        StreamObserver<PingRequest> requestObserver = stub.pingAsyncSync(new StreamObserver<>() {
            @Override
            public void onNext(PongResponse value) {
            }

            @Override
            public void onError(Throwable t) {
            }

            @Override
            public void onCompleted() {
            }
        });
        requestObserver.onNext(pingRequest());
        requestObserver.onCompleted();

        mock.assertIsSatisfied();
    }

    @Test
    public void testCustomHeaderFilterStrategy() throws Exception {
        Metadata metadata = new Metadata();
        metadata.put(asciiKey("x-secret"), "secret");
        metadata.put(asciiKey("x-request-id"), "abc");

        MockEndpoint mock = getMockEndpoint("mock:custom");
        mock.expectedMessageCount(1);
        mock.expectedHeaderReceived("x-request-id", "abc");
        mock.message(0).header("x-secret").isNull();

        blockingStub("grpc-custom", metadata).pingSyncSync(pingRequest());

        mock.assertIsSatisfied();
    }

    private static Metadata.Key<String> asciiKey(String name) {
        return Metadata.Key.of(name, Metadata.ASCII_STRING_MARSHALLER);
    }

    private static PingRequest pingRequest() {
        return PingRequest.newBuilder().setPingName("PING").setPingId(1).build();
    }

    private ManagedChannel channel(String routeId) {
        ManagedChannel channel = ManagedChannelBuilder.forAddress("localhost", getRoutePort(routeId)).usePlaintext().build();
        channels.add(channel);
        return channel;
    }

    private PingPongGrpc.PingPongBlockingStub blockingStub(String routeId, Metadata metadata) {
        return PingPongGrpc.newBlockingStub(channel(routeId))
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(metadata));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                PongResponse pong = PongResponse.newBuilder().setPongName("PONG").build();

                from("grpc://localhost:0/org.apache.camel.component.grpc.PingPong?synchronous=true")
                        .routeId("grpc-unary")
                        .to("mock:unary")
                        .setBody(constant(pong));

                from("grpc://localhost:0/org.apache.camel.component.grpc.PingPong?consumerStrategy=PROPAGATION")
                        .routeId("grpc-propagation")
                        .to("mock:propagation")
                        .setBody(constant(pong));

                from("grpc://localhost:0/org.apache.camel.component.grpc.PingPong?synchronous=true"
                     + "&headerFilterStrategy=#customFilter")
                        .routeId("grpc-custom")
                        .to("mock:custom")
                        .setBody(constant(pong));
            }
        };
    }
}
