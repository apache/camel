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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * How long a post waits, and when it gives up.
 */
class PostQueueWaitTest extends PostQueueFixture {

    @Test
    void aServerErrorIsTriedAgainAfter1And2And4Seconds() throws Exception {
        CompletableFuture<JsonObject> post = post("1", "a");
        for (long seconds : new long[] { 1, 2, 4 }) {
            sent.get(sent.size() - 1).answer(503, "");
            assertWaits(seconds * 1_000);
        }
        sent.get(3).answer(503, "");

        assertThat(failure(post).getStatus()).isEqualTo(503);
        assertThat(sent).hasSize(4);
        assertIdle();
    }

    @Test
    void theWaitsBetweenServerErrorsAreLimited() throws Exception {
        queue = queue(100);
        CompletableFuture<JsonObject> post = post("1", "a");
        for (long seconds : new long[] { 1, 2, 4, 8, 16 }) {
            sent.get(sent.size() - 1).answer(500, "");
            assertWaits(seconds * 1_000);
        }
        sent.get(5).answer(500, "");

        // 31 s and 32 s are more than 60 s
        assertThat(failure(post).getStatus()).isEqualTo(500);
        assertIdle();
    }

    @Test
    void aRejectedPostGoesAgainBeforeTheNext() throws Exception {
        CompletableFuture<JsonObject> first = post("1", "a");
        CompletableFuture<JsonObject> second = post("1", "b");

        sent.get(0).answer(429, "{\"retry_after\":2.5}");
        assertWaits(2_500);
        awaitSent("1/a", "1/a");
        sent.get(1).answer(200, OK);
        assertCreated(first);
        awaitSent("1/a", "1/a", "1/b");
        sent.get(2).answer(200, OK);

        assertCreated(second);
        assertIdle();
    }

    @Test
    void theNextPostAlsoWaitsWhenTheRejectedOneGivesUp() throws Exception {
        queue = queue(0);
        CompletableFuture<JsonObject> first = post("1", "a");
        post("1", "b");

        sent.get(0).answer(429, "", Map.of("Retry-After", "7"));

        assertThat(failure(first).getStatus()).isEqualTo(429);
        assertWaits(7_000);
        awaitSent("1/a", "1/b");
    }

    @Test
    void aPostWaitsWhenTheLimitIsUsedUp() throws Exception {
        CompletableFuture<JsonObject> first = post("1", "a");
        post("1", "b");
        sent.get(0).answer(200, OK, usedUp("1.234"));
        assertCreated(first);
        assertWaits(1_234);

        // also after an error, and for a post that comes later
        sent.get(1).answer(400, "{}", usedUp("3"));
        waitFor().until(() -> time.activeTimers() == 1);
        assertThat(queue.activeChannels()).isEqualTo(1);
        time.advance(1_000);
        post("1", "c");
        assertWaits(2_000);
        awaitSent("1/a", "1/b", "1/c");
    }

    @Test
    void aLimitWithoutPostsIsForgottenWhenItIsOver() throws Exception {
        CompletableFuture<JsonObject> post = post("1", "a");
        sent.get(0).answer(200, OK, usedUp("5"));
        assertCreated(post);
        assertThat(queue.activeChannels()).isEqualTo(1);

        time.advance(5_000);

        assertIdle();
    }

    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
            "-, 5", "'', 5", "x, 5", "1, 5", "-1, 5", "NaN, 5", "0, -", "0, ''", "0, soon", "0, -5", "0, NaN", "0, Infinity",
            "0, 1e999", "0, 0" })
    void oddHeadersDoNotHoldUpAnything(String remaining, String resetAfter) throws Exception {
        CompletableFuture<JsonObject> first = post("1", "a");
        post("1", "b");
        Map<String, String> headers = new HashMap<>();
        if (remaining != null) {
            headers.put("X-RateLimit-Remaining", remaining);
        }
        if (resetAfter != null) {
            headers.put("X-RateLimit-Reset-After", resetAfter);
        }

        sent.get(0).answer(200, OK, headers);

        assertCreated(first);
        awaitSent("1/a", "1/b");
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "[]", "null", "{\"retry_after\":\"soon\"}", "{\"retry_after\":-1}", "<html>" })
    void aRejectionWithoutAUsableTimeWaitsOneSecond(String body) {
        post("1", "a");

        sent.get(0).answer(429, body);

        assertWaits(1_000);
    }

    @ParameterizedTest
    @CsvSource(quoteCharacter = '`', value = {
            "`{\"global\":true,\"retry_after\":3}`, X-Other", "`{\"retry_after\":3}`, X-RateLimit-Global",
            "`{\"retry_after\":3}`, X-RateLimit-Scope" })
    void aGlobalLimitHoldsBackEveryChannel(String body, String header) throws Exception {
        CompletableFuture<JsonObject> running = post("2", "a");
        post("2", "b");
        post("1", "a");

        sent.get(1).answer(429, body, Map.of(header, header.endsWith("Scope") ? "global" : "true"));
        waitFor().until(() -> time.activeTimers() == 2);
        sent.get(0).answer(200, OK);
        assertCreated(running);
        post("3", "a");
        assertThat(sentPosts()).containsExactly("2/a", "1/a");

        time.advance(2_999);
        assertThat(sentPosts()).hasSize(2);
        assertThat(time.activeTimers()).isEqualTo(3);
        time.advance(1);
        waitFor().untilAsserted(
                () -> assertThat(sentPosts().subList(2, sent.size())).containsExactlyInAnyOrder("1/a", "2/b", "3/a"));
    }

    @Test
    void aLimitOfOneChannelDoesNotHoldBackTheOthers() {
        post("1", "a");
        sent.get(0).answer(429, "{\"retry_after\":3,\"global\":false}", Map.of("X-RateLimit-Scope", "shared"));
        waitFor().until(() -> time.activeTimers() == 1);

        post("2", "a");

        assertThat(sentPosts()).containsExactly("1/a", "2/a");
    }

    @Test
    void aPostWhoseTurnDoesNotComeFailsWithoutARequest() throws Exception {
        CompletableFuture<JsonObject> slow = post("1", "a");
        time.advance(1_000);
        CompletableFuture<JsonObject> second = post("1", "b");
        time.advance(20_000);
        CompletableFuture<JsonObject> third = post("1", "c");

        time.advance(40_000);
        assertThat(second).isNotDone();
        time.advance(1);

        assertRateLimited(second);
        assertThat(third).isNotDone();
        sent.get(0).answer(200, OK);
        assertCreated(slow);
        awaitSent("1/a", "1/c");
    }

    @Test
    void postsThatCannotBeSentInTimeFailAtOnce() throws Exception {
        List<CompletableFuture<JsonObject>> waiting = new ArrayList<>();
        CompletableFuture<JsonObject> first = post("1", "0");
        for (int i = 1; i <= 5; i++) {
            waiting.add(post("1", String.valueOf(i)));
        }

        sent.get(0).answer(429, "{\"retry_after\":60.001}");

        assertThat(failure(first).getStatus()).isEqualTo(429);
        for (CompletableFuture<JsonObject> post : waiting) {
            assertRateLimited(post);
        }
        assertRateLimited(post("1", "later"));
        assertThat(sent).hasSize(1);

        time.advance(1);
        post("1", "last");
        assertWaits(60_000);
        awaitSent("1/0", "1/last");
    }

    @Test
    void aLongGlobalLimitFailsThePostsOfEveryChannelAtOnce() throws Exception {
        post("1", "a");
        CompletableFuture<JsonObject> retried = post("2", "a");
        sent.get(1).answer(502, "");
        waitFor().until(() -> time.activeTimers() == 1);
        CompletableFuture<JsonObject> waiting = post("2", "b");

        sent.get(0).answer(429, "{\"retry_after\":3600,\"global\":true}");

        assertThat(failure(retried).getStatus()).as("its own last error").isEqualTo(502);
        assertRateLimited(waiting);
        assertRateLimited(post("3", "a"));
        assertThat(sent).hasSize(2);
        assertIdle();
    }

    @Test
    void theTimeInTheQueueCountsForTheRetries() throws Exception {
        CompletableFuture<JsonObject> first = post("1", "a");
        CompletableFuture<JsonObject> second = post("1", "b");
        time.advance(50_000);
        sent.get(0).answer(200, OK);
        assertCreated(first);
        awaitSent("1/a", "1/b");

        sent.get(1).answer(429, "{\"retry_after\":10.001}");

        assertThat(failure(second).getStatus()).isEqualTo(429);
    }

    @Test
    void theTimeOfTheOwnRequestDoesNotCount() {
        post("1", "a");
        time.advance(100_000);

        sent.get(0).answer(429, "{\"retry_after\":60}");

        assertWaits(60_000);
    }

    @Test
    void theWaitsOfAPostAddUp() throws Exception {
        CompletableFuture<JsonObject> post = post("1", "a");
        for (int i = 0; i < 2; i++) {
            sent.get(i).answer(429, "{\"retry_after\":25}");
            assertWaits(25_000);
        }

        sent.get(2).answer(429, "{\"retry_after\":25}");

        assertThat(failure(post).getStatus()).isEqualTo(429);
    }
}
