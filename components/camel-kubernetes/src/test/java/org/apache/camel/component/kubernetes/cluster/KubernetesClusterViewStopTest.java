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

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stopping a {@link KubernetesClusterView} (its last user releases it, or the cluster service stops) gives up the
 * leadership of the pod: the view no longer reports it, the listeners are told, and the lease is released so another
 * pod takes over.
 */
class KubernetesClusterViewStopTest extends KubernetesClusterViewStopTestSupport {

    @ParameterizedTest
    @EnumSource(LeaseResourceType.class)
    void testStoppedViewReleasesLeadership(LeaseResourceType type) throws Exception {
        String leader = startCluster(type);
        String other = leader.equals("mypod1") ? "mypod2" : "mypod1";
        KubernetesClusterView view = stopView(leader);

        // the stopped view no longer reports the leadership, and its listeners are told
        assertFalse(view.getLocalMember().isLeader());
        assertTrue(view.getLeader().isEmpty());
        assertFalse(services.get(leader).isLeader(NS));
        assertNull(recorders.get(leader).getCurrentLeader());
        // the lease no longer names the pod (which is still ready), so the other pod takes over (the other pod may
        // have taken the lease already, so the lease is not expected to be empty here)
        assertNotEquals(leader, getHolder());
        recorders.get(other).waitForLeader(other::equals, 3L * LEASE_TIME_MILLIS, TimeUnit.MILLISECONDS);
        assertTrue(services.get(other).isLeader(NS));
        assertEquals(other, getHolder());
        assertFalse(services.get(leader).isLeader(NS));
    }

    @ParameterizedTest
    @EnumSource(LeaseResourceType.class)
    void testRestartedViewDoesNotReportStaleLeadership(LeaseResourceType type) throws Exception {
        String leader = startCluster(type);
        String other = leader.equals("mypod1") ? "mypod2" : "mypod1";
        stopView(leader);
        recorders.get(other).waitForLeader(other::equals, 3L * LEASE_TIME_MILLIS, TimeUnit.MILLISECONDS);

        // the view is used again (such as a clustered route added again) while the API server cannot be reached
        servers.get(leader).setRefuseRequests(true);
        KubernetesClusterView restarted = (KubernetesClusterView) services.get(leader).getView(NS);
        assertTrue(restarted.isStarted());
        await().during(2L * LEASE_TIME_MILLIS, TimeUnit.MILLISECONDS)
                .atMost(3L * LEASE_TIME_MILLIS, TimeUnit.MILLISECONDS)
                .until(() -> !restarted.getLocalMember().isLeader() && services.get(other).isLeader(NS));
    }

    @ParameterizedTest
    @EnumSource(LeaseResourceType.class)
    void testStopWhenTheLeaseCannotBeReleased(LeaseResourceType type) throws Exception {
        String leader = startCluster(type);
        String other = leader.equals("mypod1") ? "mypod2" : "mypod1";
        servers.get(leader).setRefuseUpdateRequests(true);
        KubernetesClusterView view = stopView(leader);

        // the failure is logged: the view is stopped and no longer reports the leadership, but the lease is kept
        assertTrue(view.isStopped());
        assertFalse(view.getLocalMember().isLeader());
        assertNull(recorders.get(leader).getCurrentLeader());
        assertEquals(leader, getHolder());

        // until the pod is no longer ready
        servers.values().forEach(s -> s.removePod(leader));
        recorders.get(other).waitForLeader(other::equals, 3L * LEASE_TIME_MILLIS + 2000, TimeUnit.MILLISECONDS);
        assertFalse(services.get(leader).isLeader(NS));
    }

    @ParameterizedTest
    @EnumSource(LeaseResourceType.class)
    void testStopGivesUpTheReleaseAfterTheRenewDeadline(LeaseResourceType type) throws Exception {
        String leader = startCluster(type);
        // the API server answers the leader pod only after a long delay (the Kubernetes client would also try a failed
        // request again, by default up to 10 times): the stop and the release together wait the renew deadline at most
        servers.get(leader).setDelayRequests(5L * RENEW_DEADLINE_MILLIS);
        long start = System.nanoTime();
        KubernetesClusterView view = stopView(leader);
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertTrue(millis < 2L * RENEW_DEADLINE_MILLIS, "The stop took " + millis + " ms");
        assertFalse(view.getLocalMember().isLeader());
        assertNull(recorders.get(leader).getCurrentLeader());
        // the release was given up, so the lease is kept until the pod is no longer ready, as before
        assertEquals(leader, getHolder());
    }

    @ParameterizedTest
    @EnumSource(LeaseResourceType.class)
    void testStopBeforeTheLeadershipTakesEffectKeepsTheLease(LeaseResourceType type) throws Exception {
        String leader = startCluster(type);
        String other = leader.equals("mypod1") ? "mypod2" : "mypod1";

        // the leader is no longer ready: the other pod takes the lease, and waits for the lease duration before it
        // acts as leader, so that the old leader has given up the leadership
        servers.values().forEach(s -> s.removePod(leader));
        await().atMost(LEASE_TIME_MILLIS, TimeUnit.MILLISECONDS).until(() -> other.equals(getHolder()));
        assertFalse(services.get(other).isLeader(NS));

        // stopped while waiting: the lease is kept, as an empty lease would let a pod take it over at once
        KubernetesClusterView view = stopView(other);
        assertFalse(view.getLocalMember().isLeader());
        assertEquals(other, getHolder());
    }
}
