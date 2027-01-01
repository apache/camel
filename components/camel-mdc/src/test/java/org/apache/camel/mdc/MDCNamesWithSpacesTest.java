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

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class MDCNamesWithSpacesTest extends CamelTestSupport {

    private volatile Map<String, String> mdc;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        MDCService mdcSvc = new MDCService();
        mdcSvc.setCustomHeaders("head1, head2 , my*, CAMEL_TRACE_ID");
        mdcSvc.setCustomProperties("prop1, prop2");
        CamelContext context = super.createCamelContext();
        CamelContextAware.trySetCamelContext(mdcSvc, context);
        mdcSvc.init(context);
        return context;
    }

    @Test
    void testSpacesAroundNames() {
        template.sendBody("direct:start", "Hello");

        assertEquals("Header1", mdc.get("head1"));
        assertEquals("Header2", mdc.get("head2"));
        assertEquals("Header3", mdc.get("myHead"));
        assertEquals("Property1", mdc.get("prop1"));
        assertEquals("Property2", mdc.get("prop2"));
        // the id that the tracer keeps on the exchange
        assertEquals("trace1", mdc.get("CAMEL_TRACE_ID"));
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .process(e -> e.setProperty(ExchangePropertyKey.TELEMETRY_TRACE_ID, "trace1"))
                        .setHeader("head1", constant("Header1"))
                        .setHeader("head2", constant("Header2"))
                        .setHeader("myHead", constant("Header3"))
                        .setProperty("prop1", constant("Property1"))
                        .setProperty("prop2", constant("Property2"))
                        .process(e -> mdc = MDC.getCopyOfContextMap());
            }
        };
    }
}
