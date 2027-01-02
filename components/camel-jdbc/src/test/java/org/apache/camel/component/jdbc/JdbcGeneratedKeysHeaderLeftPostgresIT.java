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

import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.apache.camel.Exchange;
import org.apache.camel.test.infra.postgres.services.PostgresService;
import org.apache.camel.test.infra.postgres.services.PostgresServiceFactory;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.postgresql.ds.PGSimpleDataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class JdbcGeneratedKeysHeaderLeftPostgresIT extends AbstractJdbcGeneratedKeysHeaderLeftTest {

    @RegisterExtension
    static PostgresService postgres = PostgresServiceFactory.createSingletonService();

    @Override
    protected DataSource createDataSource() {
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setUrl(postgres.jdbcUrl());
        dataSource.setUser(postgres.userName());
        dataSource.setPassword(postgres.password());
        return dataSource;
    }

    /** With the header, the driver gives the rows of RETURNING as the generated keys, and no result set. */
    @ParameterizedTest
    @EnumSource(JdbcOutputType.class)
    void insertReturning(JdbcOutputType outputType) {
        Exchange exchange = send("jdbc:db?outputType=" + outputType,
                "insert into left_header (name) values ('three') returning id, name");

        assertNull(exchange.getException());
        assertEquals(List.of(Map.of("id", 3, "name", "three")),
                exchange.getMessage().getHeader(JdbcConstants.JDBC_GENERATED_KEYS_DATA));
    }
}
