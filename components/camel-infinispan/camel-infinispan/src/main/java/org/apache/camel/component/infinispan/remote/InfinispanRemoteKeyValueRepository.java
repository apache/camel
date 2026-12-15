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
package org.apache.camel.component.infinispan.remote;

import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedOperation;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.KeyValueRepository;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.KeyValueRepositoryHelper;
import org.apache.camel.support.KeyValueRepositoryHelper.ValueType;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.function.Suppliers;
import org.infinispan.client.hotrod.Flag;
import org.infinispan.client.hotrod.MetadataValue;
import org.infinispan.client.hotrod.RemoteCache;
import org.infinispan.client.hotrod.RemoteCacheManager;
import org.jspecify.annotations.Nullable;

import static org.apache.camel.component.infinispan.remote.InfinispanRemoteUtil.getCacheWithFlags;

/**
 * A {@link KeyValueRepository} implementation backed by a remote Infinispan server via the HotRod client protocol.
 * <p/>
 * TTL is mapped from {@link Duration} to Infinispan's native lifespan via
 * {@code BasicCache.put(key, value, lifespan, TimeUnit.MILLISECONDS)}. The cache is configured with
 * {@link Flag#FORCE_RETURN_VALUE} to ensure that {@code put} and {@code remove} operations return previous values as
 * required by the {@link KeyValueRepository} contract.
 * <p/>
 * A {@code String} or {@code byte[]} value is stored as it is in the cache, which the Hot Rod client marshals as a
 * ProtoStream primitive (not Java serialization, and no schema to register), so the cache keeps the type of the value
 * and other clients read the text as text. A {@code null} value, which Infinispan does not accept, is stored as
 * {@link Boolean#FALSE}, a type no other value can have.
 *
 * @since 4.23
 */
@Metadata(label = "bean",
          description = "Key-value repository that stores the entries in a cache of a remote Infinispan server (Hot Rod"
                        + " client), with a time to live per entry handled by Infinispan.",
          annotations = { "interfaceName=org.apache.camel.spi.KeyValueRepository" })
@Configurer(metadataOnly = true)
@ManagedResource(description = "Infinispan Remote based key-value repository")
public class InfinispanRemoteKeyValueRepository extends ServiceSupport implements KeyValueRepository, CamelContextAware {

    // Infinispan does not accept null values
    private static final Boolean NULL_VALUE = Boolean.FALSE;

    private CamelContext camelContext;
    private Supplier<RemoteCache<String, Object>> cache;
    private InfinispanRemoteManager manager;

    @Metadata(description = "Name of the Infinispan cache that holds the entries.", required = true)
    private String cacheName;
    @Metadata(description = "The connection to the Infinispan server (Hot Rod client): the hosts and credentials, an existing"
                            + " RemoteCacheManager (cacheContainer) or a client Configuration (cacheContainerConfiguration).")
    private InfinispanRemoteConfiguration configuration;

    public InfinispanRemoteKeyValueRepository() {
    }

    /**
     * Creates a new Infinispan remote key-value repository for the given cache name.
     *
     * @param cacheName the name of the Infinispan cache to use
     */
    public InfinispanRemoteKeyValueRepository(String cacheName) {
        this.cacheName = cacheName;
    }

    @Override
    @ManagedOperation(description = "Get value by key")
    public @Nullable Object get(String key) {
        return fromStored(cache.get().get(key));
    }

    @Override
    @ManagedOperation(description = "Put a key-value pair with optional TTL")
    public @Nullable Object put(String key, Object value, Duration ttl) {
        Object stored = toStored(value);
        Object previous;
        if (hasPositiveTtl(ttl)) {
            previous = cache.get().put(key, stored, ttl.toMillis(), TimeUnit.MILLISECONDS);
        } else {
            previous = cache.get().put(key, stored);
        }
        return fromStored(previous);
    }

    @Override
    @ManagedOperation(description = "Delete a key")
    public @Nullable Object delete(String key) {
        return fromStored(cache.get().remove(key));
    }

    @Override
    @ManagedOperation(description = "Check if key exists")
    public boolean contains(String key) {
        return cache.get().containsKey(key);
    }

    @Override
    public Set<String> keys() {
        return cache.get().keySet();
    }

    @Override
    @ManagedOperation(description = "Clear all entries")
    public void clear() {
        cache.get().clear();
    }

    @Override
    public @Nullable Object putIfAbsent(String key, Object value, Duration ttl) {
        Object stored = toStored(value);
        Object existing;
        if (hasPositiveTtl(ttl)) {
            existing = cache.get().putIfAbsent(key, stored, ttl.toMillis(), TimeUnit.MILLISECONDS);
        } else {
            existing = cache.get().putIfAbsent(key, stored);
        }
        return fromStored(existing);
    }

    /**
     * Atomically replaces the value for the given key using Infinispan's version-based optimistic locking.
     * <p/>
     * This method uses {@code getWithMetadata} to read the current value and its version, compares it with the expected
     * value (a {@code byte[]} by its content), and then calls {@code replaceWithVersion} to perform an atomic swap
     * guarded by the entry version.
     */
    @Override
    public boolean replace(String key, Object expectedOldValue, Object newValue, Duration ttl) {
        Object newStored = toStored(newValue);
        MetadataValue<Object> metadata = cache.get().getWithMetadata(key);
        if (metadata == null || !Objects.deepEquals(fromStored(metadata.getValue()), expectedOldValue)) {
            return false;
        }
        if (hasPositiveTtl(ttl)) {
            return cache.get().replaceWithVersion(key, newStored, metadata.getVersion(),
                    ttl.toMillis(), TimeUnit.MILLISECONDS, -1, TimeUnit.MILLISECONDS);
        }
        return cache.get().replaceWithVersion(key, newStored, metadata.getVersion());
    }

    /**
     * Atomically removes the entry for the given key using Infinispan's version-based optimistic locking.
     * <p/>
     * Similar to {@link #replace}, this uses {@code getWithMetadata} and {@code removeWithVersion}.
     */
    @Override
    public boolean delete(String key, Object expectedValue) {
        MetadataValue<Object> metadata = cache.get().getWithMetadata(key);
        if (metadata == null || !Objects.deepEquals(fromStored(metadata.getValue()), expectedValue)) {
            return false;
        }
        return cache.get().removeWithVersion(key, metadata.getVersion());
    }

    @Override
    @ManagedOperation(description = "The number of entries in the repository")
    public int size() {
        return cache.get().size();
    }

    // ---- Configuration accessors ----

    @ManagedAttribute(description = "The cache name")
    public String getCacheName() {
        return cacheName;
    }

    public void setCacheName(String cacheName) {
        this.cacheName = cacheName;
    }

    public InfinispanRemoteConfiguration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(InfinispanRemoteConfiguration configuration) {
        this.configuration = configuration;
    }

    public RemoteCacheManager getCacheContainer() {
        return configuration != null ? configuration.getCacheContainer() : null;
    }

    public void setCacheContainer(RemoteCacheManager cacheContainer) {
        if (this.configuration == null) {
            this.configuration = new InfinispanRemoteConfiguration();
        }
        this.configuration.setCacheContainer(cacheContainer);
    }

    public InfinispanRemoteManager getManager() {
        return manager;
    }

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    // ---- Lifecycle ----

    @Override
    protected void doStart() throws Exception {
        ObjectHelper.notNull(cacheName, "cacheName", this);

        if (this.configuration == null) {
            this.configuration = new InfinispanRemoteConfiguration();
        }
        this.configuration.setEmbeddingStoreEnabled(false);

        this.manager = new InfinispanRemoteManager(camelContext, configuration);
        this.cache = Suppliers.memorize(
                () -> getCacheWithFlags(manager, cacheName, Flag.FORCE_RETURN_VALUE));
        ServiceHelper.startService(manager);
    }

    @Override
    protected void doStop() throws Exception {
        ServiceHelper.stopAndShutdownService(manager);
    }

    // ---- Internal ----

    private static boolean hasPositiveTtl(Duration ttl) {
        return ttl != null && !ttl.isZero() && !ttl.isNegative();
    }

    private static Object toStored(Object value) {
        return KeyValueRepositoryHelper.valueType(value) == ValueType.NULL ? NULL_VALUE : value;
    }

    private static Object fromStored(Object stored) {
        Object value = NULL_VALUE.equals(stored) ? null : stored;
        if (!KeyValueRepositoryHelper.isStorable(value)) {
            // written by another client: the repository only stores a String, a byte[] or the null marker
            throw new IllegalStateException(
                    "The repository holds a value of type " + value.getClass().getName()
                                            + ", which it does not store: only a String or byte[] is supported");
        }
        return value;
    }
}
