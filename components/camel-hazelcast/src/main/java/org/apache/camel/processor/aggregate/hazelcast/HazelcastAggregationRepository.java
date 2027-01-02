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
package org.apache.camel.processor.aggregate.hazelcast;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.TimeUnit;

import com.hazelcast.config.Config;
import com.hazelcast.config.XmlConfigBuilder;
import com.hazelcast.core.EntryView;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import com.hazelcast.transaction.TransactionContext;
import com.hazelcast.transaction.TransactionOptions;
import com.hazelcast.transaction.TransactionalMap;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.hazelcast.HazelcastSerializationFilterHelper;
import org.apache.camel.component.hazelcast.HazelcastUtil;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.InMemoryStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.OptimisticLockingAggregationRepository;
import org.apache.camel.spi.RecoverableAggregationRepository;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.DefaultExchangeHolder;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A Hazelcast-based AggregationRepository implementing {@link RecoverableAggregationRepository} and
 * {@link OptimisticLockingAggregationRepository}. Defaults to thread-safe (non-optimistic) locking and recoverable
 * strategy. Hazelcast settings are given to an end-user and can be controlled with repositoryName and
 * persistentRespositoryName, both are {@link com.hazelcast.map.IMap} &lt;String, Exchange&gt;. However
 * HazelcastAggregationRepository can run it's own Hazelcast instance, but obviously no benefits of Hazelcast clustering
 * are gained this way. If the {@link HazelcastAggregationRepository} uses it's own local {@link HazelcastInstance} it
 * will DESTROY this instance on {@link #doStop()}. You should control {@link HazelcastInstance} lifecycle yourself
 * whenever you instantiate {@link HazelcastAggregationRepository} passing a reference to the instance.
 * <p>
 * In thread-safe mode the cluster lock of the key is held only while a group is written, not while the Aggregate EIP
 * reads the group and aggregates, so only one aggregator should update a given correlation key at a time: when two
 * members aggregate the same key, one can overwrite the group that the other just wrote.
 */
@Metadata(label = "bean",
          description = "Aggregation repository that keeps the exchanges being aggregated in a Hazelcast map (IMap), shared"
                        + " by the members of the Hazelcast cluster.",
          annotations = { "interfaceName=org.apache.camel.spi.AggregationRepository" })
@Configurer(metadataOnly = true)
public class HazelcastAggregationRepository extends ServiceSupport
        implements RecoverableAggregationRepository,
        OptimisticLockingAggregationRepository, InMemoryStrategy {

    protected static final String COMPLETED_SUFFIX = "-completed";

    private static final Logger LOG = LoggerFactory.getLogger(HazelcastAggregationRepository.class.getName());

    protected boolean useLocalHzInstance;
    protected IMap<String, DefaultExchangeHolder> cache;
    protected IMap<String, DefaultExchangeHolder> persistedCache;
    @Metadata(description = "Name of the Hazelcast map (IMap) that holds the exchanges being aggregated, by correlation key.",
              required = true)
    protected String mapName;
    @Metadata(description = "The Hazelcast instance to use. When not set, the repository starts its own Hazelcast member,"
                            + " configured from the Hazelcast XML configuration (hazelcast.xml) or the Hazelcast defaults, and"
                            + " shuts it down when it stops.")
    protected HazelcastInstance hazelcastInstance;
    @Metadata(label = "advanced",
              description = "Name of the Hazelcast map that holds the completed exchanges until they are confirmed (used for"
                            + " recovery). Default is the mapName with the suffix -completed.")
    protected String persistenceMapName;
    @Metadata(description = "Whether to use optimistic locking: a group is only updated when no other update changed it since it"
                            + " was read, otherwise the aggregator retries. Set it to the same value as the optimisticLocking"
                            + " option of the Aggregate EIP, as the repository supports only the mode it is set to.")
    protected boolean optimistic;
    @Metadata(description = "Whether the aggregator recovers the completed exchanges whose processing failed or was never"
                            + " confirmed: they are kept in the repository until confirmed, and a background task sends them again.",
              defaultValue = "true")
    protected boolean useRecovery = true;
    @Metadata(description = "Interval in milliseconds between the background scans for completed exchanges to recover. Must be a"
                            + " positive number when useRecovery is enabled.",
              defaultValue = "5000")
    protected long recoveryInterval = 5000;
    @Metadata(description = "Endpoint URI that a recovered exchange is sent to once it has failed maximumRedeliveries recovery"
                            + " attempts; it is then confirmed and not recovered again.")
    protected String deadLetterUri;
    @Metadata(description = "Maximum number of recovery attempts of a completed exchange, after which it is sent to the"
                            + " deadLetterUri. Must be a positive number when deadLetterUri is set; 0 means no limit.",
              defaultValue = "3")
    protected int maximumRedeliveries = 3;
    @Metadata(label = "advanced", security = "insecure:serialization",
              description = "Whether to also store the headers, exchange properties and variables whose values are other"
                            + " Serializable Java objects. By default only values of simple types such as String, numbers, Boolean"
                            + " and Date are stored, and the others are left out.")
    protected boolean allowSerializedHeaders;

    /**
     * The exchange property of the stored group with its version, a new random text for each optimistic write. Two
     * reads of the same group have the same version, whatever the body is. The values cannot be compared themselves: an
     * object that is read and serialized again does not always give the same bytes (such as a {@code HashSet} of
     * objects without {@code hashCode}), and {@link DefaultExchangeHolder} does not have {@code equals}.
     */
    private static final String VERSION = "CamelAggregationRepositoryVersion";

    /**
     * Optimistic locking: the version of the group that each exchange stands for, of the exchanges that
     * {@link #get(CamelContext, String)} returned and {@code add} stored. The keys are exchanges, which do not override
     * {@code equals}, so an entry is found only for the same exchange instance. Weak, so a group that is never updated
     * or removed does not stay.
     */
    private final Map<Exchange, GroupVersion> versions = Collections.synchronizedMap(new WeakHashMap<>());

    public HazelcastAggregationRepository() {
    }

    /**
     * Creates new {@link HazelcastAggregationRepository} that defaults to non-optimistic locking with recoverable
     * behavior and a local Hazelcast instance. Recoverable repository name defaults to {@code repositoryName} +
     * "-compeleted".
     *
     * @param repositoryName {@link IMap} repository name;
     */
    public HazelcastAggregationRepository(final String repositoryName) {
        mapName = repositoryName;
        persistenceMapName = String.format("%s%s", mapName, COMPLETED_SUFFIX);
    }

    /**
     * Creates new {@link HazelcastAggregationRepository} that defaults to non-optimistic locking with recoverable
     * behavior and a local Hazelcast instance.
     *
     * @param repositoryName           {@link IMap} repository name;
     * @param persistentRepositoryName {@link IMap} recoverable repository name;
     */
    public HazelcastAggregationRepository(final String repositoryName, final String persistentRepositoryName) {
        mapName = repositoryName;
        persistenceMapName = persistentRepositoryName;
    }

    /**
     * Creates new {@link HazelcastAggregationRepository} with recoverable behavior and a local Hazelcast instance.
     * Recoverable repository name defaults to {@code repositoryName} + "-compeleted".
     *
     * @param repositoryName {@link IMap} repository name;
     * @param optimistic     whether to use optimistic locking manner.
     */
    public HazelcastAggregationRepository(final String repositoryName, boolean optimistic) {
        this(repositoryName);
        this.optimistic = optimistic;
    }

    /**
     * Creates new {@link HazelcastAggregationRepository} with recoverable behavior and a local Hazelcast instance.
     *
     * @param repositoryName           {@link IMap} repository name;
     * @param persistentRepositoryName {@link IMap} recoverable repository name;
     * @param optimistic               whether to use optimistic locking manner.
     */
    public HazelcastAggregationRepository(final String repositoryName, final String persistentRepositoryName,
                                          boolean optimistic) {
        this(repositoryName, persistentRepositoryName);
        this.optimistic = optimistic;
    }

    /**
     * Creates new {@link HazelcastAggregationRepository} that defaults to non-optimistic locking with recoverable
     * behavior. Recoverable repository name defaults to {@code repositoryName} + "-compeleted".
     *
     * @param repositoryName {@link IMap} repository name;
     * @param hzInstanse     externally configured {@link HazelcastInstance}.
     */
    public HazelcastAggregationRepository(final String repositoryName, HazelcastInstance hzInstanse) {
        this(repositoryName, false);
        this.hazelcastInstance = hzInstanse;
    }

    /**
     * Creates new {@link HazelcastAggregationRepository} that defaults to non-optimistic locking with recoverable
     * behavior.
     *
     * @param repositoryName           {@link IMap} repository name;
     * @param persistentRepositoryName {@link IMap} recoverable repository name;
     * @param hzInstanse               externally configured {@link HazelcastInstance}.
     */
    public HazelcastAggregationRepository(final String repositoryName, final String persistentRepositoryName,
                                          HazelcastInstance hzInstanse) {
        this(repositoryName, persistentRepositoryName, false);
        this.hazelcastInstance = hzInstanse;
    }

    /**
     * Creates new {@link HazelcastAggregationRepository} with recoverable behavior. Recoverable repository name
     * defaults to {@code repositoryName} + "-compeleted".
     *
     * @param repositoryName {@link IMap} repository name;
     * @param optimistic     whether to use optimistic locking manner;
     * @param hzInstance     externally configured {@link HazelcastInstance}.
     */
    public HazelcastAggregationRepository(final String repositoryName, boolean optimistic, HazelcastInstance hzInstance) {
        this(repositoryName, optimistic);
        this.hazelcastInstance = hzInstance;
    }

    /**
     * Creates new {@link HazelcastAggregationRepository} with recoverable behavior.
     *
     * @param repositoryName           {@link IMap} repository name;
     * @param optimistic               whether to use optimistic locking manner;
     * @param persistentRepositoryName {@link IMap} recoverable repository name;
     * @param hzInstance               externally configured {@link HazelcastInstance}.
     */
    public HazelcastAggregationRepository(final String repositoryName, final String persistentRepositoryName,
                                          boolean optimistic, HazelcastInstance hzInstance) {
        this(repositoryName, persistentRepositoryName, optimistic);
        this.hazelcastInstance = hzInstance;
    }

    @Override
    public Exchange add(CamelContext camelContext, String key, Exchange oldExchange, Exchange newExchange)
            throws OptimisticLockingException {
        if (!optimistic) {
            throw new UnsupportedOperationException();
        }
        LOG.trace("Adding an Exchange with ID {} for key {} in an optimistic manner.", newExchange.getExchangeId(), key);
        String version = UUID.randomUUID().toString();
        DefaultExchangeHolder newHolder = marshalVersion(newExchange, version);
        if (oldExchange == null) {
            final DefaultExchangeHolder misbehaviorHolder = cache.putIfAbsent(key, newHolder);
            if (misbehaviorHolder != null) {
                Exchange misbehaviorEx = unmarshallExchange(camelContext, misbehaviorHolder);
                LOG.debug(
                        "Optimistic locking failed for exchange with key {}: IMap#putIfAbsent returned Exchange with ID {}, while it's expected no exchanges to be returned",
                        key, misbehaviorEx != null ? misbehaviorEx.getExchangeId() : "<null>");
                throw new OptimisticLockingException();
            }
        } else {
            if (!replaceGroup(key, oldExchange, newHolder)) {
                LOG.debug(
                        "Optimistic locking failed for exchange with key {}: the stored group is not the one that was read",
                        key);
                throw new OptimisticLockingException();
            }
        }
        versions.put(newExchange, new GroupVersion(key, version));
        LOG.trace("Added an Exchange with ID {} for key {} in optimistic manner.", newExchange.getExchangeId(), key);
        return oldExchange;
    }

    @Override
    public Exchange add(CamelContext camelContext, String key, Exchange exchange) {
        if (optimistic) {
            throw new UnsupportedOperationException();
        }
        LOG.trace("Adding an Exchange with ID {} for key {} in a thread-safe manner.", exchange.getExchangeId(), key);
        // Use IMap-based locking (community edition compatible)
        cache.lock(key);
        try {
            DefaultExchangeHolder newHolder = DefaultExchangeHolder.marshalAggregate(exchange, allowSerializedHeaders);
            DefaultExchangeHolder oldHolder = cache.put(key, newHolder);
            return unmarshallExchange(camelContext, oldHolder);
        } finally {
            LOG.trace("Added an Exchange with ID {} for key {} in a thread-safe manner.", exchange.getExchangeId(), key);
            cache.unlock(key);
        }
    }

    @Override
    public Set<String> scan(CamelContext camelContext) {
        if (useRecovery) {
            LOG.trace("Scanning for exchanges to recover in {} context", camelContext.getName());
            Set<String> scanned = Collections.unmodifiableSet(persistedCache.keySet());
            LOG.trace("Found {} keys for exchanges to recover in {} context", scanned.size(), camelContext.getName());
            return scanned;
        } else {
            LOG.warn(
                    "What for to run recovery scans in {} context while repository {} is running in non-recoverable aggregation repository mode?!",
                    camelContext.getName(), mapName);
            return Collections.emptySet();
        }
    }

    @Override
    public Exchange recover(CamelContext camelContext, String exchangeId) {
        LOG.trace("Recovering an Exchange with ID {}.", exchangeId);
        return useRecovery ? unmarshallExchange(camelContext, persistedCache.get(exchangeId)) : null;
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

    @Override
    public Exchange get(CamelContext camelContext, String key) {
        DefaultExchangeHolder holder = cache.get(key);
        Exchange exchange = unmarshallExchange(camelContext, holder);
        if (optimistic && exchange != null) {
            versions.put(exchange, new GroupVersion(key, versionOf(holder)));
        }
        return exchange;
    }

    /**
     * The version of the group that the exchange stands for, or {@code null} when the exchange is not from this
     * repository.
     */
    private GroupVersion takeVersion(String key, Exchange exchange) {
        GroupVersion version = versions.remove(exchange);
        return version != null && version.key().equals(key) ? version : null;
    }

    private static String versionOf(DefaultExchangeHolder holder) {
        return (String) DefaultExchangeHolder.getProperty(holder, VERSION);
    }

    /**
     * Whether the stored group is still the one with this version. A group of an older Camel release has no version.
     */
    private static boolean isSameGroup(GroupVersion version, DefaultExchangeHolder stored) {
        return stored != null && Objects.equals(version.version(), versionOf(stored));
    }

    /** The version of a group when it was read or written, {@code null} for a group of an older Camel release. */
    private record GroupVersion(String key, String version) {
    }

    /**
     * Creates the value to store for an optimistic write, with its new version.
     */
    private DefaultExchangeHolder marshalVersion(Exchange exchange, String version) {
        DefaultExchangeHolder holder = DefaultExchangeHolder.marshalAggregate(exchange, allowSerializedHeaders);
        DefaultExchangeHolder.addProperty(holder, VERSION, version);
        return holder;
    }

    /**
     * For an exchange that is not from this repository, and so has no known version: the value to compare the whole
     * stored group with.
     */
    private DefaultExchangeHolder marshalToCompare(String key, Exchange exchange) {
        DefaultExchangeHolder stored = cache.get(key);
        return marshalVersion(exchange, stored != null ? versionOf(stored) : null);
    }

    /**
     * The stored group from the member that owns the key. {@code IMap#get} can answer from a near cache, which can
     * still have an older version of the group, also while the key is locked.
     */
    private DefaultExchangeHolder ownerValue(String key) {
        EntryView<String, DefaultExchangeHolder> view = cache.getEntryView(key);
        return view != null ? view.getValue() : null;
    }

    private boolean replaceGroup(String key, Exchange oldExchange, DefaultExchangeHolder newHolder) {
        GroupVersion version = takeVersion(key, oldExchange);
        if (version == null) {
            return cache.replace(key, marshalToCompare(key, oldExchange), newHolder);
        }
        cache.lock(key);
        try {
            if (!isSameGroup(version, ownerValue(key))) {
                return false;
            }
            cache.set(key, newHolder);
            return true;
        } finally {
            cache.unlock(key);
        }
    }

    private boolean removeGroup(String key, Exchange exchange) {
        GroupVersion version = takeVersion(key, exchange);
        if (version == null) {
            return cache.remove(key, marshalToCompare(key, exchange));
        }
        cache.lock(key);
        try {
            if (!isSameGroup(version, ownerValue(key))) {
                return false;
            }
            cache.delete(key);
            return true;
        } finally {
            cache.unlock(key);
        }
    }

    private boolean removeGroup(TransactionalMap<String, DefaultExchangeHolder> map, String key, Exchange exchange) {
        GroupVersion version = takeVersion(key, exchange);
        if (version == null) {
            return map.remove(key, marshalToCompare(key, exchange));
        }
        // locks the key until the end of the transaction
        if (!isSameGroup(version, map.getForUpdate(key))) {
            return false;
        }
        map.delete(key);
        return true;
    }

    /**
     * Checks if the key in question is in the repository.
     *
     * @param key Object - key in question
     */
    public boolean containsKey(Object key) {
        if (cache != null) {
            return cache.containsKey(key);
        } else {
            return false;
        }
    }

    public boolean isAllowSerializedHeaders() {
        return allowSerializedHeaders;
    }

    public void setAllowSerializedHeaders(boolean allowSerializedHeaders) {
        this.allowSerializedHeaders = allowSerializedHeaders;
    }

    public HazelcastInstance getHazelcastInstance() {
        return hazelcastInstance;
    }

    public void setHazelcastInstance(HazelcastInstance hazelcastInstance) {
        this.hazelcastInstance = hazelcastInstance;
    }

    /**
     * Removes the {@code exchange} from the operational storage and moves it into the persistent one if the
     * {@link HazelcastAggregationRepository} runs in recoverable mode. Both operations are applied atomically inside a
     * Hazelcast transaction (ONE_PHASE): when {@code optimistic} is {@code true} and {@code useRecovery} is
     * {@code true}, the entry is only removed when it is still the group that {@link #get(CamelContext, String)} read,
     * so the losing thread's transaction sees the entry already gone or changed, rolls back, and never touches the
     * persistent map. When {@code optimistic} is {@code false} and {@code useRecovery} is {@code true}, the same
     * transactional pattern is used without the conditional check.
     *
     * @param camelContext the current CamelContext
     * @param key          the correlation key
     * @param exchange     the exchange to remove
     */
    @Override
    public void remove(CamelContext camelContext, String key, Exchange exchange) {
        DefaultExchangeHolder holder = DefaultExchangeHolder.marshalAggregate(exchange, allowSerializedHeaders);
        if (optimistic) {
            LOG.trace("Removing an exchange with ID {} for key {} in an optimistic manner.", exchange.getExchangeId(), key);
            if (useRecovery) {
                // Use a Hazelcast transaction to atomically apply the conditional remove and the recovery write.
                // A plain two-step approach (in either order) has two failure modes:
                //   1. put-then-remove (the pre-fix order): the two steps cannot be fenced: a concurrent thread
                //      holds the same exchangeId (it read the same stored entry), so it would delete the winning
                //      thread's recovery entry during its own cleanup on the compare-and-remove failure (CAMEL-26796).
                //   2. remove-then-put: if the JVM stops or persistedCache.put() throws after a successful
                //      cache.remove(), the group is in neither map (CAMEL-26663).
                // The entry is compared and deleted under the lock that the transaction holds on the key: the entry
                // is gone or holds a different value from the loser's perspective, so it is not removed, and the
                // loser never reaches the recovery write.
                TransactionOptions tOpts = new TransactionOptions();
                tOpts.setTransactionType(TransactionOptions.TransactionType.ONE_PHASE);
                TransactionContext tCtx = hazelcastInstance.newTransactionContext(tOpts);
                try {
                    tCtx.beginTransaction();

                    TransactionalMap<String, DefaultExchangeHolder> tCache = tCtx.getMap(cache.getName());
                    TransactionalMap<String, DefaultExchangeHolder> tPersistentCache = tCtx.getMap(persistedCache.getName());

                    if (!removeGroup(tCache, key, exchange)) {
                        tCtx.rollbackTransaction();
                        LOG.debug(
                                "Optimistic locking failed for exchange with key {}: the stored group is not the one that was read",
                                key);
                        throw new OptimisticLockingException();
                    }
                    LOG.trace("Putting an exchange with ID {} for key {} into a recoverable storage in an optimistic manner.",
                            exchange.getExchangeId(), key);
                    // store the given exchange and not the removed entry: when a group is completed by an incoming
                    // exchange, the last aggregated exchange is not added to the repository before it is removed
                    tPersistentCache.put(exchange.getExchangeId(), holder);

                    tCtx.commitTransaction();
                    LOG.trace("Removed an exchange with ID {} for key {} in an optimistic manner.", exchange.getExchangeId(),
                            key);
                    LOG.trace("Put an exchange with ID {} for key {} into a recoverable storage in an optimistic manner.",
                            exchange.getExchangeId(), key);
                } catch (OptimisticLockingException e) {
                    throw e;
                } catch (Exception exception) {
                    tCtx.rollbackTransaction();

                    final String msg = String.format(
                            "Transaction with ID %s was rolled back for optimistic remove operation with a key %s and an Exchange ID %s.",
                            tCtx.getTxnId(), key, exchange.getExchangeId());
                    LOG.warn(msg, exception);
                    throw new RuntimeCamelException(msg, exception);
                }
            } else {
                if (!removeGroup(key, exchange)) {
                    LOG.debug(
                            "Optimistic locking failed for exchange with key {}: the stored group is not the one that was read",
                            key);
                    throw new OptimisticLockingException();
                }
                LOG.trace("Removed an exchange with ID {} for key {} in an optimistic manner.", exchange.getExchangeId(), key);
            }
        } else {
            if (useRecovery) {
                LOG.trace("Removing an exchange with ID {} for key {} in a thread-safe manner.", exchange.getExchangeId(), key);
                // The only considerable case for transaction usage is fault tolerance:
                // the transaction will be rolled back automatically (default timeout is 2 minutes)
                // if no commit occurs during the timeout. So we are still consistent whether local node crashes.
                TransactionOptions tOpts = new TransactionOptions();

                tOpts.setTransactionType(TransactionOptions.TransactionType.ONE_PHASE);
                TransactionContext tCtx = hazelcastInstance.newTransactionContext(tOpts);

                try {
                    tCtx.beginTransaction();

                    TransactionalMap<String, DefaultExchangeHolder> tCache = tCtx.getMap(cache.getName());
                    TransactionalMap<String, DefaultExchangeHolder> tPersistentCache = tCtx.getMap(persistedCache.getName());

                    tCache.remove(key);
                    LOG.trace("Putting an exchange with ID {} for key {} into a recoverable storage in a thread-safe manner.",
                            exchange.getExchangeId(), key);
                    // store the given exchange and not the removed entry: when a group is completed by an incoming
                    // exchange, the last aggregated exchange is not added to the repository before it is removed
                    tPersistentCache.put(exchange.getExchangeId(), holder);

                    tCtx.commitTransaction();
                    LOG.trace("Removed an exchange with ID {} for key {} in a thread-safe manner.", exchange.getExchangeId(),
                            key);
                    LOG.trace("Put an exchange with ID {} for key {} into a recoverable storage in a thread-safe manner.",
                            exchange.getExchangeId(), key);
                } catch (Exception exception) {
                    tCtx.rollbackTransaction();

                    final String msg = String.format(
                            "Transaction with ID %s was rolled back for remove operation with a key %s and an Exchange ID %s.",
                            tCtx.getTxnId(), key, exchange.getExchangeId());
                    LOG.warn(msg, exception);
                    throw new RuntimeCamelException(msg, exception);
                }
            } else {
                cache.remove(key);
            }
        }
    }

    @Override
    public void confirm(CamelContext camelContext, String exchangeId) {
        LOG.trace("Confirming an exchange with ID {}.", exchangeId);
        if (useRecovery) {
            persistedCache.remove(exchangeId);
        }
    }

    @Override
    public Set<String> getKeys() {
        return Collections.unmodifiableSet(cache.keySet());
    }

    /**
     * Whether the aggregates, and the completed exchanges kept for recovery, are kept only in memory, decided when
     * asked as the cluster changes; see {@link HazelcastUtil#isInMemory(HazelcastInstance, String)}.
     */
    @Override
    public boolean isInMemory() {
        return cache != null && HazelcastUtil.isInMemory(hazelcastInstance, mapName)
                && (!useRecovery || HazelcastUtil.isInMemory(hazelcastInstance, persistenceMapName));
    }

    /**
     * @return Persistent repository {@link IMap} name;
     */
    public String getPersistentRepositoryName() {
        return persistenceMapName;
    }

    @Override
    protected void doStart() throws Exception {
        StringHelper.notEmpty(mapName, "repositoryName");
        if (maximumRedeliveries < 0) {
            throw new IllegalArgumentException("Maximum redelivery retries must be zero or a positive integer.");
        }
        if (recoveryInterval < 0) {
            throw new IllegalArgumentException("Recovery interval must be zero or a positive integer.");
        }
        if (persistenceMapName == null) {
            persistenceMapName = String.format("%s%s", mapName, COMPLETED_SUFFIX);
        }
        if (hazelcastInstance == null) {
            useLocalHzInstance = true;
            Config cfg = new XmlConfigBuilder().build();
            cfg.setProperty("hazelcast.version.check.enabled", "false");
            HazelcastSerializationFilterHelper.applyDefault(cfg);
            hazelcastInstance = Hazelcast.newHazelcastInstance(cfg);
        } else {
            ObjectHelper.notNull(hazelcastInstance, "hazelcastInstance");
        }
        cache = hazelcastInstance.getMap(mapName);
        if (useRecovery) {
            persistedCache = hazelcastInstance.getMap(persistenceMapName);
        }
    }

    @Override
    protected void doStop() throws Exception {
        versions.clear();
        if (useLocalHzInstance) {
            hazelcastInstance.getLifecycleService().shutdown();
            hazelcastInstance = null;
        }
    }

    protected Exchange unmarshallExchange(CamelContext camelContext, DefaultExchangeHolder holder) {
        Exchange exchange = null;
        if (holder != null) {
            exchange = new DefaultExchange(camelContext);
            DefaultExchangeHolder.unmarshal(exchange, holder);
            exchange.removeProperty(VERSION);
        }
        return exchange;
    }
}
