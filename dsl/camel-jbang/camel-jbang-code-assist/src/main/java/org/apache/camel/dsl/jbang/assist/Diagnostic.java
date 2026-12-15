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
package org.apache.camel.dsl.jbang.assist;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A problem of a source, or a note about it, with the range of the source it is about: for an editor to underline, and
 * for a tool or an AI agent to point at. The checks have long written their messages as "Line N: message"; that is
 * {@link #format()}, and {@link #parse} reads one back.
 * <p/>
 * The lines and columns are from 1, as "Line N" has it; the range ends before {@code endColumn}. A column of 0 means
 * the whole line, and a line of 0 the whole source.
 *
 * @param line      the line
 * @param column    the column the range starts at, 0 for the whole line
 * @param endColumn the column after the range, 0 for the whole line
 * @param severity  how much it matters
 * @param code      the check that reported it ({@code deprecated}, {@code route}...), or null when not known
 * @param message   what is wrong, and what to write instead
 */
public record Diagnostic(int line, int column, int endColumn, Severity severity, String code, String message) {

    /** How much a diagnostic matters. */
    public enum Severity {
        /** The source is wrong: it fails to load or start, or does not do what it says. */
        ERROR,
        /** The source works, but likely not as meant. */
        WARNING,
        /** Something to know, such as a deprecated part, or a part that was not checked. */
        INFO
    }

    // (?s): a message may have several lines, which all belong to it
    private static final Pattern LINE_PREFIX = Pattern.compile("(?s)^Line (\\d+): (.*)");

    /** A diagnostic of a whole line. */
    public Diagnostic(int line, Severity severity, String code, String message) {
        this(line, 0, 0, severity, code, message);
    }

    /** The diagnostic as the checks write it: "Line N: message". */
    public String format() {
        return line > 0 ? "Line " + line + ": " + message : message;
    }

    /** Whether the range is part of a line rather than the whole line. */
    public boolean hasColumns() {
        return column > 0 && endColumn > column;
    }

    /**
     * A diagnostic from a message as the checks write it, "Line N: message", or a message about the whole source.
     */
    public static Diagnostic parse(String text, Severity severity, String code) {
        String safe = text != null ? text : "";
        Matcher m = LINE_PREFIX.matcher(safe);
        if (m.matches()) {
            return new Diagnostic(Integer.parseInt(m.group(1)), severity, code, m.group(2));
        }
        return new Diagnostic(0, severity, code, safe);
    }

    /**
     * The diagnostic about the given text of its line: the range of its first occurrence in the line, else the line
     * without its indentation.
     */
    public Diagnostic at(String sourceLine, String subject) {
        if (sourceLine == null || line <= 0) {
            return this;
        }
        int i = subject != null && !subject.isEmpty() ? sourceLine.indexOf(subject) : -1;
        if (i >= 0) {
            return new Diagnostic(line, i + 1, i + 1 + subject.length(), severity, code, message);
        }
        return wholeLine(sourceLine);
    }

    /** The diagnostic about its line without the indentation and trailing spaces; as is for a blank line. */
    private Diagnostic wholeLine(String sourceLine) {
        String stripped = sourceLine.strip();
        if (stripped.isEmpty()) {
            return this;
        }
        int start = sourceLine.indexOf(stripped);
        return new Diagnostic(line, start + 1, start + 1 + stripped.length(), severity, code, message);
    }

    /**
     * The diagnostics with a range in their line where they have none: the longest word of the message that the line
     * has (the option, endpoint or expression it is about), else the line without its indentation.
     *
     * @param content the source the diagnostics are about
     */
    public static List<Diagnostic> locate(List<Diagnostic> diagnostics, String content) {
        if (diagnostics.isEmpty() || content == null) {
            return diagnostics;
        }
        String[] lines = content.split("\n", -1);
        List<Diagnostic> answer = new ArrayList<>(diagnostics.size());
        for (Diagnostic d : diagnostics) {
            if (d.hasColumns() || d.line() <= 0 || d.line() > lines.length) {
                answer.add(d);
            } else {
                String sourceLine = lines[d.line() - 1];
                answer.add(d.at(sourceLine, subject(d.message(), sourceLine)));
            }
        }
        return answer;
    }

    /** The longest word of the message, of 3 characters or more, that is in the line; null when none is. */
    static String subject(String message, String sourceLine) {
        String best = null;
        for (String word : message.split("\\s+")) {
            String w = strip(word);
            if (w.length() >= 3 && (best == null || w.length() > best.length()) && sourceLine.contains(w)) {
                best = w;
            }
        }
        return best;
    }

    /** A word without the quotes and punctuation around it. */
    private static String strip(String word) {
        int start = 0;
        int end = word.length();
        while (start < end && "\"'`([{<,;".indexOf(word.charAt(start)) >= 0) {
            start++;
        }
        while (end > start && "\"'`)]}>,;:.".indexOf(word.charAt(end - 1)) >= 0) {
            end--;
        }
        return word.substring(start, end);
    }
}
