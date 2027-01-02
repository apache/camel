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
package org.apache.camel.component.discord;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.component.discord.client.DiscordIds;
import org.apache.camel.component.discord.client.DiscordRestClient;
import org.apache.camel.spi.ThreadPoolProfile;
import org.apache.camel.support.DefaultAsyncProducer;
import org.apache.camel.util.concurrent.ThreadPoolRejectedPolicy;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * Posts the body of the message to a Discord channel, without blocking the calling thread. The route continues on a
 * thread pool of the producer.
 */
public class DiscordProducer extends DefaultAsyncProducer {

    private static final String THREAD_NAME = "DiscordProducer";
    private static final int MAX_CONTENT_LENGTH = 2000;

    private final DiscordEndpoint endpoint;
    private Duration requestTimeout = DiscordRestClient.REQUEST_TIMEOUT;
    private HttpClient httpClient;
    // these stay after a stop, so that a late exchange still fails in the normal way
    private volatile DiscordRestClient client;
    private volatile ExecutorService executor;

    public DiscordProducer(DiscordEndpoint endpoint) {
        super(endpoint);
        this.endpoint = endpoint;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        DiscordConfiguration configuration = endpoint.getConfiguration();
        String token = configuration.requireToken();
        executor = createExecutor();
        httpClient = HttpClient.newHttpClient();
        client = new DiscordRestClient(
                httpClient, configuration.getRestBaseUrl(), token, endpoint.getCamelContext().getVersion(),
                configuration.getMaxRetries(), requestTimeout);
    }

    private ExecutorService createExecutor() {
        ThreadPoolProfile profile = new ThreadPoolProfile(THREAD_NAME);
        // no limit: a full queue would make the route continue on a thread that the whole JVM shares
        profile.setMaxQueueSize(Integer.MAX_VALUE);
        // not the default CallerRuns, which drops the task without notice after a shutdown
        profile.setRejectedPolicy(ThreadPoolRejectedPolicy.Abort);
        return endpoint.getCamelContext().getExecutorServiceManager().newThreadPool(this, THREAD_NAME, profile);
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        if (client != null) {
            client.close();
        }
        if (httpClient != null) {
            // waits for the requests that are already sent
            httpClient.close();
            httpClient = null;
        }
        if (executor != null) {
            // does not wait, because a route step on this pool can be what stops the producer
            endpoint.getCamelContext().getExecutorServiceManager().shutdown(executor);
        }
    }

    // for tests, before the start
    void setRequestTimeout(Duration requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    HttpClient getHttpClient() {
        return httpClient;
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        try {
            ExecutorService pool = executor;
            client.createMessage(channelId(exchange), message(exchange))
                    .whenComplete((created, failure) -> runOn(pool, () -> {
                        try {
                            if (failure != null) {
                                exchange.setException(failure);
                            } else if (created.get("id") instanceof String id) {
                                exchange.getMessage().setHeader(DiscordConstants.MESSAGE_ID, id);
                            }
                        } finally {
                            callback.done(false);
                        }
                    }));
            return false;
        } catch (Exception e) {
            // nothing was sent
            exchange.setException(e);
            callback.done(true);
            return true;
        }
    }

    // runs the task exactly once, whatever happens to the pool: without it the exchange would never end
    private static void runOn(ExecutorService pool, Runnable task) {
        AtomicBoolean started = new AtomicBoolean();
        Runnable once = () -> {
            if (started.compareAndSet(false, true)) {
                task.run();
            }
        };
        try {
            pool.execute(once);
        } catch (RuntimeException | Error e) {
            // rejected after a stop, or no more threads
            once.run();
        }
    }

    // removes the header, which is meant for one post only and not for a later one of the route
    private static String takeHeader(Exchange exchange, String name) {
        String value = exchange.getIn().getHeader(name, String.class);
        exchange.getIn().removeHeader(name);
        return value;
    }

    // a header that is present but empty is an error, not the same as no header
    private String channelId(Exchange exchange) {
        String override = takeHeader(exchange, DiscordConstants.OVERRIDE_CHANNEL_ID);
        if (override == null) {
            return endpoint.getConfiguration().getChannelId();
        }
        return DiscordIds.requireId(override, "header " + DiscordConstants.OVERRIDE_CHANNEL_ID);
    }

    private JsonObject message(Exchange exchange) {
        String content = exchange.getIn().getBody(String.class);
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("The message body is empty: there is nothing to post to Discord");
        }
        int length = content.codePointCount(0, content.length());
        if (length > MAX_CONTENT_LENGTH) {
            throw new DiscordException(
                    0, 0, "The message has " + length + " characters, Discord accepts at most " + MAX_CONTENT_LENGTH);
        }
        JsonObject message = new JsonObject();
        message.put("content", content);
        if (endpoint.getConfiguration().isSuppressMentions()) {
            JsonObject allowedMentions = new JsonObject();
            allowedMentions.put("parse", new JsonArray());
            message.put("allowed_mentions", allowedMentions);
        }
        String replyTo = takeHeader(exchange, DiscordConstants.REPLY_TO_MESSAGE_ID);
        if (replyTo != null) {
            JsonObject reference = new JsonObject();
            reference.put("message_id",
                    DiscordIds.requireId(replyTo, "header " + DiscordConstants.REPLY_TO_MESSAGE_ID));
            reference.put("fail_if_not_exists", false);
            message.put("message_reference", reference);
        }
        return message;
    }
}
