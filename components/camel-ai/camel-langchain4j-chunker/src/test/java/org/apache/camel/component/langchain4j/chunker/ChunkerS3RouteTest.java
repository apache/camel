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
package org.apache.camel.component.langchain4j.chunker;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentParser;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Object;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * AWS S3 consumer routes with no bean and no processor, against an S3 client stub (no network): the chunker reads the
 * bytes the consumer gives by default, and, with includeBody=false and autocloseBody=false, the stream of the object,
 * which it closes, on success and when the parser fails.
 */
class ChunkerS3RouteTest extends CamelTestSupport {

    private final S3Stub s3 = new S3Stub();

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("s3", s3);
        registry.bind("failingParser", (DocumentParser) stream -> {
            try {
                stream.readNBytes(5);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            throw new IllegalStateException("cannot parse");
        });
        registry.bind("textParser", (DocumentParser) stream -> {
            try {
                return Document.from(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    @Test
    void theBytesOfAnObject() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:bytes");
        mock.expectedMessageCount(1);
        s3.put("bytes", "foxes.txt", ChunkerSplittersTest.FOXES);

        mock.assertIsSatisfied();
        assertThat(mock.getReceivedExchanges().get(0).getMessage().getBody(List.class)).containsExactly(
                "One red fox. Two red foxes.", "Two red foxes. Three red foxes.", "Four red foxes.");
    }

    @Test
    void theStreamOfAnObjectIsClosedByTheChunker() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:stream");
        mock.expectedMessageCount(1);
        TrackingStream stream = s3.put("stream", "foxes.txt", ChunkerSplittersTest.FOXES);

        mock.assertIsSatisfied();
        assertThat(mock.getReceivedExchanges().get(0).getMessage().getBody(List.class)).hasSize(3);
        assertThat(stream.closed).isTrue();
    }

    @Test
    void theStreamOfAnObjectIsClosedWhenTheParserFails() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:failed");
        mock.expectedMessageCount(1);
        TrackingStream stream = s3.put("failing", "foxes.pdf", ChunkerSplittersTest.FOXES);

        mock.assertIsSatisfied();
        assertThat(mock.getReceivedExchanges().get(0).getProperty("CamelExceptionCaught", Exception.class))
                .hasMessage("cannot parse");
        await().atMost(20, TimeUnit.SECONDS).until(() -> stream.closed);
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("aws2-s3://bytes?amazonS3Client=#s3&initialDelay=0&delay=10")
                        .chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).end())
                        .to("mock:bytes");

                // the route owns the stream: no stream caching, which would read it first
                from("aws2-s3://stream?amazonS3Client=#s3&includeBody=false&autocloseBody=false&initialDelay=0&delay=10")
                        .streamCache(false)
                        .chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).parser("#textParser").end())
                        .to("mock:stream");

                from("aws2-s3://failing?amazonS3Client=#s3&includeBody=false&autocloseBody=false&initialDelay=0&delay=10")
                        .streamCache(false)
                        .onException(IllegalStateException.class).handled(true).to("mock:failed").end()
                        .chunk(chunker().recursive().maxSegmentSize(32).parser("#failingParser").end());
            }
        };
    }

    /** A stream that tells whether it was closed. */
    static final class TrackingStream extends ByteArrayInputStream {
        volatile boolean closed;

        TrackingStream(String text) {
            super(text.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }

    /** The objects of the buckets, each got once: the consumer deletes it after reading it. */
    static final class S3Stub implements S3Client {
        private final Map<String, Map<String, TrackingStream>> buckets = new ConcurrentHashMap<>();
        private final List<String> deleted = new CopyOnWriteArrayList<>();

        TrackingStream put(String bucket, String key, String content) {
            TrackingStream stream = new TrackingStream(content);
            buckets.computeIfAbsent(bucket, b -> new ConcurrentHashMap<>()).put(key, stream);
            return stream;
        }

        @Override
        public HeadBucketResponse headBucket(HeadBucketRequest request) {
            return HeadBucketResponse.builder().build();
        }

        @Override
        public ListObjectsV2Response listObjectsV2(ListObjectsV2Request request) {
            Map<String, TrackingStream> objects = buckets.getOrDefault(request.bucket(), Map.of());
            List<S3Object> contents = objects.keySet().stream()
                    .filter(key -> !deleted.contains(request.bucket() + "/" + key))
                    .map(key -> S3Object.builder().key(key).size(1L).build()).toList();
            return ListObjectsV2Response.builder().contents(contents).isTruncated(false).build();
        }

        @Override
        public ResponseInputStream<GetObjectResponse> getObject(GetObjectRequest request) {
            InputStream stream = buckets.get(request.bucket()).get(request.key());
            return new ResponseInputStream<>(GetObjectResponse.builder().build(), AbortableInputStream.create(stream));
        }

        @Override
        public DeleteObjectResponse deleteObject(DeleteObjectRequest request) {
            deleted.add(request.bucket() + "/" + request.key());
            return DeleteObjectResponse.builder().build();
        }

        @Override
        public String serviceName() {
            return "s3";
        }

        @Override
        public void close() {
        }
    }
}
