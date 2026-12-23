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
package org.apache.camel.component.thrift;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.thrift.generated.InvalidOperation;
import org.apache.camel.component.thrift.generated.Operation;
import org.apache.camel.component.thrift.generated.Work;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A failed call does not make the later calls of the producer fail: the async client of Thrift closes its connection
 * and refuses further calls after any failed call (even a declared Thrift exception), and the blocking client cannot be
 * used any more after a lost connection.
 */
public class ThriftProducerReconnectTest extends ThriftProducerBaseTest {

    private static final Logger LOG = LoggerFactory.getLogger(ThriftProducerReconnectTest.class);
    private static final int CALLS = 40;

    @ParameterizedTest
    @ValueSource(strings = { "direct:async", "direct:sync" })
    public void testCallAfterDeclaredException(String route) {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.requestBody(route, divideByZero()));
        assertInstanceOf(InvalidOperation.class, e.getCause());

        assertEquals(THRIFT_TEST_NUM1 * THRIFT_TEST_NUM2, template.requestBody(route, multiply()));
        assertEquals(THRIFT_TEST_NUM1 * THRIFT_TEST_NUM2, template.requestBody(route, multiply()));
    }

    @ParameterizedTest
    @ValueSource(strings = { "direct:async", "direct:sync" })
    public void testQueuedCallsAfterFailedCalls(String route) throws Exception {
        List<CompletableFuture<Object>> replies = new ArrayList<>();
        for (int i = 0; i < CALLS; i++) {
            replies.add(template.asyncRequestBody(route, i % 4 == 0 ? divideByZero() : multiply()));
        }
        for (int i = 0; i < CALLS; i++) {
            CompletableFuture<Object> reply = replies.get(i);
            if (i % 4 == 0) {
                ExecutionException e = assertThrows(ExecutionException.class, () -> reply.get(30, TimeUnit.SECONDS));
                assertInstanceOf(InvalidOperation.class, e.getCause().getCause(), "call " + i);
            } else {
                assertEquals(THRIFT_TEST_NUM1 * THRIFT_TEST_NUM2, reply.get(30, TimeUnit.SECONDS), "call " + i);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "direct:async", "direct:sync" })
    public void testCallAfterServerRestart(String route) throws Exception {
        assertEquals(THRIFT_TEST_NUM1 * THRIFT_TEST_NUM2, template.requestBody(route, multiply()));

        restartServer();

        // the first call after the restart may fail on the connection that the server closed
        try {
            template.requestBody(route, multiply());
        } catch (CamelExecutionException e) {
            LOG.info("The call after the restart failed as expected: {}", e.getCause().getMessage());
        }
        assertEquals(THRIFT_TEST_NUM1 * THRIFT_TEST_NUM2, template.requestBody(route, multiply()));
        assertEquals(THRIFT_TEST_NUM1 * THRIFT_TEST_NUM2, template.requestBody(route, multiply()));
    }

    private static List<Object> divideByZero() {
        return List.of(1, new Work(THRIFT_TEST_NUM1, 0, Operation.DIVIDE));
    }

    private static List<Object> multiply() {
        return List.of(1, new Work(THRIFT_TEST_NUM1, THRIFT_TEST_NUM2, Operation.MULTIPLY));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:async")
                        .to("thrift://localhost:" + thriftTestPort
                            + "/org.apache.camel.component.thrift.generated.Calculator?method=calculate");
                from("direct:sync")
                        .to("thrift://localhost:" + thriftTestPort
                            + "/org.apache.camel.component.thrift.generated.Calculator?method=calculate&synchronous=true");
            }
        };
    }
}
