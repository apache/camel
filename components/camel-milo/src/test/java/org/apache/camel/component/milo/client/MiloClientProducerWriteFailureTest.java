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
package org.apache.camel.component.milo.client;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.Exchange;
import org.apache.camel.component.milo.MiloConstants;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.eclipse.milo.opcua.stack.core.StatusCodes;
import org.eclipse.milo.opcua.stack.core.types.builtin.DiagnosticInfo;
import org.eclipse.milo.opcua.stack.core.types.builtin.ExpandedNodeId;
import org.eclipse.milo.opcua.stack.core.types.builtin.StatusCode;
import org.eclipse.milo.opcua.stack.core.types.builtin.Variant;
import org.eclipse.milo.opcua.stack.core.types.enumerated.BrowseDirection;
import org.eclipse.milo.opcua.stack.core.types.structured.BrowseResult;
import org.eclipse.milo.opcua.stack.core.types.structured.CallMethodResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests verifying that OPC-UA service failures from awaited write and call operations are propagated as exchange
 * exceptions rather than being silently swallowed and reported as success.
 *
 * <p>
 * Regression test for CAMEL-25694: when {@code SubscriptionManager.write()} or {@code call()} received an exceptional
 * completion from the underlying future (e.g. a Bad_Timeout service fault) and used {@code handleAsync()}, it converted
 * the failure into a normal completion with a null value. {@code MiloClientProducer} then reported success with a null
 * body. The fix replaces {@code handleAsync()} with {@code whenCompleteAsync()} to preserve the original exceptional
 * completion.
 */
class MiloClientProducerWriteFailureTest {

    /**
     * Stub connection that returns a pre-arranged future from {@code writeValue()}, {@code call()}, and
     * {@code readValues()}, allowing tests to simulate service behaviors without a real OPC UA server.
     */
    static class StubMiloClientConnection extends MiloClientConnection {

        private final CompletableFuture<?> writeResult;
        private final CompletableFuture<CallMethodResult> callResult;
        private final CompletableFuture<?> readResult;

        StubMiloClientConnection(CompletableFuture<?> writeResult, CompletableFuture<CallMethodResult> callResult) {
            this(writeResult, callResult, CompletableFuture.completedFuture(null));
        }

        StubMiloClientConnection(CompletableFuture<?> writeResult, CompletableFuture<CallMethodResult> callResult,
                                 CompletableFuture<?> readResult) {
            super(new MiloClientConfiguration());
            this.writeResult = writeResult;
            this.callResult = callResult;
            this.readResult = readResult;
        }

        @Override
        public CompletableFuture<?> writeValue(ExpandedNodeId nodeId, Object value) {
            return writeResult;
        }

        @Override
        public CompletableFuture<CallMethodResult> call(ExpandedNodeId nodeId, ExpandedNodeId methodId, Object value) {
            return callResult;
        }

        @Override
        public CompletableFuture<?> readValues(List<ExpandedNodeId> nodeIds) {
            return readResult;
        }

        @Override
        public CompletableFuture<Map<ExpandedNodeId, BrowseResult>> browse(
                List<ExpandedNodeId> expandedNodeIds, BrowseDirection direction, int nodeClasses, int maxDepth,
                String filter, boolean includeSubTypes, int maxNodesPerRequest) {
            return CompletableFuture.completedFuture(null);
        }
    }

    private DefaultCamelContext camelContext;

    @BeforeEach
    void setUp() {
        camelContext = new DefaultCamelContext();
        camelContext.start();
    }

    @AfterEach
    void tearDown() {
        camelContext.stop();
    }

    /**
     * Verifies that when the awaited write future completes exceptionally, the exchange receives the exception rather
     * than reporting success with a null body.
     */
    @Test
    void testAwaitedWriteServiceFailurePropagatesAsException() throws Exception {
        RuntimeException serviceError = new RuntimeException("Bad_Timeout OPC-UA service fault");
        CompletableFuture<StatusCode> failingWrite = new CompletableFuture<>();
        failingWrite.completeExceptionally(serviceError);

        Exchange exchange = runProducerWithStubConnection(
                new StubMiloClientConnection(failingWrite, CompletableFuture.completedFuture(null)),
                null, true);

        assertNotNull(exchange.getException(), "Exchange must carry the service exception on failed awaited write");
        assertInstanceOf(RuntimeException.class, exchange.getException());
    }

    /**
     * Verifies that when the awaited call future completes exceptionally, the exchange receives the exception rather
     * than reporting success with a null body.
     */
    @Test
    void testAwaitedCallServiceFailurePropagatesAsException() throws Exception {
        RuntimeException serviceError = new RuntimeException("Bad_Timeout OPC-UA service fault");
        CompletableFuture<CallMethodResult> failingCall = new CompletableFuture<>();
        failingCall.completeExceptionally(serviceError);

        Exchange exchange = runProducerWithStubConnection(
                new StubMiloClientConnection(CompletableFuture.completedFuture(null), failingCall),
                "ns=1;s=myMethod", true);

        assertNotNull(exchange.getException(), "Exchange must carry the service exception on failed awaited call");
        assertInstanceOf(RuntimeException.class, exchange.getException());
    }

    /**
     * Verifies that a successful awaited write does not set an exception on the exchange.
     */
    @Test
    void testAwaitedWriteSuccessDoesNotSetException() throws Exception {
        CompletableFuture<StatusCode> successWrite = CompletableFuture.completedFuture(StatusCode.GOOD);

        Exchange exchange = runProducerWithStubConnection(
                new StubMiloClientConnection(successWrite, CompletableFuture.completedFuture(null)),
                null, true);

        assertNull(exchange.getException(), "Exchange must not carry an exception on successful awaited write");
    }

    /**
     * Verifies that non-awaited writes (fire-and-forget mode) do not propagate the exception to the exchange.
     */
    @Test
    void testNonAwaitedWriteServiceFailureDoesNotSetException() throws Exception {
        RuntimeException serviceError = new RuntimeException("Bad_Timeout OPC-UA service fault");
        CompletableFuture<StatusCode> failingWrite = new CompletableFuture<>();
        failingWrite.completeExceptionally(serviceError);

        Exchange exchange = runProducerWithStubConnection(
                new StubMiloClientConnection(failingWrite, CompletableFuture.completedFuture(null)),
                null, false);

        assertNull(exchange.getException(), "Non-awaited write must not propagate exceptions to the exchange");
    }

    /**
     * Verifies that a failed write that is not awaited is logged at WARN level, as the route cannot see it.
     */
    @Test
    void testNonAwaitedWriteServiceFailureIsLoggedAtWarn() throws Exception {
        CompletableFuture<StatusCode> failingWrite = new CompletableFuture<>();
        failingWrite.completeExceptionally(new RuntimeException("Bad_Timeout OPC-UA service fault"));

        List<LogEvent> warnings = warningsOf(
                new StubMiloClientConnection(failingWrite, CompletableFuture.completedFuture(null)), null);

        assertEquals(1, warnings.size(), warnings.toString());
        String message = warnings.get(0).getMessage().getFormattedMessage();
        assertTrue(message.contains("write to node ns=1;s=myNode"), message);
        assertTrue(message.contains("Bad_Timeout OPC-UA service fault"), message);
    }

    /**
     * Verifies that a write that is not awaited and that the server answers with a Bad status code is logged at WARN
     * level, and that a Good status code is not logged.
     */
    @Test
    void testNonAwaitedWriteBadStatusIsLoggedAtWarn() throws Exception {
        List<LogEvent> warnings = warningsOf(
                new StubMiloClientConnection(
                        CompletableFuture.completedFuture(new StatusCode(StatusCodes.Bad_NodeIdUnknown)),
                        CompletableFuture.completedFuture(null)),
                null);
        assertEquals(1, warnings.size(), warnings.toString());
        String message = warnings.get(0).getMessage().getFormattedMessage();
        assertTrue(message.contains("write to node ns=1;s=myNode"), message);
        assertTrue(message.contains("Bad_NodeIdUnknown"), message);

        assertEquals(List.of(), warningsOf(
                new StubMiloClientConnection(
                        CompletableFuture.completedFuture(StatusCode.GOOD), CompletableFuture.completedFuture(null)),
                null));
    }

    /**
     * Verifies that a method call that is not awaited is logged at WARN level when it fails or has a Bad status code.
     */
    @Test
    void testNonAwaitedCallFailureIsLoggedAtWarn() throws Exception {
        CompletableFuture<CallMethodResult> failingCall = new CompletableFuture<>();
        failingCall.completeExceptionally(new RuntimeException("Bad_Timeout OPC-UA service fault"));
        List<LogEvent> warnings = warningsOf(
                new StubMiloClientConnection(CompletableFuture.completedFuture(null), failingCall), "ns=1;s=myMethod");
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).getMessage().getFormattedMessage()
                .contains("call of method ns=1;s=myMethod on node ns=1;s=myNode"));

        CallMethodResult badResult = new CallMethodResult(
                new StatusCode(StatusCodes.Bad_MethodInvalid), new StatusCode[0], new DiagnosticInfo[0], new Variant[0]);
        warnings = warningsOf(
                new StubMiloClientConnection(
                        CompletableFuture.completedFuture(null), CompletableFuture.completedFuture(badResult)),
                "ns=1;s=myMethod");
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).getMessage().getFormattedMessage().contains("Bad_MethodInvalid"));
    }

    /**
     * Verifies that a read operation (CamelMiloNodeIds header) waits for the async readValues future even when
     * {@code defaultAwaitWrites} is false and {@code CamelMiloAwait} is not set.
     */
    @Test
    void testReadAwaitsResultWithoutAwaitHeaderOrOption() throws Exception {
        CompletableFuture<List<String>> delayedRead = new CompletableFuture<>();
        StubMiloClientConnection stub = new StubMiloClientConnection(
                CompletableFuture.completedFuture(null), CompletableFuture.completedFuture(null), delayedRead);
        MiloClientProducer producer = createProducerWithStubConnection(stub, null, false);

        DefaultExchange exchange = new DefaultExchange(camelContext);
        exchange.getIn().setBody("initialBody");
        exchange.getIn().setHeader(MiloConstants.HEADER_NODE_IDS, List.of("ns=1;s=myNode"));

        CountDownLatch latch = new CountDownLatch(1);
        boolean syncDone = producer.process(exchange, done -> latch.countDown());

        assertFalse(syncDone, "Read operation must complete asynchronously instead of returning the old body");
        assertEquals(1, latch.getCount(), "Callback must not complete before the read future completes");
        assertEquals("initialBody", exchange.getIn().getBody());

        delayedRead.complete(List.of("readValue"));

        assertTrue(latch.await(5, TimeUnit.SECONDS), "Producer callback must complete within 5 seconds");
        assertNull(exchange.getException());
        assertEquals(List.of("readValue"), exchange.getIn().getBody());
    }

    /**
     * Verifies that a failed read operation propagates the exception to the exchange even without CamelMiloAwait.
     */
    @Test
    void testReadFailurePropagatesExceptionWithoutAwaitHeaderOrOption() throws Exception {
        RuntimeException readError = new RuntimeException("Bad_NodeIdUnknown");
        CompletableFuture<List<String>> failingRead = new CompletableFuture<>();
        failingRead.completeExceptionally(readError);

        StubMiloClientConnection stub = new StubMiloClientConnection(
                CompletableFuture.completedFuture(null), CompletableFuture.completedFuture(null), failingRead);
        MiloClientProducer producer = createProducerWithStubConnection(stub, null, false);

        DefaultExchange exchange = new DefaultExchange(camelContext);
        exchange.getIn().setBody("initialBody");
        exchange.getIn().setHeader(MiloConstants.HEADER_NODE_IDS, List.of("ns=1;s=myNode"));

        CountDownLatch latch = new CountDownLatch(1);
        boolean syncDone = producer.process(exchange, done -> latch.countDown());

        assertFalse(syncDone, "Failed read must still complete through the async callback");
        assertTrue(latch.await(5, TimeUnit.SECONDS), "Producer callback must complete within 5 seconds");
        assertNotNull(exchange.getException(), "Exchange must carry the exception from a failed read");
    }

    /**
     * Runs a write or method call that is not awaited, and returns the WARN events that the producer logged for it.
     */
    private List<LogEvent> warningsOf(StubMiloClientConnection stubConnection, String methodIdStr) throws Exception {
        try (WarnCapture capture = new WarnCapture()) {
            Exchange exchange = runProducerWithStubConnection(stubConnection, methodIdStr, false);
            assertNull(exchange.getException());
            return List.copyOf(capture.events);
        }
    }

    /**
     * Captures the WARN events of the logger of the producer while it is open.
     */
    private static final class WarnCapture extends AbstractAppender implements AutoCloseable {
        private final List<LogEvent> events = new CopyOnWriteArrayList<>();
        private final Logger logger = (Logger) LogManager.getLogger(MiloClientProducer.class);

        WarnCapture() {
            super("WarnCapture-MiloClientProducer", null, null, true, Property.EMPTY_ARRAY);
            start();
            logger.addAppender(this);
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLevel() == Level.WARN) {
                events.add(event.toImmutable());
            }
        }

        @Override
        public void close() {
            logger.removeAppender(this);
            stop();
        }
    }

    /**
     * Creates a {@link MiloClientProducer} backed by the given stub connection.
     */
    private MiloClientProducer createProducerWithStubConnection(
            StubMiloClientConnection stubConnection,
            String methodIdStr,
            boolean defaultAwaitWrites)
            throws Exception {

        MiloClientEndpoint endpoint = new MiloClientEndpoint(
                "milo-client:opc.tcp://localhost:4840", new MiloClientComponent(), "opc.tcp://localhost:4840",
                new MiloClientCachingConnectionManager());
        endpoint.setCamelContext(camelContext);
        endpoint.setNode("ns=1;s=myNode");
        if (methodIdStr != null) {
            endpoint.setMethod(methodIdStr);
        }

        MiloClientProducer producer = new MiloClientProducer(endpoint, defaultAwaitWrites);

        // Inject the stub connection via reflection to bypass doStart() which requires a real server
        Field connectionField = MiloClientProducer.class.getDeclaredField("connection");
        connectionField.setAccessible(true);
        connectionField.set(producer, stubConnection);
        return producer;
    }

    /**
     * Creates a {@link MiloClientProducer} backed by the given stub connection, runs process() synchronously, and
     * returns the resulting exchange.
     *
     * @param stubConnection the stub connection returning pre-arranged futures
     * @param methodIdStr    if non-null, treated as a method-call producer; otherwise a write producer
     * @param await          whether to set {@code CamelMiloAwait=true} on the exchange
     */
    private Exchange runProducerWithStubConnection(
            StubMiloClientConnection stubConnection,
            String methodIdStr,
            boolean await)
            throws Exception {

        MiloClientProducer producer = createProducerWithStubConnection(stubConnection, methodIdStr, await);

        DefaultExchange exchange = new DefaultExchange(camelContext);
        exchange.getIn().setBody("testValue");
        exchange.getIn().setHeader(MiloConstants.HEADER_AWAIT, await);

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Exchange> resultRef = new AtomicReference<>();

        producer.process(exchange, done -> {
            resultRef.set(exchange);
            latch.countDown();
        });

        latch.await(5, TimeUnit.SECONDS);
        assertEquals(0, latch.getCount(), "Producer callback must complete within 5 seconds");
        return resultRef.get();
    }
}
