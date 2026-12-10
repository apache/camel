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
package org.apache.camel.reifier;

import java.util.Set;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.debugger.DefaultBacklogDebugger;
import org.apache.camel.spi.BacklogDebugger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The first step of a route is the first step the route author wrote, not an onException, onCompletion, intercept,
 * interceptFrom or interceptSendToEndpoint that is added to the outputs of the route when it is prepared. The backlog
 * debugger uses it for the initial breakpoint on all routes.
 */
public class ProcessorReifierFirstStepTest extends ContextTestSupport {

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    private void assertFirstStep(RouteBuilder builder) throws Exception {
        // the debugger is in standby, so it does not suspend any message
        BacklogDebugger debugger = DefaultBacklogDebugger.createDebugger(context);
        debugger.setStandby(true);
        debugger.setInitialBreakpoints(BacklogDebugger.BREAKPOINT_ALL_ROUTES);
        context.addService(debugger);
        context.setDebugging(true);

        context.addRoutes(builder);
        context.start();
        assertEquals(Set.of("a1"), debugger.getBreakpoints());
    }

    @Test
    public void testRoute() throws Exception {
        assertFirstStep(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:a").routeId("a").to("mock:a1").id("a1").to("mock:a2").id("a2");
            }
        });
    }

    @Test
    public void testOnException() throws Exception {
        assertFirstStep(new RouteBuilder() {
            @Override
            public void configure() {
                onException(Exception.class).to("mock:error").id("error");

                from("direct:a").routeId("a").to("mock:a1").id("a1").to("mock:a2").id("a2");
            }
        });
    }

    @Test
    public void testOnCompletion() throws Exception {
        assertFirstStep(new RouteBuilder() {
            @Override
            public void configure() {
                onCompletion().id("oc").to("mock:done").id("done");

                from("direct:a").routeId("a").to("mock:a1").id("a1").to("mock:a2").id("a2");
            }
        });
    }

    @Test
    public void testIntercept() throws Exception {
        assertFirstStep(new RouteBuilder() {
            @Override
            public void configure() {
                intercept().id("icp").to("mock:intercept").id("intercepted");

                from("direct:a").routeId("a").to("mock:a1").id("a1").to("mock:a2").id("a2");
            }
        });
    }

    @Test
    public void testInterceptFrom() throws Exception {
        assertFirstStep(new RouteBuilder() {
            @Override
            public void configure() {
                interceptFrom().id("ifrom").to("mock:from").id("from");

                from("direct:a").routeId("a").to("mock:a1").id("a1").to("mock:a2").id("a2");
            }
        });
    }

    @Test
    public void testInterceptSendToEndpoint() throws Exception {
        assertFirstStep(new RouteBuilder() {
            @Override
            public void configure() {
                interceptSendToEndpoint("mock:a2").id("ise").to("mock:sent").id("sent");

                from("direct:a").routeId("a").to("mock:a1").id("a1").to("mock:a2").id("a2");
            }
        });
    }

    @Test
    public void testAll() throws Exception {
        assertFirstStep(new RouteBuilder() {
            @Override
            public void configure() {
                onException(Exception.class).to("mock:error").id("error");
                onCompletion().id("oc").to("mock:done").id("done");
                intercept().id("icp").to("mock:intercept").id("intercepted");
                interceptFrom().id("ifrom").to("mock:from").id("from");
                interceptSendToEndpoint("mock:a2").id("ise").to("mock:sent").id("sent");

                from("direct:a").routeId("a").to("mock:a1").id("a1").to("mock:a2").id("a2");
            }
        });
    }
}
