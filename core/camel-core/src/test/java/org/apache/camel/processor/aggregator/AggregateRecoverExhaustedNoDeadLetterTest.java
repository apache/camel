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

import java.util.concurrent.TimeUnit;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.processor.BodyInAggregatingStrategy;
import org.apache.camel.support.KeyValueAggregationRepository;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;

/**
 * Without a dead letter channel, maximumRedeliveries has no effect: a recovered exchange that failed more than
 * maximumRedeliveries times is still redelivered until it succeeds, and is then confirmed. Before, the aggregator tried
 * to move it to the (missing) dead letter channel, failed with a NullPointerException on every recovery scan, and the
 * exchange stayed in the repository forever.
 */
class AggregateRecoverExhaustedNoDeadLetterTest extends ContextTestSupport {

    private static final int MAXIMUM_REDELIVERIES = 2;
    // the first attempt and more redeliveries than maximumRedeliveries fail
    private static final int FAILED_ATTEMPTS = 2 + MAXIMUM_REDELIVERIES;

    private final KeyValueAggregationRepository repository = new KeyValueAggregationRepository();

    @Test
    void testRedeliveredPastMaximumRedeliveriesUntilSuccess() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(FAILED_ATTEMPTS + 1);
        mock.expectedBodiesReceived("A+B", "A+B", "A+B", "A+B", "A+B");
        for (int i = 1; i <= FAILED_ATTEMPTS; i++) {
            mock.whenExchangeReceived(i, exchange -> {
                throw new IllegalArgumentException("Forced");
            });
        }
        mock.message(0).header(Exchange.REDELIVERED).isNull();
        // the successful delivery is past the limit of maximumRedeliveries
        mock.message(FAILED_ATTEMPTS).header(Exchange.REDELIVERED).isEqualTo(true);
        mock.message(FAILED_ATTEMPTS).header(Exchange.REDELIVERY_COUNTER).isEqualTo(FAILED_ATTEMPTS);
        // with no dead letter channel there is no maximum, so the header must not claim one
        mock.allMessages().header(Exchange.REDELIVERY_MAX_COUNTER).isNull();

        template.sendBodyAndHeader("direct:start", "A", "id", 1);
        template.sendBodyAndHeader("direct:start", "B", "id", 1);

        MockEndpoint.assertIsSatisfied(context, 20, TimeUnit.SECONDS);

        // the successful redelivery is confirmed, so the exchange is not recovered again
        await().atMost(20, TimeUnit.SECONDS).until(() -> repository.scan(context).isEmpty());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                repository.setRecoveryInterval(100);
                repository.setMaximumRedeliveries(MAXIMUM_REDELIVERIES);

                from("direct:start")
                        .aggregate(header("id"), new BodyInAggregatingStrategy()).aggregationRepository(repository)
                        .completionSize(2)
                        .to("mock:result");
            }
        };
    }
}
