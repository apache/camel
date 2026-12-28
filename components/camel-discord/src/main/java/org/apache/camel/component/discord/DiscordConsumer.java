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

import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.Processor;
import org.apache.camel.component.discord.connection.DiscordConnection;
import org.apache.camel.component.discord.connection.DiscordConnectionRegistry;
import org.apache.camel.component.discord.connection.DiscordMessageListener;
import org.apache.camel.health.HealthCheckHelper;
import org.apache.camel.health.HealthCheckRepository;
import org.apache.camel.spi.ThreadPoolProfile;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.util.concurrent.ThreadPoolRejectedPolicy;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Routes the messages of a Discord channel, one after the other on a thread of its own. The gateway session is shared
 * with the other consumers of the component.
 */
public class DiscordConsumer extends DefaultConsumer implements DiscordMessageListener {

    private static final Logger LOG = LoggerFactory.getLogger(DiscordConsumer.class);
    private static final String THREAD_NAME = "DiscordConsumer";
    private static final int DEFAULT_MESSAGE = 0;
    private static final int REPLY = 19;

    private final DiscordEndpoint endpoint;
    // read by the thread of the gateway
    private volatile ExecutorService executor;
    // read by the health check
    private volatile DiscordConnection connection;

    public DiscordConsumer(DiscordEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
        this.endpoint = endpoint;
    }

    @Override
    public DiscordEndpoint getEndpoint() {
        return endpoint;
    }

    /** The gateway session, or null when the consumer is not started. */
    DiscordConnection getConnection() {
        return connection;
    }

    // when this fails, the base class calls doStop
    @Override
    protected void doStart() throws Exception {
        super.doStart();
        DiscordConfiguration configuration = endpoint.getConfiguration();
        DiscordConnectionRegistry.Key key = new DiscordConnectionRegistry.Key(
                configuration.requireToken(), configuration.isMessageContent(), configuration.getRestBaseUrl(),
                configuration.getGatewayUrl());

        // health-check is optional so discover and resolve
        if (HealthCheckHelper.getHealthCheckRepository(
                endpoint.getCamelContext(), "consumers", HealthCheckRepository.class)
            != null) {
            setHealthCheck(new DiscordConsumerHealthCheck(this, getRouteId()));
        }
        // before the connection, which can deliver messages before acquire returns
        executor = createExecutor();
        connection = endpoint.getComponent().getConnectionRegistry().acquire(key, this);
    }

    private ExecutorService createExecutor() {
        ThreadPoolProfile profile = new ThreadPoolProfile(THREAD_NAME);
        profile.setPoolSize(1);
        profile.setMaxPoolSize(1);
        // no limit: with the defaults of Camel, a full queue would make the gateway thread run the route, out of order
        // (zero or less would mean no queue at all)
        profile.setMaxQueueSize(Integer.MAX_VALUE);
        profile.setRejectedPolicy(ThreadPoolRejectedPolicy.Abort);
        return endpoint.getCamelContext().getExecutorServiceManager().newThreadPool(this, THREAD_NAME, profile);
    }

    // also called after a failed start, and without a start
    @Override
    protected void doStop() throws Exception {
        // first, so that nothing new arrives while the queued messages are processed
        DiscordConnection lastConnection = connection;
        connection = null;
        if (lastConnection != null) {
            endpoint.getComponent().getConnectionRegistry().release(lastConnection, this);
        }
        ExecutorService lastExecutor = executor;
        executor = null;
        if (lastExecutor != null) {
            endpoint.getCamelContext().getExecutorServiceManager().shutdownGraceful(lastExecutor);
        }
        setHealthCheck(null);
        super.doStop();
    }

    @Override
    public String channelId() {
        return endpoint.getConfiguration().getChannelId();
    }

    @Override
    public void onMessage(JsonObject message, String ownUserId) {
        if (!(message.get("type") instanceof Number type)
                || type.intValue() != DEFAULT_MESSAGE && type.intValue() != REPLY) {
            return;
        }
        if (!(message.get("author") instanceof JsonObject author) || !(author.get("id") instanceof String authorId)) {
            LOG.debug("Ignoring a message without an author");
            return;
        }
        if (authorId.equals(ownUserId)) {
            return;
        }
        boolean bot = Boolean.TRUE.equals(author.get("bot"));
        if (endpoint.getConfiguration().isIgnoreBots() && (bot || message.get("webhook_id") != null)) {
            return;
        }
        JsonObject copy;
        try {
            // here, because the other consumers of the channel get the same object, and their routes can change it
            copy = (JsonObject) copy(message);
        } catch (RuntimeException | StackOverflowError e) {
            // without the cause, which can hold the content of the message
            DiscordException failure = new DiscordException(
                    0, 0, "A message could not be read (" + e.getClass().getSimpleName() + ")");
            execute(() -> getExceptionHandler().handleException(failure));
            return;
        }
        execute(() -> process(copy, bot));
    }

    // the other values are immutable
    private static Object copy(Object value) {
        if (value instanceof JsonObject object) {
            JsonObject copy = new JsonObject();
            object.forEach((key, member) -> copy.put(key, copy(member)));
            return copy;
        }
        if (value instanceof JsonArray array) {
            JsonArray copy = new JsonArray();
            array.forEach(element -> copy.add(copy(element)));
            return copy;
        }
        return value;
    }

    @Override
    public void onFatal(DiscordException cause) {
        // not on the thread of the gateway, because the exception handler can be the route
        execute(() -> getExceptionHandler().handleException(cause));
    }

    private void execute(Runnable task) {
        ExecutorService current = executor;
        if (current == null) {
            return;
        }
        try {
            current.execute(task);
        } catch (RejectedExecutionException e) {
            LOG.debug("Ignoring an event that arrived while the consumer stops");
        }
    }

    private void process(JsonObject message, boolean bot) {
        Exchange exchange = null;
        try {
            Throwable failure;
            try {
                exchange = createExchange(false);
                populate(exchange, message, bot);
                // waits for an asynchronous route too, which keeps the order
                getProcessor().process(exchange);
                failure = exchange.getException();
            } catch (Exception | Error e) {
                // also an error, which would end the thread without the exception handler hearing of it
                failure = e;
                if (exchange != null) {
                    exchange.setException(e);
                }
            }
            if (failure != null) {
                getExceptionHandler().handleException("Error processing exchange", exchange, failure);
            }
        } finally {
            if (exchange != null) {
                releaseExchange(exchange, false);
            }
        }
    }

    private static void populate(Exchange exchange, JsonObject message, boolean bot) {
        JsonObject author = (JsonObject) message.get("author");
        Message in = exchange.getIn();
        in.setBody(message.get("content") instanceof String content ? content : "");
        setHeader(in, DiscordConstants.MESSAGE_ID, message.get("id"));
        setHeader(in, DiscordConstants.CHANNEL_ID, message.get("channel_id"));
        setHeader(in, DiscordConstants.GUILD_ID, message.get("guild_id"));
        setHeader(in, DiscordConstants.AUTHOR_ID, author.get("id"));
        setHeader(in, DiscordConstants.AUTHOR_NAME,
                author.get("global_name") instanceof String displayName ? displayName : author.get("username"));
        in.setHeader(DiscordConstants.AUTHOR_IS_BOT, bot);
        setHeader(in, DiscordConstants.TIMESTAMP, message.get("timestamp"));
        exchange.setProperty(DiscordConstants.RAW_MESSAGE, message);
    }

    private static void setHeader(Message message, String name, Object value) {
        if (value instanceof String) {
            message.setHeader(name, value);
        }
    }
}
