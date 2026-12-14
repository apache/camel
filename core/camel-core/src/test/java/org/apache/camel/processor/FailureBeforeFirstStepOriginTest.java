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

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A failure that happened before the first step of the route (here the input type validation, as the rest binding does
 * for an invalid request body) is reported at the route input, not at the first step, which did not run.
 */
public class FailureBeforeFirstStepOriginTest extends ContextTestSupport {

    private final AtomicInteger firstStepRuns = new AtomicInteger();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        // the failure origin comes from the message history
        context.setMessageHistory(true);
        return context;
    }

    @Test
    public void testDefaultErrorHandler() {
        Exchange out = template.request("direct:simple", e -> e.getIn().setBody("Hello"));

        assertTrue(out.isFailed());
        assertEquals(0, firstStepRuns.get());
        assertEquals("simple", out.getProperty(Exchange.FAILURE_ROUTE_ID));
        // the route input, not the first step (step1) that did not run
        assertEquals("simple", out.getProperty(Exchange.FAILURE_NODE_ID));
    }

    @Test
    public void testDeadLetterChannel() throws Exception {
        MockEndpoint dead = getMockEndpoint("mock:dead");
        dead.expectedMessageCount(1);

        template.sendBody("direct:dlc", "Hello");

        dead.assertIsSatisfied();
        Exchange failed = dead.getReceivedExchanges().get(0);
        assertEquals("dlc", failed.getProperty(Exchange.FAILURE_ROUTE_ID));
        assertEquals("dlc", failed.getProperty(Exchange.FAILURE_NODE_ID));
    }

    @Test
    public void testFailureInStepIsStillReportedAtTheStep() {
        Exchange out = template.request("direct:step", e -> e.getIn().setBody("Hello"));

        assertTrue(out.isFailed());
        assertEquals("boom", out.getProperty(Exchange.FAILURE_NODE_ID));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // the input type is validated before the first step, and no validator is registered for it, so the
                // exchange is failed before the first step runs
                from("direct:simple").routeId("simple").inputTypeWithValidate("xml:Order")
                        .process(e -> firstStepRuns.incrementAndGet()).id("step1");

                from("direct:dlc").routeId("dlc").errorHandler(deadLetterChannel("mock:dead"))
                        .inputTypeWithValidate("xml:Order")
                        .process(e -> firstStepRuns.incrementAndGet()).id("step1dlc");

                from("direct:step").routeId("step").to("mock:before").id("before")
                        .throwException(new IllegalArgumentException("Forced")).id("boom");
            }
        };
    }
}
