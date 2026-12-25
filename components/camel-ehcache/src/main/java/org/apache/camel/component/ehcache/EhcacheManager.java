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
package org.apache.camel.component.ehcache;

import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.ReferenceCount;
import org.ehcache.Cache;
import org.ehcache.CacheManager;
import org.ehcache.config.CacheConfiguration;
import org.ehcache.config.ResourcePools;
import org.ehcache.config.ResourceType;
import org.ehcache.config.builders.CacheConfigurationBuilder;
import org.ehcache.config.builders.ResourcePoolsBuilder;
import org.ehcache.spi.service.ServiceConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class EhcacheManager extends ServiceSupport {
    private static final Logger LOGGER = LoggerFactory.getLogger(EhcacheManager.class);

    private final EhcacheConfiguration configuration;
    private final CacheManager cacheManager;
    private final ReferenceCount refCount;
    // the reference count changes together with the start and stop of the manager, so that the last two users that
    // stop at the same time do not both (or neither) see the count reach 0, and a user that starts while the last one
    // closes the cache manager waits for the close (then opens it again) rather than taking the closing one
    private final Lock refLock = new ReentrantLock();

    public EhcacheManager(CacheManager cacheManager, boolean managed, EhcacheConfiguration configuration) {
        this.cacheManager = ObjectHelper.notNull(cacheManager, "cacheManager");
        this.configuration = configuration;
        this.refCount = ReferenceCount.on(
                managed ? cacheManager::init : () -> {
                },
                () -> {
                    if (managed) {
                        cacheManager.close();
                    }
                });
    }

    /**
     * Takes a reference on the manager, which starts it when nothing used it.
     */
    protected void incRef() {
        refLock.lock();
        try {
            if (refCount.get() == 0) {
                ServiceHelper.startService(this);
            }
            refCount.retain();
        } finally {
            refLock.unlock();
        }
    }

    /**
     * Releases a reference on the manager: the user that releases the last one closes the caches and stops the manager.
     *
     * @return the reference count after the release
     */
    protected long decRef() {
        refLock.lock();
        try {
            refCount.release();
            long count = refCount.get();
            if (count == 0) {
                ServiceHelper.stopService(this);
            }
            return count;
        } finally {
            refLock.unlock();
        }
    }

    /**
     * Shuts the manager down, when nothing uses it.
     */
    void shutdownIfUnused() {
        refLock.lock();
        try {
            if (refCount.get() == 0) {
                ServiceHelper.stopAndShutdownService(this);
            }
        } finally {
            refLock.unlock();
        }
    }

    public <K, V> Cache<K, V> getCache(String name, Class<K> keyType, Class<V> valueType) throws Exception {
        return getCache(name, keyType, valueType, configuration);
    }

    @SuppressWarnings("unchecked")
    <K, V> Cache<K, V> getCache(String name, Class<K> keyType, Class<V> valueType, EhcacheConfiguration endpointConfiguration)
            throws Exception {
        EhcacheConfiguration effectiveConfig = endpointConfiguration != null ? endpointConfiguration : configuration;
        CacheConfiguration<K, V> cacheConfiguration = null;
        if (effectiveConfig != null) {
            if (effectiveConfig.hasConfiguration(name)) {
                LOGGER.debug("Using custom cache configuration for cache {}", name);
                cacheConfiguration = CacheConfiguration.class.cast(effectiveConfig.getConfigurations().get(name));
            } else if (effectiveConfig.hasConfiguration()) {
                LOGGER.debug("Using global cache configuration for cache {}", name);
                cacheConfiguration = CacheConfiguration.class.cast(effectiveConfig.getConfiguration());
            }
        }
        // without a configuration, the types of a cache that the cache manager already has (such as from an XML
        // configuration), as such a cache can only be looked up with its own types
        CacheConfiguration<?, ?> typesConfiguration = cacheConfiguration;
        if (typesConfiguration == null && (keyType == null || valueType == null)) {
            typesConfiguration = cacheManager.getRuntimeConfiguration().getCacheConfigurations().get(name);
        }
        if (keyType == null) {
            keyType = typesConfiguration != null ? (Class<K>) typesConfiguration.getKeyType() : (Class<K>) Object.class;
        }
        if (valueType == null) {
            valueType = typesConfiguration != null ? (Class<V>) typesConfiguration.getValueType() : (Class<V>) Object.class;
        }
        Cache<K, V> cache = cacheManager.getCache(name, keyType, valueType);
        if (cache == null && effectiveConfig != null && effectiveConfig.isCreateCacheIfNotExist()) {
            if (cacheConfiguration != null) {
                if (keyType != cacheConfiguration.getKeyType() || valueType != cacheConfiguration.getValueType()) {
                    LOGGER.info("Mismatch keyType / valueType configuration for cache {}", name);
                    CacheConfigurationBuilder builder = CacheConfigurationBuilder
                            .newCacheConfigurationBuilder(keyType, valueType, cacheConfiguration.getResourcePools())
                            .withClassLoader(cacheConfiguration.getClassLoader())
                            .withEvictionAdvisor(cacheConfiguration.getEvictionAdvisor())
                            .withExpiry(cacheConfiguration.getExpiryPolicy());
                    for (ServiceConfiguration<?, ?> serviceConfig : cacheConfiguration.getServiceConfigurations()) {
                        builder = builder.withService(serviceConfig);
                    }
                    cacheConfiguration = builder.build();
                }
                cache = createCacheOrGetExisting(name, cacheConfiguration, keyType, valueType);
            } else {
                // If a cache configuration is not provided, create a managed cache with default configuration
                // so that event listeners work correctly (UserManagedCache lacks event executor services)
                LOGGER.debug("Creating a managed cache for {} with default configuration as no configuration has been found",
                        name);
                cache = createCacheOrGetExisting(name,
                        CacheConfigurationBuilder.newCacheConfigurationBuilder(
                                keyType, valueType, ResourcePoolsBuilder.heap(Long.MAX_VALUE)).build(),
                        keyType, valueType);
            }
        }

        if (cache == null) {
            throw new RuntimeCamelException("Unable to retrieve the cache " + name + " from cache manager " + cacheManager);
        }

        return cache;
    }

    /**
     * Creates a cache with the given configuration, or returns the existing one if another thread raced to create it
     * first. Ehcache throws {@link IllegalArgumentException} when two callers create the same cache concurrently; this
     * method catches that and falls back to {@link CacheManager#getCache}.
     */
    private <K, V> Cache<K, V> createCacheOrGetExisting(
            String name, CacheConfiguration<K, V> cacheConfiguration, Class<K> keyType, Class<V> valueType) {
        try {
            return cacheManager.createCache(name, cacheConfiguration);
        } catch (IllegalArgumentException e) {
            // another thread created the cache between our getCache() and createCache() calls
            LOGGER.debug("Cache {} was created concurrently; reusing the existing one", name);
            Cache<K, V> existing = cacheManager.getCache(name, keyType, valueType);
            if (existing == null) {
                throw e;
            }
            return existing;
        }
    }

    /**
     * Whether the cache keeps its entries only in memory, so they are lost when the application stops. This is read
     * from the resource pools of the cache: the heap, the off-heap and a disk tier that is not persistent lose the
     * entries; a persistent disk tier, or a tier of another kind such as a clustered one, keeps them. False when the
     * cache is not known yet, as the repository is not started.
     */
    public static boolean isInMemory(Cache<?, ?> cache) {
        if (cache == null) {
            return false;
        }
        ResourcePools pools = cache.getRuntimeConfiguration().getResourcePools();
        for (ResourceType<?> type : pools.getResourceTypeSet()) {
            boolean memory = type == ResourceType.Core.HEAP || type == ResourceType.Core.OFFHEAP
                    || (type == ResourceType.Core.DISK && !pools.getPoolForResource(type).isPersistent());
            if (!memory) {
                return false;
            }
        }
        return true;
    }

    CacheManager getCacheManager() {
        return this.cacheManager;
    }

    // read only: incRef and decRef change the count, under the lock
    ReferenceCount getReferenceCount() {
        return refCount;
    }
}
