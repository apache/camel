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

import java.util.Map;
import java.util.Properties;

import javax.cache.configuration.Configuration;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.DefaultComponent;

@Component("jcache")
public class JCacheComponent extends DefaultComponent {

    @Metadata(description = "The default JCache CachingProvider of the endpoints: the fully qualified class name of a "
                            + "javax.cache.spi.CachingProvider, or one of the short names hazelcast, ehcache, caffeine "
                            + "and infinispan-embedded. When not set, the provider named by the "
                            + "javax.cache.spi.CachingProvider system property is used, or else the only CachingProvider "
                            + "on the classpath (it fails when there is none or more than one).")
    private String cachingProvider;
    @Metadata(description = "The default JCache Configuration of the endpoints, to create a cache with when it does not "
                            + "exist yet. When set, the cache options of the endpoint (such as readThrough and "
                            + "expiryPolicyFactory) are not used.")
    private Configuration cacheConfiguration;
    @Metadata(description = "The name of a Map or Properties bean in the registry to use as "
                            + "cacheConfigurationProperties, when that option is not set.")
    private String cacheConfigurationPropertiesRef;
    @Metadata(description = "The default provider specific properties of the endpoints, which the CachingProvider gets "
                            + "when it creates the CacheManager. The provider creates one CacheManager per "
                            + "configurationUri and reuses it, so only the properties of the first use count. Takes "
                            + "precedence over cacheConfigurationPropertiesRef.")
    private Map cacheConfigurationProperties;
    @Metadata(description = "The default implementation specific URI of the CacheManager of the endpoints, such as the "
                            + "location of a configuration file of the provider. Property placeholders are resolved. When "
                            + "not set, the default URI of the provider is used.")
    private String configurationUri;

    public JCacheComponent() {
    }

    public JCacheComponent(CamelContext context) {
        super(context);
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        JCacheConfiguration configuration = new JCacheConfiguration(getCamelContext(), remaining);

        configuration.setCachingProvider(cachingProvider);
        configuration.setCacheConfiguration(cacheConfiguration);
        configuration.setCacheConfigurationProperties(loadProperties());
        configuration.setConfigurationUri(configurationUri);

        JCacheEndpoint endpoint = new JCacheEndpoint(uri, this, configuration);
        setProperties(endpoint, parameters);
        return endpoint;
    }

    private Properties loadProperties() {
        Properties answer = null;
        if (cacheConfigurationProperties != null) {
            answer = new Properties();
            answer.putAll(cacheConfigurationProperties);
        }
        if (answer == null && cacheConfigurationPropertiesRef != null) {
            Map map = CamelContextHelper.mandatoryLookup(getCamelContext(), cacheConfigurationPropertiesRef, Map.class);
            answer = new Properties();
            answer.putAll(map);
        }
        return answer;
    }

    public String getCachingProvider() {
        return cachingProvider;
    }

    /**
     * The default JCache CachingProvider of the endpoints: the fully qualified class name of a
     * javax.cache.spi.CachingProvider, or one of the short names hazelcast, ehcache, caffeine and infinispan-embedded.
     * When not set, the provider named by the javax.cache.spi.CachingProvider system property is used, or else the only
     * CachingProvider on the classpath (it fails when there is none or more than one).
     */
    public void setCachingProvider(String cachingProvider) {
        this.cachingProvider = cachingProvider;
    }

    public Configuration getCacheConfiguration() {
        return cacheConfiguration;
    }

    /**
     * The default JCache Configuration of the endpoints, to create a cache with when it does not exist yet. When set,
     * the cache options of the endpoint (such as readThrough and expiryPolicyFactory) are not used.
     */
    public void setCacheConfiguration(Configuration cacheConfiguration) {
        this.cacheConfiguration = cacheConfiguration;
    }

    public Map getCacheConfigurationProperties() {
        return cacheConfigurationProperties;
    }

    /**
     * The default provider specific properties of the endpoints, which the CachingProvider gets when it creates the
     * CacheManager. The provider creates one CacheManager per configurationUri and reuses it, so only the properties of
     * the first use count. Takes precedence over cacheConfigurationPropertiesRef.
     */
    public void setCacheConfigurationProperties(Map cacheConfigurationProperties) {
        this.cacheConfigurationProperties = cacheConfigurationProperties;
    }

    public String getCacheConfigurationPropertiesRef() {
        return cacheConfigurationPropertiesRef;
    }

    /**
     * The name of a Map or Properties bean in the registry to use as cacheConfigurationProperties, when that option is
     * not set.
     */
    public void setCacheConfigurationPropertiesRef(String cacheConfigurationPropertiesRef) {
        this.cacheConfigurationPropertiesRef = cacheConfigurationPropertiesRef;
    }

    public String getConfigurationUri() {
        return configurationUri;
    }

    /**
     * The default implementation specific URI of the CacheManager of the endpoints, such as the location of a
     * configuration file of the provider. Property placeholders are resolved. When not set, the default URI of the
     * provider is used.
     */
    public void setConfigurationUri(String configurationUri) {
        this.configurationUri = configurationUri;
    }

}
