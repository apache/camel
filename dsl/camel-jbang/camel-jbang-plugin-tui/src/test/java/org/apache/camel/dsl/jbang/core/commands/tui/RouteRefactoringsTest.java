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

import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.KeyModifiers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The refactorings of the source editor (Ctrl+R) for Java and XML routes (CAMEL-25256).
 */
class RouteRefactoringsTest {

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        Theme.resetForTesting();
    }

    private static final List<String> XML = List.of(
            "<routes xmlns=\"http://camel.apache.org/schema/xml-io\">",
            "    <route id=\"orders\">",
            "        <from uri=\"kafka:orders\"/>",
            "        <split>",
            "            <simple>${body}</simple>",
            "            <to uri=\"direct:item\"/>",
            "        </split>",
            "        <log message=\"done\"/>",
            "    </route>",
            "</routes>");

    private SourceViewer viewer(Path file, String src, String dsl) throws Exception {
        Files.writeString(file, src, StandardCharsets.UTF_8);
        SourceViewer viewer = new SourceViewer();
        viewer.completion().setUriCompletion(dsl);
        viewer.loadFile(file);
        viewer.enterEditMode();
        return viewer;
    }

    /** Ctrl+R, Enter on the first refactoring, the value typed, Enter. */
    private static void refactor(SourceViewer viewer, String value) {
        viewer.handleKeyEvent(KeyEvent.ofChar('r', KeyModifiers.CTRL));
        viewer.handleKeyEvent(KeyEvent.ofKey(KeyCode.ENTER, KeyModifiers.NONE));
        for (char ch : value.toCharArray()) {
            viewer.handleKeyEvent(KeyEvent.ofChar(ch, KeyModifiers.NONE));
        }
        viewer.handleKeyEvent(KeyEvent.ofKey(KeyCode.ENTER, KeyModifiers.NONE));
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

    private static String line(SourceViewer viewer, int row) {
        return viewer.editText().split("\n")[row];
    }

    @Test
    void extractAJavaValueToAProperty() throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("src/main/java/com/acme"));
        SourceViewer viewer = viewer(dir.resolve("MyRoute.java"), """
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("timer:tick")
                            .log("Hello Camel");
                    }
                }
                """, "java");
        cursorAt(viewer, 3, "Camel\");");
        refactor(viewer, "app.greeting");
        assertThat(line(viewer, 3)).isEqualTo("            .log(\"{{app.greeting}}\");");
        assertThat(Files.readString(tempDir.resolve("src/main/resources/application.properties")))
                .isEqualTo("app.greeting=Hello Camel\n");
    }

    @Test
    void extractAnXmlStepToANewFile() throws Exception {
        Path file = tempDir.resolve("orders.camel.xml");
        SourceViewer viewer = viewer(file, String.join("\n", XML) + "\n", "xml");
        cursorAt(viewer, 3, "<split>");
        // the menu: extract to new file first
        refactor(viewer, "items");
        assertThat(line(viewer, 3)).isEqualTo("        <to uri=\"direct:items\"/>");
        assertThat(Files.readString(file)).contains("<to uri=\"direct:items\"/>").doesNotContain("<split>");
        assertThat(Files.readString(tempDir.resolve("items.camel.xml"))).contains("<from uri=\"direct:items\"/>",
                "<split>", "<to uri=\"direct:item\"/>");
    }
}
