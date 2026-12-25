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
package org.apache.camel.component.springrabbit;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.HeaderFilterStrategyComponent;
import org.apache.camel.util.PropertiesHelper;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.rabbit.config.StatelessRetryOperationsInterceptor;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.util.ErrorHandler;

import static org.apache.camel.component.springrabbit.SpringRabbitMQConstants.DIRECT_MESSAGE_LISTENER_CONTAINER;
import static org.apache.camel.component.springrabbit.SpringRabbitMQEndpoint.ARG_PREFIX;
import static org.springframework.amqp.rabbit.listener.AbstractMessageListenerContainer.DEFAULT_PREFETCH_COUNT;
import static org.springframework.amqp.rabbit.listener.AbstractMessageListenerContainer.DEFAULT_SHUTDOWN_TIMEOUT;

@Component("spring-rabbitmq")
public class SpringRabbitMQComponent extends HeaderFilterStrategyComponent {

    @Metadata(autowired = true,
              description = "The Spring AMQP ConnectionFactory to connect to RabbitMQ with, such as a CachingConnectionFactory."
                            + " It must be set on the component or the endpoint; the component uses the single ConnectionFactory in"
                            + " the registry when there is one.")
    private ConnectionFactory connectionFactory;
    @Metadata(autowired = true,
              description = "The AmqpAdmin, such as a RabbitAdmin, that declares the exchanges, queues and bindings when"
                            + " auto-declaring (autoDeclare, autoDeclareProducer). The component uses the single AmqpAdmin in the"
                            + " registry when there is one; otherwise Camel creates a RabbitAdmin on the connection factory of the"
                            + " endpoint.")
    private AmqpAdmin amqpAdmin;
    @Metadata(description = "Whether the consumers and producers test the connection to RabbitMQ when they start, by opening a"
                            + " connection with the connection factory: if that fails, the start fails, so that Camel does not"
                            + " start without a connection to RabbitMQ. Without it, a consumer starts while RabbitMQ is not"
                            + " available and keeps trying to connect.")
    private boolean testConnectionOnStartup;
    @Metadata(label = "consumer", defaultValue = "true",
              description = "Whether the consumer starts its listener container, and so consumes messages, when it starts. If"
                            + " false, the listener container is started later, when the consumer is resumed.")
    private boolean autoStartup = true;
    @Metadata(label = "consumer", defaultValue = "true",
              description = "Whether the consumer declares the exchange (of the exchangeType), its queues and their bindings to"
                            + " the exchange with the routing key, and the dead letter exchange and queue when they are configured,"
                            + " when it starts, and again on every new connection of the connection factory (except with a"
                            + " CachingConnectionFactory in CONNECTION cache mode). The exchange and the queues of the queues"
                            + " option are durable and not auto-delete, and a queue with a generated name (without the queues"
                            + " option) is not durable, exclusive and auto-delete, unless the args option says otherwise. The"
                            + " amqpAdmin of the component declares them, else a RabbitAdmin that Camel creates.")
    private boolean autoDeclare = true;
    @Metadata(label = "producer", defaultValue = "false",
              description = "Whether the producer declares the exchange, the queues and their bindings, and the dead letter"
                            + " exchange and queue when they are configured, when it starts, as autoDeclare does for the consumer."
                            + " Without the queues option, it declares a queue with a generated name, which is not durable,"
                            + " exclusive and auto-delete (see args), so that RabbitMQ deletes it when the connection closes: use"
                            + " skipDeclareQueue and skipBindQueue to declare the exchange only.")
    private boolean autoDeclareProducer;
    @Metadata(label = "advanced",
              description = "A custom Spring AMQP MessageConverter that converts the message body to and from the body of a"
                            + " RabbitMQ message (org.springframework.amqp.core.Message). The default converter turns a received"
                            + " message with a text content type into a String, decoded with its content encoding, and any other"
                            + " message into a byte array; it sends a String as text, converts any other body to a byte array with"
                            + " the type converters, and never serializes or deserializes Java objects.")
    private MessageConverter messageConverter;
    @Metadata(label = "advanced",
              description = "A custom MessagePropertiesConverter of this component that maps the Camel message headers to and"
                            + " from the MessageProperties of a RabbitMQ message (org.springframework.amqp.core.MessageProperties)."
                            + " The default maps the CamelSpringRabbitmq headers to the message properties, and the other headers"
                            + " that the header filter strategy allows to the headers of the RabbitMQ message.")
    private MessagePropertiesConverter messagePropertiesConverter;
    @Metadata(label = "producer", javaType = "java.time.Duration", defaultValue = "30000",
              description = "The time in milliseconds that the producer waits for the reply to a request/reply (InOut) message,"
                            + " which it receives with RabbitMQ direct reply-to. When no reply arrives in time, the exchange fails"
                            + " with an AmqpReplyTimeoutException. 0 or a negative value waits forever: beware that every reply"
                            + " that never arrives then leaks memory.")
    private long replyTimeout = 30000;
    @Metadata(label = "consumer",
              description = "The name of the dead letter exchange. Auto-declare (autoDeclare, autoDeclareProducer) declares it,"
                            + " of the deadLetterExchangeType, and declares the queues with it as their x-dead-letter-exchange"
                            + " argument, so that RabbitMQ dead-letters to it the messages that are rejected without requeue (see"
                            + " rejectAndDontRequeue) or that expire. Without auto-declare, this option is not used.")
    private String deadLetterExchange;
    @Metadata(label = "consumer",
              description = "The name of the dead letter queue, which auto-declare declares as a durable queue and binds to the"
                            + " deadLetterExchange with the deadLetterRoutingKey. Only used together with deadLetterExchange.")
    private String deadLetterQueue;
    @Metadata(label = "consumer",
              description = "The routing key for the dead letter exchange (the x-dead-letter-routing-key of the consumer queue)."
                            + " An auto-declared deadLetterQueue is bound to the dead letter exchange with this routing key: it is"
                            + " required for a direct or topic dead letter exchange, and not needed for a fanout or headers one.")
    private String deadLetterRoutingKey;
    @Metadata(label = "consumer", defaultValue = "direct", enums = "direct,fanout,headers,topic",
              description = "The type of the dead letter exchange that auto-declare declares: direct, fanout, headers or topic.")
    private String deadLetterExchangeType = "direct";
    @Metadata(label = "consumer,advanced",
              description = "A custom Spring ErrorHandler that the listener container calls with the exceptions that the message"
                            + " listener throws, such as for a message that is rejected after the retries. By default the listener"
                            + " container uses a ConditionalRejectingErrorHandler.")
    private ErrorHandler errorHandler;
    @Metadata(label = "consumer,advanced", defaultValue = "" + DEFAULT_PREFETCH_COUNT,
              description = "The prefetch count (basic.qos) of each consumer: how many unacknowledged messages RabbitMQ sends to"
                            + " a consumer at a time. A high value improves throughput; after a reconnect, up to this many messages"
                            + " per consumer may be delivered again. Not used with acknowledgeMode NONE.")
    private int prefetchCount = DEFAULT_PREFETCH_COUNT;
    @Metadata(label = "consumer,advanced", javaType = "java.time.Duration", defaultValue = "" + DEFAULT_SHUTDOWN_TIMEOUT,
              description = "The time to wait for workers in milliseconds after the container is stopped. If any workers are active when the shutdown signal comes"
                            + " they will be allowed to finish processing as long as they can finish within this timeout.")
    private long shutdownTimeout = DEFAULT_SHUTDOWN_TIMEOUT;
    @Metadata(label = "consumer,advanced",
              description = "To use a custom factory for creating and configuring ListenerContainer to be used by the consumer for receiving messages")
    private ListenerContainerFactory listenerContainerFactory = new DefaultListenerContainerFactory();
    @Metadata(label = "advanced",
              description = "Whether the RabbitAdmin that Camel creates for auto-declaring ignores the exceptions of a"
                            + " declaration that fails, such as of a queue that exists with other arguments, so that the start does"
                            + " not fail: the consumer then binds and consumes such a queue by its name. Not used when the"
                            + " amqpAdmin option is set.")
    private boolean ignoreDeclarationExceptions;
    @Metadata(label = "consumer,advanced", defaultValue = DIRECT_MESSAGE_LISTENER_CONTAINER, enums = "DMLC,SMLC",
              description = "The type of the Spring AMQP listener container: DMLC (DirectMessageListenerContainer) calls the"
                            + " route on a thread of the RabbitMQ client, with concurrentConsumers consumers per queue; SMLC"
                            + " (SimpleMessageListenerContainer) calls it on its own consumer threads, each consuming from all the"
                            + " queues, and can add consumers up to maxConcurrentConsumers.")
    private String messageListenerContainerType = DIRECT_MESSAGE_LISTENER_CONTAINER;
    @Metadata(label = "consumer,advanced", defaultValue = "1",
              description = "The number of consumers: with DMLC, the consumers per queue; with SMLC, the consumers that each"
                            + " consume from all the queues. With more than one consumer, the messages are not processed in order.")
    private int concurrentConsumers = 1;
    @Metadata(label = "consumer,advanced",
              description = "The maximum number of consumers, up to which a SimpleMessageListenerContainer (SMLC) adds consumers"
                            + " when the load increases. Not used with DMLC. If not set, the number of consumers stays at"
                            + " concurrentConsumers.")
    private Integer maxConcurrentConsumers;
    @Metadata(label = "consumer,advanced", description = "A custom StatelessRetryOperationsInterceptor, such as one built with"
                                                         + " RetryInterceptorBuilder.stateless(), that the listener container uses to retry a message that the"
                                                         + " route failed to process. When it is set, maximumRetryAttempts, retryDelay and rejectAndDontRequeue"
                                                         + " are not used.")
    private StatelessRetryOperationsInterceptor retry;
    @Metadata(label = "consumer", defaultValue = "5",
              description = "How many times the consumer retries a message that the route failed to process. The retries run in"
                            + " the listener container, without a redelivery by RabbitMQ. The first try is not counted, so 5 means"
                            + " up to 6 tries; 0 or less means no retry. After the last try, rejectAndDontRequeue decides what"
                            + " happens to the message.")
    private int maximumRetryAttempts = 5;
    @Metadata(label = "consumer", defaultValue = "1000",
              description = "The delay in milliseconds between the retries of a message that the route failed to process (see"
                            + " maximumRetryAttempts), the same for every retry. 0 retries without a delay; a negative value fails"
                            + " the start of the consumer.")
    private int retryDelay = 1000;
    @Metadata(label = "consumer", defaultValue = "true",
              description = "What the consumer does with a message that the route still failed to process after the retries. If"
                            + " true, it rejects the message without requeue, so that RabbitMQ dead-letters it when the queue has a"
                            + " dead letter exchange (see deadLetterExchange), and discards it otherwise. If false, the message is"
                            + " dropped after the retries: Spring AMQP logs it and acknowledges it (with acknowledgeMode AUTO), so"
                            + " it is not requeued, and not dead-lettered either. To keep such messages, leave it true and configure"
                            + " a dead letter exchange (deadLetterExchange).")
    private boolean rejectAndDontRequeue = true;
    @Metadata(label = "producer", defaultValue = "false",
              description = "Whether to allow sending a message with a null body, which is then sent with an empty body. If"
                            + " false, the default message converter fails to send a null body with a MessageConversionException.")
    private boolean allowNullBody;
    @Metadata(label = "advanced",
              description = "The arguments of the elements that are auto-declared and of the consumers, for all the endpoints"
                            + " (the arg. options of an endpoint add to them), each key with the prefix of its element: exchange.,"
                            + " queue. and binding. for the exchange, the queues and their bindings; dlq.exchange., dlq.queue. and"
                            + " dlq.binding. for the dead letter exchange, queue and binding; and consumer. for the consumer"
                            + " arguments of basic.consume. The keys durable and autoDelete of the exchange, and durable,"
                            + " autoDelete and exclusive of a queue, set these flags (durable is true by default, the others"
                            + " false, except for a queue with a generated name, which is by default not durable, exclusive and"
                            + " auto-delete; when it is not exclusive, as with a CachingConnectionFactory in CONNECTION cache mode"
                            + " or an amqpAdmin on another connection factory, it is durable and auto-delete, as RabbitMQ deprecates"
                            + " queues that are neither durable nor exclusive; with queue.x-queue-type quorum or stream, it is"
                            + " durable, not exclusive and not auto-delete); the other keys are sent as arguments, such as"
                            + " queue.x-message-ttl=60000 for a message TTL of 60 seconds.")
    private Map<String, Object> args;

    private final Lock stopListenerContainerLock = new ReentrantLock();
    private ExecutorService stopListenerContainerExecutorService;

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        if (getHeaderFilterStrategy() == null) {
            setHeaderFilterStrategy(new SpringRabbitMQHeaderFilterStrategy());
        }
        if (messageConverter == null) {
            messageConverter = new DefaultMessageConverter(getCamelContext());
        }
        if (messagePropertiesConverter == null) {
            messagePropertiesConverter = new DefaultMessagePropertiesConverter();
        }
    }

    @Override
    protected void doStop() throws Exception {
        stopListenerContainerLock.lock();
        try {
            if (stopListenerContainerExecutorService != null) {
                // without waiting: the stop of a listener container that waits for the broker goes on in the background
                getCamelContext().getExecutorServiceManager().shutdown(stopListenerContainerExecutorService);
                stopListenerContainerExecutorService = null;
            }
        } finally {
            stopListenerContainerLock.unlock();
        }
        super.doStop();
    }

    /**
     * The thread pool that stops the listener containers of the consumers, so that they wait for a stop that waits for
     * the broker with a bound: a cached thread pool, as such a stop can take long.
     */
    ExecutorService getStopListenerContainerExecutorService() {
        stopListenerContainerLock.lock();
        try {
            if (stopListenerContainerExecutorService == null) {
                stopListenerContainerExecutorService = getCamelContext().getExecutorServiceManager()
                        .newCachedThreadPool(this, "SpringRabbitMQStopListenerContainer");
            }
            return stopListenerContainerExecutorService;
        } finally {
            stopListenerContainerLock.unlock();
        }
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        SpringRabbitMQEndpoint endpoint = new SpringRabbitMQEndpoint(uri, this, remaining);
        endpoint.setConnectionFactory(connectionFactory);
        endpoint.setTestConnectionOnStartup(testConnectionOnStartup);
        endpoint.setMessageConverter(messageConverter);
        messagePropertiesConverter.setHeaderFilterStrategy(getHeaderFilterStrategy());
        endpoint.setMessagePropertiesConverter(messagePropertiesConverter);
        endpoint.setAutoStartup(autoStartup);
        endpoint.setAutoDeclare(autoDeclare);
        endpoint.setAutoDeclareProducer(autoDeclareProducer);
        endpoint.setDeadLetterExchange(deadLetterExchange);
        endpoint.setDeadLetterExchangeType(deadLetterExchangeType);
        endpoint.setDeadLetterQueue(deadLetterQueue);
        endpoint.setDeadLetterRoutingKey(deadLetterRoutingKey);
        endpoint.setReplyTimeout(replyTimeout);
        endpoint.setPrefetchCount(prefetchCount);
        endpoint.setMessageListenerContainerType(messageListenerContainerType);
        endpoint.setConcurrentConsumers(concurrentConsumers);
        endpoint.setMaxConcurrentConsumers(maxConcurrentConsumers);
        endpoint.setRetry(retry);
        endpoint.setMaximumRetryAttempts(maximumRetryAttempts);
        endpoint.setRetryDelay(retryDelay);
        endpoint.setRejectAndDontRequeue(rejectAndDontRequeue);
        endpoint.setAllowNullBody(allowNullBody);

        if (args != null) {
            Map<String, Object> copy = new HashMap<>(args);
            Map<String, Object> extra = PropertiesHelper.extractProperties(parameters, ARG_PREFIX);
            copy.putAll(extra);
            endpoint.setArgs(copy);
        } else {
            endpoint.setArgs(PropertiesHelper.extractProperties(parameters, ARG_PREFIX));
        }
        setProperties(endpoint, parameters);

        return endpoint;
    }

    public ConnectionFactory getConnectionFactory() {
        return connectionFactory;
    }

    /**
     * The Spring AMQP ConnectionFactory to connect to RabbitMQ with, such as a CachingConnectionFactory. It must be set
     * on the component or the endpoint; the component uses the single ConnectionFactory in the registry when there is
     * one.
     */
    public void setConnectionFactory(ConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    public AmqpAdmin getAmqpAdmin() {
        return amqpAdmin;
    }

    /**
     * The AmqpAdmin, such as a RabbitAdmin, that declares the exchanges, queues and bindings when auto-declaring
     * (autoDeclare, autoDeclareProducer). The component uses the single AmqpAdmin in the registry when there is one;
     * otherwise Camel creates a RabbitAdmin on the connection factory of the endpoint.
     */
    public void setAmqpAdmin(AmqpAdmin amqpAdmin) {
        this.amqpAdmin = amqpAdmin;
    }

    public boolean isTestConnectionOnStartup() {
        return testConnectionOnStartup;
    }

    /**
     * Whether the consumers and producers test the connection to RabbitMQ when they start, by opening a connection with
     * the connection factory: if that fails, the start fails, so that Camel does not start without a connection to
     * RabbitMQ. Without it, a consumer starts while RabbitMQ is not available and keeps trying to connect.
     */
    public void setTestConnectionOnStartup(boolean testConnectionOnStartup) {
        this.testConnectionOnStartup = testConnectionOnStartup;
    }

    public MessageConverter getMessageConverter() {
        return messageConverter;
    }

    /**
     * A custom Spring AMQP MessageConverter that converts the message body to and from the body of a RabbitMQ message
     * (org.springframework.amqp.core.Message). The default converter turns a received message with a text content type
     * into a String, decoded with its content encoding, and any other message into a byte array; it sends a String as
     * text, converts any other body to a byte array with the type converters, and never serializes or deserializes Java
     * objects.
     */
    public void setMessageConverter(MessageConverter messageConverter) {
        this.messageConverter = messageConverter;
    }

    public MessagePropertiesConverter getMessagePropertiesConverter() {
        return messagePropertiesConverter;
    }

    /**
     * A custom MessagePropertiesConverter of this component that maps the Camel message headers to and from the
     * MessageProperties of a RabbitMQ message (org.springframework.amqp.core.MessageProperties). The default maps the
     * CamelSpringRabbitmq headers to the message properties, and the other headers that the header filter strategy
     * allows to the headers of the RabbitMQ message.
     */
    public void setMessagePropertiesConverter(MessagePropertiesConverter messagePropertiesConverter) {
        this.messagePropertiesConverter = messagePropertiesConverter;
    }

    public boolean isAutoStartup() {
        return autoStartup;
    }

    /**
     * Whether the consumer starts its listener container, and so consumes messages, when it starts. If false, the
     * listener container is started later, when the consumer is resumed.
     */
    public void setAutoStartup(boolean autoStartup) {
        this.autoStartup = autoStartup;
    }

    public boolean isAutoDeclare() {
        return autoDeclare;
    }

    /**
     * Whether the consumer declares the exchange (of the exchangeType), its queues and their bindings to the exchange
     * with the routing key, and the dead letter exchange and queue when they are configured, when it starts, and again
     * on every new connection of the connection factory (except with a CachingConnectionFactory in CONNECTION cache
     * mode). The exchange and the queues of the queues option are durable and not auto-delete, and a queue with a
     * generated name (without the queues option) is not durable, exclusive and auto-delete, unless the args option says
     * otherwise. The amqpAdmin of the component declares them, else a RabbitAdmin that Camel creates.
     */
    public void setAutoDeclare(boolean autoDeclare) {
        this.autoDeclare = autoDeclare;
    }

    public boolean isAutoDeclareProducer() {
        return autoDeclareProducer;
    }

    /**
     * Whether the producer declares the exchange, the queues and their bindings, and the dead letter exchange and queue
     * when they are configured, when it starts, as autoDeclare does for the consumer. Without the queues option, it
     * declares a queue with a generated name, which is not durable, exclusive and auto-delete (see args), so that
     * RabbitMQ deletes it when the connection closes: use skipDeclareQueue and skipBindQueue to declare the exchange
     * only.
     */
    public void setAutoDeclareProducer(boolean autoDeclareProducer) {
        this.autoDeclareProducer = autoDeclareProducer;
    }

    public String getDeadLetterExchange() {
        return deadLetterExchange;
    }

    /**
     * The name of the dead letter exchange. Auto-declare (autoDeclare, autoDeclareProducer) declares it, of the
     * deadLetterExchangeType, and declares the queues with it as their x-dead-letter-exchange argument, so that
     * RabbitMQ dead-letters to it the messages that are rejected without requeue (see rejectAndDontRequeue) or that
     * expire. Without auto-declare, this option is not used.
     */
    public void setDeadLetterExchange(String deadLetterExchange) {
        this.deadLetterExchange = deadLetterExchange;
    }

    public String getDeadLetterQueue() {
        return deadLetterQueue;
    }

    /**
     * The name of the dead letter queue, which auto-declare declares as a durable queue and binds to the
     * deadLetterExchange with the deadLetterRoutingKey. Only used together with deadLetterExchange.
     */
    public void setDeadLetterQueue(String deadLetterQueue) {
        this.deadLetterQueue = deadLetterQueue;
    }

    public String getDeadLetterRoutingKey() {
        return deadLetterRoutingKey;
    }

    /**
     * The routing key for the dead letter exchange (the x-dead-letter-routing-key of the consumer queue). An
     * auto-declared deadLetterQueue is bound to the dead letter exchange with this routing key: it is required for a
     * direct or topic dead letter exchange, and not needed for a fanout or headers one.
     */
    public void setDeadLetterRoutingKey(String deadLetterRoutingKey) {
        this.deadLetterRoutingKey = deadLetterRoutingKey;
    }

    public String getDeadLetterExchangeType() {
        return deadLetterExchangeType;
    }

    /**
     * The type of the dead letter exchange that auto-declare declares: direct, fanout, headers or topic.
     */
    public void setDeadLetterExchangeType(String deadLetterExchangeType) {
        this.deadLetterExchangeType = deadLetterExchangeType;
    }

    public ErrorHandler getErrorHandler() {
        return errorHandler;
    }

    /**
     * A custom Spring ErrorHandler that the listener container calls with the exceptions that the message listener
     * throws, such as for a message that is rejected after the retries. By default the listener container uses a
     * ConditionalRejectingErrorHandler.
     */
    public void setErrorHandler(ErrorHandler errorHandler) {
        this.errorHandler = errorHandler;
    }

    public int getPrefetchCount() {
        return prefetchCount;
    }

    /**
     * The prefetch count (basic.qos) of each consumer: how many unacknowledged messages RabbitMQ sends to a consumer at
     * a time. A high value improves throughput; after a reconnect, up to this many messages per consumer may be
     * delivered again. Not used with acknowledgeMode NONE.
     */
    public void setPrefetchCount(int prefetchCount) {
        this.prefetchCount = prefetchCount;
    }

    public long getReplyTimeout() {
        return replyTimeout;
    }

    /**
     * The time in milliseconds that the producer waits for the reply to a request/reply (InOut) message, which it
     * receives with RabbitMQ direct reply-to. When no reply arrives in time, the exchange fails with an
     * AmqpReplyTimeoutException. 0 or a negative value waits forever: beware that every reply that never arrives then
     * leaks memory.
     */
    public void setReplyTimeout(long replyTimeout) {
        this.replyTimeout = replyTimeout;
    }

    public long getShutdownTimeout() {
        return shutdownTimeout;
    }

    /**
     * The time to wait for workers in milliseconds after the container is stopped. If any workers are active when the
     * shutdown signal comes they will be allowed to finish processing as long as they can finish within this timeout.
     */
    public void setShutdownTimeout(long shutdownTimeout) {
        this.shutdownTimeout = shutdownTimeout;
    }

    public ListenerContainerFactory getListenerContainerFactory() {
        return listenerContainerFactory;
    }

    /**
     * To use a custom factory for creating and configuring ListenerContainer to be used by the consumer for receiving
     * messages
     */
    public void setListenerContainerFactory(ListenerContainerFactory listenerContainerFactory) {
        this.listenerContainerFactory = listenerContainerFactory;
    }

    public boolean isIgnoreDeclarationExceptions() {
        return ignoreDeclarationExceptions;
    }

    /**
     * Whether the RabbitAdmin that Camel creates for auto-declaring ignores the exceptions of a declaration that fails,
     * such as of a queue that exists with other arguments, so that the start does not fail: the consumer then binds and
     * consumes such a queue by its name. Not used when the amqpAdmin option is set.
     */
    public void setIgnoreDeclarationExceptions(boolean ignoreDeclarationExceptions) {
        this.ignoreDeclarationExceptions = ignoreDeclarationExceptions;
    }

    public String getMessageListenerContainerType() {
        return messageListenerContainerType;
    }

    /**
     * The type of the Spring AMQP listener container: DMLC (DirectMessageListenerContainer) calls the route on a thread
     * of the RabbitMQ client, with concurrentConsumers consumers per queue; SMLC (SimpleMessageListenerContainer) calls
     * it on its own consumer threads, each consuming from all the queues, and can add consumers up to
     * maxConcurrentConsumers.
     */
    public void setMessageListenerContainerType(String messageListenerContainerType) {
        this.messageListenerContainerType = messageListenerContainerType;
    }

    public int getConcurrentConsumers() {
        return concurrentConsumers;
    }

    /**
     * The number of consumers: with DMLC, the consumers per queue; with SMLC, the consumers that each consume from all
     * the queues. With more than one consumer, the messages are not processed in order.
     */
    public void setConcurrentConsumers(int concurrentConsumers) {
        this.concurrentConsumers = concurrentConsumers;
    }

    public Integer getMaxConcurrentConsumers() {
        return maxConcurrentConsumers;
    }

    /**
     * The maximum number of consumers, up to which a SimpleMessageListenerContainer (SMLC) adds consumers when the load
     * increases. Not used with DMLC. If not set, the number of consumers stays at concurrentConsumers.
     */
    public void setMaxConcurrentConsumers(Integer maxConcurrentConsumers) {
        this.maxConcurrentConsumers = maxConcurrentConsumers;
    }

    public StatelessRetryOperationsInterceptor getRetry() {
        return retry;
    }

    /**
     * A custom StatelessRetryOperationsInterceptor, such as one built with RetryInterceptorBuilder.stateless(), that
     * the listener container uses to retry a message that the route failed to process. When it is set,
     * maximumRetryAttempts, retryDelay and rejectAndDontRequeue are not used.
     */
    public void setRetry(StatelessRetryOperationsInterceptor retry) {
        this.retry = retry;
    }

    public int getMaximumRetryAttempts() {
        return maximumRetryAttempts;
    }

    /**
     * How many times the consumer retries a message that the route failed to process. The retries run in the listener
     * container, without a redelivery by RabbitMQ. The first try is not counted, so 5 means up to 6 tries; 0 or less
     * means no retry. After the last try, rejectAndDontRequeue decides what happens to the message.
     */
    public void setMaximumRetryAttempts(int maximumRetryAttempts) {
        this.maximumRetryAttempts = maximumRetryAttempts;
    }

    public int getRetryDelay() {
        return retryDelay;
    }

    /**
     * The delay in milliseconds between the retries of a message that the route failed to process (see
     * maximumRetryAttempts), the same for every retry. 0 retries without a delay; a negative value fails the start of
     * the consumer.
     */
    public void setRetryDelay(int retryDelay) {
        this.retryDelay = retryDelay;
    }

    public boolean isRejectAndDontRequeue() {
        return rejectAndDontRequeue;
    }

    /**
     * What the consumer does with a message that the route still failed to process after the retries. If true, it
     * rejects the message without requeue, so that RabbitMQ dead-letters it when the queue has a dead letter exchange
     * (see deadLetterExchange), and discards it otherwise. If false, the message is dropped after the retries: Spring
     * AMQP logs it and acknowledges it (with acknowledgeMode AUTO), so it is not requeued, and not dead-lettered
     * either. To keep such messages, leave it true and configure a dead letter exchange (deadLetterExchange).
     */
    public void setRejectAndDontRequeue(boolean rejectAndDontRequeue) {
        this.rejectAndDontRequeue = rejectAndDontRequeue;
    }

    public boolean isAllowNullBody() {
        return allowNullBody;
    }

    /**
     * Whether to allow sending a message with a null body, which is then sent with an empty body. If false, the default
     * message converter fails to send a null body with a MessageConversionException.
     */
    public void setAllowNullBody(boolean allowNullBody) {
        this.allowNullBody = allowNullBody;
    }

    public Map<String, Object> getArgs() {
        return args;
    }

    /**
     * The arguments of the elements that are auto-declared and of the consumers, for all the endpoints (the arg.
     * options of an endpoint add to them), each key with the prefix of its element: exchange., queue. and binding. for
     * the exchange, the queues and their bindings; dlq.exchange., dlq.queue. and dlq.binding. for the dead letter
     * exchange, queue and binding; and consumer. for the consumer arguments of basic.consume. The keys durable and
     * autoDelete of the exchange, and durable, autoDelete and exclusive of a queue, set these flags (durable is true by
     * default, the others false, except for a queue with a generated name, which is by default not durable, exclusive
     * and auto-delete; when it is not exclusive, as with a CachingConnectionFactory in CONNECTION cache mode or an
     * amqpAdmin on another connection factory, it is durable and auto-delete, as RabbitMQ deprecates queues that are
     * neither durable nor exclusive; with queue.x-queue-type quorum or stream, it is durable, not exclusive and not
     * auto-delete); the other keys are sent as arguments, such as queue.x-message-ttl=60000 for a message TTL of 60
     * seconds.
     */
    public void setArgs(Map<String, Object> args) {
        this.args = args;
    }
}
