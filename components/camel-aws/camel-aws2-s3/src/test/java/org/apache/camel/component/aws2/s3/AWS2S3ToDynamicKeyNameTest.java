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

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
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
        when(s3Client.deleteObject(any(DeleteObjectRequest.class))).thenReturn(DeleteObjectResponse.builder().build());
        when(s3Client.listObjectsV2(any(ListObjectsV2Request.class))).thenReturn(ListObjectsV2Response.builder().build());
        when(s3Client.headBucket(any(HeadBucketRequest.class))).thenReturn(HeadBucketResponse.builder().build());
        context.getRegistry().bind("s3", s3Client);
        return context;
    }

    @Test
    public void testKeyNameFromHeader() {
        template.sendBodyAndHeaders("direct:key", "Hello", Map.of("key", "${header.other}.txt", "other", "report"));

        ArgumentCaptor<DeleteObjectRequest> captor = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(s3Client).deleteObject(captor.capture());
        assertEquals("mybucket", captor.getValue().bucket());
        // the key is the text of the header
        assertEquals("${header.other}.txt", captor.getValue().key());
    }

    @Test
    public void testBucketFromHeader() {
        template.sendBodyAndHeaders("direct:bucket", "Hello", Map.of("bucket", "b-${header.other}", "other", "report"));

        // the bucket is used by the producer with the text of the header
        ArgumentCaptor<ListObjectsV2Request> captor = ArgumentCaptor.forClass(ListObjectsV2Request.class);
        verify(s3Client).listObjectsV2(captor.capture());
        assertEquals("b-${header.other}", captor.getValue().bucket());
        // and the endpoint does not check a bucket that is evaluated for each message when it starts
        verify(s3Client, never()).headBucket(any(HeadBucketRequest.class));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:key")
                        .toD("aws2-s3://mybucket?amazonS3Client=#s3&operation=deleteObject&keyName=${header.key}");

                from("direct:bucket")
                        .toD("aws2-s3://${header.bucket}?amazonS3Client=#s3&operation=listObjects");
            }
        };
    }
}
