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
package org.apache.camel.model;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.RouteConfigurationsBuilder;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.builder.RouteConfigurationBuilder;
import org.apache.camel.support.OrderedComparator;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class RoutesConfigurationBuilderIdOrPatternTest extends ContextTestSupport {

    // unique per test class instance, so the warnings of other tests running at the same time are not counted
    private final String routeId = "route-config-warn-" + UUID.randomUUID();
    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private AbstractAppender appender;

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @BeforeEach
    public void addAppender() {
        appender = new AbstractAppender(
                "route-config-warnings-" + UUID.randomUUID(), null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                String message = event.getMessage().getFormattedMessage();
                if (event.getLevel() == Level.WARN && message.contains(routeId)) {
                    warnings.add(message);
                }
            }
        };
        appender.start();
        LoggerContext logging = (LoggerContext) LogManager.getContext(false);
        logging.getConfiguration().getRootLogger().addAppender(appender, Level.WARN, null);
    }

    @AfterEach
    public void removeAppender() {
        LoggerContext logging = (LoggerContext) LogManager.getContext(false);
        logging.getConfiguration().getRootLogger().removeAppender(appender.getName());
        appender.stop();
    }

    @Test
    public void testRoutesConfigurationOnException() throws Exception {
        List<RoutesBuilder> routes = new ArrayList<>();

        routes.add(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId("foo")
                        .throwException(new IllegalArgumentException("Foo"));
            }
        });
        routes.add(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start2").routeId("foo2")
                        .routeConfigurationId("handleError")
                        .throwException(new IllegalArgumentException("Foo2"));
            }
        });
        routes.add(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                // named routes configuration
                routeConfiguration("handleError").onException(Exception.class).handled(true).to("mock:error");
            }
        });
        context.start();

        // sort routes according to ordered
        routes.sort(OrderedComparator.get());

        // first add the routes configurations as they are globally for all routes
        for (RoutesBuilder builder : routes) {
            if (builder instanceof RouteConfigurationsBuilder rcb) {
                context.addRoutesConfigurations(rcb);
            }
        }
        // then add the routes
        for (RoutesBuilder builder : routes) {
            context.addRoutes(builder);
        }

        getMockEndpoint("mock:error").expectedBodiesReceived("Bye World");

        assertThrows(Exception.class, () -> template.sendBody("direct:start", "Hello World"),
                "Should throw exception");

        template.sendBody("direct:start2", "Bye World");

        assertMockEndpointsSatisfied();

        assertNull(context.getRoute("foo").getConfigurationId());
        assertEquals("handleError", context.getRoute("foo2").getConfigurationId());
    }

    @Test
    public void testRoutesConfigurationOnExceptionPattern() throws Exception {
        List<RoutesBuilder> routes = new ArrayList<>();

        routes.add(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId("foo")
                        .routeConfigurationId("general*")
                        .throwException(new IllegalArgumentException("Foo"));
            }
        });
        routes.add(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start2").routeId("foo2")
                        .routeConfigurationId("io*")
                        .throwException(new IOException("Foo2"));
            }
        });
        routes.add(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                // named routes configuration
                routeConfiguration("generalError").onException(Exception.class).handled(true).to("mock:error");
                routeConfiguration("ioError").onException(IOException.class).maximumRedeliveries(3).redeliveryDelay(0)
                        .handled(true).to("mock:io");
            }
        });
        context.start();

        // sort routes according to ordered
        routes.sort(OrderedComparator.get());

        // first add the routes configurations as they are globally for all routes
        for (RoutesBuilder builder : routes) {
            if (builder instanceof RouteConfigurationsBuilder rcb) {
                context.addRoutesConfigurations(rcb);
            }
        }
        // then add the routes
        for (RoutesBuilder builder : routes) {
            context.addRoutes(builder);
        }

        getMockEndpoint("mock:error").expectedBodiesReceived("Hello World");
        getMockEndpoint("mock:io").expectedBodiesReceived("Bye World");

        template.sendBody("direct:start", "Hello World");
        template.sendBody("direct:start2", "Bye World");

        assertMockEndpointsSatisfied();

        assertEquals("generalError", context.getRoute("foo").getConfigurationId());
        assertEquals("ioError", context.getRoute("foo2").getConfigurationId());
    }

    @Test
    public void testRoutesConfigurationOnExceptionDefault() throws Exception {
        List<RoutesBuilder> routes = new ArrayList<>();

        routes.add(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId("foo")
                        .throwException(new IllegalArgumentException("Foo"));
            }
        });
        routes.add(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start2").routeId("foo2")
                        .throwException(new IOException("Foo2"));
            }
        });
        routes.add(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                // has no name so its the default
                routeConfiguration().onException(Exception.class).handled(true).to("mock:error");
                // special for io, but only if included
                routeConfiguration("ioError").onException(IOException.class).maximumRedeliveries(3).redeliveryDelay(0)
                        .handled(true).to("mock:io");
            }
        });
        context.start();

        // sort routes according to ordered
        routes.sort(OrderedComparator.get());

        // first add the routes configurations as they are globally for all routes
        for (RoutesBuilder builder : routes) {
            if (builder instanceof RouteConfigurationsBuilder rcb) {
                context.addRoutesConfigurations(rcb);
            }
        }
        // then add the routes
        for (RoutesBuilder builder : routes) {
            context.addRoutes(builder);
        }

        getMockEndpoint("mock:error").expectedBodiesReceived("Hello World", "Bye World");
        getMockEndpoint("mock:io").expectedMessageCount(0);
        template.sendBody("direct:start", "Hello World");
        template.sendBody("direct:start2", "Bye World");
        assertMockEndpointsSatisfied();

        assertEquals("<default>", context.getRoute("foo").getConfigurationId());
        assertEquals("<default>", context.getRoute("foo2").getConfigurationId());

        context.removeRoute("foo2");

        // now re-configure route2 to use ioError route configuration
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start2").routeId("foo2")
                        .routeConfigurationId("ioError")
                        .throwException(new IOException("Foo2"));
            }
        });
        // try again
        resetMocks();
        getMockEndpoint("mock:error").expectedBodiesReceived("Hello World");
        getMockEndpoint("mock:io").expectedBodiesReceived("Bye World");
        template.sendBody("direct:start", "Hello World");
        template.sendBody("direct:start2", "Bye World");
        assertMockEndpointsSatisfied();

        assertEquals("<default>", context.getRoute("foo").getConfigurationId());
        assertEquals("ioError", context.getRoute("foo2").getConfigurationId());
    }

    @Test
    public void testRoutesConfigurationIdClash() {
        RouteConfigurationBuilder rcb = new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration().onException(Exception.class).handled(true).to("mock:foo");
                routeConfiguration("foo").onException(IOException.class).handled(true).to("mock:foo");
                routeConfiguration("bar").onException(FileNotFoundException.class).handled(true).to("mock:bar");
                routeConfiguration("foo").onException(IllegalArgumentException.class).handled(true).to("mock:foo");
            }
        };

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> context.addRoutesConfigurations(rcb),
                "Should throw exception");

        assertEquals("Route configuration already exists with id: foo", e.getMessage());
    }

    @Test
    public void testRoutesConfigurationIdsWithSpaces() throws Exception {
        context.addRoutesConfigurations(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration("first").onCompletion().to("mock:first");
                routeConfiguration("second").onCompletion().to("mock:second");
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeConfigurationId("first, second").to("mock:result");
            }
        });
        context.start();

        getMockEndpoint("mock:first").expectedMessageCount(1);
        getMockEndpoint("mock:second").expectedMessageCount(1);

        template.sendBody("direct:start", "Hello World");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testRouteConfigurationIdThatMatchesNothingIsWarned() throws Exception {
        context.addRoutesConfigurations(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration().onException(Exception.class).handled(true).log("default");
                routeConfiguration("retryError").onException(Exception.class).maximumRedeliveries(5);
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // a typo: the route gets no route configuration, also not the default one
                from("direct:start").routeId(routeId).routeConfigurationId("retryErrors")
                        .to("mock:result");
            }
        });
        context.start();

        assertThat(warnings).singleElement().asString()
                .contains("retryErrors")
                .contains("does not match any route configuration");
        assertThat(context.getRoute(routeId).getConfigurationId()).isNull();
    }

    @Test
    public void testEachRouteConfigurationIdThatMatchesNothingIsWarned() throws Exception {
        context.addRoutesConfigurations(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration("known").onCompletion().to("mock:known");
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId(routeId).routeConfigurationId("known,missing*,alsoMissing")
                        .to("mock:result");
            }
        });
        context.start();

        // one warning for each id or pattern that matches nothing, none for the one that matches
        assertThat(warnings).hasSize(2);
        assertThat(warnings.get(0)).contains("missing*");
        assertThat(warnings.get(1)).contains("alsoMissing");
        assertThat(context.getRoute(routeId).getConfigurationId()).isEqualTo("known");
    }

    @Test
    public void testRouteConfigurationIdThatMatchesIsNotWarned() throws Exception {
        context.addRoutesConfigurations(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration().onCompletion().to("mock:default");
                routeConfiguration("retryError").onCompletion().to("mock:retry");
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId(routeId).routeConfigurationId("retry*")
                        .to("mock:result");
                // no routeConfigurationId: the default configuration applies, and its absence is not warned either
                from("direct:other").routeId(routeId + "-other")
                        .to("mock:result");
            }
        });
        context.start();

        assertThat(warnings).isEmpty();
        assertThat(context.getRoute(routeId).getConfigurationId()).isEqualTo("retryError");
        assertThat(context.getRoute(routeId + "-other").getConfigurationId()).isEqualTo("<default>");
    }

    @Test
    public void testRouteConfigurationIdWithNoRouteConfigurationsRegisteredIsWarned() throws Exception {
        // no route configurations are registered at all
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId(routeId).routeConfigurationId("retryErrors")
                        .to("mock:result");
            }
        });
        context.start();

        assertThat(warnings).singleElement().asString()
                .contains("retryErrors")
                .contains("does not match any route configuration");
        assertThat(context.getRoute(routeId).getConfigurationId()).isNull();
    }
}
