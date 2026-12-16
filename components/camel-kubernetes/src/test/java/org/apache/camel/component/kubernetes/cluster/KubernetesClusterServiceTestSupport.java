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

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.cluster.CamelPreemptiveClusterService;
import org.apache.camel.component.kubernetes.KubernetesConfiguration;
import org.apache.camel.component.kubernetes.cluster.utils.ConfigMapLockSimulator;
import org.apache.camel.component.kubernetes.cluster.utils.LeaderRecorder;
import org.apache.camel.component.kubernetes.cluster.utils.LeaseLockSimulator;
import org.apache.camel.component.kubernetes.cluster.utils.LockTestServer;
import org.apache.camel.component.kubernetes.cluster.utils.ResourceLockSimulator;
import org.apache.camel.support.cluster.RebalancingCamelClusterService;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Shared setup of the leader election tests using a mock server, which are split by scenario in several test classes as
 * most of their time is spent waiting for the lease timers, so that they can run concurrently.
 */
abstract class KubernetesClusterServiceTestSupport extends CamelTestSupport {

    protected static final int LEASE_TIME_MILLIS = 2000;
    protected static final int RENEW_DEADLINE_MILLIS = 1000;
    protected static final int RETRY_PERIOD_MILLIS = 200;
    protected static final double JITTER_FACTOR = 1.1;

    protected ConfigMapLockSimulator configMapLockSimulator;
    protected Map<String, LeaseLockSimulator> leaseLockSimulators = new HashMap<>();

    protected Map<String, LockTestServer<?>> lockServers = new HashMap<>();

    protected Map<String, CamelPreemptiveClusterService> clusterServices = new HashMap<>();

    @AfterEach
    public void shutdownLock() {
        for (LockTestServer<?> server : this.lockServers.values()) {
            try {
                server.destroy();
            } catch (Exception e) {
                // can happen in case of delay
            }
        }
        this.lockServers = new HashMap<>();
        configMapLockSimulator = null;
        leaseLockSimulators = new HashMap<>();
        clusterServices = new HashMap<>();
    }

    protected boolean isCurrentLeader(String leader, String partitionLeader) {
        return leader != null && !leader.equals(partitionLeader);
    }

    protected void withLockServer(String pod, Consumer<LockTestServer<?>> consumer) {
        consumer.accept(this.lockServers.get(pod));
    }

    protected void delayRequestsFromPod(String pod, long delay, TimeUnit unit) {
        withLockServer(pod, server -> server.setDelayRequests(TimeUnit.MILLISECONDS.convert(delay, unit)));
    }

    protected void refuseRequestsFromPod(String pod) {
        withLockServer(pod, server -> server.setRefuseRequests(true));
    }

    protected void allowRequestsFromPod(String pod) {
        withLockServer(pod, server -> server.setRefuseRequests(false));
    }

    protected void disconnectPod(String pod) {
        for (LockTestServer<?> server : this.lockServers.values()) {
            server.removePod(pod);
        }
    }

    protected void connectPod(String pod) {
        for (LockTestServer<?> server : this.lockServers.values()) {
            server.addPod(pod);
        }
    }

    protected void connectSimulator(ResourceLockSimulator<?> lockSimulator) {
        for (LockTestServer<?> server : this.lockServers.values()) {
            server.addSimulator(lockSimulator);
        }
    }

    protected void checkLeadershipChangeDistance(long minimum, TimeUnit unit, LeaderRecorder... recorders) {
        List<LeaderRecorder.LeadershipInfo> infos = Arrays.stream(recorders).flatMap(lr -> lr.getLeadershipInfo().stream())
                .sorted(Comparator.comparingLong(LeaderRecorder.LeadershipInfo::getChangeTimestamp))
                .toList();

        LeaderRecorder.LeadershipInfo currentLeaderLastSeen = null;
        for (LeaderRecorder.LeadershipInfo info : infos) {
            if (currentLeaderLastSeen == null || currentLeaderLastSeen.getLeader() == null) {
                currentLeaderLastSeen = info;
            } else {
                if (Objects.equals(info.getLeader(), currentLeaderLastSeen.getLeader())) {
                    currentLeaderLastSeen = info;
                } else if (isCurrentLeader(info.getLeader(), currentLeaderLastSeen.getLeader())) {
                    // switch
                    long delay = info.getChangeTimestamp() - currentLeaderLastSeen.getChangeTimestamp();
                    assertTrue(delay >= TimeUnit.MILLISECONDS.convert(minimum, unit),
                            "Lease time not elapsed between switch, minimum=" + TimeUnit.MILLISECONDS.convert(minimum, unit)
                                                                                      + ", found=" + delay);
                    currentLeaderLastSeen = info;
                }
            }
        }
    }

    protected LeaderRecorder addMember(String name, LeaseResourceType type) {
        return addMember(name, "app", type);
    }

    protected LeaderRecorder addMember(String name, String namespace, LeaseResourceType type) {
        return addMember(name, namespace, type, false);
    }

    protected LeaderRecorder addMember(String name, String namespace, LeaseResourceType type, boolean rebalancing) {
        ResourceLockSimulator<?> lockSimulator;
        switch (type) {
            case ConfigMap:
                if (this.configMapLockSimulator == null) {
                    this.configMapLockSimulator = new ConfigMapLockSimulator("leaders");
                }
                lockSimulator = this.configMapLockSimulator;
                break;
            case Lease:
                if (!this.leaseLockSimulators.containsKey(namespace)) {
                    this.leaseLockSimulators.put(namespace, new LeaseLockSimulator("leaders-" + namespace));
                }
                lockSimulator = this.leaseLockSimulators.get(namespace);
                break;
            default:
                throw new IllegalArgumentException("Unsupported LeaseResourceType " + type);
        }

        if (!this.lockServers.containsKey(name)) {
            this.lockServers.put(name, new LockTestServer<>());
        }
        LockTestServer<?> lockServer = this.lockServers.get(name);

        CamelPreemptiveClusterService member = clusterServices.get(name);
        if (member == null) {
            KubernetesConfiguration configuration = new KubernetesConfiguration();
            configuration.setKubernetesClient(lockServer.createClient());

            KubernetesClusterService service = new KubernetesClusterService(configuration);
            service.setNamespace("test");
            service.setPodName(name);
            service.setLeaseDurationMillis(LEASE_TIME_MILLIS);
            service.setRenewDeadlineMillis(RENEW_DEADLINE_MILLIS);
            service.setRetryPeriodMillis(RETRY_PERIOD_MILLIS);
            service.setJitterFactor(JITTER_FACTOR);
            service.setLeaseResourceType(type);

            if (rebalancing) {
                member = new RebalancingCamelClusterService(service, RETRY_PERIOD_MILLIS);
            } else {
                member = service;
            }

            try {
                context().addService(member);
            } catch (Exception ex) {
                throw new RuntimeCamelException(ex);
            }

            clusterServices.put(name, member);
        }

        LeaderRecorder recorder = new LeaderRecorder();
        try {
            member.getView(namespace).addEventListener(recorder);
        } catch (Exception ex) {
            throw new RuntimeCamelException(ex);
        }

        for (String pod : this.lockServers.keySet()) {
            connectPod(pod);
            connectSimulator(lockSimulator);
        }

        return recorder;
    }

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }
}
