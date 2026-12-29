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

import java.util.List;

import org.apache.camel.tooling.model.UpgradeGuideEntryModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The upgrade from 4.18.2 to 4.22.3 is the example of design/upgrade-guides-as-data.adoc.
 */
public class UpgradeGuideHelperTest {

    private static final List<UpgradeGuideEntryModel> ALL = List.of(
            entry("4.18.1/backported", "4.19/backported"),
            entry("4.18.3/only-4.18", null),
            entry("4.18.6/sftp", "4.24/sftp"),
            entry("4.18/old", null),
            entry("4.19/backported", null),
            entry("4.20/camel-jbang", null),
            entry("4.21/camel-jbang", null),
            entry("4.22.3/sftp", "4.24/sftp"),
            entry("4.22.10/late", "4.23/late"),
            entry("4.22/new", null),
            entry("4.23/late", null),
            entry("4.24/sftp", null));

    private static UpgradeGuideEntryModel entry(String id, String change) {
        UpgradeGuideEntryModel entry = new UpgradeGuideEntryModel();
        entry.setId(id);
        entry.setChange(change != null ? change : id);
        entry.setTo(id.substring(0, id.indexOf('/')));
        return entry;
    }

    private static List<String> entries(String from, String to) {
        return UpgradeGuideHelper.entries(ALL, from, to).stream().map(UpgradeGuideEntryModel::getId).toList();
    }

    private static List<String> missing(String from, String to) {
        return UpgradeGuideHelper.missing(ALL, from, to).stream().map(UpgradeGuideEntryModel::getId).toList();
    }

    @Test
    public void upgradeToAnotherLine() {
        // the backport in 4.18.1 is not listed again, and the sftp change has the text of the 4.22 line
        assertEquals(List.of("4.20/camel-jbang", "4.21/camel-jbang", "4.22.3/sftp", "4.22/new"),
                entries("4.18.2", "4.22.3"));
        // 4.18.0 does not have the backport
        assertEquals(List.of("4.19/backported", "4.20/camel-jbang", "4.21/camel-jbang", "4.22.3/sftp", "4.22/new"),
                entries("4.18.0", "4.22.3"));
    }

    @Test
    public void upgradeToAPatchRelease() {
        assertEquals(List.of("4.18.3/only-4.18"), entries("4.18.2", "4.18.5"));
        // the versions are compared as numbers
        assertEquals(List.of(), entries("4.22.3", "4.22.9"));
        assertEquals(List.of("4.22.10/late"), entries("4.22.9", "4.22.10"));
    }

    @Test
    public void upgradeFromALineThatHasTheChange() {
        assertEquals(List.of("4.23/late"), entries("4.22.3", "4.24.0"));
        assertEquals(List.of(), entries("4.22.10", "4.24.0-SNAPSHOT"));
    }

    @Test
    public void changesTheTargetDoesNotHave() {
        // the fix is in 4.18.6, and went into 4.22.3
        assertEquals(List.of("4.18.3/only-4.18", "4.18.6/sftp"), missing("4.18.6", "4.22.2"));
        assertEquals(List.of("4.18.3/only-4.18"), missing("4.18.6", "4.22.3"));
    }

    @Test
    public void downgrade() {
        assertEquals(List.of(), entries("4.22.3", "4.18.6"));
        assertEquals(List.of(), entries("4.22.3", "4.22.3"));
        assertEquals(List.of(), missing("4.22.3", "4.18.6"));
    }

    @Test
    public void notAVersion() {
        assertThrows(IllegalArgumentException.class, () -> entries("latest", "4.22.3"));
    }
}
