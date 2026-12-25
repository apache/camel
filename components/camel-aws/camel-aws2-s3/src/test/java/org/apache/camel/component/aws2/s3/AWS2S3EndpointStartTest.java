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

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.KeyValueIdempotentRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The endpoint starts its in-progress repository whatever the bucket checks at start do, and builds the service URL of
 * a path-style endpoint without a double dot.
 */
public class AWS2S3EndpointStartTest {

    private final S3Client s3Client = mock(S3Client.class);
    private final KeyValueIdempotentRepository repository = new KeyValueIdempotentRepository();
    private DefaultCamelContext context;

    @BeforeEach
    public void setUp() {
        when(s3Client.headBucket(any(HeadBucketRequest.class))).thenReturn(HeadBucketResponse.builder().build());
        context = new DefaultCamelContext();
        context.getRegistry().bind("s3", s3Client);
        context.getRegistry().bind("repo", repository);
        context.start();
    }

    @AfterEach
    public void tearDown() {
        context.stop();
    }

    @Test
    public void inProgressRepositoryIsStartedWithFileName() {
        assertInProgressRepositoryStarted(
                "aws2-s3://mybucket?amazonS3Client=#s3&fileName=a.txt&inProgressRepository=#repo");
    }

    @Test
    public void inProgressRepositoryIsStartedWithAnExistingBucket() {
        assertInProgressRepositoryStarted("aws2-s3://mybucket?amazonS3Client=#s3&inProgressRepository=#repo");
    }

    @Test
    public void inProgressRepositoryIsStartedWithABucketNameExpression() {
        assertInProgressRepositoryStarted(
                "aws2-s3://${header.bucket}?amazonS3Client=#s3&inProgressRepository=#repo");
    }

    @Test
    public void serviceUrlOfPathStyle() {
        AWS2S3Endpoint endpoint = context.getEndpoint(
                "aws2-s3://mybucket?amazonS3Client=#s3&region=eu-west-1&forcePathStyle=true", AWS2S3Endpoint.class);

        assertEquals("s3.eu-west-1.amazonaws.com/mybucket/", endpoint.getServiceUrl());
    }

    @Test
    public void serviceUrlOfVirtualHostedStyle() {
        AWS2S3Endpoint endpoint
                = context.getEndpoint("aws2-s3://mybucket?amazonS3Client=#s3&region=eu-west-1", AWS2S3Endpoint.class);

        assertEquals("mybucket.eu-west-1.s3.amazonaws.com/", endpoint.getServiceUrl());
    }

    private void assertInProgressRepositoryStarted(String uri) {
        // the context is started, so it starts the endpoint
        AWS2S3Endpoint endpoint = context.getEndpoint(uri, AWS2S3Endpoint.class);

        assertTrue(endpoint.isStarted());
        assertTrue(repository.isStarted());
    }
}
