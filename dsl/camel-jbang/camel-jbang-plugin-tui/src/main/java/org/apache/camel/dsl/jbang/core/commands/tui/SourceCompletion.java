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

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

import dev.tamboui.layout.Rect;
import dev.tamboui.terminal.Frame;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.MouseEvent;
import dev.tamboui.widgets.input.TextAreaState;
import org.apache.camel.dsl.jbang.assist.CompletionItem;
import org.apache.camel.dsl.jbang.assist.JavaChainContext;
import org.apache.camel.dsl.jbang.assist.SimpleCompletionContext;
import org.apache.camel.dsl.jbang.assist.SourceCompletions;
import org.apache.camel.dsl.jbang.assist.XmlCompletionContext;

import static org.apache.camel.dsl.jbang.core.commands.tui.YamlSourceContext.*;

/**
 * The Tab completion of the source editor ({@link SourceViewer}): which completion fits where the cursor is (a simple
 * expression, an endpoint uri, the XML or Java DSL, a YAML route, a properties file), the popup it opens at the cursor,
 * and the insertion of the item chosen there. SourceTab gives it the completion providers of the file it opens.
 */
class SourceCompletion {

    /** What the completion needs of the editor it completes in. */
    interface Editor {
        boolean isEditMode();

        /** Whether the file is a YAML route file, completed by its structure. */
        boolean isCamelYamlFile();

        /** Whether the file is a Citrus test: YAML, but no route (CAMEL-28887). */
        boolean isCitrusTest();

        /** Before an edit: the undo history and the modified flag. */
        void recordEditChange();

        /** The text was changed without an undo step. */
        void markDirty();
    }

    /** A completion being chosen: its row, and the completions it was chosen from (CAMEL-28276). */
    private record Pending(int row, SourceCompletions.Completions completions) {
    }

    private record SemanticCompletion(CompletableFuture<List<CompletionItem>> future,
            String text, int row, int col, String value) {
    }

    private final TextAreaState editState;
    private final YamlSourceContext yaml;
    private final Editor editor;
    private AutocompletePopup.AutocompleteProvider autocompleteProvider;
    private AutocompletePopup.ValueProvider autocompleteValueProvider;
    private Predicate<String> listItemNodeChecker;
    private AutocompletePopup autocompletePopup;
    /** java or xml: Tab completes the endpoint uris of a Java or XML route file; null for neither. */
    private String uriCompletion;
    /** The completion being chosen. */
    private Pending pending;
    private BiFunction<SimpleCompletionContext, List<String>, List<CompletionItem>> simpleCompletion;
    private BiFunction<XmlCompletionContext, List<String>, List<CompletionItem>> xmlCompletion;
    private Function<SemanticCompletionContext, CompletableFuture<List<CompletionItem>>> semanticCompletion;
    private SemanticCompletion pendingSemanticCompletion;
    private Function<JavaChainContext, List<CompletionItem>> javaCompletion;

    SourceCompletion(TextAreaState editState, YamlSourceContext yaml, Editor editor) {
        this.editState = editState;
        this.yaml = yaml;
        this.editor = editor;
    }

    void setAutocompleteProvider(AutocompletePopup.AutocompleteProvider provider) {
        this.autocompleteProvider = provider;
    }

    void setAutocompleteValueProvider(AutocompletePopup.ValueProvider provider) {
        this.autocompleteValueProvider = provider;
    }

    void setListItemNodeChecker(Predicate<String> checker) {
        this.listItemNodeChecker = checker;
    }

    /**
     * Tab completion in the endpoint uris of a Java or XML route file (CAMEL-25208): in the string given to from, to,
     * toD... of Java, or the uri attribute of those elements in XML, the component names, the endpoint options and
     * their values, from the completion providers the YAML uris use.
     *
     * @param dsl java or xml; null for a file that is neither
     */
    void setUriCompletion(String dsl) {
        this.uriCompletion = dsl;
    }

    /**
     * Tab completion in the simple expressions of a YAML, Java or XML route file (CAMEL-25219): the functions after ${,
     * the header names after ${header., the operators after a function. Given the context at the cursor and the lines
     * of the file; null for a file without routes.
     */
    void setSimpleCompletion(
            BiFunction<SimpleCompletionContext, List<String>, List<CompletionItem>> provider) {
        this.simpleCompletion = provider;
    }

    /**
     * Tab completion of the XML DSL (CAMEL-25240): the elements that go inside the parent after &lt; or on an empty
     * line, the attributes in a start tag, their values. Given the context at the cursor and the lines of the file;
     * null for a file that is no XML route.
     */
    void setXmlCompletion(
            BiFunction<XmlCompletionContext, List<String>, List<CompletionItem>> provider) {
        this.xmlCompletion = provider;
    }

    void setSemanticCompletion(
            Function<SemanticCompletionContext, CompletableFuture<List<CompletionItem>>> provider) {
        this.semanticCompletion = provider;
        pendingSemanticCompletion = null;
    }

    /**
     * Tab completion of the Java DSL route chain (CAMEL-25241): after a dot, the options of the EIP the chain is on and
     * the EIPs. Null for a file that is no Java route.
     */
    void setJavaCompletion(Function<JavaChainContext, List<CompletionItem>> provider) {
        this.javaCompletion = provider;
    }

    /** Whether Tab completes in this file: there is a completion of its keys or options. */
    boolean isEnabled() {
        return autocompleteProvider != null;
    }

    /** java or xml for a Java or XML route file, the DSL its refactorings work in too; null for neither. */
    String routeDsl() {
        return uriCompletion;
    }

    /** Whether the children of the YAML key are list items (steps, ...), which Enter starts with a dash. */
    boolean isListItemNode(String key) {
        return listItemNodeChecker != null && listItemNodeChecker.test(key);
    }

    /** Closes the popup; true when it was open. */
    boolean closePopup() {
        if (autocompletePopup == null) {
            return false;
        }
        autocompletePopup = null;
        return true;
    }

    /** Drops the completion of a value still being looked up, as the text or the cursor changed. */
    void dropSemanticCompletion() {
        pendingSemanticCompletion = null;
    }

    /** Forgets the completion of the languages of the file shown, which the next file sets again. */
    void clearLanguageProviders() {
        uriCompletion = null;
        simpleCompletion = null;
        xmlCompletion = null;
        semanticCompletion = null;
        pendingSemanticCompletion = null;
        javaCompletion = null;
    }

    void reset() {
        autocompleteProvider = null;
        autocompleteValueProvider = null;
        autocompletePopup = null;
        clearLanguageProviders();
    }

    /** The keys of the popup while it is open: true then, as it takes them all. */
    boolean handleKeyEvent(KeyEvent ke) {
        if (autocompletePopup == null) {
            return false;
        }
        boolean wasValueMode = autocompletePopup.isValueMode();
        boolean wasListItem = autocompletePopup.isListItemInsertion();
        AutocompletePopup.Result result = autocompletePopup.handleKeyEvent(ke);
        if (result == AutocompletePopup.Result.CLOSED) {
            CompletionItem item = autocompletePopup.consumeSelectedItem();
            autocompletePopup = null;
            if (item != null) {
                insertCompletion(item, wasValueMode, wasListItem);
            }
        } else if (result == AutocompletePopup.Result.CURSOR_RIGHT) {
            editState.moveCursorRight();
        } else if (result == AutocompletePopup.Result.CURSOR_LEFT) {
            editState.moveCursorLeft();
        }
        return true;
    }

    /** The mouse in the popup while it is open: true then, as it takes it. */
    boolean handleMouseEvent(MouseEvent me) {
        if (autocompletePopup == null) {
            return false;
        }
        boolean wasValueMode = autocompletePopup.isValueMode();
        boolean wasListItem = autocompletePopup.isListItemInsertion();
        AutocompletePopup.Result result = autocompletePopup.handleMouseEvent(me);
        if (result == AutocompletePopup.Result.CLOSED) {
            CompletionItem item = autocompletePopup.consumeSelectedItem();
            autocompletePopup = null;
            if (item != null) {
                insertCompletion(item, wasValueMode, wasListItem);
            }
        }
        return true;
    }

    /** Draws the popup, when it is open, at the cursor in the editor area. */
    void render(Frame frame, Rect editorArea) {
        if (autocompletePopup != null) {
            int cursorRow = editState.cursorRow() - editState.scrollRow();
            int cursorCol = editState.cursorCol() - editState.scrollCol();
            autocompletePopup.render(frame, editorArea, cursorRow, cursorCol);
        }
    }

    /** Apply completed metadata on the UI thread only while the original completion position is unchanged. */
    void refreshSemanticCompletion() {
        SemanticCompletion pending = pendingSemanticCompletion;
        if (pending == null || !pending.future().isDone()) {
            return;
        }
        pendingSemanticCompletion = null;
        if (!editor.isEditMode() || pending.row() != editState.cursorRow() || pending.col() != editState.cursorCol()
                || !pending.text().equals(editState.text())) {
            return;
        }
        List<CompletionItem> items = pending.future().getNow(List.of());
        if (!items.isEmpty()) {
            autocompletePopup = new AutocompletePopup(items, "", pending.value(), true);
        }
    }

    /**
     * Opens the completion at the cursor: what fits there comes from {@link SourceCompletions}, with the providers
     * SourceTab gives (CAMEL-28276). In a YAML route, the values a running integration knows come first, and a blank
     * line below the uri of an endpoint without options gets its parameters: block.
     */
    void openAutocomplete() {
        pending = null;
        int row = editState.cursorRow();
        if (editor.isCamelYamlFile() && !editor.isCitrusTest()) {
            if (openSemanticAutocomplete(row)) {
                return;
            }
            insertParametersBlock(row);
            row = editState.cursorRow();
        }
        openPopup(row, SourceCompletions.at(language(), SourceEditorNavigation.lines(editState), row,
                editState.cursorCol(), providers()));
    }

    /** The language of the file, which says what is completed in it. */
    private SourceCompletions.Language language() {
        if (editor.isCitrusTest()) {
            return SourceCompletions.Language.CITRUS;
        } else if (editor.isCamelYamlFile()) {
            return SourceCompletions.Language.YAML;
        } else if ("java".equals(uriCompletion)) {
            return SourceCompletions.Language.JAVA;
        } else if ("xml".equals(uriCompletion)) {
            return SourceCompletions.Language.XML;
        }
        return SourceCompletions.Language.PROPERTIES;
    }

    /** The providers SourceTab gave for the file. */
    private SourceCompletions.Providers providers() {
        AutocompletePopup.AutocompleteProvider keys = autocompleteProvider;
        AutocompletePopup.ValueProvider values = autocompleteValueProvider;
        return new SourceCompletions.Providers(
                keys != null ? keys::provide : null, values != null ? values::provide : null,
                simpleCompletion, xmlCompletion, javaCompletion, listItemNodeChecker);
    }

    /**
     * The values of a type: or operation: of a semantic evaluation, which the running integration knows (looked up in
     * the background); true when the cursor is on one.
     */
    private boolean openSemanticAutocomplete(int row) {
        if (semanticCompletion == null || autocompleteValueProvider == null || yaml.findScopeLineRow(row) < 0) {
            return false;
        }
        List<String> lines = SourceEditorNavigation.lines(editState);
        if (simpleCompletion != null && SimpleCompletionContext.at(lines, row, editState.cursorCol()) != null) {
            return false;
        }
        SemanticCompletionContext semantic = SemanticCompletionContext.at(lines, row);
        if (semantic == null) {
            return false;
        }
        String trimmed = editState.getLine(row).trim();
        String value = trimmed.substring(trimmed.indexOf(':') + 1).trim();
        if (value.startsWith("\"") || value.startsWith("'")) {
            value = value.substring(1);
        }
        if (value.endsWith("\"") || value.endsWith("'")) {
            value = value.substring(0, value.length() - 1);
        }
        pendingSemanticCompletion = new SemanticCompletion(
                semanticCompletion.apply(semantic), editState.text(), row, editState.cursorCol(), value);
        refreshSemanticCompletion();
        return true;
    }

    /**
     * On a blank line below the uri of an endpoint that has no parameters: yet, that block is inserted, and the cursor
     * goes into it, so the options of the endpoint are completed there.
     */
    private void insertParametersBlock(int row) {
        if (autocompleteProvider == null || !editState.getLine(row).isBlank() || yaml.findScopeLineRow(row) < 0) {
            return;
        }
        YamlEndpointContext ctx = yaml.findEnclosingComponent(row);
        if (ctx == null || !ctx.needsParameters()) {
            return;
        }
        // parameters: must be a sibling of uri:, so use the cursor's real column (matching uri:'s indent via Enter-key
        // auto-indent) rather than the EIP-scope heuristic of the insertion indent, which resolves the scope to the
        // uri: line itself here and then adds a level, nesting parameters: one level too deep
        String indentStr = " ".repeat(yaml.effectiveBlankIndent(row));
        editState.moveCursorToLineStart();
        editState.insert(indentStr + "parameters:");
        editState.insert('\n');
        editState.insert(indentStr + "  ");
        editor.markDirty();
    }

    /** Opens the popup of the completions, when there are any. */
    private void openPopup(int row, SourceCompletions.Completions completions) {
        if (completions == null || completions.items().isEmpty()) {
            return;
        }
        SourceCompletions.Kind kind = completions.kind();
        autocompletePopup = new AutocompletePopup(
                completions.items(), completions.prefix(), completions.current(), completions.valueMode());
        if (kind == SourceCompletions.Kind.SIMPLE || kind == SourceCompletions.Kind.XML
                || kind == SourceCompletions.Kind.JAVA) {
            autocompletePopup.setFullKeys(true);
        }
        if (completions.title() != null) {
            autocompletePopup.setTitlePrefix(completions.title());
        }
        if (completions.listItem()) {
            autocompletePopup.setListItemInsertion(true);
        }
        pending = new Pending(row, completions);
    }

    private void insertCompletion(CompletionItem item, boolean valueMode, boolean listItem) {
        editor.recordEditChange();
        Pending chosen = pending;
        pending = null;
        SourceCompletions.Kind kind = chosen != null ? chosen.completions().kind() : null;
        if (editor.isCamelYamlFile() && (kind == null || kind == SourceCompletions.Kind.YAML_KEY
                || kind == SourceCompletions.Kind.YAML_VALUE)) {
            // a key or value of the YAML DSL, or of a running integration: the line is written again, with the cursor
            // as it is now (the arrows move it in the line while the popup is open)
            insertYamlCompletion(item, valueMode, editState.getLine(editState.cursorRow()), listItem);
            return;
        }
        if (chosen == null || editState.cursorRow() != chosen.row()) {
            return;
        }
        SourceCompletions.Edit edit = chosen.completions().editFor(item);
        // the arrows move the cursor while the popup is open: to the end of the range, then back to its start
        SourceEditorNavigation.moveToColumn(editState, edit.end());
        SourceEditorNavigation.deleteBackTo(editState, edit.start());
        insertText(edit.text());
        if (edit.caret() < edit.text().length()) {
            SourceEditorNavigation.moveToColumn(editState, edit.start() + edit.caret());
        }
        if (edit.reopen()) {
            if (kind == SourceCompletions.Kind.SIMPLE) {
                // header. opens the header names, date: the date commands, bean: the beans, a time zone the patterns;
                // only the simple completion, nothing else when the function has no values to offer
                pending = null;
                int row = editState.cursorRow();
                openPopup(row, simpleCompletion != null
                        ? SourceCompletions.simple(SourceEditorNavigation.lines(editState), row, editState.cursorCol(),
                                simpleCompletion)
                        : null);
            } else {
                openAutocomplete();
            }
        }
    }

    /** Inserts text that may have several lines. */
    private void insertText(String text) {
        String[] parts = text.split("\n", -1);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                editState.insert('\n');
            }
            if (!parts[i].isEmpty()) {
                editState.insert(parts[i]);
            }
        }
    }

    void insertYamlCompletion(CompletionItem item, boolean valueMode, String currentLine) {
        // no explicit cursor column given (e.g. direct test calls) — assume the cursor sits at
        // the end of the given line, matching this method's original, column-agnostic behavior
        insertYamlCompletion(item, valueMode, currentLine, false, currentLine.length());
    }

    private void insertYamlCompletion(
            CompletionItem item, boolean valueMode, String currentLine, boolean listItem) {
        insertYamlCompletion(item, valueMode, currentLine, listItem, editState.cursorCol());
    }

    /** Package-private (rather than private) so tests can exercise an explicit cursor column. */
    void insertYamlCompletion(
            CompletionItem item, boolean valueMode, String currentLine, boolean listItem,
            int cursorCol) {
        int row = editState.cursorRow();
        SourceCompletions.Edit edit = SourceCompletions.yamlEdit(item, valueMode, listItem, currentLine, cursorCol,
                yaml.deriveInsertionIndent(row), row + 1 < editState.lineCount() ? editState.getLine(row + 1) : null);
        SourceEditorNavigation.clearLine(editState);
        insertText(edit.text());
    }

    /**
     * The title of the options popup of an endpoint: the component, or for a kamelet: endpoint the Kamelet it names,
     * whose properties the list starts with (CAMEL-25411).
     */
    static String optionsTitle(String component, String uri) {
        return SourceCompletions.optionsTitle(component, uri);
    }
}
