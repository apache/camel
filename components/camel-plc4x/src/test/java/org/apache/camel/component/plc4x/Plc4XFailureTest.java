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
package org.apache.camel.component.plc4x;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.apache.plc4x.java.api.exceptions.PlcConnectionException;
import org.apache.plc4x.java.api.exceptions.PlcInvalidTagException;
import org.apache.plc4x.java.api.exceptions.PlcRuntimeException;
import org.apache.plc4x.java.api.messages.PlcReadRequest;
import org.apache.plc4x.java.api.messages.PlcReadResponse;
import org.apache.plc4x.java.api.messages.PlcWriteRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A write or read that could not be done must fail the exchange, not complete it as if it had been done.
 */
class Plc4XFailureTest {

    private final CamelContext context = new DefaultCamelContext();
    private final Plc4XEndpoint endpoint = mock(Plc4XEndpoint.class, RETURNS_DEEP_STUBS);

    @BeforeEach
    void setUp() {
        context.start();
        when(endpoint.getEndpointUri()).thenReturn("plc4x:mock:10.10.10.1/1/1");
        when(endpoint.createExchange()).thenAnswer(invocation -> new DefaultExchange(context));
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    @Test
    void testProducerFailsWhenReconnectFails() throws Exception {
        PlcConnectionException cause = new PlcConnectionException("PLC unreachable");
        doThrow(cause).when(endpoint).reconnectIfNeeded();
        Map<String, Map<String, Object>> tags = Map.of("test", Map.of("testAddress", 1));
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(tags);

        new Plc4XProducer(endpoint).process(exchange, doneSync -> {
        });

        assertSame(cause, exchange.getException());
        // the message is kept, so that a redelivery writes it again
        assertEquals(tags, exchange.getIn().getBody());
    }

    @Test
    void testProducerKeepsTheMessageWhenTheWriteFails() throws Exception {
        PlcWriteRequest request = mock(PlcWriteRequest.class);
        when(request.execute()).thenAnswer(invocation -> CompletableFuture.failedFuture(new PlcRuntimeException("denied")));
        Map<String, Map<String, Object>> tags = Map.of("test", Map.of("testAddress", 1));
        when(endpoint.buildPlcWriteRequest(tags)).thenReturn(request);
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(tags);

        new Plc4XProducer(endpoint).process(exchange, doneSync -> {
        });

        assertInstanceOf(ExecutionException.class, exchange.getException());
        assertEquals(tags, exchange.getIn().getBody());
    }

    @Test
    void testProducerFailsForABodyThatIsNotAMap() {
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody("t1=42");

        new Plc4XProducer(endpoint).process(exchange, doneSync -> {
        });

        PlcInvalidTagException e = assertInstanceOf(PlcInvalidTagException.class, exchange.getException());
        assertTrue(e.getMessage().contains("but a java.lang.String is"), e.getMessage());
    }

    @Test
    void testPollingConsumerFailsForATagThatCannotBeRead() throws Exception {
        // the response of the PLC fails when the value of a tag that it could not read is taken, as for an unknown tag
        PlcRuntimeException cause = new PlcRuntimeException("Tag 'unknown' could not be fetched, response was NOT_FOUND");
        PlcReadResponse response = mock(PlcReadResponse.class);
        when(response.getTagNames()).thenReturn(List.of("unknown"));
        when(response.getObject("unknown")).thenThrow(cause);
        PlcReadRequest request = mock(PlcReadRequest.class);
        when(request.execute()).thenAnswer(invocation -> CompletableFuture.completedFuture(response));
        when(endpoint.buildPlcReadRequest()).thenReturn(request);

        Exchange exchange = new Plc4XPollingConsumer(endpoint).receive(1000);

        assertNotNull(exchange);
        assertSame(cause, exchange.getException());
    }

    @Test
    void testPollingConsumerFailsForAnInvalidTagAddress() throws Exception {
        PlcInvalidTagException cause = new PlcInvalidTagException("NO_SUCH_ADDRESS");
        when(endpoint.buildPlcReadRequest()).thenThrow(cause);

        Exchange exchange = new Plc4XPollingConsumer(endpoint).receiveNoWait();

        assertNotNull(exchange);
        assertSame(cause, exchange.getException());
    }

    @Test
    void testPollingConsumerFailsWhenReconnectFails() throws Exception {
        PlcConnectionException cause = new PlcConnectionException("PLC unreachable");
        doThrow(cause).when(endpoint).reconnectIfNeeded();

        Exchange exchange = new Plc4XPollingConsumer(endpoint).receive(1000);

        assertNotNull(exchange);
        assertSame(cause, exchange.getException());
    }

    @Test
    void testPollingConsumerFailsWhenReadFails() throws Exception {
        PlcRuntimeException cause = new PlcRuntimeException("read failed");
        PlcReadRequest request = mock(PlcReadRequest.class);
        when(request.execute()).thenAnswer(invocation -> CompletableFuture.failedFuture(cause));
        when(endpoint.buildPlcReadRequest()).thenReturn(request);

        Exchange exchange = new Plc4XPollingConsumer(endpoint).receive(1000);

        assertNotNull(exchange);
        assertSame(cause, exchange.getException());
    }

    @Test
    void testPollingConsumerReturnsNullWithoutResponse() throws Exception {
        PlcReadRequest request = mock(PlcReadRequest.class);
        when(request.execute()).thenAnswer(invocation -> new CompletableFuture<>());
        when(endpoint.buildPlcReadRequest()).thenReturn(request);

        // receiveNoWait and receive(timeout) return null when nothing is received in time
        assertNull(new Plc4XPollingConsumer(endpoint).receiveNoWait());
        assertNull(new Plc4XPollingConsumer(endpoint).receive(10));
    }

    @Test
    void testPollingConsumerCancelsTheReadThatIsNotAnsweredInTime() throws Exception {
        CompletableFuture<PlcReadResponse> read = new CompletableFuture<>();
        PlcReadRequest request = mock(PlcReadRequest.class);
        when(request.execute()).thenAnswer(invocation -> read);
        when(endpoint.buildPlcReadRequest()).thenReturn(request);

        assertNull(new Plc4XPollingConsumer(endpoint).receive(10));

        assertTrue(read.isCancelled());
    }

    @Test
    void testPollingConsumerCancelsTheReadWhenInterrupted() throws Exception {
        CompletableFuture<PlcReadResponse> read = new CompletableFuture<>();
        PlcReadRequest request = mock(PlcReadRequest.class);
        when(request.execute()).thenAnswer(invocation -> read);
        when(endpoint.buildPlcReadRequest()).thenReturn(request);

        Exchange exchange;
        boolean interrupted;
        Thread.currentThread().interrupt();
        try {
            exchange = new Plc4XPollingConsumer(endpoint).receive(1000);
        } finally {
            // clears the flag, so that it does not reach the next test
            interrupted = Thread.interrupted();
        }

        assertNotNull(exchange);
        assertInstanceOf(InterruptedException.class, exchange.getException());
        assertTrue(interrupted);
        assertTrue(read.isCancelled());
    }

    @Test
    void testPollingConsumerReceiveFailsWithoutResponse() throws Exception {
        CompletableFuture<PlcReadResponse> read = new CompletableFuture<>();
        PlcReadRequest request = mock(PlcReadRequest.class);
        when(request.execute()).thenAnswer(invocation -> read);
        when(endpoint.buildPlcReadRequest()).thenReturn(request);

        // receive() has no timeout of its own: it waits as long as the other reads and writes, not forever
        Exchange exchange
                = assertTimeoutPreemptively(Duration.ofSeconds(30), () -> new Plc4XPollingConsumer(endpoint).receive());

        assertNotNull(exchange);
        TimeoutException e = assertInstanceOf(TimeoutException.class, exchange.getException());
        assertEquals("No response to the read of the tags within 5000 millis", e.getMessage());
        assertTrue(read.isCancelled());
    }

    @Test
    void testPollingConsumerReadsTags() throws Exception {
        PlcReadRequest request = mock(PlcReadRequest.class, RETURNS_DEEP_STUBS);
        when(endpoint.buildPlcReadRequest()).thenReturn(request);

        Exchange exchange = new Plc4XPollingConsumer(endpoint).receive(1000);

        assertNotNull(exchange);
        assertNull(exchange.getException());
        assertInstanceOf(Map.class, exchange.getIn().getBody());
    }
}
