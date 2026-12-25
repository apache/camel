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
package org.apache.camel.component.aws2.s3.transform;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.spi.TransformerKey;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.model.CopyObjectResponse;
import software.amazon.awssdk.services.s3.model.CopyObjectResult;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsResponse;
import software.amazon.awssdk.services.s3.model.ObjectStorageClass;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Object;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AWS2S3JsonDataTypeTransformerTest {

    private static final String TRANSFORMER_NAME = "aws2-s3:application-json";

    private final DefaultCamelContext camelContext = new DefaultCamelContext();

    private final AWS2S3JsonDataTypeTransformer transformer = new AWS2S3JsonDataTypeTransformer();

    private Exchange transform(Object body) {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(body);
        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));
        return exchange;
    }

    @Test
    void shouldTransformListObjectsResponse() throws Exception {
        ListObjectsResponse response = ListObjectsResponse.builder()
                .name("my-bucket")
                .prefix("docs/")
                .maxKeys(1000)
                .isTruncated(false)
                .contents(List.of(
                        S3Object.builder().key("docs/a.txt").eTag("etag-a").size(10L).build(),
                        S3Object.builder().key("docs/b.txt").eTag("etag-b").size(20L).build()))
                .build();

        Exchange exchange = transform(response);

        assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals("my-bucket", json.getString("Name"));
        assertEquals("docs/", json.getString("Prefix"));
        assertEquals(1000, json.getInteger("MaxKeys"));
        assertFalse(json.getBoolean("IsTruncated"));
        assertFalse(json.containsKey("sdkHttpResponse"));
        assertFalse(json.containsKey("responseMetadata"));
        // the SDK leaves CommonPrefixes unset: an auto-construct list is omitted
        assertFalse(json.containsKey("CommonPrefixes"));
        JsonArray contents = json.getJsonArray("Contents");
        assertEquals(2, contents.size());
        assertEquals("docs/a.txt", contents.getJsonObject(0).getString("Key"));
        assertEquals("etag-a", contents.getJsonObject(0).getString("ETag"));
        assertEquals(10L, contents.getJsonObject(0).getLong("Size"));
        assertFalse(contents.getJsonObject(0).containsKey("ChecksumAlgorithm"));
        assertEquals("docs/b.txt", contents.getJsonObject(1).getString("Key"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformCopyObjectResponse() throws Exception {
        CopyObjectResponse response = CopyObjectResponse.builder()
                .copyObjectResult(CopyObjectResult.builder()
                        .eTag("etag-copy")
                        .lastModified(Instant.ofEpochSecond(1767323045L, 123_000_000))
                        .build())
                .versionId("v1")
                .build();

        Exchange exchange = transform(response);

        assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals("v1", json.getString("VersionId"));
        JsonObject result = json.getJsonObject("CopyObjectResult");
        assertEquals("etag-copy", result.getString("ETag"));
        assertEquals(1767323045123L, result.getLong("LastModified"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformPutObjectResponse() throws Exception {
        PutObjectResponse response = PutObjectResponse.builder().eTag("etag-put").versionId("v2").build();

        Exchange exchange = transform(response);

        assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals("etag-put", json.getString("ETag"));
        assertEquals("v2", json.getString("VersionId"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformDeleteObjectResponse() throws Exception {
        DeleteObjectResponse response = DeleteObjectResponse.builder().deleteMarker(true).versionId("v3").build();

        Exchange exchange = transform(response);

        assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertTrue(json.getBoolean("DeleteMarker"));
        assertEquals("v3", json.getString("VersionId"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformListOfS3Objects() throws Exception {
        List<S3Object> objects = List.of(
                S3Object.builder().key("a.txt").size(1L).build(),
                S3Object.builder().key("b.txt").size(2L).build());

        Exchange exchange = transform(objects);

        assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonArray json = (JsonArray) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(2, json.size());
        assertEquals("a.txt", json.getJsonObject(0).getString("Key"));
        assertEquals(1L, json.getJsonObject(0).getLong("Size"));
        assertEquals("b.txt", json.getJsonObject(1).getString("Key"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldWriteEnumMembersAsAwsStringValue() throws Exception {
        S3Object object = S3Object.builder().key("a.txt").storageClass(ObjectStorageClass.STANDARD_IA).build();

        Exchange exchange = transform(object);

        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals("STANDARD_IA", json.getString("StorageClass"));
    }

    @Test
    void shouldPassThroughInputStream() {
        ByteArrayInputStream stream = new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8));

        Exchange exchange = transform(stream);

        assertSame(stream, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldKeepContentTypeOnPassThrough() {
        ByteArrayInputStream stream = new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8));
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setHeader(Exchange.CONTENT_TYPE, "text/plain");
        exchange.getMessage().setBody(stream);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        assertSame(stream, exchange.getMessage().getBody());
        assertEquals("text/plain", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughString() {
        String json = "{\"key\":\"value\"}";

        Exchange exchange = transform(json);

        assertSame(json, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughBytes() {
        byte[] bytes = "{\"key\":\"value\"}".getBytes(StandardCharsets.UTF_8);

        Exchange exchange = transform(bytes);

        assertSame(bytes, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughNullBody() {
        Exchange exchange = transform(null);

        assertNull(exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughOtherBody() {
        for (Object body : List.of(Boolean.TRUE, Map.of("key", "value"), 42)) {
            Exchange exchange = transform(body);

            assertSame(body, exchange.getMessage().getBody());
            assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
        }
    }

    @Test
    void shouldLookupDataTypeTransformer() {
        Transformer resolved = camelContext.getTransformerRegistry().resolveTransformer(new TransformerKey(TRANSFORMER_NAME));

        assertNotNull(resolved);
        assertEquals(AWS2S3JsonDataTypeTransformer.class, resolved.getClass());
    }

    @Test
    void theBodyTypesSayTheBody() {
        BodyTypes bodyTypes = AWS2S3JsonDataTypeTransformer.class.getAnnotation(BodyTypes.class);
        assertEquals(List.of(Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.LIST, Carrier.POJO),
                List.of(bodyTypes.transformerIn().value()));
        assertEquals(Carrier.TEXT, bodyTypes.transformerOut().value()[0]);
        assertEquals(String.class.getCanonicalName(), bodyTypes.transformerOut().javaType());
        assertEquals("json", bodyTypes.transformerOut().format());

        ListObjectsResponse response = ListObjectsResponse.builder().name("bucket").build();
        List<S3Object> objects = List.of(S3Object.builder().key("a.txt").build());
        String json = "{\"key\":\"value\"}";
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ByteArrayInputStream stream = new ByteArrayInputStream(bytes);
        Map<String, String> map = Map.of("key", "value");

        for (Object body : List.of(response, objects, json, bytes, stream, map)) {
            Exchange exchange = transform(body);
            if (body == json || body == bytes || body == stream || body == map) {
                assertSame(body, exchange.getMessage().getBody(), body.getClass().getName());
                assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
            } else {
                assertInstanceOf(String.class, exchange.getMessage().getBody(), body.getClass().getName());
                assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
            }
        }

        Exchange exchange = transform(null);
        assertNull(exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }
}
