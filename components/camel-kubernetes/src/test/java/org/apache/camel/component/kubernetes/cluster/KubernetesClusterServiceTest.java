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

import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import io.fabric8.kubernetes.api.model.ConfigMapBuilder;
import io.fabric8.kubernetes.api.model.coordination.v1.LeaseBuilder;
import org.apache.camel.component.kubernetes.cluster.utils.ConfigMapLockSimulator;
import org.apache.camel.component.kubernetes.cluster.utils.LeaderRecorder;
import org.apache.camel.component.kubernetes.cluster.utils.LeaseLockSimulator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Test leader election scenarios using a mock server.
 */
public class KubernetesClusterServiceTest extends KubernetesClusterServiceTestSupport {

    @ParameterizedTest
    @EnumSource(LeaseResourceType.class)
    public void testSimpleLeaderElection(LeaseResourceType type) {
        LeaderRecorder mypod1 = addMember("mypod1", type);
        LeaderRecorder mypod2 = addMember("mypod2", type);

        // Add some unhealthy members to verify they are not considered for leadership
        addMember("badpod1", type);
        addMember("badpod2", type);
        addMember("notreadypod1", type);
        addMember("notreadypod2", type);

        context.start();

        mypod1.waitForAnyLeader(5, TimeUnit.SECONDS);
        mypod2.waitForAnyLeader(5, TimeUnit.SECONDS);

        String leader = mypod1.getCurrentLeader();
        assertNotNull(leader);
        assertTrue(leader.startsWith("mypod"));
        assertEquals(mypod2.getCurrentLeader(), leader, "Leaders should be equals");
    }

    @ParameterizedTest
    @EnumSource(LeaseResourceType.class)
    public void testMultipleMembersLeaderElection(LeaseResourceType type) {
        int number = 5;
        List<LeaderRecorder> members
                = IntStream.range(0, number).mapToObj(i -> addMember("mypod" + i, type)).toList();
        context.start();

        for (LeaderRecorder member : members) {
            member.waitForAnyLeader(5, TimeUnit.SECONDS);
        }

        Set<String> leaders = members.stream().map(LeaderRecorder::getCurrentLeader).collect(Collectors.toSet());
        assertEquals(1, leaders.size());
        String leader = leaders.iterator().next();
        assertTrue(leader.startsWith("mypod"));
    }

    @Test
    public void testSimpleLeaderElectionWithExistingConfigMap() {
        this.configMapLockSimulator = new ConfigMapLockSimulator("leaders");
        configMapLockSimulator.setResource(
                new ConfigMapBuilder().withNewMetadata().withNamespace("test").withName("leaders").and().build(), true);

        LeaderRecorder mypod1 = addMember("mypod1", LeaseResourceType.ConfigMap);
        LeaderRecorder mypod2 = addMember("mypod2", LeaseResourceType.ConfigMap);
        context.start();

        mypod1.waitForAnyLeader(10, TimeUnit.SECONDS);
        mypod2.waitForAnyLeader(10, TimeUnit.SECONDS);

        String leader = mypod1.getCurrentLeader();
        assertTrue(leader.startsWith("mypod"));
        assertEquals(mypod2.getCurrentLeader(), leader, "Leaders should be equals");
    }

    @Test
    public void testSimpleLeaderElectionWithExistingLeases() {
        LeaseLockSimulator simulator = new LeaseLockSimulator("leaders-mygroup");
        simulator.setResource(new LeaseBuilder()
                .withNewMetadata().withName("leaders-mygroup").withNamespace("test")
                .and()
                .build(), true);
        this.leaseLockSimulators.put("mygroup", simulator);

        LeaderRecorder mypod1 = addMember("mypod1", "mygroup", LeaseResourceType.Lease);
        LeaderRecorder mypod2 = addMember("mypod2", "mygroup", LeaseResourceType.Lease);
        context.start();

        mypod1.waitForAnyLeader(10, TimeUnit.SECONDS);
        mypod2.waitForAnyLeader(10, TimeUnit.SECONDS);

        String leader = mypod1.getCurrentLeader();
        assertTrue(leader.startsWith("mypod"));
        assertEquals(mypod2.getCurrentLeader(), leader, "Leaders should be equals");
    }

    @ParameterizedTest
    @EnumSource(LeaseResourceType.class)
    public void testLeadershipLoss(LeaseResourceType type) {
        LeaderRecorder mypod1 = addMember("mypod1", type);
        LeaderRecorder mypod2 = addMember("mypod2", type);
        context.start();

        mypod1.waitForAnyLeader(5, TimeUnit.SECONDS);
        mypod2.waitForAnyLeader(5, TimeUnit.SECONDS);

        String firstLeader = mypod1.getCurrentLeader();

        LeaderRecorder formerLeaderRecorder = firstLeader.equals("mypod1") ? mypod1 : mypod2;
        LeaderRecorder formerLoserRecorder = firstLeader.equals("mypod1") ? mypod2 : mypod1;

        refuseRequestsFromPod(firstLeader);
        disconnectPod(firstLeader);

        formerLeaderRecorder.waitForALeaderChange(7, TimeUnit.SECONDS);
        formerLoserRecorder.waitForANewLeader(firstLeader, 7, TimeUnit.SECONDS);

        String secondLeader = formerLoserRecorder.getCurrentLeader();
        assertNotEquals(firstLeader, secondLeader, "The firstLeader should be different from the new one");

        Long lossTimestamp = formerLeaderRecorder.getLastTimeOf(l -> l == null);
        Long gainTimestamp = formerLoserRecorder.getLastTimeOf(secondLeader::equals);

        assertTrue(gainTimestamp >= lossTimestamp + (LEASE_TIME_MILLIS - RENEW_DEADLINE_MILLIS) / 2,
                "At least half distance must elapse from leadership loss and regain (see renewDeadlineSeconds)");
        checkLeadershipChangeDistance((LEASE_TIME_MILLIS - RENEW_DEADLINE_MILLIS) / 2, TimeUnit.MILLISECONDS, mypod1, mypod2);
    }

    @Test
    public void testLeaderKeepsLeadershipAfterFailedLeaseRenewal() {
        LeaderRecorder mypod1 = addMember("mypod1", LeaseResourceType.Lease);
        LeaderRecorder mypod2 = addMember("mypod2", LeaseResourceType.Lease);
        context.start();

        mypod1.waitForAnyLeader(5, TimeUnit.SECONDS);
        mypod2.waitForAnyLeader(5, TimeUnit.SECONDS);

        String leader = mypod1.getCurrentLeader();
        assertNotNull(leader);
        assertEquals(leader, mypod2.getCurrentLeader());

        // the leader can read the lease but the renewal of the lease fails once
        withLockServer(leader, server -> server.setRefuseUpdateRequests(true));
        await().atMost(5, TimeUnit.SECONDS)
                .untilAsserted(() -> withLockServer(leader, server -> assertTrue(server.getRefusedUpdateRequests() > 0)));
        withLockServer(leader, server -> server.setRefuseUpdateRequests(false));

        // the leader keeps renewing the lease, so both pods keep seeing it as the leader
        await().during(LEASE_TIME_MILLIS, TimeUnit.MILLISECONDS).atMost(3 * LEASE_TIME_MILLIS, TimeUnit.MILLISECONDS)
                .untilAsserted(() -> {
                    assertEquals(leader, mypod1.getCurrentLeader());
                    assertEquals(leader, mypod2.getCurrentLeader());
                });
    }

    @Test
    public void testSharedConfigMap() {
        LeaderRecorder a1 = addMember("a1", LeaseResourceType.ConfigMap);
        LeaderRecorder a2 = addMember("a2", LeaseResourceType.ConfigMap);
        LeaderRecorder b1 = addMember("b1", "app2", LeaseResourceType.ConfigMap);
        LeaderRecorder b2 = addMember("b2", "app2", LeaseResourceType.ConfigMap);
        context.start();

        a1.waitForAnyLeader(5, TimeUnit.SECONDS);
        a2.waitForAnyLeader(5, TimeUnit.SECONDS);
        b1.waitForAnyLeader(5, TimeUnit.SECONDS);
        b2.waitForAnyLeader(5, TimeUnit.SECONDS);

        assertNotNull(a1.getCurrentLeader());
        assertTrue(a1.getCurrentLeader().startsWith("a"));
        assertEquals(a1.getCurrentLeader(), a2.getCurrentLeader());
        assertNotNull(b1.getCurrentLeader());
        assertTrue(b1.getCurrentLeader().startsWith("b"));
        assertEquals(b1.getCurrentLeader(), b2.getCurrentLeader());

        assertNotEquals(a1.getCurrentLeader(), b2.getCurrentLeader());
    }
}
