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

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The Chunk EIP is implemented by camel-langchain4j-chunker: without it, a route with the EIP fails to start, and says
 * which dependency to add.
 */
class ChunkWithoutModuleTest {

    private static final String MESSAGE = "Cannot find camel-langchain4j-chunker on the classpath, which the Chunk EIP"
                                          + " needs: add the dependency org.apache.camel:camel-langchain4j-chunker";

    @Test
    void aRouteWithTheEipFailsToStart() {
        assertFailsToStart(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").chunk(chunker().recursive().maxSegmentSize(10).end()).to("mock:result");
            }
        });
    }

    @Test
    void aNestedEipFailsToStart() {
        assertFailsToStart(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").filter(simple("${body} != null"))
                        .chunk(chunker().word().maxSegmentSize(10).end()).end();
            }
        });
    }

    @Test
    void theModelIsBuiltWithoutTheModule() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            RouteBuilder routes = new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").routeId("chunked").chunk(chunker().line().maxSegmentSize(10).end());
                }
            };
            routes.setCamelContext(context);
            routes.configure();
            assertThat(routes.getRouteCollection().getRoutes()).singleElement()
                    .satisfies(route -> assertThat(route.getOutputs()).singleElement()
                            .satisfies(step -> assertThat(step.getShortName()).isEqualTo("chunker")));
        }
    }

    private static void assertFailsToStart(RouteBuilder routes) {
        assertThatThrownBy(() -> {
            try (CamelContext context = new DefaultCamelContext()) {
                context.addRoutes(routes);
                context.start();
            }
        }).hasStackTraceContaining(MESSAGE);
    }
}
