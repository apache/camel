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
package org.apache.camel.vault;

import org.apache.camel.spi.Metadata;
import org.jspecify.annotations.Nullable;

/**
 * Configuration for reading secrets from a table of a SQL database, with the sql properties function of camel-sql.
 *
 * @since 4.25
 */
public class SqlVaultConfiguration extends VaultConfiguration {

    @Metadata(description = "The name of the DataSource bean in the registry to read the secrets with. When it is not set,"
                            + " the url, username, password and driverClassName are used to connect to the database.")
    private @Nullable String dataSource;

    @Metadata(description = "The JDBC url of the database, used when no dataSource is set. Do not put credentials in the url"
                            + " (it is not masked): set them with username and password.")
    private @Nullable String url;

    @Metadata(security = "secret", description = "The user to connect to the database with, used when no dataSource is set")
    private @Nullable String username;

    @Metadata(security = "secret", description = "The password of the user, used when no dataSource is set")
    private @Nullable String password;

    @Metadata(description = "The class name of the JDBC driver, used when no dataSource is set and the driver is not found"
                            + " from the url")
    private @Nullable String driverClassName;

    @Metadata(required = true, description = "The table that holds the secrets, optionally with its schema (schema.table)")
    private @Nullable String table;

    @Metadata(required = true, description = "The column of the table with the name (key) of the secret")
    private @Nullable String keyColumn;

    @Metadata(required = true, description = "The column of the table with the value of the secret")
    private @Nullable String valueColumn;

    public @Nullable String getDataSource() {
        return dataSource;
    }

    /**
     * The name of the DataSource bean in the registry to read the secrets with. When it is not set, the url, username,
     * password and driverClassName are used to connect to the database.
     */
    public void setDataSource(@Nullable String dataSource) {
        this.dataSource = dataSource;
    }

    public @Nullable String getUrl() {
        return url;
    }

    /**
     * The JDBC url of the database, used when no dataSource is set. Do not put credentials in the url (it is not
     * masked): set them with username and password.
     */
    public void setUrl(@Nullable String url) {
        this.url = url;
    }

    public @Nullable String getUsername() {
        return username;
    }

    /**
     * The user to connect to the database with, used when no dataSource is set
     */
    public void setUsername(@Nullable String username) {
        this.username = username;
    }

    public @Nullable String getPassword() {
        return password;
    }

    /**
     * The password of the user, used when no dataSource is set
     */
    public void setPassword(@Nullable String password) {
        this.password = password;
    }

    public @Nullable String getDriverClassName() {
        return driverClassName;
    }

    /**
     * The class name of the JDBC driver, used when no dataSource is set and the driver is not found from the url
     */
    public void setDriverClassName(@Nullable String driverClassName) {
        this.driverClassName = driverClassName;
    }

    public @Nullable String getTable() {
        return table;
    }

    /**
     * The table that holds the secrets, optionally with its schema (schema.table)
     */
    public void setTable(@Nullable String table) {
        this.table = table;
    }

    public @Nullable String getKeyColumn() {
        return keyColumn;
    }

    /**
     * The column of the table with the name (key) of the secret
     */
    public void setKeyColumn(@Nullable String keyColumn) {
        this.keyColumn = keyColumn;
    }

    public @Nullable String getValueColumn() {
        return valueColumn;
    }

    /**
     * The column of the table with the value of the secret
     */
    public void setValueColumn(@Nullable String valueColumn) {
        this.valueColumn = valueColumn;
    }
}
