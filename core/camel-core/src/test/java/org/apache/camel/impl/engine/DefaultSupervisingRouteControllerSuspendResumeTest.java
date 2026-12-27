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

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.Consumer;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.ServiceStatus;
import org.apache.camel.StatefulService;
import org.apache.camel.Suspendable;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.SupervisingRouteController;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.support.DefaultEndpoint;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A route that the supervising route controller suspended is resumed, not started again.
 */
public class DefaultSupervisingRouteControllerSuspendResumeTest extends ContextTestSupport {

    private final AtomicInteger starts = new AtomicInteger();
    private final AtomicInteger resumes = new AtomicInteger();

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    public void testResumeRouteResumesTheSuspendedRoute() throws Exception {
        SupervisingRouteController src = context.getRouteController().supervising();
        src.setInitialDelay(0);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(new CountingEndpoint("counting:foo", getContext())).routeId("foo").to("mock:foo");
            }
        });
        context.start();
        await().atMost(10, TimeUnit.SECONDS)
                .until(() -> context.getRouteController().getRouteStatus("foo") == ServiceStatus.Started);
        assertEquals(1, starts.get());

        context.getRouteController().suspendRoute("foo");
        assertEquals(ServiceStatus.Suspended, context.getRouteController().getRouteStatus("foo"));

        context.getRouteController().resumeRoute("foo");
        assertEquals(ServiceStatus.Started, context.getRouteController().getRouteStatus("foo"));

        // the consumer is resumed, not started again
        assertEquals(1, resumes.get());
        assertEquals(1, starts.get());
        // and the route itself is resumed too (starting the suspended route resumed only its consumer)
        StatefulService route = (StatefulService) context.getRoute("foo");
        assertEquals(ServiceStatus.Started, route.getStatus());
    }

    private final class CountingEndpoint extends DefaultEndpoint {

        CountingEndpoint(String uri, CamelContext camelContext) {
            setEndpointUri(uri);
            setCamelContext(camelContext);
        }

        @Override
        public Producer createProducer() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Consumer createConsumer(Processor processor) {
            return new CountingConsumer(this, processor);
        }
    }

    private final class CountingConsumer extends DefaultConsumer implements Suspendable {

        CountingConsumer(CountingEndpoint endpoint, Processor processor) {
            super(endpoint, processor);
        }

        @Override
        protected void doStart() throws Exception {
            super.doStart();
            starts.incrementAndGet();
        }

        @Override
        protected void doResume() throws Exception {
            super.doResume();
            resumes.incrementAndGet();
        }
    }
}
