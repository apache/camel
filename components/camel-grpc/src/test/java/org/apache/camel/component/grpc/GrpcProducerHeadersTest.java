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

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.ForwardingClientCall.SimpleForwardingClientCall;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.ServerCall;
import io.grpc.ServerCall.Listener;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.stub.StreamObserver;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.Registry;
import org.apache.camel.support.DefaultHeaderFilterStrategy;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class GrpcProducerHeadersTest extends CamelTestSupport {

    private static final Metadata.Key<String> REQUEST_ID_KEY
            = Metadata.Key.of("x-request-id", Metadata.ASCII_STRING_MARSHALLER);

    private final AtomicReference<Metadata> receivedMetadata = new AtomicReference<>();
    private final AtomicReference<Metadata> sentMetadata = new AtomicReference<>();
    private Server grpcServer;

    @Override
    protected void setupResources() throws Exception {
        ServerInterceptor capturing = new ServerInterceptor() {
            @Override
            public <ReqT, RespT> Listener<ReqT> interceptCall(
                    ServerCall<ReqT, RespT> call, Metadata headers, ServerCallHandler<ReqT, RespT> next) {
                receivedMetadata.set(headers);
                return next.startCall(call, headers);
            }
        };
        grpcServer = ServerBuilder.forPort(0).addService(ServerInterceptors.intercept(new PingPongImpl(), capturing)).build()
                .start();
    }

    @Override
    protected void cleanupResources() throws Exception {
        if (grpcServer != null) {
            grpcServer.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Override
    protected void bindToRegistry(Registry registry) {
        DefaultHeaderFilterStrategy customFilter = new DefaultHeaderFilterStrategy();
        customFilter.getOutFilter().add("x-secret");
        registry.bind("customFilter", customFilter);
        // the gRPC Java server removes the host metadata, so the producer side of the call is checked
        ClientInterceptor capturing = new ClientInterceptor() {
            @Override
            public <ReqT, RespT> ClientCall<ReqT, RespT> interceptCall(
                    MethodDescriptor<ReqT, RespT> method, CallOptions callOptions, Channel next) {
                return new SimpleForwardingClientCall<>(next.newCall(method, callOptions)) {
                    @Override
                    public void start(Listener<RespT> responseListener, Metadata headers) {
                        sentMetadata.set(headers);
                        super.start(responseListener, headers);
                    }
                };
            }
        };
        registry.bind("capturing", capturing);
    }

    @Test
    public void testHeadersSentAsMetadata() {
        assertHeadersSentAsMetadata("direct:sync");
    }

    @Test
    public void testAsyncHeadersSentAsMetadata() {
        assertHeadersSentAsMetadata("direct:async");
    }

    private void assertHeadersSentAsMetadata(String uri) {
        template.requestBodyAndHeaders(uri, pingRequest(),
                Map.of("x-request-id", "abc", "X-Count", 5, "Trace-Bin", new byte[] { 0, 1, (byte) 255 }));

        Metadata metadata = receivedMetadata.get();
        assertEquals("abc", metadata.get(REQUEST_ID_KEY));
        assertEquals("5", metadata.get(Metadata.Key.of("x-count", Metadata.ASCII_STRING_MARSHALLER)));
        assertArrayEquals(new byte[] { 0, 1, (byte) 255 },
                metadata.get(Metadata.Key.of("trace-bin", Metadata.BINARY_BYTE_MARSHALLER)));
    }

    @Test
    public void testMultipleValues() {
        template.requestBodyAndHeader("direct:sync", pingRequest(), "x-tag", List.of("a", "b"));

        assertIterableEquals(List.of("a", "b"),
                receivedMetadata.get().getAll(Metadata.Key.of("x-tag", Metadata.ASCII_STRING_MARSHALLER)));
    }

    @Test
    public void testFilteredHeadersNotSent() {
        Object reply = template.requestBodyAndHeaders("direct:sync", pingRequest(),
                Map.of("CamelFoo", "foo", "Authorization", "Bearer secret", "jwt", "secret", "Connection", "keep-alive",
                        "Transfer-Encoding", "chunked", "my header", "value", "x-request-id", "abc"));

        assertInstanceOf(PongResponse.class, reply);
        Set<String> names = receivedMetadata.get().keys();
        assertTrue(names.contains("x-request-id"));
        for (String name : List.of("camelfoo", "authorization", "jwt", "connection", "transfer-encoding")) {
            assertFalse(names.contains(name), name);
        }
    }

    @Test
    public void testHostHeaderNotSent() {
        template.requestBodyAndHeaders("direct:sync", pingRequest(),
                Map.of("Host", "camel.example.com", "x-request-id", "abc"));

        Set<String> names = sentMetadata.get().keys();
        assertTrue(names.contains("x-request-id"));
        assertFalse(names.contains("host"));
    }

    @Test
    public void testCustomHeaderFilterStrategy() {
        template.requestBodyAndHeaders("direct:custom", pingRequest(), Map.of("x-secret", "secret", "x-request-id", "abc"));

        Set<String> names = receivedMetadata.get().keys();
        assertTrue(names.contains("x-request-id"));
        assertFalse(names.contains("x-secret"));
    }

    @Test
    public void testStreamingSendsHeadersOfFirstExchange() throws Exception {
        MockEndpoint replies = getMockEndpoint("mock:streaming-replies");
        replies.expectedMessageCount(2);

        template.sendBodyAndHeader("direct:streaming", pingRequest(), "x-request-id", "first");
        template.sendBodyAndHeader("direct:streaming", pingRequest(), "x-request-id", "second");

        replies.assertIsSatisfied();
        assertIterableEquals(List.of("first"), receivedMetadata.get().getAll(REQUEST_ID_KEY));
    }

    private static PingRequest pingRequest() {
        return PingRequest.newBuilder().setPingName("PING").setPingId(1).build();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                String uri = "grpc://localhost:" + grpcServer.getPort() + "/org.apache.camel.component.grpc.PingPong";
                from("direct:sync").to(uri + "?method=pingSyncSync&synchronous=true");
                from("direct:async").to(uri + "?method=pingSyncSync");
                from("direct:custom").to(uri + "?method=pingSyncSync&synchronous=true&headerFilterStrategy=#customFilter");
                from("direct:streaming")
                        .to(uri + "?method=pingAsyncAsync&producerStrategy=STREAMING&streamRepliesTo=mock:streaming-replies");
            }
        };
    }

    static class PingPongImpl extends PingPongGrpc.PingPongImplBase {

        @Override
        public void pingSyncSync(PingRequest request, StreamObserver<PongResponse> responseObserver) {
            responseObserver.onNext(PongResponse.newBuilder().setPongName(request.getPingName() + "PONG").build());
            responseObserver.onCompleted();
        }

        @Override
        public StreamObserver<PingRequest> pingAsyncAsync(StreamObserver<PongResponse> responseObserver) {
            return new StreamObserver<>() {
                @Override
                public void onNext(PingRequest request) {
                    responseObserver.onNext(PongResponse.newBuilder().setPongName(request.getPingName() + "PONG").build());
                }

                @Override
                public void onError(Throwable t) {
                }

                @Override
                public void onCompleted() {
                    responseObserver.onCompleted();
                }
            };
        }
    }
}
