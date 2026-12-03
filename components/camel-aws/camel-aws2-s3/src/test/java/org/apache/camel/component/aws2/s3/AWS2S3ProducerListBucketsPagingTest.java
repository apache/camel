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
package org.apache.camel.component.aws2.s3;

import java.util.List;

import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import software.amazon.awssdk.http.SdkHttpResponse;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.Bucket;
import software.amazon.awssdk.services.s3.model.ListBucketsRequest;
import software.amazon.awssdk.services.s3.model.ListBucketsResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * listBuckets reads the continuation token and the page size from the headers, passes them to S3 as the continuation
 * token and maxBuckets of the request, and sets the token of the next page back on the out message, removing it on the
 * last page.
 */
class AWS2S3ProducerListBucketsPagingTest {

    @Mock
    private AWS2S3Endpoint endpoint;

    @Mock
    private AWS2S3Configuration configuration;

    @Mock
    private S3Client s3Client;

    private AWS2S3Producer producer;
    private DefaultCamelContext camelContext;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        camelContext = new DefaultCamelContext();

        when(endpoint.getConfiguration()).thenReturn(configuration);
        when(endpoint.getCamelContext()).thenReturn(camelContext);
        when(endpoint.getS3Client()).thenReturn(s3Client);
        when(configuration.getOperation()).thenReturn(AWS2S3Operations.listBuckets);

        producer = new AWS2S3Producer(endpoint);
    }

    @Test
    void theTokenAndThePageSizeAreSentAndTheNextTokenComesBack() throws Exception {
        when(s3Client.listBuckets(any(ListBucketsRequest.class)))
                .thenReturn((ListBucketsResponse) ListBucketsResponse.builder()
                        .buckets(Bucket.builder().name("first").build(), Bucket.builder().name("second").build())
                        .continuationToken("page-2")
                        .sdkHttpResponse(httpStatus(200))
                        .build());

        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getIn().setHeader(AWS2S3Constants.CONTINUATION_TOKEN, "page-1");
        exchange.getIn().setHeader(AWS2S3Constants.MAX_KEYS, 2);

        producer.process(exchange);

        ArgumentCaptor<ListBucketsRequest> request = ArgumentCaptor.forClass(ListBucketsRequest.class);
        verify(s3Client).listBuckets(request.capture());
        assertEquals("page-1", request.getValue().continuationToken());
        assertEquals(2, request.getValue().maxBuckets());

        assertEquals(2, exchange.getMessage().getBody(List.class).size());
        assertEquals("page-2", exchange.getMessage().getHeader(AWS2S3Constants.CONTINUATION_TOKEN));
        assertEquals(Boolean.TRUE, exchange.getMessage().getHeader(AWS2S3Constants.IS_TRUNCATED));
    }

    @Test
    void theLastPageRemovesTheTokenAndIsNotTruncated() throws Exception {
        when(s3Client.listBuckets(any(ListBucketsRequest.class)))
                .thenReturn((ListBucketsResponse) ListBucketsResponse.builder()
                        .buckets(Bucket.builder().name("last").build())
                        .sdkHttpResponse(httpStatus(200))
                        .build());

        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getIn().setHeader(AWS2S3Constants.CONTINUATION_TOKEN, "page-2");

        producer.process(exchange);

        ArgumentCaptor<ListBucketsRequest> request = ArgumentCaptor.forClass(ListBucketsRequest.class);
        verify(s3Client).listBuckets(request.capture());
        assertEquals("page-2", request.getValue().continuationToken());
        assertNull(request.getValue().maxBuckets(), "no page size header, so none is sent");

        assertNull(exchange.getMessage().getHeader(AWS2S3Constants.CONTINUATION_TOKEN),
                "the header is removed on the last page, so a route that loops on it stops");
        assertEquals(Boolean.FALSE, exchange.getMessage().getHeader(AWS2S3Constants.IS_TRUNCATED));
    }

    @Test
    void withoutTheHeadersNothingIsSentForThePaging() throws Exception {
        when(s3Client.listBuckets(any(ListBucketsRequest.class)))
                .thenReturn((ListBucketsResponse) ListBucketsResponse.builder()
                        .buckets(Bucket.builder().name("only").build())
                        .sdkHttpResponse(httpStatus(200))
                        .build());

        Exchange exchange = new DefaultExchange(camelContext);

        producer.process(exchange);

        ArgumentCaptor<ListBucketsRequest> request = ArgumentCaptor.forClass(ListBucketsRequest.class);
        verify(s3Client).listBuckets(request.capture());
        assertNull(request.getValue().continuationToken());
        assertNull(request.getValue().maxBuckets());
        assertEquals(Boolean.FALSE, exchange.getMessage().getHeader(AWS2S3Constants.IS_TRUNCATED));
    }

    private static SdkHttpResponse httpStatus(int statusCode) {
        return SdkHttpResponse.builder().statusCode(statusCode).build();
    }
}
