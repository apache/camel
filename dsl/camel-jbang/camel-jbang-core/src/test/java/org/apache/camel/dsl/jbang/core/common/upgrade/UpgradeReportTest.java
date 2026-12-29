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

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport.Advisory;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport.Component;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport.Note;
import org.apache.camel.tooling.model.ReleaseModel;
import org.apache.camel.tooling.model.SecurityAdvisoryModel;
import org.apache.camel.tooling.model.UpgradeGuideEntryModel;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UpgradeReportTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 29);

    private final CamelCatalog catalog = new DefaultCamelCatalog(true);
    private final List<ReleaseModel> releases = new ArrayList<>(
            List.of(
                    release("4.18.2", "lts", "2027-02-16", "17,21"), release("4.18.6", "lts", "2027-02-16", "17,21"),
                    release("4.23.0", null, null, "17,21,25"), release("4.24.0", null, null, "21,25")));
    private final List<SecurityAdvisoryModel> advisories = new ArrayList<>();
    private final List<UpgradeGuideEntryModel> entries = new ArrayList<>();

    @Test
    void notesOfWhatIsUsedComeFirstByImpact() {
        entry("4.19", "camel-core - a", "behavior", "camel-core");
        entry("4.19", "camel-kafka - b", "info", "camel-kafka");
        entry("4.20", "camel-ftp - c", "breaking", "camel-ftp");
        entry("4.20", "Something general", "breaking");
        entry("4.21", "camel-kafka - d", "breaking", "camel-kafka");
        entry("4.25", "camel-kafka - later", "breaking", "camel-kafka");

        UpgradeReport report = report("4.18.2", "4.24.0", "camel-kafka");

        assertThat(report.notes()).extracting(n -> n.entry().getTitle())
                .containsExactly("camel-kafka - d", "camel-kafka - b", "Something general", "camel-core - a");
        assertThat(report.notes()).extracting(Note::camel).containsExactly(false, false, true, true);
        assertThat(report.total()).isEqualTo(5);
    }

    @Test
    void aDependencyOnCamelCoreDoesNotMakeItsNotesTheOnesOfTheProject() {
        entry("4.19", "camel-core - a", "behavior", "camel-core");

        assertThat(report("4.18.2", "4.24.0", "camel-core").notes()).extracting(Note::camel).containsExactly(true);
    }

    @Test
    void removedAndDeprecatedComponents() {
        entry("4.23", "camel-irc - removed", "breaking", "camel-irc");
        entry("4.23", "camel-kafka - the x option is removed", "breaking", "camel-kafka");
        entry("4.24", "camel-foo, camel-bar - removed, use camel-kafka", "breaking", "camel-foo", "camel-bar");
        entry("4.25", "camel-ognl - removed", "breaking", "camel-ognl");

        UpgradeReport report = report("4.18.2", "4.24.0", "camel-irc", "camel-kafka", "camel-bar", "camel-ognl");

        assertThat(report.components())
                .containsExactly(new Component("camel-bar", true, "4.24"), new Component("camel-irc", true, "4.23"));
    }

    @Test
    void deprecatedSinceIsTheReleaseOfTheGuide() {
        entry("4.17", "camel-foo - deprecated", "deprecation", "camel-foo");
        entry("4.23", "camel-minio - deprecated", "deprecation", "camel-minio");
        entry("4.23", "camel-kafka - the x option is deprecated", "deprecation", "camel-kafka");

        // the catalog knows that camel-olingo4 is deprecated, but not since when
        assertThat(report("4.18.2", "4.24.0", "camel-foo", "camel-minio", "camel-kafka", "camel-olingo4").components())
                .containsExactlyInAnyOrder(new Component("camel-foo", false, "4.17"),
                        new Component("camel-minio", false, "4.23"), new Component("camel-olingo4", false, null));
        // it was deprecated after the target
        assertThat(report("4.18.2", "4.18.6", "camel-minio").components()).isEmpty();
    }

    @Test
    void advisoriesThatAffectTheVersionInUse() {
        advisory("CVE-1", "LOW", "4.18.0 before 4.18.3", "4.18.3 and 4.21.0", "camel-kafka");
        advisory("CVE-2", "CRITICAL", "4.18.0 before 4.18.6", "4.18.6", "camel-core");
        advisory("CVE-3", "HIGH", "4.18.0 before 4.18.6", "4.18.6", "camel-ftp");
        advisory("CVE-4", "HIGH", "4.10.0 before 4.10.2", "4.10.2", "camel-kafka");
        advisory("CVE-5", "MEDIUM", "4.18.0 before 4.18.6", "4.18.6");

        UpgradeReport report = report("4.18.2", "4.18.3", "camel-kafka");

        assertThat(report.advisories()).extracting(a -> a.model().getCve()).containsExactly("CVE-2", "CVE-5", "CVE-1");
        assertThat(report.advisories()).extracting(Advisory::fixed).containsExactly(false, false, true);
        assertThat(report.advisories()).extracting(Advisory::upgrade).containsExactly("4.18.6", "4.18.6", "4.18.3");
    }

    @Test
    void advisoriesOfSubprojectsAreNotAboutTheProject() {
        advisory("CVE-1", "HIGH", "From 4.0.0 before 4.22.1.", "4.22.1").setSummary("Karavan project file names");
        advisory("CVE-2", "HIGH", "From 4.0.0 before 4.22.1.", "4.22.1").setSummary("Camel K tenant");
        advisory("CVE-3", "HIGH", "From 4.0.0 before 4.22.1.", "4.22.1").setSummary("A Camel key store");

        assertThat(report("4.18.2", "4.24.0").advisories()).extracting(a -> a.model().getCve()).containsExactly("CVE-3");
    }

    @Test
    void javaOfAnUnknownReleaseIsTheOneBeforeIt() {
        UpgradeReport report = report("4.18.2", "4.25.0");

        assertThat(report.javaFrom()).isEqualTo(17);
        assertThat(report.javaTo()).isEqualTo(21);
        assertThat(report.needsNewerJava()).isTrue();
        assertThat(report("4.18.2", "4.23.0").needsNewerJava()).isFalse();
    }

    @Test
    void theChangesTheTargetDoesNotHaveYet() {
        UpgradeGuideEntryModel minor = entry("4.24", "camel-kafka - a", "behavior", "camel-kafka");
        UpgradeGuideEntryModel patch = entry("4.18.6", "camel-kafka - a", "behavior", "camel-kafka");
        patch.setChange(minor.getChange());
        // not linked to a minor release: nothing tells whether the target has it
        entry("4.18.5", "camel-kafka - b", "behavior", "camel-kafka");

        UpgradeReport report = report("4.18.6", "4.23.0", "camel-kafka");

        assertThat(report.notes()).isEmpty();
        assertThat(report.missing()).extracting(n -> n.entry().getTo()).containsExactly("4.18.6");
    }

    @Test
    void json() {
        entry("4.19", "camel-kafka - a", "breaking", "camel-kafka");
        advisory("CVE-1", "LOW", "4.18.0 before 4.18.3", "4.18.3", "camel-kafka");
        UpgradeReport report = report("4.18.2", "4.24.0", "camel-kafka");

        JsonObject doc = report.toJson(false);

        assertThat(doc.getString("from")).isEqualTo("4.18.2");
        assertThat(((JsonObject) doc.get("release")).getString("newerPatch")).isEqualTo("4.18.6");
        assertThat((JsonArray) doc.get("artifacts")).containsExactly("camel-kafka");
        JsonObject note = (JsonObject) ((JsonArray) doc.get("notes")).get(0);
        assertThat(note).containsEntry("impact", "breaking").containsEntry("scope", "component").doesNotContainKey("text");
        JsonObject advisory = (JsonObject) ((JsonArray) doc.get("advisories")).get(0);
        assertThat(advisory).containsEntry("cve", "CVE-1").containsEntry("fixed", true);
        note = (JsonObject) ((JsonArray) report.toJson(true).get("notes")).get(0);
        assertThat(note).containsEntry("text", "The text");
    }

    @Test
    void dataOfANewerCatalogKeepsWhatOnlyTheOlderOneHas() {
        UpgradeData older = new UpgradeData(
                List.of(release("4.24.0", null, null, "21")), List.of(), List.of(entry("4.24", "a", "info")));
        UpgradeData newer = new UpgradeData(
                List.of(release("4.24.0", null, null, "21,25"), release("4.25.0", null, null, "21")), List.of(), List.of());

        UpgradeData merged = newer.with(older);

        assertThat(merged.releases()).extracting(ReleaseModel::getJdk).containsExactly("21,25", "21");
        assertThat(merged.entries()).hasSize(1);
    }

    private UpgradeReport report(String from, String to, String... artifacts) {
        return UpgradeReport.of(from, to, Set.of(artifacts), catalog, new UpgradeData(releases, advisories, entries), TODAY);
    }

    private UpgradeGuideEntryModel entry(String to, String title, String impact, String... components) {
        UpgradeGuideEntryModel entry = new UpgradeGuideEntryModel();
        entry.setId(to + "/" + title);
        entry.setChange(entry.getId());
        entry.setTo(to);
        entry.setTitle(title);
        entry.setImpact(impact);
        entry.setKind("change");
        entry.setText("The text");
        entry.setComponents(List.of(components));
        entries.add(entry);
        return entry;
    }

    private SecurityAdvisoryModel advisory(String cve, String severity, String affected, String fixed, String... components) {
        SecurityAdvisoryModel model = new SecurityAdvisoryModel();
        model.setCve(cve);
        model.setSeverity(severity);
        model.setAffected(affected);
        model.setFixed(fixed);
        model.setComponents(List.of(components));
        advisories.add(model);
        return model;
    }

    private static ReleaseModel release(String version, String kind, String eol, String jdk) {
        ReleaseModel model = new ReleaseModel();
        model.setVersion(version);
        model.setKind(kind);
        model.setEol(eol);
        model.setJdk(jdk);
        return model;
    }
}
