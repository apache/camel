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
package org.apache.camel.component.mongodb;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.StreamSupport;

import javax.net.ssl.SSLContext;

import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.MongoCompressor;
import com.mongodb.ReadPreference;
import com.mongodb.Tag;
import com.mongodb.TagSet;
import com.mongodb.WriteConcern;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.changestream.FullDocument;
import com.mongodb.connection.ClusterConnectionMode;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.StateRepository;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.util.ObjectHelper;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import static org.apache.camel.component.mongodb.MongoDbOperation.command;
import static org.apache.camel.component.mongodb.MongoDbOperation.getDbStats;
import static org.apache.camel.component.mongodb.MongoDbOperation.valueOf;

/**
 * Insert, query, update and delete documents in MongoDB collections, and receive new documents or change events from a
 * collection.
 */
@UriEndpoint(firstVersion = "2.19.0", scheme = "mongodb", title = "MongoDB", syntax = "mongodb:connectionBean",
             category = { Category.DATABASE }, headersClass = MongoDbConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.POJO, javaType = "org.bson.Document",
                                   byOption = @BodyType.When(option = "consumerType", value = "changeStreams",
                                                             carriers = { Carrier.POJO, Carrier.NULL }),
                                   description = "The document added to the capped collection; with changeStreams the full"
                                                 + " document of the change, null when the change has none (an update"
                                                 + " without fullDocument=updateLookup)"),
           producerIn = @BodyType(value = Carrier.ANY,
                                  description = "A document or a query: a Document, a Map or JSON text; a List of them for"
                                                + " insert, aggregate and update"),
           producerOut = @BodyType(value = Carrier.UNKNOWN, dependsOn = { "outputType", "writeResultAsHeader" },
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "findById",
                                                          carriers = { Carrier.POJO, Carrier.NULL },
                                                          javaType = "org.bson.Document"),
                                           @BodyType.When(option = "operation", value = "findOneByQuery",
                                                          carriers = { Carrier.POJO, Carrier.NULL },
                                                          javaType = "org.bson.Document"),
                                           @BodyType.When(option = "operation", value = "findOneAndDelete",
                                                          carriers = { Carrier.POJO, Carrier.NULL },
                                                          javaType = "org.bson.Document"),
                                           @BodyType.When(option = "operation", value = "findOneAndReplace",
                                                          carriers = { Carrier.POJO, Carrier.NULL },
                                                          javaType = "org.bson.Document"),
                                           @BodyType.When(option = "operation", value = "findOneAndUpdate",
                                                          carriers = { Carrier.POJO, Carrier.NULL },
                                                          javaType = "org.bson.Document"),
                                           @BodyType.When(option = "operation", value = "findAll", carriers = Carrier.LIST),
                                           @BodyType.When(option = "operation", value = "findDistinct",
                                                          carriers = Carrier.LIST),
                                           @BodyType.When(option = "operation", value = "aggregate", carriers = Carrier.LIST),
                                           @BodyType.When(option = "operation", value = "count", carriers = Carrier.VALUE,
                                                          javaType = "java.lang.Long"),
                                           @BodyType.When(option = "operation", value = "insert",
                                                          carriers = { Carrier.POJO, Carrier.LIST }),
                                           @BodyType.When(option = "operation", value = "save", carriers = Carrier.POJO),
                                           @BodyType.When(option = "operation", value = "update", carriers = Carrier.POJO,
                                                          javaType = "com.mongodb.client.result.UpdateResult"),
                                           @BodyType.When(option = "operation", value = "remove", carriers = Carrier.POJO,
                                                          javaType = "com.mongodb.client.result.DeleteResult"),
                                           @BodyType.When(option = "operation", value = "bulkWrite", carriers = Carrier.POJO,
                                                          javaType = "com.mongodb.bulk.BulkWriteResult"),
                                           @BodyType.When(option = "operation", value = "command", carriers = Carrier.POJO,
                                                          javaType = "org.bson.Document"),
                                           @BodyType.When(option = "operation", value = "getDbStats", carriers = Carrier.POJO,
                                                          javaType = "org.bson.Document"),
                                           @BodyType.When(option = "operation", value = "getColStats", carriers = Carrier.POJO,
                                                          javaType = "org.bson.Document") },
                                   description = "By the operation: a Document or null for a find of one, a List for"
                                                 + " findAll, findDistinct and aggregate, a Long for count, the document"
                                                 + " added for insert, the result of the driver for the other writes, and a"
                                                 + " Document for command and the stats"))
public class MongoDbEndpoint extends DefaultEndpoint implements EndpointServiceLocation {

    private static final Logger LOG = LoggerFactory.getLogger(MongoDbEndpoint.class);

    // the defaults of the client options, the same as the defaults of the MongoDB driver
    private static final int DEFAULT_SERVER_SELECTION_TIMEOUT_MS = 30000;
    private static final int DEFAULT_LOCAL_THRESHOLD_MS = 15;
    private static final int DEFAULT_CONNECT_TIMEOUT_MS = 10000;
    private static final int DEFAULT_MAX_POOL_SIZE = 100;
    private static final int DEFAULT_MAX_CONNECTING = 2;
    private static final int DEFAULT_WAIT_QUEUE_TIMEOUT_MS = 120000;
    private static final int DEFAULT_MAX_STALENESS_SECONDS = -1;

    @UriParam(description = "The MongoClient the endpoint uses, instead of creating a client or looking one up.")
    private MongoClient mongoConnection;

    @UriPath(description = "The name of the MongoClient bean to look up in the registry, used when neither hosts nor"
                           + " connectionUriString is set.")
    @Metadata(required = true)
    private String connectionBean;

    @UriParam(description = "The username to authenticate with.", label = "security", security = "secret")
    private String username;
    @UriParam(description = "The password to authenticate with.", label = "security", security = "secret")
    private String password;
    @UriParam(description = "Host address of mongodb server in [host]:[port] format. It's possible to also use more "
                            + "than one address, as a comma separated list of hosts: [host1]:[port1],[host2]:[port2]. "
                            + "If this parameter is specified, the provided connectionBean is ignored.")
    private String hosts;
    //Authentication configuration
    @UriParam(description = "The name of the database that holds the credentials of the user (the authentication database).",
              label = "security")
    private String authSource;
    @UriParam(description = "The name of the database.", endpointIdentity = true)
    private String database;
    @UriParam(description = "The name of the collection. Required, except for the getDbStats and command operations.",
              endpointIdentity = true)
    private String collection;
    @UriParam(description = "The indexes to create on the collection when the endpoint starts, as a JSON object that maps"
                            + " each field name to its index type, such as 1 (ascending) or -1 (descending). Each field"
                            + " gets an index of its own.")
    private String collectionIndex;
    @UriParam(description = "The operation the producer runs. The CamelMongoDbOperation header overrides it.")
    private MongoDbOperation operation;
    @UriParam(description = "Whether the endpoint may use a collection that does not exist yet: MongoDB then creates it on the first write. When false, the producer fails to start if the collection does not exist. The consumer always needs an existing collection.",
              defaultValue = "true")
    private boolean createCollection = true;
    @UriParam(description = "Whether the producer reads the database and the collection from the CamelMongoDbDatabase and CamelMongoDbCollection headers, which then override the database and collection options. Off by default.",
              label = "advanced")
    private boolean dynamicity;
    @UriParam(description = "For the insert, save, update and remove operations: keep the message body, and put the result of the operation in the CamelMongoWriteResult header instead of the body.",
              label = "advanced")
    private boolean writeResultAsHeader;
    @UriParam(description = "The type of the consumer: tailable (a tailable cursor on a capped collection) or changeStreams (a change stream of the collection).",
              label = "consumer", enums = "tailable,changeStreams", defaultValue = "tailable")
    private String consumerType;
    @UriParam(description = "The time to wait before the consumer opens a new cursor, after the server closed the previous one or opening it failed. 0 opens the new cursor at once.",
              label = "consumer,advanced", defaultValue = "1000", javaType = "java.time.Duration")
    private long cursorRegenerationDelay = 1000L;
    @UriParam(description = "The field of the documents whose value increases with each insert, such as a sequence number or a timestamp. The tailable consumer keeps the value of the last document it routed, and opens a new cursor on the documents whose field is greater than that value. It must be a top-level field of the document (dot notation is not supported).",
              label = "consumer")
    private String tailTrackIncreasingField;
    @UriParam(description = "A JSON document with one aggregation pipeline stage, such as a $match, that the change stream applies to the change events.",
              label = "consumer,changeStream")
    private String streamFilter;
    @UriParam(description = "Whether the change events of updates contain the full document: default (no), updateLookup (the current version of the document), whenAvailable (the document after the update, when the collection records it) or required (the same, and an error when it is not available). The full document is the message body.",
              label = "consumer,changeStream", enums = "default,updateLookup,required,whenAvailable", defaultValue = "default")
    private FullDocument fullDocument = FullDocument.DEFAULT;
    // persistent tail tracking
    @UriParam(description = "Whether the tailable consumer stores the last value of tailTrackIncreasingField in the tail tracking collection, so that after a restart it goes on after the last document it routed instead of from the start of the collection.",
              label = "consumer")
    private boolean persistentTailTracking;
    @UriParam(description = "The id of the tail tracking document of this consumer in the tail tracking collection. Set it when persistentTailTracking is enabled, and give each consumer that shares the collection its own id.",
              label = "consumer")
    private String persistentId;
    @UriParam(description = "The database of the tail tracking collection. Defaults to the database of the endpoint.",
              label = "consumer")
    private String tailTrackDb;
    @UriParam(description = "The collection that stores the tail tracking documents.",
              label = "consumer", defaultValue = MongoDbTailTrackingConfig.DEFAULT_COLLECTION)
    private String tailTrackCollection;
    @UriParam(description = "The field of the tail tracking document that stores the last tracked value.",
              label = "consumer", defaultValue = MongoDbTailTrackingConfig.DEFAULT_FIELD)
    private String tailTrackField;
    @UriParam(description = "The type of the result of the findAll and aggregate operations: MongoIterable gives the iterable of the driver (the query runs when the body is iterated), DocumentList (or no value) gives a List of the documents. Document has no effect.",
              label = "producer")
    private MongoDbOutputType outputType;
    //Server Selection Configuration
    @UriParam(description = "How long, in milliseconds, the driver waits to find a suitable server for an operation before it throws an exception.",
              label = "advanced", defaultValue = "30000")
    private Integer serverSelectionTimeoutMS = DEFAULT_SERVER_SELECTION_TIMEOUT_MS;
    @UriParam(description = "The size, in milliseconds, of the latency window for choosing among several suitable servers: only the servers whose round-trip time is within this window of the fastest one are chosen.",
              label = "advanced", defaultValue = "15")
    private Integer localThresholdMS = DEFAULT_LOCAL_THRESHOLD_MS;
    //Server Monitoring Configuration
    @UriParam(description = "The interval, in milliseconds, between the checks of the state of each server of the deployment, counted from the end of one check to the start of the next. The driver default is 10000 (10 seconds).",
              label = "advanced")
    private Integer heartbeatFrequencyMS;
    //Replica set configuration
    @UriParam(description = "The name of the replica set. The driver connects only to members of a replica set with this name, and discovers the other members from the hosts given.",
              label = "advanced")
    private String replicaSet;
    //Connection Configuration
    @UriParam(label = "security", defaultValue = "false",
              description = "Specifies that all communication with MongoDB instances should use TLS. Supersedes the "
                            + "ssl option. Applies to the client the endpoint creates from hosts or "
                            + "connectionUriString. Default: false")
    private boolean tls;
    @UriParam(label = "security", defaultValue = "false", security = "insecure:ssl",
              description = "Specifies that the driver should allow invalid hostnames in the certificate for TLS "
                            + "connections. Supersedes sslInvalidHostNameAllowed. Has the same effect as tlsInsecure "
                            + "by setting tlsAllowInvalidHostnames to true. Default: false")
    private boolean tlsAllowInvalidHostnames;
    @UriParam(label = "security",
              description = "SSL configuration using a Camel SSLContextParameters object. When configured, TLS is "
                            + "automatically enabled on the connection.")
    private SSLContextParameters sslContextParameters;
    @UriParam(label = "advanced", defaultValue = "10000",
              description = "Specifies the maximum amount of time, in milliseconds, the Java driver waits for a "
                            + "connection to open before timing out. A value of 0 instructs the driver to never time "
                            + "out while waiting for a connection to open. Default: 10000 (10 seconds)")
    private Integer connectTimeoutMS = DEFAULT_CONNECT_TIMEOUT_MS;
    @UriParam(description = "The time, in milliseconds, the driver waits for a read from a socket before it times out. 0 means no timeout.",
              label = "advanced", defaultValue = "0")
    private Integer socketTimeoutMS = 0;
    @UriParam(description = "The time, in milliseconds, a pooled connection may stay idle before the driver closes it. 0 means no limit.",
              label = "advanced", defaultValue = "0")
    private Integer maxIdleTimeMS = 0;
    @UriParam(description = "The time, in milliseconds, the driver may keep a pooled connection open before it closes it. 0 means no limit.",
              label = "advanced", defaultValue = "0")
    private Integer maxLifeTimeMS = 0;
    //Connection Pool Configuration
    @UriParam(description = "The minimum number of connections the connection pool keeps open.", label = "advanced",
              defaultValue = "0")
    private Integer minPoolSize = 0;
    @UriParam(description = "The maximum number of connections of the connection pool.", label = "advanced",
              defaultValue = "100")
    private Integer maxPoolSize = DEFAULT_MAX_POOL_SIZE;
    @UriParam(description = "The maximum number of connections the connection pool may be opening at the same time.",
              label = "advanced", defaultValue = "2")
    private Integer maxConnecting = DEFAULT_MAX_CONNECTING;
    @UriParam(description = "The time, in milliseconds, a thread waits for a connection of the pool to become available.",
              label = "advanced", defaultValue = "120000")
    private Integer waitQueueTimeoutMS = DEFAULT_WAIT_QUEUE_TIMEOUT_MS;
    //Write concern
    @UriParam(description = "The write concern of the producer: the acknowledgment it requests from MongoDB for write"
                            + " operations. ACKNOWLEDGED uses the default write concern of the server. Possible values are"
                            + " ACKNOWLEDGED, W1, W2, W3, UNACKNOWLEDGED, JOURNALED or MAJORITY. When it is not set, the"
                            + " write concern of the client is used, such as the w option of the connectionUriString or"
                            + " the write concern of a MongoClient from the registry.",
              label = "advanced",
              enums = "ACKNOWLEDGED,W1,W2,W3,UNACKNOWLEDGED,JOURNALED,MAJORITY")
    private String writeConcern;
    //Read Preference
    @UriParam(description = "How the driver routes read operations to the members of a replica set: PRIMARY,"
                            + " PRIMARY_PREFERRED, SECONDARY, SECONDARY_PREFERRED or NEAREST.",
              label = "advanced",
              defaultValue = "PRIMARY",
              enums = "PRIMARY,PRIMARY_PREFERRED,SECONDARY,SECONDARY_PREFERRED,NEAREST")
    private String readPreference = "PRIMARY";
    @UriParam(label = "advanced",
              description = "A representation of a tag set as a comma-separated list of colon-separated key-value "
                            + "pairs, e.g. dc:ny,rack:1. Spaces are stripped from the beginning and end of all keys "
                            + "and values. To specify a list of tag sets, separate them with semicolons, e.g. "
                            + "dc:ny,rack:1;dc:ny; (the form "
                            + "dc:ny,rack:1;readPreferenceTags=dc:ny;readPreferenceTags= of a connection string is "
                            + "accepted too). Note the empty tag set at the end, which means match any secondary as a "
                            + "last resort. Order matters when using multiple tag sets. The tag sets need a "
                            + "readPreference other than PRIMARY.")
    private String readPreferenceTags;
    @UriParam(description = "How stale, in seconds, a secondary may be before the driver stops reading from it. The minimum is 90 seconds, or the heartbeat frequency plus 10 seconds if that is greater. -1 means no staleness check. Needs a readPreference other than PRIMARY.",
              label = "advanced", defaultValue = "-1")
    private Integer maxStalenessSeconds = DEFAULT_MAX_STALENESS_SECONDS;
    //Server Handshake configuration
    @UriParam(description = "The name of the application, which the driver sends to the server, where it shows in the server logs, the slow query logs and the profile collection.",
              label = "advanced")
    private String appName;
    //Compressor configuration
    @UriParam(description = "The compression algorithms the driver offers the server for the messages between them, as a comma-separated list in order of preference: zlib, snappy or zstd. snappy and zstd need the snappy-java and zstd-jni libraries.",
              label = "advanced")
    private String compressors;
    @UriParam(description = "The zlib compression level, from -1 to 9: lower values compress faster, higher values compress smaller, -1 is the default level of zlib. Only used when zlib is one of the compressors.",
              label = "advanced")
    private Integer zlibCompressionLevel;
    //SRV configuration
    @UriParam(description = "The service name of the SRV DNS records the driver looks up to find the hosts. Only used with a mongodb+srv connection string.",
              label = "advanced", defaultValue = "mongodb")
    private String srvServiceName;
    @UriParam(description = "The maximum number of hosts from the SRV DNS records the driver connects to. 0 means no limit. Only used with a mongodb+srv connection string.",
              label = "advanced")
    private Integer srvMaxHosts;
    //General Configuration
    @UriParam(label = "advanced", defaultValue = "true",
              description = "Specifies that the driver must retry supported write operations if they fail due to a "
                            + "network error. Default: true")
    private boolean retryWrites = true;
    @UriParam(label = "advanced", defaultValue = "true",
              description = "Specifies that the driver must retry supported read operations if they fail due to a "
                            + "network error. Default: true")
    private boolean retryReads = true;
    @UriParam(description = "Whether the driver connects directly to the single host given, instead of discovering the members of the replica set or sharded cluster. Cannot be used with several hosts.",
              label = "advanced", defaultValue = "false")
    private boolean directConnection;
    @UriParam(description = "Whether the driver connects to MongoDB through a load balancer, given as the single host. Takes precedence over directConnection.",
              label = "advanced")
    private boolean loadBalanced;
    //additional properties
    @UriParam(description = "The state repository where the change streams consumer stores the resume token of the last change it routed (under the key routeId/collection), to resume after it when it starts again.",
              label = "consumer,changeStream")
    private StateRepository<String, String> changeStreamTokenRepository;
    @UriParam(description = "A resume token of the change stream, as JSON text, that the change streams consumer resumes after when it starts. When changeStreamTokenRepository holds a token, the consumer resumes after that token instead, so this one is the starting point until a token has been stored.",
              label = "consumer,changeStream")
    private String changeStreamToken;
    @UriParam(description = "The whole MongoDB connection string of the endpoint. When set, the endpoint creates"
                            + " its client from it, instead of using the client of the component or the connectionBean.",
              label = "common", security = "secret")
    private String connectionUriString;

    // tailable cursor consumer by default
    private MongoDbConsumerType dbConsumerType;

    private MongoDbTailTrackingConfig tailTrackingConfig;

    private MongoDatabase mongoDatabase;
    private MongoCollection<Document> mongoCollection;
    // the client this endpoint created from hosts or connectionUriString, which it closes when it stops
    private volatile MongoClient createdMongoConnection;

    public MongoDbEndpoint() {
    }

    public MongoDbEndpoint(String uri, MongoDbComponent component) {
        super(uri, component);
    }

    @Override
    public MongoDbComponent getComponent() {
        return (MongoDbComponent) super.getComponent();
    }

    @Override
    public String getServiceUrl() {
        if (connectionUriString != null) {
            return connectionUriString;
        } else if (hosts != null) {
            return hosts;
        }
        return null;
    }

    @Override
    public String getServiceProtocol() {
        return "mongodb";
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (username != null) {
            return Map.of("username", username);
        }
        return null;
    }

    @Override
    public Producer createProducer() {
        validateProducerOptions();
        initializeConnection();
        return new MongoDbProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        // select right consumer type, before validating the options, as the tailable options depend on it
        try {
            dbConsumerType = ObjectHelper.isEmpty(consumerType)
                    ? MongoDbConsumerType.tailable
                    : MongoDbConsumerType.valueOf(consumerType);
        } catch (Exception e) {
            throw new CamelMongoDbException("Consumer type not supported: " + consumerType, e);
        }

        validateConsumerOptions();

        // we never create the collection
        createCollection = false;
        initializeConnection();

        Consumer consumer;

        switch (dbConsumerType) {
            case tailable:
                consumer = new MongoDbTailableCursorConsumer(this, processor);
                break;
            case changeStreams:
                consumer = new MongoDbChangeStreamsConsumer(this, processor);
                break;
            default:
                throw new CamelMongoDbException("Consumer type not supported: " + dbConsumerType);
        }

        configureConsumer(consumer);
        return consumer;
    }

    private void validateProducerOptions() throws IllegalArgumentException {
        // make our best effort to validate, options with defaults are checked
        // against their defaults, which is not always a guarantee that
        // they haven't been explicitly set, but it is enough
        if (!ObjectHelper.isEmpty(consumerType) || !ObjectHelper.isEmpty(dbConsumerType) || persistentTailTracking
                || !ObjectHelper.isEmpty(tailTrackDb)
                || !ObjectHelper.isEmpty(tailTrackCollection)
                || !ObjectHelper.isEmpty(tailTrackField) || cursorRegenerationDelay != 1000L) {
            throw new IllegalArgumentException(
                    "consumerType, tailTracking, cursorRegenerationDelay options cannot appear on a producer endpoint");
        }
    }

    private void validateConsumerOptions() throws IllegalArgumentException {
        // make our best effort to validate, options with defaults are checked
        // against their defaults, which is not always a guarantee that
        // they haven't been explicitly set, but it is enough
        if (!ObjectHelper.isEmpty(operation) || dynamicity || outputType != null) {
            throw new IllegalArgumentException(
                    "operation, dynamicity, outputType " + "options cannot appear on a consumer endpoint");
        }
        if (dbConsumerType == MongoDbConsumerType.tailable) {
            if (tailTrackIncreasingField == null) {
                throw new IllegalArgumentException(
                        "tailTrackIncreasingField option must be set for tailable cursor MongoDB consumer endpoint");
            }
            if (persistentTailTracking && (ObjectHelper.isEmpty(persistentId))) {
                throw new IllegalArgumentException("persistentId is compulsory for persistent tail tracking");
            }
        }
    }

    /**
     * Initialises the MongoDB connection using the Mongo object provided to the endpoint
     *
     * @throws CamelMongoDbException
     */
    public void initializeConnection() throws CamelMongoDbException {
        LOG.info("Initialising MongoDb endpoint: {}", this);
        if (database == null || collection == null && !(getDbStats.equals(operation) || command.equals(operation))) {
            throw new CamelMongoDbException("Missing required endpoint configuration: database and/or collection");
        }

        if (mongoConnection == null) {
            mongoConnection = resolveMongoConnection();
            if (mongoConnection == null) {
                throw new CamelMongoDbException(
                        "Could not initialise MongoDbComponent. Could not resolve the mongo connection.");
            }
        }

        mongoDatabase = mongoConnection.getDatabase(database);
        if (mongoDatabase == null) {
            throw new CamelMongoDbException("Could not initialise MongoDbComponent. Database " + database + " does not exist.");
        }
        if (collection != null) {
            if (!createCollection && !databaseContainsCollection(collection)) {
                throw new CamelMongoDbException(
                        "Could not initialise MongoDbComponent. Collection "
                                                + collection
                                                + " does not exist on the database and createCollection is false.");
            }
            mongoCollection = mongoDatabase.getCollection(collection, Document.class);

            LOG.debug("MongoDb component initialised and endpoint bound to MongoDB collection with the following parameters. "
                      + "Cluster description: {}, Db: {}, Collection: {}",
                    mongoConnection.getClusterDescription(), mongoDatabase.getName(), collection);

            try {
                if (ObjectHelper.isNotEmpty(collectionIndex)) {
                    ensureIndex(mongoCollection, createIndex());
                }
            } catch (Exception e) {
                throw new CamelMongoDbException("Error creating index", e);
            }
        }
    }

    private boolean databaseContainsCollection(String collectionName) {
        return StreamSupport.stream(mongoDatabase.listCollectionNames().spliterator(), false).anyMatch(collectionName::equals);
    }

    /**
     * Add Index
     */
    public void ensureIndex(MongoCollection<Document> aCollection, List<Bson> dynamicIndex) {
        if (dynamicIndex != null && !dynamicIndex.isEmpty()) {
            for (Bson index : dynamicIndex) {
                LOG.debug("create Document Index {}", index);
                aCollection.createIndex(index);
            }
        }
    }

    /**
     * Create technical list index
     *
     * @return technical list index
     */
    @SuppressWarnings("unchecked")
    public List<Bson> createIndex() {
        try {
            List<Bson> indexList = new ArrayList<>();

            if (ObjectHelper.isNotEmpty(collectionIndex)) {
                // keep the order of the JSON object
                Map<String, Object> indexMap
                        = JsonMapper.builderWithJackson2Defaults().build().readValue(collectionIndex, LinkedHashMap.class);

                for (Map.Entry<String, Object> set : indexMap.entrySet()) {
                    Document index = new Document();
                    // MongoDB 2.4 upwards is restrictive about the type of the
                    // 'single field index' being
                    // in use below (set.getValue())) as only an integer value
                    // type is accepted, otherwise
                    // server will throw an exception, see more details:
                    // http://docs.mongodb.org/manual/release-notes/2.4/#improved-validation-of-index-types
                    index.put(set.getKey(), set.getValue());

                    indexList.add(index);
                }
            }
            return indexList;
        } catch (JacksonException e) {
            throw new CamelMongoDbException("createIndex failed", e);
        }
    }

    @Override
    protected void doStart() throws Exception {
        if (mongoConnection == null) {
            mongoConnection = resolveMongoConnection();
            if (mongoDatabase != null) {
                // started again after a stop closed the client the endpoint created: the producer and consumer use the
                // database and collection of the new client
                mongoDatabase = mongoConnection.getDatabase(database);
                if (mongoCollection != null) {
                    mongoCollection = mongoDatabase.getCollection(collection, Document.class);
                }
            }
        } else {
            LOG.debug("Resolved the connection provided by mongoConnection property parameter as {}", mongoConnection);
        }
        if (createdMongoConnection == null) {
            List<String> ignored = getClientOptionsSet();
            if (!ignored.isEmpty()) {
                LOG.warn("The options {} of {} are not used: they apply only to a client the endpoint creates from hosts"
                         + " or connectionUriString, not to a MongoClient set with mongoConnection, on the component or"
                         + " from the registry. Configure that MongoClient instead.",
                        ignored, getEndpointBaseUri());
            }
        }
        super.doStart();
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        // only the client this endpoint created is closed: a client set with mongoConnection, the client of the
        // component or a bean from the registry may be shared with other endpoints
        MongoClient created = createdMongoConnection;
        if (created != null) {
            createdMongoConnection = null;
            if (mongoConnection == created) {
                // a new client is created when the endpoint is started again
                mongoConnection = null;
            }
            LOG.debug("Closing the MongoClient created by {}", this);
            created.close();
        }
    }

    private MongoClient resolveMongoConnection() {
        MongoClient mongoClient;
        if (this.hosts != null || this.connectionUriString != null) {
            mongoClient = MongoClients.create(createMongoClientSettings());
            // doStart() and initializeConnection() both get their client here, so doStop() closes it whichever ran first
            createdMongoConnection = mongoClient;
            LOG.debug("Connection created using provided credentials");
        } else {
            mongoClient = getComponent().getMongoConnection();
            if (mongoClient == null) {
                mongoClient = CamelContextHelper.mandatoryLookup(getCamelContext(), connectionBean, MongoClient.class);
                LOG.debug("Resolved the connection provided by {} context reference as {}", connectionBean,
                        mongoConnection);
            }
        }

        return mongoClient;
    }

    /**
     * The settings of the client this endpoint creates from hosts or connectionUriString. The TLS options of the
     * endpoint (tls, tlsAllowInvalidHostnames and sslContextParameters) are applied on top of the connection string, so
     * they are used the same way whether the endpoint has hosts or a connectionUriString. When none of them is set, the
     * TLS settings of the connection string are kept.
     */
    MongoClientSettings createMongoClientSettings() {
        String connectionUri;
        if (connectionUriString != null) {
            connectionUri = connectionUriString;
        } else {
            // the username and password are percent-encoded, so characters such as @ : / ? % reach the server as
            // they are, as SslAwareMongoClient does
            String credentials = username == null ? "" : SslAwareMongoClient.encode(username);
            if (!credentials.isEmpty()) {
                credentials += this.password == null ? "@" : ":" + SslAwareMongoClient.encode(password) + "@";
            }
            String connectionOptions = authSource == null ? "" : "/?authSource=" + authSource;
            connectionUri = String.format("mongodb://%s%s%s", credentials, hosts, connectionOptions);
        }

        ConnectionString connectionString = new ConnectionString(connectionUri);
        MongoClientSettings.Builder builder = MongoClientSettings.builder()
                .applyConnectionString(connectionString);

        SSLContext sslContext = createSslContext();
        if (tls || sslContext != null || tlsAllowInvalidHostnames) {
            builder.applyToSslSettings(ssl -> {
                if (tls || sslContext != null) {
                    ssl.enabled(true);
                }
                if (sslContext != null) {
                    ssl.context(sslContext);
                }
                if (tlsAllowInvalidHostnames) {
                    ssl.invalidHostNameAllowed(true);
                }
            });
        }
        applyClientOptions(builder, connectionString);
        return builder.build();
    }

    /**
     * Applies the client options of the endpoint (replicaSet, readPreference, the timeouts, the pool sizes, appName,
     * compressors and so on) on top of the connection string. An option is applied only when its value differs from its
     * default, so the same option in connectionUriString is kept when the endpoint does not change it.
     */
    private void applyClientOptions(MongoClientSettings.Builder builder, ConnectionString connectionString) {
        builder.applyToClusterSettings(cluster -> {
            if (isSet(replicaSet, null)) {
                cluster.requiredReplicaSetName(replicaSet);
            }
            if (isSet(serverSelectionTimeoutMS, DEFAULT_SERVER_SELECTION_TIMEOUT_MS)) {
                cluster.serverSelectionTimeout(serverSelectionTimeoutMS, TimeUnit.MILLISECONDS);
            }
            if (isSet(localThresholdMS, DEFAULT_LOCAL_THRESHOLD_MS)) {
                cluster.localThreshold(localThresholdMS, TimeUnit.MILLISECONDS);
            }
            if (isSet(srvServiceName, null)) {
                cluster.srvServiceName(srvServiceName);
            }
            if (isSet(srvMaxHosts, null)) {
                cluster.srvMaxHosts(srvMaxHosts);
            }
            if (loadBalanced) {
                cluster.mode(ClusterConnectionMode.LOAD_BALANCED);
            } else if (directConnection) {
                cluster.mode(ClusterConnectionMode.SINGLE);
            }
        });
        if (isSet(heartbeatFrequencyMS, null)) {
            builder.applyToServerSettings(
                    server -> server.heartbeatFrequency(heartbeatFrequencyMS, TimeUnit.MILLISECONDS));
        }
        builder.applyToSocketSettings(socket -> {
            if (isSet(connectTimeoutMS, DEFAULT_CONNECT_TIMEOUT_MS)) {
                socket.connectTimeout(connectTimeoutMS, TimeUnit.MILLISECONDS);
            }
            if (isSet(socketTimeoutMS, 0)) {
                socket.readTimeout(socketTimeoutMS, TimeUnit.MILLISECONDS);
            }
        });
        builder.applyToConnectionPoolSettings(pool -> {
            if (isSet(maxIdleTimeMS, 0)) {
                pool.maxConnectionIdleTime(maxIdleTimeMS, TimeUnit.MILLISECONDS);
            }
            if (isSet(maxLifeTimeMS, 0)) {
                pool.maxConnectionLifeTime(maxLifeTimeMS, TimeUnit.MILLISECONDS);
            }
            if (isSet(minPoolSize, 0)) {
                pool.minSize(minPoolSize);
            }
            if (isSet(maxPoolSize, DEFAULT_MAX_POOL_SIZE)) {
                pool.maxSize(maxPoolSize);
            }
            if (isSet(maxConnecting, DEFAULT_MAX_CONNECTING)) {
                pool.maxConnecting(maxConnecting);
            }
            if (isSet(waitQueueTimeoutMS, DEFAULT_WAIT_QUEUE_TIMEOUT_MS)) {
                pool.maxWaitTime(waitQueueTimeoutMS, TimeUnit.MILLISECONDS);
            }
        });
        if (isReadPreferenceSet()) {
            builder.readPreference(createReadPreference());
        }
        if (isSet(appName, null)) {
            builder.applicationName(appName);
        }
        if (isSet(compressors, null) || isSet(zlibCompressionLevel, null)) {
            List<MongoCompressor> list = isSet(compressors, null)
                    ? createCompressors(compressors) : connectionString.getCompressorList();
            if (isSet(zlibCompressionLevel, null)) {
                list = list.stream()
                        .map(c -> "zlib".equals(c.getName())
                                ? c.withProperty(MongoCompressor.LEVEL, zlibCompressionLevel) : c)
                        .toList();
            }
            builder.compressorList(list);
        }
        if (!retryWrites) {
            builder.retryWrites(false);
        }
        if (!retryReads) {
            builder.retryReads(false);
        }
    }

    private static boolean isSet(Object value, Object defaultValue) {
        return value != null && !value.equals(defaultValue);
    }

    private boolean isReadPreferenceSet() {
        return (readPreference != null && !"PRIMARY".equalsIgnoreCase(readPreference)) || isSet(readPreferenceTags, null)
                || isSet(maxStalenessSeconds, DEFAULT_MAX_STALENESS_SECONDS);
    }

    /**
     * The read preference made of the readPreference, readPreferenceTags and maxStalenessSeconds options.
     */
    ReadPreference createReadPreference() {
        String name = getReadPreferenceBean().getName();
        List<TagSet> tagSets = parseReadPreferenceTags(readPreferenceTags);
        if (isSet(maxStalenessSeconds, DEFAULT_MAX_STALENESS_SECONDS)) {
            return ReadPreference.valueOf(name, tagSets, maxStalenessSeconds, TimeUnit.SECONDS);
        }
        return tagSets.isEmpty() ? ReadPreference.valueOf(name) : ReadPreference.valueOf(name, tagSets);
    }

    /**
     * Parses tag sets separated by semicolons, each a comma separated list of colon separated key-value pairs, for
     * example {@code dc:ny,rack:1;dc:ny;} (an empty tag set matches any member). Each tag set may also be written as
     * {@code readPreferenceTags=dc:ny}, as in a connection string.
     */
    static List<TagSet> parseReadPreferenceTags(String value) {
        List<TagSet> answer = new ArrayList<>();
        if (ObjectHelper.isEmpty(value)) {
            return answer;
        }
        for (String part : value.split(";", -1)) {
            String tagSet = part.trim();
            if (tagSet.startsWith("readPreferenceTags=")) {
                tagSet = tagSet.substring("readPreferenceTags=".length()).trim();
            }
            List<Tag> tags = new ArrayList<>();
            if (!tagSet.isEmpty()) {
                for (String pair : tagSet.split(",")) {
                    int pos = pair.indexOf(':');
                    if (pos <= 0) {
                        throw new IllegalArgumentException(
                                "The tag " + pair + " in readPreferenceTags must be written as key:value");
                    }
                    tags.add(new Tag(pair.substring(0, pos).trim(), pair.substring(pos + 1).trim()));
                }
            }
            answer.add(new TagSet(tags));
        }
        return answer;
    }

    private static List<MongoCompressor> createCompressors(String value) {
        List<MongoCompressor> answer = new ArrayList<>();
        for (String name : value.split(",")) {
            switch (name.trim().toLowerCase(Locale.ROOT)) {
                case "zlib" -> answer.add(MongoCompressor.createZlibCompressor());
                case "snappy" -> answer.add(MongoCompressor.createSnappyCompressor());
                case "zstd" -> answer.add(MongoCompressor.createZstdCompressor());
                default -> throw new IllegalArgumentException(
                        "Unsupported compressor " + name + " in compressors, use zlib, snappy or zstd");
            }
        }
        return answer;
    }

    /**
     * The client options set on this endpoint, which are applied only to a client the endpoint creates from hosts or
     * connectionUriString.
     */
    List<String> getClientOptionsSet() {
        List<String> answer = new ArrayList<>();
        addIfSet(answer, "replicaSet", replicaSet, null);
        addIfSet(answer, "serverSelectionTimeoutMS", serverSelectionTimeoutMS, DEFAULT_SERVER_SELECTION_TIMEOUT_MS);
        addIfSet(answer, "localThresholdMS", localThresholdMS, DEFAULT_LOCAL_THRESHOLD_MS);
        addIfSet(answer, "heartbeatFrequencyMS", heartbeatFrequencyMS, null);
        addIfSet(answer, "srvServiceName", srvServiceName, null);
        addIfSet(answer, "srvMaxHosts", srvMaxHosts, null);
        addIfSet(answer, "loadBalanced", loadBalanced, false);
        addIfSet(answer, "directConnection", directConnection, false);
        addIfSet(answer, "connectTimeoutMS", connectTimeoutMS, DEFAULT_CONNECT_TIMEOUT_MS);
        addIfSet(answer, "socketTimeoutMS", socketTimeoutMS, 0);
        addIfSet(answer, "maxIdleTimeMS", maxIdleTimeMS, 0);
        addIfSet(answer, "maxLifeTimeMS", maxLifeTimeMS, 0);
        addIfSet(answer, "minPoolSize", minPoolSize, 0);
        addIfSet(answer, "maxPoolSize", maxPoolSize, DEFAULT_MAX_POOL_SIZE);
        addIfSet(answer, "maxConnecting", maxConnecting, DEFAULT_MAX_CONNECTING);
        addIfSet(answer, "waitQueueTimeoutMS", waitQueueTimeoutMS, DEFAULT_WAIT_QUEUE_TIMEOUT_MS);
        if (isReadPreferenceSet()) {
            answer.add("readPreference");
        }
        addIfSet(answer, "appName", appName, null);
        addIfSet(answer, "compressors", compressors, null);
        addIfSet(answer, "zlibCompressionLevel", zlibCompressionLevel, null);
        addIfSet(answer, "retryWrites", retryWrites, true);
        addIfSet(answer, "retryReads", retryReads, true);
        return answer;
    }

    private static void addIfSet(List<String> answer, String name, Object value, Object defaultValue) {
        if (isSet(value, defaultValue)) {
            answer.add(name);
        }
    }

    private SSLContext createSslContext() {
        if (sslContextParameters == null) {
            return null;
        }
        try {
            return sslContextParameters.createSSLContext(getCamelContext());
        } catch (GeneralSecurityException | IOException e) {
            throw new CamelMongoDbException("Error creating SSLContext from SSLContextParameters", e);
        }
    }

    public String getConnectionBean() {
        return connectionBean;
    }

    /**
     * The name of the MongoClient bean to look up in the registry, used when neither hosts nor connectionUriString is
     * set.
     */
    public void setConnectionBean(String connectionBean) {
        this.connectionBean = connectionBean;
    }

    /**
     * The name of the collection. Required, except for the getDbStats and command operations.
     */
    public void setCollection(String collection) {
        this.collection = collection;
    }

    public String getCollection() {
        return collection;
    }

    /**
     * The indexes to create on the collection when the endpoint starts, as a JSON object that maps each field name to
     * its index type, such as 1 (ascending) or -1 (descending). Each field gets an index of its own.
     */
    public void setCollectionIndex(String collectionIndex) {
        this.collectionIndex = collectionIndex;
    }

    public String getCollectionIndex() {
        return collectionIndex;
    }

    /**
     * The operation the producer runs. The CamelMongoDbOperation header overrides it.
     */
    public void setOperation(String operation) throws CamelMongoDbException {
        try {
            this.operation = valueOf(operation);
        } catch (IllegalArgumentException e) {
            throw new CamelMongoDbException("Operation not supported", e);
        }
    }

    /**
     * The operation the producer runs. The CamelMongoDbOperation header overrides it.
     */
    public void setOperation(MongoDbOperation operation) {
        this.operation = operation;
    }

    public MongoDbOperation getOperation() {
        return operation;
    }

    /**
     * The name of the database.
     */
    public void setDatabase(String database) {
        this.database = database;
    }

    public String getDatabase() {
        return database;
    }

    /**
     * Whether the endpoint may use a collection that does not exist yet: MongoDB then creates it on the first write.
     * When false, the producer fails to start if the collection does not exist. The consumer always needs an existing
     * collection.
     */
    public void setCreateCollection(boolean createCollection) {
        this.createCollection = createCollection;
    }

    public boolean isCreateCollection() {
        return createCollection;
    }

    /**
     * The MongoClient the endpoint uses, instead of creating a client or looking one up.
     */
    public void setMongoConnection(MongoClient mongoConnection) {
        this.mongoConnection = mongoConnection;
    }

    public MongoClient getMongoConnection() {
        return mongoConnection;
    }

    /**
     * Whether the producer reads the database and the collection from the CamelMongoDbDatabase and
     * CamelMongoDbCollection headers, which then override the database and collection options. Off by default.
     */
    public void setDynamicity(boolean dynamicity) {
        this.dynamicity = dynamicity;
    }

    public boolean isDynamicity() {
        return dynamicity;
    }

    /**
     * Reserved for future use, when more consumer types are supported.
     *
     * @param  dbConsumerType        key of the consumer type
     * @throws CamelMongoDbException if the consumer type is not supported
     */
    public void setDbConsumerType(String dbConsumerType) throws CamelMongoDbException {
        try {
            this.dbConsumerType = MongoDbConsumerType.valueOf(dbConsumerType);
        } catch (IllegalArgumentException e) {
            throw new CamelMongoDbException("Consumer type not supported", e);
        }
    }

    public MongoDbConsumerType getDbConsumerType() {
        return dbConsumerType;
    }

    public String getConsumerType() {
        return consumerType;
    }

    /**
     * The type of the consumer: tailable (a tailable cursor on a capped collection) or changeStreams (a change stream
     * of the collection).
     */
    public void setConsumerType(String consumerType) {
        this.consumerType = consumerType;
    }

    public String getTailTrackDb() {
        return tailTrackDb;
    }

    /**
     * The database of the tail tracking collection. Defaults to the database of the endpoint.
     */
    public void setTailTrackDb(String tailTrackDb) {
        this.tailTrackDb = tailTrackDb;
    }

    public String getTailTrackCollection() {
        return tailTrackCollection;
    }

    /**
     * The collection that stores the tail tracking documents.
     */
    public void setTailTrackCollection(String tailTrackCollection) {
        this.tailTrackCollection = tailTrackCollection;
    }

    public String getTailTrackField() {
        return tailTrackField;
    }

    /**
     * The field of the tail tracking document that stores the last tracked value.
     */
    public void setTailTrackField(String tailTrackField) {
        this.tailTrackField = tailTrackField;
    }

    /**
     * Whether the tailable consumer stores the last value of tailTrackIncreasingField in the tail tracking collection,
     * so that after a restart it goes on after the last document it routed instead of from the start of the collection.
     */
    public void setPersistentTailTracking(boolean persistentTailTracking) {
        this.persistentTailTracking = persistentTailTracking;
    }

    public boolean isPersistentTailTracking() {
        return persistentTailTracking;
    }

    /**
     * The field of the documents whose value increases with each insert, such as a sequence number or a timestamp. The
     * tailable consumer keeps the value of the last document it routed, and opens a new cursor on the documents whose
     * field is greater than that value. It must be a top-level field of the document (dot notation is not supported).
     */
    public void setTailTrackIncreasingField(String tailTrackIncreasingField) {
        this.tailTrackIncreasingField = tailTrackIncreasingField;
    }

    public String getTailTrackIncreasingField() {
        return tailTrackIncreasingField;
    }

    public MongoDbTailTrackingConfig getTailTrackingConfig() {
        if (tailTrackingConfig == null) {
            tailTrackingConfig = new MongoDbTailTrackingConfig(
                    persistentTailTracking, tailTrackIncreasingField, tailTrackDb == null ? database : tailTrackDb,
                    tailTrackCollection,
                    tailTrackField, getPersistentId());
        }
        return tailTrackingConfig;
    }

    /**
     * The time to wait before the consumer opens a new cursor, after the server closed the previous one or opening it
     * failed. 0 opens the new cursor at once.
     */
    public void setCursorRegenerationDelay(long cursorRegenerationDelay) {
        this.cursorRegenerationDelay = cursorRegenerationDelay;
    }

    public long getCursorRegenerationDelay() {
        return cursorRegenerationDelay;
    }

    /**
     * The id of the tail tracking document of this consumer in the tail tracking collection. Set it when
     * persistentTailTracking is enabled, and give each consumer that shares the collection its own id.
     */
    public void setPersistentId(String persistentId) {
        this.persistentId = persistentId;
    }

    public String getPersistentId() {
        return persistentId;
    }

    public boolean isWriteResultAsHeader() {
        return writeResultAsHeader;
    }

    /**
     * For the insert, save, update and remove operations: keep the message body, and put the result of the operation in
     * the CamelMongoWriteResult header instead of the body.
     */
    public void setWriteResultAsHeader(boolean writeResultAsHeader) {
        this.writeResultAsHeader = writeResultAsHeader;
    }

    public MongoDbOutputType getOutputType() {
        return outputType;
    }

    /**
     * The type of the result of the findAll and aggregate operations: MongoIterable gives the iterable of the driver
     * (the query runs when the body is iterated), DocumentList (or no value) gives a List of the documents. Document
     * has no effect.
     */
    public void setOutputType(MongoDbOutputType outputType) {
        this.outputType = outputType;
    }

    public MongoDatabase getMongoDatabase() {
        return mongoDatabase;
    }

    public MongoCollection<Document> getMongoCollection() {
        return mongoCollection;
    }

    public String getStreamFilter() {
        return streamFilter;
    }

    /**
     * A JSON document with one aggregation pipeline stage, such as a $match, that the change stream applies to the
     * change events.
     */
    public void setStreamFilter(String streamFilter) {
        this.streamFilter = streamFilter;
    }

    public FullDocument getFullDocument() {
        return fullDocument;
    }

    /**
     * Whether the change events of updates contain the full document: default (no), updateLookup (the current version
     * of the document), whenAvailable (the document after the update, when the collection records it) or required (the
     * same, and an error when it is not available). The full document is the message body.
     */
    public void setFullDocument(FullDocument fullDocument) {
        this.fullDocument = fullDocument;
    }

    /**
     * The write concern of the producer: the acknowledgment it requests from MongoDB for write operations. ACKNOWLEDGED
     * uses the default write concern of the server. Possible values are ACKNOWLEDGED, W1, W2, W3, UNACKNOWLEDGED,
     * JOURNALED or MAJORITY. When it is not set, the write concern of the client is used, such as the w option of the
     * connectionUriString or the write concern of a MongoClient from the registry.
     */
    public void setWriteConcern(String writeConcern) {
        this.writeConcern = writeConcern;
    }

    public String getWriteConcern() {
        return this.writeConcern;
    }

    /**
     * The write concern set with the writeConcern option, or null when it is not set, so that the write concern of the
     * client is used.
     */
    public WriteConcern getWriteConcernBean() {
        if (ObjectHelper.isEmpty(getWriteConcern())) {
            return null;
        }
        WriteConcern writeConcernBean = WriteConcern.valueOf(getWriteConcern());
        if (writeConcernBean == null) {
            throw new IllegalArgumentException(String.format("Unknown WriteConcern configuration %s", getWriteConcern()));
        }
        return writeConcernBean;
    }

    /**
     * How the driver routes read operations to the members of a replica set: PRIMARY, PRIMARY_PREFERRED, SECONDARY,
     * SECONDARY_PREFERRED or NEAREST.
     */
    public void setReadPreference(String readPreference) {
        this.readPreference = readPreference;
    }

    public String getReadPreference() {
        return this.readPreference;
    }

    public ReadPreference getReadPreferenceBean() {
        if (readPreference == null) {
            return ReadPreference.primary();
        }
        return toReadPreference(readPreference);
    }

    /**
     * The read preference of a readPreference value: PRIMARY, PRIMARY_PREFERRED, SECONDARY, SECONDARY_PREFERRED,
     * NEAREST, or a driver name such as secondaryPreferred.
     *
     * @throws IllegalArgumentException if the value is unknown
     */
    static ReadPreference toReadPreference(String name) {
        // PRIMARY_PREFERRED and SECONDARY_PREFERRED are the documented values, the driver knows them without the
        // underscore (primaryPreferred, secondaryPreferred), case-insensitive
        return ReadPreference.valueOf(name.replace("_", ""));
    }

    public String getUsername() {
        return username;
    }

    /**
     * The username to authenticate with.
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password to authenticate with.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getHosts() {
        return hosts;
    }

    /**
     * Host address of mongodb server in [host]:[port] format. It's possible to also use more than one address, as a
     * comma separated list of hosts: [host1]:[port1],[host2]:[port2]. If this parameter is specified, the provided
     * connectionBean is ignored.
     */
    public void setHosts(String hosts) {
        this.hosts = hosts;
    }

    public String getAuthSource() {
        return authSource;
    }

    /**
     * The name of the database that holds the credentials of the user (the authentication database).
     */
    public void setAuthSource(String authSource) {
        this.authSource = authSource;
    }

    /**
     * How long, in milliseconds, the driver waits to find a suitable server for an operation before it throws an
     * exception.
     */
    public void setServerSelectionTimeoutMS(Integer serverSelectionTimeoutMS) {
        this.serverSelectionTimeoutMS = serverSelectionTimeoutMS;
    }

    public Integer getServerSelectionTimeoutMS() {
        return serverSelectionTimeoutMS;
    }

    /**
     * The size, in milliseconds, of the latency window for choosing among several suitable servers: only the servers
     * whose round-trip time is within this window of the fastest one are chosen.
     */
    public void setLocalThresholdMS(Integer localThresholdMS) {
        this.localThresholdMS = localThresholdMS;
    }

    public Integer getLocalThresholdMS() {
        return localThresholdMS;
    }

    /**
     * The interval, in milliseconds, between the checks of the state of each server of the deployment, counted from the
     * end of one check to the start of the next. The driver default is 10000 (10 seconds).
     */
    public void setHeartbeatFrequencyMS(Integer heartbeatFrequencyMS) {
        this.heartbeatFrequencyMS = heartbeatFrequencyMS;
    }

    public Integer getHeartbeatFrequencyMS() {
        return heartbeatFrequencyMS;
    }

    /**
     * The name of the replica set. The driver connects only to members of a replica set with this name, and discovers
     * the other members from the hosts given.
     */
    public void setReplicaSet(String replicaSet) {
        this.replicaSet = replicaSet;
    }

    public String getReplicaSet() {
        return replicaSet;
    }

    /**
     * Specifies that all communication with MongoDB instances should use TLS. Supersedes the ssl option. Applies to the
     * client the endpoint creates from hosts or connectionUriString. Default: false
     */
    public void setTls(boolean tls) {
        this.tls = tls;
    }

    public boolean isTls() {
        return tls;
    }

    /**
     * Specifies that the driver should allow invalid hostnames in the certificate for TLS connections. Supersedes
     * sslInvalidHostNameAllowed. Has the same effect as tlsInsecure by setting tlsAllowInvalidHostnames to true.
     * Default: false
     */
    public void setTlsAllowInvalidHostnames(boolean tlsAllowInvalidHostnames) {
        this.tlsAllowInvalidHostnames = tlsAllowInvalidHostnames;
    }

    public boolean isTlsAllowInvalidHostnames() {
        return tlsAllowInvalidHostnames;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * SSL configuration using a Camel SSLContextParameters object. When configured, TLS is automatically enabled on the
     * connection.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    /**
     * Specifies the maximum amount of time, in milliseconds, the Java driver waits for a connection to open before
     * timing out. A value of 0 instructs the driver to never time out while waiting for a connection to open. Default:
     * 10000 (10 seconds)
     */
    public void setConnectTimeoutMS(Integer connectTimeoutMS) {
        this.connectTimeoutMS = connectTimeoutMS;
    }

    public Integer getConnectTimeoutMS() {
        return connectTimeoutMS;
    }

    /**
     * The time, in milliseconds, the driver waits for a read from a socket before it times out. 0 means no timeout.
     */
    public void setSocketTimeoutMS(Integer socketTimeoutMS) {
        this.socketTimeoutMS = socketTimeoutMS;
    }

    public Integer getSocketTimeoutMS() {
        return socketTimeoutMS;
    }

    /**
     * The time, in milliseconds, a pooled connection may stay idle before the driver closes it. 0 means no limit.
     */
    public void setMaxIdleTimeMS(Integer maxIdleTimeMS) {
        this.maxIdleTimeMS = maxIdleTimeMS;
    }

    public Integer getMaxIdleTimeMS() {
        return maxIdleTimeMS;
    }

    /**
     * The time, in milliseconds, the driver may keep a pooled connection open before it closes it. 0 means no limit.
     */
    public void setMaxLifeTimeMS(Integer maxLifeTimeMS) {
        this.maxLifeTimeMS = maxLifeTimeMS;
    }

    public Integer getMaxLifeTimeMS() {
        return maxLifeTimeMS;
    }

    /**
     * The minimum number of connections the connection pool keeps open.
     */
    public void setMinPoolSize(Integer minPoolSize) {
        this.minPoolSize = minPoolSize;
    }

    public Integer getMinPoolSize() {
        return minPoolSize;
    }

    /**
     * The maximum number of connections of the connection pool.
     */
    public void setMaxPoolSize(Integer maxPoolSize) {
        this.maxPoolSize = maxPoolSize;
    }

    public Integer getMaxPoolSize() {
        return maxPoolSize;
    }

    /**
     * The maximum number of connections the connection pool may be opening at the same time.
     */
    public void setMaxConnecting(Integer maxConnecting) {
        this.maxConnecting = maxConnecting;
    }

    public Integer getMaxConnecting() {
        return maxConnecting;
    }

    /**
     * The time, in milliseconds, a thread waits for a connection of the pool to become available.
     */
    public void setWaitQueueTimeoutMS(Integer waitQueueTimeoutMS) {
        this.waitQueueTimeoutMS = waitQueueTimeoutMS;
    }

    public Integer getWaitQueueTimeoutMS() {
        return waitQueueTimeoutMS;
    }

    /**
     * A representation of a tag set as a comma-separated list of colon-separated key-value pairs, e.g. dc:ny,rack:1.
     * Spaces are stripped from the beginning and end of all keys and values. To specify a list of tag sets, separate
     * them with semicolons, e.g. dc:ny,rack:1;dc:ny; (the form
     * dc:ny,rack:1;readPreferenceTags=dc:ny;readPreferenceTags= of a connection string is accepted too). Note the empty
     * tag set at the end, which means match any secondary as a last resort. Order matters when using multiple tag sets.
     * The tag sets need a readPreference other than PRIMARY.
     */
    public void setReadPreferenceTags(String readPreferenceTags) {
        this.readPreferenceTags = readPreferenceTags;
    }

    public String getReadPreferenceTags() {
        return readPreferenceTags;
    }

    /**
     * How stale, in seconds, a secondary may be before the driver stops reading from it. The minimum is 90 seconds, or
     * the heartbeat frequency plus 10 seconds if that is greater. -1 means no staleness check. Needs a readPreference
     * other than PRIMARY.
     */
    public void setMaxStalenessSeconds(Integer maxStalenessSeconds) {
        this.maxStalenessSeconds = maxStalenessSeconds;
    }

    public Integer getMaxStalenessSeconds() {
        return maxStalenessSeconds;
    }

    /**
     * The name of the application, which the driver sends to the server, where it shows in the server logs, the slow
     * query logs and the profile collection.
     */
    public void setAppName(String appName) {
        this.appName = appName;
    }

    public String getAppName() {
        return appName;
    }

    /**
     * The compression algorithms the driver offers the server for the messages between them, as a comma-separated list
     * in order of preference: zlib, snappy or zstd. snappy and zstd need the snappy-java and zstd-jni libraries.
     */
    public void setCompressors(String compressors) {
        this.compressors = compressors;
    }

    public String getCompressors() {
        return compressors;
    }

    /**
     * The zlib compression level, from -1 to 9: lower values compress faster, higher values compress smaller, -1 is the
     * default level of zlib. Only used when zlib is one of the compressors.
     */
    public void setZlibCompressionLevel(Integer zlibCompressionLevel) {
        this.zlibCompressionLevel = zlibCompressionLevel;
    }

    public Integer getZlibCompressionLevel() {
        return zlibCompressionLevel;
    }

    /**
     * The service name of the SRV DNS records the driver looks up to find the hosts. Only used with a mongodb+srv
     * connection string.
     */
    public void setSrvServiceName(String srvServiceName) {
        this.srvServiceName = srvServiceName;
    }

    public String getSrvServiceName() {
        return srvServiceName;
    }

    /**
     * The maximum number of hosts from the SRV DNS records the driver connects to. 0 means no limit. Only used with a
     * mongodb+srv connection string.
     */
    public void setSrvMaxHosts(Integer srvMaxHosts) {
        this.srvMaxHosts = srvMaxHosts;
    }

    public Integer getSrvMaxHosts() {
        return srvMaxHosts;
    }

    /**
     * Specifies that the driver must retry supported write operations if they fail due to a network error. Default:
     * true
     */
    public void setRetryWrites(boolean retryWrites) {
        this.retryWrites = retryWrites;
    }

    public boolean isRetryWrites() {
        return retryWrites;
    }

    /**
     * Specifies that the driver must retry supported read operations if they fail due to a network error. Default: true
     */
    public void setRetryReads(boolean retryReads) {
        this.retryReads = retryReads;
    }

    public boolean isRetryReads() {
        return retryReads;
    }

    /**
     * Whether the driver connects directly to the single host given, instead of discovering the members of the replica
     * set or sharded cluster. Cannot be used with several hosts.
     */
    public void setDirectConnection(boolean directConnection) {
        this.directConnection = directConnection;
    }

    public boolean isDirectConnection() {
        return directConnection;
    }

    /**
     * Whether the driver connects to MongoDB through a load balancer, given as the single host. Takes precedence over
     * directConnection.
     */
    public void setLoadBalanced(boolean loadBalanced) {
        this.loadBalanced = loadBalanced;
    }

    public boolean isLoadBalanced() {
        return loadBalanced;
    }

    /**
     * The state repository where the change streams consumer stores the resume token of the last change it routed
     * (under the key routeId/collection), to resume after it when it starts again.
     */
    public void setChangeStreamTokenRepository(StateRepository<String, String> changeStreamTokenRepository) {
        this.changeStreamTokenRepository = changeStreamTokenRepository;
    }

    public StateRepository<String, String> getChangeStreamTokenRepository() {
        return changeStreamTokenRepository;
    }

    /**
     * A resume token of the change stream, as JSON text, that the change streams consumer resumes after when it starts.
     * When changeStreamTokenRepository holds a token, the consumer resumes after that token instead, so this one is the
     * starting point until a token has been stored.
     */
    public void setChangeStreamToken(String changeStreamToken) {
        this.changeStreamToken = changeStreamToken;
    }

    public String getChangeStreamToken() {
        return changeStreamToken;
    }

    /**
     * The whole MongoDB connection string of the endpoint. When set, the endpoint creates its client from it, instead
     * of using the client of the component or the connectionBean.
     */
    public void setConnectionUriString(String connectionUriString) {
        this.connectionUriString = connectionUriString;
    }

    public String getConnectionUriString() {
        return connectionUriString;
    }

}
