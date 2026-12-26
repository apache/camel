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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.KeyModifiers;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A Citrus test in the Source tab (CAMEL-28887): Tab completes the actions, keys and functions of Citrus, as SourceTab
 * gives them, and the test is checked as a Citrus test, not against the YAML DSL schema of Camel, which refused to save
 * any test.
 */
class SourceCitrusTestTest {

    private static final String TEST = """
            name: orders
            variables:
              - name: id
                value: "42"
            actions:
              - echo:
                  message: "Order ${id}"
            """;

    @TempDir
    Path tempDir;

    private final AtomicReference<String> lastNotification = new AtomicReference<>();

    @BeforeEach
    void setUp() {
        Theme.resetForTesting();
    }

    /** A test in the editor, with the providers and checks SourceTab gives a Citrus test. */
    private SourceViewer viewer(String src) throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("test"));
        Path file = dir.resolve("orders.citrus.it.yaml");
        Files.writeString(file, src, StandardCharsets.UTF_8);
        SourceViewer viewer = new SourceViewer();
        viewer.setNotificationCallback((msg, error) -> lastNotification.set(msg));
        assertThat(SourceCitrusEdit.configure(viewer, file, tempDir, new DefaultCamelCatalog(), null)).isTrue();
        viewer.loadFile(file);
        viewer.enterEditMode();
        return viewer;
    }

    private static void key(SourceViewer viewer, KeyCode code) {
        viewer.handleKeyEvent(KeyEvent.ofKey(code, KeyModifiers.NONE));
    }

    /** The cursor to the end of a line. */
    private static void endOf(SourceViewer viewer, int row) {
        for (int i = 0; i < row; i++) {
            key(viewer, KeyCode.DOWN);
        }
        key(viewer, KeyCode.END);
    }

    private static String line(SourceViewer viewer, int row) {
        return viewer.editText().split("\n", -1)[row];
    }

    @Test
    void anotherFileIsNoCitrusTest() {
        assertThat(SourceCitrusEdit.configure(
                new SourceViewer(), tempDir.resolve("orders.camel.yaml"), tempDir, new DefaultCamelCatalog(), null))
                .isFalse();
    }

    @Test
    void anActionIsCompletedAsAnItem() throws Exception {
        SourceViewer viewer = viewer("name: orders\nactions:\n  - ec\n");
        endOf(viewer, 2);
        key(viewer, KeyCode.TAB);
        key(viewer, KeyCode.ENTER);
        assertThat(line(viewer, 2)).isEqualTo("  - echo:");
        assertThat(line(viewer, 3)).isEqualTo("      ");
    }

    @Test
    void aFunctionIsCompletedWithItsParentheses() throws Exception {
        SourceViewer viewer = viewer("name: orders\nvariables:\n  - name: id\n    value: citrus:randomU\n");
        endOf(viewer, 3);
        key(viewer, KeyCode.TAB);
        key(viewer, KeyCode.ENTER);
        assertThat(line(viewer, 3)).isEqualTo("    value: citrus:randomUUID()");
    }

    @Test
    void aTestIsSavedAndCheckedAsACitrusTest() throws Exception {
        SourceViewer viewer = viewer(TEST);
        assertThat(viewer.inlineErrors()).isEmpty();
        // the name orders becomes orders2
        endOf(viewer, 0);
        viewer.handleKeyEvent(KeyEvent.ofChar('2', KeyModifiers.NONE));
        viewer.handleKeyEvent(KeyEvent.ofChar('s', KeyModifiers.CTRL));
        assertThat(Files.readString(tempDir.resolve("test/orders.citrus.it.yaml"), StandardCharsets.UTF_8))
                .startsWith("name: orders2\n");
        assertThat(lastNotification.get()).isEqualTo("Saved: orders.citrus.it.yaml");
    }

    @Test
    void theProblemOfATestIsSaidButTheTestIsSaved() throws Exception {
        // echo becomes ech, an action Citrus does not have
        SourceViewer viewer = viewer(TEST);
        endOf(viewer, 5);
        key(viewer, KeyCode.BACKSPACE);
        key(viewer, KeyCode.BACKSPACE);
        viewer.handleKeyEvent(KeyEvent.ofChar(':', KeyModifiers.NONE));
        assertThat(line(viewer, 5)).isEqualTo("  - ech:");
        viewer.handleKeyEvent(KeyEvent.ofChar('s', KeyModifiers.CTRL));
        assertThat(Files.readString(tempDir.resolve("test/orders.citrus.it.yaml"), StandardCharsets.UTF_8))
                .contains("  - ech:");
        assertThat(lastNotification.get()).startsWith("Saved: orders.citrus.it.yaml with 1 Citrus problem: Line 6:");
        assertThat(viewer.inlineErrors()).containsKey(5);
    }
}
