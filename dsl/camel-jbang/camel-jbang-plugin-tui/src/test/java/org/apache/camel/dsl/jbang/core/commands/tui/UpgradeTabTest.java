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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.KeyModifiers;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.catalog.cve.CveScan;
import org.apache.camel.catalog.cve.Dependency;
import org.apache.camel.catalog.cve.OsvClient;
import org.apache.camel.catalog.cve.VulnerabilitySource;
import org.apache.camel.dsl.jbang.core.commands.update.ProjectUpgradeCheck;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeCves;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeData;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeLibraries;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport;
import org.apache.camel.tooling.maven.MavenArtifactDescriptor;
import org.apache.camel.tooling.maven.MavenDownloaderImpl;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.tooling.model.ReleaseModel;
import org.apache.camel.tooling.model.SecurityAdvisoryModel;
import org.apache.camel.tooling.model.UpgradeGuideEntryModel;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-27352: the Upgrade tab, what an upgrade of the integration to a newer Camel version brings.
 */
class UpgradeTabTest {

    private final CamelCatalog catalog = new DefaultCamelCatalog(true);
    private final List<String> asked = new ArrayList<>();
    private final List<ReleaseModel> releases = List.of(
            release("4.18.2", "17,21"), release("4.18.6", "17,21"), release("4.24.0", "21,25"));
    private final List<SecurityAdvisoryModel> advisories = new ArrayList<>();
    private final List<UpgradeGuideEntryModel> entries = new ArrayList<>();
    private IntegrationInfo info;
    private MonitorContext ctx;
    private UpgradeTab tab;

    @BeforeEach
    void setUp() {
        Theme.resetForTesting();
        info = new IntegrationInfo();
        info.pid = "1234";
        info.name = "orders";
        info.camelVersion = "4.18.2";
        ctx = new MonitorContext(new AtomicReference<>(List.of(info)), new AtomicReference<>(List.of()));
        ctx.selectedPid = "1234";
        ctx.askAiCallback = new MonitorContext.AskAi() {
            @Override
            public void fixProblem(Path file, int line, String problem, String lineText) {
                asked.add("fix: " + problem);
            }

            @Override
            public void ask(String question) {
                asked.add(question);
            }
        };
        tab = new UpgradeTab(ctx);

        SecurityAdvisoryModel advisory = new SecurityAdvisoryModel();
        advisory.setCve("CVE-2026-1");
        advisory.setSeverity("HIGH");
        advisory.setSummary("Kafka headers are not filtered");
        advisory.setAffected("4.18.0 before 4.18.6");
        advisory.setFixed("4.18.6");
        advisory.setComponents(List.of("camel-kafka"));
        advisories.add(advisory);
        entry("4.20", "camel-kafka - The offset is a long", "breaking", "Use a `long`.", "camel-kafka");
        entry("4.21", "camel-kafka - A new default", "behavior", "The default is changed.", "camel-kafka");
        entry("4.22", "The way routes start", "breaking", "Routes start later.");
        entry("4.23", "A note about logging", "info", "Nothing to do.");
        entry("4.23", "camel-ftp - Not used here", "breaking", "Not listed.", "camel-ftp");
    }

    @Test
    void showsTheSummaryTheRowsAndTheTextOfTheSelectedOne() {
        load(null);

        String screen = TuiTestHelper.renderToString(tab, 150, 40);
        assertThat(screen)
                .contains("Upgrade 4.18.2 → 4.24.0 (2 of 2)")
                .contains("Camel 4.24.0 needs Java 21 or newer (Camel 4.18.2: Java 17)")
                .contains("Security advisories: 1 (fixed: 1) · Components: 0 removed, 0 deprecated")
                .contains("Notes about what it uses: 1 breaking, 1 other · Notes about Camel itself: 1 breaking, 1 other")
                .contains("4 of 5 - 1 about Camel itself are not breaking (a to list)")
                .contains("security high", "Kafka headers are not filtered", "Affected: 4.18.0 before 4.18.6")
                .doesNotContain("A note about logging", "Not used here");

        tab.navigateDown();
        assertThat(TuiTestHelper.renderToString(tab, 150, 40)).contains("Use a long.");
    }

    @Test
    void theMostImportantRowsAreFirst() {
        load(null);

        assertThat(tab.visibleItems()).extracting(UpgradeItem::title)
                .containsExactly("Kafka headers are not filtered", "The offset is a long", "A new default",
                        "The way routes start");
        tab.handleKeyEvent(KeyEvent.ofChar('a'));
        assertThat(tab.visibleItems()).extracting(UpgradeItem::title).endsWith("A note about logging").hasSize(5);
    }

    @Test
    void filterAndSort() {
        load(null);

        tab.setFilter("breaking");
        assertThat(tab.visibleItems()).extracting(UpgradeItem::release).containsExactly("4.20", "4.22");
        tab.setFilter("security");
        assertThat(tab.visibleItems()).extracting(UpgradeItem::about).containsExactly("CVE-2026-1");
        tab.setFilter("nothing-has-this");
        assertThat(TuiTestHelper.renderToString(tab, 150, 40)).contains("No matching rows");
        assertThat(tab.handleEscape()).isTrue();

        tab.handleKeyEvent(KeyEvent.ofChar('s'));
        assertThat(tab.visibleItems()).extracting(UpgradeItem::release).containsExactly("4.18.6", "4.20", "4.21", "4.22");
        tab.handleKeyEvent(KeyEvent.ofChar('S'));
        assertThat(tab.visibleItems()).extracting(UpgradeItem::release).containsExactly("4.22", "4.21", "4.20", "4.18.6");
    }

    @Test
    void anotherTarget() {
        load("4.18.6");

        assertThat(TuiTestHelper.renderToString(tab, 150, 40))
                .contains("Upgrade 4.18.2 → 4.18.6 (1 of 2)")
                .contains("The same Java version as before is enough")
                .doesNotContain("The offset is a long");
    }

    @Test
    void noNewerRelease() {
        info.camelVersion = "4.24.0";
        load(null);

        assertThat(TuiTestHelper.renderToString(tab, 150, 40))
                .contains("No newer Camel release is known to this Camel CLI").contains("Nothing to tell");
        assertThat(tab.handleKeyEvent(KeyEvent.ofChar('t'))).isTrue();
        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.F8, KeyModifiers.SHIFT));
        assertThat(asked).isEmpty();
    }

    @Test
    void anotherIntegrationDropsTheReport() {
        load(null);
        tab.onIntegrationChanged();

        assertThat(tab.visibleItems()).isEmpty();
        assertThat(TuiTestHelper.renderToString(tab, 150, 40)).contains("Checking the upgrade...");
    }

    @Test
    void planWithAi() {
        load(null);
        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.F8, KeyModifiers.SHIFT));

        assertThat(asked).singleElement().asString()
                .startsWith("Plan the upgrade of the running integration orders from Camel 4.18.2 to 4.24.0.\n"
                            + "It uses: camel-kafka.\n")
                .contains("Camel 4.24.0 needs Java 21 or newer; Camel 4.18.2 needs Java 17.\n")
                .contains("Security advisories of Camel that the upgrade fixes: 1.\n")
                .contains("Breaking changes in what it uses (1):\n- 4.20: camel-kafka - The offset is a long\n")
                .contains("Changed behavior in what it uses (1):\n- 4.21: camel-kafka - A new default\n")
                .contains("Breaking changes in Camel itself (1):\n- 4.22: The way routes start\n")
                .endsWith("Make no changes to the files unless I agree.");
    }

    @Test
    void theQuestionListsOnlyTheFirstNotes() {
        for (int i = 0; i < 40; i++) {
            entry("4.23", "camel-kafka - Change " + i, "breaking", "Text.", "camel-kafka");
        }
        load(null);
        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.F8, KeyModifiers.SHIFT));

        assertThat(asked).singleElement().asString()
                .contains("Breaking changes in what it uses (41):\n").contains("- and 16 more\n");
    }

    @Test
    void theTableAsJson() {
        load(null);

        JsonObject json = tab.getTableDataAsJson();
        assertThat(json).containsEntry("from", "4.18.2").containsEntry("to", "4.24.0").containsEntry("needsJava", 21)
                .containsEntry("totalRows", 4);
        assertThat(json.getString("selectedText")).contains("Kafka headers are not filtered");
        JsonObject row = (JsonObject) ((JsonArray) json.get("rows")).get(1);
        assertThat(row).containsEntry("impact", "breaking").containsEntry("release", "4.20")
                .containsEntry("about", "camel-kafka").containsEntry("title", "The offset is a long");
    }

    @Test
    void theArtifactsOfTheEndpointsAndTheProject(@TempDir Path dir) throws Exception {
        EndpointInfo endpoint = new EndpointInfo();
        endpoint.component = "kafka";
        info.endpoints.add(endpoint);
        info.directory = dir.toString();
        Files.writeString(dir.resolve("pom.xml"), """
                <project>
                  <dependencies>
                    <dependency>
                      <groupId>org.apache.camel.springboot</groupId>
                      <artifactId>camel-ftp-starter</artifactId>
                    </dependency>
                    <dependency>
                      <groupId>com.example</groupId>
                      <artifactId>orders</artifactId>
                    </dependency>
                  </dependencies>
                </project>
                """);

        assertThat(UpgradeTab.artifacts(info, catalog)).contains("camel-kafka", "camel-ftp")
                .doesNotContain("orders", "camel-ftp-starter");
    }

    @Test
    void theKameletsThatCamelRunAddsAreOnlyUsedWithAKamelet(@TempDir Path dir) throws Exception {
        info.platform = "JBang";
        info.directory = dir.toString();
        Files.createDirectory(dir.resolve(".camel-jbang"));
        Files.writeString(dir.resolve(".camel-jbang/camel-jbang-run.properties"), """
                dependency=mvn\\:org.apache.camel\\:camel-kamelet\\:4.18.2
                dependency=mvn\\:org.apache.camel.kamelets\\:camel-kamelets\\:4.18.2
                dependency=mvn\\:org.apache.camel\\:camel-kafka\\:4.18.2
                """);

        assertThat(UpgradeTab.artifacts(info, catalog)).containsExactly("camel-kafka");

        EndpointInfo endpoint = new EndpointInfo();
        endpoint.component = "kamelet";
        info.endpoints.add(endpoint);
        assertThat(UpgradeTab.artifacts(info, catalog))
                .containsExactly("camel-kafka", "camel-kamelet", "camel-kamelets");
    }

    @Test
    void anOpenedProjectIsCheckedFromItsFiles(@TempDir Path dir, @TempDir Path repository) throws Exception {
        Path bom = Files.writeString(repository.resolve("bom.pom"), """
                <project>
                  <dependencyManagement>
                    <dependencies>
                      <dependency>
                        <groupId>org.apache.camel</groupId>
                        <artifactId>camel-direct</artifactId>
                        <version>4.18.2</version>
                      </dependency>
                    </dependencies>
                  </dependencyManagement>
                </project>
                """);
        Files.writeString(dir.resolve("pom.xml"), """
                <project>
                  <dependencyManagement>
                    <dependencies>
                      <dependency>
                        <groupId>io.quarkus.platform</groupId>
                        <artifactId>quarkus-camel-bom</artifactId>
                        <version>3.33.0</version>
                        <type>pom</type>
                        <scope>import</scope>
                      </dependency>
                    </dependencies>
                  </dependencyManagement>
                  <dependencies>
                    <dependency>
                      <groupId>org.apache.camel.quarkus</groupId>
                      <artifactId>camel-quarkus-kafka</artifactId>
                    </dependency>
                  </dependencies>
                </project>
                """);

        UpgradeTab.Result result = UpgradeTab.projectReport(dir, null, "4.24.0", gav -> bom);
        assertThat(result.error()).isNull();
        assertThat(result.report().from()).isEqualTo("4.18.2");
        assertThat(result.report().to()).isEqualTo("4.24.0");
        assertThat(result.report().artifacts()).containsExactly("camel-kafka");
        assertThat(result.targets()).contains("4.24.0");
        assertThat(result.items()).isNotEmpty();

        String patch = result.targets().get(0);
        assertThat(UpgradeTab.projectReport(dir, patch, "4.24.0", gav -> bom).report().to()).isEqualTo(patch)
                .startsWith("4.18.");

        assertThat(UpgradeTab.projectReport(dir, null, "4.24.0", gav -> null).error())
                .isEqualTo("No Camel version in the pom.xml, its parents and the BOMs it imports");
    }

    @Test
    void anOpenedProjectWithoutACamelVersion(@TempDir Path dir) throws Exception {
        UpgradeTab.Result result = UpgradeTab.projectReport(dir, null, "4.24.0", gav -> null);
        tab.show(result);

        assertThat(TuiTestHelper.renderToString(tab, 150, 40))
                .contains("The project sets no Camel version: it runs with the one of the Camel CLI, 4.24.0");

        Files.writeString(dir.resolve("application.properties"), "camel.jbang.camel-version=4.22.0\n");
        assertThat(UpgradeTab.projectReport(dir, null, "4.24.0", gav -> null).report().from()).isEqualTo("4.22.0");
    }

    @Test
    void planTheUpgradeOfAnOpenedProjectWithAi() {
        info.phantom = true;
        info.sourceDir = "/work/orders";
        load(null);
        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.F8, KeyModifiers.SHIFT));

        assertThat(asked).singleElement().asString()
                .startsWith("Plan the upgrade of the project orders in /work/orders from Camel 4.18.2 to 4.24.0.\n");
    }

    @Test
    void theCvesOfTheReleases() {
        load(null);
        tab.handleKeyEvent(KeyEvent.ofChar('c'));
        assertThat(TuiTestHelper.renderToString(tab, 150, 40)).contains("Reading the libraries of each release");
        // an MCP client waits for the data
        assertThat(tab.getTableDataAsJson()).isNull();
        assertThat(tab.dataLoadError()).isNull();

        tab.showCves(cves("Spring Boot", null));

        String screen = TuiTestHelper.renderToString(tab, 150, 40);
        assertThat(screen).contains("Upgrade CVEs 4.18.2 → 4.24.0 (2 of 2)")
                .containsPattern("RELEASE +SPRING BOOT +CVES +CAMEL +LIBRARIES +CRITICAL +HIGH +MEDIUM")
                .containsPattern("4.18.2 +3.5.1 +2 +1 +1 +0 +2 +0").containsPattern("4.24.0 +4.2.0 +2 +0 +2 +1 +0 +1")
                .containsPattern("critical left +org.a:client \\(\\+1\\) +CVE-2026-7 Overflow")
                .containsPattern("high fixed +4.18.6 +camel-kafka +CVE-2026-1 Kafka headers")
                .containsPattern("major step +4.24.0 +org.springframework:spring-core \\(\\+1\\) +6.2.1 -> 7.0.2")
                .contains("org.a:client, org.a:common", "Left out, as the project gives them a version: org.p:pinned.")
                .doesNotContain("The offset is a long");
        assertThat(tab.visibleItems()).extracting(UpgradeItem::impact)
                .containsExactly("critical left", "medium new", "high fixed", "major step");

        tab.setFilter("fixed");
        assertThat(tab.visibleItems()).hasSize(1);
        assertThat(tab.handleEscape()).isTrue();
        // Esc goes back to the report, and then to the Overview
        assertThat(tab.handleEscape()).isTrue();
        assertThat(TuiTestHelper.renderToString(tab, 150, 40)).contains("The offset is a long");
        assertThat(tab.handleEscape()).isFalse();
    }

    @Test
    void onlyTheCvesOfCamel() {
        load(null);
        tab.handleKeyEvent(KeyEvent.ofChar('c'));
        tab.showCves(cves(null, "The Maven repositories do not have Camel 4.24.0"));

        assertThat(TuiTestHelper.renderToString(tab, 150, 40))
                .contains("Only the CVEs of Camel itself. The Maven repositories do not have Camel 4.24.0")
                .doesNotContain("LIBRARIES");

        tab.showCves(UpgradeCvesView.Result.failed("The CVEs could not be compared"));
        assertThat(TuiTestHelper.renderToString(tab, 150, 40)).contains("The CVEs could not be compared");
        assertThat(tab.dataLoadError()).isEqualTo("The CVEs could not be compared");
    }

    @Test
    void theCvesAreDroppedWithTheReport() {
        load(null);
        tab.handleKeyEvent(KeyEvent.ofChar('c'));
        tab.showCves(cves(null, null));
        load("4.18.6");
        assertThat(TuiTestHelper.renderToString(tab, 150, 40)).contains("Upgrade CVEs 4.18.2 → 4.18.6")
                .doesNotContain("CVE-2026-7");

        // not looked up for another integration without asking
        tab.onIntegrationChanged();
        load(null);
        assertThat(TuiTestHelper.renderToString(tab, 150, 40)).doesNotContain("Upgrade CVEs");
    }

    @Test
    void theCvesAsJsonAndForTheAi() {
        load(null);
        tab.handleKeyEvent(KeyEvent.ofChar('c'));
        tab.showCves(cves("Spring Boot", null));

        JsonObject json = tab.getTableDataAsJson();
        assertThat(json).containsEntry("view", "cves").containsEntry("runtime", "Spring Boot").containsEntry("totalRows", 4);
        assertThat((JsonArray) json.get("releases")).hasSize(2);

        tab.handleKeyEvent(KeyEvent.ofKey(KeyCode.F8, KeyModifiers.SHIFT));
        assertThat(asked).singleElement().asString()
                .contains("Known CVEs of Camel and of the libraries it brings: the upgrade fixes 1, and 2 are in the target:"
                          + " CVE-2026-7 (org.a:client), CVE-2026-8 (org.b:other).\n")
                .contains("Libraries with another major version: org.springframework:spring-core (+1) 6.2.1 to 7.0.2.\n");
    }

    @Test
    void theRuntimeOfARunningIntegration() throws Exception {
        load(null);
        info.platformVersion = "3.5.1";
        assertThat(runtimeOf(null)).isEqualTo("main");
        assertThat(runtimeOf("JBang")).isEqualTo("main");
        assertThat(runtimeOf("Spring Boot")).isEqualTo("spring-boot");
        assertThat(runtimeOf("Quarkus")).isEqualTo("quarkus");
    }

    @Test
    void comparesTheReleasesOfARunningSpringBootIntegration() throws Exception {
        info.platform = "Spring Boot";
        info.platformVersion = "3.5.1";
        UpgradeReport report = UpgradeTab.report("4.18.2", "4.18.6", "4.24.0", Set.of("camel-kafka"), catalog,
                new UpgradeData(releases, advisories, entries)).report();
        List<String> boms = new ArrayList<>();
        AtomicInteger lookups = new AtomicInteger();
        VulnerabilitySource none = new VulnerabilitySource() {
            @Override
            public Map<String, List<OsvClient.Vulnerability>> queryBatch(List<Dependency> entries) {
                lookups.incrementAndGet();
                return Map.of();
            }

            @Override
            public String lastError() {
                return null;
            }
        };

        try (MavenDownloaderImpl downloader = new MavenDownloaderImpl() {
            @Override
            public MavenArtifactDescriptor resolveArtifactDescriptor(String gav, Set<String> repos) {
                return new MavenArtifactDescriptor(null, List.of(), Map.of("spring-boot-version", "3.5.16"));
            }

            @Override
            public List<MavenGav> collectArtifacts(
                    List<String> gavs, List<String> managed, Set<String> repos, boolean snapshots) {
                boms.addAll(managed);
                String version = MavenGav.parseGav(gavs.get(0)).getVersion();
                return Stream.of("org.apache.camel:camel-api:" + version, "org.a:client:" + version.charAt(5) + ".0")
                        .map(MavenGav::parseGav).toList();
            }
        }) {
            UpgradeCvesView.Result result = UpgradeCvesView.load(UpgradeCvesView.check(info, report, downloader), report,
                    new ProjectUpgradeCheck.Sources(downloader, none));

            assertThat(result.isComplete()).isTrue();
            // the version of the integration, and the one that the target is built with
            assertThat(result.cves().releases()).first().extracting(UpgradeCves.Release::runtime).isEqualTo("3.5.1");
            assertThat(result.cves().releases()).last().extracting(UpgradeCves.Release::runtime).isEqualTo("3.5.16");
            assertThat(boms).contains("org.springframework.boot:spring-boot-dependencies:pom:3.5.1");
            assertThat(result.items()).last().extracting(UpgradeItem::title).isEqualTo("2.0 -> 6.0");
            assertThat(lookups).hasValue(1);
        }
    }

    private String runtimeOf(String platform) throws Exception {
        info.platform = platform;
        UpgradeReport report = UpgradeTab.report("4.18.2", null, "4.24.0", Set.of("camel-kafka"), catalog,
                new UpgradeData(releases, advisories, entries)).report();
        return UpgradeCvesView.check(info, report, null).runtime();
    }

    private static final UpgradeCves.Fix NO_FIX = new UpgradeCves.Fix(List.of(), List.of(), true, null);

    private static UpgradeCvesView.Result cves(String runtime, String withoutLibs) {
        boolean libraries = withoutLibs == null;
        List<UpgradeCves.Cve> cves = new ArrayList<>();
        if (libraries) {
            cves.add(new UpgradeCves.Cve(
                    "CVE-2026-7", "CRITICAL", false, List.of("org.a:client", "org.a:common"), "Overflow", true, true, NO_FIX));
            cves.add(new UpgradeCves.Cve(
                    "CVE-2026-8", "MEDIUM", false, List.of("org.b:other"), "Another", false, true, NO_FIX));
        }
        cves.add(new UpgradeCves.Cve(
                "CVE-2026-1", "HIGH", true, List.of("camel-kafka"), "Kafka headers are not filtered", true, false,
                new UpgradeCves.Fix(List.of("4.18.6"), List.of(), true, "4.18.6")));
        return UpgradeCvesView.Result.of(
                new UpgradeCves(
                        List.of(new UpgradeCves.Release(
                                "4.18.2", runtime != null ? "3.5.1" : null, 1, 1, severities(0, 2, 0),
                                severities(0, 0, 0)),
                                new UpgradeCves.Release(
                                        "4.24.0", runtime != null ? "4.2.0" : null, 0, 2, severities(1, 0, 1),
                                        severities(0, 1, 0))),
                        cves, Map.of(), withoutLibs, libraries ? Set.of("org.p:pinned") : Set.of(), Set.of(), runtime, false,
                        List.of(), List.of(), NO_FIX),
                libraries
                        ? new UpgradeLibraries(
                                null, 20, 9,
                                List.of(new UpgradeLibraries.Step(
                                        "org.springframework", List.of("spring-core", "spring-beans"), "6.2.1", "7.0.2")),
                                null, null, Set.of(), Set.of(), runtime)
                        : UpgradeLibraries.skipped(withoutLibs));
    }

    private static Map<String, Integer> severities(int critical, int high, int medium) {
        Map<String, Integer> answer = new LinkedHashMap<>();
        CveScan.SEVERITY_ORDER.forEach(s -> answer.put(s, 0));
        answer.put("CRITICAL", critical);
        answer.put("HIGH", high);
        answer.put("MEDIUM", medium);
        return answer;
    }

    private void load(String target) {
        tab.show(UpgradeTab.report(info.camelVersion, target, "4.25.0-SNAPSHOT", Set.of("camel-kafka"), catalog,
                new UpgradeData(releases, advisories, entries)));
    }

    private void entry(String to, String title, String impact, String text, String... components) {
        UpgradeGuideEntryModel model = new UpgradeGuideEntryModel();
        model.setId(to + "/" + title);
        model.setChange(model.getId());
        model.setTo(to);
        model.setTitle(title);
        model.setImpact(impact);
        model.setText(text);
        model.setComponents(List.of(components));
        entries.add(model);
    }

    private static ReleaseModel release(String version, String jdk) {
        ReleaseModel model = new ReleaseModel();
        model.setVersion(version);
        model.setJdk(jdk);
        return model;
    }
}
