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
package org.apache.camel.component.discord.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The order of the posts, and what the end of one means for the others.
 */
class PostQueueTest extends PostQueueFixture {

    @Test
    void onePostOfAChannelIsSentAtATime() throws Exception {
        List<CompletableFuture<JsonObject>> posts = new ArrayList<>();
        for (String name : List.of("a", "b", "c")) {
            posts.add(post("1", name));
        }
        post("2", "a");
        assertThat(sentPosts()).containsExactly("1/a", "2/a");

        sent.get(0).answer(200, OK);
        assertCreated(posts.get(0));
        awaitSent("1/a", "2/a", "1/b");
        sent.get(2).answer(200, OK);
        assertCreated(posts.get(1));
        awaitSent("1/a", "2/a", "1/b", "1/c");
        sent.get(3).answer(200, OK);
        assertCreated(posts.get(2));
        sent.get(1).answer(200, OK);
        assertIdle();
    }

    @ParameterizedTest
    @ValueSource(ints = { 200, 400, 403, 404 })
    void aPostThatFailsDoesNotBlockTheNext(int status) throws Exception {
        CompletableFuture<JsonObject> first = post("1", "a");
        post("1", "b");

        sent.get(0).answer(status, "<html>");

        assertThat(failure(first).getStatus()).isEqualTo(status);
        awaitSent("1/a", "1/b");
    }

    @Test
    void aPostWithoutAnAnswerIsNotSentAgain() throws Exception {
        CompletableFuture<JsonObject> first = post("1", "a");
        post("1", "b");

        sent.get(0).answer.completeExceptionally(new IOException("gone"));

        assertThat(failure(first)).hasCauseInstanceOf(IOException.class);
        awaitSent("1/a", "1/b");
    }

    @Test
    void aCancelledPostLeavesTheQueue() throws Exception {
        CompletableFuture<JsonObject> first = post("1", "a");
        CompletableFuture<JsonObject> second = post("1", "b");
        post("1", "c");

        second.cancel(true);
        assertThat(sentPosts()).containsExactly("1/a");
        sent.get(0).answer(200, OK);

        assertCreated(first);
        awaitSent("1/a", "1/c");
    }

    @Test
    void cancellingThePostThatIsSentEndsItsRequest() {
        CompletableFuture<JsonObject> first = post("1", "a");
        post("1", "b");

        first.cancel(true);

        assertThat(sent.get(0).answer).isCancelled();
        assertThat(sentPosts()).containsExactly("1/a", "1/b");
    }

    @Test
    void cancellingAPostThatWaitsForItsRetryLetsTheNextGo() throws Exception {
        CompletableFuture<JsonObject> first = post("1", "a");
        CompletableFuture<JsonObject> second = post("1", "b");
        sent.get(0).answer(503, "");
        waitFor().until(() -> time.untilNextTimer() == 1_000);

        first.cancel(true);

        assertThat(sentPosts()).containsExactly("1/a", "1/b");
        sent.get(1).answer(200, OK);
        assertCreated(second);
        assertIdle();
    }

    @Test
    void aResultThatTheCallerCompletesCountsAsCancelled() {
        CompletableFuture<JsonObject> first = post("1", "a");
        post("1", "b");

        first.complete(new JsonObject());

        assertThat(sentPosts()).containsExactly("1/a", "1/b");
        assertThat(sent.get(0).answer).isCancelled();
    }

    @Test
    void closingFailsWhatWaitsAndLetsTheRequestFinish() throws Exception {
        CompletableFuture<JsonObject> running = post("1", "a");
        CompletableFuture<JsonObject> waiting = post("1", "b");
        CompletableFuture<JsonObject> retried = post("2", "a");
        sent.get(1).answer(503, "");
        waitFor().until(() -> time.activeTimers() == 2);

        queue.close();

        assertThat(failure(waiting)).hasMessageContaining("stopped");
        assertThat(failure(retried).getStatus()).isEqualTo(503);
        assertThat(failure(post("1", "later"))).hasMessageContaining("stopped");
        assertThat(running).isNotDone();
        assertThat(time.activeTimers()).isZero();
        sent.get(0).answer(200, OK, usedUp("5"));
        assertCreated(running);
        assertIdle();
        assertThat(sent).hasSize(2);
    }

    @Test
    void aRequestThatFailsAfterTheCloseIsNotSentAgain() throws Exception {
        CompletableFuture<JsonObject> running = post("1", "a");
        queue.close();

        sent.get(0).answer(429, "{\"retry_after\":1}");

        assertThat(failure(running).getStatus()).isEqualTo(429);
        assertIdle();
        assertThat(sent).hasSize(1);
    }

    @Test
    void aLongQueueDoesNotGrowTheStack() throws Exception {
        int count = 50_000;
        CompletableFuture<Void> go = new CompletableFuture<>();
        List<String> order = new CopyOnWriteArrayList<>();
        List<Integer> depths = new CopyOnWriteArrayList<>();
        int[] requests = { 0 };
        // each answer after the first is there at once
        queue = queue(3, request -> {
            if (requests[0]++ % 5_000 == 0) {
                order.add(request.uri().getPath());
                depths.add(Thread.currentThread().getStackTrace().length);
            }
            Response answer = new Response(request, 200, OK, Map.of());
            return go.isDone() ? CompletableFuture.completedFuture(answer) : go.thenApply(started -> answer);
        });
        List<CompletableFuture<JsonObject>> posts = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            posts.add(post("1", String.valueOf(i)));
        }

        go.complete(null);

        CompletableFuture.allOf(posts.toArray(CompletableFuture[]::new)).get(60, TimeUnit.SECONDS);
        assertThat(requests[0]).isEqualTo(count);
        assertThat(order).startsWith("/1/0", "/1/5000", "/1/10000").hasSize(10);
        assertThat(depths).allMatch(depth -> depth < 200);
        assertIdle();
    }

    @Test
    void noLockIsHeldWhileASenderOrACallerRuns() throws Exception {
        List<CompletableFuture<JsonObject>> others = new CopyOnWriteArrayList<>();
        // another thread can use the queue meanwhile
        Runnable useTheQueue
                = () -> others.add(CompletableFuture.supplyAsync(() -> post("other", "x"), Thread::startVirtualThread)
                        .orTimeout(WAIT, TimeUnit.SECONDS).join());
        queue = queue(3, request -> {
            Sent next = new Sent(request);
            if (!request.uri().getPath().contains("other")) {
                useTheQueue.run();
            }
            sent.add(next);
            return next.answer;
        });

        CompletableFuture<Void> completed = post("1", "a").thenAccept(created -> useTheQueue.run());
        CompletableFuture<Void> failed = post("2", "a").handle((created, failure) -> {
            useTheQueue.run();
            return null;
        });
        assertThat(others).hasSize(2);
        sent.stream().filter(request -> request.toString().equals("1/a")).forEach(request -> request.answer(200, OK));
        sent.stream().filter(request -> request.toString().equals("2/a")).forEach(request -> request.answer(400, "{}"));

        completed.get(WAIT, TimeUnit.SECONDS);
        failed.get(WAIT, TimeUnit.SECONDS);
        assertThat(others).hasSize(4);
    }
}
