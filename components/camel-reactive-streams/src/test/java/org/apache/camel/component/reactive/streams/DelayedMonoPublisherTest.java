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
package org.apache.camel.component.reactive.streams;

import java.util.LinkedList;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import io.reactivex.Flowable;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.reactive.streams.engine.DelayedMonoPublisher;
import org.apache.camel.component.reactive.streams.support.TestSubscriber;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DelayedMonoPublisherTest {

    private ScheduledExecutorService service;

    @BeforeEach
    public void init() {
        service = new ScheduledThreadPoolExecutor(3);
    }

    @AfterEach
    public void tearDown() throws Exception {
        service.shutdown();
        service.awaitTermination(1, TimeUnit.SECONDS);
    }

    @Test
    public void testAlreadyAvailable() throws Exception {

        DelayedMonoPublisher<Integer> pub = new DelayedMonoPublisher<>(service);
        pub.setData(5);

        LinkedList<Integer> data = new LinkedList<>();
        CountDownLatch latch = new CountDownLatch(1);

        Flowable.fromPublisher(pub)
                .doOnNext(data::add)
                .doOnComplete(latch::countDown)
                .subscribe();

        assertTrue(latch.await(1, TimeUnit.SECONDS));

        assertEquals(1, data.size());
        assertEquals(5, data.get(0).intValue());
    }

    @Test
    public void testFlushAgainAfterTheWorkerPoolRejectedATask() throws Exception {
        AtomicBoolean rejectNext = new AtomicBoolean(true);
        ThreadPoolExecutor rejectingOnce = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new LinkedBlockingDeque<>()) {
            @Override
            public void execute(Runnable command) {
                if (rejectNext.getAndSet(false)) {
                    throw new RejectedExecutionException("rejected on purpose");
                }
                super.execute(command);
            }
        };

        try {
            DelayedMonoPublisher<Integer> pub = new DelayedMonoPublisher<>(rejectingOnce);

            // the first flush task is rejected
            assertThrows(RejectedExecutionException.class, () -> pub.setData(5));

            // the rejection must not block the next flush
            LinkedList<Integer> data = new LinkedList<>();
            CountDownLatch latch = new CountDownLatch(1);
            Flowable.fromPublisher(pub)
                    .doOnNext(data::add)
                    .doOnComplete(latch::countDown)
                    .subscribe();

            assertTrue(latch.await(10, TimeUnit.SECONDS));
            assertEquals(1, data.size());
            assertEquals(5, data.get(0).intValue());
        } finally {
            rejectingOnce.shutdownNow();
        }
    }

    @Test
    public void testFailingSubscriberDoesNotPreventTheOthersFromBeingNotified() throws Exception {
        DelayedMonoPublisher<Integer> pub = new DelayedMonoPublisher<>(service);

        TestSubscriber<Integer> failing = new TestSubscriber<Integer>() {
            @Override
            public void onNext(Integer t) {
                throw new IllegalStateException("failing on purpose");
            }
        };
        failing.setInitiallyRequested(1);

        LinkedList<Integer> data = new LinkedList<>();
        CountDownLatch latch = new CountDownLatch(1);
        TestSubscriber<Integer> healthy = new TestSubscriber<Integer>() {
            @Override
            public void onNext(Integer t) {
                data.add(t);
            }

            @Override
            public void onComplete() {
                latch.countDown();
            }
        };
        healthy.setInitiallyRequested(1);

        // both subscribe (and request) before the data is available, so that a single flush notifies both of them
        pub.subscribe(failing);
        pub.subscribe(healthy);
        pub.setData(5);

        assertTrue(latch.await(10, TimeUnit.SECONDS));
        assertEquals(1, data.size());
        assertEquals(5, data.get(0).intValue());
    }

    @Test
    public void testExceptionAlreadyAvailable() throws Exception {

        Exception ex = new RuntimeCamelException("An exception");

        DelayedMonoPublisher<Integer> pub = new DelayedMonoPublisher<>(service);
        pub.setException(ex);

        LinkedList<Throwable> exceptions = new LinkedList<>();
        CountDownLatch latch = new CountDownLatch(1);

        Flowable.fromPublisher(pub)
                .subscribe(item -> {
                }, e -> {
                    exceptions.add(e);
                    latch.countDown();
                });

        assertTrue(latch.await(1, TimeUnit.SECONDS));

        assertEquals(1, exceptions.size());
        assertEquals(ex, exceptions.get(0));
    }

    @Test
    public void testAvailableSoon() throws Exception {

        DelayedMonoPublisher<Integer> pub = new DelayedMonoPublisher<>(service);

        LinkedList<Integer> data = new LinkedList<>();
        CountDownLatch latch = new CountDownLatch(1);

        Flowable.fromPublisher(pub)
                .doOnNext(data::add)
                .doOnComplete(latch::countDown)
                .subscribe();

        Thread.yield();
        pub.setData(5);

        assertTrue(latch.await(1, TimeUnit.SECONDS));

        assertEquals(1, data.size());
        assertEquals(5, data.get(0).intValue());
    }

    @Test
    public void testAvailableLater() throws Exception {

        DelayedMonoPublisher<Integer> pub = new DelayedMonoPublisher<>(service);

        LinkedList<Integer> data = new LinkedList<>();
        CountDownLatch latch = new CountDownLatch(1);

        Flowable.fromPublisher(pub)
                .doOnNext(data::add)
                .doOnComplete(latch::countDown)
                .subscribe();

        service.schedule(() -> pub.setData(5), 200, TimeUnit.MILLISECONDS);

        assertTrue(latch.await(2, TimeUnit.SECONDS));

        assertEquals(1, data.size());
        assertEquals(5, data.get(0).intValue());
    }

    @Test
    public void testMultipleSubscribers() throws Exception {

        DelayedMonoPublisher<Integer> pub = new DelayedMonoPublisher<>(service);

        ConcurrentLinkedDeque<Integer> data = new ConcurrentLinkedDeque<>();
        CountDownLatch latch = new CountDownLatch(2);

        Flowable.fromPublisher(pub)
                .doOnNext(data::add)
                .doOnComplete(latch::countDown)
                .subscribe();

        Flowable.fromPublisher(pub)
                .doOnNext(data::add)
                .doOnComplete(latch::countDown)
                .subscribe();

        service.schedule(() -> pub.setData(5), 200, TimeUnit.MILLISECONDS);

        assertTrue(latch.await(2, TimeUnit.SECONDS));

        assertEquals(2, data.size());
        for (Integer n : data) {
            assertEquals(5, n.intValue());
        }
    }

    @Test
    public void testMultipleSubscribersMixedArrival() throws Exception {

        DelayedMonoPublisher<Integer> pub = new DelayedMonoPublisher<>(service);

        ConcurrentLinkedDeque<Integer> data = new ConcurrentLinkedDeque<>();
        CountDownLatch latch = new CountDownLatch(2);

        Flowable.fromPublisher(pub)
                .doOnNext(data::add)
                .doOnComplete(latch::countDown)
                .subscribe();

        service.schedule(() -> pub.setData(5), 200, TimeUnit.MILLISECONDS);

        // Wait for first subscriber to receive data before subscribing second
        await().atMost(2, TimeUnit.SECONDS).until(() -> data.size() >= 1);

        Flowable.fromPublisher(pub)
                .doOnNext(data::add)
                .doOnComplete(latch::countDown)
                .subscribe();

        assertTrue(latch.await(2, TimeUnit.SECONDS));

        assertEquals(2, data.size());
        for (Integer n : data) {
            assertEquals(5, n.intValue());
        }
    }

    @Test
    public void testMultipleSubscribersMixedArrivalException() throws Exception {

        DelayedMonoPublisher<Integer> pub = new DelayedMonoPublisher<>(service);

        Exception ex = new RuntimeCamelException("An exception");

        ConcurrentLinkedDeque<Throwable> exceptions = new ConcurrentLinkedDeque<>();
        CountDownLatch latch = new CountDownLatch(2);

        Flowable.fromPublisher(pub)
                .subscribe(item -> {
                }, e -> {
                    exceptions.add(e);
                    latch.countDown();
                });

        service.schedule(() -> pub.setException(ex), 200, TimeUnit.MILLISECONDS);

        // Wait for first subscriber to receive exception before subscribing second
        await().atMost(2, TimeUnit.SECONDS).until(() -> exceptions.size() >= 1);

        Flowable.fromPublisher(pub)
                .subscribe(item -> {
                }, e -> {
                    exceptions.add(e);
                    latch.countDown();
                });

        assertTrue(latch.await(2, TimeUnit.SECONDS));

        assertEquals(2, exceptions.size());
        for (Throwable t : exceptions) {
            assertEquals(ex, t);
        }
    }

    @Test
    public void testDelayedRequest() throws Exception {

        DelayedMonoPublisher<Integer> pub = new DelayedMonoPublisher<>(service);
        pub.setData(2);

        BlockingQueue<Integer> queue = new LinkedBlockingDeque<>();

        TestSubscriber<Integer> sub = new TestSubscriber<Integer>() {
            @Override
            public void onNext(Integer o) {
                queue.add(o);
            }
        };
        sub.setInitiallyRequested(0);

        pub.subscribe(sub);

        service.schedule(() -> sub.request(1), 100, TimeUnit.MILLISECONDS);

        Integer res = queue.poll(2, TimeUnit.SECONDS);
        assertEquals(Integer.valueOf(2), res);
    }

    @Test
    public void testDataOrExceptionAllowed() {
        DelayedMonoPublisher<Integer> pub = new DelayedMonoPublisher<>(service);
        Exception ex = new RuntimeCamelException("An exception");
        pub.setException(ex);
        assertThrows(IllegalStateException.class,
                () -> pub.setData(1));
    }

    @Test
    public void testDataOrExceptionAllowed2() {
        DelayedMonoPublisher<Integer> pub = new DelayedMonoPublisher<>(service);
        pub.setData(1);
        Exception ex = new RuntimeCamelException("An exception");
        assertThrows(IllegalStateException.class,
                () -> pub.setException(ex));
    }

    @Test
    public void testOnlyOneDataAllowed() {
        DelayedMonoPublisher<Integer> pub = new DelayedMonoPublisher<>(service);
        pub.setData(1);
        assertThrows(IllegalStateException.class,
                () -> pub.setData(2));
    }

    @Test
    public void testOnlyOneExceptionAllowed() {
        DelayedMonoPublisher<Integer> pub = new DelayedMonoPublisher<>(service);
        final RuntimeCamelException runtimeException = new RuntimeCamelException("An exception");
        pub.setException(runtimeException);
        assertThrows(IllegalStateException.class,
                () -> pub.setException(runtimeException));
    }

}
