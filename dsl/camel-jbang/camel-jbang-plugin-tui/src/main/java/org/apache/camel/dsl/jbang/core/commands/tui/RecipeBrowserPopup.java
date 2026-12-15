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
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

import dev.tamboui.layout.Constraint;
import dev.tamboui.layout.Layout;
import dev.tamboui.layout.Rect;
import dev.tamboui.markdown.MarkdownView;
import dev.tamboui.style.Style;
import dev.tamboui.terminal.Frame;
import dev.tamboui.text.Line;
import dev.tamboui.text.Span;
import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.MouseEvent;
import dev.tamboui.tui.event.MouseEventKind;
import dev.tamboui.widgets.Clear;
import dev.tamboui.widgets.block.Block;
import dev.tamboui.widgets.block.BorderType;
import dev.tamboui.widgets.block.Borders;
import dev.tamboui.widgets.list.ListItem;
import dev.tamboui.widgets.list.ListState;
import dev.tamboui.widgets.list.ListWidget;
import dev.tamboui.widgets.list.ScrollMode;
import dev.tamboui.widgets.scrollbar.Scrollbar;
import dev.tamboui.widgets.scrollbar.ScrollbarState;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.ai.PatternRecipes;
import org.apache.camel.util.json.JsonObject;

/** Interactive, searchable recipe browser with a synchronized Markdown preview. */
class RecipeBrowserPopup extends FilterListPopup<JsonObject> {

    private static final int HEADER_ROWS = 2;

    private final LaunchManager launchManager;
    private Path projectDirectory;
    private final DefaultCamelCatalog catalog = new DefaultCamelCatalog();
    private final ScrollbarState previewScrollbarState = new ScrollbarState();

    private List<JsonObject> recipes;
    private String previewedId;
    private String previewTitle = "Recipe";
    private String previewMarkdown = "# Pattern recipes\n\nSelect a recipe to see its problem and YAML route.";
    private int previewScroll;
    private Rect popupRect;
    private Rect listRect;
    private Rect previewRect;
    private int listOffset;

    RecipeBrowserPopup(LaunchManager launchManager) {
        this(launchManager, Path.of("."));
    }

    RecipeBrowserPopup(LaunchManager launchManager, Path projectDirectory) {
        this.launchManager = launchManager;
        this.projectDirectory = projectDirectory.toAbsolutePath().normalize();
    }

    void setProjectDirectory(Path projectDirectory) {
        this.projectDirectory = projectDirectory.toAbsolutePath().normalize();
    }

    void open() {
        show();
        updatePreview(true);
    }

    @Override
    boolean handleKeyEvent(KeyEvent ke) {
        if (!isVisible()) {
            return false;
        }
        // Keep printable characters available to FilterListPopup's search input.
        // Function keys avoid turning ordinary 'c' and 'r' search text into actions.
        if (ke.isKey(KeyCode.F6)) {
            copySelectedRoute();
            return true;
        }
        if (ke.isKey(KeyCode.F7)) {
            runSelectedRoute();
            return true;
        }
        // Page navigation scrolls the preview; Up/Down remain list navigation.
        if (ke.isPageUp() || ke.isKey(KeyCode.PAGE_UP)) {
            previewScroll = Math.max(0, previewScroll - 10);
            return true;
        }
        if (ke.isPageDown() || ke.isKey(KeyCode.PAGE_DOWN)) {
            previewScroll += 10;
            return true;
        }
        String before = previewedId;
        boolean handled = super.handleKeyEvent(ke);
        if (!Objects.equals(before, selectedRecipeId())) {
            updatePreview(true);
        }
        return handled;
    }

    @Override
    boolean handleMouseEvent(MouseEvent me) {
        if (!isVisible()) {
            return false;
        }
        if (me.kind() == MouseEventKind.SCROLL_UP || me.kind() == MouseEventKind.SCROLL_DOWN) {
            if (previewRect != null && previewRect.contains(me.x(), me.y())) {
                previewScroll = Math.max(0, previewScroll + (me.kind() == MouseEventKind.SCROLL_UP ? -3 : 3));
            } else {
                String before = selectedRecipeId();
                super.handleKeyEvent(KeyEvent.ofKey(me.kind() == MouseEventKind.SCROLL_UP ? KeyCode.UP : KeyCode.DOWN));
                if (!Objects.equals(before, selectedRecipeId())) {
                    updatePreview(true);
                }
            }
            return true;
        }
        if (me.isClick()) {
            if (popupRect != null && popupRect.contains(me.x(), me.y())) {
                if (listRect != null && listRect.contains(me.x(), me.y())) {
                    int row = TuiHelper.listItemAt(listRect, listOffset, shown().size() + HEADER_ROWS,
                            me.x(), me.y());
                    int index = row - HEADER_ROWS;
                    if (index >= 0 && index < shown().size()) {
                        select(index);
                        updatePreview(true);
                    }
                }
                return true;
            }
            close();
        }
        return true;
    }

    private JsonObject selectedRecipe() {
        Integer selected = selectedIndex();
        return selected != null && selected >= 0 && selected < shown().size() ? shown().get(selected) : null;
    }

    String selectedRecipeId() {
        JsonObject recipe = selectedRecipe();
        return recipe != null ? recipe.getString("id") : null;
    }

    String selectedRouteSource() {
        return routeSource(selectedRecipe());
    }

    String previewMarkdown() {
        return previewMarkdown;
    }

    String previewTitle() {
        return previewTitle;
    }

    private void showActionResult(String title, String message) {
        previewTitle = title;
        previewMarkdown = "# " + title + "\n\n" + message
                          + "\n\nMove the selection to restore the recipe preview.";
    }

    private String routeSource(JsonObject recipe) {
        Object route = recipe != null ? recipe.get("exampleRoute") : null;
        return route instanceof JsonObject example ? example.getString("source") : null;
    }

    private void updatePreview(boolean resetScroll) {
        JsonObject recipe = selectedRecipe();
        String id = recipe != null ? recipe.getString("id") : null;
        if (!resetScroll && Objects.equals(previewedId, id)) {
            return;
        }
        previewedId = id;
        previewScroll = 0;
        if (recipe == null || id == null || id.isBlank()) {
            previewTitle = "Pattern recipes";
            previewMarkdown = "# Pattern recipes\n\nNo matching recipes. Change the filter to see more.";
            return;
        }
        previewTitle = recipe.getStringOrDefault("name", "Pattern recipe");
        JsonObject rendered = PatternRecipes.find(catalog, id, null, 1, "markdown");
        Object markdown = rendered.get("markdown");
        previewMarkdown = markdown instanceof String text && !text.isBlank()
                ? text : "# " + previewTitle + "\n\nThe recipe documentation could not be rendered.";
    }

    private void copySelectedRoute() {
        JsonObject recipe = selectedRecipe();
        String source = routeSource(recipe);
        if (source == null || source.isBlank()) {
            return;
        }
        String id = safeFilePart(recipe.getStringOrDefault("id", "recipe"));
        Path target = projectDirectory.resolve("camel-recipe-" + id + ".yaml").toAbsolutePath().normalize();
        try {
            Files.createDirectories(target.getParent());
            Files.writeString(target, source, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            showActionResult("Recipe saved", "Saved the YAML route to `" + target
                                             + "`. Review its requirements and configure any beans or services before running.");
        } catch (FileAlreadyExistsException e) {
            showActionResult("Recipe already saved",
                    "The file `" + target + "` already exists; it was not overwritten.");
        } catch (IOException e) {
            showActionResult("Cannot save recipe", e.getMessage());
        }
    }

    private void runSelectedRoute() {
        JsonObject recipe = selectedRecipe();
        String source = routeSource(recipe);
        if (source == null || source.isBlank()) {
            return;
        }
        String title = recipe.getStringOrDefault("name", "Pattern recipe");
        Path file = null;
        try {
            file = LaunchManager.createSecureTempFile("camel-recipe-", ".yaml");
            Files.writeString(file, source, StandardCharsets.UTF_8);
            launchRecipe(title, file);
            showActionResult("Starting " + title,
                    "Camel is launching the recipe route in the background. For a direct: source route, use Send Message "
                                                  + "to send to its direct endpoint and trigger it. Check the integration logs for startup errors."
                                                  + " The recipe may require external services, beans, credentials or dependencies listed in its requirements.");
        } catch (IOException e) {
            if (file != null) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException cleanupError) {
                    e.addSuppressed(cleanupError);
                }
            }
            showActionResult("Cannot run recipe", e.getMessage());
        }
    }

    /** Separate launch seam so the shortcut can be tested without starting a child process. */
    void launchRecipe(String title, Path routeFile) throws IOException {
        launchManager.launchDetached(title,
                List.of("run", routeFile.toAbsolutePath().toString(), "--logging-color=true"), routeFile);
    }

    private static String safeFilePart(String value) {
        String safe = value == null ? "recipe" : value.replaceAll("[^A-Za-z0-9._-]", "-");
        return safe.isBlank() ? "recipe" : safe;
    }

    @Override
    protected List<JsonObject> entries() {
        if (recipes == null) {
            JsonObject result = PatternRecipes.find(catalog, null, null, 1, "json");
            Object values = result.get("recipes");
            List<JsonObject> loaded = new ArrayList<>();
            if (values instanceof Collection<?> collection) {
                for (Object value : collection) {
                    if (value instanceof JsonObject recipe) {
                        loaded.add(recipe);
                    }
                }
            }
            recipes = List.copyOf(loaded);
        }
        return recipes;
    }

    @Override
    protected boolean matches(JsonObject recipe, String typed) {
        return matchesText(matchText(recipe), typed);
    }

    @Override
    protected String matchText(JsonObject recipe) {
        StringBuilder text = new StringBuilder();
        for (String key : List.of("id", "name", "problem", "components", "eips", "pitfalls")) {
            appendSearchText(text, recipe.get(key));
        }
        return text.toString();
    }

    private static void appendSearchText(StringBuilder text, Object value) {
        if (value instanceof String string) {
            text.append(' ').append(string);
        } else if (value instanceof Collection<?> values) {
            values.forEach(item -> appendSearchText(text, item));
        }
    }

    @Override
    protected List<Line> rows(List<JsonObject> entries, int width) {
        List<Line> answer = new ArrayList<>(entries.size());
        int available = Math.max(10, width - 4);
        for (JsonObject recipe : entries) {
            String id = recipe.getStringOrDefault("id", "");
            String name = recipe.getStringOrDefault("name", "Pattern recipe");
            String problem = recipe.getStringOrDefault("problem", "");
            String label = id + "  " + name + (problem.isBlank() ? "" : " — " + problem);
            answer.add(Line.from(" " + TuiHelper.truncate(label, available)));
        }
        return answer;
    }

    @Override
    protected String name() {
        return "Pattern Recipes";
    }

    @Override
    protected boolean keepOpenOnConfirm() {
        return true;
    }

    @Override
    protected void chosen(JsonObject recipe) {
        updatePreview(true);
    }

    @Override
    void render(Frame frame, Rect area) {
        if (!isVisible() || area.width() < 20 || area.height() < 8) {
            return;
        }
        int width = Math.min(area.width() - 4, 140);
        int height = area.height() - 2;
        int x = area.left() + Math.max(0, (area.width() - width) / 2);
        int y = area.top() + Math.max(0, (area.height() - height) / 2);
        popupRect = new Rect(x, y, width, height);
        frame.renderWidget(Clear.INSTANCE, popupRect);

        Block outer = Block.builder()
                .borderType(BorderType.ROUNDED)
                .borders(Borders.ALL)
                .title(" Pattern Recipes — ↑/↓ select · Enter preview · F6 save YAML · F7 run · Esc close ")
                .build();
        frame.renderWidget(outer, popupRect);
        Rect inner = outer.inner(popupRect);
        int leftWidth = Math.max(1, Math.min(Math.max(24, inner.width() / 3), Math.max(1, inner.width() - 18)));
        List<Rect> panes = Layout.horizontal()
                .constraints(Constraint.length(leftWidth), Constraint.fill())
                .split(inner);
        listRect = panes.get(0);
        previewRect = panes.get(1);
        renderList(frame, listRect);
        renderPreview(frame, previewRect);
    }

    private void renderList(Frame frame, Rect area) {
        List<ListItem> items = new ArrayList<>();
        items.add(ListItem.from(prompt(filter.hasFilter() ? filter.filter() : "")));
        items.add(ListItem.from(Line.from(Span.styled("─".repeat(Math.max(1, area.width() - 2)), Style.EMPTY.dim()))));
        for (Line row : rows(shown(), area.width())) {
            items.add(ListItem.from(row));
        }
        ListState state = new ListState();
        Integer selected = selectedIndex();
        if (selected != null) {
            state.select(selected + HEADER_ROWS);
        }
        List<JsonObject> all = entries();
        ListWidget widget = ListWidget.builder()
                .items(items.toArray(ListItem[]::new))
                .highlightStyle(Theme.selectionBg())
                .highlightSymbol("")
                .scrollMode(ScrollMode.AUTO_SCROLL)
                .block(Block.builder()
                        .borderType(BorderType.ROUNDED).borders(Borders.ALL)
                        .title(title(shown().size(), all != null ? all.size() : 0))
                        .build())
                .build();
        frame.renderStatefulWidget(widget, area, state);
        listOffset = state.offset();
    }

    private void renderPreview(Frame frame, Rect area) {
        Block block = Block.builder()
                .borderType(BorderType.ROUNDED)
                .borders(Borders.ALL)
                .title(" " + previewTitle + " ")
                .build();
        frame.renderWidget(block, area);
        Rect inner = block.inner(area);
        List<Rect> chunks = Layout.horizontal()
                .constraints(Constraint.fill(), Constraint.length(1))
                .split(inner);
        Rect textArea = chunks.get(0);
        if (textArea.width() <= 0 || textArea.height() <= 0) {
            return;
        }
        MarkdownView view = MarkdownView.builder()
                .source(previewMarkdown)
                .scroll(previewScroll)
                .styles(Theme.markdownStyles())
                .syntaxTheme(Theme.syntaxTheme())
                .build();
        frame.renderWidget(view, textArea);
        int previewHeight = view.computeHeight(textArea.width());
        int maxScroll = Math.max(0, previewHeight - textArea.height());
        previewScroll = Math.min(previewScroll, maxScroll);
        if (previewHeight > textArea.height() && chunks.get(1).width() > 0) {
            previewScrollbarState.contentLength(previewHeight)
                    .viewportContentLength(textArea.height())
                    .position(previewScroll);
            frame.renderStatefulWidget(Scrollbar.builder().build(), chunks.get(1), previewScrollbarState);
        }
    }

    SelectionContext getSelectionContext() {
        List<String> labels = shown().stream()
                .map(recipe -> recipe.getStringOrDefault("name", recipe.getStringOrDefault("id", "Recipe")))
                .toList();
        Integer selected = selectedIndex();
        return new SelectionContext("list", labels, selected != null ? selected : -1, labels.size(), "Pattern Recipes");
    }
}
