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

import org.apache.camel.spi.Metadata;

public class Neo4jConstants {

    public static final String SCHEME = "neo4j";

    private Neo4jConstants() {
    }

    /**
     * @deprecated As of Camel 4.15, this nested Headers class has been moved to its own class. Use
     *             {@link org.apache.camel.component.neo4j.Neo4jHeaders} instead.
     */
    @Deprecated
    public static class Headers {
        /**
         * The operation to be performed.
         */
        @Metadata(description = "The operation to be performed.", javaType = "String",
                  enums = "CREATE_NODE,DELETE_NODE,RETRIEVE_NODES,RETRIEVE_NODES_AND_UPDATE_WITH_CYPHER_QUERY,ADD_OR_DELETE_NODE_WITH_CYPHER_QUERY,CREATE_VECTOR_INDEX,DROP_VECTOR_INDEX,CREATE_VECTOR,VECTOR_SIMILARITY_SEARCH")
        public static final String OPERATION = "CamelNeo4jOperation";
        /**
         * MATCH properties for the generated MATCH query. Needed only if we are matching properties and values.
         * Example: {name: 'Alice'}
         */
        @Metadata(description = "MATCH properties for the generated MATCH query. Needed only if we are matching properties and values. Example: {name: 'Alice'} ",
                  javaType = "String")
        public static final String MATCH_PROPERTIES = "CamelNeo4jMatchProperties";
        /**
         * Query Result
         */
        @Metadata(description = "Query Result", javaType = "String")
        public static final String QUERY_RESULT = "CamelNeo4jQueryResult";
        /**
         * Query Number of nodes created
         */
        @Metadata(description = "Query Number of nodes created", javaType = "Long")
        public static final String QUERY_RESULT_NODES_CREATED = "CamelNeo4jQueryResultNodesCreated";
        /**
         * Query Number of nodes deleted
         */
        @Metadata(description = "Query Number of nodes deleted", javaType = "Long")
        public static final String QUERY_RESULT_NODES_DELETED = "CamelNeo4jQueryResultNodesDeleted";
        /**
         * Query executed contains update
         */
        @Metadata(description = "Query executed contains update", javaType = "Boolean")
        public static final String QUERY_RESULT_CONTAINS_UPDATES = "CamelNeo4jQueryResultContainsUpdates";
        /**
         * Query executed number of relationships created
         */
        @Metadata(description = "Query executed number of relationships created", javaType = "Long")
        public static final String QUERY_RESULT_RELATIONSHIPS_CREATED = "CamelNeo4jQueryResultRelationshipsCreated";
        /**
         * Query executed number of relationships deleted
         */
        @Metadata(description = "Query executed number of relationships deleted", javaType = "Long")
        public static final String QUERY_RESULT_RELATIONSHIPS_DELETED = "CamelNeo4jQueryResultRelationshipsDeleted";
        /**
         * Number of nodes retrieved
         */
        @Metadata(description = "Number of nodes retrieved", javaType = "Long")
        public static final String QUERY_RETRIEVE_SIZE = "CamelNeo4jQueryResultRetrieveSize";
        /**
         * Query execution time in Milliseconds
         */
        @Metadata(description = "Query execution time in Milliseconds", javaType = "Long")
        public static final String QUERY_RETRIEVE_LIST_NEO4J_NODES = "CamelNeo4jQueryResultListNeo4jNodes";
        /**
         * Vector Id for the embedding
         */
        @Metadata(description = "Vector Id for the embedding", javaType = "String")
        public static final String VECTOR_ID = "CamelNeo4jVectorEmbeddingId";
        /**
         * Label for the Node - used when inserting from Embeddings
         */
        @Metadata(description = "Label for the Node -  used when inserting from Embeddings", javaType = "String")
        public static final String LABEL = "CamelNeo4jLabel";

    }
}
