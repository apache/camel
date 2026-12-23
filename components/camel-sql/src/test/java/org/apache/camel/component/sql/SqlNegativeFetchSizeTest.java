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

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.sql.DataSource;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A negative fetchSize, such as Integer.MIN_VALUE that the MySQL driver needs to read the rows one at a time, is set on
 * the statements of the producer and the consumer, from the endpoint and from the component.
 */
public class SqlNegativeFetchSizeTest extends CamelTestSupport {

    private static final int STREAMING = Integer.MIN_VALUE;

    private final List<Integer> fetchSizes = new CopyOnWriteArrayList<>();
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
    public void testProducerEndpointFetchSize() {
        template.requestBody("direct:endpoint", "select * from projects?fetchSize=" + STREAMING);

        assertTrue(fetchSizes.contains(STREAMING), "fetch sizes set: " + fetchSizes);
    }

    @Test
    public void testProducerComponentFetchSize() {
        template.requestBody("direct:component", "");

        assertTrue(fetchSizes.contains(STREAMING), "fetch sizes set: " + fetchSizes);
    }

    @Test
    public void testConsumerEndpointFetchSize() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:consumer");
        mock.expectedMinimumMessageCount(1);

        context.getRouteController().startRoute("consumer");

        MockEndpoint.assertIsSatisfied(context);
        assertTrue(fetchSizes.contains(STREAMING), "fetch sizes set: " + fetchSizes);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                SqlComponent sql = getContext().getComponent("sql", SqlComponent.class);
                sql.setDataSource(recording(db));

                from("direct:endpoint")
                        .toD("sql:${body}");

                SqlComponent sqlDefault = new SqlComponent();
                sqlDefault.setDataSource(recording(db));
                sqlDefault.setFetchSize(STREAMING);
                getContext().addComponent("sqlDefault", sqlDefault);

                from("direct:component")
                        .to("sqlDefault:select * from projects");

                from("sql:select * from projects order by id?initialDelay=0&delay=50&fetchSize=" + STREAMING)
                        .routeId("consumer").autoStartup(false)
                        .to("mock:consumer");
            }
        };
    }

    /**
     * A data source whose prepared statements record the fetch size that is set. H2 rejects a negative fetch size, so
     * it is not passed on.
     */
    private DataSource recording(DataSource target) {
        return proxy(DataSource.class, target, (result, method, args) -> {
            if (result instanceof Connection connection) {
                return proxy(Connection.class, connection, (statement, m, a) -> {
                    if (statement instanceof PreparedStatement ps) {
                        return proxy(PreparedStatement.class, ps, null);
                    }
                    return statement;
                });
            }
            return result;
        });
    }

    private interface Wrapper {
        Object wrap(Object result, Method method, Object[] args);
    }

    private <T> T proxy(Class<T> type, T target, Wrapper wrapper) {
        InvocationHandler handler = (p, method, args) -> {
            if (target instanceof PreparedStatement && method.getName().equals("setFetchSize")) {
                int rows = (Integer) args[0];
                fetchSizes.add(rows);
                if (rows < 0) {
                    return null;
                }
            }
            Object result;
            try {
                result = method.invoke(target, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
            return wrapper != null ? wrapper.wrap(result, method, args) : result;
        };
        return type.cast(Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { type }, handler));
    }
}
