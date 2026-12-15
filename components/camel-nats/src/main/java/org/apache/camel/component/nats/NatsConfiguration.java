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

import java.security.NoSuchAlgorithmException;
import java.time.Duration;

import io.nats.client.Connection;
import io.nats.client.Options;
import io.nats.client.Options.Builder;
import io.nats.client.api.AckPolicy;
import io.nats.client.api.ConsumerConfiguration;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultHeaderFilterStrategy;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.util.ObjectHelper;

@UriParams
public class NatsConfiguration implements Cloneable {

    @UriPath(description = "The NATS subject that the producer publishes to, or that the consumer subscribes to. The"
                           + " consumer accepts the wildcards * (one token) and > (one or more tokens at the end).")
    @Metadata(required = true)
    private String topic;
    @UriParam(label = "common",
              description = "The URLs of one or more NATS servers, separated by comma. A URL without a scheme, such as"
                            + " localhost:4222, gets nats:// in front of it. Not used when a connection is given.")
    private String servers;
    @UriParam(label = "advanced",
              description = "An existing NATS Connection to use, instead of the connection that Camel creates from the"
                            + " servers and the connection options. Camel does not close it.")
    private Connection connection;
    @UriParam(label = "common", defaultValue = "true",
              description = "Whether the NATS client reconnects when the connection to the server is lost. When"
                            + " disabled, the connection is closed instead.")
    private boolean reconnect = true;
    @UriParam(label = "common", defaultValue = "2000",
              description = "The time in milliseconds to wait between two reconnect attempts to the same server.")
    private int reconnectTimeWait = 2000;
    @UriParam(label = "common",
              description = "Whether to ask the server for pedantic mode, in which it does extra checks on what the client"
                            + " sends. This affects performance.")
    private boolean pedantic;
    @UriParam(description = "Whether to ask the server for verbose mode, in which it confirms each protocol message"
                            + " with +OK.")
    private boolean verbose;
    @UriParam(defaultValue = "60",
              description = "The maximum number of reconnect attempts to each server, when reconnect is enabled. -1"
                            + " means no limit, and 0 means no reconnect.")
    private int maxReconnectAttempts = Options.DEFAULT_MAX_RECONNECT;
    @UriParam(defaultValue = "120000",
              description = "The interval in milliseconds at which the client sends a ping to the server, to check that"
                            + " the connection is still alive.")
    private int pingInterval = 120000;
    @UriParam(label = "common", defaultValue = "2000",
              description = "The time in milliseconds to wait for a connection to a server to be established.")
    private int connectionTimeout = 2000;
    @UriParam(label = "common", defaultValue = "2",
              description = "The maximum number of pings without a response from the server. When it is reached, the"
                            + " client considers the connection stale.")
    private int maxPingsOut = Options.DEFAULT_MAX_PINGS_OUT;
    @UriParam(label = "common", defaultValue = "5000",
              description = "The interval in milliseconds at which the NATS client removes the requests that were"
                            + " cancelled or timed out. The client gives up on a request without a timeout of its own,"
                            + " such as an asynchronous JetStream publish, after this interval (to twice that).")
    private int requestCleanupInterval = 5000;
    @UriParam(label = "producer", defaultValue = "20000",
              description = "The time in milliseconds that the producer waits for the reply of a request-reply message"
                            + " (exchangePattern=InOut) and, with JetStream, for the acknowledgement of a published"
                            + " message. A request-reply message that gets no reply in time fails with an"
                            + " ExchangeTimedOutException. With jetstreamAsync=true the NATS client also gives up on the"
                            + " acknowledgement after requestCleanupInterval (to twice that), so a longer wait needs"
                            + " a longer requestCleanupInterval too.")
    private long requestTimeout = 20000L;
    @UriParam(label = "producer",
              description = "The reply subject to set on the messages that the producer publishes without waiting for a"
                            + " reply (exchangePattern=InOnly), so that the subscribers can send their responses there."
                            + " Not used for request-reply (InOut), where the NATS client uses its own reply subject.")
    private String replySubject;
    @UriParam(description = "Whether to connect to the servers in the order they are given, instead of in a random"
                            + " order.")
    private boolean noRandomizeServers;
    @UriParam(description = "Whether to ask the server not to send back to this connection the messages it publishes,"
                            + " when the connection also subscribes to their subject.")
    private boolean noEcho;
    @UriParam(label = "consumer",
              description = "The name of the queue group to subscribe with. The server delivers each message to only one"
                            + " of the subscribers of the group. With JetStream, it is the deliver group of a push"
                            + " subscription; a pull subscription does not use it.")
    private String queueName;
    @UriParam(label = "consumer",
              description = "Whether the consumer does not send a reply to a message that has a reply subject, even with"
                            + " exchangePattern=InOut.")
    private boolean replyToDisabled;
    @UriParam(label = "consumer",
              description = "The number of messages after which the consumer unsubscribes from the topic, and receives no"
                            + " more messages. Not used with JetStream.")
    private String maxMessages;
    @UriParam(label = "consumer", defaultValue = "Explicit", enums = "None,All,Explicit",
              description = "The acknowledgement policy of the JetStream consumer. None: the server does not wait for an"
                            + " acknowledgement, so a message that failed in Camel is not delivered again. All: the"
                            + " acknowledgement of a message also acknowledges all the messages before it. Explicit: each"
                            + " message is acknowledged on its own, after Camel processed it, and a message that failed"
                            + " is negatively acknowledged (nak), so the server delivers it again. Not used when"
                            + " consumerConfiguration is set.")
    private AckPolicy ackPolicy;
    @UriParam(label = "consumer", defaultValue = "30000",
              description = "The time in milliseconds that the server waits for the acknowledgement of a JetStream"
                            + " message before it delivers the message again. 0 or less uses the server default (30"
                            + " seconds). Not used when consumerConfiguration is set.")
    private long ackWait = 30000;
    @UriParam(label = "consumer", defaultValue = "5000",
              description = "The delay in milliseconds before the server delivers a JetStream message again, after the"
                            + " consumer negatively acknowledged (nak) it because its exchange failed. 0 or less"
                            + " delivers it again at once, which can make the consumer process the same message over"
                            + " and over again while an error lasts.")
    private long nackWait = 5000;
    @UriParam(label = "consumer",
              description = "The maximum number of times the server delivers a JetStream message to the consumer. After"
                            + " that, the server no longer delivers the message, which stays in the stream. 0 (the"
                            + " default) keeps the server default, which is no limit. Set it so that a message that"
                            + " always fails is not delivered forever. Not used when consumerConfiguration is set.")
    private long maxDeliver;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether the route acknowledges the JetStream messages itself, with the NatsManualAck that"
                            + " the consumer puts in the CamelNatsManualAck header (ack, nak and term). The consumer"
                            + " then does not acknowledge a message when its exchange completes: a message that is not"
                            + " acknowledged is delivered again after ackWait. Only used with jetstreamEnabled=true, and"
                            + " has no effect with ackPolicy=None.")
    private boolean manualAck;
    @UriParam(label = "consumer", defaultValue = "10",
              description = "The size of the thread pool of the consumer. The pool runs the subscribe and, with a"
                            + " JetStream pull subscription, the fetch loop. The messages are processed one at a time, on"
                            + " the thread of the NATS dispatcher or of the fetch loop, so a larger pool does not"
                            + " process them in parallel.")
    private int poolSize = 10;
    @UriParam(label = "common", defaultValue = "true",
              description = "Whether to flush the connection, waiting until the server has received what was sent, when"
                            + " the consumer or the producer stops.")
    private boolean flushConnection = true;
    @UriParam(label = "common", defaultValue = "1000",
              description = "The time in milliseconds to wait for the flush of the connection when stopping.")
    private int flushTimeout = 1000;
    @UriParam(label = "common", defaultValue = "false",
              description = "Whether to use JetStream: the producer publishes to a stream and waits for its"
                            + " acknowledgement, and the consumer reads from the stream named by jetstreamName. When the"
                            + " server does not have JetStream, the endpoint uses core NATS.")
    private boolean jetstreamEnabled = false;
    @UriParam(label = "common",
              description = "The name of the JetStream stream. The consumer reads from this stream (it is required for a"
                            + " JetStream consumer). When the stream does not exist, the consumer creates it with the"
                            + " subject of the topic. The producer creates it in the same way, unless another stream"
                            + " already takes in the subject. The producer publishes to the subject, and the message is"
                            + " stored by the stream that takes in the subject, whatever its name.")
    private String jetstreamName;
    @UriParam(label = "advanced", defaultValue = "true",
              description = "Whether the producer publishes to JetStream with the asynchronous publish of the NATS client,"
                            + " waiting up to requestTimeout for the acknowledgement, or with the synchronous one. Either"
                            + " way, the exchange completes once the stream acknowledged the message.")
    private boolean jetstreamAsync = true;
    @UriParam(label = "consumer,advanced",
              description = "A JetStream ConsumerConfiguration to use for the consumer, for settings that have no option"
                            + " of their own. When set, it is used as it is, and the options ackPolicy, ackWait,"
                            + " maxDeliver and durableName are not used.")
    private ConsumerConfiguration consumerConfiguration;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the JetStream consumer uses a pull subscription, in which it fetches the messages"
                            + " in batches, or a push subscription, in which the server delivers them.")
    private boolean pullSubscription = true;
    @UriParam(label = "consumer", defaultValue = "10",
              description = "The maximum number of messages to fetch per pull request. Only used with a JetStream pull"
                            + " subscription.")
    private int pullBatchSize = 10;
    @UriParam(label = "consumer", defaultValue = "1000",
              description = "The maximum time in milliseconds that a fetch waits for messages. Only used with a"
                            + " JetStream pull subscription.")
    private long pullFetchTimeout = 1000;
    @UriParam(label = "consumer",
              description = "The name of the durable JetStream consumer, which keeps its position in the stream when"
                            + " Camel stops. The consumer on the server is named after this value followed by"
                            + " -durable (orders becomes orders-durable). Without it, the consumer is ephemeral. It"
                            + " cannot contain whitespace, '.', '*', '>', path separators (forward or backward slash) or"
                            + " non-printable characters. Not"
                            + " used when consumerConfiguration is set.")
    private String durableName;
    @UriParam(label = "security", description = "Whether TLS is required for the connection.")
    private boolean secure;
    @UriParam(label = "security", description = "To configure security using SSLContextParameters.")
    private SSLContextParameters sslContextParameters;
    @UriParam(label = "security", defaultValue = "true", security = "insecure:ssl", insecureValue = "false",
              description = "Whether to check that the certificate of the NATS server matches the host Camel connects"
                            + " to, when TLS is used. The client then keeps the host name of a server for TLS, and"
                            + " connects to the fastest of its IP addresses. A server that is given, or that the cluster"
                            + " announces, by its IP address needs a certificate that names that address. When disabled,"
                            + " any certificate trusted by the JVM, or by the sslContextParameters, is accepted, whatever"
                            + " host it was issued for.")
    private boolean hostnameVerification = true;
    @UriParam(label = "security",
              description = "The path of a NATS credentials file, used to authenticate with the server. It is loaded"
                            + " from the classpath by default; prefix it with classpath:, file: or http: to load it from"
                            + " elsewhere.")
    String credentialsFilePath;
    @UriParam(label = "advanced",
              description = "Whether the NATS client prints connection trace messages to standard out, for debugging"
                            + " connection issues.")
    private boolean traceConnection;
    @UriParam(label = "advanced",
              description = "To use a custom HeaderFilterStrategy to filter the headers that are sent to and received"
                            + " from NATS. The default strategy keeps the Camel headers (names starting with Camel or"
                            + " camel, in any case) out of NATS in both directions: they are not sent as NATS headers"
                            + " and are not taken from incoming NATS messages; all other headers are mapped.")
    private HeaderFilterStrategy headerFilterStrategy = new DefaultHeaderFilterStrategy();

    public NatsConfiguration copy() {
        try {
            return (NatsConfiguration) clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeException(e);
        }
    }

    public String getServers() {
        return servers;
    }

    /**
     * The URLs of one or more NATS servers, separated by comma. A URL without a scheme, such as localhost:4222, gets
     * nats:// in front of it. Not used when a connection is given.
     */
    public void setServers(String servers) {
        this.servers = servers;
    }

    public String getTopic() {
        return topic;
    }

    /**
     * The NATS subject that the producer publishes to, or that the consumer subscribes to. The consumer accepts the
     * wildcards * (one token) and &gt; (one or more tokens at the end).
     */
    public void setTopic(String topic) {
        this.topic = topic;
    }

    public Connection getConnection() {
        return connection;
    }

    /**
     * An existing NATS Connection to use, instead of the connection that Camel creates from the servers and the
     * connection options. Camel does not close it.
     */
    public void setConnection(Connection connection) {
        this.connection = connection;
    }

    public boolean isReconnect() {
        return reconnect;
    }

    /**
     * Whether the NATS client reconnects when the connection to the server is lost. When disabled, the connection is
     * closed instead.
     */
    public void setReconnect(boolean reconnect) {
        this.reconnect = reconnect;
    }

    public boolean isPedantic() {
        return pedantic;
    }

    /**
     * Whether to ask the server for pedantic mode, in which it does extra checks on what the client sends. This affects
     * performance.
     */
    public void setPedantic(boolean pedantic) {
        this.pedantic = pedantic;
    }

    public boolean isVerbose() {
        return verbose;
    }

    /**
     * Whether to ask the server for verbose mode, in which it confirms each protocol message with +OK.
     */
    public void setVerbose(boolean verbose) {
        this.verbose = verbose;
    }

    public int getReconnectTimeWait() {
        return reconnectTimeWait;
    }

    /**
     * The time in milliseconds to wait between two reconnect attempts to the same server.
     */
    public void setReconnectTimeWait(int reconnectTimeWait) {
        this.reconnectTimeWait = reconnectTimeWait;
    }

    public int getMaxReconnectAttempts() {
        return maxReconnectAttempts;
    }

    /**
     * The maximum number of reconnect attempts to each server, when reconnect is enabled. -1 means no limit, and 0
     * means no reconnect.
     */
    public void setMaxReconnectAttempts(int maxReconnectAttempts) {
        this.maxReconnectAttempts = maxReconnectAttempts;
    }

    public int getMaxPingsOut() {
        return maxPingsOut;
    }

    /**
     * The maximum number of pings without a response from the server. When it is reached, the client considers the
     * connection stale.
     */
    public void setMaxPingsOut(int maxPingsOut) {
        this.maxPingsOut = maxPingsOut;
    }

    public int getRequestCleanupInterval() {
        return requestCleanupInterval;
    }

    /**
     * The interval in milliseconds at which the NATS client removes the requests that were cancelled or timed out. The
     * client gives up on a request without a timeout of its own, such as an asynchronous JetStream publish, after this
     * interval (to twice that).
     */
    public void setRequestCleanupInterval(int requestCleanupInterval) {
        this.requestCleanupInterval = requestCleanupInterval;
    }

    /**
     * The time in milliseconds that the producer waits for the reply of a request-reply message (exchangePattern=InOut)
     * and, with JetStream, for the acknowledgement of a published message. A request-reply message that gets no reply
     * in time fails with an ExchangeTimedOutException. With jetstreamAsync=true the NATS client also gives up on the
     * acknowledgement after requestCleanupInterval (to twice that), so a longer wait needs a longer
     * requestCleanupInterval too.
     */
    public void setRequestTimeout(long requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    public long getRequestTimeout() {
        return this.requestTimeout;
    }

    public int getPingInterval() {
        return pingInterval;
    }

    /**
     * The interval in milliseconds at which the client sends a ping to the server, to check that the connection is
     * still alive.
     */
    public void setPingInterval(int pingInterval) {
        this.pingInterval = pingInterval;
    }

    public int getConnectionTimeout() {
        return connectionTimeout;
    }

    /**
     * The time in milliseconds to wait for a connection to a server to be established.
     */
    public void setConnectionTimeout(int connectionTimeout) {
        this.connectionTimeout = connectionTimeout;
    }

    public String getReplySubject() {
        return replySubject;
    }

    /**
     * The reply subject to set on the messages that the producer publishes without waiting for a reply
     * (exchangePattern=InOnly), so that the subscribers can send their responses there. Not used for request-reply
     * (InOut), where the NATS client uses its own reply subject.
     */
    public void setReplySubject(String replySubject) {
        this.replySubject = replySubject;
    }

    public boolean isNoRandomizeServers() {
        return noRandomizeServers;
    }

    /**
     * Whether to connect to the servers in the order they are given, instead of in a random order.
     */
    public void setNoRandomizeServers(boolean noRandomizeServers) {
        this.noRandomizeServers = noRandomizeServers;
    }

    public boolean isNoEcho() {
        return noEcho;
    }

    /**
     * Whether to ask the server not to send back to this connection the messages it publishes, when the connection also
     * subscribes to their subject.
     */
    public void setNoEcho(boolean noEcho) {
        this.noEcho = noEcho;
    }

    public String getQueueName() {
        return queueName;
    }

    /**
     * The name of the queue group to subscribe with. The server delivers each message to only one of the subscribers of
     * the group. With JetStream, it is the deliver group of a push subscription; a pull subscription does not use it.
     */
    public void setQueueName(String queueName) {
        this.queueName = queueName;
    }

    public boolean isReplyToDisabled() {
        return replyToDisabled;
    }

    /**
     * Whether the consumer does not send a reply to a message that has a reply subject, even with
     * exchangePattern=InOut.
     */
    public void setReplyToDisabled(boolean replyToDisabled) {
        this.replyToDisabled = replyToDisabled;
    }

    public String getMaxMessages() {
        return maxMessages;
    }

    /**
     * The number of messages after which the consumer unsubscribes from the topic, and receives no more messages. Not
     * used with JetStream.
     */
    public void setMaxMessages(String maxMessages) {
        this.maxMessages = maxMessages;
    }

    public int getPoolSize() {
        return poolSize;
    }

    /**
     * The size of the thread pool of the consumer. The pool runs the subscribe and, with a JetStream pull subscription,
     * the fetch loop. The messages are processed one at a time, on the thread of the NATS dispatcher or of the fetch
     * loop, so a larger pool does not process them in parallel.
     */
    public void setPoolSize(int poolSize) {
        this.poolSize = poolSize;
    }

    public boolean isFlushConnection() {
        return flushConnection;
    }

    /**
     * Whether to flush the connection, waiting until the server has received what was sent, when the consumer or the
     * producer stops.
     */
    public void setFlushConnection(boolean flushConnection) {
        this.flushConnection = flushConnection;
    }

    public int getFlushTimeout() {
        return flushTimeout;
    }

    /**
     * The time in milliseconds to wait for the flush of the connection when stopping.
     */
    public void setFlushTimeout(int flushTimeout) {
        this.flushTimeout = flushTimeout;
    }

    public boolean isSecure() {
        return secure;
    }

    /**
     * Whether TLS is required for the connection.
     */
    public void setSecure(boolean secure) {
        this.secure = secure;
    }

    public HeaderFilterStrategy getHeaderFilterStrategy() {
        return headerFilterStrategy;
    }

    /**
     * To use a custom HeaderFilterStrategy to filter the headers that are sent to and received from NATS. The default
     * strategy keeps the Camel headers (names starting with Camel or camel, in any case) out of NATS in both
     * directions: they are not sent as NATS headers and are not taken from incoming NATS messages; all other headers
     * are mapped.
     */
    public void setHeaderFilterStrategy(HeaderFilterStrategy headerFilterStrategy) {
        this.headerFilterStrategy = headerFilterStrategy;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * To configure security using SSLContextParameters.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public boolean isHostnameVerification() {
        return hostnameVerification;
    }

    /**
     * Whether to check that the certificate of the NATS server matches the host Camel connects to, when TLS is used.
     * The client then keeps the host name of a server for TLS, and connects to the fastest of its IP addresses. A
     * server that is given, or that the cluster announces, by its IP address needs a certificate that names that
     * address. When disabled, any certificate trusted by the JVM, or by the sslContextParameters, is accepted, whatever
     * host it was issued for.
     */
    public void setHostnameVerification(boolean hostnameVerification) {
        this.hostnameVerification = hostnameVerification;
    }

    public String getCredentialsFilePath() {
        return credentialsFilePath;
    }

    /**
     * The path of a NATS credentials file, used to authenticate with the server. It is loaded from the classpath by
     * default; prefix it with classpath:, file: or http: to load it from elsewhere.
     */
    public void setCredentialsFilePath(String credentialsFilePath) {
        this.credentialsFilePath = credentialsFilePath;
    }

    public Builder createOptions() throws NoSuchAlgorithmException, IllegalArgumentException {
        Builder builder = new Options.Builder();
        builder.server(splitServers());
        if (isVerbose()) {
            builder.verbose();
        }
        if (isTraceConnection()) {
            builder.traceConnection();
        }
        if (isPedantic()) {
            builder.pedantic();
        }
        if (isSecure()) {
            builder.secure();
        }
        if (!isReconnect()) {
            builder.noReconnect();
        } else {
            builder.maxReconnects(getMaxReconnectAttempts());
            builder.reconnectWait(Duration.ofMillis(getReconnectTimeWait()));
        }
        builder.pingInterval(Duration.ofMillis(getPingInterval()));
        builder.connectionTimeout(Duration.ofMillis(getConnectionTimeout()));
        builder.maxPingsOut(getMaxPingsOut());
        builder.requestCleanupInterval(Duration.ofMillis(getRequestCleanupInterval()));
        if (isNoRandomizeServers()) {
            builder.noRandomize();
        }
        if (isNoEcho()) {
            builder.noEcho();
        }
        return builder;
    }

    protected String splitServers() {
        StringBuilder servers = new StringBuilder();
        String prefix = "nats://";

        String srvspec = getServers();
        ObjectHelper.notNull(srvspec, "Servers");

        String[] pieces = srvspec.split(",");
        for (int i = 0; i < pieces.length; i++) {
            if (i < pieces.length - 1) {
                if (pieces[i].contains("://")) {
                    servers.append(pieces[i]).append(',');
                } else {
                    servers.append(prefix).append(pieces[i]).append(',');
                }
            } else {
                if (pieces[i].contains("://")) {
                    servers.append(pieces[i]);
                } else {
                    servers.append(prefix).append(pieces[i]);
                }
            }
        }
        return servers.toString();
    }

    public boolean isTraceConnection() {
        return traceConnection;
    }

    /**
     * Whether the NATS client prints connection trace messages to standard out, for debugging connection issues.
     */
    public void setTraceConnection(boolean traceConnection) {
        this.traceConnection = traceConnection;
    }

    public boolean isJetstreamEnabled() {
        return jetstreamEnabled;
    }

    /**
     * Whether to use JetStream: the producer publishes to a stream and waits for its acknowledgement, and the consumer
     * reads from the stream named by jetstreamName. When the server does not have JetStream, the endpoint uses core
     * NATS.
     */
    public void setJetstreamEnabled(boolean jetstreamEnabled) {
        this.jetstreamEnabled = jetstreamEnabled;
    }

    public String getJetstreamName() {
        return jetstreamName;
    }

    /**
     * The name of the JetStream stream. The consumer reads from this stream (it is required for a JetStream consumer).
     * When the stream does not exist, the consumer creates it with the subject of the topic. The producer creates it in
     * the same way, unless another stream already takes in the subject. The producer publishes to the subject, and the
     * message is stored by the stream that takes in the subject, whatever its name.
     */
    public void setJetstreamName(String jetstreamName) {
        this.jetstreamName = jetstreamName;
    }

    public boolean isJetstreamAsync() {
        return jetstreamAsync;
    }

    /**
     * Whether the producer publishes to JetStream with the asynchronous publish of the NATS client, waiting up to
     * requestTimeout for the acknowledgement, or with the synchronous one. Either way, the exchange completes once the
     * stream acknowledged the message.
     */
    public void setJetstreamAsync(boolean jetstreamAsync) {
        this.jetstreamAsync = jetstreamAsync;
    }

    public ConsumerConfiguration getConsumerConfiguration() {
        return consumerConfiguration;
    }

    /**
     * A JetStream ConsumerConfiguration to use for the consumer, for settings that have no option of their own. When
     * set, it is used as it is, and the options ackPolicy, ackWait, maxDeliver and durableName are not used.
     */
    public void setConsumerConfiguration(ConsumerConfiguration consumerConfiguration) {
        this.consumerConfiguration = consumerConfiguration;
    }

    public boolean isPullSubscription() {
        return pullSubscription;
    }

    /**
     * Whether the JetStream consumer uses a pull subscription, in which it fetches the messages in batches, or a push
     * subscription, in which the server delivers them.
     */
    public void setPullSubscription(boolean pullSubscription) {
        this.pullSubscription = pullSubscription;
    }

    public int getPullBatchSize() {
        return pullBatchSize;
    }

    /**
     * The maximum number of messages to fetch per pull request. Only used with a JetStream pull subscription.
     */
    public void setPullBatchSize(int pullBatchSize) {
        this.pullBatchSize = pullBatchSize;
    }

    public long getPullFetchTimeout() {
        return pullFetchTimeout;
    }

    /**
     * The maximum time in milliseconds that a fetch waits for messages. Only used with a JetStream pull subscription.
     */
    public void setPullFetchTimeout(long pullFetchTimeout) {
        this.pullFetchTimeout = pullFetchTimeout;
    }

    public String getDurableName() {
        return durableName;
    }

    /**
     * The name of the durable JetStream consumer, which keeps its position in the stream when Camel stops. The consumer
     * on the server is named after this value followed by -durable (orders becomes orders-durable). Without it, the
     * consumer is ephemeral. It cannot contain whitespace, '.', '*', '&gt;', path separators (forward or backward
     * slash) or non-printable characters. Not used when consumerConfiguration is set.
     */
    public void setDurableName(String durableName) {
        this.durableName = durableName;
    }

    public AckPolicy getAckPolicy() {
        return ackPolicy;
    }

    /**
     * The acknowledgement policy of the JetStream consumer. None: the server does not wait for an acknowledgement, so a
     * message that failed in Camel is not delivered again. All: the acknowledgement of a message also acknowledges all
     * the messages before it. Explicit: each message is acknowledged on its own, after Camel processed it, and a
     * message that failed is negatively acknowledged (nak), so the server delivers it again. Not used when
     * consumerConfiguration is set.
     */
    public void setAckPolicy(AckPolicy ackPolicy) {
        this.ackPolicy = ackPolicy;
    }

    public long getAckWait() {
        return ackWait;
    }

    /**
     * The time in milliseconds that the server waits for the acknowledgement of a JetStream message before it delivers
     * the message again. 0 or less uses the server default (30 seconds). Not used when consumerConfiguration is set.
     */
    public void setAckWait(long ackWait) {
        this.ackWait = ackWait;
    }

    public long getNackWait() {
        return nackWait;
    }

    /**
     * The delay in milliseconds before the server delivers a JetStream message again, after the consumer negatively
     * acknowledged (nak) it because its exchange failed. 0 or less delivers it again at once, which can make the
     * consumer process the same message over and over again while an error lasts.
     */
    public void setNackWait(long nackWait) {
        this.nackWait = nackWait;
    }

    public long getMaxDeliver() {
        return maxDeliver;
    }

    /**
     * The maximum number of times the server delivers a JetStream message to the consumer. After that, the server no
     * longer delivers the message, which stays in the stream. 0 (the default) keeps the server default, which is no
     * limit. Set it so that a message that always fails is not delivered forever. Not used when consumerConfiguration
     * is set.
     */
    public void setMaxDeliver(long maxDeliver) {
        this.maxDeliver = maxDeliver;
    }

    public boolean isManualAck() {
        return manualAck;
    }

    /**
     * Whether the route acknowledges the JetStream messages itself, with the NatsManualAck that the consumer puts in
     * the CamelNatsManualAck header (ack, nak and term). The consumer then does not acknowledge a message when its
     * exchange completes: a message that is not acknowledged is delivered again after ackWait. Only used with
     * jetstreamEnabled=true, and has no effect with ackPolicy=None.
     */
    public void setManualAck(boolean manualAck) {
        this.manualAck = manualAck;
    }
}
