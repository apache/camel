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

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Object;

import static org.assertj.core.api.Assertions.assertThat;

class AWS2S3ConsumerIncludeFoldersTest extends CamelTestSupport {

    private FakeS3Server s3;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        s3 = new FakeS3Server("bkt");
        s3.start();
        return super.createCamelContext();
    }

    @AfterEach
    void stopServer() {
        if (s3 != null) {
            s3.stop();
        }
    }

    private String s3Uri(String options) {
        return "aws2-s3://bkt?accessKey=xxx&secretKey=yyy&region=us-east-1&overrideEndpoint=true&forcePathStyle=true"
               + "&uriEndpointOverride=" + s3.endpoint() + "&startScheduler=false" + options;
    }

    private AWS2S3Consumer startRoute(String options) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(s3Uri(options)).routeId("s3")
                        .convertBodyTo(String.class)
                        .to("mock:result");
            }
        });
        return (AWS2S3Consumer) context.getRoute("s3").getConsumer();
    }

    @Test
    void zeroByteTrailingSlashKeyWithNonDirectoryContentTypeIsSkippedWhenIncludeFoldersFalse() throws Exception {
        s3.put("dir/", "", "binary/octet-stream");
        s3.put("dir/a.txt", "hello", "text/plain");
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("hello");
        mock.expectedPropertyReceived(Exchange.BATCH_INDEX, 0);
        mock.expectedPropertyReceived(Exchange.BATCH_SIZE, 1);
        mock.expectedPropertyReceived(Exchange.BATCH_COMPLETE, true);
        AWS2S3Consumer consumer = startRoute("&includeFolders=false");

        int polled = consumer.poll();

        assertThat(polled).isEqualTo(1);
        mock.assertIsSatisfied();
        assertThat(s3.gets("dir/")).isZero();
        assertThat(s3.heads("dir/")).isZero();
        assertThat(s3.contains("dir/")).isTrue();
        assertThat(consumer.getEndpoint().getInProgressRepository().contains("dir/")).isFalse();
    }

    @Test
    void zeroByteTrailingSlashKeyIsSkippedBeforeHeadWhenIgnoreBodyTrue() throws Exception {
        s3.put("dir/", "", "binary/octet-stream");
        s3.put("dir/a.txt", "hello", "text/plain");
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);
        mock.expectedHeaderReceived(AWS2S3Constants.KEY, "dir/a.txt");
        AWS2S3Consumer consumer = startRoute("&includeFolders=false&ignoreBody=true");

        int polled = consumer.poll();

        assertThat(polled).isEqualTo(1);
        mock.assertIsSatisfied();
        assertThat(s3.heads("dir/")).isZero();
        assertThat(s3.gets()).isZero();
        assertThat(s3.contains("dir/")).isTrue();
    }

    @Test
    void zeroByteTrailingSlashKeyIsConsumedWhenIncludeFoldersTrue() throws Exception {
        s3.put("dir/", "", "binary/octet-stream");
        s3.put("dir/a.txt", "hello", "text/plain");
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedHeaderValuesReceivedInAnyOrder(AWS2S3Constants.KEY, "dir/", "dir/a.txt");
        AWS2S3Consumer consumer = startRoute("");

        int polled = consumer.poll();

        assertThat(polled).isEqualTo(2);
        mock.assertIsSatisfied();
        assertThat(mock.getReceivedExchanges())
                .extracting(exchange -> exchange.getMessage().getHeader(AWS2S3Constants.KEY, String.class))
                .containsExactly("dir/", "dir/a.txt");
    }

    @Test
    void nonEmptyTrailingSlashKeyIsConsumedWhenIncludeFoldersFalse() throws Exception {
        s3.put("dir/", "data", "binary/octet-stream");
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("data");
        AWS2S3Consumer consumer = startRoute("&includeFolders=false");

        int polled = consumer.poll();

        assertThat(polled).isEqualTo(1);
        mock.assertIsSatisfied();
    }

    @Test
    void zeroByteNonTrailingSlashFileIsConsumedWhenIncludeFoldersFalse() throws Exception {
        s3.put("empty.txt", "", "binary/octet-stream");
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("");
        mock.expectedHeaderReceived(AWS2S3Constants.KEY, "empty.txt");
        AWS2S3Consumer consumer = startRoute("&includeFolders=false");

        int polled = consumer.poll();

        assertThat(polled).isEqualTo(1);
        mock.assertIsSatisfied();
    }

    @Test
    void applicationXDirectoryContentTypeWithoutTrailingSlashIsStillSkipped() throws Exception {
        s3.put("folder-marker", "", "application/x-directory");
        s3.put("a.txt", "hello", "text/plain");
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("hello");
        AWS2S3Consumer consumer = startRoute("&includeFolders=false");

        int polled = consumer.poll();

        assertThat(polled).isEqualTo(1);
        mock.assertIsSatisfied();
        assertThat(s3.contains("folder-marker")).isTrue();
        assertThat(consumer.getEndpoint().getInProgressRepository().contains("folder-marker")).isFalse();
    }

    @Test
    void applicationXDirectoryContentTypeWithoutTrailingSlashIsStillSkippedWithIgnoreBody() throws Exception {
        s3.put("folder-marker", "", "application/x-directory");
        s3.put("a.txt", "hello", "text/plain");
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);
        mock.expectedHeaderReceived(AWS2S3Constants.KEY, "a.txt");
        AWS2S3Consumer consumer = startRoute("&includeFolders=false&ignoreBody=true");

        int polled = consumer.poll();

        assertThat(polled).isEqualTo(1);
        mock.assertIsSatisfied();
        assertThat(s3.heads("folder-marker")).isEqualTo(1);
        assertThat(s3.contains("folder-marker")).isTrue();
    }

    @Test
    void trailingSlashKeyWithNullSizeIsNotSkippedBeforeGet() throws Exception {
        AWS2S3Endpoint endpoint = context.getEndpoint(s3Uri("&includeFolders=false&deleteAfterRead=false"),
                AWS2S3Endpoint.class);
        List<String> receivedKeys = new CopyOnWriteArrayList<>();
        S3Client client = new S3Client() {
            @Override
            public ListObjectsV2Response listObjectsV2(ListObjectsV2Request request) {
                return ListObjectsV2Response.builder()
                        .contents(S3Object.builder().key("dir/").build())
                        .isTruncated(false)
                        .build();
            }

            @Override
            public <T> T getObject(GetObjectRequest request, ResponseTransformer<GetObjectResponse, T> transformer) {
                GetObjectResponse response = GetObjectResponse.builder()
                        .contentType("binary/octet-stream")
                        .contentLength(0L)
                        .build();
                @SuppressWarnings("unchecked")
                T answer = (T) new ResponseInputStream<>(response, new ByteArrayInputStream(new byte[0]));
                return answer;
            }

            @Override
            public DeleteObjectResponse deleteObject(DeleteObjectRequest request) {
                return DeleteObjectResponse.builder().build();
            }

            @Override
            public String serviceName() {
                return SERVICE_NAME;
            }

            @Override
            public void close() {
                // noop
            }
        };
        AWS2S3Consumer consumer = new AWS2S3Consumer(
                endpoint,
                exchange -> receivedKeys.add(exchange.getMessage().getHeader(AWS2S3Constants.KEY, String.class))) {
            @Override
            protected S3Client getAmazonS3Client() {
                return client;
            }
        };
        consumer.start();
        try {
            int polled = consumer.poll();

            assertThat(polled).isEqualTo(1);
            assertThat(receivedKeys).containsExactly("dir/");
        } finally {
            consumer.stop();
        }
    }
}
