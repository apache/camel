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
package org.apache.camel.component.clickhouse;

import java.util.Map;

import com.clickhouse.client.api.Client;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.util.ObjectHelper;

@Component("clickhouse")
public class ClickHouseComponent extends DefaultComponent {

    @Metadata(autowired = true,
              description = "The shared ClickHouse client (com.clickhouse.client.api.Client) that all the endpoints of"
                            + " this component use, for settings this component has no option for (such as a trust"
                            + " store or timeouts). An insert of a List body needs it, as the class of the objects must"
                            + " be registered on it with Client.register(Class, TableSchema). When set, the endpoints do"
                            + " not create their own client, and the serverUrl, username, password, ssl and compression"
                            + " options are not used.")
    private Client client;
    @Metadata(description = "The URL of the ClickHouse HTTP interface, with scheme and port, such as"
                            + " http://localhost:8123 (the port is required). Used by every endpoint that does not set"
                            + " its own serverUrl. Not used when a shared client is set.")
    private String serverUrl;
    @Metadata(label = "security", defaultValue = "default",
              description = "The name of the ClickHouse user. The client sends it with the password in HTTP basic"
                            + " authentication on each request. Not used when a shared client is set.")
    private String username = "default";
    @Metadata(label = "security", secret = true,
              description = "The password of the ClickHouse user. Empty when not set. Not used when a shared client is"
                            + " set.")
    private String password;
    @Metadata(label = "security", defaultValue = "false",
              description = "Whether to connect over HTTPS: the http:// scheme of serverUrl (or a URL without scheme) is"
                            + " changed to https://, but the port is not, so serverUrl must give the HTTPS port of the"
                            + " server (such as 8443). A serverUrl that starts with https:// uses HTTPS also when this"
                            + " option is false. The client checks the server certificate and host name against the"
                            + " default trust store of the JVM. Not used when a shared client is set.")
    private boolean ssl;
    @Metadata(defaultValue = "false",
              description = "Whether the client compresses the body of each request it sends (the data of an insert,"
                            + " the SQL of a query) in the ClickHouse compressed block format, with ZSTD, the default"
                            + " compression method of the client. Not used when a shared client is set.")
    private boolean compression;

    public ClickHouseComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        if (ObjectHelper.isEmpty(remaining)) {
            throw new IllegalArgumentException(
                    "A database (and optionally a table) must be configured on the URI path, e.g. clickhouse://database.table");
        }

        ClickHouseEndpoint endpoint = new ClickHouseEndpoint(uri, this);
        endpoint.setClient(client);
        if (ObjectHelper.isNotEmpty(serverUrl)) {
            endpoint.setServerUrl(serverUrl);
        }
        endpoint.setUsername(username);
        endpoint.setPassword(password);
        endpoint.setSsl(ssl);
        endpoint.setCompression(compression);

        String database = remaining;
        String table = null;
        int dot = remaining.indexOf('.');
        if (dot > 0) {
            database = remaining.substring(0, dot);
            table = remaining.substring(dot + 1);
        }
        endpoint.setDatabase(database);
        if (ObjectHelper.isNotEmpty(table)) {
            endpoint.setTable(table);
        }

        setProperties(endpoint, parameters);
        return endpoint;
    }

    public Client getClient() {
        return client;
    }

    /**
     * The shared ClickHouse client (com.clickhouse.client.api.Client) that all the endpoints of this component use, for
     * settings this component has no option for (such as a trust store or timeouts). An insert of a List body needs it,
     * as the class of the objects must be registered on it with Client.register(Class, TableSchema). When set, the
     * endpoints do not create their own client, and the serverUrl, username, password, ssl and compression options are
     * not used.
     */
    public void setClient(Client client) {
        this.client = client;
    }

    public String getServerUrl() {
        return serverUrl;
    }

    /**
     * The URL of the ClickHouse HTTP interface, with scheme and port, such as http://localhost:8123 (the port is
     * required). Used by every endpoint that does not set its own serverUrl. Not used when a shared client is set.
     */
    public void setServerUrl(String serverUrl) {
        this.serverUrl = serverUrl;
    }

    public String getUsername() {
        return username;
    }

    /**
     * The name of the ClickHouse user. The client sends it with the password in HTTP basic authentication on each
     * request. Not used when a shared client is set.
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password of the ClickHouse user. Empty when not set. Not used when a shared client is set.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public boolean isSsl() {
        return ssl;
    }

    /**
     * Whether to connect over HTTPS: the http:// scheme of serverUrl (or a URL without scheme) is changed to https://,
     * but the port is not, so serverUrl must give the HTTPS port of the server (such as 8443). A serverUrl that starts
     * with https:// uses HTTPS also when this option is false. The client checks the server certificate and host name
     * against the default trust store of the JVM. Not used when a shared client is set.
     */
    public void setSsl(boolean ssl) {
        this.ssl = ssl;
    }

    public boolean isCompression() {
        return compression;
    }

    /**
     * Whether the client compresses the body of each request it sends (the data of an insert, the SQL of a query) in
     * the ClickHouse compressed block format, with ZSTD, the default compression method of the client. Not used when a
     * shared client is set.
     */
    public void setCompression(boolean compression) {
        this.compression = compression;
    }
}
