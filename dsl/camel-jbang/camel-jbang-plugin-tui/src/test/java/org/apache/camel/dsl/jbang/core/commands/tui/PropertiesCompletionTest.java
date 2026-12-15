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

import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.KeyModifiers;
import org.apache.camel.dsl.jbang.assist.AssistProject;
import org.apache.camel.dsl.jbang.assist.SourceAssist;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tab in application.properties completes the key, or its value after =, with the completions of
 * camel-jbang-code-assist (CAMEL-28276).
 */
class PropertiesCompletionTest {

    @TempDir
    Path tempDir;

    private SourceViewer viewer(String src) throws Exception {
        Path file = tempDir.resolve("application.properties");
        Files.writeString(file, src, StandardCharsets.UTF_8);
        // the catalog of the CLI: with no integration selected, the Source tab has none for the properties
        SourceAssist assist = new SourceAssist(AssistProject.of(null));
        assist.setRootDir(tempDir);
        SourceViewer viewer = new SourceViewer();
        viewer.completion().setAutocompleteProvider(assist::providePropertyCompletions);
        viewer.completion().setAutocompleteValueProvider(assist::providePropertyValueCompletions);
        viewer.loadFile(file);
        viewer.enterEditMode();
        return viewer;
    }

    private static void key(SourceViewer viewer, KeyCode code) {
        viewer.handleKeyEvent(KeyEvent.ofKey(code, KeyModifiers.NONE));
    }

    private static String line(SourceViewer viewer, int row) {
        return viewer.editText().split("\n")[row];
    }

    @Test
    void theKeyIsCompletedWithItsEqualsSign() throws Exception {
        SourceViewer viewer = viewer("camel.main.durationMaxM\n");
        key(viewer, KeyCode.END);
        key(viewer, KeyCode.TAB);
        key(viewer, KeyCode.ENTER);
        assertThat(line(viewer, 0)).isEqualTo("camel.main.durationMaxMessages=");
    }

    @Test
    void theValueOfAKeyIsKeptWhenTheKeyIsCompleted() throws Exception {
        // the whole line was replaced by the key, which lost the value
        SourceViewer viewer = viewer("camel.main.durationMaxM=10\n");
        key(viewer, KeyCode.END);
        for (int i = 0; i < "=10".length(); i++) {
            key(viewer, KeyCode.LEFT);
        }
        key(viewer, KeyCode.TAB);
        key(viewer, KeyCode.ENTER);
        assertThat(line(viewer, 0)).isEqualTo("camel.main.durationMaxMessages=10");
    }

    @Test
    void theValueAfterTheEqualsSign() throws Exception {
        SourceViewer viewer = viewer("camel.main.durationMaxAction=sh\n");
        key(viewer, KeyCode.END);
        key(viewer, KeyCode.TAB);
        key(viewer, KeyCode.ENTER);
        assertThat(line(viewer, 0)).isEqualTo("camel.main.durationMaxAction=shutdown");
    }
}
