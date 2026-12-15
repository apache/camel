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
package org.apache.camel.component.redis;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedOperation;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.KeyValueRepository;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.KeyValueRepositoryHelper;
import org.apache.camel.support.KeyValueRepositoryHelper.ValueType;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.StringHelper;
import org.jspecify.annotations.Nullable;
import org.redisson.Redisson;
import org.redisson.api.RKeys;
import org.redisson.api.RScript.Mode;
import org.redisson.api.RScript.ReturnType;
import org.redisson.api.RedissonClient;
import org.redisson.api.options.KeysScanOptions;
import org.redisson.client.codec.ByteArrayCodec;
import org.redisson.config.Config;

/**
 * A {@link KeyValueRepository} implementation backed by Redis using the Redisson client.
 * <p/>
 * Keys are namespaced under a configurable prefix ({@link #keyPrefix}) to avoid collisions with other data in the same
 * Redis instance. Each entry is a Redis hash with two fields: {@code v}, the value as it is (a {@code String} as its
 * UTF-8 text, a {@code byte[]} as it is, never with Java serialization), and {@code t}, the type of the value
 * ({@code TEXT}, {@code BINARY} or {@code NULL}), so that it is read back with the type it was stored with. Read the
 * value of an entry with {@code redis-cli HGET <keyPrefix><key> v}.
 * <p/>
 * TTL is mapped to Redis native key expiry. Every write to an entry is a Lua script, so that it is atomic with the
 * expiry it sets: {@link #putIfAbsent}, {@link #replace} and {@link #delete(String, Object)} are compare-and-set
 * operations run by Redis.
 *
 * @since 4.23
 */
@Metadata(label = "bean",
          description = "Key-value repository that stores each entry as a Redis key (Redisson client), with a time to live"
                        + " per entry handled by Redis.",
          annotations = { "interfaceName=org.apache.camel.spi.KeyValueRepository" })
@Configurer(metadataOnly = true)
@ManagedResource(description = "Redis based key-value repository")
public class RedisKeyValueRepository extends ServiceSupport implements KeyValueRepository {

    // KEYS[1] the key; the hash fields of an entry: v the value, t its type. A key of the Redis string type holds a
    // value of Camel 4.23 or 4.24 (Java serialization): get and putIfAbsent fail with an error that says so, put and delete
    // replace it, and a compare-and-set does not match it
    private static final String LEGACY = "local legacy = redis.call('TYPE', KEYS[1]).ok == 'string' ";
    private static final String FAIL_ON_LEGACY
            = LEGACY
              + "if legacy then return redis.error_reply('The entry ' .. KEYS[1] .. ' holds a value written by Camel 4.23"
              + " or 4.24 (a Redis string): delete the keys of the repository as described in the Camel 4.25 upgrade"
              + " guide') end ";
    private static final String GET_SCRIPT
            = FAIL_ON_LEGACY
              + "return redis.call('HMGET', KEYS[1], 'v', 't')";
    // ARGV: value, type, ttl in ms (0 for none); returns the previous value and type
    private static final String PUT_SCRIPT
            = LEGACY
              + "if legacy then redis.call('DEL', KEYS[1]) end "
              + "local old = redis.call('HMGET', KEYS[1], 'v', 't') "
              + "redis.call('HSET', KEYS[1], 'v', ARGV[1], 't', ARGV[2]) "
              + "if tonumber(ARGV[3]) > 0 then redis.call('PEXPIRE', KEYS[1], ARGV[3]) "
              + "else redis.call('PERSIST', KEYS[1]) end "
              + "return old";
    // ARGV: value, type, ttl in ms (0 for none); returns the existing value and type, or nothing when it was stored
    private static final String PUT_IF_ABSENT_SCRIPT
            = FAIL_ON_LEGACY
              + "if redis.call('EXISTS', KEYS[1]) == 1 then return redis.call('HMGET', KEYS[1], 'v', 't') end "
              + "redis.call('HSET', KEYS[1], 'v', ARGV[1], 't', ARGV[2]) "
              + "if tonumber(ARGV[3]) > 0 then redis.call('PEXPIRE', KEYS[1], ARGV[3]) end "
              + "return {}";
    // returns the removed value and type
    private static final String DELETE_SCRIPT
            = LEGACY
              + "if legacy then redis.call('DEL', KEYS[1]) return {} end "
              + "local old = redis.call('HMGET', KEYS[1], 'v', 't') "
              + "redis.call('DEL', KEYS[1]) "
              + "return old";
    // ARGV: expected value, expected type, new value, new type, ttl in ms (0 for none)
    private static final String REPLACE_SCRIPT
            = LEGACY
              + "if legacy then return 0 end "
              + "local cur = redis.call('HMGET', KEYS[1], 'v', 't') "
              + "if cur[1] ~= ARGV[1] or cur[2] ~= ARGV[2] then return 0 end "
              + "redis.call('HSET', KEYS[1], 'v', ARGV[3], 't', ARGV[4]) "
              + "if tonumber(ARGV[5]) > 0 then redis.call('PEXPIRE', KEYS[1], ARGV[5]) "
              + "else redis.call('PERSIST', KEYS[1]) end "
              + "return 1";
    // ARGV: expected value, expected type
    private static final String DELETE_IF_SCRIPT
            = LEGACY
              + "if legacy then return 0 end "
              + "local cur = redis.call('HMGET', KEYS[1], 'v', 't') "
              + "if cur[1] ~= ARGV[1] or cur[2] ~= ARGV[2] then return 0 end "
              + "redis.call('DEL', KEYS[1]) "
              + "return 1";

    private boolean shutdownRedisson;

    @Metadata(label = "advanced",
              description = "An existing Redisson client to connect to Redis with. When set, the endpoint option is not used.")
    private RedissonClient redisson;
    @Metadata(description = "Address of a single Redis server, as host:port (the repository adds the redis:// scheme). Not used"
                            + " when redisson is set.",
              required = true)
    private String endpoint;
    @Metadata(description = "Key prefix used to namespace entries in Redis", defaultValue = "camel-kvr:")
    private String keyPrefix = "camel-kvr:";

    public RedisKeyValueRepository() {
    }

    /**
     * Creates a new Redis key-value repository connecting to the given endpoint.
     *
     * @param endpoint the Redis server address in {@code host:port} format
     */
    public RedisKeyValueRepository(String endpoint) {
        this.endpoint = endpoint;
    }

    /**
     * Creates a new Redis key-value repository connecting to the given endpoint with a custom key prefix.
     *
     * @param endpoint  the Redis server address in {@code host:port} format
     * @param keyPrefix the prefix to prepend to all keys stored in Redis
     */
    public RedisKeyValueRepository(String endpoint, String keyPrefix) {
        this.endpoint = endpoint;
        this.keyPrefix = keyPrefix;
    }

    @Override
    @ManagedOperation(description = "Get value by key")
    public @Nullable Object get(String key) {
        return toValue(key, eval(key, GET_SCRIPT, ReturnType.LIST));
    }

    @Override
    @ManagedOperation(description = "Put a key-value pair with optional TTL")
    public @Nullable Object put(String key, Object value, Duration ttl) {
        ValueType type = KeyValueRepositoryHelper.valueType(value);
        return toValue(key, eval(key, PUT_SCRIPT, ReturnType.LIST,
                KeyValueRepositoryHelper.toBytes(value), typeBytes(type), ttlBytes(ttl)));
    }

    @Override
    @ManagedOperation(description = "Delete a key")
    public @Nullable Object delete(String key) {
        return toValue(key, eval(key, DELETE_SCRIPT, ReturnType.LIST));
    }

    @Override
    @ManagedOperation(description = "Check if key exists")
    public boolean contains(String key) {
        return redisson.getKeys().countExists(toRedisKey(key)) > 0;
    }

    @Override
    public Set<String> keys() {
        RKeys rKeys = redisson.getKeys();
        int prefixLen = keyPrefix.length();
        return rKeys.getKeysStream(KeysScanOptions.defaults().pattern(toRedisKey("*")))
                .map(k -> k.substring(prefixLen))
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    @ManagedOperation(description = "Clear all entries")
    public void clear() {
        RKeys rKeys = redisson.getKeys();
        String pattern = toRedisKey("*");
        rKeys.deleteByPattern(pattern);
    }

    @Override
    public @Nullable Object putIfAbsent(String key, Object value, Duration ttl) {
        ValueType type = KeyValueRepositoryHelper.valueType(value);
        return toValue(key, eval(key, PUT_IF_ABSENT_SCRIPT, ReturnType.LIST,
                KeyValueRepositoryHelper.toBytes(value), typeBytes(type), ttlBytes(ttl)));
    }

    /**
     * Atomically replaces the value for a key if the current value and its type match the expected ones: a
     * {@code byte[]} is compared by its content, and a {@code String} never equals a {@code byte[]}. The new expiry is
     * set in the same step.
     */
    @Override
    public boolean replace(String key, Object expectedOldValue, Object newValue, Duration ttl) {
        ValueType newType = KeyValueRepositoryHelper.valueType(newValue);
        ValueType expectedType = expectedTypeOf(expectedOldValue);
        if (expectedType == null) {
            return false;
        }
        Boolean replaced = eval(key, REPLACE_SCRIPT, ReturnType.BOOLEAN,
                KeyValueRepositoryHelper.toBytes(expectedOldValue), typeBytes(expectedType),
                KeyValueRepositoryHelper.toBytes(newValue), typeBytes(newType), ttlBytes(ttl));
        return Boolean.TRUE.equals(replaced);
    }

    /**
     * Atomically removes the entry for a key if the current value and its type match the expected ones, compared as
     * {@link #replace(String, Object, Object, Duration)} does.
     */
    @Override
    public boolean delete(String key, Object expectedValue) {
        ValueType expectedType = expectedTypeOf(expectedValue);
        if (expectedType == null) {
            return false;
        }
        Boolean deleted = eval(key, DELETE_IF_SCRIPT, ReturnType.BOOLEAN,
                KeyValueRepositoryHelper.toBytes(expectedValue), typeBytes(expectedType));
        return Boolean.TRUE.equals(deleted);
    }

    @Override
    @ManagedOperation(description = "The number of entries in the repository")
    public int size() {
        RKeys rKeys = redisson.getKeys();
        String[] matchedKeys = rKeys.getKeysStream(KeysScanOptions.defaults().pattern(toRedisKey("*")))
                .toArray(String[]::new);
        if (matchedKeys.length == 0) {
            return 0;
        }
        return (int) rKeys.countExists(matchedKeys);
    }

    // ---- Configuration accessors ----

    public String getEndpoint() {
        return endpoint;
    }

    public void setEndpoint(String endpoint) {
        this.endpoint = endpoint;
    }

    @ManagedAttribute(description = "Key prefix used for namespacing")
    public String getKeyPrefix() {
        return keyPrefix;
    }

    public void setKeyPrefix(String keyPrefix) {
        this.keyPrefix = keyPrefix;
    }

    public RedissonClient getRedisson() {
        return redisson;
    }

    public void setRedisson(RedissonClient redisson) {
        this.redisson = redisson;
    }

    // ---- Lifecycle ----

    @Override
    protected void doInit() throws Exception {
        if (redisson == null) {
            StringHelper.notEmpty(endpoint, "endpoint");
        }
    }

    @Override
    protected void doStart() throws Exception {
        if (redisson == null) {
            Config config = new Config();
            config.useSingleServer().setAddress(String.format("redis://%s", endpoint));
            redisson = Redisson.create(config);
            shutdownRedisson = true;
        }
    }

    @Override
    protected void doStop() throws Exception {
        if (redisson != null && shutdownRedisson) {
            redisson.shutdown();
            redisson = null;
        }
    }

    // ---- Internal ----

    private static boolean hasPositiveTtl(Duration ttl) {
        return ttl != null && !ttl.isZero() && !ttl.isNegative();
    }

    private String toRedisKey(String key) {
        return keyPrefix + key;
    }

    private <R> R eval(String key, String script, ReturnType returnType, Object... values) {
        String redisKey = toRedisKey(key);
        return redisson.getScript(ByteArrayCodec.INSTANCE)
                .eval(redisKey, Mode.READ_WRITE, script, returnType, List.of(redisKey), values);
    }

    // the value of the fields v and t that a script returns, or null when the entry does not exist
    private static Object toValue(String key, List<Object> fields) {
        if (fields == null || fields.size() < 2 || fields.get(0) == null && fields.get(1) == null) {
            return null;
        }
        byte[] type = (byte[]) fields.get(1);
        ValueType valueType = KeyValueRepositoryHelper.valueTypeOf(
                type != null ? new String(type, StandardCharsets.UTF_8) : null, key);
        return KeyValueRepositoryHelper.fromBytes(valueType, (byte[]) fields.get(0));
    }

    // the type of an expected value, or null when no stored value can equal it (it is of another type)
    private static ValueType expectedTypeOf(Object value) {
        return KeyValueRepositoryHelper.isStorable(value) ? KeyValueRepositoryHelper.valueType(value) : null;
    }

    private static byte[] typeBytes(ValueType type) {
        return type.name().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] ttlBytes(Duration ttl) {
        return Long.toString(hasPositiveTtl(ttl) ? ttl.toMillis() : 0).getBytes(StandardCharsets.UTF_8);
    }
}
