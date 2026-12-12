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
package org.apache.camel.main;

import org.apache.camel.spi.BootstrapCloseable;
import org.apache.camel.spi.Configurer;
import org.apache.camel.vault.SqlVaultConfiguration;

/**
 * Configuration for reading secrets from a table of a SQL database.
 */
@Configurer(extended = true)
public class SqlVaultConfigurationProperties extends SqlVaultConfiguration implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    public SqlVaultConfigurationProperties(MainConfigurationProperties parent) {
        this.parent = parent;
    }

    public MainConfigurationProperties end() {
        return parent;
    }

    @Override
    public void close() {
        parent = null;
    }

    // getter and setters
    // --------------------------------------------------------------

    // these are inherited from the parent class

    // fluent builders
    // --------------------------------------------------------------

    /**
     * The name of the DataSource bean in the registry to read the secrets with. When it is not set, the url, username,
     * password and driverClassName are used to connect to the database.
     */
    public SqlVaultConfigurationProperties withDataSource(String dataSource) {
        setDataSource(dataSource);
        return this;
    }

    /**
     * The JDBC url of the database, used when no dataSource is set. Do not put credentials in the url (it is not
     * masked): set them with username and password.
     */
    public SqlVaultConfigurationProperties withUrl(String url) {
        setUrl(url);
        return this;
    }

    /**
     * The user to connect to the database with, used when no dataSource is set
     */
    public SqlVaultConfigurationProperties withUsername(String username) {
        setUsername(username);
        return this;
    }

    /**
     * The password of the user, used when no dataSource is set
     */
    public SqlVaultConfigurationProperties withPassword(String password) {
        setPassword(password);
        return this;
    }

    /**
     * The class name of the JDBC driver, used when no dataSource is set and the driver is not found from the url
     */
    public SqlVaultConfigurationProperties withDriverClassName(String driverClassName) {
        setDriverClassName(driverClassName);
        return this;
    }

    /**
     * The table that holds the secrets, optionally with its schema (schema.table)
     */
    public SqlVaultConfigurationProperties withTable(String table) {
        setTable(table);
        return this;
    }

    /**
     * The column of the table with the name (key) of the secret
     */
    public SqlVaultConfigurationProperties withKeyColumn(String keyColumn) {
        setKeyColumn(keyColumn);
        return this;
    }

    /**
     * The column of the table with the value of the secret
     */
    public SqlVaultConfigurationProperties withValueColumn(String valueColumn) {
        setValueColumn(valueColumn);
        return this;
    }

}
