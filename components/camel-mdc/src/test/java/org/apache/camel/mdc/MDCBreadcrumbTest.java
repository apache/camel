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

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.ExchangeTestSupport;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The breadcrumb stays in the MDC when the message no longer has the breadcrumbId header.
 */
public class MDCBreadcrumbTest extends ExchangeTestSupport {

    // the breadcrumb in the MDC, as seen by the steps of the routes
    private final Map<String, String> seen = new ConcurrentHashMap<>();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        MDCService mdcSvc = new MDCService();
        CamelContext context = super.createCamelContext();
        context.setUseBreadcrumb(true);
        CamelContextAware.trySetCamelContext(mdcSvc, context);
        mdcSvc.init(context);
        return context;
    }

    @Test
    void testOnExceptionUseOriginalMessage() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:handled");
        mock.expectedMessageCount(1);

        Exchange out = template.send("direct:fail", e -> e.getIn().setBody("Hello"));

        mock.assertIsSatisfied();
        assertEquals(out.getExchangeId(), seen.get("route"));
        assertEquals(out.getExchangeId(), seen.get("onException"));
        // the original message is restored as it was received, without the breadcrumb that Camel generated
        assertNull(mock.getReceivedExchanges().get(0).getIn().getHeader(Exchange.BREADCRUMB_ID));
    }

    @Test
    void testHeadersRemoved() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:removed");
        mock.expectedMessageCount(1);

        Exchange out = template.send("direct:removed", e -> e.getIn().setBody("Hello"));

        mock.assertIsSatisfied();
        assertEquals(out.getExchangeId(), seen.get("removed"));
        assertNull(mock.getReceivedExchanges().get(0).getIn().getHeader(Exchange.BREADCRUMB_ID));
    }

    @Test
    void testHeaderSetByTheRouteWinsAndIsKept() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:override");
        mock.expectedMessageCount(1);

        template.send("direct:override", e -> e.getIn().setBody("Hello"));

        mock.assertIsSatisfied();
        assertEquals("custom", seen.get("override"));
        assertEquals("custom", seen.get("overrideRemoved"));
    }

    private Processor see(String name) {
        return e -> {
            String breadcrumb = MDC.get(MDCService.MDC_BREADCRUMB_ID);
            if (breadcrumb != null) {
                seen.put(name, breadcrumb);
            }
        };
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                onException(IllegalStateException.class).handled(true).useOriginalMessage()
                        .process(see("onException"))
                        .to("mock:handled");

                from("direct:fail")
                        .process(see("route"))
                        .throwException(new IllegalStateException("Forced"));

                from("direct:removed")
                        .removeHeaders("*")
                        .process(see("removed"))
                        .to("mock:removed");

                from("direct:override")
                        .setHeader(Exchange.BREADCRUMB_ID, constant("custom"))
                        .process(see("override"))
                        .removeHeaders("*")
                        .process(see("overrideRemoved"))
                        .to("mock:override");
            }
        };
    }

}
