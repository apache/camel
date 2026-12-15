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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A toD whose query comes from the message: the query is not loaded from a resource (file:, classpath:, bean: ...)
 * unless the uri as written in the route loads it from one.
 */
public class SqlProducerToDQueryResourceTest extends CamelTestSupport {

    public static class QueryBean {
        private final AtomicInteger calls = new AtomicInteger();

        public String query() {
            calls.incrementAndGet();
            return "select * from projects order by id";
        }

        public int getCalls() {
            return calls.get();
        }
    }

    @TempDir
    Path dir;

    @BindToRegistry("myDS")
    EmbeddedDatabase db;

    @BindToRegistry("queryBean")
    QueryBean queryBean = new QueryBean();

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
    public void testQueryFromMessage() {
        List<?> list = template.requestBodyAndHeader("direct:query", null, "myQuery",
                "select * from projects order by id", List.class);
        assertEquals(3, list.size());
    }

    @Test
    public void testFileResourceFromMessage() throws Exception {
        Path file = dir.resolve("query.sql");
        Files.writeString(file, "select * from projects order by id");
        assertRejected("file:" + file);
    }

    @Test
    public void testClasspathResourceFromMessage() {
        assertRejected("classpath:sql/selectProjects.sql");
    }

    @Test
    public void testBeanResourceFromMessage() {
        assertRejected("bean:queryBean.query");
        assertEquals(0, queryBean.getCalls());
    }

    @Test
    public void testEncodedResourceFromMessage() {
        assertRejected("classpath%3Asql/selectProjects.sql");
    }

    @Test
    public void testResourceWrittenInRoute() {
        List<?> list = template.requestBodyAndHeader("direct:classpath", null, "name", "selectProjects", List.class);
        assertEquals(3, list.size());
    }

    private void assertRejected(String query) {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.requestBodyAndHeader("direct:query", null, "myQuery", query));
        assertInstanceOf(ResolveEndpointFailedException.class, e.getCause());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:query")
                        .toD("sql:${header.myQuery}?dataSource=#myDS");
                from("direct:classpath")
                        .toD("sql:classpath:sql/${header.name}.sql?dataSource=#myDS");
            }
        };
    }
}
