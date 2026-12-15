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

import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.component.sql.stored.template.TemplateParser;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class CallableStatementWrapperTest extends CamelTestSupport {

    /* This is necessary when debugging tests to enable HSQLDB to find
       the classes in the classpath. */
    /*
    static {
        if (System.getProperty("hsqldb.method_class_names") == null) {
            System.setProperty(
                    "hsqldb.method_class_names",
                    "org.apache.camel.component.sql.stored.*");
        }
    }
    */

    private TemplateParser templateParser;
    private EmbeddedDatabase db;
    private JdbcTemplate jdbcTemplate;
    private CallableStatementWrapperFactory factory;

    @Override
    protected void setupResources() throws Exception {
        db = new EmbeddedDatabaseBuilder()
                .setName(getClass().getSimpleName())
                .setType(EmbeddedDatabaseType.HSQL)
                .addScript("sql/storedProcedureTest.sql").build();
        jdbcTemplate = new JdbcTemplate(db);

    }

    @BeforeEach
    void setupTest() {
        templateParser = new TemplateParser(context().getClassResolver());
        this.factory = new CallableStatementWrapperFactory(jdbcTemplate, templateParser, false);
    }

    @Test
    public void shouldExecuteStoredProcedure() throws Exception {
        CallableStatementWrapper wrapper = new CallableStatementWrapper(
                "SUBNUMBERS(INTEGER ${header.v1},INTEGER ${header.v2},OUT INTEGER resultofsub)",
                factory);

        final Exchange exchange = createExchangeWithBody(null);
        exchange.getIn().setHeader("v1", 1);
        exchange.getIn().setHeader("v2", 2);

        wrapper.call(new WrapperExecuteCallback() {
            @Override
            public void execute(StatementWrapper statementWrapper) throws SQLException, DataAccessException {
                statementWrapper.populateStatement(null, exchange);

                Map resultOfQuery = (Map) statementWrapper.executeStatement();
                assertEquals(-1, resultOfQuery.get("resultofsub"));
            }
        });
    }

    @Test
    public void shouldExecuteNilacidProcedure() throws Exception {
        CallableStatementWrapper wrapper = new CallableStatementWrapper("NILADIC()", factory);

        wrapper.call(new WrapperExecuteCallback() {
            @Override
            public void execute(StatementWrapper statementWrapper) throws SQLException, DataAccessException {

                statementWrapper.populateStatement(null, null);
                Map result = (Map) statementWrapper.executeStatement();
                //no output parameter in stored procedure NILADIC()
                //Spring sets #update-count-1
                assertNotNull(result.get("#update-count-1"));
            }
        });
    }

    @Test
    public void shouldEvaluateSimpleExpressionOnEachBatchItem() {
        // ${body} must be the batch item, not the whole message body, so each item gets its own value (CAMEL-27893)
        CallableStatementWrapper wrapper = new CallableStatementWrapper("BATCHFN(VARCHAR ${body[num]})", factory);

        Map<String, Object> item1 = Map.of("num", "1");
        Map<String, Object> item2 = Map.of("num", "3");
        Exchange exchange = createExchangeWithBody(List.of(item1, item2));
        exchange.getIn().setHeader("num", "header");

        wrapper.addBatch(item1, exchange);
        wrapper.addBatch(item2, exchange);

        assertEquals(2, wrapper.batchItems.size());
        assertEquals(List.of("1"), List.copyOf(wrapper.batchItems.get(0).values()));
        assertEquals(List.of("3"), List.copyOf(wrapper.batchItems.get(1).values()));
        // the message body of the exchange is not changed
        assertEquals(List.of(item1, item2), exchange.getIn().getBody());
    }

    @Override
    protected void cleanupResources() throws Exception {
        if (db != null) {
            db.shutdown();
        }
    }
}
