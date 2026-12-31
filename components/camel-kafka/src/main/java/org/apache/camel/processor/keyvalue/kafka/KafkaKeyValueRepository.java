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
package org.apache.camel.processor.keyvalue.kafka;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.api.management.ManagedOperation;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.processor.idempotent.kafka.KafkaChangelog;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.KeyValueRepository;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.KeyValueRepositoryHelper;
import org.apache.camel.support.KeyValueRepositoryHelper.ValueType;
import org.apache.camel.support.LRUCacheFactory;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A Kafka topic-based implementation of {@link KeyValueRepository}. Uses a local cache backed by a Kafka topic as a
 * changelog for durable, distributed key-value storage.
 * <p/>
 * Each mutation ({@link #put}, {@link #delete}, {@link #clear}) updates the local cache immediately and broadcasts the
 * change to the Kafka topic. Other instances consuming the same topic will eventually see the update. On startup, the
 * instance consumes the full content of the topic to rebuild the cache to the latest state.
 * <p/>
 * The topic used must be unique per logical repository. TTL is managed locally via expiration timestamps in the cache;
 * expired entries are lazily evicted on access.
 * <p/>
 * <b>Note on TTL and topic growth:</b> TTL expiration is managed locally in the LRU cache. The Kafka topic retains all
 * entries (including expired ones) indefinitely. On restart, expired entries are replayed from the topic and
 * re-populated in the cache with their original expiration timestamps (they will appear as expired immediately). To
 * prevent unbounded topic growth, configure the topic with Kafka's built-in log compaction
 * ({@code cleanup.policy=compact}) and optionally {@code min.compaction.lag.ms} / {@code delete.retention.ms} to
 * control retention. A deleted entry is represented as a record of its key with a {@code DELETE} action byte: it is not
 * a tombstone (its value is not null), so log compaction keeps it as the latest record of that key, in place of the
 * puts of the key before it, which compaction removes. A {@link #clear} is written as a record with the reserved key
 * {@code camel-repository-clear} to every partition of the topic, as a compacted topic rejects a record without a key;
 * that key cannot be used as a key of the repository. Kafka orders records only within a partition, so a clear record
 * removes only the entries of its own partition that were written before it: on a restart the entries written before
 * the clear do not come back, and the entries written after it are not removed by a clear record of another partition
 * that is read back after them. A clear record written by an older version, to one partition only, clears only that
 * partition, so entries of the other partitions that were written before it can come back on a restart until the next
 * clear. An older version applies every clear record to the whole cache, so do not clear while older instances still
 * use the topic.
 *
 * @since 4.23
 */
@Metadata(label = "bean",
          description = "Key-value repository that keeps the entries in a local cache, shared with the other instances"
                        + " through a Kafka topic that each instance reads in full on startup.",
          annotations = { "interfaceName=org.apache.camel.spi.KeyValueRepository" })
@Configurer(metadataOnly = true)
@ManagedResource(description = "Kafka KeyValueRepository")
public class KafkaKeyValueRepository extends ServiceSupport implements KeyValueRepository, CamelContextAware {

    private static final Logger LOG = LoggerFactory.getLogger(KafkaKeyValueRepository.class);

    private static final int DEFAULT_MAXIMUM_CACHE_SIZE = 1000;
    private static final int DEFAULT_POLL_DURATION_MS = 100;

    // Action bytes for the changelog protocol. A put record keeps the type of its value in the action byte, and the value
    // as it is: a String as its UTF-8 text, a byte[] as it is, null as nothing
    private static final byte ACTION_PUT_SERIALIZED = 0; // written by Camel 4.23 and 4.24 with Java serialization
    private static final byte ACTION_DELETE = 1;
    private static final byte ACTION_CLEAR = 2;
    private static final byte ACTION_PUT_TEXT = 3;
    private static final byte ACTION_PUT_BINARY = 4;
    private static final byte ACTION_PUT_NULL = 5;

    // the key of the clear records: a topic with cleanup.policy=compact rejects a record without a key, and a clear
    // record is the latest record of this key in its partition, so compaction keeps it and a restart still clears the
    // entries of that partition that were put before it. The key is reserved: a put of it after a clear would replace
    // the clear record of its partition in a compacted topic, and the entries before the clear would come back on a
    // restart
    private static final String CLEAR_KEY = "camel-repository-clear";
    // 1 byte action + 8 bytes expiresAt
    private static final int PUT_HEADER_LENGTH = 9;

    private CamelContext camelContext;
    private final AtomicLong cacheCounter = new AtomicLong();

    // internal state
    private Map<String, CacheEntry> cache;
    private KafkaChangelog<byte[]> changelog;
    // the offset of the latest clear record applied of each partition: a put record of that partition written before
    // it is of an entry the clear removed, however late it is read
    private final Map<Integer, Long> clearOffsets = new ConcurrentHashMap<>();

    @Metadata(description = "Properties of the Kafka consumer, in place of the bootstrapServers and groupId options; they must"
                            + " include bootstrap.servers.")
    private Properties consumerConfig;
    @Metadata(description = "Properties of the Kafka producer, in place of the bootstrapServers option; they must include"
                            + " bootstrap.servers.")
    private Properties producerConfig;

    @Metadata(description = "Name of the Kafka topic that holds the changes of the repository. Use a different topic for each"
                            + " repository.",
              required = true)
    private String topic;
    @Metadata(description = "The Kafka brokers to connect to, as a comma-separated list of host:port (bootstrap.servers). Not"
                            + " used by the consumer or producer whose properties are set with consumerConfig or producerConfig.",
              required = true)
    private String bootstrapServers;
    @Metadata(description = "The group.id of the Kafka consumer. The consumer reads all the partitions of the topic and does not"
                            + " commit offsets, so every instance reads the whole topic, whatever its group id. Not used when"
                            + " consumerConfig is set.")
    private String groupId;
    @Metadata(description = "Maximum number of entries in the local LRU cache; an entry evicted from the cache reads as absent,"
                            + " although it is still in the topic. Must be greater than 0.",
              defaultValue = "" + DEFAULT_MAXIMUM_CACHE_SIZE)
    private int maxCacheSize = DEFAULT_MAXIMUM_CACHE_SIZE;
    @Metadata(description = "Maximum time in milliseconds that each poll of the Kafka consumer waits for records, both when the"
                            + " topic is read on startup and when the changes of the other instances are read afterwards.",
              defaultValue = "" + DEFAULT_POLL_DURATION_MS)
    private int pollDurationMs = DEFAULT_POLL_DURATION_MS;
    @Metadata(description = "Whether to read the topic only on startup. When disabled, a background thread keeps reading the"
                            + " changes of the other instances while the repository runs.")
    private boolean startupOnly;

    public KafkaKeyValueRepository() {
    }

    public KafkaKeyValueRepository(String topic, String bootstrapServers) {
        this.topic = topic;
        this.bootstrapServers = bootstrapServers;
    }

    public KafkaKeyValueRepository(String topic, Properties consumerConfig, Properties producerConfig) {
        this.topic = topic;
        this.consumerConfig = consumerConfig;
        this.producerConfig = producerConfig;
    }

    // -------------------------------------------------------------------------
    // KeyValueRepository implementation
    // -------------------------------------------------------------------------

    @Override
    @ManagedOperation(description = "Get value by key")
    public Object get(String key) {
        CacheEntry entry = cache.get(key);
        if (entry == null) {
            return null;
        }
        if (entry.isExpired()) {
            cache.remove(key, entry);
            return null;
        }
        return entry.value;
    }

    @Override
    @ManagedOperation(description = "Put a key-value pair with optional TTL")
    public Object put(String key, Object value, Duration ttl) {
        checkKey(key);
        KeyValueRepositoryHelper.valueType(value);
        long expiresAt = toExpiresAt(ttl);
        CacheEntry newEntry = new CacheEntry(value, expiresAt);
        CacheEntry oldEntry = cache.put(key, newEntry);
        Object oldValue = (oldEntry != null && !oldEntry.isExpired()) ? oldEntry.value : null;
        try {
            written(key, newEntry, broadcastPut(key, value, expiresAt));
        } catch (Exception e) {
            // rollback the cache on broadcast failure, unless a clear applied meanwhile removed the old entry
            if (oldEntry != null && !isCleared(oldEntry)) {
                cache.put(key, oldEntry);
            } else {
                cache.remove(key, newEntry);
            }
            throw e;
        }
        return oldValue;
    }

    @Override
    @ManagedOperation(description = "Delete a key")
    public Object delete(String key) {
        checkKey(key);
        CacheEntry oldEntry = cache.remove(key);
        Object oldValue = (oldEntry != null && !oldEntry.isExpired()) ? oldEntry.value : null;
        try {
            broadcastDelete(key);
        } catch (Exception e) {
            // rollback the cache on broadcast failure, unless a clear applied meanwhile removed the old entry
            if (oldEntry != null && !isCleared(oldEntry)) {
                cache.put(key, oldEntry);
            }
            throw e;
        }
        return oldValue;
    }

    @Override
    @ManagedOperation(description = "Check if key exists")
    public boolean contains(String key) {
        CacheEntry entry = cache.get(key);
        if (entry == null) {
            return false;
        }
        if (entry.isExpired()) {
            cache.remove(key, entry);
            return false;
        }
        return true;
    }

    @Override
    public Set<String> keys() {
        evictExpired();
        return cache.entrySet().stream()
                .filter(e -> !e.getValue().isExpired())
                .map(Map.Entry::getKey)
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    @ManagedOperation(description = "Clear all entries")
    public void clear() {
        // Snapshot the cache before clearing so we can rollback when no clear record could be written. This is a
        // shallow copy, which is sufficient for rollback: the value and expiry of an entry do not change
        Map<String, CacheEntry> snapshot = Map.copyOf(cache);
        cache.clear();
        try {
            broadcastClear();
        } catch (KafkaChangelog.SendFailure e) {
            // a clear record that was written has cleared its partition on the other instances and on a restart, so
            // the entries are only restored when none was written; clear again to clear the other partitions
            if (e.written() == 0) {
                // an entry a clear of another instance removed meanwhile is not restored
                snapshot.forEach((key, entry) -> {
                    if (!isCleared(entry)) {
                        cache.putIfAbsent(key, entry);
                    }
                });
            }
            throw e.getCause();
        }
    }

    /**
     * Associates {@code value} with {@code key} only if {@code key} is not already present (or its entry has expired).
     * Returns the existing (non-expired) value if one was already mapped, or {@code null} if the insertion succeeded.
     *
     * <p/>
     * <b>Note on atomicity:</b> The check-then-act sequence is locally atomic with respect to other threads in this JVM
     * (backed by {@link java.util.concurrent.ConcurrentMap#putIfAbsent}), but the subsequent broadcast to Kafka is a
     * separate, non-atomic step. In a multi-instance deployment, two nodes may each observe the key as absent, both
     * insert locally, and both broadcast — resulting in the last broadcast winning in the Kafka topic and propagating
     * to all other instances. This implementation therefore does <em>not</em> provide distributed compare-and-swap
     * (CAS) semantics; it is suitable only for best-effort deduplication within a single JVM or in scenarios where
     * occasional duplicates across instances are acceptable.
     *
     * @param  key   the key to insert
     * @param  value the value to associate
     * @param  ttl   optional time-to-live; {@code null} or zero means no expiration
     * @return       the existing value if already present and not expired, or {@code null} if the entry was inserted
     */
    @Override
    public Object putIfAbsent(String key, Object value, Duration ttl) {
        checkKey(key);
        KeyValueRepositoryHelper.valueType(value);
        long expiresAt = toExpiresAt(ttl);
        CacheEntry newEntry = new CacheEntry(value, expiresAt);
        CacheEntry existing = cache.putIfAbsent(key, newEntry);
        while (existing != null) {
            if (!existing.isExpired()) {
                return existing.value;
            }
            // replace the expired entry, unless another thread or the topic poller changed the key meanwhile: then look
            // again, as null must only be returned when this value was stored
            if (cache.replace(key, existing, newEntry)) {
                break;
            }
            existing = cache.putIfAbsent(key, newEntry);
        }
        try {
            written(key, newEntry, broadcastPut(key, value, expiresAt));
        } catch (Exception e) {
            cache.remove(key, newEntry);
            throw e;
        }
        return null;
    }

    @Override
    @ManagedOperation(description = "The number of entries in the repository")
    public int size() {
        evictExpired();
        return cache.size();
    }

    // -------------------------------------------------------------------------
    // Broadcast methods
    // -------------------------------------------------------------------------

    private RecordMetadata broadcastPut(String key, Object value, long expiresAt) {
        byte[] payload = serializePutAction(value, expiresAt);
        return broadcastToTopic(key, payload);
    }

    private void broadcastDelete(String key) {
        broadcastToTopic(key, new byte[] { ACTION_DELETE });
    }

    /**
     * Writes a clear record to every partition of the topic: Kafka orders records only within a partition, so one clear
     * record could be read back before the entries written before it in another partition, which would come back on a
     * restart, and after the entries written after it in another partition, which it would remove. Every partition is
     * tried, so a failure in one does not leave the others uncleared.
     *
     * @throws KafkaChangelog.SendFailure with the first failure, and how many clear records were written; a failure to
     *                                    read the partitions of the topic is one with no record written, so that
     *                                    {@link #clear} restores the entries
     */
    private void broadcastClear() {
        List<Integer> partitions;
        try {
            ObjectHelper.notNull(changelog, "changelog");
            partitions = changelog.partitions();
        } catch (RuntimeException e) {
            throw new KafkaChangelog.SendFailure(e, 0);
        }
        if (partitions.isEmpty()) {
            // only a producer that reports no partition, as a MockProducer in tests, gets here: a real producer
            // fetches the metadata of the topic, creating it when the broker auto-creates topics, or throws above.
            // One clear record, to the partition the producer picks for the reserved key
            try {
                broadcastToTopic(CLEAR_KEY, new byte[] { ACTION_CLEAR });
            } catch (RuntimeException e) {
                throw new KafkaChangelog.SendFailure(e, 0);
            }
            return;
        }
        LOG.debug("Broadcasting clear to topic {} partitions {}", topic, partitions);
        changelog.sendToEveryPartition(partitions, CLEAR_KEY, new byte[] { ACTION_CLEAR });
    }

    /**
     * Records where the put record of an entry was written, so a clear record removes only the entries of its own
     * partition that were written before it, and removes the entry when a clear of its partition was applied while the
     * put was sent and the put was written before it.
     */
    private void written(String key, CacheEntry entry, RecordMetadata metadata) {
        if (metadata.hasOffset()) {
            entry.partition = metadata.partition();
            entry.offset = metadata.offset();
            if (isCleared(entry.partition, entry.offset)) {
                cache.remove(key, entry);
            }
        }
    }

    /** Whether the entry was written before the latest clear applied of its partition. */
    private boolean isCleared(CacheEntry entry) {
        return entry.offset >= 0 && isCleared(entry.partition, entry.offset);
    }

    /** Whether a record of the partition at the offset was written before the latest clear applied of it. */
    private boolean isCleared(int partition, long offset) {
        Long clearOffset = clearOffsets.get(partition);
        return clearOffset != null && offset < clearOffset;
    }

    private static void checkKey(String key) {
        if (CLEAR_KEY.equals(key)) {
            throw new IllegalArgumentException(
                    "The key " + CLEAR_KEY + " is reserved for the clear record of the repository");
        }
    }

    private RecordMetadata broadcastToTopic(String key, byte[] payload) {
        LOG.debug("Broadcasting to topic {} for key {}", topic, key);
        ObjectHelper.notNull(changelog, "changelog");
        return changelog.send(key, payload);
    }

    // -------------------------------------------------------------------------
    // Serialization
    // -------------------------------------------------------------------------

    /**
     * Serializes a put action: [1 byte action, the type of the value][8 bytes expiresAt][the value as it is]
     */
    private byte[] serializePutAction(Object value, long expiresAt) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bos.write(switch (KeyValueRepositoryHelper.valueType(value)) {
                case TEXT -> ACTION_PUT_TEXT;
                case BINARY -> ACTION_PUT_BINARY;
                case NULL -> ACTION_PUT_NULL;
            });
            // Write expiresAt as 8 bytes big-endian
            ByteBuffer buf = ByteBuffer.allocate(8);
            buf.putLong(expiresAt);
            bos.write(buf.array());
            bos.write(KeyValueRepositoryHelper.toBytes(value));
            return bos.toByteArray();
        } catch (IOException e) {
            throw new RuntimeCamelException("Failed to serialize value for Kafka", e);
        }
    }

    private static Object deserializeValue(ValueType type, byte[] data) {
        return KeyValueRepositoryHelper.fromBytes(type, Arrays.copyOfRange(data, PUT_HEADER_LENGTH, data.length));
    }

    private long deserializeExpiresAt(byte[] data) {
        ByteBuffer buf = ByteBuffer.wrap(data, 1, 8);
        return buf.getLong();
    }

    // -------------------------------------------------------------------------
    // Cache management
    // -------------------------------------------------------------------------

    private void addToCache(ConsumerRecord<String, byte[]> record) {
        cacheCounter.incrementAndGet();
        byte[] data = record.value();
        if (data == null || data.length == 0) {
            return;
        }
        byte action = data[0];
        String key = record.key();
        ValueType type = switch (action) {
            case ACTION_PUT_TEXT -> ValueType.TEXT;
            case ACTION_PUT_BINARY -> ValueType.BINARY;
            case ACTION_PUT_NULL -> ValueType.NULL;
            default -> null;
        };
        if (CLEAR_KEY.equals(key) && action != ACTION_CLEAR) {
            // the reserved key of the clear record is never an entry of the cache
            LOG.warn("Put or delete record of the reserved key:{} on topic:{}, partition:{}, offset:{}. Ignoring.",
                    key, record.topic(), record.partition(), record.offset());
            return;
        }
        if (key == null && (type != null || action == ACTION_PUT_SERIALIZED || action == ACTION_DELETE)) {
            // the repository never writes such a record (the cache refuses a null key first); applied, it would fail
            // the start, or the rest of the poll
            LOG.warn("Put or delete record without a key on topic:{}, partition:{}, offset:{}. Ignoring.",
                    record.topic(), record.partition(), record.offset());
            return;
        }
        if (action == ACTION_PUT_SERIALIZED) {
            // the value of the key is this one, which cannot be read: the key is absent, rather than keeping an older value
            LOG.warn("Removing key:{} from the cache, as the put record on topic:{}, partition:{}, offset:{} has a value stored"
                     + " with Java serialization by an older Camel version. Clear the topic, or use a new one.",
                    key, record.topic(), record.partition(), record.offset());
            cache.remove(key);
        } else if (type != null) {
            if (data.length < PUT_HEADER_LENGTH) {
                LOG.warn("Malformed put record on topic:{}, partition:{}, offset:{}. Ignoring.",
                        record.topic(), record.partition(), record.offset());
                return;
            }
            if (isCleared(record.partition(), record.offset())) {
                // written before the clear of its partition, and read after it: the clear removed this entry
                LOG.debug("Skipping put of key:{} written before the clear of partition:{}", key, record.partition());
                return;
            }
            long expiresAt = deserializeExpiresAt(data);
            LOG.debug("Adding to cache key:{}", key);
            CacheEntry entry = new CacheEntry(deserializeValue(type, data), expiresAt);
            entry.partition = record.partition();
            entry.offset = record.offset();
            cache.put(key, entry);
        } else if (action == ACTION_DELETE) {
            LOG.debug("Removing from cache key:{}", key);
            cache.remove(key);
        } else if (action == ACTION_CLEAR) {
            applyClear(record.partition(), record.offset());
        } else {
            LOG.warn("Unknown action byte:{} on topic:{}, partition:{}, offset:{}. Ignoring.",
                    action, record.topic(), record.partition(), record.offset());
        }
    }

    /**
     * Applies a clear record: it removes the entries of its own partition that were written before it, and no others,
     * as Kafka orders records only within a partition. An entry written after the clear, or in another partition,
     * stays, however the records of the partitions are read back.
     */
    private void applyClear(int partition, long offset) {
        LOG.debug("Clearing the entries of partition:{} written before offset:{}", partition, offset);
        clearOffsets.merge(partition, offset, Math::max);
        // remove through the cache: the entry set of the default cache (SimpleLRUCache) is a copy that cannot remove
        for (Map.Entry<String, CacheEntry> entry : cache.entrySet()) {
            CacheEntry value = entry.getValue();
            if (value.partition == partition && value.offset >= 0 && value.offset < offset) {
                cache.remove(entry.getKey(), value);
            }
        }
    }

    private static long toExpiresAt(Duration ttl) {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            return 0;
        }
        return System.currentTimeMillis() + ttl.toMillis();
    }

    private void evictExpired() {
        // remove through the cache: the entry set of the default cache (SimpleLRUCache) is a copy that cannot remove. Only
        // the expired entry is removed, as the key may have been put again meanwhile
        for (Map.Entry<String, CacheEntry> entry : cache.entrySet()) {
            CacheEntry value = entry.getValue();
            if (value.isExpired()) {
                cache.remove(entry.getKey(), value);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Lifecycle
    // -------------------------------------------------------------------------

    @Override
    protected void doStart() throws Exception {
        ObjectHelper.notNull(camelContext, "camelContext");
        StringHelper.notEmpty(topic, "topic");

        // The local cache is an LRU map: when the number of live keys exceeds maxCacheSize,
        // the least-recently-used entries are silently evicted from memory. get() and contains()
        // will report evicted keys as absent even though the value is still in the Kafka topic.
        // This matches the trade-off used by KafkaIdempotentRepository. Increase maxCacheSize
        // if you need a larger working set to be visible locally.
        this.cache = LRUCacheFactory.newLRUCache(maxCacheSize);
        clearOffsets.clear();

        consumerConfig = KafkaChangelog.consumerConfig(consumerConfig, bootstrapServers, groupId);
        producerConfig = KafkaChangelog.producerConfig(producerConfig, bootstrapServers);
        changelog = new KafkaChangelog<>(
                "KafkaKeyValueRepository", topic, consumerConfig, producerConfig, ByteArrayDeserializer.class,
                ByteArraySerializer.class, pollDurationMs,
                startupOnly, this::addToCache);
        changelog.start(camelContext, this);
    }

    @Override
    protected void doStop() throws Exception {
        if (changelog != null) {
            changelog.stop();
        }
        LOG.debug("Stopped KafkaKeyValueRepository. Cache counter: {}", cacheCounter.get());
    }

    // -------------------------------------------------------------------------
    // CacheEntry
    // -------------------------------------------------------------------------

    private static final class CacheEntry {
        final Object value;
        final long expiresAt;
        // the partition and offset of the put record that put this entry in the cache, so a clear record removes only
        // the entries of its own partition that were written before it. Both are -1 while the put of this instance is
        // sent, and when its offset is not known
        volatile int partition = -1;
        volatile long offset = -1;

        CacheEntry(Object value, long expiresAt) {
            this.value = value;
            this.expiresAt = expiresAt;
        }

        boolean isExpired() {
            return expiresAt > 0 && System.currentTimeMillis() >= expiresAt;
        }
    }

    // -------------------------------------------------------------------------
    // CamelContextAware
    // -------------------------------------------------------------------------

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    @Override
    public CamelContext getCamelContext() {
        return this.camelContext;
    }

    // -------------------------------------------------------------------------
    // Getters & Setters
    // -------------------------------------------------------------------------

    public String getTopic() {
        return topic;
    }

    /**
     * Name of the Kafka topic that holds the changes of the repository. Use a different topic for each repository.
     */
    public void setTopic(String topic) {
        this.topic = topic;
    }

    public String getBootstrapServers() {
        return bootstrapServers;
    }

    /**
     * The Kafka brokers to connect to, as a comma-separated list of host:port (bootstrap.servers). Not used by the
     * consumer or producer whose properties are set with consumerConfig or producerConfig.
     */
    public void setBootstrapServers(String bootstrapServers) {
        this.bootstrapServers = bootstrapServers;
    }

    public boolean isStartupOnly() {
        return startupOnly;
    }

    /**
     * Whether to read the topic only on startup. When disabled, a background thread keeps reading the changes of the
     * other instances while the repository runs.
     */
    public void setStartupOnly(boolean startupOnly) {
        this.startupOnly = startupOnly;
    }

    public Properties getProducerConfig() {
        return producerConfig;
    }

    /**
     * Properties of the Kafka producer, in place of the bootstrapServers option; they must include bootstrap.servers.
     */
    public void setProducerConfig(Properties producerConfig) {
        this.producerConfig = producerConfig;
    }

    public Properties getConsumerConfig() {
        return consumerConfig;
    }

    /**
     * Properties of the Kafka consumer, in place of the bootstrapServers and groupId options; they must include
     * bootstrap.servers.
     */
    public void setConsumerConfig(Properties consumerConfig) {
        this.consumerConfig = consumerConfig;
    }

    public int getMaxCacheSize() {
        return maxCacheSize;
    }

    /**
     * Maximum number of entries in the local LRU cache; an entry evicted from the cache reads as absent, although it is
     * still in the topic. Must be greater than 0.
     */
    public void setMaxCacheSize(int maxCacheSize) {
        if (maxCacheSize <= 0) {
            throw new IllegalArgumentException("maxCacheSize must be greater than 0, was: " + maxCacheSize);
        }
        this.maxCacheSize = maxCacheSize;
    }

    public int getPollDurationMs() {
        return pollDurationMs;
    }

    /**
     * Maximum time in milliseconds that each poll of the Kafka consumer waits for records, both when the topic is read
     * on startup and when the changes of the other instances are read afterwards.
     */
    public void setPollDurationMs(int pollDurationMs) {
        this.pollDurationMs = pollDurationMs;
    }

    public String getGroupId() {
        return groupId;
    }

    /**
     * The group.id of the Kafka consumer. The consumer reads all the partitions of the topic and does not commit
     * offsets, so every instance reads the whole topic, whatever its group id. Not used when consumerConfig is set.
     */
    public void setGroupId(String groupId) {
        this.groupId = groupId;
    }

    @ManagedOperation(description = "Number of sync events received from the kafka topic")
    public long getCacheCounter() {
        return cacheCounter.get();
    }

    @ManagedOperation(description = "Number of elements currently in the cache")
    public long getCacheSize() {
        return cache != null ? cache.size() : 0;
    }
}
