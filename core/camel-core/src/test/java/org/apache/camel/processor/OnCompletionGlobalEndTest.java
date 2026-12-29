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

import java.io.StringReader;
import java.util.List;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.builder.RouteConfigurationBuilder;
import org.apache.camel.model.RouteConfigurationDefinition;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.xml.in.ModelParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A global onCompletion has no parent, so end() has no block to close on a route (CAMEL-28986).
 */
public class OnCompletionGlobalEndTest extends ContextTestSupport {

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    public void testEnd() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                onCompletion().to("mock:sync").end();

                from("direct:start").to("mock:result");
            }
        });
        context.start();

        getMockEndpoint("mock:sync").expectedBodiesReceived("Hello World");
        getMockEndpoint("mock:result").expectedBodiesReceived("Hello World");

        template.sendBody("direct:start", "Hello World");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testEndAfterNestedBlock() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                onCompletion()
                        .filter(body().contains("Camel")).to("mock:filtered").end()
                        .to("mock:sync")
                        .end();

                from("direct:start").to("mock:result");
            }
        });
        context.start();

        getMockEndpoint("mock:filtered").expectedBodiesReceived("Hello Camel");
        // the filter was closed by its own end(), so this step runs for every message
        getMockEndpoint("mock:sync").expectedBodiesReceived("Hello World", "Hello Camel");
        getMockEndpoint("mock:result").expectedBodiesReceived("Hello World", "Hello Camel");

        template.sendBody("direct:start", "Hello World");
        template.sendBody("direct:start", "Hello Camel");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testChainedGlobalOnCompletionRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                onCompletion().onCompleteOnly().to("mock:ok")
                        .onCompletion().onFailureOnly().to("mock:fail");

                from("direct:start").to("mock:result");
            }
        }));
        assertTrue(e.getMessage().contains("cannot be nested inside another onCompletion"), e.getMessage());
        assertTrue(e.getMessage().contains("own statement"), e.getMessage());
    }

    @Test
    public void testChainedGlobalOnCompletionWithEndRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                onCompletion().onCompleteOnly().to("mock:ok").end()
                        .onCompletion().onFailureOnly().to("mock:fail");

                from("direct:start").to("mock:result");
            }
        }));
        assertTrue(e.getMessage().contains("cannot be nested inside another onCompletion"), e.getMessage());
    }

    @Test
    public void testChainedRouteConfigurationOnCompletionRejected() {
        IllegalArgumentException e
                = assertThrows(IllegalArgumentException.class, () -> context.addRoutes(new RouteConfigurationBuilder() {
                    @Override
                    public void configuration() {
                        routeConfiguration().onCompletion().onCompleteOnly().to("mock:ok")
                                .onCompletion().onFailureOnly().to("mock:fail");
                    }
                }));
        assertTrue(e.getMessage().contains("cannot be nested inside another onCompletion"), e.getMessage());
    }

    @Test
    public void testChainedNamedRouteConfigurationOnCompletionWithEndRejected() {
        IllegalArgumentException e
                = assertThrows(IllegalArgumentException.class, () -> context.addRoutes(new RouteConfigurationBuilder() {
                    @Override
                    public void configuration() {
                        routeConfiguration("cfg").onCompletion().onCompleteOnly().to("mock:ok").end()
                                .onCompletion().onFailureOnly().to("mock:fail");
                    }
                }));
        assertTrue(e.getMessage().contains("cannot be nested inside another onCompletion"), e.getMessage());
    }

    @Test
    public void testChainedRouteOnCompletionWithoutEndRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .onCompletion().onCompleteOnly().to("mock:ok")
                        .onCompletion().onFailureOnly().to("mock:fail")
                        .end()
                        .to("mock:result");
            }
        }));
        assertTrue(e.getMessage().contains("cannot be nested inside another onCompletion"), e.getMessage());
    }

    @Test
    public void testSeparateGlobalOnCompletionsBothRun() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                onCompletion().onCompleteOnly().to("mock:ok");
                onCompletion().onFailureOnly().to("mock:fail");

                from("direct:start")
                        .choice()
                        .when(body().isEqualTo("boom")).throwException(new IllegalStateException("boom"))
                        .otherwise().to("mock:result");
            }
        });
        context.start();

        getMockEndpoint("mock:ok").expectedBodiesReceived("Hello");
        getMockEndpoint("mock:result").expectedBodiesReceived("Hello");
        getMockEndpoint("mock:fail").expectedBodiesReceived("boom");

        template.sendBody("direct:start", "Hello");
        template.send("direct:start", ex -> ex.getMessage().setBody("boom"));

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testXmlRouteNestedOnCompletionRejected() throws Exception {
        String xml = """
                <routes xmlns="http://camel.apache.org/schema/spring">
                    <route id="nested">
                        <from uri="direct:start"/>
                        <onCompletion onCompleteOnly="true">
                            <to uri="mock:ok"/>
                            <onCompletion onFailureOnly="true">
                                <to uri="mock:fail"/>
                            </onCompletion>
                        </onCompletion>
                        <to uri="mock:result"/>
                    </route>
                </routes>
                """;
        List<RouteDefinition> routes = new ModelParser(new StringReader(xml)).parseRoutesDefinition().orElseThrow().getRoutes();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> {
            context.addRouteDefinitions(routes);
            context.start();
        });
        assertTrue(e.getMessage().contains("cannot be nested inside another onCompletion"), e.getMessage());
    }

    @Test
    public void testXmlRouteConfigurationNestedOnCompletionRejected() throws Exception {
        String xml = """
                <routeConfigurations xmlns="http://camel.apache.org/schema/spring">
                    <routeConfiguration id="cfg">
                        <onCompletion onCompleteOnly="true">
                            <to uri="mock:ok"/>
                            <onCompletion onFailureOnly="true">
                                <to uri="mock:fail"/>
                            </onCompletion>
                        </onCompletion>
                    </routeConfiguration>
                </routeConfigurations>
                """;
        List<RouteConfigurationDefinition> configs = new ModelParser(new StringReader(xml))
                .parseRouteConfigurationsDefinition().orElseThrow().getRouteConfigurations();
        context.addRouteConfigurations(configs);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeConfigurationId("cfg").to("mock:result");
            }
        }));
        assertTrue(e.getMessage().contains("cannot be nested inside another onCompletion"), e.getMessage());
    }

    @Test
    public void testXmlRouteConfigurationNestedOnCompletionRejectedWithRouteOnCompletion() throws Exception {
        String xml = """
                <routeConfigurations xmlns="http://camel.apache.org/schema/spring">
                    <routeConfiguration id="cfg">
                        <onCompletion onCompleteOnly="true">
                            <to uri="mock:ok"/>
                            <onCompletion onFailureOnly="true">
                                <to uri="mock:fail"/>
                            </onCompletion>
                        </onCompletion>
                    </routeConfiguration>
                </routeConfigurations>
                """;
        List<RouteConfigurationDefinition> configs = new ModelParser(new StringReader(xml))
                .parseRouteConfigurationsDefinition().orElseThrow().getRouteConfigurations();
        context.addRouteConfigurations(configs);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .routeConfigurationId("cfg")
                        .onCompletion().to("mock:route").end()
                        .to("mock:result");
            }
        }));
        assertTrue(e.getMessage().contains("cannot be nested inside another onCompletion"), e.getMessage());
    }
}
