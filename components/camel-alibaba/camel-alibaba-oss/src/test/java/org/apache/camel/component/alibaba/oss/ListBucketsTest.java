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

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.models.BucketSummary;
import com.aliyun.sdk.service.oss2.models.ListBucketsRequest;
import com.aliyun.sdk.service.oss2.models.ListBucketsResult;
import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;

class ListBucketsTest extends CamelTestSupport {

    @BindToRegistry("ossClient")
    OSSClient mockClient = Mockito.mock(OSSClient.class);

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:list_buckets")
                        .to("alibaba-oss:demo-bucket?operation=listBuckets&ossClient=#ossClient");
            }
        };
    }

    @Test
    void listBucketsReturnsTheBucketsOfEveryPage() {
        ListBucketsResult first = page(true, "bucket-2", "bucket-1", "bucket-2");
        // the service leaves out IsTruncated and NextMarker when it returns the last buckets
        ListBucketsResult second = page(null, null, "bucket-3");
        Mockito.when(mockClient.listBuckets(Mockito.any(ListBucketsRequest.class))).thenReturn(first, second);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> buckets = template.requestBody("direct:list_buckets", "sample_body", List.class);

        assertThat(buckets).extracting(bucket -> bucket.get("name")).containsExactly("bucket-1", "bucket-2", "bucket-3");
        ArgumentCaptor<ListBucketsRequest> requests = ArgumentCaptor.forClass(ListBucketsRequest.class);
        Mockito.verify(mockClient, Mockito.times(2)).listBuckets(requests.capture());
        assertThat(requests.getAllValues()).extracting(ListBucketsRequest::marker).containsExactly(null, "bucket-2");
        assertThat(requests.getAllValues()).extracting(ListBucketsRequest::maxKeys).containsExactly(1000L, 1000L);
    }

    private static ListBucketsResult page(Boolean truncated, String nextMarker, String... names) {
        List<BucketSummary> buckets = Stream.of(names)
                .map(name -> BucketSummary.newBuilder().name(name).region("cn-hangzhou").storageClass("Standard").build())
                .toList();
        ListBucketsResult page = Mockito.mock(ListBucketsResult.class);
        Mockito.when(page.buckets()).thenReturn(buckets);
        Mockito.when(page.isTruncated()).thenReturn(truncated);
        Mockito.when(page.nextMarker()).thenReturn(nextMarker);
        return page;
    }
}
