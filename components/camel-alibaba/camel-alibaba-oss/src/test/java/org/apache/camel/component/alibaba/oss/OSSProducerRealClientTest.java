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
package org.apache.camel.component.alibaba.oss;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.aliyun.sdk.service.oss2.exceptions.ServiceException;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.oss.FakeOssServer.Request;
import org.apache.camel.component.alibaba.oss.constants.OSSHeaders;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * The seven operations of the producer, with the SDK client that the component creates from the options, not a mock.
 * The client sends its requests to a local server on 127.0.0.1, which each test starts and stops. The test uses a
 * made-up region and AccessKey pair.
 */
class OSSProducerRealClientTest extends CamelTestSupport {

    private static final String BUCKET = "test-bucket";
    private static final String OTHER_BUCKET = "other-bucket";

    @TempDir
    Path tempDir;

    private FakeOssServer server;

    @Override
    protected void setupResources() throws Exception {
        super.setupResources();
        server = new FakeOssServer();
    }

    @Override
    protected void cleanupResources() throws Exception {
        if (server != null) {
            server.close();
        }
        super.cleanupResources();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:putObject").to(server.uri(BUCKET) + "&operation=putObject");
                from("direct:getObject").to(server.uri(BUCKET) + "&operation=getObject");
                from("direct:headObject").to(server.uri(BUCKET) + "&operation=headObject");
                from("direct:deleteObject").to(server.uri(BUCKET) + "&operation=deleteObject");
                from("direct:listObjects").to(server.uri(BUCKET) + "&operation=listObjects");
                from("direct:listBuckets").to(server.uri(BUCKET) + "&operation=listBuckets");
                // the bucket of the endpoint is the destination of the copy
                from("direct:copyObject").to(server.uri(OTHER_BUCKET) + "&operation=copyObject");
            }
        };
    }

    @Test
    void putObjectStoresTheBytesOfATextAByteArrayAStreamAndAFile() throws Exception {
        Path file = Files.write(tempDir.resolve("file.bin"), new byte[] { 5, 6, 7 });

        send("putObject", "Grüße", Map.of(OSSHeaders.OBJECT_NAME, "text.txt"));
        send("putObject", new byte[] { 0, 1, (byte) 0xff }, Map.of(OSSHeaders.OBJECT_NAME, "bytes.bin"));
        send("putObject", new ByteArrayInputStream(new byte[] { 2, 3, 4 }), Map.of(OSSHeaders.OBJECT_NAME, "stream.bin"));
        send("putObject", file.toFile(), Map.of(OSSHeaders.OBJECT_NAME, "file.bin"));

        assertThat(server.content(BUCKET, "text.txt")).isEqualTo("Grüße".getBytes(StandardCharsets.UTF_8));
        assertThat(server.content(BUCKET, "bytes.bin")).isEqualTo(new byte[] { 0, 1, (byte) 0xff });
        assertThat(server.content(BUCKET, "stream.bin")).isEqualTo(new byte[] { 2, 3, 4 });
        assertThat(server.content(BUCKET, "file.bin")).isEqualTo(new byte[] { 5, 6, 7 });
    }

    @Test
    void putObjectIsSignedWithTheOptionsAndHasTheBucketAndKeyInThePath() {
        send("putObject", "content", Map.of(OSSHeaders.OBJECT_NAME, "dir/a.txt"));

        assertThat(server.requests())
                .extracting(Request::method, Request::path, Request::accessKeyId, Request::region)
                .containsExactly(tuple("PUT", "/" + BUCKET + "/dir/a.txt", FakeOssServer.ACCESS_KEY_ID,
                        FakeOssServer.REGION));
    }

    @Test
    void getObjectGivesTheBytesAndTheKeyOfTheObject() {
        server.putObject(BUCKET, "a.txt", new byte[] { 1, 2, 3 });

        Message message = send("getObject", null, Map.of(OSSHeaders.OBJECT_NAME, "a.txt"));

        assertThat(message.getBody()).isEqualTo(new byte[] { 1, 2, 3 });
        assertThat(message.getHeader(OSSHeaders.OBJECT_KEY)).isEqualTo("a.txt");
    }

    @Test
    void headObjectGivesTheLengthOfTheObject() {
        server.putObject(BUCKET, "a.txt", new byte[] { 1, 2, 3, 4, 5 });

        Message message = send("headObject", null, Map.of(OSSHeaders.OBJECT_NAME, "a.txt"));

        @SuppressWarnings("unchecked")
        Map<String, Object> head = message.getBody(Map.class);
        assertThat(head).containsEntry("contentLength", 5L);
    }

    @Test
    void deleteObjectRemovesTheObject() {
        server.putObject(BUCKET, "a.txt", new byte[] { 1 });
        server.putObject(BUCKET, "b.txt", new byte[] { 2 });

        send("deleteObject", null, Map.of(OSSHeaders.OBJECT_NAME, "a.txt"));

        assertThat(server.keys(BUCKET)).containsExactly("b.txt");
    }

    @Test
    void copyObjectStoresACopyWithTheSameBytes() {
        server.putObject(BUCKET, "a.txt", new byte[] { 1, 2, 3 });

        send("copyObject", null, Map.of(
                OSSHeaders.SOURCE_BUCKET_NAME, BUCKET,
                OSSHeaders.SOURCE_OBJECT_NAME, "a.txt",
                OSSHeaders.OBJECT_NAME, "copy.txt"));

        assertThat(server.content(OTHER_BUCKET, "copy.txt")).isEqualTo(new byte[] { 1, 2, 3 });
        assertThat(server.content(BUCKET, "a.txt")).isEqualTo(new byte[] { 1, 2, 3 });
    }

    @Test
    void listObjectsGivesTheObjectsUnderThePrefixUpToTheLimit() {
        // the key outside the prefix comes first, so a listing without the prefix gives it
        server.putObject(BUCKET, "a/d.txt", new byte[] { 4 });
        server.putObject(BUCKET, "in/a.txt", new byte[] { 1 });
        server.putObject(BUCKET, "in/b.txt", new byte[] { 2, 2 });
        server.putObject(BUCKET, "in/c.txt", new byte[] { 3 });

        Message message = send("listObjects", null, Map.of(OSSHeaders.PREFIX, "in/", OSSHeaders.MAX_KEYS, 2));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> objects = message.getBody(List.class);
        assertThat(objects).extracting(object -> object.get("objectKey"), object -> object.get("size"))
                .containsExactly(tuple("in/a.txt", 1L), tuple("in/b.txt", 2L));
        assertThat(message.getHeader(OSSHeaders.NEXT_CONTINUATION_TOKEN, String.class))
                .as("the token for the next objects").isNotEmpty();
    }

    @Test
    void listBucketsGivesTheBuckets() {
        server.putObject(BUCKET, "a.txt", new byte[] { 1 });
        server.putObject(OTHER_BUCKET, "b.txt", new byte[] { 2 });

        Message message = send("listBuckets", null, Map.of());

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> buckets = message.getBody(List.class);
        assertThat(buckets).extracting(bucket -> bucket.get("name")).containsExactlyInAnyOrder(BUCKET, OTHER_BUCKET);
    }

    @Test
    void keyWithSpecialCharactersIsTheSameForPutListGetAndDelete() {
        // a slash, a space, a plus sign, a percent sign and a letter that is not ASCII
        String key = "dir/a b+c%20é.txt";

        send("putObject", "special", Map.of(OSSHeaders.OBJECT_NAME, key));
        assertThat(server.keys(BUCKET)).containsExactly(key);
        assertThat(server.content(BUCKET, key)).isEqualTo("special".getBytes(StandardCharsets.UTF_8));

        Message listed = send("listObjects", null, Map.of(OSSHeaders.PREFIX, "dir/"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> objects = listed.getBody(List.class);
        assertThat(objects).extracting(object -> object.get("objectKey")).containsExactly(key);

        Message got = send("getObject", null, Map.of(OSSHeaders.OBJECT_NAME, key));
        assertThat(got.getBody()).isEqualTo("special".getBytes(StandardCharsets.UTF_8));

        send("deleteObject", null, Map.of(OSSHeaders.OBJECT_NAME, key));
        assertThat(server.keys(BUCKET)).isEmpty();
    }

    @Test
    void getObjectOfAKeyThatDoesNotExistFailsWithTheServiceExceptionOfTheSdk() {
        Exchange exchange = template.send("direct:getObject",
                e -> e.getIn().setHeader(OSSHeaders.OBJECT_NAME, "missing.txt"));

        ServiceException cause = exchange.getException(ServiceException.class);
        assertThat(cause).as("the ServiceException of the SDK in the exception of the exchange").isNotNull();
        assertThat(cause.statusCode()).isEqualTo(404);
        assertThat(cause.errorCode()).isEqualTo("NoSuchKey");
    }

    /**
     * Sends the body and the headers to the route of the operation. Asserts that the exchange did not fail, and returns
     * its message.
     */
    private Message send(String operation, Object body, Map<String, Object> headers) {
        Exchange exchange = template.send("direct:" + operation, e -> {
            e.getIn().setBody(body);
            e.getIn().getHeaders().putAll(headers);
        });
        assertThat(exchange.getException()).as("the exception of the exchange").isNull();
        return exchange.getMessage();
    }
}
