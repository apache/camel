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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class SqlProducerOutputHeaderTest extends CamelTestSupport {

    private EmbeddedDatabase db;

    @Override

    protected void setupResources() throws Exception {
        db = new EmbeddedDatabaseBuilder()
                .setName(getClass().getSimpleName())
                .setType(EmbeddedDatabaseType.H2)
                .addScript("sql/createAndPopulateDatabase.sql").build();

    }

    @Override
    protected void cleanupResources() throws Exception {

        if (db != null) {
            db.shutdown();
        }
    }

    @Test
    public void testQueryOutputHeader() throws InterruptedException {
        MockEndpoint mock = getMockEndpoint("mock:query");
        mock.expectedMessageCount(1);
        mock.expectedHeaderReceived(SqlConstants.SQL_ROW_COUNT, 1);
        mock.expectedHeaderReceived("MaxProjectID", 3);
        mock.message(0).body().isEqualTo("Hi there!");

        template.requestBody("direct:query", "Hi there!");

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testUpdateDoesNotSetOutputHeader() {
        // an update has no result: the header must keep its value instead of being set to null (CAMEL-27893)
        Exchange out = template.request("direct:update", e -> e.getIn().setHeader("Result", "unchanged"));

        assertEquals("unchanged", out.getMessage().getHeader("Result"));
        assertEquals(1, out.getMessage().getHeader(SqlConstants.SQL_UPDATE_COUNT));
    }

    @Test
    public void testSelectOneWithoutRowSetsOutputHeaderToNull() {
        // no row is a result (like the body is set to null without outputHeader), so the header is set to null
        Exchange out = template.request("direct:noRow", e -> e.getIn().setHeader("Result", "previous"));

        assertTrue(out.getMessage().getHeaders().containsKey("Result"));
        assertNull(out.getMessage().getHeader("Result"));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // required for the sql component
                getContext().getComponent("sql", SqlComponent.class).setDataSource(db);

                from("direct:query").to("sql:select max(id) from projects?outputType=SelectOne&outputHeader=MaxProjectID")
                        .to("mock:query");
                from("direct:update").to("sql:update projects set license = 'XXX' where id = 1?outputHeader=Result");
                from("direct:noRow")
                        .to("sql:select project from projects where id = 999?outputType=SelectOne&outputHeader=Result");
            }
        };
    }
}
