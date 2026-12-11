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

import java.util.List;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.BacklogTracer;
import org.apache.camel.spi.BacklogTracerEventMessage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The traced events of an exchange all have its breadcrumb, also the events after the error handler replaced the
 * message with the original message, which does not have the breadcrumbId header that Camel generated. A breadcrumb
 * that changes on the way does not stop the latest message history from completing.
 */
public class BacklogTracerBreadcrumbUseOriginalMessageTest extends ContextTestSupport {

    @Test
    public void testEventsAfterTheOriginalMessageIsRestoredHaveTheBreadcrumb() throws Exception {
        BacklogTracer tracer = context.getCamelContextExtension().getContextPlugin(BacklogTracer.class);
        tracer.setEnabled(true);
        getMockEndpoint("mock:handled").expectedMessageCount(1);

        Exchange out = template.send("direct:start", e -> e.getIn().setBody("Hello"));

        assertMockEndpointsSatisfied();
        // a dump takes the messages out of the tracer
        List<BacklogTracerEventMessage> events = tracer.dumpAllTracedMessages();
        assertTrue(events.stream().anyMatch(e -> "handled".equals(e.getToNode())),
                "Should have traced the step of onException");
        for (BacklogTracerEventMessage event : events) {
            assertEquals(out.getExchangeId(), event.getBreadcrumbId(),
                    "Breadcrumb of the event at " + event.getToNode());
        }
    }

    @Test
    public void testLatestHistoryWhenTheRouteSetsItsOwnBreadcrumb() throws Exception {
        assertLatestHistoryIsOfEachExchange("direct:override");
    }

    @Test
    public void testLatestHistoryWhenTheRouteSetsItsOwnBreadcrumbAndFails() throws Exception {
        assertLatestHistoryIsOfEachExchange("direct:overrideFail");
    }

    private void assertLatestHistoryIsOfEachExchange(String uri) {
        BacklogTracer tracer = context.getCamelContextExtension().getContextPlugin(BacklogTracer.class);
        // the breadcrumb of the exchange changes on the way, which must not stop the history from completing
        for (int i = 0; i < 2; i++) {
            Exchange out = template.send(uri, e -> e.getIn().setBody("Hello"));

            List<BacklogTracerEventMessage> history = tracer.dumpLatestMessageHistory();
            assertFalse(history.isEmpty(), "Should have the history of exchange " + i);
            assertEquals(out.getExchangeId(), history.get(0).getExchangeId());
            assertTrue(history.get(history.size() - 1).isLast());
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                context.setUseBreadcrumb(true);
                context.setBacklogTracing(true);
                context.setMessageHistory(true);

                onException(IllegalStateException.class).handled(true).useOriginalMessage()
                        .to("mock:handled").id("handled");

                from("direct:start")
                        .setHeader("foo", constant("bar")).id("setFoo")
                        .throwException(new IllegalStateException("Forced")).id("thrower");

                from("direct:override")
                        .setHeader(Exchange.BREADCRUMB_ID, constant("custom"))
                        .to("mock:override");

                from("direct:overrideFail")
                        .setHeader(Exchange.BREADCRUMB_ID, constant("custom"))
                        .throwException(new IllegalStateException("Forced"));
            }
        };
    }
}
