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
package org.apache.camel.component.pulsar;

import java.util.concurrent.TimeUnit;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.pulsar.utils.consumers.SubscriptionInitialPosition;
import org.apache.camel.component.pulsar.utils.consumers.SubscriptionMode;
import org.apache.camel.component.pulsar.utils.consumers.SubscriptionType;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.pulsar.client.api.BatcherBuilder;
import org.apache.pulsar.client.api.CompressionType;
import org.apache.pulsar.client.api.MessageRouter;
import org.apache.pulsar.client.api.MessageRoutingMode;
import org.apache.pulsar.client.api.RedeliveryBackoff;
import org.apache.pulsar.client.api.RegexSubscriptionMode;

import static org.apache.camel.component.pulsar.utils.consumers.SubscriptionInitialPosition.LATEST;
import static org.apache.camel.component.pulsar.utils.consumers.SubscriptionMode.DURABLE;
import static org.apache.camel.component.pulsar.utils.consumers.SubscriptionType.EXCLUSIVE;

@UriParams
public class PulsarConfiguration implements Cloneable {

    @UriParam(label = "common",
              description = "The Pulsar service URL to connect to, such as pulsar://localhost:6650, or "
                            + "pulsar+ssl://host:6651 for TLS. Not used when a pulsarClient is given.")
    private String serviceUrl;
    @UriParam(label = "common",
              description = "The fully qualified class name of the Pulsar authentication plugin, such as "
                            + "org.apache.pulsar.client.impl.auth.AuthenticationToken. Only used together with "
                            + "authenticationParams, and not when a pulsarClient is given.")
    private String authenticationClass;
    @UriParam(label = "common",
              description = "The parameters of the authentication plugin set in authenticationClass, as one string in the "
                            + "format that the plugin reads. Only used together with authenticationClass, and not when a "
                            + "pulsarClient is given.",
              security = "secret")
    private String authenticationParams;
    @UriParam(label = "security",
              description = "The path of a PEM file with the certificates of the certificate authorities to trust, "
                            + "for a broker on pulsar+ssl:// whose certificate is not signed by an authority that the "
                            + "JVM trusts. Not used when a pulsarClient is given.")
    private String tlsTrustCertsFilePath;
    @UriParam(label = "security", defaultValue = "true", security = "insecure:ssl", insecureValue = "false",
              description = "Whether to check that the certificate of the broker matches the host Camel connects "
                            + "to, with pulsar+ssl://. When disabled, any certificate trusted by the client is "
                            + "accepted, whatever host it was issued for. Not used when a pulsarClient is given.")
    private boolean hostnameVerification = true;
    @UriParam(label = "consumer",
              description = "Whether the topic of the endpoint URI is a regular expression. The consumer then subscribes to "
                            + "all the topics of the namespace whose name matches it, also to the topics created later.")
    private boolean topicsPattern;
    @UriParam(label = "consumer", defaultValue = "PersistentOnly", enums = "PersistentOnly,NonPersistentOnly,AllTopics",
              description = "Which topics a topicsPattern subscription covers: the persistent topics, the non-persistent "
                            + "topics, or all topics. Only used when topicsPattern is enabled.")
    private RegexSubscriptionMode subscriptionTopicsMode;
    @UriParam(label = "consumer", defaultValue = "subs",
              description = "The name of the subscription. The broker creates the subscription when it does not exist yet.")
    private String subscriptionName = "subs";
    @UriParam(label = "consumer", defaultValue = "EXCLUSIVE", enums = "EXCLUSIVE,SHARED,FAILOVER,KEY_SHARED",
              description = "The subscription type. EXCLUSIVE allows a single consumer on the subscription. SHARED spreads "
                            + "the messages over the consumers. FAILOVER delivers the messages to one active consumer, and the "
                            + "others take over when it disconnects. KEY_SHARED spreads the messages over the consumers by "
                            + "key, the messages of a key going to the same consumer.")
    private SubscriptionType subscriptionType = EXCLUSIVE;
    @UriParam(label = "consumer", defaultValue = "DURABLE", enums = "DURABLE,NON_DURABLE",
              description = "Determines the subscription mode for the consumer. Durable subscriptions persist the cursor position "
                            + "if the consumer disconnects while non-durable subscriptions do not.")
    private SubscriptionMode subscriptionMode = DURABLE;
    @UriParam(label = "consumer", defaultValue = "1",
              description = "The number of Pulsar consumers to subscribe with the SHARED, FAILOVER and KEY_SHARED "
                            + "subscription types. The EXCLUSIVE subscription type always uses one consumer.")
    private int numberOfConsumers = 1;
    @UriParam(label = "consumer", defaultValue = "10",
              description = "The size of the receiver queue of each consumer: how many messages the consumer fetches from "
                            + "the broker ahead of processing them. 0 turns prefetching off.")
    private int consumerQueueSize = 10;
    @UriParam(label = "consumer", defaultValue = "sole-consumer",
              description = "The name of the consumer with the EXCLUSIVE subscription type. The name identifies the consumer, "
                            + "for example in the topic stats.")
    private String consumerName = "sole-consumer";
    @UriParam(label = "producer",
              description = "Name of the producer. If unset, lets Pulsar select a unique identifier.")
    private String producerName;
    @UriParam(label = "consumer", defaultValue = "cons",
              description = "The prefix of the consumer names with the SHARED, FAILOVER and KEY_SHARED subscription types. "
                            + "Each consumer is named the prefix followed by its index, starting at 0.")
    private String consumerNamePrefix = "cons";
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether the route acknowledges the messages itself. When enabled, the consumer neither "
                            + "acknowledges nor negatively acknowledges a message after the route, and sets a "
                            + "PulsarMessageReceipt in the message_receipt header instead, to acknowledge the message with "
                            + "before ackTimeoutMillis expires.")
    private boolean allowManualAcknowledgement;
    @UriParam(label = "consumer", defaultValue = "10000",
              description = "The time in milliseconds after which a message that is not acknowledged is redelivered. 0 turns "
                            + "the timeout off; any other value must be at least 1000.")
    private long ackTimeoutMillis = 10000;
    @UriParam(label = "consumer", defaultValue = "60000000",
              description = "The delay in microseconds before a message that failed in the route (negatively acknowledged) "
                            + "is redelivered. The default is 1 minute. Not used when negativeAckRedeliveryBackoff is set.")
    private long negativeAckRedeliveryDelayMicros = 60000000;
    @UriParam(label = "consumer",
              description = "A RedeliveryBackoff, such as a MultiplierRedeliveryBackoff, that gives the delay before a "
                            + "message whose ackTimeoutMillis expired is redelivered, from the number of times it was "
                            + "redelivered. Only used when ackTimeoutMillis is not 0.")
    private RedeliveryBackoff ackTimeoutRedeliveryBackoff;
    @UriParam(label = "consumer",
              description = "A RedeliveryBackoff, such as a MultiplierRedeliveryBackoff, that gives the delay before a "
                            + "negatively acknowledged message is redelivered, from the number of times it was redelivered. "
                            + "When set, negativeAckRedeliveryDelayMicros is not used.")
    private RedeliveryBackoff negativeAckRedeliveryBackoff;
    @UriParam(label = "consumer", defaultValue = "100",
              description = "The time in milliseconds during which the consumer groups the acknowledgements before it sends "
                            + "them to the broker. 0 sends each acknowledgement at once.")
    private long ackGroupTimeMillis = 100;
    @UriParam(label = "consumer", defaultValue = "LATEST", enums = "EARLIEST,LATEST",
              description = "Where a new subscription starts: LATEST at the next message published, EARLIEST at the oldest "
                            + "message kept in the topic. Not used when the subscription already exists.")
    private SubscriptionInitialPosition subscriptionInitialPosition = LATEST;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether to read the compacted topic instead of its full backlog, so that up to the point of the "
                            + "last compaction only the latest message of each key is received. Only for persistent topics "
                            + "with the EXCLUSIVE or FAILOVER subscription type: with SHARED or KEY_SHARED the subscribe "
                            + "fails.")
    private boolean readCompacted;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "When enabled, allows each individual message in a batch to be acknowledged independently."
                            + " By default Pulsar redelivers the entire batch when any single message in the batch is"
                            + " not acknowledged. This option also requires the Pulsar broker to be configured with"
                            + " acknowledgmentAtBatchIndexLevelEnabled=true.")
    private boolean enableBatchIndexAcknowledgment;
    @UriParam(label = "consumer",
              description = "The number of redeliveries after which a message is sent to the dead letter topic instead. Must "
                            + "be greater than 0. If not set, Camel creates no dead letter policy, and deadLetterTopic and "
                            + "retryLetterTopic are not used.")
    private Integer maxRedeliverCount;
    @UriParam(label = "consumer",
              description = "The name of the dead letter topic. Only used when maxRedeliverCount is set. If not set, the "
                            + "Pulsar client uses topicName-subscriptionName-DLQ.")
    private String deadLetterTopic;
    @UriParam(label = "consumer",
              description = "Whether to enable the retry letter topic mode of the Pulsar consumer: the consumer also "
                            + "subscribes to the retry letter topic, which receives the messages passed to "
                            + "Consumer.reconsumeLater. Camel itself negatively acknowledges a failed message and does not "
                            + "call reconsumeLater. If maxRedeliverCount is not set, the Pulsar client uses its default dead "
                            + "letter policy of 16 redeliveries.")
    private boolean enableRetry;
    @UriParam(label = "consumer",
              description = "The name of the retry letter topic. Only used when enableRetry is enabled and maxRedeliverCount "
                            + "is set. If not set, the Pulsar client uses topicName-subscriptionName-RETRY.")
    private String retryLetterTopic;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the Pulsar client delivers the messages to a message listener, on the listener threads "
                            + "of the client, or Camel receives them with a thread pool of its own of numberOfConsumerThreads "
                            + "threads for each consumer.")
    private boolean messageListener = true;
    @UriParam(label = "consumer", defaultValue = "1",
              description = "The number of threads that receive and process the messages of each consumer, when "
                            + "messageListener is disabled.")
    private int numberOfConsumerThreads = 1;
    @UriParam(label = "consumer", enums = "AUTO_SPLIT",
              description = "The key shared policy of the consumers, for the KEY_SHARED subscription type. AUTO_SPLIT has "
                            + "the broker split the hash range of the message keys over the consumers. The STICKY policy of "
                            + "the Pulsar client needs hash ranges assigned to each consumer, which Camel does not set, so it "
                            + "is not supported.")
    private String keySharedPolicy;
    @UriParam(label = "producer", defaultValue = "30000",
              description = "The time in milliseconds within which the broker must acknowledge a sent message, otherwise the "
                            + "send fails. 0 means no timeout.")
    private int sendTimeoutMs = 30000;
    @UriParam(label = "producer",
              defaultValue = "false",
              description = "Whether a send waits when the queue of pending messages (maxPendingMessages) is full, instead "
                            + "of failing with a ProducerQueueIsFullError.")
    private boolean blockIfQueueFull;
    @UriParam(label = "producer",
              defaultValue = "1000",
              description = "The maximum number of sent messages that wait for the acknowledgement of the broker. When the "
                            + "queue is full, a send fails, unless blockIfQueueFull is enabled. 0 means no limit. Must not be "
                            + "greater than maxPendingMessagesAcrossPartitions.")
    private int maxPendingMessages = 1000;
    @UriParam(label = "producer",
              defaultValue = "50000",
              description = "The maximum number of pending messages across all the partitions of a partitioned topic, each "
                            + "partition having its own queue of pending messages. The maxPendingMessages value is reduced if "
                            + "(number of partitions * maxPendingMessages) exceeds this value. When it is lower than "
                            + "maxPendingMessages, maxPendingMessages is used.")
    @Metadata(deprecationNote = "The Pulsar client deprecates it, as it limits the memory used by the pending messages of"
                                + " all the producers of a client instead")
    @Deprecated
    private int maxPendingMessagesAcrossPartitions = 50000;
    @UriParam(label = "producer",
              defaultValue = "1000",
              description = "The maximum time in microseconds that the producer holds the messages to send them in one "
                            + "batch. Only used when batchingEnabled is true, and then it must be at least 1000 "
                            + "(1 millisecond).")
    private long batchingMaxPublishDelayMicros = TimeUnit.MILLISECONDS.toMicros(1);
    @UriParam(label = "producer", defaultValue = "1000",
              description = "The maximum number of messages in a batch, when batchingEnabled is true.")
    private int batchingMaxMessages = 1000;
    @UriParam(label = "producer",
              defaultValue = "true",
              description = "Whether the producer groups the messages into batches. Must be disabled to use chunkingEnabled.")
    private boolean batchingEnabled = true;
    @UriParam(label = "producer",
              description = "Control batching method used by the producer. DEFAULT batches the messages together"
                            + " regardless of their key. KEY_BASED batches the messages of each key separately, so that a"
                            + " Key_Shared subscription spreads the keys over its consumers. A custom BatcherBuilder can be"
                            + " given as a bean reference.",
              defaultValue = "DEFAULT", enums = "DEFAULT,KEY_BASED")
    private BatcherBuilder batcherBuilder = BatcherBuilder.DEFAULT;
    @UriParam(label = "producer",
              description = "The first message published will have a sequence Id of initialSequenceId plus one. The"
                            + " default -1 leaves it to the Pulsar client, which continues after the last sequence id the"
                            + " broker has for the producer name.",
              defaultValue = "-1")
    private long initialSequenceId = -1;
    @UriParam(label = "producer", defaultValue = "NONE",
              enums = "NONE,LZ4,ZLIB,ZSTD,SNAPPY",
              description = "The compression type of the message payloads.")
    private CompressionType compressionType = CompressionType.NONE;
    @UriParam(label = "producer",
              defaultValue = "false",
              description = "Whether the producer splits a message that is larger than the maximum message size of the "
                            + "broker into chunks, which the consumer joins again. Requires batchingEnabled to be false, "
                            + "otherwise the producer fails to start.")
    private boolean chunkingEnabled;
    @UriParam(label = "producer", defaultValue = "RoundRobinPartition",
              enums = "SinglePartition,RoundRobinPartition,CustomPartition",
              description = "How the producer chooses the partition of a partitioned topic for a message without a key: "
                            + "RoundRobinPartition spreads the messages over all the partitions, SinglePartition sends them "
                            + "all to one partition picked at random, and CustomPartition uses the messageRouter, which it "
                            + "requires. A message with a key goes to the partition given by the hash of its key "
                            + "(hashingScheme). Not used when messageRouter is set.")
    private MessageRoutingMode messageRoutingMode = MessageRoutingMode.RoundRobinPartition;
    @UriParam(label = "producer",
              description = "A custom MessageRouter that chooses the partition of a partitioned topic for each message. When "
                            + "set, messageRoutingMode is not used.")
    private MessageRouter messageRouter;
    @UriParam(label = "producer",
              enums = "JavaStringHash,Murmur3_32Hash", defaultValue = "JavaStringHash",
              description = "The hash function of the message key that chooses the partition of a message with a key, with "
                            + "the RoundRobinPartition and SinglePartition routing modes.")
    private String hashingScheme = "JavaStringHash";
    @UriParam(label = "producer,advanced", security = "insecure:serialization",
              description = "Whether the producer sends a body that does not convert to a byte array (such as a Map, a List,"
                            + " a number or a POJO) with Java serialization, as Camel did before 4.24. Such a message can only"
                            + " be read by a Java client that deserializes it. By default the producer fails such a body:"
                            + " marshal it first, for example to JSON.")
    @Metadata(deprecationNote = "Java serialization of the body is kept only for compatibility, and will be removed:"
                                + " marshal the body before sending it")
    @Deprecated
    private boolean allowJavaSerializedObject;

    /**
     * Returns a copy of this configuration
     */
    public PulsarConfiguration copy() {
        try {
            return (PulsarConfiguration) clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

    @Deprecated
    public boolean isAllowJavaSerializedObject() {
        return allowJavaSerializedObject;
    }

    /**
     * Whether the producer sends a body that does not convert to a byte array (such as a Map, a List, a number or a
     * POJO) with Java serialization, as Camel did before 4.24. Such a message can only be read by a Java client that
     * deserializes it. By default the producer fails such a body: marshal it first, for example to JSON.
     */
    @Deprecated
    public void setAllowJavaSerializedObject(boolean allowJavaSerializedObject) {
        this.allowJavaSerializedObject = allowJavaSerializedObject;
    }

    public boolean isTopicsPattern() {
        return topicsPattern;
    }

    /**
     * Whether the topic of the endpoint URI is a regular expression. The consumer then subscribes to all the topics of
     * the namespace whose name matches it, also to the topics created later.
     */
    public void setTopicsPattern(boolean topicsPattern) {
        this.topicsPattern = topicsPattern;
    }

    public RegexSubscriptionMode getSubscriptionTopicsMode() {
        return subscriptionTopicsMode;
    }

    /**
     * Which topics a topicsPattern subscription covers: the persistent topics, the non-persistent topics, or all
     * topics. Only used when topicsPattern is enabled.
     */
    public void setSubscriptionTopicsMode(RegexSubscriptionMode subscriptionTopicsMode) {
        this.subscriptionTopicsMode = subscriptionTopicsMode;
    }

    public String getSubscriptionName() {
        return subscriptionName;
    }

    /**
     * The name of the subscription. The broker creates the subscription when it does not exist yet.
     */
    public void setSubscriptionName(String subscriptionName) {
        this.subscriptionName = subscriptionName;
    }

    public SubscriptionType getSubscriptionType() {
        return subscriptionType;
    }

    /**
     * The subscription type. EXCLUSIVE allows a single consumer on the subscription. SHARED spreads the messages over
     * the consumers. FAILOVER delivers the messages to one active consumer, and the others take over when it
     * disconnects. KEY_SHARED spreads the messages over the consumers by key, the messages of a key going to the same
     * consumer.
     */
    public void setSubscriptionType(SubscriptionType subscriptionType) {
        this.subscriptionType = subscriptionType;
    }

    public SubscriptionMode getSubscriptionMode() {
        return subscriptionMode;
    }

    /**
     * Determines the subscription mode for the consumer. Durable subscriptions persist the cursor position if the
     * consumer disconnects while non-durable subscriptions do not.
     */
    public void setSubscriptionMode(SubscriptionMode subscriptionMode) {
        this.subscriptionMode = subscriptionMode;
    }

    public int getNumberOfConsumers() {
        return numberOfConsumers;
    }

    /**
     * The number of Pulsar consumers to subscribe with the SHARED, FAILOVER and KEY_SHARED subscription types. The
     * EXCLUSIVE subscription type always uses one consumer.
     */
    public void setNumberOfConsumers(int numberOfConsumers) {
        this.numberOfConsumers = numberOfConsumers;
    }

    public int getConsumerQueueSize() {
        return consumerQueueSize;
    }

    /**
     * The size of the receiver queue of each consumer: how many messages the consumer fetches from the broker ahead of
     * processing them. 0 turns prefetching off.
     */
    public void setConsumerQueueSize(int consumerQueueSize) {
        this.consumerQueueSize = consumerQueueSize;
    }

    public String getConsumerName() {
        return consumerName;
    }

    /**
     * The name of the consumer with the EXCLUSIVE subscription type. The name identifies the consumer, for example in
     * the topic stats.
     */
    public void setConsumerName(String consumerName) {
        this.consumerName = consumerName;
    }

    public String getProducerName() {
        return producerName;
    }

    /**
     * Name of the producer. If unset, lets Pulsar select a unique identifier.
     */
    public void setProducerName(String producerName) {
        this.producerName = producerName;
    }

    public String getConsumerNamePrefix() {
        return consumerNamePrefix;
    }

    /**
     * The prefix of the consumer names with the SHARED, FAILOVER and KEY_SHARED subscription types. Each consumer is
     * named the prefix followed by its index, starting at 0.
     */
    public void setConsumerNamePrefix(String consumerNamePrefix) {
        this.consumerNamePrefix = consumerNamePrefix;
    }

    public boolean isAllowManualAcknowledgement() {
        return allowManualAcknowledgement;
    }

    /**
     * Whether the route acknowledges the messages itself. When enabled, the consumer neither acknowledges nor
     * negatively acknowledges a message after the route, and sets a PulsarMessageReceipt in the message_receipt header
     * instead, to acknowledge the message with before ackTimeoutMillis expires.
     */
    public void setAllowManualAcknowledgement(boolean allowManualAcknowledgement) {
        this.allowManualAcknowledgement = allowManualAcknowledgement;
    }

    public long getAckTimeoutMillis() {
        return ackTimeoutMillis;
    }

    /**
     * The time in milliseconds after which a message that is not acknowledged is redelivered. 0 turns the timeout off;
     * any other value must be at least 1000.
     */
    public void setAckTimeoutMillis(long ackTimeoutMillis) {
        this.ackTimeoutMillis = ackTimeoutMillis;
    }

    public long getAckGroupTimeMillis() {
        return ackGroupTimeMillis;
    }

    /**
     * The time in milliseconds during which the consumer groups the acknowledgements before it sends them to the
     * broker. 0 sends each acknowledgement at once.
     */
    public void setAckGroupTimeMillis(long ackGroupTimeMillis) {
        this.ackGroupTimeMillis = ackGroupTimeMillis;
    }

    /**
     * The time in milliseconds within which the broker must acknowledge a sent message, otherwise the send fails. 0
     * means no timeout.
     */
    public void setSendTimeoutMs(int sendTimeoutMs) {
        this.sendTimeoutMs = sendTimeoutMs;
    }

    public int getSendTimeoutMs() {
        return sendTimeoutMs;
    }

    /**
     * Whether a send waits when the queue of pending messages (maxPendingMessages) is full, instead of failing with a
     * ProducerQueueIsFullError.
     */
    public void setBlockIfQueueFull(boolean blockIfQueueFull) {
        this.blockIfQueueFull = blockIfQueueFull;
    }

    public boolean isBlockIfQueueFull() {
        return blockIfQueueFull;
    }

    /**
     * The maximum number of sent messages that wait for the acknowledgement of the broker. When the queue is full, a
     * send fails, unless blockIfQueueFull is enabled. 0 means no limit. Must not be greater than
     * maxPendingMessagesAcrossPartitions.
     */
    public void setMaxPendingMessages(int maxPendingMessages) {
        this.maxPendingMessages = maxPendingMessages;
    }

    public int getMaxPendingMessages() {
        return maxPendingMessages;
    }

    /**
     * The maximum number of pending messages across all the partitions of a partitioned topic, each partition having
     * its own queue of pending messages. The maxPendingMessages value is reduced if (number of partitions *
     * maxPendingMessages) exceeds this value. When it is lower than maxPendingMessages, maxPendingMessages is used.
     */
    @Deprecated
    public void setMaxPendingMessagesAcrossPartitions(int maxPendingMessagesAcrossPartitions) {
        this.maxPendingMessagesAcrossPartitions = maxPendingMessagesAcrossPartitions;
    }

    @Deprecated
    public int getMaxPendingMessagesAcrossPartitions() {
        return maxPendingMessagesAcrossPartitions;
    }

    /**
     * The maximum time in microseconds that the producer holds the messages to send them in one batch. Only used when
     * batchingEnabled is true, and then it must be at least 1000 (1 millisecond).
     */
    public void setBatchingMaxPublishDelayMicros(long batchingMaxPublishDelayMicros) {
        this.batchingMaxPublishDelayMicros = batchingMaxPublishDelayMicros;
    }

    public long getBatchingMaxPublishDelayMicros() {
        return batchingMaxPublishDelayMicros;
    }

    /**
     * The maximum number of messages in a batch, when batchingEnabled is true.
     */
    public void setBatchingMaxMessages(int batchingMaxMessages) {
        this.batchingMaxMessages = batchingMaxMessages;
    }

    public int getBatchingMaxMessages() {
        return batchingMaxMessages;
    }

    /**
     * Whether the producer groups the messages into batches. Must be disabled to use chunkingEnabled.
     */
    public void setBatchingEnabled(boolean batchingEnabled) {
        this.batchingEnabled = batchingEnabled;
    }

    public boolean isBatchingEnabled() {
        return batchingEnabled;
    }

    /**
     * Control batching method used by the producer. DEFAULT batches the messages together regardless of their key.
     * KEY_BASED batches the messages of each key separately, so that a Key_Shared subscription spreads the keys over
     * its consumers. A custom BatcherBuilder can be given as a bean reference.
     */
    public void setBatcherBuilder(BatcherBuilder batcherBuilder) {
        this.batcherBuilder = batcherBuilder;
    }

    public BatcherBuilder getBatcherBuilder() {
        return batcherBuilder;
    }

    /**
     * Where a new subscription starts: LATEST at the next message published, EARLIEST at the oldest message kept in the
     * topic. Not used when the subscription already exists.
     */
    public void setSubscriptionInitialPosition(SubscriptionInitialPosition subscriptionInitialPosition) {
        this.subscriptionInitialPosition = subscriptionInitialPosition;
    }

    public SubscriptionInitialPosition getSubscriptionInitialPosition() {
        return subscriptionInitialPosition;
    }

    public boolean isReadCompacted() {
        return readCompacted;
    }

    /**
     * Whether to read the compacted topic instead of its full backlog, so that up to the point of the last compaction
     * only the latest message of each key is received. Only for persistent topics with the EXCLUSIVE or FAILOVER
     * subscription type: with SHARED or KEY_SHARED the subscribe fails.
     */
    public void setReadCompacted(boolean readCompacted) {
        this.readCompacted = readCompacted;
    }

    public boolean isEnableBatchIndexAcknowledgment() {
        return enableBatchIndexAcknowledgment;
    }

    /**
     * When enabled, allows each individual message in a batch to be acknowledged independently. By default Pulsar
     * redelivers the entire batch when any single message in the batch is not acknowledged. This option also requires
     * the Pulsar broker to be configured with acknowledgmentAtBatchIndexLevelEnabled=true.
     */
    public void setEnableBatchIndexAcknowledgment(boolean enableBatchIndexAcknowledgment) {
        this.enableBatchIndexAcknowledgment = enableBatchIndexAcknowledgment;
    }

    /**
     * The first message published will have a sequence Id of initialSequenceId plus one. The default -1 leaves it to
     * the Pulsar client, which continues after the last sequence id the broker has for the producer name.
     */
    public void setInitialSequenceId(long initialSequenceId) {
        this.initialSequenceId = initialSequenceId;
    }

    public long getInitialSequenceId() {
        return initialSequenceId;
    }

    /**
     * The compression type of the message payloads.
     */
    public void setCompressionType(String compressionType) {
        this.compressionType = CompressionType.valueOf(compressionType.toUpperCase());
    }

    /**
     * The compression type of the message payloads.
     */
    public void setCompressionType(CompressionType compressionType) {
        this.compressionType = compressionType;
    }

    public CompressionType getCompressionType() {
        return compressionType;
    }

    /**
     * Whether the producer splits a message that is larger than the maximum message size of the broker into chunks,
     * which the consumer joins again. Requires batchingEnabled to be false, otherwise the producer fails to start.
     */
    public void setChunkingEnabled(boolean chunkingEnabled) {
        this.chunkingEnabled = chunkingEnabled;
    }

    public boolean isChunkingEnabled() {
        return chunkingEnabled;
    }

    public MessageRoutingMode getMessageRoutingMode() {
        return messageRoutingMode;
    }

    /**
     * How the producer chooses the partition of a partitioned topic for a message without a key: RoundRobinPartition
     * spreads the messages over all the partitions, SinglePartition sends them all to one partition picked at random,
     * and CustomPartition uses the messageRouter, which it requires. A message with a key goes to the partition given
     * by the hash of its key (hashingScheme). Not used when messageRouter is set.
     */
    public void setMessageRoutingMode(MessageRoutingMode messageRoutingMode) {
        this.messageRoutingMode = messageRoutingMode;
    }

    public MessageRouter getMessageRouter() {
        return messageRouter;
    }

    /**
     * A custom MessageRouter that chooses the partition of a partitioned topic for each message. When set,
     * messageRoutingMode is not used.
     */
    public void setMessageRouter(MessageRouter messageRouter) {
        this.messageRouter = messageRouter;
    }

    public long getNegativeAckRedeliveryDelayMicros() {
        return negativeAckRedeliveryDelayMicros;
    }

    /**
     * The delay in microseconds before a message that failed in the route (negatively acknowledged) is redelivered. The
     * default is 1 minute. Not used when negativeAckRedeliveryBackoff is set.
     */
    public void setNegativeAckRedeliveryDelayMicros(long negativeAckRedeliveryDelayMicros) {
        this.negativeAckRedeliveryDelayMicros = negativeAckRedeliveryDelayMicros;
    }

    public RedeliveryBackoff getAckTimeoutRedeliveryBackoff() {
        return ackTimeoutRedeliveryBackoff;
    }

    /**
     * A RedeliveryBackoff, such as a MultiplierRedeliveryBackoff, that gives the delay before a message whose
     * ackTimeoutMillis expired is redelivered, from the number of times it was redelivered. Only used when
     * ackTimeoutMillis is not 0.
     */
    public void setAckTimeoutRedeliveryBackoff(RedeliveryBackoff redeliveryBackoff) {
        this.ackTimeoutRedeliveryBackoff = redeliveryBackoff;
    }

    public RedeliveryBackoff getNegativeAckRedeliveryBackoff() {
        return negativeAckRedeliveryBackoff;
    }

    /**
     * A RedeliveryBackoff, such as a MultiplierRedeliveryBackoff, that gives the delay before a negatively acknowledged
     * message is redelivered, from the number of times it was redelivered. When set, negativeAckRedeliveryDelayMicros
     * is not used.
     */
    public void setNegativeAckRedeliveryBackoff(RedeliveryBackoff redeliveryBackoff) {
        this.negativeAckRedeliveryBackoff = redeliveryBackoff;
    }

    public Integer getMaxRedeliverCount() {
        return maxRedeliverCount;
    }

    /**
     * The number of redeliveries after which a message is sent to the dead letter topic instead. Must be greater than
     * 0. If not set, Camel creates no dead letter policy, and deadLetterTopic and retryLetterTopic are not used.
     */
    public void setMaxRedeliverCount(Integer maxRedeliverCount) {
        this.maxRedeliverCount = maxRedeliverCount;
    }

    public String getDeadLetterTopic() {
        return deadLetterTopic;
    }

    /**
     * The name of the dead letter topic. Only used when maxRedeliverCount is set. If not set, the Pulsar client uses
     * topicName-subscriptionName-DLQ.
     */
    public void setDeadLetterTopic(String deadLetterTopic) {
        this.deadLetterTopic = deadLetterTopic;
    }

    public boolean isEnableRetry() {
        return enableRetry;
    }

    /**
     * Whether to enable the retry letter topic mode of the Pulsar consumer: the consumer also subscribes to the retry
     * letter topic, which receives the messages passed to Consumer.reconsumeLater. Camel itself negatively acknowledges
     * a failed message and does not call reconsumeLater. If maxRedeliverCount is not set, the Pulsar client uses its
     * default dead letter policy of 16 redeliveries.
     */
    public void setEnableRetry(boolean enableRetry) {
        this.enableRetry = enableRetry;
    }

    public String getRetryLetterTopic() {
        return retryLetterTopic;
    }

    /**
     * The name of the retry letter topic. Only used when enableRetry is enabled and maxRedeliverCount is set. If not
     * set, the Pulsar client uses topicName-subscriptionName-RETRY.
     */
    public void setRetryLetterTopic(String retryLetterTopic) {
        this.retryLetterTopic = retryLetterTopic;
    }

    public boolean isMessageListener() {
        return messageListener;
    }

    /**
     * Whether the Pulsar client delivers the messages to a message listener, on the listener threads of the client, or
     * Camel receives them with a thread pool of its own of numberOfConsumerThreads threads for each consumer.
     */
    public void setMessageListener(boolean messageListener) {
        this.messageListener = messageListener;
    }

    public int getNumberOfConsumerThreads() {
        return numberOfConsumerThreads;
    }

    /**
     * The number of threads that receive and process the messages of each consumer, when messageListener is disabled.
     */
    public void setNumberOfConsumerThreads(int numberOfConsumerThreads) {
        this.numberOfConsumerThreads = numberOfConsumerThreads;
    }

    public String getKeySharedPolicy() {
        return keySharedPolicy;
    }

    /**
     * The key shared policy of the consumers, for the KEY_SHARED subscription type. AUTO_SPLIT has the broker split the
     * hash range of the message keys over the consumers. The STICKY policy of the Pulsar client needs hash ranges
     * assigned to each consumer, which Camel does not set, so it is not supported.
     */
    public void setKeySharedPolicy(String keySharedPolicy) {
        this.keySharedPolicy = keySharedPolicy;
    }

    public String getServiceUrl() {
        return serviceUrl;
    }

    /**
     * The Pulsar service URL to connect to, such as pulsar://localhost:6650, or pulsar+ssl://host:6651 for TLS. Not
     * used when a pulsarClient is given.
     */
    public void setServiceUrl(String serviceUrl) {
        this.serviceUrl = serviceUrl;
    }

    public String getAuthenticationClass() {
        return authenticationClass;
    }

    /**
     * The fully qualified class name of the Pulsar authentication plugin, such as
     * org.apache.pulsar.client.impl.auth.AuthenticationToken. Only used together with authenticationParams, and not
     * when a pulsarClient is given.
     */
    public void setAuthenticationClass(String authenticationClass) {
        this.authenticationClass = authenticationClass;
    }

    public String getAuthenticationParams() {
        return authenticationParams;
    }

    /**
     * The parameters of the authentication plugin set in authenticationClass, as one string in the format that the
     * plugin reads. Only used together with authenticationClass, and not when a pulsarClient is given.
     */
    public void setAuthenticationParams(String authenticationParams) {
        this.authenticationParams = authenticationParams;
    }

    public String getTlsTrustCertsFilePath() {
        return tlsTrustCertsFilePath;
    }

    /**
     * The path of a PEM file with the certificates of the certificate authorities to trust, for a broker on
     * pulsar+ssl:// whose certificate is not signed by an authority that the JVM trusts. Not used when a pulsarClient
     * is given.
     */
    public void setTlsTrustCertsFilePath(String tlsTrustCertsFilePath) {
        this.tlsTrustCertsFilePath = tlsTrustCertsFilePath;
    }

    public boolean isHostnameVerification() {
        return hostnameVerification;
    }

    /**
     * Whether to check that the certificate of the broker matches the host Camel connects to, with pulsar+ssl://. When
     * disabled, any certificate trusted by the client is accepted, whatever host it was issued for. Not used when a
     * pulsarClient is given.
     */
    public void setHostnameVerification(boolean hostnameVerification) {
        this.hostnameVerification = hostnameVerification;
    }

    public String getHashingScheme() {
        return hashingScheme;
    }

    /**
     * The hash function of the message key that chooses the partition of a message with a key, with the
     * RoundRobinPartition and SinglePartition routing modes.
     */
    public void setHashingScheme(String hashingScheme) {
        this.hashingScheme = hashingScheme;
    }
}
