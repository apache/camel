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

import org.apache.camel.CamelExecutionException;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * toD with a second SQL component, which has the name stockdb and a database of its own, treats the query as it does
 * with sql.
 */
public class SqlProducerToDComponentNameTest extends CamelTestSupport {

    private EmbeddedDatabase db;
    private EmbeddedDatabase stock;

    @Override
    protected void setupResources() throws Exception {
        db = new EmbeddedDatabaseBuilder()
                .setName(getClass().getSimpleName())
                .setType(EmbeddedDatabaseType.H2)
                .addScript("sql/createAndPopulateDatabase6.sql").build();
        stock = new EmbeddedDatabaseBuilder()
                .setName(getClass().getSimpleName() + "Stock")
                .setType(EmbeddedDatabaseType.H2)
                .addScript("sql/createAndPopulateDatabase.sql").build();
    }

    @Override
    protected void cleanupResources() throws Exception {
        if (db != null) {
            db.shutdown();
        }
        if (stock != null) {
            stock.shutdown();
        }
    }

    @Test
    public void testExpressionParameter() {
        assertEquals(List.of("ASF"), licenses("direct:stockdb", "AMQ"));
        assertEquals(List.of("XXX"), licenses("direct:stockdb", "Linux"));
        assertEquals(1, context.getEndpoints().stream().filter(e -> e.getEndpointUri().startsWith("stockdb:")).count(),
                "both messages should use the same endpoint");

        // the other database has more rows for this project
        assertEquals(List.of("ASF", "XXX", "YYY", "ZZZ"), licenses("direct:sql", "AMQ"));
    }

    @Test
    public void testExpressionParameterFromMessage() {
        assertRejected("select * from projects where project = :#${header.p} order by id", "has an expression parameter");
    }

    @Test
    public void testQueryFromResource() {
        List<?> list = template.requestBodyAndHeader("direct:classpath", null, "name", "selectProjects", List.class);
        assertEquals(3, list.size());
    }

    @Test
    public void testResourceFromMessage() {
        assertRejected("classpath:sql/selectProjects.sql", "is loaded from a resource");
        assertRejected("classpath%3Asql/selectProjects.sql", "is loaded from a resource");
    }

    private void assertRejected(String query, String reason) {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.requestBodyAndHeaders("direct:message", null, Map.of("myQuery", query, "p", "AMQ")));
        ResolveEndpointFailedException cause = assertInstanceOf(ResolveEndpointFailedException.class, e.getCause());
        assertTrue(cause.getMessage().contains(reason), cause.getMessage());
    }

    private List<?> licenses(String uri, String project) {
        List<?> rows = template.requestBodyAndHeaders(uri, null, Map.of("table", "projects", "p", project), List.class);
        return rows.stream().map(row -> ((Map<?, ?>) row).get("LICENSE")).toList();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                context.getComponent("sql", SqlComponent.class).setDataSource(db);
                SqlComponent stockdb = new SqlComponent();
                stockdb.setDataSource(stock);
                context.addComponent("stockdb", stockdb);

                from("direct:sql")
                        .toD("sql:select * from ${header.table} where project = :#${header.p} order by id");
                from("direct:stockdb")
                        .toD("stockdb:select * from ${header.table} where project = :#${header.p} order by id");
                from("direct:classpath")
                        .toD("stockdb:classpath:sql/${header.name}.sql");
                from("direct:message")
                        .toD("stockdb:${header.myQuery}");
            }
        };
    }
}
