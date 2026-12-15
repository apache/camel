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
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.models.GetObjectRequest;
import com.aliyun.sdk.service.oss2.models.GetObjectResult;
import com.aliyun.sdk.service.oss2.models.HeadObjectRequest;
import com.aliyun.sdk.service.oss2.models.HeadObjectResult;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Request;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Result;
import com.aliyun.sdk.service.oss2.models.ObjectSummary;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.oss.constants.OSSHeaders;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The consumer and getObject set the headers of the content encoding, the content disposition, the cache control and
 * the user metadata of an object. For an object without these values, the three text headers are empty texts. The user
 * metadata is an empty Map. The header of the content type is an empty text too, for an object without a content type.
 * The Map of headObject has the three text values.
 * <p>
 * The consumer starts no scheduler. The test of the consumer calls {@code poll()} itself, and the route runs on the
 * thread of the test.
 */
class ObjectMetadataHeadersTest extends CamelTestSupport {

    // the HTTP headers of the object that the client gives for a get and for a head
    private final Map<String, String> objectHeaders = new ConcurrentHashMap<>();

    @BindToRegistry("ossClient")
    OSSClient ossClient = ossClient();

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:getObject")
                        .to("alibaba-oss:bucket?operation=getObject&objectName=data.csv&ossClient=#ossClient");
                from("direct:headObject")
                        .to("alibaba-oss:bucket?operation=headObject&objectName=data.csv&ossClient=#ossClient");
            }
        };
    }

    @Test
    void getObjectSetsTheFourHeadersOfTheObject() {
        objectHasTheFourValues();

        Exchange exchange = template.send("direct:getObject", e -> e.getIn().setBody("sample_body"));

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getHeaders())
                .containsEntry(OSSHeaders.CONTENT_ENCODING, "gzip")
                .containsEntry(OSSHeaders.CONTENT_DISPOSITION, "attachment")
                .containsEntry(OSSHeaders.CACHE_CONTROL, "no-cache")
                .containsEntry(OSSHeaders.METADATA, Map.of("color", "blue"));
    }

    @Test
    void getObjectOfAnObjectWithoutTheValuesSetsEmptyTextsAndAnEmptyMap() {
        Exchange exchange = template.send("direct:getObject", e -> {
            e.getIn().setBody("sample_body");
            // the headers of an object that the route read before
            e.getIn().setHeader(OSSHeaders.CONTENT_TYPE, "text/csv");
            e.getIn().setHeader(OSSHeaders.CONTENT_ENCODING, "gzip");
            e.getIn().setHeader(OSSHeaders.CONTENT_DISPOSITION, "attachment");
            e.getIn().setHeader(OSSHeaders.CACHE_CONTROL, "no-cache");
            e.getIn().setHeader(OSSHeaders.METADATA, Map.of("color", "blue"));
        });

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getHeaders())
                .extractingByKeys(OSSHeaders.CONTENT_TYPE, OSSHeaders.CONTENT_ENCODING, OSSHeaders.CONTENT_DISPOSITION,
                        OSSHeaders.CACHE_CONTROL, OSSHeaders.METADATA)
                .containsExactly("", "", "", "", Map.of());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void consumerSetsTheFourHeadersOfTheObject(boolean includeBody) throws Exception {
        objectHasTheFourValues();
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("alibaba-oss:bucket?ossClient=#ossClient&startScheduler=false&includeBody=" + includeBody)
                        .routeId("oss")
                        .to("mock:result");
            }
        });

        assertThat(poll()).isEqualTo(1);

        mock.assertIsSatisfied();
        assertThat(mock.getExchanges().get(0).getMessage().getHeaders())
                .containsEntry(OSSHeaders.CONTENT_ENCODING, "gzip")
                .containsEntry(OSSHeaders.CONTENT_DISPOSITION, "attachment")
                .containsEntry(OSSHeaders.CACHE_CONTROL, "no-cache")
                .containsEntry(OSSHeaders.METADATA, Map.of("color", "blue"));
    }

    @Test
    void headObjectGivesTheThreeTextValuesOfTheObject() {
        objectHasTheFourValues();

        Exchange exchange = template.send("direct:headObject", e -> e.getIn().setBody("sample_body"));

        assertThat(exchange.getException()).isNull();
        @SuppressWarnings("unchecked")
        Map<String, Object> head = exchange.getMessage().getBody(Map.class);
        assertThat(head)
                .containsEntry("contentEncoding", "gzip")
                .containsEntry("contentDisposition", "attachment")
                .containsEntry("cacheControl", "no-cache");
    }

    private void objectHasTheFourValues() {
        objectHeaders.put("Content-Encoding", "gzip");
        objectHeaders.put("Content-Disposition", "attachment");
        objectHeaders.put("Cache-Control", "no-cache");
        objectHeaders.put("x-oss-meta-color", "blue");
    }

    /**
     * Lets the consumer poll once, and returns the number of objects that it consumed.
     */
    private int poll() throws Exception {
        return ((OSSConsumer) context.getRoute("oss").getConsumer()).poll();
    }

    // the HTTP headers of the object, in a Map that ignores the case of a name, as the client of the SDK gives them
    private Map<String, String> httpHeaders() {
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.putAll(objectHeaders);
        return headers;
    }

    private OSSClient ossClient() {
        OSSClient client = Mockito.mock(OSSClient.class);
        Mockito.when(client.listObjectsV2(Mockito.any(ListObjectsV2Request.class))).thenAnswer(i -> {
            ListObjectsV2Result result = Mockito.mock(ListObjectsV2Result.class);
            Mockito.when(result.contents()).thenReturn(List.of(ObjectSummary.newBuilder().key("data.csv").build()));
            return result;
        });
        Mockito.when(client.getObject(Mockito.any(GetObjectRequest.class))).thenAnswer(i -> GetObjectResult.newBuilder()
                .headers(httpHeaders())
                .innerBody(new ByteArrayInputStream("a,b".getBytes(StandardCharsets.UTF_8)))
                .build());
        Mockito.when(client.headObject(Mockito.any(HeadObjectRequest.class)))
                .thenAnswer(i -> HeadObjectResult.newBuilder().headers(httpHeaders()).build());
        return client;
    }
}
