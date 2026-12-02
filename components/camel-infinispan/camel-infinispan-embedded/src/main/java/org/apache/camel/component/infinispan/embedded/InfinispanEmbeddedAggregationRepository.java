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
package org.apache.camel.component.infinispan.embedded;

import java.util.function.Supplier;

import org.apache.camel.component.infinispan.InfinispanAggregationRepository;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.InMemoryStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.DefaultExchangeHolder;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.function.Suppliers;
import org.infinispan.commons.api.BasicCache;

@Metadata(label = "bean",
          description = "Aggregation repository that keeps the exchanges being aggregated in an embedded Infinispan cache.",
          annotations = { "interfaceName=org.apache.camel.spi.AggregationRepository" })
@Configurer(metadataOnly = true)
public class InfinispanEmbeddedAggregationRepository extends InfinispanAggregationRepository implements InMemoryStrategy {

    private Supplier<BasicCache<String, DefaultExchangeHolder>> cache;
    private InfinispanEmbeddedManager manager;

    // needed for metadata generation
    @Metadata(description = "Name of the Infinispan cache that holds the exchanges.", required = true)
    private String cacheName;
    @Metadata(description = "The embedded Infinispan settings, such as an existing EmbeddedCacheManager (cacheContainer), a"
                            + " configuration file (configurationUri) and the flags. When not set, a local cache manager with the"
                            + " default settings is created, and stopped with the repository.")
    private InfinispanEmbeddedConfiguration configuration;
    @Metadata(description = "Whether the aggregator recovers the completed exchanges whose processing failed or was never"
                            + " confirmed: they are kept in the repository until confirmed, and a background task sends them again.",
              defaultValue = "true")
    private boolean useRecovery = true;
    @Metadata(description = "Endpoint URI that a recovered exchange is sent to once it has failed maximumRedeliveries recovery"
                            + " attempts; it is then confirmed and not recovered again.")
    private String deadLetterUri;
    @Metadata(description = "Interval in milliseconds between the background scans for completed exchanges to recover. Must be a"
                            + " positive number when useRecovery is enabled.",
              defaultValue = "5000")
    private long recoveryInterval = 5000;
    @Metadata(description = "Maximum number of recovery attempts of a completed exchange, after which it is sent to the"
                            + " deadLetterUri. Must be a positive number when deadLetterUri is set; 0 means no limit.",
              defaultValue = "3")
    private int maximumRedeliveries = 3;
    @Metadata(label = "advanced", security = "insecure:serialization",
              description = "Whether to also store the headers, exchange properties and variables whose values are other"
                            + " Serializable Java objects. By default only values of simple types such as String, numbers, Boolean"
                            + " and Date are stored, and the others are left out.")
    private boolean allowSerializedHeaders;

    public InfinispanEmbeddedAggregationRepository() {
    }

    /**
     * Creates new {@link InfinispanEmbeddedAggregationRepository} that defaults to non-optimistic locking with
     * recoverable behavior and a local Infinispan cache.
     *
     * @param cacheName cache name
     */
    public InfinispanEmbeddedAggregationRepository(String cacheName) {
        super(cacheName);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (ObjectHelper.isEmpty(configuration)) {
            configuration = new InfinispanEmbeddedConfiguration();
        }
        if (ObjectHelper.isEmpty(manager)) {
            manager = new InfinispanEmbeddedManager(configuration);
        }
        manager.setCamelContext(getCamelContext());
        this.cache = Suppliers.memorize(() -> manager.getCache(getCacheName()));

        ServiceHelper.startService(manager);
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        ServiceHelper.stopService(manager);
    }

    @Override
    protected BasicCache<String, DefaultExchangeHolder> getCache() {
        return cache.get();
    }

    /**
     * Whether the aggregates are kept only in memory; see {@link InfinispanEmbeddedUtil#isInMemory(BasicCache)}.
     */
    @Override
    public boolean isInMemory() {
        return isStarted() && InfinispanEmbeddedUtil.isInMemory(getCache());
    }

    public InfinispanEmbeddedConfiguration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(InfinispanEmbeddedConfiguration configuration) {
        this.configuration = configuration;
    }
}
