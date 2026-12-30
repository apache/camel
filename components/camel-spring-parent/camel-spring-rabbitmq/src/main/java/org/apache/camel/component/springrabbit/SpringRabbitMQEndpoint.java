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

import java.util.List;
import java.util.Map;

import org.apache.camel.AsyncEndpoint;
import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Exchange;
import org.apache.camel.PollingConsumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.PropertiesHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Base64UrlNamingStrategy;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.ExchangeTypes;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.AsyncRabbitTemplate;
import org.springframework.amqp.rabbit.config.StatelessRetryOperationsInterceptor;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.AbstractMessageListenerContainer;
import org.springframework.amqp.support.converter.MessageConverter;

import static org.apache.camel.component.springrabbit.SpringRabbitMQConstants.DIRECT_MESSAGE_LISTENER_CONTAINER;

/**
 * Send and receive messages from RabbitMQ using Spring AMQP.
 */
@UriEndpoint(firstVersion = "3.8.0", scheme = "spring-rabbitmq", title = "Spring RabbitMQ",
             syntax = "spring-rabbitmq:exchangeName",
             category = { Category.MESSAGING }, headersClass = SpringRabbitMQConstants.class)
@BodyTypes(consumerOut = @BodyType(value = { Carrier.TEXT, Carrier.BYTES }, dependsOn = "messageConverter",
                                   description = "A String when the content type starts with text, as for text this"
                                                 + " component sends; a byte array otherwise, JSON and Java serialized objects"
                                                 + " too, which are not deserialized"),
           consumerReply = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                     dependsOn = "messageConverter",
                                     byOption = @BodyType.When(option = "allowNullBody", value = "true",
                                                               carriers = {
                                                                       Carrier.NULL, Carrier.TEXT, Carrier.BYTES,
                                                                       Carrier.STREAM, Carrier.FILE }),
                                     description = "The reply to a message with a reply-to, converted as the producer"
                                                   + " converts a body: a Map or a POJO fails"),
           producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  dependsOn = "messageConverter",
                                  byOption = @BodyType.When(option = "allowNullBody", value = "true",
                                                            carriers = {
                                                                    Carrier.NULL, Carrier.TEXT, Carrier.BYTES,
                                                                    Carrier.STREAM, Carrier.FILE }),
                                  description = "Text, bytes, a stream or a file, sent as a byte array, text as text/plain"
                                                + " unless the CamelSpringRabbitmqContentType header says another type. A Map"
                                                + " or a POJO fails, as it is not serialized: marshal it first"),
           producerOut = @BodyType(value = Carrier.UNKNOWN,
                                   byOption = {
                                           @BodyType.When(option = "exchangePattern", value = "InOnly",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "disableReplyTo", value = "true",
                                                          carriers = Carrier.UNCHANGED) },
                                   description = "Unchanged for a message that expects no reply (InOnly). A message that"
                                                 + " expects one (InOut) gets the body of the reply as the consumer gives it:"
                                                 + " a String for a text content type, a byte array otherwise"))
public class SpringRabbitMQEndpoint extends DefaultEndpoint implements AsyncEndpoint, EndpointServiceLocation {

    public static final String ARG_PREFIX = "arg.";
    public static final String CONSUMER_ARG_PREFIX = "consumer.";
    public static final String EXCHANGE_ARG_PREFIX = "exchange.";
    public static final String QUEUE_ARG_PREFIX = "queue.";
    public static final String BINDING_ARG_PREFIX = "binding.";
    public static final String DLQ_EXCHANGE_ARG_PREFIX = "dlq.exchange.";
    public static final String DLQ_QUEUE_ARG_PREFIX = "dlq.queue.";
    public static final String DLQ_BINDING_PREFIX = "dlq.binding.";

    private static final List<String> VALID_ARG_PREFIXES = List.of(
            CONSUMER_ARG_PREFIX, EXCHANGE_ARG_PREFIX, QUEUE_ARG_PREFIX, BINDING_ARG_PREFIX,
            DLQ_EXCHANGE_ARG_PREFIX, DLQ_QUEUE_ARG_PREFIX, DLQ_BINDING_PREFIX);

    private static final Logger LOG = LoggerFactory.getLogger(SpringRabbitMQEndpoint.class);

    @UriPath
    @Metadata(required = true,
              description = "The exchange name determines the exchange to which the produced messages will be sent to."
                            + " In the case of consumers, the exchange name determines the exchange the queue will be bound to."
                            + " Note: to use default exchange then do not use empty name, but use default instead.")
    private String exchangeName;
    @UriParam(label = "consumer", defaultValue = "direct", enums = "direct,fanout,headers,topic",
              description = "The type of the exchange that auto-declare (autoDeclare, autoDeclareProducer) declares: direct,"
                            + " fanout, headers or topic.")
    private String exchangeType = "direct";
    @UriParam(label = "common", endpointIdentity = true,
              description = "The routing key. The producer sends the messages with it, unless the"
                            + " CamelSpringRabbitmqRoutingOverrideKey header is set, and auto-declare binds the queues to the"
                            + " exchange with it. With the default exchange, it is the name of the queue to send to. The default is"
                            + " empty, which suits a fanout or headers exchange.")
    private String routingKey = "";
    @UriParam(label = "common",
              description = "The Spring AMQP ConnectionFactory to connect to RabbitMQ with, such as a CachingConnectionFactory."
                            + " It must be set on the component or the endpoint; the component uses the single ConnectionFactory in"
                            + " the registry when there is one.")
    private ConnectionFactory connectionFactory;
    @UriParam(label = "common", endpointIdentity = true,
              description = "The names of the queues, separated by comma. The consumer consumes from them, and auto-declare"
                            + " declares them and binds them to the exchange. The producer sends to the exchange, not to the"
                            + " queues: it only declares them, with autoDeclareProducer. A polling consumer (pollEnrich) receives"
                            + " from a single queue. Without queues, the consumer consumes a queue with a generated name"
                            + " (spring.gen-...), which autoDeclare declares as not durable, exclusive and auto-delete (see args).")
    private String queues;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer starts its listener container, and so consumes messages, when it starts. If"
                            + " false, the listener container is started later, when the consumer is resumed.")
    private boolean autoStartup = true;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer declares the exchange (of the exchangeType), its queues and their bindings to"
                            + " the exchange with the routing key, and the dead letter exchange and queue when they are configured,"
                            + " when it starts, and again on every new connection of the connection factory (except with a"
                            + " CachingConnectionFactory in CONNECTION cache mode). The exchange and the queues of the queues"
                            + " option are durable and not auto-delete, and a queue with a generated name (without the queues"
                            + " option) is not durable, exclusive and auto-delete, unless the args option says otherwise. The"
                            + " amqpAdmin of the component declares them, else a RabbitAdmin that Camel creates.")
    private boolean autoDeclare = true;
    @UriParam(label = "consumer",
              description = "Whether the consumer processes the exchange asynchronously, with the asynchronous routing engine."
                            + " When the route continues on another thread, the listener container then takes the next message"
                            + " while the previous one is still being processed, so the messages may be processed out of order, and"
                            + " it acknowledges the message (acknowledgeMode AUTO) before its processing is done, so that a failure"
                            + " is not retried or rejected but handled by the exception handler of the consumer. If false (the"
                            + " default), the exchange is fully processed before the next message is taken.")
    private boolean asyncConsumer;
    @UriParam(description = "Whether the consumers and producers test the connection to RabbitMQ when they start, by opening a"
                            + " connection with the connection factory: if that fails, the start fails, so that Camel does not"
                            + " start without a connection to RabbitMQ. Without it, a consumer starts while RabbitMQ is not"
                            + " available and keeps trying to connect.")
    private boolean testConnectionOnStartup;
    @UriParam(label = "advanced",
              description = "A custom Spring AMQP MessageConverter that converts the message body to and from the body of a"
                            + " RabbitMQ message (org.springframework.amqp.core.Message). The default converter turns a received"
                            + " message with a text content type into a String, decoded with its content encoding, and any other"
                            + " message into a byte array; it sends a String as text, converts any other body to a byte array with"
                            + " the type converters, and never serializes or deserializes Java objects.")
    private MessageConverter messageConverter;
    @UriParam(label = "advanced",
              description = "A custom MessagePropertiesConverter of this component that maps the Camel message headers to and"
                            + " from the MessageProperties of a RabbitMQ message (org.springframework.amqp.core.MessageProperties)."
                            + " The default maps the CamelSpringRabbitmq headers to the message properties, and the other headers"
                            + " that the header filter strategy allows to the headers of the RabbitMQ message.")
    private MessagePropertiesConverter messagePropertiesConverter;
    @UriParam(label = "advanced", prefix = ARG_PREFIX, multiValue = true,
              description = "The arguments of the elements that are auto-declared and of the consumers, each with the prefix of"
                            + " its element: arg.exchange., arg.queue. and arg.binding. for the exchange, the queues and their"
                            + " bindings; arg.dlq.exchange., arg.dlq.queue. and arg.dlq.binding. for the dead letter exchange,"
                            + " queue and binding; and arg.consumer. for the consumer arguments of basic.consume. The keys durable"
                            + " and autoDelete of the exchange, and durable, autoDelete and exclusive of a queue, set these flags"
                            + " (durable is true by default, the others false, except for a queue with a generated name, which is"
                            + " by default not durable, exclusive and auto-delete; when it is not exclusive, as with a"
                            + " CachingConnectionFactory in CONNECTION cache mode or an amqpAdmin on another connection factory,"
                            + " it is durable and auto-delete, as RabbitMQ deprecates queues that are neither durable nor"
                            + " exclusive; with arg.queue.x-queue-type quorum or stream, it is durable, not exclusive and not"
                            + " auto-delete); the other keys are sent as arguments, such as arg.queue.x-message-ttl=60000 for a"
                            + " message TTL of 60 seconds.")
    private Map<String, Object> args;
    @UriParam(label = "consumer",
              description = "How the listener container acknowledges the messages. AUTO (the default) acknowledges a message when"
                            + " the route processed it, and when the route failed after the retries, rejects or drops it (see"
                            + " rejectAndDontRequeue). MANUAL leaves it to the route, which acknowledges with basicAck on the"
                            + " Channel of the CamelSpringRabbitmqChannel exchange property and the CamelSpringRabbitmqDeliveryTag"
                            + " header. NONE consumes with auto-ack: RabbitMQ considers each message acknowledged as soon as it"
                            + " delivers it.")
    private AcknowledgeMode acknowledgeMode = AcknowledgeMode.AUTO;
    @UriParam(label = "consumer",
              description = "Whether the consumers are exclusive (the exclusive flag of basic.consume): RabbitMQ then lets no"
                            + " other consumer consume from the queue. Requires concurrentConsumers 1. For an exclusive queue, use"
                            + " arg.queue.exclusive=true instead.")
    private boolean exclusive;
    @UriParam(label = "consumer",
              description = "Whether the consumers are no-local (the no-local flag of basic.consume), so that they do not receive"
                            + " the messages published on the same connection. RabbitMQ does not implement this flag and ignores"
                            + " it.")
    private boolean noLocal;
    @UriParam(label = "common",
              description = "The name of the dead letter exchange. Auto-declare (autoDeclare, autoDeclareProducer) declares it,"
                            + " of the deadLetterExchangeType, and declares the queues with it as their x-dead-letter-exchange"
                            + " argument, so that RabbitMQ dead-letters to it the messages that are rejected without requeue (see"
                            + " rejectAndDontRequeue) or that expire. Without auto-declare, this option is not used.")
    private String deadLetterExchange;
    @UriParam(label = "common",
              description = "The name of the dead letter queue, which auto-declare declares as a durable queue and binds to the"
                            + " deadLetterExchange with the deadLetterRoutingKey. Only used together with deadLetterExchange.")
    private String deadLetterQueue;
    @UriParam(label = "common",
              description = "The routing key for the dead letter exchange (the x-dead-letter-routing-key of the consumer queue)."
                            + " An auto-declared deadLetterQueue is bound to the dead letter exchange with this routing key: it is"
                            + " required for a direct or topic dead letter exchange, and not needed for a fanout or headers one.")
    private String deadLetterRoutingKey;
    @UriParam(label = "common", defaultValue = "direct", enums = "direct,fanout,headers,topic",
              description = "The type of the dead letter exchange that auto-declare declares: direct, fanout, headers or topic.")
    private String deadLetterExchangeType = "direct";
    @UriParam(label = "common",
              description = "Whether to ignore the reply-to of the messages. The consumer then sends no reply to a message that"
                            + " has a reply-to, for example because another part of the route sends the reply. The producer then"
                            + " sends an InOut exchange as InOnly, without waiting for a reply.")
    private boolean disableReplyTo;
    @UriParam(label = "producer",
              description = "Whether the producer declares the exchange, the queues and their bindings, and the dead letter"
                            + " exchange and queue when they are configured, when it starts, as autoDeclare does for the consumer."
                            + " Without the queues option, it declares a queue with a generated name, which is not durable,"
                            + " exclusive and auto-delete (see args), so that RabbitMQ deletes it when the connection closes: use"
                            + " skipDeclareQueue and skipBindQueue to declare the exchange only.")
    private boolean autoDeclareProducer;
    @UriParam(label = "producer",
              description = "Whether auto-declare (autoDeclare, autoDeclareProducer) skips declaring the exchange and declares"
                            + " only the queues and their bindings, for an exchange that exists already.")
    private boolean skipDeclareExchange;
    @UriParam(label = "producer",
              description = "Whether auto-declare (autoDeclare, autoDeclareProducer) skips declaring the queues, for queues that"
                            + " exist already. They are still bound to the exchange, unless skipBindQueue is true; without the queues"
                            + " option, there is no queue to bind, and only the exchange is declared.")
    private boolean skipDeclareQueue;
    @UriParam(label = "producer",
              description = "Whether auto-declare (autoDeclare, autoDeclareProducer) skips binding the queues to the exchange.")
    private boolean skipBindQueue;
    @UriParam(label = "producer", javaType = "java.time.Duration", defaultValue = "30000",
              description = "The time in milliseconds that the producer waits for the reply to a request/reply (InOut) message,"
                            + " which it receives with RabbitMQ direct reply-to. When no reply arrives in time, the exchange fails"
                            + " with an AmqpReplyTimeoutException. 0 or a negative value waits forever: beware that every reply"
                            + " that never arrives then leaks memory.")
    private long replyTimeout = 30000;
    @UriParam(label = "producer", javaType = "java.time.Duration", defaultValue = "5000",
              description = "The time in milliseconds that the producer waits for RabbitMQ to confirm a message sent InOnly, when"
                            + " it waits for publisher confirms (see confirm). When no confirm arrives in time, the exchange fails"
                            + " with an AmqpTimeoutException; a message that RabbitMQ negatively acknowledges fails too. 0 or a"
                            + " negative value waits forever.")
    private long confirmTimeout = 5000;
    @UriParam(label = "producer", enums = "auto,enabled,disabled", defaultValue = "auto",
              description = "Whether the producer waits for RabbitMQ to confirm each message sent InOnly (publisher confirms), up"
                            + " to the confirmTimeout: auto waits when the connection factory has publisher confirms (simple or"
                            + " correlated), enabled always waits and needs a connection factory with publisher confirms, and"
                            + " disabled never waits. A message sent InOut is not confirmed.")
    private String confirm = "auto";
    @UriParam(label = "producer", defaultValue = "false",
              description = "Whether to send the messages on the publisher connection of the connection factory, a separate"
                            + " connection from the one of the consumers, so that a publisher that RabbitMQ blocks does not block"
                            + " the consumers. The consumer sends its replies this way too.")
    private boolean usePublisherConnection;
    @UriParam(label = "producer", defaultValue = "false",
              description = "Whether to allow sending a message with a null body, which is then sent with an empty body. If"
                            + " false, the default message converter fails to send a null body with a MessageConversionException.")
    private boolean allowNullBody;
    @UriParam(defaultValue = "false", label = "advanced",
              description = "Whether the consumer processes each exchange synchronously, also when asyncConsumer is enabled. The"
                            + " producer does not use this option.")
    private boolean synchronous;
    @UriParam(label = "consumer,advanced",
              description = "The prefetch count (basic.qos) of each consumer: how many unacknowledged messages RabbitMQ sends to"
                            + " a consumer at a time. A high value improves throughput; after a reconnect, up to this many messages"
                            + " per consumer may be delivered again. Not used with acknowledgeMode NONE. The default is the"
                            + " prefetchCount of the component, 250.")
    private Integer prefetchCount;
    @UriParam(label = "consumer,advanced", defaultValue = DIRECT_MESSAGE_LISTENER_CONTAINER, enums = "DMLC,SMLC",
              description = "The type of the Spring AMQP listener container: DMLC (DirectMessageListenerContainer) calls the"
                            + " route on a thread of the RabbitMQ client, with concurrentConsumers consumers per queue; SMLC"
                            + " (SimpleMessageListenerContainer) calls it on its own consumer threads, each consuming from all the"
                            + " queues, and can add consumers up to maxConcurrentConsumers.")
    private String messageListenerContainerType = DIRECT_MESSAGE_LISTENER_CONTAINER;
    @UriParam(label = "consumer,advanced",
              description = "The number of consumers: with DMLC, the consumers per queue; with SMLC, the consumers that each"
                            + " consume from all the queues. With more than one consumer, the messages are not processed in order."
                            + " The default is the concurrentConsumers of the component, 1.")
    private Integer concurrentConsumers;
    @UriParam(label = "consumer,advanced",
              description = "The maximum number of consumers, up to which a SimpleMessageListenerContainer (SMLC) adds consumers"
                            + " when the load increases. Not used with DMLC. If not set, the number of consumers stays at"
                            + " concurrentConsumers.")
    private Integer maxConcurrentConsumers;
    @UriParam(label = "consumer,advanced", description = "A custom StatelessRetryOperationsInterceptor, such as one built with"
                                                         + " RetryInterceptorBuilder.stateless(), that the listener container uses to retry a message that the"
                                                         + " route failed to process. When it is set, maximumRetryAttempts, retryDelay and rejectAndDontRequeue"
                                                         + " are not used.")
    private StatelessRetryOperationsInterceptor retry;
    @UriParam(label = "consumer", defaultValue = "5",
              description = "How many times the consumer retries a message that the route failed to process. The retries run in"
                            + " the listener container, without a redelivery by RabbitMQ. The first try is not counted, so 5 means"
                            + " up to 6 tries; 0 or less means no retry. After the last try, rejectAndDontRequeue decides what"
                            + " happens to the message.")
    private int maximumRetryAttempts = 5;
    @UriParam(label = "consumer", defaultValue = "1000",
              description = "The delay in milliseconds between the retries of a message that the route failed to process (see"
                            + " maximumRetryAttempts), the same for every retry. 0 retries without a delay; a negative value fails"
                            + " the start of the consumer.")
    private int retryDelay = 1000;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "What the consumer does with a message that the route still failed to process after the retries. If"
                            + " true, it rejects the message without requeue, so that RabbitMQ dead-letters it when the queue has a"
                            + " dead letter exchange (see deadLetterExchange), and discards it otherwise. If false, the message is"
                            + " dropped after the retries: Spring AMQP logs it and acknowledges it (with acknowledgeMode AUTO), so"
                            + " it is not requeued, and not dead-lettered either. To keep such messages, leave it true and configure"
                            + " a dead letter exchange (deadLetterExchange).")
    private boolean rejectAndDontRequeue = true;

    public SpringRabbitMQEndpoint(String endpointUri, Component component, String exchangeName) {
        super(endpointUri, component);
        this.exchangeName = exchangeName;
    }

    @Override
    public SpringRabbitMQComponent getComponent() {
        return (SpringRabbitMQComponent) super.getComponent();
    }

    @Override
    protected void doInit() throws Exception {
        if (allowNullBody) {
            // need to wrap message converter in allow null
            messageConverter = new AllowNullBodyMessageConverter(messageConverter);
        }
        warnOnUnknownArgs();
    }

    private void warnOnUnknownArgs() {
        if (args == null || args.isEmpty()) {
            return;
        }
        for (String key : args.keySet()) {
            if (SpringRabbitMQConstants.DEAD_LETTER_EXCHANGE.equals(key)
                    || SpringRabbitMQConstants.DEAD_LETTER_ROUTING_KEY.equals(key)) {
                continue;
            }
            boolean known = false;
            for (String prefix : VALID_ARG_PREFIXES) {
                if (key.startsWith(prefix)) {
                    known = true;
                    break;
                }
            }
            if (!known) {
                LOG.warn("Unknown arg '{}' on endpoint {} will be ignored. Valid prefixes are: {}",
                        key, this, String.join(", ", VALID_ARG_PREFIXES));
            }
        }
    }

    private ConnectionFactory requireConnectionFactory() {
        ConnectionFactory cf = getConnectionFactory();
        if (cf == null) {
            throw new IllegalArgumentException(
                    "ConnectionFactory must be configured on the spring-rabbitmq endpoint"
                                               + " (set the connectionFactory option or register a single"
                                               + " org.springframework.amqp.rabbit.connection.ConnectionFactory bean for autowiring)");
        }
        return cf;
    }

    @Override
    public String getServiceUrl() {
        int port = 0;
        String host = null;
        if (getConnectionFactory() != null) {
            host = getConnectionFactory().getHost();
            port = getConnectionFactory().getPort();
        }
        if (host != null) {
            return host + ":" + port;
        }
        return null;
    }

    @Override
    public String getServiceProtocol() {
        return "amqp";
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        String un = null;
        if (getConnectionFactory() != null) {
            un = getConnectionFactory().getUsername();
        }
        if (un != null) {
            return Map.of("username", un);
        }
        return null;
    }

    public String getExchangeName() {
        return exchangeName;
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

    public String getQueues() {
        return queues;
    }

    /**
     * The names of the queues, separated by comma. The consumer consumes from them, and auto-declare declares them and
     * binds them to the exchange. The producer sends to the exchange, not to the queues: it only declares them, with
     * autoDeclareProducer. A polling consumer (pollEnrich) receives from a single queue. Without queues, the consumer
     * consumes a queue with a generated name (spring.gen-...), which autoDeclare declares as not durable, exclusive and
     * auto-delete (see args).
     */
    public void setQueues(String queues) {
        this.queues = queues;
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

    public boolean isSkipDeclareExchange() {
        return skipDeclareExchange;
    }

    /**
     * Whether auto-declare (autoDeclare, autoDeclareProducer) skips declaring the exchange and declares only the queues
     * and their bindings, for an exchange that exists already.
     */
    public void setSkipDeclareExchange(boolean skipDeclareExchange) {
        this.skipDeclareExchange = skipDeclareExchange;
    }

    public boolean isSkipDeclareQueue() {
        return skipDeclareQueue;
    }

    /**
     * Whether auto-declare (autoDeclare, autoDeclareProducer) skips declaring the queues, for queues that exist
     * already. They are still bound to the exchange, unless skipBindQueue is true; without the queues option, there is
     * no queue to bind, and only the exchange is declared.
     */
    public void setSkipDeclareQueue(boolean skipDeclareQueue) {
        this.skipDeclareQueue = skipDeclareQueue;
    }

    public boolean isSkipBindQueue() {
        return skipBindQueue;
    }

    /**
     * Whether auto-declare (autoDeclare, autoDeclareProducer) skips binding the queues to the exchange.
     */
    public void setSkipBindQueue(boolean skipBindQueue) {
        this.skipBindQueue = skipBindQueue;
    }

    public boolean isAsyncConsumer() {
        return asyncConsumer;
    }

    /**
     * Whether the consumer processes the exchange asynchronously, with the asynchronous routing engine. When the route
     * continues on another thread, the listener container then takes the next message while the previous one is still
     * being processed, so the messages may be processed out of order, and it acknowledges the message (acknowledgeMode
     * AUTO) before its processing is done, so that a failure is not retried or rejected but handled by the exception
     * handler of the consumer. If false (the default), the exchange is fully processed before the next message is
     * taken.
     */
    public void setAsyncConsumer(boolean asyncConsumer) {
        this.asyncConsumer = asyncConsumer;
    }

    public String getRoutingKey() {
        return routingKey;
    }

    /**
     * The routing key. The producer sends the messages with it, unless the CamelSpringRabbitmqRoutingOverrideKey header
     * is set, and auto-declare binds the queues to the exchange with it. With the default exchange, it is the name of
     * the queue to send to. The default is empty, which suits a fanout or headers exchange.
     */
    public void setRoutingKey(String routingKey) {
        this.routingKey = routingKey;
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

    public String getExchangeType() {
        return exchangeType;
    }

    /**
     * The type of the exchange that auto-declare (autoDeclare, autoDeclareProducer) declares: direct, fanout, headers
     * or topic.
     */
    public void setExchangeType(String exchangeType) {
        this.exchangeType = exchangeType;
    }

    public Map<String, Object> getArgs() {
        return args;
    }

    /**
     * The arguments of the elements that are auto-declared and of the consumers, each with the prefix of its element:
     * arg.exchange., arg.queue. and arg.binding. for the exchange, the queues and their bindings; arg.dlq.exchange.,
     * arg.dlq.queue. and arg.dlq.binding. for the dead letter exchange, queue and binding; and arg.consumer. for the
     * consumer arguments of basic.consume. The keys durable and autoDelete of the exchange, and durable, autoDelete and
     * exclusive of a queue, set these flags (durable is true by default, the others false, except for a queue with a
     * generated name, which is by default not durable, exclusive and auto-delete; when it is not exclusive, as with a
     * CachingConnectionFactory in CONNECTION cache mode or an amqpAdmin on another connection factory, it is durable
     * and auto-delete, as RabbitMQ deprecates queues that are neither durable nor exclusive; with
     * arg.queue.x-queue-type quorum or stream, it is durable, not exclusive and not auto-delete); the other keys are
     * sent as arguments, such as arg.queue.x-message-ttl=60000 for a message TTL of 60 seconds.
     */
    public void setArgs(Map<String, Object> args) {
        this.args = args;
    }

    public AcknowledgeMode getAcknowledgeMode() {
        return acknowledgeMode;
    }

    /**
     * How the listener container acknowledges the messages. AUTO (the default) acknowledges a message when the route
     * processed it, and when the route failed after the retries, rejects or drops it (see rejectAndDontRequeue). MANUAL
     * leaves it to the route, which acknowledges with basicAck on the Channel of the CamelSpringRabbitmqChannel
     * exchange property and the CamelSpringRabbitmqDeliveryTag header. NONE consumes with auto-ack: RabbitMQ considers
     * each message acknowledged as soon as it delivers it.
     */
    public void setAcknowledgeMode(AcknowledgeMode acknowledgeMode) {
        this.acknowledgeMode = acknowledgeMode;
    }

    public boolean isExclusive() {
        return exclusive;
    }

    /**
     * Whether the consumers are exclusive (the exclusive flag of basic.consume): RabbitMQ then lets no other consumer
     * consume from the queue. Requires concurrentConsumers 1. For an exclusive queue, use arg.queue.exclusive=true
     * instead.
     */
    public void setExclusive(boolean exclusive) {
        this.exclusive = exclusive;
    }

    public boolean isNoLocal() {
        return noLocal;
    }

    /**
     * Whether the consumers are no-local (the no-local flag of basic.consume), so that they do not receive the messages
     * published on the same connection. RabbitMQ does not implement this flag and ignores it.
     */
    public void setNoLocal(boolean noLocal) {
        this.noLocal = noLocal;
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

    public boolean isDisableReplyTo() {
        return disableReplyTo;
    }

    /**
     * Whether to ignore the reply-to of the messages. The consumer then sends no reply to a message that has a
     * reply-to, for example because another part of the route sends the reply. The producer then sends an InOut
     * exchange as InOnly, without waiting for a reply.
     */
    public void setDisableReplyTo(boolean disableReplyTo) {
        this.disableReplyTo = disableReplyTo;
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

    public long getConfirmTimeout() {
        return confirmTimeout;
    }

    /**
     * The time in milliseconds that the producer waits for RabbitMQ to confirm a message sent InOnly, when it waits for
     * publisher confirms (see confirm). When no confirm arrives in time, the exchange fails with an
     * AmqpTimeoutException; a message that RabbitMQ negatively acknowledges fails too. 0 or a negative value waits
     * forever.
     */
    public void setConfirmTimeout(long confirmTimeout) {
        this.confirmTimeout = confirmTimeout;
    }

    public String getConfirm() {
        return confirm;
    }

    /**
     * Whether the producer waits for RabbitMQ to confirm each message sent InOnly (publisher confirms), up to the
     * confirmTimeout: auto waits when the connection factory has publisher confirms (simple or correlated), enabled
     * always waits and needs a connection factory with publisher confirms, and disabled never waits. A message sent
     * InOut is not confirmed.
     */
    public void setConfirm(String confirm) {
        this.confirm = confirm;
    }

    public boolean isUsePublisherConnection() {
        return usePublisherConnection;
    }

    /**
     * Whether to send the messages on the publisher connection of the connection factory, a separate connection from
     * the one of the consumers, so that a publisher that RabbitMQ blocks does not block the consumers. The consumer
     * sends its replies this way too.
     */
    public void setUsePublisherConnection(boolean usePublisherConnection) {
        this.usePublisherConnection = usePublisherConnection;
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

    public boolean isSynchronous() {
        return synchronous;
    }

    /**
     * Whether the consumer processes each exchange synchronously, also when asyncConsumer is enabled. The producer does
     * not use this option.
     */
    public void setSynchronous(boolean synchronous) {
        this.synchronous = synchronous;
    }

    public Integer getPrefetchCount() {
        return prefetchCount;
    }

    /**
     * The prefetch count (basic.qos) of each consumer: how many unacknowledged messages RabbitMQ sends to a consumer at
     * a time. A high value improves throughput; after a reconnect, up to this many messages per consumer may be
     * delivered again. Not used with acknowledgeMode NONE. The default is the prefetchCount of the component, 250.
     */
    public void setPrefetchCount(Integer prefetchCount) {
        this.prefetchCount = prefetchCount;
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

    public Integer getConcurrentConsumers() {
        return concurrentConsumers;
    }

    /**
     * The number of consumers: with DMLC, the consumers per queue; with SMLC, the consumers that each consume from all
     * the queues. With more than one consumer, the messages are not processed in order. The default is the
     * concurrentConsumers of the component, 1.
     */
    public void setConcurrentConsumers(Integer concurrentConsumers) {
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

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        requireConnectionFactory();
        AbstractMessageListenerContainer listenerContainer = createMessageListenerContainer();
        SpringRabbitMQConsumer consumer = new SpringRabbitMQConsumer(this, processor, listenerContainer);
        configureConsumer(consumer);
        return consumer;
    }

    @Override
    public PollingConsumer createPollingConsumer() throws Exception {
        requireConnectionFactory();
        SpringRabbitPollingConsumer answer = new SpringRabbitPollingConsumer(this, createInOnlyTemplate());
        configurePollingConsumer(answer);
        return answer;
    }

    @Override
    public Producer createProducer() throws Exception {
        requireConnectionFactory();
        return new SpringRabbitMQProducer(this);
    }

    public Exchange createExchange(Message message) {
        Object body = getMessageConverter().fromMessage(message);

        Exchange exchange = super.createExchange();
        exchange.getMessage().setBody(body);

        Map<String, Object> headers
                = getMessagePropertiesConverter().fromMessageProperties(message.getMessageProperties(), exchange);
        if (!headers.isEmpty()) {
            exchange.getMessage().setHeaders(headers);
        }

        return exchange;
    }

    public Map<String, Object> getConsumerArgs() {
        Map<String, Object> answer = PropertiesHelper.extractProperties(args, CONSUMER_ARG_PREFIX, false);
        prepareArgs(answer);
        return answer;
    }

    public Map<String, Object> getExchangeArgs() {
        Map<String, Object> answer = PropertiesHelper.extractProperties(args, EXCHANGE_ARG_PREFIX, false);
        prepareArgs(answer);
        return answer;
    }

    public Map<String, Object> getQueueArgs() {
        Map<String, Object> answer = PropertiesHelper.extractProperties(args, QUEUE_ARG_PREFIX, false);
        prepareArgs(answer);
        return answer;
    }

    public Map<String, Object> getBindingArgs() {
        Map<String, Object> answer = PropertiesHelper.extractProperties(args, BINDING_ARG_PREFIX, false);
        prepareArgs(answer);
        return answer;
    }

    public Map<String, Object> getDlqExchangeArgs() {
        Map<String, Object> answer = PropertiesHelper.extractProperties(args, DLQ_EXCHANGE_ARG_PREFIX, false);
        prepareArgs(answer);
        return answer;
    }

    public Map<String, Object> getDlqQueueArgs() {
        Map<String, Object> answer = PropertiesHelper.extractProperties(args, DLQ_QUEUE_ARG_PREFIX, false);
        prepareArgs(answer);
        return answer;
    }

    public Map<String, Object> getDlqBindingArgs() {
        Map<String, Object> answer = PropertiesHelper.extractProperties(args, DLQ_BINDING_PREFIX, false);
        prepareArgs(answer);
        return answer;
    }

    /**
     * Factory method for creating a new template for InOnly message exchanges
     */
    public RabbitTemplate createInOnlyTemplate() {
        RabbitTemplate template = new RabbitTemplate(requireConnectionFactory());
        template.setRoutingKey(getRoutingKey());
        template.setUsePublisherConnection(usePublisherConnection);
        return template;
    }

    /**
     * Factory method for creating a new template for InOut message exchanges
     */
    public AsyncRabbitTemplate createInOutTemplate() {
        RabbitTemplate template = new RabbitTemplate(requireConnectionFactory());
        template.setRoutingKey(routingKey);
        template.setUsePublisherConnection(usePublisherConnection);
        AsyncRabbitTemplate asyncTemplate = new AsyncRabbitTemplate(template);
        // use receive timeout (for reply timeout) on the async template
        asyncTemplate.setReceiveTimeout(replyTimeout);
        return asyncTemplate;
    }

    public AbstractMessageListenerContainer createMessageListenerContainer() {
        requireConnectionFactory();
        return getComponent().getListenerContainerFactory().createListenerContainer(this);
    }

    public void configureMessageListener(EndpointMessageListener listener) {
        listener.setAsync(isAsyncConsumer());
        listener.setDisableReplyTo(isDisableReplyTo());
    }

    protected boolean parseArgsBoolean(Map<String, Object> args, String key, String defaultValue) {
        Object answer = args.remove(key);
        if (answer == null) {
            answer = defaultValue;
        }
        if (answer != null) {
            return getCamelContext().getTypeConverter().convertTo(boolean.class, answer);
        } else {
            return false;
        }
    }

    protected String parseArgsString(Map<String, Object> args, String key, String defaultValue) {
        Object answer = args.remove(key);
        if (answer == null) {
            answer = defaultValue;
        }
        if (answer != null) {
            return getCamelContext().getTypeConverter().convertTo(String.class, answer);
        } else {
            return null;
        }
    }

    /**
     * The value of an endpoint arg without an element prefix, such as arg.x-dead-letter-exchange, without removing it
     * from the endpoint args.
     */
    private String endpointArgString(String key, String defaultValue) {
        Object answer = args != null ? args.get(key) : null;
        if (answer == null) {
            answer = defaultValue;
        }
        return answer != null ? getCamelContext().getTypeConverter().convertTo(String.class, answer) : null;
    }

    public void declareElements(AbstractMessageListenerContainer container) {
        if (container instanceof MessageListenerContainer messageListenerContainer) {
            AmqpAdmin admin = messageListenerContainer.getAmqpAdmin();
            declareElements(container, admin);
        }
    }

    public void declareElements(AbstractMessageListenerContainer container, AmqpAdmin admin) {
        if (admin != null && autoDeclare) {
            // before the broker is called, so that a generated queue name is set on the container also when the broker
            // is not available
            String queuesToDeclare = queuesToDeclare(container);

            // bind dead letter exchange
            if (deadLetterExchange != null) {
                // validate before anything is declared
                String dlqBindingKey = deadLetterQueue != null ? deadLetterQueueBindingKey() : null;
                ExchangeBuilder eb = new ExchangeBuilder(deadLetterExchange, deadLetterExchangeType);
                eb.withArguments(getDlqExchangeArgs());
                final org.springframework.amqp.core.Exchange rabbitExchange = eb.build();
                admin.declareExchange(rabbitExchange);
                if (deadLetterQueue != null) {
                    QueueBuilder qb = QueueBuilder.durable(deadLetterQueue);
                    Map<String, Object> args = getDlqQueueArgs();
                    qb.withArguments(args);
                    final Queue rabbitQueue = qb.build();
                    admin.declareQueue(rabbitQueue);

                    Binding binding = new Binding(
                            rabbitQueue.getName(), Binding.DestinationType.QUEUE, rabbitExchange.getName(),
                            dlqBindingKey,
                            getDlqBindingArgs());
                    admin.declareBinding(binding);

                    LOG.info("Auto-declaring durable DeadLetterExchange: {} routingKey: {}", deadLetterExchange,
                            dlqBindingKey);
                }
            }

            String exchangeName = SpringRabbitMQHelper.isDefaultExchange(getExchangeName()) ? "" : getExchangeName();
            if (!skipDeclareExchange) {
                Map<String, Object> map = getExchangeArgs();
                boolean durable = parseArgsBoolean(map, "durable", "true");
                boolean autoDelete = parseArgsBoolean(map, "autoDelete", "false");
                if (!durable || autoDelete) {
                    LOG.info("Auto-declaring a non-durable or auto-delete Exchange ({}) durable:{}, auto-delete:{}. "
                             + "It will be deleted by the broker if it shuts down, and can be redeclared by closing and "
                             + "reopening the connection.",
                            exchangeName, durable, autoDelete);
                }

                ExchangeBuilder eb = new ExchangeBuilder(exchangeName, getExchangeType());
                eb.durable(durable);
                if (autoDelete) {
                    eb.autoDelete();
                }
                eb.withArguments(map);
                final org.springframework.amqp.core.Exchange rabbitExchange = eb.build();
                admin.declareExchange(rabbitExchange);
            }

            // without the queues option, the queue has a generated name, which is new on every start: by default it is
            // not durable, exclusive and auto-delete (as a Spring AMQP AnonymousQueue), so that RabbitMQ deletes it
            // instead of keeping it bound and collecting messages forever. Exclusive only when the consumers use the
            // connection that declares it: the admin is a RabbitAdmin on the connection factory of the consumers (an
            // admin on another connection factory, such as the one of Spring Boot when the endpoint has its own
            // connectionFactory, declares it on another connection), and the connection factory does not open a
            // connection per consumer and declaration (CONNECTION cache mode). A generated queue that is not exclusive
            // is durable (and auto-delete) by default, as RabbitMQ deprecates queues that are neither durable nor
            // exclusive (transient_nonexcl_queues, denied by default since RabbitMQ 4.3)
            boolean generated = queues == null;
            ConnectionFactory cf = container != null ? container.getConnectionFactory() : getConnectionFactory();
            boolean exclusiveByDefault = generated && SpringRabbitMQHelper.isAdminOnConnectionFactory(admin, cf)
                    && !SpringRabbitMQHelper.isConnectionCacheMode(cf);
            for (String queue : queuesToDeclare.split(",")) {
                queue = queue.trim();
                Map<String, Object> map = getQueueArgs();
                prepareDeadLetterQueueArgs(map);
                // RabbitMQ declares a quorum or stream queue only as durable, and not exclusive or auto-delete: a
                // generated queue of these types keeps the flags of a named queue by default
                Object queueType = map.get(SpringRabbitMQConstants.QUEUE_TYPE);
                boolean anonymous = generated && !SpringRabbitMQHelper.isQuorumOrStreamQueueType(queueType);
                boolean exclusive = parseArgsBoolean(map, "exclusive", anonymous && exclusiveByDefault ? "true" : "false");
                boolean durable = parseArgsBoolean(map, "durable", anonymous && exclusive ? "false" : "true");
                boolean autoDelete = parseArgsBoolean(map, "autoDelete", anonymous ? "true" : "false");

                QueueBuilder qb;
                if (queue.isEmpty()) {
                    qb = durable ? QueueBuilder.durable() : QueueBuilder.nonDurable();
                } else {
                    qb = durable ? QueueBuilder.durable(queue) : QueueBuilder.nonDurable(queue);
                }
                if (autoDelete) {
                    qb.autoDelete();
                }
                if (exclusive) {
                    qb.exclusive();
                }
                // setup DLQ (the queue args in map, which are set last, take precedence); the endpoint args are only
                // read, so that every queue, and every later declaration on a new connection, gets the same arguments
                String dle = endpointArgString(SpringRabbitMQConstants.DEAD_LETTER_EXCHANGE, deadLetterExchange);
                if (dle != null) {
                    qb.deadLetterExchange(dle);
                }
                String dlrk = endpointArgString(SpringRabbitMQConstants.DEAD_LETTER_ROUTING_KEY, deadLetterRoutingKey);
                if (dlrk != null) {
                    qb.deadLetterRoutingKey(dlrk);
                }
                qb.withArguments(map);
                final Queue rabbitQueue = qb.build();

                String qn = queue;
                if (!skipDeclareQueue) {
                    if (generated) {
                        LOG.debug("Auto-declaring the Queue with a generated name ({}) durable:{}, auto-delete:{},"
                                  + " exclusive:{}",
                                rabbitQueue.getName(), durable, autoDelete, exclusive);
                    } else if (!durable || autoDelete || exclusive) {
                        LOG.info("Auto-declaring a non-durable, auto-delete, or exclusive Queue ({}) "
                                 + "durable:{}, auto-delete:{}, exclusive:{}. It will be redeclared if the broker stops and "
                                 + "is restarted while the connection factory is alive, but all messages will be lost.",
                                rabbitQueue.getName(), durable, autoDelete, exclusive);
                    }
                    qn = admin.declareQueue(rabbitQueue);
                    if (qn == null) {
                        // the declaration failed and the admin ignores declaration exceptions (ignoreDeclarationExceptions):
                        // use the name of the queue (given, or generated on the client) to bind and consume
                        qn = rabbitQueue.getName();
                    }
                }
                if (!skipBindQueue && !qn.isEmpty()) {
                    // bind queue to exchange (a queue without a name is not declared with skipDeclareQueue: nothing to bind)
                    Binding binding = new Binding(
                            qn, Binding.DestinationType.QUEUE, exchangeName, routingKey,
                            getBindingArgs());
                    admin.declareBinding(binding);
                }
            }
        }
    }

    /**
     * Declares the exchange, queues and bindings again when a queue of the listener container is missing, such as an
     * auto-delete queue that RabbitMQ deleted when its last consumer was cancelled (the consumer was suspended, or its
     * channel was closed) while the connection stayed open. The listener container calls it each time it starts or
     * restarts its consumers, before they consume; a new connection is handled by the consumer already.
     *
     * @param container the listener container
     * @param admin     the admin that declares, or {@code null} to declare nothing
     */
    public void redeclareMissingQueues(AbstractMessageListenerContainer container, AmqpAdmin admin) {
        if (admin == null || !autoDeclare || skipDeclareQueue) {
            return;
        }
        for (String queue : container.getQueueNames()) {
            if (admin.getQueueProperties(queue) == null) {
                LOG.debug("Declaring the exchange, queue and binding of {} again, as the queue {} is missing", this, queue);
                declareElements(container, admin);
                return;
            }
        }
    }

    /**
     * The queues to declare. When no queues are configured, the consumer consumes a queue with a generated name: the
     * name is generated the first time and set on the listener container, before the container starts, so that the
     * container consumes that queue also when the broker is not available yet, and every later declaration (on a new
     * connection) declares the same queue again.
     */
    private String queuesToDeclare(AbstractMessageListenerContainer container) {
        if (queues != null) {
            return queues;
        }
        if (container == null || skipDeclareQueue) {
            // a single blank: the producer declares a queue with a generated name (QueueBuilder)
            return " ";
        }
        if (container.getQueueNames().length == 0) {
            // the same naming strategy as QueueBuilder for a queue without a name
            container.setQueueNames(Base64UrlNamingStrategy.DEFAULT.generateName());
        }
        return String.join(",", container.getQueueNames());
    }

    /**
     * The routing key to bind the dead letter queue to the dead letter exchange with. It is the key the consumer queue
     * dead-letters with (x-dead-letter-routing-key): the deadLetterRoutingKey option, else the
     * x-dead-letter-routing-key queue argument. Without one, RabbitMQ dead-letters a message with its original routing
     * key: a fanout or headers exchange ignores the key, so the queue is bound with an empty key; for a direct or topic
     * exchange, the key to bind with is not known, and a guess could drop the dead letters silently.
     */
    private String deadLetterQueueBindingKey() {
        String answer = deadLetterRoutingKey;
        if (answer == null) {
            Object arg = getQueueArgs().get(SpringRabbitMQConstants.DEAD_LETTER_ROUTING_KEY);
            if (arg != null) {
                answer = getCamelContext().getTypeConverter().convertTo(String.class, arg);
            }
        }
        if (answer == null) {
            if (ExchangeTypes.FANOUT.equals(deadLetterExchangeType) || ExchangeTypes.HEADERS.equals(deadLetterExchangeType)) {
                answer = "";
            } else {
                throw new IllegalArgumentException(
                        String.format("Configure the deadLetterRoutingKey option to bind the deadLetterQueue %s to the %s"
                                      + " deadLetterExchange %s (only a fanout or headers exchange does not need it)",
                                deadLetterQueue, deadLetterExchangeType, deadLetterExchange));
            }
        }
        return answer;
    }

    private void prepareDeadLetterQueueArgs(Map<String, Object> args) {
        if (deadLetterExchange != null) {
            args.put(SpringRabbitMQConstants.DEAD_LETTER_EXCHANGE, deadLetterExchange);
            if (deadLetterRoutingKey != null) {
                args.put(SpringRabbitMQConstants.DEAD_LETTER_ROUTING_KEY, deadLetterRoutingKey);
            }
        }
    }

    private void prepareArgs(Map<String, Object> args) {
        // some arguments must be in numeric values so we need to fix this
        Object arg = args.get(SpringRabbitMQConstants.MAX_LENGTH);
        if (arg instanceof String str) {
            args.put(SpringRabbitMQConstants.MAX_LENGTH, Long.parseLong(str));
        }
        arg = args.get(SpringRabbitMQConstants.MAX_LENGTH_BYTES);
        if (arg instanceof String str) {
            args.put(SpringRabbitMQConstants.MAX_LENGTH_BYTES, Long.parseLong(str));
        }
        arg = args.get(SpringRabbitMQConstants.MAX_PRIORITY);
        if (arg instanceof String str) {
            args.put(SpringRabbitMQConstants.MAX_PRIORITY, Integer.parseInt(str));
        }
        arg = args.get(SpringRabbitMQConstants.DELIVERY_LIMIT);
        if (arg instanceof String str) {
            args.put(SpringRabbitMQConstants.DELIVERY_LIMIT, Integer.parseInt(str));
        }
        arg = args.get(SpringRabbitMQConstants.MESSAGE_TTL);
        if (arg instanceof String str) {
            args.put(SpringRabbitMQConstants.MESSAGE_TTL, Long.parseLong(str));
        }
        arg = args.get(SpringRabbitMQConstants.EXPIRES);
        if (arg instanceof String str) {
            args.put(SpringRabbitMQConstants.EXPIRES, Long.parseLong(str));
        }
        arg = args.get(SpringRabbitMQConstants.SINGLE_ACTIVE_CONSUMER);
        if (arg instanceof String str) {
            args.put(SpringRabbitMQConstants.SINGLE_ACTIVE_CONSUMER, Boolean.parseBoolean(str));
        }
        arg = args.get(SpringRabbitMQConstants.CONSUMER_TIMEOUT);
        if (arg instanceof String str) {
            args.put(SpringRabbitMQConstants.CONSUMER_TIMEOUT, Long.parseLong(str));
        }
        arg = args.get(SpringRabbitMQConstants.QUORUM_INITIAL_GROUP_SIZE);
        if (arg instanceof String str) {
            args.put(SpringRabbitMQConstants.QUORUM_INITIAL_GROUP_SIZE, Integer.parseInt(str));
        }
        arg = args.get(SpringRabbitMQConstants.INITIAL_CLUSTER_SIZE);
        if (arg instanceof String str) {
            args.put(SpringRabbitMQConstants.INITIAL_CLUSTER_SIZE, Integer.parseInt(str));
        }
        arg = args.get(SpringRabbitMQConstants.STREAM_MAX_SEGMENT_SIZE_BYTES);
        if (arg instanceof String str) {
            args.put(SpringRabbitMQConstants.STREAM_MAX_SEGMENT_SIZE_BYTES, Long.parseLong(str));
        }
        // the consumer priority (arg.consumer.x-priority) of basic.consume
        arg = args.get(SpringRabbitMQConstants.CONSUMER_PRIORITY);
        if (arg instanceof String str) {
            args.put(SpringRabbitMQConstants.CONSUMER_PRIORITY, Integer.parseInt(str));
        }
    }

}
