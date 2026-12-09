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
package org.apache.camel.component.openfga;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncProcessor;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.spi.ThreadPoolProfile;

/**
 * Component-local lifecycle and completion handling for the SDK's already asynchronous requests. There is no
 * authorization worker pool or submission queue. Request preparation runs on the caller; only future completion and
 * routing continuations are dispatched, so a route cannot occupy the request deadline scheduler.
 *
 * @since 4.24
 */
public final class OpenFgaAsyncRequests implements AutoCloseable {
    @FunctionalInterface
    public interface Action {
        CompletableFuture<?> run() throws Exception;

        default void abandoned(Throwable failure) {
        }
    }

    @FunctionalInterface
    public interface Preparation {
        Action prepare(Exchange snapshot) throws Exception;
    }

    private final CamelContext context;
    private final ScheduledExecutorService deadlines;
    private final ExecutorService completions;
    // keyed by identity: DefaultExchange does not override equals, and an exchange is in flight here at most once
    private final Map<Exchange, Request> byExchange = new ConcurrentHashMap<>();
    private final Map<Exchange, Request> bySnapshot = new ConcurrentHashMap<>();
    private final ThreadLocal<Request> submitting = new ThreadLocal<>();
    private volatile boolean closed;

    public OpenFgaAsyncRequests(CamelContext context, Object owner) {
        this.context = context;
        // one deadline timer per in-flight request: the default profile would wrap the scheduler in a queue of 1000
        // entries and reject the 1001st pending deadline after its SDK request was already sent, so no bound here
        ThreadPoolProfile deadlineProfile = new ThreadPoolProfile("OpenFgaDeadline");
        deadlineProfile.setPoolSize(1);
        deadlineProfile.setMaxPoolSize(1);
        deadlineProfile.setMaxQueueSize(-1);
        deadlines = context.getExecutorServiceManager().newScheduledThreadPool(owner, "OpenFgaDeadline", deadlineProfile);
        completions = context.getExecutorServiceManager().newCachedThreadPool(owner, "OpenFgaCompletion");
    }

    public boolean process(Exchange exchange, AsyncCallback callback, Preparation preparation) {
        if (closed) {
            exchange.setException(new CancellationException("OpenFGA producer or policy is stopped"));
            callback.done(true);
            return true;
        }
        Request request;
        try {
            request = new Request(exchange, callback);
        } catch (Exception failure) {
            exchange.setException(failure);
            callback.done(true);
            return true;
        }
        byExchange.put(exchange, request);
        bySnapshot.put(request.snapshot, request);
        try {
            request.action = preparation.prepare(request.snapshot);
            if (request.finished.get() || closed) {
                request.cancel(new CancellationException("OpenFGA producer or policy is stopped"), null);
                request.abandoned();
                return false;
            }
            CompletableFuture<?> stage;
            submitting.set(request);
            try {
                stage = request.action.run();
            } finally {
                submitting.remove();
            }
            if (request.finished.get()) {
                stage.cancel(true);
            } else {
                stage.whenComplete((result, failure) -> dispatch(() -> request.complete(failure)));
            }
        } catch (Exception failure) {
            dispatch(() -> request.complete(failure));
        }
        return false;
    }

    <T> CompletableFuture<T> bound(CompletableFuture<T> source, long timeout) {
        Objects.requireNonNull(source, "The OpenFGA SDK returned no request future");
        CompletableFuture<T> result = new CompletableFuture<>();
        AtomicBoolean settled = new AtomicBoolean();
        AtomicReference<ScheduledFuture<?>> deadline = new AtomicReference<>();
        // Install cancellation propagation before publishing the bounded future to stop/cancel.
        result.whenComplete((value, error) -> {
            ScheduledFuture<?> timer = deadline.get();
            if (timer != null) {
                timer.cancel(false);
            }
            if (result.isCancelled()) {
                settled.set(true);
                source.cancel(true);
            }
        });
        Request request = submitting.get();
        if (request != null) {
            request.calls.add(result);
            if (request.finished.get()) {
                result.cancel(true);
            }
        }
        if (closed || deadlines.isShutdown() || result.isCancelled()) {
            result.cancel(true);
            return result;
        }
        try {
            deadline.set(deadlines.schedule(() -> dispatch(() -> {
                if (settled.compareAndSet(false, true)) {
                    source.cancel(true);
                    result.completeExceptionally(new TimeoutException("OpenFGA request exceeded its SDK timeout budget"));
                }
            }), timeout, TimeUnit.MILLISECONDS));
        } catch (RejectedExecutionException stopped) {
            result.cancel(true);
            return result;
        }
        // Cancellation can win between scheduling and storing the timer handle.
        if (deadlines.isShutdown()) {
            result.cancel(true);
        }
        if (result.isDone()) {
            deadline.get().cancel(false);
        }
        source.whenComplete((value, error) -> dispatch(() -> {
            if (!settled.compareAndSet(false, true)) {
                return;
            }
            if (request != null && request.exchange.getException() instanceof InterruptedException interrupted) {
                request.cancel(interrupted, null);
            }
            if (request != null && request.cancellation != null) {
                result.completeExceptionally(request.cancellation);
            } else if (error == null) {
                result.complete(value);
            } else {
                result.completeExceptionally(error);
            }
        }));
        return result;
    }

    void observe(Exchange snapshot, Runnable publication) {
        Request request = bySnapshot.get(snapshot);
        if (request != null && !request.finished.get()) {
            request.observation = publication;
        }
        // otherwise a stop or cancel already claimed this invocation and published its terminal observation
    }

    public boolean cancel(Exchange exchange) {
        return cancel(exchange, new CancellationException("OpenFGA request cancelled"));
    }

    public boolean cancel(Exchange exchange, Throwable failure) {
        return cancel(exchange, failure, null);
    }

    private boolean cancel(Exchange exchange, Throwable failure, Runnable beforeCallback) {
        Request request = byExchange.get(exchange);
        return request != null && request.cancel(failure, beforeCallback);
    }

    public static CompletableFuture<Exchange> processFuture(
            Exchange exchange, AsyncProcessor processor, OpenFgaAsyncRequests requests) {
        CompletableFuture<Exchange> result = new CompletableFuture<>() {
            @Override
            public boolean cancel(boolean interrupt) {
                if (requests == null) {
                    return super.cancel(interrupt);
                }
                return requests.cancel(exchange, new CancellationException("OpenFGA request cancelled"),
                        () -> super.cancel(interrupt));
            }
        };
        processor.process(exchange, doneSync -> result.complete(exchange));
        return result;
    }

    private void dispatch(Runnable task) {
        AtomicBoolean claimed = new AtomicBoolean();
        Runnable once = () -> {
            if (claimed.compareAndSet(false, true)) {
                task.run();
            }
        };
        try {
            completions.execute(once);
        } catch (RejectedExecutionException stopped) {
            once.run();
        }
        // Camel's caller-runs rejection policy silently discards tasks after shutdown. Also check after submission,
        // and claim once in case the executor accepted the task immediately before it was stopped.
        if (completions.isShutdown()) {
            once.run();
        }
    }

    @Override
    public void close() {
        closed = true;
        for (Request request : new ArrayList<>(byExchange.values())) {
            request.cancel(new CancellationException("OpenFGA producer or policy stopped"), null);
        }
        context.getExecutorServiceManager().shutdownNow(deadlines);
        context.getExecutorServiceManager().shutdown(completions);
    }

    private final class Request {
        private final Exchange exchange;
        private final Exchange snapshot;
        private final AsyncCallback callback;
        private final Map<String, Object> headers;
        private final Map<String, Object> properties;
        private final Object body;
        private final Set<CompletableFuture<?>> calls = ConcurrentHashMap.newKeySet();
        private final AtomicBoolean finished = new AtomicBoolean();
        private final AtomicBoolean abandoned = new AtomicBoolean();
        private volatile Action action;
        private volatile Throwable cancellation;
        private volatile Runnable observation;

        private Request(Exchange exchange, AsyncCallback callback) {
            this.exchange = exchange;
            this.callback = callback;
            snapshot = exchange.copy();
            snapshot.setExchangeId(exchange.getExchangeId());
            snapshot.getExchangeExtension().setUnitOfWork(null);
            headers = new LinkedHashMap<>(snapshot.getMessage().getHeaders());
            properties = new LinkedHashMap<>(snapshot.getProperties());
            body = snapshot.getMessage().getBody();
        }

        private void forget() {
            byExchange.remove(exchange, this);
            bySnapshot.remove(snapshot, this);
        }

        private void abandoned() {
            Action current = action;
            if (current != null && cancellation != null && abandoned.compareAndSet(false, true)) {
                current.abandoned(cancellation);
            }
        }

        private boolean cancel(Throwable failure, Runnable beforeCallback) {
            if (!finished.compareAndSet(false, true)) {
                return false;
            }
            forget();
            cancellation = failure;
            abandoned();
            exchange.setException(asException(failure));
            calls.forEach(future -> future.cancel(true));
            if (beforeCallback != null) {
                beforeCallback.run();
            }
            callback.done(false);
            return true;
        }

        private void complete(Throwable failure) {
            if (!finished.compareAndSet(false, true)) {
                return;
            }
            forget();
            try {
                if (failure != null) {
                    exchange.setException(asException(failure));
                    if (observation == null) {
                        cancellation = failure;
                        abandoned();
                    }
                } else {
                    if (snapshot.getMessage().getBody() != body) {
                        exchange.getMessage().setBody(snapshot.getMessage().getBody());
                    }
                    copyChanges(headers, snapshot.getMessage().getHeaders(), exchange.getMessage().getHeaders());
                    for (String key : properties.keySet()) {
                        if (!snapshot.getProperties().containsKey(key)) {
                            exchange.removeProperty(key);
                        }
                    }
                    snapshot.getProperties().forEach((key, value) -> {
                        if (!Objects.equals(properties.get(key), value)) {
                            exchange.setProperty(key, value);
                        }
                    });
                    exchange.setException(snapshot.getException());
                }
            } catch (Exception commitFailure) {
                exchange.setException(commitFailure);
                cancellation = commitFailure;
                abandoned();
            }
            if (observation != null) {
                observation.run();
            }
            callback.done(false);
        }
    }

    private static void copyChanges(Map<String, Object> before, Map<String, Object> after, Map<String, Object> target) {
        before.keySet().stream().filter(key -> !after.containsKey(key)).forEach(target::remove);
        after.forEach((key, value) -> {
            if (!Objects.equals(before.get(key), value)) {
                target.put(key, value);
            }
        });
    }

    private static Exception asException(Throwable failure) {
        while (failure instanceof CompletionException && failure.getCause() != null) {
            failure = failure.getCause();
        }
        return failure instanceof Exception exception ? exception : new RuntimeException(failure);
    }
}
