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
package org.apache.camel.support;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Exchange;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.InMemoryStrategy;
import org.apache.camel.spi.KeyValueRepository;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.RecoverableAggregationRepository;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * An adapter that implements {@link RecoverableAggregationRepository} by delegating to a {@link KeyValueRepository}.
 * <p>
 * Exchanges are stored as JSON text, without Java serialization: the exchange id, the body, the headers, the exchange
 * properties and the variables, each with its type, and the exception as its class name and message. The body must be a
 * {@link String}, a {@code byte[]}, a number, a {@link Boolean}, a {@link Character}, a {@link java.util.Date}, or a
 * collection or a map with {@link String} keys of these, otherwise storing the exchange fails. A header, property or
 * variable is kept when it is a {@link String}, a number, a {@link Character}, a {@link Boolean} or a
 * {@link java.util.Date} (or an exception, for a property or variable), and also a {@code byte[]}, a collection or a
 * map of these with {@link #setAllowSerializedHeaders(boolean)}; any other is skipped. With a
 * {@link MemoryKeyValueRepository} (the default), the exchanges are kept as {@link DefaultExchangeHolder} objects,
 * which keep any {@link java.io.Serializable} body. Active (in-progress) aggregates are stored under the correlation
 * key. Completed-but-unconfirmed aggregates (for recovery) are stored under a separate key derived from the exchange
 * ID.
 * <p>
 * This allows any {@link KeyValueRepository} implementation to be used as an aggregation repository without
 * implementing the {@link org.apache.camel.spi.AggregationRepository} interface directly.
 * <p>
 * When created with the no-arg constructor, a {@link MemoryKeyValueRepository} is used by default.
 *
 * @since 4.23
 */
@Metadata(label = "bean",
          description = "Aggregation repository that stores the exchanges being aggregated in a KeyValueRepository, in memory"
                        + " (MemoryKeyValueRepository) unless another repository is set.",
          annotations = { "interfaceName=org.apache.camel.spi.AggregationRepository" })
@Configurer(metadataOnly = true)
public class KeyValueAggregationRepository extends ServiceSupport
        implements RecoverableAggregationRepository, CamelContextAware, InMemoryStrategy {

    private static final Logger LOG = LoggerFactory.getLogger(KeyValueAggregationRepository.class);

    /**
     * Prefix used to namespace active aggregate entries, preventing key collisions when this adapter shares the same
     * {@link KeyValueRepository} with other adapters (e.g. {@link KeyValueIdempotentRepository}).
     */
    private static final String AGGREGATE_PREFIX = "aggregate:";

    /**
     * Prefix used to separate completed (pending confirmation) entries from active aggregates in the underlying store.
     */
    private static final String COMPLETED_PREFIX = "completed:";

    @Metadata(description = "The underlying KeyValueRepository to store the aggregated exchanges in."
                            + " When not set, a MemoryKeyValueRepository is created and used.")
    private KeyValueRepository repository;
    // the completed exchanges kept for recovery are stored under this prefix
    private String completedPrefix = COMPLETED_PREFIX;
    private CamelContext camelContext;
    @Metadata(label = "advanced", defaultValue = "true",
              description = "Whether the aggregator should use recovery with a scan background task that re-sends"
                            + " failed exchanges. If disabled, failed exchanges are discarded.")
    private boolean useRecovery = true;
    @Metadata(label = "advanced",
              description = "An endpoint URI to route failed exchanges to once the maximum number of redeliveries has"
                            + " been reached. If not set, recovered exchanges are redelivered indefinitely until they succeed.")
    private String deadLetterUri;
    @Metadata(label = "advanced", defaultValue = "5000", javaType = "java.time.Duration",
              description = "The interval in milliseconds between recovery scans.")
    private long recoveryInterval = 5000;
    @Metadata(label = "advanced", defaultValue = "3",
              description = "The maximum number of times a failed exchange is re-sent by the recovery task before it"
                            + " is routed to the dead letter channel. This option has no effect when deadLetterUri is not set.")
    private int maximumRedeliveries = 3;
    @Metadata(label = "advanced", defaultValue = "false",
              description = "Whether to also keep headers, exchange properties, and variables whose values are byte arrays, collections, or maps"
                            + " (in addition to the standard types that are always kept). When false, only headers,"
                            + " exchange properties, and variables with String, number, boolean, Character, or Date values are stored.")
    private boolean allowSerializedHeaders;

    /**
     * Creates an aggregation repository adapter that defaults to an in-memory {@link MemoryKeyValueRepository}. The
     * repository is created lazily when the service starts.
     * <p>
     * To use a custom {@link KeyValueRepository}, call {@link #setRepository(KeyValueRepository)} before starting, or
     * use the {@link #KeyValueAggregationRepository(KeyValueRepository)} constructor.
     */
    public KeyValueAggregationRepository() {
    }

    /**
     * Creates an aggregation repository adapter backed by the given key-value repository.
     *
     * @param repository the underlying key-value repository; must not be {@code null}
     */
    public KeyValueAggregationRepository(KeyValueRepository repository) {
        ObjectHelper.notNull(repository, "repository");
        this.repository = repository;
    }

    /**
     * Creates an aggregation repository adapter backed by the given key-value repository, which keeps the completed
     * exchanges for recovery under the given name.
     * <p>
     * Use this when several aggregators share the same key-value repository: the recover task of an aggregator scans
     * all the completed exchanges of its repository and sends them again, so an aggregator would otherwise recover, and
     * send a second time on its own route, an exchange that another aggregator completed and is still processing.
     *
     * @param repository   the underlying key-value repository; must not be {@code null}
     * @param recoveryName the name under which the completed exchanges are kept, such as the route id and the id of the
     *                     aggregator; {@code null} keeps them under the default prefix shared by all the adapters
     *                     without a name. The name should not contain {@code ]:}, as the keys of such a name can start
     *                     with the prefix of another name (the keys of {@code a]:b} start with the prefix of {@code a})
     * @since              4.24
     */
    public KeyValueAggregationRepository(KeyValueRepository repository, String recoveryName) {
        this(repository);
        if (recoveryName != null) {
            // not under the default prefix, so that an adapter without a name does not scan them
            this.completedPrefix = "completed[" + recoveryName + "]:";
        }
    }

    /**
     * Creates a new {@link KeyValueAggregationRepository} wrapping the given {@link KeyValueRepository}.
     *
     * @param  repository the underlying key-value repository
     * @return            the adapter
     */
    public static KeyValueAggregationRepository keyValueAggregationRepository(KeyValueRepository repository) {
        return new KeyValueAggregationRepository(repository);
    }

    @Override
    public Exchange add(CamelContext camelContext, String key, Exchange exchange) {
        LOG.trace("Adding an Exchange with ID {} for key {}", exchange.getExchangeId(), key);
        String storeKey = AGGREGATE_PREFIX + key;
        Object oldHolder = put(storeKey, storableValue(exchange));
        return unmarshallExchange(camelContext, storeKey, oldHolder);
    }

    @Override
    public Exchange get(CamelContext camelContext, String key) {
        String storeKey = AGGREGATE_PREFIX + key;
        return unmarshallExchange(camelContext, storeKey, repository.get(storeKey));
    }

    @Override
    public void remove(CamelContext camelContext, String key, Exchange exchange) {
        LOG.trace("Removing an Exchange with ID {} for key {}", exchange.getExchangeId(), key);
        // encoded before the aggregate is deleted: when the exchange cannot be stored, the aggregate stays in place
        Object completed = useRecovery ? storableValue(exchange) : null;
        Object holder = repository.delete(AGGREGATE_PREFIX + key);
        if (completed != null && (holder instanceof String || holder instanceof DefaultExchangeHolder)) {
            // Store the given exchange under the exchangeId for potential recovery. The removed holder is not used as
            // it can be older than the exchange: when a group is completed by an incoming exchange, the last
            // aggregated exchange is not added to the repository before it is removed.
            LOG.trace("Moving Exchange with ID {} to completed (pending confirmation)", exchange.getExchangeId());
            put(completedPrefix + exchange.getExchangeId(), completed);
        }
    }

    @Override
    public void confirm(CamelContext camelContext, String exchangeId) {
        LOG.trace("Confirming an Exchange with ID {}", exchangeId);
        repository.delete(completedPrefix + exchangeId);
    }

    @Override
    public Set<String> getKeys() {
        return Collections.unmodifiableSet(
                repository.keys().stream()
                        .filter(k -> k.startsWith(AGGREGATE_PREFIX))
                        .map(k -> k.substring(AGGREGATE_PREFIX.length()))
                        .collect(Collectors.toSet()));
    }

    @Override
    public Set<String> scan(CamelContext camelContext) {
        LOG.trace("Scanning for exchanges to recover in {} context", camelContext.getName());
        Set<String> scanned = repository.keys().stream()
                .filter(k -> k.startsWith(completedPrefix))
                .map(k -> k.substring(completedPrefix.length()))
                .collect(Collectors.toUnmodifiableSet());
        LOG.trace("Found {} keys for exchanges to recover in {} context", scanned.size(), camelContext.getName());
        return scanned;
    }

    @Override
    public Exchange recover(CamelContext camelContext, String exchangeId) {
        LOG.trace("Recovering an Exchange with ID {}", exchangeId);
        if (!useRecovery) {
            return null;
        }
        String storeKey = completedPrefix + exchangeId;
        return unmarshallExchange(camelContext, storeKey, repository.get(storeKey));
    }

    @Override
    public void setRecoveryInterval(long interval, TimeUnit timeUnit) {
        this.recoveryInterval = timeUnit.toMillis(interval);
    }

    @Override
    public void setRecoveryInterval(long interval) {
        this.recoveryInterval = interval;
    }

    @Override
    public long getRecoveryInterval() {
        return recoveryInterval;
    }

    @Override
    public void setUseRecovery(boolean useRecovery) {
        this.useRecovery = useRecovery;
    }

    @Override
    public boolean isUseRecovery() {
        return useRecovery;
    }

    @Override
    public void setDeadLetterUri(String deadLetterUri) {
        this.deadLetterUri = deadLetterUri;
    }

    @Override
    public String getDeadLetterUri() {
        return deadLetterUri;
    }

    @Override
    public void setMaximumRedeliveries(int maximumRedeliveries) {
        this.maximumRedeliveries = maximumRedeliveries;
    }

    @Override
    public int getMaximumRedeliveries() {
        return maximumRedeliveries;
    }

    public boolean isAllowSerializedHeaders() {
        return allowSerializedHeaders;
    }

    public void setAllowSerializedHeaders(boolean allowSerializedHeaders) {
        this.allowSerializedHeaders = allowSerializedHeaders;
    }

    /**
     * Whether the aggregates are kept only in memory: when the underlying {@link KeyValueRepository} keeps its data
     * only in memory, or when none is set, as the service then creates a {@link MemoryKeyValueRepository} when it
     * starts.
     */
    @Override
    public boolean isInMemory() {
        return repository == null || (repository instanceof InMemoryStrategy s && s.isInMemory());
    }

    /**
     * Returns the underlying {@link KeyValueRepository}.
     */
    public KeyValueRepository getRepository() {
        return repository;
    }

    /**
     * Sets the underlying {@link KeyValueRepository}.
     *
     * @param repository the key-value repository to use
     */
    public void setRepository(KeyValueRepository repository) {
        this.repository = repository;
    }

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    @Override
    protected void doStart() throws Exception {
        if (repository == null) {
            repository = new MemoryKeyValueRepository();
        }
        ServiceHelper.startService(repository);
    }

    @Override
    protected void doStop() throws Exception {
        ServiceHelper.stopService(repository);
    }

    // a KeyValueRepository stores only text and bytes: the exchange is stored as JSON text, also in a store that keeps
    // its data in memory. Only a MemoryKeyValueRepository accepts any object (putObject), so it keeps the holder
    private Object storableValue(Exchange exchange) {
        if (repository instanceof MemoryKeyValueRepository) {
            return DefaultExchangeHolder.marshalAggregate(exchange, allowSerializedHeaders);
        }
        return KeyValueExchangeCodec.encode(exchange, allowSerializedHeaders);
    }

    private Object put(String key, Object value) {
        if (repository instanceof MemoryKeyValueRepository memory) {
            return memory.putObject(key, value, null);
        }
        return repository.put(key, value);
    }

    private Exchange unmarshallExchange(CamelContext camelContext, String key, Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof DefaultExchangeHolder holder) {
            Exchange exchange = new DefaultExchange(camelContext);
            DefaultExchangeHolder.unmarshal(exchange, holder);
            return exchange;
        }
        try {
            if (value instanceof String json) {
                return KeyValueExchangeCodec.decode(camelContext, json, key);
            }
            // a value that is not JSON text, such as a byte[], is not an exchange written by the codec
            throw KeyValueExchangeCodec.invalidEntry(key, null);
        } catch (IllegalStateException e) {
            // an entry the codec did not write (another format, or a store shared by mistake) is not an aggregate
            LOG.warn("Ignoring entry {} of type {}: {}", key, value.getClass().getName(), e.getMessage());
            LOG.debug("Cause of the ignored entry {}", key, e);
            return null;
        }
    }
}
