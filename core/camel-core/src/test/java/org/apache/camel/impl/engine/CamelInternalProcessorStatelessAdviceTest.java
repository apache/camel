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
package org.apache.camel.impl.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.CamelInternalProcessorAdvice;
import org.apache.camel.support.AsyncProcessorSupport;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CamelInternalProcessorStatelessAdviceTest {

    private final List<String> events = new ArrayList<>();
    private final List<AsyncCallback> callbacks = new ArrayList<>();

    private CamelInternalProcessor step(DefaultCamelContext context, boolean async) {
        return new CamelInternalProcessor(context, new AsyncProcessorSupport() {
            @Override
            public boolean process(Exchange exchange, AsyncCallback callback) {
                events.add("process");
                callbacks.add(callback);
                if (!async) {
                    callback.done(true);
                }
                return !async;
            }
        });
    }

    private class Advice implements CamelInternalProcessorAdvice<Object> {
        private final String name;

        Advice(String name) {
            this.name = name;
        }

        @Override
        public boolean hasState() {
            return false;
        }

        @Override
        public Object before(Exchange exchange) {
            events.add("before " + name);
            return null;
        }

        @Override
        public void after(Exchange exchange, Object state) {
            assertNull(state);
            events.add("after " + name);
        }
    }

    @Test
    void statelessStepCompletesOnAnotherThreadInReverseOrder() throws Exception {
        try (var context = new DefaultCamelContext(); var executor = Executors.newSingleThreadExecutor()) {
            context.start();
            try (var step = step(context, true)) {
                step.addAdvice(new Advice("a"));
                step.addAdvice(new Advice("b"));
                step.start();
                Exchange exchange = new DefaultExchange(context);
                var done = new CompletableFuture<Boolean>();
                assertFalse(step.process(exchange, sync -> {
                    events.add("done");
                    done.complete(sync);
                }));
                assertFalse(done.isDone());
                assertEquals(List.of("before a", "before b", "process"), events);
                AsyncCallback callback = callbacks.getFirst();
                assertEquals("StatelessTask", callback.getClass().getSimpleName());
                executor.submit(() -> callback.done(false)).get(10, TimeUnit.SECONDS);
                done.get(10, TimeUnit.SECONDS);
                assertNull(exchange.getException());
                assertEquals(List.of("before a", "before b", "process", "after b", "after a", "done"), events);
            }
        }
    }

    @Test
    void failingBeforeUnwindsOnlyTheCompletedAdvice() throws Exception {
        try (var context = new DefaultCamelContext()) {
            context.start();
            try (var step = step(context, false)) {
                var failure = new IllegalStateException("before");
                step.addAdvice(new Advice("a"));
                step.addAdvice(new Advice("b") {
                    @Override
                    public Object before(Exchange exchange) {
                        throw failure;
                    }
                });
                step.start();
                Exchange exchange = new DefaultExchange(context);
                assertTrue(step.process(exchange, sync -> events.add("done " + sync)));
                assertSame(failure, exchange.getException());
                assertEquals(List.of("before a", "after a", "done true"), events);
            }
        }
    }

    @Test
    void skippingProcessorStillRunsAllAfterAdviceEvenWhenOneFails() throws Exception {
        try (var context = new DefaultCamelContext()) {
            context.start();
            try (var step = step(context, false)) {
                var failure = new IllegalStateException("after");
                step.addAdvice(new Advice("a"));
                step.addAdvice(new Advice("b") {
                    @Override
                    public void after(Exchange exchange, Object state) {
                        super.after(exchange, state);
                        throw failure;
                    }
                });
                step.start();
                Exchange exchange = new DefaultExchange(context);
                exchange.setProperty(ExchangePropertyKey.SKIP_OVER, true);
                assertTrue(step.process(exchange, sync -> events.add("done")));
                assertSame(failure, exchange.getException());
                assertEquals(List.of("before a", "before b", "after b", "after a", "done"), events);
            }
        }
    }

    @Test
    void coldPoolCreatesAndReusesTheFullTask() throws Exception {
        try (var context = new DefaultCamelContext()) {
            context.getCamelContextExtension().setExchangeFactory(new PooledExchangeFactory());
            context.getCamelContextExtension().setProcessorExchangeFactory(new PooledProcessorExchangeFactory());
            context.start();
            try (var step = step(context, false)) {
                step.addAdvice(new Advice("a"));
                step.start();
                for (int i = 0; i < 2; i++) {
                    assertTrue(step.process(new DefaultExchange(context), sync -> events.add("done")));
                }
                assertEquals(2, callbacks.size());
                assertSame(callbacks.getFirst(), callbacks.getLast());
                assertEquals("AsyncAfterTask", callbacks.getFirst().getClass().getSimpleName());
                assertEquals(List.of("before a", "process", "after a", "done",
                        "before a", "process", "after a", "done"), events);
            }
        }
    }
}
