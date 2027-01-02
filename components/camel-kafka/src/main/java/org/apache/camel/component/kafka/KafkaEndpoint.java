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

import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.function.Supplier;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.MultipleConsumersSupport;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.kafka.consumer.KafkaManualCommitFactory;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.ClassResolver;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.SynchronousDelegateProducer;
import org.apache.camel.util.CastUtils;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.Partitioner;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.security.auth.AuthenticateCallbackHandler;
import org.apache.kafka.common.serialization.Deserializer;
import org.apache.kafka.common.serialization.Serializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Send and receive messages to/from an Apache Kafka broker.
 */
@UriEndpoint(firstVersion = "2.13.0", scheme = "kafka", title = "Kafka", syntax = "kafka:topic",
             category = { Category.MESSAGING }, headersClass = KafkaConstants.class)
@BodyTypes(consumerOut = @BodyType(value = { Carrier.TEXT, Carrier.NULL }, dependsOn = "valueDeserializer",
                                   byOption = {
                                           @BodyType.When(option = "valueDeserializer",
                                                          value = "org.apache.kafka.common.serialization.ByteArrayDeserializer",
                                                          carriers = { Carrier.BYTES, Carrier.NULL }, javaType = "byte[]"),
                                           @BodyType.When(option = "batching", value = "true", carriers = Carrier.LIST) },
                                   description = "The value of the record: a String with the default valueDeserializer"
                                                 + " (StringDeserializer), null for a tombstone. With batching, a List of"
                                                 + " the exchanges of the records"),
           producerIn = @BodyType(value = Carrier.ANY, dependsOn = "valueSerializer",
                                  description = "The value of the record, converted for the valueSerializer: text with the"
                                                + " default StringSerializer, so a Map or a POJO is sent as its toString():"
                                                + " marshal it first. With useIterator, an Iterable or an Iterator is sent"
                                                + " as one record per element, but a Jackson JSON node only when it is an"
                                                + " array: an object node is one record"),
           producerOut = @BodyType(Carrier.UNCHANGED))
public class KafkaEndpoint extends DefaultEndpoint implements MultipleConsumersSupport, EndpointServiceLocation {

    private static final Logger LOG = LoggerFactory.getLogger(KafkaEndpoint.class);

    private static final String CALLBACK_HANDLER_CLASS_CONFIG = "sasl.login.callback.handler.class";

    @UriParam
    private KafkaConfiguration configuration = new KafkaConfiguration();
    @UriParam(label = "advanced",
              description = "The factory that creates the Kafka clients (org.apache.kafka.clients.consumer.KafkaConsumer and"
                            + " org.apache.kafka.clients.producer.KafkaProducer) from the properties of the endpoint, and"
                            + " gives their bootstrap servers, for example to create clients that extend the Kafka clients."
                            + " The default DefaultKafkaClientFactory creates the Kafka clients and uses the brokers option.")
    private KafkaClientFactory kafkaClientFactory;
    @UriParam(label = "consumer,advanced",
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
    // the Kafka producers of the transactional ids of the producers of this endpoint, guarded by this map
    private final Map<String, KafkaTransactionalProducer> transactionalProducers = new HashMap<>();

    public KafkaEndpoint() {
    }

    public KafkaEndpoint(String endpointUri, KafkaComponent component) {
        super(endpointUri, component);
    }

    @Override
    public KafkaComponent getComponent() {
        return (KafkaComponent) super.getComponent();
    }

    @Override
    public String getServiceUrl() {
        return configuration.getBrokers();
    }

    @Override
    public String getServiceProtocol() {
        return "kafka";
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (configuration.getClientId() != null) {
            return Map.of("clientId", configuration.getClientId());
        }
        return null;
    }

    public KafkaConfiguration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(KafkaConfiguration configuration) {
        this.configuration = configuration;
    }

    public KafkaClientFactory getKafkaClientFactory() {
        return this.kafkaClientFactory;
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

    @Override
    protected void doBuild() throws Exception {
        super.doBuild();

        if (kafkaClientFactory == null) {
            kafkaClientFactory = getComponent().getKafkaClientFactory();
        }
        if (kafkaClientFactory == null) {
            kafkaClientFactory = new DefaultKafkaClientFactory();
        }
        if (kafkaManualCommitFactory == null) {
            kafkaManualCommitFactory = getComponent().getKafkaManualCommitFactory();
        }
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        KafkaConsumer consumer = new KafkaConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    @Override
    public Producer createProducer() throws Exception {
        KafkaProducer producer = createProducer(this);
        if (getConfiguration().isSynchronous()) {
            return new SynchronousDelegateProducer(producer);
        } else {
            return producer;
        }
    }

    @Override
    public boolean isMultipleConsumersSupported() {
        return true;
    }

    <T> Class<T> loadClass(Object o, ClassResolver resolver, Class<T> type) {
        if (o == null || o instanceof Class) {
            return CastUtils.cast((Class<?>) o);
        }
        String name = o.toString();
        Class<T> c = resolver.resolveClass(name, type);
        if (c == null) {
            c = resolver.resolveClass(name, type, getClass().getClassLoader());
        }
        if (c == null) {
            c = resolver.resolveClass(name, type, org.apache.kafka.clients.producer.KafkaProducer.class.getClassLoader());
        }
        return c;
    }

    void replaceWithClass(Properties props, String key, ClassResolver resolver, Class<?> type) {
        Class<?> c = loadClass(props.get(key), resolver, type);
        if (c != null) {
            props.put(key, c);
        }
    }

    public void updateClassProperties(Properties props) {
        try {
            if (getCamelContext() != null) {
                ClassResolver resolver = getCamelContext().getClassResolver();
                replaceWithClass(props, ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, resolver, Serializer.class);
                replaceWithClass(props, ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, resolver, Serializer.class);
                replaceWithClass(props, ProducerConfig.PARTITIONER_CLASS_CONFIG, resolver, Partitioner.class);
                replaceWithClass(props, ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, resolver, Deserializer.class);
                replaceWithClass(props, ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, resolver, Deserializer.class);

                // because he property is not available in Kafka client, use a static string
                replaceWithClass(props, CALLBACK_HANDLER_CLASS_CONFIG, resolver, AuthenticateCallbackHandler.class);
            }
        } catch (Exception t) {
            // can ignore and Kafka itself might be able to handle it, if not,
            // it will throw an exception
            LOG.debug("Problem loading classes for Serializers", t);
        }
    }

    /**
     * Fails when the value serializer or deserializer that the schemaRegistryVendor sets cannot be loaded, with a
     * message that names the Maven artifact to add, rather than when Kafka fails to load it. With a custom
     * {@link KafkaClientFactory}, which may create the client without loading the class by its name, only logs the
     * message as a WARN.
     *
     * @param props the properties of the client, after {@link #updateClassProperties(Properties)}
     * @param key   value.serializer or value.deserializer
     */
    void checkSchemaRegistrySerde(Properties props, String key) {
        String message = configuration.missingSchemaRegistrySerde(props, key);
        if (message != null) {
            if (kafkaClientFactory == null || kafkaClientFactory.getClass() == DefaultKafkaClientFactory.class) {
                throw new IllegalStateException(message);
            }
            LOG.warn("{}", message);
        }
    }

    public ExecutorService createExecutor(Object source) {
        return getCamelContext().getExecutorServiceManager().newFixedThreadPool(source,
                "KafkaConsumer[" + configuration.getTopic() + "]", configuration.getConsumersCount());
    }

    /**
     * The Kafka producer of the transactional id, shared by the producers of this endpoint that use that id, as a
     * second Kafka producer with the same id would fence the first one. The factory creates it, with the transactions
     * of its Kafka producer initialized, for the first producer that uses the id.
     */
    KafkaTransactionalProducer acquireTransactionalProducer(
            String transactionId, Supplier<KafkaTransactionalProducer> factory) {
        synchronized (transactionalProducers) {
            KafkaTransactionalProducer answer = transactionalProducers.get(transactionId);
            if (answer == null) {
                answer = factory.get();
                transactionalProducers.put(transactionId, answer);
            } else {
                LOG.debug("Sharing the Kafka producer of transactional id {} with another producer of endpoint {}",
                        transactionId, getEndpointUri());
            }
            answer.addUser();
            return answer;
        }
    }

    /**
     * A producer of this endpoint no longer uses the shared Kafka producer.
     *
     * @return true when no producer uses it anymore, and the caller must close the Kafka producer
     */
    boolean releaseTransactionalProducer(KafkaTransactionalProducer transactionalProducer) {
        synchronized (transactionalProducers) {
            if (transactionalProducer.removeUser() > 0) {
                return false;
            }
            transactionalProducers.remove(transactionalProducer.getTransactionId(), transactionalProducer);
            return true;
        }
    }

    public ExecutorService createProducerExecutor(Object source) {
        int core = getConfiguration().getWorkerPoolCoreSize();
        int max = getConfiguration().getWorkerPoolMaxSize();
        return getCamelContext().getExecutorServiceManager().newThreadPool(source,
                "KafkaProducer[" + configuration.getTopic() + "]", core, max);
    }

    protected KafkaProducer createProducer(KafkaEndpoint endpoint) {
        return new KafkaProducer(endpoint);
    }

}
