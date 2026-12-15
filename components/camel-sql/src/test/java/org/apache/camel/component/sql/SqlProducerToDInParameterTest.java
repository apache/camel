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
 * An IN expression parameter of the query in a toD binds the values of the list, as with a static to.
 */
public class SqlProducerToDInParameterTest extends CamelTestSupport {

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
    public void testInParameter() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        template.requestBodyAndHeaders("direct:start", null, Map.of("table", "projects", "ids", List.of(1, 3)));

        MockEndpoint.assertIsSatisfied(context);
        List<?> list = mock.getReceivedExchanges().get(0).getIn().getBody(List.class);
        assertEquals(2, list.size());
        assertEquals("Camel", ((Map<?, ?>) list.get(0)).get("PROJECT"));
        assertEquals("Linux", ((Map<?, ?>) list.get(1)).get("PROJECT"));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .toD("sql:select * from ${header.table} where id in (:#in:${header.ids}) order by id?dataSource=#myDS")
                        .to("mock:result");
            }
        };
    }
}
