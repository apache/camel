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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;

import dev.tamboui.layout.Rect;
import dev.tamboui.style.Style;
import dev.tamboui.terminal.Frame;
import dev.tamboui.text.Line;
import dev.tamboui.text.Span;
import dev.tamboui.text.Text;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.TextEditing;
import dev.tamboui.widgets.Clear;
import dev.tamboui.widgets.block.Block;
import dev.tamboui.widgets.block.BorderType;
import dev.tamboui.widgets.block.Borders;
import dev.tamboui.widgets.input.TextInputState;
import dev.tamboui.widgets.paragraph.Paragraph;
import org.apache.camel.cli.connector.StubAnswers;
import org.apache.camel.dsl.jbang.core.commands.action.MessageRecording;
import org.apache.camel.dsl.jbang.core.commands.ai.SourceValidator;

import static org.apache.camel.dsl.jbang.core.commands.tui.TuiHelper.hint;
import static org.apache.camel.dsl.jbang.core.commands.tui.TuiHelper.hintLast;

class RunOptionsForm {

    private static final int PAGE_OPTIONS = 0;
    private static final int PAGE_PROPERTIES = 1;

    // Row indices for page 0; the launch row is there only when the example or folder has Citrus tests
    private static final int ROW_LAUNCH = 0;
    private static final int ROW_NAME = 1;
    private static final int ROW_RUNTIME = 2;
    private static final int ROW_PROFILE = 3;
    private static final int ROW_PORT = 4;
    private static final int ROW_INIT_HEAP = 5;
    private static final int ROW_MAX_HEAP = 6;
    private static final int ROW_MAX = 7;
    private static final int ROW_CONSOLE = 8;
    private static final int ROW_DEV = 9;
    private static final int ROW_OBSERVE = 10;
    private static final int ROW_TRACE = 11;
    private static final int ROW_STUB = 12;
    private static final int ROW_OTEL_AGENT = 13;
    private static final int ROW_JFR = 14;
    private static final int ROW_CHAOS = 15;
    private static final int ROW_COUNT = 16;
    /** The last row of the options page: Down and Tab go on from it to the properties page. */
    private static final int ROW_LAST = ROW_CHAOS;
    // the folder of the chaos scenarios of an example or project
    private static final String CHAOS_SCENARIOS = "test/chaos";
    // the folder of the Citrus tests of an example or project
    private static final String CITRUS_TESTS = "test";

    private boolean visible;
    private int page;
    private int selectedRow;
    private String errorMessage;
    // the running integrations, to say who holds the port; the check is cached as binding a socket is not free
    private Supplier<List<IntegrationInfo>> integrations = List::of;
    private String checkedPort;
    private long checkedAt;
    private String portWarning;

    private static final String[] MAX_MODES = { "Max seconds:", "Max messages:", "Max idle secs:" };
    private static final String[] MAX_FLAGS = { "--max-seconds=", "--max-messages=", "--max-idle-seconds=" };
    // the runtime is always passed explicitly: the Camel CLI defaults to the in-process jbang runtime, but the TUI
    // prefers running in a separate JVM (Camel Main, Spring Boot or Quarkus) which resembles a production deployment
    private static final String[] RUNTIME_LABELS = {
            TuiIcons.labeled(TuiIcons.CAMEL, "Camel Main"),
            TuiIcons.labeled(TuiIcons.SPRING_BOOT, "Spring Boot"),
            TuiIcons.labeled(TuiIcons.QUARKUS, "Quarkus"),
            TuiIcons.labeled(TuiIcons.JBANG, "JBang")
    };
    private static final String[] RUNTIME_VALUES = { "camel-main", "spring-boot", "quarkus", "jbang" };
    // the only runtime with stubs
    private static final int RUNTIME_JBANG = 3;

    /** Where each runtime serves the developer console: each keeps its own default path. */
    static String consolePath(int runtime) {
        return switch (runtime) {
            case 1 -> "/actuator/camel";
            case 2 -> "/q/camel/dev-console";
            default -> "/q/dev";
        };
    }

    private static final String[] PROFILE_LABELS = {
            TuiIcons.labeled(TuiIcons.DEV_PROFILE, "dev"),
            TuiIcons.labeled(TuiIcons.PROD_PROFILE, "prod")
    };
    private static final String[] PROFILE_VALUES = { "dev", "prod" };

    // Text fields
    private TextInputState nameInput;
    private TextInputState portInput;
    private TextInputState initHeapInput;
    private TextInputState maxHeapInput;
    private TextInputState maxInput;
    private int maxMode;
    private int runtimeMode;
    private boolean runtimeLocked;
    private int profileMode;

    // Checkboxes
    private boolean devMode;
    private boolean observe;
    private boolean backlogTrace;
    private boolean stubMode;
    // the recordings of the folder (recordings/*), and the one whose answers the stubs give: 0 is none
    private List<String> recordings = List.of();
    private int recording;
    private boolean otelAgent;
    private int otelExportTarget; // 0=TUI, 1=Jaeger
    private boolean jfrEnabled;
    private boolean chaos;
    // the chaos scenarios of the example or folder (test/chaos/*.chaos), and the one picked: 0 is none
    private List<String> chaosScenarios = List.of();
    private int chaosScenario;
    private boolean webConsole;
    // the Citrus tests of the example or folder (test/*.citrus.it.yaml), and what Enter launches: 0 runs the
    // integration, 1..n runs that test, n+1 runs all of them (when there are several)
    private List<String> citrusTests = List.of();
    private int launchMode;

    private String exampleTitle;

    // Properties (page 2)
    private List<PropertyEntry> properties;
    private int selectedProperty;
    private boolean editingKey;

    boolean isVisible() {
        return visible;
    }

    void open(String defaultName, String exampleName, boolean bundled) {
        open(defaultName, exampleName, bundled, false);
    }

    void open(String defaultName, String exampleName, boolean bundled, boolean dev) {
        open(defaultName, exampleName, bundled, dev, -1);
    }

    void open(String defaultName, String exampleName, boolean bundled, boolean dev, int lockedRuntime) {
        nameInput = new TextInputState(defaultName != null ? defaultName : "");
        portInput = new TextInputState("");
        initHeapInput = new TextInputState("");
        maxHeapInput = new TextInputState("");
        maxInput = new TextInputState("");
        maxMode = 0;
        if (lockedRuntime >= 0 && lockedRuntime < RUNTIME_LABELS.length) {
            runtimeMode = lockedRuntime;
            runtimeLocked = true;
        } else {
            runtimeMode = 0;
            runtimeLocked = false;
        }
        profileMode = 0;
        devMode = runtimeLocked ? false : dev;
        observe = false;
        backlogTrace = false;
        stubMode = false;
        recordings = List.of();
        recording = 0;
        otelAgent = false;
        otelExportTarget = 0;
        jfrEnabled = false;
        chaos = false;
        chaosScenarios = List.of();
        chaosScenario = 0;
        webConsole = false;
        citrusTests = List.of();
        launchMode = 0;
        selectedRow = ROW_NAME;
        page = PAGE_OPTIONS;
        selectedProperty = 0;
        exampleTitle = exampleName != null ? exampleName : "Run";
        loadProperties(exampleName, bundled);
        visible = true;
    }

    void close() {
        visible = false;
    }

    String name() {
        return nameInput != null ? nameInput.text().trim() : "";
    }

    boolean isStubMode() {
        return stubMode;
    }

    void setError(String error) {
        this.errorMessage = error;
    }

    void setIntegrations(Supplier<List<IntegrationInfo>> integrations) {
        this.integrations = integrations;
    }

    /**
     * A warning when the port the app will listen on (the one given, else 8080) is taken already; null when it is free.
     * Checked again every couple of seconds, or when the port changes.
     */
    String portWarning(long now) {
        String text = portInput != null ? portInput.text().trim() : "";
        if (text.equals(checkedPort) && now - checkedAt < 2000) {
            return portWarning;
        }
        checkedPort = text;
        checkedAt = now;
        int port;
        try {
            port = text.isEmpty() ? PortCheck.DEFAULT_PORT : Integer.parseInt(text);
        } catch (NumberFormatException e) {
            portWarning = null;
            return null;
        }
        portWarning = PortCheck.warning(port, integrations.get());
        return portWarning;
    }

    /**
     * The chaos scenarios to offer next to Chaos testing, as --chaos takes them: a path relative to the folder the
     * integration runs in, or absolute. Call after open.
     */
    void setChaosScenarios(List<String> scenarios) {
        chaosScenarios = scenarios != null ? List.copyOf(scenarios) : List.of();
        chaosScenario = 0;
    }

    /** The folders with recorded answers to offer next to Stub, as --stub-answers takes them. Call after open. */
    void setRecordings(List<String> folders) {
        recordings = folders != null ? List.copyOf(folders) : List.of();
        recording = 0;
    }

    /** The recording picked for the stubs, or null for none. */
    String recording() {
        return recording > 0 && recording <= recordings.size() ? recordings.get(recording - 1) : null;
    }

    /**
     * The recordings of a folder that have answers of external systems (recordings/orders), as absolute paths; with
     * several, the folder of them all comes first.
     */
    static List<String> recordings(Path folder) {
        Path dir = folder.resolve(MessageRecording.RECORDINGS);
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try {
            List<Path> folders = StubAnswers.files(dir).stream().map(Path::getParent).distinct().toList();
            return Stream.concat(folders.size() > 1 ? Stream.of(dir) : Stream.empty(), folders.stream()).distinct()
                    .map(f -> f.toAbsolutePath().normalize().toString()).toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private String recordingName() {
        String picked = recording();
        return picked == null ? "none" : Path.of(picked).getFileName().toString();
    }

    private boolean picksRecording() {
        return stubMode && !recordings.isEmpty();
    }

    /** Only JBang has stubs: with another runtime the route would call the real systems. */
    private void toggleStub() {
        if (!runtimeLocked || runtimeMode == RUNTIME_JBANG) {
            stubMode = !stubMode;
            if (stubMode) {
                runtimeMode = RUNTIME_JBANG;
            }
        }
    }

    private void nextRuntime(int step) {
        runtimeMode = (runtimeMode + step + RUNTIME_LABELS.length) % RUNTIME_LABELS.length;
        stubMode &= runtimeMode == RUNTIME_JBANG;
    }

    /** The chaos scenario picked, or null for none. */
    String chaosScenario() {
        return chaosScenario > 0 && chaosScenario <= chaosScenarios.size() ? chaosScenarios.get(chaosScenario - 1) : null;
    }

    /** The chaos scenarios of an example, from the files of its catalog entry, as paths relative to the example. */
    static List<String> chaosScenarios(Collection<String> files) {
        return files.stream().filter(RunOptionsForm::isChaosScenario).sorted().toList();
    }

    /** The chaos scenarios of a folder (its test/chaos/*.chaos files), as absolute paths. */
    static List<String> chaosScenarios(Path folder) {
        Path dir = folder.resolve(CHAOS_SCENARIOS);
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(f -> Files.isRegularFile(f) && f.getFileName().toString().endsWith(".chaos"))
                    .map(f -> f.toAbsolutePath().normalize().toString()).sorted().toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private static boolean isChaosScenario(String file) {
        return file.startsWith(CHAOS_SCENARIOS + "/") && file.endsWith(".chaos")
                && file.indexOf('/', CHAOS_SCENARIOS.length() + 1) < 0;
    }

    /**
     * The name of the scenario picked, as the file without its folder and .chaos; without one, chaos is on with no
     * rules, which is not obvious from [x] alone.
     */
    private String chaosScenarioName() {
        String scenario = chaosScenario();
        if (scenario == null) {
            return "none, add rules yourself";
        }
        String name = Path.of(scenario).getFileName().toString();
        return name.substring(0, name.length() - ".chaos".length());
    }

    private boolean picksChaosScenario() {
        return chaos && !isProdProfile() && !chaosScenarios.isEmpty();
    }

    /**
     * The Citrus tests to offer instead of running the integration, as camel test run takes them: a path relative to
     * the folder the test runs in, such as {@code test/orders.citrus.it.yaml}. With tests the form starts on the launch
     * row, so it is seen.
     */
    void setCitrusTests(List<String> tests) {
        citrusTests = tests != null ? List.copyOf(tests) : List.of();
        launchMode = 0;
        if (!citrusTests.isEmpty()) {
            selectedRow = ROW_LAUNCH;
        }
    }

    /** The Citrus tests of an example, from the files of its catalog entry, as paths relative to the example. */
    static List<String> citrusTests(Collection<String> files) {
        return files.stream()
                .filter(f -> f.startsWith(CITRUS_TESTS + "/") && f.indexOf('/', CITRUS_TESTS.length() + 1) < 0)
                .filter(SourceValidator::isCitrusTest)
                .sorted().toList();
    }

    /** The Citrus tests of a folder (its test/*.citrus.it.yaml files), as paths relative to the folder. */
    static List<String> citrusTests(Path folder) {
        Path dir = folder.resolve(CITRUS_TESTS);
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(Files::isRegularFile)
                    .map(f -> f.getFileName().toString())
                    .filter(SourceValidator::isCitrusTest)
                    .map(f -> CITRUS_TESTS + "/" + f)
                    .sorted().toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private boolean hasCitrusTests() {
        return !citrusTests.isEmpty();
    }

    /** The choices of the launch row: run the integration, each test, and all tests when there are several. */
    private int launchChoices() {
        return 1 + citrusTests.size() + (citrusTests.size() > 1 ? 1 : 0);
    }

    /** Enter runs Citrus tests instead of the integration: the test starts the integration itself. */
    boolean isTestMode() {
        return launchMode > 0 && hasCitrusTests();
    }

    /** The Citrus tests that Enter runs, in order; empty when it runs the integration. */
    List<String> testsToRun() {
        if (!isTestMode()) {
            return List.of();
        }
        return launchMode <= citrusTests.size() ? List.of(citrusTests.get(launchMode - 1)) : citrusTests;
    }

    private String launchLabel() {
        if (!isTestMode()) {
            return "◂ run the integration ▸";
        }
        if (launchMode > citrusTests.size()) {
            return "◂ all " + citrusTests.size() + " Citrus tests ▸";
        }
        String test = citrusTests.get(launchMode - 1);
        return "◂ Citrus test " + test.substring(test.lastIndexOf('/') + 1) + " ▸";
    }

    /** The first row of the options page: the launch row when there are Citrus tests, the name otherwise. */
    private int firstRow() {
        return hasCitrusTests() ? ROW_LAUNCH : ROW_NAME;
    }

    /** Height of the options page: a row per option plus the border; the properties page is aligned to it. */
    private int optionsPageHeight() {
        return ROW_COUNT - firstRow() + 2 + (isTestMode() ? 1 : 0);
    }

    /** The row before or after the selected one, round the rows of the page; in test mode only the launch row. */
    private int moveRow(int delta) {
        if (isTestMode()) {
            return ROW_LAUNCH;
        }
        int first = firstRow();
        int count = ROW_COUNT - first;
        return first + ((selectedRow - first + delta) % count + count) % count;
    }

    /** Chaos is asked for, and the profile is not prod (where camel-chaos stays off). */
    boolean isChaosEnabled() {
        return chaos && !isProdProfile();
    }

    private boolean isProdProfile() {
        return "prod".equals(PROFILE_VALUES[profileMode]);
    }

    boolean isJaegerExport() {
        return otelAgent && otelExportTarget == 1;
    }

    boolean handleKeyEvent(KeyEvent ke) {
        if (!visible) {
            return false;
        }
        if (ke.isCancel()) {
            visible = false;
            return true;
        }
        if (ke.isConfirm()) {
            return true;
        }

        if (page == PAGE_OPTIONS) {
            return handleOptionsPage(ke);
        } else {
            return handlePropertiesPage(ke);
        }
    }

    void render(Frame frame, Rect area) {
        if (page == PAGE_OPTIONS) {
            renderOptionsPage(frame, area);
        } else {
            renderPropertiesPage(frame, area);
        }
    }

    void renderFooter(List<Span> spans) {
        if (page == PAGE_OPTIONS && isTestMode()) {
            hint(spans, TuiIcons.KEY_LEFT + TuiIcons.KEY_RIGHT, "run or test");
            hint(spans, "Enter", "test");
            hintLast(spans, "Esc", "back");
        } else if (page == PAGE_OPTIONS) {
            if (selectedRow == ROW_LAUNCH) {
                hint(spans, TuiIcons.KEY_LEFT + TuiIcons.KEY_RIGHT, "run or test");
            }
            hint(spans, "Tab", "next");
            if (selectedRow == ROW_RUNTIME || selectedRow == ROW_PROFILE || selectedRow == ROW_MAX) {
                hint(spans, "Space", "cycle");
            } else if (selectedRow >= ROW_CONSOLE) {
                hint(spans, "Space", "toggle");
            }
            if (selectedRow == ROW_CHAOS && picksChaosScenario()) {
                hint(spans, TuiIcons.KEY_LEFT + TuiIcons.KEY_RIGHT, "scenario");
            } else if (selectedRow == ROW_STUB && picksRecording()) {
                hint(spans, TuiIcons.KEY_LEFT + TuiIcons.KEY_RIGHT, "recording");
            } else if (hasProperties()) {
                hint(spans, TuiIcons.KEY_RIGHT, "properties");
            }
            hint(spans, "Enter", "launch");
            hintLast(spans, "Esc", "back");
        } else {
            hint(spans, TuiIcons.KEY_LEFT, "options");
            hint(spans, "+", "add");
            hint(spans, "Enter", "launch");
            hintLast(spans, "Esc", "back");
        }
    }

    List<String> buildArgs() {
        List<String> args = new ArrayList<>();
        String name = nameInput.text().trim();
        if (!name.isEmpty()) {
            args.add("--name=" + name);
        }
        args.add("--runtime=" + RUNTIME_VALUES[runtimeMode]);
        args.add("--profile=" + PROFILE_VALUES[profileMode]);
        String port = portInput.text().trim();
        if (!port.isEmpty()) {
            args.add("--port=" + port);
        }
        StringBuilder jvmArgs = new StringBuilder();
        String initHeap = initHeapInput.text().trim();
        if (!initHeap.isEmpty()) {
            jvmArgs.append("-Xms").append(initHeap);
        }
        String maxHeap = maxHeapInput.text().trim();
        if (!maxHeap.isEmpty()) {
            if (!jvmArgs.isEmpty()) {
                jvmArgs.append(" ");
            }
            jvmArgs.append("-Xmx").append(maxHeap);
        }
        if (!jvmArgs.isEmpty()) {
            args.add("--jvm-args=" + jvmArgs);
        }
        String maxVal = maxInput.text().trim();
        if (!maxVal.isEmpty() && !"0".equals(maxVal)) {
            args.add(MAX_FLAGS[maxMode] + maxVal);
        }
        if (devMode) {
            args.add("--dev");
        }
        if (observe) {
            args.add("--observe");
        }
        if (backlogTrace) {
            args.add("--backlog-trace");
        }
        if (stubMode) {
            args.add("--stub=remote");
            if (recording() != null) {
                args.add("--stub-answers=" + recording());
            }
        }
        if (otelAgent) {
            args.add("--open-telemetry-agent");
            if (otelExportTarget == 1) {
                args.add("--open-telemetry-agent-export=jaeger");
            }
        }
        if (jfrEnabled) {
            args.add("--jfr");
        }
        // camel-chaos stays off with profile prod, so the form does not ask for it then
        if (isChaosEnabled()) {
            String scenario = chaosScenario();
            args.add(scenario != null ? "--chaos=" + scenario : "--chaos");
        }
        if (webConsole) {
            args.add("--console");
        }
        if (properties != null) {
            for (PropertyEntry pe : properties) {
                String current = pe.valueInput().text();
                String key = pe.effectiveKey();
                if (key.isEmpty()) {
                    continue;
                }
                if (pe.isCustom() || !current.equals(pe.originalValue())) {
                    args.add("--prop=" + key + "=" + current);
                }
            }
        }
        return args;
    }

    // ---- Options page (page 0) ----

    private boolean handleOptionsPage(KeyEvent ke) {
        errorMessage = null;
        if (ke.isUp()) {
            selectedRow = moveRow(-1);
            return true;
        }
        if (ke.isDown() || ke.isFocusNext()) {
            if (selectedRow == ROW_LAST && hasProperties()) {
                page = PAGE_PROPERTIES;
                selectedProperty = 0;
            } else {
                selectedRow = moveRow(1);
            }
            return true;
        }
        if (ke.isFocusPrevious()) {
            selectedRow = moveRow(-1);
            return true;
        }
        // run the integration, or one of its Citrus tests, or all of them
        if (selectedRow == ROW_LAUNCH && hasCitrusTests()) {
            if (ke.isRight() || ke.isChar(' ')) {
                launchMode = (launchMode + 1) % launchChoices();
            } else if (ke.isLeft()) {
                launchMode = (launchMode - 1 + launchChoices()) % launchChoices();
            }
            return true;
        }
        // a chaos scenario next to Chaos testing: none, or one of them
        if ((ke.isRight() || ke.isLeft()) && selectedRow == ROW_CHAOS && picksChaosScenario()) {
            int count = chaosScenarios.size() + 1;
            chaosScenario = (chaosScenario + (ke.isRight() ? 1 : count - 1)) % count;
            return true;
        }
        if ((ke.isRight() || ke.isLeft()) && selectedRow == ROW_STUB && picksRecording()) {
            int count = recordings.size() + 1;
            recording = (recording + (ke.isRight() ? 1 : count - 1)) % count;
            return true;
        }
        if (ke.isRight() && selectedRow == ROW_OTEL_AGENT && otelAgent) {
            otelExportTarget = (otelExportTarget + 1) % 2;
            return true;
        }
        if (ke.isLeft() && selectedRow == ROW_OTEL_AGENT && otelAgent) {
            otelExportTarget = (otelExportTarget + 1) % 2;
            return true;
        }
        if (ke.isRight() && hasProperties() && selectedRow >= ROW_OTEL_AGENT) {
            page = PAGE_PROPERTIES;
            selectedProperty = 0;
            return true;
        }

        if (ke.isChar('+') && selectedRow >= ROW_CONSOLE) {
            page = PAGE_PROPERTIES;
            addCustomProperty();
            return true;
        }

        // Runtime row: Space or Left/Right cycles (unless locked)
        if (selectedRow == ROW_RUNTIME && !runtimeLocked) {
            if (ke.isChar(' ') || ke.isRight()) {
                nextRuntime(1);
                return true;
            }
            if (ke.isLeft()) {
                nextRuntime(-1);
                return true;
            }
        }

        // Profile row: Space or Left/Right cycles
        if (selectedRow == ROW_PROFILE) {
            if (ke.isChar(' ') || ke.isRight() || ke.isLeft()) {
                profileMode = (profileMode + 1) % PROFILE_LABELS.length;
                return true;
            }
        }

        // Max row: Space cycles mode
        if (ke.isChar(' ') && selectedRow == ROW_MAX) {
            maxMode = (maxMode + 1) % MAX_MODES.length;
            return true;
        }

        // Checkbox rows: Space toggles
        if (ke.isChar(' ') && selectedRow >= ROW_CONSOLE) {
            switch (selectedRow) {
                case ROW_DEV -> {
                    if (!runtimeLocked)
                        devMode = !devMode;
                }
                case ROW_OBSERVE -> observe = !observe;
                case ROW_TRACE -> backlogTrace = !backlogTrace;
                case ROW_STUB -> toggleStub();
                case ROW_OTEL_AGENT -> otelAgent = !otelAgent;
                case ROW_JFR -> jfrEnabled = !jfrEnabled;
                case ROW_CHAOS -> {
                    if (!isProdProfile())
                        chaos = !chaos;
                }
                case ROW_CONSOLE -> webConsole = !webConsole;
            }
            return true;
        }

        // Text field rows: delegate to active input (skip runtime row — it uses cycling)
        if (selectedRow <= ROW_MAX && selectedRow != ROW_RUNTIME && selectedRow != ROW_PROFILE) {
            TextInputState active = activeInput();
            if (active != null) {
                if (selectedRow == ROW_INIT_HEAP || selectedRow == ROW_MAX_HEAP) {
                    handleHeapInput(ke, active);
                } else {
                    handleTextInput(ke, active, selectedRow == ROW_PORT || selectedRow == ROW_MAX);
                }
            }
            return true;
        }

        return true;
    }

    // ---- Properties page (page 1) ----

    private boolean handlePropertiesPage(KeyEvent ke) {
        if (ke.isChar('+')) {
            addCustomProperty();
            return true;
        }
        if (ke.isUp()) {
            editingKey = false;
            if (selectedProperty == 0) {
                page = PAGE_OPTIONS;
                selectedRow = ROW_LAST;
            } else {
                selectedProperty--;
            }
            return true;
        }
        if (ke.isDown()) {
            editingKey = false;
            if (selectedProperty < properties.size() - 1) {
                selectedProperty++;
            }
            return true;
        }
        if (ke.isFocusNext()) {
            PropertyEntry current = properties.get(selectedProperty);
            if (current.isCustom() && editingKey) {
                editingKey = false;
            } else if (selectedProperty < properties.size() - 1) {
                editingKey = false;
                selectedProperty++;
            }
            return true;
        }
        if (ke.isFocusPrevious()) {
            PropertyEntry current = properties.get(selectedProperty);
            if (current.isCustom() && !editingKey) {
                editingKey = true;
            } else if (selectedProperty == 0) {
                editingKey = false;
                page = PAGE_OPTIONS;
                selectedRow = ROW_LAST;
            } else {
                editingKey = false;
                selectedProperty--;
            }
            return true;
        }
        if (ke.isLeft()) {
            PropertyEntry current = properties.get(selectedProperty);
            TextInputState active = editingKey ? current.keyInput() : current.valueInput();
            if (active.cursorPosition() == 0) {
                if (current.isCustom() && !editingKey) {
                    editingKey = true;
                    return true;
                }
                page = PAGE_OPTIONS;
                selectedRow = ROW_LAST;
                editingKey = false;
                return true;
            }
        }
        if (ke.isDeleteBackward()) {
            PropertyEntry current = properties.get(selectedProperty);
            if (current.isCustom() && editingKey) {
                if (current.keyInput().text().isEmpty()) {
                    properties.remove(selectedProperty);
                    if (selectedProperty >= properties.size() && selectedProperty > 0) {
                        selectedProperty--;
                    }
                    if (properties.isEmpty()) {
                        page = PAGE_OPTIONS;
                        selectedRow = ROW_LAST;
                    }
                    return true;
                }
            }
        }

        // Text editing for selected property
        PropertyEntry current = properties.get(selectedProperty);
        TextInputState active = (current.isCustom() && editingKey) ? current.keyInput() : current.valueInput();
        handleTextInput(ke, active, false);
        return true;
    }

    private void addCustomProperty() {
        if (properties == null) {
            properties = new ArrayList<>();
        }
        PropertyEntry entry = new PropertyEntry("", "", new TextInputState(""), new TextInputState(""));
        properties.add(entry);
        selectedProperty = properties.size() - 1;
        editingKey = true;
    }

    // ---- Rendering ----

    private void renderOptionsPage(Frame frame, Rect area) {
        // wide enough for the runtime cycler to show all runtimes (Camel Main, Spring Boot, Quarkus, JBang)
        int popupW = Math.min(80, area.width() - 4);
        String warning = portWarning(MonotonicClock.millis());
        int popupH = optionsPageHeight() + (errorMessage != null ? 1 : 0) + (warning != null ? 1 : 0);
        Rect popup = DialogHelper.centered(area, popupW, popupH);

        frame.renderWidget(Clear.INSTANCE, popup);

        String title = (isTestMode() ? " Test: " : " Run: ") + exampleTitle;
        if (hasProperties()) {
            title += " (1/2) ";
        } else {
            title += " ";
        }

        Block block = Block.builder()
                .borderType(BorderType.ROUNDED).borders(Borders.ALL)
                .title(title)
                .build();
        frame.renderWidget(block, popup);

        int innerX = popup.left() + 2;
        int innerW = popup.width() - 4;
        int labelW = 18;
        int fieldW = innerW - labelW;
        int rowY = popup.top() + 1;

        if (hasCitrusTests()) {
            renderLaunchRow(frame, innerX, rowY, labelW, fieldW);
            rowY++;
        }
        int optionsY = rowY;

        renderLabel(frame, innerX, rowY, labelW, "Name:", selectedRow == ROW_NAME);
        renderTextInput(frame, innerX + labelW, rowY, fieldW, nameInput, selectedRow == ROW_NAME);
        rowY++;

        renderLabel(frame, innerX, rowY, labelW, "Runtime:", selectedRow == ROW_RUNTIME);
        if (runtimeLocked) {
            String locked = RUNTIME_LABELS[runtimeMode] + " 🔒";
            frame.renderWidget(
                    Paragraph.builder().text(Text.raw(locked)).style(Style.EMPTY.dim()).build(),
                    new Rect(innerX + labelW, rowY, fieldW, 1));
        } else {
            renderCycler(frame, innerX + labelW, rowY, fieldW, RUNTIME_LABELS, runtimeMode, selectedRow == ROW_RUNTIME);
        }
        rowY++;

        renderLabel(frame, innerX, rowY, labelW, "Profile:", selectedRow == ROW_PROFILE);
        renderCycler(frame, innerX + labelW, rowY, fieldW, PROFILE_LABELS, profileMode, selectedRow == ROW_PROFILE);
        rowY++;

        renderLabel(frame, innerX, rowY, labelW, "Port:", selectedRow == ROW_PORT);
        renderTextInput(frame, innerX + labelW, rowY, fieldW, portInput, selectedRow == ROW_PORT);
        rowY++;

        renderLabel(frame, innerX, rowY, labelW, "Init heap (-Xms):", selectedRow == ROW_INIT_HEAP);
        renderTextInputWithHint(frame, innerX + labelW, rowY, fieldW, initHeapInput, selectedRow == ROW_INIT_HEAP,
                "e.g. 128m, 1g");
        rowY++;

        renderLabel(frame, innerX, rowY, labelW, "Max heap (-Xmx):", selectedRow == ROW_MAX_HEAP);
        renderTextInputWithHint(frame, innerX + labelW, rowY, fieldW, maxHeapInput, selectedRow == ROW_MAX_HEAP,
                "e.g. 256m, 2g");
        rowY++;

        renderLabel(frame, innerX, rowY, labelW, MAX_MODES[maxMode], selectedRow == ROW_MAX);
        renderTextInput(frame, innerX + labelW, rowY, fieldW, maxInput, selectedRow == ROW_MAX);
        rowY++;

        renderCheckbox(frame, innerX, rowY, innerW, "Web console (" + consolePath(runtimeMode) + ")", webConsole,
                selectedRow == ROW_CONSOLE);
        rowY++;

        if (runtimeLocked) {
            frame.renderWidget(Paragraph.from(Line.from(
                    Span.styled(" [ ] Dev mode (not available for Maven projects)", Style.EMPTY.dim()))),
                    new Rect(innerX, rowY, innerW, 1));
        } else {
            renderCheckbox(frame, innerX, rowY, innerW, "Dev mode (live reload)", devMode, selectedRow == ROW_DEV);
        }
        rowY++;

        renderCheckbox(frame, innerX, rowY, innerW, "Observe (health + metrics)", observe, selectedRow == ROW_OBSERVE);
        rowY++;

        renderCheckbox(frame, innerX, rowY, innerW, "Backlog trace", backlogTrace, selectedRow == ROW_TRACE);
        rowY++;

        renderCheckbox(frame, innerX, rowY, innerW, stubLabel(), stubMode, selectedRow == ROW_STUB);
        rowY++;

        renderCheckbox(frame, innerX, rowY, innerW, "OTel Java Agent (auto-instrument)", otelAgent,
                selectedRow == ROW_OTEL_AGENT);
        if (otelAgent) {
            String tuiLabel = otelExportTarget == 0 ? "[TUI]" : " TUI ";
            String jaegerLabel = otelExportTarget == 1 ? "[Jaeger]" : " Jaeger ";
            Style tuiStyle = otelExportTarget == 0 ? Style.EMPTY.bold() : Style.EMPTY.dim();
            Style jaegerStyle = otelExportTarget == 1 ? Style.EMPTY.bold() : Style.EMPTY.dim();
            int exportX = innerX + 38;
            Rect exportArea = new Rect(exportX, rowY, innerW - 36, 1);
            frame.renderWidget(Paragraph.from(Line.from(
                    Span.styled(tuiLabel, tuiStyle),
                    Span.styled(" ", Style.EMPTY),
                    Span.styled(jaegerLabel, jaegerStyle))), exportArea);
        }
        rowY++;

        renderCheckbox(frame, innerX, rowY, innerW, "Java Flight Recorder (JFR)", jfrEnabled, selectedRow == ROW_JFR);
        rowY++;

        if (isProdProfile()) {
            frame.renderWidget(Paragraph.from(Line.from(
                    Span.styled(" [ ] Chaos testing (not available with profile prod)",
                            selectedRow == ROW_CHAOS ? Style.EMPTY.dim().reversed() : Style.EMPTY.dim()))),
                    new Rect(innerX, rowY, innerW, 1));
        } else if (picksChaosScenario()) {
            renderCheckbox(frame, innerX, rowY, innerW,
                    "Chaos testing, scenario: ◂ " + chaosScenarioName() + " ▸",
                    chaos, selectedRow == ROW_CHAOS);
        } else {
            renderCheckbox(frame, innerX, rowY, innerW, "Chaos testing (inject faults with camel-chaos)", chaos,
                    selectedRow == ROW_CHAOS);
        }
        if (isTestMode()) {
            greyOutForTest(frame, new Rect(innerX, optionsY, innerW, rowY - optionsY + 1));
            rowY++;
        }

        if (warning != null) {
            rowY++;
            frame.renderWidget(Paragraph.from(Line.from(
                    Span.styled(TuiIcons.HEALTH_WARN + " " + warning, Theme.warning()))),
                    new Rect(innerX, rowY, innerW, 1));
        }
        if (errorMessage != null) {
            rowY++;
            Rect errorArea = new Rect(innerX, rowY, innerW, 1);
            frame.renderWidget(Paragraph.from(Line.from(
                    Span.styled(TuiIcons.HEALTH_WARN + " " + errorMessage, Theme.error().bold()))), errorArea);
        }
    }

    private String stubLabel() {
        if (picksRecording()) {
            return "Stub, with the recorded answers of: ◂ " + recordingName() + " ▸";
        }
        if (runtimeLocked && runtimeMode != RUNTIME_JBANG) {
            return "Stub (not available for Maven projects)";
        }
        return recordings.isEmpty()
                ? "Stub (no Docker needed, runs with JBang)" : "Stub (no Docker needed, can give recorded answers)";
    }

    private void renderLaunchRow(Frame frame, int x, int y, int labelW, int fieldW) {
        renderLabel(frame, x, y, labelW, "Launch:", selectedRow == ROW_LAUNCH);
        frame.renderWidget(
                Paragraph.from(Line.from(Span.styled(launchLabel(),
                        selectedRow == ROW_LAUNCH ? Style.EMPTY.bold() : Style.EMPTY))),
                new Rect(x + labelW, y, fieldW, 1));
    }

    /**
     * Greys out the options, which do not apply to a test: it starts the integration itself, as its camel: cli: run:
     * action says. The line below them says so.
     */
    private static void greyOutForTest(Frame frame, Rect options) {
        frame.buffer().setStyle(options, Style.EMPTY.dim());
        frame.renderWidget(Paragraph.from(Line.from(Span.styled(
                TuiIcons.CITRUS + " The test starts the integration itself (its camel: cli: run: action)",
                Theme.muted()))), new Rect(options.x(), options.y() + options.height(), options.width(), 1));
    }

    private void renderPropertiesPage(Frame frame, Rect area) {
        int popupW = Math.min(100, area.width() - 4);
        int propCount = properties != null ? properties.size() : 0;
        int popupH = Math.min(propCount + 2, Math.min(20, area.height() - 4));
        // use the same y-offset as page 1 (based on page 1's fixed height) so both pages align
        Rect page1 = DialogHelper.centered(area, popupW, optionsPageHeight());
        Rect popup = new Rect(page1.x(), page1.y(), page1.width(), Math.min(popupH, area.height()));

        frame.renderWidget(Clear.INSTANCE, popup);

        Block block = Block.builder()
                .borderType(BorderType.ROUNDED).borders(Borders.ALL)
                .title(" Run: " + exampleTitle + " — Properties (2/2) ")
                .build();
        frame.renderWidget(block, popup);

        int innerX = popup.left() + 2;
        int innerW = popup.width() - 4;
        int maxKeyLen = 0;
        for (PropertyEntry pe : properties) {
            maxKeyLen = Math.max(maxKeyLen, pe.key().length());
        }
        int labelW = Math.min(maxKeyLen + 2, innerW * 3 / 5);
        int fieldW = innerW - labelW;

        int rowY = popup.top() + 1;
        int visibleRows = popup.height() - 2;
        int scrollOffset = Math.max(0, selectedProperty - visibleRows + 1);

        for (int i = scrollOffset; i < properties.size() && (rowY - popup.top() - 1) < visibleRows; i++) {
            PropertyEntry pe = properties.get(i);
            boolean selected = (i == selectedProperty);

            if (pe.isCustom()) {
                // Custom entry: editable key and value
                if (selected && editingKey) {
                    renderTextInput(frame, innerX, rowY, labelW - 1, pe.keyInput(), true);
                } else {
                    String keyText = pe.keyInput().text();
                    Style keyStyle = selected ? Style.EMPTY.bold() : (keyText.isEmpty() ? Style.EMPTY.dim() : Style.EMPTY);
                    Rect keyArea = new Rect(innerX, rowY, labelW - 1, 1);
                    frame.renderWidget(Paragraph.from(Line.from(
                            Span.styled(keyText.isEmpty() ? "<key>" : keyText, keyStyle))), keyArea);
                }
                Rect colonArea = new Rect(innerX + labelW - 1, rowY, 1, 1);
                frame.renderWidget(Paragraph.from(Line.from(Span.styled(":", Style.EMPTY.dim()))), colonArea);
                if (selected && !editingKey) {
                    renderTextInput(frame, innerX + labelW, rowY, fieldW, pe.valueInput(), true);
                } else {
                    String text = pe.valueInput().text();
                    Style style = text.isEmpty() ? Style.EMPTY.dim() : Style.EMPTY;
                    Rect valArea = new Rect(innerX + labelW, rowY, fieldW, 1);
                    frame.renderWidget(Paragraph.from(Line.from(
                            Span.styled(text.isEmpty() ? "<value>" : text, style))), valArea);
                }
            } else {
                // Loaded entry: fixed key, editable value
                String keyLabel = pe.key() + ":";
                renderLabel(frame, innerX, rowY, labelW, TuiHelper.truncate(keyLabel, labelW), selected);

                boolean modified = !pe.valueInput().text().equals(pe.originalValue());
                if (selected) {
                    renderTextInput(frame, innerX + labelW, rowY, fieldW, pe.valueInput(), true);
                } else {
                    String text = pe.valueInput().text();
                    Style style = modified ? Style.EMPTY.bold() : Style.EMPTY;
                    Rect inputArea = new Rect(innerX + labelW, rowY, fieldW, 1);
                    frame.renderWidget(Paragraph.from(Line.from(
                            Span.styled(text.isEmpty() ? "—" : text, style))), inputArea);
                }
            }
            rowY++;
        }
    }

    // ---- Properties loading ----

    private void loadProperties(String exampleName, boolean bundled) {
        properties = new ArrayList<>();
        if (exampleName == null || exampleName.isEmpty()) {
            return;
        }
        String content;
        if (bundled) {
            content = DocHelper.loadResourceContent("examples/" + exampleName + "/application.properties");
        } else {
            content = DocHelper.downloadContent(
                    "https://raw.githubusercontent.com/apache/camel-jbang-examples/main/"
                                                + exampleName + "/application.properties");
        }
        if (content == null || content.isBlank()) {
            return;
        }
        for (String line : content.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int eq = trimmed.indexOf('=');
            if (eq > 0) {
                String key = trimmed.substring(0, eq).trim();
                String value = trimmed.substring(eq + 1).trim();
                properties.add(new PropertyEntry(key, value, null, new TextInputState(value)));
            }
        }
    }

    private boolean hasProperties() {
        return properties != null && !properties.isEmpty();
    }

    // ---- Shared helpers ----

    private TextInputState activeInput() {
        return switch (selectedRow) {
            case ROW_NAME -> nameInput;
            case ROW_PORT -> portInput;
            case ROW_INIT_HEAP -> initHeapInput;
            case ROW_MAX_HEAP -> maxHeapInput;
            case ROW_MAX -> maxInput;
            default -> null;
        };
    }

    private void handleHeapInput(KeyEvent ke, TextInputState active) {
        if (ke.isDeleteBackward()) {
            active.deleteBackward();
        } else if (ke.isDeleteForward()) {
            active.deleteForward();
        } else if (ke.isLeft()) {
            active.moveCursorLeft();
        } else if (ke.isRight()) {
            active.moveCursorRight();
        } else if (ke.isHome()) {
            active.moveCursorToStart();
        } else if (ke.isEnd()) {
            active.moveCursorToEnd();
        } else if (FormHelper.typedText(ke) != null) {
            char c = ke.string().charAt(0);
            String text = active.text();
            if (Character.isDigit(c)) {
                // only allow digits before any suffix
                if (text.isEmpty() || Character.isDigit(text.charAt(text.length() - 1))) {
                    active.insert(c);
                }
            } else if ((c == 'k' || c == 'm' || c == 'g') && !text.isEmpty()
                    && Character.isDigit(text.charAt(text.length() - 1))) {
                active.insert(c);
            }
        }
    }

    String validate() {
        if (isTestMode()) {
            // the options of the form do not apply to a test
            return null;
        }
        String port = portInput.text().trim();
        if (!port.isEmpty()) {
            try {
                int p = Integer.parseInt(port);
                if (p < 0 || p > 65535) {
                    return "Port must be 0-65535";
                }
            } catch (NumberFormatException e) {
                return "Invalid port: " + port;
            }
        }
        String initHeap = initHeapInput.text().trim();
        String maxHeap = maxHeapInput.text().trim();
        if (!initHeap.isEmpty() && !isValidHeap(initHeap)) {
            return "Invalid init heap: " + initHeap;
        }
        if (!maxHeap.isEmpty() && !isValidHeap(maxHeap)) {
            return "Invalid max heap: " + maxHeap;
        }
        if (!initHeap.isEmpty() && !maxHeap.isEmpty()) {
            long initBytes = parseHeapBytes(initHeap);
            long maxBytes = parseHeapBytes(maxHeap);
            if (initBytes > maxBytes) {
                return "Init heap cannot exceed max heap";
            }
        }
        return null;
    }

    private static boolean isValidHeap(String value) {
        return value.matches("\\d+[kmg]?");
    }

    private static long parseHeapBytes(String value) {
        char last = value.charAt(value.length() - 1);
        if (Character.isDigit(last)) {
            return Long.parseLong(value);
        }
        long num = Long.parseLong(value.substring(0, value.length() - 1));
        return switch (last) {
            case 'k' -> num * 1024;
            case 'm' -> num * 1024 * 1024;
            case 'g' -> num * 1024 * 1024 * 1024;
            default -> num;
        };
    }

    private void handleTextInput(KeyEvent ke, TextInputState active, boolean digitsOnly) {
        TextEditing.handle(active, ke, digitsOnly ? Character::isDigit : null);
    }

    private void renderLabel(Frame frame, int x, int y, int w, String label, boolean selected) {
        FormHelper.renderLabel(frame, x, y, w, label, selected);
    }

    private void renderTextInput(Frame frame, int x, int y, int w, TextInputState state, boolean active) {
        renderTextInputWithHint(frame, x, y, w, state, active, null);
    }

    private void renderTextInputWithHint(
            Frame frame, int x, int y, int w, TextInputState state, boolean active, String hint) {
        // an inactive empty field without a hint shows a dash so the row does not look blank
        String placeholder = hint != null ? hint : (active ? null : "—");
        FormHelper.renderTextField(frame, new Rect(x, y, w, 1), state, active, placeholder);
    }

    private void renderCycler(Frame frame, int x, int y, int w, String[] labels, int active, boolean selected) {
        List<Span> spans = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) {
            if (i > 0) {
                spans.add(Span.styled(" ", Style.EMPTY));
            }
            if (i == active) {
                spans.add(Span.styled("[" + labels[i] + "]", selected ? Style.EMPTY.bold() : Style.EMPTY));
            } else {
                spans.add(Span.styled(" " + labels[i] + " ", Style.EMPTY.dim()));
            }
        }
        Rect area = new Rect(x, y, w, 1);
        frame.renderWidget(Paragraph.from(Line.from(spans)), area);
    }

    private void renderCheckbox(Frame frame, int x, int y, int w, String label, boolean checked, boolean selected) {
        String box = checked ? "[x]" : "[ ]";
        Style style = selected ? Style.EMPTY.bold().reversed() : Style.EMPTY;
        Rect cbArea = new Rect(x, y, w, 1);
        frame.renderWidget(Paragraph.from(Line.from(
                Span.styled(" " + box + " " + label, style))), cbArea);
    }

    record PropertyEntry(String key, String originalValue, TextInputState keyInput, TextInputState valueInput) {
        boolean isCustom() {
            return keyInput != null;
        }

        String effectiveKey() {
            return keyInput != null ? keyInput.text().trim() : key;
        }
    }
}
