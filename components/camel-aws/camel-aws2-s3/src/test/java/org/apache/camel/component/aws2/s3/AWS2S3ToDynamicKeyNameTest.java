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
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The key and the bucket of a dynamic uri (toD) are evaluated once, against the message, as with a static uri.
 */
public class AWS2S3ToDynamicKeyNameTest extends CamelTestSupport {

    private final S3Client s3Client = mock(S3Client.class);

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        when(s3Client.headObject(any(HeadObjectRequest.class))).thenReturn(HeadObjectResponse.builder().build());
        when(s3Client.headBucket(any(HeadBucketRequest.class))).thenReturn(HeadBucketResponse.builder().build());
        context.getRegistry().bind("s3", s3Client);
        return context;
    }

    @Test
    public void testKeyNameFromHeader() {
        template.sendBodyAndHeaders("direct:key", "Hello", Map.of("key", "${header.other}.txt", "other", "report"));

        ArgumentCaptor<HeadObjectRequest> captor = ArgumentCaptor.forClass(HeadObjectRequest.class);
        verify(s3Client).headObject(captor.capture());
        assertEquals("mybucket", captor.getValue().bucket());
        // the key is the text of the header
        assertEquals("${header.other}.txt", captor.getValue().key());
    }

    @Test
    public void testBucketFromHeader() {
        template.sendBodyAndHeaders("direct:bucket", "Hello", Map.of("bucket", "b-${header.other}", "other", "report"));

        // the bucket is checked once, by the producer, with the text of the header
        ArgumentCaptor<HeadBucketRequest> captor = ArgumentCaptor.forClass(HeadBucketRequest.class);
        verify(s3Client).headBucket(captor.capture());
        assertEquals("b-${header.other}", captor.getValue().bucket());
    }

    @Test
    public void testManyBucketsUseOneEndpoint() {
        template.sendBodyAndHeader("direct:bucket", "Hello", "bucket", "b1");
        template.sendBodyAndHeader("direct:bucket", "Hello", "bucket", "b2");

        ArgumentCaptor<HeadBucketRequest> captor = ArgumentCaptor.forClass(HeadBucketRequest.class);
        verify(s3Client, times(2)).headBucket(captor.capture());
        assertEquals(List.of("b1", "b2"), captor.getAllValues().stream().map(HeadBucketRequest::bucket).toList());
        // the endpoint keeps the expression as its bucket name, so it is reused (and its S3 client) for every bucket
        List<String> endpoints = context.getEndpoints().stream().filter(AWS2S3Endpoint.class::isInstance)
                .map(e -> ((AWS2S3Endpoint) e).getConfiguration().getBucketName()).toList();
        assertEquals(List.of("${header.bucket}"), endpoints);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:key")
                        .toD("aws2-s3://mybucket?amazonS3Client=#s3&operation=headObject&keyName=${header.key}");

                from("direct:bucket")
                        .toD("aws2-s3://${header.bucket}?amazonS3Client=#s3&operation=headBucket");
            }
        };
    }
}
