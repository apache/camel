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
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.SagaPropagation;
import org.apache.camel.saga.InMemorySagaService;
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
 * Before Camel 4.25 the steps of the route next to a saga were part of the saga. A saga that starts a saga and has such
 * steps logs a hint at INFO level at startup, as these steps are now outside the saga and are not compensated. It is
 * not a WARN, as a saga block with other steps next to it is the recommended way to write such a route since 4.25.
 */
public class SagaSiblingStepsWarningTest extends ContextTestSupport {

    // unique per test class instance, so the warnings of other tests running at the same time are not counted
    private final String routeId = "saga-sibling-" + UUID.randomUUID();
    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private AbstractAppender appender;

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext answer = super.createCamelContext();
        answer.addService(new InMemorySagaService());
        return answer;
    }

    @BeforeEach
    public void addAppender() {
        appender = new AbstractAppender(
                "saga-sibling-warnings-" + UUID.randomUUID(), null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                String message = event.getMessage().getFormattedMessage();
                if (event.getLevel() == Level.INFO && message.contains("Saga in route '" + routeId + "'")) {
                    warnings.add(message);
                }
            }
        };
        appender.start();
        LoggerContext logging = (LoggerContext) LogManager.getContext(false);
        logging.getConfiguration().getRootLogger().addAppender(appender, Level.INFO, null);
    }

    @AfterEach
    public void removeAppender() {
        LoggerContext logging = (LoggerContext) LogManager.getContext(false);
        logging.getConfiguration().getRootLogger().removeAppender(appender.getName());
        appender.stop();
    }

    @Test
    public void testStepsAfterTheSagaAreWarned() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId(routeId)
                        .saga().compensation("mock:compensate")
                            .to("mock:inside")
                        .end()
                        .to("mock:after");
            }
        });
        context.start();

        assertThat(warnings).singleElement().asString()
                .contains("has steps before or after the saga block")
                .contains("4.25 upgrade guide");
    }

    @Test
    public void testStepsBeforeTheSagaAreWarned() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId(routeId)
                        .to("mock:before")
                        .saga().compensation("mock:compensate")
                        .to("mock:inside");
            }
        });
        context.start();

        assertThat(warnings).singleElement().asString().contains("has steps before or after the saga block");
    }

    @Test
    public void testSagaThatIsTheWholeRouteIsNotWarned() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId(routeId)
                        .saga().compensation("mock:compensate")
                        .to("mock:inside")
                        .to("mock:inside2");
            }
        });
        context.start();

        assertThat(warnings).isEmpty();
    }

    @Test
    public void testParticipantSagaWithStepsAfterIsNotWarned() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // a MANDATORY saga joins the saga of the exchange and does not end it, so the steps after the block are
                // still in the saga
                from("direct:start").routeId(routeId)
                        .saga().propagation(SagaPropagation.MANDATORY).compensation("mock:compensate")
                            .to("mock:inside")
                        .end()
                        .to("mock:after");
            }
        });
        context.start();

        assertThat(warnings).isEmpty();
    }

    @Test
    public void testNestedSagaIsNotWarned() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // only a saga at the top of the route used to cover the steps next to it
                from("direct:start").routeId(routeId)
                        .saga().compensation("mock:outerCompensate")
                            .to("mock:outer")
                            .saga().propagation(SagaPropagation.REQUIRES_NEW).compensation("mock:innerCompensate")
                                .to("mock:inner")
                            .end()
                            .to("mock:afterInner");
            }
        });
        context.start();

        assertThat(warnings).isEmpty();
    }
}
