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
import java.util.concurrent.TimeUnit;

import org.apache.camel.AggregationStrategy;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.processor.aggregate.UseOriginalAggregationStrategy;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Split, Multicast and Recipient List aggregate with a new instance of a {@link UseOriginalAggregationStrategy} per
 * exchange, so the aggregate method of a subclass that does not override newInstance is not used, which logs a WARN
 * (CAMEL-28782).
 */
public class UseOriginalAggregationStrategySubclassTest {

    private final String routeId = "route-" + UUID.randomUUID();
    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private AbstractAppender appender;

    @BeforeEach
    public void captureWarnings() {
        // only of the route and the strategies of this test, as other tests can run at the same time
        appender = new AbstractAppender(routeId, null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                String message = event.getMessage().getFormattedMessage();
                if (event.getLevel() == Level.WARN && (message.contains(routeId)
                        || message.contains(UseOriginalAggregationStrategySubclassTest.class.getName()))) {
                    warnings.add(message);
                }
            }
        };
        // while another test class is still starting log4j, an appender is lost when log4j replaces its default
        // configuration (CAMEL-27281), so attach it once log4j has started
        LoggerContext logging = (LoggerContext) LogManager.getContext(false);
        await().atMost(30, TimeUnit.SECONDS).until(logging::isStarted);
        appender.start();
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

    @ParameterizedTest
    @ValueSource(strings = { "split", "multicast", "recipientList" })
    public void aggregateOfASubclassWithoutNewInstanceIsNotUsed(String eip) throws Exception {
        // the WARN is once per start of the route, not per message, and is true: the header of the strategy is not there
        assertThat(sendTwice(eip, new WithoutNewInstance("a"))).containsExactly(null, null);

        assertThat(warnings).containsExactly(
                warning(WithoutNewInstance.class, " of my-eip in route " + routeId, UseOriginalAggregationStrategy.class));
    }

    @ParameterizedTest
    @ValueSource(strings = { "split", "multicast", "recipientList" })
    public void aSubclassWithNewInstanceIsUsed(String eip) throws Exception {
        assertThat(sendTwice(eip, new WithNewInstance(null, "a"))).containsExactly("a", "a");
        assertThat(warnings).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "split", "multicast", "recipientList" })
    public void aggregateOfASubclassWithNewInstanceOfItsParentIsNotUsed(String eip) throws Exception {
        // the parent class is used instead, so the header is the one of the parent
        assertThat(sendTwice(eip, new InheritsNewInstance("a"))).containsExactly("a", "a");

        assertThat(warnings).containsExactly(
                warning(InheritsNewInstance.class, " of my-eip in route " + routeId, WithNewInstance.class));
    }

    @ParameterizedTest
    @ValueSource(strings = { "split", "multicast", "recipientList" })
    public void theStrategyItselfIsNoWarning(String eip) throws Exception {
        sendTwice(eip, new UseOriginalAggregationStrategy());
        assertThat(warnings).isEmpty();
    }

    @Test
    public void aSplitWithoutAStrategyIsNoWarning() throws Exception {
        sendTwice("split", null);
        assertThat(warnings).isEmpty();
    }

    @Test
    public void aRecipientListOutsideARouteHasNoIdsInTheWarning() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.start();
            // as the @RecipientList annotation does
            RecipientList recipientList = new RecipientList(context);
            recipientList.setAggregationStrategy(new WithoutNewInstance("a"));
            recipientList.start();
            recipientList.stop();
        }
        assertThat(warnings).containsExactly(
                warning(WithoutNewInstance.class, "", UseOriginalAggregationStrategy.class));
    }

    private static String warning(Class<?> strategy, String location, Class<?> newInstanceOf) {
        return "The aggregation strategy " + strategy.getName() + location + " extends " + newInstanceOf.getName()
               + " without overriding newInstance(Exchange), so its aggregate method"
               + " is not used. Override newInstance(Exchange) to return a new instance of your class, created with the"
               + " given exchange as the original, or implement AggregationStrategy directly instead of extending"
               + " UseOriginalAggregationStrategy.";
    }

    /**
     * Sends two messages, and returns the header that the strategies of this test set, of each message after the EIP.
     */
    private List<Object> sendTwice(String eip, AggregationStrategy strategy) throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    switch (eip) {
                        case "split" ->
                            from("direct:start").routeId(routeId)
                                .split(body()).aggregationStrategy(strategy).id("my-eip").to("mock:part").end()
                                .to("mock:result");
                        case "multicast" ->
                            from("direct:start").routeId(routeId)
                                .multicast().aggregationStrategy(strategy).id("my-eip").to("mock:part").end()
                                .to("mock:result");
                        default ->
                            from("direct:start").routeId(routeId)
                                .recipientList(constant("mock:part")).aggregationStrategy(strategy).id("my-eip").end()
                                .to("mock:result");
                    }
                }
            });
            context.start();

            MockEndpoint result = context.getEndpoint("mock:result", MockEndpoint.class);
            result.expectedBodiesReceived("A,B", "C,D");
            context.createProducerTemplate().sendBody("direct:start", "A,B");
            context.createProducerTemplate().sendBody("direct:start", "C,D");
            result.assertIsSatisfied();
            return result.getReceivedExchanges().stream().map(e -> e.getMessage().getHeader("strategy")).toList();
        }
    }

    private static class WithoutNewInstance extends UseOriginalAggregationStrategy {

        private final String name;

        WithoutNewInstance(String name) {
            this.name = name;
        }

        @Override
        public Exchange aggregate(Exchange oldExchange, Exchange newExchange) {
            Exchange answer = super.aggregate(oldExchange, newExchange);
            answer.getMessage().setHeader("strategy", name);
            return answer;
        }
    }

    private static class WithNewInstance extends UseOriginalAggregationStrategy {

        private final String name;

        WithNewInstance(Exchange original, String name) {
            super(original, true);
            this.name = name;
        }

        @Override
        public UseOriginalAggregationStrategy newInstance(Exchange original) {
            return new WithNewInstance(original, name);
        }

        @Override
        public Exchange aggregate(Exchange oldExchange, Exchange newExchange) {
            Exchange answer = super.aggregate(oldExchange, newExchange);
            answer.getMessage().setHeader("strategy", name);
            return answer;
        }
    }

    private static class InheritsNewInstance extends WithNewInstance {

        InheritsNewInstance(String name) {
            super(null, name);
        }

        @Override
        public Exchange aggregate(Exchange oldExchange, Exchange newExchange) {
            Exchange answer = super.aggregate(oldExchange, newExchange);
            answer.getMessage().setHeader("strategy", "child of " + answer.getMessage().getHeader("strategy"));
            return answer;
        }
    }
}
