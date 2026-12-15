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
package org.apache.camel.component.duckdb;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.concurrent.locks.ReentrantLock;

import javax.sql.DataSource;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.ObjectHelper;

/**
 * Execute SQL statements and queries, insert rows and bulk load files into DuckDB, the in-process analytical SQL
 * database.
 */
@UriEndpoint(firstVersion = "4.22.0", scheme = "duckdb", title = "DuckDB",
             syntax = "duckdb:databasePath", category = { Category.DATABASE, Category.BIGDATA },
             producerOnly = true, headersClass = DuckDbConstants.class)
@BodyTypes(producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  dependsOn = "query",
                                  byOption = {
                                          @BodyType.When(option = "operation", value = "INSERT", carriers = Carrier.LIST),
                                          @BodyType.When(option = "operation", value = "COPY",
                                                         carriers = { Carrier.FILE, Carrier.TEXT, Carrier.BYTES }),
                                          @BodyType.When(option = "operation", value = "PING", carriers = Carrier.ANY) },
                                  description = "The SQL statement as text, or bytes, a stream or a file of it; the query"
                                                + " option or the CamelDuckDbQuery header takes its place. Insert takes a List"
                                                + " of Maps of the column names and their values (a Map alone fails), copy a"
                                                + " File, a Path or the path (as text or bytes) of the csv, parquet or json"
                                                + " file to load"),
           producerOut = @BodyType(value = Carrier.VALUE, javaType = "java.lang.Long",
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "QUERY", carriers = Carrier.LIST,
                                                          javaType = "java.util.List<java.util.Map<String, Object>>"),
                                           @BodyType.When(option = "operation", value = "PING", carriers = Carrier.VALUE,
                                                          javaType = "java.lang.Boolean"),
                                           @BodyType.When(option = "resultFormat", value = "JSON",
                                                          carriers = { Carrier.TEXT, Carrier.VALUE }) },
                                   description = "The count of rows written or affected as a Long, also in the"
                                                 + " CamelDuckDbRowsWritten header. Query gives the rows as a List of Maps"
                                                 + " of the column names and their values (a JSON array String with"
                                                 + " resultFormat=JSON), ping a Boolean. The CamelDuckDbOperation header"
                                                 + " overrides the operation"))
public class DuckDbEndpoint extends DefaultEndpoint {

    private final ReentrantLock connectionLock = new ReentrantLock();

    private DataSource dataSource;
    private Connection connection;
    private Connection injectedConnection;
    private boolean connectionOwned;

    @UriPath(defaultValue = ":memory:",
             description = "The database to use: :memory: (the default) for an in-memory database of its own, which is"
                           + " dropped when the endpoint stops, or the relative or absolute path of a database file,"
                           + " which DuckDB creates when it does not exist. Not used when jdbcUrl or a DataSource is"
                           + " set.")
    private String databasePath = ":memory:";
    @UriParam(description = "Target table for insert and copy operations. Can be overridden per message with the"
                            + " CamelDuckDbTable header.")
    private String table;
    @UriParam(description = "The JDBC URL of the database, such as jdbc:duckdb:/data/analytics.db, used as is instead of"
                            + " the URL built from databasePath. Not used when a DataSource is set on the component.")
    private String jdbcUrl;
    @UriParam(defaultValue = "EXECUTE",
              description = "The operation to perform: EXECUTE runs a statement that returns no rows, QUERY a statement"
                            + " that returns rows, INSERT inserts the rows of the message body into the table, COPY"
                            + " loads a file into the table, and PING runs SELECT 1. The CamelDuckDbOperation header"
                            + " overrides it.")
    private DuckDbOperation operation = DuckDbOperation.EXECUTE;
    @UriParam(description = "Static SQL for the execute and query operations. When set, it is used instead of the"
                            + " message body; the CamelDuckDbQuery header takes precedence over it.")
    private String query;
    @UriParam(defaultValue = "0",
              description = "The number of rows that the insert operation sends in one JDBC batch. 0 or less sends all"
                            + " the rows of the message body in one batch.")
    private int batchSize;
    @UriParam(defaultValue = "auto",
              description = "File format for copy: csv, parquet, json or auto (inferred from the file extension: .csv, .csv.gz, .parquet, .json, .json.gz, .jsonl, .jsonl.gz, .ndjson or .ndjson.gz).")
    private String format = "auto";
    @UriParam(defaultValue = "false",
              description = "Whether to open the database in read-only mode. The database file must exist, and an"
                            + " in-memory database cannot be opened read-only. Not used when a DataSource is set on the"
                            + " component.")
    private boolean readOnly;
    @UriParam(defaultValue = "LIST_MAP",
              description = "The format of the message body of the query operation: LIST_MAP for a List of Map of the"
                            + " column names and their values, or JSON for a String with a JSON array of objects.")
    private DuckDbResultFormat resultFormat = DuckDbResultFormat.LIST_MAP;
    @UriParam(defaultValue = "false", label = "producer,security", security = "insecure:dev", insecureValue = "true",
              description = "Whether to allow overriding the database of the endpoint with the CamelDuckDbDatabasePath"
                            + " header, which opens a short-lived connection to the DuckDB file at that path (DuckDB"
                            + " creates the file when it does not exist) instead of using the databasePath, jdbcUrl or"
                            + " DataSource of the endpoint. Disabled by default; enable it only when the header source is"
                            + " trusted, since it lets a message choose the database file.")
    private boolean allowDatabasePathFromHeader;
    @UriParam(defaultValue = "false", label = "producer,security", security = "insecure:dev", insecureValue = "true",
              description = "Whether the copy operation accepts a source that starts with a URL scheme (such as https://"
                            + " or s3://), which DuckDB reads as a remote file. Disabled by default, so copy loads a"
                            + " local file only; enable it only when the source of the message body is trusted.")
    private boolean allowUrlCopySource;
    @UriParam(defaultValue = "false", label = "producer,security",
              description = "Whether the copy operation accepts a source with glob pattern characters (*, ?, [ or {),"
                            + " which DuckDB expands to all the matching files. Disabled by default, so copy loads a"
                            + " single file.")
    private boolean allowGlobCopySource;
    @UriParam(label = "producer,security",
              description = "A directory that the local source of the copy operation must be inside, after resolving"
                            + " symbolic links. A relative source is resolved against this directory. For a glob"
                            + " pattern, the directory before the first glob character must be inside it. Not set by"
                            + " default, so copy loads a file from any directory.")
    private String copyBaseDirectory;

    public DuckDbEndpoint() {
    }

    public DuckDbEndpoint(String uri, DuckDbComponent component) {
        super(uri, component);
    }

    @Override
    public Producer createProducer() throws Exception {
        return new DuckDbProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("You cannot receive messages from this endpoint");
    }

    /**
     * Opens a connection scope for one producer invocation.
     * <p>
     * When {@code databasePathOverride} is set (from the {@code CamelDuckDbDatabasePath} header, which the producer
     * only reads when {@code allowDatabasePathFromHeader} is enabled), a short-lived connection to that path is opened
     * and closed after use. Otherwise the endpoint-owned shared connection is used under a lock so concurrent exchanges
     * do not share a JDBC connection unsafely. DataSource connections are also short-lived and closed after use.
     */
    DuckDbConnectionScope openConnectionScope(String databasePathOverride) throws Exception {
        if (ObjectHelper.isNotEmpty(databasePathOverride)) {
            String url = DuckDbJdbcSupport.resolveJdbcUrl(null, databasePathOverride.trim());
            Connection overrideConnection
                    = DriverManager.getConnection(url, DuckDbJdbcSupport.connectionProperties(readOnly));
            return new DuckDbConnectionScope(overrideConnection, true, null);
        }
        if (injectedConnection != null) {
            return new DuckDbConnectionScope(injectedConnection, false, null);
        }
        if (dataSource != null) {
            return new DuckDbConnectionScope(dataSource.getConnection(), true, null);
        }

        connectionLock.lock();
        try {
            if (connection == null || connection.isClosed()) {
                String url = DuckDbJdbcSupport.resolveJdbcUrl(jdbcUrl, databasePath);
                connection = DriverManager.getConnection(url, DuckDbJdbcSupport.connectionProperties(readOnly));
                connectionOwned = true;
            }
            return new DuckDbConnectionScope(connection, false, connectionLock);
        } catch (Exception e) {
            connectionLock.unlock();
            throw e;
        }
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        if (injectedConnection != null || dataSource != null) {
            return;
        }
        String url = DuckDbJdbcSupport.resolveJdbcUrl(jdbcUrl, databasePath);
        connection = DriverManager.getConnection(url, DuckDbJdbcSupport.connectionProperties(readOnly));
        connectionOwned = true;
    }

    @Override
    protected void doStop() throws Exception {
        connectionLock.lock();
        try {
            if (connectionOwned && connection != null) {
                connection.close();
                connection = null;
                connectionOwned = false;
            }
        } finally {
            connectionLock.unlock();
        }
        super.doStop();
    }

    void setConnectionForTesting(Connection connection) {
        this.injectedConnection = connection;
    }

    public DataSource getDataSource() {
        return dataSource;
    }

    public void setDataSource(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public String getDatabasePath() {
        return databasePath;
    }

    /**
     * The database to use: :memory: (the default) for an in-memory database of its own, which is dropped when the
     * endpoint stops, or the relative or absolute path of a database file, which DuckDB creates when it does not exist.
     * Not used when jdbcUrl or a DataSource is set.
     */
    public void setDatabasePath(String databasePath) {
        this.databasePath = databasePath;
    }

    public String getTable() {
        return table;
    }

    /**
     * Target table for insert and copy operations. Can be overridden per message with the CamelDuckDbTable header.
     */
    public void setTable(String table) {
        this.table = table;
    }

    public String getJdbcUrl() {
        return jdbcUrl;
    }

    /**
     * The JDBC URL of the database, such as jdbc:duckdb:/data/analytics.db, used as is instead of the URL built from
     * databasePath. Not used when a DataSource is set on the component.
     */
    public void setJdbcUrl(String jdbcUrl) {
        this.jdbcUrl = jdbcUrl;
    }

    public DuckDbOperation getOperation() {
        return operation;
    }

    /**
     * The operation to perform: EXECUTE runs a statement that returns no rows, QUERY a statement that returns rows,
     * INSERT inserts the rows of the message body into the table, COPY loads a file into the table, and PING runs
     * SELECT 1. The CamelDuckDbOperation header overrides it.
     */
    public void setOperation(DuckDbOperation operation) {
        this.operation = operation;
    }

    public String getQuery() {
        return query;
    }

    /**
     * Static SQL for the execute and query operations. When set, it is used instead of the message body; the
     * CamelDuckDbQuery header takes precedence over it.
     */
    public void setQuery(String query) {
        this.query = query;
    }

    public int getBatchSize() {
        return batchSize;
    }

    /**
     * The number of rows that the insert operation sends in one JDBC batch. 0 or less sends all the rows of the message
     * body in one batch.
     */
    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public String getFormat() {
        return format;
    }

    /**
     * File format for copy: csv, parquet, json or auto (inferred from the file extension: .csv, .csv.gz, .parquet,
     * .json, .json.gz, .jsonl, .jsonl.gz, .ndjson or .ndjson.gz).
     */
    public void setFormat(String format) {
        this.format = format;
    }

    public boolean isReadOnly() {
        return readOnly;
    }

    /**
     * Whether to open the database in read-only mode. The database file must exist, and an in-memory database cannot be
     * opened read-only. Not used when a DataSource is set on the component.
     */
    public void setReadOnly(boolean readOnly) {
        this.readOnly = readOnly;
    }

    public DuckDbResultFormat getResultFormat() {
        return resultFormat;
    }

    /**
     * The format of the message body of the query operation: LIST_MAP for a List of Map of the column names and their
     * values, or JSON for a String with a JSON array of objects.
     */
    public void setResultFormat(DuckDbResultFormat resultFormat) {
        this.resultFormat = resultFormat;
    }

    public boolean isAllowDatabasePathFromHeader() {
        return allowDatabasePathFromHeader;
    }

    /**
     * Whether to allow overriding the database of the endpoint with the CamelDuckDbDatabasePath header, which opens a
     * short-lived connection to the DuckDB file at that path (DuckDB creates the file when it does not exist) instead
     * of using the databasePath, jdbcUrl or DataSource of the endpoint. Disabled by default; enable it only when the
     * header source is trusted, since it lets a message choose the database file.
     */
    public void setAllowDatabasePathFromHeader(boolean allowDatabasePathFromHeader) {
        this.allowDatabasePathFromHeader = allowDatabasePathFromHeader;
    }

    public boolean isAllowUrlCopySource() {
        return allowUrlCopySource;
    }

    /**
     * Whether the copy operation accepts a source that starts with a URL scheme (such as https:// or s3://), which
     * DuckDB reads as a remote file. Disabled by default, so copy loads a local file only; enable it only when the
     * source of the message body is trusted.
     */
    public void setAllowUrlCopySource(boolean allowUrlCopySource) {
        this.allowUrlCopySource = allowUrlCopySource;
    }

    public boolean isAllowGlobCopySource() {
        return allowGlobCopySource;
    }

    /**
     * Whether the copy operation accepts a source with glob pattern characters (*, ?, [ or {), which DuckDB expands to
     * all the matching files. Disabled by default, so copy loads a single file.
     */
    public void setAllowGlobCopySource(boolean allowGlobCopySource) {
        this.allowGlobCopySource = allowGlobCopySource;
    }

    public String getCopyBaseDirectory() {
        return copyBaseDirectory;
    }

    /**
     * A directory that the local source of the copy operation must be inside, after resolving symbolic links. A
     * relative source is resolved against this directory. For a glob pattern, the directory before the first glob
     * character must be inside it. Not set by default, so copy loads a file from any directory.
     */
    public void setCopyBaseDirectory(String copyBaseDirectory) {
        this.copyBaseDirectory = copyBaseDirectory;
    }

    String resolvedJdbcUrl() {
        return DuckDbJdbcSupport.resolveJdbcUrl(jdbcUrl, databasePath);
    }
}
