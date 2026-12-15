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

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.component.kafka.consumer.KafkaManualCommitFactory;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.PropertiesHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Component("kafka")
public class KafkaComponent extends AbstractKafkaComponent {

    private static final Logger LOG = LoggerFactory.getLogger(KafkaComponent.class);

    @Metadata(description = "Allows to pre-configure the Kafka component with common options that the endpoints "
                            + "will reuse.")
    private KafkaConfiguration configuration = new KafkaConfiguration();
    @Metadata(autowired = true, label = "consumer,advanced",
              description = "The factory that creates the KafkaManualCommit of each exchange when allowManualCommit is"
                            + " enabled, which also selects how the offsets are committed. With"
                            + " DefaultKafkaManualCommitFactory, commit() commits synchronously (commitSync). With"
                            + " DefaultKafkaManualAsyncCommitFactory, commit() records the offset and the consumer thread"
                            + " commits it asynchronously (commitAsync) before its next poll, so commit() can be called from"
                            + " another thread. With these two, breakOnFirstError also commits the records before the failed"
                            + " record (not in batching mode). When not set, commit() commits synchronously. When not set,"
                            + " or with a custom factory (which creates custom KafkaManualCommit instances), Camel commits no"
                            + " offsets of its own, also not for breakOnFirstError.")
    private KafkaManualCommitFactory kafkaManualCommitFactory;
    @Metadata(autowired = true, label = "advanced",
              description = "The factory that creates the Kafka clients (org.apache.kafka.clients.consumer.KafkaConsumer and"
                            + " org.apache.kafka.clients.producer.KafkaProducer) from the properties of the endpoint, and"
                            + " gives their bootstrap servers, for example to create clients that extend the Kafka clients."
                            + " The default DefaultKafkaClientFactory creates the Kafka clients and uses the brokers option.")
    private KafkaClientFactory kafkaClientFactory;
    @Metadata(autowired = true, label = "consumer,advanced",
              description = "Factory to create a PollExceptionStrategy per Kafka consumer fetch thread. Unlike the "
                            + "pollExceptionStrategy option, which shares a single strategy across all consumer "
                            + "threads, the factory is invoked each time a fetch thread creates its Kafka consumer "
                            + "(on start and on every reconnect), so each thread gets its own strategy bound to its "
                            + "current consumer. This is required by strategies that drive the consumer (such as the "
                            + "built-in reconnect, stop, and bridge strategies), and it also works correctly when an "
                            + "endpoint uses multiple consumer threads. The factory may be called concurrently and "
                            + "must be thread-safe.")
    private PollExceptionStrategyFactory pollExceptionStrategyFactory;
    @Deprecated
    @Metadata(label = "consumer,advanced",
              description = "Deprecated: this option has no effect. Use createConsumerBackoffMaxAttempts instead.")
    private int subscribeConsumerBackoffMaxAttempts;
    @Deprecated
    @Metadata(label = "consumer,advanced", defaultValue = "5000",
              description = "Deprecated: this option has no effect. Use createConsumerBackoffInterval instead.")
    private long subscribeConsumerBackoffInterval = 5000;
    @Metadata(label = "consumer,advanced",
              description = "Whether the consumer checks, after it has subscribed, that the topic exists on the brokers"
                            + " (with topicIsPattern, that a topic matches the pattern), and fails if it does not. The failure"
                            + " is retried as set by createConsumerBackoffMaxAttempts and createConsumerBackoffInterval. If"
                            + " false, the consumer also subscribes to a topic that does not exist, and receives its records"
                            + " once it is created.")
    private boolean subscribeConsumerTopicMustExists;

    public KafkaComponent() {
    }

    public KafkaComponent(CamelContext context) {
        super(context);
    }

    @Override
    protected KafkaEndpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        if (ObjectHelper.isEmpty(remaining)) {
            throw new IllegalArgumentException("Topic must be configured on endpoint using syntax kafka:topic");
        }

        // extract the endpoint additional properties map
        final Map<String, Object> endpointAdditionalProperties
                = PropertiesHelper.extractProperties(parameters, "additionalProperties.");

        KafkaEndpoint endpoint = new KafkaEndpoint(uri, this);

        KafkaConfiguration copy = getConfiguration().copy();
        endpoint.setConfiguration(copy);

        setProperties(endpoint, parameters);

        configureEndpoint(endpoint.getConfiguration(), endpointAdditionalProperties);

        // If a topic is not defined in the KafkaConfiguration (set as option parameter) but only in the uri,
        // it can happen that it is not set correctly in the configuration of the endpoint.
        // Therefore, the topic is added after setProperties method
        // and a null check to avoid overwriting a value from the configuration.
        if (endpoint.getConfiguration().getTopic() == null) {
            endpoint.getConfiguration().setTopic(remaining);
        }

        return endpoint;
    }

    public KafkaConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * Allows to pre-configure the Kafka component with common options that the endpoints will reuse.
     */
    public void setConfiguration(KafkaConfiguration configuration) {
        this.configuration = configuration;
    }

    public KafkaManualCommitFactory getKafkaManualCommitFactory() {
        return kafkaManualCommitFactory;
    }

    /**
     * The factory that creates the KafkaManualCommit of each exchange when allowManualCommit is enabled, which also
     * selects how the offsets are committed. With DefaultKafkaManualCommitFactory, commit() commits synchronously
     * (commitSync). With DefaultKafkaManualAsyncCommitFactory, commit() records the offset and the consumer thread
     * commits it asynchronously (commitAsync) before its next poll, so commit() can be called from another thread. With
     * these two, breakOnFirstError also commits the records before the failed record (not in batching mode). When not
     * set, commit() commits synchronously. When not set, or with a custom factory (which creates custom
     * KafkaManualCommit instances), Camel commits no offsets of its own, also not for breakOnFirstError.
     */
    public void setKafkaManualCommitFactory(KafkaManualCommitFactory kafkaManualCommitFactory) {
        this.kafkaManualCommitFactory = kafkaManualCommitFactory;
    }

    public KafkaClientFactory getKafkaClientFactory() {
        return kafkaClientFactory;
    }

    /**
     * The factory that creates the Kafka clients (org.apache.kafka.clients.consumer.KafkaConsumer and
     * org.apache.kafka.clients.producer.KafkaProducer) from the properties of the endpoint, and gives their bootstrap
     * servers, for example to create clients that extend the Kafka clients. The default DefaultKafkaClientFactory
     * creates the Kafka clients and uses the brokers option.
     */
    public void setKafkaClientFactory(KafkaClientFactory kafkaClientFactory) {
        this.kafkaClientFactory = kafkaClientFactory;
    }

    public PollExceptionStrategyFactory getPollExceptionStrategyFactory() {
        return pollExceptionStrategyFactory;
    }

    /**
     * Factory to create a PollExceptionStrategy per Kafka consumer fetch thread. Unlike the pollExceptionStrategy
     * option, which shares a single strategy across all consumer threads, the factory is invoked each time a fetch
     * thread creates its Kafka consumer (on start and on every reconnect), so each thread gets its own strategy bound
     * to its current consumer. This is required by strategies that drive the consumer (such as the built-in reconnect,
     * stop, and bridge strategies), and it also works correctly when an endpoint uses multiple consumer threads. The
     * factory may be called concurrently and must be thread-safe.
     */
    public void setPollExceptionStrategyFactory(PollExceptionStrategyFactory pollExceptionStrategyFactory) {
        this.pollExceptionStrategyFactory = pollExceptionStrategyFactory;
    }

    /**
     * @deprecated Use {@link #getCreateConsumerBackoffMaxAttempts()} instead. Since Camel 4.22, the consumer creation
     *             and subscription are handled by a single reconnection task that uses the createConsumerBackoff*
     *             options.
     */
    @Deprecated
    public int getSubscribeConsumerBackoffMaxAttempts() {
        return subscribeConsumerBackoffMaxAttempts;
    }

    /**
     * Deprecated: this option has no effect. Use createConsumerBackoffMaxAttempts instead.
     *
     * @deprecated Use {@link #setCreateConsumerBackoffMaxAttempts(int)} instead. Since Camel 4.22, the consumer
     *             creation and subscription are handled by a single reconnection task that uses the
     *             createConsumerBackoff* options.
     */
    @Deprecated
    public void setSubscribeConsumerBackoffMaxAttempts(int subscribeConsumerBackoffMaxAttempts) {
        this.subscribeConsumerBackoffMaxAttempts = subscribeConsumerBackoffMaxAttempts;
    }

    /**
     * @deprecated Use {@link #getCreateConsumerBackoffInterval()} instead. Since Camel 4.22, the consumer creation and
     *             subscription are handled by a single reconnection task that uses the createConsumerBackoff* options.
     */
    @Deprecated
    public long getSubscribeConsumerBackoffInterval() {
        return subscribeConsumerBackoffInterval;
    }

    /**
     * Deprecated: this option has no effect. Use createConsumerBackoffInterval instead.
     *
     * @deprecated Use {@link #setCreateConsumerBackoffInterval(long)} instead. Since Camel 4.22, the consumer creation
     *             and subscription are handled by a single reconnection task that uses the createConsumerBackoff*
     *             options.
     */
    @Deprecated
    public void setSubscribeConsumerBackoffInterval(long subscribeConsumerBackoffInterval) {
        this.subscribeConsumerBackoffInterval = subscribeConsumerBackoffInterval;
    }

    public boolean isSubscribeConsumerTopicMustExists() {
        return subscribeConsumerTopicMustExists;
    }

    /**
     * Whether the consumer checks, after it has subscribed, that the topic exists on the brokers (with topicIsPattern,
     * that a topic matches the pattern), and fails if it does not. The failure is retried as set by
     * createConsumerBackoffMaxAttempts and createConsumerBackoffInterval. If false, the consumer also subscribes to a
     * topic that does not exist, and receives its records once it is created.
     */
    public void setSubscribeConsumerTopicMustExists(boolean subscribeConsumerTopicMustExists) {
        this.subscribeConsumerTopicMustExists = subscribeConsumerTopicMustExists;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        // if a factory was not autowired then create a default factory
        // NOTE: must be done in doStart() rather than doInit(), because when a component is
        // registered via addComponent() (the path used by Spring Boot), doInit() runs before
        // the autowiring lifecycle strategy has a chance to inject a custom factory.
        if (kafkaClientFactory == null) {
            kafkaClientFactory = new DefaultKafkaClientFactory();
        }
        if (configuration.isAllowManualCommit() && kafkaManualCommitFactory == null) {
            LOG.warn("The component was setup for allowing manual commits, but a manual commit factory was not set");
        }

        bindAdditionalProperties(configuration);
    }

}
