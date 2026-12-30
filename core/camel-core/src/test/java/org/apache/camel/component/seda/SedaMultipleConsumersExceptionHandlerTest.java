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
package org.apache.camel.component.seda;

import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Consume;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.engine.CamelPostProcessorHelper;
import org.apache.camel.spi.ExceptionHandler;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-28722: with multipleConsumers=true, a failed copy in a consumer (@Consume, noErrorHandler, or default error
 * handler) must be reported once to that consumer's ExceptionHandler, while handled exceptions must not.
 */
class SedaMultipleConsumersExceptionHandlerTest extends ContextTestSupport {

    private final RecordingExceptionHandler consumeFailHandler = new RecordingExceptionHandler();
    private final RecordingExceptionHandler consumeOkHandler = new RecordingExceptionHandler();
    private final RecordingExceptionHandler noErrFailHandler = new RecordingExceptionHandler();
    private final RecordingExceptionHandler noErrOkHandler = new RecordingExceptionHandler();
    private final RecordingExceptionHandler defaultErrFailHandler = new RecordingExceptionHandler();
    private final RecordingExceptionHandler defaultErrOkHandler = new RecordingExceptionHandler();
    private final RecordingExceptionHandler handledHandler = new RecordingExceptionHandler();
    private final RecordingExceptionHandler handledOkHandler = new RecordingExceptionHandler();

    public static class FailingBean {
        @Consume("seda:consume?multipleConsumers=true")
        public void onMessage(String body) {
            throw new IllegalStateException("consume boom: " + body);
        }
    }

    @Test
    void testConsumeFailureReportedToConsumerExceptionHandler() throws Exception {
        CamelPostProcessorHelper helper = new CamelPostProcessorHelper(context);
        FailingBean failingBean = new FailingBean();
        Method method = failingBean.getClass().getMethod("onMessage", String.class);
        helper.consumerInjection(method, failingBean, "failingBean");

        SedaEndpoint endpoint = context.getEndpoint("seda:consume?multipleConsumers=true", SedaEndpoint.class);
        await().atMost(10, TimeUnit.SECONDS).until(() -> endpoint.getConsumers().size() == 2);
        for (SedaConsumer consumer : endpoint.getConsumers()) {
            if ("consumeOk".equals(consumer.getRouteId())) {
                consumer.setExceptionHandler(consumeOkHandler);
            } else {
                consumer.setExceptionHandler(consumeFailHandler);
            }
        }

        getMockEndpoint("mock:consumeOk").expectedBodiesReceived("hello");
        template.requestBody("seda:consume?multipleConsumers=true", "hello");

        assertMockEndpointsSatisfied();

        assertEquals(1, consumeFailHandler.errors.size());
        RecordedError error = consumeFailHandler.errors.get(0);
        assertEquals("Error processing exchange", error.message());
        assertInstanceOf(IllegalStateException.class, error.cause());
        assertEquals("consume boom: hello", error.cause().getMessage());
        assertTrue(consumeOkHandler.errors.isEmpty());
    }

    @Test
    void testNoErrorHandlerRouteFailureReportedToConsumerExceptionHandler() throws Exception {
        SedaEndpoint endpoint = context.getEndpoint("seda:noerr?multipleConsumers=true", SedaEndpoint.class);
        assertEquals(2, endpoint.getConsumers().size());
        for (SedaConsumer consumer : endpoint.getConsumers()) {
            if ("noErrFail".equals(consumer.getRouteId())) {
                consumer.setExceptionHandler(noErrFailHandler);
            } else {
                consumer.setExceptionHandler(noErrOkHandler);
            }
        }

        getMockEndpoint("mock:noErrOk").expectedBodiesReceived("hello");
        template.requestBody("seda:noerr?multipleConsumers=true", "hello");

        assertMockEndpointsSatisfied();

        assertEquals(1, noErrFailHandler.errors.size());
        RecordedError error = noErrFailHandler.errors.get(0);
        assertEquals("Error processing exchange", error.message());
        assertInstanceOf(IllegalStateException.class, error.cause());
        assertEquals("route boom", error.cause().getMessage());
        assertTrue(noErrOkHandler.errors.isEmpty());
    }

    @Test
    void testDefaultErrorHandlerRouteFailureReportedToConsumerExceptionHandler() throws Exception {
        SedaEndpoint endpoint = context.getEndpoint("seda:defaulterr?multipleConsumers=true", SedaEndpoint.class);
        assertEquals(2, endpoint.getConsumers().size());
        for (SedaConsumer consumer : endpoint.getConsumers()) {
            if ("defaultErrFail".equals(consumer.getRouteId())) {
                consumer.setExceptionHandler(defaultErrFailHandler);
            } else {
                consumer.setExceptionHandler(defaultErrOkHandler);
            }
        }

        getMockEndpoint("mock:defaultErrOk").expectedBodiesReceived("hello");
        template.requestBody("seda:defaulterr?multipleConsumers=true", "hello");

        assertMockEndpointsSatisfied();

        assertEquals(1, defaultErrFailHandler.errors.size());
        RecordedError error = defaultErrFailHandler.errors.get(0);
        assertEquals("Error processing exchange", error.message());
        assertInstanceOf(IllegalStateException.class, error.cause());
        assertEquals("default boom", error.cause().getMessage());
        assertTrue(defaultErrOkHandler.errors.isEmpty());
    }

    @Test
    void testHandledExceptionNotReportedToConsumerExceptionHandler() throws Exception {
        SedaEndpoint endpoint = context.getEndpoint("seda:handled?multipleConsumers=true", SedaEndpoint.class);
        assertEquals(2, endpoint.getConsumers().size());
        for (SedaConsumer consumer : endpoint.getConsumers()) {
            if ("handledFail".equals(consumer.getRouteId())) {
                consumer.setExceptionHandler(handledHandler);
            } else {
                consumer.setExceptionHandler(handledOkHandler);
            }
        }

        getMockEndpoint("mock:handled").expectedBodiesReceived("hello");
        getMockEndpoint("mock:handledOk").expectedBodiesReceived("hello");
        template.requestBody("seda:handled?multipleConsumers=true", "hello");

        assertMockEndpointsSatisfied();
        assertTrue(handledHandler.errors.isEmpty());
        assertTrue(handledOkHandler.errors.isEmpty());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("seda:consume?multipleConsumers=true")
                        .routeId("consumeOk")
                        .to("mock:consumeOk");

                from("seda:noerr?multipleConsumers=true")
                        .routeId("noErrFail")
                        .errorHandler(noErrorHandler())
                        .throwException(new IllegalStateException("route boom"));

                from("seda:noerr?multipleConsumers=true")
                        .routeId("noErrOk")
                        .to("mock:noErrOk");

                from("seda:defaulterr?multipleConsumers=true")
                        .routeId("defaultErrFail")
                        .throwException(new IllegalStateException("default boom"));

                from("seda:defaulterr?multipleConsumers=true")
                        .routeId("defaultErrOk")
                        .to("mock:defaultErrOk");

                from("seda:handled?multipleConsumers=true")
                        .routeId("handledFail")
                        .onException(IllegalStateException.class).handled(true).to("mock:handled").end()
                        .throwException(new IllegalStateException("handled boom"));

                from("seda:handled?multipleConsumers=true")
                        .routeId("handledOk")
                        .to("mock:handledOk");
            }
        };
    }

    private record RecordedError(String message, Exchange exchange, Throwable cause) {
    }

    private static final class RecordingExceptionHandler implements ExceptionHandler {

        private final List<RecordedError> errors = new CopyOnWriteArrayList<>();

        @Override
        public void handleException(Throwable exception) {
            errors.add(new RecordedError(null, null, exception));
        }

        @Override
        public void handleException(String message, Throwable exception) {
            errors.add(new RecordedError(message, null, exception));
        }

        @Override
        public void handleException(String message, Exchange exchange, Throwable exception) {
            errors.add(new RecordedError(message, exchange, exception));
        }
    }
}
