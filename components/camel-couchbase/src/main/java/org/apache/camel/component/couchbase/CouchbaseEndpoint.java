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
package org.apache.camel.component.couchbase;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

import com.couchbase.client.java.Bucket;
import com.couchbase.client.java.Cluster;
import com.couchbase.client.java.ClusterOptions;
import com.couchbase.client.java.codec.DefaultJsonSerializer;
import com.couchbase.client.java.env.ClusterEnvironment;
import org.apache.camel.CamelException;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.ScheduledPollEndpoint;

import static org.apache.camel.component.couchbase.CouchbaseConstants.COUCHBASE_PUT;
import static org.apache.camel.component.couchbase.CouchbaseConstants.COUCHBASE_URI_ERROR;
import static org.apache.camel.component.couchbase.CouchbaseConstants.DEFAULT_CONNECT_TIMEOUT;
import static org.apache.camel.component.couchbase.CouchbaseConstants.DEFAULT_CONSUME_PROCESSED_STRATEGY;
import static org.apache.camel.component.couchbase.CouchbaseConstants.DEFAULT_COUCHBASE_PORT;
import static org.apache.camel.component.couchbase.CouchbaseConstants.DEFAULT_DESIGN_DOCUMENT_NAME;
import static org.apache.camel.component.couchbase.CouchbaseConstants.DEFAULT_PAUSE_BETWEEN_RETRIES;
import static org.apache.camel.component.couchbase.CouchbaseConstants.DEFAULT_PRODUCER_RETRIES;
import static org.apache.camel.component.couchbase.CouchbaseConstants.DEFAULT_QUERY_TIMEOUT;
import static org.apache.camel.component.couchbase.CouchbaseConstants.DEFAULT_VIEWNAME;

/**
 * Poll documents from a Couchbase bucket with SQL++ (N1QL) or view queries, and store, get or remove documents by id.
 */
@UriEndpoint(firstVersion = "2.19.0", scheme = "couchbase", title = "Couchbase", syntax = "couchbase:protocol://hostname:port",
             category = { Category.DATABASE }, headersClass = CouchbaseConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.POJO, javaType = "com.couchbase.client.java.kv.GetResult",
                                   byOption = {
                                           @BodyType.When(option = "fullDocument", value = "false", carriers = Carrier.TEXT,
                                                          javaType = "java.lang.String"),
                                           @BodyType.When(option = "useView", value = "true",
                                                          carriers = {
                                                                  Carrier.POJO, Carrier.TEXT, Carrier.VALUE, Carrier.MAP,
                                                                  Carrier.LIST }) },
                                   description = "One message per document the query finds, read by its id (the"
                                                 + " CamelCouchbaseId header) as the GetResult of the Couchbase SDK:"
                                                 + " contentAsObject() gives the JSON document. With fullDocument=false the row"
                                                 + " of the SQL++ query as JSON text, or with useView=true the value the view"
                                                 + " emits. A row of a reduce view has no id: its value is the body, also with"
                                                 + " fullDocument=true"),
           producerIn = @BodyType(value = {
                   Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.MAP, Carrier.LIST, Carrier.POJO },
                                  dependsOn = "operation",
                                  description = "The document that CCB_PUT, the default, stores: text or bytes that hold a"
                                                + " JSON object or array as that JSON document, other text as a JSON string,"
                                                + " other bytes as a binary document, and a stream is read as bytes. A Map, a"
                                                + " List or a POJO becomes JSON. No body fails. CCB_GET and CCB_DEL do not use"
                                                + " the body: the id is the CamelCouchbaseId header, else the key option"),
           producerOut = @BodyType(value = Carrier.VALUE, javaType = "java.lang.Boolean", dependsOn = "operation",
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "CCB_GET", carriers = Carrier.POJO,
                                                          javaType = "com.couchbase.client.java.kv.GetResult"),
                                           @BodyType.When(option = "operation", value = "CCB_DEL", carriers = Carrier.TEXT,
                                                          javaType = "java.lang.String") },
                                   description = "true for CCB_PUT, the default; the GetResult of the Couchbase SDK for"
                                                 + " CCB_GET, and the MutationResult as text for CCB_DEL. The CamelCouchbaseId"
                                                 + " header stays on the message"))
public class CouchbaseEndpoint extends ScheduledPollEndpoint implements EndpointServiceLocation {

    private static final String CONSUME_PROCESSED_STRATEGY_DELETE = "delete";
    private static final List<String> CONSUME_PROCESSED_STRATEGIES
            = List.of(DEFAULT_CONSUME_PROCESSED_STRATEGY, CONSUME_PROCESSED_STRATEGY_DELETE, "filter");

    @UriPath(description = "The scheme of the endpoint address, needed to parse it. A secure scheme (couchbases or"
                           + " https) makes the SDK connect to the cluster with TLS; a plain scheme (couchbase or http)"
                           + " connects without TLS. The hostname and the additionalHosts are used with the SDK default"
                           + " ports; the port in the address is not used for the connection. Not used when"
                           + " connectionString is set")
    @Metadata(required = true)
    private String protocol;
    @UriPath(description = "The host name of a node of the Couchbase cluster, which the SDK bootstraps the connection"
                           + " from, together with the additionalHosts. Not used when connectionString is set")
    @Metadata(required = true)
    private String hostname;
    @UriPath(defaultValue = "8091",
             description = "The port in the endpoint address. The connection to the cluster does not use it: the SDK"
                           + " connects to the hostname with its default ports (11210 for key-value operations). Set"
                           + " connectionString to connect to other ports")
    private int port;

    @UriParam(endpointIdentity = true, description = "The name of the bucket that holds the documents")
    @Metadata(required = true)
    private String bucket;

    @UriParam(description = "The name of the collection, in the scope option, that holds the documents. When not set,"
                            + " the default collection of the bucket is used")
    private String collection;

    @UriParam(description = "The name of the scope of the collection option. When not set, the default scope. The"
                            + " consumer also runs its SQL++ queries on this scope. When scope is set, collection must"
                            + " be set too for the producer, and for the consumer when it reads (fullDocument=true) or"
                            + " removes (consumerProcessedStrategy=delete) documents: it fails to start otherwise")
    private String scope;

    @UriParam(description = "The id of the document the producer puts, gets or deletes, when the message has no"
                            + " CamelCouchbaseId header")
    private String key;

    // Authentication
    @UriParam(label = "security", security = "secret",
              description = "The name of the Couchbase user that the SDK authenticates as. The connection fails when it"
                            + " is not set")
    private String username;
    @UriParam(label = "security", security = "secret",
              description = "The password of the Couchbase user. The connection fails when it is not set")
    private String password;

    @UriParam(label = "advanced",
              description = "More host names of nodes of the cluster to bootstrap the connection from, separated by"
                            + " commas. Not used when connectionString is set")
    private String additionalHosts;

    @UriParam(label = "advanced",
              description = "The connection string of the Couchbase SDK, such as couchbase://host1,host2 or"
                            + " couchbases://host for TLS, with a port when the key-value port is not 11210. When set,"
                            + " it is used instead of the hostname, port and additionalHosts options")
    private String connectionString;

    // Persistence and replication parameters
    @UriParam(label = "producer", defaultValue = "0",
              description = "On how many nodes CCB_PUT waits for the document to be persisted to disk before it returns"
                            + " (the observe based durability of the SDK): 0 does not wait, 1 waits for the active node,"
                            + " and 2 to 4 for that many nodes, the active node and replicas. Other values fail when the"
                            + " producer is created, and the SDK fails the upsert when the bucket has fewer replicas"
                            + " configured. CCB_DEL does not use it")
    private int persistTo;

    @UriParam(label = "producer", defaultValue = "0",
              description = "To how many replicas CCB_PUT waits for the document to be replicated (in memory) before it"
                            + " returns (the observe based durability of the SDK): 0 does not wait, 1 to 3 waits for"
                            + " that many replicas. Other values fail when the producer is created, and the SDK fails"
                            + " the upsert when the bucket has fewer replicas configured. CCB_DEL does not use it")
    private int replicateTo;

    // Producer parameters
    @UriParam(label = "producer", defaultValue = COUCHBASE_PUT, enums = "CCB_PUT,CCB_GET,CCB_DEL",
              description = "The operation to do: CCB_PUT stores the message body as the document (upsert), CCB_GET"
                            + " reads the document and CCB_DEL removes it")
    private String operation = COUCHBASE_PUT;
    @UriParam(label = "producer", defaultValue = "false",
              description = "If true, the producer ignores the CamelCouchbaseId header and the key option, and uses a"
                            + " number as the document id, for every operation: startingIdForInsertsFrom for the first"
                            + " message, and one more for each next message. The counter is kept in memory, so it starts"
                            + " again from startingIdForInsertsFrom when the producer is created again")
    private boolean autoStartIdForInserts;
    @UriParam(label = "producer", defaultValue = "2",
              description = "Not a number of tries: producerRetryAttempts times producerRetryPause is the timeout of"
                            + " CCB_PUT and CCB_DEL (and of the remove of the consumer), or queryTimeout when that is"
                            + " longer. Within this timeout the SDK retries a failed operation that it considers"
                            + " retryable, with producerRetryPause between two tries")
    private int producerRetryAttempts = DEFAULT_PRODUCER_RETRIES;
    @UriParam(label = "producer", defaultValue = "5000",
              description = "The delay in milliseconds between two tries of a producer operation that failed with an"
                            + " error the SDK retries. The operation is not tried again after its timeout: queryTimeout"
                            + " for CCB_GET, and the one of producerRetryAttempts for CCB_PUT and CCB_DEL")
    private int producerRetryPause = DEFAULT_PAUSE_BETWEEN_RETRIES;

    @UriParam(label = "producer",
              description = "The document id of the first message with autoStartIdForInserts=true: each next message"
                            + " gets this number plus one. Not used otherwise")
    private long startingIdForInsertsFrom;

    // SQL++ query
    @UriParam(label = "consumer", defaultValue = "false",
              description = "If true, the consumer polls with the view query of designDocumentName and viewName"
                            + " (MapReduce views are deprecated by Couchbase). If false, it polls with a SQL++ query."
                            + " Not used when statement is set")
    private boolean useView;
    @UriParam(label = "consumer",
              description = "The SQL++ (N1QL) query the consumer polls with, instead of a view query or the query it"
                            + " builds from the options. Each row must hold the document id as __id (SELECT META().id"
                            + " AS __id, ...): a row without it is skipped. The query runs on the scope (the default"
                            + " scope when the scope option is not set), with request_plus scan consistency, so a single"
                            + " name in FROM is a collection of that scope; use bucket.scope.collection for another one."
                            + " Example: SELECT META().id AS __id, * FROM _default WHERE type = 'order' LIMIT 100. When"
                            + " not set and useView is false, the query is built from the collection, limit, skip,"
                            + " descending, rangeStartKey and rangeEndKey options")
    private String statement;

    // View control
    @Metadata(deprecationNote = "Use SQL++ queries, such as with the statement option, instead.")
    @UriParam(label = "consumer", defaultValue = DEFAULT_DESIGN_DOCUMENT_NAME,
              description = "The name of the design document that holds the view, with useView=true. Deprecated: use"
                            + " SQL++ queries, such as with the statement option, instead")
    @Deprecated
    private String designDocumentName = DEFAULT_DESIGN_DOCUMENT_NAME;
    @Metadata(deprecationNote = "Use SQL++ queries, such as with the statement option, instead.")
    @UriParam(label = "consumer", defaultValue = DEFAULT_VIEWNAME,
              description = "The name of the view in the design document, with useView=true. Deprecated: use SQL++"
                            + " queries, such as with the statement option, instead")
    @Deprecated
    private String viewName = DEFAULT_VIEWNAME;
    @UriParam(label = "consumer", defaultValue = "-1",
              description = "The most rows the built SQL++ query (LIMIT) or the view query returns in a poll; 0 or less"
                            + " means no limit. Not used when statement is set")
    private int limit = -1;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "If true, the built SQL++ query orders the documents by id in descending order (ORDER BY"
                            + " META().id DESC), and the view query returns its rows in descending key order. If false,"
                            + " the SQL++ query has no ORDER BY and the view query returns ascending order. Not used"
                            + " when statement is set")
    private boolean descending;
    @UriParam(label = "consumer", defaultValue = "-1",
              description = "How many rows the built SQL++ query (OFFSET) or the view query skips; 0 or less skips"
                            + " none. Not used when statement is set")
    private int skip = -1;
    @UriParam(label = "consumer",
              description = "The lowest document id the built SQL++ query returns (META().id >= value). With"
                            + " useView=true the start key of the view query, which is used only together with"
                            + " rangeEndKey. Not used when statement is set")
    private String rangeStartKey;
    @UriParam(label = "consumer",
              description = "The highest document id the built SQL++ query returns (META().id <= value). With"
                            + " useView=true the end key of the view query, which is used only together with"
                            + " rangeStartKey. Not used when statement is set")
    private String rangeEndKey = "";
    @UriParam(label = "consumer", defaultValue = "true",
              description = "If true, the consumer reads each document the query finds by its id, and the message body"
                            + " is the GetResult of the SDK. If false, no document is read: the body is the row of the"
                            + " SQL++ query as JSON text, or the value the view emits. A row of a reduce view has no id,"
                            + " so its value is the body in both cases")
    private boolean fullDocument = true;
    @UriParam(label = "consumer", defaultValue = "5000",
              description = "The delay in milliseconds between two tries when the consumer reads a document"
                            + " (fullDocument=true) or removes one (consumerProcessedStrategy=delete) and the SDK"
                            + " retries the failure. The read is not tried again after queryTimeout, the remove after"
                            + " the timeout of producerRetryAttempts")
    private int consumerRetryPause = DEFAULT_PAUSE_BETWEEN_RETRIES;

    // Consumer strategy
    @UriParam(label = "consumer", defaultValue = DEFAULT_CONSUME_PROCESSED_STRATEGY, enums = "none,delete,filter",
              description = "What the consumer does with a document after its message is processed: delete removes it"
                            + " from the collection when the exchange completes (a failed exchange keeps it for the next"
                            + " poll); none leaves it in place, so the next poll reads it again. filter does not filter"
                            + " anything: it behaves as none. The value is not case sensitive; another value fails when"
                            + " the consumer is created")
    private String consumerProcessedStrategy = DEFAULT_CONSUME_PROCESSED_STRATEGY;

    // Connection fine tuning parameters
    @UriParam(label = "advanced", defaultValue = "0", javaType = "java.time.Duration",
              description = "The timeout in milliseconds of the SQL++ queries and the view queries of the consumer. 0 or"
                            + " not set means the SDK default (75 seconds); a negative value fails at startup. It is also"
                            + " the timeout of CCB_GET and of the read of a document by the consumer, 2500 milliseconds"
                            + " when 0, and the shortest timeout of CCB_PUT, CCB_DEL and the remove of the consumer (see"
                            + " producerRetryAttempts)")
    private long queryTimeout;

    // Connection fine tuning parameters
    @UriParam(label = "advanced", defaultValue = "30000", javaType = "java.time.Duration",
              description = "The connect timeout of the SDK in milliseconds: how long it waits to connect to a node and"
                            + " to open the bucket")
    private long connectTimeout = DEFAULT_CONNECT_TIMEOUT;

    /**
     * Guards the lazily created {@link #cluster}, so that a producer and a consumer starting concurrently on the same
     * endpoint share one connection instead of racing to open two.
     */
    private final Lock clusterLock = new ReentrantLock();
    private Cluster cluster;
    private ClusterEnvironment clusterEnvironment;

    public CouchbaseEndpoint() {
    }

    public CouchbaseEndpoint(String uri, String remaining, CouchbaseComponent component) throws URISyntaxException {
        super(uri, component);
        URI remainingUri = new URI(remaining);

        protocol = remainingUri.getScheme();
        if (protocol == null) {
            throw new IllegalArgumentException(COUCHBASE_URI_ERROR);
        }

        port = remainingUri.getPort() == -1 ? DEFAULT_COUCHBASE_PORT : remainingUri.getPort();

        hostname = remainingUri.getHost();
        if (hostname == null) {
            throw new IllegalArgumentException(COUCHBASE_URI_ERROR);
        }
    }

    public CouchbaseEndpoint(String endpointUri, CouchbaseComponent component) {
        super(endpointUri, component);
    }

    @Override
    public String getServiceUrl() {
        return protocol + ":" + hostname + ":" + port;
    }

    @Override
    public String getServiceProtocol() {
        return protocol;
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (username != null) {
            return Map.of("username", username);
        }
        return null;
    }

    @Override
    public Producer createProducer() throws Exception {
        checkQueryTimeout();
        // the producer only does key-value operations, which need the collection of the scope
        checkCollectionWithScope("the producer");
        return new CouchbaseProducer(this, createClient(), persistTo, replicateTo);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        checkQueryTimeout();
        checkConsumerProcessedStrategy();
        // the consumer reads (fullDocument) and removes (delete) documents by id in the collection. A consumer that
        // does neither only runs its query on the scope, which works without a collection
        if (fullDocument || CONSUME_PROCESSED_STRATEGY_DELETE.equalsIgnoreCase(consumerProcessedStrategy)) {
            checkCollectionWithScope("the consumer with fullDocument=true or consumerProcessedStrategy=delete");
        }
        CouchbaseConsumer consumer = new CouchbaseConsumer(this, createClient(), processor);
        setPollStrategy(consumer.getPollStrategy());
        configureConsumer(consumer);
        return consumer;
    }

    /**
     * Fails when queryTimeout is negative: 0 means the SDK default, and a negative timeout is not valid.
     */
    void checkQueryTimeout() {
        if (queryTimeout < 0) {
            throw new IllegalArgumentException(
                    "queryTimeout must not be negative (queryTimeout=" + queryTimeout + "): use 0 for the SDK default");
        }
    }

    /**
     * Fails when consumerProcessedStrategy is not one of none, delete and filter (in any case): an unknown value used
     * to behave as none without a word.
     */
    void checkConsumerProcessedStrategy() {
        for (String allowed : CONSUME_PROCESSED_STRATEGIES) {
            if (allowed.equalsIgnoreCase(consumerProcessedStrategy)) {
                return;
            }
        }
        throw new IllegalArgumentException(
                "Unknown consumerProcessedStrategy " + consumerProcessedStrategy + ": use one of "
                                           + String.join(", ", CONSUME_PROCESSED_STRATEGIES));
    }

    /**
     * Fails when the scope option is set without the collection option: the key-value operations would then use the
     * default collection of the bucket, which is not in that scope.
     */
    void checkCollectionWithScope(String user) {
        if (scope != null && !scope.isEmpty() && (collection == null || collection.isEmpty())) {
            throw new IllegalArgumentException(
                    "collection must be set when scope is set (scope=" + scope + "): " + user
                                               + " reads and writes documents in a collection, and without the collection"
                                               + " option it would use the default collection of the bucket, which is not"
                                               + " in that scope");
        }
    }

    public String getProtocol() {
        return protocol;
    }

    /**
     * The scheme of the endpoint address, needed to parse it. A secure scheme (couchbases or https) makes the SDK
     * connect to the cluster with TLS; a plain scheme (couchbase or http) connects without TLS. The hostname and the
     * additionalHosts are used with the SDK default ports; the port in the address is not used for the connection. Not
     * used when connectionString is set
     */
    public void setProtocol(String protocol) {
        this.protocol = protocol;
    }

    public String getBucket() {
        return bucket;
    }

    /**
     * The name of the bucket that holds the documents
     */
    public void setBucket(String bucket) {
        this.bucket = bucket;
    }

    public String getHostname() {
        return hostname;
    }

    /**
     * The host name of a node of the Couchbase cluster, which the SDK bootstraps the connection from, together with the
     * additionalHosts. Not used when connectionString is set
     */
    public void setHostname(String hostname) {
        this.hostname = hostname;
    }

    public int getPort() {
        return port;
    }

    /**
     * The port in the endpoint address. The connection to the cluster does not use it: the SDK connects to the hostname
     * with its default ports (11210 for key-value operations). Set connectionString to connect to other ports
     */
    public void setPort(int port) {
        this.port = port;
    }

    public String getCollection() {
        return this.collection;
    }

    /**
     * The name of the collection, in the scope option, that holds the documents. When not set, the default collection
     * of the bucket is used
     */
    public void setCollection(String collection) {
        this.collection = collection;
    }

    public String getScope() {
        return this.scope;
    }

    /**
     * The name of the scope of the collection option. When not set, the default scope. The consumer also runs its SQL++
     * queries on this scope. When scope is set, collection must be set too for the producer, and for the consumer when
     * it reads (fullDocument=true) or removes (consumerProcessedStrategy=delete) documents: it fails to start otherwise
     */
    public void setScope(String scope) {
        this.scope = scope;
    }

    public String getKey() {
        return key;
    }

    /**
     * The id of the document the producer puts, gets or deletes, when the message has no CamelCouchbaseId header
     */
    public void setKey(String key) {
        this.key = key;
    }

    public String getUsername() {
        return username;
    }

    /**
     * The name of the Couchbase user that the SDK authenticates as. The connection fails when it is not set
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password of the Couchbase user. The connection fails when it is not set
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getAdditionalHosts() {
        return additionalHosts;
    }

    /**
     * More host names of nodes of the cluster to bootstrap the connection from, separated by commas. Not used when
     * connectionString is set
     */
    public void setAdditionalHosts(String additionalHosts) {
        this.additionalHosts = additionalHosts;
    }

    public String getConnectionString() {
        return connectionString;
    }

    /**
     * The connection string of the Couchbase SDK, such as couchbase://host1,host2 or couchbases://host for TLS, with a
     * port when the key-value port is not 11210. When set, it is used instead of the hostname, port and additionalHosts
     * options
     */
    public void setConnectionString(String connectionString) {
        this.connectionString = connectionString;
    }

    public int getPersistTo() {
        return persistTo;
    }

    /**
     * On how many nodes CCB_PUT waits for the document to be persisted to disk before it returns (the observe based
     * durability of the SDK): 0 does not wait, 1 waits for the active node, and 2 to 4 for that many nodes, the active
     * node and replicas. Other values fail when the producer is created, and the SDK fails the upsert when the bucket
     * has fewer replicas configured. CCB_DEL does not use it
     */
    public void setPersistTo(int persistTo) {
        this.persistTo = persistTo;
    }

    public int getReplicateTo() {
        return replicateTo;
    }

    /**
     * To how many replicas CCB_PUT waits for the document to be replicated (in memory) before it returns (the observe
     * based durability of the SDK): 0 does not wait, 1 to 3 waits for that many replicas. Other values fail when the
     * producer is created, and the SDK fails the upsert when the bucket has fewer replicas configured. CCB_DEL does not
     * use it
     */
    public void setReplicateTo(int replicateTo) {
        this.replicateTo = replicateTo;
    }

    public String getOperation() {
        return operation;
    }

    /**
     * The operation to do: CCB_PUT stores the message body as the document (upsert), CCB_GET reads the document and
     * CCB_DEL removes it
     */
    public void setOperation(String operation) {
        this.operation = operation;
    }

    public boolean isAutoStartIdForInserts() {
        return autoStartIdForInserts;
    }

    /**
     * If true, the producer ignores the CamelCouchbaseId header and the key option, and uses a number as the document
     * id, for every operation: startingIdForInsertsFrom for the first message, and one more for each next message. The
     * counter is kept in memory, so it starts again from startingIdForInsertsFrom when the producer is created again
     */
    public void setAutoStartIdForInserts(boolean autoStartIdForInserts) {
        this.autoStartIdForInserts = autoStartIdForInserts;
    }

    public long getStartingIdForInsertsFrom() {
        return startingIdForInsertsFrom;
    }

    /**
     * The document id of the first message with autoStartIdForInserts=true: each next message gets this number plus
     * one. Not used otherwise
     */
    public void setStartingIdForInsertsFrom(long startingIdForInsertsFrom) {
        this.startingIdForInsertsFrom = startingIdForInsertsFrom;
    }

    public int getProducerRetryAttempts() {
        return producerRetryAttempts;
    }

    /**
     * Not a number of tries: producerRetryAttempts times producerRetryPause is the timeout of CCB_PUT and CCB_DEL (and
     * of the remove of the consumer), or queryTimeout when that is longer. Within this timeout the SDK retries a failed
     * operation that it considers retryable, with producerRetryPause between two tries
     */
    public void setProducerRetryAttempts(int producerRetryAttempts) {
        this.producerRetryAttempts = producerRetryAttempts;
    }

    public int getProducerRetryPause() {
        return producerRetryPause;
    }

    /**
     * The delay in milliseconds between two tries of a producer operation that failed with an error the SDK retries.
     * The operation is not tried again after its timeout: queryTimeout for CCB_GET, and the one of
     * producerRetryAttempts for CCB_PUT and CCB_DEL
     */
    public void setProducerRetryPause(int producerRetryPause) {
        this.producerRetryPause = producerRetryPause;
    }

    public int getConsumerRetryPause() {
        return consumerRetryPause;
    }

    /**
     * The delay in milliseconds between two tries when the consumer reads a document (fullDocument=true) or removes one
     * (consumerProcessedStrategy=delete) and the SDK retries the failure. The read is not tried again after
     * queryTimeout, the remove after the timeout of producerRetryAttempts
     */
    public void setConsumerRetryPause(int consumerRetryPause) {
        this.consumerRetryPause = consumerRetryPause;
    }

    public String getStatement() {
        return statement;
    }

    /**
     * The SQL++ (N1QL) query the consumer polls with, instead of a view query or the query it builds from the options.
     * Each row must hold the document id as __id (SELECT META().id AS __id, ...): a row without it is skipped. The
     * query runs on the scope (the default scope when the scope option is not set), with request_plus scan consistency,
     * so a single name in FROM is a collection of that scope; use bucket.scope.collection for another one. Example:
     * SELECT META().id AS __id, * FROM _default WHERE type = 'order' LIMIT 100. When not set and useView is false, the
     * query is built from the collection, limit, skip, descending, rangeStartKey and rangeEndKey options
     */
    public void setStatement(String statement) {
        this.statement = statement;
    }

    public boolean isUseView() {
        return useView;
    }

    /**
     * If true, the consumer polls with the view query of designDocumentName and viewName (MapReduce views are
     * deprecated by Couchbase). If false, it polls with a SQL++ query. Not used when statement is set
     */
    public void setUseView(boolean useView) {
        this.useView = useView;
    }

    /**
     * Builds a SQL++ query from the endpoint options.
     */
    String buildSqlQuery() {
        StringBuilder sb = new StringBuilder("SELECT META().id AS __id, * FROM ");
        // The query runs on the scope, where a single name is a collection of that scope. Without the collection
        // option the consumer reads the default collection of the bucket, so the query names that one in full: the
        // bucket name alone would be read as a collection of the scope, which does not exist. The alias keeps
        // the bucket name as the key of the document in the row, as FROM `bucket` gave
        if (collection != null && !collection.isEmpty()) {
            sb.append('`').append(collection).append('`');
        } else {
            sb.append('`').append(bucket).append("`.`_default`.`_default` AS `").append(bucket).append('`');
        }

        // WHERE clause from range keys
        String startKey = rangeStartKey;
        String endKey = rangeEndKey;
        boolean hasStart = startKey != null && !startKey.isEmpty();
        boolean hasEnd = endKey != null && !endKey.isEmpty();
        if (hasStart || hasEnd) {
            sb.append(" WHERE ");
            if (hasStart && hasEnd) {
                sb.append("META().id >= ").append(stringLiteral(startKey)).append(" AND META().id <= ")
                        .append(stringLiteral(endKey));
            } else if (hasStart) {
                sb.append("META().id >= ").append(stringLiteral(startKey));
            } else {
                sb.append("META().id <= ").append(stringLiteral(endKey));
            }
        }

        // ORDER BY
        if (descending) {
            sb.append(" ORDER BY META().id DESC");
        }

        // LIMIT
        if (limit > 0) {
            sb.append(" LIMIT ").append(limit);
        }

        // OFFSET
        if (skip > 0) {
            sb.append(" OFFSET ").append(skip);
        }

        return sb.toString();
    }

    /**
     * The value as a SQL++ string literal in single quotes, with a backslash before each backslash and single quote in
     * it, so that a document id such as {@code O'Brien} keeps the query valid.
     */
    static String stringLiteral(String value) {
        StringBuilder sb = new StringBuilder(value.length() + 2).append('\'');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' || c == '\'') {
                sb.append('\\');
            }
            sb.append(c);
        }
        return sb.append('\'').toString();
    }

    @Deprecated
    public String getDesignDocumentName() {
        return designDocumentName;
    }

    /**
     * The name of the design document that holds the view, with useView=true. Deprecated: use SQL++ queries, such as
     * with the statement option, instead
     *
     * @deprecated Use {@link #setStatement(String)} with SQL++ queries instead.
     */
    @Deprecated
    public void setDesignDocumentName(String designDocumentName) {
        this.designDocumentName = designDocumentName;
    }

    @Deprecated
    public String getViewName() {
        return viewName;
    }

    /**
     * The name of the view in the design document, with useView=true. Deprecated: use SQL++ queries, such as with the
     * statement option, instead
     *
     * @deprecated Use {@link #setStatement(String)} with SQL++ queries instead.
     */
    @Deprecated
    public void setViewName(String viewName) {
        this.viewName = viewName;
    }

    public int getLimit() {
        return limit;
    }

    /**
     * The most rows the built SQL++ query (LIMIT) or the view query returns in a poll; 0 or less means no limit. Not
     * used when statement is set
     */
    public void setLimit(int limit) {
        this.limit = limit;
    }

    public boolean isDescending() {
        return descending;
    }

    /**
     * If true, the built SQL++ query orders the documents by id in descending order (ORDER BY META().id DESC), and the
     * view query returns its rows in descending key order. If false, the SQL++ query has no ORDER BY and the view query
     * returns ascending order. Not used when statement is set
     */
    public void setDescending(boolean descending) {
        this.descending = descending;
    }

    public int getSkip() {
        return skip;
    }

    /**
     * How many rows the built SQL++ query (OFFSET) or the view query skips; 0 or less skips none. Not used when
     * statement is set
     */
    public void setSkip(int skip) {
        this.skip = skip;
    }

    public String getRangeStartKey() {
        return rangeStartKey;
    }

    /**
     * The lowest document id the built SQL++ query returns (META().id &gt;= value). With useView=true the start key of
     * the view query, which is used only together with rangeEndKey. Not used when statement is set
     */
    public void setRangeStartKey(String rangeStartKey) {
        this.rangeStartKey = rangeStartKey;
    }

    public String getRangeEndKey() {
        return rangeEndKey;
    }

    /**
     * The highest document id the built SQL++ query returns (META().id &lt;= value). With useView=true the end key of
     * the view query, which is used only together with rangeStartKey. Not used when statement is set
     */
    public void setRangeEndKey(String rangeEndKey) {
        this.rangeEndKey = rangeEndKey;
    }

    public boolean isFullDocument() {
        return fullDocument;
    }

    /**
     * If true, the consumer reads each document the query finds by its id, and the message body is the GetResult of the
     * SDK. If false, no document is read: the body is the row of the SQL++ query as JSON text, or the value the view
     * emits. A row of a reduce view has no id, so its value is the body in both cases
     */
    public void setFullDocument(boolean fullDocument) {
        this.fullDocument = fullDocument;
    }

    public String getConsumerProcessedStrategy() {
        return consumerProcessedStrategy;
    }

    /**
     * What the consumer does with a document after its message is processed: delete removes it from the collection when
     * the exchange completes (a failed exchange keeps it for the next poll); none leaves it in place, so the next poll
     * reads it again. filter does not filter anything: it behaves as none. The value is not case sensitive; another
     * value fails when the consumer is created
     */
    public void setConsumerProcessedStrategy(String consumerProcessedStrategy) {
        this.consumerProcessedStrategy = consumerProcessedStrategy;
    }

    public long getQueryTimeout() {
        return queryTimeout;
    }

    /**
     * The timeout in milliseconds of the SQL++ queries and the view queries of the consumer. 0 or not set means the SDK
     * default (75 seconds); a negative value fails at startup. It is also the timeout of CCB_GET and of the read of a
     * document by the consumer, 2500 milliseconds when 0, and the shortest timeout of CCB_PUT, CCB_DEL and the remove
     * of the consumer (see producerRetryAttempts)
     */
    public void setQueryTimeout(long queryTimeout) {
        this.queryTimeout = queryTimeout;
    }

    /**
     * The timeout in milliseconds of a read of a document by id (CCB_GET and the read of the consumer): queryTimeout,
     * or 2500 when it is 0 (not set).
     */
    long getKeyValueReadTimeout() {
        return queryTimeout > 0 ? queryTimeout : DEFAULT_QUERY_TIMEOUT;
    }

    public long getConnectTimeout() {
        return connectTimeout;
    }

    /**
     * The connect timeout of the SDK in milliseconds: how long it waits to connect to a node and to open the bucket
     */
    public void setConnectTimeout(long connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public URI[] makeBootstrapURI() throws URISyntaxException {

        if (additionalHosts == null || additionalHosts.isEmpty()) {
            return new URI[] { new URI(protocol + "://" + hostname + ":" + port + "/pools") };
        }
        return getAllUris();

    }

    private URI[] getAllUris() throws URISyntaxException {

        String[] hosts = additionalHosts.split(",");

        for (int i = 0; i < hosts.length; i++) {
            hosts[i] = hosts[i].trim();
        }

        List<String> hostList = new ArrayList<>();
        hostList.add(hostname);
        hostList.addAll(Arrays.asList(hosts));
        Set<String> hostSet = new LinkedHashSet<>(hostList);
        hosts = hostSet.toArray(new String[0]);

        URI[] uriArray = new URI[hosts.length];

        for (int i = 0; i < hosts.length; i++) {
            uriArray[i] = new URI(protocol + "://" + hosts[i] + ":" + port + "/pools");
        }

        return uriArray;
    }

    /**
     * Whether {@code scheme} asks for a secure (TLS) connection: {@code couchbases} or {@code https}.
     */
    private static boolean isSecureScheme(String scheme) {
        if (scheme == null) {
            return false;
        }
        String s = scheme.toLowerCase(Locale.ROOT);
        return "couchbases".equals(s) || "https".equals(s);
    }

    /**
     * The Couchbase SDK connection scheme for the endpoint {@code protocol}: {@code couchbases} (TLS) for a secure
     * scheme ({@code couchbases} or {@code https}), {@code couchbase} (without TLS) otherwise. Used to build the SDK
     * connection string when connectionString is not set, so the scheme of the endpoint address selects the transport
     * instead of being dropped.
     */
    private static String connectionScheme(String protocol) {
        return isSecureScheme(protocol) ? "couchbases" : "couchbase";
    }

    /**
     * Whether a secure (TLS) connection is requested: the scheme of the explicit {@code connectionString} when one is
     * set, otherwise the endpoint {@code protocol}. The cluster environment must enable TLS for a secure scheme,
     * because the SDK applies the connection-string scheme only when it owns the environment; with the pre-built
     * environment this endpoint supplies, a {@code couchbases://} string against a non-TLS environment is rejected.
     */
    private boolean secureConnectionRequested() {
        if (connectionString != null && !connectionString.isEmpty()) {
            int sep = connectionString.indexOf("://");
            return sep > 0 && isSecureScheme(connectionString.substring(0, sep));
        }
        return isSecureScheme(protocol);
    }

    /**
     * The bucket on this endpoint's cluster, creating the cluster on first use.
     * <p/>
     * Package-private because the consumer and the producer take their handles again on every start: this endpoint
     * disconnects the cluster when it stops, so handles cached across a restart would point at a dead cluster.
     */
    Bucket createClient() throws Exception {
        if (bucket == null || bucket.isEmpty()) {
            throw new CamelException(COUCHBASE_URI_ERROR);
        }

        clusterLock.lock();
        try {
            if (cluster == null) {
                clusterEnvironment = createClusterEnvironment();

                String connStr;
                if (connectionString != null && !connectionString.isEmpty()) {
                    connStr = connectionString;
                } else {
                    List<URI> hosts = Arrays.asList(makeBootstrapURI());
                    String addHosts = hosts.stream()
                            .map(URI::getHost)
                            .collect(Collectors.joining(","));
                    String hostList = !addHosts.isEmpty() ? addHosts : hostname;
                    connStr = connectionScheme(protocol) + "://" + hostList;
                }

                cluster = Cluster.connect(connStr, ClusterOptions
                        .clusterOptions(username, password)
                        .environment(clusterEnvironment));
            }
            return cluster.bucket(bucket);
        } finally {
            clusterLock.unlock();
        }
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();

        clusterLock.lock();
        try {
            if (cluster != null) {
                // disconnect() is the blocking close. The consumer and the producer used to call
                // bucket.core().shutdown() instead, which returns a cold Mono nobody subscribed to and so
                // closed nothing at all
                cluster.disconnect();
                cluster = null;
            }
            if (clusterEnvironment != null) {
                // the environment is built here and handed to the SDK, which records it as *external* and
                // therefore never shuts it down on disconnect - its event loops and schedulers outlive the
                // cluster unless they are stopped explicitly
                clusterEnvironment.shutdown();
                clusterEnvironment = null;
            }
        } finally {
            clusterLock.unlock();
        }
    }

    /**
     * Creates the {@link ClusterEnvironment} for connecting to Couchbase.
     * <p>
     * Explicitly configures the {@link DefaultJsonSerializer} to prevent the Couchbase SDK from auto-detecting Jackson
     * on the classpath (CAMEL-22090). Without this, when a non-shaded Jackson library is present (e.g., via
     * camel-jackson, Spring Boot, or Quarkus), the SDK would use {@code JacksonJsonSerializer} backed by the non-shaded
     * Jackson {@code ObjectMapper}. This causes deserialization failures because the SDK's internal types (such as view
     * row keys) rely on the shaded Jackson classes bundled within the Couchbase SDK.
     * <p>
     * The {@link DefaultJsonSerializer} uses the shaded Jackson {@code ObjectMapper} bundled inside the Couchbase SDK,
     * ensuring consistent serialization/deserialization regardless of what other Jackson versions are on the classpath.
     */
    ClusterEnvironment createClusterEnvironment() {
        ClusterEnvironment.Builder cfb = ClusterEnvironment.builder();
        cfb.jsonSerializer(DefaultJsonSerializer.create());
        // connectTimeout is always applied, so that the documented default of 30s holds rather than the SDK's
        // own 10s. queryTimeout is applied only when it is set (> 0), any value (2500 included); when it is 0 the
        // SDK default of 75s applies to the SQL++ queries
        cfb.timeoutConfig().connectTimeout(Duration.ofMillis(connectTimeout));
        if (queryTimeout > 0) {
            cfb.timeoutConfig().queryTimeout(Duration.ofMillis(queryTimeout));
        }
        // A secure scheme (couchbases/https) must turn on TLS on the environment itself. The SDK derives TLS from the
        // connection-string scheme only when it builds the environment; this endpoint hands it a pre-built one, and the
        // SDK then rejects a couchbases:// string against a non-TLS environment instead of connecting. TLS verifies the
        // cluster certificate against the JVM default trust store; a self-signed cluster certificate needs further
        // configuration (a future option), not a plain couchbases:// URI.
        if (secureConnectionRequested()) {
            cfb.securityConfig().enableTls(true);
        }
        return cfb.build();
    }

    /**
     * Compares retry strategy with query timeout and gets the higher value : for write operations with retry
     *
     * @return
     */
    public long getWriteQueryTimeout() {
        long retryTimeout = producerRetryAttempts * (long) producerRetryPause;
        return Math.max(retryTimeout, getKeyValueReadTimeout());
    }
}
