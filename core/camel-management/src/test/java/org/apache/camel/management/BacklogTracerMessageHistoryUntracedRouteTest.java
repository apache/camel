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
package org.apache.camel.management;

import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.rest.DummyRestConsumerFactory;
import org.apache.camel.spi.BacklogTracer;
import org.apache.camel.spi.BacklogTracerEventMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The latest message history begins at the first traced route when the exchange came from a route that the tracer does
 * not trace.
 */
@DisabledOnOs(OS.AIX)
public class BacklogTracerMessageHistoryUntracedRouteTest extends ManagementTestSupport {

    @Test
    public void testFromRestRoute() {
        template.requestBody("seda:get-say-hello", "Hello");

        assertHistoryOfSubRoute();
    }

    @Test
    public void testFromTemplateRoute() {
        template.sendBody("direct:fromTemplate", "Hello");

        assertHistoryOfSubRoute();
    }

    @Test
    public void testFromRouteExcludedByPattern() {
        getTracer().setTracePattern("sub*");

        template.sendBody("direct:excluded", "Hello");

        assertHistoryOfSubRoute();
    }

    private BacklogTracer getTracer() {
        return context.getCamelContextExtension().getContextPlugin(BacklogTracer.class);
    }

    private void assertHistoryOfSubRoute() {
        List<BacklogTracerEventMessage> events = getTracer().dumpLatestMessageHistory();
        assertFalse(events.isEmpty());
        assertTrue(events.get(0).isFirst());
        assertEquals("sub", events.get(0).getRouteId());
        assertTrue(events.get(events.size() - 1).isLast());
        assertEquals("sub", events.get(events.size() - 1).getRouteId());
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getRegistry().bind("dummy-test", new DummyRestConsumerFactory());
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                context.setUseBreadcrumb(false);
                context.setBacklogTracing(true);
                context.setMessageHistory(true);
                // rest routes are traced by default
                context.setBacklogTracingRests(false);

                restConfiguration().host("localhost").inlineRoutes(false);
                rest("/say/hello").get().to("direct:sub");

                routeTemplate("myTemplate")
                        .from("direct:fromTemplate")
                        .to("direct:sub");
                templatedRoute("myTemplate").routeId("templated");

                from("direct:excluded").routeId("excluded")
                        .to("direct:sub");

                from("direct:sub").routeId("sub")
                        .to("mock:result");
            }
        };
    }
}
