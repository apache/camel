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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.apache.camel.dsl.jbang.core.common.outdated.Versions;
import org.apache.camel.tooling.model.ReleaseModel;

/**
 * The versions an integration can be upgraded to: the newest release of each major.minor line from its own one on.
 */
public final class UpgradeTargets {

    private UpgradeTargets() {
    }

    /**
     * The versions to upgrade to, the oldest first.
     *
     * @param from     the Camel version in use
     * @param releases the known releases
     * @param cli      the Camel version of the Camel CLI, which can be a release its catalog does not have yet; may be
     *                 null
     */
    public static List<String> of(String from, List<ReleaseModel> releases, String cli) {
        Map<String, String> newest = new TreeMap<>(Versions::compare);
        List<String> versions = new ArrayList<>();
        releases.forEach(r -> versions.add(r.getVersion()));
        versions.add(cli);
        for (String v : versions) {
            String line = Versions.lineOf(v);
            if (line != null && Versions.isStable(v) && Versions.compare(v, from) > 0) {
                newest.merge(line, v, (a, b) -> Versions.compare(a, b) >= 0 ? a : b);
            }
        }
        return List.copyOf(newest.values());
    }

    /**
     * The version to upgrade to by default: the one of the Camel CLI, as {@code camel update run} does, else the newest
     * one.
     *
     * @param  targets the versions to upgrade to
     * @param  cli     the Camel version of the Camel CLI; may be null
     * @return         the version, or null when there is none
     */
    public static String defaultOf(List<String> targets, String cli) {
        if (targets.isEmpty()) {
            return null;
        }
        return cli != null && targets.contains(cli) ? cli : targets.get(targets.size() - 1);
    }
}
