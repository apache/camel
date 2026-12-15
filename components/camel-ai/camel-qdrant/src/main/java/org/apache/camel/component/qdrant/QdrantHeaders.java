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
package org.apache.camel.component.qdrant;

import org.apache.camel.spi.Metadata;

public final class QdrantHeaders {

    private QdrantHeaders() {
    }

    /**
     * The action to perform. It wins over the action option.
     */
    @Metadata(description = "The action to perform. It wins over the action option.", javaType = "String",
              enums = "CREATE_COLLECTION,DELETE_COLLECTION,UPSERT,RETRIEVE,DELETE,COLLECTION_INFO,SIMILARITY_SEARCH")
    public static final String ACTION = "CamelQdrantAction";

    /**
     * The WithPayloadSelector that chooses which payload fields RETRIEVE and SIMILARITY_SEARCH return, such as only
     * some fields. When set, the CamelQdrantWithPayload header is not used.
     */
    @Metadata(description = "The WithPayloadSelector that chooses which payload fields RETRIEVE and SIMILARITY_SEARCH return,"
                            + " such as only some fields. When set, the CamelQdrantWithPayload header is not used.",
              javaType = "io.qdrant.client.grpc.Points$WithPayloadSelector")
    public static final String PAYLOAD_SELECTOR = "CamelQdrantPointsPayloadSelector";

    /**
     * The id of the update operation, from the UpdateResult of UPSERT and DELETE.
     */
    @Metadata(description = "The id of the update operation, from the UpdateResult of UPSERT and DELETE.", javaType = "long")
    public static final String OPERATION_ID = "CamelQdrantOperationID";

    /**
     * The status of the update operation of UPSERT and DELETE, as the name of the UpdateStatus, such as Completed. The
     * producer waits until the operation is applied.
     */
    @Metadata(description = "The status of the update operation of UPSERT and DELETE, as the name of the UpdateStatus, such as"
                            + " Completed. The producer waits until the operation is applied.",
              javaType = "String")
    public static final String OPERATION_STATUS = "CamelQdrantOperationStatus";

    /**
     * The status of the update operation of UPSERT and DELETE, as the number of the UpdateStatus (2 for Completed).
     */
    @Metadata(description = "The status of the update operation of UPSERT and DELETE, as the number of the UpdateStatus"
                            + " (2 for Completed).",
              javaType = "int")
    public static final String OPERATION_STATUS_VALUE = "CamelQdrantOperationStatusValue";

    /**
     * The ReadConsistency of RETRIEVE: how many replicas must return the points (a type such as Majority, or a factor).
     * If not set, Qdrant uses its default. SIMILARITY_SEARCH does not use it.
     */
    @Metadata(description = "The ReadConsistency of RETRIEVE: how many replicas must return the points (a type such as"
                            + " Majority, or a factor). If not set, Qdrant uses its default. SIMILARITY_SEARCH does not use it.",
              javaType = "io.qdrant.client.grpc.Points$ReadConsistency")
    public static final String READ_CONSISTENCY = "CamelQdrantReadConsistency";

    /**
     * Whether RETRIEVE and SIMILARITY_SEARCH return the payload of the points. Not used when the
     * CamelQdrantPointsPayloadSelector header is set.
     */
    @Metadata(description = "Whether RETRIEVE and SIMILARITY_SEARCH return the payload of the points. Not used when the"
                            + " CamelQdrantPointsPayloadSelector header is set.",
              javaType = "boolean", defaultValue = "true")
    public static final String INCLUDE_PAYLOAD = "CamelQdrantWithPayload";
    public static final boolean DEFAULT_INCLUDE_PAYLOAD = true;

    /**
     * Whether RETRIEVE and SIMILARITY_SEARCH return the vectors of the points.
     */
    @Metadata(description = "Whether RETRIEVE and SIMILARITY_SEARCH return the vectors of the points.", javaType = "boolean",
              defaultValue = "false")
    public static final String INCLUDE_VECTORS = "CamelQdrantWithVectors";
    public static final boolean DEFAULT_INCLUDE_VECTORS = false;

    /**
     * The number of points in the result of RETRIEVE or SIMILARITY_SEARCH.
     */
    @Metadata(description = "The number of points in the result of RETRIEVE or SIMILARITY_SEARCH.", javaType = "int")
    public static final String SIZE = "CamelQdrantSize";

    /**
     * The id of the point that the qdrant:embeddings transformer builds: a PointId, a Long or a UUID. An Integer or a
     * String is not converted, and the transformer then fails. If not set, the transformer uses a random UUID. The
     * producer does not read it.
     */
    @Metadata(description = "The id of the point that the qdrant:embeddings transformer builds: a PointId, a Long or a UUID."
                            + " An Integer or a String is not converted, and the transformer then fails. If not set, the"
                            + " transformer uses a random UUID. The producer does not read it.",
              javaType = "int")
    public static final String POINT_ID = "CamelQdrantPointId";

    /**
     * The maximum number of points that SIMILARITY_SEARCH returns. It wins over the maxResults option.
     */
    @Metadata(description = "The maximum number of points that SIMILARITY_SEARCH returns. It wins over the maxResults option.",
              javaType = "int")
    public static final String MAX_RESULTS = "CamelQdrantMaxResults";
}
