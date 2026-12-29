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
package org.apache.camel.dsl.jbang.core.common.upgrade;

import java.util.List;

import org.apache.camel.tooling.model.ReleaseModel;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UpgradeTargetsTest {

    private final List<ReleaseModel> releases
            = List.of(release("4.18.1"), release("4.18.10"), release("4.18.9"), release("4.17.0"), release("4.22.1"),
                    release("4.24.0"));

    @Test
    void theNewestReleaseOfEachLineFromTheOneInUse() {
        assertThat(UpgradeTargets.of("4.18.2", releases, null)).containsExactly("4.18.10", "4.22.1", "4.24.0");
        assertThat(UpgradeTargets.of("4.18.10", releases, null)).containsExactly("4.22.1", "4.24.0");
        assertThat(UpgradeTargets.of("4.24.0", releases, null)).isEmpty();
        assertThat(UpgradeTargets.of("4.25.0-SNAPSHOT", releases, null)).isEmpty();
    }

    @Test
    void theVersionOfTheCliIsATargetWhenItIsARelease() {
        assertThat(UpgradeTargets.of("4.22.0", releases, "4.25.0")).containsExactly("4.22.1", "4.24.0", "4.25.0");
        assertThat(UpgradeTargets.of("4.22.0", releases, "4.25.0-SNAPSHOT")).containsExactly("4.22.1", "4.24.0");
    }

    @Test
    void theDefaultIsTheVersionOfTheCliElseTheNewest() {
        List<String> targets = List.of("4.18.10", "4.22.1", "4.24.0");

        assertThat(UpgradeTargets.defaultOf(targets, "4.22.1")).isEqualTo("4.22.1");
        assertThat(UpgradeTargets.defaultOf(targets, "4.25.0-SNAPSHOT")).isEqualTo("4.24.0");
        assertThat(UpgradeTargets.defaultOf(targets, null)).isEqualTo("4.24.0");
        assertThat(UpgradeTargets.defaultOf(List.of(), "4.24.0")).isNull();
    }

    private static ReleaseModel release(String version) {
        ReleaseModel model = new ReleaseModel();
        model.setVersion(version);
        return model;
    }
}
