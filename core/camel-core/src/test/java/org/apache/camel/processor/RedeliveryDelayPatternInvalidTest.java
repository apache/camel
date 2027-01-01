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
package org.apache.camel.processor;

import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.FailedToCreateRouteException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An invalid delayPattern must fail when the route is created, and not at the first redelivery
 */
public class RedeliveryDelayPatternInvalidTest extends ContextTestSupport {

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @ParameterizedTest
    @ValueSource(strings = { "1:0,10:0", "10:5000;5:1000", "{{myPattern}}" })
    public void testErrorHandler(String pattern) throws Exception {
        assertFailsToStart(pattern, new RouteBuilder() {
            @Override
            public void configure() {
                errorHandler(defaultErrorHandler().maximumRedeliveries(1).delayPattern(pattern));

                from("direct:start").to("mock:result");
            }
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "1:0,10:0", "10:5000;5:1000", "{{myPattern}}" })
    public void testDeadLetterChannel(String pattern) throws Exception {
        assertFailsToStart(pattern, new RouteBuilder() {
            @Override
            public void configure() {
                errorHandler(deadLetterChannel("mock:dead").maximumRedeliveries(1).delayPattern(pattern));

                from("direct:start").to("mock:result");
            }
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "1:0,10:0", "10:5000;5:1000", "{{myPattern}}" })
    public void testOnException(String pattern) throws Exception {
        assertFailsToStart(pattern, new RouteBuilder() {
            @Override
            public void configure() {
                onException(IllegalArgumentException.class).maximumRedeliveries(1).delayPattern(pattern);

                from("direct:start").to("mock:result");
            }
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "1:0,10:0", "10:5000;5:1000", "{{myPattern}}" })
    public void testRouteScopedOnException(String pattern) throws Exception {
        assertFailsToStart(pattern, new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .onException(IllegalArgumentException.class).maximumRedeliveries(1).delayPattern(pattern).end()
                        .to("mock:result");
            }
        });
    }

    @Test
    public void testValidPlaceholder() throws Exception {
        AtomicInteger errorHandler = new AtomicInteger();
        AtomicInteger onException = new AtomicInteger();

        setPattern("1:0;10:5000");
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                errorHandler(deadLetterChannel("mock:dead").maximumRedeliveries(1).delayPattern("{{myPattern}}")
                        .onRedelivery(e -> errorHandler.incrementAndGet()));
                onException(IllegalStateException.class).maximumRedeliveries(2).delayPattern("{{myPattern}}")
                        .onRedelivery(e -> onException.incrementAndGet());

                from("direct:a").throwException(new IllegalArgumentException("Forced"));
                from("direct:b").throwException(new IllegalStateException("Forced"));
            }
        });
        context.start();

        getMockEndpoint("mock:dead").expectedMessageCount(2);

        template.sendBody("direct:a", "Hello World");
        template.sendBody("direct:b", "Hello World");

        assertMockEndpointsSatisfied();
        assertEquals(1, errorHandler.get());
        assertEquals(2, onException.get());
    }

    private void setPattern(String pattern) {
        Properties prop = new Properties();
        prop.setProperty("myPattern", pattern);
        context.getPropertiesComponent().setInitialProperties(prop);
    }

    private void assertFailsToStart(String pattern, RouteBuilder builder) throws Exception {
        setPattern("1:1s");
        context.addRoutes(builder);

        Exception e = assertThrows(FailedToCreateRouteException.class, () -> context.start());
        IllegalArgumentException cause = ObjectHelper.getException(IllegalArgumentException.class, e);
        assertNotNull(cause);
        String resolved = "{{myPattern}}".equals(pattern) ? "1:1s" : pattern;
        assertTrue(cause.getMessage().contains("delayPattern: " + resolved + "."), cause.getMessage());
    }
}
