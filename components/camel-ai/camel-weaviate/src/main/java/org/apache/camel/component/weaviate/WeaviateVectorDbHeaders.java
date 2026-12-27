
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
package org.apache.camel.component.weaviate;

import org.apache.camel.spi.Metadata;

public class WeaviateVectorDbHeaders {
    /**
     * The action to perform. It wins over the action option.
     */
    @Metadata(description = "The action to perform. It wins over the action option.", javaType = "String",
              enums = "AGGREGATE,BATCH_CREATE,BM25_QUERY,CREATE_COLLECTION,CREATE,DELETE_BY_ID,DELETE_COLLECTION,HYBRID_QUERY,QUERY,QUERY_BY_ID,UPDATE_BY_ID")
    public static final String ACTION = "CamelWeaviateAction";

    /**
     * The name of the property in which the weaviate:embeddings data type transformer puts the text of the TextSegment,
     * in the CamelWeaviateProperties header for CREATE and UPDATE_BY_ID. Default text. The producer does not read this
     * header.
     */
    @Metadata(description = "The name of the property in which the weaviate:embeddings data type transformer puts the text"
                            + " of the TextSegment, in the CamelWeaviateProperties header for CREATE and UPDATE_BY_ID."
                            + " Default text. The producer does not read this header.",
              javaType = "String")
    public static final String TEXT_FIELD_NAME = "CamelWeaviateTextFieldName";

    /**
     * The name of the collection that the action works on. It wins over the collection in the endpoint URI.
     */
    @Metadata(description = "The name of the collection that the action works on. It wins over the collection in the"
                            + " endpoint URI.",
              javaType = "String")
    public static final String COLLECTION_NAME = "CamelWeaviateCollectionName";

    /**
     * The properties that QUERY, HYBRID_QUERY and BM25_QUERY return, as the keys of a Map (the values are not used).
     * Without it, the query returns all properties that are not cross-references.
     */
    @Metadata(description = "The properties that QUERY, HYBRID_QUERY and BM25_QUERY return, as the keys of a Map (the"
                            + " values are not used). Without it, the query returns all properties that are not"
                            + " cross-references.",
              javaType = "HashMap")
    public static final String FIELDS = "CamelWeaviateFields";

    /**
     * The properties of the object for CREATE and UPDATE_BY_ID, as a Map of property name to value. Without it, CREATE
     * inserts an object without properties.
     */
    @Metadata(description = "The properties of the object for CREATE and UPDATE_BY_ID, as a Map of property name to"
                            + " value. Without it, CREATE inserts an object without properties.",
              javaType = "HashMap")
    public static final String PROPERTIES = "CamelWeaviateProperties";

    /**
     * The id (a UUID) of the object for QUERY_BY_ID, UPDATE_BY_ID and DELETE_BY_ID, which require it.
     */
    @Metadata(description = "The id (a UUID) of the object for QUERY_BY_ID, UPDATE_BY_ID and DELETE_BY_ID, which"
                            + " require it.",
              javaType = "String")
    public static final String INDEX_ID = "CamelWeaviateIndexId";

    /**
     * The maximum number of objects that QUERY, HYBRID_QUERY and BM25_QUERY return (the limit of the query). Default
     * 10.
     */
    @Metadata(description = "The maximum number of objects that QUERY, HYBRID_QUERY and BM25_QUERY return (the limit of"
                            + " the query). Default 10.",
              javaType = "Integer")
    public static final String QUERY_TOP_K = "CamelWeaviateQueryTopK";

    /**
     * Whether UPDATE_BY_ID merges the properties of the CamelWeaviateProperties header into the object (true, a PATCH
     * request), or replaces all properties of the object with them (false, a PUT request), which removes the properties
     * that are not in the header. A merge without a vector in the body keeps the vector of the object; a replace
     * requires the vector and the CamelWeaviateProperties header.
     */
    @Metadata(description = "Whether UPDATE_BY_ID merges the properties of the CamelWeaviateProperties header into the"
                            + " object (true, a PATCH request), or replaces all properties of the object with them"
                            + " (false, a PUT request), which removes the properties that are not in the header. A merge"
                            + " without a vector in the body keeps the vector of the object; a replace requires the vector"
                            + " and the CamelWeaviateProperties header.",
              javaType = "Boolean", defaultValue = "true")
    public static final String UPDATE_WITH_MERGE = "CamelWeaviateUpdateWithMerge";

    /**
     * The name of the property in which the weaviate:embeddings data type transformer puts the value of the
     * CamelWeaviateKeyValue header, in the CamelWeaviateProperties header. Default id. The producer does not read this
     * header.
     */
    @Metadata(description = "The name of the property in which the weaviate:embeddings data type transformer puts the"
                            + " value of the CamelWeaviateKeyValue header, in the CamelWeaviateProperties header. Default"
                            + " id. The producer does not read this header.",
              javaType = "String")
    public static final String KEY_NAME = "CamelWeaviateKeyName";

    /**
     * A value that the weaviate:embeddings data type transformer adds to the properties of the object, under the name
     * in the CamelWeaviateKeyName header. It is a property, not the id (UUID) of the object, and only CREATE and
     * UPDATE_BY_ID store it. The producer does not read this header.
     */
    @Metadata(description = "A value that the weaviate:embeddings data type transformer adds to the properties of the"
                            + " object, under the name in the CamelWeaviateKeyName header. It is a property, not the id"
                            + " (UUID) of the object, and only CREATE and UPDATE_BY_ID store it. The producer does not"
                            + " read this header.",
              javaType = "String")
    public static final String KEY_VALUE = "CamelWeaviateKeyValue";

    /**
     * The weight of the vector search against the keyword (BM25) search in HYBRID_QUERY, from 0 (keyword search only)
     * to 1 (vector search only). Without it, Weaviate uses its default.
     */
    @Metadata(description = "The weight of the vector search against the keyword (BM25) search in HYBRID_QUERY, from 0"
                            + " (keyword search only) to 1 (vector search only). Without it, Weaviate uses its default.",
              javaType = "Float")
    public static final String HYBRID_ALPHA = "CamelWeaviateHybridAlpha";

    /**
     * The vector for the vector search of HYBRID_QUERY, as a List of numbers. Without it, Weaviate computes the vector
     * from the query text with the vectorizer of the collection.
     */
    @Metadata(description = "The vector for the vector search of HYBRID_QUERY, as a List of numbers. Without it, Weaviate"
                            + " computes the vector from the query text with the vectorizer of the collection.",
              javaType = "List<Float>")
    public static final String QUERY_VECTOR = "CamelWeaviateQueryVector";

}
