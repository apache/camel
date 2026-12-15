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
import org.apache.camel.CamelExecutionException;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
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
 * A toD that puts message text into the query: named parameters in that text are bound, and expression parameters in
 * that text are rejected, as they must be written in the route.
 */
public class SqlProducerToDExpressionParameterFromMessageTest extends CamelTestSupport {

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
    public void testNamedParameterFromMessage() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        template.requestBodyAndHeaders("direct:query", null,
                Map.of("myQuery", "select * from projects where project = :#foo order by id", "foo", "AMQ"));

        MockEndpoint.assertIsSatisfied(context);
        List<?> list = mock.getReceivedExchanges().get(0).getIn().getBody(List.class);
        assertEquals(1, list.size());
        assertEquals("AMQ", ((Map<?, ?>) list.get(0)).get("PROJECT"));
    }

    @Test
    public void testExpressionParameterFromMessage() throws Exception {
        assertRejected("direct:query",
                Map.of("myQuery", "select * from projects where project = :#${header.foo} order by id", "foo", "AMQ"));
    }

    @Test
    public void testSimpleExpressionParameterFromMessage() throws Exception {
        assertRejected("direct:query",
                Map.of("myQuery", "select * from projects where project = :#$simple{header.foo} order by id", "foo", "AMQ"));
    }

    @Test
    public void testInExpressionParameterFromMessage() throws Exception {
        assertRejected("direct:query",
                Map.of("myQuery", "select * from projects where id in (:#in:${header.ids}) order by id", "ids", List.of(1)));
    }

    @Test
    public void testEncodedExpressionParameterFromMessage() throws Exception {
        assertRejected("direct:query",
                Map.of("myQuery", "select * from projects where project = :%23%24%7Bheader.foo%7D order by id", "foo", "AMQ"));
    }

    @Test
    public void testNamedParameterNextToRouteParameter() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        template.requestBodyAndHeaders("direct:condition", null,
                Map.of("lic", "ASF", "condition", "id > :#minId", "minId", 1));

        MockEndpoint.assertIsSatisfied(context);
        List<?> list = mock.getReceivedExchanges().get(0).getIn().getBody(List.class);
        assertEquals(1, list.size());
        assertEquals("AMQ", ((Map<?, ?>) list.get(0)).get("PROJECT"));
    }

    @Test
    public void testExpressionParameterNextToRouteParameter() throws Exception {
        assertRejected("direct:condition",
                Map.of("lic", "ASF", "condition", "id > :#${header.minId}", "minId", 1));
    }

    private void assertRejected(String uri, Map<String, Object> headers) throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(0);

        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.requestBodyAndHeaders(uri, null, headers));
        ResolveEndpointFailedException cause = assertInstanceOf(ResolveEndpointFailedException.class, e.getCause());
        assertTrue(cause.getMessage().contains("must be written in the route"), cause.getMessage());

        MockEndpoint.assertIsSatisfied(context);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:query")
                        .toD("sql:${header.myQuery}?dataSource=#myDS")
                        .to("mock:result");

                from("direct:condition")
                        .toD("sql:select * from projects where license = :#${header.lic} and ${header.condition} order by id?dataSource=#myDS")
                        .to("mock:result");
            }
        };
    }
}
