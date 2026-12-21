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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;

import com.google.protobuf.Struct;
import io.pinecone.clients.Index;
import io.pinecone.clients.Pinecone;
import io.pinecone.proto.DeleteResponse;
import io.pinecone.proto.FetchResponse;
import io.pinecone.proto.UpdateResponse;
import io.pinecone.proto.UpsertResponse;
import io.pinecone.unsigned_indices_model.QueryResponseWithUnsignedIndices;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.NoSuchHeaderException;
import org.apache.camel.support.DefaultProducer;
import org.openapitools.db_control.client.model.CollectionModel;
import org.openapitools.db_control.client.model.DeletionProtection;
import org.openapitools.db_control.client.model.IndexModel;

public class PineconeVectorDbProducer extends DefaultProducer {
    // the number of matches of QUERY and QUERY_BY_ID without the CamelPineconeQueryTopK header, as camel-weaviate
    private static final int DEFAULT_QUERY_TOP_K = 10;
    private static final String VECTOR_TYPES = "a List of numbers, such as Float or Double, a float[] or a double[]";

    private Pinecone client;
    private ExecutorService executor;

    public PineconeVectorDbProducer(PineconeVectorDbEndpoint endpoint) {
        super(endpoint);
    }

    @Override
    public PineconeVectorDbEndpoint getEndpoint() {
        return (PineconeVectorDbEndpoint) super.getEndpoint();
    }

    @Override
    public void doStart() throws Exception {
        super.doStart();

        this.client = getEndpoint().getClient();
    }

    @Override
    public void process(Exchange exchange) {
        final Message in = exchange.getMessage();
        // header take precedence
        final PineconeVectorDbAction action = in.getHeader(PineconeVectorDbHeaders.ACTION,
                getEndpoint().getConfiguration().getAction(), PineconeVectorDbAction.class);

        try {
            if (action == null) {
                throw new NoSuchHeaderException("The action is a required header", exchange, PineconeVectorDbHeaders.ACTION);
            }

            switch (action) {
                case CREATE_COLLECTION:
                    createCollection(exchange);
                    break;
                case CREATE_SERVERLESS_INDEX:
                    createServerlessIndex(exchange);
                    break;
                case CREATE_POD_INDEX:
                    createPodIndex(exchange);
                    break;
                case UPSERT:
                    upsert(exchange);
                    break;
                case UPDATE:
                    update(exchange);
                    break;
                case DELETE_INDEX:
                    deleteIndex(exchange);
                    break;
                case DELETE_COLLECTION:
                    deleteCollection(exchange);
                    break;
                case FETCH:
                    fetch(exchange);
                    break;
                case QUERY:
                    query(exchange);
                    break;
                case QUERY_BY_ID:
                    queryById(exchange);
                    break;
                case DELETE_BY_ID:
                    deleteByIds(exchange);
                    break;
                default:
                    throw new UnsupportedOperationException("Unsupported action: " + action.name());
            }
        } catch (Exception e) {
            exchange.setException(e);
        }
    }

    // ***************************************
    //
    // Actions
    //
    // ***************************************

    private void createCollection(Exchange exchange) throws Exception {
        final Message in = exchange.getMessage();

        // header can override default value
        String indexName = in.getHeader(PineconeVectorDbHeaders.INDEX_NAME, getEndpoint().getConfiguration().getIndexName(),
                String.class);
        String collectionName
                = in.getHeader(PineconeVectorDbHeaders.COLLECTION_NAME, getEndpoint().getCollection(), String.class);

        CollectionModel result = this.client.createCollection(collectionName, indexName);

        populateCollectionResponse(result, exchange);

    }

    private void createServerlessIndex(Exchange exchange) throws Exception {
        final Message in = exchange.getMessage();

        String indexName = getEndpoint().getConfiguration().getIndexName();
        String collectionSimilarityMetricName = getEndpoint().getConfiguration().getCollectionSimilarityMetric();

        String collectionCloudName = getEndpoint().getConfiguration().getCloud();
        String collectionCloudRegionName = getEndpoint().getConfiguration().getCloudRegion();
        int collectionDimension = PineconeVectorDb.DEFAULT_COLLECTION_DIMENSION;

        if (getEndpoint().getConfiguration().getCollectionDimension() != null) {
            collectionDimension = getEndpoint().getConfiguration().getCollectionDimension().intValue();
        }

        if (in.getHeader(PineconeVectorDbHeaders.INDEX_NAME, String.class) != null) {
            indexName = in.getHeader(PineconeVectorDbHeaders.INDEX_NAME, String.class);
        }

        if (in.getHeader(PineconeVectorDbHeaders.COLLECTION_SIMILARITY_METRIC, String.class) != null) {
            collectionSimilarityMetricName = in.getHeader(PineconeVectorDbHeaders.COLLECTION_SIMILARITY_METRIC, String.class);
        }

        if (in.getHeader(PineconeVectorDbHeaders.COLLECTION_DIMENSION, Integer.class) != null) {
            collectionDimension = in.getHeader(PineconeVectorDbHeaders.COLLECTION_DIMENSION, Integer.class);
        }
        if (in.getHeader(PineconeVectorDbHeaders.COLLECTION_CLOUD, String.class) != null) {
            collectionCloudName = in.getHeader(PineconeVectorDbHeaders.COLLECTION_CLOUD, String.class);
        }

        if (in.getHeader(PineconeVectorDbHeaders.COLLECTION_CLOUD_REGION, String.class) != null) {
            collectionCloudRegionName = in.getHeader(PineconeVectorDbHeaders.COLLECTION_CLOUD_REGION, String.class);
        }

        IndexModel result = this.client.createServerlessIndex(indexName, collectionSimilarityMetricName, collectionDimension,
                collectionCloudName, collectionCloudRegionName, DeletionProtection.DISABLED);

        populateIndexResponse(result, exchange);

    }

    private void createPodIndex(Exchange exchange) throws Exception {
        final Message in = exchange.getMessage();
        String indexName = getEndpoint().getConfiguration().getIndexName();
        String collectionSimilarityMetricName = getEndpoint().getConfiguration().getCollectionSimilarityMetric();
        int collectionDimension = PineconeVectorDb.DEFAULT_COLLECTION_DIMENSION;

        if (getEndpoint().getConfiguration().getCollectionDimension() != null) {
            collectionDimension = getEndpoint().getConfiguration().getCollectionDimension().intValue();
        }

        if (in.getHeader(PineconeVectorDbHeaders.INDEX_NAME, String.class) != null) {
            indexName = in.getHeader(PineconeVectorDbHeaders.INDEX_NAME, String.class);
        }

        if (in.getHeader(PineconeVectorDbHeaders.COLLECTION_SIMILARITY_METRIC, String.class) != null) {
            collectionSimilarityMetricName = in.getHeader(PineconeVectorDbHeaders.COLLECTION_SIMILARITY_METRIC, String.class);
        }

        if (in.getHeader(PineconeVectorDbHeaders.COLLECTION_DIMENSION, Integer.class) != null) {
            collectionDimension = in.getHeader(PineconeVectorDbHeaders.COLLECTION_DIMENSION, Integer.class);
        }

        String indexPodType = in.getHeader(PineconeVectorDbHeaders.INDEX_POD_TYPE, String.class);
        String indexPodEnv = in.getHeader(PineconeVectorDbHeaders.INDEX_POD_ENVIRONMENT, String.class);
        // the client lower-cases the metric of a serverless index, but not of a pod index
        if (collectionSimilarityMetricName != null) {
            collectionSimilarityMetricName = collectionSimilarityMetricName.toLowerCase(Locale.ROOT);
        }

        IndexModel result = this.client.createPodsIndex(indexName, collectionDimension,
                indexPodEnv, indexPodType, collectionSimilarityMetricName);

        populateIndexResponse(result, exchange);

    }

    private void upsert(Exchange exchange) throws Exception {
        final Message in = exchange.getMessage();
        List<Float> elements = toVector(exchange);
        String indexName = getEndpoint().getConfiguration().getIndexName();
        if (in.getHeader(PineconeVectorDbHeaders.INDEX_NAME, String.class) != null) {
            indexName = in.getHeader(PineconeVectorDbHeaders.INDEX_NAME, String.class);
        }
        String indexId = in.getHeader(PineconeVectorDbHeaders.INDEX_ID, String.class);
        if (indexId == null) {
            // a random id, as the pinecone:embeddings transformer gives, in the header so the caller knows it
            indexId = UUID.randomUUID().toString();
            in.setHeader(PineconeVectorDbHeaders.INDEX_ID, indexId);
        }
        String namespace = in.getHeader(PineconeVectorDbHeaders.NAMESPACE, String.class);
        // such as the text_segment the pinecone:embeddings transformer sets, which the pinecone:rag transformer reads
        Struct metadata = in.getHeader(PineconeVectorDbHeaders.METADATA, Struct.class);

        Index index = this.client.getIndexConnection(indexName);

        UpsertResponse result = index.upsert(indexId, elements, null, null, metadata, namespace);

        populateUpsertResponse(result, exchange);

    }

    private void update(Exchange exchange) throws Exception {
        final Message in = exchange.getMessage();
        List<Float> elements = toVector(exchange);
        String indexName = getEndpoint().getConfiguration().getIndexName();

        if (in.getHeader(PineconeVectorDbHeaders.INDEX_NAME, String.class) != null) {
            indexName = in.getHeader(PineconeVectorDbHeaders.INDEX_NAME, String.class);
        }
        String indexId = in.getHeader(PineconeVectorDbHeaders.INDEX_ID, String.class);
        String namespace = in.getHeader(PineconeVectorDbHeaders.NAMESPACE, String.class);
        // the fields of the metadata to set, such as the text_segment the pinecone:embeddings transformer sets
        Struct metadata = in.getHeader(PineconeVectorDbHeaders.METADATA, Struct.class);
        Index index = this.client.getIndexConnection(indexName);

        UpdateResponse result = index.update(indexId, elements, metadata, namespace, null, null);

        populateUpdateResponse(result, exchange);

    }

    private void deleteIndex(Exchange exchange) throws Exception {
        final Message in = exchange.getMessage();
        String indexName = getEndpoint().getConfiguration().getIndexName();

        if (in.getHeader(PineconeVectorDbHeaders.INDEX_NAME, String.class) != null) {
            indexName = in.getHeader(PineconeVectorDbHeaders.INDEX_NAME, String.class);
        }
        this.client.deleteIndex(indexName);
    }

    private void deleteCollection(Exchange exchange) throws Exception {
        final Message in = exchange.getMessage();
        String collectionName
                = in.getHeader(PineconeVectorDbHeaders.COLLECTION_NAME, getEndpoint().getCollection(), String.class);
        this.client.deleteCollection(collectionName);
    }

    private void deleteByIds(Exchange exchange) throws Exception {
        final Message in = exchange.getMessage();
        List elements = in.getMandatoryBody(List.class);
        String indexName = getEndpoint().getConfiguration().getIndexName();

        if (in.getHeader(PineconeVectorDbHeaders.INDEX_NAME, String.class) != null) {
            indexName = in.getHeader(PineconeVectorDbHeaders.INDEX_NAME, String.class);
        }

        String namespace = in.getHeader(PineconeVectorDbHeaders.NAMESPACE, String.class);
        Index index = this.client.getIndexConnection(indexName);

        DeleteResponse result
                = index.deleteByIds(elements, namespace);

        populateDeleteResponse(result, exchange);
    }

    private void fetch(Exchange exchange) throws Exception {
        final Message in = exchange.getMessage();
        List elements = in.getMandatoryBody(List.class);
        String indexName = getEndpoint().getConfiguration().getIndexName();

        if (in.getHeader(PineconeVectorDbHeaders.INDEX_NAME, String.class) != null) {
            indexName = in.getHeader(PineconeVectorDbHeaders.INDEX_NAME, String.class);
        }

        String namespace = in.getHeader(PineconeVectorDbHeaders.NAMESPACE, String.class);
        Index index = this.client.getIndexConnection(indexName);

        FetchResponse result
                = index.fetch(elements, namespace);

        populateFetchResponse(result, exchange);
    }

    private void query(Exchange exchange) throws Exception {
        final Message in = exchange.getMessage();
        List<Float> elements = toVector(exchange);
        String indexName = getEndpoint().getConfiguration().getIndexName();

        if (in.getHeader(PineconeVectorDbHeaders.INDEX_NAME, String.class) != null) {
            indexName = in.getHeader(PineconeVectorDbHeaders.INDEX_NAME, String.class);
        }

        int topK = in.getHeader(PineconeVectorDbHeaders.QUERY_TOP_K, DEFAULT_QUERY_TOP_K, Integer.class);
        Index index = this.client.getIndexConnection(indexName);

        // Optional arguments, can be null
        String namespace = in.getHeader(PineconeVectorDbHeaders.NAMESPACE, String.class);
        Struct filter = in.getHeader(PineconeVectorDbHeaders.QUERY_FILTER, Struct.class);
        boolean includeValues = (in.getHeader(PineconeVectorDbHeaders.QUERY_INCLUDE_VALUES, Boolean.class) == null)
                ? false : in.getHeader(PineconeVectorDbHeaders.QUERY_INCLUDE_VALUES, Boolean.class);
        boolean includeMetadata = (in.getHeader(PineconeVectorDbHeaders.QUERY_INCLUDE_METADATA, Boolean.class) == null)
                ? false : in.getHeader(PineconeVectorDbHeaders.QUERY_INCLUDE_METADATA, Boolean.class);

        QueryResponseWithUnsignedIndices result
                = index.queryByVector(topK, elements, namespace, filter, includeValues, includeMetadata);

        populateQueryResponse(result, exchange);
    }

    private void queryById(Exchange exchange) throws Exception {
        final Message in = exchange.getMessage();

        // Check to see if indexName is stored in the header, if it is not, check the configuration
        String indexName = getEndpoint().getConfiguration().getIndexName();

        if (in.getHeader(PineconeVectorDbHeaders.INDEX_NAME, String.class) != null) {
            indexName = in.getHeader(PineconeVectorDbHeaders.INDEX_NAME, String.class);
        }

        int topK = in.getHeader(PineconeVectorDbHeaders.QUERY_TOP_K, DEFAULT_QUERY_TOP_K, Integer.class);
        Index index = this.client.getIndexConnection(indexName);

        String indexId = in.getHeader(PineconeVectorDbHeaders.INDEX_ID, String.class);

        // Optional arguments, can be null
        String namespace = in.getHeader(PineconeVectorDbHeaders.NAMESPACE, String.class);
        Struct filter = in.getHeader(PineconeVectorDbHeaders.QUERY_FILTER, Struct.class);
        boolean includeValues = (in.getHeader(PineconeVectorDbHeaders.QUERY_INCLUDE_VALUES, Boolean.class) == null)
                ? false : in.getHeader(PineconeVectorDbHeaders.QUERY_INCLUDE_VALUES, Boolean.class);
        boolean includeMetadata = (in.getHeader(PineconeVectorDbHeaders.QUERY_INCLUDE_METADATA, Boolean.class) == null)
                ? false : in.getHeader(PineconeVectorDbHeaders.QUERY_INCLUDE_METADATA, Boolean.class);

        QueryResponseWithUnsignedIndices result
                = index.queryByVectorId(topK, indexId, namespace, filter, includeValues, includeMetadata);

        populateQueryResponse(result, exchange);
    }

    // ***************************************
    //
    // Helpers
    //
    // ***************************************

    /**
     * The vector in the body of UPSERT, UPDATE and QUERY: a List of numbers, such as the List of Double a JSON array
     * unmarshals to, or another body Camel converts to a List, such as a float[] or a double[]. The Pinecone SDK takes
     * a List of Float.
     */
    private static List<Float> toVector(Exchange exchange) throws InvalidPayloadException {
        final Message in = exchange.getMessage();
        List<?> elements = in.getBody(List.class);
        if (elements == null) {
            throw new InvalidPayloadException(exchange, List.class, in, "the vector must be " + VECTOR_TYPES);
        }
        List<Float> vector = new ArrayList<>(elements.size());
        for (Object element : elements) {
            if (!(element instanceof Number number)) {
                // the type only, not the value, which comes from the message
                throw new IllegalArgumentException(
                        "Vector element at index " + vector.size() + " is "
                                                   + (element == null ? "null" : "a " + element.getClass().getName())
                                                   + ": the vector must be " + VECTOR_TYPES);
            }
            vector.add(number.floatValue());
        }
        return vector;
    }

    private void populateCollectionResponse(CollectionModel r, Exchange exchange) {
        Message out = exchange.getMessage();
        out.setBody(r);
    }

    private void populateFetchResponse(FetchResponse r, Exchange exchange) {
        Message out = exchange.getMessage();
        out.setBody(r);
    }

    private void populateIndexResponse(IndexModel r, Exchange exchange) {
        Message out = exchange.getMessage();
        out.setBody(r);
    }

    private void populateUpsertResponse(UpsertResponse r, Exchange exchange) {
        Message out = exchange.getMessage();
        out.setBody(r);
    }

    private void populateUpdateResponse(UpdateResponse r, Exchange exchange) {
        Message out = exchange.getMessage();
        out.setBody(r);
    }

    private void populateQueryResponse(QueryResponseWithUnsignedIndices r, Exchange exchange) {
        Message out = exchange.getMessage();
        out.setBody(r);
    }

    private void populateDeleteResponse(DeleteResponse r, Exchange exchange) {
        Message out = exchange.getMessage();
        out.setBody(r);
    }
}
