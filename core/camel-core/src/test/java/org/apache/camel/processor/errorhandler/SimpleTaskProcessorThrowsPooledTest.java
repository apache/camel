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
package org.apache.camel.processor.errorhandler;

import java.util.ArrayList;
import java.util.List;

import org.apache.camel.AsyncCallback;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ExtendedCamelContext;
import org.apache.camel.impl.engine.PooledExchangeFactory;
import org.apache.camel.impl.engine.PooledProcessorExchangeFactory;
import org.apache.camel.sanitizer.Violation;
import org.apache.camel.sanitizer.junit.ExpectSanitizerViolation;
import org.apache.camel.support.AsyncProcessorSupport;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The tests of {@link SimpleTaskProcessorThrowsTestSupport} with pooled exchanges, so the error handler uses pooled
 * simple tasks, which are reset and reused when they are released.
 */
class SimpleTaskProcessorThrowsPooledTest extends SimpleTaskProcessorThrowsTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext camelContext = super.createCamelContext();
        ExtendedCamelContext ecc = camelContext.getCamelContextExtension();
        ecc.setExchangeFactory(new PooledExchangeFactory());
        ecc.setProcessorExchangeFactory(new PooledProcessorExchangeFactory());
        return camelContext;
    }

    @Test
    @ExpectSanitizerViolation(Violation.THREW_BEFORE_CALLBACK)
    void takeOverAfterSuccessfulCallsOnReusedTask() throws Exception {
        start(new AsyncProcessorSupport() {
            @Override
            public boolean process(Exchange exchange, AsyncCallback callback) {
                if (calls.incrementAndGet() == 3) {
                    throw new IllegalStateException("third call");
                }
                callback.done(true);
                return true;
            }
        });

        assertNull(send().getException());
        assertNull(send().getException());
        assertEquals("third call", assertInstanceOf(IllegalStateException.class, send().getException()).getMessage());
        assertNull(send().getException());
        assertEquals(4, calls.get());
        assertEquals(3, getMockEndpoint("mock:result").getReceivedCounter());
    }

    @Test
    void queuedTakeoverCannotClaimTheNextCallOfTheSameTask() throws Exception {
        context.start();
        Exchange first = new DefaultExchange(context);
        Exchange second = new DefaultExchange(context);
        List<AsyncCallback> callbacks = new ArrayList<>();
        List<Exchange> completed = new ArrayList<>();
        var output = new AsyncProcessorSupport() {
            Runnable startSecond;

            @Override
            public boolean process(Exchange exchange, AsyncCallback callback) {
                callbacks.add(callback);
                if (exchange == first) {
                    context.getCamelContextExtension().getReactiveExecutor().schedule(() -> {
                        callback.done(false);
                        // The callback released the task. Reuse it before the queued takeover gets its turn.
                        startSecond.run();
                    });
                    throw new IllegalStateException("after queuing the callback");
                }
                return false;
            }
        };
        try (var handler
                = new DefaultErrorHandler(context, output, null, null, new RedeliveryPolicy(), null, null, null, null)) {
            handler.start();
            output.startSecond = () -> handler.process(second, sync -> completed.add(second));
            // The reactive executor drains all queued work on this thread, including the takeover of the first call.
            handler.process(first, sync -> completed.add(first));

            assertEquals(2, callbacks.size());
            assertSame(callbacks.getFirst(), callbacks.getLast());
            assertNull(first.getException());
            assertEquals(List.of(first), completed);
            callbacks.getLast().done(false);
            assertNull(second.getException());
            assertEquals(List.of(first, second), completed);
        }
    }
}
