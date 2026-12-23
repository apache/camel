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

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.function.ThrowingHelper;
import org.ehcache.CacheManager;
import org.ehcache.config.CacheConfiguration;
import org.ehcache.config.Configuration;
import org.ehcache.event.EventFiring;
import org.ehcache.event.EventOrdering;
import org.ehcache.event.EventType;

@UriParams
public class EhcacheConfiguration implements Cloneable {
    @UriParam(defaultValue = "true",
              description = "Whether to create the cache when the CacheManager has no cache of that name. The cache is created"
                            + " with its CacheConfiguration in configurations, else with the configuration option, else with"
                            + " an on-heap tier and no size limit. When false and the cache does not exist, the producer or"
                            + " consumer fails to start.")
    private boolean createCacheIfNotExist = true;
    @UriParam(label = "producer", enums = "CLEAR,PUT,PUT_ALL,PUT_IF_ABSENT,GET,GET_ALL,REMOVE,REMOVE_ALL,REPLACE",
              description = "The default cache action of the producer. The CamelEhcacheAction header takes precedence. When"
                            + " neither is set, the exchange fails.")
    private String action;
    @UriParam(label = "producer",
              description = "The default key of the cache entry for PUT, PUT_IF_ABSENT, GET, REMOVE and REPLACE. The"
                            + " CamelEhcacheKey header takes precedence. Like the header, it is converted to the key type"
                            + " of the cache.")
    private Object key;
    @UriParam(description = "The Ehcache CacheManager to use. It takes precedence over cacheManagerConfiguration and"
                            + " configurationUri. Camel neither initializes nor closes it, so it must be initialized before"
                            + " the routes start.")
    private CacheManager cacheManager;
    @UriParam(description = "The Ehcache Configuration from which Camel creates the CacheManager, which Camel initializes"
                            + " and closes. Endpoints with the same Configuration share the CacheManager. Used when"
                            + " cacheManager is not set, and takes precedence over configurationUri.")
    private Configuration cacheManagerConfiguration;
    @UriParam(description = "The location of an Ehcache XML configuration file from which Camel creates the CacheManager,"
                            + " which Camel initializes and closes. It is loaded from the classpath by default; use the file:"
                            + " or http: prefix for another location. Endpoints with the same file share the CacheManager."
                            + " Used when neither cacheManager nor cacheManagerConfiguration is set. Without these three"
                            + " options, the endpoints share one CacheManager with the default settings of Ehcache.")
    private String configurationUri;
    @UriParam(label = "advanced",
              description = "The CacheConfiguration (key and value types, ResourcePools, expiry) used to create a cache"
                            + " that the CacheManager does not have, when createCacheIfNotExist is true and configurations"
                            + " has no entry for the cache name. Its key and value types are used when keyType and"
                            + " valueType are not set.")
    private CacheConfiguration configuration;
    @UriParam(label = "advanced",
              description = "The CacheConfigurations by cache name, used to create a cache that the CacheManager does not"
                            + " have, when createCacheIfNotExist is true. The entry of the cache name takes precedence over"
                            + " the configuration option, and its key and value types are used when keyType and valueType"
                            + " are not set.")
    private Map<String, CacheConfiguration> configurations;
    @UriParam(label = "advanced",
              description = "The fully qualified class name of the keys of the cache, such as java.lang.String. The producer"
                            + " converts the keys to the key type of the cache. When not set, the key type of the"
                            + " CacheConfiguration of the cache is used, else the key type of the cache that the CacheManager"
                            + " already has, else java.lang.Object. The cache is looked up with this type: it must be the key"
                            + " type of a cache that the CacheManager already has, or the producer or consumer fails to"
                            + " start.")
    private String keyType;
    @UriParam(label = "advanced",
              description = "The fully qualified class name of the values of the cache, such as java.lang.String. The"
                            + " producer converts the values (the message body or the CamelEhcacheValue header) to the value"
                            + " type of the cache. When not set, the value type of the CacheConfiguration of the cache is"
                            + " used, else the value type of the cache that the CacheManager already has, else"
                            + " java.lang.Object. The cache is looked up with this type: it must be the value type of a cache"
                            + " that the CacheManager already has, or the producer or consumer fails to start.")
    private String valueType;
    @UriParam(label = "consumer", defaultValue = "ORDERED",
              description = "The ordering of the cache events that the consumer receives: ORDERED keeps the order in"
                            + " which the events of each key occurred, UNORDERED may deliver them out of order.")
    private EventOrdering eventOrdering = EventOrdering.ORDERED;
    @UriParam(label = "consumer", defaultValue = "ASYNCHRONOUS",
              description = "How Ehcache fires the cache events to the consumer: ASYNCHRONOUS, so the thread that changed"
                            + " the cache does not wait, or SYNCHRONOUS, so the thread that changed the cache waits until"
                            + " the route has processed the event.")
    private EventFiring eventFiring = EventFiring.ASYNCHRONOUS;
    @UriParam(label = "consumer", enums = "EVICTED,EXPIRED,REMOVED,CREATED,UPDATED", multiEnum = true,
              description = "The types of the cache events that the consumer receives, separated by comma. When not set,"
                            + " the consumer receives all of them.")
    private String eventTypes;

    public EhcacheConfiguration() {
    }

    /**
     * The location of an Ehcache XML configuration file from which Camel creates the CacheManager, which Camel
     * initializes and closes. It is loaded from the classpath by default; use the file: or http: prefix for another
     * location. Endpoints with the same file share the CacheManager. Used when neither cacheManager nor
     * cacheManagerConfiguration is set. Without these three options, the endpoints share one CacheManager with the
     * default settings of Ehcache.
     */
    public void setConfigurationUri(String configurationUri) {
        this.configurationUri = configurationUri;
    }

    public String getConfigurationUri() {
        return configurationUri;
    }

    public boolean hasConfigurationUri() {
        return ObjectHelper.isNotEmpty(configurationUri);
    }

    /**
     * @deprecated use {@link #getConfigurationUri()} instead
     */
    @Deprecated
    public String getConfigUri() {
        return getConfigurationUri();
    }

    /**
     * URI pointing to the Ehcache XML configuration file's location
     *
     * @deprecated use {@link #setConfigurationUri(String)} instead
     */
    @Deprecated
    @Metadata(deprecationNote = "use configurationUri instead")
    public void setConfigUri(String configUri) {
        setConfigurationUri(configUri);
    }

    public boolean isCreateCacheIfNotExist() {
        return createCacheIfNotExist;
    }

    /**
     * Whether to create the cache when the CacheManager has no cache of that name. The cache is created with its
     * CacheConfiguration in configurations, else with the configuration option, else with an on-heap tier and no size
     * limit. When false and the cache does not exist, the producer or consumer fails to start.
     */
    public void setCreateCacheIfNotExist(boolean createCacheIfNotExist) {
        this.createCacheIfNotExist = createCacheIfNotExist;
    }

    public String getAction() {
        return action;
    }

    /**
     * The default cache action of the producer. The CamelEhcacheAction header takes precedence. When neither is set,
     * the exchange fails.
     */
    public void setAction(String action) {
        this.action = action;
    }

    public Object getKey() {
        return key;
    }

    /**
     * The default key of the cache entry for PUT, PUT_IF_ABSENT, GET, REMOVE and REPLACE. The CamelEhcacheKey header
     * takes precedence. Like the header, it is converted to the key type of the cache.
     */
    public void setKey(Object key) {
        this.key = key;
    }

    public CacheManager getCacheManager() {
        return cacheManager;
    }

    /**
     * The Ehcache CacheManager to use. It takes precedence over cacheManagerConfiguration and configurationUri. Camel
     * neither initializes nor closes it, so it must be initialized before the routes start.
     */
    public void setCacheManager(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    public boolean hasCacheManager() {
        return this.cacheManager != null;
    }

    public Configuration getCacheManagerConfiguration() {
        return cacheManagerConfiguration;
    }

    /**
     * The Ehcache Configuration from which Camel creates the CacheManager, which Camel initializes and closes.
     * Endpoints with the same Configuration share the CacheManager. Used when cacheManager is not set, and takes
     * precedence over configurationUri.
     */
    public void setCacheManagerConfiguration(Configuration cacheManagerConfiguration) {
        this.cacheManagerConfiguration = cacheManagerConfiguration;
    }

    public boolean hasCacheManagerConfiguration() {
        return this.cacheManagerConfiguration != null;
    }

    public EventOrdering getEventOrdering() {
        return eventOrdering;
    }

    /**
     * The ordering of the cache events that the consumer receives: ORDERED keeps the order in which the events of each
     * key occurred, UNORDERED may deliver them out of order.
     */
    public void setEventOrdering(String eventOrdering) {
        setEventOrdering(EventOrdering.valueOf(eventOrdering));
    }

    /**
     * The ordering of the cache events that the consumer receives: ORDERED keeps the order in which the events of each
     * key occurred, UNORDERED may deliver them out of order.
     */
    public void setEventOrdering(EventOrdering eventOrdering) {
        this.eventOrdering = eventOrdering;
    }

    public EventFiring getEventFiring() {
        return eventFiring;
    }

    /**
     * How Ehcache fires the cache events to the consumer: ASYNCHRONOUS, so the thread that changed the cache does not
     * wait, or SYNCHRONOUS, so the thread that changed the cache waits until the route has processed the event.
     */
    public void setEventFiring(String eventFiring) {
        setEventFiring(EventFiring.valueOf(eventFiring));
    }

    /**
     * How Ehcache fires the cache events to the consumer: ASYNCHRONOUS, so the thread that changed the cache does not
     * wait, or SYNCHRONOUS, so the thread that changed the cache waits until the route has processed the event.
     */
    public void setEventFiring(EventFiring eventFiring) {
        this.eventFiring = eventFiring;
    }

    public String getEventTypes() {
        return eventTypes;
    }

    public Set<EventType> getEventTypesSet() {
        Set<EventType> answer = new LinkedHashSet<>();

        String types = eventTypes;
        if (types == null) {
            types = "EVICTED,EXPIRED,REMOVED,CREATED,UPDATED";
        }
        String[] arr = types.split(",");
        for (String s : arr) {
            answer.add(EventType.valueOf(s.trim()));
        }
        return answer;
    }

    /**
     * The types of the cache events that the consumer receives, separated by comma. When not set, the consumer receives
     * all of them.
     */
    public void setEventTypes(String eventTypes) {
        this.eventTypes = eventTypes;
    }

    // ****************************
    // Cache Configuration
    // ****************************

    /**
     * The CacheConfiguration (key and value types, ResourcePools, expiry) used to create a cache that the CacheManager
     * does not have, when createCacheIfNotExist is true and configurations has no entry for the cache name. Its key and
     * value types are used when keyType and valueType are not set.
     */
    public void setConfiguration(CacheConfiguration<?, ?> configuration) {
        this.configuration = configuration;
    }

    public CacheConfiguration<?, ?> getConfiguration() {
        return configuration;
    }

    public boolean hasConfiguration() {
        return ObjectHelper.isNotEmpty(configuration);
    }

    public boolean hasConfiguration(String name) {
        return ThrowingHelper.applyIfNotEmpty(configurations, c -> c.containsKey(name), () -> false);
    }

    public Map<String, CacheConfiguration> getConfigurations() {
        return configurations;
    }

    /**
     * The CacheConfigurations by cache name, used to create a cache that the CacheManager does not have, when
     * createCacheIfNotExist is true. The entry of the cache name takes precedence over the configuration option, and
     * its key and value types are used when keyType and valueType are not set.
     */
    public void setConfigurations(Map<String, CacheConfiguration> configurations) {
        this.configurations = Map.class.cast(configurations);
    }

    public void addConfigurations(Map<String, CacheConfiguration> configurations) {
        if (this.configurations == null) {
            this.configurations = new HashMap<>();
        }

        this.configurations.putAll(configurations);
    }

    public String getKeyType() {
        return keyType;
    }

    /**
     * The fully qualified class name of the keys of the cache, such as java.lang.String. The producer converts the keys
     * to the key type of the cache. When not set, the key type of the CacheConfiguration of the cache is used, else the
     * key type of the cache that the CacheManager already has, else java.lang.Object. The cache is looked up with this
     * type: it must be the key type of a cache that the CacheManager already has, or the producer or consumer fails to
     * start.
     */
    public void setKeyType(String keyType) {
        this.keyType = keyType;
    }

    public String getValueType() {
        return valueType;
    }

    /**
     * The fully qualified class name of the values of the cache, such as java.lang.String. The producer converts the
     * values (the message body or the CamelEhcacheValue header) to the value type of the cache. When not set, the value
     * type of the CacheConfiguration of the cache is used, else the value type of the cache that the CacheManager
     * already has, else java.lang.Object. The cache is looked up with this type: it must be the value type of a cache
     * that the CacheManager already has, or the producer or consumer fails to start.
     */
    public void setValueType(String valueType) {
        this.valueType = valueType;
    }

    // ****************************
    // Cloneable
    // ****************************

    public EhcacheConfiguration copy() {
        try {
            return (EhcacheConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
