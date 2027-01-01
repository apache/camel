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
package org.apache.camel.component.sjms;

import java.util.concurrent.ExecutorService;

import jakarta.jms.ConnectionFactory;
import jakarta.jms.DeliveryMode;
import jakarta.jms.ExceptionListener;
import jakarta.jms.Message;
import jakarta.jms.Session;

import org.apache.camel.AsyncEndpoint;
import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.MultipleConsumersSupport;
import org.apache.camel.PollingConsumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.sjms.consumer.BatchEndpointMessageListener;
import org.apache.camel.component.sjms.consumer.BatchMessageListenerContainer;
import org.apache.camel.component.sjms.consumer.EndpointMessageListener;
import org.apache.camel.component.sjms.consumer.SimpleMessageListenerContainer;
import org.apache.camel.component.sjms.jms.DefaultDestinationCreationStrategy;
import org.apache.camel.component.sjms.jms.DefaultJmsKeyFormatStrategy;
import org.apache.camel.component.sjms.jms.DestinationCreationStrategy;
import org.apache.camel.component.sjms.jms.DestinationNameParser;
import org.apache.camel.component.sjms.jms.Jms11ObjectFactory;
import org.apache.camel.component.sjms.jms.JmsBinding;
import org.apache.camel.component.sjms.jms.JmsKeyFormatStrategy;
import org.apache.camel.component.sjms.jms.JmsMessageHelper;
import org.apache.camel.component.sjms.jms.JmsMessageType;
import org.apache.camel.component.sjms.jms.JmsObjectFactory;
import org.apache.camel.component.sjms.jms.MessageCreatedStrategy;
import org.apache.camel.component.sjms.jms.SessionAcknowledgementType;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.spi.HeaderFilterStrategyAware;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.SynchronousDelegateProducer;
import org.apache.camel.util.StringHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Send messages to and receive messages from a JMS queue or topic using the plain JMS 1.1 API, without Spring JMS.
 */
@UriEndpoint(firstVersion = "2.11.0", scheme = "sjms", title = "Simple JMS", syntax = "sjms:destinationType:destinationName",
             category = { Category.MESSAGING }, headersClass = SjmsConstants.class)
@BodyTypes(consumerOut = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.MAP, Carrier.STREAM, Carrier.NULL },
                                   byOption = {
                                           @BodyType.When(option = "mapJmsMessage", value = "false", carriers = Carrier.POJO,
                                                          javaType = "jakarta.jms.Message"),
                                           @BodyType.When(option = "objectMessageEnabled", value = "true",
                                                          carriers = {
                                                                  Carrier.TEXT, Carrier.BYTES, Carrier.MAP, Carrier.STREAM,
                                                                  Carrier.VALUE, Carrier.LIST, Carrier.POJO, Carrier.NULL }) },
                                   description = "By the JMS message received: a String for a TextMessage, a byte array for a"
                                                 + " BytesMessage, a Map for a MapMessage, an InputStream for a StreamMessage,"
                                                 + " and null for a plain Message. An ObjectMessage fails unless"
                                                 + " objectMessageEnabled"),
           consumerReply = @BodyType(value = {
                   Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.MAP,
                   Carrier.NULL },
                                     dependsOn = "jmsMessageType",
                                     byOption = @BodyType.When(option = "objectMessageEnabled", value = "true",
                                                               carriers = {
                                                                       Carrier.TEXT, Carrier.BYTES, Carrier.STREAM,
                                                                       Carrier.FILE, Carrier.MAP, Carrier.VALUE, Carrier.LIST,
                                                                       Carrier.POJO, Carrier.NULL }),
                                     description = "The reply, sent as the producer sends a message. A reply that cannot be"
                                                   + " sent, such as a number or a List without objectMessageEnabled,"
                                                   + " fails the incoming message (rolled back when transacted)"
                                                   + " and the caller times out"),
           producerIn = @BodyType(value = {
                   Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.MAP,
                   Carrier.NULL },
                                  dependsOn = { "jmsMessageType", "allowNullBody" },
                                  byOption = @BodyType.When(option = "objectMessageEnabled", value = "true",
                                                            carriers = {
                                                                    Carrier.TEXT, Carrier.BYTES, Carrier.STREAM,
                                                                    Carrier.FILE, Carrier.MAP, Carrier.VALUE, Carrier.LIST,
                                                                    Carrier.POJO, Carrier.NULL }),
                                  description = "Text is sent as a TextMessage; bytes, a stream or a file as a BytesMessage;"
                                                + " a Map of simple values as a MapMessage; null as an empty Message. A number,"
                                                + " a List or another Serializable object fails unless objectMessageEnabled;"
                                                + " a body that is not Serializable is sent as an empty Message"),
           producerOut = @BodyType(value = Carrier.UNKNOWN,
                                   byOption = {
                                           @BodyType.When(option = "exchangePattern", value = "InOnly",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "disableReplyTo", value = "true",
                                                          carriers = Carrier.UNCHANGED) },
                                   description = "Unchanged for a message that expects no reply (InOnly). A message that"
                                                 + " expects one (InOut) gets the body of the reply, as the consumer gives it"))
public class SjmsEndpoint extends DefaultEndpoint
        implements AsyncEndpoint, MultipleConsumersSupport, HeaderFilterStrategyAware {

    private static final Logger LOG = LoggerFactory.getLogger(SjmsEndpoint.class);

    private boolean topic;
    private JmsBinding binding;

    @UriPath(enums = "queue,topic", defaultValue = "queue",
             description = "Whether destinationName is a queue (the default) or a topic, given as a prefix of the destination"
                           + " name, such as queue:orders or topic:prices.")
    private String destinationType;
    @UriPath(description = "The name of the JMS queue or topic to send to or receive from. It is a queue unless"
                           + " destinationType is topic.")
    @Metadata(required = true)
    private String destinationName;
    @UriParam(label = "advanced",
              description = "A custom HeaderFilterStrategy that decides which Camel headers are sent as JMS properties, and which"
                            + " JMS properties of a received message become Camel headers. It replaces the default strategy, so"
                            + " includeAllJMSXProperties is then not used.")
    private HeaderFilterStrategy headerFilterStrategy;
    @UriParam(label = "advanced",
              description = "Whether to also send the JMSX headers of the Camel message that the JMS provider sets itself"
                            + " (JMSXUserID, JMSXAppID, JMSXDeliveryCount, JMSXProducerTXID, JMSXConsumerTXID, JMSXRcvTimestamp,"
                            + " JMSXRecvTimestamp and JMSXState) as JMS properties of the messages that the producer sends (and of"
                            + " the replies of the consumer). By default they are not sent. The headers of a received message are"
                            + " not affected. Not used when headerFilterStrategy is set.")
    private boolean includeAllJMSXProperties;
    @UriParam(label = "transaction",
              description = "Whether the consumer and the producer use a transacted JMS session (a local transaction), which sets"
                            + " acknowledgementMode to SESSION_TRANSACTED. The consumer commits the session after the exchange has"
                            + " been routed, or rolls it back when the exchange failed, so the JMS provider delivers the message"
                            + " again. The producer commits or rolls back its session when the exchange completes. A producer"
                            + " cannot be both transacted and InOut, and a transacted consumer always routes synchronously.")
    private boolean transacted;
    @UriParam(label = "common",
              description = "The name of a queue for the replies of request/reply. On the producer, Camel sets it as the"
                            + " JMSReplyTo of each request and receives the replies from it, instead of from a temporary queue."
                            + " Only this producer should consume from the queue (see replyToType), so give each producer its own"
                            + " queue. Setting it makes the endpoint use the InOut exchange pattern. On the consumer, Camel sends"
                            + " the reply of every received message to this destination, instead of to the JMSReplyTo of the"
                            + " message.")
    private String replyTo;
    @UriParam(label = "producer",
              description = "The kind of queue that a request/reply (InOut) producer receives its replies on: Temporary, a"
                            + " temporary queue that the producer creates, or Exclusive, the queue named by replyTo, which only"
                            + " this producer consumes from. The kind follows from replyTo: without replyTo a temporary queue is"
                            + " always used, whatever replyToType says, and Temporary together with replyTo fails when the"
                            + " producer starts.")
    private ReplyToType replyToType;
    @UriParam(defaultValue = "AUTO_ACKNOWLEDGE",
              enums = "SESSION_TRANSACTED,CLIENT_ACKNOWLEDGE,AUTO_ACKNOWLEDGE,DUPS_OK_ACKNOWLEDGE",
              description = "The acknowledge mode of the JMS sessions of the consumer, and of a producer that sends without"
                            + " expecting a reply (InOnly). AUTO_ACKNOWLEDGE: the session acknowledges each message, also when its"
                            + " exchange failed. CLIENT_ACKNOWLEDGE: Camel acknowledges the message after its exchange has been"
                            + " routed, or recovers the session when the exchange failed, so the message is delivered again."
                            + " DUPS_OK_ACKNOWLEDGE: the session acknowledges lazily, so a message may be delivered twice. For a"
                            + " transacted session use transacted=true, which sets SESSION_TRANSACTED. A request/reply (InOut)"
                            + " producer and its reply consumer always use AUTO_ACKNOWLEDGE.")
    private SessionAcknowledgementType acknowledgementMode = SessionAcknowledgementType.AUTO_ACKNOWLEDGE;
    @UriParam(defaultValue = "1", label = "consumer",
              description = "The number of JMS sessions, each with its own MessageConsumer, that the consumer opens on its JMS"
                            + " connection to receive and route messages in parallel. Fixed when the consumer starts. With"
                            + " batching, each session collects its own batches. On a topic, use more than 1 only with a shared"
                            + " subscription (sjms2), as each MessageConsumer of a subscription that is not shared receives every"
                            + " message. A request/reply producer uses replyToConcurrentConsumers for its replies.")
    private int concurrentConsumers = 1;
    @UriParam(defaultValue = "1", label = "producer",
              description = "The number of JMS sessions, each with its own MessageConsumer, that a request/reply (InOut) producer"
                            + " uses to receive the replies from its reply queue.")
    private int replyToConcurrentConsumers = 1;
    @UriParam(label = "producer,advanced", defaultValue = "false",
              description = "Whether the producer sends each message with the deliveryMode (or deliveryPersistent), priority and"
                            + " timeToLive of the endpoint, instead of the defaults of the JMS provider. Setting one of those"
                            + " options turns this option on, unless it is set to false. preserveMessageQos, by contrast, takes"
                            + " these values from the headers of each message. Also keeps the JMSReplyTo of a message that is sent"
                            + " without expecting a reply (InOnly).")
    private Boolean explicitQosEnabled;
    @UriParam(label = "producer,advanced",
              description = "Whether the producer takes the delivery mode, priority and expiration of each message from its"
                            + " JMSDeliveryMode, JMSPriority and JMSExpiration headers (JMSExpiration is the time in millis since"
                            + " the epoch at which the message expires). A missing header falls back to the deliveryMode (or"
                            + " deliveryPersistent), priority and timeToLive of the endpoint. Also keeps the JMSReplyTo of a"
                            + " message that is sent without expecting a reply (InOnly).")
    private boolean preserveMessageQos;
    @UriParam(defaultValue = "" + Message.DEFAULT_PRIORITY, enums = "1,2,3,4,5,6,7,8,9", label = "producer",
              description = "The JMS priority of the messages that the producer sends, from 1 to 9, where 9 is the highest (the"
                            + " JMS default is 4). Setting it turns explicitQosEnabled on, unless that is set to false.")
    private int priority = Message.DEFAULT_PRIORITY;
    @UriParam(defaultValue = "true", label = "producer",
              description = "Whether the producer sends messages with the PERSISTENT delivery mode (true) or the NON_PERSISTENT"
                            + " one (false). deliveryMode takes precedence. Also used for the replies that the consumer sends,"
                            + " unless replyToDeliveryPersistent is false. Setting it turns explicitQosEnabled on, unless that is"
                            + " set to false.")
    private boolean deliveryPersistent = true;
    @UriParam(description = "Whether to ignore reply-to. The consumer sends no reply, neither to the JMSReplyTo of a received"
                            + " message nor to replyTo. The producer sends an exchange that expects a reply (InOut) as a one-way"
                            + " message, without JMSReplyTo, and does not wait for a reply. Use it when another system sends the"
                            + " reply, or to move messages from one broker to another.")
    private boolean disableReplyTo;
    @UriParam(label = "producer",
              description = "The destination to set as JMSReplyTo of the messages that the producer sends, instead of the queue"
                            + " that Camel receives the replies on (InOut), or the JMSReplyTo header (InOnly). A queue: or topic:"
                            + " prefix selects the type of destination; without a prefix it is that of the endpoint. For"
                            + " request/reply, Camel still waits for the reply on its own reply queue, so use it when another"
                            + " system forwards the reply to that queue.")
    private String replyToOverride;
    @UriParam(defaultValue = "true", label = "consumer",
              description = "Set to false to send the replies of the consumer with the NON_PERSISTENT delivery mode, whatever"
                            + " deliveryPersistent and deliveryMode are. When true, the replies get the delivery mode of"
                            + " deliveryPersistent and deliveryMode. With preserveMessageQos, a JMSDeliveryMode header on the reply"
                            + " message wins.")
    private boolean replyToDeliveryPersistent = true;
    @UriParam(label = "consumer,advanced", defaultValue = "Poison JMS message payload: ${exception.message}",
              description = "With eagerLoadingOfProperties, the body to give the exchange of a message whose body or JMS"
                            + " properties cannot be read (a poison message), so that an onException or a dead letter"
                            + " channel can process it; the exception is set on the exchange, which is not redelivered. With"
                            + " batching, it is set on the exchange in the list, for the route to check. A Simple expression."
                            + " Set to false to turn this off, so such a message fails.")
    private String eagerPoisonBody = "Poison JMS message payload: ${exception.message}";
    @UriParam(label = "consumer,advanced",
              description = "Whether the consumer reads the body and the JMS properties of each message when it receives it,"
                            + " instead of when the route first uses them. This costs time when the route does not use them, but"
                            + " finds a message that cannot be read before it is routed (see eagerPoisonBody).")
    private boolean eagerLoadingOfProperties;
    @UriParam(enums = "1,2", label = "producer",
              description = "The JMS delivery mode of the messages that the producer sends: 1 (NON_PERSISTENT) or 2 (PERSISTENT),"
                            + " as defined by jakarta.jms.DeliveryMode. Takes precedence over deliveryPersistent, and is also used"
                            + " for the replies that the consumer sends, unless replyToDeliveryPersistent is false. Setting it"
                            + " turns explicitQosEnabled on, unless that is set to false.")
    private Integer deliveryMode;
    @UriParam(defaultValue = "-1", label = "producer",
              description = "The time to live in millis of the messages that the producer sends: the JMS provider discards a"
                            + " message that is not delivered within this time. -1 (the default) or 0 means that the messages do"
                            + " not expire. For request/reply (InOut) it takes precedence over requestTimeout as the time to live"
                            + " of the request. Also used for the replies that the consumer sends. Setting it turns"
                            + " explicitQosEnabled on, unless that is set to false.")
    private long timeToLive = -1;
    @UriParam(label = "consumer",
              description = "The JMS client ID that the consumer sets on its JMS connection (Connection.setClientID). The JMS"
                            + " provider allows a client ID on one connection at a time, so each consumer endpoint needs its own"
                            + " (the sessions of concurrentConsumers share the connection). A durable topic subscription that is"
                            + " not shared needs it. A request/reply producer sets it, with the suffix .CamelReplyManager, on the"
                            + " connection of its reply consumer.")
    private String clientId;
    @UriParam(label = "consumer",
              description = "The name of the durable subscription that the consumer creates on the topic, so the JMS provider"
                            + " keeps its messages while the consumer is offline. A durable subscription that is not shared is"
                            + " identified by this name together with the clientId, so clientId must be set too. Not used for a"
                            + " queue.")
    private String durableSubscriptionName;
    @UriParam(defaultValue = "20000", label = "producer", javaType = "java.time.Duration",
              description = "The time in millis that a request/reply (InOut) producer waits for the reply; the exchange then"
                            + " fails with an ExchangeTimedOutException. The CamelJmsRequestTimeout header overrides it per"
                            + " message. It is also the time to live of the request message, unless timeToLive is set or"
                            + " disableTimeToLive is enabled. The component option requestTimeoutCheckerInterval sets how often the"
                            + " timeouts are checked.")
    private long requestTimeout = 20000L;
    @UriParam(label = "consumer,advanced",
              description = "A JMS message selector, a condition in SQL-92 syntax on the JMS headers and properties of a message"
                            + " (such as JMSPriority > 4 AND region = 'EU'), that selects the messages the consumer receives. Also"
                            + " used when pollEnrich or a ConsumerTemplate receives from the endpoint. Not used for the replies of"
                            + " request/reply.")
    private String messageSelector;
    @UriParam(description = "Whether the consumer and the producer open (and close) a JMS connection when they start, so that"
                            + " Camel fails to start when the JMS broker cannot be reached, instead of starting with a consumer or"
                            + " producer that fails later.")
    private boolean testConnectionOnStartup;
    @UriParam(label = "advanced",
              description = "Whether the consumer starts its listener container (its JMS connection, sessions and"
                            + " MessageConsumers) on a separate thread, so the route starts without waiting for the JMS broker. If"
                            + " the listener container fails to start, the error is logged at WARN level, and the consumer receives"
                            + " no messages until the route is restarted.")
    private boolean asyncStartListener;
    @UriParam(label = "advanced",
              description = "Whether the consumer stops its listener container (its JMS connection, sessions and"
                            + " MessageConsumers) on a separate thread, so stopping the route does not wait for it.")
    private boolean asyncStopListener;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer starts its listener container (its JMS connection, sessions and"
                            + " MessageConsumers) when the consumer starts. When false, the consumer receives no messages until the"
                            + " listener container is started from Java with SjmsConsumer.startListenerContainer().")
    private boolean autoStartup = true;
    @UriParam(label = "consumer,advanced",
              description = "Whether the consumer may send a reply to the destination it consumes from, when the JMSReplyTo of a"
                            + " message is its JMSDestination. By default no reply is sent then, to avoid an endless loop of the"
                            + " consumer receiving its own replies.")
    private boolean replyToSameDestinationAllowed;
    @UriParam(label = "producer,advanced", defaultValue = "true",
              description = "Whether the producer may send a message with a null body, as a JMS message without a body. When"
                            + " false, a null body fails with a JMSException.")
    private boolean allowNullBody = true;
    @UriParam(label = "advanced", defaultValue = "true",
              description = "Whether Camel maps the body of a received JMS message to a Java type: a TextMessage to a String, a"
                            + " BytesMessage to a byte array, a MapMessage to a Map, a StreamMessage to an InputStream, and an"
                            + " ObjectMessage (with objectMessageEnabled) to its object. When false, the body is the"
                            + " jakarta.jms.Message itself.")
    private boolean mapJmsMessage = true;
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
                            + " (such as transferException) require this option to be enabled.")
    private boolean objectMessageEnabled;
    @UriParam(label = "advanced", enums = "Bytes,Map,Object,Stream,Text",
              description = "The type of JMS message to send, instead of the type that Camel chooses from the body: Bytes, Map,"
                            + " Object, Stream or Text. Camel converts the body to what the message type needs. Object needs"
                            + " objectMessageEnabled. Also used for the replies that the consumer sends.")
    private JmsMessageType jmsMessageType;
    @UriParam(label = "advanced",
              description = "A custom DestinationCreationStrategy that creates the jakarta.jms.Destination for a destination"
                            + " name, and the temporary queue for the replies of request/reply. The default calls"
                            + " Session.createQueue, Session.createTopic or Session.createTemporaryQueue.")
    private DestinationCreationStrategy destinationCreationStrategy = new DefaultDestinationCreationStrategy();
    @UriParam(label = "advanced",
              description = "A MessageCreatedStrategy that Camel calls each time it creates a jakarta.jms.Message to send (also"
                            + " for the replies of the consumer), to change the message before it is sent.")
    private MessageCreatedStrategy messageCreatedStrategy;
    @UriParam(label = "advanced",
              description = "The strategy that encodes the names of Camel headers into names that JMS allows for message"
                            + " properties when sending, and decodes them when receiving. The default replaces a dot with _DOT_ and"
                            + " a hyphen with _HYPHEN_, and back. Refer to a custom"
                            + " org.apache.camel.component.sjms.jms.JmsKeyFormatStrategy with the # notation.")
    private JmsKeyFormatStrategy jmsKeyFormatStrategy = new DefaultJmsKeyFormatStrategy();
    @UriParam(label = "common",
              description = "The JMS ConnectionFactory that creates the JMS connections; set it on the component or on the"
                            + " endpoint. The producer opens and closes a connection for each message it sends, so use a pooling"
                            + " ConnectionFactory for producers.")
    private ConnectionFactory connectionFactory;
    @UriParam(label = "advanced",
              description = "A jakarta.jms.ExceptionListener that the consumer (and the reply consumer of a request/reply"
                            + " producer) notifies when its JMS connection fails, or when a JMSException occurs while it handles a"
                            + " message. The consumer reconnects by itself (see recoveryInterval).")
    private ExceptionListener exceptionListener;
    @UriParam(defaultValue = "5000", label = "advanced", javaType = "java.time.Duration",
              description = "The time in millis between the attempts of the consumer (and of the reply consumer of a"
                            + " request/reply producer) to reconnect after its JMS connection failed. The first attempt is made 1"
                            + " second after the failure, and the attempts go on until one succeeds or the consumer stops.")
    private long recoveryInterval = 5000;
    @UriParam(label = "advanced", security = "insecure:serialization",
              description = "For request/reply (InOut): whether the consumer sends the exception of a failed exchange back as the"
                            + " reply, in a JMS ObjectMessage, and the producer, when it receives such a reply, sets the exception"
                            + " on its exchange, so the caller fails with it. The exception must be Serializable, and both sides"
                            + " need objectMessageEnabled. Without it, a failed exchange gets no reply, and the caller fails when"
                            + " its requestTimeout has passed. Java serialization couples the producer and the consumer to the same"
                            + " exception classes.")
    private boolean transferException;
    @UriParam(label = "producer,advanced",
              description = "For request/reply (InOut): whether to send the request without the time to live that Camel otherwise"
                            + " sets from requestTimeout, so that the request does not expire on the broker when the clocks of the"
                            + " sender and the receiver differ. A timeToLive that is set still applies.")
    private boolean disableTimeToLive;
    @UriParam(label = "consumer",
              description = "Whether the consumer lets the asynchronous routing engine continue an exchange, and receives the"
                            + " next message before that exchange is done. A message may then be acknowledged before its exchange"
                            + " is done, and messages may be processed out of order. By default each exchange is routed fully"
                            + " before the next message is received. Not used when transacted or synchronous is enabled.")
    private boolean asyncConsumer;
    @UriParam(defaultValue = "false", label = "advanced",
              description = "Whether to process strictly synchronously: the producer completes each send, and waits for the reply"
                            + " of request/reply, on the calling thread, and the consumer routes each exchange fully before it"
                            + " receives the next message, even with asyncConsumer.")
    private boolean synchronous;
    @UriParam(label = "consumer,batch", defaultValue = "false",
              description = "Enable batch consuming. The route receives one Exchange per batch, whose body"
                            + " is a list of Exchange objects, one for each JMS message, instead of one Exchange per message.")
    private boolean batching;
    @UriParam(defaultValue = "100", label = "consumer,batch",
              description = "Maximum number of messages per batch.")
    private int batchSize = 100;
    @UriParam(defaultValue = "1000", label = "consumer,batch", javaType = "java.time.Duration",
              description = "Time in millis, measured from the first message received into a new batch, after which "
                            + "the batch is dispatched even if batchSize has not been reached, comparable to the Aggregator "
                            + "EIP's completionInterval. Default is 1000 ms, that is 1 second. Set to 0 to disable the "
                            + "interval, so a batch is only dispatched when batchSize is reached (not recommended).")
    private long batchInterval = 1000;

    private JmsObjectFactory jmsObjectFactory = new Jms11ObjectFactory();

    public SjmsEndpoint() {
    }

    public SjmsEndpoint(String uri, Component component, String remaining) {
        super(uri, component);
        this.topic = DestinationNameParser.isTopic(remaining);
        this.destinationName = DestinationNameParser.getShortName(remaining);
    }

    @Override
    public SjmsComponent getComponent() {
        return (SjmsComponent) super.getComponent();
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        if (headerFilterStrategy == null) {
            headerFilterStrategy = new SjmsHeaderFilterStrategy(includeAllJMSXProperties);
        }
    }

    /**
     * Should get overridden by implementations which support BlobMessages
     *
     * @return false
     */
    protected boolean supportBlobMessage() {
        return false;
    }

    /**
     * Gets the destination name which was configured from the endpoint uri.
     *
     * @return the destination name resolved from the endpoint uri
     */
    public String getEndpointConfiguredDestinationName() {
        String remainder = StringHelper.after(getEndpointKey(), "//");
        if (remainder != null && remainder.contains("?")) {
            // remove parameters
            remainder = StringHelper.before(remainder, "?");
        }
        return JmsMessageHelper.normalizeDestinationName(remainder);
    }

    @Override
    public Producer createProducer() throws Exception {
        if (isTransacted() && getExchangePattern().isOutCapable()) {
            throw new IllegalArgumentException("SjmsProducer cannot be both transacted=true and exchangePattern=InOut");
        }

        Producer answer = new SjmsProducer(this);
        if (isSynchronous()) {
            return new SynchronousDelegateProducer(answer);
        } else {
            return answer;
        }
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        if (isBatching()) {
            return createBatchConsumer(processor);
        } else {
            return createSimpleConsumer(processor);
        }
    }

    protected Consumer createSimpleConsumer(Processor processor) throws Exception {
        MessageListenerContainer container = createMessageListenerContainer(this);
        SjmsConsumer consumer = new SjmsConsumer(this, processor, container);

        EndpointMessageListener listener = new EndpointMessageListener(consumer, this, processor);
        configureMessageListener(listener);
        container.setMessageListener(listener);

        configureConsumer(consumer);
        return consumer;
    }

    protected Consumer createBatchConsumer(Processor processor) throws Exception {
        validateBatchingOptions();

        BatchMessageListenerContainer container = createBatchMessageListenerContainer(this);
        SjmsConsumer consumer = new SjmsConsumer(this, processor, container);

        BatchEndpointMessageListener listener = new BatchEndpointMessageListener(consumer, this, processor);
        configureBatchMessageListener(listener);
        container.setBatchListener(listener);

        configureConsumer(consumer);
        return consumer;
    }

    @Override
    public PollingConsumer createPollingConsumer() throws Exception {
        SjmsPollingConsumer answer = new SjmsPollingConsumer(this, createInOnlyTemplate());
        configurePollingConsumer(answer);
        return answer;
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
        listener.setAsync(isAsyncConsumer());
    }

    public void configureBatchMessageListener(BatchEndpointMessageListener listener) {
        if (!"false".equals(eagerPoisonBody)) {
            listener.setEagerPoisonBody(eagerPoisonBody);
        }
        listener.setEagerLoadingOfProperties(eagerLoadingOfProperties);
    }

    @Override
    public boolean isMultipleConsumersSupported() {
        return true;
    }

    public Exchange createExchange(Message message, Session session) {
        Exchange exchange = createExchange(getExchangePattern());
        exchange.setIn(new SjmsMessage(exchange, message, session, getBinding()));
        return exchange;
    }

    /**
     * Factory method for creating a new template for InOnly message exchanges
     */
    public SjmsTemplate createInOnlyTemplate() {
        SjmsTemplate template = new SjmsTemplate(getConnectionFactory(), isTransacted(), getAcknowledgementMode().intValue());

        // configure qos if enabled, and with preserveMessageQos as the values for a message without the headers
        if (isExplicitQosEnabled() || isPreserveMessageQos()) {
            int dm = isDeliveryPersistent() ? DeliveryMode.PERSISTENT : DeliveryMode.NON_PERSISTENT;
            if (getDeliveryMode() != null) {
                dm = getDeliveryMode();
            }
            template.setQoSSettings(dm, getPriority(), getTimeToLive());
        }
        template.setDestinationCreationStrategy(getDestinationCreationStrategy());
        template.setPreserveMessageQos(isPreserveMessageQos());

        return template;
    }

    /**
     * Factory method for creating a new template for InOut message exchanges
     */
    public SjmsTemplate createInOutTemplate() {
        // must be auto-ack mode for InOut (request/reply mode)
        SjmsTemplate template = new SjmsTemplate(getConnectionFactory(), false, Session.AUTO_ACKNOWLEDGE);

        // configure qos if enabled, and with preserveMessageQos as the values for a message without the headers
        if (isExplicitQosEnabled() || isPreserveMessageQos()) {
            int dm = isDeliveryPersistent() ? DeliveryMode.PERSISTENT : DeliveryMode.NON_PERSISTENT;
            if (getDeliveryMode() != null) {
                dm = getDeliveryMode();
            }
            template.setQoSSettings(dm, getPriority(), getTimeToLive());
        }
        if (getRequestTimeout() > 0) {
            template.setExplicitQosEnabled(true);

            // prefer to use timeToLive over requestTimeout if both specified
            long ttl = getTimeToLive() > 0 ? getTimeToLive() : getRequestTimeout();
            if (!isDisableTimeToLive()) {
                // only use TTL if not disabled
                template.setQoSSettings(0, 0, ttl);
            }
        }
        template.setDestinationCreationStrategy(getDestinationCreationStrategy());
        template.setPreserveMessageQos(isPreserveMessageQos());

        return template;
    }

    public MessageListenerContainer createMessageListenerContainer(SjmsEndpoint endpoint) {
        SimpleMessageListenerContainer answer = new SimpleMessageListenerContainer(endpoint);
        answer.setConcurrentConsumers(concurrentConsumers);
        return answer;
    }

    public BatchMessageListenerContainer createBatchMessageListenerContainer(
            SjmsEndpoint endpoint) {
        BatchMessageListenerContainer answer = new BatchMessageListenerContainer(endpoint);
        answer.setConcurrentConsumers(concurrentConsumers);
        return answer;
    }

    private void validateBatchingOptions() {
        if (getExchangePattern().isOutCapable()) {
            throw new IllegalArgumentException("SjmsConsumer does not support exchangePattern=InOut in batching mode");
        }

        if (getBatchInterval() < 0) {
            throw new IllegalArgumentException("batchInterval must be 0 or greater.");
        }

        if (getBatchSize() <= 0) {
            throw new IllegalArgumentException("batchSize must be greater than 0");
        }

        if (isBatching() && !isTransacted()
                && acknowledgementMode == SessionAcknowledgementType.AUTO_ACKNOWLEDGE) {
            LOG.warn("Endpoint {} uses batching=true with acknowledgementMode=AUTO_ACKNOWLEDGE. "
                     + "Messages are acknowledged on receipt, before the batch is processed, "
                     + "so a failure or shutdown loses all buffered messages (at-most-once delivery). "
                     + "Use acknowledgementMode=CLIENT_ACKNOWLEDGE or SESSION_TRANSACTED "
                     + "(transacted=true) for at-least-once delivery.",
                    getEndpointUri());
        }
    }

    /**
     * When one of the QoS properties are configured such as {@link #setDeliveryPersistent(boolean)},
     * {@link #setPriority(int)} or {@link #setTimeToLive(long)} then we should auto default the setting of
     * {@link #setExplicitQosEnabled(Boolean)} if it has not been configured yet
     */
    protected void configuredQoS() {
        if (explicitQosEnabled == null) {
            explicitQosEnabled = true;
        }
    }

    public boolean isPreserveMessageQos() {
        return preserveMessageQos;
    }

    /**
     * Whether the producer takes the delivery mode, priority and expiration of each message from its JMSDeliveryMode,
     * JMSPriority and JMSExpiration headers (JMSExpiration is the time in millis since the epoch at which the message
     * expires). A missing header falls back to the deliveryMode (or deliveryPersistent), priority and timeToLive of the
     * endpoint. Also keeps the JMSReplyTo of a message that is sent without expecting a reply (InOnly).
     */
    public void setPreserveMessageQos(boolean preserveMessageQos) {
        this.preserveMessageQos = preserveMessageQos;
    }

    public JmsBinding getBinding() {
        if (binding == null) {
            binding = createBinding();
        }
        return binding;
    }

    /**
     * Creates the {@link org.apache.camel.component.sjms.jms.JmsBinding} to use.
     */
    protected JmsBinding createBinding() {
        return new JmsBinding(
                isMapJmsMessage(), isAllowNullBody(), getHeaderFilterStrategy(), getJmsKeyFormatStrategy(),
                getMessageCreatedStrategy(), getJmsMessageType(), getDeserializationFilter(), isObjectMessageEnabled());
    }

    public void setBinding(JmsBinding binding) {
        this.binding = binding;
    }

    protected ExecutorService getAsyncStartStopExecutorService() {
        if (getComponent() == null) {
            throw new IllegalStateException(
                    "AsyncStartStopListener requires JmsComponent to be configured on this endpoint: " + this);
        }
        // use shared thread pool from component
        return getComponent().getAsyncStartStopExecutorService();
    }

    /**
     * The name of the JMS queue or topic to send to or receive from. It is a queue unless destinationType is topic.
     */
    public void setDestinationName(String destinationName) {
        this.destinationName = destinationName;
    }

    public String getDestinationName() {
        return destinationName;
    }

    @Override
    public HeaderFilterStrategy getHeaderFilterStrategy() {
        if (headerFilterStrategy == null) {
            headerFilterStrategy = new SjmsHeaderFilterStrategy(isIncludeAllJMSXProperties());
        }
        return headerFilterStrategy;
    }

    /**
     * A custom HeaderFilterStrategy that decides which Camel headers are sent as JMS properties, and which JMS
     * properties of a received message become Camel headers. It replaces the default strategy, so
     * includeAllJMSXProperties is then not used.
     */
    @Override
    public void setHeaderFilterStrategy(HeaderFilterStrategy strategy) {
        this.headerFilterStrategy = strategy;
    }

    public boolean isIncludeAllJMSXProperties() {
        return includeAllJMSXProperties;
    }

    /**
     * Whether to also send the JMSX headers of the Camel message that the JMS provider sets itself (JMSXUserID,
     * JMSXAppID, JMSXDeliveryCount, JMSXProducerTXID, JMSXConsumerTXID, JMSXRcvTimestamp, JMSXRecvTimestamp and
     * JMSXState) as JMS properties of the messages that the producer sends (and of the replies of the consumer). By
     * default they are not sent. The headers of a received message are not affected. Not used when headerFilterStrategy
     * is set.
     */
    public void setIncludeAllJMSXProperties(boolean includeAllJMSXProperties) {
        this.includeAllJMSXProperties = includeAllJMSXProperties;
    }

    public SessionAcknowledgementType getAcknowledgementMode() {
        return acknowledgementMode;
    }

    /**
     * The acknowledge mode of the JMS sessions of the consumer, and of a producer that sends without expecting a reply
     * (InOnly). AUTO_ACKNOWLEDGE: the session acknowledges each message, also when its exchange failed.
     * CLIENT_ACKNOWLEDGE: Camel acknowledges the message after its exchange has been routed, or recovers the session
     * when the exchange failed, so the message is delivered again. DUPS_OK_ACKNOWLEDGE: the session acknowledges
     * lazily, so a message may be delivered twice. For a transacted session use transacted=true, which sets
     * SESSION_TRANSACTED. A request/reply (InOut) producer and its reply consumer always use AUTO_ACKNOWLEDGE.
     */
    public void setAcknowledgementMode(SessionAcknowledgementType acknowledgementMode) {
        this.acknowledgementMode = acknowledgementMode;
    }

    public boolean isTopic() {
        return topic;
    }

    public int getConcurrentConsumers() {
        return concurrentConsumers;
    }

    /**
     * The number of JMS sessions, each with its own MessageConsumer, that the consumer opens on its JMS connection to
     * receive and route messages in parallel. Fixed when the consumer starts. With batching, each session collects its
     * own batches. On a topic, use more than 1 only with a shared subscription (sjms2), as each MessageConsumer of a
     * subscription that is not shared receives every message. A request/reply producer uses replyToConcurrentConsumers
     * for its replies.
     */
    public void setConcurrentConsumers(int concurrentConsumers) {
        this.concurrentConsumers = concurrentConsumers;
    }

    public int getReplyToConcurrentConsumers() {
        return replyToConcurrentConsumers;
    }

    /**
     * The number of JMS sessions, each with its own MessageConsumer, that a request/reply (InOut) producer uses to
     * receive the replies from its reply queue.
     */
    public void setReplyToConcurrentConsumers(int replyToConcurrentConsumers) {
        this.replyToConcurrentConsumers = replyToConcurrentConsumers;
    }

    public Boolean getExplicitQosEnabled() {
        return explicitQosEnabled;
    }

    /**
     * Whether the producer sends each message with the deliveryMode (or deliveryPersistent), priority and timeToLive of
     * the endpoint, instead of the defaults of the JMS provider. Setting one of those options turns this option on,
     * unless it is set to false. preserveMessageQos, by contrast, takes these values from the headers of each message.
     * Also keeps the JMSReplyTo of a message that is sent without expecting a reply (InOnly).
     */
    public void setExplicitQosEnabled(Boolean explicitQosEnabled) {
        this.explicitQosEnabled = explicitQosEnabled;
    }

    public boolean isExplicitQosEnabled() {
        return explicitQosEnabled != null ? explicitQosEnabled : false;
    }

    public int getPriority() {
        return priority;
    }

    /**
     * The JMS priority of the messages that the producer sends, from 1 to 9, where 9 is the highest (the JMS default is
     * 4). Setting it turns explicitQosEnabled on, unless that is set to false.
     */
    public void setPriority(int priority) {
        this.priority = priority;
        configuredQoS();
    }

    public boolean isDeliveryPersistent() {
        return deliveryPersistent;
    }

    /**
     * Whether the producer sends messages with the PERSISTENT delivery mode (true) or the NON_PERSISTENT one (false).
     * deliveryMode takes precedence. Also used for the replies that the consumer sends, unless
     * replyToDeliveryPersistent is false. Setting it turns explicitQosEnabled on, unless that is set to false.
     */
    public void setDeliveryPersistent(boolean deliveryPersistent) {
        this.deliveryPersistent = deliveryPersistent;
        configuredQoS();
    }

    public boolean isDisableReplyTo() {
        return disableReplyTo;
    }

    /**
     * Whether to ignore reply-to. The consumer sends no reply, neither to the JMSReplyTo of a received message nor to
     * replyTo. The producer sends an exchange that expects a reply (InOut) as a one-way message, without JMSReplyTo,
     * and does not wait for a reply. Use it when another system sends the reply, or to move messages from one broker to
     * another.
     */
    public void setDisableReplyTo(boolean disableReplyTo) {
        this.disableReplyTo = disableReplyTo;
    }

    public String getReplyToOverride() {
        return replyToOverride;
    }

    /**
     * The destination to set as JMSReplyTo of the messages that the producer sends, instead of the queue that Camel
     * receives the replies on (InOut), or the JMSReplyTo header (InOnly). A queue: or topic: prefix selects the type of
     * destination; without a prefix it is that of the endpoint. For request/reply, Camel still waits for the reply on
     * its own reply queue, so use it when another system forwards the reply to that queue.
     */
    public void setReplyToOverride(String replyToOverride) {
        this.replyToOverride = replyToOverride;
    }

    public boolean isReplyToDeliveryPersistent() {
        return replyToDeliveryPersistent;
    }

    /**
     * Set to false to send the replies of the consumer with the NON_PERSISTENT delivery mode, whatever
     * deliveryPersistent and deliveryMode are. When true, the replies get the delivery mode of deliveryPersistent and
     * deliveryMode. With preserveMessageQos, a JMSDeliveryMode header on the reply message wins.
     */
    public void setReplyToDeliveryPersistent(boolean replyToDeliveryPersistent) {
        this.replyToDeliveryPersistent = replyToDeliveryPersistent;
    }

    public String getEagerPoisonBody() {
        return eagerPoisonBody;
    }

    public boolean isEagerLoadingOfProperties() {
        return eagerLoadingOfProperties;
    }

    /**
     * Whether the consumer reads the body and the JMS properties of each message when it receives it, instead of when
     * the route first uses them. This costs time when the route does not use them, but finds a message that cannot be
     * read before it is routed (see eagerPoisonBody).
     */
    public void setEagerLoadingOfProperties(boolean eagerLoadingOfProperties) {
        this.eagerLoadingOfProperties = eagerLoadingOfProperties;
    }

    /**
     * With eagerLoadingOfProperties, the body to give the exchange of a message whose body or JMS properties cannot be
     * read (a poison message), so that an onException or a dead letter channel can process it; the exception is set on
     * the exchange, which is not redelivered. With batching, it is set on the exchange in the list, for the route to
     * check. A Simple expression. Set to false to turn this off, so such a message fails.
     */
    public void setEagerPoisonBody(String eagerPoisonBody) {
        this.eagerPoisonBody = eagerPoisonBody;
    }

    public Integer getDeliveryMode() {
        return deliveryMode;
    }

    /**
     * The JMS delivery mode of the messages that the producer sends: 1 (NON_PERSISTENT) or 2 (PERSISTENT), as defined
     * by jakarta.jms.DeliveryMode. Takes precedence over deliveryPersistent, and is also used for the replies that the
     * consumer sends, unless replyToDeliveryPersistent is false. Setting it turns explicitQosEnabled on, unless that is
     * set to false.
     */
    public void setDeliveryMode(Integer deliveryMode) {
        this.deliveryMode = deliveryMode;
        configuredQoS();
    }

    public long getTimeToLive() {
        return timeToLive;
    }

    /**
     * The time to live in millis of the messages that the producer sends: the JMS provider discards a message that is
     * not delivered within this time. -1 (the default) or 0 means that the messages do not expire. For request/reply
     * (InOut) it takes precedence over requestTimeout as the time to live of the request. Also used for the replies
     * that the consumer sends. Setting it turns explicitQosEnabled on, unless that is set to false.
     */
    public void setTimeToLive(long timeToLive) {
        this.timeToLive = timeToLive;
        configuredQoS();
    }

    public String getClientId() {
        return clientId;
    }

    /**
     * The JMS client ID that the consumer sets on its JMS connection (Connection.setClientID). The JMS provider allows
     * a client ID on one connection at a time, so each consumer endpoint needs its own (the sessions of
     * concurrentConsumers share the connection). A durable topic subscription that is not shared needs it. A
     * request/reply producer sets it, with the suffix .CamelReplyManager, on the connection of its reply consumer.
     */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public String getDurableSubscriptionName() {
        return durableSubscriptionName;
    }

    /**
     * The name of the durable subscription that the consumer creates on the topic, so the JMS provider keeps its
     * messages while the consumer is offline. A durable subscription that is not shared is identified by this name
     * together with the clientId, so clientId must be set too. Not used for a queue.
     */
    public void setDurableSubscriptionName(String durableSubscriptionName) {
        this.durableSubscriptionName = durableSubscriptionName;
    }

    public long getRequestTimeout() {
        return requestTimeout;
    }

    /**
     * The time in millis that a request/reply (InOut) producer waits for the reply; the exchange then fails with an
     * ExchangeTimedOutException. The CamelJmsRequestTimeout header overrides it per message. It is also the time to
     * live of the request message, unless timeToLive is set or disableTimeToLive is enabled. The component option
     * requestTimeoutCheckerInterval sets how often the timeouts are checked.
     */
    public void setRequestTimeout(long requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    public String getMessageSelector() {
        return messageSelector;
    }

    /**
     * A JMS message selector, a condition in SQL-92 syntax on the JMS headers and properties of a message (such as
     * JMSPriority &gt; 4 AND region = 'EU'), that selects the messages the consumer receives. Also used when pollEnrich
     * or a ConsumerTemplate receives from the endpoint. Not used for the replies of request/reply.
     */
    public void setMessageSelector(String messageSelector) {
        this.messageSelector = messageSelector;
    }

    public boolean isTransacted() {
        return transacted;
    }

    /**
     * Whether the consumer and the producer use a transacted JMS session (a local transaction), which sets
     * acknowledgementMode to SESSION_TRANSACTED. The consumer commits the session after the exchange has been routed,
     * or rolls it back when the exchange failed, so the JMS provider delivers the message again. The producer commits
     * or rolls back its session when the exchange completes. A producer cannot be both transacted and InOut, and a
     * transacted consumer always routes synchronously.
     */
    public void setTransacted(boolean transacted) {
        if (transacted) {
            setAcknowledgementMode(SessionAcknowledgementType.SESSION_TRANSACTED);
        }
        this.transacted = transacted;
    }

    public String getReplyTo() {
        return replyTo;
    }

    /**
     * The name of a queue for the replies of request/reply. On the producer, Camel sets it as the JMSReplyTo of each
     * request and receives the replies from it, instead of from a temporary queue. Only this producer should consume
     * from the queue (see replyToType), so give each producer its own queue. Setting it makes the endpoint use the
     * InOut exchange pattern. On the consumer, Camel sends the reply of every received message to this destination,
     * instead of to the JMSReplyTo of the message.
     */
    public void setReplyTo(String replyTo) {
        this.replyTo = replyTo;
        setExchangePattern(ExchangePattern.InOut);
    }

    public ReplyToType getReplyToType() {
        return replyToType;
    }

    /**
     * The kind of queue that a request/reply (InOut) producer receives its replies on: Temporary, a temporary queue
     * that the producer creates, or Exclusive, the queue named by replyTo, which only this producer consumes from. The
     * kind follows from replyTo: without replyTo a temporary queue is always used, whatever replyToType says, and
     * Temporary together with replyTo fails when the producer starts.
     */
    public void setReplyToType(ReplyToType replyToType) {
        this.replyToType = replyToType;
    }

    public boolean isTestConnectionOnStartup() {
        return testConnectionOnStartup;
    }

    /**
     * Whether the consumer and the producer open (and close) a JMS connection when they start, so that Camel fails to
     * start when the JMS broker cannot be reached, instead of starting with a consumer or producer that fails later.
     */
    public void setTestConnectionOnStartup(boolean testConnectionOnStartup) {
        this.testConnectionOnStartup = testConnectionOnStartup;
    }

    /**
     * Whether the consumer starts its listener container (its JMS connection, sessions and MessageConsumers) on a
     * separate thread, so the route starts without waiting for the JMS broker. If the listener container fails to
     * start, the error is logged at WARN level, and the consumer receives no messages until the route is restarted.
     */
    public void setAsyncStartListener(boolean asyncStartListener) {
        this.asyncStartListener = asyncStartListener;
    }

    /**
     * Whether the consumer stops its listener container (its JMS connection, sessions and MessageConsumers) on a
     * separate thread, so stopping the route does not wait for it.
     */
    public void setAsyncStopListener(boolean asyncStopListener) {
        this.asyncStopListener = asyncStopListener;
    }

    public boolean isAsyncStartListener() {
        return asyncStartListener;
    }

    public boolean isAsyncStopListener() {
        return asyncStopListener;
    }

    public boolean isAutoStartup() {
        return autoStartup;
    }

    /**
     * Whether the consumer starts its listener container (its JMS connection, sessions and MessageConsumers) when the
     * consumer starts. When false, the consumer receives no messages until the listener container is started from Java
     * with SjmsConsumer.startListenerContainer().
     */
    public void setAutoStartup(boolean autoStartup) {
        this.autoStartup = autoStartup;
    }

    public DestinationCreationStrategy getDestinationCreationStrategy() {
        return destinationCreationStrategy;
    }

    /**
     * A custom DestinationCreationStrategy that creates the jakarta.jms.Destination for a destination name, and the
     * temporary queue for the replies of request/reply. The default calls Session.createQueue, Session.createTopic or
     * Session.createTemporaryQueue.
     */
    public void setDestinationCreationStrategy(DestinationCreationStrategy destinationCreationStrategy) {
        this.destinationCreationStrategy = destinationCreationStrategy;
    }

    public boolean isReplyToSameDestinationAllowed() {
        return replyToSameDestinationAllowed;
    }

    /**
     * Whether the consumer may send a reply to the destination it consumes from, when the JMSReplyTo of a message is
     * its JMSDestination. By default no reply is sent then, to avoid an endless loop of the consumer receiving its own
     * replies.
     */
    public void setReplyToSameDestinationAllowed(boolean replyToSameDestinationAllowed) {
        this.replyToSameDestinationAllowed = replyToSameDestinationAllowed;
    }

    public boolean isAllowNullBody() {
        return allowNullBody;
    }

    /**
     * Whether the producer may send a message with a null body, as a JMS message without a body. When false, a null
     * body fails with a JMSException.
     */
    public void setAllowNullBody(boolean allowNullBody) {
        this.allowNullBody = allowNullBody;
    }

    public boolean isMapJmsMessage() {
        return mapJmsMessage;
    }

    /**
     * Whether Camel maps the body of a received JMS message to a Java type: a TextMessage to a String, a BytesMessage
     * to a byte array, a MapMessage to a Map, a StreamMessage to an InputStream, and an ObjectMessage (with
     * objectMessageEnabled) to its object. When false, the body is the jakarta.jms.Message itself.
     */
    public void setMapJmsMessage(boolean mapJmsMessage) {
        this.mapJmsMessage = mapJmsMessage;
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
     * transferException) require this option to be enabled.
     */
    public void setObjectMessageEnabled(boolean objectMessageEnabled) {
        this.objectMessageEnabled = objectMessageEnabled;
    }

    public MessageCreatedStrategy getMessageCreatedStrategy() {
        return messageCreatedStrategy;
    }

    /**
     * A MessageCreatedStrategy that Camel calls each time it creates a jakarta.jms.Message to send (also for the
     * replies of the consumer), to change the message before it is sent.
     */
    public void setMessageCreatedStrategy(MessageCreatedStrategy messageCreatedStrategy) {
        this.messageCreatedStrategy = messageCreatedStrategy;
    }

    public JmsKeyFormatStrategy getJmsKeyFormatStrategy() {
        return jmsKeyFormatStrategy;
    }

    /**
     * The strategy that encodes the names of Camel headers into names that JMS allows for message properties when
     * sending, and decodes them when receiving. The default replaces a dot with _DOT_ and a hyphen with _HYPHEN_, and
     * back. Refer to a custom org.apache.camel.component.sjms.jms.JmsKeyFormatStrategy with the # notation.
     */
    public void setJmsKeyFormatStrategy(JmsKeyFormatStrategy jmsKeyFormatStrategy) {
        this.jmsKeyFormatStrategy = jmsKeyFormatStrategy;
    }

    public ConnectionFactory getConnectionFactory() {
        return connectionFactory;
    }

    /**
     * The JMS ConnectionFactory that creates the JMS connections; set it on the component or on the endpoint. The
     * producer opens and closes a connection for each message it sends, so use a pooling ConnectionFactory for
     * producers.
     */
    public void setConnectionFactory(ConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    public ExceptionListener getExceptionListener() {
        return exceptionListener;
    }

    /**
     * A jakarta.jms.ExceptionListener that the consumer (and the reply consumer of a request/reply producer) notifies
     * when its JMS connection fails, or when a JMSException occurs while it handles a message. The consumer reconnects
     * by itself (see recoveryInterval).
     */
    public void setExceptionListener(ExceptionListener exceptionListener) {
        this.exceptionListener = exceptionListener;
    }

    public JmsObjectFactory getJmsObjectFactory() {
        return jmsObjectFactory;
    }

    public void setJmsObjectFactory(JmsObjectFactory jmsObjectFactory) {
        this.jmsObjectFactory = jmsObjectFactory;
    }

    public boolean isTransferException() {
        return transferException;
    }

    /**
     * For request/reply (InOut): whether the consumer sends the exception of a failed exchange back as the reply, in a
     * JMS ObjectMessage, and the producer, when it receives such a reply, sets the exception on its exchange, so the
     * caller fails with it. The exception must be Serializable, and both sides need objectMessageEnabled. Without it, a
     * failed exchange gets no reply, and the caller fails when its requestTimeout has passed. Java serialization
     * couples the producer and the consumer to the same exception classes.
     */
    public void setTransferException(boolean transferException) {
        this.transferException = transferException;
    }

    public boolean isDisableTimeToLive() {
        return disableTimeToLive;
    }

    /**
     * For request/reply (InOut): whether to send the request without the time to live that Camel otherwise sets from
     * requestTimeout, so that the request does not expire on the broker when the clocks of the sender and the receiver
     * differ. A timeToLive that is set still applies.
     */
    public void setDisableTimeToLive(boolean disableTimeToLive) {
        this.disableTimeToLive = disableTimeToLive;
    }

    public long getRecoveryInterval() {
        return recoveryInterval;
    }

    /**
     * The time in millis between the attempts of the consumer (and of the reply consumer of a request/reply producer)
     * to reconnect after its JMS connection failed. The first attempt is made 1 second after the failure, and the
     * attempts go on until one succeeds or the consumer stops.
     */
    public void setRecoveryInterval(long recoveryInterval) {
        this.recoveryInterval = recoveryInterval;
    }

    public boolean isAsyncConsumer() {
        return asyncConsumer;
    }

    /**
     * Whether the consumer lets the asynchronous routing engine continue an exchange, and receives the next message
     * before that exchange is done. A message may then be acknowledged before its exchange is done, and messages may be
     * processed out of order. By default each exchange is routed fully before the next message is received. Not used
     * when transacted or synchronous is enabled.
     */
    public void setAsyncConsumer(boolean asyncConsumer) {
        this.asyncConsumer = asyncConsumer;
    }

    public boolean isSynchronous() {
        return synchronous;
    }

    /**
     * Whether to process strictly synchronously: the producer completes each send, and waits for the reply of
     * request/reply, on the calling thread, and the consumer routes each exchange fully before it receives the next
     * message, even with asyncConsumer.
     */
    public void setSynchronous(boolean synchronous) {
        this.synchronous = synchronous;
    }

    public JmsMessageType getJmsMessageType() {
        return jmsMessageType;
    }

    /**
     * The type of JMS message to send, instead of the type that Camel chooses from the body: Bytes, Map, Object, Stream
     * or Text. Camel converts the body to what the message type needs. Object needs objectMessageEnabled. Also used for
     * the replies that the consumer sends.
     */
    public void setJmsMessageType(JmsMessageType jmsMessageType) {
        if (jmsMessageType == JmsMessageType.Blob && !supportBlobMessage()) {
            throw new IllegalArgumentException("BlobMessage is not supported by this implementation");
        }
        this.jmsMessageType = jmsMessageType;
    }

    /**
     * Enable batch consuming. The route receives one Exchange per batch, whose body is a list of Exchange objects, one
     * for each JMS message, instead of one Exchange per message.
     */
    public void setBatching(boolean batching) {
        this.batching = batching;
    }

    public boolean isBatching() {
        return this.batching;
    }

    /**
     * Maximum number of messages per batch.
     */
    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public int getBatchSize() {
        return batchSize;
    }

    /**
     * Time in millis, measured from the first message received into a new batch, after which the batch is dispatched
     * even if batchSize has not been reached, comparable to the Aggregator EIP's completionInterval. Default is 1000
     * ms, that is 1 second. Set to 0 to disable the interval, so a batch is only dispatched when batchSize is reached
     * (not recommended).
     */
    public void setBatchInterval(long batchInterval) {
        this.batchInterval = batchInterval;
    }

    public long getBatchInterval() {
        return this.batchInterval;
    }
}
