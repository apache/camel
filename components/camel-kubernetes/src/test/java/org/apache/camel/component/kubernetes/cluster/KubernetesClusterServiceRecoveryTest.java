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
 * Test the recovery of the leader election after failures, using a mock server.
 */
public class KubernetesClusterServiceRecoveryTest extends KubernetesClusterServiceTestSupport {

    @ParameterizedTest
    @EnumSource(LeaseResourceType.class)
    public void testRecoveryAfterFailure(LeaseResourceType type) throws Exception {
        LeaderRecorder mypod1 = addMember("mypod1", type);
        LeaderRecorder mypod2 = addMember("mypod2", type);
        context.start();

        mypod1.waitForAnyLeader(5, TimeUnit.SECONDS);
        mypod2.waitForAnyLeader(5, TimeUnit.SECONDS);

        String firstLeader = mypod1.getCurrentLeader();

        LeaderRecorder firstLeaderRecorder = firstLeader.equals("mypod1") ? mypod1 : mypod2;
        for (int i = 0; i < 3; i++) {
            // the leader cannot reach the API server: it gives up the leadership locally at the renew deadline
            refuseRequestsFromPod(firstLeader);
            await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> assertNull(firstLeaderRecorder.getCurrentLeader()));
            // and takes the leadership back once the API server answers again (the lease is still its own)
            allowRequestsFromPod(firstLeader);
            await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
                assertEquals(firstLeader, mypod1.getCurrentLeader());
                assertEquals(firstLeader, mypod2.getCurrentLeader());
            });
        }

        // the other pod did not take over the leadership meanwhile, and does not do it later when the lease is renewed
        await().during(LEASE_TIME_MILLIS, TimeUnit.MILLISECONDS).atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            assertEquals(firstLeader, mypod1.getCurrentLeader());
            assertEquals(firstLeader, mypod2.getCurrentLeader());
        });
    }
}
