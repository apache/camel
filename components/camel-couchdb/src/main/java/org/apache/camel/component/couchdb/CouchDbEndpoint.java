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
package org.apache.camel.component.couchdb;

import java.net.URI;
import java.util.Map;

import com.ibm.cloud.cloudant.v1.Cloudant;
import com.ibm.cloud.sdk.core.security.Authenticator;
import com.ibm.cloud.sdk.core.security.BasicAuthenticator;
import com.ibm.cloud.sdk.core.security.NoAuthAuthenticator;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.*;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.support.DefaultEndpoint;

/**
 * Receive the changes of a CouchDB database from its _changes feed, and save, get and delete documents in a CouchDB
 * database.
 */
@UriEndpoint(firstVersion = "2.11.0", scheme = "couchdb", title = "CouchDB", syntax = "couchdb:protocol:hostname:port/database",
             category = { Category.DATABASE }, headersClass = CouchDbConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.POJO, javaType = "com.google.gson.JsonObject",
                                   description = "One message per change of the database: the change as a Gson JsonObject"
                                                 + " with its seq, id, changes (the revisions) and deleted, not the document"
                                                 + " itself. The CamelCouchDbId and CamelCouchDbMethod (UPDATE or DELETE)"
                                                 + " headers say which document and how"),
           producerIn = @BodyType(value = { Carrier.TEXT, Carrier.POJO }, format = "json",
                                  description = "The document to save as one JSON object: JSON text, a Gson JsonElement or"
                                                + " a Cloudant Document, with _id and _rev to update it. A JSON array, text"
                                                + " that is not valid JSON, a Map, bytes, a stream or no body fail: marshal"
                                                + " it to JSON text first, and split an array. The change that the couchdb"
                                                + " consumer sends is not a document, and fails too while the consumer's"
                                                + " CamelCouchDbMethod header is set: get the document first with the GET"
                                                + " method, or remove the header to save the change as a new document. The"
                                                + " CamelCouchDbMethod header UPDATE saves too; DELETE deletes the document"
                                                + " of the body, which must hold its _id and _rev; GET reads the document of"
                                                + " the CamelCouchDbId header and does not read the body; any other method"
                                                + " fails"),
           producerOut = @BodyType(value = { Carrier.UNCHANGED, Carrier.POJO },
                                   description = "Unchanged after a save or delete, with the id and the new revision in the"
                                                 + " CamelCouchDbId and CamelCouchDbRev headers; the document read as a"
                                                 + " Cloudant Document for the GET method"))
public class CouchDbEndpoint extends DefaultEndpoint implements EndpointServiceLocation {

    public static final String DEFAULT_STYLE = "main_only";
    public static final long DEFAULT_HEARTBEAT = 30000;
    public static final int DEFAULT_PORT = 5984;

    private static final String URI_ERROR
            = "Invalid URI. Format must be of the form couchdb:http[s]://hostname[:port]/database?[options...]";

    @UriPath(enums = "http,https", description = "The protocol of the CouchDB server URL: http, or https for TLS.")
    @Metadata(required = true)
    private String protocol;
    @UriPath(description = "The host name or IP address of the CouchDB server.")
    @Metadata(required = true)
    private String hostname;
    @UriPath(defaultValue = "" + DEFAULT_PORT, description = "The port of the CouchDB server.")
    private int port;
    @UriPath(description = "The name of the CouchDB database to read the changes of, or to save, get and delete the"
                           + " documents in.")
    @Metadata(required = true)
    private String database;
    @UriParam(label = "consumer", enums = "all_docs,main_only", defaultValue = DEFAULT_STYLE,
              description = "The style of the _changes feed: main_only lists only the winning revision of the document in"
                            + " the changes of each change, all_docs all its leaf revisions, conflicts and deleted"
                            + " conflicts included. Any other value fails the start of the consumer.")
    private String style = DEFAULT_STYLE;
    @UriParam(label = "security", security = "secret",
              description = "The user name for HTTP basic authentication with the CouchDB server, together with the"
                            + " password. Without it, the requests are sent without authentication.")
    private String username;
    @UriParam(label = "security", security = "secret",
              description = "The password for HTTP basic authentication with the CouchDB server. Used only with the"
                            + " username.")
    private String password;
    @UriParam(label = "consumer", defaultValue = "" + DEFAULT_HEARTBEAT, javaType = "java.time.Duration",
              description = "The heartbeat of the _changes feed, in milliseconds: how often CouchDB sends a newline to"
                            + " keep the connection of a longpoll or continuous feed open. Not used: the consumer reads"
                            + " the normal feed, which returns at once, and does not send a heartbeat in its _changes"
                            + " request.")
    @Metadata(deprecationNote = "Not used: the consumer polls the normal _changes feed, which returns at once, and a"
                                + " heartbeat applies only to a longpoll or continuous feed. Use the delay option to"
                                + " set how often the consumer polls.")
    @Deprecated(since = "4.25")
    private long heartbeat = DEFAULT_HEARTBEAT;
    @UriParam(label = "consumer",
              description = "The sequence of the _changes feed after which the consumer starts to read: 0 reads all the"
                            + " changes of the database from the beginning, and a sequence that a previous consumer saw"
                            + " (the CamelCouchDbSeq header) reads the changes after it. When not set, or set to now,"
                            + " the consumer reads the update_seq of the database when it starts, and receives only the"
                            + " changes made after that. Used only for the first start of the consumer: when it is"
                            + " stopped and started again, it goes on after the last change it read.")
    private String since;
    @UriParam(description = "Whether to create the database when it does not exist, when the consumer or producer is"
                            + " created. The database is looked for in _all_dbs and created with a PUT request, which"
                            + " CouchDB allows only to a server admin user.")
    private boolean createDatabase;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer sends a message for each change that deletes a document (a change with"
                            + " deleted set to true). When false, these changes are skipped.")
    private boolean deletes = true;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer sends a message for each change that creates or updates a document."
                            + " When false, these changes are skipped.")
    private boolean updates = true;
    @UriParam(label = "consumer", defaultValue = "10",
              description = "The maximum number of changes that the consumer reads in one poll, sent as the limit of"
                            + " its _changes request. Changes skipped by the deletes or updates options count too. 0 or"
                            + " a negative number sends no limit, so one poll reads all the changes since the last one.")
    private int maxMessagesPerPoll = 10;

    public CouchDbEndpoint() {
    }

    public CouchDbEndpoint(String endpointUri, String remaining, CouchDbComponent component) throws Exception {
        super(endpointUri, component);

        URI uri = new URI(remaining);

        protocol = uri.getScheme();
        if (protocol == null) {
            throw new IllegalArgumentException(URI_ERROR);
        }

        port = uri.getPort() == -1 ? DEFAULT_PORT : uri.getPort();

        if (uri.getPath() == null || uri.getPath().isBlank()) {
            throw new IllegalArgumentException(URI_ERROR);
        }
        database = uri.getPath().substring(1);

        hostname = uri.getHost();
        if (hostname == null) {
            throw new IllegalArgumentException(URI_ERROR);
        }
    }

    @Override
    public String getServiceUrl() {
        return getProtocol() + ":" + getHostname() + ":" + getPort();
    }

    @Override
    public String getServiceProtocol() {
        return getProtocol();
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (username != null) {
            return Map.of("username", username);
        }
        return null;
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        CouchDbConsumer answer = new CouchDbConsumer(this, createClient(), processor);
        answer.setMaxMessagesPerPoll(getMaxMessagesPerPoll());
        configureConsumer(answer);
        return answer;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new CouchDbProducer(this, createClient());
    }

    protected CouchDbClientWrapper createClient() {
        Authenticator authenticator;
        if (username == null) {
            authenticator = new NoAuthAuthenticator();
        } else {
            authenticator = new BasicAuthenticator(username, password);
        }

        Cloudant cloudant = new Cloudant("camel-couchdb", authenticator);
        cloudant.setServiceUrl(getServiceUrl());

        return new CouchDbClientWrapper(cloudant, database, createDatabase);
    }

    public String getProtocol() {
        return protocol;
    }

    /**
     * The protocol of the CouchDB server URL: http, or https for TLS.
     */
    public void setProtocol(String protocol) {
        this.protocol = protocol;
    }

    public String getHostname() {
        return hostname;
    }

    /**
     * The host name or IP address of the CouchDB server.
     */
    public void setHostname(String hostname) {
        this.hostname = hostname;
    }

    public String getStyle() {
        return style;
    }

    /**
     * The style of the _changes feed: main_only lists only the winning revision of the document in the changes of each
     * change, all_docs all its leaf revisions, conflicts and deleted conflicts included. Any other value fails the
     * start of the consumer.
     */
    public void setStyle(String style) {
        this.style = style;
    }

    public String getUsername() {
        return username;
    }

    /**
     * The user name for HTTP basic authentication with the CouchDB server, together with the password. Without it, the
     * requests are sent without authentication.
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getDatabase() {
        return database;
    }

    /**
     * The name of the CouchDB database to read the changes of, or to save, get and delete the documents in.
     */
    public void setDatabase(String database) {
        this.database = database;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password for HTTP basic authentication with the CouchDB server. Used only with the username.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public int getPort() {
        return port;
    }

    /**
     * The port of the CouchDB server.
     */
    public void setPort(int port) {
        this.port = port;
    }

    @Deprecated(since = "4.25")
    public long getHeartbeat() {
        return heartbeat;
    }

    /**
     * The heartbeat of the _changes feed, in milliseconds: how often CouchDB sends a newline to keep the connection of
     * a longpoll or continuous feed open. Not used: the consumer reads the normal feed, which returns at once, and does
     * not send a heartbeat in its _changes request.
     */
    @Deprecated(since = "4.25")
    public void setHeartbeat(long heartbeat) {
        this.heartbeat = heartbeat;
    }

    public String getSince() {
        return since;
    }

    /**
     * The sequence of the _changes feed after which the consumer starts to read: 0 reads all the changes of the
     * database from the beginning, and a sequence that a previous consumer saw (the CamelCouchDbSeq header) reads the
     * changes after it. When not set, or set to now, the consumer reads the update_seq of the database when it starts,
     * and receives only the changes made after that. Used only for the first start of the consumer: when it is stopped
     * and started again, it goes on after the last change it read.
     */
    public void setSince(String since) {
        this.since = since;
    }

    public boolean isCreateDatabase() {
        return createDatabase;
    }

    /**
     * Whether to create the database when it does not exist, when the consumer or producer is created. The database is
     * looked for in _all_dbs and created with a PUT request, which CouchDB allows only to a server admin user.
     */
    public void setCreateDatabase(boolean createDatabase) {
        this.createDatabase = createDatabase;
    }

    public boolean isDeletes() {
        return deletes;
    }

    /**
     * Whether the consumer sends a message for each change that deletes a document (a change with deleted set to true).
     * When false, these changes are skipped.
     */
    public void setDeletes(boolean deletes) {
        this.deletes = deletes;
    }

    public boolean isUpdates() {
        return updates;
    }

    /**
     * Whether the consumer sends a message for each change that creates or updates a document. When false, these
     * changes are skipped.
     */
    public void setUpdates(boolean updates) {
        this.updates = updates;
    }

    public int getMaxMessagesPerPoll() {
        return maxMessagesPerPoll;
    }

    /**
     * The maximum number of changes that the consumer reads in one poll, sent as the limit of its _changes request.
     * Changes skipped by the deletes or updates options count too. 0 or a negative number sends no limit, so one poll
     * reads all the changes since the last one.
     */
    public void setMaxMessagesPerPoll(int maxMessagesPerPoll) {
        this.maxMessagesPerPoll = maxMessagesPerPoll;
    }
}
