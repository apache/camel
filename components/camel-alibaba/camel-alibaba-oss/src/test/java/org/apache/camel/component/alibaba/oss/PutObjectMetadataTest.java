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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.models.PutObjectRequest;
import com.aliyun.sdk.service.oss2.models.PutObjectResult;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.oss.constants.OSSHeaders;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * putObject stores the values of the five headers that describe an object: the content type, the content encoding, the
 * content disposition, the cache control and the user metadata. The tests put a text and a file. A header that is not
 * set, blank or an empty Map sets nothing. So does an exchange property with the name of a header. putObject stores a
 * user metadata name or value that is a number as its text. A user metadata header with another value that is no Map
 * fails the put before a request. So does an entry without a name or without a value. putObject ignores the headers of
 * the content MD5 and of the content length, which the consumer sets.
 */
class PutObjectMetadataTest extends CamelTestSupport {

    // the requests that the client got for putObject, and for putObjectFromFile
    private final List<PutObjectRequest> requests = new CopyOnWriteArrayList<>();
    private final List<PutObjectRequest> fileRequests = new CopyOnWriteArrayList<>();

    @BindToRegistry("ossClient")
    OSSClient ossClient = recordingClient();

    @TempDir
    Path dir;

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:put").to("alibaba-oss:bucket?operation=putObject&objectName=data.csv&ossClient=#ossClient");
            }
        };
    }

    @Test
    void putObjectOfATextStoresTheFiveValuesOfTheHeaders() {
        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody("a,b");
            setFiveHeaders(e.getIn());
        });

        assertThat(exchange.getException()).isNull();
        assertThat(fileRequests).isEmpty();
        assertThat(requests).hasSize(1);
        assertHasTheFiveValues(requests.get(0));
    }

    @Test
    void putObjectWithoutTheHeadersSetsNoneOfTheValues() {
        Exchange exchange = template.send("direct:put", e -> e.getIn().setBody("a,b"));

        assertThat(exchange.getException()).isNull();
        assertThat(requests).hasSize(1);
        // the SDK client derives a content type later, only for a request that has none
        assertThat(requests.get(0).headers())
                .doesNotContainKeys("Content-Type", "Content-Encoding", "Content-Disposition", "Cache-Control");
        assertThat(requests.get(0).metadata()).isEmpty();
    }

    @Test
    void blankContentTypeHeaderSetsNoContentType() {
        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody("a,b");
            e.getIn().setHeader(OSSHeaders.CONTENT_TYPE, " ");
        });

        assertThat(exchange.getException()).isNull();
        assertThat(requests).hasSize(1);
        assertThat(requests.get(0).headers()).doesNotContainKey("Content-Type");
    }

    @ParameterizedTest
    @MethodSource("emptyUserMetadataHeaders")
    void blankTextHeadersAndAnEmptyUserMetadataHeaderSetNoneOfTheValues(Object metadata) {
        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody("a,b");
            e.getIn().setHeader(OSSHeaders.CONTENT_TYPE, " ");
            e.getIn().setHeader(OSSHeaders.CONTENT_ENCODING, " ");
            e.getIn().setHeader(OSSHeaders.CONTENT_DISPOSITION, " ");
            e.getIn().setHeader(OSSHeaders.CACHE_CONTROL, " ");
            e.getIn().setHeader(OSSHeaders.METADATA, metadata);
        });

        assertThat(exchange.getException()).isNull();
        assertThat(requests).hasSize(1);
        assertHasNoneOfTheFiveValues(requests.get(0));
    }

    @Test
    void exchangePropertiesWithTheNamesOfTheHeadersSetNoneOfTheValues() {
        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody("a,b");
            e.setProperty(OSSHeaders.CONTENT_TYPE, "text/csv");
            e.setProperty(OSSHeaders.CONTENT_ENCODING, "gzip");
            e.setProperty(OSSHeaders.CONTENT_DISPOSITION, "attachment");
            e.setProperty(OSSHeaders.CACHE_CONTROL, "no-cache");
            e.setProperty(OSSHeaders.METADATA, Map.of("color", "blue"));
        });

        assertThat(exchange.getException()).isNull();
        assertThat(requests).hasSize(1);
        assertHasNoneOfTheFiveValues(requests.get(0));
    }

    @Test
    void putObjectSendsNoContentMd5AndNoContentLengthOfTheHeaders() {
        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody("a,b");
            // the values of another object, as the consumer sets them
            e.getIn().setHeader(OSSHeaders.CONTENT_MD5, "XUFAKrxLKna5cZ2REBfFkg==");
            e.getIn().setHeader(OSSHeaders.CONTENT_LENGTH, 10L);
        });

        assertThat(exchange.getException()).isNull();
        assertThat(requests).hasSize(1);
        assertThat(requests.get(0).headers()).doesNotContainKeys("Content-MD5", "Content-Length");
    }

    @Test
    void putObjectOfAFileStoresTheFiveValuesOfTheHeaders() throws Exception {
        File file = Files.writeString(dir.resolve("data.csv"), "a,b").toFile();

        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody(file);
            setFiveHeaders(e.getIn());
        });

        assertThat(exchange.getException()).isNull();
        assertThat(requests).isEmpty();
        assertThat(fileRequests).hasSize(1);
        assertHasTheFiveValues(fileRequests.get(0));
    }

    @Test
    void userMetadataNameAndValueThatAreNumbersAreStoredAsTexts() {
        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody("a,b");
            e.getIn().setHeader(OSSHeaders.METADATA, Map.of("count", 3, 7, "seven"));
        });

        assertThat(exchange.getException()).isNull();
        assertThat(requests).hasSize(1);
        assertThat(requests.get(0).metadata()).isEqualTo(Map.of("count", "3", "7", "seven"));
    }

    @Test
    void userMetadataHeaderThatIsATextFailsBeforeTheRequest() {
        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody("a,b");
            e.getIn().setHeader(OSSHeaders.METADATA, "color=blue");
        });

        assertThat(exchange.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The CamelAlibabaOssMetadata header must be a Map, but it is a java.lang.String");
        Mockito.verifyNoInteractions(ossClient);
    }

    @Test
    void userMetadataHeaderThatIsAnArrayFailsBeforeTheRequest() {
        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody("a,b");
            e.getIn().setHeader(OSSHeaders.METADATA, new String[] { "color=blue" });
        });

        assertThat(exchange.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The CamelAlibabaOssMetadata header must be a Map, but it is a java.lang.String[]");
        Mockito.verifyNoInteractions(ossClient);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void userMetadataEntryWithoutANameFailsBeforeTheRequest(String name) {
        Map<String, Object> metadata = new HashMap<>();
        metadata.put(name, "blue");

        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody("a,b");
            e.getIn().setHeader(OSSHeaders.METADATA, metadata);
        });

        assertThat(exchange.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The CamelAlibabaOssMetadata header has an entry without a name");
        Mockito.verifyNoInteractions(ossClient);
    }

    @Test
    void userMetadataWithoutAValueFailsBeforeTheRequest() {
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("color", null);

        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody("a,b");
            e.getIn().setHeader(OSSHeaders.METADATA, metadata);
        });

        assertThat(exchange.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The CamelAlibabaOssMetadata header has no value for the name color");
        Mockito.verifyNoInteractions(ossClient);
    }

    // an empty text, a blank text and an empty Map
    static Stream<Object> emptyUserMetadataHeaders() {
        return Stream.of("", " ", Map.of());
    }

    // the five headers, as the consumer or getObject sets them for an object
    private static void setFiveHeaders(Message message) {
        message.setHeader(OSSHeaders.CONTENT_TYPE, "text/csv");
        message.setHeader(OSSHeaders.CONTENT_ENCODING, "gzip");
        message.setHeader(OSSHeaders.CONTENT_DISPOSITION, "attachment");
        message.setHeader(OSSHeaders.CACHE_CONTROL, "no-cache");
        message.setHeader(OSSHeaders.METADATA, Map.of("color", "blue"));
    }

    private static void assertHasTheFiveValues(PutObjectRequest request) {
        assertThat(request)
                .extracting(PutObjectRequest::contentType, PutObjectRequest::contentEncoding,
                        PutObjectRequest::contentDisposition, PutObjectRequest::cacheControl, PutObjectRequest::metadata)
                .containsExactly("text/csv", "gzip", "attachment", "no-cache", Map.of("color", "blue"));
    }

    private static void assertHasNoneOfTheFiveValues(PutObjectRequest request) {
        // the SDK client derives a content type later, only for a request that has none
        assertThat(request.headers())
                .doesNotContainKeys("Content-Type", "Content-Encoding", "Content-Disposition", "Cache-Control");
        assertThat(request.metadata()).isEmpty();
    }

    private OSSClient recordingClient() {
        OSSClient client = Mockito.mock(OSSClient.class);
        Mockito.when(client.putObjectFromFile(Mockito.any(PutObjectRequest.class), Mockito.any(File.class)))
                .thenAnswer(i -> record(fileRequests, i.getArgument(0)));
        Mockito.when(client.putObject(Mockito.any(PutObjectRequest.class)))
                .thenAnswer(i -> record(requests, i.getArgument(0)));
        return client;
    }

    private static PutObjectResult record(List<PutObjectRequest> list, PutObjectRequest request) {
        list.add(request);
        return Mockito.mock(PutObjectResult.class);
    }
}
