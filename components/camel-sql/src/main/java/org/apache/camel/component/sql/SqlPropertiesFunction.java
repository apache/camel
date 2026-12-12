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

import java.util.List;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.PropertiesFunction;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.SensitiveUtils;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.URISupport;
import org.apache.camel.vault.SqlVaultConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * A {@link PropertiesFunction} that reads the value of a property from a table of a SQL database, used as a vault of
 * key/value secrets.
 * <p/>
 * The database and the table are configured with these properties, or else with the environment variables in
 * parentheses:
 * <ul>
 * <li>{@code camel.vault.sql.dataSource} ({@code CAMEL_VAULT_SQL_DATA_SOURCE}): the name of a DataSource bean in the
 * registry</li>
 * <li>{@code camel.vault.sql.url}, {@code camel.vault.sql.username}, {@code camel.vault.sql.password} and
 * {@code camel.vault.sql.driverClassName} ({@code CAMEL_VAULT_SQL_URL}, {@code CAMEL_VAULT_SQL_USERNAME},
 * {@code CAMEL_VAULT_SQL_PASSWORD} and {@code CAMEL_VAULT_SQL_DRIVER_CLASS_NAME}): how to connect to the database when
 * no DataSource is set</li>
 * <li>{@code camel.vault.sql.table}, {@code camel.vault.sql.keyColumn} and {@code camel.vault.sql.valueColumn}
 * ({@code CAMEL_VAULT_SQL_TABLE}, {@code CAMEL_VAULT_SQL_KEY_COLUMN} and {@code CAMEL_VAULT_SQL_VALUE_COLUMN}): the
 * table with the secrets, the column with the name of a secret and the column with its value</li>
 * </ul>
 * When {@code CAMEL_VAULT_SQL_DATA_SOURCE} or {@code CAMEL_VAULT_SQL_URL} is set, all the settings of the connection
 * (data source, url, username, password and driver class name) are read from the environment variables, and otherwise
 * all of them from the properties. The table and the columns are read each from its environment variable when it is
 * set, and otherwise from its property.
 * <p/>
 * {@code sql:myUsername} returns the value of the row whose key column is {@code myUsername}, or null (a missing
 * property) when there is no such row or its value is NULL. {@code sql:myUsername:admin} returns {@code admin} instead,
 * and also when the database cannot be reached. A table or column that does not exist is an error, also with a default
 * value.
 */
@org.apache.camel.spi.annotations.PropertiesFunction("sql")
public class SqlPropertiesFunction extends ServiceSupport implements PropertiesFunction, CamelContextAware {

    private static final Logger LOG = LoggerFactory.getLogger(SqlPropertiesFunction.class);

    private static final String ENV_DATA_SOURCE = "CAMEL_VAULT_SQL_DATA_SOURCE";
    private static final String ENV_URL = "CAMEL_VAULT_SQL_URL";
    private static final String ENV_USERNAME = "CAMEL_VAULT_SQL_USERNAME";
    private static final String ENV_PASSWORD = "CAMEL_VAULT_SQL_PASSWORD";
    private static final String ENV_DRIVER_CLASS_NAME = "CAMEL_VAULT_SQL_DRIVER_CLASS_NAME";
    private static final String ENV_TABLE = "CAMEL_VAULT_SQL_TABLE";
    private static final String ENV_KEY_COLUMN = "CAMEL_VAULT_SQL_KEY_COLUMN";
    private static final String ENV_VALUE_COLUMN = "CAMEL_VAULT_SQL_VALUE_COLUMN";

    // the table and the columns are written into the query (only the key is a parameter), so they must be plain names
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_$]*");
    private static final Pattern TABLE = Pattern.compile(IDENTIFIER.pattern() + "(\\." + IDENTIFIER.pattern() + ")?");
    // a parameter of a JDBC url written with semicolons (such as ;password=secret), which URISupport does not mask
    private static final Pattern SEMICOLON_PARAMETER = Pattern.compile(";([^;=]*)=([^;]*)");

    private CamelContext camelContext;
    private DataSource dataSource;
    private UnaryOperator<String> environment = System::getenv;
    private JdbcTemplate jdbcTemplate;
    private String table;
    private String query;
    // the configured url and password, removed as they are from the messages of the driver
    private String url;
    private String password;

    public SqlPropertiesFunction() {
    }

    /**
     * A function that reads the secrets with the given DataSource, instead of the one that is configured.
     */
    public SqlPropertiesFunction(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * The environment variables to read the settings from (the system environment by default).
     */
    void setEnvironment(UnaryOperator<String> environment) {
        this.environment = environment;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        SqlVaultConfiguration settings = settings();
        String keyColumn = settings.getKeyColumn();
        String valueColumn = settings.getValueColumn();
        table = settings.getTable();
        if (ObjectHelper.isEmpty(table) || ObjectHelper.isEmpty(keyColumn) || ObjectHelper.isEmpty(valueColumn)) {
            throw new RuntimeCamelException(
                    "Using the SQL Properties Function requires setting camel.vault.sql.table, camel.vault.sql.keyColumn"
                                            + " and camel.vault.sql.valueColumn (or " + ENV_TABLE + ", "
                                            + ENV_KEY_COLUMN + " and " + ENV_VALUE_COLUMN + ")");
        }
        checkName("table", ENV_TABLE, table, TABLE);
        checkName("keyColumn", ENV_KEY_COLUMN, keyColumn, IDENTIFIER);
        checkName("valueColumn", ENV_VALUE_COLUMN, valueColumn, IDENTIFIER);
        query = "SELECT " + valueColumn + " FROM " + table + " WHERE " + keyColumn + " = ?";

        String source = "the given DataSource";
        DataSource ds = dataSource;
        if (ds == null) {
            if (ObjectHelper.isNotEmpty(settings.getDataSource())) {
                String name = beanName(settings.getDataSource());
                source = "the DataSource bean " + name;
                ds = CamelContextHelper.mandatoryLookup(getCamelContext(), name, DataSource.class);
            } else {
                ds = createDataSource(settings);
                url = settings.getUrl();
                password = settings.getPassword();
                // not the url itself: it may hold a password in a form that cannot be masked (such as ;password=)
                source = "the configured JDBC url";
            }
        }
        jdbcTemplate = new JdbcTemplate(ds);
        LOG.info("SQL Properties Function reads the secrets from table {} (key column {}, value column {}) with {}",
                table, keyColumn, valueColumn, source);
    }

    /**
     * The settings of the connection from the environment variables when the database is set there, or else from the
     * vault configuration: never a mix of both, so that a setting of one cannot point the other to another database.
     * The table and the columns are read each from its environment variable when it is set, or else from the vault
     * configuration.
     */
    private SqlVaultConfiguration settings() {
        // the configuration that is set (such as a SqlVaultConfiguration bean of the registry with Camel Main)
        SqlVaultConfiguration configured = getCamelContext().getVaultConfiguration().getSqlVaultConfiguration();
        if (configured == null) {
            configured = getCamelContext().getVaultConfiguration().sql();
        }
        SqlVaultConfiguration answer = new SqlVaultConfiguration();
        if (ObjectHelper.isEmpty(environment.apply(ENV_DATA_SOURCE)) && ObjectHelper.isEmpty(environment.apply(ENV_URL))) {
            answer.setDataSource(configured.getDataSource());
            answer.setUrl(configured.getUrl());
            answer.setUsername(configured.getUsername());
            answer.setPassword(configured.getPassword());
            answer.setDriverClassName(configured.getDriverClassName());
        } else {
            answer.setDataSource(environment.apply(ENV_DATA_SOURCE));
            answer.setUrl(environment.apply(ENV_URL));
            answer.setUsername(environment.apply(ENV_USERNAME));
            answer.setPassword(environment.apply(ENV_PASSWORD));
            answer.setDriverClassName(environment.apply(ENV_DRIVER_CLASS_NAME));
        }
        answer.setTable(environmentOr(ENV_TABLE, configured.getTable()));
        answer.setKeyColumn(environmentOr(ENV_KEY_COLUMN, configured.getKeyColumn()));
        answer.setValueColumn(environmentOr(ENV_VALUE_COLUMN, configured.getValueColumn()));
        return answer;
    }

    private String environmentOr(String name, String configured) {
        String value = environment.apply(name);
        return ObjectHelper.isNotEmpty(value) ? value : configured;
    }

    /**
     * The name of the DataSource bean, without the {@code #bean:} or {@code #} of a reference (such as from the
     * environment variable, which Camel Main does not resolve).
     */
    private static String beanName(String reference) {
        if (reference.startsWith("#bean:")) {
            return reference.substring(6);
        }
        return reference.startsWith("#") ? reference.substring(1) : reference;
    }

    private static DataSource createDataSource(SqlVaultConfiguration settings) {
        if (ObjectHelper.isEmpty(settings.getUrl())) {
            throw new RuntimeCamelException(
                    "Using the SQL Properties Function requires setting camel.vault.sql.dataSource or camel.vault.sql.url"
                                            + " (or " + ENV_DATA_SOURCE + " or " + ENV_URL + ")");
        }
        DriverManagerDataSource answer
                = new DriverManagerDataSource(settings.getUrl(), settings.getUsername(), settings.getPassword());
        if (ObjectHelper.isNotEmpty(settings.getDriverClassName())) {
            answer.setDriverClassName(settings.getDriverClassName());
        }
        return answer;
    }

    private static void checkName(String option, String env, String value, Pattern pattern) {
        if (!pattern.matcher(value).matches()) {
            throw new RuntimeCamelException(
                    "Using the SQL Properties Function requires camel.vault.sql." + option + " (or " + env
                                            + ") to be a plain SQL name, but it is: " + value);
        }
    }

    @Override
    protected void doStop() throws Exception {
        jdbcTemplate = null;
        url = null;
        password = null;
        query = null;
        super.doStop();
    }

    @Override
    public String getName() {
        return "sql";
    }

    @Override
    public boolean isSensitive() {
        return true;
    }

    @Override
    public String apply(String remainder) {
        JdbcTemplate template = jdbcTemplate;
        if (template == null) {
            throw new IllegalStateException("The SQL Properties Function is not started");
        }
        String key = remainder;
        String defaultValue = null;
        if (remainder.contains(":")) {
            key = StringHelper.before(remainder, ":");
            defaultValue = StringHelper.after(remainder, ":");
        }

        List<String> values;
        try {
            values = template.queryForList(query, String.class, key);
        } catch (BadSqlGrammarException e) {
            // the table or a column does not exist: an error of the configuration, never hidden by a default value
            throw new RuntimeCamelException(
                    "Error getting secret from the database using key: " + key + " due to: the query " + query
                                            + " is not valid for the database: " + sanitize(e, url, password),
                    e);
        } catch (DataAccessException e) {
            if (ObjectHelper.isNotEmpty(defaultValue)) {
                LOG.warn("Cannot read the secret {} from table {}, using its default value. Caused by: {}", key, table,
                        sanitize(e, url, password));
                return defaultValue;
            }
            throw new RuntimeCamelException(
                    "Error getting secret from the database using key: " + key + " due to: " + sanitize(e, url, password), e);
        }
        if (values.size() > 1) {
            throw new RuntimeCamelException(
                    "Error getting secret from the database using key: " + key + " due to: " + values.size()
                                            + " rows have this key");
        }
        String value = values.isEmpty() ? null : values.get(0);
        if (value == null) {
            LOG.debug("No secret with key {} in table {}", key, table);
            // the default value, or else null, so the property is reported as missing
            return defaultValue;
        }
        return value;
    }

    /**
     * The message of the root cause (Spring does not add the cause to the message of its exceptions, such as the reason
     * of a "Failed to obtain JDBC Connection"), without the configured url and password, nor a password of a JDBC url
     * that the driver may write in it.
     */
    static String sanitize(DataAccessException e, String url, String password) {
        Throwable cause = e.getMostSpecificCause();
        String message = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getName();
        // first as they are, as the syntax of a url differs by driver (such as a password={a;b} of SQL Server)
        if (ObjectHelper.isNotEmpty(url)) {
            message = message.replace(url, "<the configured JDBC url>");
        }
        if (ObjectHelper.isNotEmpty(password)) {
            message = message.replace(password, "xxxxxx");
        }
        Matcher matcher = SEMICOLON_PARAMETER.matcher(message);
        StringBuilder answer = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1).trim();
            boolean sensitive = SensitiveUtils.containsSensitive(name) || name.equalsIgnoreCase("pwd")
                    || name.equalsIgnoreCase("passwd");
            String replacement = sensitive
                    ? ";" + matcher.group(1) + "=xxxxxx" : matcher.group();
            matcher.appendReplacement(answer, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(answer);
        return URISupport.sanitizeUri(answer.toString());
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }
}
