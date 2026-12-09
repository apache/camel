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
package org.apache.camel.component.openfga;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.AsyncProcessorSupport;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.DefaultMessage;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OpenFgaAsyncRequestsTest {
    @Test
    void submissionRunsOnTheCallerWithoutWaitingForTheSdkFuture() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.start();
            try (OpenFgaAsyncRequests requests = new OpenFgaAsyncRequests(context, this)) {
                CompletableFuture<Boolean> sdk = new CompletableFuture<>();
                CountDownLatch callback = new CountDownLatch(1);
                Thread caller = Thread.currentThread();
                Exchange exchange = new DefaultExchange(context);
                assertThat(requests.process(exchange, sync -> callback.countDown(), snapshot -> () -> {
                    assertThat(Thread.currentThread()).isSameAs(caller);
                    return requests.bound(sdk, 10000)
                            .thenAccept(value -> snapshot.getMessage().setHeader(OpenFgaConstants.ALLOWED, value));
                })).isFalse();
                assertThat(callback.getCount()).isEqualTo(1);
                sdk.complete(true);
                assertThat(callback.await(10, TimeUnit.SECONDS)).isTrue();
                assertThat(exchange.getMessage().getHeader(OpenFgaConstants.ALLOWED)).isEqualTo(true);
            }
        }
    }

    @Test
    void timeoutDispatchesRoutingOffTheDeadlineThreadAndCancelsTheSdkFuture() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.start();
            try (OpenFgaAsyncRequests requests = new OpenFgaAsyncRequests(context, this)) {
                CompletableFuture<Boolean> sdk = new CompletableFuture<>();
                CountDownLatch callback = new CountDownLatch(1);
                AtomicReference<String> thread = new AtomicReference<>();
                Exchange exchange = new DefaultExchange(context);
                requests.process(exchange, sync -> {
                    thread.set(Thread.currentThread().getName());
                    callback.countDown();
                }, snapshot -> () -> requests.bound(sdk, 30));
                assertThat(callback.await(10, TimeUnit.SECONDS)).isTrue();
                assertThat(exchange.getException()).isInstanceOf(TimeoutException.class);
                assertThat(thread.get()).contains("OpenFgaCompletion").doesNotContain("OpenFgaDeadline");
                assertThat(sdk.isCancelled()).isTrue();
            }
        }
    }

    @Test
    void bindingAfterCloseCancelsTheRawSdkFuture() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.start();
            OpenFgaAsyncRequests requests = new OpenFgaAsyncRequests(context, this);
            requests.close();
            CompletableFuture<Boolean> sdk = new CompletableFuture<>();
            assertThat(requests.bound(sdk, 10000).isCancelled()).isTrue();
            assertThat(sdk.isCancelled()).isTrue();
        }
    }

    @Test
    void moreThanAThousandPendingDeadlinesAreAccepted() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.start();
            try (OpenFgaAsyncRequests requests = new OpenFgaAsyncRequests(context, this)) {
                List<CompletableFuture<Boolean>> sdk = new ArrayList<>();
                List<CompletableFuture<Boolean>> bounded = new ArrayList<>();
                for (int i = 0; i < 1001; i++) {
                    CompletableFuture<Boolean> call = new CompletableFuture<>();
                    sdk.add(call);
                    bounded.add(requests.bound(call, 60000));
                }
                // the default thread pool profile caps a scheduler's queue at 1000 entries: the request that got the
                // 1001st deadline timer would be cancelled after its SDK call was already sent
                assertThat(bounded).noneMatch(CompletableFuture::isDone);
                sdk.forEach(call -> call.complete(true));
                for (CompletableFuture<Boolean> result : bounded) {
                    assertThat(result.get(10, TimeUnit.SECONDS)).isTrue();
                }
            }
        }
    }

    @Test
    void rejectedDeadlineSchedulingCancelsTheRawSdkFutureAndCompletesTheCallback() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.start();
            try (OpenFgaAsyncRequests requests = new OpenFgaAsyncRequests(context, this)) {
                var field = OpenFgaAsyncRequests.class.getDeclaredField("deadlines");
                field.setAccessible(true);
                ((ScheduledExecutorService) field.get(requests)).shutdownNow();
                CompletableFuture<Boolean> sdk = new CompletableFuture<>();
                AtomicInteger callbacks = new AtomicInteger();
                CountDownLatch callback = new CountDownLatch(1);
                Exchange exchange = new DefaultExchange(context);
                requests.process(exchange, sync -> {
                    callbacks.incrementAndGet();
                    callback.countDown();
                }, snapshot -> () -> requests.bound(sdk, 10000));
                assertThat(callback.await(10, TimeUnit.SECONDS)).isTrue();
                assertThat(sdk.isCancelled()).isTrue();
                assertThat(callbacks.get()).isEqualTo(1);
                assertThat(exchange.getException()).isInstanceOf(CancellationException.class);
            }
        }
    }

    @Test
    void stoppedCompletionExecutorDoesNotLoseTheCallback() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.start();
            try (OpenFgaAsyncRequests requests = new OpenFgaAsyncRequests(context, this)) {
                CompletableFuture<Boolean> sdk = new CompletableFuture<>();
                AtomicInteger callbacks = new AtomicInteger();
                Exchange exchange = new DefaultExchange(context);
                requests.process(exchange, sync -> callbacks.incrementAndGet(), snapshot -> () -> requests.bound(sdk, 10000)
                        .thenAccept(value -> snapshot.getMessage().setHeader(OpenFgaConstants.ALLOWED, value)));
                var field = OpenFgaAsyncRequests.class.getDeclaredField("completions");
                field.setAccessible(true);
                ((ExecutorService) field.get(requests)).shutdown();
                sdk.complete(true);
                assertThat(callbacks.get()).isEqualTo(1);
                assertThat(exchange.getMessage().getHeader(OpenFgaConstants.ALLOWED)).isEqualTo(true);
                assertThat(exchange.getException()).isNull();
            }
        }
    }

    @Test
    void stoppingDuringSubmissionCancelsTheRawSdkFutureWithoutLosingTheCallback() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.start();
            try (OpenFgaAsyncRequests requests = new OpenFgaAsyncRequests(context, this)) {
                CompletableFuture<Boolean> sdk = new CompletableFuture<>();
                AtomicInteger callbacks = new AtomicInteger();
                Exchange exchange = new DefaultExchange(context);
                requests.process(exchange, sync -> callbacks.incrementAndGet(), snapshot -> () -> {
                    requests.close();
                    return requests.bound(sdk, 10000);
                });
                assertThat(sdk.isCancelled()).isTrue();
                assertThat(callbacks.get()).isEqualTo(1);
                assertThat(exchange.getException()).isInstanceOf(CancellationException.class);
            }
        }
    }

    @Test
    void cancellationCannotWinAfterTheResultCommitWasClaimed() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.start();
            try (OpenFgaAsyncRequests requests = new OpenFgaAsyncRequests(context, this)) {
                CompletableFuture<Boolean> sdk = new CompletableFuture<>();
                CountDownLatch committing = new CountDownLatch(1);
                CountDownLatch release = new CountDownLatch(1);
                Exchange exchange = new DefaultExchange(context);
                Map<String, Object> headers = new HashMap<>() {
                    @Override
                    public Object put(String key, Object value) {
                        if (OpenFgaConstants.ALLOWED.equals(key)) {
                            committing.countDown();
                            try {
                                assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                                throw new IllegalStateException(interrupted);
                            }
                        }
                        return super.put(key, value);
                    }
                };
                exchange.setMessage(new DefaultMessage(context) {
                    @Override
                    protected Map<String, Object> createHeaders() {
                        return headers;
                    }
                });
                var processor = new AsyncProcessorSupport() {
                    @Override
                    public boolean process(Exchange current, AsyncCallback callback) {
                        return requests.process(current, callback, snapshot -> () -> requests.bound(sdk, 10000)
                                .thenAccept(value -> snapshot.getMessage().setHeader(OpenFgaConstants.ALLOWED, value)));
                    }
                };
                CompletableFuture<Exchange> result = OpenFgaAsyncRequests.processFuture(exchange, processor, requests);
                sdk.complete(true);
                try {
                    assertThat(committing.await(10, TimeUnit.SECONDS)).isTrue();
                    assertThat(result.cancel(true)).isFalse();
                } finally {
                    release.countDown();
                }
                assertThat(result.get(10, TimeUnit.SECONDS)).isSameAs(exchange);
                assertThat(exchange.getMessage().getHeader(OpenFgaConstants.ALLOWED)).isEqualTo(true);
                assertThat(exchange.getException()).isNull();
            }
        }
    }
}
