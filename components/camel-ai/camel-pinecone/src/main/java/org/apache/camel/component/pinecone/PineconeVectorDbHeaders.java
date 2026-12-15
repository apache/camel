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
package org.apache.camel.component.pinecone;

import org.apache.camel.spi.Metadata;

public class PineconeVectorDbHeaders {
    /**
     * The action to perform. It wins over the action option.
     */
    @Metadata(description = "The action to perform. It wins over the action option.", javaType = "String",
              enums = "CREATE_COLLECTION,CREATE_SERVERLESS_INDEX,CREATE_POD_INDEX,FETCH,UPSERT,DELETE_INDEX,DELETE_COLLECTION,QUERY,QUERY_BY_ID,UPDATE,DELETE_BY_ID")
    public static final String ACTION = "CamelPineconeAction";

    /**
     * Not used: neither the producer nor the data type transformers read this header.
     */
    @Metadata(description = "Not used: neither the producer nor the data type transformers read this header.",
              javaType = "String")
    public static final String TEXT_FIELD_NAME = "CamelPineconeTextFieldName";

    /**
     * Not used: neither the producer nor the data type transformers read this header.
     */
    @Metadata(description = "Not used: neither the producer nor the data type transformers read this header.",
              javaType = "String")
    public static final String VECTOR_FIELD_NAME = "CamelPineconeVectorFieldName";

    /**
     * The name of the index that the action works on, the index that CREATE_SERVERLESS_INDEX and CREATE_POD_INDEX
     * create, or the source index of CREATE_COLLECTION. It wins over the indexName option. DELETE_COLLECTION does not
     * use it.
     */
    @Metadata(description = "The name of the index that the action works on, the index that CREATE_SERVERLESS_INDEX and"
                            + " CREATE_POD_INDEX create, or the source index of CREATE_COLLECTION. It wins over the"
                            + " indexName option. DELETE_COLLECTION does not use it.",
              javaType = "String")
    public static final String INDEX_NAME = "CamelPineconeIndexName";

    /**
     * The pod type of the index that CREATE_POD_INDEX creates, which requires it: s1, p1 or p2, then a dot and the size
     * x1, x2, x4 or x8, such as p1.x1.
     */
    @Metadata(description = "The pod type of the index that CREATE_POD_INDEX creates, which requires it: s1, p1 or p2,"
                            + " then a dot and the size x1, x2, x4 or x8, such as p1.x1.",
              javaType = "String")
    public static final String INDEX_POD_TYPE = "CamelPineconeIndexPodType";

    /**
     * The environment (cloud region) that hosts the index that CREATE_POD_INDEX creates, which requires it, such as
     * us-east4-gcp.
     */
    @Metadata(description = "The environment (cloud region) that hosts the index that CREATE_POD_INDEX creates, which"
                            + " requires it, such as us-east4-gcp.",
              javaType = "String")
    public static final String INDEX_POD_ENVIRONMENT = "CamelPineconeIndexPodEnvironment";

    /**
     * The name of the collection that CREATE_COLLECTION creates and DELETE_COLLECTION deletes. It wins over the
     * collection in the endpoint URI.
     */
    @Metadata(description = "The name of the collection that CREATE_COLLECTION creates and DELETE_COLLECTION deletes. It"
                            + " wins over the collection in the endpoint URI.",
              javaType = "String")
    public static final String COLLECTION_NAME = "CamelPineconeCollectionName";

    /**
     * The similarity metric of the index that CREATE_SERVERLESS_INDEX and CREATE_POD_INDEX create, in lower case. It
     * wins over the collectionSimilarityMetric option.
     */
    @Metadata(description = "The similarity metric of the index that CREATE_SERVERLESS_INDEX and CREATE_POD_INDEX create,"
                            + " in lower case. It wins over the collectionSimilarityMetric option.",
              javaType = "String", enums = "cosine,euclidean,dotproduct")
    public static final String COLLECTION_SIMILARITY_METRIC = "CamelPineconeCollectionSimilarityMetric";

    /**
     * The number of dimensions of the vectors in the index that CREATE_SERVERLESS_INDEX and CREATE_POD_INDEX create. It
     * wins over the collectionDimension option.
     */
    @Metadata(description = "The number of dimensions of the vectors in the index that CREATE_SERVERLESS_INDEX and"
                            + " CREATE_POD_INDEX create. It wins over the collectionDimension option.",
              javaType = "int")
    public static final String COLLECTION_DIMENSION = "CamelPineconeCollectionDimension";

    /**
     * The cloud provider that hosts the serverless index that CREATE_SERVERLESS_INDEX creates. It wins over the cloud
     * option.
     */
    @Metadata(description = "The cloud provider that hosts the serverless index that CREATE_SERVERLESS_INDEX creates. It"
                            + " wins over the cloud option.",
              javaType = "String", enums = "aws,gcp,azure")
    public static final String COLLECTION_CLOUD = "CamelPineconeCollectionCloud";

    /**
     * The region of the cloud provider that hosts the serverless index that CREATE_SERVERLESS_INDEX creates, such as
     * us-east-1. It wins over the cloudRegion option.
     */
    @Metadata(description = "The region of the cloud provider that hosts the serverless index that"
                            + " CREATE_SERVERLESS_INDEX creates, such as us-east-1. It wins over the cloudRegion option.",
              javaType = "String", enums = "aws,gcp,azure")
    public static final String COLLECTION_CLOUD_REGION = "CamelPineconeCollectionCloudRegion";

    /**
     * The id of the vector for UPSERT, UPDATE and QUERY_BY_ID, which UPDATE requires. Without it, UPSERT generates a
     * random UUID and sets this header to it
     */
    @Metadata(description = "The id of the vector for UPSERT, UPDATE and QUERY_BY_ID, which UPDATE requires. Without it,"
                            + " UPSERT generates a random UUID and sets this header to it",
              javaType = "String")
    public static final String INDEX_ID = "CamelPineconeIndexId";

    /**
     * The number of matches QUERY and QUERY_BY_ID return
     */
    @Metadata(description = "The number of matches QUERY and QUERY_BY_ID return", javaType = "Integer", defaultValue = "10")
    public static final String QUERY_TOP_K = "CamelPineconeQueryTopK";

    /**
     * The namespace in the index that UPSERT, UPDATE, QUERY and QUERY_BY_ID work on. Without it, they work on the
     * default namespace. FETCH and DELETE_BY_ID do not use it, and always work on the default namespace.
     */
    @Metadata(description = "The namespace in the index that UPSERT, UPDATE, QUERY and QUERY_BY_ID work on. Without it,"
                            + " they work on the default namespace. FETCH and DELETE_BY_ID do not use it, and always work"
                            + " on the default namespace.",
              javaType = "String")
    public static final String NAMESPACE = "CamelPineconeNamespace";

    /**
     * The metadata filter of QUERY and QUERY_BY_ID, as a Struct in the filter syntax of Pinecone (metadata fields with
     * operators such as $eq or $in): only the vectors whose metadata matches it are returned. Without it, the query
     * does not filter.
     */
    @Metadata(description = "The metadata filter of QUERY and QUERY_BY_ID, as a Struct in the filter syntax of Pinecone"
                            + " (metadata fields with operators such as $eq or $in): only the vectors whose metadata matches"
                            + " it are returned. Without it, the query does not filter.",
              javaType = "com.google.protobuf.Struct")
    public static final String QUERY_FILTER = "CamelPineconeQueryFilter";

    /**
     * Whether QUERY and QUERY_BY_ID return the values (the vector) of each match. Default false.
     */
    @Metadata(description = "Whether QUERY and QUERY_BY_ID return the values (the vector) of each match. Default false.",
              javaType = "boolean")
    public static final String QUERY_INCLUDE_VALUES = "CamelPineconeQueryIncludeValues";

    /**
     * Whether QUERY and QUERY_BY_ID return the metadata of each match, which the pinecone:rag data type transformer
     * reads. Default false.
     */
    @Metadata(description = "Whether QUERY and QUERY_BY_ID return the metadata of each match, which the pinecone:rag data"
                            + " type transformer reads. Default false.",
              javaType = "boolean")
    public static final String QUERY_INCLUDE_METADATA = "CamelPineconeQueryIncludeMetadata";

    /**
     * The metadata UPSERT stores with the vector, and the fields of the metadata UPDATE sets. The pinecone:embeddings
     * data type transformer puts the text of the embedding in its text_segment field, which the pinecone:rag data type
     * transformer reads
     */
    @Metadata(description = "The metadata UPSERT stores with the vector, and the fields of the metadata UPDATE sets. The"
                            + " pinecone:embeddings data type transformer puts the text of the embedding in its text_segment"
                            + " field, which the pinecone:rag data type transformer reads",
              javaType = "com.google.protobuf.Struct")
    public static final String METADATA = "CamelPineconeMetadata";

}
