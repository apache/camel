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

import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.main.Main;
import org.apache.camel.vault.SqlVaultConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The sql properties function reads secrets from a key/value table: the key is a bound parameter of the query, and the
 * table and column names come from the vault configuration, never from the placeholder.
 */
public class SqlPropertiesFunctionTest {

    private String url;
    private DataSource dataSource;
    private CamelContext context;

    @BeforeEach
    public void createDatabase() {
        // a database of its own, as tests may run concurrently in the same JVM
        url = newUrl();
        dataSource = new DriverManagerDataSource(url, "sa", "");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE TABLE SECRETS (SECRET_KEY VARCHAR(255), SECRET_VALUE VARCHAR(255))");
        jdbc.update("INSERT INTO SECRETS VALUES ('dbUser', 'scott')");
        jdbc.update("INSERT INTO SECRETS VALUES ('dbPassword', 'tiger')");
        jdbc.update("INSERT INTO SECRETS VALUES ('nullKey', NULL)");
        context = new DefaultCamelContext();
    }

    @AfterEach
    public void dropDatabase() {
        context.stop();
        new JdbcTemplate(dataSource).execute("SHUTDOWN");
    }

    private static String newUrl() {
        return "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
    }

    private SqlVaultConfiguration configure(String table) {
        SqlVaultConfiguration sql = context.getVaultConfiguration().sql();
        sql.setTable(table);
        sql.setKeyColumn("SECRET_KEY");
        sql.setValueColumn("SECRET_VALUE");
        return sql;
    }

    private void configureWithBean() {
        context.getRegistry().bind("vaultDs", dataSource);
        configure("SECRETS").setDataSource("vaultDs");
    }

    private String resolve(String placeholder) {
        return context.resolvePropertyPlaceholders(placeholder);
    }

    private String failure(String placeholder) {
        Exception e = assertThrows(Exception.class, () -> resolve(placeholder));
        StringBuilder answer = new StringBuilder();
        for (Throwable t = e; t != null; t = t.getCause()) {
            answer.append(t.getMessage()).append('\n');
        }
        return answer.toString();
    }

    private static void assertContains(String text, String expected) {
        assertTrue(text.contains(expected), () -> "Expected [" + expected + "] in: " + text);
    }

    @Test
    public void readsSecretsWithDataSourceBean() {
        configureWithBean();
        context.start();

        // each key gets its own row, not just any row of the table
        assertEquals("scott", resolve("{{sql:dbUser}}"));
        assertEquals("tiger", resolve("{{sql:dbPassword}}"));
        assertEquals("jdbc:scott/tiger", resolve("jdbc:{{sql:dbUser}}/{{sql:dbPassword}}"));
        // the values are masked where Camel shows properties
        assertTrue(context.getPropertiesComponent().getPropertiesFunction("sql").isSensitive());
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
    public void dataSourceWinsOverUrl() {
        configureWithBean();
        // a database without the table: reading from it would fail
        context.getVaultConfiguration().sql().setUrl(newUrl());
        context.start();

        assertEquals("scott", resolve("{{sql:dbUser}}"));
    }

    @Test
    public void givenDataSourceWinsOverConfiguration() {
        // the configured bean does not exist: the given DataSource must be used instead
        configure("SECRETS").setDataSource("noSuchBean");
        SqlPropertiesFunction function = new SqlPropertiesFunction(dataSource);
        function.setCamelContext(context);
        context.getPropertiesComponent().addPropertiesFunction(function);
        context.start();

        assertEquals("scott", resolve("{{sql:dbUser}}"));
    }

    @Test
    public void unknownDataSourceBeanIsAnError() {
        configure("SECRETS").setDataSource("noSuchBean");
        // the url must not be used as a fallback for a wrong bean name
        context.getVaultConfiguration().sql().setUrl(url);
        context.start();

        assertContains(failure("{{sql:dbUser}}"), "noSuchBean");
    }

    @Test
    public void defaultValueOnlyWhenSecretIsMissing() {
        configureWithBean();
        context.start();

        assertEquals("admin", resolve("{{sql:missing:admin}}"));
        // a stored secret wins over the default value
        assertEquals("scott", resolve("{{sql:dbUser:admin}}"));
        // the default value is the rest of the placeholder, also when it has a colon
        assertEquals("jdbc:h2:mem:x", resolve("{{sql:missing:jdbc:h2:mem:x}}"));
        // an empty default value is used for a missing secret
        assertEquals("", resolve("{{sql:missing:}}"));
    }

    @Test
    public void missingSecretWithoutDefaultIsReportedAsMissingProperty() {
        configureWithBean();
        context.start();

        assertContains(failure("{{sql:missing}}"), "Property with key [sql:missing] using function [sql] returned null value");
    }

    @Test
    public void nullValueIsAMissingSecret() {
        configureWithBean();
        context.start();

        assertEquals("dflt", resolve("{{sql:nullKey:dflt}}"));
        // never the text "null"
        assertContains(failure("{{sql:nullKey}}"), "returned null value");
    }

    @Test
    public void keyIsBoundAsParameterNotWrittenIntoTheQuery() {
        configureWithBean();
        context.start();

        // written into the query, this key would match every row of the table
        assertEquals("none", resolve("{{sql:x' OR '1'='1:none}}"));
    }

    @Test
    public void fieldAndVersionSyntaxArePartOfTheKey() {
        new JdbcTemplate(dataSource).update("INSERT INTO SECRETS VALUES ('db#user@2', 'literal')");
        configureWithBean();
        context.start();

        assertEquals("literal", resolve("{{sql:db#user@2}}"));
    }

    @Test
    public void duplicateKeyIsAnErrorAlsoWithDefault() {
        new JdbcTemplate(dataSource).update("INSERT INTO SECRETS VALUES ('dbUser', 'other')");
        configureWithBean();
        context.start();

        // picking one of the two values, or the default value, would hide a broken vault
        assertContains(failure("{{sql:dbUser}}"), "2 rows have this key");
        assertContains(failure("{{sql:dbUser:admin}}"), "2 rows have this key");
    }

    @Test
    public void unreachableDatabaseUsesDefaultValue() {
        SqlVaultConfiguration sql = configure("SECRETS");
        // IFEXISTS: H2 refuses to connect to a database that does not exist, as a database that is down
        sql.setUrl("jdbc:h2:mem:" + UUID.randomUUID() + ";IFEXISTS=TRUE");
        sql.setUsername("sa");
        context.start();

        assertEquals("fallback", resolve("{{sql:dbUser:fallback}}"));
        Exception e = assertThrows(Exception.class, () -> resolve("{{sql:dbUser}}"));
        String message = null;
        for (Throwable t = e; t != null && message == null; t = t.getCause()) {
            if (t.getMessage() != null && t.getMessage().startsWith("Error getting secret")) {
                message = t.getMessage();
            }
        }
        // the reason from the driver, not only the "Failed to obtain JDBC Connection" of Spring
        assertContains(String.valueOf(message), "Error getting secret from the database using key: dbUser");
        assertContains(message, "not found");
        // an empty default value does not hide the error
        assertContains(failure("{{sql:dbUser:}}"), "Error getting secret from the database using key: dbUser");
    }

    @Test
    public void missingTableIsAnErrorAlsoWithDefault() {
        context.getRegistry().bind("vaultDs", dataSource);
        configure("NO_SUCH_TABLE").setDataSource("vaultDs");
        context.start();

        // a typo in the configuration must not turn every secret into its default value
        assertContains(failure("{{sql:dbUser:fallback}}"), "is not valid for the database");
    }

    @Test
    public void tableNameMustBePlainSqlName() {
        configureWithBean();
        context.getVaultConfiguration().sql().setTable("SECRETS WHERE 1=1 --");
        context.start();

        assertContains(failure("{{sql:dbUser}}"), "camel.vault.sql.table (or CAMEL_VAULT_SQL_TABLE) to be a plain SQL name");
    }

    @Test
    public void tableHasAtMostOneSchema() {
        configureWithBean();
        context.getVaultConfiguration().sql().setTable("A.B.C");
        context.start();

        assertContains(failure("{{sql:dbUser}}"), "camel.vault.sql.table (or CAMEL_VAULT_SQL_TABLE) to be a plain SQL name");
    }

    @Test
    public void keyColumnMustBePlainSqlName() {
        configureWithBean();
        context.getVaultConfiguration().sql().setKeyColumn("1=1 OR SECRET_KEY");
        context.start();

        assertContains(failure("{{sql:dbUser}}"),
                "camel.vault.sql.keyColumn (or CAMEL_VAULT_SQL_KEY_COLUMN) to be a plain SQL name");
    }

    @Test
    public void valueColumnMustBePlainSqlName() {
        configureWithBean();
        context.getVaultConfiguration().sql().setValueColumn("SECRET_VALUE FROM SECRETS --");
        context.start();

        assertContains(failure("{{sql:dbUser}}"),
                "camel.vault.sql.valueColumn (or CAMEL_VAULT_SQL_VALUE_COLUMN) to be a plain SQL name");
    }

    @Test
    public void everyNameIsRequired() {
        // only the value column is missing: each of the three must be checked on its own
        context.getRegistry().bind("vaultDs", dataSource);
        SqlVaultConfiguration sql = context.getVaultConfiguration().sql();
        sql.setDataSource("vaultDs");
        sql.setTable("SECRETS");
        sql.setKeyColumn("SECRET_KEY");
        context.start();

        assertContains(failure("{{sql:dbUser}}"), "requires setting camel.vault.sql.table, camel.vault.sql.keyColumn");
    }

    @Test
    public void dataSourceOrUrlIsRequired() {
        configure("SECRETS");
        context.start();

        assertContains(failure("{{sql:dbUser}}"), "requires setting camel.vault.sql.dataSource or camel.vault.sql.url");
    }

    @Test
    public void driverMessageKeepsItsCauseWithoutPassword() {
        SQLException driverError
                = new SQLException("Cannot connect to jdbc:sqlserver://db:1433;user=sa;password=secret;encrypt=true");
        CannotGetJdbcConnectionException e
                = new CannotGetJdbcConnectionException("Failed to obtain JDBC Connection", driverError);

        String message = SqlPropertiesFunction.sanitize(e, null, null);

        assertContains(message, "Cannot connect to jdbc:sqlserver://db:1433");
        assertContains(message, ";password=xxxxxx;encrypt=true");
        assertTrue(!message.contains("secret"), () -> "The password is in: " + message);
    }

    @Test
    public void driverMessageWithoutConfiguredUrlAndPassword() {
        // a braced value of SQL Server and the pwd key of ODBC, which no pattern of a url masks reliably
        String configuredUrl = "jdbc:sqlserver://db:1433;password={se;cret}";
        SQLException driverError = new SQLException(
                "Login failed for " + configuredUrl + ", password se;cret is wrong; options ;PWD=other;");
        CannotGetJdbcConnectionException e
                = new CannotGetJdbcConnectionException("Failed to obtain JDBC Connection", driverError);

        String message = SqlPropertiesFunction.sanitize(e, configuredUrl, "se;cret");

        assertContains(message, "Login failed for <the configured JDBC url>, password xxxxxx is wrong");
        assertContains(message, ";PWD=xxxxxx;");
        assertTrue(!message.contains("cret") && !message.contains("other"), () -> "A password is in: " + message);
    }

    @Test
    public void dataSourceBeanReferenceIsAccepted() {
        context.getRegistry().bind("vaultDs", dataSource);
        configure("SECRETS").setDataSource("#bean:vaultDs");
        context.start();

        // such as from CAMEL_VAULT_SQL_DATA_SOURCE, which Camel Main does not resolve
        assertEquals("scott", resolve("{{sql:dbUser}}"));
    }

    @Test
    public void environmentVariablesReplaceTheWholeConnection() {
        // the properties point to a DataSource bean that does not exist, and to another table
        configure("OTHER_TABLE").setDataSource("noSuchBean");
        SqlPropertiesFunction function = new SqlPropertiesFunction();
        Map<String, String> env = Map.of(
                "CAMEL_VAULT_SQL_URL", url, "CAMEL_VAULT_SQL_USERNAME", "sa",
                "CAMEL_VAULT_SQL_TABLE", "SECRETS", "CAMEL_VAULT_SQL_KEY_COLUMN", "SECRET_KEY",
                "CAMEL_VAULT_SQL_VALUE_COLUMN", "SECRET_VALUE");
        function.setEnvironment(env::get);
        function.setCamelContext(context);
        context.getPropertiesComponent().addPropertiesFunction(function);
        context.start();

        // the url of the environment wins over the dataSource property, and the table of the environment over its property
        assertEquals("scott", resolve("{{sql:dbUser}}"));
    }

    @Test
    public void tableAndColumnsFromPropertiesWithDatabaseInEnvironment() {
        // as on Kubernetes: the database in environment variables, the table and its columns in application.properties
        configure("SECRETS");
        SqlPropertiesFunction function = new SqlPropertiesFunction();
        Map<String, String> env = Map.of("CAMEL_VAULT_SQL_URL", url, "CAMEL_VAULT_SQL_USERNAME", "sa");
        function.setEnvironment(env::get);
        function.setCamelContext(context);
        context.getPropertiesComponent().addPropertiesFunction(function);
        context.start();

        assertEquals("scott", resolve("{{sql:dbUser}}"));
    }

    @Test
    public void connectionPropertiesAreUsedWithoutDatabaseInEnvironment() {
        // the properties point to a table that does not exist
        context.getRegistry().bind("vaultDs", dataSource);
        configure("OTHER_TABLE").setDataSource("vaultDs");
        SqlPropertiesFunction function = new SqlPropertiesFunction();
        // a table name alone in the environment does not switch the connection to the environment variables
        Map<String, String> env = Map.of("CAMEL_VAULT_SQL_TABLE", "SECRETS");
        function.setEnvironment(env::get);
        function.setCamelContext(context);
        context.getPropertiesComponent().addPropertiesFunction(function);
        context.start();

        assertEquals("scott", resolve("{{sql:dbUser}}"));
    }

    @Test
    public void readsSecretsAgainAfterRestart() {
        // a url, as stopping the context clears the beans bound to its registry
        SqlVaultConfiguration sql = configure("SECRETS");
        sql.setUrl(url);
        sql.setUsername("sa");
        context.start();
        assertEquals("scott", resolve("{{sql:dbUser}}"));

        context.stop();
        context.start();

        assertEquals("tiger", resolve("{{sql:dbPassword}}"));
    }

    @Test
    public void lookupOfStoppedFunctionIsAnError() {
        SqlPropertiesFunction function = new SqlPropertiesFunction(dataSource);

        // not a database error, and never a default value
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> function.apply("dbUser:fallback"));
        assertContains(e.getMessage(), "not started");
    }

    @Test
    public void mainConfiguresTheFunctionWithProperties() {
        Main main = new Main();
        main.bind("vaultDs", dataSource);
        main.addInitialProperty("camel.vault.sql.dataSource", "vaultDs");
        main.addInitialProperty("camel.vault.sql.table", "SECRETS");
        main.addInitialProperty("camel.vault.sql.keyColumn", "SECRET_KEY");
        main.addInitialProperty("camel.vault.sql.valueColumn", "SECRET_VALUE");
        main.start();
        try {
            assertEquals("scott", main.getCamelContext().resolvePropertyPlaceholders("{{sql:dbUser}}"));
        } finally {
            main.stop();
        }
    }

    @Test
    public void mainConfiguresTheFunctionWithFluentBuilder() {
        Main main = new Main();
        main.configure().vault().sql()
                .withUrl(url)
                .withUsername("sa")
                .withPassword("")
                .withTable("SECRETS")
                .withKeyColumn("SECRET_KEY")
                .withValueColumn("SECRET_VALUE")
                .end();
        main.start();
        try {
            assertEquals("scott", main.getCamelContext().resolvePropertyPlaceholders("{{sql:dbUser}}"));
        } finally {
            main.stop();
        }
    }

    @Test
    public void mainUsesSqlVaultConfigurationBean() {
        SqlVaultConfiguration sql = new SqlVaultConfiguration();
        sql.setDataSource("vaultDs");
        sql.setTable("SECRETS");
        sql.setKeyColumn("SECRET_KEY");
        sql.setValueColumn("SECRET_VALUE");
        Main main = new Main();
        main.bind("vaultDs", dataSource);
        main.bind("sqlVault", sql);
        main.start();
        try {
            assertEquals("scott", main.getCamelContext().resolvePropertyPlaceholders("{{sql:dbUser}}"));
        } finally {
            main.stop();
        }
    }
}
