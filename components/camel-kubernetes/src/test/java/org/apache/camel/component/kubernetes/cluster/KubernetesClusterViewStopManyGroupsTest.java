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

import org.apache.camel.component.kubernetes.cluster.utils.LockTestServer;
import org.apache.camel.component.kubernetes.cluster.utils.ResourceLockSimulator;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stopping the cluster service that leads many groups waits at most once for an API server that stopped answering.
 */
class KubernetesClusterViewStopManyGroupsTest extends KubernetesClusterViewStopTestSupport {

    @ParameterizedTest
    @EnumSource(LeaseResourceType.class)
    void testStopOfManyGroupsWaitsOnceForAnApiServerThatStoppedAnswering(LeaseResourceType type) throws Exception {
        Map<String, ResourceLockSimulator<?>> simulators = new HashMap<>();
        KubernetesClusterService service = startGroups(type, simulators);
        // the API server answers only after a long delay from now on: the groups share one renew deadline, so the
        // stop of the first group waits for its release until the renew deadline, and the next groups do not wait
        servers.get("mypod1").setDelayRequests(5L * RENEW_DEADLINE_MILLIS);
        long start = System.nanoTime();
        service.stop();
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertTrue(millis < 2L * RENEW_DEADLINE_MILLIS, "The stop of " + GROUPS.size() + " groups took " + millis + " ms");
        for (String group : GROUPS) {
            assertTrue(service.getView(group).isStopped());
            assertFalse(service.getView(group).getLocalMember().isLeader());
            // not released, so the lease is kept until the pod is no longer ready, as before
            assertEquals("mypod1", getHolder(type, simulators, group));
        }
    }

    @ParameterizedTest
    @EnumSource(LeaseResourceType.class)
    void testStopOfManyGroupsDoesNotWaitWhenTheLastLookupFailed(LeaseResourceType type) throws Exception {
        Map<String, ResourceLockSimulator<?>> simulators = new HashMap<>();
        KubernetesClusterService service = startGroups(type, simulators);
        // the API server fails the lookups (the test client does not try a failed request again, while the default
        // client does so for a while first): the leadership is lost locally once the renew deadline has passed
        LockTestServer<?> server = servers.get("mypod1");
        server.setRefuseRequests(true);
        await().atMost(5, TimeUnit.SECONDS).until(() -> GROUPS.stream().noneMatch(service::isLeader));
        // and then answers only after a long delay: the groups do not try to release the lease, so the stop does not
        // wait for the API server (a release that is tried would wait until the renew deadline)
        server.setDelayRequests(5L * RENEW_DEADLINE_MILLIS);
        long start = System.nanoTime();
        service.stop();
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        // a release that is tried waits until the renew deadline, so the stop would take at least that long
        assertTrue(millis < RENEW_DEADLINE_MILLIS, "The stop of " + GROUPS.size() + " groups took " + millis + " ms");
        for (String group : GROUPS) {
            assertTrue(service.getView(group).isStopped());
            assertEquals("mypod1", getHolder(type, simulators, group));
        }
    }
}
