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
package org.apache.camel.component.infinispan.remote.cluster;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A cluster service without an id gets a generated one. No view is created, so no Infinispan server is needed.
 */
class InfinispanRemoteClusterServiceIdTest {

    @Test
    void anIdIsGeneratedWhenThereIsNone() throws Exception {
        assertThat(idOf(null)).isNotBlank().isNotEqualTo(idOf(null));
        assertThat(idOf("node-1")).isEqualTo("node-1");
    }

    private static String idOf(String id) throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            InfinispanRemoteClusterService service = new InfinispanRemoteClusterService();
            service.setHosts("localhost:11222");
            service.setId(id);
            context.addService(service);
            context.start();
            return service.getId();
        }
    }
}
