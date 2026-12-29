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
package org.apache.camel.component.aws2.s3vectors;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS2 S3 Vectors module
 */
public interface AWS2S3VectorsConstants {

    /**
     * The operation that the producer performs, instead of the operation option.
     */
    @Metadata(description = "The operation that the producer performs, instead of the operation option.",
              javaType = "org.apache.camel.component.aws2.s3vectors.AWS2S3VectorsOperations")
    String OPERATION = "CamelAwsS3VectorsOperation";

    // Vector Bucket and Index
    /**
     * The name of the vector bucket to use for the current operation instead of the vector bucket of the endpoint. An
     * input only: neither the producer nor the consumer sets it.
     */
    @Metadata(label = "producer",
              description = "The name of the vector bucket to use for the current operation instead of the vector bucket"
                            + " of the endpoint. An input only: neither the producer nor the consumer sets it.",
              javaType = "String")
    String VECTOR_BUCKET_NAME = "CamelAwsS3VectorsVectorBucketName";
    /**
     * The name of the vector index to use for the current operation instead of the vectorIndexName option of the
     * endpoint. An input only: neither the producer nor the consumer sets it.
     */
    @Metadata(label = "producer",
              description = "The name of the vector index to use for the current operation instead of the"
                            + " vectorIndexName option of the endpoint. An input only: neither the producer nor the"
                            + " consumer sets it.",
              javaType = "String")
    String VECTOR_INDEX_NAME = "CamelAwsS3VectorsVectorIndexName";

    // Vector Data
    /**
     * The key of a vector. putVectors puts the vector under this key (the exchange id when it is not set) and sets it
     * to the key it used. getVectors and deleteVectors take their key, or a list of keys, from this header only when
     * the message body holds no keys. The consumer sets it to the key of the consumed vector.
     */
    @Metadata(description = "The key of a vector. putVectors puts the vector under this key (the exchange id when it is"
                            + " not set) and sets it to the key it used. getVectors and deleteVectors take their key, or"
                            + " a list of keys, from this header only when the message body holds no keys. The"
                            + " consumer sets it to the key of the consumed vector.",
              javaType = "String or List<String>")
    String VECTOR_ID = "CamelAwsS3VectorsVectorId";
    /**
     * The vector that putVectors puts, as a List of numbers, a float[] or a double[]. If not set, the message body
     * holds the vector.
     */
    @Metadata(label = "producer",
              description = "The vector that putVectors puts, as a List of numbers, a float[] or a double[]. If not set,"
                            + " the message body holds the vector.",
              javaType = "List<Float> or float[]")
    String VECTOR_DATA = "CamelAwsS3VectorsVectorData";
    /**
     * The dimension of the index that createVectorIndex creates, instead of the vectorDimensions option.
     */
    @Metadata(label = "producer",
              description = "The dimension of the index that createVectorIndex creates, instead of the vectorDimensions"
                            + " option.",
              javaType = "Integer")
    String VECTOR_DIMENSIONS = "CamelAwsS3VectorsVectorDimensions";
    /**
     * The data type of the vectors of the index that createVectorIndex creates, instead of the dataType option. S3
     * Vectors supports float32 only.
     */
    @Metadata(label = "producer",
              description = "The data type of the vectors of the index that createVectorIndex creates, instead of the"
                            + " dataType option. S3 Vectors supports float32 only.",
              javaType = "String")
    String DATA_TYPE = "CamelAwsS3VectorsDataType";
    /**
     * The metadata that putVectors stores with the vector, as a Map. The values may be Strings, numbers, booleans or
     * lists of these.
     */
    @Metadata(label = "producer",
              description = "The metadata that putVectors stores with the vector, as a Map. The values may be Strings,"
                            + " numbers, booleans or lists of these.",
              javaType = "Map<String, Object>")
    String VECTOR_METADATA = "CamelAwsS3VectorsVectorMetadata";

    // Query Parameters
    /**
     * The query vector of queryVectors, as a List of numbers, a float[] or a double[]. If not set, the message body
     * holds the query vector.
     */
    @Metadata(label = "producer",
              description = "The query vector of queryVectors, as a List of numbers, a float[] or a double[]. If not set,"
                            + " the message body holds the query vector.",
              javaType = "List<Float> or float[]")
    String QUERY_VECTOR = "CamelAwsS3VectorsQueryVector";
    /**
     * The number of nearest vectors that queryVectors returns, instead of the topK option.
     */
    @Metadata(label = "producer",
              description = "The number of nearest vectors that queryVectors returns, instead of the topK option.",
              javaType = "Integer")
    String TOP_K = "CamelAwsS3VectorsTopK";
    /**
     * The distance metric of the index that createVectorIndex creates (cosine or euclidean), instead of the
     * distanceMetric option.
     */
    @Metadata(label = "producer",
              description = "The distance metric of the index that createVectorIndex creates (cosine or euclidean),"
                            + " instead of the distanceMetric option.",
              javaType = "String")
    String DISTANCE_METRIC = "CamelAwsS3VectorsDistanceMetric";
    /**
     * (deprecated) Never used: S3 Vectors has no similarity threshold.
     *
     * @deprecated S3 Vectors has no similarity threshold, the component never used this header. Use the
     *             {@link #DISTANCE} header of the results instead.
     */
    @Metadata(label = "producer",
              description = "(deprecated) Never used: S3 Vectors has no similarity threshold.",
              javaType = "Float",
              deprecationNote = "S3 Vectors has no similarity threshold, the component never used this header. Filter"
                                + " the results on their CamelAwsS3VectorsDistance header instead.")
    @Deprecated
    String SIMILARITY_THRESHOLD = "CamelAwsS3VectorsSimilarityThreshold";
    /**
     * The metadata filter of queryVectors, as a JSON object with the filter operators of S3 Vectors, such as $eq, $in
     * or $and. Only the vectors whose metadata match the filter are returned.
     */
    @Metadata(label = "producer",
              description = "The metadata filter of queryVectors, as a JSON object with the filter operators of S3"
                            + " Vectors, such as $eq, $in or $and. Only the vectors whose metadata match the filter are"
                            + " returned.",
              javaType = "String")
    String METADATA_FILTER = "CamelAwsS3VectorsMetadataFilter";

    // Query Results
    /**
     * (deprecated) Never set: S3 Vectors returns a distance, see CamelAwsS3VectorsDistance.
     *
     * @deprecated S3 Vectors returns a distance, not a similarity score, and the component never set this header. Use
     *             {@link #DISTANCE} instead.
     */
    @Metadata(label = "consumer",
              description = "(deprecated) Never set: S3 Vectors returns a distance, see CamelAwsS3VectorsDistance.",
              javaType = "Float",
              deprecationNote = "S3 Vectors returns a distance, not a similarity score, and the component never set this"
                                + " header. Use the CamelAwsS3VectorsDistance header instead.")
    @Deprecated
    String SIMILARITY_SCORE = "CamelAwsS3VectorsSimilarityScore";
    /**
     * The distance of the consumed vector from the query vector, computed with the distance metric of the index: the
     * lower, the closer.
     */
    @Metadata(label = "consumer",
              description = "The distance of the consumed vector from the query vector, computed with the distance"
                            + " metric of the index: the lower, the closer.",
              javaType = "Float")
    String DISTANCE = "CamelAwsS3VectorsDistance";
    /**
     * The number of vectors that queryVectors returned.
     */
    @Metadata(label = "consumer",
              description = "The number of vectors that queryVectors returned.",
              javaType = "Integer")
    String RESULT_COUNT = "CamelAwsS3VectorsResultCount";

    // Bucket/Index Status
    /**
     * (deprecated) Never set: an S3 Vectors index has no status.
     *
     * @deprecated An S3 Vectors index has no status, and the component never set this header.
     */
    @Metadata(label = "consumer",
              description = "(deprecated) Never set: an S3 Vectors index has no status.",
              javaType = "String",
              deprecationNote = "An S3 Vectors index has no status, and the component never set this header.")
    @Deprecated
    String INDEX_STATUS = "CamelAwsS3VectorsIndexStatus";
    /**
     * The ARN of the vector bucket that createVectorBucket created.
     */
    @Metadata(label = "consumer",
              description = "The ARN of the vector bucket that createVectorBucket created.",
              javaType = "String")
    String VECTOR_BUCKET_ARN = "CamelAwsS3VectorsVectorBucketArn";

    // Pagination
    /**
     * The pagination token of listVectorBuckets, listVectorIndexes and queryVectors. Set it to the value a previous
     * call returned, to get the next page. The producer sets it after the operation to the token of the next page, and
     * removes it when the page is the last one.
     */
    @Metadata(label = "producer",
              description = "The pagination token of listVectorBuckets, listVectorIndexes and queryVectors. Set it to the"
                            + " value a previous call returned, to get the next page. The producer sets it after the"
                            + " operation to the token of the next page, and removes it when the page is the last one.",
              javaType = "String")
    String NEXT_TOKEN = "CamelAwsS3VectorsNextToken";
    /**
     * The maximum number of entries that one listVectorBuckets or listVectorIndexes call returns. queryVectors uses the
     * topK option or the CamelAwsS3VectorsTopK header instead.
     */
    @Metadata(label = "producer",
              description = "The maximum number of entries that one listVectorBuckets or listVectorIndexes call returns."
                            + " queryVectors uses the topK option or the CamelAwsS3VectorsTopK header instead.",
              javaType = "Integer")
    String MAX_RESULTS = "CamelAwsS3VectorsMaxResults";
    /**
     * Whether the answer of listVectorBuckets, listVectorIndexes or queryVectors was truncated, so that more pages
     * follow. The producer sets it after the operation.
     */
    @Metadata(label = "producer",
              description = "Whether the answer of listVectorBuckets, listVectorIndexes or queryVectors was truncated, so"
                            + " that more pages follow. The producer sets it after the operation.",
              javaType = "Boolean")
    String IS_TRUNCATED = "CamelAwsS3VectorsIsTruncated";
}
