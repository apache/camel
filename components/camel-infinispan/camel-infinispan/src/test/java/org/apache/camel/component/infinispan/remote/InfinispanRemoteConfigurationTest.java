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

import org.apache.camel.component.infinispan.remote.cluster.InfinispanRemoteClusterConfiguration;
import org.apache.camel.impl.DefaultCamelContext;
import org.infinispan.client.hotrod.configuration.Configuration;
import org.infinispan.client.hotrod.configuration.ConfigurationBuilder;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InfinispanRemoteConfigurationTest {

    @Test
    void clusterConfigurationDisablesEmbeddingStore() {
        InfinispanRemoteClusterConfiguration config = new InfinispanRemoteClusterConfiguration();
        assertThat(config.getConfiguration().isEmbeddingStoreEnabled()).isFalse();
    }

    @Test
    void managerRequiresHostsWhenNoCacheContainerOrConfiguration() throws Exception {
        InfinispanRemoteConfiguration conf = new InfinispanRemoteConfiguration();
        conf.setEmbeddingStoreEnabled(false);

        try (DefaultCamelContext context = new DefaultCamelContext()) {
            InfinispanRemoteManager manager = new InfinispanRemoteManager(context, conf);

            assertThatThrownBy(manager::start)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("hosts is required");
        }
    }

    @Test
    void managerDoesNotRequireHostsWhenCacheContainerConfigurationIsSet() throws Exception {
        InfinispanRemoteConfiguration conf = new InfinispanRemoteConfiguration();
        conf.setEmbeddingStoreEnabled(false);
        conf.setCacheContainerConfiguration(new ConfigurationBuilder()
                .addServer().host("127.0.0.1").port(11222)
                .build());

        try (DefaultCamelContext context = new DefaultCamelContext()) {
            InfinispanRemoteManager manager = new InfinispanRemoteManager(context, conf);
            // Should not throw
            manager.start();
            manager.stop();
        }
    }

    @Test
    void aggregationRepositoryRequiresCredentialsWhenSecure() throws Exception {
        InfinispanRemoteConfiguration conf = new InfinispanRemoteConfiguration();
        conf.setHosts("localhost:11222");
        conf.setSecure(true);
        InfinispanRemoteAggregationRepository repository = new InfinispanRemoteAggregationRepository("exchanges");
        repository.setConfiguration(conf);

        try (DefaultCamelContext context = new DefaultCamelContext()) {
            repository.setCamelContext(context);

            assertThatThrownBy(repository::start)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("username and password are needed");
        }
    }

    @Test
    void applyConnectionPropertiesAddsServersAndCredentials() throws Exception {
        InfinispanRemoteConfiguration conf = new InfinispanRemoteConfiguration();
        conf.setHosts("myhost:11222");
        conf.setSecure(true);
        conf.setUsername("alice");
        conf.setPassword("secret");

        ConfigurationBuilder builder = new ConfigurationBuilder();
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            InfinispanRemoteManager.applyConnectionProperties(context, conf, builder);
        }

        Configuration built = builder.build();
        assertThat(built.servers()).hasSize(1);
        assertThat(built.servers().get(0).host()).isEqualTo("myhost");
        assertThat(built.servers().get(0).port()).isEqualTo(11222);
        assertThat(built.security().authentication().enabled()).isTrue();
    }

    @Test
    void aggregationRepositoryRequiresHostsWhenNoCacheContainerOrConfiguration() throws Exception {
        InfinispanRemoteAggregationRepository repository = new InfinispanRemoteAggregationRepository("exchanges");
        // no configuration set: no hosts, no cacheContainer, no cacheContainerConfiguration

        try (DefaultCamelContext context = new DefaultCamelContext()) {
            repository.setCamelContext(context);

            assertThatThrownBy(repository::start)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("hosts is required");
        }
    }

    @Test
    void clusterConfigurationRejectsNonPositiveLifespan() {
        InfinispanRemoteClusterConfiguration config = new InfinispanRemoteClusterConfiguration();

        assertThatThrownBy(() -> config.setLifespan(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lifespan must be greater than 0");

        assertThatThrownBy(() -> config.setLifespan(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lifespan must be greater than 0");
    }
}
