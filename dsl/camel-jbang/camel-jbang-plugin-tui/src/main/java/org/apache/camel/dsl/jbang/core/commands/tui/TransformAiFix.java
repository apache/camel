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
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import dev.tamboui.widgets.input.TextAreaState;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * Fix with AI on the Transform tab (Shift+F8, CAMEL-28614): the question that asks the AI to fix the script of a step,
 * and the hand-over of the fixed script, which the AI gives back with {@link #TOOL}. The tool runs on a tool thread and
 * waits there; the tab takes the script on the UI thread and, following the AI panel's /write mode, shows it as a diff
 * to confirm, applies it, or types it into the script pane.
 */
final class TransformAiFix {

    /** The tool the AI hands the fixed script back with; offered once Shift+F8 asked for a fix. */
    static final String TOOL = "tui_transform_script";

    /** How long the tool waits for the user to decide. */
    static final long WAIT_MINUTES = 2;

    // the most of the input, the output and a header the question carries
    private static final int MAX_INPUT = 2000;
    private static final int MAX_OUTPUT = 1000;
    private static final int MAX_HEADER = 100;
    private static final int MAX_HEADERS = 10;

    /**
     * A fixed script the AI handed back, for the UI thread to show or apply.
     *
     * @param step    the step, from 1
     * @param decided completed with true once the script is in the step, false when the user rejected it or no one
     *                decided in time; the first to complete it wins
     */
    record Proposal(int step, String script, McpFacade.WriteMode mode, CompletableFuture<Boolean> decided) {
    }

    private volatile Proposal pending;

    /**
     * Hands the script over to the tab and waits, on the calling (tool) thread, until it is in the step or rejected.
     *
     * @return whether the script is in the step now
     */
    boolean propose(int step, String script, McpFacade.WriteMode mode) {
        Proposal proposal = new Proposal(step, script, mode, new CompletableFuture<>());
        pending = proposal;
        try {
            return proposal.decided().get(WAIT_MINUTES, TimeUnit.MINUTES);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return proposal.decided().complete(false) ? false : proposal.decided().join();
        } catch (Exception e) {
            // no one decided: a late Enter no longer applies it
            return proposal.decided().complete(false) ? false : proposal.decided().join();
        } finally {
            if (pending == proposal) {
                pending = null;
            }
        }
    }

    /**
     * The tool {@link #TOOL}: sets the script of a step of the Transform tab to the one the AI fixed, as the AI panel's
     * /write mode says (the user confirms the diff, or watches it typed).
     */
    static String call(McpFacade facade, Map<String, Object> args) {
        Object stepArg = args.get("step");
        int step;
        try {
            step = stepArg instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(stepArg).strip());
        } catch (NumberFormatException e) {
            return "Error: step is required: the number of the step, from 1";
        }
        String script = args.get("script") instanceof String s ? s : null;
        if (script == null) {
            return "Error: script is required";
        }
        if (facade == null) {
            return "Error: the Transform tab is not available";
        }
        return Jsoner.serialize(facade.transformScript(step, script));
    }

    /** The proposal to show or apply now, taken once by the UI thread; null when there is none. */
    Proposal take() {
        Proposal proposal = pending;
        pending = null;
        return proposal;
    }

    /**
     * The question for the AI: the input of the step, its script and what it gives, and how to hand the fix back.
     *
     * @param step   the step, from 1
     * @param input  the input of the step: the sample, or the output of the step before
     * @param answer the answer of the step's evaluation, or null when it has not run
     * @param where  where the steps run: the integration, or a local scratch context
     */
    static String prompt(
            int step, TransformRun.Step script, String input, JsonObject answer, Map<String, Object> headers,
            String where) {
        StringBuilder sb = new StringBuilder();
        sb.append("Fix the script of step ").append(step).append(" of my data mapping in the Transform tab. It is ");
        if (script.isDataFormat()) {
            sb.append("a data format to ").append(script.kind()).append(" with (name and options, as in a route)");
        } else {
            sb.append("an expression in the ").append(script.kind()).append(" language");
        }
        sb.append(", run in ").append(where).append(".\n");
        sb.append("Its input:\n```\n").append(TuiHelper.truncate(input == null ? "" : input, MAX_INPUT)).append("\n```\n");
        if (headers != null && !headers.isEmpty()) {
            List<String> list = new ArrayList<>();
            headers.entrySet().stream().limit(MAX_HEADERS).forEach(
                    e -> list.add(e.getKey() + "=" + TuiHelper.truncate(String.valueOf(e.getValue()), MAX_HEADER)));
            sb.append("Its headers: ").append(String.join(", ", list)).append('\n');
        }
        sb.append("The script now:\n```\n").append(script.isEmpty() ? "" : script.script().strip()).append("\n```\n");
        if (answer == null) {
            sb.append("It has not run yet.\n");
        } else if ("ok".equals(answer.getString("status"))) {
            sb.append("It gives:\n```\n").append(TuiHelper.truncate(TransformRun.outputText(answer), MAX_OUTPUT))
                    .append("\n```\nWhat I want instead: ");
        } else {
            String error = answer.getString("syntaxError") != null
                    ? answer.getString("syntaxError") : answer.getString("error");
            sb.append("It fails: ").append(error).append('\n');
        }
        String tool = script.isDataFormat() ? "camel_eval_dataformat" : "camel_eval_expression";
        sb.append("\nTry a fix with ").append(tool).append(" on that input until it gives what is wanted. Then call ")
                .append(TOOL).append(" with step=").append(step)
                .append(" and the fixed script: it shows me the change, and tells you what the step gives then. ")
                .append("Do not change the route files.");
        return sb.toString();
    }

    /**
     * The script pane as an editor a replay types into (live mode): rows are lines of the script.
     *
     * @param editing whether the replay may go on (false once the user cancelled it)
     */
    static EditReplay.Editor editor(TextAreaState area, BooleanSupplier editing) {
        return new EditReplay.Editor() {
            @Override
            public List<String> lines() {
                return List.of(area.text().split("\n", -1));
            }

            @Override
            public void moveToRow(int row) {
                area.moveCursorToStart();
                for (int i = 0; i < row; i++) {
                    area.moveCursorDown();
                }
                area.moveCursorToLineStart();
            }

            @Override
            public void insertAtCursor(String text) {
                area.insert(text);
            }

            @Override
            public void deleteCurrentLine() {
                int row = area.cursorRow();
                List<String> lines = new ArrayList<>(lines());
                if (row < lines.size()) {
                    lines.remove(row);
                }
                area.setText(String.join("\n", lines));
                moveToRow(Math.min(row, Math.max(0, lines.size() - 1)));
            }

            @Override
            public boolean isEditing() {
                return editing.getAsBoolean();
            }
        };
    }
}
