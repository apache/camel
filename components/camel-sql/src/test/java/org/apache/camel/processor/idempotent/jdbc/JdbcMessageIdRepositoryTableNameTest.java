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
package org.apache.camel.processor.idempotent.jdbc;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JdbcMessageIdRepositoryTableNameTest {

    private EmbeddedDatabase dataSource;

    @BeforeEach
    void setUp() {
        dataSource = new EmbeddedDatabaseBuilder()
                .setType(EmbeddedDatabaseType.H2)
                .generateUniqueName(true)
                .build();
    }

    @AfterEach
    void tearDown() {
        dataSource.shutdown();
    }

    @Test
    void tableNameKeepsAStatementThatIsSet() {
        JdbcMessageIdRepository repository = new JdbcMessageIdRepository(dataSource, "myProcessor");
        String query = JdbcMessageIdRepository.DEFAULT_QUERY_STRING.replace("CAMEL_MESSAGEPROCESSED", "OTHER_TABLE");
        repository.setQueryString(query);
        repository.setTableName("CUSTOM_TABLE");
        repository.init();

        assertEquals(query, repository.getQueryString());
        assertEquals(JdbcMessageIdRepository.DEFAULT_INSERT_STRING.replace("CAMEL_MESSAGEPROCESSED", "CUSTOM_TABLE"),
                repository.getInsertString());
    }

    @Test
    void tableNameKeepsAQueryAllStringThatIsSet() {
        JdbcCachedMessageIdRepository repository = new JdbcCachedMessageIdRepository(dataSource, "myProcessor");
        String query = JdbcCachedMessageIdRepository.DEFAULT_QUERY_ALL_STRING.replace("CAMEL_MESSAGEPROCESSED", "OTHER_TABLE");
        repository.setQueryAllString(query);
        repository.setTableName("CUSTOM_TABLE");
        repository.init();

        assertEquals(query, repository.getQueryAllString());
    }

    @Test
    void tableNameRewritesTheDefaultQueryAllString() {
        JdbcCachedMessageIdRepository repository = new JdbcCachedMessageIdRepository(dataSource, "myProcessor");
        repository.setTableName("CUSTOM_TABLE");
        repository.init();

        assertEquals(JdbcCachedMessageIdRepository.DEFAULT_QUERY_ALL_STRING.replace("CAMEL_MESSAGEPROCESSED", "CUSTOM_TABLE"),
                repository.getQueryAllString());
    }
}
