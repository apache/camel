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
package org.apache.camel.component.sql.stored;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class ProducerBatchTest extends CamelTestSupport {

    private EmbeddedDatabase db;

    @Override

    protected void setupResources() throws Exception {
        db = new EmbeddedDatabaseBuilder()
                .setName(getClass().getSimpleName())
                .setType(EmbeddedDatabaseType.HSQL)
                .addScript("sql/storedProcedureTest.sql").build();

    }

    @Override
    protected void cleanupResources() throws Exception {
        if (db != null) {
            db.shutdown();
        }
    }

    @Test
    public void shouldExecuteBatch() throws InterruptedException {
        MockEndpoint mock = getMockEndpoint("mock:query");
        mock.expectedMessageCount(1);

        List<Map<String, Object>> batchParams = new ArrayList<>();

        Map<String, Object> batch1 = new HashMap<>();
        batchParams.add(batch1);

        batch1.put("num", "1");

        Map<String, Object> batch2 = new HashMap<>();

        batch2.put("num", "3");
        batchParams.add(batch2);

        final long batchfnCallsBefore = TestStoredProcedure.BATCHFN_CALL_COUNTER.get();

        template.requestBody("direct:query", batchParams);

        MockEndpoint.assertIsSatisfied(context);

        Exchange exchange = mock.getExchanges().get(0);

        assertNotNull(exchange.getIn().getHeader(SqlStoredConstants.SQL_STORED_UPDATE_COUNT));
        assertEquals(batchfnCallsBefore + 2, TestStoredProcedure.BATCHFN_CALL_COUNTER.get());
        // HSQLDB returns Statement.SUCCESS_NO_INFO (-2) for each item, which must not make the total negative
        assertEquals(0, exchange.getIn().getHeader(SqlStoredConstants.SQL_STORED_UPDATE_COUNT, Integer.class));
    }

    @Test
    public void shouldExecuteSingleMapBodyAsOneBatchItem() throws InterruptedException {
        MockEndpoint mock = getMockEndpoint("mock:query");
        mock.expectedMessageCount(1);

        Map<String, Object> batch1 = new HashMap<>();
        batch1.put("num", "1");
        batch1.put("other", "2");

        final long batchfnCallsBefore = TestStoredProcedure.BATCHFN_CALL_COUNTER.get();

        template.requestBody("direct:query", batch1);

        MockEndpoint.assertIsSatisfied(context);

        Exchange exchange = mock.getExchanges().get(0);
        assertEquals(batchfnCallsBefore + 1, TestStoredProcedure.BATCHFN_CALL_COUNTER.get());
        assertEquals(0, exchange.getIn().getHeader(SqlStoredConstants.SQL_STORED_UPDATE_COUNT, Integer.class));
    }

    @Test
    public void shouldExecuteSingleMapHeaderAsOneBatchItem() throws InterruptedException {
        MockEndpoint mock = getMockEndpoint("mock:template");
        mock.expectedMessageCount(1);

        Map<String, Object> batch1 = new HashMap<>();
        batch1.put("num", "1");
        batch1.put("other", "2");

        final long batchfnCallsBefore = TestStoredProcedure.BATCHFN_CALL_COUNTER.get();

        template.requestBodyAndHeader("direct:template", "BATCHFN(INTEGER :#num)",
                SqlStoredConstants.SQL_STORED_PARAMETERS, batch1);

        MockEndpoint.assertIsSatisfied(context);

        assertEquals(batchfnCallsBefore + 1, TestStoredProcedure.BATCHFN_CALL_COUNTER.get());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // required for the sql component
                getContext().getComponent("sql-stored", SqlStoredComponent.class).setDataSource(db);

                from("direct:query").to("sql-stored:BATCHFN(INTEGER :#num)?batch=true").to("mock:query");

                from("direct:template").to("sql-stored:template?batch=true&useMessageBodyForTemplate=true")
                        .to("mock:template");
            }
        };
    }
}
