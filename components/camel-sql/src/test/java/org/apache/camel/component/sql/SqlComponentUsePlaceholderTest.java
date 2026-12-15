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

import org.apache.camel.CamelContext;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The usePlaceholder option of the endpoint must apply to the query of the URI and to the onConsume queries, and
 * override the option of the component (CAMEL-27893). Before, only the component option was used for them.
 */
public class SqlComponentUsePlaceholderTest extends CamelTestSupport {

    private static final String URI_QUERY = "select * from projects where id = #";
    private static final String ON_CONSUME = "update projects set processed = true where id = #";

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        // no connection is opened, the endpoints only need a DataSource for their JdbcTemplate
        DriverManagerDataSource ds = new DriverManagerDataSource();
        context.getComponent("sql", SqlComponent.class).setDataSource(ds);

        SqlComponent noPlaceholder = new SqlComponent();
        noPlaceholder.setDataSource(ds);
        noPlaceholder.setUsePlaceholder(false);
        context.addComponent("sqlNoPlaceholder", noPlaceholder);
        return context;
    }

    @Test
    public void defaultReplacesPlaceholder() {
        SqlEndpoint endpoint = context.getEndpoint("sql:" + URI_QUERY + "?onConsume=" + ON_CONSUME, SqlEndpoint.class);

        assertEquals("select * from projects where id = ?", endpoint.getQuery());
        assertEquals("update projects set processed = true where id = ?", endpoint.getOnConsume());
    }

    @Test
    public void endpointUsePlaceholderFalseKeepsPlaceholder() {
        SqlEndpoint endpoint = context.getEndpoint(
                "sql:" + URI_QUERY + "?usePlaceholder=false&onConsume=" + ON_CONSUME + "&onConsumeFailed=" + ON_CONSUME
                                                   + "&onConsumeBatchComplete=" + ON_CONSUME,
                SqlEndpoint.class);

        // the # must reach the database as is, for example for a column or a string that contains it
        assertEquals(URI_QUERY, endpoint.getQuery());
        assertEquals(ON_CONSUME, endpoint.getOnConsume());
        assertEquals(ON_CONSUME, endpoint.getOnConsumeFailed());
        assertEquals(ON_CONSUME, endpoint.getOnConsumeBatchComplete());
    }

    @Test
    public void endpointUsePlaceholderTrueOverridesComponent() {
        SqlEndpoint endpoint = context.getEndpoint(
                "sqlNoPlaceholder:" + URI_QUERY + "?usePlaceholder=true&onConsume=" + ON_CONSUME, SqlEndpoint.class);

        assertEquals("select * from projects where id = ?", endpoint.getQuery());
        assertEquals("update projects set processed = true where id = ?", endpoint.getOnConsume());
    }

    @Test
    public void componentUsePlaceholderFalseIsTheDefaultOfTheEndpoints() {
        SqlEndpoint endpoint = context.getEndpoint("sqlNoPlaceholder:" + URI_QUERY, SqlEndpoint.class);

        assertEquals(URI_QUERY, endpoint.getQuery());
    }
}
