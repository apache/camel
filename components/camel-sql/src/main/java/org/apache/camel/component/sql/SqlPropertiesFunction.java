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
import java.util.regex.Pattern;

import javax.sql.DataSource;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.PropertiesFunction;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.vault.SqlVaultConfiguration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * A {@link PropertiesFunction} that reads the value of a property from a table of a SQL database, used as a vault of
 * key/value secrets.
 * <p/>
 * The database and the table are configured with the properties (or else, each of them, with the environment variable
 * in brackets, which wins over the property):
 * <ul>
 * <li><tt>camel.vault.sql.dataSource</tt> (<tt>CAMEL_VAULT_SQL_DATA_SOURCE</tt>): the name of a DataSource bean in the
 * registry</li>
 * <li><tt>camel.vault.sql.url</tt>, <tt>camel.vault.sql.username</tt>, <tt>camel.vault.sql.password</tt> and
 * <tt>camel.vault.sql.driverClassName</tt> (<tt>CAMEL_VAULT_SQL_URL</tt>, <tt>CAMEL_VAULT_SQL_USERNAME</tt>,
 * <tt>CAMEL_VAULT_SQL_PASSWORD</tt> and <tt>CAMEL_VAULT_SQL_DRIVER_CLASS_NAME</tt>): how to connect to the database
 * when no DataSource is set</li>
 * <li><tt>camel.vault.sql.table</tt>, <tt>camel.vault.sql.keyColumn</tt> and <tt>camel.vault.sql.valueColumn</tt>
 * (<tt>CAMEL_VAULT_SQL_TABLE</tt>, <tt>CAMEL_VAULT_SQL_KEY_COLUMN</tt> and <tt>CAMEL_VAULT_SQL_VALUE_COLUMN</tt>): the
 * table with the secrets, the column with the name of a secret and the column with its value</li>
 * </ul>
 * <p/>
 * <tt>sql:myUsername</tt> returns the value of the row whose key column is <tt>myUsername</tt>, and
 * <tt>sql:myUsername:admin</tt> returns <tt>admin</tt> when there is no such row, or the database cannot be read.
 */
@org.apache.camel.spi.annotations.PropertiesFunction("sql")
public class SqlPropertiesFunction extends ServiceSupport implements PropertiesFunction, CamelContextAware {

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

    private CamelContext camelContext;
    private DataSource dataSource;
    private JdbcTemplate jdbcTemplate;
    private String query;

    public SqlPropertiesFunction() {
    }

    /**
     * A function that reads the secrets with the given DataSource, instead of the one that is configured.
     */
    public SqlPropertiesFunction(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        SqlVaultConfiguration configuration = getCamelContext().getVaultConfiguration().sql();
        String table = setting(ENV_TABLE, configuration.getTable());
        String keyColumn = setting(ENV_KEY_COLUMN, configuration.getKeyColumn());
        String valueColumn = setting(ENV_VALUE_COLUMN, configuration.getValueColumn());
        if (ObjectHelper.isEmpty(table) || ObjectHelper.isEmpty(keyColumn) || ObjectHelper.isEmpty(valueColumn)) {
            throw new RuntimeCamelException(
                    "Using the SQL Properties Function requires setting camel.vault.sql.table, camel.vault.sql.keyColumn"
                                            + " and camel.vault.sql.valueColumn");
        }
        checkName("table", table, TABLE);
        checkName("keyColumn", keyColumn, IDENTIFIER);
        checkName("valueColumn", valueColumn, IDENTIFIER);
        query = "SELECT " + valueColumn + " FROM " + table + " WHERE " + keyColumn + " = ?";

        DataSource ds = dataSource;
        if (ds == null) {
            ds = createDataSource(configuration);
        }
        jdbcTemplate = new JdbcTemplate(ds);
    }

    private DataSource createDataSource(SqlVaultConfiguration configuration) {
        String name = setting(ENV_DATA_SOURCE, configuration.getDataSource());
        if (ObjectHelper.isNotEmpty(name)) {
            return CamelContextHelper.mandatoryLookup(getCamelContext(), name, DataSource.class);
        }
        String url = setting(ENV_URL, configuration.getUrl());
        if (ObjectHelper.isEmpty(url)) {
            throw new RuntimeCamelException(
                    "Using the SQL Properties Function requires setting camel.vault.sql.dataSource or camel.vault.sql.url");
        }
        DriverManagerDataSource answer = new DriverManagerDataSource(
                url, setting(ENV_USERNAME, configuration.getUsername()), setting(ENV_PASSWORD, configuration.getPassword()));
        String driverClassName = setting(ENV_DRIVER_CLASS_NAME, configuration.getDriverClassName());
        if (ObjectHelper.isNotEmpty(driverClassName)) {
            answer.setDriverClassName(driverClassName);
        }
        return answer;
    }

    private static String setting(String env, String value) {
        String answer = System.getenv(env);
        return ObjectHelper.isNotEmpty(answer) ? answer : value;
    }

    private static void checkName(String option, String value, Pattern pattern) {
        if (!pattern.matcher(value).matches()) {
            throw new RuntimeCamelException(
                    "Using the SQL Properties Function requires camel.vault.sql." + option
                                            + " to be a plain SQL name, but it is: " + value);
        }
    }

    @Override
    protected void doStop() throws Exception {
        jdbcTemplate = null;
        query = null;
        super.doStop();
    }

    @Override
    public String getName() {
        return "sql";
    }

    @Override
    public boolean isSensitive() {
        // the values are secrets
        return true;
    }

    @Override
    public String apply(String remainder) {
        String key = remainder;
        String defaultValue = null;
        if (remainder.contains(":")) {
            key = StringHelper.before(remainder, ":");
            defaultValue = StringHelper.after(remainder, ":");
        }

        List<String> values;
        try {
            values = jdbcTemplate.queryForList(query, String.class, key);
        } catch (Exception e) {
            if (defaultValue != null) {
                return defaultValue;
            }
            throw new RuntimeCamelException(
                    "Error getting secret from the database using key: " + key + " due to: " + e.getMessage(), e);
        }
        if (values.size() > 1) {
            throw new RuntimeCamelException(
                    "Error getting secret from the database using key: " + key + " due to: " + values.size()
                                            + " rows have this key");
        }
        String value = values.isEmpty() ? null : values.get(0);
        // no secret: the default value, or else null, so the property is reported as missing
        return value != null ? value : defaultValue;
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
