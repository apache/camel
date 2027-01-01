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
package org.apache.camel.processor.aggregate.hazelcast;

import java.util.List;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.processor.aggregate.GroupedBodyAggregationStrategy;
import org.apache.camel.processor.aggregate.GroupedExchangeAggregationStrategy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The strategies that keep the group in an exchange property until it is complete.
 */
public class HazelcastAggregationRepositoryGroupedTest extends HazelcastAggregationRepositoryCamelTestSupport {

    @Test
    public void testGroupedBody() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:body");
        mock.expectedMessageCount(2);

        for (int i = 1; i <= 6; i++) {
            template.sendBodyAndHeader("direct:body", "m" + i, "id", 1);
        }

        mock.assertIsSatisfied();
        assertEquals(List.of("m1", "m2", "m3"), mock.getReceivedExchanges().get(0).getMessage().getBody());
        assertEquals(List.of("m4", "m5", "m6"), mock.getReceivedExchanges().get(1).getMessage().getBody());
    }

    @Test
    public void testGroupedExchangeFails() {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeader("direct:exchange", "m1", "id", 2));

        StringBuilder messages = new StringBuilder();
        for (Throwable t = e; t != null; t = t.getCause()) {
            messages.append(t.getMessage()).append('\n');
        }
        assertTrue(messages.toString().contains("DefaultExchange that cannot be serialized"), messages.toString());
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:body").aggregate(header("id"), new GroupedBodyAggregationStrategy())
                        .aggregationRepository(
                                new HazelcastAggregationRepository(nameGenerator.getName(), false, getFirstInstance()))
                        .completionSize(3)
                        .to("mock:body");

                from("direct:exchange").aggregate(header("id"), new GroupedExchangeAggregationStrategy())
                        .aggregationRepository(
                                new HazelcastAggregationRepository(nameGenerator.getName(), false, getFirstInstance()))
                        .completionSize(3)
                        .to("mock:exchange");
            }
        };
    }
}
