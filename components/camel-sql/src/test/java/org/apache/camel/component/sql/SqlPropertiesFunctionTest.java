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

import java.util.UUID;

import javax.sql.DataSource;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.vault.SqlVaultConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The sql properties function reads secrets from a key/value table: the key is a bound parameter of the query, and the
 * table and column names come from the vault configuration only.
 */
public class SqlPropertiesFunctionTest {

    private String url;
    private DataSource dataSource;
    private CamelContext context;

    @BeforeEach
    public void createDatabase() {
        // a database of its own, as tests may run concurrently in the same JVM
        url = "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        dataSource = new DriverManagerDataSource(url, "sa", "");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE TABLE SECRETS (SECRET_KEY VARCHAR(255), SECRET_VALUE VARCHAR(255))");
        jdbc.update("INSERT INTO SECRETS VALUES ('dbUser', 'scott')");
        jdbc.update("INSERT INTO SECRETS VALUES ('dbPassword', 'tiger')");
        context = new DefaultCamelContext();
    }

    @AfterEach
    public void dropDatabase() {
        context.stop();
        new JdbcTemplate(dataSource).execute("SHUTDOWN");
    }

    private SqlVaultConfiguration configure(String table) {
        SqlVaultConfiguration sql = context.getVaultConfiguration().sql();
        sql.setTable(table);
        sql.setKeyColumn("SECRET_KEY");
        sql.setValueColumn("SECRET_VALUE");
        return sql;
    }

    private String resolve(String placeholder) {
        return context.resolvePropertyPlaceholders(placeholder);
    }

    private static String messages(Throwable e) {
        StringBuilder answer = new StringBuilder();
        for (Throwable t = e; t != null; t = t.getCause()) {
            answer.append(t.getMessage()).append('\n');
        }
        return answer.toString();
    }

    @Test
    public void readsSecretsWithDataSourceBean() {
        context.getRegistry().bind("vaultDs", dataSource);
        configure("SECRETS").setDataSource("vaultDs");
        context.start();

        // each key gets its own row, not just any row of the table
        assertEquals("scott", resolve("{{sql:dbUser}}"));
        assertEquals("tiger", resolve("{{sql:dbPassword}}"));
        assertEquals("jdbc:scott/tiger", resolve("jdbc:{{sql:dbUser}}/{{sql:dbPassword}}"));
    }

    @Test
    public void readsSecretsWithJdbcUrl() {
        SqlVaultConfiguration sql = configure("PUBLIC.SECRETS");
        sql.setUrl(url);
        sql.setUsername("sa");
        sql.setPassword("");
        sql.setDriverClassName("org.h2.Driver");
        context.start();

        assertEquals("scott", resolve("{{sql:dbUser}}"));
    }

    @Test
    public void defaultValueOnlyWhenSecretIsMissing() {
        context.getRegistry().bind("vaultDs", dataSource);
        configure("SECRETS").setDataSource("vaultDs");
        context.start();

        assertEquals("admin", resolve("{{sql:missing:admin}}"));
        // a stored secret wins over the default value
        assertEquals("scott", resolve("{{sql:dbUser:admin}}"));
    }

    @Test
    public void missingSecretWithoutDefaultIsReportedAsMissingProperty() {
        context.getRegistry().bind("vaultDs", dataSource);
        configure("SECRETS").setDataSource("vaultDs");
        context.start();

        Exception e = assertThrows(Exception.class, () -> resolve("{{sql:missing}}"));
        assertTrue(messages(e).contains("Property with key [sql:missing] using function [sql] returned null value"),
                messages(e));
    }

    @Test
    public void keyIsBoundAsParameterNotWrittenIntoTheQuery() {
        context.getRegistry().bind("vaultDs", dataSource);
        configure("SECRETS").setDataSource("vaultDs");
        context.start();

        // written into the query, this key would match every row of the table
        assertEquals("none", resolve("{{sql:x' OR '1'='1:none}}"));
    }

    @Test
    public void duplicateKeyIsAnError() {
        new JdbcTemplate(dataSource).update("INSERT INTO SECRETS VALUES ('dbUser', 'other')");
        context.getRegistry().bind("vaultDs", dataSource);
        configure("SECRETS").setDataSource("vaultDs");
        context.start();

        // picking one of the two values would hide a broken vault
        Exception e = assertThrows(Exception.class, () -> resolve("{{sql:dbUser}}"));
        assertTrue(messages(e).contains("2 rows have this key"), messages(e));
    }

    @Test
    public void tableNameMustBePlainSqlName() {
        context.getRegistry().bind("vaultDs", dataSource);
        configure("SECRETS WHERE 1=1 --").setDataSource("vaultDs");
        context.start();

        Exception e = assertThrows(Exception.class, () -> resolve("{{sql:dbUser}}"));
        assertTrue(messages(e).contains("camel.vault.sql.table to be a plain SQL name"), messages(e));
    }

    @Test
    public void tableAndColumnsAreRequired() {
        context.getRegistry().bind("vaultDs", dataSource);
        context.getVaultConfiguration().sql().setDataSource("vaultDs");
        context.start();

        Exception e = assertThrows(Exception.class, () -> resolve("{{sql:dbUser}}"));
        assertTrue(messages(e).contains("requires setting camel.vault.sql.table"), messages(e));
    }

    @Test
    public void dataSourceOrUrlIsRequired() {
        configure("SECRETS");
        context.start();

        Exception e = assertThrows(Exception.class, () -> resolve("{{sql:dbUser}}"));
        assertTrue(messages(e).contains("requires setting camel.vault.sql.dataSource or camel.vault.sql.url"), messages(e));
    }
}
