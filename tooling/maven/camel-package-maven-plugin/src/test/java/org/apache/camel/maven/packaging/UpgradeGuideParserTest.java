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
package org.apache.camel.maven.packaging;

import java.util.List;
import java.util.Map;

import org.apache.camel.tooling.model.UpgradeGuideEntryModel;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UpgradeGuideParserTest {

    private static final String BREAKING = "\n\n[.upgrade-impact-breaking]#Breaking#\n\n";
    private static final String BEHAVIOR = "\n\n[.upgrade-impact-behavior]#Behavior change#\n\n";
    private static final String DEPRECATION = "\n\n[.upgrade-impact-deprecation]#Deprecation#\n\n";

    private final UpgradeGuideParser parser = new UpgradeGuideParser(
            List.of("camel-ftp", "camel-file", "camel-kafka", "camel-core", "camel-cxf-soap", "camel-cxf-rest",
                    "camel-core-languages"),
            Map.of("Split", "split", "Multicast", "multicast", "Recipient List", "recipientList"),
            List.of("4.22.0", "4.22.1", "4.24.0"));

    private List<UpgradeGuideEntryModel> parse(String version, String adoc) {
        return parser.parse(version, "camel-4x-upgrade-guide-" + version.replace('.', '_'), "= Guide\n\n" + adoc).entries();
    }

    private UpgradeGuideEntryModel entry(String heading) {
        List<UpgradeGuideEntryModel> entries
                = parse("4.24", "== Upgrading Camel 4.23 to 4.24\n\n=== " + heading + BEHAVIOR + "Text.\n");
        assertThat(entries).hasSize(1);
        return entries.get(0);
    }

    @Test
    void entry() {
        UpgradeGuideEntryModel entry = parse("4.24", """
                == Upgrading Camel 4.23 to 4.24

                === camel-ftp - sftp uses the `name` as given

                [.upgrade-impact-breaking]#Breaking#

                The *sftp* component uses the name. It did not before.

                [source,java]
                ----
                === not a heading
                ----
                """).get(0);

        assertThat(entry.getId()).isEqualTo("4.24/camel-ftp-sftp-uses-the-name-as-given");
        assertThat(entry.getChange()).isEqualTo(entry.getId());
        assertThat(entry.getGuide()).isEqualTo("4.24");
        assertThat(entry.getFrom()).isEqualTo("4.23");
        assertThat(entry.getTo()).isEqualTo("4.24");
        assertThat(entry.getTitle()).isEqualTo("camel-ftp - sftp uses the name as given");
        assertThat(entry.getGroup()).isNull();
        assertThat(entry.getComponents()).containsExactly("camel-ftp");
        assertThat(entry.getKind()).isEqualTo("change");
        assertThat(entry.getImpact()).isEqualTo("breaking");
        assertThat(entry.isBreaking()).isTrue();
        assertThat(entry.getSummary()).isEqualTo("The sftp component uses the name.");
        assertThat(entry.getText()).isEqualTo("""
                The **sftp** component uses the name. It did not before.

                ```java
                === not a heading
                ```""");
        assertThat(entry.getUrl()).isEqualTo("https://camel.apache.org/manual/camel-4x-upgrade-guide-4_24.html"
                                             + "#_camel_ftp_sftp_uses_the_name_as_given");
        assertThat(parser.problems()).isEmpty();
    }

    @Test
    void components() {
        assertThat(entry("camel-file / camel-ftp, camel-kafka and camel-core - x").getComponents())
                .containsExactly("camel-file", "camel-ftp", "camel-kafka", "camel-core");
        assertThat(entry("camel-kafka (consumer) - y").getComponents()).containsExactly("camel-kafka");
        assertThat(entry("camel-cxf - z").getComponents()).containsExactly("camel-cxf-soap", "camel-cxf-rest");
        assertThat(entry("Camel CLI - camel run").getComponents()).containsExactly("camel-jbang");
        assertThat(entry("Jackson 3 - camel-kafka - v").getComponents()).containsExactly("camel-kafka");
        assertThat(entry("Jackson 3 - Camel CLI - w").getComponents()).containsExactly("camel-jbang");
        assertThat(entry("Spring Boot 4.2").getComponents()).isEmpty();
    }

    @Test
    void eips() {
        assertThat(entry("Recipient List, Split and Multicast EIP").getEips())
                .containsExactly("multicast", "recipientList", "split");
        assertThat(entry("camel-core - Split: the size of the last group").getEips()).containsExactly("split");
        assertThat(entry("camel-core - Split a file").getEips()).isEmpty();
    }

    @Test
    void kind() {
        assertThat(entry("camel-kafka - the x option (Deprecation)").getKind()).isEqualTo("deprecation");
        assertThat(entry("camel-kafka - the x option is deprecated").getKind()).isEqualTo("deprecation");
        List<UpgradeGuideEntryModel> entries
                = parse("4.23", "== Upgrading Camel 4.22 to 4.23\n\n=== camel-foo - removed" + BREAKING
                                + "Gone.\n\n=== camel-kafka - x" + DEPRECATION + "Old.\n");
        assertThat(entries).extracting(UpgradeGuideEntryModel::getKind).containsExactly("removal", "deprecation");
        parser.link();
        // the name of a removed component is fine
        assertThat(parser.problems()).isEmpty();
    }

    @Test
    void groups() {
        List<UpgradeGuideEntryModel> entries
                = parse("4.24", "== Upgrading Camel 4.23 to 4.24\n\n=== camel-core - EIPs" + BREAKING + "All of them.\n\n"
                                + "==== Split EIP\n\nOne.\n\n==== camel-kafka - own" + BEHAVIOR + "Two.\n\n"
                                + "=== Breaking Changes\n\n==== camel-ftp - x" + BREAKING + "Three.\n");

        assertThat(entries).extracting(UpgradeGuideEntryModel::getTitle)
                .containsExactly("camel-core - EIPs", "Split EIP", "camel-kafka - own", "camel-ftp - x");
        assertThat(entries).extracting(UpgradeGuideEntryModel::getGroup)
                .containsExactly(null, "camel-core - EIPs", "camel-core - EIPs", "Breaking Changes");
        assertThat(entries).extracting(UpgradeGuideEntryModel::getImpact)
                .containsExactly("breaking", "breaking", "behavior", "breaking");
        assertThat(entries.get(1).getComponents()).containsExactly("camel-core");
        assertThat(entries.get(2).getComponents()).containsExactly("camel-kafka");
        assertThat(parser.problems()).isEmpty();
    }

    @Test
    void listOfRemovedComponents() {
        List<UpgradeGuideEntryModel> entries
                = parse("4.24", "== Upgrading Camel 4.23 to 4.24\n\n== Removed deprecated components" + BREAKING
                                + "These are removed:\n\n- `camel-foo`\n- `camel-bar`\n");

        assertThat(entries).extracting(UpgradeGuideEntryModel::getId)
                .containsExactly("4.24/camel-foo-removed", "4.24/camel-bar-removed");
        assertThat(entries).allSatisfy(e -> {
            assertThat(e.getKind()).isEqualTo("removal");
            assertThat(e.getTo()).isEqualTo("4.24");
            assertThat(e.getUrl()).endsWith("#_removed_deprecated_components");
        });
        assertThat(entries.get(0).getComponents()).containsExactly("camel-foo");
    }

    @Test
    void sameTitleTwice() {
        List<UpgradeGuideEntryModel> entries
                = parse("4.24", "== Upgrading Camel 4.23 to 4.24\n\n=== camel-kafka" + BREAKING + "One.\n\n"
                                + "=== camel-kafka" + BREAKING + "Two.\n");

        assertThat(entries).extracting(UpgradeGuideEntryModel::getId).containsExactly("4.24/camel-kafka", "4.24/camel-kafka-2");
        assertThat(entries.get(1).getUrl()).endsWith("#_camel_kafka_2");
        assertThat(parser.problems()).singleElement().asString().contains(":11: a second entry with the same title");
    }

    @Test
    void backports() {
        String patch = "== Upgrading from 4.22.0 to 4.22.1\n\n";
        List<UpgradeGuideEntryModel> backports
                = parse("4.22", patch + "=== camel-ftp - names as given" + BEHAVIOR + "A.\n\n"
                                + "=== camel-ftp - other title\n// upgrade-guide-change: 4.24/camel-ftp-wildcards" + BEHAVIOR
                                + "B.\n\n=== camel-kafka - only here" + BEHAVIOR + "C.\n\n"
                                + "=== camel-file - wrong\n// upgrade-guide-change: 4.24/none" + BEHAVIOR + "D.\n\n"
                                + "== Upgrading Camel 4.21 to 4.22\n\n=== camel-kafka - only here" + BEHAVIOR + "E.\n");
        parse("4.24", "== Upgrading Camel 4.23 to 4.24\n\n=== camel-ftp - names as given" + BEHAVIOR + "A.\n\n"
                      + "=== camel-ftp - wildcards" + BEHAVIOR + "B.\n");
        parser.link();

        assertThat(backports).extracting(UpgradeGuideEntryModel::getChange).containsExactly(
                "4.24/camel-ftp-names-as-given", "4.24/camel-ftp-wildcards",
                // the minor entry of its own guide is older than the patch release
                "4.22.1/camel-kafka-only-here", "4.22.1/camel-file-wrong", "4.22/camel-kafka-only-here");
        assertThat(backports.get(1).getImpact()).isEqualTo("behavior");
        assertThat(backports.get(1).getText()).isEqualTo("B.");
        assertThat(parser.problems()).hasSize(2)
                .anyMatch(p -> p.endsWith("no entry of a newer minor release has the title: camel-kafka - only here"))
                .anyMatch(p -> p.endsWith("upgrade-guide-change names no entry of a minor release: 4.24/none"));
    }

    @Test
    void backportThatIsItsOwnChange() {
        List<UpgradeGuideEntryModel> entries = parse("4.22", "== Upgrading from 4.22.0 to 4.22.1\n\n"
                                                             + "=== camel-ftp - names as given\n// upgrade-guide-change: own"
                                                             + BEHAVIOR + "Only a part.\n");
        parse("4.24", "== Upgrading Camel 4.23 to 4.24\n\n=== camel-ftp - names as given" + BEHAVIOR + "All of it.\n");
        parser.link();

        assertThat(entries).singleElement().satisfies(e -> {
            assertThat(e.getChange()).isEqualTo("4.22.1/camel-ftp-names-as-given");
            assertThat(e.getText()).isEqualTo("Only a part.");
        });
        assertThat(parser.problems()).isEmpty();
    }

    @Test
    void backportOfAnOldGuideIsOnlyAWarning() {
        parse("4.10", "== Upgrading from 4.10.0 to 4.10.1\n\n=== camel-ftp - only here" + BEHAVIOR + "A.\n");
        parser.link();

        assertThat(parser.problems()).isEmpty();
        assertThat(parser.warnings()).singleElement().asString()
                .endsWith("no entry of a newer minor release has the title: camel-ftp - only here");
    }

    @Test
    void removedOrDeprecatedModuleIsNoFamily() {
        UpgradeGuideParser parser = new UpgradeGuideParser(List.of("camel-splunk-hec"), Map.of(), List.of());
        List<UpgradeGuideEntryModel> entries = parser.parse(
                "4.24", "camel-4x-upgrade-guide-4_24",
                "= Guide\n\n== Upgrading Camel 4.23 to 4.24\n\n=== camel-splunk - x" + BEHAVIOR + "A.\n\n"
                                                       + "=== camel-splunk - removed" + BREAKING + "B.\n\n"
                                                       + "=== camel-splunk - deprecated" + DEPRECATION + "B.\n\n"
                                                       + "=== camel-splunk - removed, together with x" + BREAKING + "C.\n")
                .entries();

        assertThat(entries).extracting(UpgradeGuideEntryModel::getComponents).containsExactly(
                List.of("camel-splunk-hec"), List.of("camel-splunk"), List.of("camel-splunk"),
                List.of("camel-splunk"));
    }

    @Test
    void familyOfComponents() {
        UpgradeGuideParser parser = new UpgradeGuideParser(
                List.of("camel-aws2-s3", "camel-aws-xray", "camel-awsome", "camel-fory"), Map.of(), List.of());
        List<UpgradeGuideEntryModel> entries = parser.parse(
                "4.24", "camel-4x-upgrade-guide-4_24",
                "= Guide\n\n== Upgrading Camel 4.23 to 4.24\n\n=== camel-aws - credentials" + BEHAVIOR + "A.\n\n"
                                                       + "=== camel-aws2 - requests" + BEHAVIOR + "B.\n\n"
                                                       + "=== camel-fury - renamed to camel-fory" + BREAKING + "C.\n")
                .entries();
        parser.link();

        assertThat(entries).extracting(UpgradeGuideEntryModel::getComponents).containsExactly(
                List.of("camel-aws-xray", "camel-aws2-s3"), List.of("camel-aws2-s3"), List.of("camel-fury"));
        assertThat(parser.problems()).isEmpty();
    }

    @Test
    void mistakes() {
        parse("4.22", "== Upgrading from 4.10.0 to 4.10.1\n\nNo changes\n\n"
                      + "== Upgrading from 4.22.8 to 4.22.9\n\nNo changes\n\n"
                      + "== Upgrading Camel 4.21 to 4.22\n\n"
                      + "=== camel-kafka removal" + BREAKING + "A.\n\n"
                      + "=== camel-nope - x\n\nB.\n\n"
                      + "=== camel-file - potential breaking change" + BEHAVIOR + "C.\n\n"
                      + "=== camel-ftp - y\n\n[.upgrade-impact-odd]#Odd#\n\nD.\n\n"
                      + "=== camel-ftp - empty\n");
        parser.link();

        assertThat(parser.problems()).extracting(p -> p.replaceFirst("^camel-4x-upgrade-guide-4_22\\.adoc(:\\d+)?: ", ""))
                .containsExactlyInAnyOrder(
                        "a section of another release: 4.10.0 to 4.10.1",
                        "a section for a version that is not released: 4.22.9",
                        "no section for the released version 4.22.1",
                        "no ' - ' between the component and what changed: camel-kafka removal",
                        "no impact marker: camel-nope - x",
                        "not an artifact of Camel: camel-nope",
                        "the heading says it is a breaking change, the impact marker does not: "
                                                                + "camel-file - potential breaking change",
                        "an unknown impact marker: odd",
                        "a heading with no text: camel-ftp - empty");
    }

    @Test
    void blockThatIsNotClosed() {
        assertThatThrownBy(() -> parse("4.24", "== Upgrading Camel 4.23 to 4.24\n\n=== camel-ftp - x\n\n----\ncode\n"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("camel-4x-upgrade-guide-4_24.adoc:7: the ---- block is not closed");
    }
}
