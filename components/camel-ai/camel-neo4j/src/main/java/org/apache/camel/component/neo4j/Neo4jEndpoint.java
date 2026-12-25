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
package org.apache.camel.component.neo4j;

import org.apache.camel.Category;
import org.apache.camel.Component;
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
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.ObjectHelper;
import org.neo4j.driver.AuthToken;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Create, find and delete nodes in a Neo4j graph database, run Cypher queries, and store and search vector embeddings
 * in a Neo4j vector index.
 */
@UriEndpoint(firstVersion = "4.10.0",
             scheme = Neo4jConstants.SCHEME,
             title = "Neo4j",
             syntax = "neo4j:name",
             producerOnly = true,
             category = {
                     Category.DATABASE,
                     Category.AI
             },
             headersClass = Neo4jHeaders.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  byOption = {
                                          @BodyType.When(option = "operation", value = "CREATE_NODE",
                                                         carriers = { Carrier.MAP, Carrier.TEXT }),
                                          @BodyType.When(option = "operation",
                                                         value = "RETRIEVE_NODES_AND_UPDATE_WITH_CYPHER_QUERY",
                                                         carriers = Carrier.TEXT),
                                          @BodyType.When(option = "operation", value = "ADD_OR_DELETE_NODE_WITH_CYPHER_QUERY",
                                                         carriers = Carrier.TEXT),
                                          @BodyType.When(option = "operation", value = "CREATE_VECTOR",
                                                         carriers = { Carrier.POJO, Carrier.TEXT }),
                                          @BodyType.When(option = "operation", value = "VECTOR_SIMILARITY_SEARCH",
                                                         carriers = { Carrier.POJO, Carrier.LIST }),
                                          @BodyType.When(option = "operation", value = "DELETE_NODE", carriers = Carrier.ANY),
                                          @BodyType.When(option = "operation", value = "RETRIEVE_NODES",
                                                         carriers = Carrier.ANY),
                                          @BodyType.When(option = "operation", value = "CREATE_VECTOR_INDEX",
                                                         carriers = Carrier.ANY),
                                          @BodyType.When(option = "operation", value = "DROP_VECTOR_INDEX",
                                                         carriers = Carrier.ANY) },
                                  description = "What the operation of the operation option or the CamelNeo4jOperation header needs:"
                                                + " CREATE_NODE the properties of the node as a Map or as JSON text (bytes, a stream, a POJO"
                                                + " or no body fail); the two Cypher operations the query as text (bytes or a stream are"
                                                + " read as text); CREATE_VECTOR a Neo4jEmbedding, or the text with the float[] vector in"
                                                + " the CamelLangChain4jEmbeddingsVector header; VECTOR_SIMILARITY_SEARCH a Neo4jEmbedding,"
                                                + " a float[], or a List or an array of numbers (text or no body fail). The other"
                                                + " operations do not use the body"),
           producerOut = @BodyType(value = { Carrier.LIST, Carrier.UNCHANGED },
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "RETRIEVE_NODES",
                                                          carriers = Carrier.LIST,
                                                          javaType = "java.util.List<java.util.Map<java.lang.String, java.lang.Object>>"),
                                           @BodyType.When(option = "operation",
                                                          value = "RETRIEVE_NODES_AND_UPDATE_WITH_CYPHER_QUERY",
                                                          carriers = Carrier.LIST,
                                                          javaType = "java.util.List<java.util.Map<java.lang.String, java.lang.Object>>"),
                                           @BodyType.When(option = "operation", value = "VECTOR_SIMILARITY_SEARCH",
                                                          carriers = Carrier.LIST,
                                                          javaType = "java.util.List<java.util.Map<java.lang.String, java.lang.Object>>"),
                                           @BodyType.When(option = "operation", value = "CREATE_NODE",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "DELETE_NODE",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "ADD_OR_DELETE_NODE_WITH_CYPHER_QUERY",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "CREATE_VECTOR_INDEX",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "DROP_VECTOR_INDEX",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "CREATE_VECTOR",
                                                          carriers = Carrier.UNCHANGED) },
                                   description = "RETRIEVE_NODES, RETRIEVE_NODES_AND_UPDATE_WITH_CYPHER_QUERY and VECTOR_SIMILARITY_SEARCH"
                                                 + " give a List of Maps (empty when none), the properties of each node found, with the"
                                                 + " Records of the driver in the CamelNeo4jQueryResultListNeo4jNodes header. A record of a"
                                                 + " Cypher query whose first column is not a node is a Map of its columns, and"
                                                 + " VECTOR_SIMILARITY_SEARCH adds the score of each node under the score key. The other"
                                                 + " operations leave the body unchanged, with the counts in the CamelNeo4jQueryResult"
                                                 + " headers"))
public class Neo4jEndpoint extends DefaultEndpoint implements EndpointServiceLocation {

    private static final Logger LOG = LoggerFactory.getLogger(Neo4jEndpoint.class);

    @Metadata(required = true)
    @UriPath(description = "The name of the Neo4j database that the queries run in, such as neo4j")
    private final String name;
    @UriParam
    private Neo4jConfiguration configuration;

    private volatile Driver driver;
    // whether the endpoint created the driver (from databaseUrl and the credentials), so it closes it on stop
    private boolean driverCreated;

    public Neo4jEndpoint(String endpointUri,
                         Component component,
                         String name,
                         Neo4jConfiguration configuration) {
        super(endpointUri, component);
        this.name = name;
        this.configuration = configuration;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new Neo4jProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Consumer is not implemented for this component");
    }

    public Neo4jConfiguration getConfiguration() {
        return configuration;
    }

    public String getName() {
        return name;
    }

    @Override
    public String getServiceUrl() {
        return null;
    }

    @Override
    public String getServiceProtocol() {
        return null;
    }

    @Override
    public void doStop() throws Exception {
        super.doStop();
        Driver created = null;
        lock.lock();
        try {
            if (driverCreated) {
                created = this.driver;
            }
            this.driver = null;
            this.driverCreated = false;
        } finally {
            lock.unlock();
        }
        // only the driver the endpoint created is closed: a driver of the option or the registry is left open
        if (created != null) {
            try {
                created.close();
            } catch (Exception e) {
                LOG.warn("Error closing the Neo4j driver of endpoint {}. This exception is ignored.", this, e);
            }
        }
    }

    public Driver getDriver() {
        lock.lock();
        try {
            if (this.driver == null) {
                this.driver = this.configuration.getDriver();
                if (this.driver == null) {
                    this.driver = createDriver();
                    this.driverCreated = true;
                }
            }

        } finally {
            lock.unlock();
        }
        return this.driver;

    }

    private Driver createDriver() {
        // Check that Database URI is set
        String dbUri = this.configuration.getDatabaseUrl();
        ObjectHelper.notNull(dbUri, "dbUri");

        AuthToken authToken = createAuthToken();

        // create driver
        return GraphDatabase.driver(dbUri, authToken);
    }

    private AuthToken createAuthToken() {
        // Case Kerberos Authentication
        if (this.configuration.getKerberosAuthTicket() != null) {
            return AuthTokens.kerberos(this.configuration.getKerberosAuthTicket());
        }

        // Case Bearer Authentication
        if (this.configuration.getToken() != null) {
            return AuthTokens.bearer(this.configuration.getToken());
        }

        // Case Basic Authentication
        if (this.configuration.getUsername() != null && this.configuration.getPassword() != null) {
            if (this.configuration.getRealm() != null) {
                return AuthTokens.basic(this.configuration.getUsername(), this.configuration.getPassword(),
                        this.configuration.getRealm());
            }
            return AuthTokens.basic(this.configuration.getUsername(), this.configuration.getPassword());
        }
        if (this.configuration.getUsername() != null || this.configuration.getPassword() != null) {
            throw new IllegalArgumentException(
                    "Basic authentication needs both username and password, but only "
                                               + (this.configuration.getUsername() != null ? "username" : "password")
                                               + " is set");
        }

        // no credentials: a server with authentication disabled
        return AuthTokens.none();
    }
}
