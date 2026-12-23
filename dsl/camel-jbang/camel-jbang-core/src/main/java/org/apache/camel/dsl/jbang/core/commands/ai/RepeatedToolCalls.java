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
package org.apache.camel.dsl.jbang.core.commands.ai;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * Notices an agent asking a {@link ToolDescriptor#isDeterministic() deterministic} tool the same question over and over
 * within one session. A small model can get stuck doing that: every answer is the same, so nothing in its input changes
 * and it asks again. From the third identical call the tool answers with a short note instead of the full answer, so
 * the input does change and the context is not filled with copies. The first two calls are always answered in full, so
 * a legitimate re-read still works.
 * <p>
 * The note starts with what to do next, and then says that the answer is the same each time. A note that only said the
 * answer was already given did not stop a small model. In the local-model benchmark (r32), a model asked for a sample
 * that does not exist, and then asked the same 11 or 12 more times, in 3 runs of a step. It said sorry for the repeated
 * calls and asked again, until its 25 tool calls were spent. It never wrote the test of the step. So the note starts
 * with the next step: the {@link ToolDescriptor#repeatHint() hint} of the tool, such as writing the file, whose checks
 * say what to change, or else to go on with the task.
 * <p>
 * A note that is the same text each time did not stop a small model either. In the local-model benchmark (qwen4, Dec
 * 2026) 16 of 21 steps that ended at their 25 tool calls without a write got the note 5 to 24 times in a row: the model
 * sent the identical call about once a second. So the first note of a doc answer with YAML examples gives those
 * examples again, short and ready to adapt, and from the next identical catalog read the note is {@link #REFUSED
 * refused}: a client that can, answers it as a tool error, which looks different from every answer before it. The same
 * goes for a catalog read whose answer was a miss, such as a doc section that does not exist: its note says what the
 * answer was, and the next identical call is refused.
 * <p>
 * The {@link #EVALUATIONS evaluations} are refused the same way: in the local-model benchmark (q4s, Dec 2026) a model
 * evaluated the same xpath 14 times in a row and got the same note 12 times. An evaluation that fails counts as well
 * when the failure is the answer to the arguments ({@link #recordFailedAnswer(ToolDescriptor, Map, String)}): the same
 * failing ${body[amount]} on a CSV line was answered in full 17 times, as a failed call did not count.
 * <p>
 * One instance tracks one session: a client connection, or a conversation of an AI panel. Call {@link #reset()} when a
 * new session starts on the same instance.
 */
public final class RepeatedToolCalls {

    /** The key of the tool listing's {@code _meta} entry that marks a tool as deterministic. */
    public static final String DETERMINISTIC_META_KEY = "camel.apache.org/deterministic";

    /** How many identical calls are answered in full before the short note is given. */
    static final int FULL_ANSWERS = 2;

    /** The next step the note starts with when the tool has no {@link ToolDescriptor#repeatHint() hint} of its own. */
    static final String NEXT_STEP = "Go on with the next step of your task.";

    /**
     * The key of a note for a catalog read that was asked again after the note with its YAML examples, or without them:
     * the call is refused, and the MCP server answers it as a tool error.
     */
    public static final String REFUSED = "refused";

    /** The YAML examples of a doc answer that the first note gives again, at most this many. */
    static final int MAX_EXAMPLES = 3;

    /** A YAML example longer than this is left out of the note: it is not the short example a model can adapt. */
    static final int MAX_EXAMPLE_LENGTH = 2000;

    private static final Pattern YAML_EXAMPLE = Pattern.compile("\\[source,yaml]\\s*\\R(-{4,})\\R(.*?)\\R\\1(?=\\R|$)",
            Pattern.DOTALL);

    /** Guards against unbounded growth over a very long session; the oldest counts are simply forgotten. */
    private static final int MAX_TRACKED = 1000;

    /**
     * The catalog tools whose answers count as reading: from the {@value #READS_BEFORE_WRITE_NOTE}th of them in a row,
     * with no write in between, each answer also says to write the file.
     */
    static final Set<String> CATALOG_READS = Set.of("camel_catalog_doc", "camel_catalog_find", "camel_catalog_sample");

    /**
     * The tools that evaluate an expression or a data format on a sample message: an identical call after the note is
     * {@link #REFUSED refused}, as a catalog read is.
     */
    static final Set<String> EVALUATIONS = Set.of("camel_eval_expression", "camel_eval_dataformat");

    /**
     * How many catalog answers in a row, without a write, before each answer also says to write the file. A model can
     * read without end when each question is a little different, so the note for identical calls never comes: in the
     * local-model benchmark (qwen4, Dec 2026) 54 of 72 failed steps of the new set ended at their 25 tool calls without
     * a write, most of them asking for one doc section after another. In the steps that passed, 95% of the longest runs
     * of reads without a write were shorter than 10 (qwen3.6: 97%).
     */
    static final int READS_BEFORE_WRITE_NOTE = 10;

    private final Map<String, Integer> counts = new HashMap<>();

    /** The catalog answers since the last write, or since the session began. */
    private int readsSinceWrite;

    /** The calls whose answer was an error given as data, such as a name the catalog has not got, with that answer. */
    private final Map<String, JsonObject> misses = new HashMap<>();

    /** The YAML examples of the doc answers given in full, by call. */
    private final Map<String, List<String>> examples = new HashMap<>();

    /** The first call of each catalog answer given in full, by a digest of the answer. */
    private final Map<String, String> answers = new HashMap<>();

    /**
     * The calls whose answer was the same as that of an earlier call with other arguments, with that call: they count
     * as that call.
     */
    private final Map<String, String> sameAs = new HashMap<>();

    /**
     * Returns the short note to answer with instead of running the tool, or null when the tool should run and answer in
     * full: a tool that is not deterministic, or one of the first {@value #FULL_ANSWERS} identical calls. When this
     * method returns null the caller must invoke {@link #recordSuccessfulAnswer(ToolDescriptor, Map)} after the tool
     * returns successfully; failed calls (those that throw) must not count against the retry budget.
     */
    public synchronized JsonObject repeatOf(ToolDescriptor tool, Map<String, ?> args) {
        if (tool == null || !tool.isDeterministic(args)) {
            return null;
        }
        if (counts.size() >= MAX_TRACKED) {
            clear();
        }
        return repeatOf(tool, callKey(tool, args), false);
    }

    /**
     * The note to answer with instead of an answer that is the same as that of an earlier catalog read with other
     * arguments, or null to give the answer. A model can ask for the same doc section again and again, each time with
     * another argument that does not change the answer: in the local-model benchmark (qwen4, q4i night, Dec 2026) it
     * read the section "Rest producer binding" 14 times, adding includeDoc, includeHeaders, includeOptions, a
     * camelVersion and a larger limit one after another, and no call was identical to an earlier one. Such a call
     * counts as the earlier call, and gets its note from the third. When this method returns null the caller must
     * invoke {@link #recordSuccessfulAnswer(ToolDescriptor, Map, JsonObject)} as for any answer.
     *
     * @param answer the text of the answer the tool gave
     */
    public synchronized JsonObject sameAnswerOf(ToolDescriptor tool, Map<String, ?> args, String answer) {
        if (tool == null || answer == null || !tool.isDeterministic(args) || !CATALOG_READS.contains(tool.name())) {
            return null;
        }
        String key = callKey(tool, args);
        String first = answers.putIfAbsent(digest(tool.name() + answer), key);
        if (first == null || first.equals(key)) {
            return null;
        }
        sameAs.put(key, first);
        return repeatOf(tool, first, true);
    }

    /** The key of a call, or of the earlier call it counts as. */
    private String callKey(ToolDescriptor tool, Map<String, ?> args) {
        String key = key(tool.name(), args, tool.deterministicWhen());
        return sameAs.getOrDefault(key, key);
    }

    private JsonObject repeatOf(ToolDescriptor tool, String key, boolean otherArguments) {
        // Peek at the current count without incrementing. The increment happens only after a successful answer
        // (recordSuccessfulAnswer), so a call that throws an exception does not consume the retry budget.
        int current = counts.getOrDefault(key, 0);
        if (current < FULL_ANSWERS) {
            // Will be incremented by recordSuccessfulAnswer; answer in full.
            return null;
        }
        // Already answered FULL_ANSWERS times; the next identical call gets the note.
        // Increment so timesAsked keeps growing (allows the model to see the repetition count rising).
        int times = counts.merge(key, 1, Integer::sum);
        String same = otherArguments
                ? ", with other arguments that give the same answer" : " with the same arguments";
        JsonObject note = new JsonObject();
        note.put("repeated", true);
        note.put("tool", tool.name());
        note.put("timesAsked", times);
        JsonObject miss = misses.get(key);
        if (miss != null && times > FULL_ANSWERS + 1 && EVALUATIONS.contains(tool.name())) {
            // an evaluation that fails the same way each time: the failure, and what to change
            note.put(REFUSED, true);
            note.put("note", "Not answered again: you asked " + tool.name() + " this " + times + " times" + same
                             + ", and it fails the same way each time: " + miss.getString("error") + ". "
                             + (tool.missHint() != null ? tool.missHint() : NEXT_STEP));
            return note;
        }
        if (miss != null && times > FULL_ANSWERS + 1 && CATALOG_READS.contains(tool.name())) {
            // a miss asked again after its note is refused as well: in the local-model benchmark (qwen4, Dec 2026) the
            // note of a miss, the same text each time, came 21 times in a row for a doc section that does not exist
            Object suggestions = miss.get("suggestions");
            note.put(REFUSED, true);
            note.put("note", "Not answered again: you asked " + tool.name() + " this " + times + " times" + same
                             + ", and the answer is the same each time: " + miss.getString("error") + ". "
                             + (suggestions instanceof Collection<?> c && !c.isEmpty()
                                     ? "Ask for one of these instead: " + String.join(", ", c.stream()
                                             .map(String::valueOf).toList())
                                       + ", or write"
                                     : "Write")
                             + " the file of your task with camel_write_file or camel_edit_file: the write checks the"
                             + " options against the catalog, and its answer says what to change.");
            return note;
        }
        if (miss != null) {
            // the hint of the tool is for an answer that was found, such as writing the file with the options it
            // gave; a miss gives no options, so the note says what the answer was and what to ask instead (CAMEL-26932),
            // or, for a miss without suggestions, the next step the tool has for a miss: in r34 the model asked for a
            // sample that does not exist 10 times, 8 of them after being told to ask with other arguments
            Object suggestions = miss.get("suggestions");
            note.put("note", "The answer was: " + miss.getString("error") + ". "
                             + (suggestions instanceof Collection<?> c && !c.isEmpty()
                                     ? "Use one of the suggestions instead: " + String.join(", ", c.stream()
                                             .map(String::valueOf).toList())
                                       + "."
                                     : tool.missHint() != null ? tool.missHint() : "Ask with other arguments instead.")
                             + " You asked this " + times + " times now" + same + ", and the answer is the"
                             + " same each time.");
            if (suggestions != null) {
                note.put("suggestions", suggestions);
            }
            return note;
        }
        List<String> yaml = examples.get(key);
        if (times == FULL_ANSWERS + 1 && yaml != null) {
            note.put("yamlExamples", new JsonArray(yaml));
            note.put("note", "The answer is the same as before, so here are only its YAML examples: adapt one of them and"
                             + " write the file with camel_write_file, which checks the options against the catalog."
                             + " You asked this " + times + " times now" + same + ".");
            return note;
        }
        if (times > FULL_ANSWERS + 1 && EVALUATIONS.contains(tool.name())) {
            note.put(REFUSED, true);
            note.put("note", "Not answered again: you asked " + tool.name() + " this " + times + " times" + same
                             + ", and the answer does not change: it is in your earlier tool result. "
                             + (tool.repeatHint() != null ? tool.repeatHint() + " Or go on" : "Go on")
                             + " with the next step of your task.");
            return note;
        }
        if (times > FULL_ANSWERS + 1 && CATALOG_READS.contains(tool.name())) {
            note.put(REFUSED, true);
            note.put("note", "Not answered again: you asked " + tool.name() + " this " + times + " times" + same
                             + ", and the answer does not change. Your next call should be camel_write_file"
                             + " or camel_edit_file with the file of your task: the write checks the options against"
                             + " the catalog, and its answer says what to change.");
            return note;
        }
        // the next step first, then the fact; the count is timesAsked, this call included (CAMEL-26875)
        note.put("note", (tool.repeatHint() != null ? tool.repeatHint() : NEXT_STEP) + " You asked this " + times
                         + " times now" + same + ", and the answer is the same each time: it is in your"
                         + " earlier tool result.");
        return note;
    }

    /**
     * Records that a tool answered a call in full (i.e. did not throw). Only successful answers count against the
     * {@value #FULL_ANSWERS} budget; calls that throw an exception do not.
     */
    public synchronized void recordSuccessfulAnswer(ToolDescriptor tool, Map<String, ?> args) {
        recordSuccessfulAnswer(tool, args, null);
    }

    /**
     * As {@link #recordSuccessfulAnswer(ToolDescriptor, Map)}, with the answer: an answer with an {@code error}, such
     * as a name the catalog has not got, is a miss, and the note for repeating it says so instead of the hint of the
     * tool, with the {@link ToolDescriptor#missHint() miss hint} of the tool when the miss has no suggestions. A miss
     * still counts, so the model is still stopped from asking the same again and again (CAMEL-26875).
     *
     * @param answer the answer of the tool, or null when it is not JSON
     */
    public synchronized void recordSuccessfulAnswer(ToolDescriptor tool, Map<String, ?> args, JsonObject answer) {
        if (tool == null || !tool.isDeterministic(args)) {
            return;
        }
        if (counts.size() >= MAX_TRACKED) {
            clear();
        }
        String key = callKey(tool, args);
        counts.merge(key, 1, Integer::sum);
        if (answer != null && answer.get("error") instanceof String) {
            misses.put(key, answer);
        } else {
            misses.remove(key);
        }
        List<String> yaml = answer != null && answer.get("doc") instanceof String doc ? yamlExamples(doc) : List.of();
        if (yaml.isEmpty()) {
            examples.remove(key);
        } else {
            examples.put(key, yaml);
        }
    }

    /**
     * Records that a tool failed a call in a way that is its answer to the arguments, so the same call fails the same
     * way each time ({@link ToolExecutionException#isSameEachTime()}), as an expression that does not evaluate on the
     * message does. It counts as an answer that is a miss: the third identical call gets a note that says what the
     * failure was, and the next one of a tool that refuses is refused. A failure of the environment, such as an
     * integration that does not answer, must not be recorded (CAMEL-25640).
     *
     * @param error the error of the call
     */
    public synchronized void recordFailedAnswer(ToolDescriptor tool, Map<String, ?> args, String error) {
        if (tool == null || !tool.isDeterministic(args)) {
            return;
        }
        if (counts.size() >= MAX_TRACKED) {
            clear();
        }
        String key = callKey(tool, args);
        counts.merge(key, 1, Integer::sum);
        JsonObject miss = new JsonObject();
        miss.put("error", error != null ? error.strip() : "failed");
        misses.put(key, miss);
        examples.remove(key);
    }

    /**
     * Counts a call of a tool and returns the note to add to its answer, or null. A catalog read counts; any other tool
     * given here, such as validating a draft, means the model is working on its content and starts the count again, as
     * {@link #recordWrite()} does. From the {@value #READS_BEFORE_WRITE_NOTE}th catalog read in a row, the note says
     * how many there were and that writing is the next step.
     */
    public synchronized String readNote(String tool) {
        if (!CATALOG_READS.contains(tool)) {
            readsSinceWrite = 0;
            return null;
        }
        readsSinceWrite++;
        if (readsSinceWrite < READS_BEFORE_WRITE_NOTE) {
            return null;
        }
        return "You have read " + readsSinceWrite + " catalog answers in a row without writing a file. Write the file"
               + " now with camel_write_file, or change it with camel_edit_file: the write checks the options against"
               + " the catalog, and its answer says what to change. Read more only for an option that the write says"
               + " is wrong.";
    }

    /** A file was written or changed: the catalog reads are counted from zero again. */
    public synchronized void recordWrite() {
        readsSinceWrite = 0;
    }

    /** Forgets the calls so far: a new session starts. */
    public synchronized void reset() {
        clear();
        readsSinceWrite = 0;
    }

    private void clear() {
        counts.clear();
        misses.clear();
        examples.clear();
        answers.clear();
        sameAs.clear();
    }

    /**
     * The YAML examples of an AsciiDoc text ({@code [source,yaml]} blocks), the first {@value #MAX_EXAMPLES} that are
     * not longer than {@value #MAX_EXAMPLE_LENGTH} characters.
     */
    static List<String> yamlExamples(String doc) {
        List<String> answer = new ArrayList<>();
        Matcher m = YAML_EXAMPLE.matcher(doc);
        while (m.find() && answer.size() < MAX_EXAMPLES) {
            String yaml = m.group(2).strip();
            if (!yaml.isEmpty() && yaml.length() <= MAX_EXAMPLE_LENGTH) {
                answer.add(yaml);
            }
        }
        return answer;
    }

    /**
     * The tool name with its arguments in name order, leaving out the empty ones: a model that sends an optional
     * argument as an empty string is asking the same question as one that leaves it out.
     */
    static String key(String tool, Map<String, ?> args) {
        return key(tool, args, null);
    }

    /**
     * As {@link #key(String, Map)}, with the argument that makes the call deterministic (the source to validate) keyed
     * by a digest of its exact text: whitespace can decide the answer there (a newline before {@code <?xml ...?>}), and
     * the key does not hold a copy of the source.
     */
    static String key(String tool, Map<String, ?> args, String exact) {
        Map<String, String> sorted = new TreeMap<>();
        if (args != null) {
            for (Map.Entry<String, ?> e : args.entrySet()) {
                Object v = e.getValue();
                String s = v != null ? v.toString() : "";
                if (s.isBlank()) {
                    continue;
                }
                sorted.put(e.getKey(), e.getKey().equals(exact) ? digest(s) : s.trim());
            }
        }
        return tool + sorted;
    }

    private static String digest(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            // every JVM has SHA-256; the text itself is an exact key too
            return text;
        }
    }
}
