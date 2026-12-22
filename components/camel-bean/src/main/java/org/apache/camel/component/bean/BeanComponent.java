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
package org.apache.camel.component.bean;

import java.util.Map;

import org.apache.camel.BeanScope;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.LRUCache;
import org.apache.camel.support.LRUCacheFactory;
import org.apache.camel.util.PropertiesHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The bean component is for invoking Java beans from Camel.
 */
@Component("bean")
public class BeanComponent extends DefaultComponent {

    private static final Logger LOG = LoggerFactory.getLogger(BeanComponent.class);

    // use an internal soft cache for BeanInfo as they are costly to introspect
    // for example the bean language using OGNL expression runs much faster reusing the BeanInfo from this cache
    private Map<BeanInfoCacheKey, BeanInfo> beanInfoCache;

    @Metadata(label = "producer", defaultValue = "Singleton",
              description = "The scope that the endpoints use when they do not set their own scope option. Singleton"
                            + " looks up or creates the bean once per endpoint, so it must be thread-safe. Request uses one"
                            + " instance per exchange, and Prototype looks up or creates the bean on each call.")
    private BeanScope scope = BeanScope.Singleton;

    @Metadata(label = "advanced", defaultValue = "1000",
              description = "The maximum number of entries in the cache of bean introspection results (the methods that"
                            + " Camel finds by reflection on a bean class). The cache of the bean component is also used by"
                            + " the class component and the bean language. A value of 0 or less disables the cache.")
    private int beanInfoCacheSize = 1000;

    public BeanComponent() {
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (beanInfoCache == null && beanInfoCacheSize > 0) {
            LOG.debug("Creating BeanInfo with maximum cache size: {}", beanInfoCacheSize);
            beanInfoCache = LRUCacheFactory.newLRUSoftCache(beanInfoCacheSize);
        }
    }

    // Implementation methods
    //-----------------------------------------------------------------------
    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        BeanEndpoint endpoint = new BeanEndpoint(uri, this);
        endpoint.setBeanName(remaining);
        endpoint.setScope(scope);
        setProperties(endpoint, parameters);

        // the bean.xxx options is for the bean
        Map<String, Object> options = PropertiesHelper.extractProperties(parameters, "bean.");
        endpoint.setParameters(options);
        return endpoint;
    }

    BeanInfo getBeanInfoFromCache(BeanInfoCacheKey key) {
        if (beanInfoCache != null) {
            return beanInfoCache.get(key);
        } else {
            return null;
        }
    }

    void addBeanInfoToCache(BeanInfoCacheKey key, BeanInfo beanInfo) {
        if (beanInfoCache != null && beanInfo != null) {
            beanInfoCache.put(key, beanInfo);
        }
    }

    /**
     * Number of beans currently in the bean cache
     */
    public int getCurrentBeanCacheSize() {
        if (beanInfoCache != null) {
            return beanInfoCache.size();
        }
        return 0;
    }

    @Override
    protected void doShutdown() throws Exception {
        if (LOG.isDebugEnabled() && beanInfoCache instanceof LRUCache<BeanInfoCacheKey, BeanInfo> cache) {
            LOG.debug("Clearing BeanInfo cache[size={}, hits={}, misses={}, evicted={}]", cache.size(), cache.getHits(),
                    cache.getMisses(), cache.getEvicted());
        }
        if (beanInfoCache != null) {
            beanInfoCache.clear();
        }
    }

    public BeanScope getScope() {
        return scope;
    }

    /**
     * The scope that the endpoints use when they do not set their own scope option. Singleton looks up or creates the
     * bean once per endpoint, so it must be thread-safe. Request uses one instance per exchange, and Prototype looks up
     * or creates the bean on each call.
     */
    public void setScope(BeanScope scope) {
        this.scope = scope;
    }

    public int getBeanInfoCacheSize() {
        return beanInfoCacheSize;
    }

    /**
     * The maximum number of entries in the cache of bean introspection results (the methods that Camel finds by
     * reflection on a bean class). The cache of the bean component is also used by the class component and the bean
     * language. A value of 0 or less disables the cache.
     */
    public void setBeanInfoCacheSize(int beanInfoCacheSize) {
        this.beanInfoCacheSize = beanInfoCacheSize;
    }
}
