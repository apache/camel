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
package org.apache.camel.dsl.jbang.core.commands.action;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

import org.apache.camel.dsl.jbang.core.common.ActionClient;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.dsl.jbang.core.common.ProcessFinder.CamelProcess;
import org.apache.camel.util.json.JsonObject;

/**
 * Records the messages of a route from the traces of an integration to a folder: {@code camel trace --save}, and the
 * Inspect tab of the TUI (CAMEL-29035). Call {@link #read()} until it answers that the recording has enough messages,
 * or it should end, and then {@link #finish()}.
 */
public final class MessageRecording {

    /** The most messages a recording can have, as the names of its files have three digits. */
    public static final int MAX_COUNT = 999;

    /** The folder in the directory of an integration that has its recordings, each in a folder of its own. */
    public static final String RECORDINGS = "recordings";

    /**
     * How long, in millis, to keep reading at the end of a recording: an integration writes its traces every 2 seconds,
     * so what it had before the end comes later.
     */
    public static final long LAST_TRACES = 2500;

    private static final long POLL = 250;

    /**
     * What to record.
     *
     * @param route     the id of the route whose input messages to record
     * @param folder    the folder to write to, without messages
     * @param count     the most messages to record
     * @param withReply record also what the route answered, and its calls to external systems
     * @param mask      hide the values of sensitive headers
     */
    public record Options(String route, Path folder, int count, boolean withReply, boolean mask) {
    }

    private final Options options;
    private final Path traceFile;
    private final Set<String> seen = new HashSet<>();
    private final List<String> refused = new ArrayList<>();
    // with the replies: the messages the route has not answered yet, and why an answer is not there
    private final Map<String, TraceRecorder.Entered> pending = new LinkedHashMap<>();
    private final List<String> noReply = new ArrayList<>();
    // the answers of external systems that a replay cannot give
    private final Set<String> notInFull = new LinkedHashSet<>();
    private int saved;
    private int linesRead;
    private long sizeRead = -1;

    /**
     * @throws CliException when the folder has messages already
     */
    public MessageRecording(long pid, Options options) throws IOException {
        this(CommandLineHelper.getCamelDir().resolve(pid + "-trace.json"), options);
    }

    MessageRecording(Path traceFile, Options options) throws IOException {
        this.traceFile = traceFile;
        this.options = options;
        checkFolder(options.folder());
    }

    /** Checks that the folder has no messages, so two recordings do not mix. */
    public static void checkFolder(Path folder) throws IOException {
        if (hasMessages(folder)) {
            throw CliException.usage("The folder " + folder + " has messages already: give an empty folder, so the"
                                     + " recording does not mix with older messages");
        }
    }

    /** Whether the folder has recorded messages. */
    public static boolean hasMessages(Path folder) throws IOException {
        return TraceRecorder.hasMessages(folder);
    }

    /**
     * A folder in the directory, named after the route, that has no messages: recordings/orders, or
     * recordings/orders-2.
     */
    public static String newFolder(Path directory, String route) {
        String base = RECORDINGS + "/" + route.replaceAll("[^\\w.-]", "-");
        String answer = base;
        for (int i = 2; i <= MAX_COUNT && isUsed(directory.resolve(answer)); i++) {
            answer = base + "-" + i;
        }
        return answer;
    }

    private static boolean isUsed(Path folder) {
        try {
            return hasMessages(folder);
        } catch (IOException e) {
            return false;
        }
    }

    /** Whether the integration traces its messages, which a recording needs. */
    public static boolean isTracing(CamelProcess process) {
        return process.status() != null && process.status().get("trace") instanceof JsonObject trace
                && trace.getBooleanOrDefault("enabled", false);
    }

    /** Starts or stops the tracing of the integration, as {@code camel trace --action} does. */
    public static void setTracing(CamelProcess process, boolean enabled) {
        ActionClient.send(process, "trace", root -> root.put("enabled", Boolean.toString(enabled)),
                ActionClient.DEFAULT_TIMEOUT).orThrow();
    }

    /** Leaves out the messages that were traced so far, such as those of an earlier recording. */
    public void skipTraced() throws IOException {
        lines();
    }

    /**
     * Records the messages that were traced since the last time: the first time, all that the trace file has.
     *
     * @return whether the recording has as many messages as it should
     */
    public boolean read() throws IOException {
        List<TraceRecorder.Recorded> recorded = options.withReply()
                ? TraceRecorder.exchanges(lines(), options.route(), options.mask(), seen, pending)
                : TraceRecorder.messages(lines(), options.route(), options.mask(), seen).stream()
                        .map(m -> new TraceRecorder.Recorded(m, null, null)).toList();
        for (TraceRecorder.Recorded r : recorded) {
            if (isFull()) {
                break;
            }
            if (r.message().refused() != null) {
                refused.add(r.message().refused());
                continue;
            }
            saved++;
            TraceRecorder.write(options.folder(), saved, r.message());
            if (options.withReply()) {
                TraceRecorder.writeSource(options.folder(), saved, r.message().source());
                RecordedCalls.write(options.folder(), saved, r.calls());
                notInFull.addAll(RecordedCalls.missing(r.calls()));
                saveReply(r.reply());
            }
        }
        return isFull();
    }

    /**
     * Records the messages that were sent before now, whose traces the integration may still have to write: reads for
     * {@link #LAST_TRACES}, or until the recording has as many messages as it should, or the integration has ended.
     *
     * @param running whether the integration runs
     */
    public void readLast(BooleanSupplier running) throws IOException, InterruptedException {
        long start = System.nanoTime();
        while (true) {
            // reads once more after the integration ended
            boolean last = !running.getAsBoolean() || System.nanoTime() - start > LAST_TRACES * 1_000_000;
            if (read() || last) {
                return;
            }
            Thread.sleep(POLL);
        }
    }

    /** Ends the recording: saves the messages that the route was not done with, without an answer. */
    public void finish() throws IOException {
        for (TraceRecorder.Entered entered : pending.values()) {
            TraceRecorder.Message m = entered.message();
            if (!isFull() && m.refused() == null) {
                saved++;
                TraceRecorder.write(options.folder(), saved, m);
                TraceRecorder.writeSource(options.folder(), saved, m.source());
                saveReply(null);
            }
        }
        pending.clear();
    }

    private boolean isFull() {
        return saved >= options.count();
    }

    /** The lines that were added to the trace file since the last time. */
    private List<String> lines() throws IOException {
        long size = Files.exists(traceFile) ? Files.size(traceFile) : 0;
        if (size == sizeRead) {
            return List.of();
        }
        sizeRead = size;
        // the last line may still be written: read it the next time, when it is complete
        String text = size > 0 ? new String(Files.readAllBytes(traceFile), StandardCharsets.UTF_8) : "";
        List<String> lines = text.substring(0, text.lastIndexOf('\n') + 1).lines().toList();
        if (lines.size() < linesRead) {
            // the trace file was cleared meanwhile
            linesRead = 0;
        }
        List<String> fresh = lines.subList(linesRead, lines.size());
        linesRead = lines.size();
        return fresh;
    }

    private void saveReply(TraceRecorder.Reply reply) throws IOException {
        if (reply == null) {
            noReply.add("the route was not done yet");
        } else if (reply.refused() != null) {
            noReply.add(reply.refused());
        } else {
            TraceRecorder.writeReply(options.folder(), saved, reply);
        }
    }

    /** How many messages are saved. */
    public int saved() {
        return saved;
    }

    /** How many of the saved messages have the answer of the route, which a replay compares with. */
    public int withReply() {
        return options.withReply() ? saved - noReply.size() : 0;
    }

    /** Why messages are not saved: a reason per message. */
    public List<String> refused() {
        return List.copyOf(refused);
    }

    /** Why saved messages have no answer of the route: a reason per message. */
    public List<String> noReply() {
        return List.copyOf(noReply);
    }

    /** The calls to external systems whose answer a replay cannot give, and why. */
    public Set<String> notInFull() {
        return new LinkedHashSet<>(notInFull);
    }

    /** How many messages are not saved and why, each reason once, such as " (2 not saved: ...)"; or an empty text. */
    public String refusedText() {
        return refused.isEmpty()
                ? "" : " (" + refused.size() + " not saved: " + String.join("; ", new LinkedHashSet<>(refused)) + ")";
    }
}
