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
package org.apache.camel.component.kafka;

import java.util.Properties;
import java.util.concurrent.ExecutorService;

import org.apache.camel.component.kafka.serde.DefaultKafkaHeaderSerializer;
import org.apache.camel.component.kafka.serde.KafkaHeaderSerializer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.StateRepository;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;

@UriParams
public class KafkaConfiguration extends KafkaClientConfiguration {

    // Common configuration properties
    @UriPath(label = "common")
    @Metadata(required = true,
              description = "Name of the topic. On the consumer, a comma-separated list of topics, or a regular expression"
                            + " when topicIsPattern is enabled. On the producer, a single topic: the CamelKafkaOverrideTopic"
                            + " header overrides it.")
    private String topic;

    @UriParam(label = "consumer",
              description = "Whether the topic is a regular expression (java.util.regex.Pattern): the consumer subscribes to"
                            + " every topic whose name matches it, also to the topics created later, which the Kafka consumer"
                            + " finds when it refreshes its metadata (see metadataMaxAgeMs).")
    private boolean topicIsPattern;
    @UriParam(label = "consumer",
              description = "A string that uniquely identifies the group of consumer processes to which this "
                            + "consumer belongs. By setting the same group id, multiple processes can indicate that "
                            + "they are all part of the same consumer group. It takes precedence over a group.id set "
                            + "in additionalProperties. If neither is set, the consumer uses a generated group id, a "
                            + "new one at each start, and logs a WARN: it does not resume from the offsets committed "
                            + "before a restart, and each instance of the application receives every record. Set it "
                            + "on a consumer that must resume after a restart or share the records with other "
                            + "instances.")
    private String groupId;
    @UriParam(label = "consumer",
              description = "A unique identifier of the consumer instance provided by the end user. Only non-empty "
                            + "strings are permitted. If set, the consumer is treated as a static member, which means "
                            + "that only one instance with this ID is allowed in the consumer group at any time. This "
                            + "can be used in combination with a larger session timeout to avoid group rebalances "
                            + "caused by transient unavailability (e.g., process restarts). If not set, the consumer "
                            + "will join the group as a dynamic member, which is the traditional behavior. When "
                            + "consumersCount is greater than 1, each consumer is a static member of its own, with "
                            + "this ID followed by a dash and the index of the consumer (myId-0, myId-1, ...).")
    private String groupInstanceId;

    @UriParam(label = "consumer", defaultValue = "1",
              description = "The number of Kafka consumers that the endpoint runs, each on its own thread with its own"
                            + " connection to the brokers. They are members of the same consumer group, so they share the"
                            + " partitions of the topic: the consumers beyond the number of partitions (counting the consumers"
                            + " of all the application instances) get no records. With groupInstanceId, each consumer gets its"
                            + " own group instance id.")
    private int consumersCount = 1;

    // interceptor.classes
    @UriParam(label = "common,monitoring",
              description = "Comma-separated class names of Kafka interceptors (interceptor.classes), set on both the Kafka"
                            + " producer and the Kafka consumer of the endpoint. A producer interceptor implements"
                            + " org.apache.kafka.clients.producer.ProducerInterceptor, a consumer interceptor"
                            + " org.apache.kafka.clients.consumer.ConsumerInterceptor. A Kafka client fails to start"
                            + " (KafkaException) when the list has an interceptor of the other kind, so use it on an endpoint"
                            + " that only produces or only consumes.")
    private String interceptorClasses;

    // fetch.min.bytes
    @UriParam(label = "consumer", defaultValue = "1",
              description = "The minimum amount of data the server should return for a fetch request. If "
                            + "insufficient data is available, the request will wait for that much data to accumulate "
                            + "before answering the request.")
    private Integer fetchMinBytes = 1;
    // fetch.max.bytes
    @UriParam(label = "consumer", defaultValue = "52428800",
              description = "The maximum amount of data the server should return for a fetch request. This is not "
                            + "an absolute maximum, if the first message in the first non-empty partition of the "
                            + "fetch is larger than this value, the message will still be returned to ensure that the "
                            + "consumer can make progress. The maximum message size accepted by the broker is defined "
                            + "via message.max.bytes (broker config) or max.message.bytes (topic config). Note that "
                            + "the consumer performs multiple fetches in parallel.")
    private Integer fetchMaxBytes = 50 * 1024 * 1024;
    // heartbeat.interval.ms
    @UriParam(label = "consumer", defaultValue = "3000",
              description = "The expected time between heartbeats to the consumer coordinator when using Kafka's "
                            + "group management facilities. Heartbeats are used to ensure that the consumer's session "
                            + "stays active and to facilitate rebalancing when new consumers join or leave the group. "
                            + "This option is only used when groupProtocol is set to classic. In that case, the value "
                            + "must be set lower than sessionTimeoutMs, but typically should be set no higher than "
                            + "1/3 of that value. It can be adjusted even lower to control the expected time for "
                            + "normal rebalances. When groupProtocol is set to consumer, the heartbeat interval is "
                            + "controlled by the broker with group.consumer.heartbeat.interval.ms, and this option is "
                            + "left out of the consumer configuration.")
    private Integer heartbeatIntervalMs = 3000;
    // max.partition.fetch.bytes
    @UriParam(label = "consumer", defaultValue = "1048576",
              description = "The maximum amount of data per-partition the server will return. This is not an "
                            + "absolute maximum, if the first record batch in the first non-empty partition of the "
                            + "fetch is larger than this value, the batch will still be returned to ensure that the "
                            + "consumer can make progress. The maximum record batch size accepted by the broker is "
                            + "defined via message.max.bytes (broker config) or max.message.bytes (topic config). See "
                            + "fetchMaxBytes for limiting the consumer request size.")
    private Integer maxPartitionFetchBytes = 1048576;
    // session.timeout.ms
    @UriParam(label = "consumer", defaultValue = "45000",
              description = "The timeout used to detect client failures when using Kafka's group management "
                            + "facility. The client sends periodic heartbeats to indicate its liveness to the broker. "
                            + "If no heartbeats are received by the broker before the expiration of this session "
                            + "timeout, then the broker will remove this client from the group and initiate a "
                            + "rebalance. Note that the value must be in the allowable range as configured in the "
                            + "broker configuration by group.min.session.timeout.ms and group.max.session.timeout.ms. "
                            + "This option is only used when groupProtocol is set to classic. When groupProtocol is "
                            + "set to consumer, the session timeout is controlled by the broker with "
                            + "group.consumer.session.timeout.ms, and this option is left out of the consumer "
                            + "configuration.")
    private Integer sessionTimeoutMs = 45000;
    @UriParam(label = "consumer", defaultValue = "500",
              description = "The maximum number of records returned in a single call to poll(). It does not change how much"
                            + " data the consumer fetches from the brokers. In batching mode, it is also the maximum number of"
                            + " records in a batch.")
    private Integer maxPollRecords = 500;
    @UriParam(label = "consumer", defaultValue = "5000", javaType = "java.time.Duration",
              description = "The maximum time, in milliseconds, that each poll() of the Kafka consumer waits for records"
                            + " when none are available. In batching mode, an incomplete batch is also processed when a poll"
                            + " returns no records and this time has passed since the batch was started.")
    private Long pollTimeoutMs = 5000L;
    @UriParam(label = "consumer", defaultValue = "300000", javaType = "java.time.Duration",
              description = "The maximum delay between invocations of poll() when using consumer group management. "
                            + "This places an upper bound on the amount of time that the consumer can be idle before "
                            + "fetching more records. If poll() is not called before expiration of this timeout, then "
                            + "the consumer is considered failed, and the group will re-balance to reassign the "
                            + "partitions to another member.")
    private Integer maxPollIntervalMs;
    // auto.offset.reset1
    @UriParam(label = "consumer", defaultValue = "latest",
              description = "Where a consumer group starts reading when it has no committed offset, or the "
                            + "committed offset is out of range. Valid values are: earliest (seek to the earliest "
                            + "available offset), latest (seek to the latest offset, the default), none (throw an "
                            + "exception if no previous offset is found), by_duration: followed by an ISO-8601 "
                            + "duration (e.g. by_duration:PT5M or by_duration:P1D; requires Kafka 4.0 or later).")
    private String autoOffsetReset = "latest";
    // partition.assignment.strategy
    @UriParam(label = "consumer",
              description = "The class names of the partition assignment strategies, ordered by preference, that "
                            + "the client will use to distribute partition ownership amongst consumer instances when "
                            + "group management is used. Multiple class names can be separated by comma. If not set, "
                            + "the Kafka default is used: org.apache.kafka.clients.consumer.RangeAssignor and "
                            + "org.apache.kafka.clients.consumer.CooperativeStickyAssignor. This uses the "
                            + "RangeAssignor, but allows upgrading to the CooperativeStickyAssignor with a single "
                            + "rolling restart that removes the RangeAssignor from the list. This option is only used "
                            + "when groupProtocol is set to classic.")
    private String partitionAssignor;
    // group.protocol
    @UriParam(label = "consumer", defaultValue = "classic", enums = "classic,consumer",
              description = "The consumer group protocol to use. The classic protocol uses the traditional "
                            + "partition assignment and rebalancing mechanism. The consumer protocol enables the new "
                            + "KIP-848 consumer rebalance protocol which provides faster and more efficient "
                            + "rebalancing. When set to consumer, classic-only properties (heartbeatIntervalMs, "
                            + "sessionTimeoutMs, partitionAssignor) are automatically excluded from the consumer "
                            + "configuration.")
    private String groupProtocol = "classic";
    // group.remote.assignor
    @UriParam(label = "consumer",
              description = "The name of the server-side assignor to use when groupProtocol is set to consumer. If not"
                            + " specified, the group coordinator uses the default assignor configured on the broker"
                            + " (group.consumer.assignors).")
    private String groupRemoteAssignor;
    // request.timeout.ms
    @UriParam(label = "consumer", defaultValue = "30000",
              description = "The configuration controls the maximum amount of time the client will wait for the "
                            + "response of a request. If the response is not received before the timeout elapsed, the "
                            + "client will resend the request if necessary or fail the request if retries are "
                            + "exhausted.")
    private Integer consumerRequestTimeoutMs = 30000;
    // auto.commit.interval.ms
    @UriParam(label = "consumer", defaultValue = "5000",
              description = "The frequency in milliseconds that the consumer offsets are auto-committed to Kafka if "
                            + "autoCommitEnable is set to true.")
    private Integer autoCommitIntervalMs = 5000;
    // check.crcs
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Automatically check the CRC32 of the records consumed. This ensures no on-the-wire or "
                            + "on-disk corruption to the messages occurred. This check adds some overhead, so it may "
                            + "be disabled in cases seeking extreme performance.")
    private Boolean checkCrcs = true;
    // fetch.max.wait.ms
    @UriParam(label = "consumer", defaultValue = "500",
              description = "The maximum time, in milliseconds, that the server blocks before answering a fetch request when"
                            + " there isn't enough data to immediately satisfy fetchMinBytes.")
    private Integer fetchWaitMaxMs = 500;
    @UriParam(label = "consumer", enums = "BEGINNING,END",
              description = "Seeks the consumer to the beginning (BEGINNING) or to the end (END) of each partition that is"
                            + " assigned to it, regardless of the committed offset: BEGINNING reads all the records of the"
                            + " partition again, END skips the records that are already there. The seek is done only the"
                            + " first time a partition is assigned after the route starts. A later assignment of the same"
                            + " partition, after a rebalance or a reconnect, keeps the committed offset. Not used when"
                            + " offsetRepository is set.")
    private SeekPolicy seekTo;

    // Consumer configuration properties
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the Kafka consumer commits the offsets periodically in the background"
                            + " (enable.auto.commit), every autoCommitIntervalMs. Camel turns it off when offsetRepository is"
                            + " set or batching is enabled. When off, the offsets are committed by the route with"
                            + " allowManualCommit, by Camel to the offsetRepository, or by Camel after each batch in batching"
                            + " mode; otherwise no offsets are committed.")
    private boolean autoCommitEnable = true;
    @UriParam(label = "consumer",
              description = "Whether to allow manual commits with KafkaManualCommit. If enabled, the consumer stores a"
                            + " KafkaManualCommit in the CamelKafkaManualCommit header of each exchange (in batching mode, the"
                            + " one of the last record), and the route calls its commit() method to commit the offset of the"
                            + " record. Disable autoCommitEnable too, otherwise the Kafka consumer also commits the offsets in"
                            + " the background. How commit() commits is set by kafkaManualCommitFactory.")
    private boolean allowManualCommit;
    @UriParam(label = "consumer",
              description = "Whether the consumer stops at the first exchange that fails (an exception that the error"
                            + " handler did not handle) and consumes that record again. If false, the consumer logs the"
                            + " failure with the exceptionHandler and goes on with the next record. If true, Camel commits the"
                            + " offsets of the records before the failed record (with allowManualCommit, only when"
                            + " kafkaManualCommitFactory is DefaultKafkaManualCommitFactory or"
                            + " DefaultKafkaManualAsyncCommitFactory; without it, only with offsetRepository; otherwise"
                            + " nothing is committed), seeks the same Kafka consumer back to the last committed offset, waits"
                            + " breakOnFirstErrorDelayMs, and polls again: the failed record is consumed again, and so are the"
                            + " records after the last commit. A record that always fails is consumed again and again, so"
                            + " handle such errors with the Camel error handler. In batching mode, nothing is committed with"
                            + " allowManualCommit; without it the offset of the first record of the failed batch is"
                            + " committed, so the whole batch is consumed again.")
    private boolean breakOnFirstError;
    @UriParam(label = "consumer",
              description = "The repository (a StateRepository) in which the consumer stores the offset of each partition,"
                            + " under the key topic/partition, after it has processed the records of the partition. When a"
                            + " partition is assigned, the consumer seeks to the stored offset, so it resumes after the last"
                            + " stored record. Setting it turns off the Kafka auto commit, and without allowManualCommit the"
                            + " offsets are not committed to Kafka. seekTo is not used when it is set.")
    private StateRepository<String, String> offsetRepository;
    @UriParam(label = "consumer", defaultValue = "1000",
              description = "The time in milliseconds that the consumer waits after a breakOnFirstError failure, before it"
                            + " polls again. The same Kafka consumer seeks back to the last committed offset and retries the"
                            + " failed record, without closing the consumer or rebalancing the group. 0 polls again at once."
                            + " A record that always fails is retried after every delay, so handle such errors with the Camel"
                            + " error handler. The delay must stay below max.poll.interval.ms, otherwise the consumer leaves"
                            + " the group.")
    private long breakOnFirstErrorDelayMs = 1000;
    @UriParam(label = "consumer", defaultValue = "ERROR_HANDLER", enums = "DISCARD,ERROR_HANDLER,RECONNECT,RETRY,STOP",
              description = "What to do when the Kafka consumer throws an exception while polling, for example for a record"
                            + " that cannot be deserialized. DISCARD logs it and polls again. ERROR_HANDLER routes the"
                            + " exception to the Camel error handler of the route and polls again, but stops the consumer on"
                            + " an authentication or authorization error. RECONNECT closes the Kafka consumer and creates a"
                            + " new one, which polls again from the committed offset, but stops the consumer on an"
                            + " authentication error. RETRY polls again with the same Kafka consumer. STOP stops the consumer:"
                            + " restart the route to consume again. DISCARD and ERROR_HANDLER skip a record that cannot be"
                            + " deserialized (the consumer seeks to the next offset); the other exceptions do not move the"
                            + " offsets. Not used when the component has a pollExceptionStrategy or a"
                            + " pollExceptionStrategyFactory.")
    private PollOnError pollOnError = PollOnError.ERROR_HANDLER;
    @UriParam(label = "consumer", defaultValue = "5000", javaType = "java.time.Duration",
              description = "The maximum time, in milliseconds, that a synchronous commit (commitSync) waits for the broker:"
                            + " the commit() of KafkaManualCommit with the default or the DefaultKafkaManualCommitFactory, and"
                            + " the commit of breakOnFirstError with that factory. When it expires, the commit fails with"
                            + " org.apache.kafka.common.errors.TimeoutException. It also bounds the close of the Kafka"
                            + " consumer when the consumer stops, which makes the last auto-commit and waits for the"
                            + " pending async commits, instead of the 30 seconds default of the Kafka client.")
    private Long commitTimeoutMs = 5000L;
    @UriParam(label = "consumer,advanced", defaultValue = "read_uncommitted", enums = "read_uncommitted,read_committed",
              description = "Controls how to read messages written transactionally. If set to read_committed, "
                            + "consumer.poll() will only return transactional messages which have been committed. If "
                            + "set to read_uncommitted (the default), consumer.poll() will return all messages, even "
                            + "transactional messages which have been aborted. Non-transactional messages will be "
                            + "returned unconditionally in either mode. Messages will always be returned in offset "
                            + "order. Hence, in read_committed mode, consumer.poll() will only return messages up to "
                            + "the last stable offset (LSO), which is the one less than the offset of the first open "
                            + "transaction. In particular, any messages appearing after messages belonging to ongoing "
                            + "transactions will be withheld until the relevant transaction has been completed. As a "
                            + "result, read_committed consumers will not be able to read up to the high watermark "
                            + "when there are in flight transactions. Further, when in read_committed the seekToEnd "
                            + "method will return the LSO.")
    private String isolationLevel;

    // Producer configuration properties
    @UriParam(label = "producer",
              description = "The partitioner class that determines which partition to send a record to. If not set, "
                            + "the default partitioning logic is used: a record with a key goes to a partition chosen "
                            + "by a hash of the key, and a record without a key goes to a sticky partition that "
                            + "changes when at least producerBatchSize bytes have been produced to it. A custom "
                            + "partitioner implements the org.apache.kafka.clients.producer.Partitioner interface.")
    private String partitioner;

    @UriParam(label = "producer", defaultValue = "false",
              description = "Whether the default partitioning logic ignores the record keys (partitioner.ignore.keys): if"
                            + " true, a record with a key goes to a partition as a record without a key does, instead of to"
                            + " the partition of the hash of its key. No effect when partitioner is set.")
    private boolean partitionerIgnoreKeys;

    @UriParam(label = "producer",
              description = "The thread pool on which the producer continues routing the exchange after Kafka has"
                            + " acknowledged the records (the send callback runs on the I/O thread of the Kafka producer,"
                            + " which must not route). Only used when synchronous is disabled. Camel does not shut down a pool"
                            + " set here: you manage its lifecycle. If not set, the producer creates a pool with"
                            + " workerPoolCoreSize and workerPoolMaxSize threads.")
    private ExecutorService workerPool;
    @UriParam(label = "producer", defaultValue = "10",
              description = "The number of core threads of the worker pool that the producer creates when workerPool is not"
                            + " set, on which it continues routing the exchange after Kafka has acknowledged the records.")
    private Integer workerPoolCoreSize = 10;
    @UriParam(label = "producer", defaultValue = "20",
              description = "The maximum number of threads of the worker pool that the producer creates when workerPool is"
                            + " not set, on which it continues routing the exchange after Kafka has acknowledged the records.")
    private Integer workerPoolMaxSize = 20;

    // Async producer config
    @Metadata(deprecationNote = "This option has no effect since the old Scala Kafka producer was removed (CAMEL-9467). Use bufferMemorySize or maxBlockMs instead.")
    @Deprecated
    @UriParam(label = "producer", defaultValue = "10000", description = "Deprecated: this option has no effect."
                                                                        + " Use bufferMemorySize or maxBlockMs instead.")
    private Integer queueBufferingMaxMessages = 10000;
    @UriParam(label = "producer", defaultValue = KafkaConstants.KAFKA_DEFAULT_SERIALIZER,
              description = "The serializer class for values (the message body). It must implement the "
                            + "org.apache.kafka.common.serialization.Serializer interface.")
    private String valueSerializer = KafkaConstants.KAFKA_DEFAULT_SERIALIZER;
    @UriParam(label = "producer", defaultValue = KafkaConstants.KAFKA_DEFAULT_SERIALIZER,
              description = "The serializer class for keys. It must implement the "
                            + "org.apache.kafka.common.serialization.Serializer interface.")
    private String keySerializer = KafkaConstants.KAFKA_DEFAULT_SERIALIZER;

    @UriParam(label = "producer",
              description = "The key of the records, converted for the keySerializer. It takes precedence over the"
                            + " CamelKafkaKey header, except for an element of an Iterable body (see useIterator) that is an"
                            + " Exchange or a Message with that header.")
    private String key;
    @UriParam(label = "producer",
              description = "The partition to send the records to. It takes precedence over the CamelKafkaPartitionKey"
                            + " header. If neither is set, the partitioner chooses the partition.")
    private Integer partitionKey;
    @UriParam(label = "producer", defaultValue = "true",
              description = "Sets whether sending to kafka should send the message body as a single record, or use "
                            + "a java.util.Iterator to send multiple records to kafka (if the message body can be "
                            + "iterated). A Jackson JSON array node is sent as one record per element, and any other "
                            + "JSON node (such as an object) as one record.")
    private boolean useIterator = true;
    @UriParam(label = "producer", enums = "all,-1,0,1", defaultValue = "all",
              description = "The number of acknowledgments the producer requires the leader to have received before "
                            + "considering a request complete. This controls the durability of records that are sent. "
                            + "The following settings are allowed: acks=0 If set to zero, then the producer will not "
                            + "wait for any acknowledgment from the server at all. The record will be immediately "
                            + "added to the socket buffer and considered sent. No guarantee can be made that the "
                            + "server has received the record in this case, and the retry configuration will not take "
                            + "effect (as the client won't generally know of any failures). The offset given back for "
                            + "each record will always be set to -1. acks=1 This will mean the leader will write the "
                            + "record to its local log but will respond without awaiting full acknowledgment from all "
                            + "followers. In this case should the leader fail immediately after acknowledging the "
                            + "record, but before the followers have replicated it, then the record will be lost. "
                            + "acks=all This means the leader will wait for the full set of in-sync replicas to "
                            + "acknowledge the record. This guarantees that the record will not be lost as long as at "
                            + "least one in-sync replica remains alive. This is the strongest available guarantee. "
                            + "This is equivalent to the acks=-1 setting. Note that enabling idempotence requires "
                            + "this config value to be 'all'. If conflicting configurations are set and idempotence "
                            + "is not explicitly enabled, idempotence is disabled.")
    private String requestRequiredAcks = "all";
    // buffer.memory
    @UriParam(label = "producer", defaultValue = "33554432",
              description = "The total bytes of memory the producer can use to buffer records waiting to be sent to "
                            + "the server. If records are sent faster than they can be delivered to the server, the "
                            + "producer will block for maxBlockMs after which it will fail with an exception. This "
                            + "setting should correspond roughly to the total memory the producer will use, but is "
                            + "not a hard bound since not all memory the producer uses is used for buffering. Some "
                            + "additional memory will be used for compression (if compression is enabled) as well as "
                            + "for maintaining in-flight requests.")
    private Integer bufferMemorySize = 33554432;
    // compression.type
    @UriParam(label = "producer", defaultValue = "none", enums = "none,gzip,snappy,lz4,zstd",
              description = "This parameter allows you to specify the compression codec for all data generated by "
                            + "this producer. Valid values are none, gzip, snappy, lz4 and zstd.")
    private String compressionCodec = "none";
    // retries
    @UriParam(label = "producer",
              description = "Number of times to retry a request that fails with a transient error. Setting a value "
                            + "greater than zero will cause the client to resend any record whose send fails with a "
                            + "potentially transient error. Requests will be retried this many times until they "
                            + "succeed, fail with a non-transient error, or the deliveryTimeoutMs expires. Note that "
                            + "this automatic retry will simply resend the same record upon receiving the error. "
                            + "Setting a value of zero will disable this automatic retry behaviour, so that the "
                            + "transient errors will be propagated to the application to be handled. Users should "
                            + "generally prefer to leave this config unset and instead use deliveryTimeoutMs to "
                            + "control retry behavior. Enabling idempotence requires this config value to be greater "
                            + "than 0. If conflicting configurations are set and idempotence is not explicitly "
                            + "enabled, idempotence is disabled. Allowing retries while setting enable.idempotence to "
                            + "false and max.in.flight.requests.per.connection to greater than 1 will potentially "
                            + "change the ordering of records, because if two batches are sent to a single partition, "
                            + "and the first fails and is retried but the second succeeds; then the records in the "
                            + "second batch may appear first.")
    private Integer retries;
    // use individual headers if exchange.body contains Iterable or similar of Message or Exchange
    @UriParam(label = "producer", defaultValue = "false",
              description = "When the producer sends each element of an Iterable or Iterator body as a record (see"
                            + " useIterator), whether the Kafka headers of the record of an element that is an Exchange or a"
                            + " Message are made from the headers of that element. If false, every record gets the headers of"
                            + " the message that holds the body.")
    private boolean batchWithIndividualHeaders;
    // batch.size
    @UriParam(label = "producer", defaultValue = "16384",
              description = "The producer will attempt to batch records together into fewer requests whenever "
                            + "multiple records are being sent to the same partition. This helps performance on both "
                            + "the client and the server. This configuration controls the default batch size in "
                            + "bytes. No attempt will be made to batch records larger than this size. Requests sent "
                            + "to brokers will contain multiple batches, one for each partition with data available "
                            + "to be sent. A small batch size will make batching less common and may reduce "
                            + "throughput (a batch size of zero will disable batching entirely). A very large batch "
                            + "size may use memory a bit more wastefully as we will always allocate a buffer of the "
                            + "specified batch size in anticipation of additional records.")
    private Integer producerBatchSize = 16384;
    // linger.ms
    @UriParam(label = "producer", defaultValue = "5",
              description = "The producer groups together any records that arrive in between request transmissions "
                            + "into a single, batched, request. Normally, this occurs only under load when records "
                            + "arrive faster than they can be sent out. However, in some circumstances, the client "
                            + "may want to reduce the number of requests even under a moderate load. This setting "
                            + "achieves this by adding a small amount of artificial delay. That is, rather than "
                            + "immediately sending out a record, the producer will wait for up to the given delay to "
                            + "allow other records to be sent so that they can be batched together. This can be "
                            + "thought of as analogous to Nagle's algorithm in TCP. This setting gives the upper "
                            + "bound on the delay for batching: once we get producerBatchSize worth of records for a "
                            + "partition, it will be sent immediately regardless of this setting, however, if we have "
                            + "fewer than this many bytes accumulated for this partition, we will 'linger' for the "
                            + "specified time waiting for more records to show up. This setting defaults to 5 (i.e., "
                            + "5ms delay). Increasing it to 50, for example, would have the effect of reducing the "
                            + "number of requests sent but would add up to 50ms of latency to records sent in the "
                            + "absence of load. The default changed from 0 to 5 in Apache Kafka 4.0 as the efficiency "
                            + "gains from larger batches typically result in similar or lower producer latency "
                            + "despite the increased linger.")
    private Integer lingerMs = 5;
    // linger.ms
    @UriParam(label = "producer", defaultValue = "60000",
              description = "The configuration controls how long the KafkaProducer's send(), partitionsFor(), "
                            + "initTransactions(), sendOffsetsToTransaction(), commitTransaction() and "
                            + "abortTransaction() methods will block. For send() this timeout bounds the total time "
                            + "waiting for both metadata fetch and buffer allocation (blocking in the user-supplied "
                            + "serializers or partitioner is not counted against this timeout). For partitionsFor() "
                            + "this time out bounds the time spent waiting for metadata if it is unavailable. The "
                            + "transaction-related methods always block, but may time out if the transaction "
                            + "coordinator could not be discovered or did not respond within the timeout.")
    private Integer maxBlockMs = 60000;
    // max.request.size
    @UriParam(label = "producer", defaultValue = "1048576",
              description = "The maximum size of a request in bytes. This setting will limit the number of record "
                            + "batches the producer will send in a single request to avoid sending huge requests. "
                            + "This is also effectively a cap on the maximum uncompressed record batch size. Note "
                            + "that the server has its own cap on the record batch size (after compression if "
                            + "compression is enabled) which may be different from this.")
    private Integer maxRequestSize = 1048576;
    // request.timeout.ms
    @UriParam(label = "producer", defaultValue = "30000",
              description = "The configuration controls the maximum amount of time the client will wait for the "
                            + "response of a request. If the response is not received before the timeout elapses, the "
                            + "client will resend the request if necessary or fail the request if retries are "
                            + "exhausted. This should be larger than replica.lag.time.max.ms (a broker configuration) "
                            + "to reduce the possibility of message duplication due to unnecessary producer retries.")
    private Integer requestTimeoutMs = 30000;
    // delivery.timeout.ms
    @UriParam(label = "producer", defaultValue = "120000",
              description = "An upper bound on the time to report success or failure after a call to send() "
                            + "returns. This limits the total time that a record will be delayed prior to sending, "
                            + "the time to await acknowledgement from the broker (if expected), and the time allowed "
                            + "for retriable send failures. The producer may report failure to send a record earlier "
                            + "than this config if either an unrecoverable error is encountered, the retries have "
                            + "been exhausted, or the record is added to a batch which reached an earlier delivery "
                            + "expiration deadline. The value of this config should be greater than or equal to the "
                            + "sum of requestTimeoutMs and lingerMs.")
    private Integer deliveryTimeoutMs = 120000;
    @UriParam(label = "producer,advanced",
              description = "Whether the producer stores the RecordMetadata (topic, partition, offset and timestamp) that"
                            + " Kafka returns for the records it sent, as a List of RecordMetadata in the CamelKafkaRecordMeta"
                            + " header. With an Iterable body (see useIterator), the list has the metadata of every record,"
                            + " and each element that is an Exchange or a Message gets the metadata of its own record in the"
                            + " same header.")
    private boolean recordMetadata;
    // max.in.flight.requests.per.connection
    @UriParam(label = "producer", defaultValue = "5",
              description = "The maximum number of unacknowledged requests the client will send on a single "
                            + "connection before blocking. Note that if this setting is set to be greater than 1 and "
                            + "enableIdempotence is set to false, there is a risk of message reordering after a "
                            + "failed send due to retries (i.e., if retries are enabled); if retries are disabled or "
                            + "if enableIdempotence is set to true, ordering will be preserved. Additionally, "
                            + "enabling idempotence requires the value of this setting to be less than or equal to 5, "
                            + "because the broker only retains at most 5 batches for each producer. If the value is "
                            + "more than 5, previous batches may be removed on the broker side.")
    private Integer maxInFlightRequest = 5;
    // enable.idempotence
    // reconnect.backoff.ms
    @UriParam(label = "producer", defaultValue = "true",
              description = "When set to 'true', the producer will ensure that exactly one copy of each message is "
                            + "written in the stream. If 'false', producer retries due to broker failures, etc., may "
                            + "write duplicates of the retried message in the stream. Note that enabling idempotence "
                            + "requires max.in.flight.requests.per.connection to be less than or equal to 5 (with "
                            + "message ordering preserved for any allowable value), retries to be greater than 0, and "
                            + "acks must be 'all'. Idempotence is enabled by default if no conflicting configurations "
                            + "are set. If conflicting configurations are set and idempotence is not explicitly "
                            + "enabled, idempotence is disabled. If idempotence is explicitly enabled and conflicting "
                            + "configurations are set, a ConfigException is thrown.")
    private boolean enableIdempotence = true;
    @UriParam(label = "producer",
              description = "The KafkaHeaderSerializer that converts the values of the Camel headers that the"
                            + " headerFilterStrategy lets through into the values of the Kafka record headers. The default"
                            + " DefaultKafkaHeaderSerializer writes a String or a Boolean as text, a Long, Integer or Double"
                            + " as its bytes, keeps a byte[], converts other values to byte[] with the Camel type converter,"
                            + " and leaves out a header that it cannot convert.")
    private KafkaHeaderSerializer headerSerializer = new DefaultKafkaHeaderSerializer();
    @UriParam(defaultValue = "false", label = "advanced",
              description = "Whether the producer sends synchronously: the routing thread sends the records and waits until"
                            + " Kafka has acknowledged them, and no worker pool is used. If false, the producer is"
                            + " asynchronous: the routing of the exchange continues on the worker pool when Kafka has"
                            + " acknowledged the records.")
    private boolean synchronous;

    @UriParam(label = "consumer",
              description = "Whether the consumer processes the records in batches instead of one exchange per record. The"
                            + " body of a batch exchange is a List with the exchanges of the records. A batch is processed"
                            + " when it has maxPollRecords records, when batchingIntervalMs has passed, or when a poll returns"
                            + " no records and pollTimeoutMs has passed since the batch was started. Batching turns off the"
                            + " Kafka auto commit: unless allowManualCommit or offsetRepository is set, Camel commits the"
                            + " offsets of a batch asynchronously when its exchange completes successfully.")
    private boolean batching;
    @UriParam(label = "consumer",
              description = "In batching mode, the time in milliseconds after which an incomplete batch (fewer than"
                            + " maxPollRecords records) is processed. The check is done after each poll, so the batch is"
                            + " processed up to pollTimeoutMs later: with 10000 and the default pollTimeoutMs of 5000, an"
                            + " incomplete batch is processed after 10 to 15 seconds. If not set, an incomplete batch is"
                            + " processed only when a poll returns no records and pollTimeoutMs has passed since the batch was"
                            + " started.")
    private Integer batchingIntervalMs;

    @UriParam(label = "producer",
              description = "The transactional.id of the producer, which makes it a transactional producer: each exchange"
                            + " sends its records in a Kafka transaction that is committed when the exchange completes, or"
                            + " aborted when it fails. Use an id that is unique to the producer and stays the same across"
                            + " restarts. When it is set, transacted is not used. With exactlyOnce, Camel appends the route"
                            + " id.")
    private String transactionalId;

    @UriParam(label = "common", defaultValue = "false",
              description = "Enables Kafka read-process-write exactly-once mode. On the source endpoint, also "
                            + "configure allowManualCommit=true, autoCommitEnable=false, breakOnFirstError=true and "
                            + "an explicit, non-blank groupId. On the destination endpoint, configure an explicit "
                            + "transactionalId base that is unique to this Camel runtime instance and stable across "
                            + "restarts. Camel appends the owning route id so producers in different routes do not "
                            + "share a Kafka transactional id. transacted=true without an explicit transactional id "
                            + "is not sufficient for exactly-once mode.")
    private boolean exactlyOnce;

    @UriParam(label = "producer", defaultValue = "false",
              description = "Whether the producer is transactional, with a transactional.id that Camel makes from the id of"
                            + " the endpoint (endpoint followed by a number, in the order in which Camel creates the"
                            + " endpoints) and the route id. Each exchange sends its records in a Kafka transaction that is"
                            + " committed when the exchange completes, or aborted when it fails. Set transactionalId for an id"
                            + " that stays the same across restarts. Not used when transactionalId or the transactional.id"
                            + " additional property is set.")
    private boolean transacted;

    public KafkaConfiguration() {
    }

    /**
     * Returns a copy of this configuration
     */
    @Override
    public KafkaConfiguration copy() {
        return (KafkaConfiguration) super.copy();
    }

    public Properties createProducerProperties() {
        // Apply saslAuthType configuration if set (before creating properties)
        applyAuthTypeConfiguration();

        Properties props = new Properties();
        applyCommonClientProperties(props);
        addPropertyIfNotEmpty(props, ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, getKeySerializer());
        addPropertyIfNotEmpty(props, ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, getValueSerializer());
        applySchemaRegistryProducerProperties(props, getValueSerializer());
        addPropertyIfNotEmpty(props, ProducerConfig.ACKS_CONFIG, getRequestRequiredAcks());
        addPropertyIfNotEmpty(props, ProducerConfig.BUFFER_MEMORY_CONFIG, getBufferMemorySize());
        addPropertyIfNotEmpty(props, ProducerConfig.COMPRESSION_TYPE_CONFIG, getCompressionCodec());
        addPropertyIfNotEmpty(props, ProducerConfig.RETRIES_CONFIG, getRetries());
        addPropertyIfNotEmpty(props, ProducerConfig.INTERCEPTOR_CLASSES_CONFIG, getInterceptorClasses());
        addPropertyIfNotEmpty(props, ProducerConfig.BATCH_SIZE_CONFIG, getProducerBatchSize());
        addPropertyIfNotEmpty(props, ProducerConfig.LINGER_MS_CONFIG, getLingerMs());
        addPropertyIfNotEmpty(props, ProducerConfig.MAX_BLOCK_MS_CONFIG, getMaxBlockMs());
        addPropertyIfNotEmpty(props, ProducerConfig.MAX_REQUEST_SIZE_CONFIG, getMaxRequestSize());
        addPropertyIfNotEmpty(props, ProducerConfig.PARTITIONER_CLASS_CONFIG, getPartitioner());
        addPropertyIfNotEmpty(props, ProducerConfig.PARTITIONER_IGNORE_KEYS_CONFIG, isPartitionerIgnoreKeys());
        addPropertyIfNotEmpty(props, ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, getRequestTimeoutMs());
        addPropertyIfNotEmpty(props, ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, getDeliveryTimeoutMs());
        addPropertyIfNotEmpty(props, ProducerConfig.MAX_IN_FLIGHT_REQUESTS_PER_CONNECTION, getMaxInFlightRequest());
        addPropertyIfNotEmpty(props, ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, isEnableIdempotence());
        addPropertyIfNotEmpty(props, ProducerConfig.TRANSACTIONAL_ID_CONFIG, getTransactionalId());

        applySecurityProperties(props);
        applyAdditionalProperties(props);

        return props;
    }

    public Properties createConsumerProperties() {
        // Apply saslAuthType configuration if set (before creating properties)
        applyAuthTypeConfiguration();

        Properties props = new Properties();
        applyCommonClientProperties(props);
        addPropertyIfNotEmpty(props, ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, getKeyDeserializer());
        addPropertyIfNotEmpty(props, ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, getValueDeserializer());
        applySchemaRegistryConsumerProperties(props);
        addPropertyIfNotEmpty(props, ConsumerConfig.FETCH_MIN_BYTES_CONFIG, getFetchMinBytes());
        addPropertyIfNotEmpty(props, ConsumerConfig.FETCH_MAX_BYTES_CONFIG, getFetchMaxBytes());
        // classic-only properties: skip when using the new consumer protocol (KIP-848)
        boolean classicProtocol = !"consumer".equals(getGroupProtocol());
        if (classicProtocol) {
            addPropertyIfNotEmpty(props, ConsumerConfig.HEARTBEAT_INTERVAL_MS_CONFIG, getHeartbeatIntervalMs());
            addPropertyIfNotEmpty(props, ConsumerConfig.SESSION_TIMEOUT_MS_CONFIG, getSessionTimeoutMs());
        }
        addPropertyIfNotEmpty(props, ConsumerConfig.MAX_PARTITION_FETCH_BYTES_CONFIG, getMaxPartitionFetchBytes());
        addPropertyIfNotEmpty(props, ConsumerConfig.MAX_POLL_INTERVAL_MS_CONFIG, getMaxPollIntervalMs());
        addPropertyIfNotEmpty(props, ConsumerConfig.MAX_POLL_RECORDS_CONFIG, getMaxPollRecords());
        addPropertyIfNotEmpty(props, ConsumerConfig.INTERCEPTOR_CLASSES_CONFIG, getInterceptorClasses());
        addPropertyIfNotEmpty(props, ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, getAutoOffsetReset());
        addPropertyIfNotEmpty(props, ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, isAutoCommitEnable());
        if (classicProtocol) {
            addPropertyIfNotEmpty(props, ConsumerConfig.PARTITION_ASSIGNMENT_STRATEGY_CONFIG, getPartitionAssignor());
        }
        addPropertyIfNotEmpty(props, ConsumerConfig.GROUP_PROTOCOL_CONFIG, getGroupProtocol());
        addPropertyIfNotEmpty(props, ConsumerConfig.GROUP_REMOTE_ASSIGNOR_CONFIG, getGroupRemoteAssignor());
        addPropertyIfNotEmpty(props, ConsumerConfig.REQUEST_TIMEOUT_MS_CONFIG, getConsumerRequestTimeoutMs());
        addPropertyIfNotEmpty(props, ConsumerConfig.AUTO_COMMIT_INTERVAL_MS_CONFIG, getAutoCommitIntervalMs());
        addPropertyIfNotEmpty(props, ConsumerConfig.CHECK_CRCS_CONFIG, getCheckCrcs());
        addPropertyIfNotEmpty(props, ConsumerConfig.FETCH_MAX_WAIT_MS_CONFIG, getFetchWaitMaxMs());
        addPropertyIfNotEmpty(props, ConsumerConfig.ISOLATION_LEVEL_CONFIG, getIsolationLevel());

        applySecurityProperties(props);
        applyAdditionalProperties(props);

        return props;
    }

    public boolean isTopicIsPattern() {
        return topicIsPattern;
    }

    /**
     * Whether the topic is a regular expression (java.util.regex.Pattern): the consumer subscribes to every topic whose
     * name matches it, also to the topics created later, which the Kafka consumer finds when it refreshes its metadata
     * (see metadataMaxAgeMs).
     */
    public void setTopicIsPattern(boolean topicIsPattern) {
        this.topicIsPattern = topicIsPattern;
    }

    public String getGroupId() {
        return groupId;
    }

    /**
     * A string that uniquely identifies the group of consumer processes to which this consumer belongs. By setting the
     * same group id, multiple processes can indicate that they are all part of the same consumer group. It takes
     * precedence over a group.id set in additionalProperties. If neither is set, the consumer uses a generated group
     * id, a new one at each start, and logs a WARN: it does not resume from the offsets committed before a restart, and
     * each instance of the application receives every record. Set it on a consumer that must resume after a restart or
     * share the records with other instances.
     */
    public void setGroupId(String groupId) {
        this.groupId = groupId;
    }

    public String getGroupInstanceId() {
        return groupInstanceId;
    }

    /**
     * A unique identifier of the consumer instance provided by the end user. Only non-empty strings are permitted. If
     * set, the consumer is treated as a static member, which means that only one instance with this ID is allowed in
     * the consumer group at any time. This can be used in combination with a larger session timeout to avoid group
     * rebalances caused by transient unavailability (e.g., process restarts). If not set, the consumer will join the
     * group as a dynamic member, which is the traditional behavior. When consumersCount is greater than 1, each
     * consumer is a static member of its own, with this ID followed by a dash and the index of the consumer (myId-0,
     * myId-1, ...).
     */
    public void setGroupInstanceId(String groupInstanceId) {
        this.groupInstanceId = groupInstanceId;
    }

    public String getPartitioner() {
        return partitioner;
    }

    /**
     * The partitioner class that determines which partition to send a record to. If not set, the default partitioning
     * logic is used: a record with a key goes to a partition chosen by a hash of the key, and a record without a key
     * goes to a sticky partition that changes when at least producerBatchSize bytes have been produced to it. A custom
     * partitioner implements the org.apache.kafka.clients.producer.Partitioner interface.
     */
    public void setPartitioner(String partitioner) {
        this.partitioner = partitioner;
    }

    public boolean isPartitionerIgnoreKeys() {
        return partitionerIgnoreKeys;
    }

    /**
     * Whether the default partitioning logic ignores the record keys (partitioner.ignore.keys): if true, a record with
     * a key goes to a partition as a record without a key does, instead of to the partition of the hash of its key. No
     * effect when partitioner is set.
     */
    public void setPartitionerIgnoreKeys(boolean partitionerIgnoreKeys) {
        this.partitionerIgnoreKeys = partitionerIgnoreKeys;
    }

    public String getTopic() {
        return topic;
    }

    /**
     * Name of the topic. On the consumer, a comma-separated list of topics, or a regular expression when topicIsPattern
     * is enabled. On the producer, a single topic: the CamelKafkaOverrideTopic header overrides it.
     */
    public void setTopic(String topic) {
        this.topic = topic;
    }

    public int getConsumersCount() {
        return consumersCount;
    }

    /**
     * The number of Kafka consumers that the endpoint runs, each on its own thread with its own connection to the
     * brokers. They are members of the same consumer group, so they share the partitions of the topic: the consumers
     * beyond the number of partitions (counting the consumers of all the application instances) get no records. With
     * groupInstanceId, each consumer gets its own group instance id.
     */
    public void setConsumersCount(int consumersCount) {
        this.consumersCount = consumersCount;
    }

    public boolean isAutoCommitEnable() {
        return offsetRepository == null && !batching && autoCommitEnable;
    }

    /**
     * @deprecated use {@link #isAutoCommitEnable()}
     */
    @Deprecated(since = "4.22.0")
    public boolean getAutoCommitEnable() {
        return isAutoCommitEnable();
    }

    /**
     * Whether the Kafka consumer commits the offsets periodically in the background (enable.auto.commit), every
     * autoCommitIntervalMs. Camel turns it off when offsetRepository is set or batching is enabled. When off, the
     * offsets are committed by the route with allowManualCommit, by Camel to the offsetRepository, or by Camel after
     * each batch in batching mode; otherwise no offsets are committed.
     */
    public void setAutoCommitEnable(boolean autoCommitEnable) {
        this.autoCommitEnable = autoCommitEnable;
    }

    public boolean isAllowManualCommit() {
        return allowManualCommit;
    }

    /**
     * Whether to allow manual commits with KafkaManualCommit. If enabled, the consumer stores a KafkaManualCommit in
     * the CamelKafkaManualCommit header of each exchange (in batching mode, the one of the last record), and the route
     * calls its commit() method to commit the offset of the record. Disable autoCommitEnable too, otherwise the Kafka
     * consumer also commits the offsets in the background. How commit() commits is set by kafkaManualCommitFactory.
     */
    public void setAllowManualCommit(boolean allowManualCommit) {
        this.allowManualCommit = allowManualCommit;
    }

    public StateRepository<String, String> getOffsetRepository() {
        return offsetRepository;
    }

    /**
     * The repository (a StateRepository) in which the consumer stores the offset of each partition, under the key
     * topic/partition, after it has processed the records of the partition. When a partition is assigned, the consumer
     * seeks to the stored offset, so it resumes after the last stored record. Setting it turns off the Kafka auto
     * commit, and without allowManualCommit the offsets are not committed to Kafka. seekTo is not used when it is set.
     */
    public void setOffsetRepository(StateRepository<String, String> offsetRepository) {
        this.offsetRepository = offsetRepository;
    }

    public Integer getAutoCommitIntervalMs() {
        return autoCommitIntervalMs;
    }

    /**
     * The frequency in milliseconds that the consumer offsets are auto-committed to Kafka if autoCommitEnable is set to
     * true.
     */
    public void setAutoCommitIntervalMs(Integer autoCommitIntervalMs) {
        this.autoCommitIntervalMs = autoCommitIntervalMs;
    }

    public Integer getFetchMinBytes() {
        return fetchMinBytes;
    }

    /**
     * The minimum amount of data the server should return for a fetch request. If insufficient data is available, the
     * request will wait for that much data to accumulate before answering the request.
     */
    public void setFetchMinBytes(Integer fetchMinBytes) {
        this.fetchMinBytes = fetchMinBytes;
    }

    public Integer getFetchMaxBytes() {
        return fetchMaxBytes;
    }

    /**
     * The maximum amount of data the server should return for a fetch request. This is not an absolute maximum, if the
     * first message in the first non-empty partition of the fetch is larger than this value, the message will still be
     * returned to ensure that the consumer can make progress. The maximum message size accepted by the broker is
     * defined via message.max.bytes (broker config) or max.message.bytes (topic config). Note that the consumer
     * performs multiple fetches in parallel.
     */
    public void setFetchMaxBytes(Integer fetchMaxBytes) {
        this.fetchMaxBytes = fetchMaxBytes;
    }

    public Integer getFetchWaitMaxMs() {
        return fetchWaitMaxMs;
    }

    /**
     * The maximum time, in milliseconds, that the server blocks before answering a fetch request when there isn't
     * enough data to immediately satisfy fetchMinBytes.
     */
    public void setFetchWaitMaxMs(Integer fetchWaitMaxMs) {
        this.fetchWaitMaxMs = fetchWaitMaxMs;
    }

    public String getAutoOffsetReset() {
        return autoOffsetReset;
    }

    /**
     * Where a consumer group starts reading when it has no committed offset, or the committed offset is out of range.
     * Valid values are: earliest (seek to the earliest available offset), latest (seek to the latest offset, the
     * default), none (throw an exception if no previous offset is found), by_duration: followed by an ISO-8601 duration
     * (e.g. by_duration:PT5M or by_duration:P1D; requires Kafka 4.0 or later).
     */
    public void setAutoOffsetReset(String autoOffsetReset) {
        this.autoOffsetReset = autoOffsetReset;
    }

    public boolean isBreakOnFirstError() {
        return breakOnFirstError;
    }

    /**
     * Whether the consumer stops at the first exchange that fails (an exception that the error handler did not handle)
     * and consumes that record again. If false, the consumer logs the failure with the exceptionHandler and goes on
     * with the next record. If true, Camel commits the offsets of the records before the failed record (with
     * allowManualCommit, only when kafkaManualCommitFactory is DefaultKafkaManualCommitFactory or
     * DefaultKafkaManualAsyncCommitFactory; without it, only with offsetRepository; otherwise nothing is committed),
     * seeks the same Kafka consumer back to the last committed offset, waits breakOnFirstErrorDelayMs, and polls again:
     * the failed record is consumed again, and so are the records after the last commit. A record that always fails is
     * consumed again and again, so handle such errors with the Camel error handler. In batching mode, nothing is
     * committed with allowManualCommit; without it the offset of the first record of the failed batch is committed, so
     * the whole batch is consumed again.
     */
    public void setBreakOnFirstError(boolean breakOnFirstError) {
        this.breakOnFirstError = breakOnFirstError;
    }

    public long getBreakOnFirstErrorDelayMs() {
        return breakOnFirstErrorDelayMs;
    }

    /**
     * The time in milliseconds that the consumer waits after a breakOnFirstError failure, before it polls again. The
     * same Kafka consumer seeks back to the last committed offset and retries the failed record, without closing the
     * consumer or rebalancing the group. 0 polls again at once. A record that always fails is retried after every
     * delay, so handle such errors with the Camel error handler. The delay must stay below max.poll.interval.ms,
     * otherwise the consumer leaves the group.
     */
    public void setBreakOnFirstErrorDelayMs(long breakOnFirstErrorDelayMs) {
        this.breakOnFirstErrorDelayMs = breakOnFirstErrorDelayMs;
    }

    public String getCompressionCodec() {
        return compressionCodec;
    }

    /**
     * This parameter allows you to specify the compression codec for all data generated by this producer. Valid values
     * are none, gzip, snappy, lz4 and zstd.
     */
    public void setCompressionCodec(String compressionCodec) {
        this.compressionCodec = compressionCodec;
    }

    public Integer getRequestTimeoutMs() {
        return requestTimeoutMs;
    }

    /**
     * The configuration controls the maximum amount of time the client will wait for the response of a request. If the
     * response is not received before the timeout elapses, the client will resend the request if necessary or fail the
     * request if retries are exhausted. This should be larger than replica.lag.time.max.ms (a broker configuration) to
     * reduce the possibility of message duplication due to unnecessary producer retries.
     */
    public void setRequestTimeoutMs(Integer requestTimeoutMs) {
        this.requestTimeoutMs = requestTimeoutMs;
    }

    public Integer getDeliveryTimeoutMs() {
        return deliveryTimeoutMs;
    }

    /**
     * An upper bound on the time to report success or failure after a call to send() returns. This limits the total
     * time that a record will be delayed prior to sending, the time to await acknowledgement from the broker (if
     * expected), and the time allowed for retriable send failures. The producer may report failure to send a record
     * earlier than this config if either an unrecoverable error is encountered, the retries have been exhausted, or the
     * record is added to a batch which reached an earlier delivery expiration deadline. The value of this config should
     * be greater than or equal to the sum of requestTimeoutMs and lingerMs.
     */
    public void setDeliveryTimeoutMs(Integer deliveryTimeoutMs) {
        this.deliveryTimeoutMs = deliveryTimeoutMs;
    }

    @Deprecated
    public Integer getQueueBufferingMaxMessages() {
        return queueBufferingMaxMessages;
    }

    /**
     * Deprecated: this option has no effect. Use bufferMemorySize or maxBlockMs instead.
     *
     * @deprecated This option has no effect since the old Scala Kafka producer was removed (CAMEL-9467). Use
     *             {@link #setBufferMemorySize(Integer)} or {@link #setMaxBlockMs(Integer)} instead.
     */
    @Deprecated
    public void setQueueBufferingMaxMessages(Integer queueBufferingMaxMessages) {
        this.queueBufferingMaxMessages = queueBufferingMaxMessages;
    }

    public String getValueSerializer() {
        return valueSerializer;
    }

    /**
     * The serializer class for values (the message body). It must implement the
     * org.apache.kafka.common.serialization.Serializer interface.
     */
    public void setValueSerializer(String valueSerializer) {
        this.valueSerializer = valueSerializer;
    }

    public String getKeySerializer() {
        return keySerializer;
    }

    /**
     * The serializer class for keys. It must implement the org.apache.kafka.common.serialization.Serializer interface.
     */
    public void setKeySerializer(String keySerializer) {
        this.keySerializer = keySerializer;
    }

    public Integer getBufferMemorySize() {
        return bufferMemorySize;
    }

    /**
     * The total bytes of memory the producer can use to buffer records waiting to be sent to the server. If records are
     * sent faster than they can be delivered to the server, the producer will block for maxBlockMs after which it will
     * fail with an exception. This setting should correspond roughly to the total memory the producer will use, but is
     * not a hard bound since not all memory the producer uses is used for buffering. Some additional memory will be
     * used for compression (if compression is enabled) as well as for maintaining in-flight requests.
     */
    public void setBufferMemorySize(Integer bufferMemorySize) {
        this.bufferMemorySize = bufferMemorySize;
    }

    public String getKey() {
        return key;
    }

    /**
     * The key of the records, converted for the keySerializer. It takes precedence over the CamelKafkaKey header,
     * except for an element of an Iterable body (see useIterator) that is an Exchange or a Message with that header.
     */
    public void setKey(String key) {
        this.key = key;
    }

    public Integer getPartitionKey() {
        return partitionKey;
    }

    /**
     * The partition to send the records to. It takes precedence over the CamelKafkaPartitionKey header. If neither is
     * set, the partitioner chooses the partition.
     */
    public void setPartitionKey(Integer partitionKey) {
        this.partitionKey = partitionKey;
    }

    public boolean isUseIterator() {
        return useIterator;
    }

    /**
     * Sets whether sending to kafka should send the message body as a single record, or use a java.util.Iterator to
     * send multiple records to kafka (if the message body can be iterated). A Jackson JSON array node is sent as one
     * record per element, and any other JSON node (such as an object) as one record.
     */
    public void setUseIterator(boolean useIterator) {
        this.useIterator = useIterator;
    }

    public String getRequestRequiredAcks() {
        return requestRequiredAcks;
    }

    /**
     * The number of acknowledgments the producer requires the leader to have received before considering a request
     * complete. This controls the durability of records that are sent. The following settings are allowed: acks=0 If
     * set to zero, then the producer will not wait for any acknowledgment from the server at all. The record will be
     * immediately added to the socket buffer and considered sent. No guarantee can be made that the server has received
     * the record in this case, and the retry configuration will not take effect (as the client won't generally know of
     * any failures). The offset given back for each record will always be set to -1. acks=1 This will mean the leader
     * will write the record to its local log but will respond without awaiting full acknowledgment from all followers.
     * In this case should the leader fail immediately after acknowledging the record, but before the followers have
     * replicated it, then the record will be lost. acks=all This means the leader will wait for the full set of in-sync
     * replicas to acknowledge the record. This guarantees that the record will not be lost as long as at least one
     * in-sync replica remains alive. This is the strongest available guarantee. This is equivalent to the acks=-1
     * setting. Note that enabling idempotence requires this config value to be 'all'. If conflicting configurations are
     * set and idempotence is not explicitly enabled, idempotence is disabled.
     */
    public void setRequestRequiredAcks(String requestRequiredAcks) {
        this.requestRequiredAcks = requestRequiredAcks;
    }

    public Integer getRetries() {
        return retries;
    }

    /**
     * Number of times to retry a request that fails with a transient error. Setting a value greater than zero will
     * cause the client to resend any record whose send fails with a potentially transient error. Requests will be
     * retried this many times until they succeed, fail with a non-transient error, or the deliveryTimeoutMs expires.
     * Note that this automatic retry will simply resend the same record upon receiving the error. Setting a value of
     * zero will disable this automatic retry behaviour, so that the transient errors will be propagated to the
     * application to be handled. Users should generally prefer to leave this config unset and instead use
     * deliveryTimeoutMs to control retry behavior. Enabling idempotence requires this config value to be greater than
     * 0. If conflicting configurations are set and idempotence is not explicitly enabled, idempotence is disabled.
     * Allowing retries while setting enable.idempotence to false and max.in.flight.requests.per.connection to greater
     * than 1 will potentially change the ordering of records, because if two batches are sent to a single partition,
     * and the first fails and is retried but the second succeeds; then the records in the second batch may appear
     * first.
     */
    public void setRetries(Integer retries) {
        this.retries = retries;
    }

    public Integer getProducerBatchSize() {
        return producerBatchSize;
    }

    /**
     * The producer will attempt to batch records together into fewer requests whenever multiple records are being sent
     * to the same partition. This helps performance on both the client and the server. This configuration controls the
     * default batch size in bytes. No attempt will be made to batch records larger than this size. Requests sent to
     * brokers will contain multiple batches, one for each partition with data available to be sent. A small batch size
     * will make batching less common and may reduce throughput (a batch size of zero will disable batching entirely). A
     * very large batch size may use memory a bit more wastefully as we will always allocate a buffer of the specified
     * batch size in anticipation of additional records.
     */
    public void setProducerBatchSize(Integer producerBatchSize) {
        this.producerBatchSize = producerBatchSize;
    }

    public boolean isBatchWithIndividualHeaders() {
        return batchWithIndividualHeaders;
    }

    /**
     * When the producer sends each element of an Iterable or Iterator body as a record (see useIterator), whether the
     * Kafka headers of the record of an element that is an Exchange or a Message are made from the headers of that
     * element. If false, every record gets the headers of the message that holds the body.
     */
    public void setBatchWithIndividualHeaders(boolean batchWithIndividualHeaders) {
        this.batchWithIndividualHeaders = batchWithIndividualHeaders;
    }

    public Integer getLingerMs() {
        return lingerMs;
    }

    /**
     * The producer groups together any records that arrive in between request transmissions into a single, batched,
     * request. Normally, this occurs only under load when records arrive faster than they can be sent out. However, in
     * some circumstances, the client may want to reduce the number of requests even under a moderate load. This setting
     * achieves this by adding a small amount of artificial delay. That is, rather than immediately sending out a
     * record, the producer will wait for up to the given delay to allow other records to be sent so that they can be
     * batched together. This can be thought of as analogous to Nagle's algorithm in TCP. This setting gives the upper
     * bound on the delay for batching: once we get producerBatchSize worth of records for a partition, it will be sent
     * immediately regardless of this setting, however, if we have fewer than this many bytes accumulated for this
     * partition, we will 'linger' for the specified time waiting for more records to show up. This setting defaults to
     * 5 (i.e., 5ms delay). Increasing it to 50, for example, would have the effect of reducing the number of requests
     * sent but would add up to 50ms of latency to records sent in the absence of load. The default changed from 0 to 5
     * in Apache Kafka 4.0 as the efficiency gains from larger batches typically result in similar or lower producer
     * latency despite the increased linger.
     */
    public void setLingerMs(Integer lingerMs) {
        this.lingerMs = lingerMs;
    }

    public Integer getMaxBlockMs() {
        return maxBlockMs;
    }

    /**
     * The configuration controls how long the KafkaProducer's send(), partitionsFor(), initTransactions(),
     * sendOffsetsToTransaction(), commitTransaction() and abortTransaction() methods will block. For send() this
     * timeout bounds the total time waiting for both metadata fetch and buffer allocation (blocking in the
     * user-supplied serializers or partitioner is not counted against this timeout). For partitionsFor() this time out
     * bounds the time spent waiting for metadata if it is unavailable. The transaction-related methods always block,
     * but may time out if the transaction coordinator could not be discovered or did not respond within the timeout.
     */
    public void setMaxBlockMs(Integer maxBlockMs) {
        this.maxBlockMs = maxBlockMs;
    }

    public Integer getMaxRequestSize() {
        return maxRequestSize;
    }

    /**
     * The maximum size of a request in bytes. This setting will limit the number of record batches the producer will
     * send in a single request to avoid sending huge requests. This is also effectively a cap on the maximum
     * uncompressed record batch size. Note that the server has its own cap on the record batch size (after compression
     * if compression is enabled) which may be different from this.
     */
    public void setMaxRequestSize(Integer maxRequestSize) {
        this.maxRequestSize = maxRequestSize;
    }

    public Integer getMaxInFlightRequest() {
        return maxInFlightRequest;
    }

    /**
     * The maximum number of unacknowledged requests the client will send on a single connection before blocking. Note
     * that if this setting is set to be greater than 1 and enableIdempotence is set to false, there is a risk of
     * message reordering after a failed send due to retries (i.e., if retries are enabled); if retries are disabled or
     * if enableIdempotence is set to true, ordering will be preserved. Additionally, enabling idempotence requires the
     * value of this setting to be less than or equal to 5, because the broker only retains at most 5 batches for each
     * producer. If the value is more than 5, previous batches may be removed on the broker side.
     */
    public void setMaxInFlightRequest(Integer maxInFlightRequest) {
        this.maxInFlightRequest = maxInFlightRequest;
    }

    public Integer getHeartbeatIntervalMs() {
        return heartbeatIntervalMs;
    }

    /**
     * The expected time between heartbeats to the consumer coordinator when using Kafka's group management facilities.
     * Heartbeats are used to ensure that the consumer's session stays active and to facilitate rebalancing when new
     * consumers join or leave the group. This option is only used when groupProtocol is set to classic. In that case,
     * the value must be set lower than sessionTimeoutMs, but typically should be set no higher than 1/3 of that value.
     * It can be adjusted even lower to control the expected time for normal rebalances. When groupProtocol is set to
     * consumer, the heartbeat interval is controlled by the broker with group.consumer.heartbeat.interval.ms, and this
     * option is left out of the consumer configuration.
     */
    public void setHeartbeatIntervalMs(Integer heartbeatIntervalMs) {
        this.heartbeatIntervalMs = heartbeatIntervalMs;
    }

    public Integer getMaxPartitionFetchBytes() {
        return maxPartitionFetchBytes;
    }

    /**
     * The maximum amount of data per-partition the server will return. This is not an absolute maximum, if the first
     * record batch in the first non-empty partition of the fetch is larger than this value, the batch will still be
     * returned to ensure that the consumer can make progress. The maximum record batch size accepted by the broker is
     * defined via message.max.bytes (broker config) or max.message.bytes (topic config). See fetchMaxBytes for limiting
     * the consumer request size.
     */
    public void setMaxPartitionFetchBytes(Integer maxPartitionFetchBytes) {
        this.maxPartitionFetchBytes = maxPartitionFetchBytes;
    }

    public Integer getSessionTimeoutMs() {
        return sessionTimeoutMs;
    }

    /**
     * The timeout used to detect client failures when using Kafka's group management facility. The client sends
     * periodic heartbeats to indicate its liveness to the broker. If no heartbeats are received by the broker before
     * the expiration of this session timeout, then the broker will remove this client from the group and initiate a
     * rebalance. Note that the value must be in the allowable range as configured in the broker configuration by
     * group.min.session.timeout.ms and group.max.session.timeout.ms. This option is only used when groupProtocol is set
     * to classic. When groupProtocol is set to consumer, the session timeout is controlled by the broker with
     * group.consumer.session.timeout.ms, and this option is left out of the consumer configuration.
     */
    public void setSessionTimeoutMs(Integer sessionTimeoutMs) {
        this.sessionTimeoutMs = sessionTimeoutMs;
    }

    public Integer getMaxPollRecords() {
        return maxPollRecords;
    }

    /**
     * The maximum number of records returned in a single call to poll(). It does not change how much data the consumer
     * fetches from the brokers. In batching mode, it is also the maximum number of records in a batch.
     */
    public void setMaxPollRecords(Integer maxPollRecords) {
        this.maxPollRecords = maxPollRecords;
    }

    public Long getPollTimeoutMs() {
        return pollTimeoutMs;
    }

    /**
     * The maximum time, in milliseconds, that each poll() of the Kafka consumer waits for records when none are
     * available. In batching mode, an incomplete batch is also processed when a poll returns no records and this time
     * has passed since the batch was started.
     */
    public void setPollTimeoutMs(Long pollTimeoutMs) {
        this.pollTimeoutMs = pollTimeoutMs;
    }

    public Integer getMaxPollIntervalMs() {
        return maxPollIntervalMs;
    }

    /**
     * The maximum delay between invocations of poll() when using consumer group management. This places an upper bound
     * on the amount of time that the consumer can be idle before fetching more records. If poll() is not called before
     * expiration of this timeout, then the consumer is considered failed, and the group will re-balance to reassign the
     * partitions to another member.
     */
    public void setMaxPollIntervalMs(Integer maxPollIntervalMs) {
        this.maxPollIntervalMs = maxPollIntervalMs;
    }

    public String getPartitionAssignor() {
        return partitionAssignor;
    }

    /**
     * The class names of the partition assignment strategies, ordered by preference, that the client will use to
     * distribute partition ownership amongst consumer instances when group management is used. Multiple class names can
     * be separated by comma. If not set, the Kafka default is used: org.apache.kafka.clients.consumer.RangeAssignor and
     * org.apache.kafka.clients.consumer.CooperativeStickyAssignor. This uses the RangeAssignor, but allows upgrading to
     * the CooperativeStickyAssignor with a single rolling restart that removes the RangeAssignor from the list. This
     * option is only used when groupProtocol is set to classic.
     */
    public void setPartitionAssignor(String partitionAssignor) {
        this.partitionAssignor = partitionAssignor;
    }

    public String getGroupProtocol() {
        return groupProtocol;
    }

    /**
     * The consumer group protocol to use. The classic protocol uses the traditional partition assignment and
     * rebalancing mechanism. The consumer protocol enables the new KIP-848 consumer rebalance protocol which provides
     * faster and more efficient rebalancing. When set to consumer, classic-only properties (heartbeatIntervalMs,
     * sessionTimeoutMs, partitionAssignor) are automatically excluded from the consumer configuration.
     */
    public void setGroupProtocol(String groupProtocol) {
        this.groupProtocol = groupProtocol;
    }

    public String getGroupRemoteAssignor() {
        return groupRemoteAssignor;
    }

    /**
     * The name of the server-side assignor to use when groupProtocol is set to consumer. If not specified, the group
     * coordinator uses the default assignor configured on the broker (group.consumer.assignors).
     */
    public void setGroupRemoteAssignor(String groupRemoteAssignor) {
        this.groupRemoteAssignor = groupRemoteAssignor;
    }

    public Integer getConsumerRequestTimeoutMs() {
        return consumerRequestTimeoutMs;
    }

    /**
     * The configuration controls the maximum amount of time the client will wait for the response of a request. If the
     * response is not received before the timeout elapsed, the client will resend the request if necessary or fail the
     * request if retries are exhausted.
     */
    public void setConsumerRequestTimeoutMs(Integer consumerRequestTimeoutMs) {
        this.consumerRequestTimeoutMs = consumerRequestTimeoutMs;
    }

    public Boolean getCheckCrcs() {
        return checkCrcs;
    }

    /**
     * Automatically check the CRC32 of the records consumed. This ensures no on-the-wire or on-disk corruption to the
     * messages occurred. This check adds some overhead, so it may be disabled in cases seeking extreme performance.
     */
    public void setCheckCrcs(Boolean checkCrcs) {
        this.checkCrcs = checkCrcs;
    }

    public SeekPolicy getSeekTo() {
        return seekTo;
    }

    /**
     * Seeks the consumer to the beginning (BEGINNING) or to the end (END) of each partition that is assigned to it,
     * regardless of the committed offset: BEGINNING reads all the records of the partition again, END skips the records
     * that are already there. The seek is done only the first time a partition is assigned after the route starts. A
     * later assignment of the same partition, after a rebalance or a reconnect, keeps the committed offset. Not used
     * when offsetRepository is set.
     */
    public void setSeekTo(SeekPolicy seekTo) {
        this.seekTo = seekTo;
    }

    public ExecutorService getWorkerPool() {
        return workerPool;
    }

    /**
     * The thread pool on which the producer continues routing the exchange after Kafka has acknowledged the records
     * (the send callback runs on the I/O thread of the Kafka producer, which must not route). Only used when
     * synchronous is disabled. Camel does not shut down a pool set here: you manage its lifecycle. If not set, the
     * producer creates a pool with workerPoolCoreSize and workerPoolMaxSize threads.
     */
    public void setWorkerPool(ExecutorService workerPool) {
        this.workerPool = workerPool;
    }

    public Integer getWorkerPoolCoreSize() {
        return workerPoolCoreSize;
    }

    /**
     * The number of core threads of the worker pool that the producer creates when workerPool is not set, on which it
     * continues routing the exchange after Kafka has acknowledged the records.
     */
    public void setWorkerPoolCoreSize(Integer workerPoolCoreSize) {
        this.workerPoolCoreSize = workerPoolCoreSize;
    }

    public Integer getWorkerPoolMaxSize() {
        return workerPoolMaxSize;
    }

    /**
     * The maximum number of threads of the worker pool that the producer creates when workerPool is not set, on which
     * it continues routing the exchange after Kafka has acknowledged the records.
     */
    public void setWorkerPoolMaxSize(Integer workerPoolMaxSize) {
        this.workerPoolMaxSize = workerPoolMaxSize;
    }

    public boolean isRecordMetadata() {
        return recordMetadata;
    }

    /**
     * Whether the producer stores the RecordMetadata (topic, partition, offset and timestamp) that Kafka returns for
     * the records it sent, as a List of RecordMetadata in the CamelKafkaRecordMeta header. With an Iterable body (see
     * useIterator), the list has the metadata of every record, and each element that is an Exchange or a Message gets
     * the metadata of its own record in the same header.
     */
    public void setRecordMetadata(boolean recordMetadata) {
        this.recordMetadata = recordMetadata;
    }

    public String getInterceptorClasses() {
        return interceptorClasses;
    }

    /**
     * Comma-separated class names of Kafka interceptors (interceptor.classes), set on both the Kafka producer and the
     * Kafka consumer of the endpoint. A producer interceptor implements
     * org.apache.kafka.clients.producer.ProducerInterceptor, a consumer interceptor
     * org.apache.kafka.clients.consumer.ConsumerInterceptor. A Kafka client fails to start (KafkaException) when the
     * list has an interceptor of the other kind, so use it on an endpoint that only produces or only consumes.
     */
    public void setInterceptorClasses(String interceptorClasses) {
        this.interceptorClasses = interceptorClasses;
    }

    public boolean isEnableIdempotence() {
        return enableIdempotence;
    }

    /**
     * When set to 'true', the producer will ensure that exactly one copy of each message is written in the stream. If
     * 'false', producer retries due to broker failures, etc., may write duplicates of the retried message in the
     * stream. Note that enabling idempotence requires max.in.flight.requests.per.connection to be less than or equal to
     * 5 (with message ordering preserved for any allowable value), retries to be greater than 0, and acks must be
     * 'all'. Idempotence is enabled by default if no conflicting configurations are set. If conflicting configurations
     * are set and idempotence is not explicitly enabled, idempotence is disabled. If idempotence is explicitly enabled
     * and conflicting configurations are set, a ConfigException is thrown.
     */
    public void setEnableIdempotence(boolean enableIdempotence) {
        this.enableIdempotence = enableIdempotence;
    }

    public KafkaHeaderSerializer getHeaderSerializer() {
        return headerSerializer;
    }

    /**
     * The KafkaHeaderSerializer that converts the values of the Camel headers that the headerFilterStrategy lets
     * through into the values of the Kafka record headers. The default DefaultKafkaHeaderSerializer writes a String or
     * a Boolean as text, a Long, Integer or Double as its bytes, keeps a byte[], converts other values to byte[] with
     * the Camel type converter, and leaves out a header that it cannot convert.
     */
    public void setHeaderSerializer(final KafkaHeaderSerializer headerSerializer) {
        this.headerSerializer = headerSerializer;
    }

    public boolean isSynchronous() {
        return synchronous;
    }

    /**
     * Whether the producer sends synchronously: the routing thread sends the records and waits until Kafka has
     * acknowledged them, and no worker pool is used. If false, the producer is asynchronous: the routing of the
     * exchange continues on the worker pool when Kafka has acknowledged the records.
     */
    public void setSynchronous(boolean synchronous) {
        this.synchronous = synchronous;
    }

    public PollOnError getPollOnError() {
        return pollOnError;
    }

    /**
     * What to do when the Kafka consumer throws an exception while polling, for example for a record that cannot be
     * deserialized. DISCARD logs it and polls again. ERROR_HANDLER routes the exception to the Camel error handler of
     * the route and polls again, but stops the consumer on an authentication or authorization error. RECONNECT closes
     * the Kafka consumer and creates a new one, which polls again from the committed offset, but stops the consumer on
     * an authentication error. RETRY polls again with the same Kafka consumer. STOP stops the consumer: restart the
     * route to consume again. DISCARD and ERROR_HANDLER skip a record that cannot be deserialized (the consumer seeks
     * to the next offset); the other exceptions do not move the offsets. Not used when the component has a
     * pollExceptionStrategy or a pollExceptionStrategyFactory.
     */
    public void setPollOnError(PollOnError pollOnError) {
        this.pollOnError = pollOnError;
    }

    public Long getCommitTimeoutMs() {
        return commitTimeoutMs;
    }

    /**
     * The maximum time, in milliseconds, that a synchronous commit (commitSync) waits for the broker: the commit() of
     * KafkaManualCommit with the default or the DefaultKafkaManualCommitFactory, and the commit of breakOnFirstError
     * with that factory. When it expires, the commit fails with org.apache.kafka.common.errors.TimeoutException. It
     * also bounds the close of the Kafka consumer when the consumer stops, which makes the last auto-commit and waits
     * for the pending async commits, instead of the 30 seconds default of the Kafka client.
     */
    public void setCommitTimeoutMs(Long commitTimeoutMs) {
        this.commitTimeoutMs = commitTimeoutMs;
    }

    public String getIsolationLevel() {
        return isolationLevel;
    }

    /**
     * Controls how to read messages written transactionally. If set to read_committed, consumer.poll() will only return
     * transactional messages which have been committed. If set to read_uncommitted (the default), consumer.poll() will
     * return all messages, even transactional messages which have been aborted. Non-transactional messages will be
     * returned unconditionally in either mode. Messages will always be returned in offset order. Hence, in
     * read_committed mode, consumer.poll() will only return messages up to the last stable offset (LSO), which is the
     * one less than the offset of the first open transaction. In particular, any messages appearing after messages
     * belonging to ongoing transactions will be withheld until the relevant transaction has been completed. As a
     * result, read_committed consumers will not be able to read up to the high watermark when there are in flight
     * transactions. Further, when in read_committed the seekToEnd method will return the LSO.
     */
    public void setIsolationLevel(String isolationLevel) {
        this.isolationLevel = isolationLevel;
    }

    public boolean isBatching() {
        return batching;
    }

    /**
     * Whether the consumer processes the records in batches instead of one exchange per record. The body of a batch
     * exchange is a List with the exchanges of the records. A batch is processed when it has maxPollRecords records,
     * when batchingIntervalMs has passed, or when a poll returns no records and pollTimeoutMs has passed since the
     * batch was started. Batching turns off the Kafka auto commit: unless allowManualCommit or offsetRepository is set,
     * Camel commits the offsets of a batch asynchronously when its exchange completes successfully.
     */
    public void setBatching(boolean batching) {
        this.batching = batching;
    }

    public Integer getBatchingIntervalMs() {
        return batchingIntervalMs;
    }

    /**
     * In batching mode, the time in milliseconds after which an incomplete batch (fewer than maxPollRecords records) is
     * processed. The check is done after each poll, so the batch is processed up to pollTimeoutMs later: with 10000 and
     * the default pollTimeoutMs of 5000, an incomplete batch is processed after 10 to 15 seconds. If not set, an
     * incomplete batch is processed only when a poll returns no records and pollTimeoutMs has passed since the batch
     * was started.
     */
    public void setBatchingIntervalMs(Integer batchingIntervalMs) {
        this.batchingIntervalMs = batchingIntervalMs;
    }

    public boolean isExactlyOnce() {
        return exactlyOnce;
    }

    /**
     * Enables Kafka read-process-write exactly-once mode. On the source endpoint, also configure
     * allowManualCommit=true, autoCommitEnable=false, breakOnFirstError=true and an explicit, non-blank groupId. On the
     * destination endpoint, configure an explicit transactionalId base that is unique to this Camel runtime instance
     * and stable across restarts. Camel appends the owning route id so producers in different routes do not share a
     * Kafka transactional id. transacted=true without an explicit transactional id is not sufficient for exactly-once
     * mode.
     */
    public void setExactlyOnce(boolean exactlyOnce) {
        this.exactlyOnce = exactlyOnce;
    }

    public boolean isTransacted() {
        return transacted;
    }

    /**
     * Whether the producer is transactional, with a transactional.id that Camel makes from the id of the endpoint
     * (endpoint followed by a number, in the order in which Camel creates the endpoints) and the route id. Each
     * exchange sends its records in a Kafka transaction that is committed when the exchange completes, or aborted when
     * it fails. Set transactionalId for an id that stays the same across restarts. Not used when transactionalId or the
     * transactional.id additional property is set.
     */
    public void setTransacted(boolean transacted) {
        this.transacted = transacted;
    }

    public String getTransactionalId() {
        return transactionalId;
    }

    /**
     * The transactional.id of the producer, which makes it a transactional producer: each exchange sends its records in
     * a Kafka transaction that is committed when the exchange completes, or aborted when it fails. Use an id that is
     * unique to the producer and stays the same across restarts. When it is set, transacted is not used. With
     * exactlyOnce, Camel appends the route id.
     */
    public void setTransactionalId(String transactionalId) {
        this.transactionalId = transactionalId;
    }

}
