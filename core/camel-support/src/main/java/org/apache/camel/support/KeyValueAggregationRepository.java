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
 * Exchanges are stored as a {@link DefaultExchangeHolder} encoded to a {@code byte[]} with Java serialization, and read
 * back through the {@link #setDeserializationFilter(String) deserialization filter}. With a
 * {@link MemoryKeyValueRepository} (the default), the holders are kept as they are, without serialization. Active
 * (in-progress) aggregates are stored under the correlation key. Completed-but-unconfirmed aggregates (for recovery)
 * are stored under a separate key derived from the exchange ID.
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

    private KeyValueRepository repository;
    // the completed exchanges kept for recovery are stored under this prefix
    private String completedPrefix = COMPLETED_PREFIX;
    private CamelContext camelContext;
    private boolean useRecovery = true;
    private String deadLetterUri;
    private long recoveryInterval = 5000;
    private int maximumRedeliveries = 3;
    private boolean allowSerializedHeaders;
    private String deserializationFilter;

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
        Object oldHolder = store(AGGREGATE_PREFIX + key, exchange);
        return unmarshallExchange(camelContext, oldHolder);
    }

    @Override
    public Exchange get(CamelContext camelContext, String key) {
        return unmarshallExchange(camelContext, repository.get(AGGREGATE_PREFIX + key));
    }

    @Override
    public void remove(CamelContext camelContext, String key, Exchange exchange) {
        LOG.trace("Removing an Exchange with ID {} for key {}", exchange.getExchangeId(), key);
        Object holder = repository.delete(AGGREGATE_PREFIX + key);
        if (useRecovery && (holder instanceof byte[] || holder instanceof DefaultExchangeHolder)) {
            // Store the given exchange under the exchangeId for potential recovery. The removed holder is not used as
            // it can be older than the exchange: when a group is completed by an incoming exchange, the last
            // aggregated exchange is not added to the repository before it is removed.
            LOG.trace("Moving Exchange with ID {} to completed (pending confirmation)", exchange.getExchangeId());
            store(completedPrefix + exchange.getExchangeId(), exchange);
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
        return unmarshallExchange(camelContext, repository.get(completedPrefix + exchangeId));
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

    public String getDeserializationFilter() {
        return deserializationFilter;
    }

    /**
     * Sets the JEP-290 filter pattern (see {@link java.io.ObjectInputFilter.Config#createFilter(String)}) applied when
     * an exchange is read back from the repository. When not set, the JVM-wide filter ({@code jdk.serialFilter}) is
     * used if present, otherwise a default filter that only allows standard Java and Apache Camel types. Widen it when
     * the exchanges carry instances of your own classes, in the body, or in the headers and properties with
     * {@link #setAllowSerializedHeaders(boolean)}. Not used with a {@link MemoryKeyValueRepository}, which keeps the
     * exchanges without serialization.
     *
     * @param deserializationFilter the filter pattern
     * @since                       4.25
     */
    public void setDeserializationFilter(String deserializationFilter) {
        this.deserializationFilter = deserializationFilter;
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

    // a KeyValueRepository stores only text and bytes: until the exchange is stored in a format without Java
    // serialization (CAMEL-28134), the holder is encoded to bytes here, and read back through the deserialization
    // filter. A MemoryKeyValueRepository keeps the holder as it is, as nothing leaves the JVM
    @SuppressWarnings("deprecation")
    private Object store(String key, Exchange exchange) {
        DefaultExchangeHolder holder = DefaultExchangeHolder.marshal(exchange, true, allowSerializedHeaders);
        if (repository instanceof MemoryKeyValueRepository memory) {
            return memory.putObject(key, holder, null);
        }
        return repository.put(key, KeyValueRepositoryHelper.serialize(holder));
    }

    @SuppressWarnings("deprecation")
    private Exchange unmarshallExchange(CamelContext camelContext, Object value) {
        if (value == null) {
            return null;
        }
        Object holder = value instanceof byte[] bytes
                ? KeyValueRepositoryHelper.deserialize(bytes, deserializationFilter) : value;
        if (!(holder instanceof DefaultExchangeHolder exchangeHolder)) {
            LOG.warn("Ignoring entry of type {} in KeyValueAggregationRepository as it is not a DefaultExchangeHolder",
                    holder != null ? holder.getClass().getName() : null);
            return null;
        }
        Exchange exchange = new DefaultExchange(camelContext);
        DefaultExchangeHolder.unmarshal(exchange, exchangeHolder);
        return exchange;
    }
}
