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

import dev.tamboui.buffer.Buffer;
import dev.tamboui.layout.Rect;
import dev.tamboui.style.Modifier;
import dev.tamboui.terminal.Frame;
import dev.tamboui.text.Span;
import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.KeyModifiers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Drives {@link RunOptionsForm} through key events to verify the JFR and chaos checkbox rows toggle {@code --jfr} and
 * {@code --chaos} into {@link RunOptionsForm#buildArgs()}, and that inserting those rows did not break navigation past
 * the other checkbox rows or the down-wrap back to row 0.
 */
class RunOptionsFormTest {

    private static KeyEvent key(KeyCode code) {
        return KeyEvent.ofKey(code, KeyModifiers.NONE);
    }

    private static RunOptionsForm openForm() {
        RunOptionsForm form = new RunOptionsForm();
        form.open(null, null, false);
        return form;
    }

    private static void toggleStub(RunOptionsForm form) {
        // from the Name row
        for (int i = 0; i < 11; i++) {
            form.handleKeyEvent(key(KeyCode.DOWN));
        }
        form.handleKeyEvent(KeyEvent.ofChar(' '));
    }

    @Test
    void stubsRunWithJBangAsTheOtherRuntimesHaveNone() {
        // CAMEL-29094: with Camel Main, the default, the real systems were called
        RunOptionsForm form = openForm();
        assertThat(form.buildArgs()).contains("--runtime=camel-main").doesNotContain("--stub=remote");

        toggleStub(form);
        assertThat(form.buildArgs()).contains("--runtime=jbang", "--stub=remote");

        // another runtime turns them off
        for (int i = 0; i < 10; i++) {
            form.handleKeyEvent(key(KeyCode.UP));
        }
        form.handleKeyEvent(key(KeyCode.RIGHT));
        assertThat(form.buildArgs()).contains("--runtime=camel-main").doesNotContain("--stub=remote");

        // a Maven project keeps its runtime
        form = new RunOptionsForm();
        form.open(null, null, false, false, 1);
        toggleStub(form);
        assertThat(form.buildArgs()).contains("--runtime=spring-boot").doesNotContain("--stub=remote");
    }

    @Test
    void theStubsGiveTheAnswersOfARecording(@TempDir Path dir) throws Exception {
        assertThat(RunOptionsForm.recordings(dir)).isEmpty();
        for (String name : List.of("orders", "returns")) {
            Files.createDirectories(dir.resolve("recordings/" + name));
            Files.writeString(dir.resolve("recordings/" + name + "/001.calls.json"), "[]");
        }
        Files.createDirectories(dir.resolve("recordings/no-calls"));
        String all = dir.resolve("recordings").toAbsolutePath().normalize().toString();
        assertThat(RunOptionsForm.recordings(dir))
                .containsExactly(all, all + dir.getFileSystem().getSeparator() + "orders",
                        all + dir.getFileSystem().getSeparator() + "returns");

        RunOptionsForm form = openForm();
        form.setRecordings(RunOptionsForm.recordings(dir));
        toggleStub(form);
        assertThat(form.buildArgs()).contains("--stub=remote").noneMatch(a -> a.startsWith("--stub-answers"));
        form.handleKeyEvent(key(KeyCode.RIGHT));
        assertThat(form.buildArgs()).contains("--stub=remote", "--stub-answers=" + all);
        form.handleKeyEvent(key(KeyCode.LEFT));
        form.handleKeyEvent(key(KeyCode.LEFT));
        assertThat(form.buildArgs()).contains("--stub-answers=" + RunOptionsForm.recordings(dir).get(2));
    }

    @Test
    void jfrOffByDefaultOmitsFlag() {
        RunOptionsForm form = openForm();

        assertThat(form.buildArgs()).doesNotContain("--jfr");
    }

    @Test
    void togglingJfrRowAddsJfrFlag() {
        RunOptionsForm form = openForm();

        // Name, Runtime, Profile, Port, Init heap, Max heap, Max, Console, Dev, Observe, Trace, Stub, OTel Agent, JFR
        for (int i = 0; i < 13; i++) {
            form.handleKeyEvent(key(KeyCode.DOWN));
        }
        form.handleKeyEvent(KeyEvent.ofChar(' '));

        assertThat(form.buildArgs()).contains("--jfr");
    }

    @Test
    void togglingJfrRowTwiceOmitsFlag() {
        RunOptionsForm form = openForm();

        for (int i = 0; i < 13; i++) {
            form.handleKeyEvent(key(KeyCode.DOWN));
        }
        form.handleKeyEvent(KeyEvent.ofChar(' '));
        form.handleKeyEvent(KeyEvent.ofChar(' '));

        assertThat(form.buildArgs()).doesNotContain("--jfr");
    }

    @Test
    void downNavigationWrapsFromChaosRowBackToNameRow() {
        RunOptionsForm form = openForm();

        // 15 rows total (0=Name .. 13=JFR, 14=Chaos); 15 downs from row 0 wraps back to row 0 (Name).
        for (int i = 0; i < 15; i++) {
            form.handleKeyEvent(key(KeyCode.DOWN));
        }
        form.handleKeyEvent(KeyEvent.ofChar('x'));

        assertThat(form.name()).isEqualTo("x");
    }

    @Test
    void otelAgentCheckboxStillTogglesAfterJfrRowInsertion() {
        RunOptionsForm form = openForm();

        // Name, Runtime, Profile, Port, Init heap, Max heap, Max, Console, Dev, Observe, Trace, Stub, OTel Agent
        for (int i = 0; i < 12; i++) {
            form.handleKeyEvent(key(KeyCode.DOWN));
        }
        form.handleKeyEvent(KeyEvent.ofChar(' '));

        List<String> args = form.buildArgs();
        assertThat(args).contains("--open-telemetry-agent")
                .doesNotContain("--jfr");
    }

    @Test
    void chaosOffByDefaultOmitsFlag() {
        RunOptionsForm form = openForm();

        assertThat(form.buildArgs()).doesNotContain("--chaos");
        assertThat(form.isChaosEnabled()).isFalse();
    }

    @Test
    void togglingChaosRowAddsChaosFlag() {
        RunOptionsForm form = openForm();

        // up from Name wraps to the last row, Chaos
        form.handleKeyEvent(key(KeyCode.UP));
        form.handleKeyEvent(KeyEvent.ofChar(' '));

        assertThat(form.buildArgs()).contains("--chaos").doesNotContain("--jfr");
        assertThat(form.isChaosEnabled()).isTrue();
    }

    @Test
    void chaosNotPassedWithProfileProd() {
        RunOptionsForm form = openForm();

        form.handleKeyEvent(key(KeyCode.UP));
        form.handleKeyEvent(KeyEvent.ofChar(' '));
        // Profile is row 2: cycle it from dev to prod
        form.handleKeyEvent(key(KeyCode.DOWN));
        form.handleKeyEvent(key(KeyCode.DOWN));
        form.handleKeyEvent(key(KeyCode.DOWN));
        form.handleKeyEvent(KeyEvent.ofChar(' '));

        assertThat(form.buildArgs()).contains("--profile=prod").doesNotContain("--chaos");
        assertThat(renderPopupRows(form)).anyMatch(row -> row.contains("Chaos testing (not available with profile prod)"));
    }

    @Test
    void chaosRowCannotBeToggledWithProfileProd() {
        RunOptionsForm form = openForm();

        // Profile is row 2: cycle it from dev to prod, then go up to the Chaos row and try to tick it
        form.handleKeyEvent(key(KeyCode.DOWN));
        form.handleKeyEvent(key(KeyCode.DOWN));
        form.handleKeyEvent(KeyEvent.ofChar(' '));
        for (int i = 0; i < 3; i++) {
            form.handleKeyEvent(key(KeyCode.UP));
        }
        form.handleKeyEvent(KeyEvent.ofChar(' '));
        // back to dev: the box was not ticked while prod was selected
        for (int i = 0; i < 3; i++) {
            form.handleKeyEvent(key(KeyCode.DOWN));
        }
        form.handleKeyEvent(KeyEvent.ofChar(' '));

        assertThat(form.buildArgs()).contains("--profile=dev").doesNotContain("--chaos");
    }

    @Test
    void aChaosScenarioOfTheExampleIsPickedNextToChaosTesting() {
        RunOptionsForm form = openForm();
        form.setChaosScenarios(RunOptionsForm.chaosScenarios(List.of("README.md", "chaos.camel.yaml",
                "test/chaos/payment-outage.chaos", "test/chaos.citrus.it.yaml", "test/chaos/reports/run.chaos")));
        form.handleKeyEvent(key(KeyCode.UP));
        // offered once chaos is on
        assertThat(renderPopupRows(form)).anyMatch(row -> row.contains("Chaos testing (inject faults with camel-chaos)"));
        form.handleKeyEvent(KeyEvent.ofChar(' '));
        assertThat(renderPopupRows(form))
                .anyMatch(row -> row.contains("[x] Chaos testing, scenario: ◂ none, add rules yourself ▸"));
        List<Span> footer = new ArrayList<>();
        form.renderFooter(footer);
        assertThat(footer.stream().map(Span::content).reduce("", String::concat)).contains("scenario");

        form.handleKeyEvent(key(KeyCode.RIGHT));
        assertThat(renderPopupRows(form)).anyMatch(row -> row.contains("scenario: ◂ payment-outage ▸"));
        assertThat(form.buildArgs()).contains("--chaos=test/chaos/payment-outage.chaos").doesNotContain("--chaos");
        // and back to none: chaos on without rules, to add them while it runs
        form.handleKeyEvent(key(KeyCode.LEFT));
        assertThat(form.buildArgs()).contains("--chaos");
        assertThat(renderPopupRows(form)).anyMatch(row -> row.contains("scenario: ◂ none, add rules yourself ▸"));
    }

    @Test
    void theChaosScenariosOfAFolder(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("test/chaos/reports"));
        Files.writeString(dir.resolve("test/chaos/outage.chaos"), "endpoint=http* error\n");
        Files.writeString(dir.resolve("test/chaos/slow.chaos"), "endpoint=http* delay duration=1s\n");
        Files.writeString(dir.resolve("test/chaos/notes.md"), "notes\n");

        assertThat(RunOptionsForm.chaosScenarios(dir)).containsExactly(
                dir.resolve("test/chaos/outage.chaos").toAbsolutePath().toString(),
                dir.resolve("test/chaos/slow.chaos").toAbsolutePath().toString());
        assertThat(RunOptionsForm.chaosScenarios(dir.resolve("test"))).isEmpty();
    }

    @Test
    void aChaosScenarioIsNotPassedWithProfileProd() {
        RunOptionsForm form = openForm();
        form.setChaosScenarios(List.of("test/chaos/payment-outage.chaos"));
        form.handleKeyEvent(key(KeyCode.UP));
        form.handleKeyEvent(KeyEvent.ofChar(' '));
        form.handleKeyEvent(key(KeyCode.RIGHT));
        assertThat(form.chaosScenario()).isEqualTo("test/chaos/payment-outage.chaos");
        // Profile is row 2: down from the last row wraps to Name, then Runtime, then Profile
        form.handleKeyEvent(key(KeyCode.DOWN));
        form.handleKeyEvent(key(KeyCode.DOWN));
        form.handleKeyEvent(key(KeyCode.DOWN));
        form.handleKeyEvent(KeyEvent.ofChar(' '));
        assertThat(form.buildArgs()).contains("--profile=prod").noneMatch(a -> a.startsWith("--chaos"));
    }

    @Test
    void optionsPageHasNoBlankRows() {
        RunOptionsForm form = openForm();
        // no app holds a port, so the form shows no port warning that would take a row of its own
        form.setIntegrations(List::of);

        List<String> inner = renderPopupRows(form);

        // Name .. Chaos: one row each, nothing left empty below the last checkbox
        assertThat(inner).hasSize(15 + (form.portWarning(MonotonicClock.millis()) != null ? 1 : 0))
                .noneMatch(String::isBlank);
    }

    @Test
    void theLaunchRowRunsACitrusTestInsteadOfTheIntegration() {
        RunOptionsForm form = openForm();
        form.setIntegrations(List::of);
        form.setCitrusTests(List.of("test/orders.citrus.it.yaml", "test/refunds.citrus.it.yaml"));

        // the form starts on the launch row, which runs the integration
        assertThat(form.isTestMode()).isFalse();
        assertThat(form.testsToRun()).isEmpty();
        assertThat(renderPopupRows(form).get(0)).contains("Launch:", "◂ run the integration ▸");

        // → one test, the other, all of them, and round to the integration again
        form.handleKeyEvent(key(KeyCode.RIGHT));
        assertThat(form.isTestMode()).isTrue();
        assertThat(form.testsToRun()).containsExactly("test/orders.citrus.it.yaml");
        assertThat(renderPopupRows(form).get(0)).contains("◂ Citrus test orders.citrus.it.yaml ▸");
        form.handleKeyEvent(key(KeyCode.RIGHT));
        assertThat(form.testsToRun()).containsExactly("test/refunds.citrus.it.yaml");
        form.handleKeyEvent(key(KeyCode.RIGHT));
        assertThat(form.testsToRun()).containsExactly("test/orders.citrus.it.yaml", "test/refunds.citrus.it.yaml");
        assertThat(renderPopupRows(form).get(0)).contains("◂ all 2 Citrus tests ▸");
        form.handleKeyEvent(key(KeyCode.RIGHT));
        assertThat(form.isTestMode()).isFalse();
        // ← goes back: all of them
        form.handleKeyEvent(key(KeyCode.LEFT));
        assertThat(form.testsToRun()).hasSize(2);
    }

    @Test
    void theOptionsDoNotApplyToATest() {
        RunOptionsForm form = openForm();
        form.setIntegrations(List::of);
        form.setCitrusTests(List.of("test/orders.citrus.it.yaml"));
        form.handleKeyEvent(key(KeyCode.RIGHT));

        // the keys stay on the launch row: the options cannot be changed
        form.handleKeyEvent(key(KeyCode.DOWN));
        form.handleKeyEvent(key(KeyCode.TAB));
        assertThat(form.testsToRun()).containsExactly("test/orders.citrus.it.yaml");
        assertThat(form.validate()).isNull();

        Rect area = new Rect(0, 0, 100, 40);
        Buffer buffer = Buffer.empty(area);
        Theme.resetForTesting();
        form.render(Frame.forTesting(buffer), area);
        String[] lines = HealthTabRenderTest.bufferToString(buffer).split("\n");
        int nameRow = -1;
        for (int y = 0; y < lines.length; y++) {
            if (lines[y].contains("Name:")) {
                nameRow = y;
            }
        }
        assertThat(nameRow).isPositive();
        int x = lines[nameRow].indexOf("Name:");
        assertThat(buffer.get(x, nameRow).style().effectiveModifiers()).contains(Modifier.DIM);
        assertThat(String.join("\n", lines)).contains(" Test: ", "The test starts the integration itself");

        List<Span> footer = new ArrayList<>();
        form.renderFooter(footer);
        assertThat(footer.stream().map(Span::content).reduce("", String::concat)).contains("run or test");
    }

    @Test
    void noLaunchRowWithoutCitrusTests() {
        RunOptionsForm form = openForm();
        form.setIntegrations(List::of);
        form.setCitrusTests(List.of());

        assertThat(renderPopupRows(form)).noneMatch(row -> row.contains("Launch:"));
        // up from the name wraps to the last row, not to a launch row
        form.handleKeyEvent(key(KeyCode.UP));
        form.handleKeyEvent(KeyEvent.ofChar(' '));
        assertThat(form.isChaosEnabled()).isTrue();
    }

    @Test
    void theCitrusTestsOfAnExampleAndAFolder(@TempDir Path dir) throws Exception {
        assertThat(RunOptionsForm.citrusTests(List.of(
                "README.md", "orders.camel.yaml", "test/orders.citrus.it.yaml", "test/chaos/outage.chaos",
                "test/data/orders.citrus.it.yaml")))
                .containsExactly("test/orders.citrus.it.yaml");

        Files.createDirectories(dir.resolve("test/chaos"));
        Files.writeString(dir.resolve("test/refunds.citrus.it.yaml"), "name: refunds\n");
        Files.writeString(dir.resolve("test/orders.citrus.it.yaml"), "name: orders\n");
        Files.writeString(dir.resolve("test/orders.json"), "{}\n");
        Files.writeString(dir.resolve("orders.camel.yaml"), "- from: {}\n");

        assertThat(RunOptionsForm.citrusTests(dir))
                .containsExactly("test/orders.citrus.it.yaml", "test/refunds.citrus.it.yaml");
        assertThat(RunOptionsForm.citrusTests(dir.resolve("test"))).isEmpty();
    }

    /** The rows inside the popup border (between the top and bottom edge), with the side borders cut off. */
    private static List<String> renderPopupRows(RunOptionsForm form) {
        Rect area = new Rect(0, 0, 100, 40);
        Buffer buffer = Buffer.empty(area);
        Theme.resetForTesting();
        form.render(Frame.forTesting(buffer), area);
        String[] lines = HealthTabRenderTest.bufferToString(buffer).split("\n");
        List<String> inner = new ArrayList<>();
        boolean in = false;
        for (String line : lines) {
            if (line.contains("╭")) {
                in = true;
            } else if (line.contains("╰")) {
                break;
            } else if (in) {
                int left = line.indexOf('│');
                int right = line.lastIndexOf('│');
                inner.add(line.substring(left + 1, right));
            }
        }
        return inner;
    }
}
