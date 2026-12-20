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
package org.apache.camel.component.ehcache.processor.idempotent;

import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedOperation;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.component.ehcache.EhcacheManager;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.IdempotentRepository;
import org.apache.camel.spi.InMemoryStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.ehcache.Cache;
import org.ehcache.CacheManager;

@Metadata(label = "bean",
          description = "Idempotent repository that uses EHCache cache to store message ids.",
          annotations = { "interfaceName=org.apache.camel.spi.IdempotentRepository" })
@Configurer(metadataOnly = true)
@ManagedResource(description = "EHCache based message id repository")
public class EhcacheIdempotentRepository extends ServiceSupport implements IdempotentRepository, InMemoryStrategy {

    @Metadata(description = "Name of the Ehcache cache that holds the message ids. The cache must be configured in the"
                            + " CacheManager, with String keys and Boolean values.",
              defaultValue = "EhcacheIdempotentRepository")
    private String cacheName;
    private Cache<String, Boolean> cache;
    @Metadata(description = "The Ehcache CacheManager in which the cache is configured.", required = true)
    private CacheManager cacheManager;
    private EhcacheManager ehcacheManager;

    /**
     * Creates a new Ehcache idempotent repository. A {@link CacheManager} must be set before starting.
     */
    public EhcacheIdempotentRepository() {
        this.cacheName = EhcacheIdempotentRepository.class.getSimpleName();
    }

    public EhcacheIdempotentRepository(CacheManager cacheManager) {
        this(cacheManager, EhcacheIdempotentRepository.class.getSimpleName());
    }

    public EhcacheIdempotentRepository(CacheManager cacheManager, String repositoryName) {
        this.cacheName = repositoryName;
        this.cacheManager = cacheManager;
    }

    public CacheManager getCacheManager() {
        return cacheManager;
    }

    public void setCacheManager(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    public void setCacheName(String cacheName) {
        this.cacheName = cacheName;
    }

    @ManagedAttribute(description = "The processor name")
    public String getCacheName() {
        return cacheName;
    }

    @Override
    @ManagedAttribute(description = "Whether the keys are kept only in memory (lost when the application stops)")
    public boolean isInMemory() {
        return EhcacheManager.isInMemory(cache);
    }

    @Override
    @ManagedOperation(description = "Adds the key to the store")
    public boolean add(String key) {
        return cache.putIfAbsent(key, false) == null;
    }

    @Override
    public boolean confirm(String key) {
        return cache.replace(key, false, true);
    }

    @Override
    @ManagedOperation(description = "Does the store contain the given key")
    public boolean contains(String key) {
        return this.cache.containsKey(key);
    }

    @Override
    @ManagedOperation(description = "Remove the key from the store")
    public boolean remove(String key) {
        cache.remove(key);
        return true;
    }

    @Override
    @ManagedOperation(description = "Clear the store")
    public void clear() {
        cache.clear();
    }

    @Override
    protected void doStart() throws Exception {
        ObjectHelper.notNull(cacheManager, "cacheManager", this);
        ehcacheManager = new EhcacheManager(cacheManager, false, null);
        ehcacheManager.start();
        cache = ehcacheManager.getCache(cacheName, String.class, Boolean.class);
    }

    @Override
    protected void doStop() throws Exception {
        if (ehcacheManager != null) {
            ehcacheManager.stop();
            ehcacheManager = null;
        }
    }
}
