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
package org.apache.camel.processor.aggregate.jdbc;

import java.util.List;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.converter.stream.InputStreamCache;
import org.apache.camel.processor.aggregate.GroupedBodyAggregationStrategy;
import org.apache.camel.processor.aggregate.GroupedExchangeAggregationStrategy;
import org.apache.camel.processor.aggregate.GroupedMessageAggregationStrategy;
import org.apache.camel.processor.aggregate.StringAggregationStrategy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The strategies that keep the group in an exchange property until it is complete.
 */
public class JdbcAggregateGroupedTest extends AbstractJdbcAggregationTestSupport {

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
    public void testGroupedBodyCompletedByTimeout() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:timeout");
        mock.expectedMessageCount(1);

        template.sendBodyAndHeader("direct:timeout", "m1", "id", 2);
        template.sendBodyAndHeader("direct:timeout", "m2", "id", 2);

        mock.assertIsSatisfied();
        assertEquals(List.of("m1", "m2"), mock.getReceivedExchanges().get(0).getMessage().getBody());
    }

    @Test
    public void testGroupedBodyRecovered() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:recovered");
        mock.expectedMessageCount(1);
        mock.message(0).header(Exchange.REDELIVERED).isEqualTo(true);

        for (int i = 1; i <= 3; i++) {
            template.sendBodyAndHeader("direct:recover", "m" + i, "id", 3);
        }

        mock.assertIsSatisfied();
        assertEquals(List.of("m1", "m2", "m3"), mock.getReceivedExchanges().get(0).getMessage().getBody());
    }

    @Test
    public void testGroupedBodyWithStreams() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:body");
        mock.expectedMessageCount(1);

        for (int i = 1; i <= 3; i++) {
            template.sendBodyAndHeader("direct:body", new InputStreamCache(("s" + i).getBytes()), "id", 4);
        }

        mock.assertIsSatisfied();
        List<?> group = mock.getReceivedExchanges().get(0).getMessage().getBody(List.class);
        assertEquals(List.of("s1", "s2", "s3"),
                group.stream().map(v -> context.getTypeConverter().convertTo(String.class, v)).toList());
    }

    @Test
    public void testString() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:string");
        mock.expectedBodiesReceived("m1,m2,m3", "m4,m5,m6");

        for (int i = 1; i <= 6; i++) {
            template.sendBodyAndHeader("direct:string", "m" + i, "id", 5);
        }

        mock.assertIsSatisfied();
    }

    @Test
    public void testGroupedExchangeFails() {
        assertFails("direct:exchange", "DefaultExchange");
    }

    @Test
    public void testGroupedMessageFails() {
        assertFails("direct:message", "DefaultMessage");
    }

    private void assertFails(String uri, String type) {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeader(uri, "m1", "id", 6));
        StringBuilder messages = new StringBuilder();
        for (Throwable t = e; t != null; t = t.getCause()) {
            messages.append(t.getMessage()).append('\n');
        }
        assertTrue(messages.toString().contains(type + " that cannot be serialized"), messages.toString());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            private int attempts;

            @Override
            public void configure() {
                configureJdbcAggregationRepository();
                // each aggregator recovers all the exchanges of its repository, so this route has one of its own
                JdbcAggregationRepository recoverRepo
                        = applicationContext.getBean("repo2", JdbcAggregationRepository.class);
                recoverRepo.setRecoveryInterval(500);

                from("direct:body").aggregate(header("id"), new GroupedBodyAggregationStrategy())
                        .aggregationRepository(repo).completionSize(3)
                        .to("mock:body");

                from("direct:timeout").aggregate(header("id"), new GroupedBodyAggregationStrategy())
                        .aggregationRepository(repo).completionTimeout(1000)
                        .to("mock:timeout");

                from("direct:recover").aggregate(header("id"), new GroupedBodyAggregationStrategy())
                        .aggregationRepository(recoverRepo).completionSize(3)
                        .process(e -> {
                            if (attempts++ == 0) {
                                throw new IllegalArgumentException("Forced");
                            }
                        })
                        .to("mock:recovered");

                from("direct:string").aggregate(header("id"), new StringAggregationStrategy().delimiter(","))
                        .aggregationRepository(repo).completionSize(3)
                        .to("mock:string");

                from("direct:exchange").aggregate(header("id"), new GroupedExchangeAggregationStrategy())
                        .aggregationRepository(repo).completionSize(3)
                        .to("mock:exchange");

                from("direct:message").aggregate(header("id"), new GroupedMessageAggregationStrategy())
                        .aggregationRepository(repo).completionSize(3)
                        .to("mock:message");
            }
        };
    }
}
