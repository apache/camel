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
package org.apache.camel.component.resilience4j;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.CircuitBreakerConstants;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-28070: CallNotPermittedException, BulkheadFullException and TimeoutException from resilience4j itself must
 * always count as failures for the fallback decision even when recordExceptions narrows the recorded exceptions.
 */
public class ResilienceRecordExceptionResilienceFailureTest extends CamelTestSupport {

    private final CountDownLatch bulkheadEntered = new CountDownLatch(1);
    private final CountDownLatch bulkheadRelease = new CountDownLatch(1);
    private final CountDownLatch timeoutRelease = new CountDownLatch(1);

    @BindToRegistry
    public CircuitBreakerConfig ioRecordConfig() {
        return CircuitBreakerConfig.custom()
                .slidingWindowSize(2)
                .minimumNumberOfCalls(2)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(60))
                .recordExceptions(IOException.class)
                .build();
    }

    @AfterEach
    public void releaseLatches() {
        bulkheadRelease.countDown();
        timeoutRelease.countDown();
    }

    @Test
    public void testOpenCircuitRunsFallbackWithNarrowedRecordException() {
        // Two IOExceptions open the circuit; both run the fallback
        for (int i = 0; i < 2; i++) {
            Exchange out = template.request("direct:openEip", e -> e.getMessage().setBody("fail"));
            assertEquals("Fallback message", out.getMessage().getBody());
            assertEquals(true, out.getProperty(CircuitBreakerConstants.RESPONSE_FROM_FALLBACK));
            assertEquals(false, out.getProperty(CircuitBreakerConstants.RESPONSE_REJECTED));
        }

        // Third call is rejected by the open circuit (CallNotPermittedException) and must still run the fallback
        Exchange rejected = template.request("direct:openEip", e -> e.getMessage().setBody("ok"));
        assertEquals("Fallback message", rejected.getMessage().getBody());
        assertEquals(false, rejected.getProperty(CircuitBreakerConstants.RESPONSE_SUCCESSFUL_EXECUTION));
        assertEquals(true, rejected.getProperty(CircuitBreakerConstants.RESPONSE_FROM_FALLBACK));
        assertEquals(true, rejected.getProperty(CircuitBreakerConstants.RESPONSE_SHORT_CIRCUITED));
        assertEquals(true, rejected.getProperty(CircuitBreakerConstants.RESPONSE_REJECTED));
        assertEquals("OPEN", rejected.getProperty(CircuitBreakerConstants.RESPONSE_STATE));
        assertInstanceOf(CallNotPermittedException.class, rejected.getProperty(Exchange.EXCEPTION_CAUGHT));
    }

    @Test
    public void testOpenCircuitRunsFallbackWithConfigRecordException() {
        for (int i = 0; i < 2; i++) {
            Exchange out = template.request("direct:openConfig", e -> e.getMessage().setBody("fail"));
            assertEquals("Fallback message", out.getMessage().getBody());
        }

        Exchange rejected = template.request("direct:openConfig", e -> e.getMessage().setBody("ok"));
        assertEquals("Fallback message", rejected.getMessage().getBody());
        assertEquals(false, rejected.getProperty(CircuitBreakerConstants.RESPONSE_SUCCESSFUL_EXECUTION));
        assertEquals(true, rejected.getProperty(CircuitBreakerConstants.RESPONSE_FROM_FALLBACK));
        assertEquals(true, rejected.getProperty(CircuitBreakerConstants.RESPONSE_REJECTED));
        assertInstanceOf(CallNotPermittedException.class, rejected.getProperty(Exchange.EXCEPTION_CAUGHT));
    }

    @Test
    public void testOpenCircuitWithoutFallbackFailsWithNarrowedRecordException() {
        for (int i = 0; i < 2; i++) {
            Exchange out = template.request("direct:openNoFallback", e -> e.getMessage().setBody("fail"));
            assertTrue(out.isFailed());
        }

        Exchange rejected = template.request("direct:openNoFallback", e -> e.getMessage().setBody("ok"));
        assertTrue(rejected.isFailed());
        assertInstanceOf(CallNotPermittedException.class, rejected.getException());
        assertEquals(false, rejected.getProperty(CircuitBreakerConstants.RESPONSE_SUCCESSFUL_EXECUTION));
        assertEquals(true, rejected.getProperty(CircuitBreakerConstants.RESPONSE_REJECTED));
    }

    @Test
    public void testBulkheadFullRunsFallbackWithNarrowedRecordException() throws Exception {
        Future<Exchange> first = template.asyncSend("direct:bulkhead", e -> e.getMessage().setBody("hold"));
        try {
            assertTrue(bulkheadEntered.await(10, TimeUnit.SECONDS));

            Exchange rejected = template.request("direct:bulkhead", e -> e.getMessage().setBody("second"));
            assertEquals("Fallback message", rejected.getMessage().getBody());
            assertEquals(false, rejected.getProperty(CircuitBreakerConstants.RESPONSE_SUCCESSFUL_EXECUTION));
            assertEquals(true, rejected.getProperty(CircuitBreakerConstants.RESPONSE_FROM_FALLBACK));
            assertEquals(true, rejected.getProperty(CircuitBreakerConstants.RESPONSE_REJECTED));
            assertInstanceOf(BulkheadFullException.class, rejected.getProperty(Exchange.EXCEPTION_CAUGHT));
        } finally {
            bulkheadRelease.countDown();
        }
        Exchange held = first.get(10, TimeUnit.SECONDS);
        assertFalse(held.isFailed());
        assertEquals("OK", held.getMessage().getBody());
    }

    @Test
    public void testTimeoutRunsFallbackWithNarrowedRecordException() {
        Exchange timedOut = template.request("direct:timeoutSync", e -> e.getMessage().setBody("slow"));
        assertEquals("Fallback message", timedOut.getMessage().getBody());
        assertEquals(false, timedOut.getProperty(CircuitBreakerConstants.RESPONSE_SUCCESSFUL_EXECUTION));
        assertEquals(true, timedOut.getProperty(CircuitBreakerConstants.RESPONSE_FROM_FALLBACK));
        assertEquals(true, timedOut.getProperty(CircuitBreakerConstants.RESPONSE_TIMED_OUT));
        assertInstanceOf(TimeoutException.class, timedOut.getProperty(Exchange.EXCEPTION_CAUGHT));
    }

    @Test
    public void testAsyncTimeoutRunsFallbackWithNarrowedRecordException() {
        Exchange timedOut = template.request("direct:timeoutAsync", e -> e.getMessage().setBody("slow"));
        assertEquals("Fallback message", timedOut.getMessage().getBody());
        assertEquals(false, timedOut.getProperty(CircuitBreakerConstants.RESPONSE_SUCCESSFUL_EXECUTION));
        assertEquals(true, timedOut.getProperty(CircuitBreakerConstants.RESPONSE_FROM_FALLBACK));
        assertEquals(true, timedOut.getProperty(CircuitBreakerConstants.RESPONSE_TIMED_OUT));
        assertInstanceOf(TimeoutException.class, timedOut.getProperty(Exchange.EXCEPTION_CAUGHT));
    }

    @Test
    public void testAsyncUnrecordedTimeoutExceptionFromRouteSkipsFallbackWhenTimeoutDisabled() {
        Exchange out = template.request("direct:asyncNoTimeout", e -> e.getMessage().setBody("app-timeout"));
        assertFalse(out.isFailed());
        assertEquals("app-timeout", out.getMessage().getBody());
        assertEquals(true, out.getProperty(CircuitBreakerConstants.RESPONSE_SUCCESSFUL_EXECUTION));
        assertEquals(false, out.getProperty(CircuitBreakerConstants.RESPONSE_FROM_FALLBACK));
    }

    @Test
    public void testOpenCircuitRunsFallbackWithBroadIgnoreException() {
        ResilienceProcessor cb = context.getProcessor("cbIgnoreRuntime", ResilienceProcessor.class);
        cb.transitionToOpenState();

        // CallNotPermittedException extends RuntimeException, so ignoreException(RuntimeException.class) must not swallow it
        Exchange rejected = template.request("direct:openIgnoreRuntime", e -> e.getMessage().setBody("ok"));
        assertEquals("Fallback message", rejected.getMessage().getBody());
        assertEquals(false, rejected.getProperty(CircuitBreakerConstants.RESPONSE_SUCCESSFUL_EXECUTION));
        assertEquals(true, rejected.getProperty(CircuitBreakerConstants.RESPONSE_FROM_FALLBACK));
        assertEquals(true, rejected.getProperty(CircuitBreakerConstants.RESPONSE_REJECTED));
        assertNull(rejected.getProperty(CircuitBreakerConstants.RESPONSE_IGNORED));
        assertInstanceOf(CallNotPermittedException.class, rejected.getProperty(Exchange.EXCEPTION_CAUGHT));
    }

    @Test
    public void testTimeoutRunsFallbackWithIgnoreTimeoutException() {
        Exchange timedOut = template.request("direct:timeoutIgnore", e -> e.getMessage().setBody("slow"));
        assertEquals("Fallback message", timedOut.getMessage().getBody());
        assertEquals(false, timedOut.getProperty(CircuitBreakerConstants.RESPONSE_SUCCESSFUL_EXECUTION));
        assertEquals(true, timedOut.getProperty(CircuitBreakerConstants.RESPONSE_FROM_FALLBACK));
        assertEquals(true, timedOut.getProperty(CircuitBreakerConstants.RESPONSE_TIMED_OUT));
        assertNull(timedOut.getProperty(CircuitBreakerConstants.RESPONSE_IGNORED));
        assertInstanceOf(TimeoutException.class, timedOut.getProperty(Exchange.EXCEPTION_CAUGHT));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:openEip")
                        .circuitBreaker()
                        .resilience4jConfiguration()
                        .slidingWindowSize(2).minimumNumberOfCalls(2).failureRateThreshold(50)
                        .waitDurationInOpenState("60s")
                        .recordException(IOException.class)
                        .end()
                        .process(e -> {
                            if ("fail".equals(e.getMessage().getBody(String.class))) {
                                throw new IOException("boom");
                            }
                        })
                        .onFallback()
                        .transform().constant("Fallback message")
                        .end();

                from("direct:openConfig")
                        .circuitBreaker()
                        .resilience4jConfiguration().config("ioRecordConfig").end()
                        .process(e -> {
                            if ("fail".equals(e.getMessage().getBody(String.class))) {
                                throw new IOException("boom");
                            }
                        })
                        .onFallback()
                        .transform().constant("Fallback message")
                        .end();

                from("direct:openNoFallback")
                        .circuitBreaker()
                        .resilience4jConfiguration()
                        .slidingWindowSize(2).minimumNumberOfCalls(2).failureRateThreshold(50)
                        .waitDurationInOpenState("60s")
                        .throwExceptionWhenHalfOpenOrOpenState(true)
                        .recordException(IOException.class)
                        .end()
                        .process(e -> {
                            if ("fail".equals(e.getMessage().getBody(String.class))) {
                                throw new IOException("boom");
                            }
                        })
                        .end();

                from("direct:bulkhead")
                        .circuitBreaker()
                        .resilience4jConfiguration()
                        .bulkheadEnabled(true).bulkheadMaxConcurrentCalls(1).bulkheadMaxWaitDuration("0")
                        .recordException(IOException.class)
                        .end()
                        .process(e -> {
                            bulkheadEntered.countDown();
                            assertTrue(bulkheadRelease.await(10, TimeUnit.SECONDS));
                            e.getMessage().setBody("OK");
                        })
                        .onFallback()
                        .transform().constant("Fallback message")
                        .end();

                from("direct:timeoutSync")
                        .circuitBreaker()
                        .resilience4jConfiguration()
                        .timeoutEnabled(true).timeoutDuration("200")
                        .recordException(IOException.class)
                        .end()
                        .process(e -> {
                            timeoutRelease.await(10, TimeUnit.SECONDS);
                            e.getMessage().setBody("OK");
                        })
                        .onFallback()
                        .transform().constant("Fallback message")
                        .end();

                from("direct:timeoutAsync")
                        .circuitBreaker()
                        .resilience4jConfiguration()
                        .asynchronous(true).timeoutEnabled(true).timeoutDuration("200")
                        .recordException(IOException.class)
                        .end()
                        .process(e -> {
                            timeoutRelease.await(10, TimeUnit.SECONDS);
                            e.getMessage().setBody("OK");
                        })
                        .onFallback()
                        .transform().constant("Fallback message")
                        .end();

                from("direct:asyncNoTimeout")
                        .circuitBreaker()
                        .resilience4jConfiguration()
                        .asynchronous(true)
                        .recordException(IOException.class)
                        .end()
                        .throwException(new TimeoutException("Application timeout"))
                        .onFallback()
                        .transform().constant("Fallback message")
                        .end();

                from("direct:openIgnoreRuntime")
                        .circuitBreaker().id("cbIgnoreRuntime")
                        .resilience4jConfiguration()
                        .ignoreException(RuntimeException.class)
                        .end()
                        .process(e -> e.getMessage().setBody("OK"))
                        .onFallback()
                        .transform().constant("Fallback message")
                        .end();

                from("direct:timeoutIgnore")
                        .circuitBreaker()
                        .resilience4jConfiguration()
                        .timeoutEnabled(true).timeoutDuration("200")
                        .ignoreException(TimeoutException.class)
                        .end()
                        .process(e -> {
                            timeoutRelease.await(10, TimeUnit.SECONDS);
                            e.getMessage().setBody("OK");
                        })
                        .onFallback()
                        .transform().constant("Fallback message")
                        .end();
            }
        };
    }
}
