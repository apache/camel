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

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.neo4j.driver.Driver;

@Configurer
@UriParams
public class Neo4jConfiguration implements Cloneable {

    @Metadata
    @UriParam(description = "The URI of the Neo4j server that the driver connects to, such as neo4j://localhost:7687 or"
                            + " bolt://localhost:7687 (the neo4j+s and bolt+s schemes use TLS). The credentials are"
                            + " kerberosAuthTicket, token, or username and password; without any of them the driver"
                            + " connects without authentication, for a server that has authentication disabled. The"
                            + " endpoint closes the driver it creates when it stops. Required unless the driver option"
                            + " is set, which wins over this option and the credentials.")
    private String databaseUrl;
    @UriParam(label = "security",
              description = "The user name for basic authentication, used together with password when neither"
                            + " kerberosAuthTicket nor token is set",
              displayName = "Database user",
              security = "secret")
    private String username;
    @UriParam(label = "security", description = "The password for basic authentication, used together with username",
              displayName = "Database password",
              security = "secret")
    private String password;
    @UriParam(label = "security",
              description = "The realm for basic authentication, used only together with username and password. When"
                            + " not set, the driver sends no realm",
              displayName = "Database realm",
              security = "secret")
    private String realm;
    @UriParam(label = "security",
              description = "The token for bearer authentication, such as a token of a single sign-on provider. It wins"
                            + " over username and password",
              displayName = "Realm",
              security = "secret")
    private String token;
    @UriParam(label = "security",
              description = "The Kerberos ticket, encoded in Base64, for Kerberos authentication. It wins over token,"
                            + " username and password",
              displayName = "Encoded base64 ticket",
              security = "secret")
    private String kerberosAuthTicket;

    @UriParam(description = "The operation to perform. The CamelNeo4jOperation header, when set, wins over this option.")
    private Neo4Operation operation;
    @UriParam(description = "Cypher Query.")
    @Metadata(deprecationNote = "Not used: RETRIEVE_NODES_AND_UPDATE_WITH_CYPHER_QUERY and"
                                + " ADD_OR_DELETE_NODE_WITH_CYPHER_QUERY take the Cypher query from the message body")
    @Deprecated
    private String query;
    @UriParam(description = "The label of the nodes. CREATE_NODE gives it to the new node, RETRIEVE_NODES and DELETE_NODE"
                            + " match the nodes that have it, and CREATE_VECTOR_INDEX indexes the nodes that have it."
                            + " Required by these operations. CREATE_VECTOR gives it to the node it creates, and uses"
                            + " Embedding when not set")
    private String label;
    @UriParam(description = "The name of the vector index that CREATE_VECTOR_INDEX creates (unless an index with this name"
                            + " already exists), DROP_VECTOR_INDEX drops and VECTOR_SIMILARITY_SEARCH queries. Required by"
                            + " these operations")
    private String vectorIndexName;
    @UriParam(description = "The Cypher variable that the generated queries bind the node to, such as u in MATCH (u:User)."
                            + " It is not stored in the database. Required by CREATE_NODE, RETRIEVE_NODES, DELETE_NODE and"
                            + " CREATE_VECTOR_INDEX. CREATE_VECTOR uses e when not set")
    private String alias;
    @UriParam(defaultValue = "false",
              description = "Whether DELETE_NODE deletes the nodes with DETACH DELETE, which also deletes their"
                            + " relationships. When false, deleting a node that still has relationships fails")
    private boolean detachRelationship = false;
    @UriParam(description = "The number of dimensions of the vectors in the vector index, set as vector.dimensions by"
                            + " CREATE_VECTOR_INDEX. It must be the length of the embedding vectors. Required by"
                            + " CREATE_VECTOR_INDEX")
    private Integer dimension;
    @UriParam(defaultValue = "cosine",
              description = "The similarity function of the vector index that CREATE_VECTOR_INDEX creates, set as"
                            + " vector.similarity_function. It decides how VECTOR_SIMILARITY_SEARCH scores the nodes")
    private Neo4jSimilarityFunction similarityFunction = Neo4jSimilarityFunction.cosine;
    @UriParam(defaultValue = "0.0",
              description = "The lowest similarity score that a node needs to be in the result of VECTOR_SIMILARITY_SEARCH."
                            + " Neo4j gives scores from 0 to 1, where 1 is the most similar, so 0 keeps all the nodes"
                            + " that the vector index returns")
    private double minScore = 0.0;
    @UriParam(defaultValue = "3",
              description = "The number of nearest neighbours that VECTOR_SIMILARITY_SEARCH asks the vector index for."
                            + " The nodes that score below minScore are then left out, so the result can have fewer")
    private int maxResults = 3;

    @UriParam(label = "advanced",
              description = "The Neo4j Driver to use. When set, databaseUrl and the credentials are not used. Autowired"
                            + " when the registry has a single Driver")
    @Metadata(autowired = true)
    private Driver driver;

    public Neo4Operation getOperation() {
        return operation;
    }

    /**
     * The operation to perform. The CamelNeo4jOperation header, when set, wins over this option.
     */
    public void setOperation(Neo4Operation operation) {
        this.operation = operation;
    }

    public String getDatabaseUrl() {
        return databaseUrl;
    }

    /**
     * The URI of the Neo4j server that the driver connects to, such as neo4j://localhost:7687 or bolt://localhost:7687
     * (the neo4j+s and bolt+s schemes use TLS). The credentials are kerberosAuthTicket, token, or username and
     * password; without any of them the driver connects without authentication, for a server that has authentication
     * disabled. The endpoint closes the driver it creates when it stops. Required unless the driver option is set,
     * which wins over this option and the credentials.
     */
    public void setDatabaseUrl(String databaseUrl) {
        this.databaseUrl = databaseUrl;
    }

    public String getUsername() {
        return username;
    }

    /**
     * The user name for basic authentication, used together with password when neither kerberosAuthTicket nor token is
     * set
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password for basic authentication, used together with username
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getLabel() {
        return label;
    }

    /**
     * The label of the nodes. CREATE_NODE gives it to the new node, RETRIEVE_NODES and DELETE_NODE match the nodes that
     * have it, and CREATE_VECTOR_INDEX indexes the nodes that have it. Required by these operations. CREATE_VECTOR
     * gives it to the node it creates, and uses Embedding when not set
     */
    public void setLabel(String label) {
        this.label = label;
    }

    public String getAlias() {
        return alias;
    }

    /**
     * The Cypher variable that the generated queries bind the node to, such as u in MATCH (u:User). It is not stored in
     * the database. Required by CREATE_NODE, RETRIEVE_NODES, DELETE_NODE and CREATE_VECTOR_INDEX. CREATE_VECTOR uses e
     * when not set
     */
    public void setAlias(String alias) {
        this.alias = alias;
    }

    public boolean isDetachRelationship() {
        return detachRelationship;
    }

    /**
     * Whether DELETE_NODE deletes the nodes with DETACH DELETE, which also deletes their relationships. When false,
     * deleting a node that still has relationships fails
     */
    public void setDetachRelationship(boolean detachRelationship) {
        this.detachRelationship = detachRelationship;
    }

    public String getVectorIndexName() {
        return vectorIndexName;
    }

    /**
     * The name of the vector index that CREATE_VECTOR_INDEX creates (unless an index with this name already exists),
     * DROP_VECTOR_INDEX drops and VECTOR_SIMILARITY_SEARCH queries. Required by these operations
     */
    public void setVectorIndexName(String vectorIndexName) {
        this.vectorIndexName = vectorIndexName;
    }

    public Integer getDimension() {
        return dimension;
    }

    /**
     * The number of dimensions of the vectors in the vector index, set as vector.dimensions by CREATE_VECTOR_INDEX. It
     * must be the length of the embedding vectors. Required by CREATE_VECTOR_INDEX
     */
    public void setDimension(Integer dimension) {
        this.dimension = dimension;
    }

    public Neo4jSimilarityFunction getSimilarityFunction() {
        return similarityFunction;
    }

    /**
     * The similarity function of the vector index that CREATE_VECTOR_INDEX creates, set as vector.similarity_function.
     * It decides how VECTOR_SIMILARITY_SEARCH scores the nodes
     */
    public void setSimilarityFunction(Neo4jSimilarityFunction similarityFunction) {
        this.similarityFunction = similarityFunction;
    }

    public double getMinScore() {
        return minScore;
    }

    /**
     * The lowest similarity score that a node needs to be in the result of VECTOR_SIMILARITY_SEARCH. Neo4j gives scores
     * from 0 to 1, where 1 is the most similar, so 0 keeps all the nodes that the vector index returns
     */
    public void setMinScore(double minScore) {
        this.minScore = minScore;
    }

    public int getMaxResults() {
        return maxResults;
    }

    /**
     * The number of nearest neighbours that VECTOR_SIMILARITY_SEARCH asks the vector index for. The nodes that score
     * below minScore are then left out, so the result can have fewer
     */
    public void setMaxResults(int maxResults) {
        this.maxResults = maxResults;
    }

    public Driver getDriver() {
        return driver;
    }

    /**
     * The Neo4j Driver to use. When set, databaseUrl and the credentials are not used. Autowired when the registry has
     * a single Driver
     */
    public void setDriver(Driver driver) {
        this.driver = driver;
    }

    public String getRealm() {
        return realm;
    }

    /**
     * The realm for basic authentication, used only together with username and password. When not set, the driver sends
     * no realm
     */
    public void setRealm(String realm) {
        this.realm = realm;
    }

    public String getToken() {
        return token;
    }

    /**
     * The token for bearer authentication, such as a token of a single sign-on provider. It wins over username and
     * password
     */
    public void setToken(String token) {
        this.token = token;
    }

    public String getKerberosAuthTicket() {
        return kerberosAuthTicket;
    }

    /**
     * The Kerberos ticket, encoded in Base64, for Kerberos authentication. It wins over token, username and password
     */
    public void setKerberosAuthTicket(String kerberosAuthTicket) {
        this.kerberosAuthTicket = kerberosAuthTicket;
    }

    @Deprecated
    public String getQuery() {
        return query;
    }

    /**
     * Cypher Query.
     *
     * @deprecated not used: RETRIEVE_NODES_AND_UPDATE_WITH_CYPHER_QUERY and ADD_OR_DELETE_NODE_WITH_CYPHER_QUERY take
     *             the Cypher query from the message body.
     */
    @Deprecated
    public void setQuery(String query) {
        this.query = query;
    }

    // ************************
    //
    // Clone
    //
    // ************************

    public Neo4jConfiguration copy() {
        try {
            return (Neo4jConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
