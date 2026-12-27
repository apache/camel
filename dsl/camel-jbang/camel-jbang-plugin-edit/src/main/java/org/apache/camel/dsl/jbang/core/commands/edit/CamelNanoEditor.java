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
package org.apache.camel.dsl.jbang.core.commands.edit;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.assist.AssistProject;
import org.apache.camel.dsl.jbang.assist.CompletionItem;
import org.apache.camel.dsl.jbang.assist.DeprecationChecks;
import org.apache.camel.dsl.jbang.assist.SourceAssist;
import org.apache.camel.dsl.jbang.assist.SourceCompletions;
import org.apache.camel.dsl.jbang.core.commands.ai.CitrusTestAssist;
import org.apache.camel.dsl.jbang.core.commands.ai.RouteAssist;
import org.apache.camel.dsl.jbang.core.commands.ai.SourceValidator;
import org.jline.builtins.ConfigurationPath;
import org.jline.builtins.Nano;
import org.jline.builtins.Options;
import org.jline.terminal.Terminal;
import org.jline.utils.AttributedString;
import org.jline.utils.AttributedStyle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The editor of camel edit: the nano of jline, with the completions and checks of camel-jbang-code-assist
 * ({@link SourceAssist}, {@link SourceCompletions}) and camel-jbang core, in the process. It completes what the Source
 * tab of the Camel TUI completes: the YAML DSL, the Java DSL route chain, the XML DSL, simple expressions, endpoint
 * uris, and the keys and values of application.properties, and a Citrus test with the test schema and catalog of Citrus
 * (CAMEL-28887); and shows the problems of the file and its deprecated parts.
 */
public class CamelNanoEditor extends Nano {

    private static final Logger LOG = LoggerFactory.getLogger(CamelNanoEditor.class);

    private final Path root;
    private final SourceAssist assist = new SourceAssist(AssistProject.of(null));

    public CamelNanoEditor(Terminal terminal, Path root, Options opts) {
        this(terminal, root, opts, null);
    }

    public CamelNanoEditor(Terminal terminal, Path root, Options opts, ConfigurationPath configPath) {
        super(terminal, root, opts, configPath);
        this.root = root;
        mouseSupport = true;
        assist.setRootDir(root);
        assist.setCitrusAssist(CitrusTestAssist.get());
    }

    @Override
    protected List<Diagnostic> computeDiagnostic() {
        List<String> lines = buffer.getLines();
        String text = String.join("\n", lines) + "\n";
        List<Diagnostic> answer = new ArrayList<>();
        for (org.apache.camel.dsl.jbang.assist.Diagnostic d : diagnostics(assist, root, buffer.getFile(), text)) {
            answer.add(new EditorDiagnostic(d, lines));
        }
        return answer;
    }

    /**
     * The problems of a file, then its deprecated parts: the checks of camel validate for YAML and properties, the
     * route checks for Java and XML.
     *
     * @param root the directory of the project, for the constants of the other Java classes; may be null
     */
    static List<org.apache.camel.dsl.jbang.assist.Diagnostic> diagnostics(
            SourceAssist assist, Path root, String fileName, String text) {
        if (fileName == null) {
            return List.of();
        }
        CamelCatalog catalog = assist.validationCatalog();
        String name = fileName.toLowerCase(Locale.ROOT);
        List<org.apache.camel.dsl.jbang.assist.Diagnostic> answer = new ArrayList<>();
        try {
            if (name.endsWith(".yaml") || name.endsWith(".yml") || name.endsWith(".properties")) {
                answer.addAll(SourceValidator.diagnostics(fileName, text, catalog, assist::validateSpringBootPropertyLine));
            } else if (RouteAssist.supports(fileName, text)) {
                Map<String, Supplier<String>> javaSources = assist.javaSources();
                for (org.apache.camel.dsl.jbang.assist.Diagnostic d : RouteAssist.diagnostics(
                        fileName, text, catalog, root, javaSources, false)) {
                    if (d.severity() == org.apache.camel.dsl.jbang.assist.Diagnostic.Severity.ERROR) {
                        answer.add(d);
                    }
                }
            }
            answer.addAll(DeprecationChecks.diagnostics(fileName, text, catalog, assist.javaSources()));
        } catch (RuntimeException e) {
            // a file being edited may not be read: no diagnostics then, and the editor goes on
            LOG.debug("Cannot check {}: {}", fileName, e.getMessage(), e);
        }
        return answer;
    }

    @Override
    protected LinkedHashMap<AttributedString, List<AttributedString>> computeSuggestions() {
        LinkedHashMap<AttributedString, List<AttributedString>> suggestions = new LinkedHashMap<>();
        SourceCompletions.Completions completions = completions();
        if (completions == null) {
            return suggestions;
        }
        for (CompletionItem item : completions.matching()) {
            List<AttributedString> docs = new ArrayList<>();
            docs.add(new AttributedString(item.key(), AttributedStyle.BOLD));
            docs.add(new AttributedString(""));
            if (item.type() != null && !item.type().isEmpty()) {
                docs.add(new AttributedString("Type: " + item.type()));
            }
            if (item.defaultValue() != null && !String.valueOf(item.defaultValue()).isEmpty()) {
                docs.add(new AttributedString("Default: " + item.defaultValue()));
            }
            if (item.deprecated()) {
                docs.add(new AttributedString(
                        "Deprecated: true"
                                              + (item.deprecationNote() != null ? " - " + item.deprecationNote() : "")));
            }
            if (item.description() != null && !item.description().isEmpty()) {
                item.description().lines().forEach(s -> docs.add(new AttributedString(s)));
            }
            suggestions.put(new AttributedString(item.key()), docs);
        }
        return suggestions;
    }

    @Override
    protected void insertHelp(int selected) {
        SourceCompletions.Completions completions = completions();
        if (completions == null) {
            return;
        }
        List<CompletionItem> items = completions.matching();
        if (selected < 0 || selected >= items.size()) {
            return;
        }
        SourceCompletions.Edit edit = completions.editFor(items.get(selected));
        int row = buffer.getLine();
        String line = buffer.getLines().get(row);
        int from = Math.max(0, Math.min(edit.start(), line.length()));
        int to = Math.max(from, Math.min(edit.end(), line.length()));
        // the range goes, then the text (which may have several lines) comes in at its start
        buffer.getLines().set(row, line.substring(0, from) + line.substring(to));
        buffer.moveToChar(from);
        buffer.insert(edit.text());
        // the cursor where the edit says: inside the parentheses of a method, the quotes of an attribute
        int back = edit.text().length() - edit.caret();
        if (back > 0) {
            buffer.moveLeft(back);
        }
        buffer.setDirty(true);
    }

    /** The completions at the cursor. */
    private SourceCompletions.Completions completions() {
        String file = buffer.getFile();
        if (file == null) {
            return null;
        }
        Path path = root != null ? root.resolve(file) : Path.of(file);
        return SourceCompletions.at(assist, path.getFileName().toString(), buffer.getLines(), buffer.getLine(),
                cursorColumn(), path.toAbsolutePath().getParent());
    }

    /** The column of the cursor in its line: the start of the part of a wrapped line shown, and the column in it. */
    private int cursorColumn() {
        return buffer.getOffsetInLine() + buffer.getColumn();
    }

    /**
     * A diagnostic as nano shows it: its range from 0. A diagnostic of a whole line covers it without its indentation;
     * one of the whole source, the first line.
     */
    static final class EditorDiagnostic implements Diagnostic {

        private final int line;
        private final int startColumn;
        private final int endColumn;
        private final String message;

        EditorDiagnostic(org.apache.camel.dsl.jbang.assist.Diagnostic d, List<String> lines) {
            int row = Math.max(0, d.line() - 1);
            String text = row < lines.size() ? lines.get(row) : "";
            this.line = row;
            if (d.hasColumns()) {
                this.startColumn = d.column() - 1;
                this.endColumn = d.endColumn() - 1;
            } else {
                String stripped = text.strip();
                this.startColumn = stripped.isEmpty() ? 0 : text.indexOf(stripped);
                this.endColumn = stripped.isEmpty() ? text.length() : startColumn + stripped.length();
            }
            this.message = d.severity() == org.apache.camel.dsl.jbang.assist.Diagnostic.Severity.INFO
                    ? "Note: " + d.message() : d.message();
        }

        @Override
        public int getStartLine() {
            return line;
        }

        @Override
        public int getStartColumn() {
            return startColumn;
        }

        @Override
        public int getEndLine() {
            return line;
        }

        @Override
        public int getEndColumn() {
            return endColumn;
        }

        @Override
        public String getMessage() {
            return message;
        }
    }
}
