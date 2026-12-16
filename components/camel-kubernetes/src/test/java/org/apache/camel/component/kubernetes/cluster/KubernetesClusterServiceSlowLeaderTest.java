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

import org.apache.camel.component.kubernetes.cluster.utils.LeaderRecorder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Test the leader election when the leader is slow to answer, using a mock server.
 */
public class KubernetesClusterServiceSlowLeaderTest extends KubernetesClusterServiceTestSupport {

    @ParameterizedTest
    @EnumSource(LeaseResourceType.class)
    public void testSlowLeaderLosingLeadershipOnlyInternally(LeaseResourceType type) {
        LeaderRecorder mypod1 = addMember("mypod1", type);
        LeaderRecorder mypod2 = addMember("mypod2", type);
        context.start();

        mypod1.waitForAnyLeader(5, TimeUnit.SECONDS);
        mypod2.waitForAnyLeader(5, TimeUnit.SECONDS);

        String firstLeader = mypod1.getCurrentLeader();

        LeaderRecorder formerLeaderRecorder = firstLeader.equals("mypod1") ? mypod1 : mypod2;
        LeaderRecorder formerLoserRecorder = firstLeader.equals("mypod1") ? mypod2 : mypod1;

        delayRequestsFromPod(firstLeader, 10, TimeUnit.SECONDS);

        await().atMost(LEASE_TIME_MILLIS, TimeUnit.MILLISECONDS)
                .untilAsserted(() -> assertNull(formerLeaderRecorder.getCurrentLeader()));
        assertEquals(firstLeader, formerLoserRecorder.getCurrentLeader());
    }
}
