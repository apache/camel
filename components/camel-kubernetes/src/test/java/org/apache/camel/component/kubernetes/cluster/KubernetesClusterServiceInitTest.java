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
package org.apache.camel.component.kubernetes.cluster;

import org.apache.camel.component.kubernetes.KubernetesConfiguration;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests that masterUrl, namespace and connectionTimeout set directly on {@link KubernetesClusterService} are applied to
 * the resulting {@link KubernetesConfiguration} regardless of whether the service was constructed with an explicit
 * configuration object (CAMEL-27910).
 */
class KubernetesClusterServiceInitTest {

    @Test
    void namespaceAppliedWhenNoExplicitConfiguration() throws Exception {
        // CAMEL-27910: when configuration == null (no-arg constructor), masterUrl/namespace/connectionTimeout
        // were not propagated — a fresh empty KubernetesConfiguration was used without picking them up.
        KubernetesClusterService service = new KubernetesClusterService();
        service.setNamespace("test-ns");
        service.setMasterUrl("http://my-master:8080");
        service.setConnectionTimeout(5000);
        service.setPodName("mypod");
        service.setLeaseDurationMillis(2000);
        service.setRenewDeadlineMillis(1000);
        service.setRetryPeriodMillis(200);
        service.setJitterFactor(1.1);

        try (DefaultCamelContext ctx = new DefaultCamelContext()) {
            service.setCamelContext(ctx);
            service.init();

            KubernetesConfiguration cfg = service.getConfiguration();
            assertEquals("test-ns", cfg.getNamespace(),
                    "namespace must be propagated into the configuration even when no KubernetesConfiguration was set explicitly");
            assertEquals("http://my-master:8080", cfg.getMasterUrl(),
                    "masterUrl must be propagated into the configuration even when no KubernetesConfiguration was set explicitly");
            assertEquals(Integer.valueOf(5000), cfg.getConnectionTimeout(),
                    "connectionTimeout must be propagated into the configuration even when no KubernetesConfiguration was set explicitly");
        }
    }

    @Test
    void namespaceAppliedWhenExplicitConfiguration() throws Exception {
        // Existing behaviour must not regress: when configuration != null, fields are still applied
        KubernetesConfiguration baseConfig = new KubernetesConfiguration();

        KubernetesClusterService service = new KubernetesClusterService(baseConfig);
        service.setNamespace("test-ns");
        service.setMasterUrl("http://my-master:8080");
        service.setPodName("mypod");
        service.setLeaseDurationMillis(2000);
        service.setRenewDeadlineMillis(1000);
        service.setRetryPeriodMillis(200);
        service.setJitterFactor(1.1);

        try (DefaultCamelContext ctx = new DefaultCamelContext()) {
            service.setCamelContext(ctx);
            service.init();

            KubernetesConfiguration cfg = service.getConfiguration();
            assertEquals("test-ns", cfg.getNamespace(),
                    "namespace must be propagated when an explicit configuration is set");
            assertEquals("http://my-master:8080", cfg.getMasterUrl(),
                    "masterUrl must be propagated when an explicit configuration is set");
        }
    }
}
