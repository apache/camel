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

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;

import org.apache.camel.component.discord.DiscordException;
import org.apache.camel.util.json.JsonObject;

/**
 * Sends the posts to each channel one at a time, in the order of the calls, retries included, and not before the rate
 * limits allow it. Channels only wait for each other when Discord announces a global limit. A post that would wait
 * longer than {@link DiscordRestClient#MAX_TOTAL_WAIT} in all fails as soon as that is known.
 * <p>
 * No thread is blocked. The state is guarded by a lock, under which nothing is called: what a change leads to is
 * collected as {@link Work}, and done after the lock is released. The answers and the timers arrive on threads of their
 * own, so that a long queue does not grow the stack.
 */
final class PostQueue {

    private static final long NEVER = Long.MAX_VALUE;
    private static final long MAX_WAIT = DiscordRestClient.MAX_TOTAL_WAIT.toMillis();

    private final Object lock = new Object();
    private final Function<HttpRequest, CompletableFuture<HttpResponse<String>>> sender;
    private final int maxRetries;
    private final RestClock clock;
    // the rest is guarded by the lock; a channel is only here while it has posts or a limit
    private final Map<String, Channel> channels = new HashMap<>();
    private long globalLimit;
    private boolean closed;

    private static final class Channel {
        /** The first one is the one that is sent, or that waits to be sent again. */
        private final Deque<Post> posts = new ArrayDeque<>();
        private boolean sending;
        private long limit;
        private CompletableFuture<Boolean> timer;
        private long timerAt;
    }

    private static final class Post {
        private final String channelId;
        private final HttpRequest request;
        private final CompletableFuture<JsonObject> result = new CompletableFuture<>();
        // not guarded
        private volatile CompletableFuture<?> exchange;
        private boolean finished;
        private int attempt;
        private DiscordException lastError;
        private long notBefore;
        private long waitingSince;
        /** Without the time since waitingSince. The time that the own requests take does not count. */
        private long waited;

        private Post(String channelId, HttpRequest request) {
            this.channelId = channelId;
            this.request = request;
        }

        private long deadline() {
            return waitingSince + MAX_WAIT - waited;
        }
    }

    /** What to do after the lock is released. Completing a post can run any code, so that comes last. */
    private static final class Work {
        private final List<Runnable> steps = new ArrayList<>();
        private final List<Runnable> completions = new ArrayList<>();
    }

    /**
     * @param sender     sends a request; the future that it returns ends the request when it is cancelled
     * @param maxRetries how many times a post can be sent again
     */
    PostQueue(Function<HttpRequest, CompletableFuture<HttpResponse<String>>> sender, int maxRetries, RestClock clock) {
        this.sender = sender;
        this.maxRetries = maxRetries;
        this.clock = clock;
    }

    /**
     * Adds a post to the queue of its channel.
     *
     * @return the created message; cancelling it takes the post out of the queue, or ends its request
     */
    CompletableFuture<JsonObject> post(String channelId, HttpRequest request) {
        Post post = new Post(channelId, request);
        // for a result that the caller completes: without effect when it is completed here
        post.result.whenComplete((created, failure) -> abandoned(post));
        change(work -> {
            long now = clock.millis();
            post.waitingSince = now;
            channels.computeIfAbsent(channelId, id -> new Channel()).posts.add(post);
            advance(channelId, now, work);
        });
        return post.result;
    }

    /**
     * Fails the posts that wait, and those that are added later. A request that is already sent can still finish.
     */
    void close() {
        change(work -> {
            closed = true;
            advanceAll(clock.millis(), work);
        });
    }

    /** The number of channels that have posts or a limit. */
    int activeChannels() {
        synchronized (lock) {
            return channels.size();
        }
    }

    private void change(Consumer<Work> change) {
        Work work = new Work();
        synchronized (lock) {
            change.accept(work);
        }
        try {
            work.steps.forEach(Runnable::run);
        } finally {
            work.completions.forEach(Runnable::run);
        }
    }

    private void send(Post post) {
        if (post.result.isDone()) {
            return;
        }
        CompletableFuture<HttpResponse<String>> exchange = sender.apply(post.request);
        post.exchange = exchange;
        if (post.result.isDone()) {
            // abandoned before the exchange could be seen
            exchange.cancel(true);
        }
        exchange.whenCompleteAsync((response, failure) -> answered(post, response, failure));
    }

    private void answered(Post post, HttpResponse<String> response, Throwable failure) {
        DiscordAnswer answer = DiscordAnswer.of(response, failure, post.attempt);
        change(work -> {
            long now = clock.millis();
            // it can be gone, when the post was abandoned
            Channel channel = channels.computeIfAbsent(post.channelId, id -> new Channel());
            channel.limit = Math.max(channel.limit, now + answer.channelWait());
            if (!post.finished) {
                channel.sending = false;
                if (answer.retryAfter() != DiscordAnswer.NO_RETRY && post.attempt < maxRetries) {
                    post.attempt++;
                    post.lastError = answer.error();
                    post.notBefore = now + answer.retryAfter();
                    post.waitingSince = now;
                } else {
                    channel.posts.remove();
                    finish(post, answer.value(), answer.error(), work);
                }
            }
            if (answer.globalWait() > 0) {
                globalLimit = Math.max(globalLimit, now + answer.globalWait());
                advanceAll(now, work);
            } else {
                advance(post.channelId, now, work);
            }
        });
    }

    private void abandoned(Post post) {
        change(work -> {
            if (post.finished) {
                return;
            }
            post.finished = true;
            Channel channel = channels.get(post.channelId);
            if (channel.sending && channel.posts.peek() == post) {
                channel.sending = false;
                CompletableFuture<?> exchange = post.exchange;
                if (exchange != null) {
                    work.steps.add(() -> exchange.cancel(true));
                }
            }
            channel.posts.remove(post);
            advance(post.channelId, clock.millis(), work);
        });
    }

    private static void finish(Post post, JsonObject created, DiscordException error, Work work) {
        post.finished = true;
        work.completions.add(
                error != null ? () -> post.result.completeExceptionally(error) : () -> post.result.complete(created));
    }

    private void advanceAll(long now, Work work) {
        List.copyOf(channels.keySet()).forEach(channelId -> advance(channelId, now, work));
    }

    // brings a channel up to date after any change: fails what cannot be sent in time, sends what can be sent now, and
    // sets the timer for the next change
    private void advance(String channelId, long now, Work work) {
        Channel channel = channels.get(channelId);
        long limit = Math.max(channel.limit, globalLimit);
        failLatePosts(channel, Math.max(now, limit), work);
        Post first = channel.posts.peek();
        if (first == null) {
            if (closed || channel.limit <= now) {
                setTimer(channelId, channel, NEVER, now, work);
                channels.remove(channelId);
            } else {
                setTimer(channelId, channel, channel.limit, now, work);
            }
            return;
        }
        long start = Math.max(limit, first.notBefore);
        if (!channel.sending && start <= now) {
            channel.sending = true;
            first.waited += now - first.waitingSince;
            work.steps.add(() -> send(first));
        }
        long next = channel.sending ? NEVER : start;
        Iterator<Post> posts = channel.posts.iterator();
        posts.next();
        if (posts.hasNext()) {
            // the later ones have later deadlines
            next = Math.min(next, posts.next().deadline() + 1);
        }
        setTimer(channelId, channel, next, now, work);
    }

    private void failLatePosts(Channel channel, long earliest, Work work) {
        Iterator<Post> posts = channel.posts.iterator();
        if (channel.sending) {
            posts.next();
        }
        while (posts.hasNext()) {
            Post post = posts.next();
            if (closed) {
                posts.remove();
                finish(post, null, post.lastError != null ? post.lastError : stopped(), work);
            } else if (Math.max(earliest, post.notBefore) > post.deadline()) {
                posts.remove();
                finish(post, null, post.lastError != null ? post.lastError : tooLate(), work);
            } else if (post.attempt == 0) {
                // the later ones have later deadlines
                return;
            }
        }
    }

    private static DiscordException stopped() {
        return new DiscordException(0, 0, "The message was not posted: the producer has stopped");
    }

    private static DiscordException tooLate() {
        return new DiscordException(
                0, 0, "The message was not posted: because of the rate limit of Discord, or of the earlier messages to the "
                      + "channel, it would have to wait longer than " + Duration.ofMillis(MAX_WAIT).toSeconds() + " s");
    }

    private void setTimer(String channelId, Channel channel, long at, long now, Work work) {
        CompletableFuture<Boolean> current = channel.timer;
        if (current != null && channel.timerAt == at) {
            return;
        }
        channel.timer = null;
        if (current != null) {
            work.steps.add(() -> current.complete(false));
        }
        if (at != NEVER) {
            CompletableFuture<Boolean> timer = new CompletableFuture<>();
            channel.timer = timer;
            channel.timerAt = at;
            work.steps.add(() -> {
                timer.thenAccept(due -> {
                    if (due) {
                        CompletableFuture.runAsync(() -> timerDue(channelId, channel, timer));
                    }
                });
                clock.start(timer, at - now);
            });
        }
    }

    private void timerDue(String channelId, Channel channel, CompletableFuture<Boolean> timer) {
        change(work -> {
            // otherwise it was replaced at the last moment
            if (channel.timer == timer) {
                channel.timer = null;
                advance(channelId, clock.millis(), work);
            }
        });
    }
}
