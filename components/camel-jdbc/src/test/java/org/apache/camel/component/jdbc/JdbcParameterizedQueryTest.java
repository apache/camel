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
package org.apache.camel.component.jdbc;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.RuntimeExchangeException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;

import static org.apache.camel.test.junit6.TestSupport.assertIsInstanceOf;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class JdbcParameterizedQueryTest extends AbstractJdbcTestSupport {

    @Test
    public void testParameterizedQueryNoNames() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        Map<String, Object> headers = new LinkedHashMap<>();
        // other headers are not bound to the ? placeholders
        headers.put("foo", "cust2");
        headers.put("bar", "nsandhu");
        headers.put(JdbcConstants.JDBC_PARAMETERS, List.of("cust1", "jstrachan"));

        template.sendBodyAndHeaders("direct:start", "select * from customer where id = ? and name = ? order by ID",
                headers);

        MockEndpoint.assertIsSatisfied(context);

        List<?> received = assertIsInstanceOf(List.class, mock.getReceivedExchanges().get(0).getIn().getBody());
        assertEquals(1, received.size());
        Map<?, ?> row = assertIsInstanceOf(Map.class, received.get(0));
        assertEquals("jstrachan", row.get("NAME"));
    }

    @Test
    public void testParameterizedQueryNoNamesMap() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        // the values of a map are bound in the order of its entries
        Map<String, Object> jdbcParams = new LinkedHashMap<>();
        jdbcParams.put("id", "cust3");
        jdbcParams.put("name", "willem");

        Map<String, Object> headers = new LinkedHashMap<>();
        headers.put("foo", "cust2");
        headers.put(JdbcConstants.JDBC_PARAMETERS, jdbcParams);

        template.sendBodyAndHeaders("direct:start", "select * from customer where id = ? and name = ? order by ID",
                headers);

        MockEndpoint.assertIsSatisfied(context);

        List<?> received = assertIsInstanceOf(List.class, mock.getReceivedExchanges().get(0).getIn().getBody());
        assertEquals(1, received.size());
        Map<?, ?> row = assertIsInstanceOf(Map.class, received.get(0));
        assertEquals("willem", row.get("NAME"));
    }

    @Test
    public void testParameterizedQueryNoNamesNotFromHeaders() {
        Map<String, Object> headers = new LinkedHashMap<>();
        headers.put("id", "cust1");
        headers.put("name", "jstrachan");

        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeaders("direct:start",
                        "select * from customer where id = ? and name = ? order by ID", headers));
        RuntimeExchangeException cause = assertIsInstanceOf(RuntimeExchangeException.class, e.getCause());
        assertTrue(cause.getMessage().contains("as a List in the CamelJdbcParameters header"), cause.getMessage());
    }

    @Test
    public void testParameterizedQueryNoNamesSingleValue() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        // a single value is the value of the one ? placeholder (a String is not split by comma)
        template.sendBodyAndHeader("direct:start", "select * from customer where id = ? or name = 'a,b' order by ID",
                JdbcConstants.JDBC_PARAMETERS, "cust2");

        MockEndpoint.assertIsSatisfied(context);

        List<?> received = assertIsInstanceOf(List.class, mock.getReceivedExchanges().get(0).getIn().getBody());
        assertEquals(1, received.size());
        Map<?, ?> row = assertIsInstanceOf(Map.class, received.get(0));
        assertEquals("nsandhu", row.get("NAME"));
    }

    @Test
    public void testParameterizedQueryNoNamesSingleValueWithComma() {
        // a String with a comma is one value, so it does not fill two ? placeholders
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeader("direct:start",
                        "select * from customer where id = ? and name = ? order by ID", JdbcConstants.JDBC_PARAMETERS,
                        "cust1,jstrachan"));
        RuntimeExchangeException cause = assertIsInstanceOf(RuntimeExchangeException.class, e.getCause());
        assertTrue(cause.getMessage().contains("has 2 ? placeholders but the CamelJdbcParameters header has 1 values"),
                cause.getMessage());
    }

    @Test
    public void testParameterizedQueryNoNamesTooManyValues() {
        // more values than placeholders is a mistake in the route, and not silently ignored
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeader("direct:start",
                        "select * from customer where id = ? and name = ? order by ID", JdbcConstants.JDBC_PARAMETERS,
                        List.of("cust1", "jstrachan", "unused")));
        RuntimeExchangeException cause = assertIsInstanceOf(RuntimeExchangeException.class, e.getCause());
        assertTrue(cause.getMessage().contains("has 2 ? placeholders but the CamelJdbcParameters header has 3 values"),
                cause.getMessage());
    }

    @Test
    public void testParameterizedQueryNoNamesTooFewValues() {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeader("direct:start",
                        "select * from customer where id = ? and name = ? order by ID", JdbcConstants.JDBC_PARAMETERS,
                        List.of("cust1")));
        RuntimeExchangeException cause = assertIsInstanceOf(RuntimeExchangeException.class, e.getCause());
        assertTrue(cause.getMessage().contains("has 2 ? placeholders but the CamelJdbcParameters header has 1 values"),
                cause.getMessage());
    }

    @Test
    public void testParameterizedQueryNoNamesByteArray() throws Exception {
        template.sendBody("direct:start", "create table blobs (id int auto_increment primary key, data varbinary(100))");

        // a byte[] is the one value of a ? placeholder, and not one value per byte
        byte[] data = new byte[] { 1, 2, 3, 4, 5 };
        template.sendBodyAndHeader("direct:start", "insert into blobs (data) values (?)", JdbcConstants.JDBC_PARAMETERS,
                data);

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.reset();
        mock.expectedMessageCount(1);

        template.sendBodyAndHeader("direct:start", "select data from blobs where data = ?", JdbcConstants.JDBC_PARAMETERS,
                data);

        MockEndpoint.assertIsSatisfied(context);

        List<?> received = assertIsInstanceOf(List.class, mock.getReceivedExchanges().get(0).getIn().getBody());
        assertEquals(1, received.size());
        Map<?, ?> row = assertIsInstanceOf(Map.class, received.get(0));
        assertArrayEquals(data, assertIsInstanceOf(byte[].class, row.get("DATA")));
    }

    @Test
    public void testPlainPlaceholdersThenNamedParameters() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        // the List of the first (plain ? placeholders) query stays on the message, and the second query (named
        // parameters) takes its values from the headers, as the List has no names
        Map<String, Object> headers = new LinkedHashMap<>();
        headers.put(JdbcConstants.JDBC_PARAMETERS, List.of("cust1"));
        headers.put("customer", "cust2");
        template.sendBodyAndHeaders("direct:twoCalls", null, headers);

        MockEndpoint.assertIsSatisfied(context);

        List<?> received = assertIsInstanceOf(List.class, mock.getReceivedExchanges().get(0).getIn().getBody());
        assertEquals(1, received.size());
        Map<?, ?> row = assertIsInstanceOf(Map.class, received.get(0));
        assertEquals("nsandhu", row.get("NAME"));
    }

    @Test
    public void testParameterizedQueryNamedParametersNotAllowed() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        // with allowNamedParameters=false the :?lic text is not a named parameter, so the ? placeholder takes its
        // value from the CamelJdbcParameters header, and not from the lic header
        Map<String, Object> headers = new LinkedHashMap<>();
        headers.put("lic", "cust2");
        headers.put(JdbcConstants.JDBC_PARAMETERS, List.of("cust1"));

        template.sendBodyAndHeaders("direct:noNamedParameters",
                "select * from customer where id = ? and name <> ':?lic' order by ID", headers);

        MockEndpoint.assertIsSatisfied(context);

        List<?> received = assertIsInstanceOf(List.class, mock.getReceivedExchanges().get(0).getIn().getBody());
        assertEquals(1, received.size());
        Map<?, ?> row = assertIsInstanceOf(Map.class, received.get(0));
        assertEquals("jstrachan", row.get("NAME"));
    }

    @Test
    public void testParameterizedQueryNamedParameterNotFound() {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeader("direct:start", "select * from customer where id = :?id order by ID",
                        "name", "jstrachan"));
        RuntimeExchangeException cause = assertIsInstanceOf(RuntimeExchangeException.class, e.getCause());
        assertTrue(cause.getMessage().contains("Cannot find key [id] in the CamelJdbcParameters header or the message headers"),
                cause.getMessage());
    }

    @Test
    public void testParameterizedQueryNoNamesArray() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        template.sendBodyAndHeader("direct:start", "select * from customer where id = ? and name = ? order by ID",
                JdbcConstants.JDBC_PARAMETERS, new String[] { "cust3", "willem" });

        MockEndpoint.assertIsSatisfied(context);

        List<?> received = assertIsInstanceOf(List.class, mock.getReceivedExchanges().get(0).getIn().getBody());
        assertEquals(1, received.size());
        Map<?, ?> row = assertIsInstanceOf(Map.class, received.get(0));
        assertEquals("willem", row.get("NAME"));
    }

    @Test
    public void testParameterizedQuery() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        Map<String, Object> jdbcParams = new HashMap<>();
        jdbcParams.put("name", "jstrachan");
        jdbcParams.put("id", "cust1");

        template.sendBodyAndHeaders("direct:start", "select * from customer where id = :?id and name = :?name order by ID",
                jdbcParams);

        MockEndpoint.assertIsSatisfied(context);

        List<?> received = assertIsInstanceOf(List.class, mock.getReceivedExchanges().get(0).getIn().getBody());
        assertEquals(1, received.size());
        Map<?, ?> row = assertIsInstanceOf(Map.class, received.get(0));
        assertEquals("jstrachan", row.get("NAME"));
    }

    @Test
    public void testParameterizedQueryJdbcHeader() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        Map<String, Object> jdbcParams = new HashMap<>();
        jdbcParams.put("id", "cust1");
        jdbcParams.put("name", "jstrachan");

        Map<String, Object> headers = new HashMap<>();
        headers.put("id", "cust2");
        // this header should take precedence so we will not get cust2
        headers.put(JdbcConstants.JDBC_PARAMETERS, jdbcParams);

        template.sendBodyAndHeaders("direct:start", "select * from customer where id = :?id and name = :?name order by ID",
                headers);

        MockEndpoint.assertIsSatisfied(context);

        List<?> received = assertIsInstanceOf(List.class, mock.getReceivedExchanges().get(0).getIn().getBody());
        assertEquals(1, received.size());
        Map<?, ?> row = assertIsInstanceOf(Map.class, received.get(0));
        assertEquals("jstrachan", row.get("NAME"));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                getContext().setUseBreadcrumb(false);

                getContext().getComponent("jdbc", JdbcComponent.class).setDataSource(db);

                from("direct:start")
                        .to("jdbc:testdb?useHeadersAsParameters=true")
                        .to("mock:result");

                from("direct:noNamedParameters")
                        .to("jdbc:testdb?useHeadersAsParameters=true&allowNamedParameters=false")
                        .to("mock:result");

                from("direct:twoCalls")
                        .setBody(constant("select * from customer where id = ?"))
                        .to("jdbc:testdb?useHeadersAsParameters=true")
                        .setBody(constant("select * from customer where id = :?customer"))
                        .to("jdbc:testdb?useHeadersAsParameters=true")
                        .to("mock:result");
            }
        };
    }

}
