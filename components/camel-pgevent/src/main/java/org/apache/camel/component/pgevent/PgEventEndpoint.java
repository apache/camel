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
package org.apache.camel.component.pgevent;

import java.sql.DriverManager;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import com.impossibl.postgres.api.jdbc.PGConnection;
import com.impossibl.postgres.jdbc.PGDriver;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.ClassResolver;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.StringHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Send and receive notifications on a PostgreSQL channel with the LISTEN and NOTIFY commands.
 * <p/>
 * This requires PostgreSQL 9.0 or newer, as the producer calls pg_notify.
 */
@UriEndpoint(firstVersion = "2.15.0", scheme = "pgevent", title = "PostgreSQL Event",
             syntax = "pgevent:host:port/database/channel",
             category = { Category.DATABASE }, headersClass = PgEventConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String",
                                   description = "The payload of the notification as a String, empty when it was sent"
                                                 + " without one; the channel is in the channel header"),
           producerIn = @BodyType(value = Carrier.ANY,
                                  description = "The payload of the notification, converted to a String: text, or bytes,"
                                                + " a stream or a file of it; a Map or a POJO is sent as its toString(), so"
                                                + " marshal it first. PostgreSQL takes a payload of less than 8000 bytes,"
                                                + " and no body sends an empty payload"),
           producerOut = @BodyType(value = Carrier.UNCHANGED))
public class PgEventEndpoint extends DefaultEndpoint implements EndpointServiceLocation {

    private static final Logger LOG = LoggerFactory.getLogger(PgEventEndpoint.class);

    // the channel is the last path segment, as a whole
    // pgevent://host:port/database/channel
    private static final Pattern FORMAT1 = Pattern.compile("^pgevent://([^:/]*):(\\d+)/(.+)/([^/]+)$");
    // pgevent://host/database/channel
    private static final Pattern FORMAT2 = Pattern.compile("^pgevent://([^:/]+)/(.+)/([^/]+)$");
    // pgevent:///database/channel
    private static final Pattern FORMAT3 = Pattern.compile("^pgevent:///(.+)/([^/]+)$");
    // pgevent:database/channel, which Camel hands over as pgevent://database/channel
    private static final Pattern FORMAT4 = Pattern.compile("^pgevent://([^:/]+)/([^/]+)$");

    @UriPath(defaultValue = "localhost",
             description = "The host name or IP address of the PostgreSQL server. Not used when datasource is set.")
    private String host = "localhost";
    @UriPath(defaultValue = "5432", description = "The TCP port of the PostgreSQL server. Not used when datasource is set.")
    private Integer port = 5432;
    @UriPath(description = "The name of the database to connect to. Not used when datasource is set.")
    @Metadata(required = true)
    private String database;
    @UriPath(description = "The name of the channel that the consumer listens on (LISTEN) and that the producer sends the"
                           + " notifications to (pg_notify). The name is case-sensitive: the consumer and the producer"
                           + " both use it as it is given (a NOTIFY with an unquoted name from another client is folded to"
                           + " lower case by PostgreSQL). The consumer accepts only letters, digits and underscores, not"
                           + " starting with a digit.")
    @Metadata(required = true)
    private String channel;
    @UriParam(defaultValue = "postgres", label = "security", security = "secret",
              description = "The user name to log in to PostgreSQL with. Not used when datasource is set.")
    private String user = "postgres";
    @UriParam(label = "security", security = "secret",
              description = "The password of the user. Not used when datasource is set.")
    private String pass;
    @UriParam(label = "advanced",
              description = "The DataSource to get the database connection from, instead of connecting to host, port and"
                            + " database with user and pass. It must hand out connections of the pgjdbc-ng driver"
                            + " (com.impossibl.postgres.api.jdbc.PGConnection, or a wrapper of one); connections of the"
                            + " PostgreSQL JDBC driver (org.postgresql) are not supported. The consumer and the producer"
                            + " each keep one connection while they run.")
    private DataSource datasource;
    @UriParam(label = "consumer,advanced", defaultValue = "5000",
              description = "The interval in milliseconds between the attempts of the consumer to connect again after the"
                            + " driver reports that the connection to the database is lost. The first attempt is made after"
                            + " one second, and the attempts go on until one succeeds or the consumer stops. Notifications"
                            + " sent while the consumer is not connected are lost. A failure to connect when the consumer"
                            + " starts is not retried.")
    private int reconnectDelay = 5000;
    @UriParam(label = "consumer,advanced",
              description = "A custom thread pool to process the received notifications, instead of the pool that the"
                            + " consumer creates. Camel does not shut it down when the consumer stops.")
    private ExecutorService workerPool;
    @UriParam(label = "consumer,advanced", defaultValue = "1",
              description = "The number of core threads of the worker pool that the consumer creates to process the"
                            + " received notifications. Not used when workerPool is set.")
    private int workerPoolCoreSize = 1;
    @UriParam(label = "consumer,advanced", defaultValue = "10",
              description = "The maximum number of threads of the worker pool that the consumer creates. Threads above"
                            + " the core size are only added when the task queue of the pool (1000 tasks with the default"
                            + " thread pool profile) is full. Not used when workerPool is set.")
    private int workerPoolMaxSize = 10;

    private final String uri;

    public PgEventEndpoint(String uri, PgEventComponent component) {
        super(uri, component);
        this.uri = uri;
        parseUri();
    }

    public PgEventEndpoint(String uri, PgEventComponent component, DataSource dataSource) {
        super(uri, component);
        this.uri = uri;
        this.datasource = dataSource;
        parseUri();
    }

    @Override
    public String getServiceUrl() {
        if (host != null) {
            return host + ":" + port;
        }
        return null;
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (user != null) {
            return Map.of("username", user);
        }
        return null;
    }

    @Override
    public String getServiceProtocol() {
        return "jdbc";
    }

    public final PGConnection initJdbc() throws Exception {
        PGConnection conn;
        if (this.getDatasource() != null) {
            conn = PgEventHelper.toPGConnection(this.getDatasource().getConnection());
        } else {
            // ensure we can load the class
            ClassResolver classResolver = getCamelContext().getClassResolver();
            classResolver.resolveMandatoryClass(PGDriver.class.getName(), PgEventComponent.class.getClassLoader());
            conn = (PGConnection) DriverManager.getConnection(
                    "jdbc:pgsql://" + this.getHost() + ":" + this.getPort() + "/" + this.getDatabase(), this.getUser(),
                    this.getPass());
        }
        return conn;
    }

    /**
     * Parse the provided URI and extract available parameters
     *
     * @throws IllegalArgumentException if there is an error in the parameters
     */
    protected final void parseUri() throws IllegalArgumentException {
        LOG.debug("URI: {}", uri);
        // only the path: a query value may hold a slash or a colon (a password, for example)
        String path = StringHelper.before(uri, "?", uri);
        Matcher matcher = FORMAT1.matcher(path);
        if (matcher.matches()) {
            LOG.trace("FORMAT1");
            setLocation(matcher.group(1), Integer.parseInt(matcher.group(2)), matcher.group(3), matcher.group(4));
            return;
        }
        matcher = FORMAT2.matcher(path);
        if (matcher.matches()) {
            LOG.trace("FORMAT2");
            setLocation(matcher.group(1), 5432, matcher.group(2), matcher.group(3));
            return;
        }
        matcher = FORMAT3.matcher(path);
        if (matcher.matches()) {
            LOG.trace("FORMAT3");
            setLocation("localhost", 5432, matcher.group(1), matcher.group(2));
            return;
        }
        matcher = FORMAT4.matcher(path);
        if (matcher.matches()) {
            LOG.trace("FORMAT4");
            setLocation("localhost", 5432, matcher.group(1), matcher.group(2));
            return;
        }
        throw new IllegalArgumentException("The provided URL does not match the acceptable patterns.");
    }

    private void setLocation(String host, int port, String database, String channel) {
        this.host = host;
        this.port = port;
        this.database = database;
        this.channel = channel;
    }

    @Override
    public Producer createProducer() throws Exception {
        validateInputs();
        return new PgEventProducer(this);
    }

    private void validateInputs() throws IllegalArgumentException {
        if (getChannel() == null || getChannel().isEmpty()) {
            throw new IllegalArgumentException("A required parameter was not set when creating this Endpoint (channel)");
        }

        if (datasource == null && user == null) {
            throw new IllegalArgumentException(
                    "A required parameter was "
                                               + "not set when creating this Endpoint (pgUser or pgDataSource)");
        }
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        validateInputs();
        PgEventConsumer consumer = new PgEventConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    ExecutorService createWorkerPool(Object source) {
        return getCamelContext().getExecutorServiceManager().newThreadPool(source,
                "PgEventConsumer[" + channel + "]", workerPoolCoreSize, workerPoolMaxSize);
    }

    public String getHost() {
        return host;
    }

    /**
     * The host name or IP address of the PostgreSQL server. Not used when datasource is set.
     */
    public void setHost(String host) {
        this.host = host;
    }

    public Integer getPort() {
        return port;
    }

    /**
     * The TCP port of the PostgreSQL server. Not used when datasource is set.
     */
    public void setPort(Integer port) {
        this.port = port;
    }

    public String getDatabase() {
        return database;
    }

    /**
     * The name of the database to connect to. Not used when datasource is set.
     */
    public void setDatabase(String database) {
        this.database = database;
    }

    public String getChannel() {
        return channel;
    }

    /**
     * The name of the channel that the consumer listens on (LISTEN) and that the producer sends the notifications to
     * (pg_notify). The name is case-sensitive: the consumer and the producer both use it as it is given (a NOTIFY with
     * an unquoted name from another client is folded to lower case by PostgreSQL). The consumer accepts only letters,
     * digits and underscores, not starting with a digit.
     */
    public void setChannel(String channel) {
        this.channel = channel;
    }

    public String getUser() {
        return user;
    }

    /**
     * The user name to log in to PostgreSQL with. Not used when datasource is set.
     */
    public void setUser(String user) {
        this.user = user;
    }

    public String getPass() {
        return pass;
    }

    /**
     * The password of the user. Not used when datasource is set.
     */
    public void setPass(String pass) {
        this.pass = pass;
    }

    public DataSource getDatasource() {
        return datasource;
    }

    /**
     * The DataSource to get the database connection from, instead of connecting to host, port and database with user
     * and pass. It must hand out connections of the pgjdbc-ng driver (com.impossibl.postgres.api.jdbc.PGConnection, or
     * a wrapper of one); connections of the PostgreSQL JDBC driver (org.postgresql) are not supported. The consumer and
     * the producer each keep one connection while they run.
     */
    public void setDatasource(DataSource datasource) {
        this.datasource = datasource;
    }

    public int getReconnectDelay() {
        return reconnectDelay;
    }

    /**
     * The interval in milliseconds between the attempts of the consumer to connect again after the driver reports that
     * the connection to the database is lost. The first attempt is made after one second, and the attempts go on until
     * one succeeds or the consumer stops. Notifications sent while the consumer is not connected are lost. A failure to
     * connect when the consumer starts is not retried.
     */
    public void setReconnectDelay(int reconnectDelay) {
        this.reconnectDelay = reconnectDelay;
    }

    public ExecutorService getWorkerPool() {
        return workerPool;
    }

    /**
     * A custom thread pool to process the received notifications, instead of the pool that the consumer creates. Camel
     * does not shut it down when the consumer stops.
     */
    public void setWorkerPool(ExecutorService workerPool) {
        this.workerPool = workerPool;
    }

    public int getWorkerPoolCoreSize() {
        return workerPoolCoreSize;
    }

    /**
     * The number of core threads of the worker pool that the consumer creates to process the received notifications.
     * Not used when workerPool is set.
     */
    public void setWorkerPoolCoreSize(int workerPoolCoreSize) {
        this.workerPoolCoreSize = workerPoolCoreSize;
    }

    public int getWorkerPoolMaxSize() {
        return workerPoolMaxSize;
    }

    /**
     * The maximum number of threads of the worker pool that the consumer creates. Threads above the core size are only
     * added when the task queue of the pool (1000 tasks with the default thread pool profile) is full. Not used when
     * workerPool is set.
     */
    public void setWorkerPoolMaxSize(int workerPoolMaxSize) {
        this.workerPoolMaxSize = workerPoolMaxSize;
    }
}
