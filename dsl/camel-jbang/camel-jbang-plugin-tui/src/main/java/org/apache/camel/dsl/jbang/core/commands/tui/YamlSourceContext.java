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

import dev.tamboui.widgets.input.TextAreaState;
import org.apache.camel.dsl.jbang.assist.YamlContext;

/**
 * The structure of the Camel YAML DSL text being edited in {@link SourceViewer} ({@link YamlContext}), read from the
 * live {@link TextAreaState} of the editor, and the cursor moves of the editor that follow it.
 */
final class YamlSourceContext extends YamlContext {

    private final TextAreaState editState;

    YamlSourceContext(TextAreaState editState) {
        super(new Lines() {
            @Override
            public int lineCount() {
                return editState.lineCount();
            }

            @Override
            public String getLine(int row) {
                return editState.getLine(row);
            }

            @Override
            public int cursorRow() {
                return editState.cursorRow();
            }

            @Override
            public int cursorCol() {
                return editState.cursorCol();
            }
        });
        this.editState = editState;
    }

    /**
     * Shift+Tab: move the cursor left, within the current line's leading whitespace, to the nearest enclosing
     * structural indent level — the same indent a completion inserted at this position would have used one level up.
     * Only acts while the cursor sits inside leading whitespace (nothing typed yet on the line); otherwise it is a
     * no-op.
     */
    void moveCursorToPreviousIndentStop() {
        int row = editState.cursorRow();
        String line = editState.getLine(row);
        int col = Math.min(editState.cursorCol(), line.length());
        if (col <= 0 || !line.substring(0, col).isBlank()) {
            return;
        }

        int target = 0;
        for (int i = row - 1; i >= 0; i--) {
            String prev = editState.getLine(i);
            if (prev.isBlank()) {
                continue;
            }
            int indent = countLeadingSpaces(prev);
            if (indent < col) {
                target = indent;
                break;
            }
        }
        SourceEditorNavigation.positionCursor(editState, row, target);
    }
}
