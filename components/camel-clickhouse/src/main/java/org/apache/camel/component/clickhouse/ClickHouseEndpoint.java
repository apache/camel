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

import java.net.URI;
import java.net.URISyntaxException;

import com.clickhouse.client.api.Client;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Insert data into tables of the <a href="https://clickhouse.com/">ClickHouse</a> columnar database and run SQL
 * queries.
 */
@UriEndpoint(firstVersion = "4.22.0", scheme = "clickhouse", title = "ClickHouse",
             syntax = "clickhouse:database", category = { Category.DATABASE, Category.BIGDATA },
             producerOnly = true, headersClass = ClickHouseConstants.class)
@BodyTypes(producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.LIST },
                                  byOption = {
                                          @BodyType.When(option = "operation", value = "QUERY",
                                                         carriers = {
                                                                 Carrier.TEXT, Carrier.BYTES, Carrier.STREAM,
                                                                 Carrier.FILE }),
                                          @BodyType.When(option = "operation", value = "PING", carriers = Carrier.ANY) },
                                  description = "The rows to insert, in the format option (JSONEachRow: one JSON object per"
                                                + " line), as text, bytes, a stream or a file; or a List of objects whose"
                                                + " class is registered on the Client. A Map or a List of Maps fails: marshal"
                                                + " it first. Query takes the SQL statement"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "QUERY",
                                                          carriers = { Carrier.TEXT, Carrier.BYTES }),
                                           @BodyType.When(option = "operation", value = "PING", carriers = Carrier.VALUE,
                                                          javaType = "java.lang.Boolean") },
                                   description = "Insert leaves the body unchanged, with the count in the"
                                                 + " CamelClickHouseWrittenRows header. Query gives the result in the"
                                                 + " format option: a String for text formats (JSONEachRow: one JSON object"
                                                 + " per line), a byte[] for binary formats such as RowBinary, Native or"
                                                 + " Parquet. Ping gives a Boolean. The CamelClickHouseOperation header"
                                                 + " overrides the operation"))
public class ClickHouseEndpoint extends DefaultEndpoint {

    private static final Logger LOG = LoggerFactory.getLogger(ClickHouseEndpoint.class);
    private static final String HTTP_SCHEME = "http://";
    private static final String HTTPS_SCHEME = "https://";
    private static final int CLICKHOUSE_HTTP_PORT = 8123;

    private Client client;
    private boolean clientCreated;

    @UriPath
    @Metadata(required = true,
              description = "The ClickHouse database that inserts and queries run in. A table may also be given in the"
                            + " path, as database.table.")
    private String database;
    @UriParam(description = "The table that an insert writes to. Can also be given in the path as database.table, or per"
                            + " message with the CamelClickHouseTable header when allowDatabaseAndTableFromHeaders is"
                            + " enabled. Not used by query and ping.")
    private String table;
    @UriParam(description = "The URL of the ClickHouse HTTP interface, with scheme and port, such as"
                            + " http://localhost:8123 (the port is required). Required unless a shared client is set on"
                            + " the component (or autowired from the registry), which is then used instead.")
    private String serverUrl;
    @UriParam(label = "security", defaultValue = "default",
              description = "The name of the ClickHouse user. The client sends it with the password in HTTP basic"
                            + " authentication on each request. Not used when a shared client is set on the component.")
    private String username = "default";
    @UriParam(label = "security", secret = true,
              description = "The password of the ClickHouse user. Empty when not set. Not used when a shared client is"
                            + " set on the component.")
    private String password;
    @UriParam(label = "security", defaultValue = "false",
              description = "Whether to connect over HTTPS: the http:// scheme of serverUrl (or a URL without scheme) is"
                            + " changed to https://, but the port is not, so serverUrl must give the HTTPS port of the"
                            + " server (such as 8443). A serverUrl that starts with https:// uses HTTPS also when this"
                            + " option is false. The client checks the server certificate and host name against the"
                            + " default trust store of the JVM. Not used when a shared client is set on the component.")
    private boolean ssl;
    @UriParam(defaultValue = "INSERT",
              description = "The operation to perform: insert writes the message body to the table, query runs the SQL"
                            + " statement of the message body and returns its result, and ping checks that the server"
                            + " answers.")
    private ClickHouseOperation operation = ClickHouseOperation.INSERT;
    @UriParam(defaultValue = "JSONEachRow",
              description = "The ClickHouse data format of the data that an insert sends and of the result of a query,"
                            + " such as JSONEachRow, CSV, TSV, RowBinary or Parquet. The value is the name of a constant"
                            + " of the ClickHouseFormat enum of the client, and is case-sensitive. Not used when the body"
                            + " of an insert is a List, as the client then sends the objects as RowBinary.")
    private String format = "JSONEachRow";
    @UriParam(defaultValue = "0",
              description = "The client-side batch size for insert operations when the message body is a List. When"
                            + " greater than 0, the list is split into batches of this size and each batch is sent as a"
                            + " separate insert. A value of 0 (default) inserts the whole list in a single call.")
    private int batchSize;
    @UriParam(defaultValue = "false",
              description = "Whether an insert uses the asynchronous inserts of ClickHouse (the async_insert setting):"
                            + " the server buffers the data and writes it to the table later, together with the data of"
                            + " other inserts.")
    private boolean asyncInsert;
    @UriParam(defaultValue = "true",
              description = "When asyncInsert is enabled, whether the server answers the insert only after the buffered"
                            + " data is written to the table (the wait_for_async_insert setting). When false, the server"
                            + " answers as soon as the data is buffered, and does not report an error that happens when"
                            + " the data is written later.")
    private boolean waitForAsyncInsert = true;
    @UriParam(defaultValue = "false",
              description = "Whether the client compresses the body of each request it sends (the data of an insert,"
                            + " the SQL of a query) in the ClickHouse compressed block format, with ZSTD, the default"
                            + " compression method of the client. Not used when a shared client is set on the"
                            + " component.")
    private boolean compression;
    @UriParam(defaultValue = "false", label = "producer,security", security = "insecure:dev", insecureValue = "true",
              description = "Whether to allow overriding the database and the table of the endpoint with the"
                            + " CamelClickHouseDatabase and CamelClickHouseTable headers. Disabled by default; enable it"
                            + " only when the header source is trusted, since it lets a message choose the database that"
                            + " an insert or a query runs in and the table that an insert writes to.")
    private boolean allowDatabaseAndTableFromHeaders;

    public ClickHouseEndpoint() {
    }

    public ClickHouseEndpoint(String uri, ClickHouseComponent component) {
        super(uri, component);
    }

    @Override
    public Producer createProducer() throws Exception {
        return new ClickHouseProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("You cannot receive messages from this endpoint");
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        if (client != null) {
            return;
        }
        if (ObjectHelper.isEmpty(serverUrl)) {
            throw new IllegalArgumentException(
                    "Either a shared Client must be autowired or the serverUrl option must be configured");
        }
        client = createClient();
        clientCreated = true;
    }

    @Override
    protected void doStop() throws Exception {
        if (clientCreated && client != null) {
            client.close();
            client = null;
            clientCreated = false;
        }
        super.doStop();
    }

    public Client getClient() {
        return client;
    }

    private Client createClient() {
        Client.Builder builder = new Client.Builder()
                .addEndpoint(resolveEndpointUrl())
                .setUsername(username)
                .setPassword(password != null ? password : "");
        if (ObjectHelper.isNotEmpty(database)) {
            builder.setDefaultDatabase(database);
        }
        if (compression) {
            builder.compressClientRequest(true);
        }
        return builder.build();
    }

    /**
     * Resolves the endpoint URL, upgrading the scheme to HTTPS when the {@code ssl} option is enabled. The ClickHouse
     * client-v2 derives the transport security from the endpoint URL scheme.
     */
    String resolveEndpointUrl() {
        if (!ssl || hasScheme(serverUrl, HTTPS_SCHEME)) {
            return serverUrl;
        }
        String url = hasScheme(serverUrl, HTTP_SCHEME)
                ? HTTPS_SCHEME + serverUrl.substring(HTTP_SCHEME.length())
                : HTTPS_SCHEME + serverUrl;
        if (hasPlainHttpPort(url)) {
            LOG.warn("The ssl option changes {} to HTTPS, but port {} is the plain HTTP port of ClickHouse."
                     + " Set the HTTPS port of the server (such as 8443) in serverUrl.",
                    serverUrl, CLICKHOUSE_HTTP_PORT);
        }
        return url;
    }

    private static boolean hasScheme(String url, String scheme) {
        return url.regionMatches(true, 0, scheme, 0, scheme.length());
    }

    static boolean hasPlainHttpPort(String url) {
        try {
            return new URI(url).getPort() == CLICKHOUSE_HTTP_PORT;
        } catch (URISyntaxException e) {
            return false;
        }
    }

    public void setClient(Client client) {
        this.client = client;
    }

    public String getDatabase() {
        return database;
    }

    /**
     * The ClickHouse database that inserts and queries run in. A table may also be given in the path, as
     * database.table.
     */
    public void setDatabase(String database) {
        this.database = database;
    }

    public String getTable() {
        return table;
    }

    /**
     * The table that an insert writes to. Can also be given in the path as database.table, or per message with the
     * CamelClickHouseTable header when allowDatabaseAndTableFromHeaders is enabled. Not used by query and ping.
     */
    public void setTable(String table) {
        this.table = table;
    }

    public String getServerUrl() {
        return serverUrl;
    }

    /**
     * The URL of the ClickHouse HTTP interface, with scheme and port, such as http://localhost:8123 (the port is
     * required). Required unless a shared client is set on the component (or autowired from the registry), which is
     * then used instead.
     */
    public void setServerUrl(String serverUrl) {
        this.serverUrl = serverUrl;
    }

    public String getUsername() {
        return username;
    }

    /**
     * The name of the ClickHouse user. The client sends it with the password in HTTP basic authentication on each
     * request. Not used when a shared client is set on the component.
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password of the ClickHouse user. Empty when not set. Not used when a shared client is set on the component.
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
     * against the default trust store of the JVM. Not used when a shared client is set on the component.
     */
    public void setSsl(boolean ssl) {
        this.ssl = ssl;
    }

    public ClickHouseOperation getOperation() {
        return operation;
    }

    /**
     * The operation to perform: insert writes the message body to the table, query runs the SQL statement of the
     * message body and returns its result, and ping checks that the server answers.
     */
    public void setOperation(ClickHouseOperation operation) {
        this.operation = operation;
    }

    public String getFormat() {
        return format;
    }

    /**
     * The ClickHouse data format of the data that an insert sends and of the result of a query, such as JSONEachRow,
     * CSV, TSV, RowBinary or Parquet. The value is the name of a constant of the ClickHouseFormat enum of the client,
     * and is case-sensitive. Not used when the body of an insert is a List, as the client then sends the objects as
     * RowBinary.
     */
    public void setFormat(String format) {
        this.format = format;
    }

    public int getBatchSize() {
        return batchSize;
    }

    /**
     * The client-side batch size for insert operations when the message body is a List. When greater than 0, the list
     * is split into batches of this size and each batch is sent as a separate insert. A value of 0 (default) inserts
     * the whole list in a single call.
     */
    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public boolean isAsyncInsert() {
        return asyncInsert;
    }

    /**
     * Whether an insert uses the asynchronous inserts of ClickHouse (the async_insert setting): the server buffers the
     * data and writes it to the table later, together with the data of other inserts.
     */
    public void setAsyncInsert(boolean asyncInsert) {
        this.asyncInsert = asyncInsert;
    }

    public boolean isWaitForAsyncInsert() {
        return waitForAsyncInsert;
    }

    /**
     * When asyncInsert is enabled, whether the server answers the insert only after the buffered data is written to the
     * table (the wait_for_async_insert setting). When false, the server answers as soon as the data is buffered, and
     * does not report an error that happens when the data is written later.
     */
    public void setWaitForAsyncInsert(boolean waitForAsyncInsert) {
        this.waitForAsyncInsert = waitForAsyncInsert;
    }

    public boolean isCompression() {
        return compression;
    }

    /**
     * Whether the client compresses the body of each request it sends (the data of an insert, the SQL of a query) in
     * the ClickHouse compressed block format, with ZSTD, the default compression method of the client. Not used when a
     * shared client is set on the component.
     */
    public void setCompression(boolean compression) {
        this.compression = compression;
    }

    public boolean isAllowDatabaseAndTableFromHeaders() {
        return allowDatabaseAndTableFromHeaders;
    }

    /**
     * Whether to allow overriding the database and the table of the endpoint with the CamelClickHouseDatabase and
     * CamelClickHouseTable headers. Disabled by default; enable it only when the header source is trusted, since it
     * lets a message choose the database that an insert or a query runs in and the table that an insert writes to.
     */
    public void setAllowDatabaseAndTableFromHeaders(boolean allowDatabaseAndTableFromHeaders) {
        this.allowDatabaseAndTableFromHeaders = allowDatabaseAndTableFromHeaders;
    }
}
