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
package org.apache.camel.processor.aggregator;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.processor.BodyInAggregatingStrategy;
import org.apache.camel.processor.aggregate.AggregateProcessor;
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
 * An aggregator with completionFromBatchConsumer cannot complete a group on an exchange without the CamelBatchSize
 * property, so it logs a WARN once, instead of silently keeping the group (CAMEL-28761).
 */
public class AggregateCompletionFromBatchConsumerWarnTest extends ContextTestSupport {

    // unique, to only capture the warnings of this test, as other tests can run at the same time
    private final String prefix = "batch-" + UUID.randomUUID();
    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private AbstractAppender appender;

    @BeforeEach
    public void captureWarnings() {
        appender = new AbstractAppender(prefix, null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                String message = event.getMessage().getFormattedMessage();
                if (event.getLevel() == Level.WARN && event.getLoggerName().equals(AggregateProcessor.class.getName())
                        && message.contains(prefix)) {
                    warnings.add(message);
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

    @Test
    public void warnsOnceWithoutBatchSize() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:one");
        mock.expectedBodiesReceived("A+B+C");
        mock.message(0).exchangeProperty(Exchange.AGGREGATED_COMPLETED_BY).isEqualTo("size");

        template.sendBody("direct:one", "A");
        template.sendBody("direct:one", "B");
        template.sendBody("direct:one", "C");

        assertMockEndpointsSatisfied();
        assertThat(warnings).singleElement().asString()
                .startsWith("Aggregator " + prefix + "-one (route: route-one) uses completionFromBatchConsumer,"
                            + " but the exchange has no CamelBatchSize property");
    }

    @Test
    public void doesNotWarnWithBatchSize() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:one");
        mock.expectedBodiesReceived("A+B");
        mock.message(0).exchangeProperty(Exchange.AGGREGATED_COMPLETED_BY).isEqualTo("consumer");

        template.sendBodyAndProperty("direct:one", "A", Exchange.BATCH_SIZE, 2);
        template.sendBodyAndProperty("direct:one", "B", Exchange.BATCH_SIZE, 2);

        assertMockEndpointsSatisfied();
        assertThat(warnings).isEmpty();
    }

    @Test
    public void warnsForEachAggregator() {
        template.sendBody("direct:one", "A");
        template.sendBody("direct:two", "A");
        template.sendBody("direct:one", "B");
        template.sendBody("direct:two", "B");

        assertThat(warnings).satisfiesExactly(
                first -> assertThat(first).contains(prefix + "-one"),
                second -> assertThat(second).contains(prefix + "-two"));
    }

    @Test
    public void warnsWhenTheStrategyDropsTheBatchSize() throws Exception {
        // the property is read from the aggregated exchange, so the batch of 2 is not complete, and 3 is by the size
        MockEndpoint mock = getMockEndpoint("mock:dropped");
        mock.expectedBodiesReceived("A+B+C");
        mock.message(0).exchangeProperty(Exchange.AGGREGATED_COMPLETED_BY).isEqualTo("size");

        template.sendBodyAndProperty("direct:dropped", "A", Exchange.BATCH_SIZE, 2);
        template.sendBodyAndProperty("direct:dropped", "B", Exchange.BATCH_SIZE, 2);
        template.sendBodyAndProperty("direct:dropped", "C", Exchange.BATCH_SIZE, 2);

        assertMockEndpointsSatisfied();
        assertThat(warnings).singleElement().asString()
                .contains(prefix + "-dropped", "enable eagerCheckCompletion");
    }

    @Test
    public void eagerCheckCompletionReadsTheBatchSizeOfTheIncomingExchange() throws Exception {
        // what the WARN advises when the strategy does not keep the property
        MockEndpoint mock = getMockEndpoint("mock:eager");
        mock.expectedBodiesReceived("A+B");
        mock.message(0).exchangeProperty(Exchange.AGGREGATED_COMPLETED_BY).isEqualTo("consumer");

        template.sendBodyAndProperty("direct:eager", "A", Exchange.BATCH_SIZE, 2);
        template.sendBodyAndProperty("direct:eager", "B", Exchange.BATCH_SIZE, 2);

        assertMockEndpointsSatisfied();
        assertThat(warnings).isEmpty();
    }

    @Test
    public void doesNotWarnWithoutCompletionFromBatchConsumer() throws Exception {
        getMockEndpoint("mock:size").expectedBodiesReceived("A+B+C");

        template.sendBody("direct:size", "A");
        template.sendBody("direct:size", "B");
        template.sendBody("direct:size", "C");

        assertMockEndpointsSatisfied();
        assertThat(warnings).isEmpty();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:one").routeId("route-one")
                        .aggregate(constant(true), new BodyInAggregatingStrategy()).id(prefix + "-one")
                        .completionSize(3).completionFromBatchConsumer()
                        .to("mock:one");

                from("direct:two").routeId("route-two")
                        .aggregate(constant(true), new BodyInAggregatingStrategy()).id(prefix + "-two")
                        .completionSize(3).completionFromBatchConsumer()
                        .to("mock:two");

                from("direct:dropped").routeId("route-dropped")
                        .aggregate(constant(true), new DropBatchSizeStrategy()).id(prefix + "-dropped")
                        .completionSize(3).completionFromBatchConsumer()
                        .to("mock:dropped");

                from("direct:eager").routeId("route-eager")
                        .aggregate(constant(true), new DropBatchSizeStrategy()).id(prefix + "-eager")
                        .completionSize(3).completionFromBatchConsumer().eagerCheckCompletion()
                        .to("mock:eager");

                from("direct:size").routeId("route-size")
                        .aggregate(constant(true), new BodyInAggregatingStrategy()).id(prefix + "-size")
                        .completionSize(3)
                        .to("mock:size");
            }
        };
    }

    /**
     * A strategy whose aggregated exchange does not have the CamelBatchSize property.
     */
    private static class DropBatchSizeStrategy extends BodyInAggregatingStrategy {
        @Override
        public Exchange aggregate(Exchange oldExchange, Exchange newExchange) {
            Exchange answer = super.aggregate(oldExchange, newExchange);
            answer.removeProperty(Exchange.BATCH_SIZE);
            return answer;
        }
    }
}
