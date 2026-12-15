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
package org.apache.camel.cluster;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.apache.camel.support.cluster.AbstractCamelClusterService;
import org.apache.camel.support.cluster.AbstractCamelClusterView;
import org.apache.camel.support.cluster.ClusterServiceSelectors;
import org.apache.camel.support.cluster.RebalancingCamelClusterService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The rebalancing cluster service exposes the order, the attributes and the type of the service it wraps, so the
 * selectors and unwrap see the wrapped service.
 */
public class RebalancingClusterServiceDelegationTest {

    @Test
    public void testOrder() {
        TestClusterService delegate = new TestClusterService("node-1");
        delegate.setOrder(5);

        assertEquals(5, rebalancing(delegate).getOrder());
    }

    @Test
    public void testAttributes() {
        TestClusterService delegate = new TestClusterService("node-1");
        delegate.setAttribute("zone", "a");

        assertEquals(Map.of("zone", "a"), rebalancing(delegate).getAttributes());
    }

    @Test
    public void testUnwrap() {
        TestClusterService delegate = new TestClusterService("node-1");
        RebalancingCamelClusterService service = rebalancing(delegate);

        assertSame(service, service.unwrap(RebalancingCamelClusterService.class));
        assertSame(service, service.unwrap(CamelPreemptiveClusterService.class));
        assertSame(delegate, service.unwrap(TestClusterService.class));
    }

    @Test
    public void testSelectByOrder() {
        TestClusterService first = new TestClusterService("node-1");
        first.setOrder(1);
        TestClusterService second = new TestClusterService("node-2");
        second.setOrder(2);
        RebalancingCamelClusterService wrapped = rebalancing(first);

        Optional<CamelClusterService> selected
                = new ClusterServiceSelectors.SelectByOrder().select(List.of(second, wrapped));

        assertSame(wrapped, selected.orElseThrow());
    }

    @Test
    public void testSelectByAttribute() {
        TestClusterService delegate = new TestClusterService("node-1");
        delegate.setAttribute("zone", "a");
        RebalancingCamelClusterService wrapped = rebalancing(delegate);

        Optional<CamelClusterService> selected = new ClusterServiceSelectors.SelectByAttribute("zone", "a")
                .select(List.of(new TestClusterService("node-2"), wrapped));

        assertSame(wrapped, selected.orElseThrow());
    }

    // *********************************
    // Helpers
    // *********************************

    private static RebalancingCamelClusterService rebalancing(CamelPreemptiveClusterService delegate) {
        return new RebalancingCamelClusterService(delegate, TimeUnit.HOURS.toMillis(1));
    }

    private static final class TestClusterService extends AbstractCamelClusterService<AbstractCamelClusterView>
            implements CamelPreemptiveClusterService {

        TestClusterService(String id) {
            super(id);
        }

        @Override
        protected AbstractCamelClusterView createView(String namespace) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CamelPreemptiveClusterView getView(String namespace) throws Exception {
            return (CamelPreemptiveClusterView) super.getView(namespace);
        }
    }
}
