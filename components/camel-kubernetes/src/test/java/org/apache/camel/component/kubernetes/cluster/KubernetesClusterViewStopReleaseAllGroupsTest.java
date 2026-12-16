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

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Route;
import org.apache.camel.component.kubernetes.cluster.utils.ResourceLockSimulator;
import org.apache.camel.support.LifecycleStrategySupport;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Stopping the CamelContext releases the lease of all the groups, even when the routes take long to shut down.
 */
class KubernetesClusterViewStopReleaseAllGroupsTest extends KubernetesClusterViewStopTestSupport {

    @ParameterizedTest
    @EnumSource(LeaseResourceType.class)
    void testContextStopReleasesAllGroupsWhenTheTimeBetweenTheirStopsIsLong(LeaseResourceType type) throws Exception {
        Map<String, ResourceLockSimulator<?>> simulators = new HashMap<>();
        startGroups(type, simulators, true);
        // the routes are shut down one after another, and each one takes longer than the renew deadline after it has
        // released its view (like the graceful shutdown of routes): only the time that the views spend in their stop
        // counts against the renew deadline that they share, so every group still releases its lease
        context.addLifecycleStrategy(new LifecycleStrategySupport() {
            @Override
            public void onRoutesRemove(Collection<Route> routes) {
                try {
                    new CountDownLatch(1).await(RENEW_DEADLINE_MILLIS * 3L / 2, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        context.stop();

        for (String group : GROUPS) {
            assertNull(getHolder(type, simulators, group), "The lease of " + group + " should be released");
        }
    }
}
