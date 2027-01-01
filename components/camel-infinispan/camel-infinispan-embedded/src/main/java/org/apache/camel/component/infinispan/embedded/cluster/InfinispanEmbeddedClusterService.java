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
package org.apache.camel.component.infinispan.embedded.cluster;

import java.util.concurrent.TimeUnit;

import org.apache.camel.component.infinispan.cluster.InfinispanClusterService;
import org.apache.camel.component.infinispan.cluster.InfinispanClusterView;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.util.ObjectHelper;
import org.infinispan.configuration.cache.Configuration;
import org.infinispan.manager.EmbeddedCacheManager;

@Metadata(label = "bean",
          description = "Elects a leader among the cluster members with a leader key in an embedded Infinispan cache, the"
                        + " cache named after the cluster namespace.",
          annotations = { "interfaceName=org.apache.camel.cluster.CamelClusterService" })
@Configurer(metadataOnly = true)
public class InfinispanEmbeddedClusterService extends InfinispanClusterService {

    @Metadata(description = "The id of this cluster member, stored as the value of the leader key of the cache while this"
                            + " member is the leader. Must be unique among the cluster members: two members"
                            + " with the same id can be the leader at the same time. A random id is generated when not set.")
    private String id;
    @Metadata(label = "advanced",
              description = "The location of the Infinispan XML configuration file of the cache manager that the cluster"
                            + " service creates, read from the classpath unless it has a prefix such as file:. Not used when"
                            + " cacheContainer or cacheContainerConfiguration is set. Configure a clustered cache manager"
                            + " (with a transport) here or in cacheContainer: a cache manager without a transport elects a"
                            + " leader only within this JVM.",
              supportFileReference = true)
    private String configurationUri;
    @Metadata(label = "advanced",
              description = "An existing configuration (InfinispanEmbeddedClusterConfiguration). When set, the other options"
                            + " of this cluster service, except id, are not used.")
    private InfinispanEmbeddedClusterConfiguration configuration;
    @Metadata(description = "An existing org.infinispan.manager.EmbeddedCacheManager to get the caches from. When set, the"
                            + " cacheContainerConfiguration and configurationUri options are not used, and the cluster service"
                            + " does not stop the cache manager.")
    private EmbeddedCacheManager cacheContainer;
    @Metadata(label = "advanced",
              description = "The org.infinispan.configuration.cache.Configuration of the default cache of the cache manager"
                            + " that the cluster service creates when cacheContainer is not set. When set, configurationUri is"
                            + " not used.")
    private Configuration cacheContainerConfiguration;
    @Metadata(description = "The lifespan of the leader key and of the membership entry of this member in the cache; they"
                            + " are refreshed every half lifespan, so a leader that stops refreshing loses the leadership when"
                            + " its key expires. In the unit of lifespanTimeUnit, must be greater than 0.",
              defaultValue = "30")
    private long lifespan;
    @Metadata(description = "The time unit of lifespan.", defaultValue = "SECONDS",
              enums = "NANOSECONDS,MICROSECONDS,MILLISECONDS,SECONDS,MINUTES,HOURS,DAYS")
    private TimeUnit lifespanTimeUnit;

    public InfinispanEmbeddedClusterService() {
    }

    public InfinispanEmbeddedClusterService(InfinispanEmbeddedClusterConfiguration configuration) {
        this.configuration = configuration.clone();
    }

    // *********************************************
    // Properties
    // *********************************************

    @Override
    public void setId(String id) {
        super.setId(id);
        this.id = id;
    }

    @Override
    public String getId() {
        return super.getId();
    }

    public String getConfigurationUri() {
        return configurationUri;
    }

    public void setConfigurationUri(String configurationUri) {
        this.configurationUri = configurationUri;
    }

    public InfinispanEmbeddedClusterConfiguration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(InfinispanEmbeddedClusterConfiguration configuration) {
        this.configuration = configuration;
    }

    public EmbeddedCacheManager getCacheContainer() {
        return cacheContainer;
    }

    public void setCacheContainer(EmbeddedCacheManager cacheContainer) {
        this.cacheContainer = cacheContainer;
    }

    public Configuration getCacheContainerConfiguration() {
        return cacheContainerConfiguration;
    }

    public void setCacheContainerConfiguration(Configuration cacheContainerConfiguration) {
        this.cacheContainerConfiguration = cacheContainerConfiguration;
    }

    public long getLifespan() {
        return lifespan;
    }

    public void setLifespan(long lifespan) {
        this.lifespan = lifespan;
    }

    public TimeUnit getLifespanTimeUnit() {
        return lifespanTimeUnit;
    }

    public void setLifespanTimeUnit(TimeUnit lifespanTimeUnit) {
        this.lifespanTimeUnit = lifespanTimeUnit;
    }

    // *********************************************
    // Impl
    // *********************************************

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        if (configuration == null) {
            configuration = new InfinispanEmbeddedClusterConfiguration();
            configuration.setConfigurationUri(configurationUri);
            configuration.setCacheContainer(cacheContainer);
            configuration.setCacheContainerConfiguration(cacheContainerConfiguration);
            if (lifespan != 0) {
                configuration.setLifespan(lifespan);
            }
            if (lifespanTimeUnit != null) {
                configuration.setLifespanTimeUnit(lifespanTimeUnit);
            }
        }
    }

    @Override
    protected InfinispanClusterView createView(String namespace) throws Exception {
        // Validate parameters
        ObjectHelper.notNull(getCamelContext(), "Camel Context");
        ObjectHelper.notNull(getId(), "Cluster ID");
        ObjectHelper.notNull(configuration, "Configuration");

        return new InfinispanEmbeddedClusterView(this, configuration, namespace);
    }
}
