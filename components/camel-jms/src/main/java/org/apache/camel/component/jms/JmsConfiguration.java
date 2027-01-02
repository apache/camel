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
package org.apache.camel.component.jms;

import java.util.function.Function;

import jakarta.jms.ConnectionFactory;
import jakarta.jms.Destination;
import jakarta.jms.ExceptionListener;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.MessageConsumer;
import jakarta.jms.MessageProducer;
import jakarta.jms.Session;

import org.apache.camel.LoggingLevel;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.util.StringHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.task.TaskExecutor;
import org.springframework.jms.JmsException;
import org.springframework.jms.connection.JmsResourceHolder;
import org.springframework.jms.connection.JmsTransactionManager;
import org.springframework.jms.core.JmsOperations;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.jms.core.MessageCreator;
import org.springframework.jms.listener.AbstractMessageListenerContainer;
import org.springframework.jms.listener.DefaultMessageListenerContainer;
import org.springframework.jms.listener.SimpleMessageListenerContainer;
import org.springframework.jms.support.JmsUtils;
import org.springframework.jms.support.converter.MessageConverter;
import org.springframework.jms.support.destination.DestinationResolver;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.Assert;
import org.springframework.util.ErrorHandler;

import static org.apache.camel.component.jms.JmsMessageHelper.normalizeDestinationName;

@UriParams
public class JmsConfiguration implements Cloneable {

    public static final String QUEUE_PREFIX = "queue:";
    public static final String TOPIC_PREFIX = "topic:";
    public static final String TEMP_QUEUE_PREFIX = "temp-queue:";
    public static final String TEMP_TOPIC_PREFIX = "temp-topic:";

    private static final Logger LOG = LoggerFactory.getLogger(JmsConfiguration.class);

    // these are too advanced and seldom used, we should consider removing those as there is plenty of options already
    private JmsOperations jmsOperations;
    private ConnectionFactory templateConnectionFactory;
    private ConnectionFactory listenerConnectionFactory;
    // not options: they are only used in the message of the error when no connection factory is set
    private String endpointUriForErrors;
    private String connectionFactoryNotAutowiredReason;

    @UriParam(description = "The jakarta.jms.ConnectionFactory that the consumers and producers create their JMS connections "
                            + "with. When none is configured, the component uses the single ConnectionFactory found in the registry"
                            + " (see allowAutoWiredConnectionFactory).")
    private ConnectionFactory connectionFactory;
    @UriParam(label = "security", security = "secret",
              description = "Username to use with the ConnectionFactory. You can also configure username/password directly on the ConnectionFactory."
                            + " Cannot be used when the connectionFactory that you set, or that is autowired, is a Spring"
                            + " SingleConnectionFactory or CachingConnectionFactory: set the credentials on its target"
                            + " connection factory instead.")
    private String username;
    @UriParam(label = "security", security = "secret",
              description = "Password to use with the ConnectionFactory. You can also configure username/password directly on the ConnectionFactory."
                            + " See username for the connection factories that do not support it.")
    private String password;

    private int acknowledgementMode = -1;
    @UriParam(defaultValue = "AUTO_ACKNOWLEDGE",
              enums = "SESSION_TRANSACTED,CLIENT_ACKNOWLEDGE,AUTO_ACKNOWLEDGE,DUPS_OK_ACKNOWLEDGE", label = "consumer",
              description = "The JMS acknowledgement mode of the sessions of the consumer: AUTO_ACKNOWLEDGE, CLIENT_ACKNOWLEDGE, "
                            + "DUPS_OK_ACKNOWLEDGE or SESSION_TRANSACTED. Not used when transacted is enabled, as the sessions are "
                            + "then transacted. With the DefaultMessageListenerContainer, AUTO_ACKNOWLEDGE acknowledges a message "
                            + "when it is received, before the route processes it, so a failed message is not redelivered. "
                            + "CLIENT_ACKNOWLEDGE acknowledges it after it has been processed successfully, and transacted also "
                            + "redelivers it when the processing fails.")
    private String acknowledgementModeName;
    @UriParam(label = "advanced",
              description = "A pluggable org.springframework.jms.support.destination.DestinationResolver that "
                            + "allows you to use your own resolver (for example, to look up the real destination in a "
                            + "JNDI registry).")
    private DestinationResolver destinationResolver;
    @UriParam(label = "advanced",
              description = "A pluggable TemporaryQueueResolver that allows you to use your own resolver for creating temporary queues"
                            + " (some messaging systems has special requirements for creating temporary queues).")
    private TemporaryQueueResolver temporaryQueueResolver;
    // Used to configure the spring Container
    @UriParam(label = "advanced",
              description = "A jakarta.jms.ExceptionListener that the listener container of the consumer (and of the reply "
                            + "consumer of request/reply) notifies of the JMSExceptions it gets, such as when it cannot connect to "
                            + "the JMS broker.")
    private ExceptionListener exceptionListener;
    @UriParam(label = "consumer,advanced", defaultValue = "Default",
              description = "The consumer type to use, which can be one of: Simple, Default, or Custom."
                            + " The consumer type determines which Spring JMS listener to use. Default will use org.springframework.jms.listener.DefaultMessageListenerContainer,"
                            + " Simple will use org.springframework.jms.listener.SimpleMessageListenerContainer."
                            + " When Custom is specified, the MessageListenerContainerFactory defined by the messageListenerContainerFactory option"
                            + " will determine what org.springframework.jms.listener.AbstractMessageListenerContainer to use.")
    private ConsumerType consumerType = ConsumerType.Default;
    @UriParam(label = "consumer,advanced", defaultValue = "Default",
              description = "The consumer type of the reply consumer (when doing request/reply), which can be one "
                            + "of: Simple, Default, or Custom. The consumer type determines which Spring JMS listener "
                            + "to use. Default will use "
                            + "org.springframework.jms.listener.DefaultMessageListenerContainer. Simple will use "
                            + "org.springframework.jms.listener.SimpleMessageListenerContainer. When Custom is "
                            + "specified, the MessageListenerContainerFactory defined by the "
                            + "messageListenerContainerFactory option will determine what "
                            + "org.springframework.jms.listener.AbstractMessageListenerContainer to use.")
    private ConsumerType replyToConsumerType = ConsumerType.Default;
    @UriParam(label = "advanced",
              description = "A Spring org.springframework.util.ErrorHandler that the listener container invokes for the uncaught "
                            + "exceptions thrown while processing a message, such as a failed exchange that the route did not "
                            + "handle. When not set, Camel logs these exceptions at the level of errorHandlerLoggingLevel, with a "
                            + "stack trace unless errorHandlerLogStackTrace is disabled.")
    private ErrorHandler errorHandler;
    @UriParam(defaultValue = "WARN", label = "consumer,logging",
              description = "The logging level at which the default errorHandler (used when no errorHandler is set) logs the "
                            + "uncaught exceptions thrown while processing a message.")
    private LoggingLevel errorHandlerLoggingLevel = LoggingLevel.WARN;
    @UriParam(defaultValue = "true", label = "consumer,logging",
              description = "Whether the default errorHandler (used when no errorHandler is set) logs the stack trace of the "
                            + "uncaught exceptions thrown while processing a message.")
    private boolean errorHandlerLogStackTrace = true;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer starts its listener container, and so receives messages, when the consumer "
                            + "starts. When disabled, the listener container is started when the consumer is resumed.")
    private boolean autoStartup = true;
    @UriParam(label = "consumer,advanced",
              description = "Whether the DefaultMessageListenerContainer of the reply consumer of request/reply over JMS stops "
                            + "receiving right away when the CamelContext is stopping and acceptMessagesWhileStopping is disabled, "
                            + "as the regular JMS consumers do. Disabled by default, so the reply consumer keeps receiving replies "
                            + "while the CamelContext is stopping.")
    private boolean allowReplyManagerQuickStop;
    @UriParam(label = "consumer,advanced",
              description = "Specifies whether the consumer accepts messages while it is stopping. You may consider "
                            + "enabling this option if you start and stop JMS routes at runtime, while there are "
                            + "still messages enqueued in the queue. If this option is false, and you stop the JMS "
                            + "route, then messages may be rejected. In this case, the JMS broker would have to "
                            + "attempt redeliveries, which yet again may be rejected, and eventually the message may "
                            + "be moved to a dead letter queue on the JMS broker. To avoid this, it's recommended to "
                            + "enable this option. A SimpleMessageListenerContainer without a thread pool always accepts "
                            + "them.")
    private boolean acceptMessagesWhileStopping;
    @UriParam(description = "Sets the JMS client ID to use. Note that this value, if specified, must be unique and can only be used by a single JMS connection instance."
                            + " It is typically only required for durable topic subscriptions with JMS 1.1.")
    private String clientId;
    @UriParam(description = "The name of a durable topic subscription. Setting it makes the subscription durable, as "
                            + "subscriptionDurable together with subscriptionName does (subscriptionName takes precedence for the "
                            + "name). A durable subscription that is not shared also requires the clientId option.")
    private String durableSubscriptionName;
    @UriParam(defaultValue = "true", label = "consumer,advanced",
              description = "Whether the listener container exposes the JMS session of the consumer to the Spring JmsTemplate "
                            + "calls on the same thread, so a producer in the route that uses the same connection factory reuses "
                            + "that session (and its local transaction). Disable it to use a new session of the same connection "
                            + "instead, which some JMS providers need. A session of a transaction manager is always exposed.")
    private boolean exposeListenerSession = true;
    @UriParam(label = "consumer,advanced",
              description = "A custom Spring TaskExecutor that the listener container of the consumer (and of the reply consumer "
                            + "of request/reply) runs its consumers with. When not set, see defaultTaskExecutorType. Without it, "
                            + "a SimpleMessageListenerContainer runs the route on the thread of the JMS session; with a thread "
                            + "pool, a message can be acknowledged or committed before the route is done.")
    private TaskExecutor taskExecutor;
    @UriParam(label = "advanced",
              description = "Specifies whether to inhibit the delivery of messages published by its own connection.")
    private boolean pubSubNoLocal;
    @UriParam(defaultValue = "1", label = "consumer",
              description = "The number of concurrent consumers that consume from the destination: the minimum number with the "
                            + "DefaultMessageListenerContainer, which scales up to maxConcurrentConsumers. The "
                            + "SimpleMessageListenerContainer uses a fixed number, which is maxConcurrentConsumers when that is "
                            + "set. Not used by the reply consumer of request/reply over JMS (see replyToConcurrentConsumers). On a"
                            + " topic, each consumer has its own subscription and receives every message, unless subscriptionShared"
                            + " is enabled.")
    private int concurrentConsumers = 1;
    @UriParam(defaultValue = "1", label = "producer",
              description = "The number of concurrent consumers of the reply consumer of request/reply over JMS: the minimum "
                            + "number with the DefaultMessageListenerContainer, which scales up to replyToMaxConcurrentConsumers.")
    private int replyToConcurrentConsumers = 1;
    @UriParam(defaultValue = "-1", label = "advanced",
              description = "The maximum number of receive attempts (including those that time out without a message, see "
                            + "receiveTimeout) that a consumer task of the DefaultMessageListenerContainer makes before it is "
                            + "released and scheduled again; also used by the reply consumer of request/reply. With a range of "
                            + "concurrent consumers (maxConcurrentConsumers higher than concurrentConsumers), a value such as 100 "
                            + "controls how fast the surplus consumers shrink when less work is required. The default -1 leaves it "
                            + "to Spring JMS: unlimited, or 10 when the task executor prefers short-lived tasks (such as with "
                            + "defaultTaskExecutorType ThreadPool).")
    private int maxMessagesPerTask = -1;
    @UriParam(label = "advanced",
              description = "The number of consecutive receives without a message after which a consumer task of the"
                            + " DefaultMessageListenerContainer is marked idle and released. Each receive waits up to"
                            + " receiveTimeout. Also used by the reply consumer of request/reply. Unlike maxMessagesPerTask,"
                            + " which releases a task after a number of receives whether they got a message or not, this"
                            + " option releases the task only once there are no more messages. idleTaskExecutionLimit then"
                            + " decides after how many idle executions the consumer is shut down. On its own it applies only"
                            + " to the surplus consumers above concurrentConsumers. For example, with receiveTimeout 1000 and"
                            + " idleReceivesPerTaskLimit 60, a task is released after 60 seconds without messages. When not"
                            + " set, Spring JMS uses 10 for the surplus consumers, unless the task executor prefers"
                            + " short-lived tasks.")
    private int idleReceivesPerTaskLimit = Integer.MIN_VALUE;
    @UriParam(label = "consumer",
              description = "The cache level of the JMS resources of the DefaultMessageListenerContainer of the consumer, by "
                            + "number: 0 (CACHE_NONE), 1 (CACHE_CONNECTION), 2 (CACHE_SESSION), 3 (CACHE_CONSUMER) or 4 "
                            + "(CACHE_AUTO). Takes precedence over cacheLevelName, which describes the levels.")
    private int cacheLevel = -1;
    @UriParam(defaultValue = "CACHE_AUTO", enums = "CACHE_AUTO,CACHE_CONNECTION,CACHE_CONSUMER,CACHE_NONE,CACHE_SESSION",
              label = "consumer",
              description = "The cache level of the JMS resources (connection, session and consumer) that the "
                            + "DefaultMessageListenerContainer of the consumer keeps between receives: CACHE_NONE, "
                            + "CACHE_CONNECTION, CACHE_SESSION, CACHE_CONSUMER or CACHE_AUTO. CACHE_AUTO uses CACHE_NONE when there"
                            + " is a transaction manager (including the JmsTransactionManager that Camel creates when transacted is"
                            + " enabled), and CACHE_CONSUMER otherwise. Not used by the SimpleMessageListenerContainer. See also "
                            + "cacheLevel.")
    private String cacheLevelName;
    @UriParam(defaultValue = "5000", label = "advanced", javaType = "java.time.Duration",
              description = "The interval in milliseconds between the attempts of the DefaultMessageListenerContainer of the "
                            + "consumer (and of the reply consumer of request/reply) to recover, such as to connect again after the"
                            + " connection to the JMS broker failed.")
    private long recoveryInterval = 5000;
    @UriParam(defaultValue = "1000", label = "advanced", javaType = "java.time.Duration",
              description = "The time in milliseconds that a consumer of the DefaultMessageListenerContainer (also of the reply "
                            + "consumer of request/reply) waits for a message in each receive call. 0 waits without a timeout, "
                            + "which prevents the consumer from stopping cleanly. With a transaction manager it must be shorter "
                            + "than the transaction timeout. Not used by the SimpleMessageListenerContainer.")
    private long receiveTimeout = 1000;
    @UriParam(defaultValue = "20000", label = "producer", javaType = "java.time.Duration",
              description = "The time in milliseconds that the producer waits for the reply with request/reply over JMS (InOut). "
                            + "The CamelJmsRequestTimeout header overrides it for a message. Also used as the time to live of the "
                            + "request, unless timeToLive is set or disableTimeToLive is enabled. See also "
                            + "requestTimeoutCheckerInterval.")
    private long requestTimeout = 20000L;
    @UriParam(defaultValue = "1000", label = "advanced", javaType = "java.time.Duration",
              description = "Configures how often Camel should check for timed out Exchanges when doing "
                            + "request/reply over JMS. By default, Camel checks once per second. But if you must "
                            + "react faster when a timeout occurs, then you can lower this interval to check more "
                            + "frequently. The timeout is determined by the option requestTimeout.")
    private long requestTimeoutCheckerInterval = 1000L;
    @UriParam(defaultValue = "1", label = "advanced",
              description = "The number of consecutive executions without a message after which a consumer task of the "
                            + "DefaultMessageListenerContainer shuts down when the container scales dynamically (see "
                            + "maxConcurrentConsumers); the concurrentConsumers consumers are kept. Also used by the reply consumer"
                            + " of request/reply. Raise it if the consumers scale up and down too often.")
    private int idleTaskExecutionLimit = 1;
    @UriParam(defaultValue = "1", label = "advanced",
              description = "The maximum number of consumers of the DefaultMessageListenerContainer that may be idle at any time:"
                            + " a new consumer is only scheduled when fewer consumers are idle. Raising it scales up faster. Also "
                            + "used by the reply consumer of request/reply.")
    private int idleConsumerLimit = 1;
    @UriParam(defaultValue = "100", label = "advanced", javaType = "java.time.Duration",
              description = "The interval in milliseconds between the attempts of waitForProvisionCorrelationToBeUpdatedCounter.")
    private long waitForProvisionCorrelationToBeUpdatedThreadSleepingTime = 100L;
    @UriParam(defaultValue = "50", label = "advanced",
              description = "The number of times to wait (each for waitForProvisionCorrelationToBeUpdatedThreadSleepingTime) for "
                            + "the provisional correlation id to be updated to the JMSMessageID of the request, when a reply "
                            + "arrives before that, with request/reply over JMS and useMessageIDAsCorrelationID enabled.")
    private int waitForProvisionCorrelationToBeUpdatedCounter = 50;
    @UriParam(defaultValue = "100", label = "advanced", javaType = "java.time.Duration",
              description = "The interval in milliseconds between the attempts of waitForTemporaryReplyToToBeUpdatedCounter.")
    private long waitForTemporaryReplyToToBeUpdatedThreadSleepingTime = 100L;
    @UriParam(defaultValue = "200", label = "advanced",
              description = "The number of times to wait (each for waitForTemporaryReplyToToBeUpdatedThreadSleepingTime) for the "
                            + "reply queue of request/reply over JMS (the temporary queue, or the replyTo queue) to be ready, "
                            + "before sending a request.")
    private int waitForTemporaryReplyToToBeUpdatedCounter = 200;
    @UriParam(label = "consumer",
              description = "The maximum number of concurrent consumers that consume from the destination: the "
                            + "DefaultMessageListenerContainer scales between concurrentConsumers and this number (see also "
                            + "maxMessagesPerTask, idleTaskExecutionLimit and idleConsumerLimit), and the "
                            + "SimpleMessageListenerContainer uses this fixed number of consumers. Must not be lower than "
                            + "concurrentConsumers. Not used by the reply consumer of request/reply over JMS (see "
                            + "replyToMaxConcurrentConsumers). On a topic, each consumer has its own subscription and receives "
                            + "every message, unless subscriptionShared is enabled.")
    private int maxConcurrentConsumers;
    @UriParam(label = "producer",
              description = "The maximum number of concurrent consumers of the reply consumer of request/reply over JMS: the "
                            + "DefaultMessageListenerContainer scales between replyToConcurrentConsumers and this number. Not used "
                            + "with replyToConsumerType Simple.")
    private int replyToMaxConcurrentConsumers;
    @UriParam(label = "producer", defaultValue = "1",
              description = "The maximum number of threads of the thread pool that continues routing the exchanges whose reply of"
                            + " request/reply over JMS did not arrive within requestTimeout. Must be at least 1.")
    private int replyToOnTimeoutMaxConcurrentConsumers = 1;
    // JmsTemplate only
    @UriParam(label = "producer", defaultValue = "false",
              description = "Whether the producer sends the messages with the deliveryMode (or deliveryPersistent), priority and "
                            + "timeToLive options of the endpoint (the explicitQosEnabled of Spring's JmsTemplate); otherwise the "
                            + "defaults of the JMS provider apply. It is enabled automatically when one of these options is set, "
                            + "unless explicitQosEnabled is configured, and always for the requests of request/reply over JMS. In "
                            + "contrast, preserveMessageQos takes the values from the message headers. Also keeps the JMSReplyTo of"
                            + " a message sent as InOnly.")
    private Boolean explicitQosEnabled;
    @UriParam(defaultValue = "true", label = "producer",
              description = "Whether the messages are sent with persistent delivery (PERSISTENT) or not (NON_PERSISTENT). Not "
                            + "used when deliveryMode is set. Setting it enables explicitQosEnabled, unless that is configured.")
    private boolean deliveryPersistent = true;
    @UriParam(enums = "1,2", label = "producer",
              description = "The JMS delivery mode of the messages sent: 1 (NON_PERSISTENT) or 2 (PERSISTENT), as defined by "
                            + "jakarta.jms.DeliveryMode. Takes precedence over deliveryPersistent. Setting it enables "
                            + "explicitQosEnabled, unless that is configured.")
    private Integer deliveryMode;
    @UriParam(defaultValue = "true", label = "consumer",
              description = "Whether the consumer sends its replies of request/reply with persistent delivery (PERSISTENT) or not"
                            + " (NON_PERSISTENT). Takes effect only when the QoS options of the endpoint of the consumer are used "
                            + "(see explicitQosEnabled). With preserveMessageQos, a JMSDeliveryMode header of the reply overrides it.")
    private boolean replyToDeliveryPersistent = true;
    @UriParam(label = "consumer",
              description = "The JMS message selector (an SQL-92 conditional expression on the JMS headers and properties of the "
                            + "messages, such as color = 'red') that the consumer uses to receive only the matching messages.")
    private String selector;
    @UriParam(defaultValue = "-1", label = "producer",
              description = "The time to live in milliseconds of the messages sent, after which the JMS broker discards them. The"
                            + " default -1 sets none, so the messages do not expire, except the requests of request/reply over JMS,"
                            + " which use requestTimeout instead (see disableTimeToLive). Setting it enables explicitQosEnabled, "
                            + "unless that is configured.")
    private long timeToLive = -1;
    @UriParam(label = "advanced",
              description = "A custom Spring org.springframework.jms.support.converter.MessageConverter that converts the message"
                            + " body to a jakarta.jms.Message when sending, and a received jakarta.jms.Message to the message body."
                            + " It replaces the body mapping of Camel (mapJmsMessage and jmsMessageType); the headers are still "
                            + "mapped by Camel.")
    private MessageConverter messageConverter;
    @UriParam(defaultValue = "true", label = "advanced",
              description = "Whether the body of a received JMS message is mapped to a Java type: a TextMessage to String, a "
                            + "BytesMessage to byte[], a MapMessage to Map, a StreamMessage to InputStream and an ObjectMessage to "
                            + "its object (see objectMessageEnabled). When disabled, the body is the jakarta.jms.Message itself. "
                            + "Not used when messageConverter is set.")
    private boolean mapJmsMessage = true;
    @UriParam(defaultValue = "true", label = "advanced",
              description = "When sending, specifies whether message IDs should be added. This is just a hint to "
                            + "the JMS broker. If the JMS provider accepts this hint, these messages must have the "
                            + "message ID set to null; if the provider ignores the hint, the message ID must be set "
                            + "to its normal unique value.")
    private boolean messageIdEnabled = true;
    @UriParam(defaultValue = "true", label = "advanced",
              description = "Specifies whether timestamps should be enabled by default on sending messages. This is "
                            + "just a hint to the JMS broker. If the JMS provider accepts this hint, these messages "
                            + "must have the timestamp set to zero; if the provider ignores the hint, the timestamp "
                            + "must be set to its normal value.")
    private boolean messageTimestampEnabled = true;
    @UriParam(defaultValue = "" + Message.DEFAULT_PRIORITY, enums = "0,1,2,3,4,5,6,7,8,9", label = "producer",
              description = "The JMS priority of the messages sent, from 0 (lowest) to 9 (highest). Setting it enables "
                            + "explicitQosEnabled, unless that is configured.")
    private int priority = Message.DEFAULT_PRIORITY;
    // Transaction related configuration
    @UriParam(label = "transaction",
              description = "Whether to use transacted JMS sessions: the consumer receives and processes each message in a "
                            + "transaction, which is rolled back when the processing fails, so that the JMS broker redelivers the "
                            + "message (see also transactionManager and lazyCreateTransactionManager), and the producer sends in a "
                            + "transacted session. The consumer then processes the messages synchronously. Not used by the producer"
                            + " of request/reply over JMS (see transactedInOut).")
    private boolean transacted;
    @UriParam(label = "transaction",
              description = "Whether the producer sends the requests of request/reply over JMS (InOut) in a transacted session "
                            + "(the sessionTransacted of Spring's JmsTemplate): outside a transaction a short local JMS "
                            + "transaction, and within a Spring managed transaction (other than XA) a local JMS transaction that "
                            + "commits right after it. The reply consumer is never transacted.")
    private boolean transactedInOut;
    @UriParam(defaultValue = "true", label = "transaction,advanced",
              description = "Whether Camel creates a JmsTransactionManager for the consumer when transacted is enabled and no "
                            + "transactionManager is set. When disabled, the consumer uses locally transacted JMS sessions without "
                            + "a transaction manager.")
    private boolean lazyCreateTransactionManager = true;
    @UriParam(label = "transaction,advanced",
              description = "The Spring PlatformTransactionManager (such as a JmsTransactionManager or JtaTransactionManager) "
                            + "that the DefaultMessageListenerContainer of the consumer runs the receive and the processing of each"
                            + " message in. When not set and transacted is enabled, Camel creates a JmsTransactionManager (see "
                            + "lazyCreateTransactionManager).")
    private PlatformTransactionManager transactionManager;
    @UriParam(label = "transaction,advanced",
              description = "The name of the transactions of the consumer. Defaults to the name of the consumer thread, which "
                            + "includes the destination. Only used with a transaction manager and the "
                            + "DefaultMessageListenerContainer.")
    private String transactionName;
    @UriParam(defaultValue = "-1", label = "transaction,advanced",
              description = "The timeout in seconds of the transactions of the consumer. The default -1 uses the default timeout "
                            + "of the transaction manager. Only used with a transaction manager and the "
                            + "DefaultMessageListenerContainer.")
    private int transactionTimeout = -1;
    @UriParam(label = "producer",
              description = "Whether the producer sends each message with the QoS values of the message instead of those of the "
                            + "endpoint: the JMSPriority, JMSDeliveryMode and JMSExpiration headers, of which you can set all or "
                            + "only some. JMSExpiration is the time in milliseconds at which the message expires, which is turned "
                            + "into the time to live. Without a JMSExpiration header the timeToLive of the endpoint (or the "
                            + "requestTimeout of request/reply) is used. Without a JMSDeliveryMode or JMSPriority header the"
                            + " deliveryMode (or deliveryPersistent) and priority of the endpoint are used, or those of a received"
                            + " JMS message that is sent on. Also keeps the JMSReplyTo of a message sent as InOnly. In "
                            + "contrast, explicitQosEnabled uses the options of the endpoint.")
    private boolean preserveMessageQos;
    @UriParam(description = "Whether to disable request/reply. A consumer then ignores the JMSReplyTo of the received messages "
                            + "and sends no reply, for example when another part of the application sends the reply, or when Camel "
                            + "routes the messages from one message broker to another. A producer sends the messages as InOnly and "
                            + "without JMSReplyTo, also when the exchange is InOut.")
    private boolean disableReplyTo;
    @UriParam(label = "consumer,advanced", defaultValue = "Poison JMS message payload: ${exception.message}",
              description = "The text that replaces the message body when eagerLoadingOfProperties is enabled and the body or the"
                            + " properties of the JMS message cannot be read (a poison message), so that an onException or a dead "
                            + "letter channel can process the message; the cause is stored as the exception of the exchange, which "
                            + "is not redelivered. It can be a simple language expression. Set it to false to turn this off.")
    private String eagerPoisonBody = "Poison JMS message payload: ${exception.message}";
    @UriParam(label = "consumer,advanced",
              description = "Whether the consumer reads the body and the properties of a JMS message as soon as it receives it, "
                            + "instead of when the route uses them. This is generally less efficient, but catches problems of the "
                            + "JMS provider with the message early. See also eagerPoisonBody.")
    private boolean eagerLoadingOfProperties;
    // Always make a JMS message copy when it's passed to Producer
    @UriParam(label = "producer,advanced",
              description = "Whether the producer always creates a new JMS message from the Camel message, instead of sending a "
                            + "received JMS message as it is (when the route did not change it). Camel enables it when "
                            + "replyToDestinationSelectorName is set.")
    private boolean alwaysCopyMessage;
    @UriParam(label = "advanced",
              description = "Whether request/reply over JMS correlates the reply with the JMSMessageID of the request, instead of"
                            + " a JMSCorrelationID that the producer sets: the replier must set the JMSCorrelationID of the reply "
                            + "to the JMSMessageID of the request, which a consumer does when this option is enabled.")
    private boolean useMessageIDAsCorrelationID;
    @UriParam(label = "common",
              description = "The reply destination. A producer doing request/reply over JMS sets it as JMSReplyTo of the request "
                            + "and receives the replies from it (see replyToType); without it, a temporary queue is used. A "
                            + "consumer sends its replies to it, instead of to the JMSReplyTo of the received message.")
    private String replyTo;
    @UriParam(label = "producer,advanced",
              description = "The name of a JMS property that the producer sets on each request to a value unique to the producer,"
                            + " and that its reply consumer selects the replies on (a fixed JMS message selector), so the producer "
                            + "receives only its own replies from a Shared reply queue. The reply must carry the property with the "
                            + "same value. Enables alwaysCopyMessage.")
    private String replyToDestinationSelectorName;
    @UriParam(label = "producer",
              description = "The destination to set as JMSReplyTo of the messages sent, instead of the reply queue (replyTo, or "
                            + "the temporary queue) that the producer receives the replies from. Useful when a remote system "
                            + "receives the message, and the reply reaches the reply queue of the producer in another way.")
    private String replyToOverride;
    @UriParam(label = "consumer,advanced",
              description = "Whether the consumer may send a reply to the destination it consumes from. Disabled by default, to "
                            + "prevent an endless loop of consuming and sending back the same message to itself.")
    private boolean replyToSameDestinationAllowed;
    @UriParam(enums = "Bytes,Map,Object,Stream,Text",
              description = "The JMS message type (Bytes, Map, Object, Stream or Text) of the messages that the producer sends "
                            + "(also the requests of request/reply) and of the replies that the consumer sends, instead of the type"
                            + " that Camel chooses from the message body. The CamelJmsMessageType header overrides it. Not used "
                            + "when receiving, as a received message keeps the type that its sender chose. Object requires "
                            + "objectMessageEnabled.")
    private JmsMessageType jmsMessageType;
    @UriParam(label = "advanced", enums = "default,passthrough",
              description = "The strategy that encodes the names of the Camel headers into valid JMS property names when sending,"
                            + " and decodes them back when receiving: default replaces a dot with _DOT_ and a hyphen with _HYPHEN_,"
                            + " and passthrough keeps the names as they are (for JMS brokers that accept such names). You can also "
                            + "refer to your own implementation of org.apache.camel.component.jms.JmsKeyFormatStrategy with the # "
                            + "notation.")
    private JmsKeyFormatStrategy jmsKeyFormatStrategy;
    @UriParam(label = "advanced", security = "insecure:serialization",
              description = "Whether to send the exchange instead of only the body and headers: the in and out body and headers, "
                            + "the exchange properties and variables, and the exception, as a Java serialized "
                            + "jakarta.jms.ObjectMessage. Values that are not serializable are left out and logged at WARN level. "
                            + "Must be enabled on both the producer and the consumer, and requires objectMessageEnabled. Use it "
                            + "with caution: Java serialization couples the producers and the consumers to compatible Camel "
                            + "versions.")
    private boolean transferExchange;
    @UriParam(label = "advanced", security = "insecure:serialization",
              description = "Whether transferExchange also sends the headers (and exchange properties and variables) whose values"
                            + " are other serializable objects; otherwise only the values of the types String, Number, Character, "
                            + "Boolean and Date are sent, and the others are left out and logged at WARN level. Applies only when "
                            + "transferExchange is enabled.")
    private boolean allowSerializedHeaders;
    @UriParam(label = "advanced,security",
              description = "Sets an ObjectInputFilter pattern (jdk.serialFilter syntax) applied as a defense-in-depth"
                            + " check on the class of the body returned by jakarta.jms.ObjectMessage.getObject()."
                            + " The pattern is evaluated after the JMS provider has deserialized the payload, so this option"
                            + " alone does not prevent gadget-chain execution that happens inside the provider's ObjectInputStream;"
                            + " to block such attacks, also configure the JMS provider's own deserialization filter and/or"
                            + " the JVM-wide -Djdk.serialFilter. When this option is not set and no JVM-wide filter is configured,"
                            + " a conservative default filter denying java.net.** and otherwise allowing java.**, javax.**"
                            + " and org.apache.camel.** is applied.")
    private String deserializationFilter;
    @UriParam(label = "advanced", security = "insecure:serialization",
              description = "Whether to enable sending and receiving JMS ObjectMessage."
                            + " By default this is disabled because Java object serialization is a known source of security"
                            + " vulnerabilities. Enable this option only if you trust the source of the messages and need"
                            + " to send or receive Java serialized objects via JMS. When disabled, Camel will refuse to"
                            + " create or read JMS ObjectMessage instances. Options that rely on ObjectMessage internally"
                            + " (such as transferExchange and transferException) require this option to be enabled.")
    private boolean objectMessageEnabled;
    @UriParam(label = "advanced", security = "insecure:serialization",
              description = "Whether the consumer of request/reply (InOut) sends the exception of a failed exchange back as the "
                            + "reply, in a jakarta.jms.ObjectMessage, and the producer rethrows it; the exception may be wrapped, "
                            + "such as in org.apache.camel.RuntimeCamelException. This allows you to use Camel JMS as a bridge in "
                            + "your routing, for example with persistent queues for robust routing. Takes precedence over "
                            + "transferExchange. Must be enabled on both the producer and the consumer, requires "
                            + "objectMessageEnabled, and the exception must be serializable. Use it with caution: Java "
                            + "serialization couples the producers and the consumers to compatible classes.")
    private boolean transferException;
    @UriParam(description = "Whether the consumers and producers create (and close) a JMS connection when they start, so that "
                            + "Camel fails to start, with an exception, when the JMS broker cannot be reached, instead of starting "
                            + "with failed connections.")
    private boolean testConnectionOnStartup;
    @UriParam(label = "advanced",
              description = "Whether to start up the JmsConsumer message listener asynchronously, when starting a "
                            + "route. For example, if a JmsConsumer cannot get a connection to a remote JMS broker, "
                            + "then it may block while retrying and/or failover. This will cause Camel to block while "
                            + "starting routes. By setting this option to true, you will let routes start up, while "
                            + "the JmsConsumer connects to the JMS broker using a dedicated thread in asynchronous "
                            + "mode. If this option is used, then beware that if the connection could not be "
                            + "established, then an exception is logged at WARN level, and the consumer will not be "
                            + "able to receive messages; You can then restart the route to retry.")
    private boolean asyncStartListener;
    @UriParam(label = "advanced",
              description = "Whether to stop the JmsConsumer message listener asynchronously, when stopping a route.")
    private boolean asyncStopListener;
    // if the message is a JmsMessage and mapJmsMessage=false, force the
    // producer to send the jakarta.jms.Message body to the next JMS destination
    @UriParam(label = "producer,advanced",
              description = "When using mapJmsMessage=false Camel will create a new JMS message to send to a new JMS destination"
                            + " if you touch the headers (get or set) during the route. Set this option to true to force Camel to send"
                            + " the original JMS message that was received.")
    private boolean forceSendOriginalMessage;
    // to force disabling time to live (works in both in-only or in-out mode)
    @UriParam(label = "producer,advanced",
              description = "Whether to send the messages without a time to live, so they do not expire, also when timeToLive is "
                            + "set. By default request/reply over JMS sends the request with requestTimeout as time to live, which "
                            + "requires the clocks of the sending and the receiving systems to be in sync; enable this option to "
                            + "avoid that.")
    private boolean disableTimeToLive;
    @UriParam(label = "producer",
              description = "The kind of reply queue of request/reply over JMS: Temporary (a temporary queue of the producer, the"
                            + " default without replyTo, and not allowed with replyTo), Shared (the replyTo queue, which others may"
                            + " use as well, so the reply consumer selects its replies with a JMS message selector; the default "
                            + "with replyTo, and slower than the others) or Exclusive (the replyTo queue, which only this producer "
                            + "uses, so no selector is needed). See the documentation about the implications in a clustered "
                            + "environment.")
    private ReplyToType replyToType;
    @UriParam(label = "consumer",
              description = "Whether the JmsConsumer processes the Exchange asynchronously. If enabled, then the "
                            + "JmsConsumer may pick up the next message from the JMS queue, while the previous "
                            + "message is being processed asynchronously (by the Asynchronous Routing Engine). This "
                            + "means that messages may be processed not 100% strictly in order. If disabled (as "
                            + "default), then the Exchange is fully processed before the JmsConsumer will pick up the "
                            + "next message from the JMS queue. Note if transacted has been enabled, then "
                            + "asyncConsumer=true does not run asynchronously, as transaction must be executed "
                            + "synchronously.")
    private boolean asyncConsumer;
    // the cacheLevelName of reply manager
    @UriParam(label = "producer,advanced", enums = "CACHE_AUTO,CACHE_CONNECTION,CACHE_CONSUMER,CACHE_NONE,CACHE_SESSION",
              description = "The cache level of the DefaultMessageListenerContainer of the reply consumer of request/reply over "
                            + "JMS. By default Camel uses CACHE_CONSUMER for a temporary or Exclusive reply queue, and for a Shared"
                            + " reply queue with replyToDestinationSelectorName, and CACHE_SESSION for a Shared reply queue without"
                            + " it (whose message selector changes with the requests). Some JMS brokers, such as IBM WebSphere, may"
                            + " require CACHE_NONE, which is not allowed with temporary reply queues.")
    private String replyToCacheLevelName;
    @UriParam(defaultValue = "true", label = "producer,advanced",
              description = "Whether to allow sending messages without a body. If this option is false and the "
                            + "message body is null, then a JMSException is thrown.")
    private boolean allowNullBody = true;
    @UriParam(label = "advanced",
              description = "The MessageListenerContainerFactory that creates the "
                            + "org.springframework.jms.listener.AbstractMessageListenerContainer of the consumer (and of the reply "
                            + "consumer when replyToConsumerType is Custom). Setting it sets consumerType to Custom.")
    private MessageListenerContainerFactory messageListenerContainerFactory;
    @UriParam(label = "producer,advanced",
              description = "Whether the producer sets the JMSMessageID header to the JMSMessageID that the JMS provider assigned"
                            + " to the message sent. Only for messages sent as InOnly (fire and forget).")
    private boolean includeSentJMSMessageID;
    @UriParam(label = "consumer,advanced",
              description = "Specifies what default TaskExecutor type to use in the "
                            + "DefaultMessageListenerContainer, for both consumer endpoints and the ReplyTo consumer "
                            + "of producer endpoints. Possible values: SimpleAsync (uses Spring's "
                            + "SimpleAsyncTaskExecutor) or ThreadPool (uses Spring's ThreadPoolTaskExecutor with "
                            + "optimal values - cached threadpool-like). If not set, it defaults to the previous "
                            + "behavior, which uses a cached thread pool for consumer endpoints and SimpleAsync for "
                            + "reply consumers. The use of ThreadPool is recommended to reduce thread trash in "
                            + "elastic configurations with dynamically increasing and decreasing concurrent "
                            + "consumers.")
    private DefaultTaskExecutorType defaultTaskExecutorType;
    @UriParam(label = "advanced",
              description = "Whether the JMSX headers defined by the JMS specification that the JMS provider sets (JMSXUserID, "
                            + "JMSXAppID, JMSXDeliveryCount, JMSXProducerTXID, JMSXConsumerTXID, JMSXRcvTimestamp and JMSXState) "
                            + "are also sent as JMS properties when sending a message; by default they are left out. Not used with "
                            + "a custom headerFilterStrategy.")
    private boolean includeAllJMSXProperties;
    @UriParam(label = "advanced",
              description = "A MessageCreatedStrategy that Camel invokes each time it creates a jakarta.jms.Message to send, so "
                            + "the message can be customized.")
    private MessageCreatedStrategy messageCreatedStrategy;
    @UriParam(label = "producer,advanced",
              description = "The name of the JMS property that request/reply over JMS (InOut) correlates the request and the "
                            + "reply with, instead of JMSCorrelationID. The producer generates its value, unless the message has a "
                            + "header with that name, and the reply must carry it. JMSCorrelationID is then not used, nor set by "
                            + "Camel.")
    private String correlationProperty;
    @UriParam(label = "producer,advanced",
              description = "The name of the JMS property of the reply that holds the correlation id, for a Shared reply queue "
                            + "without replyToDestinationSelectorName: the JMS message selector of the reply consumer then matches "
                            + "this property instead of JMSCorrelationID. In contrast, correlationProperty names the property of "
                            + "the request, and does not change the selector.")
    private String replyCorrelationProperty;
    @UriParam(label = "producer,advanced",
              description = "This option is used to allow additional headers which may have values that are invalid according to JMS specification."
                            + " For example, some message systems, such as WMQ, do this with header names using prefix JMS_IBM_MQMD_ containing values with byte array or other invalid types."
                            + " You can specify multiple header names separated by comma, and use * as suffix for wildcard matching.")
    private String allowAdditionalHeaders;
    @UriParam(label = "producer",
              description = "Whether the java.util.Date headers are sent as JMS string properties in the ISO 8601 format (in "
                            + "UTC), instead of the format of Date.toString().")
    private boolean formatDateHeadersToIso8601;
    @UriParam(label = "advanced",
              description = "Whether to use the large message streaming of Apache ActiveMQ Artemis: the producer streams the body"
                            + " into a BytesMessage (instead of a StreamMessage) with the JMS_AMQ_InputStream property, and the "
                            + "consumer streams a large BytesMessage into a stream cache with the JMS_AMQ_SaveStream property, "
                            + "instead of reading the whole body into memory. Only enable it with Apache ActiveMQ Artemis.")
    private boolean artemisStreamingEnabled;
    @UriParam(label = "consumer",
              description = "The consumer priority of the consumer on an Apache ActiveMQ Artemis broker, which Camel adds to the "
                            + "destination name as the consumer-priority parameter (0, the default, adds none). The broker delivers"
                            + " the messages to the consumers of the highest priority (round-robin between those of the same "
                            + "priority), and to consumers of a lower priority only when those have no credit or do not accept the "
                            + "message, for example because of their selector.")
    private int artemisConsumerPriority;

    // JMS 2.0 API
    @UriParam(label = "consumer",
              description = "The name of the shared or durable topic subscription to create. It must be unique within the JMS "
                            + "client id of the connection. Defaults to the class name of the message listener "
                            + "(org.apache.camel.component.jms.EndpointMessageListener). A subscription that is not shared allows "
                            + "only one concurrent consumer.")
    private String subscriptionName;
    @UriParam(label = "consumer",
              description = "Whether the topic subscription is durable, so the JMS broker keeps its messages while the consumer "
                            + "is not connected. Its name is set with subscriptionName. Only for topics: Spring JMS switches the "
                            + "listener container to the publish-subscribe domain when it is enabled. A durable subscription that "
                            + "is not shared also requires the clientId option.")
    private boolean subscriptionDurable;
    @UriParam(label = "consumer",
              description = "Whether the topic subscription is shared (JMS 2.0), so its consumers (the concurrent consumers, and "
                            + "those of other connections that use the same subscriptionName) share its messages, instead of each "
                            + "receiving every message. Can be combined with subscriptionDurable. Only for topics: Spring JMS "
                            + "switches the listener container to the publish-subscribe domain when it is enabled. Requires a JMS "
                            + "2.0 message broker.")
    private boolean subscriptionShared;
    @UriParam(label = "producer,advanced", description = "Sets whether StreamMessage type is enabled or not. "
                                                         + "Message payloads of streaming kind such as files, "
                                                         + "InputStream, and others, will either be sent as "
                                                         + "BytesMessage or StreamMessage. This option controls which "
                                                         + "kind will be used. By default, BytesMessage is used which "
                                                         + "enforces the entire message payload to be read into "
                                                         + "memory. By enabling this option, the message payload is "
                                                         + "read into memory in chunks, and each chunk is then "
                                                         + "written to the StreamMessage until no more data.")
    private boolean streamMessageTypeEnabled;
    @UriParam(defaultValue = "-1", label = "producer",
              description = "The delivery delay in milliseconds of the messages sent: the JMS broker delivers a message no "
                            + "earlier than this delay after it was sent. The default -1 sets none. Requires a JMS 2.0 message "
                            + "broker.")
    private long deliveryDelay = -1;
    @UriParam(label = "advanced", defaultValue = "100",
              description = "The maximum number of messages that browsing the queue of the endpoint (with a JMS QueueBrowser) "
                            + "reads into memory and returns. Use 0 for unlimited.")
    private int browseLimit = 100;
    @UriParam(defaultValue = "false", label = "advanced",
              description = "Whether to process strictly synchronously: the consumer processes each message in the thread that "
                            + "received it (also when asyncConsumer is enabled), and the producer blocks the calling thread until "
                            + "request/reply over JMS has received its reply.")
    private boolean synchronous;

    public JmsConfiguration() {
    }

    public JmsConfiguration(ConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    /**
     * Returns a copy of this configuration
     */
    public JmsConfiguration copy() {
        try {
            return (JmsConfiguration) clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

    public static class CamelJmsTemplate extends JmsTemplate {
        private final JmsConfiguration config;

        public CamelJmsTemplate(JmsConfiguration config, ConnectionFactory connectionFactory) {
            super(connectionFactory);
            this.config = config;
        }

        public void send(
                final String destinationName,
                final MessageCreator messageCreator,
                final MessageSentCallback callback)
                throws JmsException {
            execute(session -> {
                Destination destination = resolveDestinationName(session, destinationName);
                return doSendToDestination(destination, messageCreator, callback, session);
            }, false);
        }

        public void send(
                final Destination destination,
                final MessageCreator messageCreator,
                final MessageSentCallback callback)
                throws JmsException {
            execute(session -> doSendToDestination(destination, messageCreator, callback, session), false);
        }

        @Override
        public void send(
                final String destinationName,
                final MessageCreator messageCreator)
                throws JmsException {
            execute(session -> {
                Destination destination = resolveDestinationName(session, destinationName);
                return doSendToDestination(destination, messageCreator, null, session);
            }, false);
        }

        @Override
        public void send(
                final Destination destination,
                final MessageCreator messageCreator)
                throws JmsException {
            execute(session -> doSendToDestination(destination, messageCreator, null, session), false);
        }

        private Object doSendToDestination(
                final Destination destination,
                final MessageCreator messageCreator,
                final MessageSentCallback callback,
                final Session session)
                throws JMSException {

            Assert.notNull(messageCreator, "MessageCreator must not be null");
            MessageProducer producer = createProducer(session, destination);
            Message message;
            try {
                message = messageCreator.createMessage(session);
                doSend(producer, message);
                if (message != null && callback != null) {
                    callback.sent(session, message, destination);
                }

                commitIfNecessary(session);

            } finally {
                JmsUtils.closeMessageProducer(producer);
            }
            return null;
        }

        protected void commitIfNecessary(Session session) throws JMSException {
            // Check commit - avoid commit call within a JTA transaction.
            if (session.getTransacted() && isSessionLocallyTransacted(session)) {
                // Transacted session created by this template -> commit.
                JmsUtils.commitIfNecessary(session);
            }
        }

        /**
         * Receives a message from the default destination, and applies the function to it before the message is
         * acknowledged (or the session committed) and before the consumer and the session are closed.
         * <p/>
         * {@link #receiveSelected(String)} returns the message after the consumer and the session are closed, when a
         * JMS client may no longer read it: the Apache Artemis client streams the body of a large message through the
         * consumer. If the function fails, the message is not acknowledged: a locally transacted session is rolled
         * back, and a client acknowledge session is recovered, so the message is delivered again.
         *
         * @param  messageSelector the message selector, or <tt>null</tt> for none
         * @param  function        the function to apply to the received message
         * @return                 the result of the function, or <tt>null</tt> if no message was received within the
         *                         receive timeout
         */
        public <T> T receiveSelectedAndApply(final String messageSelector, final Function<Message, T> function)
                throws JmsException {
            return execute(session -> {
                Destination destination = getDefaultDestination();
                if (destination == null) {
                    String destinationName = getDefaultDestinationName();
                    if (destinationName == null) {
                        throw new IllegalStateException(
                                "No 'defaultDestination' or 'defaultDestinationName' specified. Check configuration of JmsTemplate.");
                    }
                    destination = resolveDestinationName(session, destinationName);
                }
                return doReceiveAndApply(session, createConsumer(session, destination, messageSelector), function);
            }, true);
        }

        private <T> T doReceiveAndApply(Session session, MessageConsumer consumer, Function<Message, T> function)
                throws JMSException {
            try {
                // use the transaction timeout (if available), as JmsTemplate does
                long timeout = getReceiveTimeout();
                ConnectionFactory connectionFactory = getConnectionFactory();
                JmsResourceHolder resourceHolder = null;
                if (connectionFactory != null) {
                    resourceHolder = (JmsResourceHolder) TransactionSynchronizationManager.getResource(connectionFactory);
                }
                if (resourceHolder != null && resourceHolder.hasTimeout()) {
                    timeout = Math.min(timeout, resourceHolder.getTimeToLiveInMillis());
                }
                Message message = receiveFromConsumer(consumer, timeout);
                T answer;
                try {
                    answer = message != null ? function.apply(message) : null;
                } catch (RuntimeException | Error e) {
                    rollbackOnException(session, e);
                    throw e;
                }
                if (session.getTransacted()) {
                    commitIfNecessary(session);
                } else if (message != null && isClientAcknowledge(session)) {
                    message.acknowledge();
                }
                return answer;
            } finally {
                JmsUtils.closeMessageConsumer(consumer);
            }
        }

        /**
         * Rolls back a locally transacted session, or recovers a client acknowledge session, when the function failed,
         * as Spring's message listener container does. A pooled or cached session is not closed after the receive, so
         * the message would otherwise stay unacknowledged on it, and the next acknowledge on that session would
         * acknowledge it too. A failure of the rollback is added to the cause as a suppressed exception.
         */
        private void rollbackOnException(Session session, Throwable cause) {
            try {
                if (session.getTransacted()) {
                    // a session bound to a transaction manager is rolled back by the transaction manager
                    if (isSessionLocallyTransacted(session)) {
                        JmsUtils.rollbackIfNecessary(session);
                    }
                } else if (isClientAcknowledge(session)) {
                    session.recover();
                }
            } catch (JMSException | RuntimeException e) {
                cause.addSuppressed(e);
            }
        }

        /**
         * Override so we can support preserving the Qos settings that have been set on the message.
         */
        @Override
        protected void doSend(MessageProducer producer, Message message) throws JMSException {
            if (config.isPreserveMessageQos()) {
                long ttl = message.getJMSExpiration();
                if (ttl != 0) {
                    ttl = ttl - System.currentTimeMillis();
                    // The Message had expired, so set the ttl as small as possible
                    if (ttl <= 0) {
                        ttl = 1;
                    }
                } else {
                    // the message has no expiration, so use the time to live of the endpoint (timeToLive, or the
                    // requestTimeout for request/reply), which is 0 (never expires) when none is configured
                    ttl = this.getTimeToLive();
                }

                int priority = message.getJMSPriority();
                if (priority < 0 || priority > 9) {
                    // use priority from endpoint if not provided on a message with a valid range
                    priority = this.getPriority();
                }

                // If a delivery mode was set as a JMS header, then we have used a temporary
                // property to store it - CamelJMSDeliveryMode. Otherwise, we could not keep
                // track of whether it was set or not as getJMSDeliveryMode() will default return 1 regardless
                // if it was set or not, so we can never tell if end user provided it in a header
                int deliveryMode;
                if (JmsMessageHelper.hasProperty(message, JmsConstants.JMS_DELIVERY_MODE)) {
                    deliveryMode = message.getIntProperty(JmsConstants.JMS_DELIVERY_MODE);
                    // remove the temporary property
                    JmsMessageHelper.removeJmsProperty(message, JmsConstants.JMS_DELIVERY_MODE);
                } else {
                    // use the existing delivery mode from the message
                    deliveryMode = message.getJMSDeliveryMode();
                }

                // need to log just before so the message is 100% correct when logged
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Sending JMS message to: {} with message: {}", producer.getDestination(), message);
                }
                if (getDeliveryDelay() >= 0) {
                    producer.setDeliveryDelay(getDeliveryDelay());
                }
                producer.send(message, deliveryMode, priority, ttl);
            } else {
                // need to log just before so the message is 100% correct when logged
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Sending JMS message to: {} with message: {}", producer.getDestination(), message);
                }
                super.doSend(producer, message);
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Sent JMS message to: {} with message: {}", producer.getDestination(), message);
                }
            }
        }
    }

    /**
     * Creates a {@link JmsOperations} object used for request/response using a request timeout value
     */
    public JmsOperations createInOutTemplate(
            JmsEndpoint endpoint, boolean pubSubDomain, String destination, long requestTimeout) {
        JmsOperations answer = createInOnlyTemplate(endpoint, pubSubDomain, destination);
        if (answer instanceof JmsTemplate jmsTemplate && requestTimeout > 0) {
            jmsTemplate.setExplicitQosEnabled(true);

            // prefer to use timeToLive over requestTimeout if both specified
            long ttl = timeToLive > 0 ? timeToLive : requestTimeout;
            if (!isDisableTimeToLive()) {
                // only use TTL if not disabled
                jmsTemplate.setTimeToLive(ttl);
            }

            jmsTemplate.setSessionTransacted(transactedInOut);
            if (transactedInOut) {
                jmsTemplate.setSessionAcknowledgeMode(Session.SESSION_TRANSACTED);
            } else {
                if (acknowledgementMode >= 0) {
                    jmsTemplate.setSessionAcknowledgeMode(acknowledgementMode);
                } else if (acknowledgementModeName != null) {
                    jmsTemplate.setSessionAcknowledgeModeName(acknowledgementModeName);
                } else {
                    // default to AUTO
                    jmsTemplate.setSessionAcknowledgeMode(Session.AUTO_ACKNOWLEDGE);
                }
            }
        }
        return answer;
    }

    /**
     * Creates a {@link JmsOperations} object used for one way messaging
     */
    public JmsOperations createInOnlyTemplate(JmsEndpoint endpoint, boolean pubSubDomain, String destination) {
        if (jmsOperations != null) {
            return jmsOperations;
        }

        ConnectionFactory factory = getOrCreateTemplateConnectionFactory();
        JmsTemplate template = createCamelJmsTemplate(factory);

        template.setPubSubDomain(pubSubDomain);
        if (destinationResolver != null) {
            template.setDestinationResolver(destinationResolver);
            if (endpoint instanceof DestinationEndpoint) {
                LOG.debug(
                        "You are overloading the destinationResolver property on a DestinationEndpoint; are you sure you want to do that?");
            }
        } else if (endpoint instanceof DestinationEndpoint destinationEndpoint) {
            template.setDestinationResolver(createDestinationResolver(destinationEndpoint));
        }
        template.setDefaultDestinationName(destination);

        template.setExplicitQosEnabled(isExplicitQosEnabled());

        // Have to use one or the other. Doesn't make sense to use both
        if (deliveryMode != null) {
            template.setDeliveryMode(deliveryMode);
        } else {
            template.setDeliveryPersistent(deliveryPersistent);
        }

        if (messageConverter != null) {
            template.setMessageConverter(messageConverter);
        }
        template.setMessageIdEnabled(messageIdEnabled);
        template.setMessageTimestampEnabled(messageTimestampEnabled);
        if (priority >= 0) {
            template.setPriority(priority);
        }
        template.setPubSubNoLocal(pubSubNoLocal);
        // only set TTL if we have a positive value, and it has not been disabled
        if (timeToLive >= 0 && !isDisableTimeToLive()) {
            template.setTimeToLive(timeToLive);
        }

        template.setSessionTransacted(transacted);
        if (transacted) {
            template.setSessionAcknowledgeMode(Session.SESSION_TRANSACTED);
        } else {
            // This is here for completeness, but the template should not get
            // used for receiving messages.
            if (acknowledgementMode >= 0) {
                template.setSessionAcknowledgeMode(acknowledgementMode);
            } else if (acknowledgementModeName != null) {
                template.setSessionAcknowledgeModeName(acknowledgementModeName);
            }
        }

        template.setDeliveryDelay(deliveryDelay);

        return template;
    }

    protected CamelJmsTemplate createCamelJmsTemplate(ConnectionFactory connectionFactory) {
        return new CamelJmsTemplate(this, connectionFactory);
    }

    public AbstractMessageListenerContainer createMessageListenerContainer(JmsEndpoint endpoint) {
        AbstractMessageListenerContainer container = chooseMessageListenerContainerImplementation(endpoint);
        configureMessageListenerContainer(container, endpoint);
        return container;
    }

    @Deprecated
    public AbstractMessageListenerContainer chooseMessageListenerContainerImplementation(JmsEndpoint endpoint) {
        return chooseMessageListenerContainerImplementation(endpoint, consumerType);
    }

    public AbstractMessageListenerContainer chooseMessageListenerContainerImplementation(
            JmsEndpoint endpoint, ConsumerType type) {
        switch (type) {
            case Simple:
                return new SimpleJmsMessageListenerContainer(endpoint);
            case Default:
                return new DefaultJmsMessageListenerContainer(endpoint);
            case Custom:
                return getCustomMessageListenerContainer(endpoint);
            default:
                throw new IllegalArgumentException("Unknown consumer type: " + type);
        }
    }

    private AbstractMessageListenerContainer getCustomMessageListenerContainer(JmsEndpoint endpoint) {
        if (messageListenerContainerFactory != null) {
            return messageListenerContainerFactory.createMessageListenerContainer(endpoint);
        }
        return null;
    }

    // Properties
    // -------------------------------------------------------------------------

    public ConsumerType getConsumerType() {
        return consumerType;
    }

    /**
     * The consumer type to use, which can be one of: Simple, Default, or Custom. The consumer type determines which
     * Spring JMS listener to use. Default will use org.springframework.jms.listener.DefaultMessageListenerContainer,
     * Simple will use org.springframework.jms.listener.SimpleMessageListenerContainer. When Custom is specified, the
     * MessageListenerContainerFactory defined by the messageListenerContainerFactory option will determine what
     * org.springframework.jms.listener.AbstractMessageListenerContainer to use.
     */
    public void setConsumerType(ConsumerType consumerType) {
        this.consumerType = consumerType;
    }

    public ConsumerType getReplyToConsumerType() {
        return replyToConsumerType;
    }

    /**
     * The consumer type of the reply consumer (when doing request/reply), which can be one of: Simple, Default, or
     * Custom. The consumer type determines which Spring JMS listener to use. Default will use
     * org.springframework.jms.listener.DefaultMessageListenerContainer. Simple will use
     * org.springframework.jms.listener.SimpleMessageListenerContainer. When Custom is specified, the
     * MessageListenerContainerFactory defined by the messageListenerContainerFactory option will determine what
     * org.springframework.jms.listener.AbstractMessageListenerContainer to use.
     */
    public void setReplyToConsumerType(ConsumerType replyToConsumerType) {
        this.replyToConsumerType = replyToConsumerType;
    }

    public ConnectionFactory getConnectionFactory() {
        return connectionFactory;
    }

    public ConnectionFactory getOrCreateConnectionFactory() {
        if (connectionFactory == null) {
            connectionFactory = createConnectionFactory();
        }
        return connectionFactory;
    }

    /**
     * The jakarta.jms.ConnectionFactory that the consumers and producers create their JMS connections with. When none
     * is configured, the component uses the single ConnectionFactory found in the registry (see
     * allowAutoWiredConnectionFactory).
     */
    public void setConnectionFactory(ConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    public String getUsername() {
        return username;
    }

    /**
     * Username to use with the ConnectionFactory. You can also configure username/password directly on the
     * ConnectionFactory. Cannot be used when the connectionFactory that you set, or that is autowired, is a Spring
     * SingleConnectionFactory or CachingConnectionFactory: set the credentials on its target connection factory
     * instead.
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    /**
     * Password to use with the ConnectionFactory. You can also configure username/password directly on the
     * ConnectionFactory. See username for the connection factories that do not support it.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public ConnectionFactory getListenerConnectionFactory() {
        return listenerConnectionFactory;
    }

    public ConnectionFactory getOrCreateListenerConnectionFactory() {
        if (listenerConnectionFactory == null) {
            listenerConnectionFactory = createListenerConnectionFactory();
        }
        return listenerConnectionFactory;
    }

    /**
     * Sets the connection factory to be used for consuming messages
     */
    public void setListenerConnectionFactory(ConnectionFactory listenerConnectionFactory) {
        this.listenerConnectionFactory = listenerConnectionFactory;
    }

    public ConnectionFactory getTemplateConnectionFactory() {
        return templateConnectionFactory;
    }

    public ConnectionFactory getOrCreateTemplateConnectionFactory() {
        if (templateConnectionFactory == null) {
            templateConnectionFactory = createTemplateConnectionFactory();
        }
        return templateConnectionFactory;
    }

    /**
     * Sets the connection factory to be used for sending messages via the {@link JmsTemplate} via
     * {@link #createInOnlyTemplate(JmsEndpoint, boolean, String)}
     */
    public void setTemplateConnectionFactory(ConnectionFactory templateConnectionFactory) {
        this.templateConnectionFactory = templateConnectionFactory;
    }

    public boolean isAutoStartup() {
        return autoStartup;
    }

    /**
     * Whether the consumer starts its listener container, and so receives messages, when the consumer starts. When
     * disabled, the listener container is started when the consumer is resumed.
     */
    public void setAutoStartup(boolean autoStartup) {
        this.autoStartup = autoStartup;
    }

    public boolean isAcceptMessagesWhileStopping() {
        return acceptMessagesWhileStopping;
    }

    /**
     * Specifies whether the consumer accepts messages while it is stopping. You may consider enabling this option if
     * you start and stop JMS routes at runtime, while there are still messages enqueued in the queue. If this option is
     * false, and you stop the JMS route, then messages may be rejected. In this case, the JMS broker would have to
     * attempt redeliveries, which yet again may be rejected, and eventually the message may be moved to a dead letter
     * queue on the JMS broker. To avoid this, it's recommended to enable this option. A SimpleMessageListenerContainer
     * without a thread pool always accepts them.
     */
    public void setAcceptMessagesWhileStopping(boolean acceptMessagesWhileStopping) {
        this.acceptMessagesWhileStopping = acceptMessagesWhileStopping;
    }

    public boolean isAllowReplyManagerQuickStop() {
        return allowReplyManagerQuickStop;
    }

    /**
     * Whether the DefaultMessageListenerContainer of the reply consumer of request/reply over JMS stops receiving right
     * away when the CamelContext is stopping and acceptMessagesWhileStopping is disabled, as the regular JMS consumers
     * do. Disabled by default, so the reply consumer keeps receiving replies while the CamelContext is stopping.
     */
    public void setAllowReplyManagerQuickStop(boolean allowReplyManagerQuickStop) {
        this.allowReplyManagerQuickStop = allowReplyManagerQuickStop;
    }

    public String getClientId() {
        return clientId;
    }

    /**
     * Sets the JMS client ID to use. Note that this value, if specified, must be unique and can only be used by a
     * single JMS connection instance. It is typically only required for durable topic subscriptions with JMS 1.1.
     */
    public void setClientId(String consumerClientId) {
        this.clientId = consumerClientId;
    }

    public String getDurableSubscriptionName() {
        return durableSubscriptionName;
    }

    /**
     * The name of a durable topic subscription. Setting it makes the subscription durable, as subscriptionDurable
     * together with subscriptionName does (subscriptionName takes precedence for the name). A durable subscription that
     * is not shared also requires the clientId option.
     */
    public void setDurableSubscriptionName(String durableSubscriptionName) {
        this.durableSubscriptionName = durableSubscriptionName;
    }

    public ExceptionListener getExceptionListener() {
        return exceptionListener;
    }

    /**
     * A jakarta.jms.ExceptionListener that the listener container of the consumer (and of the reply consumer of
     * request/reply) notifies of the JMSExceptions it gets, such as when it cannot connect to the JMS broker.
     */
    public void setExceptionListener(ExceptionListener exceptionListener) {
        this.exceptionListener = exceptionListener;
    }

    /**
     * A Spring org.springframework.util.ErrorHandler that the listener container invokes for the uncaught exceptions
     * thrown while processing a message, such as a failed exchange that the route did not handle. When not set, Camel
     * logs these exceptions at the level of errorHandlerLoggingLevel, with a stack trace unless
     * errorHandlerLogStackTrace is disabled.
     */
    public void setErrorHandler(ErrorHandler errorHandler) {
        this.errorHandler = errorHandler;
    }

    public ErrorHandler getErrorHandler() {
        return errorHandler;
    }

    public LoggingLevel getErrorHandlerLoggingLevel() {
        return errorHandlerLoggingLevel;
    }

    /**
     * The logging level at which the default errorHandler (used when no errorHandler is set) logs the uncaught
     * exceptions thrown while processing a message.
     */
    public void setErrorHandlerLoggingLevel(LoggingLevel errorHandlerLoggingLevel) {
        this.errorHandlerLoggingLevel = errorHandlerLoggingLevel;
    }

    public boolean isErrorHandlerLogStackTrace() {
        return errorHandlerLogStackTrace;
    }

    /**
     * Whether the default errorHandler (used when no errorHandler is set) logs the stack trace of the uncaught
     * exceptions thrown while processing a message.
     */
    public void setErrorHandlerLogStackTrace(boolean errorHandlerLogStackTrace) {
        this.errorHandlerLogStackTrace = errorHandlerLogStackTrace;
    }

    public String getAcknowledgementModeName() {
        return acknowledgementModeName;
    }

    /**
     * The JMS acknowledgement mode of the sessions of the consumer: AUTO_ACKNOWLEDGE, CLIENT_ACKNOWLEDGE,
     * DUPS_OK_ACKNOWLEDGE or SESSION_TRANSACTED. Not used when transacted is enabled, as the sessions are then
     * transacted. With the DefaultMessageListenerContainer, AUTO_ACKNOWLEDGE acknowledges a message when it is
     * received, before the route processes it, so a failed message is not redelivered. CLIENT_ACKNOWLEDGE acknowledges
     * it after it has been processed successfully, and transacted also redelivers it when the processing fails.
     */
    public void setAcknowledgementModeName(String consumerAcknowledgementMode) {
        this.acknowledgementModeName = consumerAcknowledgementMode;
        this.acknowledgementMode = -1;
    }

    public boolean isExposeListenerSession() {
        return exposeListenerSession;
    }

    /**
     * Whether the listener container exposes the JMS session of the consumer to the Spring JmsTemplate calls on the
     * same thread, so a producer in the route that uses the same connection factory reuses that session (and its local
     * transaction). Disable it to use a new session of the same connection instead, which some JMS providers need. A
     * session of a transaction manager is always exposed.
     */
    public void setExposeListenerSession(boolean exposeListenerSession) {
        this.exposeListenerSession = exposeListenerSession;
    }

    public TaskExecutor getTaskExecutor() {
        return taskExecutor;
    }

    /**
     * A custom Spring TaskExecutor that the listener container of the consumer (and of the reply consumer of
     * request/reply) runs its consumers with. When not set, see defaultTaskExecutorType. Without it, a
     * SimpleMessageListenerContainer runs the route on the thread of the JMS session; with a thread pool, a message can
     * be acknowledged or committed before the route is done.
     */
    public void setTaskExecutor(TaskExecutor taskExecutor) {
        this.taskExecutor = taskExecutor;
    }

    public boolean isPubSubNoLocal() {
        return pubSubNoLocal;
    }

    /**
     * Specifies whether to inhibit the delivery of messages published by its own connection.
     */
    public void setPubSubNoLocal(boolean pubSubNoLocal) {
        this.pubSubNoLocal = pubSubNoLocal;
    }

    public int getConcurrentConsumers() {
        return concurrentConsumers;
    }

    /**
     * The number of concurrent consumers that consume from the destination: the minimum number with the
     * DefaultMessageListenerContainer, which scales up to maxConcurrentConsumers. The SimpleMessageListenerContainer
     * uses a fixed number, which is maxConcurrentConsumers when that is set. Not used by the reply consumer of
     * request/reply over JMS (see replyToConcurrentConsumers). On a topic, each consumer has its own subscription and
     * receives every message, unless subscriptionShared is enabled.
     */
    public void setConcurrentConsumers(int concurrentConsumers) {
        this.concurrentConsumers = concurrentConsumers;
    }

    public int getReplyToConcurrentConsumers() {
        return replyToConcurrentConsumers;
    }

    /**
     * The number of concurrent consumers of the reply consumer of request/reply over JMS: the minimum number with the
     * DefaultMessageListenerContainer, which scales up to replyToMaxConcurrentConsumers.
     */
    public void setReplyToConcurrentConsumers(int replyToConcurrentConsumers) {
        this.replyToConcurrentConsumers = replyToConcurrentConsumers;
    }

    public int getMaxMessagesPerTask() {
        return maxMessagesPerTask;
    }

    /**
     * The maximum number of receive attempts (including those that time out without a message, see receiveTimeout) that
     * a consumer task of the DefaultMessageListenerContainer makes before it is released and scheduled again; also used
     * by the reply consumer of request/reply. With a range of concurrent consumers (maxConcurrentConsumers higher than
     * concurrentConsumers), a value such as 100 controls how fast the surplus consumers shrink when less work is
     * required. The default -1 leaves it to Spring JMS: unlimited, or 10 when the task executor prefers short-lived
     * tasks (such as with defaultTaskExecutorType ThreadPool).
     */
    public void setMaxMessagesPerTask(int maxMessagesPerTask) {
        this.maxMessagesPerTask = maxMessagesPerTask;
    }

    public int getIdleReceivesPerTaskLimit() {
        return idleReceivesPerTaskLimit;
    }

    /**
     * The number of consecutive receives without a message after which a consumer task of the
     * DefaultMessageListenerContainer is marked idle and released. Each receive waits up to receiveTimeout. Also used
     * by the reply consumer of request/reply. Unlike maxMessagesPerTask, which releases a task after a number of
     * receives whether they got a message or not, this option releases the task only once there are no more messages.
     * idleTaskExecutionLimit then decides after how many idle executions the consumer is shut down. On its own it
     * applies only to the surplus consumers above concurrentConsumers. For example, with receiveTimeout 1000 and
     * idleReceivesPerTaskLimit 60, a task is released after 60 seconds without messages. When not set, Spring JMS uses
     * 10 for the surplus consumers, unless the task executor prefers short-lived tasks.
     */
    public void setIdleReceivesPerTaskLimit(int idleReceivesPerTaskLimit) {
        this.idleReceivesPerTaskLimit = idleReceivesPerTaskLimit;
    }

    public int getCacheLevel() {
        return cacheLevel;
    }

    /**
     * The cache level of the JMS resources of the DefaultMessageListenerContainer of the consumer, by number: 0
     * (CACHE_NONE), 1 (CACHE_CONNECTION), 2 (CACHE_SESSION), 3 (CACHE_CONSUMER) or 4 (CACHE_AUTO). Takes precedence
     * over cacheLevelName, which describes the levels.
     */
    public void setCacheLevel(int cacheLevel) {
        this.cacheLevel = cacheLevel;
    }

    public String getCacheLevelName() {
        return cacheLevelName;
    }

    /**
     * The cache level of the JMS resources (connection, session and consumer) that the DefaultMessageListenerContainer
     * of the consumer keeps between receives: CACHE_NONE, CACHE_CONNECTION, CACHE_SESSION, CACHE_CONSUMER or
     * CACHE_AUTO. CACHE_AUTO uses CACHE_NONE when there is a transaction manager (including the JmsTransactionManager
     * that Camel creates when transacted is enabled), and CACHE_CONSUMER otherwise. Not used by the
     * SimpleMessageListenerContainer. See also cacheLevel.
     */
    public void setCacheLevelName(String cacheName) {
        this.cacheLevelName = cacheName;
    }

    public long getRecoveryInterval() {
        return recoveryInterval;
    }

    /**
     * The interval in milliseconds between the attempts of the DefaultMessageListenerContainer of the consumer (and of
     * the reply consumer of request/reply) to recover, such as to connect again after the connection to the JMS broker
     * failed.
     */
    public void setRecoveryInterval(long recoveryInterval) {
        this.recoveryInterval = recoveryInterval;
    }

    public long getReceiveTimeout() {
        return receiveTimeout;
    }

    /**
     * The time in milliseconds that a consumer of the DefaultMessageListenerContainer (also of the reply consumer of
     * request/reply) waits for a message in each receive call. 0 waits without a timeout, which prevents the consumer
     * from stopping cleanly. With a transaction manager it must be shorter than the transaction timeout. Not used by
     * the SimpleMessageListenerContainer.
     */
    public void setReceiveTimeout(long receiveTimeout) {
        this.receiveTimeout = receiveTimeout;
    }

    public PlatformTransactionManager getTransactionManager() {
        return transactionManager;
    }

    public PlatformTransactionManager getOrCreateTransactionManager() {
        if (transactionManager == null && isTransacted() && isLazyCreateTransactionManager()) {
            transactionManager = createTransactionManager();
        }
        return transactionManager;
    }

    /**
     * The Spring PlatformTransactionManager (such as a JmsTransactionManager or JtaTransactionManager) that the
     * DefaultMessageListenerContainer of the consumer runs the receive and the processing of each message in. When not
     * set and transacted is enabled, Camel creates a JmsTransactionManager (see lazyCreateTransactionManager).
     */
    public void setTransactionManager(PlatformTransactionManager transactionManager) {
        this.transactionManager = transactionManager;
    }

    public String getTransactionName() {
        return transactionName;
    }

    /**
     * The name of the transactions of the consumer. Defaults to the name of the consumer thread, which includes the
     * destination. Only used with a transaction manager and the DefaultMessageListenerContainer.
     */
    public void setTransactionName(String transactionName) {
        this.transactionName = transactionName;
    }

    public int getTransactionTimeout() {
        return transactionTimeout;
    }

    /**
     * The timeout in seconds of the transactions of the consumer. The default -1 uses the default timeout of the
     * transaction manager. Only used with a transaction manager and the DefaultMessageListenerContainer.
     */
    public void setTransactionTimeout(int transactionTimeout) {
        this.transactionTimeout = transactionTimeout;
    }

    public int getIdleTaskExecutionLimit() {
        return idleTaskExecutionLimit;
    }

    /**
     * The number of consecutive executions without a message after which a consumer task of the
     * DefaultMessageListenerContainer shuts down when the container scales dynamically (see maxConcurrentConsumers);
     * the concurrentConsumers consumers are kept. Also used by the reply consumer of request/reply. Raise it if the
     * consumers scale up and down too often.
     */
    public void setIdleTaskExecutionLimit(int idleTaskExecutionLimit) {
        this.idleTaskExecutionLimit = idleTaskExecutionLimit;
    }

    public int getIdleConsumerLimit() {
        return idleConsumerLimit;
    }

    /**
     * The maximum number of consumers of the DefaultMessageListenerContainer that may be idle at any time: a new
     * consumer is only scheduled when fewer consumers are idle. Raising it scales up faster. Also used by the reply
     * consumer of request/reply.
     */
    public void setIdleConsumerLimit(int idleConsumerLimit) {
        this.idleConsumerLimit = idleConsumerLimit;
    }

    public int getWaitForProvisionCorrelationToBeUpdatedCounter() {
        return waitForProvisionCorrelationToBeUpdatedCounter;
    }

    /**
     * The number of times to wait (each for waitForProvisionCorrelationToBeUpdatedThreadSleepingTime) for the
     * provisional correlation id to be updated to the JMSMessageID of the request, when a reply arrives before that,
     * with request/reply over JMS and useMessageIDAsCorrelationID enabled.
     */
    public void setWaitForProvisionCorrelationToBeUpdatedCounter(int counter) {
        this.waitForProvisionCorrelationToBeUpdatedCounter = counter;
    }

    public long getWaitForProvisionCorrelationToBeUpdatedThreadSleepingTime() {
        return waitForProvisionCorrelationToBeUpdatedThreadSleepingTime;
    }

    /**
     * The interval in milliseconds between the attempts of waitForProvisionCorrelationToBeUpdatedCounter.
     */
    public void setWaitForProvisionCorrelationToBeUpdatedThreadSleepingTime(long sleepingTime) {
        this.waitForProvisionCorrelationToBeUpdatedThreadSleepingTime = sleepingTime;
    }

    public long getWaitForTemporaryReplyToToBeUpdatedThreadSleepingTime() {
        return waitForTemporaryReplyToToBeUpdatedThreadSleepingTime;
    }

    /**
     * The interval in milliseconds between the attempts of waitForTemporaryReplyToToBeUpdatedCounter.
     */
    public void setWaitForTemporaryReplyToToBeUpdatedThreadSleepingTime(
            long waitForTemporaryReplyToToBeUpdatedThreadSleepingTime) {
        this.waitForTemporaryReplyToToBeUpdatedThreadSleepingTime = waitForTemporaryReplyToToBeUpdatedThreadSleepingTime;
    }

    public int getWaitForTemporaryReplyToToBeUpdatedCounter() {
        return waitForTemporaryReplyToToBeUpdatedCounter;
    }

    /**
     * The number of times to wait (each for waitForTemporaryReplyToToBeUpdatedThreadSleepingTime) for the reply queue
     * of request/reply over JMS (the temporary queue, or the replyTo queue) to be ready, before sending a request.
     */
    public void setWaitForTemporaryReplyToToBeUpdatedCounter(int waitForTemporaryReplyToToBeUpdatedCounter) {
        this.waitForTemporaryReplyToToBeUpdatedCounter = waitForTemporaryReplyToToBeUpdatedCounter;
    }

    public int getMaxConcurrentConsumers() {
        return maxConcurrentConsumers;
    }

    /**
     * The maximum number of concurrent consumers that consume from the destination: the DefaultMessageListenerContainer
     * scales between concurrentConsumers and this number (see also maxMessagesPerTask, idleTaskExecutionLimit and
     * idleConsumerLimit), and the SimpleMessageListenerContainer uses this fixed number of consumers. Must not be lower
     * than concurrentConsumers. Not used by the reply consumer of request/reply over JMS (see
     * replyToMaxConcurrentConsumers). On a topic, each consumer has its own subscription and receives every message,
     * unless subscriptionShared is enabled.
     */
    public void setMaxConcurrentConsumers(int maxConcurrentConsumers) {
        this.maxConcurrentConsumers = maxConcurrentConsumers;
    }

    public int getReplyToMaxConcurrentConsumers() {
        return replyToMaxConcurrentConsumers;
    }

    /**
     * The maximum number of concurrent consumers of the reply consumer of request/reply over JMS: the
     * DefaultMessageListenerContainer scales between replyToConcurrentConsumers and this number. Not used with
     * replyToConsumerType Simple.
     */
    public void setReplyToMaxConcurrentConsumers(int replyToMaxConcurrentConsumers) {
        this.replyToMaxConcurrentConsumers = replyToMaxConcurrentConsumers;
    }

    public int getReplyToOnTimeoutMaxConcurrentConsumers() {
        return replyToOnTimeoutMaxConcurrentConsumers;
    }

    /**
     * The maximum number of threads of the thread pool that continues routing the exchanges whose reply of
     * request/reply over JMS did not arrive within requestTimeout. Must be at least 1.
     */
    public void setReplyToOnTimeoutMaxConcurrentConsumers(int replyToOnTimeoutMaxConcurrentConsumers) {
        this.replyToOnTimeoutMaxConcurrentConsumers = replyToOnTimeoutMaxConcurrentConsumers;
    }

    public boolean isExplicitQosEnabled() {
        return explicitQosEnabled != null ? explicitQosEnabled : false;
    }

    public Boolean getExplicitQosEnabled() {
        return explicitQosEnabled;
    }

    /**
     * Whether the producer sends the messages with the deliveryMode (or deliveryPersistent), priority and timeToLive
     * options of the endpoint (the explicitQosEnabled of Spring's JmsTemplate); otherwise the defaults of the JMS
     * provider apply. It is enabled automatically when one of these options is set, unless explicitQosEnabled is
     * configured, and always for the requests of request/reply over JMS. In contrast, preserveMessageQos takes the
     * values from the message headers. Also keeps the JMSReplyTo of a message sent as InOnly.
     */
    public void setExplicitQosEnabled(boolean explicitQosEnabled) {
        this.explicitQosEnabled = explicitQosEnabled;
    }

    public boolean isDeliveryPersistent() {
        return deliveryPersistent;
    }

    /**
     * Whether the messages are sent with persistent delivery (PERSISTENT) or not (NON_PERSISTENT). Not used when
     * deliveryMode is set. Setting it enables explicitQosEnabled, unless that is configured.
     */
    public void setDeliveryPersistent(boolean deliveryPersistent) {
        this.deliveryPersistent = deliveryPersistent;
        configuredQoS();
    }

    public Integer getDeliveryMode() {
        return deliveryMode;
    }

    /**
     * The JMS delivery mode of the messages sent: 1 (NON_PERSISTENT) or 2 (PERSISTENT), as defined by
     * jakarta.jms.DeliveryMode. Takes precedence over deliveryPersistent. Setting it enables explicitQosEnabled, unless
     * that is configured.
     */
    public void setDeliveryMode(Integer deliveryMode) {
        this.deliveryMode = deliveryMode;
        configuredQoS();
    }

    public boolean isReplyToDeliveryPersistent() {
        return replyToDeliveryPersistent;
    }

    /**
     * Whether the consumer sends its replies of request/reply with persistent delivery (PERSISTENT) or not
     * (NON_PERSISTENT). Takes effect only when the QoS options of the endpoint of the consumer are used (see
     * explicitQosEnabled). With preserveMessageQos, a JMSDeliveryMode header of the reply overrides it.
     */
    public void setReplyToDeliveryPersistent(boolean replyToDeliveryPersistent) {
        this.replyToDeliveryPersistent = replyToDeliveryPersistent;
    }

    public long getTimeToLive() {
        return timeToLive;
    }

    /**
     * The time to live in milliseconds of the messages sent, after which the JMS broker discards them. The default -1
     * sets none, so the messages do not expire, except the requests of request/reply over JMS, which use requestTimeout
     * instead (see disableTimeToLive). Setting it enables explicitQosEnabled, unless that is configured.
     */
    public void setTimeToLive(long timeToLive) {
        this.timeToLive = timeToLive;
        configuredQoS();
    }

    public MessageConverter getMessageConverter() {
        return messageConverter;
    }

    /**
     * A custom Spring org.springframework.jms.support.converter.MessageConverter that converts the message body to a
     * jakarta.jms.Message when sending, and a received jakarta.jms.Message to the message body. It replaces the body
     * mapping of Camel (mapJmsMessage and jmsMessageType); the headers are still mapped by Camel.
     */
    public void setMessageConverter(MessageConverter messageConverter) {
        this.messageConverter = messageConverter;
    }

    public boolean isMapJmsMessage() {
        return mapJmsMessage;
    }

    /**
     * Whether the body of a received JMS message is mapped to a Java type: a TextMessage to String, a BytesMessage to
     * byte[], a MapMessage to Map, a StreamMessage to InputStream and an ObjectMessage to its object (see
     * objectMessageEnabled). When disabled, the body is the jakarta.jms.Message itself. Not used when messageConverter
     * is set.
     */
    public void setMapJmsMessage(boolean mapJmsMessage) {
        this.mapJmsMessage = mapJmsMessage;
    }

    public boolean isMessageIdEnabled() {
        return messageIdEnabled;
    }

    /**
     * When sending, specifies whether message IDs should be added. This is just a hint to the JMS broker. If the JMS
     * provider accepts this hint, these messages must have the message ID set to null; if the provider ignores the
     * hint, the message ID must be set to its normal unique value.
     */
    public void setMessageIdEnabled(boolean messageIdEnabled) {
        this.messageIdEnabled = messageIdEnabled;
    }

    public boolean isMessageTimestampEnabled() {
        return messageTimestampEnabled;
    }

    /**
     * Specifies whether timestamps should be enabled by default on sending messages. This is just a hint to the JMS
     * broker. If the JMS provider accepts this hint, these messages must have the timestamp set to zero; if the
     * provider ignores the hint, the timestamp must be set to its normal value.
     */
    public void setMessageTimestampEnabled(boolean messageTimestampEnabled) {
        this.messageTimestampEnabled = messageTimestampEnabled;
    }

    public int getPriority() {
        return priority;
    }

    /**
     * The JMS priority of the messages sent, from 0 (lowest) to 9 (highest). Setting it enables explicitQosEnabled,
     * unless that is configured.
     */
    public void setPriority(int priority) {
        this.priority = priority;
        configuredQoS();
    }

    public int getAcknowledgementMode() {
        return acknowledgementMode;
    }

    /**
     * The JMS acknowledgement mode defined as an Integer. Allows you to set vendor-specific extensions to the
     * acknowledgement mode. For the regular modes, it is preferable to use the acknowledgementModeName instead.
     */
    public void setAcknowledgementMode(int consumerAcknowledgementMode) {
        this.acknowledgementMode = consumerAcknowledgementMode;
        this.acknowledgementModeName = null;
    }

    public boolean isTransacted() {
        return transacted;
    }

    /**
     * Whether to use transacted JMS sessions: the consumer receives and processes each message in a transaction, which
     * is rolled back when the processing fails, so that the JMS broker redelivers the message (see also
     * transactionManager and lazyCreateTransactionManager), and the producer sends in a transacted session. The
     * consumer then processes the messages synchronously. Not used by the producer of request/reply over JMS (see
     * transactedInOut).
     */
    public void setTransacted(boolean transacted) {
        this.transacted = transacted;
    }

    public boolean isTransactedInOut() {
        return transactedInOut;
    }

    /**
     * Whether the producer sends the requests of request/reply over JMS (InOut) in a transacted session (the
     * sessionTransacted of Spring's JmsTemplate): outside a transaction a short local JMS transaction, and within a
     * Spring managed transaction (other than XA) a local JMS transaction that commits right after it. The reply
     * consumer is never transacted.
     */
    public void setTransactedInOut(boolean transactedInOut) {
        this.transactedInOut = transactedInOut;
    }

    public boolean isLazyCreateTransactionManager() {
        return lazyCreateTransactionManager;
    }

    /**
     * Whether Camel creates a JmsTransactionManager for the consumer when transacted is enabled and no
     * transactionManager is set. When disabled, the consumer uses locally transacted JMS sessions without a transaction
     * manager.
     */
    public void setLazyCreateTransactionManager(boolean lazyCreating) {
        this.lazyCreateTransactionManager = lazyCreating;
    }

    public String getEagerPoisonBody() {
        return eagerPoisonBody;
    }

    /**
     * The text that replaces the message body when eagerLoadingOfProperties is enabled and the body or the properties
     * of the JMS message cannot be read (a poison message), so that an onException or a dead letter channel can process
     * the message; the cause is stored as the exception of the exchange, which is not redelivered. It can be a simple
     * language expression. Set it to false to turn this off.
     */
    public void setEagerPoisonBody(String eagerPoisonBody) {
        this.eagerPoisonBody = eagerPoisonBody;
    }

    public boolean isEagerLoadingOfProperties() {
        return eagerLoadingOfProperties;
    }

    /**
     * Whether the consumer reads the body and the properties of a JMS message as soon as it receives it, instead of
     * when the route uses them. This is generally less efficient, but catches problems of the JMS provider with the
     * message early. See also eagerPoisonBody.
     */
    public void setEagerLoadingOfProperties(boolean eagerLoadingOfProperties) {
        this.eagerLoadingOfProperties = eagerLoadingOfProperties;
    }

    public boolean isDisableReplyTo() {
        return disableReplyTo;
    }

    /**
     * Whether to disable request/reply. A consumer then ignores the JMSReplyTo of the received messages and sends no
     * reply, for example when another part of the application sends the reply, or when Camel routes the messages from
     * one message broker to another. A producer sends the messages as InOnly and without JMSReplyTo, also when the
     * exchange is InOut.
     */
    public void setDisableReplyTo(boolean disableReplyTo) {
        this.disableReplyTo = disableReplyTo;
    }

    /**
     * Whether the producer sends each message with the QoS values of the message instead of those of the endpoint: the
     * JMSPriority, JMSDeliveryMode and JMSExpiration headers, of which you can set all or only some. JMSExpiration is
     * the time in milliseconds at which the message expires, which is turned into the time to live. Without a
     * JMSExpiration header the timeToLive of the endpoint (or the requestTimeout of request/reply) is used. Without a
     * JMSDeliveryMode or JMSPriority header the deliveryMode (or deliveryPersistent) and priority of the endpoint are
     * used, or those of a received JMS message that is sent on. Also keeps the JMSReplyTo of a message sent as InOnly.
     * In contrast, explicitQosEnabled uses the options of the endpoint.
     */
    public void setPreserveMessageQos(boolean preserveMessageQos) {
        this.preserveMessageQos = preserveMessageQos;
    }

    public JmsOperations getJmsOperations() {
        return jmsOperations;
    }

    /**
     * Allows you to use your own implementation of the org.springframework.jms.core.JmsOperations interface. Camel uses
     * JmsTemplate as default. Can be used for testing, but not used much as stated in the spring API docs.
     */
    public void setJmsOperations(JmsOperations jmsOperations) {
        this.jmsOperations = jmsOperations;
    }

    public DestinationResolver getDestinationResolver() {
        return destinationResolver;
    }

    /**
     * A pluggable org.springframework.jms.support.destination.DestinationResolver that allows you to use your own
     * resolver (for example, to look up the real destination in a JNDI registry).
     */
    public void setDestinationResolver(DestinationResolver destinationResolver) {
        this.destinationResolver = destinationResolver;
    }

    public TemporaryQueueResolver getTemporaryQueueResolver() {
        return temporaryQueueResolver;
    }

    /**
     * A pluggable TemporaryQueueResolver that allows you to use your own resolver for creating temporary queues (some
     * messaging systems has special requirements for creating temporary queues).
     */
    public void setTemporaryQueueResolver(TemporaryQueueResolver temporaryQueueResolver) {
        this.temporaryQueueResolver = temporaryQueueResolver;
    }

    // Implementation methods
    // -------------------------------------------------------------------------

    /**
     * The note that the log of a failed message adds when the message is lost: the DefaultMessageListenerContainer with
     * AUTO_ACKNOWLEDGE (and no transacted session) acknowledges a message when it receives it, before the listener
     * processes it, so a failed message is not redelivered. Null when the message is redelivered.
     */
    static String lostMessageNote(AbstractMessageListenerContainer container) {
        if (container instanceof DefaultMessageListenerContainer && !container.isSessionTransacted()
                && container.getSessionAcknowledgeMode() == Session.AUTO_ACKNOWLEDGE) {
            return "The message was acknowledged when it was received and is not redelivered (use transacted=true or"
                   + " acknowledgementModeName=CLIENT_ACKNOWLEDGE to have it redelivered)";
        }
        return null;
    }

    public static DestinationResolver createDestinationResolver(final DestinationEndpoint destinationEndpoint) {
        return (session, destinationName, pubSubDomain) -> destinationEndpoint.getJmsDestination(session);
    }

    protected void configureMessageListenerContainer(
            AbstractMessageListenerContainer container,
            JmsEndpoint endpoint) {
        container.setConnectionFactory(getOrCreateListenerConnectionFactory());
        if (endpoint instanceof DestinationEndpoint destinationEndpoint) {
            container.setDestinationResolver(createDestinationResolver(destinationEndpoint));
        } else if (destinationResolver != null) {
            container.setDestinationResolver(destinationResolver);
        }
        container.setAutoStartup(autoStartup);

        if (durableSubscriptionName != null) {
            container.setDurableSubscriptionName(durableSubscriptionName);
            container.setSubscriptionDurable(true);
        }
        if (clientId != null) {
            container.setClientId(clientId);
        }

        if (exceptionListener != null) {
            container.setExceptionListener(exceptionListener);
        }

        container.setAcceptMessagesWhileStopping(acceptMessagesWhileStopping);
        container.setExposeListenerSession(exposeListenerSession);
        container.setSessionTransacted(transacted);
        if (transacted) {
            container.setSessionAcknowledgeMode(Session.SESSION_TRANSACTED);
        } else {
            if (acknowledgementMode >= 0) {
                container.setSessionAcknowledgeMode(acknowledgementMode);
            } else if (acknowledgementModeName != null) {
                container.setSessionAcknowledgeModeName(acknowledgementModeName);
            }
        }

        if (errorHandler != null) {
            container.setErrorHandler(errorHandler);
        } else {
            ErrorHandler handler = new DefaultSpringErrorHandler(
                    endpoint.getCamelContext(), EndpointMessageListener.class, getErrorHandlerLoggingLevel(),
                    isErrorHandlerLogStackTrace(), lostMessageNote(container));
            container.setErrorHandler(handler);
        }

        if (endpoint.getSelector() != null && !endpoint.getSelector().isEmpty()) {
            container.setMessageSelector(endpoint.getSelector());
        }

        if (container instanceof DefaultMessageListenerContainer listenerContainer) {
            configureDefaultMessageListenerContainer(endpoint, listenerContainer);
        } else if (container instanceof SimpleMessageListenerContainer listenerContainer) {
            configureSimpleMessageListenerContainer(listenerContainer);
        }
    }

    private void configureSimpleMessageListenerContainer(SimpleMessageListenerContainer listenerContainer) {
        if (maxConcurrentConsumers > 0) {
            if (maxConcurrentConsumers < concurrentConsumers) {
                throw new IllegalArgumentException(
                        "Property maxConcurrentConsumers: " + maxConcurrentConsumers
                                                   + " must be higher than concurrentConsumers: "
                                                   + concurrentConsumers);
            }
            listenerContainer.setConcurrency(concurrentConsumers + "-" + maxConcurrentConsumers);
        } else if (concurrentConsumers >= 0) {
            listenerContainer.setConcurrentConsumers(concurrentConsumers);
        }

        listenerContainer.setPubSubNoLocal(pubSubNoLocal);
        if (taskExecutor != null) {
            listenerContainer.setTaskExecutor(taskExecutor);
        }
    }

    private void configureDefaultMessageListenerContainer(JmsEndpoint endpoint, DefaultMessageListenerContainer container) {
        if (concurrentConsumers >= 0) {
            container.setConcurrentConsumers(concurrentConsumers);
        }

        if (cacheLevel >= 0) {
            container.setCacheLevel(cacheLevel);
        } else if (cacheLevelName != null) {
            container.setCacheLevelName(cacheLevelName);
        } else {
            container.setCacheLevel(defaultCacheLevel(endpoint));
        }

        if (idleTaskExecutionLimit >= 0) {
            container.setIdleTaskExecutionLimit(idleTaskExecutionLimit);
        }
        if (idleConsumerLimit >= 0) {
            container.setIdleConsumerLimit(idleConsumerLimit);
        }
        if (maxConcurrentConsumers > 0) {
            if (maxConcurrentConsumers < concurrentConsumers) {
                throw new IllegalArgumentException(
                        "Property maxConcurrentConsumers: " + maxConcurrentConsumers
                                                   + " must be higher than concurrentConsumers: " + concurrentConsumers);
            }
            container.setMaxConcurrentConsumers(maxConcurrentConsumers);
        }
        if (maxMessagesPerTask >= 0) {
            container.setMaxMessagesPerTask(maxMessagesPerTask);
        }
        if (idleReceivesPerTaskLimit != Integer.MIN_VALUE) {
            container.setIdleReceivesPerTaskLimit(idleReceivesPerTaskLimit);
        }
        container.setPubSubNoLocal(pubSubNoLocal);
        if (receiveTimeout >= 0) {
            container.setReceiveTimeout(receiveTimeout);
        }
        if (recoveryInterval >= 0) {
            container.setRecoveryInterval(recoveryInterval);
        }
        if (taskExecutor != null) {
            container.setTaskExecutor(taskExecutor);
        }
        PlatformTransactionManager tm = getOrCreateTransactionManager();
        if (tm != null) {
            container.setTransactionManager(tm);
        } else if (transactionManager == null && transacted && !lazyCreateTransactionManager) {
            container.setSessionTransacted(true);
        }
        if (transactionName != null) {
            container.setTransactionName(transactionName);
        }
        if (transactionTimeout >= 0) {
            container.setTransactionTimeout(transactionTimeout);
        }
    }

    public void configureMessageListener(EndpointMessageListener listener) {
        if (isDisableReplyTo()) {
            listener.setDisableReplyTo(true);
        }
        if (!"false".equals(eagerPoisonBody)) {
            listener.setEagerPoisonBody(eagerPoisonBody);
        }
        listener.setEagerLoadingOfProperties(eagerLoadingOfProperties);
        if (getReplyTo() != null) {
            listener.setReplyToDestination(getReplyTo());
        }

        JmsOperations operations = listener.getTemplate();
        if (operations instanceof JmsTemplate template) {
            template.setDeliveryPersistent(isReplyToDeliveryPersistent());
        }
    }

    /**
     * Defaults the JMS cache level if none is explicitly specified.
     * <p>
     * Will return <tt>CACHE_AUTO</tt> which will pick up and use <tt>CACHE_NONE</tt> if transacted has been enabled,
     * otherwise it will use <tt>CACHE_CONSUMER</tt> which is the most efficient.
     *
     * @param  endpoint the endpoint
     * @return          the cache level
     */
    protected int defaultCacheLevel(JmsEndpoint endpoint) {
        return DefaultMessageListenerContainer.CACHE_AUTO;
    }

    /**
     * Factory method which allows derived classes to customize the lazy creation
     */
    protected ConnectionFactory createConnectionFactory() {
        if (connectionFactory == null) {
            throw new IllegalArgumentException(missingConnectionFactoryMessage());
        }
        return null;
    }

    /**
     * The message of the error when no connection factory is set: it names the endpoint, and says why the component did
     * not autowire a connection factory, when they are known.
     */
    private String missingConnectionFactoryMessage() {
        StringBuilder sb = new StringBuilder("connectionFactory must be specified");
        if (endpointUriForErrors != null) {
            String scheme = StringHelper.before(endpointUriForErrors, ":", endpointUriForErrors);
            sb.append(" on the ").append(scheme).append(" component or on the endpoint ").append(endpointUriForErrors);
        }
        if (connectionFactoryNotAutowiredReason != null) {
            sb.append(". ").append(connectionFactoryNotAutowiredReason);
        }
        return sb.toString();
    }

    /**
     * Sets the uri of the endpoint that uses this configuration, which the error of a missing connection factory names.
     */
    void setEndpointUriForErrors(String endpointUriForErrors) {
        this.endpointUriForErrors = endpointUriForErrors;
    }

    /**
     * Sets why the component did not autowire a connection factory, and what to do, which the error of a missing
     * connection factory gives.
     */
    void setConnectionFactoryNotAutowiredReason(String connectionFactoryNotAutowiredReason) {
        this.connectionFactoryNotAutowiredReason = connectionFactoryNotAutowiredReason;
    }

    /**
     * Whether the connection factory already authenticates with the given credentials, because this configuration, or
     * the one it was copied from, created it with them. The endpoint then uses the connection factory as it is, without
     * wrapping it with the credentials.
     */
    protected boolean isCredentialsApplied(ConnectionFactory connectionFactory, String username, String password) {
        return false;
    }

    /**
     * Factory method which allows derived classes to customize the lazy creation
     */
    protected ConnectionFactory createListenerConnectionFactory() {
        return getOrCreateConnectionFactory();
    }

    /**
     * Factory method which allows derived classes to customize the lazy creation
     */
    protected ConnectionFactory createTemplateConnectionFactory() {
        return getOrCreateConnectionFactory();
    }

    /**
     * Factory method which allows derived classes to customize the lazy transaction manager creation
     */
    protected PlatformTransactionManager createTransactionManager() {
        JmsTransactionManager answer = new JmsTransactionManager();
        answer.setConnectionFactory(getOrCreateConnectionFactory());
        return answer;
    }

    public boolean isPreserveMessageQos() {
        return preserveMessageQos;
    }

    /**
     * When one of the QoS properties are configured such as {@link #setDeliveryPersistent(boolean)},
     * {@link #setPriority(int)} or {@link #setTimeToLive(long)} then we should auto default the setting of
     * {@link #setExplicitQosEnabled(boolean)} if it's not been configured yet
     */
    protected void configuredQoS() {
        if (explicitQosEnabled == null) {
            explicitQosEnabled = true;
        }
    }

    public boolean isAlwaysCopyMessage() {
        return alwaysCopyMessage;
    }

    /**
     * Whether the producer always creates a new JMS message from the Camel message, instead of sending a received JMS
     * message as it is (when the route did not change it). Camel enables it when replyToDestinationSelectorName is set.
     */
    public void setAlwaysCopyMessage(boolean alwaysCopyMessage) {
        this.alwaysCopyMessage = alwaysCopyMessage;
    }

    public boolean isUseMessageIDAsCorrelationID() {
        return useMessageIDAsCorrelationID;
    }

    /**
     * Whether request/reply over JMS correlates the reply with the JMSMessageID of the request, instead of a
     * JMSCorrelationID that the producer sets: the replier must set the JMSCorrelationID of the reply to the
     * JMSMessageID of the request, which a consumer does when this option is enabled.
     */
    public void setUseMessageIDAsCorrelationID(boolean useMessageIDAsCorrelationID) {
        this.useMessageIDAsCorrelationID = useMessageIDAsCorrelationID;
    }

    public long getRequestTimeout() {
        return requestTimeout;
    }

    /**
     * The time in milliseconds that the producer waits for the reply with request/reply over JMS (InOut). The
     * CamelJmsRequestTimeout header overrides it for a message. Also used as the time to live of the request, unless
     * timeToLive is set or disableTimeToLive is enabled. See also requestTimeoutCheckerInterval.
     */
    public void setRequestTimeout(long requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    public long getRequestTimeoutCheckerInterval() {
        return requestTimeoutCheckerInterval;
    }

    /**
     * Configures how often Camel should check for timed out Exchanges when doing request/reply over JMS. By default,
     * Camel checks once per second. But if you must react faster when a timeout occurs, then you can lower this
     * interval to check more frequently. The timeout is determined by the option requestTimeout.
     */
    public void setRequestTimeoutCheckerInterval(long requestTimeoutCheckerInterval) {
        this.requestTimeoutCheckerInterval = requestTimeoutCheckerInterval;
    }

    public String getReplyTo() {
        return replyTo;
    }

    /**
     * The reply destination. A producer doing request/reply over JMS sets it as JMSReplyTo of the request and receives
     * the replies from it (see replyToType); without it, a temporary queue is used. A consumer sends its replies to it,
     * instead of to the JMSReplyTo of the received message.
     */
    public void setReplyTo(String replyToDestination) {
        this.replyTo = normalizeDestinationName(replyToDestination);
    }

    public String getReplyToDestinationSelectorName() {
        return replyToDestinationSelectorName;
    }

    /**
     * The name of a JMS property that the producer sets on each request to a value unique to the producer, and that its
     * reply consumer selects the replies on (a fixed JMS message selector), so the producer receives only its own
     * replies from a Shared reply queue. The reply must carry the property with the same value. Enables
     * alwaysCopyMessage.
     */
    public void setReplyToDestinationSelectorName(String replyToDestinationSelectorName) {
        this.replyToDestinationSelectorName = replyToDestinationSelectorName;
        // in the case of consumer -> producer and a named replyTo correlation selector
        // message pass through, it is impossible as we need to set the value of selector into
        // the outgoing message, which would be read-only if pass through were to remain enabled
        if (replyToDestinationSelectorName != null) {
            setAlwaysCopyMessage(true);
        }
    }

    public String getReplyToOverride() {
        return replyToOverride;
    }

    /**
     * The destination to set as JMSReplyTo of the messages sent, instead of the reply queue (replyTo, or the temporary
     * queue) that the producer receives the replies from. Useful when a remote system receives the message, and the
     * reply reaches the reply queue of the producer in another way.
     */
    public void setReplyToOverride(String replyToDestination) {
        this.replyToOverride = normalizeDestinationName(replyToDestination);
    }

    public boolean isReplyToSameDestinationAllowed() {
        return replyToSameDestinationAllowed;
    }

    /**
     * Whether the consumer may send a reply to the destination it consumes from. Disabled by default, to prevent an
     * endless loop of consuming and sending back the same message to itself.
     */
    public void setReplyToSameDestinationAllowed(boolean replyToSameDestinationAllowed) {
        this.replyToSameDestinationAllowed = replyToSameDestinationAllowed;
    }

    public JmsMessageType getJmsMessageType() {
        return jmsMessageType;
    }

    /**
     * The JMS message type (Bytes, Map, Object, Stream or Text) of the messages that the producer sends (also the
     * requests of request/reply) and of the replies that the consumer sends, instead of the type that Camel chooses
     * from the message body. The CamelJmsMessageType header overrides it. Not used when receiving, as a received
     * message keeps the type that its sender chose. Object requires objectMessageEnabled.
     */
    public void setJmsMessageType(JmsMessageType jmsMessageType) {
        if (jmsMessageType == JmsMessageType.Blob && !supportBlobMessage()) {
            throw new IllegalArgumentException("BlobMessage is not supported by this implementation");
        }
        this.jmsMessageType = jmsMessageType;
    }

    /**
     * Should get overridden by implementations which support BlobMessages
     *
     * @return false
     */
    protected boolean supportBlobMessage() {
        return false;
    }

    public JmsKeyFormatStrategy getJmsKeyFormatStrategy() {
        if (jmsKeyFormatStrategy == null) {
            jmsKeyFormatStrategy = new DefaultJmsKeyFormatStrategy();
        }
        return jmsKeyFormatStrategy;
    }

    /**
     * The strategy that encodes the names of the Camel headers into valid JMS property names when sending, and decodes
     * them back when receiving: default replaces a dot with _DOT_ and a hyphen with _HYPHEN_, and passthrough keeps the
     * names as they are (for JMS brokers that accept such names). You can also refer to your own implementation of
     * org.apache.camel.component.jms.JmsKeyFormatStrategy with the # notation.
     */
    public void setJmsKeyFormatStrategy(JmsKeyFormatStrategy jmsKeyFormatStrategy) {
        this.jmsKeyFormatStrategy = jmsKeyFormatStrategy;
    }

    public boolean isTransferExchange() {
        return transferExchange;
    }

    /**
     * Whether to send the exchange instead of only the body and headers: the in and out body and headers, the exchange
     * properties and variables, and the exception, as a Java serialized jakarta.jms.ObjectMessage. Values that are not
     * serializable are left out and logged at WARN level. Must be enabled on both the producer and the consumer, and
     * requires objectMessageEnabled. Use it with caution: Java serialization couples the producers and the consumers to
     * compatible Camel versions.
     */
    public void setTransferExchange(boolean transferExchange) {
        this.transferExchange = transferExchange;
    }

    public boolean isAllowSerializedHeaders() {
        return allowSerializedHeaders;
    }

    /**
     * Whether transferExchange also sends the headers (and exchange properties and variables) whose values are other
     * serializable objects; otherwise only the values of the types String, Number, Character, Boolean and Date are
     * sent, and the others are left out and logged at WARN level. Applies only when transferExchange is enabled.
     */
    public void setAllowSerializedHeaders(boolean allowSerializedHeaders) {
        this.allowSerializedHeaders = allowSerializedHeaders;
    }

    public String getDeserializationFilter() {
        return deserializationFilter;
    }

    /**
     * Sets an ObjectInputFilter pattern (jdk.serialFilter syntax) applied as a defense-in-depth check on the class of
     * the body returned by jakarta.jms.ObjectMessage.getObject(). The pattern is evaluated after the JMS provider has
     * deserialized the payload, so this option alone does not prevent gadget-chain execution that happens inside the
     * provider's ObjectInputStream; to block such attacks, also configure the JMS provider's own deserialization filter
     * and/or the JVM-wide -Djdk.serialFilter. When this option is not set and no JVM-wide filter is configured, a
     * conservative default filter denying java.net.** and otherwise allowing java.**, javax.** and org.apache.camel.**
     * is applied.
     */
    public void setDeserializationFilter(String deserializationFilter) {
        this.deserializationFilter = deserializationFilter;
    }

    public boolean isObjectMessageEnabled() {
        return objectMessageEnabled;
    }

    /**
     * Whether to enable sending and receiving JMS ObjectMessage. By default this is disabled because Java object
     * serialization is a known source of security vulnerabilities. Enable this option only if you trust the source of
     * the messages and need to send or receive Java serialized objects via JMS. When disabled, Camel will refuse to
     * create or read JMS ObjectMessage instances. Options that rely on ObjectMessage internally (such as
     * transferExchange and transferException) require this option to be enabled.
     */
    public void setObjectMessageEnabled(boolean objectMessageEnabled) {
        this.objectMessageEnabled = objectMessageEnabled;
    }

    public boolean isTransferException() {
        return transferException;
    }

    /**
     * Whether the consumer of request/reply (InOut) sends the exception of a failed exchange back as the reply, in a
     * jakarta.jms.ObjectMessage, and the producer rethrows it; the exception may be wrapped, such as in
     * org.apache.camel.RuntimeCamelException. This allows you to use Camel JMS as a bridge in your routing, for example
     * with persistent queues for robust routing. Takes precedence over transferExchange. Must be enabled on both the
     * producer and the consumer, requires objectMessageEnabled, and the exception must be serializable. Use it with
     * caution: Java serialization couples the producers and the consumers to compatible classes.
     */
    public void setTransferException(boolean transferException) {
        this.transferException = transferException;
    }

    public boolean isAsyncStartListener() {
        return asyncStartListener;
    }

    /**
     * Whether to start up the JmsConsumer message listener asynchronously, when starting a route. For example, if a
     * JmsConsumer cannot get a connection to a remote JMS broker, then it may block while retrying and/or failover.
     * This will cause Camel to block while starting routes. By setting this option to true, you will let routes start
     * up, while the JmsConsumer connects to the JMS broker using a dedicated thread in asynchronous mode. If this
     * option is used, then beware that if the connection could not be established, then an exception is logged at WARN
     * level, and the consumer will not be able to receive messages; You can then restart the route to retry.
     */
    public void setAsyncStartListener(boolean asyncStartListener) {
        this.asyncStartListener = asyncStartListener;
    }

    public boolean isAsyncStopListener() {
        return asyncStopListener;
    }

    /**
     * Whether to stop the JmsConsumer message listener asynchronously, when stopping a route.
     */
    public void setAsyncStopListener(boolean asyncStopListener) {
        this.asyncStopListener = asyncStopListener;
    }

    public boolean isTestConnectionOnStartup() {
        return testConnectionOnStartup;
    }

    /**
     * Whether the consumers and producers create (and close) a JMS connection when they start, so that Camel fails to
     * start, with an exception, when the JMS broker cannot be reached, instead of starting with failed connections.
     */
    public void setTestConnectionOnStartup(boolean testConnectionOnStartup) {
        this.testConnectionOnStartup = testConnectionOnStartup;
    }

    /**
     * When using mapJmsMessage=false Camel will create a new JMS message to send to a new JMS destination if you touch
     * the headers (get or set) during the route. Set this option to true to force Camel to send the original JMS
     * message that was received.
     */
    public void setForceSendOriginalMessage(boolean forceSendOriginalMessage) {
        this.forceSendOriginalMessage = forceSendOriginalMessage;
    }

    public boolean isForceSendOriginalMessage() {
        return forceSendOriginalMessage;
    }

    public boolean isDisableTimeToLive() {
        return disableTimeToLive;
    }

    /**
     * Whether to send the messages without a time to live, so they do not expire, also when timeToLive is set. By
     * default request/reply over JMS sends the request with requestTimeout as time to live, which requires the clocks
     * of the sending and the receiving systems to be in sync; enable this option to avoid that.
     */
    public void setDisableTimeToLive(boolean disableTimeToLive) {
        this.disableTimeToLive = disableTimeToLive;
    }

    public ReplyToType getReplyToType() {
        return replyToType;
    }

    /**
     * The kind of reply queue of request/reply over JMS: Temporary (a temporary queue of the producer, the default
     * without replyTo, and not allowed with replyTo), Shared (the replyTo queue, which others may use as well, so the
     * reply consumer selects its replies with a JMS message selector; the default with replyTo, and slower than the
     * others) or Exclusive (the replyTo queue, which only this producer uses, so no selector is needed). See the
     * documentation about the implications in a clustered environment.
     */
    public void setReplyToType(ReplyToType replyToType) {
        this.replyToType = replyToType;
    }

    public boolean isAsyncConsumer() {
        return asyncConsumer;
    }

    /**
     * Whether the JmsConsumer processes the Exchange asynchronously. If enabled, then the JmsConsumer may pick up the
     * next message from the JMS queue, while the previous message is being processed asynchronously (by the
     * Asynchronous Routing Engine). This means that messages may be processed not 100% strictly in order. If disabled
     * (as default), then the Exchange is fully processed before the JmsConsumer will pick up the next message from the
     * JMS queue. Note if transacted has been enabled, then asyncConsumer=true does not run asynchronously, as
     * transaction must be executed synchronously.
     */
    public void setAsyncConsumer(boolean asyncConsumer) {
        this.asyncConsumer = asyncConsumer;
    }

    /**
     * The cache level of the DefaultMessageListenerContainer of the reply consumer of request/reply over JMS. By
     * default Camel uses CACHE_CONSUMER for a temporary or Exclusive reply queue, and for a Shared reply queue with
     * replyToDestinationSelectorName, and CACHE_SESSION for a Shared reply queue without it (whose message selector
     * changes with the requests). Some JMS brokers, such as IBM WebSphere, may require CACHE_NONE, which is not allowed
     * with temporary reply queues.
     */
    public void setReplyToCacheLevelName(String name) {
        this.replyToCacheLevelName = name;
    }

    public String getReplyToCacheLevelName() {
        return replyToCacheLevelName;
    }

    public boolean isAllowNullBody() {
        return allowNullBody;
    }

    /**
     * Whether to allow sending messages without a body. If this option is false and the message body is null, then a
     * JMSException is thrown.
     */
    public void setAllowNullBody(boolean allowNullBody) {
        this.allowNullBody = allowNullBody;
    }

    public MessageListenerContainerFactory getMessageListenerContainerFactory() {
        return messageListenerContainerFactory;
    }

    /**
     * The MessageListenerContainerFactory that creates the
     * org.springframework.jms.listener.AbstractMessageListenerContainer of the consumer (and of the reply consumer when
     * replyToConsumerType is Custom). Setting it sets consumerType to Custom.
     */
    public void setMessageListenerContainerFactory(MessageListenerContainerFactory messageListenerContainerFactory) {
        this.messageListenerContainerFactory = messageListenerContainerFactory;
    }

    public boolean isIncludeSentJMSMessageID() {
        return includeSentJMSMessageID;
    }

    /**
     * Whether the producer sets the JMSMessageID header to the JMSMessageID that the JMS provider assigned to the
     * message sent. Only for messages sent as InOnly (fire and forget).
     */
    public void setIncludeSentJMSMessageID(boolean includeSentJMSMessageID) {
        this.includeSentJMSMessageID = includeSentJMSMessageID;
    }

    public DefaultTaskExecutorType getDefaultTaskExecutorType() {
        return defaultTaskExecutorType;
    }

    /**
     * Specifies what default TaskExecutor type to use in the DefaultMessageListenerContainer, for both consumer
     * endpoints and the ReplyTo consumer of producer endpoints. Possible values: SimpleAsync (uses Spring's
     * SimpleAsyncTaskExecutor) or ThreadPool (uses Spring's ThreadPoolTaskExecutor with optimal values - cached
     * threadpool-like). If not set, it defaults to the previous behavior, which uses a cached thread pool for consumer
     * endpoints and SimpleAsync for reply consumers. The use of ThreadPool is recommended to reduce thread trash in
     * elastic configurations with dynamically increasing and decreasing concurrent consumers.
     */
    public void setDefaultTaskExecutorType(DefaultTaskExecutorType defaultTaskExecutorType) {
        this.defaultTaskExecutorType = defaultTaskExecutorType;
    }

    public boolean isIncludeAllJMSXProperties() {
        return includeAllJMSXProperties;
    }

    /**
     * Whether the JMSX headers defined by the JMS specification that the JMS provider sets (JMSXUserID, JMSXAppID,
     * JMSXDeliveryCount, JMSXProducerTXID, JMSXConsumerTXID, JMSXRcvTimestamp and JMSXState) are also sent as JMS
     * properties when sending a message; by default they are left out. Not used with a custom headerFilterStrategy.
     */
    public void setIncludeAllJMSXProperties(boolean includeAllJMSXProperties) {
        this.includeAllJMSXProperties = includeAllJMSXProperties;
    }

    public MessageCreatedStrategy getMessageCreatedStrategy() {
        return messageCreatedStrategy;
    }

    /**
     * A MessageCreatedStrategy that Camel invokes each time it creates a jakarta.jms.Message to send, so the message
     * can be customized.
     */
    public void setMessageCreatedStrategy(MessageCreatedStrategy messageCreatedStrategy) {
        this.messageCreatedStrategy = messageCreatedStrategy;
    }

    public String getSelector() {
        return selector;
    }

    /**
     * The JMS message selector (an SQL-92 conditional expression on the JMS headers and properties of the messages,
     * such as color = 'red') that the consumer uses to receive only the matching messages.
     */
    public void setSelector(String selector) {
        this.selector = selector;
    }

    /**
     * The name of the JMS property that request/reply over JMS (InOut) correlates the request and the reply with,
     * instead of JMSCorrelationID. The producer generates its value, unless the message has a header with that name,
     * and the reply must carry it. JMSCorrelationID is then not used, nor set by Camel.
     */
    public void setCorrelationProperty(final String correlationProperty) {
        this.correlationProperty = correlationProperty;
    }

    public String getCorrelationProperty() {
        return correlationProperty;
    }

    public String getReplyCorrelationProperty() {
        return replyCorrelationProperty;
    }

    /**
     * The name of the JMS property of the reply that holds the correlation id, for a Shared reply queue without
     * replyToDestinationSelectorName: the JMS message selector of the reply consumer then matches this property instead
     * of JMSCorrelationID. In contrast, correlationProperty names the property of the request, and does not change the
     * selector.
     */
    public void setReplyCorrelationProperty(String replyCorrelationProperty) {
        this.replyCorrelationProperty = replyCorrelationProperty;
    }

    public String getAllowAdditionalHeaders() {
        return allowAdditionalHeaders;
    }

    /**
     * This option is used to allow additional headers which may have values that are invalid according to JMS
     * specification. For example, some message systems, such as WMQ, do this with header names using prefix
     * JMS_IBM_MQMD_ containing values with byte array or other invalid types. You can specify multiple header names
     * separated by comma, and use * as suffix for wildcard matching.
     */
    public void setAllowAdditionalHeaders(String allowAdditionalHeaders) {
        this.allowAdditionalHeaders = allowAdditionalHeaders;
    }

    public boolean isSubscriptionDurable() {
        return subscriptionDurable;
    }

    /**
     * Whether the topic subscription is durable, so the JMS broker keeps its messages while the consumer is not
     * connected. Its name is set with subscriptionName. Only for topics: Spring JMS switches the listener container to
     * the publish-subscribe domain when it is enabled. A durable subscription that is not shared also requires the
     * clientId option.
     */
    public void setSubscriptionDurable(boolean subscriptionDurable) {
        this.subscriptionDurable = subscriptionDurable;
    }

    public boolean isSubscriptionShared() {
        return subscriptionShared;
    }

    /**
     * Whether the topic subscription is shared (JMS 2.0), so its consumers (the concurrent consumers, and those of
     * other connections that use the same subscriptionName) share its messages, instead of each receiving every
     * message. Can be combined with subscriptionDurable. Only for topics: Spring JMS switches the listener container to
     * the publish-subscribe domain when it is enabled. Requires a JMS 2.0 message broker.
     */
    public void setSubscriptionShared(boolean subscriptionShared) {
        this.subscriptionShared = subscriptionShared;
    }

    public String getSubscriptionName() {
        return subscriptionName;
    }

    /**
     * The name of the shared or durable topic subscription to create. It must be unique within the JMS client id of the
     * connection. Defaults to the class name of the message listener
     * (org.apache.camel.component.jms.EndpointMessageListener). A subscription that is not shared allows only one
     * concurrent consumer.
     */
    public void setSubscriptionName(String subscriptionName) {
        this.subscriptionName = subscriptionName;
    }

    public boolean isStreamMessageTypeEnabled() {
        return streamMessageTypeEnabled;
    }

    /**
     * Sets whether StreamMessage type is enabled or not. Message payloads of streaming kind such as files, InputStream,
     * and others, will either be sent as BytesMessage or StreamMessage. This option controls which kind will be used.
     * By default, BytesMessage is used which enforces the entire message payload to be read into memory. By enabling
     * this option, the message payload is read into memory in chunks, and each chunk is then written to the
     * StreamMessage until no more data.
     */
    public void setStreamMessageTypeEnabled(boolean streamMessageTypeEnabled) {
        this.streamMessageTypeEnabled = streamMessageTypeEnabled;
    }

    public boolean isFormatDateHeadersToIso8601() {
        return formatDateHeadersToIso8601;
    }

    /**
     * Whether the java.util.Date headers are sent as JMS string properties in the ISO 8601 format (in UTC), instead of
     * the format of Date.toString().
     */
    public void setFormatDateHeadersToIso8601(boolean formatDateHeadersToIso8601) {
        this.formatDateHeadersToIso8601 = formatDateHeadersToIso8601;
    }

    public long getDeliveryDelay() {
        return deliveryDelay;
    }

    /**
     * The delivery delay in milliseconds of the messages sent: the JMS broker delivers a message no earlier than this
     * delay after it was sent. The default -1 sets none. Requires a JMS 2.0 message broker.
     */
    public void setDeliveryDelay(long deliveryDelay) {
        this.deliveryDelay = deliveryDelay;
    }

    public boolean isArtemisStreamingEnabled() {
        return artemisStreamingEnabled;
    }

    /**
     * Whether to use the large message streaming of Apache ActiveMQ Artemis: the producer streams the body into a
     * BytesMessage (instead of a StreamMessage) with the JMS_AMQ_InputStream property, and the consumer streams a large
     * BytesMessage into a stream cache with the JMS_AMQ_SaveStream property, instead of reading the whole body into
     * memory. Only enable it with Apache ActiveMQ Artemis.
     */
    public void setArtemisStreamingEnabled(boolean artemisStreamingEnabled) {
        this.artemisStreamingEnabled = artemisStreamingEnabled;
    }

    /**
     * The consumer priority of the consumer on an Apache ActiveMQ Artemis broker, which Camel adds to the destination
     * name as the consumer-priority parameter (0, the default, adds none). The broker delivers the messages to the
     * consumers of the highest priority (round-robin between those of the same priority), and to consumers of a lower
     * priority only when those have no credit or do not accept the message, for example because of their selector.
     */
    public void setArtemisConsumerPriority(int priority) {
        this.artemisConsumerPriority = priority;
    }

    public int getArtemisConsumerPriority() {
        return artemisConsumerPriority;
    }

    public int getBrowseLimit() {
        return browseLimit;
    }

    /**
     * The maximum number of messages that browsing the queue of the endpoint (with a JMS QueueBrowser) reads into
     * memory and returns. Use 0 for unlimited.
     */
    public void setBrowseLimit(int browseLimit) {
        this.browseLimit = browseLimit;
    }

    public boolean isSynchronous() {
        return synchronous;
    }

    /**
     * Whether to process strictly synchronously: the consumer processes each message in the thread that received it
     * (also when asyncConsumer is enabled), and the producer blocks the calling thread until request/reply over JMS has
     * received its reply.
     */
    public void setSynchronous(boolean synchronous) {
        this.synchronous = synchronous;
    }

}
