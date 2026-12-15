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
package org.apache.camel.component.aws2.s3.integration;

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.InputStream;
import java.util.Random;
import java.util.UUID;

import org.apache.camel.EndpointInject;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.aws2.s3.AWS2S3Constants;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.infra.aws2.clients.AWSSDKClientUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteBucketRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A stream whose length is not known, larger than partSize, is uploaded part by part with multiPartUpload=true, and the
 * object has the content of the stream.
 */
public class S3UploadInputStreamOfUnknownLengthMultipartIT extends Aws2S3Base {

    // the minimum part size of S3
    private static final int PART_SIZE = 5 * 1024 * 1024;

    private static final String KEY = "unknown-length.bin";

    // a bucket of its own, as test classes can run at the same time against the same S3 service
    private final String bucketName = "unknown-length-" + UUID.randomUUID();

    @EndpointInject("mock:result")
    private MockEndpoint result;

    @AfterEach
    public void deleteBucket() {
        try (S3Client client = AWSSDKClientUtils.newS3Client()) {
            client.deleteObject(DeleteObjectRequest.builder().bucket(bucketName).key(KEY).build());
            client.deleteBucket(DeleteBucketRequest.builder().bucket(bucketName).build());
        } catch (NoSuchBucketException e) {
            // the upload did not create it
        }
    }

    @Test
    public void sendStreamOfUnknownLength() throws Exception {
        byte[] payload = new byte[2 * PART_SIZE + 12345];
        new Random(42).nextBytes(payload);
        // a stream that can be read once, whose length cannot be found without reading it, as a network stream
        InputStream stream = new FilterInputStream(new ByteArrayInputStream(payload)) {
            @Override
            public boolean markSupported() {
                return false;
            }
        };

        result.expectedMessageCount(1);

        Exchange out = template.send("direct:upload", exchange -> {
            exchange.getIn().setHeader(AWS2S3Constants.KEY, KEY);
            exchange.getIn().setBody(stream);
        });
        assertFalse(out.isFailed(), () -> "upload failed: " + out.getException());
        // the ETag of an object uploaded in parts ends with the number of parts
        String etag = out.getMessage().getHeader(AWS2S3Constants.E_TAG, String.class);
        assertNotNull(etag);
        assertTrue(etag.replace("\"", "").endsWith("-3"), () -> "not uploaded in 3 parts: " + etag);

        MockEndpoint.assertIsSatisfied(context);

        try (S3Client client = AWSSDKClientUtils.newS3Client()) {
            byte[] stored = client.getObjectAsBytes(GetObjectRequest.builder().bucket(bucketName)
                    .key(KEY).build()).asByteArray();
            assertArrayEquals(payload, stored);
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // without stream caching, the producer receives the stream itself, whose length is not known
                context.setStreamCaching(false);

                from("direct:upload")
                        .toF("aws2-s3://%s?autoCreateBucket=true&multiPartUpload=true&partSize=%d", bucketName, PART_SIZE)
                        .to("mock:result");
            }
        };
    }
}
