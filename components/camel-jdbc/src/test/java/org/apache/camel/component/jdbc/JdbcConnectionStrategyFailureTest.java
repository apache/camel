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

import java.sql.Connection;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

public class JdbcConnectionStrategyFailureTest extends AbstractJdbcTestSupport {

    @BindToRegistry("failingStrategy")
    private final FailingConnectionStrategy strategy = new FailingConnectionStrategy();

    @Test
    public void connectionIsReleasedWhenIsConnectionTransactionalFails() {
        Exchange exchange = template.send("jdbc:testdb?connectionStrategy=#failingStrategy",
                e -> e.getMessage().setBody("select * from customer"));

        assertInstanceOf(IllegalStateException.class, exchange.getException());
        assertEquals(1, strategy.released.get(), "connection not released");
    }

    private static final class FailingConnectionStrategy implements ConnectionStrategy {

        private final AtomicInteger released = new AtomicInteger();

        @Override
        public Connection getConnection(DataSource dataSource) throws Exception {
            return dataSource.getConnection();
        }

        @Override
        public boolean isConnectionTransactional(Connection connection, DataSource dataSource) {
            throw new IllegalStateException("cannot tell whether the connection is transactional");
        }

        @Override
        public void releaseConnection(Connection connection, DataSource dataSource) throws Exception {
            released.incrementAndGet();
            connection.close();
        }
    }
}
