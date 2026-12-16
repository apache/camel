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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.camel.component.kubernetes.cluster.utils.LeaderRecorder;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Test the rebalancing of the partitions between the pods, using a mock server.
 */
public class KubernetesClusterServiceRebalancingTest extends KubernetesClusterServiceTestSupport {

    static Stream<Arguments> rebalancingProvider() {
        return Stream.of(
                // LeaseResourceType, pods, partitions, expected partitions owned, tolerance on owned partitions
                Arguments.of(LeaseResourceType.Lease, 4, 2, 0, 1),
                Arguments.of(LeaseResourceType.Lease, 1, 2, 2, 0),
                Arguments.of(LeaseResourceType.Lease, 2, 2, 1, 0),
                Arguments.of(LeaseResourceType.ConfigMap, 3, 10, 3, 1),
                Arguments.of(LeaseResourceType.Lease, 3, 10, 3, 1),
                Arguments.of(LeaseResourceType.ConfigMap, 6, 23, 3, 1),
                Arguments.of(LeaseResourceType.Lease, 6, 23, 3, 1));
    }

    @ParameterizedTest
    @MethodSource("rebalancingProvider")
    public void testRebalancing(LeaseResourceType type, int pods, int partitions, int expectedPartitionsPerPod, int tolerance) {
        Map<String, List<LeaderRecorder>> recorders = createCluster(type, pods, partitions);
        context.start();

        waitForAllLeaders(recorders, leaders -> {
            Map<String, Long> counts = leaders.values().stream()
                    .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));

            for (Long count : counts.values()) {
                if (count < expectedPartitionsPerPod || count > expectedPartitionsPerPod + tolerance) {
                    return false;
                }
            }
            return true;
        }, 30, TimeUnit.SECONDS);
    }

    private Map<String, List<LeaderRecorder>> createCluster(LeaseResourceType type, int pods, int partitions) {
        Map<String, List<LeaderRecorder>> recorders = new HashMap<>();
        for (int i = 0; i < partitions; i++) {
            String partitionName = "partition-" + i;
            recorders.put(partitionName, new ArrayList<>());
            for (int j = 0; j < pods; j++) {
                recorders.get(partitionName).add(addMember("mypod-" + j, partitionName, type, true));
            }
        }
        return recorders;
    }

    private void waitForAllLeaders(
            Map<String, List<LeaderRecorder>> partitionRecorders,
            Predicate<Map<String, String>> condition, long time, TimeUnit unit) {
        Awaitility.waitAtMost(time, unit).until(() -> {
            Map<String, String> leaders = new HashMap<>();
            for (Map.Entry<String, List<LeaderRecorder>> entry : partitionRecorders.entrySet()) {
                String leader = null;
                for (LeaderRecorder recorder : entry.getValue()) {
                    String partitionLeader = recorder.getCurrentLeader();
                    if (partitionLeader == null || isCurrentLeader(leader, partitionLeader)) {
                        return false;
                    }
                    leader = partitionLeader;
                }
                if (leader == null) {
                    return false;
                }
                leaders.put(entry.getKey(), leader);
            }
            return condition.test(leaders);
        });
    }
}
