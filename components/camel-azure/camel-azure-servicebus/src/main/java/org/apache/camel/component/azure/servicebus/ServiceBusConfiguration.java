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
package org.apache.camel.component.azure.servicebus;

import java.time.OffsetDateTime;

import com.azure.core.amqp.AmqpRetryOptions;
import com.azure.core.amqp.AmqpTransportType;
import com.azure.core.amqp.ProxyOptions;
import com.azure.core.credential.TokenCredential;
import com.azure.core.util.ClientOptions;
import com.azure.messaging.servicebus.ServiceBusProcessorClient;
import com.azure.messaging.servicebus.ServiceBusSenderClient;
import com.azure.messaging.servicebus.ServiceBusTransactionContext;
import com.azure.messaging.servicebus.models.ServiceBusReceiveMode;
import com.azure.messaging.servicebus.models.SubQueue;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.azure.common.CredentialType;
import org.apache.camel.spi.*;

@UriParams
public class ServiceBusConfiguration implements Cloneable, HeaderFilterStrategyAware {

    @UriPath(description = "The name of the queue or topic to send to or receive from, as set by serviceBusType. To receive"
                           + " from a topic, also set subscriptionName.")
    private String topicOrQueueName;
    @UriParam(label = "common", defaultValue = "queue",
              description = "Whether topicOrQueueName is the name of a queue or of a topic. The consumer of a topic receives"
                            + " from the subscription set in subscriptionName.")
    @Metadata(required = true)
    private ServiceBusType serviceBusType = ServiceBusType.queue;
    @UriParam(label = "security", security = "secret",
              description = "Sets the connection string for a Service Bus namespace or a specific Service Bus "
                            + "resource. Connection strings commonly contain characters with a special meaning in "
                            + "URIs (the SharedAccessKey is a Base64 value that may contain plus, slash or equals "
                            + "characters): when configuring the connection string directly in an endpoint URI, wrap "
                            + "the value with RAW() so it is not URI-decoded.")
    private String connectionString;
    @UriParam(label = "security",
              description = "The fully qualified namespace of the Service Bus, such as mynamespace.servicebus.windows.net,"
                            + " to connect to with credentialType TOKEN_CREDENTIAL or AZURE_IDENTITY. Not used to connect"
                            + " with CONNECTION_STRING, where the connection string holds the namespace.")
    private String fullyQualifiedNamespace;
    @Metadata(autowired = true)
    @UriParam(label = "security", security = "secret",
              description = "The com.azure.core.credential.TokenCredential to authenticate with Microsoft Entra ID, "
                            + "for credentialType TOKEN_CREDENTIAL or AZURE_IDENTITY. A DefaultAzureCredential built "
                            + "with a managed identity client id or a tenant id is used as it is.")
    private TokenCredential tokenCredential;
    @UriParam(label = "common",
              description = "The ClientOptions of the Service Bus clients: the application id that is sent in the user agent,"
                            + " and the tracing and metrics options. An AmqpClientOptions also sets the identifier of the"
                            + " clients.")
    private ClientOptions clientOptions;
    @UriParam(label = "common",
              description = "The ProxyOptions of the proxy to connect to Service Bus through, for the producer and the"
                            + " consumer. A proxy needs amqpTransportType AMQP_WEB_SOCKETS: with AMQP the client fails to"
                            + " build. When not set, the SDK uses a proxy from its environment configuration, if one is"
                            + " configured.")
    private ProxyOptions proxyOptions;
    @UriParam(label = "common",
              description = "The AmqpRetryOptions of the Service Bus clients: the retry mode, the maximum number of retries,"
                            + " the delay and maximum delay between retries, and the try timeout of an operation. When not"
                            + " set, the SDK retries 3 times with an exponential delay from 0.8 seconds up to 1 minute, and"
                            + " a try timeout of 60 seconds.")
    private AmqpRetryOptions amqpRetryOptions;
    @UriParam(label = "common", defaultValue = "Amqp",
              description = "The AmqpTransportType of the connection to Service Bus: AMQP (AMQP over TLS on port 5671) or"
                            + " AMQP_WEB_SOCKETS (AMQP over web sockets on port 443, needed with proxyOptions or when port"
                            + " 5671 is blocked).")
    private AmqpTransportType amqpTransportType = AmqpTransportType.AMQP;
    @UriParam(label = "common",
              description = "The HeaderFilterStrategy that decides which Camel message headers the producer sends as"
                            + " application properties of the message, and which application properties of a received"
                            + " message the consumer sets as headers. The default leaves out names that start with Camel or"
                            + " camel, and the producer sends only headers with a value of type String, Boolean, Byte,"
                            + " Short, Integer, Long, Float, Double, Character, Date or UUID.")
    private HeaderFilterStrategy headerFilterStrategy = new ServiceBusHeaderFilterStrategy();
    @UriParam(label = "consumer",
              description = "A ServiceBusProcessorClient to use instead of one that the consumer builds. The consumer only"
                            + " starts it, and stops it (without closing it) when the consumer stops: the client hands its"
                            + " messages to the processMessage callback it was built with, not to the route, and the"
                            + " consumer options (such as serviceBusReceiveMode, maxAutoLockRenewDuration or"
                            + " enableDeadLettering) do not apply to it.")
    @Metadata(deprecationNote = "The route gets no message from this client. Remove the option and set the connection"
                                + " options on the endpoint: the consumer then builds a client that hands its messages to"
                                + " the route.")
    @Deprecated
    private ServiceBusProcessorClient processorClient;
    @UriParam(label = "consumer",
              description = "Sets the name of the subscription in the topic to listen to. topicOrQueueName and "
                            + "serviceBusType=topic must also be set. This property is required if "
                            + "serviceBusType=topic and the consumer is in use.")
    private String subscriptionName;
    @UriParam(label = "consumer",
              description = "Dead-letters the message of a failed exchange instead of abandoning it, with the "
                            + "exception as the dead-letter reason and its stack trace as the error description. The "
                            + "message goes to the dead-letter queue of the queue or subscription it was received "
                            + "from. Applies only in PEEK_LOCK receive mode, and not when reading a sub-queue "
                            + "(subQueue), where the message is abandoned.")
    private boolean enableDeadLettering;
    @UriParam(label = "consumer", defaultValue = "PEEK_LOCK",
              description = "How the consumer receives messages. PEEK_LOCK: Service Bus locks each message, and the"
                            + " consumer completes it when its exchange succeeds, or abandons it (dead-letters it with"
                            + " enableDeadLettering) when the exchange fails, so that Service Bus delivers it again, up to"
                            + " the maximum delivery count of the queue or subscription. RECEIVE_AND_DELETE: Service Bus"
                            + " deletes each message when it delivers it, so the message of a failed exchange is lost.")
    private ServiceBusReceiveMode serviceBusReceiveMode = ServiceBusReceiveMode.PEEK_LOCK;
    @UriParam(label = "consumer", defaultValue = "300000", javaType = "java.time.Duration",
              description = "How long the consumer keeps renewing the lock of a message while its exchange is in progress,"
                            + " in PEEK_LOCK receive mode, as a duration (such as 10m or PT10M) or in milliseconds. The lock"
                            + " is renewed shortly before it expires, until the exchange completes or this time has passed."
                            + " 0 turns renewal off, so Service Bus delivers a message again when its exchange takes longer"
                            + " than the lock duration of the queue or subscription. With sessionEnabled, it is how long the"
                            + " SDK keeps renewing the session lock instead. Not used in RECEIVE_AND_DELETE receive mode.")
    private long maxAutoLockRenewDuration = 300000L;
    @UriParam(label = "consumer",
              description = "The number of messages the processor client fetches from Service Bus ahead of the ones it is"
                            + " processing. 0 (the default) turns prefetch off: the consumer asks for a message only when a"
                            + " call is free to process it. In PEEK_LOCK receive mode, the lock of a prefetched message"
                            + " already runs while the message waits in the buffer.")
    private int prefetchCount;
    @UriParam(label = "consumer",
              description = "The sub-queue of the queue or subscription to receive from: DEAD_LETTER_QUEUE (the dead-letter"
                            + " queue) or TRANSFER_DEAD_LETTER_QUEUE (the transfer dead-letter queue). When not set, or"
                            + " NONE, the consumer receives from the queue or subscription itself.")
    private SubQueue subQueue;
    @UriParam(label = "consumer", defaultValue = "1",
              description = "The maximum number of messages that the processor client hands to the route at the same time"
                            + " (concurrent calls of its message callback), at least 1. With sessionEnabled it is per"
                            + " session, so up to maxConcurrentSessions times maxConcurrentCalls messages. A call ends when"
                            + " the route continues asynchronously, so an asynchronous route can have more exchanges in"
                            + " flight.")
    private int maxConcurrentCalls = 1;
    @UriParam(label = "producer", defaultValue = "sendMessages",
              description = "The operation of the producer: sendMessages sends the message (or each element of a List body)"
                            + " at once, scheduleMessages schedules it to be enqueued at scheduledEnqueueTime. The"
                            + " CamelAzureServiceBusProducerOperation header overrides it.")
    private ServiceBusProducerOperationDefinition producerOperation = ServiceBusProducerOperationDefinition.sendMessages;
    @UriParam(label = "producer",
              description = "A ServiceBusSenderClient to use instead of one that the producer builds. It sends to the queue"
                            + " or topic it was built for, so the connection options (such as connectionString,"
                            + " serviceBusType and topicOrQueueName) do not apply to it, and the producer does not close it.")
    private ServiceBusSenderClient senderClient;
    @UriParam(label = "producer",
              description = "The ServiceBusTransactionContext (the id of a transaction created with createTransaction() of a"
                            + " Service Bus client) to send or schedule the messages in. The producer does not commit or"
                            + " roll back the transaction. The CamelAzureServiceBusServiceBusTransactionContext header"
                            + " overrides it.")
    private ServiceBusTransactionContext serviceBusTransactionContext;
    @UriParam(label = "producer",
              description = "Sets OffsetDateTime at which the message should appear in the Service Bus queue or "
                            + "topic. Used only by the scheduleMessages producer operation; sendMessages sends the "
                            + "message at once. In an endpoint URI or a property use an ISO-8601 date-time with an "
                            + "offset, such as 2026-11-18T22:00:00Z or 2026-11-18T23:00:00+01:00.")
    private OffsetDateTime scheduledEnqueueTime;
    @UriParam(label = "producer",
              description = "Whether the producer sends the body as bytes: a stream or a file (File or Path) as read, and any"
                            + " other body converted to byte[]. When false, the body is converted to a String. A BinaryData"
                            + " body is sent as it is either way. Applies to each element of a List body too.")
    private boolean binary;
    @UriParam(label = "security", enums = "AZURE_IDENTITY,CONNECTION_STRING,TOKEN_CREDENTIAL",
              defaultValue = "CONNECTION_STRING",
              description = "Determines the credential strategy to adopt: CONNECTION_STRING, TOKEN_CREDENTIAL with "
                            + "the tokenCredential option, or AZURE_IDENTITY with a DefaultAzureCredential: the "
                            + "tokenCredential option when it is set, otherwise a new one. When not set, it is "
                            + "TOKEN_CREDENTIAL (or AZURE_IDENTITY for a DefaultAzureCredential) when tokenCredential "
                            + "is set, else CONNECTION_STRING.")
    private CredentialType credentialType;
    // New fields for session support
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether the consumer receives from a session-enabled queue or subscription, with a session"
                            + " processor client: it locks a session and receives the messages of that session in order,"
                            + " up to maxConcurrentSessions sessions at the same time. Needed to receive from a"
                            + " session-enabled queue or subscription.")
    private boolean sessionEnabled;
    @UriParam(label = "producer",
              description = "The session id that the producer sets on every message it sends, as a session-enabled queue or"
                            + " topic needs one. The CamelAzureServiceBusSessionId header overrides it.")
    private String sessionId;
    @UriParam(label = "consumer", defaultValue = "1",
              description = "The maximum number of sessions the consumer processes at the same time, each with up to"
                            + " maxConcurrentCalls messages at the same time. Only used when sessionEnabled is true.")
    private int maxConcurrentSessions = 1;
    @UriParam(label = "consumer", javaType = "java.time.Duration", defaultValue = "-1",
              description = "How long a session-enabled consumer waits for the next message of a session before it"
                            + " closes the session and tries to lock another one, as a duration (such as 30s or PT30S) or in"
                            + " milliseconds. 0 or less (the default is -1) keeps the default of the Service Bus SDK. Only"
                            + " used when sessionEnabled is true. An idle session holds one of the maxConcurrentSessions"
                            + " slots for this long, so use a value that just covers the slowest asynchronous route.")
    private long sessionIdleTimeout = -1L;

    public boolean isSessionEnabled() {
        return sessionEnabled;
    }

    /**
     * Whether the consumer receives from a session-enabled queue or subscription, with a session processor client: it
     * locks a session and receives the messages of that session in order, up to maxConcurrentSessions sessions at the
     * same time. Needed to receive from a session-enabled queue or subscription.
     */
    public void setSessionEnabled(boolean sessionEnabled) {
        this.sessionEnabled = sessionEnabled;
    }

    public int getMaxConcurrentSessions() {
        return maxConcurrentSessions;
    }

    /**
     * The maximum number of sessions the consumer processes at the same time, each with up to maxConcurrentCalls
     * messages at the same time. Only used when sessionEnabled is true.
     */
    public void setMaxConcurrentSessions(int maxConcurrentSessions) {
        this.maxConcurrentSessions = maxConcurrentSessions;
    }

    public long getSessionIdleTimeout() {
        return sessionIdleTimeout;
    }

    /**
     * How long a session-enabled consumer waits for the next message of a session before it closes the session and
     * tries to lock another one, as a duration (such as 30s or PT30S) or in milliseconds. 0 or less (the default is -1)
     * keeps the default of the Service Bus SDK. Only used when sessionEnabled is true. An idle session holds one of the
     * maxConcurrentSessions slots for this long, so use a value that just covers the slowest asynchronous route.
     */
    public void setSessionIdleTimeout(long sessionIdleTimeout) {
        this.sessionIdleTimeout = sessionIdleTimeout;
    }

    public String getSessionId() {
        return sessionId;
    }

    /**
     * The session id that the producer sets on every message it sends, as a session-enabled queue or topic needs one.
     * The CamelAzureServiceBusSessionId header overrides it.
     */
    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public String getTopicOrQueueName() {
        return topicOrQueueName;
    }

    /**
     * The name of the queue or topic to send to or receive from, as set by serviceBusType. To receive from a topic,
     * also set subscriptionName.
     */
    public void setTopicOrQueueName(String topicOrQueueName) {
        this.topicOrQueueName = topicOrQueueName;
    }

    public ServiceBusType getServiceBusType() {
        return serviceBusType;
    }

    /**
     * Whether topicOrQueueName is the name of a queue or of a topic. The consumer of a topic receives from the
     * subscription set in subscriptionName.
     */
    public void setServiceBusType(ServiceBusType serviceBusType) {
        this.serviceBusType = serviceBusType;
    }

    public String getConnectionString() {
        return connectionString;
    }

    /**
     * Sets the connection string for a Service Bus namespace or a specific Service Bus resource. Connection strings
     * commonly contain characters with a special meaning in URIs (the SharedAccessKey is a Base64 value that may
     * contain plus, slash or equals characters): when configuring the connection string directly in an endpoint URI,
     * wrap the value with RAW() so it is not URI-decoded.
     */
    public void setConnectionString(String connectionString) {
        this.connectionString = connectionString;
    }

    public String getSubscriptionName() {
        return subscriptionName;
    }

    /**
     * Sets the name of the subscription in the topic to listen to. topicOrQueueName and serviceBusType=topic must also
     * be set. This property is required if serviceBusType=topic and the consumer is in use.
     */
    public void setSubscriptionName(String subscriptionName) {
        this.subscriptionName = subscriptionName;
    }

    public ClientOptions getClientOptions() {
        return clientOptions;
    }

    /**
     * The ClientOptions of the Service Bus clients: the application id that is sent in the user agent, and the tracing
     * and metrics options. An AmqpClientOptions also sets the identifier of the clients.
     */
    public void setClientOptions(ClientOptions clientOptions) {
        this.clientOptions = clientOptions;
    }

    public ProxyOptions getProxyOptions() {
        return proxyOptions;
    }

    /**
     * The ProxyOptions of the proxy to connect to Service Bus through, for the producer and the consumer. A proxy needs
     * amqpTransportType AMQP_WEB_SOCKETS: with AMQP the client fails to build. When not set, the SDK uses a proxy from
     * its environment configuration, if one is configured.
     */
    public void setProxyOptions(ProxyOptions proxyOptions) {
        this.proxyOptions = proxyOptions;
    }

    public AmqpRetryOptions getAmqpRetryOptions() {
        return amqpRetryOptions;
    }

    /**
     * The AmqpRetryOptions of the Service Bus clients: the retry mode, the maximum number of retries, the delay and
     * maximum delay between retries, and the try timeout of an operation. When not set, the SDK retries 3 times with an
     * exponential delay from 0.8 seconds up to 1 minute, and a try timeout of 60 seconds.
     */
    public void setAmqpRetryOptions(AmqpRetryOptions amqpRetryOptions) {
        this.amqpRetryOptions = amqpRetryOptions;
    }

    public AmqpTransportType getAmqpTransportType() {
        return amqpTransportType;
    }

    /**
     * The AmqpTransportType of the connection to Service Bus: AMQP (AMQP over TLS on port 5671) or AMQP_WEB_SOCKETS
     * (AMQP over web sockets on port 443, needed with proxyOptions or when port 5671 is blocked).
     */
    public void setAmqpTransportType(AmqpTransportType amqpTransportType) {
        this.amqpTransportType = amqpTransportType;
    }

    public HeaderFilterStrategy getHeaderFilterStrategy() {
        return headerFilterStrategy;
    }

    /**
     * The HeaderFilterStrategy that decides which Camel message headers the producer sends as application properties of
     * the message, and which application properties of a received message the consumer sets as headers. The default
     * leaves out names that start with Camel or camel, and the producer sends only headers with a value of type String,
     * Boolean, Byte, Short, Integer, Long, Float, Double, Character, Date or UUID.
     */
    public void setHeaderFilterStrategy(HeaderFilterStrategy headerFilterStrategy) {
        this.headerFilterStrategy = headerFilterStrategy;
    }

    @Deprecated
    public ServiceBusProcessorClient getProcessorClient() {
        return processorClient;
    }

    /**
     * A ServiceBusProcessorClient to use instead of one that the consumer builds. The consumer only starts it, and
     * stops it (without closing it) when the consumer stops: the client hands its messages to the processMessage
     * callback it was built with, not to the route, and the consumer options (such as serviceBusReceiveMode,
     * maxAutoLockRenewDuration or enableDeadLettering) do not apply to it.
     */
    @Deprecated
    public void setProcessorClient(ServiceBusProcessorClient processorClient) {
        this.processorClient = processorClient;
    }

    public boolean isEnableDeadLettering() {
        return enableDeadLettering;
    }

    /**
     * Dead-letters the message of a failed exchange instead of abandoning it, with the exception as the dead-letter
     * reason and its stack trace as the error description. The message goes to the dead-letter queue of the queue or
     * subscription it was received from. Applies only in PEEK_LOCK receive mode, and not when reading a sub-queue
     * (subQueue), where the message is abandoned.
     */
    public void setEnableDeadLettering(boolean enableDeadLettering) {
        this.enableDeadLettering = enableDeadLettering;
    }

    public ServiceBusReceiveMode getServiceBusReceiveMode() {
        return serviceBusReceiveMode;
    }

    /**
     * How the consumer receives messages. PEEK_LOCK: Service Bus locks each message, and the consumer completes it when
     * its exchange succeeds, or abandons it (dead-letters it with enableDeadLettering) when the exchange fails, so that
     * Service Bus delivers it again, up to the maximum delivery count of the queue or subscription. RECEIVE_AND_DELETE:
     * Service Bus deletes each message when it delivers it, so the message of a failed exchange is lost.
     */
    public void setServiceBusReceiveMode(ServiceBusReceiveMode serviceBusReceiveMode) {
        this.serviceBusReceiveMode = serviceBusReceiveMode;
    }

    public long getMaxAutoLockRenewDuration() {
        return maxAutoLockRenewDuration;
    }

    /**
     * How long the consumer keeps renewing the lock of a message while its exchange is in progress, in PEEK_LOCK
     * receive mode, as a duration (such as 10m or PT10M) or in milliseconds. The lock is renewed shortly before it
     * expires, until the exchange completes or this time has passed. 0 turns renewal off, so Service Bus delivers a
     * message again when its exchange takes longer than the lock duration of the queue or subscription. With
     * sessionEnabled, it is how long the SDK keeps renewing the session lock instead. Not used in RECEIVE_AND_DELETE
     * receive mode.
     */
    public void setMaxAutoLockRenewDuration(long maxAutoLockRenewDuration) {
        this.maxAutoLockRenewDuration = maxAutoLockRenewDuration;
    }

    public int getPrefetchCount() {
        return prefetchCount;
    }

    /**
     * The number of messages the processor client fetches from Service Bus ahead of the ones it is processing. 0 (the
     * default) turns prefetch off: the consumer asks for a message only when a call is free to process it. In PEEK_LOCK
     * receive mode, the lock of a prefetched message already runs while the message waits in the buffer.
     */
    public void setPrefetchCount(int prefetchCount) {
        this.prefetchCount = prefetchCount;
    }

    public SubQueue getSubQueue() {
        return subQueue;
    }

    /**
     * The sub-queue of the queue or subscription to receive from: DEAD_LETTER_QUEUE (the dead-letter queue) or
     * TRANSFER_DEAD_LETTER_QUEUE (the transfer dead-letter queue). When not set, or NONE, the consumer receives from
     * the queue or subscription itself.
     */
    public void setSubQueue(SubQueue subQueue) {
        this.subQueue = subQueue;
    }

    public int getMaxConcurrentCalls() {
        return maxConcurrentCalls;
    }

    /**
     * The maximum number of messages that the processor client hands to the route at the same time (concurrent calls of
     * its message callback), at least 1. With sessionEnabled it is per session, so up to maxConcurrentSessions times
     * maxConcurrentCalls messages. A call ends when the route continues asynchronously, so an asynchronous route can
     * have more exchanges in flight.
     */
    public void setMaxConcurrentCalls(int maxConcurrentCalls) {
        this.maxConcurrentCalls = maxConcurrentCalls;
    }

    public ServiceBusSenderClient getSenderClient() {
        return senderClient;
    }

    /**
     * A ServiceBusSenderClient to use instead of one that the producer builds. It sends to the queue or topic it was
     * built for, so the connection options (such as connectionString, serviceBusType and topicOrQueueName) do not apply
     * to it, and the producer does not close it.
     */
    public void setSenderClient(ServiceBusSenderClient senderClient) {
        this.senderClient = senderClient;
    }

    public String getFullyQualifiedNamespace() {
        return fullyQualifiedNamespace;
    }

    /**
     * The fully qualified namespace of the Service Bus, such as mynamespace.servicebus.windows.net, to connect to with
     * credentialType TOKEN_CREDENTIAL or AZURE_IDENTITY. Not used to connect with CONNECTION_STRING, where the
     * connection string holds the namespace.
     */
    public void setFullyQualifiedNamespace(String fullyQualifiedNamespace) {
        this.fullyQualifiedNamespace = fullyQualifiedNamespace;
    }

    public TokenCredential getTokenCredential() {
        return tokenCredential;
    }

    /**
     * The com.azure.core.credential.TokenCredential to authenticate with Microsoft Entra ID, for credentialType
     * TOKEN_CREDENTIAL or AZURE_IDENTITY. A DefaultAzureCredential built with a managed identity client id or a tenant
     * id is used as it is.
     */
    public void setTokenCredential(TokenCredential tokenCredential) {
        this.tokenCredential = tokenCredential;
    }

    public ServiceBusProducerOperationDefinition getProducerOperation() {
        return producerOperation;
    }

    /**
     * The operation of the producer: sendMessages sends the message (or each element of a List body) at once,
     * scheduleMessages schedules it to be enqueued at scheduledEnqueueTime. The CamelAzureServiceBusProducerOperation
     * header overrides it.
     */
    public void setProducerOperation(ServiceBusProducerOperationDefinition producerOperation) {
        this.producerOperation = producerOperation;
    }

    public ServiceBusTransactionContext getServiceBusTransactionContext() {
        return serviceBusTransactionContext;
    }

    /**
     * The ServiceBusTransactionContext (the id of a transaction created with createTransaction() of a Service Bus
     * client) to send or schedule the messages in. The producer does not commit or roll back the transaction. The
     * CamelAzureServiceBusServiceBusTransactionContext header overrides it.
     */
    public void setServiceBusTransactionContext(ServiceBusTransactionContext serviceBusTransactionContext) {
        this.serviceBusTransactionContext = serviceBusTransactionContext;
    }

    public OffsetDateTime getScheduledEnqueueTime() {
        return scheduledEnqueueTime;
    }

    /**
     * Sets OffsetDateTime at which the message should appear in the Service Bus queue or topic. Used only by the
     * scheduleMessages producer operation; sendMessages sends the message at once. In an endpoint URI or a property use
     * an ISO-8601 date-time with an offset, such as 2026-11-18T22:00:00Z or 2026-11-18T23:00:00+01:00.
     */
    public void setScheduledEnqueueTime(OffsetDateTime scheduledEnqueueTime) {
        this.scheduledEnqueueTime = scheduledEnqueueTime;
    }

    public boolean isBinary() {
        return binary;
    }

    /**
     * Whether the producer sends the body as bytes: a stream or a file (File or Path) as read, and any other body
     * converted to byte[]. When false, the body is converted to a String. A BinaryData body is sent as it is either
     * way. Applies to each element of a List body too.
     */
    public void setBinary(boolean binary) {
        this.binary = binary;
    }

    public CredentialType getCredentialType() {
        return credentialType;
    }

    /**
     * Determines the credential strategy to adopt: CONNECTION_STRING, TOKEN_CREDENTIAL with the tokenCredential option,
     * or AZURE_IDENTITY with a DefaultAzureCredential: the tokenCredential option when it is set, otherwise a new one.
     * When not set, it is TOKEN_CREDENTIAL (or AZURE_IDENTITY for a DefaultAzureCredential) when tokenCredential is
     * set, else CONNECTION_STRING.
     */
    public void setCredentialType(CredentialType credentialType) {
        this.credentialType = credentialType;
    }

    // *************************************************
    //
    // *************************************************

    public ServiceBusConfiguration copy() {
        try {
            return (ServiceBusConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
