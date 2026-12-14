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
import java.util.concurrent.CopyOnWriteArrayList;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.models.CopyObjectRequest;
import com.aliyun.sdk.service.oss2.models.CopyObjectResult;
import com.aliyun.sdk.service.oss2.models.DeleteObjectRequest;
import com.aliyun.sdk.service.oss2.models.DeleteObjectResult;
import com.aliyun.sdk.service.oss2.models.GetObjectRequest;
import com.aliyun.sdk.service.oss2.models.GetObjectResult;
import com.aliyun.sdk.service.oss2.models.HeadObjectRequest;
import com.aliyun.sdk.service.oss2.models.HeadObjectResult;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Request;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Result;
import com.aliyun.sdk.service.oss2.models.ObjectSummary;
import com.aliyun.sdk.service.oss2.models.PutObjectRequest;
import com.aliyun.sdk.service.oss2.models.PutObjectResult;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.oss.constants.OSSHeaders;
import org.apache.camel.component.alibaba.oss.constants.OSSProperties;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The consumer and getObject set the bucket of the object in the CamelAlibabaOssObjectBucket header, which the producer
 * does not read. So an operation after them uses the bucket of its own endpoint. A route can replace that bucket with
 * the CamelAlibabaOssBucketName header, or with the exchange property of the same name.
 * <p>
 * The consumer starts no scheduler. Each test of the consumer calls {@code poll()} itself, and the route runs on the
 * thread of the test.
 */
class ObjectBucketHeaderTest extends CamelTestSupport {

    // the requests that the client got, each as its operation and its bucket, and its key if it has one
    private final List<String> requests = new CopyOnWriteArrayList<>();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getRegistry().bind("ossClient", ossClient());
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:getObject")
                        .to("alibaba-oss:in?operation=getObject&objectName=report.csv&ossClient=#ossClient");
                from("direct:getObjectThenPutObject")
                        .to("alibaba-oss:in?operation=getObject&objectName=report.csv&ossClient=#ossClient")
                        .to("alibaba-oss:out?operation=putObject&objectName=report.csv&ossClient=#ossClient");
                from("direct:putObject")
                        .to("alibaba-oss:out?operation=putObject&objectName=report.csv&ossClient=#ossClient");
            }
        };
    }

    @Test
    void putObjectAfterTheConsumerWritesToTheBucketOfItsEndpoint() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("alibaba-oss:in?ossClient=#ossClient&startScheduler=false&deleteAfterRead=true").routeId("oss")
                        .setHeader(OSSHeaders.OBJECT_NAME, header(OSSHeaders.OBJECT_KEY))
                        .to("alibaba-oss:out?operation=putObject&ossClient=#ossClient");
            }
        });

        assertThat(poll()).isEqualTo(1);

        assertThat(requests).containsExactly(
                "listObjectsV2 in", "getObject in/report.csv", "putObject out/report.csv", "deleteObject in/report.csv");
    }

    @Test
    void putObjectAfterGetObjectWritesToTheBucketOfItsEndpoint() {
        Exchange exchange = template.send("direct:getObjectThenPutObject", e -> e.getMessage().setBody("sample_body"));

        assertThat(exchange.getException()).isNull();
        assertThat(requests).containsExactly("getObject in/report.csv", "putObject out/report.csv");
    }

    @ParameterizedTest
    @CsvSource({
            "getObject, getObject archive/old.csv",
            "headObject, headObject archive/old.csv",
            "deleteObject, deleteObject archive/old.csv",
            "listObjects, listObjectsV2 archive",
            "copyObject, copyObject archive/old.csv" })
    void operationAfterTheConsumerUsesTheBucketOfItsEndpoint(String operation, String request) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // only copyObject uses the two headers of the source object
                from("alibaba-oss:in?ossClient=#ossClient&startScheduler=false").routeId("oss")
                        .setHeader(OSSHeaders.SOURCE_BUCKET_NAME, constant("in"))
                        .setHeader(OSSHeaders.SOURCE_OBJECT_NAME, header(OSSHeaders.OBJECT_KEY))
                        .to("alibaba-oss:archive?objectName=old.csv&ossClient=#ossClient&operation=" + operation);
            }
        });

        assertThat(poll()).isEqualTo(1);

        assertThat(requests).containsExactly("listObjectsV2 in", "getObject in/report.csv", request);
    }

    @Test
    void consumerSetsTheObjectBucketHeaderAndNotTheBucketNameHeader() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("alibaba-oss:in?ossClient=#ossClient&startScheduler=false").routeId("oss")
                        .to("mock:result");
            }
        });

        assertThat(poll()).isEqualTo(1);

        mock.assertIsSatisfied();
        assertThat(mock.getExchanges().get(0).getMessage().getHeaders())
                .containsEntry(OSSHeaders.OBJECT_BUCKET, "in")
                .doesNotContainKey(OSSHeaders.BUCKET_NAME);
    }

    @Test
    void getObjectSetsTheObjectBucketHeaderAndNotTheBucketNameHeader() {
        Exchange exchange = template.send("direct:getObject", e -> e.getMessage().setBody("sample_body"));

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getHeaders())
                .containsEntry(OSSHeaders.OBJECT_BUCKET, "in")
                .doesNotContainKey(OSSHeaders.BUCKET_NAME);
    }

    @Test
    void bucketNameHeaderThatTheRouteSetsReplacesTheBucketOfTheEndpoint() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("alibaba-oss:in?ossClient=#ossClient&startScheduler=false&deleteAfterRead=true").routeId("oss")
                        .setHeader(OSSHeaders.BUCKET_NAME, constant("archive"))
                        .setHeader(OSSHeaders.OBJECT_NAME, header(OSSHeaders.OBJECT_KEY))
                        .to("alibaba-oss:out?operation=putObject&ossClient=#ossClient");
            }
        });

        assertThat(poll()).isEqualTo(1);

        assertThat(requests).containsExactly(
                "listObjectsV2 in", "getObject in/report.csv", "putObject archive/report.csv", "deleteObject in/report.csv");
    }

    @Test
    void bucketNameExchangePropertyReplacesTheBucketNameOption() {
        Exchange exchange = template.send("direct:putObject", e -> {
            e.getMessage().setBody("sample_body");
            e.setProperty(OSSProperties.BUCKET_NAME, "archive");
        });

        assertThat(exchange.getException()).isNull();
        assertThat(requests).containsExactly("putObject archive/report.csv");
    }

    /**
     * Lets the consumer poll once, and returns the number of objects that it consumed.
     */
    private int poll() throws Exception {
        return ((OSSConsumer) context.getRoute("oss").getConsumer()).poll();
    }

    private OSSClient ossClient() {
        OSSClient client = Mockito.mock(OSSClient.class);
        Mockito.when(client.listObjectsV2(Mockito.any(ListObjectsV2Request.class))).thenAnswer(i -> {
            requests.add("listObjectsV2 " + i.<ListObjectsV2Request> getArgument(0).bucket());
            ListObjectsV2Result result = Mockito.mock(ListObjectsV2Result.class);
            Mockito.when(result.contents()).thenReturn(List.of(ObjectSummary.newBuilder().key("report.csv").build()));
            return result;
        });
        Mockito.when(client.getObject(Mockito.any(GetObjectRequest.class))).thenAnswer(i -> {
            GetObjectRequest request = i.getArgument(0);
            requests.add("getObject " + request.bucket() + "/" + request.key());
            GetObjectResult result = Mockito.mock(GetObjectResult.class);
            Mockito.when(result.body()).thenReturn(new ByteArrayInputStream("a,b".getBytes(StandardCharsets.UTF_8)));
            return result;
        });
        Mockito.when(client.putObject(Mockito.any(PutObjectRequest.class))).thenAnswer(i -> {
            PutObjectRequest request = i.getArgument(0);
            requests.add("putObject " + request.bucket() + "/" + request.key());
            return Mockito.mock(PutObjectResult.class);
        });
        Mockito.when(client.headObject(Mockito.any(HeadObjectRequest.class))).thenAnswer(i -> {
            HeadObjectRequest request = i.getArgument(0);
            requests.add("headObject " + request.bucket() + "/" + request.key());
            return Mockito.mock(HeadObjectResult.class);
        });
        Mockito.when(client.deleteObject(Mockito.any(DeleteObjectRequest.class))).thenAnswer(i -> {
            DeleteObjectRequest request = i.getArgument(0);
            requests.add("deleteObject " + request.bucket() + "/" + request.key());
            return Mockito.mock(DeleteObjectResult.class);
        });
        // the bucket and the key of a copyObject request are those of the copy
        Mockito.when(client.copyObject(Mockito.any(CopyObjectRequest.class))).thenAnswer(i -> {
            CopyObjectRequest request = i.getArgument(0);
            requests.add("copyObject " + request.bucket() + "/" + request.key());
            return Mockito.mock(CopyObjectResult.class);
        });
        return client;
    }
}
