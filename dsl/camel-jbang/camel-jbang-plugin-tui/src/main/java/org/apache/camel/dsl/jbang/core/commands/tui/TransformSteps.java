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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import dev.tamboui.widgets.input.TextAreaState;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * The steps of the Transform tab as the user edits them: what each step is (a language, unmarshal or marshal), its
 * script, and which step is selected, the one the panes show.
 */
final class TransformSteps {

    /** A step being edited: its kind, and its script in a text area. */
    static final class Edit {
        private String kind;
        private final TextAreaState script = new TextAreaState();

        Edit(String kind, String script) {
            this.kind = kind;
            this.script.setText(script != null ? script : "");
        }

        String kind() {
            return kind;
        }

        TextAreaState script() {
            return script;
        }

        TransformRun.Step step() {
            return new TransformRun.Step(kind, script.text());
        }
    }

    private final List<Edit> steps = new ArrayList<>();
    private int selected;

    TransformSteps() {
        steps.add(new Edit("simple", ""));
    }

    int size() {
        return steps.size();
    }

    int selectedIndex() {
        return selected;
    }

    Edit selected() {
        return steps.get(selected);
    }

    Edit get(int index) {
        return steps.get(index);
    }

    /** Selects the step before (-1) or after (1) the selected one; false at the first or last step. */
    boolean move(int direction) {
        int next = selected + direction;
        if (next < 0 || next >= steps.size()) {
            return false;
        }
        selected = next;
        return true;
    }

    /** Selects a step by its number as the screen shows it, from 1; false when there is no such step. */
    boolean select(int number) {
        if (number < 1 || number > steps.size()) {
            return false;
        }
        selected = number - 1;
        return true;
    }

    /** Makes the selected step the next (1) or previous (-1) kind: a language, unmarshal or marshal. */
    void cycleKind(int direction) {
        List<String> kinds = TransformRun.KINDS;
        int index = Math.max(0, kinds.indexOf(selected().kind));
        selected().kind = kinds.get((index + direction + kinds.size()) % kinds.size());
    }

    /** Sets the kind of the selected step; false for a kind that is neither a language nor a data format use. */
    boolean setKind(String kind) {
        String k = kind == null ? "" : kind.strip().toLowerCase(Locale.ROOT);
        if (!TransformRun.KINDS.contains(k)) {
            return false;
        }
        selected().kind = k;
        return true;
    }

    /**
     * Adds an empty step after the selected one, and selects it: a script after an unmarshal, as a mapping mostly goes
     * (unmarshal, transform, marshal), else the kind of the step before.
     */
    void add() {
        String before = selected().kind;
        String kind = TransformRun.UNMARSHAL.equals(before) || TransformRun.MARSHAL.equals(before) ? "simple" : before;
        steps.add(selected + 1, new Edit(kind, ""));
        selected++;
    }

    /** Removes the selected step; the only step is not removed. */
    boolean remove() {
        if (steps.size() == 1) {
            return false;
        }
        steps.remove(selected);
        selected = Math.min(selected, steps.size() - 1);
        return true;
    }

    /** The steps to run. */
    List<TransformRun.Step> toRun() {
        return steps.stream().map(Edit::step).toList();
    }

    /**
     * Replaces the steps with those of a JSON array of {"kind", "script"} objects, as an AI agent sets them.
     *
     * @throws IllegalArgumentException when the text is no such array, or a kind is unknown
     */
    void setAll(String json) {
        Object parsed;
        try {
            parsed = Jsoner.deserialize(json);
        } catch (DeserializationException e) {
            throw new IllegalArgumentException("steps is a JSON array of {\"kind\", \"script\"}: " + e.getMessage());
        }
        if (!(parsed instanceof JsonArray array) || array.isEmpty()) {
            throw new IllegalArgumentException("steps is a JSON array of {\"kind\", \"script\"}, with one step at least");
        }
        List<Edit> edits = new ArrayList<>();
        for (Object item : array) {
            if (!(item instanceof JsonObject step)) {
                throw new IllegalArgumentException("a step is a JSON object with kind and script: " + item);
            }
            String kind = step.getStringOrDefault("kind", "simple").strip().toLowerCase(Locale.ROOT);
            if (!TransformRun.KINDS.contains(kind)) {
                throw new IllegalArgumentException("kind is one of " + TransformRun.KINDS + ", not " + kind);
            }
            edits.add(new Edit(kind, step.getString("script")));
        }
        steps.clear();
        steps.addAll(edits);
        selected = 0;
    }
}
