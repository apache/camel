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
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.KeyModifiers;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.assist.JavaChainContext;
import org.apache.camel.dsl.jbang.assist.JavaDslCompletions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tab completion of the Java DSL route chain in the Source editor (CAMEL-25241).
 */
class JavaDslCompletionTest {

    private static CamelCatalog catalog;

    @TempDir
    Path tempDir;

    @BeforeAll
    static void loadCatalog() {
        catalog = new DefaultCamelCatalog();
    }

    @BeforeEach
    void setUp() {
        Theme.resetForTesting();
    }

    /** The context at the end of the last line. */
    private static JavaChainContext at(String... lines) {
        int row = lines.length - 1;
        return JavaChainContext.at(List.of(lines), row, lines[row].length());
    }

    private SourceViewer viewer(String src) throws Exception {
        Path file = tempDir.resolve("MyRoute.java");
        Files.writeString(file, src, StandardCharsets.UTF_8);
        AtomicReference<List<IntegrationInfo>> data = new AtomicReference<>(List.of());
        AtomicReference<List<InfraInfo>> infraData = new AtomicReference<>(List.of());
        SourceEditAssist assist = new SourceEditAssist(new MonitorContext(data, infraData));
        SourceViewer viewer = new SourceViewer();
        viewer.completion().setAutocompleteProvider(assist::provideYamlKeyCompletions);
        viewer.completion().setAutocompleteValueProvider(assist::provideYamlValueCompletions);
        viewer.completion().setUriCompletion("java");
        viewer.completion().setSimpleCompletion(assist::provideSimpleCompletions);
        viewer.completion().setJavaCompletion(c -> JavaDslCompletions.provide(catalog, c));
        viewer.loadFile(file);
        viewer.enterEditMode();
        return viewer;
    }

    /** Puts the cursor at the end of the line. */
    private static void cursorAt(SourceViewer viewer, int row) {
        for (int i = 0; i < row; i++) {
            viewer.handleKeyEvent(KeyEvent.ofKey(KeyCode.DOWN, KeyModifiers.NONE));
        }
        viewer.handleKeyEvent(KeyEvent.ofKey(KeyCode.END, KeyModifiers.NONE));
    }

    private static void tab(SourceViewer viewer) {
        viewer.handleKeyEvent(KeyEvent.ofKey(KeyCode.TAB, KeyModifiers.NONE));
    }

    private static void enter(SourceViewer viewer) {
        viewer.handleKeyEvent(KeyEvent.ofKey(KeyCode.ENTER, KeyModifiers.NONE));
    }

    private static void type(SourceViewer viewer, String text) {
        for (char ch : text.toCharArray()) {
            viewer.handleKeyEvent(KeyEvent.ofChar(ch, KeyModifiers.NONE));
        }
    }

    private static String line(SourceViewer viewer, int row) {
        return viewer.editText().split("\n")[row];
    }

    @Test
    void anEipIsInsertedWithTheCursorInItsArguments() throws Exception {
        SourceViewer viewer = viewer("""
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("timer:tick")
                            .spl
                    }
                }
                """);
        cursorAt(viewer, 3);
        tab(viewer);
        enter(viewer);
        assertThat(line(viewer, 3)).isEqualTo("            .split()");
        type(viewer, "body()");
        assertThat(line(viewer, 3)).isEqualTo("            .split(body())");
    }

    @Test
    void anOptionOfTheEip() throws Exception {
        SourceViewer viewer = viewer("""
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("timer:tick")
                            .split(body()).strea
                    }
                }
                """);
        cursorAt(viewer, 3);
        tab(viewer);
        enter(viewer);
        assertThat(line(viewer, 3)).isEqualTo("            .split(body()).streaming()");
    }

    @Test
    void theUriStringStaysWithTheUriCompletion() throws Exception {
        SourceViewer viewer = viewer("""
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("timer:tick")
                            .to("sed");
                    }
                }
                """);
        for (int i = 0; i < 3; i++) {
            viewer.handleKeyEvent(KeyEvent.ofKey(KeyCode.DOWN, KeyModifiers.NONE));
        }
        viewer.handleKeyEvent(KeyEvent.ofKey(KeyCode.END, KeyModifiers.NONE));
        for (int i = 0; i < 3; i++) {
            viewer.handleKeyEvent(KeyEvent.ofKey(KeyCode.LEFT, KeyModifiers.NONE));
        }
        tab(viewer);
        type(viewer, "a");
        enter(viewer);
        assertThat(line(viewer, 3)).isEqualTo("            .to(\"seda:\");");
    }
}
