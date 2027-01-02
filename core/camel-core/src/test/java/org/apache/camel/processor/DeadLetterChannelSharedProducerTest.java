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

import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.Producer;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.support.DefaultProducer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The error handlers of the steps of a route share the producer to the dead letter endpoint.
 */
class DeadLetterChannelSharedProducerTest extends ContextTestSupport {

    private final AtomicInteger created = new AtomicInteger();
    private final AtomicInteger running = new AtomicInteger();

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    void oneProducerForEachRoute() throws Exception {
        start(new RouteBuilder() {
            @Override
            public void configure() {
                errorHandler(deadLetterChannel("mock:dead"));

                from("direct:a").routeId("a")
                        .to("mock:a1")
                        .choice().when(body().isEqualTo("nested")).throwException(new IllegalStateException("Nested")).end()
                        .split(body()).to("mock:a2").end()
                        .throwException(new IllegalStateException("Last"));

                from("direct:b").routeId("b")
                        .to("mock:b1")
                        .throwException(new IllegalStateException("Forced"));
            }
        });
        assertEquals(2, running.get());

        sendToDead("direct:a", "nested");
        sendToDead("direct:a", "last");
        sendToDead("direct:b", "b");
        assertEquals(2, created.get());
    }

    @Test
    void restartAndRemoveRoute() throws Exception {
        start(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a")
                        .errorHandler(deadLetterChannel("mock:dead"))
                        .to("mock:a1")
                        .multicast().to("mock:a2", "mock:a3").end()
                        .throwException(new IllegalStateException("Forced"));
            }
        });
        assertEquals(1, running.get());

        context.getRouteController().stopRoute("a");
        context.getRouteController().startRoute("a");
        assertEquals(1, running.get());
        sendToDead("direct:a", "restarted");
        assertEquals(1, created.get());

        context.getRouteController().suspendRoute("a");
        context.getRouteController().resumeRoute("a");
        sendToDead("direct:a", "resumed");
        assertEquals(1, created.get());

        context.getRouteController().stopRoute("a");
        context.removeRoute("a");
        assertEquals(0, running.get());
    }

    @Test
    void routeWithItsOwnDeadLetterUri() throws Exception {
        start(new RouteBuilder() {
            @Override
            public void configure() {
                errorHandler(deadLetterChannel("mock:dead"));

                from("direct:a").routeId("a")
                        .to("mock:a1")
                        .throwException(new IllegalStateException("Forced"));

                from("direct:b").routeId("b")
                        .errorHandler(deadLetterChannel("mock:other"))
                        .to("mock:b1")
                        .throwException(new IllegalStateException("Forced"));
            }
        });
        assertEquals(1, running.get());

        getMockEndpoint("mock:other").expectedBodiesReceived("b");
        sendToDead("direct:a", "a");
        template.sendBody("direct:b", "b");
        MockEndpoint.assertIsSatisfied(context);
    }

    private void sendToDead(String uri, String body) throws Exception {
        MockEndpoint dead = getMockEndpoint("mock:dead");
        dead.reset();
        dead.expectedBodiesReceived(body);
        template.sendBody(uri, body);
        dead.assertIsSatisfied();
    }

    private void start(RouteBuilder routes) throws Exception {
        context.addEndpoint("mock://dead", new MockEndpoint("mock://dead", context.getComponent("mock")) {
            @Override
            public Producer createProducer() throws Exception {
                created.incrementAndGet();
                Producer mock = super.createProducer();
                return new DefaultProducer(this) {
                    @Override
                    public void process(Exchange exchange) throws Exception {
                        mock.process(exchange);
                    }

                    @Override
                    protected void doStart() {
                        running.incrementAndGet();
                    }

                    @Override
                    protected void doStop() {
                        running.decrementAndGet();
                    }
                };
            }
        });
        context.addRoutes(routes);
        context.start();
    }
}
