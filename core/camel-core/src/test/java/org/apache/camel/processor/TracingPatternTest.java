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
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.engine.DefaultTracer;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The tracing pattern of the CamelContext (camel.main.tracingPattern) is used by the tracer.
 */
class TracingPatternTest extends ContextTestSupport {

    private final List<String> lines = new CopyOnWriteArrayList<>();

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    void onlyTheRouteThatMatches() throws Exception {
        sendWithPattern("invoice");

        assertThat(lines).hasSize(3);
        assertThat(lines).allMatch(l -> l.contains("[invoice"));
        assertThat(lines.get(0)).startsWith("--->");
        assertThat(lines.get(1)).contains("to[mock:invoice]");
        assertThat(lines.get(2)).startsWith("<---");
    }

    @Test
    void onlyTheNodesThatMatch() throws Exception {
        sendWithPattern("myLog,myMock");

        assertThat(lines).hasSize(2);
        assertThat(lines.get(0)).contains("[orders", "log");
        assertThat(lines.get(1)).contains("[invoice", "to[mock:invoice]");
    }

    @Test
    void allWithoutAPattern() throws Exception {
        sendWithPattern(null);

        assertThat(lines).hasSize(7);
    }

    private void sendWithPattern(String pattern) throws Exception {
        CamelContext camel = context;
        camel.setTracing(true);
        camel.setTracingPattern(pattern);
        camel.setTracer(new DefaultTracer() {
            @Override
            protected void dumpTrace(String out, Object node) {
                lines.add(out);
            }
        });
        camel.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:orders").routeId("orders")
                        .log("order").id("myLog")
                        .to("direct:invoice");

                from("direct:invoice").routeId("invoice")
                        .to("mock:invoice").id("myMock");
            }
        });
        camel.start();

        getMockEndpoint("mock:invoice").expectedMessageCount(1);
        template.sendBody("direct:orders", "Hello");
        assertMockEndpointsSatisfied();
    }
}
