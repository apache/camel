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
package org.apache.camel.main;

import org.apache.camel.cluster.CamelClusterService;
import org.apache.camel.cluster.CamelClusterView;
import org.apache.camel.support.cluster.AbstractCamelClusterService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

class MainClusterServiceTest {

    @Test
    void testTypeWithDash() throws Exception {
        // such as camel.cluster.jgroups-raft
        MyClusterService service = assertInstanceOf(MyClusterService.class, start("camel.cluster.my-test.", true));
        assertEquals("a", service.getId());
        assertEquals("orders", service.getClusterName());
    }

    @Test
    void testTypeInCamelCase() throws Exception {
        MyClusterService service = assertInstanceOf(MyClusterService.class, start("camel.cluster.myTest.", true));
        assertEquals("a", service.getId());
        assertEquals("orders", service.getClusterName());
    }

    @Test
    void testDisabled() throws Exception {
        assertNull(start("camel.cluster.my-test.", false));
    }

    private static CamelClusterService start(String prefix, boolean enabled) throws Exception {
        Main main = new Main();
        try {
            main.addInitialProperty(prefix + "enabled", String.valueOf(enabled));
            main.addInitialProperty(prefix + "id", "a");
            main.addInitialProperty(prefix + "cluster-name", "orders");
            main.start();
            return main.getCamelContext().hasService(CamelClusterService.class);
        } finally {
            main.stop();
        }
    }

    public static class MyClusterService extends AbstractCamelClusterService<CamelClusterView> {

        private String clusterName;

        public String getClusterName() {
            return clusterName;
        }

        public void setClusterName(String clusterName) {
            this.clusterName = clusterName;
        }

        @Override
        protected CamelClusterView createView(String namespace) {
            throw new UnsupportedOperationException();
        }
    }
}
