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
package org.apache.camel.component.jooq;

import java.util.List;

import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.jooq.db.tables.records.AuthorRecord;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.processor.aggregate.GroupedBodyAggregationStrategy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The exchanges of a poll have the batch properties, so an aggregator can complete the group at the end of the batch.
 */
class JooqConsumerBatchTest extends BaseJooqTest {

    @Test
    void testBatchProperties() throws Exception {
        insertAuthorsAndPoll();

        List<Exchange> exchanges = getMockEndpoint("mock:author").getReceivedExchanges();
        assertEquals(3, exchanges.size());
        for (int i = 0; i < 3; i++) {
            Exchange exchange = exchanges.get(i);
            assertEquals(i, exchange.getProperty(ExchangePropertyKey.BATCH_INDEX));
            assertEquals(3, exchange.getProperty(ExchangePropertyKey.BATCH_SIZE));
            assertEquals(i == 2, exchange.getProperty(ExchangePropertyKey.BATCH_COMPLETE));
        }
    }

    @Test
    void testCompletionFromBatchConsumer() throws Exception {
        MockEndpoint batch = getMockEndpoint("mock:batch");
        batch.expectedMessageCount(1);

        insertAuthorsAndPoll();

        batch.assertIsSatisfied();
        assertEquals(3, batch.getReceivedExchanges().get(0).getMessage().getBody(List.class).size());
    }

    private void insertAuthorsAndPoll() throws Exception {
        for (int id = 1; id <= 3; id++) {
            create.executeInsert(new AuthorRecord(id, null, "author" + id, null, null, null));
        }
        // one poll in the test thread (the scheduler is not started)
        assertEquals(3, ((JooqConsumer) context.getRoute("batch").getConsumer()).poll());
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        JooqComponent jooqComponent = (JooqComponent) context().getComponent("jooq");
        JooqConfiguration jooqConfiguration = new JooqConfiguration();
        jooqConfiguration.setDatabaseConfiguration(create.configuration());
        jooqComponent.setConfiguration(jooqConfiguration);

        return new RouteBuilder() {
            @Override
            public void configure() {
                from("jooq://org.apache.camel.component.jooq.db.tables.records.AuthorRecord?startScheduler=false")
                        .routeId("batch")
                        .to("mock:author")
                        .aggregate(constant(true), new GroupedBodyAggregationStrategy()).completionFromBatchConsumer()
                        .to("mock:batch");
            }
        };
    }
}
