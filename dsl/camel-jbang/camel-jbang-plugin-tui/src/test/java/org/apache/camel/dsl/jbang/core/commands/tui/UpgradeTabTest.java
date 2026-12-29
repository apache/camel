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
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.KeyModifiers;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeData;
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
