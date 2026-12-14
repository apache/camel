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
package org.apache.camel.component.sql;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * template.maxRows limits the rows of a poll when maxMessagesPerPoll is not set (CAMEL-27893). Before, the consumer
 * always set maxMessagesPerPoll (0 by default) as the maxRows of the template, which removed the limit.
 */
public class SqlConsumerTemplateMaxRowsTest extends CamelTestSupport {

    private EmbeddedDatabase db;

    @Override
    protected void setupResources() throws Exception {
        // 3 projects, none of them processed
        db = new EmbeddedDatabaseBuilder()
                .setName(getClass().getSimpleName())
                .setType(EmbeddedDatabaseType.HSQL)
                .addScript("sql/createAndPopulateDatabase4.sql")
                .build();
    }

    @Override
    protected void cleanupResources() throws Exception {
        if (db != null) {
            db.shutdown();
        }
    }

    @Test
    public void templateMaxRowsLimitsThePoll() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(3);
        MockEndpoint.assertIsSatisfied(context);

        // the first poll reads 2 of the 3 rows, the next poll the last one
        Exchange first = mock.getReceivedExchanges().get(0);
        assertEquals(2, first.getProperty(Exchange.BATCH_SIZE));
        Exchange third = mock.getReceivedExchanges().get(2);
        assertEquals(1, third.getProperty(Exchange.BATCH_SIZE));
    }

    @Test
    public void resetMaxMessagesPerPollRestoresTemplateMaxRows() throws Exception {
        SqlEndpoint endpoint = context.getEndpoint("sql:select * from projects?template.maxRows=2", SqlEndpoint.class);
        SqlConsumer consumer = (SqlConsumer) endpoint.createConsumer(exchange -> {
        });

        // maxMessagesPerPoll overrides the maxRows of the template
        consumer.setMaxMessagesPerPoll(5);
        assertEquals(5, endpoint.getJdbcTemplate().getMaxRows());

        // back to 0 (no limit), the template.maxRows applies again instead of the stale 5
        consumer.setMaxMessagesPerPoll(0);
        assertEquals(2, endpoint.getJdbcTemplate().getMaxRows());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                getContext().getComponent("sql", SqlComponent.class).setDataSource(db);

                from("sql:select * from projects where processed = false order by id?template.maxRows=2&initialDelay=0&delay=50")
                        .to("mock:result")
                        .to("sql:update projects set processed = true where id = :#id");
            }
        };
    }
}
