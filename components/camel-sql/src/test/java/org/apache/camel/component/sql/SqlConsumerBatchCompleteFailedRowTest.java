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

import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The onConsumeBatchComplete query cannot tell the rows apart: it is not run when a row of the poll failed, so the
 * failed row is consumed again by the next poll.
 */
public class SqlConsumerBatchCompleteFailedRowTest extends CamelTestSupport {

    private final AtomicInteger attemptsOfRow2 = new AtomicInteger();
    private EmbeddedDatabase db;
    private JdbcTemplate jdbcTemplate;

    @Override
    protected void setupResources() throws Exception {
        db = new EmbeddedDatabaseBuilder()
                .setName(getClass().getSimpleName())
                .setType(EmbeddedDatabaseType.H2)
                .addScript("sql/createAndPopulateDatabase.sql").build();

        jdbcTemplate = new JdbcTemplate(db);
    }

    @Override
    protected void cleanupResources() throws Exception {
        if (db != null) {
            db.shutdown();
        }
    }

    @Test
    public void testFailedRowIsConsumedAgain() {
        // the first poll: row 2 fails, so the delete is not run and all the rows are left
        // the second poll: all rows succeed, and the delete is run
        await("The failed row should be consumed again")
                .atMost(5, TimeUnit.SECONDS)
                .until(() -> attemptsOfRow2.get() >= 2);
        await("Should have deleted all the rows once the batch did not fail")
                .atMost(5, TimeUnit.SECONDS)
                .until(() -> jdbcTemplate.queryForObject("select count(*) from projects", Integer.class) == 0);
        assertEquals(2, attemptsOfRow2.get());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                getContext().getComponent("sql", SqlComponent.class).setDataSource(db);

                from("sql:select * from projects order by id?initialDelay=0&delay=50"
                     + "&onConsumeBatchComplete=delete from projects")
                        .process(e -> {
                            Map<?, ?> row = e.getMessage().getBody(Map.class);
                            if (((Number) row.get("ID")).intValue() == 2 && attemptsOfRow2.incrementAndGet() == 1) {
                                throw new IllegalStateException("Forced failure of row 2");
                            }
                        });
            }
        };
    }
}
