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
package org.apache.camel.component.caffeine;

import com.github.benmanes.caffeine.cache.CacheLoader;
import com.github.benmanes.caffeine.cache.RemovalListener;
import com.github.benmanes.caffeine.cache.stats.StatsCounter;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

@UriParams
public class CaffeineConfiguration implements Cloneable {
    @UriParam(defaultValue = "true",
              description = "Whether the component creates the cache when the registry has no cache bean with the cache"
                            + " name. The component keeps the caches it creates by name, so the endpoints with the same"
                            + " cache name share one cache, which the options of the first of these endpoints to start"
                            + " configure. The cache options (evictionType, maximumSize and the others) only apply to a"
                            + " cache that the component creates. When false and the registry has no such bean, the"
                            + " endpoint fails to start.")
    private boolean createCacheIfNotExist = true;
    @UriParam(enums = "GET,GET_ALL,PUT,PUT_ALL,INVALIDATE,INVALIDATE_ALL,CLEANUP,AS_MAP",
              description = "The action to perform when the message has no CamelCaffeineAction header. When neither"
                            + " sets an action, the exchange fails.")
    private String action;
    @UriParam(description = "The key of the entry for the GET, PUT and INVALIDATE actions when the message has no"
                            + " CamelCaffeineKey header. When neither sets a key, these actions fail.")
    private String key;
    @UriParam(label = "advanced",
              description = "The fully qualified class name of the type that the PUT action converts the message body"
                            + " to before it stores it as the value. When not set, the body is stored as it is. Not used"
                            + " when the CamelCaffeineValue header gives the value.")
    private String valueType;
    @UriParam(description = "The minimum total size of the internal data structures of the cache (Caffeine"
                            + " initialCapacity). A large enough estimate avoids resizing later, but a too large value"
                            + " wastes memory. Only used when evictionType is SIZE_BASED; when not set, Caffeine uses its"
                            + " default.")
    private Integer initialCapacity;
    @UriParam(description = "The maximum number of entries the cache may contain (Caffeine maximumSize). As the size"
                            + " grows close to the maximum, Caffeine evicts the entries that are less likely to be used"
                            + " again, and it may evict an entry before the limit is exceeded or exceed it for a short"
                            + " time while evicting. With 0, Caffeine evicts each entry right after it is stored. Only"
                            + " used when evictionType is SIZE_BASED; when not set, the size of the cache has no limit.")
    private Integer maximumSize;
    @UriParam(defaultValue = "SIZE_BASED", enums = "SIZE_BASED,TIME_BASED",
              description = "Which options configure the eviction of the cache: SIZE_BASED uses initialCapacity and"
                            + " maximumSize, and TIME_BASED uses expireAfterAccessTime and expireAfterWriteTime. The"
                            + " options of the other type are ignored.")
    private EvictionType evictionType = EvictionType.SIZE_BASED;
    @UriParam(defaultValue = "300",
              description = "The time in seconds after the last read or write of an entry, or its creation, after which"
                            + " Caffeine removes the entry from the cache (Caffeine expireAfterAccess). With 0, entries"
                            + " expire right away. Only used when evictionType is TIME_BASED, together with"
                            + " expireAfterWriteTime: an entry expires at the first of the two times.")
    private int expireAfterAccessTime = 300;
    @UriParam(defaultValue = "300",
              description = "The time in seconds after the creation of an entry, or the last replacement of its value,"
                            + " after which Caffeine removes the entry from the cache (Caffeine expireAfterWrite). With"
                            + " 0, entries expire right away. Only used when evictionType is TIME_BASED, together with"
                            + " expireAfterAccessTime: an entry expires at the first of the two times.")
    private int expireAfterWriteTime = 300;
    @UriParam(label = "advanced",
              description = "A Caffeine RemovalListener that the cache notifies each time an entry is removed, whether"
                            + " it was invalidated, replaced, evicted or expired. Caffeine calls it asynchronously after"
                            + " the removal, and only logs the exceptions it throws.")
    private RemovalListener removalListener;
    @UriParam(label = "advanced",
              description = "Whether the cache records statistics (Caffeine recordStats), such as the hit and miss"
                            + " counts that Cache.stats() returns. Recording them costs some performance on each cache"
                            + " operation.")
    private boolean statsEnabled;
    @UriParam(label = "advanced",
              description = "A Caffeine StatsCounter that records the statistics of the cache instead of the default"
                            + " counter of Caffeine. Only used when statsEnabled is true.")
    private StatsCounter statsCounter;
    @UriParam(label = "advanced",
              description = "The Caffeine CacheLoader that loads the value of a key that is not in the cache, for the"
                            + " GET and GET_ALL actions. Only used by caffeine-loadcache, which needs it to create the"
                            + " cache.")
    private CacheLoader cacheLoader;

    public CaffeineConfiguration() {
    }

    public boolean isCreateCacheIfNotExist() {
        return createCacheIfNotExist;
    }

    /**
     * Whether the component creates the cache when the registry has no cache bean with the cache name. The component
     * keeps the caches it creates by name, so the endpoints with the same cache name share one cache, which the options
     * of the first of these endpoints to start configure. The cache options (evictionType, maximumSize and the others)
     * only apply to a cache that the component creates. When false and the registry has no such bean, the endpoint
     * fails to start.
     */
    public void setCreateCacheIfNotExist(boolean createCacheIfNotExist) {
        this.createCacheIfNotExist = createCacheIfNotExist;
    }

    public String getAction() {
        return action;
    }

    /**
     * The action to perform when the message has no CamelCaffeineAction header. When neither sets an action, the
     * exchange fails.
     */
    public void setAction(String action) {
        this.action = action;
    }

    public String getKey() {
        return key;
    }

    /**
     * The key of the entry for the GET, PUT and INVALIDATE actions when the message has no CamelCaffeineKey header.
     * When neither sets a key, these actions fail.
     */
    public void setKey(String key) {
        this.key = key;
    }

    public String getValueType() {
        return valueType;
    }

    /**
     * The fully qualified class name of the type that the PUT action converts the message body to before it stores it
     * as the value. When not set, the body is stored as it is. Not used when the CamelCaffeineValue header gives the
     * value.
     */
    public void setValueType(String valueType) {
        this.valueType = valueType;
    }

    public CacheLoader getCacheLoader() {
        return cacheLoader;
    }

    /**
     * The Caffeine CacheLoader that loads the value of a key that is not in the cache, for the GET and GET_ALL actions.
     * Only used by caffeine-loadcache, which needs it to create the cache.
     */
    public void setCacheLoader(CacheLoader cacheLoader) {
        this.cacheLoader = cacheLoader;
    }

    public boolean isStatsEnabled() {
        return statsEnabled;
    }

    /**
     * Whether the cache records statistics (Caffeine recordStats), such as the hit and miss counts that Cache.stats()
     * returns. Recording them costs some performance on each cache operation.
     */
    public void setStatsEnabled(boolean statsEnabled) {
        this.statsEnabled = statsEnabled;
    }

    public Integer getInitialCapacity() {
        return initialCapacity;
    }

    /**
     * The minimum total size of the internal data structures of the cache (Caffeine initialCapacity). A large enough
     * estimate avoids resizing later, but a too large value wastes memory. Only used when evictionType is SIZE_BASED;
     * when not set, Caffeine uses its default.
     */
    public void setInitialCapacity(int initialCapacity) {
        this.initialCapacity = initialCapacity;
    }

    public Integer getMaximumSize() {
        return maximumSize;
    }

    /**
     * The maximum number of entries the cache may contain (Caffeine maximumSize). As the size grows close to the
     * maximum, Caffeine evicts the entries that are less likely to be used again, and it may evict an entry before the
     * limit is exceeded or exceed it for a short time while evicting. With 0, Caffeine evicts each entry right after it
     * is stored. Only used when evictionType is SIZE_BASED; when not set, the size of the cache has no limit.
     */
    public void setMaximumSize(Integer maximumSize) {
        this.maximumSize = maximumSize;
    }

    public EvictionType getEvictionType() {
        return evictionType;
    }

    /**
     * Which options configure the eviction of the cache: SIZE_BASED uses initialCapacity and maximumSize, and
     * TIME_BASED uses expireAfterAccessTime and expireAfterWriteTime. The options of the other type are ignored.
     */
    public void setEvictionType(EvictionType evictionType) {
        this.evictionType = evictionType;
    }

    public int getExpireAfterAccessTime() {
        return expireAfterAccessTime;
    }

    /**
     * The time in seconds after the last read or write of an entry, or its creation, after which Caffeine removes the
     * entry from the cache (Caffeine expireAfterAccess). With 0, entries expire right away. Only used when evictionType
     * is TIME_BASED, together with expireAfterWriteTime: an entry expires at the first of the two times.
     */
    public void setExpireAfterAccessTime(int expireAfterAccessTime) {
        this.expireAfterAccessTime = expireAfterAccessTime;
    }

    public int getExpireAfterWriteTime() {
        return expireAfterWriteTime;
    }

    /**
     * The time in seconds after the creation of an entry, or the last replacement of its value, after which Caffeine
     * removes the entry from the cache (Caffeine expireAfterWrite). With 0, entries expire right away. Only used when
     * evictionType is TIME_BASED, together with expireAfterAccessTime: an entry expires at the first of the two times.
     */
    public void setExpireAfterWriteTime(int expireAfterWriteTime) {
        this.expireAfterWriteTime = expireAfterWriteTime;
    }

    public RemovalListener getRemovalListener() {
        return removalListener;
    }

    /**
     * A Caffeine RemovalListener that the cache notifies each time an entry is removed, whether it was invalidated,
     * replaced, evicted or expired. Caffeine calls it asynchronously after the removal, and only logs the exceptions it
     * throws.
     */
    public void setRemovalListener(RemovalListener removalListener) {
        this.removalListener = removalListener;
    }

    public StatsCounter getStatsCounter() {
        return statsCounter;
    }

    /**
     * A Caffeine StatsCounter that records the statistics of the cache instead of the default counter of Caffeine. Only
     * used when statsEnabled is true.
     */
    public void setStatsCounter(StatsCounter statsCounter) {
        this.statsCounter = statsCounter;
    }

    // ****************************
    // Cloneable
    // ****************************
    public CaffeineConfiguration copy() {
        try {
            return (CaffeineConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
