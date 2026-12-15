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
package org.apache.camel.component.nats;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import io.nats.client.Connection;
import io.nats.client.Connection.Status;
import io.nats.client.JetStream;
import io.nats.client.JetStreamApiException;
import io.nats.client.JetStreamManagement;
import io.nats.client.JetStreamOptions;
import io.nats.client.Message;
import io.nats.client.api.PublishAck;
import io.nats.client.api.ServerInfo;
import io.nats.client.api.StreamConfiguration;
import io.nats.client.api.StreamInfo;
import io.nats.client.impl.Headers;
import io.nats.client.impl.NatsMessage;
import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangeTimedOutException;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.spi.ExecutorServiceManager;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.spi.ThreadPoolProfile;
import org.apache.camel.support.DefaultAsyncProducer;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class NatsProducer extends DefaultAsyncProducer {

    private static final Logger LOG = LoggerFactory.getLogger(NatsProducer.class);

    private final ExecutorServiceManager executorServiceManager;
    private ScheduledExecutorService scheduler;
    private Connection connection;
    // the JetStream context of the connection, with the requestTimeout of the endpoint
    private volatile JetStream jetStream;

    public NatsProducer(NatsEndpoint endpoint) {
        super(endpoint);
        this.executorServiceManager = endpoint.getCamelContext().getExecutorServiceManager();
    }

    @Override
    public NatsEndpoint getEndpoint() {
        return (NatsEndpoint) super.getEndpoint();
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        final NatsConfiguration config = this.getEndpoint().getConfiguration();
        byte[] body = exchange.getIn().getBody(byte[].class);
        if (body == null) {
            // fallback to use string
            try {
                body = exchange.getIn().getMandatoryBody(String.class).getBytes();
            } catch (final InvalidPayloadException e) {
                exchange.setException(e);
                callback.done(true);
                return true;
            }
        }

        if (exchange.getPattern().isOutCapable()) {
            LOG.debug("Requesting to topic: {}", config.getTopic());

            final NatsMessage.Builder builder = NatsMessage.builder()
                    .data(body)
                    .subject(config.getTopic())
                    .headers(this.buildHeaders(exchange));
            final Duration requestTimeout = Duration.ofMillis(config.getRequestTimeout());
            final CompletableFuture timeoutFuture = this.failAfter(exchange, requestTimeout);
            // the NATS client cancels a request at its first cleanup after the timeout of the request
            // (requestCleanupInterval when it has none): give it a later one than requestTimeout, so that a missing
            // reply fails the exchange with an ExchangeTimedOutException
            final CompletableFuture<Message> requestFuture;
            try {
                requestFuture = this.connection.requestWithTimeout(builder.build(),
                        requestTimeout.plusMillis(config.getRequestCleanupInterval()));
            } catch (RuntimeException e) {
                timeoutFuture.cancel(true);
                exchange.setException(e);
                callback.done(true);
                return true;
            }
            CompletableFuture.anyOf(requestFuture, timeoutFuture).whenComplete((message, e) -> {
                if (e == null) {
                    final Message msg = (Message) message;
                    exchange.getMessage().setBody(msg.getData());
                    exchange.getMessage().setHeader(NatsConstants.NATS_REPLY_TO, msg.getReplyTo());
                    exchange.getMessage().setHeader(NatsConstants.NATS_SID, msg.getSID());
                    exchange.getMessage().setHeader(NatsConstants.NATS_SUBJECT, msg.getSubject());
                    exchange.getMessage().setHeader(NatsConstants.NATS_QUEUE_NAME, msg.getSubscription().getQueueName());
                    exchange.getMessage().setHeader(NatsConstants.NATS_MESSAGE_TIMESTAMP, System.currentTimeMillis());
                } else {
                    exchange.setException(e.getCause());
                }
                // before callback.done, which goes on with the route on this thread
                requestFuture.cancel(true);
                timeoutFuture.cancel(true);
                callback.done(false);
            });
            return false;
        } else {
            LOG.debug("Publishing to subject: {}", config.getTopic());
            try {
                if (config.isJetstreamEnabled() && this.connection.getServerInfo().isJetStreamAvailable()) {
                    publishWithJetStream(config, body, exchange);
                } else {
                    publishWithoutJetStream(config, body, exchange);
                }
            } catch (Exception e) {
                exchange.setException(e);
                callback.done(true);
                return true;
            }
            callback.done(true);
            return true;
        }
    }

    private Headers buildHeaders(final Exchange exchange) {
        final Headers headers = new Headers();
        final HeaderFilterStrategy filteringStrategy = this.getEndpoint().getConfiguration().getHeaderFilterStrategy();
        exchange.getIn().getHeaders().forEach((key, value) -> {
            if (!filteringStrategy.applyFilterToCamelHeaders(key, value, exchange)) {
                String headerValue;
                if (value instanceof byte[] byteArray) {
                    headerValue = new String(byteArray, StandardCharsets.UTF_8);
                } else {
                    headerValue = String.valueOf(value);
                }
                if (headers.get(key) != null) {
                    headers.get(key).add(headerValue);
                } else {
                    headers.add(key, headerValue);
                }
            } else {
                LOG.debug("Excluding header {} as per strategy", key);
            }

        });
        return headers;
    }

    private <T> CompletableFuture<T> failAfter(Exchange exchange, Duration duration) {
        final CompletableFuture<T> future = new CompletableFuture<>();
        final ScheduledFuture<?> timer = this.scheduler.schedule(() -> {
            final ExchangeTimedOutException ex = new ExchangeTimedOutException(exchange, duration.toMillis());
            return future.completeExceptionally(ex);
        }, duration.toNanos(), TimeUnit.NANOSECONDS);
        // the reply came first, or the request failed: drop the timer, so that it does not keep the exchange and a
        // slot of the scheduler queue until the timeout
        future.whenComplete((r, e) -> timer.cancel(false));
        return future;
    }

    @Override
    protected void doStart() throws Exception {
        // try to lookup a pool first based on profile
        ThreadPoolProfile profile
                = this.executorServiceManager.getThreadPoolProfile(NatsConstants.NATS_REQUEST_TIMEOUT_THREAD_PROFILE_NAME);
        if (profile == null) {
            profile = this.executorServiceManager.getDefaultThreadPoolProfile();
        }
        this.scheduler
                = this.executorServiceManager.newScheduledThreadPool(this,
                        NatsConstants.NATS_REQUEST_TIMEOUT_THREAD_PROFILE_NAME, profile);
        super.doStart();
        LOG.debug("Starting Nats Producer");

        LOG.debug("Getting Nats Connection");
        this.connection = this.getEndpoint().getConfiguration().getConnection() != null
                ? this.getEndpoint().getConfiguration().getConnection()
                : this.getEndpoint().getConnection();

        final NatsConfiguration config = this.getEndpoint().getConfiguration();
        final ServerInfo serverInfo = this.connection.getServerInfo();
        // a restarted producer has a new connection
        this.jetStream = null;
        if (config.isJetstreamEnabled() && serverInfo != null && serverInfo.isJetStreamAvailable()) {
            // the JetStream context belongs to the connection, which stays the same object when jnats reconnects
            this.jetStream = createJetStream(config);
            if (ObjectHelper.isNotEmpty(config.getJetstreamName())) {
                ensureStream(config);
            }
        }
    }

    private JetStream createJetStream(NatsConfiguration config) throws IOException {
        // jnats uses its own request timeout (the connection timeout) for the acknowledgement of a publish, unless the
        // JetStream context has one
        final JetStreamOptions.Builder options = JetStreamOptions.builder();
        if (config.getRequestTimeout() > 0) {
            options.requestTimeout(Duration.ofMillis(config.getRequestTimeout()));
        }
        return this.connection.jetStream(options.build());
    }

    private JetStream getJetStream(NatsConfiguration config) throws IOException {
        JetStream js = this.jetStream;
        if (js == null) {
            // JetStream was not available when the producer started. Two threads may both create one here, which does
            // no harm: the JetStream context is a lightweight wrapper of the connection with nothing to close
            js = createJetStream(config);
            this.jetStream = js;
        }
        return js;
    }

    /**
     * Creates the stream named by jetstreamName with the subject of the topic, as the consumer does, when it does not
     * exist and no other stream takes in the subject. A failure is logged and does not stop the producer from starting:
     * the publish itself fails when no stream takes in the subject.
     */
    private void ensureStream(NatsConfiguration config) {
        final String streamName = config.getJetstreamName();
        final String topic = config.getTopic();
        try {
            final JetStreamManagement jsm = this.connection.jetStreamManagement();
            if (lookupStream(jsm, streamName) != null) {
                LOG.debug("JetStream stream '{}' already exists. Skipping creation.", streamName);
                return;
            }
            final List<String> others = jsm.getStreamNames(topic);
            if (others != null && !others.isEmpty()) {
                LOG.info("JetStream stream '{}' does not exist, and is not created: the messages to subject {} are stored"
                         + " by the stream {}",
                        streamName, topic, others);
                return;
            }
            LOG.debug("Creating JetStream stream '{}' for subject {}", streamName, topic);
            jsm.addStream(StreamConfiguration.builder()
                    .name(streamName)
                    .subjects(topic)
                    .build());
            LOG.info("JetStream stream '{}' created successfully.", streamName);
        } catch (Exception e) {
            LOG.warn("Cannot check or create the JetStream stream '{}' for subject {} due to: {}",
                    streamName, topic, e.getMessage());
            LOG.debug("JetStream stream failure", e);
        }
    }

    private static StreamInfo lookupStream(JetStreamManagement jsm, String streamName)
            throws IOException, JetStreamApiException {
        try {
            return jsm.getStreamInfo(streamName);
        } catch (JetStreamApiException e) {
            if (e.getErrorCode() == 404) {
                return null;
            }
            throw e;
        }
    }

    @Override
    protected void doStop() throws Exception {
        if (this.scheduler != null) {
            this.executorServiceManager.shutdownNow(this.scheduler);
        }
        LOG.debug("Stopping Nats Producer");
        if (ObjectHelper.isEmpty(this.getEndpoint().getConfiguration().getConnection())) {
            LOG.debug("Closing Nats Connection");
            if (this.connection != null && !this.connection.getStatus().equals(Status.CLOSED)) {
                // an interrupt during the flush is kept until the connection is closed
                boolean interrupted = false;
                if (this.getEndpoint().getConfiguration().isFlushConnection()) {
                    LOG.debug("Flushing Nats Connection");
                    try {
                        this.connection.flush(Duration.ofMillis(this.getEndpoint().getConfiguration().getFlushTimeout()));
                    } catch (InterruptedException e) {
                        interrupted = true;
                        LOG.warn("Interrupted while flushing the NATS connection before stopping the producer of topic {}",
                                this.getEndpoint().getConfiguration().getTopic());
                    } catch (Exception e) {
                        // best effort (jnats fails the flush of a connection that is not connected): the connection
                        // of the producer must still be closed
                        LOG.warn("Cannot flush the NATS connection before stopping the producer of topic {} due to: {}",
                                this.getEndpoint().getConfiguration().getTopic(), e.toString());
                        LOG.debug("Flush failure", e);
                    }
                }
                try {
                    this.connection.close();
                } finally {
                    if (interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
        }
        super.doStop();
    }

    private void publishWithJetStream(NatsConfiguration config, final byte[] body, final Exchange exchange) throws Exception {
        LOG.debug("JetStream is available");
        final JetStream js;
        try {
            js = getJetStream(config);
        } catch (IOException e) {
            throw new Exception("Failed to initialize JetStream: " + e.getMessage(), e);
        }

        final NatsMessage.Builder builder = NatsMessage.builder()
                .data(body)
                .subject(config.getTopic())
                .headers(this.buildHeaders(exchange));

        if (ObjectHelper.isNotEmpty(config.getReplySubject())) {
            final String replySubject = config.getReplySubject();
            builder.replyTo(replySubject);
        }
        final Message jetStreamMessage = builder.build();

        PublishAck pa;
        if (config.isJetstreamAsync()) {
            CompletableFuture<PublishAck> future = js.publishAsync(jetStreamMessage);
            try {
                pa = future.get(config.getRequestTimeout(), TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                throw new Exception(
                        "No acknowledgement from JetStream for subject " + config.getTopic() + " within "
                                    + config.getRequestTimeout() + " ms",
                        e);
            } catch (CancellationException e) {
                throw noAcknowledgement(config, e);
            } catch (ExecutionException e) {
                // jnats completes the future of the acknowledgement with a CancellationException (or a TimeoutException)
                // when it gives up on it, which the future of the PublishAck wraps
                if (e.getCause() instanceof CancellationException || e.getCause() instanceof TimeoutException) {
                    throw noAcknowledgement(config, e.getCause());
                }
                throw new Exception("Failed to publish message asynchronously with JetStream: " + e.getMessage(), e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new Exception("Failed to publish message asynchronously with JetStream: " + e.getMessage(), e);
            }
            LOG.debug("Publish Sequence async: {}", pa.getSeqno());
        } else {
            try {
                pa = js.publish(jetStreamMessage);
            } catch (IOException | JetStreamApiException e) {
                throw new Exception("Failed to publish message synchronously with JetStream: " + e.getMessage(), e);
            }
            LOG.debug("Publish Sequence synchronously: {}", pa.getSeqno());
        }
    }

    private static Exception noAcknowledgement(NatsConfiguration config, Throwable cause) {
        // jnats gives up on the acknowledgement of an asynchronous publish at its next request cleanup after
        // requestCleanupInterval, whatever the requestTimeout
        return new Exception(
                "No acknowledgement from JetStream for subject " + config.getTopic() + ": " + cause.getMessage()
                             + " (with jetstreamAsync=true the NATS client gives up on the acknowledgement after"
                             + " requestCleanupInterval, " + config.getRequestCleanupInterval() + " ms, to twice that)",
                cause);
    }

    private void publishWithoutJetStream(NatsConfiguration config, final byte[] body, final Exchange exchange) {
        final NatsMessage.Builder builder = NatsMessage.builder()
                .data(body)
                .subject(config.getTopic())
                .headers(this.buildHeaders(exchange));

        if (ObjectHelper.isNotEmpty(config.getReplySubject())) {
            final String replySubject = config.getReplySubject();
            builder.replyTo(replySubject);
        }
        this.connection.publish(builder.build());
    }

}
