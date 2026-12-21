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

import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The JDBC idempotent repositories built with the no-arg constructor and configured with the dataSource property, as a
 * bean in Spring XML, YAML or Camel Main is.
 */
class JdbcMessageIdRepositoryDataSourceTest {

    private static final String PROCESSOR_NAME = "myProcessor";

    private final List<AbstractJdbcMessageIdRepository> repositories = new ArrayList<>();
    private EmbeddedDatabase dataSource;
    private CamelContext context;

    @BeforeEach
    void setUp() {
        dataSource = createDatabase();
        context = new DefaultCamelContext();
    }

    private static EmbeddedDatabase createDatabase() {
        return new EmbeddedDatabaseBuilder()
                .setType(EmbeddedDatabaseType.H2)
                .generateUniqueName(true)
                .build();
    }

    private static DataSource transactionDataSource(AbstractJdbcMessageIdRepository repository) {
        DataSourceTransactionManager transactionManager = assertInstanceOf(DataSourceTransactionManager.class,
                repository.getTransactionTemplate().getTransactionManager());
        return transactionManager.getDataSource();
    }

    @AfterEach
    void tearDown() {
        repositories.forEach(AbstractJdbcMessageIdRepository::stop);
        context.stop();
        dataSource.shutdown();
    }

    @Test
    void jdbcMessageIdRepositoryUsesTheDataSource() {
        JdbcMessageIdRepository repository = configure(new JdbcMessageIdRepository());

        assertStoresKeys(repository);
    }

    @Test
    void jdbcCachedMessageIdRepositoryUsesTheDataSource() {
        JdbcCachedMessageIdRepository repository = configure(new JdbcCachedMessageIdRepository());

        assertStoresKeys(repository);
    }

    @Test
    void jdbcOrphanLockAwareIdempotentRepositoryUsesTheDataSource() {
        JdbcOrphanLockAwareIdempotentRepository repository = configure(new JdbcOrphanLockAwareIdempotentRepository(context));
        repository.setLockMaxAgeMillis(30000);
        repository.setLockKeepAliveIntervalMillis(3000);

        assertStoresKeys(repository);
    }

    @Test
    void jdbcTemplateAndTransactionTemplateThatAreSetAreKept() {
        JdbcMessageIdRepository other = new JdbcMessageIdRepository(dataSource, PROCESSOR_NAME);
        JdbcMessageIdRepository repository = configure(new JdbcMessageIdRepository());
        repository.setJdbcTemplate(other.getJdbcTemplate());
        repository.setTransactionTemplate(other.getTransactionTemplate());
        repositories.add(repository);
        repository.start();

        assertSame(other.getJdbcTemplate(), repository.getJdbcTemplate());
        assertSame(other.getTransactionTemplate(), repository.getTransactionTemplate());
    }

    @Test
    void transactionTemplateIsCreatedFromTheJdbcTemplate() {
        JdbcMessageIdRepository repository = new JdbcMessageIdRepository();
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        repository.setJdbcTemplate(jdbcTemplate);
        repository.setProcessorName(PROCESSOR_NAME);

        assertStoresKeys(repository);

        assertSame(jdbcTemplate, repository.getJdbcTemplate());
        DataSourceTransactionManager transactionManager = assertInstanceOf(DataSourceTransactionManager.class,
                repository.getTransactionTemplate().getTransactionManager());
        assertSame(dataSource, transactionManager.getDataSource());
    }

    @Test
    void transactionTemplateUsesTheDataSourceOfTheJdbcTemplate() {
        EmbeddedDatabase other = createDatabase();
        try {
            JdbcMessageIdRepository repository = configure(new JdbcMessageIdRepository());
            repository.setJdbcTemplate(new JdbcTemplate(other));
            repositories.add(repository);
            repository.start();

            assertSame(other, transactionDataSource(repository));
        } finally {
            repositories.forEach(AbstractJdbcMessageIdRepository::stop);
            other.shutdown();
        }
    }

    @Test
    void templatesCreatedOnStartFollowTheJdbcTemplateSetBeforeARestart() {
        EmbeddedDatabase other = createDatabase();
        try {
            JdbcMessageIdRepository repository = new JdbcMessageIdRepository();
            repository.setProcessorName(PROCESSOR_NAME);
            repository.setJdbcTemplate(new JdbcTemplate(dataSource));
            repositories.add(repository);
            repository.start();
            assertSame(dataSource, transactionDataSource(repository));
            repository.stop();

            JdbcTemplate otherTemplate = new JdbcTemplate(other);
            repository.setJdbcTemplate(otherTemplate);
            repository.start();

            assertSame(otherTemplate, repository.getJdbcTemplate());
            assertSame(other, transactionDataSource(repository));
        } finally {
            repositories.forEach(AbstractJdbcMessageIdRepository::stop);
            other.shutdown();
        }
    }

    @Test
    void templatesCreatedOnStartFollowTheDataSourceSetBeforeARestart() {
        EmbeddedDatabase other = createDatabase();
        try {
            JdbcMessageIdRepository repository = configure(new JdbcMessageIdRepository());
            repositories.add(repository);
            repository.start();
            assertSame(dataSource, repository.getJdbcTemplate().getDataSource());
            repository.stop();

            repository.setDataSource(other);
            repository.start();

            assertSame(other, repository.getJdbcTemplate().getDataSource());
            assertSame(other, transactionDataSource(repository));
        } finally {
            repositories.forEach(AbstractJdbcMessageIdRepository::stop);
            other.shutdown();
        }
    }

    @Test
    void constructorWithDataSourceSetsTheDataSourceProperty() {
        JdbcMessageIdRepository repository = new JdbcMessageIdRepository(dataSource, PROCESSOR_NAME);

        assertSame(dataSource, repository.getDataSource());
    }

    @Test
    void failsWithoutDataSourceOrJdbcTemplate() {
        JdbcMessageIdRepository repository = new JdbcMessageIdRepository();
        repository.setProcessorName(PROCESSOR_NAME);

        Exception e = assertThrows(IllegalArgumentException.class, repository::start);
        assertEquals("Set dataSource or jdbcTemplate on JdbcMessageIdRepository", e.getMessage());
    }

    @Test
    void failsWithoutTransactionTemplateWhenTheJdbcTemplateHasNoDataSource() {
        JdbcMessageIdRepository repository = new JdbcMessageIdRepository();
        repository.setJdbcTemplate(new JdbcTemplate());
        repository.setProcessorName(PROCESSOR_NAME);

        Exception e = assertThrows(IllegalArgumentException.class, repository::start);
        assertEquals(
                "Set transactionTemplate on JdbcMessageIdRepository, as its jdbcTemplate has no DataSource to create one from",
                e.getMessage());
    }

    @Test
    void failsWithoutProcessorName() {
        JdbcMessageIdRepository repository = new JdbcMessageIdRepository();
        repository.setDataSource(dataSource);

        Exception e = assertThrows(IllegalArgumentException.class, repository::start);
        assertEquals("Set processorName on JdbcMessageIdRepository", e.getMessage());
    }

    private <T extends AbstractJdbcMessageIdRepository> T configure(T repository) {
        repository.setDataSource(dataSource);
        repository.setProcessorName(PROCESSOR_NAME);
        return repository;
    }

    private void assertStoresKeys(AbstractJdbcMessageIdRepository repository) {
        repositories.add(repository);
        repository.start();

        assertTrue(repository.add("1"));
        assertFalse(repository.add("1"));
        assertTrue(repository.contains("1"));
        assertEquals(1, new JdbcTemplate(dataSource).queryForObject(
                "SELECT COUNT(*) FROM CAMEL_MESSAGEPROCESSED WHERE processorName = ? AND messageId = ?", Integer.class,
                PROCESSOR_NAME, "1"));
        assertTrue(repository.remove("1"));
        assertFalse(repository.contains("1"));
    }
}
