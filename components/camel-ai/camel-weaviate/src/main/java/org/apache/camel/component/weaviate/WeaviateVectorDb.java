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

public class WeaviateVectorDb {
    public static final String SCHEME = "weaviate";

    private WeaviateVectorDb() {
    }

    /**
     * @deprecated As of Camel 4.15, this nested Headers class has been moved to its own class. Use
     *             {@link org.apache.camel.component.weaviate.WeaviateVectorDbHeaders} instead.
     */
    @Deprecated
    public static class Headers {
        /**
         * The action to be performed.
         */
        @Metadata(description = "The action to be performed.", javaType = "String",
                  enums = "CREATE_COLLECTION,CREATE_INDEX,UPSERT,INSERT,SEARCH,DELETE,UPDATE,QUERY,QUERY_BY_ID")
        public static final String ACTION = "CamelWeaviateAction";

        /**
         * Text Field Name for Insert/Upsert operation
         */
        @Metadata(description = "Text Field Name for Insert/Upsert operation", javaType = "String")
        public static final String TEXT_FIELD_NAME = "CamelWeaviateTextFieldName";

        /**
         * Collection Name for Insert/Upsert operation
         */
        @Metadata(description = "Collection Name for Insert/Upsert operation", javaType = "String")
        public static final String COLLECTION_NAME = "CamelWeaviateCollectionName";

        /**
         * Collection Similarity Metric
         */
        @Metadata(description = "Collection Similarity Metric", javaType = "String", enums = "cosine,euclidean,dotproduct")
        public static final String COLLECTION_SIMILARITY_METRIC = "CamelWeaviateCollectionSimilarityMetric";

        /**
         * Collection Dimension
         */
        @Metadata(description = "Collection Dimension", javaType = "int")
        public static final String COLLECTION_DIMENSION = "CamelWeaviateCollectionDimension";

        /**
         * Collection Cloud Vendor
         */
        @Metadata(description = "Collection Cloud Vendor", javaType = "String", enums = "aws,gcp,azure")
        public static final String COLLECTION_CLOUD = "CamelWeaviateCollectionCloud";

        /**
         * Collection Cloud Vendor Region
         */
        @Metadata(description = "Collection Cloud Vendor Region", javaType = "String", enums = "aws,gcp,azure")
        public static final String COLLECTION_CLOUD_REGION = "CamelWeaviateCollectionCloudRegion";

        /**
         * Index Name
         */
        @Metadata(description = "Index Name", javaType = "String")
        public static final String INDEX_NAME = "CamelWeaviateIndexName";

        /**
         * Weaviate Object fields
         */
        @Metadata(description = "Weaviate Object fields", javaType = "HashMap")
        public static final String FIELDS = "CamelWeaviateFields";

        /**
         * Weaviate Object properties
         */
        @Metadata(description = "Weaviate Object properties", javaType = "HashMap")
        public static final String PROPERTIES = "CamelWeaviateProperties";

        /**
         * Index Id
         */
        @Metadata(description = "Index Id", javaType = "String")
        public static final String INDEX_ID = "CamelWeaviateIndexId";

        /**
         * Query Top K
         */
        @Metadata(description = "Query Top K", javaType = "Integer")
        public static final String QUERY_TOP_K = "CamelWeaviateQueryTopK";

        /**
         * Merges properties into the object
         */
        @Metadata(description = "Merges properties into the object", javaType = "Boolean", defaultValue = "true")
        public static final String UPDATE_WITH_MERGE = "CamelWeaviateUpdateWithMerge";

        /**
         * Key Name for Insert/Upsert operation
         */
        @Metadata(description = "Key Name for Insert/Upsert operation", javaType = "String")
        public static final String KEY_NAME = "CamelWeaviateKeyName";

        /**
         * Key Value for Insert/Upsert operation
         */
        @Metadata(description = "Key Value for Insert/Upsert operation", javaType = "String")
        public static final String KEY_VALUE = "CamelWeaviateKeyValue";

    }
}
