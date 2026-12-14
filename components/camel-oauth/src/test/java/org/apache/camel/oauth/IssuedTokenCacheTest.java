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
package org.apache.camel.oauth;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.apache.camel.oauth.IssuedTokenCache.IssuedToken;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

class IssuedTokenCacheTest {

    private static final int CALLERS = 4;

    private final IssuedTokenCache<String> cache = new IssuedTokenCache<>(10);
    private final AtomicInteger requests = new AtomicInteger();

    @Test
    void callersOfOneKeyShareAFailedRequest() throws Exception {
        OAuthException failure = new OAuthException("the identity provider failed");

        List<Object> results = resultsOfConcurrentCallers(() -> {
            throw failure;
        });

        assertEquals(1, requests.get());
        assertEquals(CALLERS, results.size());
        results.forEach(result -> assertSame(failure, result));
        // the failure is not kept: the next caller sends a new request
        assertEquals("next", cache.token("alice", 0, () -> new IssuedToken("next", 0)));
    }

    @Test
    void callersOfOneKeyShareAnError() throws Exception {
        Error failure = new Error("the request failed");

        List<Object> results = resultsOfConcurrentCallers(() -> {
            throw failure;
        });

        assertEquals(1, requests.get());
        results.forEach(result -> assertSame(failure, result));
    }

    @Test
    void callersOfOneKeyShareATokenThatIsNotCached() throws Exception {
        List<Object> results = resultsOfConcurrentCallers(() -> new IssuedToken("issued", 0));

        assertEquals(1, requests.get());
        assertEquals(List.of("issued", "issued", "issued", "issued"), results);
        assertEquals(0, cache.size());
        assertEquals("next", cache.token("alice", 0, () -> new IssuedToken("next", 0)));
    }

    @Test
    void issuedTokenDoesNotPrintTheToken() {
        assertFalse(new IssuedToken("secret-token", 1L).toString().contains("secret-token"));
    }

    /**
     * The token or the exception each caller of one key gets, when the request ends only once all of them wait.
     */
    private List<Object> resultsOfConcurrentCallers(Supplier<IssuedToken> request) throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        List<FutureTask<Object>> calls = new ArrayList<>();
        List<Thread> callers = new ArrayList<>();
        for (int i = 0; i < CALLERS; i++) {
            FutureTask<Object> call = new FutureTask<>(() -> {
                try {
                    return cache.token("alice", 0, () -> {
                        requests.incrementAndGet();
                        awaitRelease(release);
                        return request.get();
                    });
                } catch (RuntimeException | Error e) {
                    return e;
                }
            });
            Thread caller = new Thread(call, "caller-" + i);
            caller.setDaemon(true);
            calls.add(call);
            callers.add(caller);
        }
        try {
            callers.forEach(Thread::start);
            await().atMost(Duration.ofSeconds(10))
                    .until(() -> callers.stream().allMatch(caller -> caller.getState() == Thread.State.WAITING));
        } finally {
            release.countDown();
        }
        List<Object> results = new ArrayList<>();
        for (FutureTask<Object> call : calls) {
            results.add(call.get(10, TimeUnit.SECONDS));
        }
        return results;
    }

    private static void awaitRelease(CountDownLatch release) {
        try {
            release.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
