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
package org.apache.camel.component.docling;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import ai.docling.serve.api.DoclingServeApi;
import ai.docling.serve.api.convert.request.ConvertDocumentRequest;
import ai.docling.serve.api.convert.request.source.HttpSource;
import org.apache.camel.Exchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DoclingBatchCancellationTest extends CamelTestSupport {

    @ParameterizedTest
    @EnumSource(value = DoclingOperations.class, names = { "BATCH_CONVERT_TO_MARKDOWN", "BATCH_EXTRACT_STRUCTURED_DATA" })
    void reportsFirstErrorAndInterruptsTheOtherWorker(DoclingOperations operation) throws Exception {
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        DoclingProducer producer = producer(operation, 20000, request -> {
            if (calls.getAndIncrement() == 0) {
                waitForRelease(blocked, interrupted, release);
            } else if (blocked.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("document conversion failed");
            }
            throw new IllegalStateException("test synchronization failed");
        });
        try {
            assertThatThrownBy(() -> producer.process(batch(producer, 3)))
                    .hasMessageContaining("failed for document:")
                    .hasMessageContaining("document conversion failed");
            assertThat(interrupted.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(calls.get()).isEqualTo(2);
        } finally {
            release.countDown();
        }
    }

    @ParameterizedTest
    @EnumSource(value = DoclingOperations.class, names = { "BATCH_CONVERT_TO_MARKDOWN", "BATCH_EXTRACT_STRUCTURED_DATA" })
    @Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void interruptsRunningWorkWhenTheBatchTimesOut(DoclingOperations operation) throws Exception {
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        DoclingProducer producer = producer(operation, 5000, request -> waitForRelease(blocked, interrupted, release));
        var executorManager = context.getExecutorServiceManager();
        long originalShutdownWait = executorManager.getShutdownAwaitTermination();
        executorManager.setShutdownAwaitTermination(60000);
        try {
            assertThatThrownBy(() -> producer.process(batch(producer, 1)))
                    .hasMessageContaining("timed out after 5000ms")
                    .hasCauseInstanceOf(TimeoutException.class);
            assertThat(blocked.getCount()).isZero();
            assertThat(interrupted.await(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            release.countDown();
            executorManager.setShutdownAwaitTermination(originalShutdownWait);
        }
    }

    @ParameterizedTest
    @EnumSource(value = DoclingOperations.class, names = { "BATCH_CONVERT_TO_MARKDOWN", "BATCH_EXTRACT_STRUCTURED_DATA" })
    void keepsInputOrderWhenContinuingAfterAnError(DoclingOperations operation) throws Exception {
        CountDownLatch thirdStarted = new CountDownLatch(1);
        DoclingProducer producer = producer(operation, 30000, request -> {
            HttpSource source = (HttpSource) request.getSources().getFirst();
            String path = source.getUrl().getPath();
            if ("/one.pdf".equals(path) && !thirdStarted.await(10, TimeUnit.SECONDS)) {
                throw new AssertionError("The third conversion did not start");
            }
            if ("/three.pdf".equals(path)) {
                thirdStarted.countDown();
            }
            throw new IllegalStateException("Conversion failed: " + path);
        });
        Exchange exchange = batch(producer, 3);
        exchange.getIn().setHeader(DoclingHeaders.BATCH_FAIL_ON_FIRST_ERROR, false);

        producer.process(exchange);

        BatchProcessingResults results = exchange.getMessage().getBody(BatchProcessingResults.class);
        assertThat(results.getResults()).extracting(BatchConversionResult::getBatchIndex).containsExactly(0, 1, 2);
        assertThat(results.getFailureCount()).isEqualTo(3);
    }

    private DoclingProducer producer(DoclingOperations operation, long timeout, StubConversion conversion) throws Exception {
        DoclingEndpoint endpoint = context.getEndpoint("docling:convert?useDoclingServe=true&allowUrlSource=true"
                                                       + "&batchParallelism=2&batchTimeout=" + timeout
                                                       + "&operation=" + operation,
                DoclingEndpoint.class);
        DoclingProducer producer = (DoclingProducer) endpoint.createProducer();
        DoclingServeApi client = (DoclingServeApi) Proxy.newProxyInstance(
                DoclingServeApi.class.getClassLoader(), new Class<?>[] { DoclingServeApi.class },
                (proxy, method, args) -> {
                    if (!"convertSource".equals(method.getName())) {
                        throw new UnsupportedOperationException(method.getName());
                    }
                    conversion.execute((ConvertDocumentRequest) args[0]);
                    throw new AssertionError("The stub conversion unexpectedly completed");
                });
        Field field = DoclingProducer.class.getDeclaredField("doclingServeApi");
        field.setAccessible(true);
        field.set(producer, client);
        return producer;
    }

    private static Exchange batch(DoclingProducer producer, int size) {
        Exchange exchange = producer.getEndpoint().createExchange();
        exchange.getIn().setBody(List.of(
                "https://example.com/one.pdf", "https://example.com/two.pdf", "https://example.com/three.pdf")
                .subList(0, size));
        return exchange;
    }

    private static void waitForRelease(CountDownLatch blocked, CountDownLatch interrupted, CountDownLatch release)
            throws InterruptedException {
        blocked.countDown();
        try {
            release.await();
        } catch (InterruptedException e) {
            interrupted.countDown();
            throw e;
        }
    }

    @FunctionalInterface
    private interface StubConversion {
        void execute(ConvertDocumentRequest request) throws Exception;
    }
}
