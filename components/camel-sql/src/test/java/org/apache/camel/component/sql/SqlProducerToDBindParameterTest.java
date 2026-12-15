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

import java.util.List;
import java.util.Map;

import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The expression parameters of the query in a toD are bound by the producer, as with a static to.
 */
public class SqlProducerToDBindParameterTest extends CamelTestSupport {

    @BindToRegistry("myDS")
    EmbeddedDatabase db;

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
    public void testBindParameter() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        template.requestBodyAndHeaders("direct:start", null, Map.of("table", "projects", "p", "AMQ"));

        MockEndpoint.assertIsSatisfied(context);
        List<?> list = mock.getReceivedExchanges().get(0).getIn().getBody(List.class);
        assertEquals(1, list.size());
        assertEquals("AMQ", ((Map<?, ?>) list.get(0)).get("PROJECT"));
    }

    @Test
    public void testBindParameterValueIsNotQueryText() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        // the value is bound as it is, so it matches no project
        template.requestBodyAndHeaders("direct:start", null, Map.of("table", "projects", "p", "O'Brien"));

        MockEndpoint.assertIsSatisfied(context);
        List<?> list = mock.getReceivedExchanges().get(0).getIn().getBody(List.class);
        assertEquals(0, list.size());
    }

    @Test
    public void testSimpleBindParameter() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        template.requestBodyAndHeaders("direct:simple", null, Map.of("table", "projects", "p", "Linux"));

        MockEndpoint.assertIsSatisfied(context);
        List<?> list = mock.getReceivedExchanges().get(0).getIn().getBody(List.class);
        assertEquals(1, list.size());
        assertEquals("Linux", ((Map<?, ?>) list.get(0)).get("PROJECT"));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .toD("sql:select * from ${header.table} where project = :#${header.p} order by id?dataSource=#myDS")
                        .to("mock:result");

                from("direct:simple")
                        .toD("sql:select * from ${header.table} where project = :#$simple{header.p} order by id?dataSource=#myDS")
                        .to("mock:result");
            }
        };
    }
}
