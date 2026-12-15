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
package org.apache.camel.component.elasticsearch.rest.client;

import org.apache.camel.spi.Metadata;

public class ElasticSearchRestClientConstant {

    /**
     * The id of the document to index, get or delete. INDEX_OR_UPDATE indexes the body under this id, or under an id
     * that Elasticsearch generates when not set. GET_BY_ID and DELETE use the body as the id when this header is not
     * set.
     */
    @Metadata(description = "The id of the document to index, get or delete. INDEX_OR_UPDATE indexes the body under this id,"
                            + " or under an id that Elasticsearch generates when not set. GET_BY_ID and DELETE use the body"
                            + " as the id when this header is not set.",
              javaType = "String")
    public static final String ID = "CamelElasticsearchId";

    /**
     * The JSON query of the SEARCH operation. When not set, the body is used.
     */
    @Metadata(description = "The JSON query of the SEARCH operation. When not set, the body is used.", javaType = "String")
    public static final String SEARCH_QUERY = "CamelElasticsearchSearchQuery";

    /**
     * The JSON body of the CREATE_INDEX request, with the settings, mappings or aliases of the new index.
     */
    @Metadata(description = "The JSON body of the CREATE_INDEX request, with the settings, mappings or aliases of the new"
                            + " index.",
              javaType = "String")
    public static final String INDEX_SETTINGS = "CamelElasticsearchIndexSettings";

    /**
     * The name of the index that the operation acts on, used when the indexName option is not set.
     */
    @Metadata(description = "The name of the index that the operation acts on, used when the indexName option is not set.",
              javaType = "String")
    public static final String INDEX_NAME = "CamelElasticsearchIndexName";

    /**
     * The operation to perform. It replaces the operation option.
     */
    @Metadata(description = "The operation to perform. It replaces the operation option.",
              javaType = "org.apache.camel.component.elasticsearch.rest.client.ElasticsearchRestClientOperation")
    public static final String OPERATION = "CamelElasticsearchOperation";

    public static final int SOCKET_CONNECTION_TIMEOUT = 30000;
    public static final int SNIFFER_INTERVAL_AND_FAILURE_DELAY = 60000;

}
