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

import org.apache.camel.CamelContext;
import org.apache.camel.cluster.CamelClusterView;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.SimpleUuidGenerator;
import org.infinispan.manager.DefaultCacheManager;
import org.infinispan.manager.EmbeddedCacheManager;
import org.junit.jupiter.api.Test;

import static org.apache.camel.component.infinispan.embedded.cluster.InfinispanEmbeddedClusteredTestSupport.createCache;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * A cluster service without an id gets a generated one, which is different for each member.
 */
class InfinispanEmbeddedClusterServiceIdTest {
    private static final String VIEW_NAME = "myView";

    @Test
    void servicesWithoutAnIdElectOneLeader() throws Exception {
        try (DefaultCacheManager cacheContainer = new DefaultCacheManager();
             CamelContext contextA = newContext();
             CamelContext contextB = newContext()) {
            createCache(cacheContainer, VIEW_NAME);

            InfinispanEmbeddedClusterService serviceA = addService(contextA, cacheContainer, null);
            CamelClusterView viewA = serviceA.getView(VIEW_NAME);
            await().atMost(10, TimeUnit.SECONDS).until(() -> viewA.getLocalMember().isLeader());

            // a property placeholder without a value gives an empty id
            InfinispanEmbeddedClusterService serviceB = addService(contextB, cacheContainer, "");
            CamelClusterView viewB = serviceB.getView(VIEW_NAME);
            await().atMost(10, TimeUnit.SECONDS).until(() -> viewB.getMembers().size() == 2);

            assertThat(serviceA.getId()).isNotBlank().isNotEqualTo(serviceB.getId());
            assertThat(serviceB.getId()).isNotBlank();
            assertThat(viewA.getLocalMember().isLeader()).isTrue();
            assertThat(viewB.getLocalMember().isLeader()).isFalse();
        }
    }

    @Test
    void theIdOfTheUserIsKept() throws Exception {
        try (DefaultCacheManager cacheContainer = new DefaultCacheManager();
             CamelContext context = newContext()) {
            assertThat(addService(context, cacheContainer, "node-1").getId()).isEqualTo("node-1");
        }
    }

    private static CamelContext newContext() {
        CamelContext context = new DefaultCamelContext();
        // this generator has the same ids in each member
        context.setUuidGenerator(new SimpleUuidGenerator());
        return context;
    }

    private static InfinispanEmbeddedClusterService addService(
            CamelContext context, EmbeddedCacheManager cacheContainer, String id)
            throws Exception {
        InfinispanEmbeddedClusterService service = new InfinispanEmbeddedClusterService();
        service.setCacheContainer(cacheContainer);
        service.setId(id);
        service.setLifespan(2);
        context.addService(service);
        context.start();
        return service;
    }
}
