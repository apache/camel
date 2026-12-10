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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.AggregationStrategies;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.support.KeyValueAggregationRepository;
import org.apache.camel.support.MemoryKeyValueRepository;
import org.apache.camel.support.NamespacedKeyValueRepository;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * An aggregator whose {@link KeyValueAggregationRepository} uses a store other than {@link MemoryKeyValueRepository}
 * stores the exchanges as JSON. The aggregated list of bodies and the properties of the aggregator must survive the
 * round trips through the store, also when the completed exchange is recovered.
 */
public class AggregateKeyValueRepositoryJsonRecoverTest extends ContextTestSupport {

    private final MemoryKeyValueRepository store = new MemoryKeyValueRepository();

    @Test
    public void testRecoverListBodyStoredAsJson() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        List<String> aggregated = new ArrayList<>(List.of("A", "B", "C"));
        mock.expectedBodiesReceived(aggregated, aggregated);
        mock.message(0).header(Exchange.REDELIVERED).isNull();
        mock.message(1).header(Exchange.REDELIVERED).isEqualTo(true);
        mock.message(1).exchangeProperty(Exchange.AGGREGATED_SIZE).isEqualTo(3);
        mock.message(1).exchangeProperty(Exchange.AGGREGATED_CORRELATION_KEY).isEqualTo("1");
        // the first attempt fails, so the aggregated exchange is recovered from the JSON in the store
        mock.whenExchangeReceived(1, exchange -> {
            throw new IllegalArgumentException("Forced");
        });

        template.sendBodyAndHeader("direct:start", "A", "id", 1);
        template.sendBodyAndHeader("direct:start", "B", "id", 1);
        // the group in progress is JSON text, not a Java object
        assertThat(store.get("persistent:aggregate:1")).isInstanceOf(String.class);
        template.sendBodyAndHeader("direct:start", "C", "id", 1);

        assertMockEndpointsSatisfied();
        // the recovered exchange keeps its id, so its confirmation removes it from the store and it is not sent again
        await().atMost(20, TimeUnit.SECONDS)
                .until(() -> store.keys().stream().noneMatch(k -> k.startsWith("persistent:completed:")));
        assertThat(store.keys()).isEmpty();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // not a MemoryKeyValueRepository itself, so the adapter stores JSON as for a persistent store
                KeyValueAggregationRepository repository
                        = new KeyValueAggregationRepository(new NamespacedKeyValueRepository(store, "persistent"));
                repository.setRecoveryInterval(100);

                from("direct:start")
                        .aggregate(header("id"), AggregationStrategies.flexible().accumulateInCollection(ArrayList.class))
                        .aggregationRepository(repository)
                        .completionSize(3)
                        .to("mock:result");
            }
        };
    }
}
