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

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.camel.component.kubernetes.cluster.utils.ResourceLockSimulator;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stopping the CamelContext with clustered routes waits at most once for an API server that stopped answering.
 */
class KubernetesClusterViewStopClusteredRoutesTest extends KubernetesClusterViewStopTestSupport {

    @ParameterizedTest
    @EnumSource(LeaseResourceType.class)
    void testContextStopWithClusteredRoutesWaitsOnceForAnApiServerThatStoppedAnswering(LeaseResourceType type)
            throws Exception {
        Map<String, ResourceLockSimulator<?>> simulators = new HashMap<>();
        KubernetesClusterService service = startGroups(type, simulators, true);
        // when the CamelContext stops, each clustered route releases its view, which stops it, before the cluster
        // service stops: these views share one renew deadline too
        servers.get("mypod1").setDelayRequests(5L * RENEW_DEADLINE_MILLIS);
        long start = System.nanoTime();
        context.stop();
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertTrue(millis < 2L * RENEW_DEADLINE_MILLIS, "The stop of " + GROUPS.size() + " groups took " + millis + " ms");
        for (String group : GROUPS) {
            assertEquals("mypod1", getHolder(type, simulators, group));
        }
    }
}
