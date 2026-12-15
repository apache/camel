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

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.builder.NotifyBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.oss.constants.OSSHeaders;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.awaitility.Awaitility.await;

/**
 * The five values that describe an object, with the SDK client that the component creates from the options, not a mock:
 * the content type, the content encoding, the content disposition, the cache control and the user metadata. The client
 * sends its requests to a local server on 127.0.0.1, which each test starts and stops. The test uses a made-up region
 * and AccessKey pair.
 */
class ObjectMetadataRealClientTest extends CamelTestSupport {

    private static final String BUCKET = "test-bucket";
    // the content of an object with the five values. It is no gzip data, so a client that decodes it fails
    private static final byte[] CONTENT = "{\"a\":1}".getBytes(StandardCharsets.UTF_8);
    // the five values of that object, under the names of the HTTP headers of the server
    private static final Map<String, String> FIVE_VALUES = Map.of(
            "Content-Type", "application/json",
            "Content-Encoding", "gzip",
            "Content-Disposition", "attachment",
            "Cache-Control", "no-cache",
            "x-oss-meta-color", "blue");

    private FakeOssServer server;

    @TempDir
    Path dir;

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
            }
        };
    }

    @Test
    void putObjectSendsTheFiveValuesUnderTheirHttpHeaders() {
        send("putObject", "a,b", Map.of(
                OSSHeaders.OBJECT_NAME, "data.csv",
                OSSHeaders.CONTENT_TYPE, "text/csv",
                OSSHeaders.CONTENT_ENCODING, "gzip",
                OSSHeaders.CONTENT_DISPOSITION, "attachment",
                OSSHeaders.CACHE_CONTROL, "no-cache",
                OSSHeaders.METADATA, Map.of("color", "blue")));

        assertThat(server.headers(BUCKET, "data.csv")).containsOnly(
                entry("Content-Type", "text/csv"),
                entry("Content-Encoding", "gzip"),
                entry("Content-Disposition", "attachment"),
                entry("Cache-Control", "no-cache"),
                entry("x-oss-meta-color", "blue"));
    }

    @Test
    void putObjectOfAFileSendsTheFiveValuesUnderTheirHttpHeaders() throws Exception {
        File file = Files.writeString(dir.resolve("data.csv"), "a,b").toFile();

        send("putObject", file, Map.of(
                OSSHeaders.OBJECT_NAME, "data.csv",
                OSSHeaders.CONTENT_TYPE, "text/csv",
                OSSHeaders.CONTENT_ENCODING, "gzip",
                OSSHeaders.CONTENT_DISPOSITION, "attachment",
                OSSHeaders.CACHE_CONTROL, "no-cache",
                OSSHeaders.METADATA, Map.of("color", "blue")));

        assertThat(server.content(BUCKET, "data.csv")).isEqualTo("a,b".getBytes(StandardCharsets.UTF_8));
        assertThat(server.headers(BUCKET, "data.csv")).containsOnly(
                entry("Content-Type", "text/csv"),
                entry("Content-Encoding", "gzip"),
                entry("Content-Disposition", "attachment"),
                entry("Cache-Control", "no-cache"),
                entry("x-oss-meta-color", "blue"));
    }

    @Test
    void putObjectStoresTheContentTypeOfTheHeaderForANameWithAnotherExtension() {
        send("putObject", "a,b", Map.of(OSSHeaders.OBJECT_NAME, "data.dat", OSSHeaders.CONTENT_TYPE, "text/csv"));
        // for this name, the SDK client would derive text/plain
        send("putObject", "a,b", Map.of(OSSHeaders.OBJECT_NAME, "data.txt", OSSHeaders.CONTENT_TYPE, "text/csv"));

        assertThat(server.headers(BUCKET, "data.dat")).containsEntry("Content-Type", "text/csv");
        assertThat(server.headers(BUCKET, "data.txt")).containsEntry("Content-Type", "text/csv");
    }

    @Test
    void putObjectWithoutTheContentTypeHeaderStoresTheTypeOfTheExtension() {
        send("putObject", "a", Map.of(OSSHeaders.OBJECT_NAME, "a.txt"));
        send("putObject", "b", Map.of(OSSHeaders.OBJECT_NAME, "b.dat"));

        assertThat(server.headers(BUCKET, "a.txt")).containsEntry("Content-Type", "text/plain");
        assertThat(server.headers(BUCKET, "b.dat")).containsEntry("Content-Type", "application/octet-stream");
    }

    @Test
    void routeFromTheConsumerToPutObjectKeepsTheFiveValues() throws Exception {
        // a name without an extension, for which the SDK client derives application/octet-stream
        server.putObject(BUCKET, "in/data", CONTENT, FIVE_VALUES);
        NotifyBuilder done = new NotifyBuilder(context).whenDone(1).create();

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // one poll of the objects under in/, which stores each of them again under out/
                from(server.uri(BUCKET) + "&prefix=in/&initialDelay=0&delay=10&repeatCount=1")
                        .setHeader(OSSHeaders.OBJECT_NAME, header(OSSHeaders.OBJECT_KEY).regexReplaceAll("^in/", "out/"))
                        .to(server.uri(BUCKET) + "&operation=putObject");
            }
        });

        await("the exchange of the object is done").atMost(20, TimeUnit.SECONDS).until(done::matches);
        assertThat(server.content(BUCKET, "out/data")).isEqualTo(CONTENT);
        assertThat(server.headers(BUCKET, "out/data")).isEqualTo(FIVE_VALUES);
    }

    @Test
    void pollEnrichThenPutObjectKeepsNoOldValue() throws Exception {
        // an object with a content type only
        server.putObject(BUCKET, "in/data", CONTENT, Map.of("Content-Type", "text/plain"));

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // one poll of the objects under in/, which stores the polled object again under out/
                from("direct:pollEnrich")
                        .pollEnrich(server.uri(BUCKET) + "&prefix=in/&initialDelay=0", 20000)
                        .setHeader(OSSHeaders.OBJECT_NAME, header(OSSHeaders.OBJECT_KEY).regexReplaceAll("^in/", "out/"))
                        .to(server.uri(BUCKET) + "&operation=putObject");
            }
        });

        // the five headers of an object that the route read before
        send("pollEnrich", null, Map.of(
                OSSHeaders.CONTENT_TYPE, "application/json",
                OSSHeaders.CONTENT_ENCODING, "gzip",
                OSSHeaders.CONTENT_DISPOSITION, "attachment",
                OSSHeaders.CACHE_CONTROL, "no-cache",
                OSSHeaders.METADATA, Map.of("color", "blue")));

        assertThat(server.content(BUCKET, "out/data")).isEqualTo(CONTENT);
        assertThat(server.headers(BUCKET, "out/data")).isEqualTo(Map.of("Content-Type", "text/plain"));
    }

    @Test
    void getObjectAndHeadObjectGiveTheFiveValuesOfTheObject() {
        server.putObject(BUCKET, "data.json", CONTENT, FIVE_VALUES);

        Message got = send("getObject", null, Map.of(OSSHeaders.OBJECT_NAME, "data.json"));
        Message head = send("headObject", null, Map.of(OSSHeaders.OBJECT_NAME, "data.json"));

        assertThat(got.getBody()).isEqualTo(CONTENT);
        assertThat(got.getHeaders())
                .containsEntry(OSSHeaders.CONTENT_TYPE, "application/json")
                .containsEntry(OSSHeaders.CONTENT_ENCODING, "gzip")
                .containsEntry(OSSHeaders.CONTENT_DISPOSITION, "attachment")
                .containsEntry(OSSHeaders.CACHE_CONTROL, "no-cache")
                .containsEntry(OSSHeaders.METADATA, Map.of("color", "blue"));
        @SuppressWarnings("unchecked")
        Map<String, Object> headMap = head.getBody(Map.class);
        assertThat(headMap)
                .containsEntry("contentType", "application/json")
                .containsEntry("contentEncoding", "gzip")
                .containsEntry("contentDisposition", "attachment")
                .containsEntry("cacheControl", "no-cache")
                .containsEntry("metadata", Map.of("color", "blue"));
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
