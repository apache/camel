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
package org.apache.camel.component.jcache;

import java.util.LinkedList;
import java.util.List;
import java.util.Properties;

import javax.cache.configuration.Configuration;
import javax.cache.configuration.Factory;
import javax.cache.event.CacheEntryEventFilter;
import javax.cache.expiry.ExpiryPolicy;
import javax.cache.integration.CacheLoader;
import javax.cache.integration.CacheWriter;

import org.apache.camel.CamelContext;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.support.EndpointHelper;

@UriParams
public class JCacheConfiguration {

    @UriParam(label = "common", description = "The JCache CachingProvider to use: the fully qualified class name of a "
                                              + "javax.cache.spi.CachingProvider, or one of the short names hazelcast, ehcache, caffeine "
                                              + "and infinispan-embedded. When not set, the provider named by the "
                                              + "javax.cache.spi.CachingProvider system property is used, or else the only CachingProvider "
                                              + "on the classpath (it fails when there is none or more than one).")
    private String cachingProvider;
    @UriParam(label = "advanced",
              description = "The JCache Configuration to create the cache with, when it does not exist yet (see "
                            + "createCacheIfNotExists). When set, the options cacheLoaderFactory, cacheWriterFactory, "
                            + "expiryPolicyFactory, readThrough, writeThrough, storeByValue, statisticsEnabled and "
                            + "managementEnabled are not used.")
    private Configuration cacheConfiguration;
    @UriParam(description = "The provider specific Properties that the CachingProvider gets when it creates the "
                            + "CacheManager. The provider creates one CacheManager per configurationUri and reuses it, so "
                            + "only the properties of the first use count.")
    private Properties cacheConfigurationProperties;
    @UriParam(description = "The implementation specific URI of the CacheManager to get from the CachingProvider, such "
                            + "as the location of a configuration file of the provider. Property placeholders are "
                            + "resolved. When not set, the default URI of the provider is used.")
    private String configurationUri;
    @UriParam(label = "advanced",
              description = "The Factory of the CacheLoader that loads an entry that is not in the cache, in "
                            + "read-through mode (see readThrough). Applies only when the endpoint creates the cache (see "
                            + "createCacheIfNotExists) and cacheConfiguration is not set.")
    private Factory<CacheLoader> cacheLoaderFactory;
    @UriParam(label = "advanced",
              description = "The Factory of the CacheWriter that the cache passes its puts and removals to, in "
                            + "write-through mode (see writeThrough). Applies only when the endpoint creates the cache "
                            + "(see createCacheIfNotExists) and cacheConfiguration is not set.")
    private Factory<CacheWriter> cacheWriterFactory;
    @UriParam(label = "advanced",
              description = "The Factory of the ExpiryPolicy that decides when the entries of the cache expire. When "
                            + "not set, the entries never expire (EternalExpiryPolicy). Applies only when the endpoint "
                            + "creates the cache (see createCacheIfNotExists) and cacheConfiguration is not set.")
    private Factory<ExpiryPolicy> expiryPolicyFactory;
    @UriParam(description = "Whether the cache is in read-through mode: a get of a key that is not in the cache loads "
                            + "its value with the CacheLoader of cacheLoaderFactory. Applies only when the endpoint "
                            + "creates the cache (see createCacheIfNotExists) and cacheConfiguration is not set.")
    private boolean readThrough;
    @UriParam(description = "Whether the cache is in write-through mode: a put or removal of an entry also calls the "
                            + "CacheWriter of cacheWriterFactory. Applies only when the endpoint creates the cache (see "
                            + "createCacheIfNotExists) and cacheConfiguration is not set.")
    private boolean writeThrough;
    @UriParam(defaultValue = "true",
              description = "Whether the cache stores a copy of each key and value (store-by-value, usually serialized) "
                            + "instead of a reference to the objects (store-by-reference). Store-by-reference is an "
                            + "optional JCache feature that not every provider supports. Applies only when the endpoint "
                            + "creates the cache (see createCacheIfNotExists) and cacheConfiguration is not set.")
    private boolean storeByValue = true;
    @UriParam(description = "Whether the cache collects statistics, which the provider exposes as a "
                            + "CacheStatisticsMXBean in JMX (javax.cache:type=CacheStatistics). Applies only when the "
                            + "endpoint creates the cache (see createCacheIfNotExists) and cacheConfiguration is not set.")
    private boolean statisticsEnabled;
    @UriParam(description = "Whether management is enabled for the cache, which registers its CacheMXBean in JMX "
                            + "(javax.cache:type=CacheConfiguration). Applies only when the endpoint creates the cache "
                            + "(see createCacheIfNotExists) and cacheConfiguration is not set.")
    private boolean managementEnabled;
    @UriParam(label = "consumer", enums = "CREATED,UPDATED,REMOVED,EXPIRED", multiEnum = true,
              description = "The cache entry event types that the consumer does not receive, separated by commas. Not "
                            + "used when eventFilters is set.")
    private String filteredEvents;
    @UriParam(label = "consumer,advanced",
              description = "The CacheEntryEventFilter instances that decide which cache entry events the consumer "
                            + "receives: an event is received only when every filter accepts it. Given as references to "
                            + "beans in the registry, separated by commas (such as #myFilter), or a bean that is a List "
                            + "of filters. Takes precedence over filteredEvents.")
    private List<CacheEntryEventFilter> eventFilters;
    @UriParam(label = "consumer",
              description = "Whether the cache entry listener of the consumer requires the old value: the provider then "
                            + "gives the previous value of the entry with UPDATED, REMOVED and EXPIRED events, and the "
                            + "consumer puts it in the CamelJCacheOldValue header. When false, the provider may still "
                            + "give it.")
    private boolean oldValueRequired;
    @UriParam(label = "consumer",
              description = "Whether the cache entry listener of the consumer is synchronous: the cache operation that "
                            + "caused an event does not return until the consumer has routed the event. When false, the "
                            + "provider delivers the events asynchronously.")
    private boolean synchronous;
    @UriParam(label = "producer",
              description = "The default cache operation of the producer: PUT, PUTALL, PUTIFABSENT, GET, GETALL, "
                            + "GETANDREMOVE, GETANDREPLACE, GETANDPUT, REPLACE, REMOVE, REMOVEALL, INVOKE or CLEAR (case "
                            + "insensitive). The CamelJCacheAction header takes precedence. A message fails when neither "
                            + "sets an operation.")
    private String action;
    @UriParam(label = "advanced", defaultValue = "true",
              description = "Whether to create the cache when the CacheManager has no cache of this name (and cannot "
                            + "create it from the configuration of the provider): with cacheConfiguration when set, else "
                            + "with the cache options of the endpoint. When false and the cache does not exist, the "
                            + "producer or consumer fails to start.")
    private boolean createCacheIfNotExists = true;
    @UriParam(label = "advanced",
              description = "Not used: the component does not read this option, so it has no effect. The caching "
                            + "provider is chosen by cachingProvider.")
    @Metadata(deprecationNote = "The option has no effect: the caching provider is chosen by cachingProvider.")
    @Deprecated(since = "4.25")
    private boolean lookupProviders;

    private CamelContext camelContext;
    private String cacheName;

    public JCacheConfiguration() {
        this(null, null);
    }

    public JCacheConfiguration(String cacheName) {
        this(null, cacheName);
    }

    public JCacheConfiguration(CamelContext camelContext, String cacheName) {
        this.camelContext = camelContext;
        this.cacheName = cacheName;
    }

    public CamelContext getCamelContext() {
        return this.camelContext;
    }

    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    public String getCacheName() {
        return this.cacheName;
    }

    public void setCacheName(String cacheName) {
        this.cacheName = cacheName;
    }

    public ClassLoader getApplicationContextClassLoader() {
        return this.camelContext != null
                ? this.camelContext.getApplicationContextClassLoader()
                : null;
    }

    public String getCachingProvider() {
        return cachingProvider;
    }

    /**
     * The JCache CachingProvider to use: the fully qualified class name of a javax.cache.spi.CachingProvider, or one of
     * the short names hazelcast, ehcache, caffeine and infinispan-embedded. When not set, the provider named by the
     * javax.cache.spi.CachingProvider system property is used, or else the only CachingProvider on the classpath (it
     * fails when there is none or more than one).
     */
    public void setCachingProvider(String cachingProvider) {
        this.cachingProvider = cachingProvider;
    }

    public Configuration getCacheConfiguration() {
        return cacheConfiguration;
    }

    /**
     * The JCache Configuration to create the cache with, when it does not exist yet (see createCacheIfNotExists). When
     * set, the options cacheLoaderFactory, cacheWriterFactory, expiryPolicyFactory, readThrough, writeThrough,
     * storeByValue, statisticsEnabled and managementEnabled are not used.
     */
    public void setCacheConfiguration(Configuration cacheConfiguration) {
        this.cacheConfiguration = cacheConfiguration;
    }

    public Properties getCacheConfigurationProperties() {
        return cacheConfigurationProperties;
    }

    /**
     * The provider specific Properties that the CachingProvider gets when it creates the CacheManager. The provider
     * creates one CacheManager per configurationUri and reuses it, so only the properties of the first use count.
     */
    public void setCacheConfigurationProperties(Properties cacheConfigurationProperties) {
        this.cacheConfigurationProperties = cacheConfigurationProperties;
    }

    public String getConfigurationUri() {
        return configurationUri;
    }

    /**
     * The implementation specific URI of the CacheManager to get from the CachingProvider, such as the location of a
     * configuration file of the provider. Property placeholders are resolved. When not set, the default URI of the
     * provider is used.
     */
    public void setConfigurationUri(String configurationUri) {
        this.configurationUri = configurationUri;
    }

    public Factory<CacheLoader> getCacheLoaderFactory() {
        return cacheLoaderFactory;
    }

    /**
     * The Factory of the CacheLoader that loads an entry that is not in the cache, in read-through mode (see
     * readThrough). Applies only when the endpoint creates the cache (see createCacheIfNotExists) and
     * cacheConfiguration is not set.
     */
    public void setCacheLoaderFactory(Factory<CacheLoader> cacheLoaderFactory) {
        this.cacheLoaderFactory = cacheLoaderFactory;
    }

    public Factory<CacheWriter> getCacheWriterFactory() {
        return cacheWriterFactory;
    }

    /**
     * The Factory of the CacheWriter that the cache passes its puts and removals to, in write-through mode (see
     * writeThrough). Applies only when the endpoint creates the cache (see createCacheIfNotExists) and
     * cacheConfiguration is not set.
     */
    public void setCacheWriterFactory(Factory<CacheWriter> cacheWriterFactory) {
        this.cacheWriterFactory = cacheWriterFactory;
    }

    public Factory<ExpiryPolicy> getExpiryPolicyFactory() {
        return expiryPolicyFactory;
    }

    /**
     * The Factory of the ExpiryPolicy that decides when the entries of the cache expire. When not set, the entries
     * never expire (EternalExpiryPolicy). Applies only when the endpoint creates the cache (see createCacheIfNotExists)
     * and cacheConfiguration is not set.
     */
    public void setExpiryPolicyFactory(Factory<ExpiryPolicy> expiryPolicyFactory) {
        this.expiryPolicyFactory = expiryPolicyFactory;
    }

    public boolean isReadThrough() {
        return readThrough;
    }

    /**
     * Whether the cache is in read-through mode: a get of a key that is not in the cache loads its value with the
     * CacheLoader of cacheLoaderFactory. Applies only when the endpoint creates the cache (see createCacheIfNotExists)
     * and cacheConfiguration is not set.
     */
    public void setReadThrough(boolean readThrough) {
        this.readThrough = readThrough;
    }

    public boolean isWriteThrough() {
        return writeThrough;
    }

    /**
     * Whether the cache is in write-through mode: a put or removal of an entry also calls the CacheWriter of
     * cacheWriterFactory. Applies only when the endpoint creates the cache (see createCacheIfNotExists) and
     * cacheConfiguration is not set.
     */
    public void setWriteThrough(boolean writeThrough) {
        this.writeThrough = writeThrough;
    }

    public boolean isStoreByValue() {
        return storeByValue;
    }

    /**
     * Whether the cache stores a copy of each key and value (store-by-value, usually serialized) instead of a reference
     * to the objects (store-by-reference). Store-by-reference is an optional JCache feature that not every provider
     * supports. Applies only when the endpoint creates the cache (see createCacheIfNotExists) and cacheConfiguration is
     * not set.
     */
    public void setStoreByValue(boolean storeByValue) {
        this.storeByValue = storeByValue;
    }

    public boolean isStatisticsEnabled() {
        return statisticsEnabled;
    }

    /**
     * Whether the cache collects statistics, which the provider exposes as a CacheStatisticsMXBean in JMX
     * (javax.cache:type=CacheStatistics). Applies only when the endpoint creates the cache (see createCacheIfNotExists)
     * and cacheConfiguration is not set.
     */
    public void setStatisticsEnabled(boolean statisticsEnabled) {
        this.statisticsEnabled = statisticsEnabled;
    }

    public boolean isManagementEnabled() {
        return managementEnabled;
    }

    /**
     * Whether management is enabled for the cache, which registers its CacheMXBean in JMX
     * (javax.cache:type=CacheConfiguration). Applies only when the endpoint creates the cache (see
     * createCacheIfNotExists) and cacheConfiguration is not set.
     */
    public void setManagementEnabled(boolean managementEnabled) {
        this.managementEnabled = managementEnabled;
    }

    public String getFilteredEvents() {
        return filteredEvents;
    }

    /**
     * The cache entry event types that the consumer does not receive, separated by commas. Not used when eventFilters
     * is set.
     */
    public void setFilteredEvents(String filteredEvents) {
        this.filteredEvents = filteredEvents;
    }

    public List<CacheEntryEventFilter> getEventFilters() {
        return eventFilters;
    }

    /**
     * The CacheEntryEventFilter instances that decide which cache entry events the consumer receives: an event is
     * received only when every filter accepts it. Given as references to beans in the registry, separated by commas
     * (such as #myFilter), or a bean that is a List of filters. Takes precedence over filteredEvents.
     */
    public void setEventFilters(List<CacheEntryEventFilter> eventFilters) {
        if (eventFilters != null) {
            this.eventFilters = new LinkedList<>(eventFilters);
        }
    }

    /**
     * The CacheEntryEventFilter instances that decide which cache entry events the consumer receives: an event is
     * received only when every filter accepts it. Given as references to beans in the registry, separated by commas
     * (such as #myFilter), or a bean that is a List of filters. Takes precedence over filteredEvents.
     */
    public void setEventFilters(String eventFilter) {
        this.eventFilters
                = EndpointHelper.resolveReferenceListParameter(camelContext, eventFilter, CacheEntryEventFilter.class);
    }

    public boolean isOldValueRequired() {
        return oldValueRequired;
    }

    /**
     * Whether the cache entry listener of the consumer requires the old value: the provider then gives the previous
     * value of the entry with UPDATED, REMOVED and EXPIRED events, and the consumer puts it in the CamelJCacheOldValue
     * header. When false, the provider may still give it.
     */
    public void setOldValueRequired(boolean oldValueRequired) {
        this.oldValueRequired = oldValueRequired;
    }

    public boolean isSynchronous() {
        return synchronous;
    }

    /**
     * Whether the cache entry listener of the consumer is synchronous: the cache operation that caused an event does
     * not return until the consumer has routed the event. When false, the provider delivers the events asynchronously.
     */
    public void setSynchronous(boolean synchronous) {
        this.synchronous = synchronous;
    }

    public String getAction() {
        return action;
    }

    /**
     * The default cache operation of the producer: PUT, PUTALL, PUTIFABSENT, GET, GETALL, GETANDREMOVE, GETANDREPLACE,
     * GETANDPUT, REPLACE, REMOVE, REMOVEALL, INVOKE or CLEAR (case insensitive). The CamelJCacheAction header takes
     * precedence. A message fails when neither sets an operation.
     */
    public void setAction(String action) {
        this.action = action;
    }

    public boolean isCreateCacheIfNotExists() {
        return createCacheIfNotExists;
    }

    /**
     * Whether to create the cache when the CacheManager has no cache of this name (and cannot create it from the
     * configuration of the provider): with cacheConfiguration when set, else with the cache options of the endpoint.
     * When false and the cache does not exist, the producer or consumer fails to start.
     */
    public void setCreateCacheIfNotExists(boolean createCacheIfNotExists) {
        this.createCacheIfNotExists = createCacheIfNotExists;
    }

    @Deprecated(since = "4.25")
    public boolean isLookupProviders() {
        return lookupProviders;
    }

    /**
     * Not used: the component does not read this option, so it has no effect. The caching provider is chosen by
     * cachingProvider.
     */
    @Deprecated(since = "4.25")
    public void setLookupProviders(boolean lookupProviders) {
        this.lookupProviders = lookupProviders;
    }
}
