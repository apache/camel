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

public class MDCSelectedHeadersWithWildcardTest extends ExchangeTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        MDCService mdcSvc = new MDCService();
        mdcSvc.setCustomHeaders("head*_filter,*_ID,orderId,start*end,ab*ba");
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

            // Headers propagated to MDC
            assertEquals("Header1", MDC.get("head1_filter"));
            assertEquals("Header2", MDC.get("head2_filter"));
            assertNull(MDC.get("head3_noFilter")); // note: intentionally not included

            // a pattern matches the whole name, not a part of it
            assertNull(MDC.get("xhead1_filter"));
            assertNull(MDC.get("head1_filterx"));
            assertEquals("MyId", MDC.get("MY_ID"));
            assertNull(MDC.get("MY_ID_X"));
            assertEquals("OrderId", MDC.get("orderId"));
            assertNull(MDC.get("orderIdX"));
            assertEquals("StartMiddleEnd", MDC.get("start_middle_end"));
            assertEquals("StartEnd", MDC.get("startend"));
            assertNull(MDC.get("xstart_end"));
            assertNull(MDC.get("start_endx"));
            assertEquals("AbBa", MDC.get("ab_ba"));
            assertNull(MDC.get("aba")); // the first and last part cannot overlap
        });

        // Trigger the route
        template.request("direct:start", null);

        // Wait for expectations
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
                        .setHeader("head1_filter", constant("Header1"))
                        .setHeader("head2_filter", constant("Header2"))
                        .setHeader("head3_noFilter", constant("Header3"))
                        .setHeader("xhead1_filter", constant("XHeader1"))
                        .setHeader("head1_filterx", constant("Header1X"))
                        .setHeader("MY_ID", constant("MyId"))
                        .setHeader("MY_ID_X", constant("MyIdX"))
                        .setHeader("orderId", constant("OrderId"))
                        .setHeader("orderIdX", constant("OrderIdX"))
                        .setHeader("start_middle_end", constant("StartMiddleEnd"))
                        .setHeader("startend", constant("StartEnd"))
                        .setHeader("xstart_end", constant("XStartEnd"))
                        .setHeader("start_endx", constant("StartEndX"))
                        .setHeader("ab_ba", constant("AbBa"))
                        .setHeader("aba", constant("Aba"))
                        .to("mock:assertMdc")
                        .to("log:info");
            }
        };
    }

}
