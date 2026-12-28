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
package org.apache.camel.component.discord.connection;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.Predicate;

import org.apache.camel.CamelContext;
import org.apache.camel.component.discord.DiscordException;
import org.apache.camel.component.discord.client.DiscordGateway;
import org.apache.camel.component.discord.client.DiscordRestClient;
import org.apache.camel.component.discord.client.ExecutorGatewayScheduler;
import org.apache.camel.component.discord.client.JdkWebSocketTransport;
import org.apache.camel.spi.ExecutorServiceManager;
import org.apache.camel.spi.ThreadPoolProfile;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.json.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A gateway session that several listeners share, with the HTTP client and the thread that it runs on. The
 * {@link DiscordConnectionRegistry} creates, starts and closes it.
 */
public final class DiscordConnection {

    private static final Logger LOG = LoggerFactory.getLogger(DiscordConnection.class);
    private static final String THREAD_NAME = "DiscordGateway";

    private final Function<DiscordGateway.Listener, Session> opener;
    private final List<Registration> registrations = new CopyOnWriteArrayList<>();
    private volatile boolean ready;
    private volatile DiscordException failure;
    private volatile String lastDisconnectReason;
    // both are guarded by this
    private Session session;
    private boolean closed;

    /**
     * A gateway session and what frees the resources that it runs on. Neither closing nor freeing blocks.
     */
    record Session(DiscordGateway gateway, Runnable resources) {

        void close() {
            // first, because its last task sends the close frame
            guarded("Stopping the gateway session", gateway::stop);
            resources.run();
        }
    }

    /**
     * A listener and whether its acquire has succeeded. The future is completed once, by whatever happens first: ready,
     * a failure, or the end of the wait. So an acquire either succeeds, and then the listener hears of a later fatal
     * error, or it throws.
     */
    record Registration(DiscordMessageListener listener, CompletableFuture<Void> acquired) {

        private boolean isActive() {
            return acquired.isDone() && !acquired.isCompletedExceptionally();
        }
    }

    /**
     * @param opener creates the session and its resources, when the connection is started
     */
    DiscordConnection(Function<DiscordGateway.Listener, Session> opener) {
        this.opener = opener;
    }

    /** A connection to Discord, which uses no resources until the registry starts it. */
    public static DiscordConnection create(DiscordConnectionRegistry.Key key, CamelContext context) {
        return new DiscordConnection(listener -> open(key, context, listener));
    }

    private static Session open(DiscordConnectionRegistry.Key key, CamelContext context, DiscordGateway.Listener listener) {
        HttpClient http = HttpClient.newHttpClient();
        try {
            // no retries: the gateway has its own
            DiscordRestClient rest
                    = new DiscordRestClient(http, key.restBaseUrl(), key.token(), context.getVersion(), 0);
            ExecutorServiceManager executors = context.getExecutorServiceManager();
            ThreadPoolProfile profile = new ThreadPoolProfile(THREAD_NAME);
            profile.setPoolSize(1);
            profile.setMaxPoolSize(1);
            // no limit: a full queue would drop events of the session, or even its end
            profile.setMaxQueueSize(-1);
            ScheduledExecutorService executor
                    = executors.newScheduledThreadPool(DiscordConnection.class, THREAD_NAME, profile);
            DiscordGateway gateway = new DiscordGateway(
                    new JdkWebSocketTransport(http), new ExecutorGatewayScheduler(executor), new Random()::nextDouble,
                    rest::getGatewayBot, key.gatewayUrl(), key.token(), DiscordGateway.intents(key.messageContent()),
                    listener);
            return new Session(gateway, () -> {
                // orderly, so that the tasks that are already queued still run
                executors.shutdown(executor);
                http.shutdown();
            });
        } catch (RuntimeException | Error e) {
            http.shutdown();
            throw e;
        }
    }

    /** Whether the session is up at this moment. */
    public boolean isReady() {
        return ready;
    }

    /** Why the session has ended for good, or null. */
    public DiscordException failure() {
        return failure;
    }

    /** Why the session was last lost or could not be made, or null. It stays after the session is back. */
    public String lastDisconnectReason() {
        return lastDisconnectReason;
    }

    /**
     * Creates the session and starts it. A failure to create it counts as a fatal error.
     *
     * @param onFatal called when the session ends for good, before anybody else hears of it
     */
    void start(Runnable onFatal) {
        Events events = new Events(onFatal);
        try {
            Session opened = opener.apply(events);
            synchronized (this) {
                session = opened;
            }
            // when the connection was closed meanwhile, the acquire that starts it fails, and its release ends the session
            opened.gateway().start();
        } catch (RuntimeException | Error e) {
            // also an error, such as no more threads: other acquires can be waiting already
            events.onFatal(new DiscordException(0, 0, "The connection to Discord could not be set up", e));
        }
    }

    /** Adds a listener. Its acquire has succeeded at once when the session is ready. */
    Registration register(DiscordMessageListener listener) {
        Registration registration = new Registration(listener, new CompletableFuture<>());
        // added before the state is read: an event that changes the state after that finds the registration
        registrations.add(registration);
        DiscordException cause = failure;
        if (cause != null) {
            registration.acquired().completeExceptionally(cause);
        } else if (ready) {
            registration.acquired().complete(null);
        }
        return registration;
    }

    /**
     * Waits until the session is ready.
     *
     * @throws DiscordException if the session has failed, is not ready in time, or the thread is interrupted
     */
    void awaitReady(Registration registration, Duration timeout) {
        CompletableFuture<Void> acquired = registration.acquired();
        try {
            acquired.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
        } catch (ExecutionException e) {
            // thrown below
        } catch (TimeoutException e) {
            String reason = lastDisconnectReason;
            acquired.completeExceptionally(new DiscordException(
                    0, 0, "The Discord gateway was not ready within " + TimeUtils.printDuration(timeout)
                          + (reason != null ? ". Last problem: " + reason : "")));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            acquired.completeExceptionally(
                    new DiscordException(0, 0, "Interrupted while waiting for the Discord gateway", e));
        }
        // the session can have become ready at the last moment, and then the end of the wait does not count
        if (acquired.isCompletedExceptionally()) {
            throw (DiscordException) acquired.exceptionNow();
        }
    }

    /**
     * Removes the registrations that match, if there are any.
     *
     * @return whether the last one was removed
     */
    boolean unregister(Predicate<Registration> match) {
        return registrations.removeIf(match) && registrations.isEmpty();
    }

    /** Ends the session, if it is still there, and each wait for it. Does not block, and works from any thread. */
    void close() {
        Session last;
        synchronized (this) {
            closed = true;
            ready = false;
            last = session;
            session = null;
        }
        if (last != null) {
            last.close();
        }
        DiscordException cause = failure != null ? failure : new DiscordException(0, 0, "The connection to Discord was closed");
        registrations.forEach(registration -> registration.acquired().completeExceptionally(cause));
    }

    private static void tell(Runnable callback) {
        guarded("A listener of the Discord connection", callback);
    }

    // also against errors, so that one failure does not keep the others from what they must hear or free
    private static void guarded(String what, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException | Error e) {
            // without the message and the stack trace, which can hold the content of a message
            LOG.warn("{} failed with {}", what, e.getClass().getName());
        }
    }

    /** The events of the session, on its thread. */
    private final class Events implements DiscordGateway.Listener {

        private final Runnable onFatal;

        private Events(Runnable onFatal) {
            this.onFatal = onFatal;
        }

        @Override
        public void onReady() {
            synchronized (DiscordConnection.this) {
                if (closed) {
                    return;
                }
                ready = true;
            }
            registrations.forEach(registration -> registration.acquired().complete(null));
        }

        @Override
        public void onMessage(JsonObject message, String ownUserId) {
            Object channelId = message.get("channel_id");
            if (channelId == null) {
                return;
            }
            for (Registration registration : registrations) {
                if (registration.isActive()) {
                    DiscordMessageListener listener = registration.listener();
                    tell(() -> {
                        if (channelId.equals(listener.channelId())) {
                            listener.onMessage(message, ownUserId);
                        }
                    });
                }
            }
        }

        @Override
        public void onDisconnected(String reason) {
            lastDisconnectReason = reason;
            ready = false;
        }

        @Override
        public void onFatal(DiscordException cause) {
            failure = cause;
            // before any acquire fails, so that trying again starts a new connection
            onFatal.run();
            // the acquires that still wait fail with the cause, the other listeners are told
            close();
            for (Registration registration : registrations) {
                if (registration.isActive()) {
                    tell(() -> registration.listener().onFatal(cause));
                }
            }
        }
    }
}
