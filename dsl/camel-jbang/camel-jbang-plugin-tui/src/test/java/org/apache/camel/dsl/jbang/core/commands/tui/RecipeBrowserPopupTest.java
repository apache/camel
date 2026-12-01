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
import java.util.List;

import dev.tamboui.buffer.Buffer;
import dev.tamboui.layout.Rect;
import dev.tamboui.terminal.Frame;
import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecipeBrowserPopupTest {

    private static final class RecordingPopup extends RecipeBrowserPopup {
        private Path launchedRoute;
        private List<String> launchArgs;

        RecordingPopup(LaunchManager launcher, Path projectDirectory) {
            super(launcher, projectDirectory);
        }

        @Override
        void launchRecipe(String title, Path routeFile) throws IOException {
            launchedRoute = routeFile;
            launchArgs = List.of("run", routeFile.toAbsolutePath().toString(), "--logging-color=true");
        }
    }

    private static String render(RecipeBrowserPopup popup) {
        Rect area = new Rect(0, 0, 110, 30);
        Buffer buffer = Buffer.empty(area);
        popup.render(Frame.forTesting(buffer), area);
        return TuiTestHelper.bufferToString(buffer);
    }

    @Test
    void selectionKeepsTheRecipeListAndUpdatesTheMarkdownPreview() {
        RecipeBrowserPopup popup = new RecipeBrowserPopup(new LaunchManager(List::of));

        popup.open();
        assertTrue(popup.isVisible());
        assertThat(popup.shown()).isNotEmpty();
        String first = popup.previewMarkdown();
        assertThat(first).contains("## Problem");

        popup.handleKeyEvent(KeyEvent.ofKey(KeyCode.DOWN));
        assertTrue(popup.isVisible());
        assertThat(popup.previewMarkdown()).isNotEqualTo(first);

        String screen = render(popup);
        assertThat(screen).contains("Pattern Recipes").contains("Components and EIPs");
        popup.handleKeyEvent(KeyEvent.ofKey(KeyCode.ENTER));
        assertTrue(popup.isVisible(), "confirm selects the recipe without closing the split browser");

        popup.handleKeyEvent(KeyEvent.ofKey(KeyCode.ESCAPE));
        assertFalse(popup.isVisible());
    }

    @Test
    void printableCAndRAreSearchCharactersNotActions(@TempDir Path directory) throws IOException {
        RecordingPopup popup = new RecordingPopup(new LaunchManager(List::of), directory);
        popup.open();

        popup.handleKeyEvent(KeyEvent.ofChar('c'));
        assertThat(render(popup)).contains("> c");
        assertThat(popup.previewTitle()).isNotEqualTo("Recipe saved");
        try (var files = Files.list(directory)) {
            assertThat(files).isEmpty();
        }

        popup.handleKeyEvent(KeyEvent.ofKey(KeyCode.BACKSPACE));
        popup.handleKeyEvent(KeyEvent.ofChar('r'));
        assertThat(render(popup)).contains("> r");
        assertThat(popup.launchedRoute).isNull();
        assertThat(popup.previewTitle()).doesNotStartWith("Starting ");
    }

    @Test
    void f6SavesTheSelectedYamlInTheProjectDirectory(@TempDir Path directory) throws IOException {
        RecordingPopup popup = new RecordingPopup(new LaunchManager(List::of), directory);
        popup.open();
        String id = popup.selectedRecipeId();
        String expected = popup.selectedRouteSource();
        assertNotNull(id);
        assertNotNull(expected);

        popup.handleKeyEvent(KeyEvent.ofKey(KeyCode.F6));

        Path saved = directory.resolve("camel-recipe-" + id.replaceAll("[^A-Za-z0-9._-]", "-") + ".yaml");
        assertThat(Files.readString(saved)).isEqualTo(expected);
        assertTrue(popup.isVisible());
        assertThat(popup.previewTitle()).isEqualTo("Recipe saved");
        assertThat(popup.previewMarkdown()).contains("Saved the YAML route");
    }

    @Test
    void f7LaunchesTheSelectedYamlThroughTheLaunchManagerSeam() throws IOException {
        RecordingPopup popup = new RecordingPopup(new LaunchManager(List::of), Path.of("."));
        popup.open();
        assertNotNull(popup.selectedRouteSource());

        popup.handleKeyEvent(KeyEvent.ofKey(KeyCode.F7));

        assertNotNull(popup.launchedRoute);
        assertTrue(Files.isRegularFile(popup.launchedRoute));
        assertThat(Files.readString(popup.launchedRoute)).isEqualTo(popup.selectedRouteSource());
        assertThat(popup.launchArgs).contains("run", "--logging-color=true");
        assertTrue(popup.isVisible());
        assertThat(popup.previewTitle()).startsWith("Starting ");
        Files.deleteIfExists(popup.launchedRoute);
    }
}
