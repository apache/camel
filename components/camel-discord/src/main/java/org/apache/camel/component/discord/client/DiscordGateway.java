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

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

import org.apache.camel.component.discord.DiscordException;
import org.apache.camel.util.json.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A session with the Discord gateway: it identifies the bot, keeps the connection alive, and connects again after a
 * loss, resuming the session when that is possible. All state belongs to the thread of the {@link GatewayScheduler}, so
 * there are no locks. Each connection attempt has a number, and what an earlier attempt still reports is ignored.
 * Neither the token nor the content of a frame is logged.
 */
public final class DiscordGateway {

    private static final Logger LOG = LoggerFactory.getLogger(DiscordGateway.class);
    private static final int NORMAL_CLOSE = 1000;
    private static final long HANDSHAKE_TIMEOUT = 20_000;
    private static final long STABLE_AFTER = 60_000;

    private enum Timer {
        HANDSHAKE,
        HEARTBEAT,
        STABLE,
        RECONNECT
    }

    private final GatewayTransport transport;
    private final GatewayScheduler scheduler;
    private final DoubleSupplier random;
    private final GatewayRetries retries;
    private final GatewayLog log = new GatewayLog();
    private final Supplier<CompletableFuture<JsonObject>> gatewayBot;
    private final String gatewayUrl;
    private final String token;
    private final int intents;
    private final Listener listener;
    // the only field that other threads use
    private volatile boolean stopped;
    private final Map<Timer, Runnable> timers = new EnumMap<>(Timer.class);
    private int attempt;
    private GatewayTransport.Connection connection;
    private boolean acknowledged;
    private String firstUrl;
    private String sessionId;
    private String resumeUrl;
    private String ownUserId;
    private Long sequence;

    /** Receives the events of the session, on its thread: hand off anything that takes time. */
    public interface Listener {

        /** The session is ready, for the first time or again after a loss. */
        void onReady();

        /** A message was posted. The own user ID is the one of the bot. */
        void onMessage(JsonObject message, String ownUserId);

        /** The connection is lost or could not be made. The session tries again by itself. */
        void onDisconnected(String reason);

        /** The session has ended because trying again cannot help. Called at most once, nothing is called after it. */
        void onFatal(DiscordException cause);
    }

    /**
     * @param random     gives numbers from 0 to 1, to spread heartbeats and reconnects
     * @param gatewayBot asks Discord for the gateway URL and the Identify quota
     * @param gatewayUrl the gateway URL to use for every connection, or null to use the ones that Discord returns
     */
    public DiscordGateway(GatewayTransport transport, GatewayScheduler scheduler, DoubleSupplier random,
                          Supplier<CompletableFuture<JsonObject>> gatewayBot, String gatewayUrl, String token, int intents,
                          Listener listener) {
        this.transport = transport;
        this.scheduler = scheduler;
        this.random = random;
        this.retries = new GatewayRetries(random);
        this.gatewayBot = gatewayBot;
        this.gatewayUrl = gatewayUrl;
        this.token = token;
        this.intents = intents;
        this.listener = listener;
    }

    /** The intents for reading server messages, with or without the privileged intent for their content. */
    public static int intents(boolean messageContent) {
        return GatewayFrames.intents(messageContent);
    }

    /** Starts the session. Only the first call has an effect: the first connection ends attempt 0. */
    public void start() {
        later(0, this::connect);
    }

    /** Ends the session for good, from any thread. Only a callback that is already running can still finish. */
    public void stop() {
        stopped = true;
        scheduler.execute(() -> {
            GatewayTransport.Connection last = connection;
            connection = null;
            endAttempt();
            if (last != null) {
                last.close(NORMAL_CLOSE, "");
            }
        });
    }

    // an unexpected failure must not leave a session behind that is silently dead
    private void runIn(int expectedAttempt, Runnable step) {
        if (stopped || expectedAttempt != attempt) {
            return;
        }
        try {
            step.run();
        } catch (RuntimeException | Error e) {
            // without the message, which can hold the content of a frame
            String type = e.getClass().getName();
            lost("The gateway session failed unexpectedly (" + type + ")", type);
        }
    }

    private void later(int expectedAttempt, Runnable step) {
        scheduler.execute(() -> runIn(expectedAttempt, step));
    }

    private void startTimer(Timer timer, long delay, Runnable step) {
        cancelTimer(timer);
        int current = attempt;
        timers.put(timer, scheduler.schedule(() -> runIn(current, step), delay));
    }

    private void cancelTimer(Timer timer) {
        Runnable canceller = timers.remove(timer);
        if (canceller != null) {
            canceller.run();
        }
    }

    private void tell(Runnable callback) {
        if (stopped) {
            return;
        }
        try {
            callback.run();
        } catch (Exception e) {
            // without the message and the stack trace, which can hold the content of a frame
            LOG.warn("The listener of the gateway session failed with {}", e.getClass().getName());
        }
    }

    private void connect() {
        endAttempt();
        if (sessionId != null) {
            open(retries.isResumeUrlUnreachable() ? firstUrl : resumeUrl);
        } else {
            // also with a configured URL, because the answer holds the Identify quota
            int current = attempt;
            gatewayBot.get()
                    .whenComplete((answer, failure) -> later(current, () -> onGatewayBot(answer, failure)));
        }
    }

    // once the token has worked, a 403 without a code of Discord comes from something in between, such as a proxy
    private boolean isRejection(DiscordException e) {
        return e.getStatus() == 401 || e.getStatus() == 403 && (e.getCode() != 0 || !log.wasReady());
    }

    private void onGatewayBot(JsonObject answer, Throwable failure) {
        if (failure != null) {
            Throwable cause = DiscordAnswer.unwrap(failure);
            String reason = cause instanceof DiscordException ? cause.getMessage() : cause.getClass().getSimpleName();
            if (cause instanceof DiscordException e && isRejection(e)) {
                fatal(e);
            } else if (cause instanceof RateLimitedException e) {
                // there is no session here that could be lost
                reconnect("Asking Discord for the gateway URL failed: " + reason, false, null,
                        Math.max(e.getRetryAfter(), retries.nextDelay(true)));
            } else {
                lost("Asking Discord for the gateway URL failed: " + reason);
            }
            return;
        }
        JsonObject limit = GatewayFrames.object(answer, "session_start_limit");
        if (limit.get("remaining") instanceof Number remaining && remaining.longValue() <= 0) {
            long wait = GatewayFrames.positive(limit, "reset_after");
            if (wait > 0) {
                String reason = "The daily limit of sessions is used up, trying again in " + (wait + 999) / 1000 + " s";
                log.quotaUsedUp(reason);
                startTimer(Timer.RECONNECT, wait, this::connect);
                tell(() -> listener.onDisconnected(reason));
            } else {
                lost("The daily limit of sessions is used up");
            }
            return;
        }
        firstUrl = gatewayUrl != null ? gatewayUrl : GatewayFrames.string(answer, "url");
        if (firstUrl != null) {
            sequence = null;
            open(firstUrl);
        } else {
            lost("Discord did not return a gateway URL");
        }
    }

    private void open(String url) {
        int current = attempt;
        retries.connecting();
        acknowledged = true;
        startTimer(Timer.HANDSHAKE, HANDSHAKE_TIMEOUT, () -> lost("The gateway session was not ready in time"));
        transport.connect(GatewayFrames.uri(url), new GatewayTransport.Listener() {
            @Override
            public void onOpen(GatewayTransport.Connection opened) {
                scheduler.execute(() -> {
                    if (current == attempt) {
                        connection = opened;
                    } else {
                        // too late: nobody else would close it
                        opened.abort();
                    }
                });
                if (stopped) {
                    // the scheduler can be shut down already, and then it drops the task
                    opened.abort();
                }
            }

            @Override
            public void onText(String message) {
                later(current, () -> onFrame(message));
            }

            @Override
            public void onClosed(int code, String reason) {
                later(current, () -> onClose(code));
            }
        }).whenComplete((opened, failure) -> {
            if (failure != null) {
                String kind = DiscordAnswer.unwrap(failure).getClass().getSimpleName();
                later(current, () -> lost("Connecting to the Discord gateway failed (" + kind + ")"));
            }
        });
    }

    private void onFrame(String text) {
        JsonObject frame = GatewayFrames.parse(text);
        if (frame == null) {
            LOG.warn("Ignoring a gateway message of {} characters that is not a JSON object", text.length());
            return;
        }
        int op = GatewayFrames.op(frame);
        switch (op) {
            case GatewayFrames.DISPATCH -> onDispatch(frame);
            case GatewayFrames.HEARTBEAT -> sendHeartbeat();
            case GatewayFrames.RECONNECT -> lost("Discord asked for a new connection");
            case GatewayFrames.INVALID_SESSION -> onInvalidSession(frame.get("d"));
            case GatewayFrames.HELLO -> onHello(GatewayFrames.object(frame, "d"));
            case GatewayFrames.HEARTBEAT_ACK -> acknowledged = true;
            default -> LOG.debug("Ignoring a gateway message with op {}", op);
        }
    }

    private void onHello(JsonObject data) {
        if (timers.containsKey(Timer.HEARTBEAT)) {
            // this connection has had its Hello
            return;
        }
        long interval = GatewayFrames.positive(data, "heartbeat_interval");
        if (interval <= 0) {
            lost("The Discord gateway sent an unusable Hello");
            return;
        }
        retries.helloReceived();
        startTimer(Timer.HEARTBEAT, (long) (interval * random.getAsDouble()), () -> onHeartbeatDue(interval));
        if (sessionId == null) {
            connection.sendText(GatewayFrames.identify(token, intents));
            retries.identifySent();
            return;
        }
        connection.sendText(GatewayFrames.resume(token, sessionId, sequence));
        retries.resumeSent();
    }

    private void onHeartbeatDue(long interval) {
        if (!acknowledged) {
            lost("The Discord gateway did not acknowledge a heartbeat");
            return;
        }
        acknowledged = false;
        startTimer(Timer.HEARTBEAT, interval, () -> onHeartbeatDue(interval));
        sendHeartbeat();
    }

    // leaves acknowledged alone: a requested heartbeat can come right before the next one is due
    private void sendHeartbeat() {
        connection.sendText(GatewayFrames.heartbeat(sequence));
    }

    private void onDispatch(JsonObject frame) {
        if (frame.get("s") instanceof Number number) {
            sequence = number.longValue();
        }
        if ("READY".equals(frame.get("t"))) {
            JsonObject data = GatewayFrames.object(frame, "d");
            sessionId = GatewayFrames.string(data, "session_id");
            String url = GatewayFrames.string(data, "resume_gateway_url");
            // the token is sent there, so it must not be less protected than the first connection
            boolean safe = url != null && (url.startsWith("wss:") || url.startsWith("ws:") && firstUrl.startsWith("ws:"));
            resumeUrl = gatewayUrl == null && safe ? url : firstUrl;
            ownUserId = GatewayFrames.string(GatewayFrames.object(data, "user"), "id");
            onReady();
        } else if ("RESUMED".equals(frame.get("t"))) {
            onReady();
        } else if ("MESSAGE_CREATE".equals(frame.get("t")) && frame.get("d") instanceof JsonObject message) {
            tell(() -> listener.onMessage(message, ownUserId));
        }
    }

    private void onReady() {
        cancelTimer(Timer.HANDSHAKE);
        startTimer(Timer.STABLE, STABLE_AFTER, retries::stable);
        retries.ready();
        log.ready();
        tell(listener::onReady);
    }

    private void onInvalidSession(Object resumable) {
        boolean sessionLost = (!Boolean.TRUE.equals(resumable) || retries.areResumesUsedUp()) && dropSession();
        reconnect("Discord rejected the gateway session", sessionLost, null, retries.nextInvalidSessionDelay());
    }

    private void onClose(int code) {
        connection = null;
        switch (GatewayCloseCodes.actionFor(code)) {
            case FATAL -> fatal(new DiscordException(0, code, GatewayCloseCodes.describe(code)));
            case IDENTIFY -> reconnect(GatewayCloseCodes.describe(code), dropSession(), null, retries.nextDelay(true));
            case RESUME -> lost(GatewayCloseCodes.describe(code));
        }
    }

    private void fatal(DiscordException cause) {
        endAttempt();
        tell(() -> listener.onFatal(cause));
        stopped = true;
    }

    private void lost(String reason) {
        lost(reason, null);
    }

    private void lost(String reason, String unexpected) {
        boolean sessionLost = retries.areResumesUsedUp() && dropSession();
        reconnect(reason, sessionLost, unexpected, retries.nextDelay(sessionId == null));
    }

    private void reconnect(String reason, boolean sessionLost, String unexpected, long delay) {
        endAttempt();
        log.disconnected(reason, sessionLost, unexpected, delay);
        startTimer(Timer.RECONNECT, delay, this::connect);
        tell(() -> listener.onDisconnected(reason));
    }

    // whether there was a session
    private boolean dropSession() {
        boolean dropped = sessionId != null;
        sessionId = null;
        retries.sessionDropped();
        return dropped;
    }

    // drops the connection without a close frame, because the codes 1000 and 1001 would end the session
    private void endAttempt() {
        attempt++;
        timers.values().forEach(Runnable::run);
        timers.clear();
        GatewayTransport.Connection dropped = connection;
        connection = null;
        if (dropped != null) {
            dropped.abort();
        }
    }
}
