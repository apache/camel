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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.tooling.model.ReleaseModel;
import org.apache.camel.tooling.model.SecurityAdvisoryModel;
import org.apache.camel.tooling.model.UpgradeGuideEntryModel;

/**
 * What a catalog knows about the Camel releases: the releases, the security advisories and the entries of the upgrade
 * guides.
 */
public record UpgradeData(
        List<ReleaseModel> releases, List<SecurityAdvisoryModel> advisories, List<UpgradeGuideEntryModel> entries) {

    public static UpgradeData of(CamelCatalog catalog) {
        return new UpgradeData(
                catalog.camelReleases(), catalog.camelSecurityAdvisories(), catalog.camelUpgradeGuideEntries());
    }

    /** This data, with what only an older catalog has, such as the upgrade guides when this one has none. */
    public UpgradeData with(UpgradeData older) {
        return new UpgradeData(
                merge(releases, older.releases, ReleaseModel::getVersion),
                merge(advisories, older.advisories, SecurityAdvisoryModel::getCve),
                merge(entries, older.entries, UpgradeGuideEntryModel::getId));
    }

    private static <T> List<T> merge(List<T> newer, List<T> older, Function<T, String> id) {
        List<T> answer = new ArrayList<>(newer);
        Set<String> ids = new HashSet<>();
        newer.forEach(t -> ids.add(id.apply(t)));
        older.stream().filter(t -> !ids.contains(id.apply(t))).forEach(answer::add);
        return answer;
    }
}
