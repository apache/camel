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

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.Processor;
import org.apache.camel.ShutdownRunningTask;
import org.apache.camel.Suspendable;
import org.apache.camel.SuspendableService;
import org.apache.camel.component.discord.connection.DiscordConnection;
import org.apache.camel.component.discord.connection.DiscordConnectionRegistry;
import org.apache.camel.component.discord.connection.DiscordMessageListener;
import org.apache.camel.health.HealthCheckHelper;
import org.apache.camel.health.HealthCheckRepository;
import org.apache.camel.spi.ExecutorServiceManager;
import org.apache.camel.spi.ShutdownAware;
import org.apache.camel.spi.ThreadPoolProfile;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.concurrent.ThreadPoolRejectedPolicy;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Routes the messages of a Discord channel, one after the other on a thread of its own. The gateway session is shared
 * with the other consumers of the component.
 * <p>
 * It is suspendable, so that the shutdown strategy of Camel first makes it leave the gateway, then waits for the
 * messages that it already has, and stops it after that.
 */
public class DiscordConsumer extends DefaultConsumer
        implements DiscordMessageListener, ShutdownAware, Suspendable, SuspendableService {

    private static final Logger LOG = LoggerFactory.getLogger(DiscordConsumer.class);
    private static final String THREAD_NAME = "DiscordConsumer";
    private static final int DEFAULT_MESSAGE = 0;
    private static final int REPLY = 19;

    private final DiscordEndpoint endpoint;
    // read by the thread of the gateway
    private volatile ExecutorService executor;
    // read by the health check
    private volatile DiscordConnection connection;
    // the messages that wait or are routed, of the current executor
    private volatile AtomicInteger pending = new AtomicInteger();
    // whether the shutdown strategy has had the chance to wait for them
    private volatile boolean drained;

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
        // a suspended consumer still has it
        if (executor == null) {
            pending = new AtomicInteger();
            // before the connection, which can deliver messages before acquire returns
            executor = createExecutor();
        }
        joinGateway();
    }

    @Override
    protected void doSuspend() throws Exception {
        leaveGateway();
        setHealthCheck(null);
        drained = true;
        super.doSuspend();
    }

    @Override
    protected void doResume() throws Exception {
        super.doResume();
        if (getFatalError() != null) {
            // only a restart helps
            return;
        }
        try {
            joinGateway();
        } catch (Exception e) {
            // the base class regards the consumer as stopped now, and would not call it
            doStop();
            throw e;
        }
    }

    private void joinGateway() {
        drained = false;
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
        connection = endpoint.getComponent().getConnectionRegistry().acquire(key, this);
        if (getFatalError() != null) {
            // by a message that arrived before the connection was known here
            leaveGateway();
        }
    }

    private void leaveGateway() {
        DiscordConnection lastConnection = connection;
        connection = null;
        if (lastConnection != null) {
            endpoint.getComponent().getConnectionRegistry().release(lastConnection, this);
        }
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
        leaveGateway();
        ExecutorService lastExecutor = executor;
        executor = null;
        if (lastExecutor != null) {
            shutdown(lastExecutor);
        }
        drained = false;
        setHealthCheck(null);
        super.doStop();
    }

    private void shutdown(ExecutorService lastExecutor) {
        ExecutorServiceManager manager = endpoint.getCamelContext().getExecutorServiceManager();
        if (!drained) {
            manager.shutdownGraceful(lastExecutor);
            return;
        }
        // what is left now has outlasted the timeout of the shutdown strategy
        int dropped = manager.shutdownNow(lastExecutor).size();
        if (dropped > 0) {
            LOG.warn("Dropped {} waiting messages of channel {}, because the shutdown timed out", dropped, channelId());
        }
    }

    // it is suspended instead
    @Override
    public boolean deferShutdown(ShutdownRunningTask shutdownRunningTask) {
        return false;
    }

    // with the message that is being routed: without it, there would be a moment between the queue and the route when a
    // message is not counted at all
    @Override
    public int getPendingExchangesSize() {
        return pending.get();
    }

    @Override
    public void prepareShutdown(boolean suspendOnly, boolean forced) {
        // nothing to do
    }

    @Override
    public boolean isRunAllowed() {
        return getFatalError() == null && super.isRunAllowed();
    }

    // like the other consumers that take their work from a queue
    @Override
    protected boolean isStopOnFatalError() {
        return true;
    }

    @Override
    public boolean handleFatalError(Throwable error) {
        boolean stopped = super.handleFatalError(error);
        if (stopped) {
            leaveGateway();
        }
        return stopped;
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
            execute(executor, () -> getExceptionHandler().handleException(failure));
            return;
        }
        AtomicInteger counter = pending;
        ExecutorService pool = executor;
        counter.incrementAndGet();
        if (!execute(pool, () -> process(copy, bot, counter, pool))) {
            counter.decrementAndGet();
        }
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
        execute(executor, () -> getExceptionHandler().handleException(cause));
    }

    private static boolean execute(ExecutorService pool, Runnable task) {
        if (pool == null) {
            return false;
        }
        try {
            pool.execute(task);
            return true;
        } catch (RejectedExecutionException e) {
            LOG.debug("Ignoring an event that arrived while the consumer stops");
            return false;
        }
    }

    private void process(JsonObject message, boolean bot, AtomicInteger counter, ExecutorService pool) {
        if (getFatalError() != null) {
            counter.decrementAndGet();
            return;
        }
        Exchange exchange = null;
        CompletableFuture<Void> routed = new CompletableFuture<>();
        try {
            exchange = createExchange(false);
            populate(exchange, message, bot);
            getAsyncProcessor().process(exchange, doneSync -> routed.complete(null));
        } catch (Exception | Error e) {
            // also an error, which would end the thread without the exception handler hearing of it
            routed.completeExceptionally(e);
        }
        Exchange last = exchange;
        if (awaitRoute(routed, pool)) {
            finish(last, routed, counter);
        } else {
            // the route still uses the exchange, which must not be released before
            routed.whenComplete((nothing, failure) -> finish(last, routed, counter));
        }
    }

    /**
     * Waits for an asynchronous route too, which keeps the order.
     *
     * @return false when the executor was shut down before the route was done
     */
    private static boolean awaitRoute(CompletableFuture<Void> routed, ExecutorService pool) {
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    routed.get();
                    return true;
                } catch (ExecutionException e) {
                    return true;
                } catch (InterruptedException e) {
                    // a step of the route can also have left the flag set, which is no reason to go on with the next
                    // message
                    interrupted = true;
                    if (pool.isShutdown()) {
                        return false;
                    }
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void finish(Exchange exchange, CompletableFuture<Void> routed, AtomicInteger counter) {
        try {
            Throwable failure = routed.isCompletedExceptionally() ? routed.exceptionNow() : exchange.getException();
            if (failure == null) {
                return;
            }
            if (exchange != null && exchange.getException() == null) {
                exchange.setException(failure);
            }
            VirtualMachineError fatal = ObjectHelper.getVirtualMachineError(failure);
            if (fatal != null) {
                handleFatalError(fatal);
            }
            getExceptionHandler().handleException("Error processing exchange", exchange, failure);
        } finally {
            if (exchange != null) {
                releaseExchange(exchange, false);
            }
            counter.decrementAndGet();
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
