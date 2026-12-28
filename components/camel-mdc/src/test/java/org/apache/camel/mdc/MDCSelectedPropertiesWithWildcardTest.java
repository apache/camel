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
package org.apache.camel.mdc;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.ExchangeTestSupport;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

public class MDCSelectedPropertiesWithWildcardTest extends ExchangeTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        MDCService mdcSvc = new MDCService();
        mdcSvc.setCustomProperties("prop*_filter,more*,*_ID,exact");
        CamelContext context = super.createCamelContext();
        CamelContextAware.trySetCamelContext(mdcSvc, context);
        mdcSvc.init(context);
        return context;
    }

    @Test
    void testRouteSingleRequest() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:assertMdc");
        mock.expectedMessageCount(1);

        mock.whenAnyExchangeReceived(exchange -> {
            // Required MDC entries
            assertNotNull(MDC.get(MDCService.MDC_MESSAGE_ID), "MDC_MESSAGE_ID should be set");
            assertNotNull(MDC.get(MDCService.MDC_EXCHANGE_ID), "MDC_EXCHANGE_ID should be set");
            assertNotNull(MDC.get(MDCService.MDC_ROUTE_ID), "MDC_ROUTE_ID should be set");
            assertNotNull(MDC.get(MDCService.MDC_CAMEL_CONTEXT_ID), "MDC_CAMEL_CONTEXT_ID should be set");

            // Properties propagated to MDC
            assertEquals("Property1", MDC.get("prop1_filter"));
            assertEquals("Property2", MDC.get("prop2_filter"));
            assertEquals("Property3", MDC.get("more_filter"));
            assertNull(MDC.get("prop4")); // intentionally not included

            // a pattern matches the whole name, not a part of it
            assertNull(MDC.get("xprop1_filter"));
            assertNull(MDC.get("nomore"));
            assertEquals("MyId", MDC.get("MY_ID"));
            assertNull(MDC.get("MY_ID_X"));
            assertEquals("Exact", MDC.get("exact"));
            assertNull(MDC.get("exactX"));
        });

        // Trigger the route
        template.request("direct:start", null);

        // Wait for assertions
        mock.assertIsSatisfied();
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .routeId("start")
                        .log("A message")
                        .setProperty("prop1_filter", constant("Property1"))
                        .setProperty("prop2_filter", constant("Property2"))
                        .setProperty("more_filter", constant("Property3"))
                        .setProperty("prop4", constant("Property4"))
                        .setProperty("xprop1_filter", constant("XProperty1"))
                        .setProperty("nomore", constant("NoMore"))
                        .setProperty("MY_ID", constant("MyId"))
                        .setProperty("MY_ID_X", constant("MyIdX"))
                        .setProperty("exact", constant("Exact"))
                        .setProperty("exactX", constant("ExactX"))
                        // No assertions inside the route
                        .to("mock:assertMdc")
                        .to("log:info");
            }
        };
    }

}
