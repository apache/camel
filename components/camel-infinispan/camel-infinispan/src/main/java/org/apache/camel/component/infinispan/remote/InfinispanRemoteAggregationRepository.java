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
package org.apache.camel.component.infinispan.remote;

import java.util.Properties;
import java.util.function.Supplier;

import org.apache.camel.component.infinispan.InfinispanAggregationRepository;
import org.apache.camel.component.infinispan.InfinispanUtil;
import org.apache.camel.component.infinispan.remote.protostream.DefaultExchangeHolderContextInitializer;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.DefaultExchangeHolder;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.function.Suppliers;
import org.infinispan.client.hotrod.Flag;
import org.infinispan.client.hotrod.configuration.ConfigurationBuilder;
import org.infinispan.commons.api.BasicCache;
import org.infinispan.commons.configuration.Combine;

@Metadata(label = "bean",
          description = "Aggregation repository that stores the exchanges being aggregated in a cache of a remote Infinispan"
                        + " server.",
          annotations = { "interfaceName=org.apache.camel.spi.AggregationRepository" })
@Configurer(metadataOnly = true)
public class InfinispanRemoteAggregationRepository extends InfinispanAggregationRepository {

    private Supplier<BasicCache<String, DefaultExchangeHolder>> cache;
    private InfinispanRemoteManager manager;

    @Metadata(description = "Name of the Infinispan cache that holds the exchanges.", required = true)
    private String cacheName;
    @Metadata(description = "The connection to the Infinispan server (Hot Rod client): an existing RemoteCacheManager"
                            + " (cacheContainer) or a client Configuration (cacheContainerConfiguration). When neither is set, the"
                            + " client connects to 127.0.0.1:11222.")
    private InfinispanRemoteConfiguration configuration;
    // needed for metadata generation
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

    public InfinispanRemoteAggregationRepository() {
    }

    /**
     * Creates new {@link InfinispanRemoteAggregationRepository} that defaults to non-optimistic locking with
     * recoverable behavior and a local Infinispan cache.
     *
     * @param cacheName cache name
     */
    public InfinispanRemoteAggregationRepository(String cacheName) {
        super(cacheName);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        InfinispanRemoteConfiguration conf = configuration != null ? configuration : new InfinispanRemoteConfiguration();
        conf.setEmbeddingStoreEnabled(false);

        if (conf.getCacheContainer() == null) {
            ConfigurationBuilder builder = new ConfigurationBuilder();
            if (conf.getCacheContainerConfiguration() != null) {
                builder.read(conf.getCacheContainerConfiguration(), Combine.DEFAULT);
            } else {
                applyConnectionProperties(conf, builder);
            }
            builder.addContextInitializer(new DefaultExchangeHolderContextInitializer());
            conf.setCacheContainerConfiguration(builder.build());
        }

        manager = new InfinispanRemoteManager(getCamelContext(), conf);

        this.cache = Suppliers.memorize(
                // for optimization reason, a remote cache does not return the previous value for operation
                // such as Map::put and need to be explicitly forced
                () -> InfinispanRemoteUtil.getCacheWithFlags(manager, getCacheName(), Flag.FORCE_RETURN_VALUE));

        ServiceHelper.startService(manager);
    }

    private void applyConnectionProperties(InfinispanRemoteConfiguration conf, ConfigurationBuilder builder)
            throws Exception {
        if (ObjectHelper.isNotEmpty(conf.getHosts())) {
            builder.addServers(conf.getHosts());
        }
        if (conf.isSecure()) {
            if (ObjectHelper.isNotEmpty(conf.getUsername()) && ObjectHelper.isNotEmpty(conf.getPassword())) {
                builder.security().authentication()
                        .username(conf.getUsername())
                        .password(conf.getPassword());
            } else {
                throw new IllegalArgumentException(
                        "If the Infinispan instance is secured, username and password are needed");
            }
            if (ObjectHelper.isNotEmpty(conf.getSaslMechanism())) {
                builder.security().authentication().saslMechanism(conf.getSaslMechanism());
            }
            if (ObjectHelper.isNotEmpty(conf.getSecurityRealm())) {
                builder.security().authentication().realm(conf.getSecurityRealm());
            }
            if (ObjectHelper.isNotEmpty(conf.getSecurityServerName())) {
                builder.security().authentication().serverName(conf.getSecurityServerName());
            }
        }
        Properties properties = new Properties();
        if (ObjectHelper.isNotEmpty(conf.getConfigurationUri())) {
            properties.putAll(InfinispanUtil.loadProperties(getCamelContext(), conf.getConfigurationUri()));
        }
        if (ObjectHelper.isNotEmpty(conf.getConfigurationProperties())) {
            conf.getConfigurationProperties().forEach((k, v) -> {
                properties.put(k.startsWith("infinispan.client.hotrod.") ? k : "infinispan.client.hotrod." + k, v);
            });
        }
        if (!properties.isEmpty()) {
            builder.withProperties(properties);
        }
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

    public InfinispanRemoteConfiguration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(InfinispanRemoteConfiguration configuration) {
        this.configuration = configuration;
    }
}
