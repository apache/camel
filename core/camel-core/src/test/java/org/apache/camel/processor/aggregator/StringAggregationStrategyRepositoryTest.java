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

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.AggregationStrategies;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.KeyValueAggregationRepository;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link org.apache.camel.processor.aggregate.StringAggregationStrategy} keeps the joined text in an exchange property.
 * An aggregation repository that stores a copy of the exchange gives that property back as a {@link String}, which the
 * strategy must keep appending to, and complete with.
 */
public class StringAggregationStrategyRepositoryTest extends ContextTestSupport {

    private final KeyValueAggregationRepository repository = new KeyValueAggregationRepository();

    @Test
    public void testAggregateThroughRepository() throws Exception {
        // every exchange but the first is aggregated with the copy of the group stored in the repository
        getMockEndpoint("mock:size").expectedBodiesReceived("A,B,C");

        template.sendBodyAndHeader("direct:size", "A", "id", 1);
        template.sendBodyAndHeader("direct:size", "B", "id", 1);
        // the group kept in the repository holds every string aggregated so far
        assertThat(repository.get(context, "1").getProperty(Exchange.GROUPED_EXCHANGE, String.class)).isEqualTo("A,B");
        template.sendBodyAndHeader("direct:size", "C", "id", 1);

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testCompleteGroupLoadedFromRepository() throws Exception {
        // the timeout completes the group as loaded from the repository, without aggregating it again
        getMockEndpoint("mock:timeout").expectedBodiesReceived("A,B");

        template.sendBodyAndHeader("direct:timeout", "A", "id", 1);
        template.sendBodyAndHeader("direct:timeout", "B", "id", 1);

        assertMockEndpointsSatisfied();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:size")
                        .aggregate(header("id"), AggregationStrategies.string(","))
                        .aggregationRepository(repository)
                        .completionSize(3)
                        .to("mock:size");

                from("direct:timeout")
                        .aggregate(header("id"), AggregationStrategies.string(","))
                        .aggregationRepository(new KeyValueAggregationRepository())
                        .completionTimeout(200)
                        .to("mock:timeout");
            }
        };
    }
}
