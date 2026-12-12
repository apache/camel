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
import org.apache.camel.dsl.jbang.assist.XmlCompletionContext;
import org.apache.camel.dsl.jbang.assist.XmlCompletions;
import org.apache.camel.dsl.jbang.assist.XmlSchemaModel;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tab completion of the XML DSL in the Source editor (CAMEL-25240).
 */
class XmlCompletionTest {

    private static CamelCatalog catalog;
    private static XmlSchemaModel model;

    @TempDir
    Path tempDir;

    @BeforeAll
    static void loadSchema() {
        catalog = new DefaultCamelCatalog();
        model = XmlCompletions.model(catalog);
    }

    @BeforeEach
    void setUp() {
        Theme.resetForTesting();
    }

    private static XmlCompletionContext at(String... lines) {
        int row = lines.length - 1;
        return XmlCompletionContext.at(List.of(lines), row, lines[row].length());
    }

    private SourceViewer viewer(String src) throws Exception {
        Path file = tempDir.resolve("routes.xml");
        Files.writeString(file, src, StandardCharsets.UTF_8);
        AtomicReference<List<IntegrationInfo>> data = new AtomicReference<>(List.of());
        AtomicReference<List<InfraInfo>> infraData = new AtomicReference<>(List.of());
        SourceEditAssist assist = new SourceEditAssist(new MonitorContext(data, infraData));
        SourceViewer viewer = new SourceViewer();
        viewer.completion().setAutocompleteProvider(assist::provideYamlKeyCompletions);
        viewer.completion().setAutocompleteValueProvider(assist::provideYamlValueCompletions);
        viewer.completion().setUriCompletion("xml");
        viewer.completion().setSimpleCompletion(assist::provideSimpleCompletions);
        viewer.completion().setXmlCompletion((c, lines) -> XmlCompletions.provide(catalog, c, List::of));
        viewer.loadFile(file);
        viewer.enterEditMode();
        return viewer;
    }

    /** Puts the cursor on the line, before the given text at its end. */
    private static void cursorAt(SourceViewer viewer, int row, String tail) {
        for (int i = 0; i < row; i++) {
            viewer.handleKeyEvent(KeyEvent.ofKey(KeyCode.DOWN, KeyModifiers.NONE));
        }
        viewer.handleKeyEvent(KeyEvent.ofKey(KeyCode.END, KeyModifiers.NONE));
        for (int i = 0; i < tail.length(); i++) {
            viewer.handleKeyEvent(KeyEvent.ofKey(KeyCode.LEFT, KeyModifiers.NONE));
        }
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
    void anElementThenALanguageInIt() throws Exception {
        SourceViewer viewer = viewer("""
                <routes xmlns="http://camel.apache.org/schema/xml-io">
                    <route>
                        <from uri="timer:tick"/>
                       \s
                    </route>
                </routes>
                """);
        cursorAt(viewer, 3, "");
        tab(viewer);
        type(viewer, "setBody");
        enter(viewer);
        assertThat(line(viewer, 3)).isEqualTo("        <setBody></setBody>");

        // the cursor is inside the new element: the languages go there
        tab(viewer);
        type(viewer, "simple");
        enter(viewer);
        assertThat(line(viewer, 3)).isEqualTo("        <setBody><simple></simple></setBody>");
        type(viewer, "Hello");
        assertThat(line(viewer, 3)).isEqualTo("        <setBody><simple>Hello</simple></setBody>");
    }

    @Test
    void anAttributeThenItsValue() throws Exception {
        SourceViewer viewer = viewer("""
                <routes xmlns="http://camel.apache.org/schema/xml-io">
                    <route>
                        <from uri="timer:tick"/>
                        <log message="hi" logg/>
                    </route>
                </routes>
                """);
        cursorAt(viewer, 3, "/>");
        tab(viewer);
        enter(viewer);
        assertThat(line(viewer, 3)).isEqualTo("        <log message=\"hi\" loggingLevel=\"\"/>");

        // the values open right away in the quotes
        type(viewer, "WA");
        enter(viewer);
        assertThat(line(viewer, 3)).isEqualTo("        <log message=\"hi\" loggingLevel=\"WARN\"/>");
    }

    @Test
    void theUriAttributeStaysWithTheUriCompletion() throws Exception {
        SourceViewer viewer = viewer("""
                <routes xmlns="http://camel.apache.org/schema/xml-io">
                    <route>
                        <from uri="timer:tick"/>
                        <to uri="sed"/>
                    </route>
                </routes>
                """);
        cursorAt(viewer, 3, "\"/>");
        tab(viewer);
        type(viewer, "a");
        enter(viewer);
        assertThat(line(viewer, 3)).isEqualTo("        <to uri=\"seda:\"/>");
    }
}
