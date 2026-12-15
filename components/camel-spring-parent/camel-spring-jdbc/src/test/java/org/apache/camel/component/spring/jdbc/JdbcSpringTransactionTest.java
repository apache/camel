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
package org.apache.camel.component.spring.jdbc;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class JdbcSpringTransactionTest extends AbstractJdbcTestSupport {

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    public void testRollback(boolean resetAutoCommit) {
        String uri = "spring-jdbc:testdb?resetAutoCommit=" + resetAutoCommit;
        TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(db));

        tx.executeWithoutResult(status -> {
            template.sendBody(uri, "insert into customer values('cust4','rollback')");
            status.setRollbackOnly();
        });

        assertEquals(0, countCustomers("cust4"));
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    public void testCommit(boolean resetAutoCommit) {
        String uri = "spring-jdbc:testdb?resetAutoCommit=" + resetAutoCommit;
        TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(db));

        tx.executeWithoutResult(status -> {
            template.sendBody(uri, "insert into customer values('cust5','commit')");
            template.sendBody(uri, "insert into customer values('cust6','commit')");
        });

        assertEquals(1, countCustomers("cust5"));
        assertEquals(1, countCustomers("cust6"));
    }

    private int countCustomers(String id) {
        return new JdbcTemplate(db).queryForObject("select count(*) from customer where id = ?", Integer.class, id);
    }
}
