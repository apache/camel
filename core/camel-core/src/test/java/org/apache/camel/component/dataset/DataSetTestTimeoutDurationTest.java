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
package org.apache.camel.component.dataset;

import org.apache.camel.CamelContext;
import org.apache.camel.Consumer;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Regression test for CAMEL-27868: DataSetTestComponent used to extract the {@code timeout} URI parameter as
 * {@code Long.class} via {@code getAndRemoveParameter()}, which rejected duration strings like {@code "2s"} accepted by
 * the catalog (declared as {@code javaType = "java.time.Duration"}). The fix lets {@code setProperties()} resolve the
 * parameter through Camel's type converter, which handles both plain millisecond values and Camel time-pattern strings
 * (e.g. {@code "2s"}, {@code "1m"}).
 */
class DataSetTestTimeoutDurationTest extends ContextTestSupport {

    private final String expectedBody = "Hello World";

    /**
     * Verifies that a duration string (e.g. {@code "2s"}) is accepted for the {@code timeout} parameter of the
     * {@code dataset-test} component. Before the fix this caused a {@code NumberFormatException} at endpoint creation
     * time because the raw string was coerced directly to {@code Long}.
     */
    @Test
    void testTimeoutAcceptsDurationString() throws Exception {
        // dataset-test:my:foo?timeout=2s — "2s" must be accepted (2000 ms)
        DataSetTestEndpoint endpoint
                = context.getEndpoint("dataset-test:my:foo?timeout=2s", DataSetTestEndpoint.class);
        assertEquals(2000L, endpoint.getTimeout(), "timeout=2s should resolve to 2000 ms");
    }

    /**
     * Verifies that a plain millisecond value still works after the fix.
     */
    @Test
    void testTimeoutAcceptsMilliseconds() throws Exception {
        DataSetTestEndpoint endpoint
                = context.getEndpoint("dataset-test:my:foo?timeout=1500", DataSetTestEndpoint.class);
        assertEquals(1500L, endpoint.getTimeout(), "timeout=1500 should resolve to 1500 ms");
    }

    /**
     * End-to-end test using a duration string on the URI — the route must start and complete normally.
     */
    @Test
    void testMocksAreValidWithDurationTimeout() throws Exception {
        template.sendBody("seda:bar", expectedBody);
        assertMockEndpointsSatisfied();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() throws Exception {
                MyEndpoint my = new MyEndpoint("my:foo", context);
                context.addEndpoint("my:foo", my);

                // timeout expressed as a duration string — must not throw at startup
                from("seda:bar").to("dataset-test:my:foo?timeout=1s");
            }
        };
    }

    private final class MyEndpoint extends DefaultEndpoint {

        private MyEndpoint(String endpointUri, CamelContext camelContext) {
            super(endpointUri, null);
            setCamelContext(camelContext);
        }

        @Override
        public Producer createProducer() {
            return null;
        }

        @Override
        public Consumer createConsumer(final Processor processor) {
            return new Consumer() {
                @Override
                public Endpoint getEndpoint() {
                    return MyEndpoint.this;
                }

                @Override
                public Processor getProcessor() {
                    return null;
                }

                @Override
                public Exchange createExchange(boolean autoRelease) {
                    return DefaultExchange.newFromEndpoint(getEndpoint());
                }

                @Override
                public void releaseExchange(Exchange exchange, boolean autoRelease) {
                    // noop
                }

                @Override
                public void start() {
                    Exchange exchange = createExchange(false);
                    exchange.getIn().setBody(expectedBody);
                    try {
                        processor.process(exchange);
                    } catch (Exception e) {
                        throw RuntimeCamelException.wrapRuntimeCamelException(e);
                    }
                }

                @Override
                public void stop() {
                    // noop
                }
            };
        }

        @Override
        public boolean isSingleton() {
            return true;
        }
    }
}
