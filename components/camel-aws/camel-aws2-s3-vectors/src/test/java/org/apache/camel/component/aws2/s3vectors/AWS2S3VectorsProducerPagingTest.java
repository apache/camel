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

import java.util.List;

import org.apache.camel.Exchange;
import org.apache.camel.Producer;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import software.amazon.awssdk.services.s3vectors.S3VectorsClient;
import software.amazon.awssdk.services.s3vectors.model.ListIndexesRequest;
import software.amazon.awssdk.services.s3vectors.model.ListIndexesResponse;
import software.amazon.awssdk.services.s3vectors.model.ListVectorBucketsRequest;
import software.amazon.awssdk.services.s3vectors.model.ListVectorBucketsResponse;
import software.amazon.awssdk.services.s3vectors.model.QueryVectorsRequest;
import software.amazon.awssdk.services.s3vectors.model.QueryVectorsResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * listVectorBuckets, listVectorIndexes and queryVectors read the pagination token from the headers and leave the token
 * of the next page behind, so a route can walk a result set that does not fit in one answer.
 */
class AWS2S3VectorsProducerPagingTest {

    private DefaultCamelContext context;
    private S3VectorsClient client;

    @BeforeEach
    void setup() {
        client = Mockito.mock(S3VectorsClient.class);
        context = new DefaultCamelContext();
        context.getRegistry().bind("client", client);
        context.start();
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    @Test
    void listVectorBucketsSendsTheTokenAndThePageSize() throws Exception {
        when(client.listVectorBuckets(any(ListVectorBucketsRequest.class)))
                .thenReturn(ListVectorBucketsResponse.builder().vectorBuckets(List.of()).nextToken("page-2").build());

        Exchange exchange = exchange();
        exchange.getIn().setHeader(AWS2S3VectorsConstants.NEXT_TOKEN, "page-1");
        exchange.getIn().setHeader(AWS2S3VectorsConstants.MAX_RESULTS, 25);

        send(AWS2S3VectorsOperations.listVectorBuckets, exchange);

        ArgumentCaptor<ListVectorBucketsRequest> captor = ArgumentCaptor.forClass(ListVectorBucketsRequest.class);
        Mockito.verify(client).listVectorBuckets(captor.capture());
        assertThat(captor.getValue().nextToken()).isEqualTo("page-1");
        assertThat(captor.getValue().maxResults()).isEqualTo(25);

        assertThat(exchange.getMessage().getHeader(AWS2S3VectorsConstants.NEXT_TOKEN)).isEqualTo("page-2");
        assertThat(exchange.getMessage().getHeader(AWS2S3VectorsConstants.IS_TRUNCATED)).isEqualTo(true);
    }

    @Test
    void theLastPageDropsTheToken() throws Exception {
        when(client.listVectorBuckets(any(ListVectorBucketsRequest.class)))
                .thenReturn(ListVectorBucketsResponse.builder().vectorBuckets(List.of()).build());

        Exchange exchange = exchange();
        exchange.getIn().setHeader(AWS2S3VectorsConstants.NEXT_TOKEN, "page-1");

        send(AWS2S3VectorsOperations.listVectorBuckets, exchange);

        assertThat(exchange.getMessage().getHeader(AWS2S3VectorsConstants.NEXT_TOKEN)).isNull();
        assertThat(exchange.getMessage().getHeader(AWS2S3VectorsConstants.IS_TRUNCATED)).isEqualTo(false);
    }

    @Test
    void listVectorIndexesSendsTheTokenAndThePageSize() throws Exception {
        when(client.listIndexes(any(ListIndexesRequest.class)))
                .thenReturn(ListIndexesResponse.builder().indexes(List.of()).nextToken("page-2").build());

        Exchange exchange = exchange();
        exchange.getIn().setHeader(AWS2S3VectorsConstants.NEXT_TOKEN, "page-1");
        exchange.getIn().setHeader(AWS2S3VectorsConstants.MAX_RESULTS, 10);

        send(AWS2S3VectorsOperations.listVectorIndexes, exchange);

        ArgumentCaptor<ListIndexesRequest> captor = ArgumentCaptor.forClass(ListIndexesRequest.class);
        Mockito.verify(client).listIndexes(captor.capture());
        assertThat(captor.getValue().nextToken()).isEqualTo("page-1");
        assertThat(captor.getValue().maxResults()).isEqualTo(10);
        assertThat(captor.getValue().vectorBucketName()).isEqualTo("bucket-a");

        assertThat(exchange.getMessage().getHeader(AWS2S3VectorsConstants.NEXT_TOKEN)).isEqualTo("page-2");
        assertThat(exchange.getMessage().getHeader(AWS2S3VectorsConstants.IS_TRUNCATED)).isEqualTo(true);
    }

    @Test
    void queryVectorsPagesWithTheTokenOnly() throws Exception {
        when(client.queryVectors(any(QueryVectorsRequest.class)))
                .thenReturn(QueryVectorsResponse.builder().vectors(List.of()).nextToken("page-2").build());

        Exchange exchange = exchange();
        exchange.getIn().setBody(List.of(0.1f, 0.2f));
        exchange.getIn().setHeader(AWS2S3VectorsConstants.NEXT_TOKEN, "page-1");

        send(AWS2S3VectorsOperations.queryVectors, exchange);

        ArgumentCaptor<QueryVectorsRequest> captor = ArgumentCaptor.forClass(QueryVectorsRequest.class);
        Mockito.verify(client).queryVectors(captor.capture());
        assertThat(captor.getValue().nextToken()).isEqualTo("page-1");

        assertThat(exchange.getMessage().getHeader(AWS2S3VectorsConstants.NEXT_TOKEN)).isEqualTo("page-2");
        assertThat(exchange.getMessage().getHeader(AWS2S3VectorsConstants.IS_TRUNCATED)).isEqualTo(true);
    }

    private Exchange exchange() {
        return new DefaultExchange(context);
    }

    private void send(AWS2S3VectorsOperations operation, Exchange exchange) throws Exception {
        AWS2S3VectorsEndpoint endpoint = context.getEndpoint(
                "aws2-s3-vectors://bucket-a?vectorIndexName=index-a&operation=" + operation
                                                             + "&s3VectorsClient=#client",
                AWS2S3VectorsEndpoint.class);
        Producer producer = endpoint.createProducer();
        producer.start();
        try {
            producer.process(exchange);
        } finally {
            producer.stop();
        }
    }
}
