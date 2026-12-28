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
package org.apache.camel.builder;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.RoutesBuilder;
import org.apache.camel.component.rest.DummyRestConsumerFactory;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.model.errorhandler.NoErrorHandlerDefinition;
import org.apache.camel.model.rest.RestBindingMode;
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

/**
 * A route builder with an onException, errorHandler, onCompletion or intercept, and no routes these are for, logs a
 * WARN (CAMEL-28703).
 */
public class RouteBuilderNotUsedWarningTest {

    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private AbstractAppender appender;

    @BeforeEach
    public void captureWarnings() {
        // only of the route builders of this test, as other tests can run at the same time
        appender = new AbstractAppender("not-used-" + UUID.randomUUID(), null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (event.getLevel() == Level.WARN
                        && event.getLoggerName().startsWith(RouteBuilderNotUsedWarningTest.class.getName())) {
                    warnings.add(event.getMessage().getFormattedMessage());
                }
            }
        };
        appender.start();
        LoggerContext logging = (LoggerContext) LogManager.getContext(false);
        logging.getConfiguration().getRootLogger().addAppender(appender, Level.WARN, null);
        logging.updateLoggers();
    }

    @AfterEach
    public void stopCapture() {
        LoggerContext logging = (LoggerContext) LogManager.getContext(false);
        logging.getConfiguration().getRootLogger().removeAppender(appender.getName());
        logging.updateLoggers();
        appender.stop();
    }

    private void add(RoutesBuilder builder) throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.addRoutes(builder);
        }
    }

    @Test
    public void aRouteBuilderWithoutRoutes() throws Exception {
        RouteBuilder builder = new RouteBuilder() {
            @Override
            public void configure() {
                errorHandler(deadLetterChannel("mock:dead"));
                onException(Exception.class).to("mock:error");
                onCompletion().to("mock:done");
                intercept().to("mock:step");
                interceptFrom().to("mock:from");
                interceptSendToEndpoint("mock:x").to("mock:send");
            }
        };
        add(builder);

        assertThat(warnings).containsExactly(
                "The onException, intercept, interceptFrom, interceptSendToEndpoint, onCompletion, errorHandler in "
                                             + builder.getClass().getName()
                                             + " is not used, as it is only for the routes in the same route builder, which has none."
                                             + " Use a route configuration without an id to share it with the routes of all route"
                                             + " builders and files.");
    }

    @Test
    public void aRouteBuilderWithRoutes() throws Exception {
        add(new RouteBuilder() {
            @Override
            public void configure() {
                errorHandler(deadLetterChannel("mock:dead"));
                onException(Exception.class).to("mock:error");
                from("direct:start").to("mock:result");
            }
        });
        assertThat(warnings).isEmpty();
    }

    @Test
    public void aRouteBuilderWithRests() throws Exception {
        // a rest is a route too
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("dummy-rest", new DummyRestConsumerFactory());
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    onException(Exception.class).to("mock:error");
                    restConfiguration().host("localhost").bindingMode(RestBindingMode.off);
                    rest("/hello").get().to("direct:hello");
                }
            });
        }
        assertThat(warnings).isEmpty();
    }

    @Test
    public void aRouteBuilderWithRouteTemplates() throws Exception {
        // a route from a route template has the error handler of the route builder, but not its onException
        add(new RouteBuilder() {
            @Override
            public void configure() {
                errorHandler(deadLetterChannel("mock:dead"));
                routeTemplate("one").from("direct:one").to("mock:one");
            }
        });
        assertThat(warnings).isEmpty();

        add(new RouteBuilder() {
            @Override
            public void configure() {
                errorHandler(deadLetterChannel("mock:dead"));
                onException(Exception.class).to("mock:error");
                routeTemplate("one").from("direct:one").to("mock:one");
            }
        });
        assertThat(warnings).singleElement().asString().startsWith("The onException in ");
    }

    @Test
    public void aRouteConfiguration() throws Exception {
        add(new RouteConfigurationBuilder() {
            @Override
            public void configuration() {
                routeConfiguration().errorHandler(deadLetterChannel("mock:dead"))
                        .onException(Exception.class).to("mock:error");
            }
        });
        assertThat(warnings).isEmpty();
    }

    @Test
    public void theErrorHandlerOfTheContext() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.getCamelContextExtension().setErrorHandlerFactory(new NoErrorHandlerDefinition());
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    // such as a route builder that only adds beans, or another error handler to the context
                    getCamelContext().getCamelContextExtension()
                            .setErrorHandlerFactory(deadLetterChannel("mock:dead"));
                }
            });
        }
        assertThat(warnings).isEmpty();
    }

    @Test
    public void aRouteBuilderWithNothing() throws Exception {
        add(new RouteBuilder() {
            @Override
            public void configure() {
                // noop
            }
        });
        assertThat(warnings).isEmpty();
    }
}
