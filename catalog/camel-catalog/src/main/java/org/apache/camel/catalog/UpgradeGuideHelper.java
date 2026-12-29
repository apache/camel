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
package org.apache.camel.catalog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.tooling.model.UpgradeGuideEntryModel;

/**
 * Finds the entries of the upgrade guides that apply to an upgrade from one Camel version to another, so every tool
 * lists the same entries.
 * <p/>
 * A version has the entries of the minor releases up to its own, and those of the patch releases of its own line up to
 * itself. An upgrade brings the changes that the target version has and the version in use does not have. A change that
 * was backported to the version in use is thus not listed again.
 *
 * @since 4.25
 */
public final class UpgradeGuideHelper {

    private UpgradeGuideHelper() {
    }

    /**
     * The entries that apply to an upgrade, one per change.
     *
     * @param  all  all the entries, from {@link CamelCatalog#camelUpgradeGuideEntries()}
     * @param  from the version in use, such as 4.18.2
     * @param  to   the version to upgrade to, such as 4.22.3
     * @return      the entries, in the order of the guides; empty when the target is not newer than the version in use
     */
    public static List<UpgradeGuideEntryModel> entries(List<UpgradeGuideEntryModel> all, String from, String to) {
        return compare(version(from), version(to)) >= 0 ? List.of() : difference(all, to, from);
    }

    /**
     * The entries of the changes that the version in use has, and the target version of an upgrade does not have: fixes
     * that were backported to the line of the version in use, and went into a later patch release of the target line.
     *
     * @param  all  all the entries, from {@link CamelCatalog#camelUpgradeGuideEntries()}
     * @param  from the version in use, such as 4.18.6
     * @param  to   the version to upgrade to, such as 4.22.2
     * @return      the entries, in the order of the guides; empty when the target is not newer than the version in use
     */
    public static List<UpgradeGuideEntryModel> missing(List<UpgradeGuideEntryModel> all, String from, String to) {
        return compare(version(from), version(to)) >= 0 ? List.of() : difference(all, from, to);
    }

    /** The entries of the changes that one version has and the other does not have. */
    private static List<UpgradeGuideEntryModel> difference(List<UpgradeGuideEntryModel> all, String has, String hasNot) {
        Map<String, UpgradeGuideEntryModel> answer = changes(all, version(has));
        answer.keySet().removeAll(changes(all, version(hasNot)).keySet());
        return new ArrayList<>(answer.values());
    }

    /**
     * The changes a version has, each with its entry: that of the patch release when there is one, as its text is about
     * that line, else that of the minor release.
     */
    private static Map<String, UpgradeGuideEntryModel> changes(List<UpgradeGuideEntryModel> all, int[] version) {
        Map<String, UpgradeGuideEntryModel> answer = new LinkedHashMap<>();
        for (UpgradeGuideEntryModel entry : all) {
            int[] to = version(entry.getTo());
            boolean patch = to[2] > 0;
            if (patch) {
                if (to[0] == version[0] && to[1] == version[1] && to[2] <= version[2]) {
                    answer.put(entry.getChange(), entry);
                }
            } else if (compare(to, version) <= 0) {
                answer.putIfAbsent(entry.getChange(), entry);
            }
        }
        return answer;
    }

    /** The major, minor and patch number of a version; a qualifier such as -SNAPSHOT is ignored. */
    private static int[] version(String version) {
        int[] answer = new int[3];
        String[] parts = version.trim().split("[-+]")[0].split("\\.");
        try {
            for (int i = 0; i < answer.length && i < parts.length; i++) {
                answer[i] = Integer.parseInt(parts[i]);
            }
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Not a Camel version: " + version, e);
        }
        return answer;
    }

    private static int compare(int[] a, int[] b) {
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) {
                return Integer.compare(a[i], b[i]);
            }
        }
        return 0;
    }
}
