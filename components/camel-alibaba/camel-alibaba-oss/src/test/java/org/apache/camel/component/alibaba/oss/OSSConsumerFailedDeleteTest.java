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
import java.util.Set;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.exceptions.OperationException;
import com.aliyun.sdk.service.oss2.exceptions.ServiceException;
import com.aliyun.sdk.service.oss2.models.DeleteObjectRequest;
import com.aliyun.sdk.service.oss2.models.GetObjectRequest;
import com.aliyun.sdk.service.oss2.models.GetObjectResult;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Request;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Result;
import com.aliyun.sdk.service.oss2.models.ObjectSummary;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.oss.constants.OSSHeaders;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.ExceptionHandler;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * With deleteAfterRead, the exception handler of the consumer gets a failed delete with the exchange of the object.
 * With bridgeErrorHandler, the error handler of the route gets it. The object stays, so a later poll consumes it again.
 */
class OSSConsumerFailedDeleteTest extends CamelTestSupport {

    private final Set<String> objects = new ConcurrentSkipListSet<>();
    private final OperationException deleteError = new OperationException(
            "DeleteObject", ServiceException.newBuilder().statusCode(403).build());
    private final AtomicInteger deletes = new AtomicInteger();
    // the calls of the exception handler of the consumer
    private final List<HandledException> handled = new CopyOnWriteArrayList<>();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getRegistry().bind("ossClient", ossClient());
        context.getRegistry().bind("recordingHandler", new RecordingExceptionHandler());
        return context;
    }

    @Test
    void failedDeleteGoesToTheExceptionHandlerOfTheConsumer() throws Exception {
        objects.add("a.txt");
        MockEndpoint mock = getMockEndpoint("mock:result");
        // the first delete fails, so a later poll consumes the object again, and deletes it
        mock.expectedBodiesReceived("a.txt", "a.txt");
        mock.setAssertPeriod(500);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("alibaba-oss:bucket?ossClient=#ossClient&initialDelay=0&delay=10&deleteAfterRead=true"
                     + "&exceptionHandler=#recordingHandler")
                        .convertBodyTo(String.class)
                        .to("mock:result");
            }
        });

        mock.assertIsSatisfied();
        await().atMost(10, TimeUnit.SECONDS).until(objects::isEmpty);
        assertThat(handled).as("the calls of the exception handler").hasSize(1);
        assertThat(handled.get(0).exception()).isSameAs(deleteError);
        assertThat(handled.get(0).objectKey()).as("the object key of the exchange").isEqualTo("a.txt");
        assertThat(handled.get(0).message()).contains("a.txt");
    }

    @Test
    void failedDeleteGoesToTheErrorHandlerOfTheRouteWithBridgeErrorHandler() throws Exception {
        objects.add("a.txt");
        MockEndpoint mock = getMockEndpoint("mock:result");
        // the first delete fails, so a later poll consumes the object again, and deletes it
        mock.expectedBodiesReceived("a.txt", "a.txt");
        mock.setAssertPeriod(500);
        MockEndpoint dead = getMockEndpoint("mock:dead");
        dead.expectedMessageCount(1);
        dead.setAssertPeriod(500);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                errorHandler(deadLetterChannel("mock:dead"));

                from("alibaba-oss:bucket?ossClient=#ossClient&initialDelay=0&delay=10&deleteAfterRead=true"
                     + "&bridgeErrorHandler=true")
                        .convertBodyTo(String.class)
                        .to("mock:result");
            }
        });

        MockEndpoint.assertIsSatisfied(context);
        await().atMost(10, TimeUnit.SECONDS).until(objects::isEmpty);
        Exchange bridged = dead.getReceivedExchanges().get(0);
        assertThat(bridged.getProperty(Exchange.EXCEPTION_CAUGHT)).isSameAs(deleteError);
        assertThat(bridged.getProperty(Exchange.ERRORHANDLER_BRIDGE, Boolean.class)).isTrue();
        assertThat(bridged.getIn().getHeader(OSSHeaders.OBJECT_KEY)).isEqualTo("a.txt");
        assertThat(bridged.getIn().getBody(String.class)).as("the error message").contains("a.txt");
    }

    private OSSClient ossClient() {
        OSSClient client = Mockito.mock(OSSClient.class);
        Mockito.when(client.listObjectsV2(Mockito.any(ListObjectsV2Request.class))).thenAnswer(i -> {
            List<ObjectSummary> contents = objects.stream().map(key -> {
                ObjectSummary summary = Mockito.mock(ObjectSummary.class);
                Mockito.when(summary.key()).thenReturn(key);
                return summary;
            }).toList();
            ListObjectsV2Result result = Mockito.mock(ListObjectsV2Result.class);
            Mockito.when(result.contents()).thenReturn(contents);
            return result;
        });
        Mockito.when(client.getObject(Mockito.any(GetObjectRequest.class))).thenAnswer(i -> {
            String key = i.<GetObjectRequest> getArgument(0).key();
            GetObjectResult result = Mockito.mock(GetObjectResult.class);
            Mockito.when(result.body()).thenReturn(new ByteArrayInputStream(key.getBytes(StandardCharsets.UTF_8)));
            return result;
        });
        Mockito.when(client.deleteObject(Mockito.any(DeleteObjectRequest.class))).thenAnswer(i -> {
            if (deletes.incrementAndGet() == 1) {
                throw deleteError;
            }
            objects.remove(i.<DeleteObjectRequest> getArgument(0).key());
            return null;
        });
        return client;
    }

    private record HandledException(String message, String objectKey, Throwable exception) {
    }

    private final class RecordingExceptionHandler implements ExceptionHandler {
        @Override
        public void handleException(Throwable exception) {
            handleException(null, null, exception);
        }

        @Override
        public void handleException(String message, Throwable exception) {
            handleException(message, null, exception);
        }

        @Override
        public void handleException(String message, Exchange exchange, Throwable exception) {
            // the handler reads the key now, as a pooled exchange factory may reuse the exchange after this call
            String objectKey = exchange != null ? exchange.getIn().getHeader(OSSHeaders.OBJECT_KEY, String.class) : null;
            handled.add(new HandledException(message, objectKey, exception));
        }
    }
}
