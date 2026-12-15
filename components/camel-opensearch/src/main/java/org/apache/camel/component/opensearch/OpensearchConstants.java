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
package org.apache.camel.component.opensearch;

import org.apache.camel.spi.Metadata;

public interface OpensearchConstants {

    /**
     * The operation that the producer performs. It replaces the operation option. A request of the OpenSearch Java
     * client in the body sets the operation by its type and replaces both.
     */
    @Metadata(description = "The operation that the producer performs. It replaces the operation option. A request of the"
                            + " OpenSearch Java client in the body sets the operation by its type and replaces both.",
              javaType = "org.apache.camel.component.opensearch.OpensearchOperation")
    String PARAM_OPERATION = "CamelOpensearchOperation";
    /**
     * The id of the document for Index and Update. If it is not set for Index, OpenSearch generates the id.
     */
    @Metadata(description = "The id of the document for Index and Update. If it is not set for Index, OpenSearch generates"
                            + " the id.",
              javaType = "String")
    String PARAM_INDEX_ID = "CamelOpensearchIndexId";
    /**
     * The name of the index that the operation acts on. It replaces the indexName option.
     */
    @Metadata(description = "The name of the index that the operation acts on. It replaces the indexName option.",
              javaType = "String")
    String PARAM_INDEX_NAME = "CamelOpensearchIndexName";
    /**
     * The fully qualified name of the class of the document to unmarshal. It is used only when the
     * allowDocumentClassFromHeader option is enabled, otherwise it is ignored.
     */
    @Metadata(description = "The fully qualified name of the class of the document to unmarshal. It is used only when the"
                            + " allowDocumentClassFromHeader option is enabled, otherwise it is ignored.",
              javaType = "Class",
              defaultValue = "ObjectNode")
    String PARAM_DOCUMENT_CLASS = "CamelOpensearchDocumentClass";
    /**
     * The number of active shard copies that Index and Update wait for before they write. It replaces the
     * waitForActiveShards option.
     */
    @Metadata(description = "The number of active shard copies that Index and Update wait for before they write. It replaces"
                            + " the waitForActiveShards option.",
              javaType = "Integer")
    String PARAM_WAIT_FOR_ACTIVE_SHARDS = "CamelOpensearchWaitForActiveShards";
    /**
     * The time in milliseconds that OpenSearch keeps the search context of a scroll alive between two scroll requests.
     * It replaces the scrollKeepAliveMs option.
     */
    @Metadata(description = "The time in milliseconds that OpenSearch keeps the search context of a scroll alive between two"
                            + " scroll requests. It replaces the scrollKeepAliveMs option.",
              javaType = "Integer")
    String PARAM_SCROLL_KEEP_ALIVE_MS = "CamelOpensearchScrollKeepAliveMs";
    /**
     * Whether Search reads all the hits with the scroll API. It replaces the useScroll option. The body is then an
     * OpensearchScrollRequestIterator of the hits, to be closed after use.
     */
    @Metadata(description = "Whether Search reads all the hits with the scroll API. It replaces the useScroll option. The body"
                            + " is then an OpensearchScrollRequestIterator of the hits, to be closed after use.",
              javaType = "Boolean")
    String PARAM_SCROLL = "CamelOpensearchUseScroll";
    /**
     * The maximum number of hits that Search returns when the body is JSON text or a Map. It replaces the size option.
     */
    @Metadata(description = "The maximum number of hits that Search returns when the body is JSON text or a Map. It replaces"
                            + " the size option.",
              javaType = "Integer")
    String PARAM_SIZE = "CamelOpensearchSize";
    /**
     * The offset of the first hit that Search returns when the body is JSON text or a Map. It replaces the from option.
     */
    @Metadata(description = "The offset of the first hit that Search returns when the body is JSON text or a Map. It replaces"
                            + " the from option.",
              javaType = "Integer")
    String PARAM_FROM = "CamelOpensearchFrom";

    String PROPERTY_SCROLL_OPENSEARCH_QUERY_COUNT = "CamelOpenSearchScrollQueryCount";

    int DEFAULT_PORT = 9200;
    int DEFAULT_FOR_WAIT_ACTIVE_SHARDS = 1; // Meaning only wait for the primary shard
    int DEFAULT_SOCKET_TIMEOUT = 30000; // Meaning how long time to wait before the socket timeout
    int MAX_RETRY_TIMEOUT = 30000; // Meaning how long to wait before retry again
    int DEFAULT_CONNECTION_TIMEOUT = 30000; // Meaning how many seconds before it timeouts when establish connection
    int DEFAULT_SNIFFER_INTERVAL = 60000 * 5; // Meaning how often it should search for OpenSearch nodes
    int DEFAULT_AFTER_FAILURE_DELAY = 60000; // Meaning when should the sniff execution scheduled after a failure
    int DEFAULT_SCROLL_KEEP_ALIVE_MS = 60000; // Meaning how many milliseconds OpenSearch will keep the search context
}
