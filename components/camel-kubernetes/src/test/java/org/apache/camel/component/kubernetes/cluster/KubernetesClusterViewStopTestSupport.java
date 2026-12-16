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
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import io.fabric8.kubernetes.api.model.ConfigMap;
import io.fabric8.kubernetes.api.model.coordination.v1.Lease;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.kubernetes.KubernetesConfiguration;
import org.apache.camel.component.kubernetes.cluster.lock.KubernetesLockConfiguration;
import org.apache.camel.component.kubernetes.cluster.utils.ConfigMapLockSimulator;
import org.apache.camel.component.kubernetes.cluster.utils.LeaderRecorder;
import org.apache.camel.component.kubernetes.cluster.utils.LeaseLockSimulator;
import org.apache.camel.component.kubernetes.cluster.utils.LockTestServer;
import org.apache.camel.component.kubernetes.cluster.utils.ResourceLockSimulator;
import org.apache.camel.impl.cluster.ClusteredRoutePolicy;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Shared setup of the tests of the stop of a {@link KubernetesClusterView}, which are split by scenario in several test
 * classes as most of their time is spent waiting for the lease timers, so that they can run concurrently.
 */
abstract class KubernetesClusterViewStopTestSupport extends CamelTestSupport {

    protected static final int LEASE_TIME_MILLIS = 2000;
    protected static final int RENEW_DEADLINE_MILLIS = 1000;
    protected static final int RETRY_PERIOD_MILLIS = 200;
    protected static final String NS = "app";
    protected static final List<String> GROUPS = List.of("group-a", "group-b", "group-c");

    protected ResourceLockSimulator<?> lockSimulator;
    protected final Map<String, LockTestServer<?>> servers = new HashMap<>();
    protected final Map<String, KubernetesClusterService> services = new HashMap<>();
    protected final Map<String, LeaderRecorder> recorders = new HashMap<>();

    @AfterEach
    void shutdownLock() {
        // stop the services first, as they release the lease through the servers
        context.stop();
        servers.values().forEach(s -> {
            try {
                s.destroy();
            } catch (Exception e) {
                // ignore
            }
        });
    }

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    protected KubernetesClusterService startGroups(LeaseResourceType type, Map<String, ResourceLockSimulator<?>> simulators)
            throws Exception {
        return startGroups(type, simulators, false);
    }

    /**
     * Starts one pod that leads all the {@link #GROUPS}, and returns its cluster service. The views are used by the
     * test, or by a route with a {@link ClusteredRoutePolicy} for each group.
     */
    protected KubernetesClusterService startGroups(
            LeaseResourceType type, Map<String, ResourceLockSimulator<?>> simulators, boolean clusteredRoutes)
            throws Exception {
        LockTestServer<?> server = new LockTestServer<>();
        servers.put("mypod1", server);
        server.addPod("mypod1");
        if (type == LeaseResourceType.Lease) {
            for (String group : GROUPS) {
                simulators.put(group, new LeaseLockSimulator("leaders-" + group));
            }
        } else {
            ResourceLockSimulator<?> configMap = new ConfigMapLockSimulator("leaders");
            GROUPS.forEach(group -> simulators.put(group, configMap));
        }
        simulators.values().forEach(server::addSimulator);

        KubernetesClusterService service = new KubernetesClusterService(new KubernetesConfiguration()) {
            @Override
            protected KubernetesConfiguration setConfigDefaults(
                    KubernetesConfiguration configuration, KubernetesLockConfiguration lockConfiguration) {
                // a client for each view, as when the views create their clients from the master URL
                configuration.setKubernetesClient(server.createClient());
                return super.setConfigDefaults(configuration, lockConfiguration);
            }
        };
        service.setNamespace("test");
        service.setPodName("mypod1");
        service.setLeaseDurationMillis(LEASE_TIME_MILLIS);
        service.setRenewDeadlineMillis(RENEW_DEADLINE_MILLIS);
        service.setRetryPeriodMillis(RETRY_PERIOD_MILLIS);
        service.setJitterFactor(1.1);
        service.setLeaseResourceType(type);
        services.put("mypod1", service);
        context().addService(service);
        if (clusteredRoutes) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() throws Exception {
                    for (String group : GROUPS) {
                        from("direct:" + group).routeId(group)
                                .routePolicy(ClusteredRoutePolicy.forNamespace(service, group))
                                .to("mock:" + group);
                    }
                }
            });
        } else {
            for (String group : GROUPS) {
                service.getView(group);
            }
        }
        context.start();

        await().atMost(5, TimeUnit.SECONDS).until(() -> GROUPS.stream().allMatch(service::isLeader));
        for (String group : GROUPS) {
            assertEquals("mypod1", getHolder(type, simulators, group));
        }
        return service;
    }

    protected static String getHolder(LeaseResourceType type, Map<String, ResourceLockSimulator<?>> simulators, String group) {
        Object resource = simulators.get(group).getResource();
        if (type == LeaseResourceType.Lease) {
            Lease lease = (Lease) resource;
            return lease != null && lease.getSpec() != null ? lease.getSpec().getHolderIdentity() : null;
        }
        ConfigMap configMap = (ConfigMap) resource;
        return configMap != null && configMap.getData() != null ? configMap.getData().get("leader.pod." + group) : null;
    }

    protected String startCluster(LeaseResourceType type) {
        lockSimulator = type == LeaseResourceType.Lease
                ? new LeaseLockSimulator("leaders-" + NS) : new ConfigMapLockSimulator("leaders");
        addMember("mypod1", type);
        addMember("mypod2", type);
        context.start();

        recorders.get("mypod1").waitForAnyLeader(5, TimeUnit.SECONDS);
        recorders.get("mypod2").waitForAnyLeader(5, TimeUnit.SECONDS);
        String leader = recorders.get("mypod1").getCurrentLeader();
        await().atMost(5, TimeUnit.SECONDS).until(() -> services.get(leader).isLeader(NS));
        assertEquals(leader, getHolder());
        return leader;
    }

    /**
     * Releases the view of the pod as its last user does (MasterConsumer, ClusteredRoutePolicy), which stops it.
     */
    protected KubernetesClusterView stopView(String pod) throws Exception {
        KubernetesClusterService service = services.get(pod);
        KubernetesClusterView view = (KubernetesClusterView) service.getView(NS);
        // the view was retained once when the recorder was added
        service.releaseView(view);
        service.releaseView(view);
        assertTrue(view.isStopped(), "view should be stopped");
        return view;
    }

    protected String getHolder() {
        Object resource = lockSimulator.getResource();
        if (resource instanceof Lease lease) {
            return lease.getSpec() != null ? lease.getSpec().getHolderIdentity() : null;
        }
        ConfigMap configMap = (ConfigMap) resource;
        return configMap != null && configMap.getData() != null ? configMap.getData().get("leader.pod." + NS) : null;
    }

    protected void addMember(String name, LeaseResourceType type) {
        LockTestServer<?> server = new LockTestServer<>();
        servers.put(name, server);
        KubernetesConfiguration configuration = new KubernetesConfiguration();
        configuration.setKubernetesClient(server.createClient());
        KubernetesClusterService service = new KubernetesClusterService(configuration);
        service.setNamespace("test");
        service.setPodName(name);
        service.setLeaseDurationMillis(LEASE_TIME_MILLIS);
        service.setRenewDeadlineMillis(RENEW_DEADLINE_MILLIS);
        service.setRetryPeriodMillis(RETRY_PERIOD_MILLIS);
        service.setJitterFactor(1.1);
        service.setLeaseResourceType(type);
        try {
            context().addService(service);
            LeaderRecorder recorder = new LeaderRecorder();
            service.getView(NS).addEventListener(recorder);
            recorders.put(name, recorder);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        services.put(name, service);

        for (LockTestServer<?> s : servers.values()) {
            for (String pod : servers.keySet()) {
                s.addPod(pod);
            }
            s.addSimulator(lockSimulator);
        }
    }
}
