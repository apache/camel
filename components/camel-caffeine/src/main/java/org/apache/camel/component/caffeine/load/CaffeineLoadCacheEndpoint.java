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
package org.apache.camel.component.caffeine.load;

import com.github.benmanes.caffeine.cache.LoadingCache;
import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.caffeine.CaffeineConfiguration;
import org.apache.camel.component.caffeine.CaffeineConstants;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.DefaultEndpoint;

/**
 * Store, get and invalidate entries in a local Caffeine LoadingCache, which loads missing entries with a CacheLoader.
 */
@UriEndpoint(firstVersion = "2.20.0", scheme = "caffeine-loadcache", title = "Caffeine LoadCache",
             remote = false, internal = true, syntax = "caffeine-loadcache:cacheName",
             category = { Category.CACHE, Category.CLUSTERING },
             producerOnly = true, headersClass = CaffeineConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "The value to store for PUT, converted to the valueType when set, and a Map of"
                                                + " the entries for PUT_ALL, unless the CamelCaffeineValue header gives it;"
                                                + " without either they fail. The other actions do not use the body"),
           producerOut = @BodyType(value = Carrier.UNKNOWN,
                                   byOption = {
                                           @BodyType.When(option = "action", value = "GET_ALL", carriers = Carrier.MAP,
                                                          javaType = "java.util.Map"),
                                           @BodyType.When(option = "action", value = "AS_MAP", carriers = Carrier.MAP,
                                                          javaType = "java.util.concurrent.ConcurrentMap"),
                                           @BodyType.When(option = "action", value = "PUT", carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "action", value = "PUT_ALL", carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "action", value = "INVALIDATE",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "action", value = "INVALIDATE_ALL",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "action", value = "CLEANUP", carriers = Carrier.UNCHANGED) },
                                   description = "By the action, which the CamelCaffeineAction header can set: the value of the"
                                                 + " key for GET, from the cache or else the cacheLoader, or the body as it was"
                                                 + " when the loader gives null, a Map of the entries found or loaded for"
                                                 + " GET_ALL, and the cache as a Map for AS_MAP. The other actions keep the"
                                                 + " body"))
public class CaffeineLoadCacheEndpoint extends DefaultEndpoint {
    @UriPath(description = "The name of the cache: a Caffeine LoadingCache bean with this name in the registry, or else the"
                           + " cache that the component creates with this name when createCacheIfNotExist is true.")
    @Metadata(required = true)
    private final String cacheName;
    @UriParam
    private final CaffeineConfiguration configuration;

    private volatile LoadingCache<?, ?> cache;

    public CaffeineLoadCacheEndpoint(String uri, Component component, String cacheName, CaffeineConfiguration configuration) {
        super(uri, component);
        this.cacheName = cacheName;
        this.configuration = configuration;
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @Override
    public CaffeineLoadCacheComponent getComponent() {
        return (CaffeineLoadCacheComponent) super.getComponent();
    }

    @Override
    public Producer createProducer() throws Exception {
        return new CaffeineLoadCacheProducer(this, configuration, cache);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        cache = CamelContextHelper.lookup(getCamelContext(), cacheName, LoadingCache.class);
        if (cache == null) {
            if (configuration.isCreateCacheIfNotExist()) {
                cache = getComponent().getOrCreateCache(cacheName, configuration);
            } else {
                throw new IllegalArgumentException(
                        "LoadingCache instance '" + cacheName + "' not found and createCacheIfNotExist is set to false");
            }
        }
    }

    CaffeineConfiguration getConfiguration() {
        return configuration;
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new IllegalArgumentException("The caffeine-loadcache component doesn't support consumer");
    }
}
