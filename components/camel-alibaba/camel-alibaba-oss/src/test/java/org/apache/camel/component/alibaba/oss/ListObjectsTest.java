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

import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Request;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Result;
import com.aliyun.sdk.service.oss2.models.ObjectSummary;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.common.models.ServiceKeys;
import org.apache.camel.component.alibaba.oss.constants.OSSHeaders;
import org.apache.camel.component.alibaba.oss.constants.OSSProperties;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;

class ListObjectsTest extends CamelTestSupport {

    TestConfiguration testConfiguration = new TestConfiguration();

    @BindToRegistry("ossClient")
    OSSClient mockClient = Mockito.mock(OSSClient.class);

    @BindToRegistry("serviceKeys")
    ServiceKeys serviceKeys = new ServiceKeys(
            testConfiguration.getProperty("accessKey"),
            testConfiguration.getProperty("secretKey"));

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:list_objects")
                        .to("alibaba-oss:" + testConfiguration.getProperty("bucketName") + "?operation=listObjects" +
                            "&serviceKeys=#serviceKeys" +
                            "&region=" + testConfiguration.getProperty("region") +
                            "&ossClient=#ossClient")
                        .to("mock:list_objects_result");
            }
        };
    }

    @Test
    void testListObjects() throws Exception {
        ObjectSummary object1 = ObjectSummary.newBuilder()
                .key("Object 1")
                .size(100L)
                .eTag("etag-1")
                .lastModified(Instant.parse("2024-01-01T00:00:00Z"))
                .build();
        ObjectSummary object2 = ObjectSummary.newBuilder()
                .key("Object 2")
                .size(200L)
                .eTag("etag-2")
                .lastModified(Instant.parse("2024-01-02T00:00:00Z"))
                .build();

        ListObjectsV2Result listing = Mockito.mock(ListObjectsV2Result.class);
        Mockito.when(listing.contents()).thenReturn(List.of(object1, object2));
        Mockito.when(listing.isTruncated()).thenReturn(false);

        Mockito.when(mockClient.listObjectsV2(Mockito.any(ListObjectsV2Request.class))).thenReturn(listing);

        MockEndpoint mock = getMockEndpoint("mock:list_objects_result");
        mock.expectedMinimumMessageCount(1);
        template.sendBody("direct:list_objects", "sample_body");
        Exchange responseExchange = mock.getExchanges().get(0);

        mock.assertIsSatisfied();

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> body = responseExchange.getIn().getBody(List.class);
        assertThat(body).hasSize(2);
        assertThat(body.get(0))
                .containsEntry("objectKey", "Object 1")
                .containsEntry("bucketName", "dummy_bucket_name")
                .containsEntry("lastModified", Date.from(object1.lastModified()));
        assertThat(body.get(1)).containsEntry("objectKey", "Object 2")
                .containsEntry("lastModified", Date.from(object2.lastModified()));
    }

    @Test
    void listObjectsWithoutMaxKeysListsEveryPage() {
        ListObjectsV2Result first = page(true, "token-1", List.of("a", "b"));
        ListObjectsV2Result second = page(false, null, List.of("c"));
        Mockito.when(mockClient.listObjectsV2(Mockito.any(ListObjectsV2Request.class))).thenReturn(first, second);

        Exchange exchange = template.send("direct:list_objects", e -> e.getMessage().setBody("sample_body"));

        assertThat(exchange.getException()).isNull();
        List<ListObjectsV2Request> requests = listObjectsV2Requests(2);
        assertThat(requests).extracting(ListObjectsV2Request::maxKeys).containsExactly(999L, 999L);
        assertThat(requests).extracting(ListObjectsV2Request::continuationToken).containsExactly(null, "token-1");
        assertThat(objectKeys(exchange)).containsExactly("a", "b", "c");
        assertThat(exchange.getMessage().getHeaders()).doesNotContainKey(OSSHeaders.NEXT_CONTINUATION_TOKEN);
    }

    @Test
    void listObjectsWithMaxKeysBelowOnePageSendsOneRequest() {
        ListObjectsV2Result first = page(true, "token-1", List.of("a", "b"));
        Mockito.when(mockClient.listObjectsV2(Mockito.any(ListObjectsV2Request.class))).thenReturn(first);

        Exchange exchange = template.send("direct:list_objects", e -> {
            e.getMessage().setBody("sample_body");
            e.getMessage().setHeader(OSSHeaders.MAX_KEYS, 2);
        });

        assertThat(exchange.getException()).isNull();
        assertThat(listObjectsV2Requests(1)).extracting(ListObjectsV2Request::maxKeys).containsExactly(2L);
        assertThat(objectKeys(exchange)).containsExactly("a", "b");
        assertThat(exchange.getMessage().getHeader(OSSHeaders.NEXT_CONTINUATION_TOKEN)).isEqualTo("token-1");
    }

    @Test
    void listObjectsWithMaxKeysAboveOnePageAsksForAtMost999ObjectsPerRequest() {
        ListObjectsV2Result first = page(true, "token-1", keys("a", 999));
        ListObjectsV2Result second = page(true, "token-2", keys("b", 501));
        Mockito.when(mockClient.listObjectsV2(Mockito.any(ListObjectsV2Request.class))).thenReturn(first, second);

        Exchange exchange = template.send("direct:list_objects", e -> {
            e.getMessage().setBody("sample_body");
            e.getMessage().setHeader(OSSHeaders.MAX_KEYS, 1500);
        });

        assertThat(exchange.getException()).isNull();
        List<ListObjectsV2Request> requests = listObjectsV2Requests(2);
        assertThat(requests).extracting(ListObjectsV2Request::maxKeys).containsExactly(999L, 501L);
        assertThat(requests).extracting(ListObjectsV2Request::continuationToken).containsExactly(null, "token-1");
        assertThat(objectKeys(exchange)).hasSize(1500);
        assertThat(exchange.getMessage().getHeader(OSSHeaders.NEXT_CONTINUATION_TOKEN)).isEqualTo("token-2");
    }

    @Test
    void listObjectsFromTheNextContinuationTokenListsTheNextObjects() {
        ListObjectsV2Result first = page(true, "token-1", List.of("a", "b"));
        ListObjectsV2Result second = page(false, null, List.of("c"));
        Mockito.when(mockClient.listObjectsV2(Mockito.any(ListObjectsV2Request.class))).thenReturn(first, second);

        Exchange firstCall = template.send("direct:list_objects", e -> {
            e.getMessage().setBody("sample_body");
            e.getMessage().setHeader(OSSHeaders.MAX_KEYS, 2);
        });
        assertThat(firstCall.getException()).isNull();
        // the second call gets the headers of the first one, as a loop in a route does
        Exchange secondCall = template.send("direct:list_objects", e -> {
            e.getMessage().setBody("sample_body");
            e.getMessage().setHeaders(new HashMap<>(firstCall.getMessage().getHeaders()));
            e.getMessage().setHeader(OSSHeaders.CONTINUATION_TOKEN,
                    firstCall.getMessage().getHeader(OSSHeaders.NEXT_CONTINUATION_TOKEN));
        });

        assertThat(secondCall.getException()).isNull();
        assertThat(listObjectsV2Requests(2)).extracting(ListObjectsV2Request::continuationToken)
                .containsExactly(null, "token-1");
        assertThat(objectKeys(firstCall)).containsExactly("a", "b");
        assertThat(objectKeys(secondCall)).containsExactly("c");
        assertThat(secondCall.getMessage().getHeaders()).doesNotContainKey(OSSHeaders.NEXT_CONTINUATION_TOKEN);
    }

    @Test
    void listObjectsStartsFromTheContinuationTokenOfAnExchangeProperty() {
        ListObjectsV2Result page = page(false, null, List.of("c"));
        Mockito.when(mockClient.listObjectsV2(Mockito.any(ListObjectsV2Request.class))).thenReturn(page);

        Exchange exchange = template.send("direct:list_objects", e -> {
            e.getMessage().setBody("sample_body");
            e.setProperty(OSSProperties.CONTINUATION_TOKEN, "token-1");
        });

        assertThat(exchange.getException()).isNull();
        assertThat(listObjectsV2Requests(1)).extracting(ListObjectsV2Request::continuationToken)
                .containsExactly("token-1");
        assertThat(objectKeys(exchange)).containsExactly("c");
    }

    @Test
    void aFailedListObjectsRemovesTheNextContinuationTokenOfAnEarlierCall() {
        Mockito.when(mockClient.listObjectsV2(Mockito.any(ListObjectsV2Request.class)))
                .thenThrow(new IllegalStateException("AccessDenied"));

        Exchange exchange = template.send("direct:list_objects", e -> {
            e.getMessage().setBody("sample_body");
            e.getMessage().setHeader(OSSHeaders.CONTINUATION_TOKEN, "token-1");
            e.getMessage().setHeader(OSSHeaders.NEXT_CONTINUATION_TOKEN, "token-1");
        });

        assertThat(exchange.getMessage().getHeaders()).doesNotContainKey(OSSHeaders.NEXT_CONTINUATION_TOKEN);
        assertThat(exchange.getException()).hasMessage("AccessDenied");
    }

    private List<ListObjectsV2Request> listObjectsV2Requests(int count) {
        ArgumentCaptor<ListObjectsV2Request> requests = ArgumentCaptor.forClass(ListObjectsV2Request.class);
        Mockito.verify(mockClient, Mockito.times(count)).listObjectsV2(requests.capture());
        return requests.getAllValues();
    }

    @SuppressWarnings("unchecked")
    private static List<Object> objectKeys(Exchange exchange) {
        List<Map<String, Object>> objects = exchange.getMessage().getBody(List.class);
        return objects.stream().map(object -> object.get("objectKey")).toList();
    }

    private static List<String> keys(String prefix, int count) {
        return IntStream.range(0, count).mapToObj(i -> prefix + i).toList();
    }

    private static ListObjectsV2Result page(boolean truncated, String nextContinuationToken, List<String> keys) {
        List<ObjectSummary> contents = keys.stream()
                .map(key -> ObjectSummary.newBuilder().key(key).size(1L).build())
                .toList();
        ListObjectsV2Result page = Mockito.mock(ListObjectsV2Result.class);
        Mockito.when(page.contents()).thenReturn(contents);
        Mockito.when(page.isTruncated()).thenReturn(truncated);
        Mockito.when(page.nextContinuationToken()).thenReturn(nextContinuationToken);
        return page;
    }
}
