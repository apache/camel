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

import java.util.ArrayList;
import java.util.List;

import org.jline.jansi.Ansi;

/**
 * Two documents next to each other, each under its title, so a person sees the change of a transformation by eye
 * (CAMEL-28599): the input on the left and the output on the right, or one under the other when the terminal is too
 * narrow for two columns. A long line wraps within its column.
 */
final class SideBySideView {

    /** The narrowest column that still reads as a document. */
    static final int MIN_COLUMN = 40;

    private static final String SEPARATOR = " │ ";

    private SideBySideView() {
    }

    /**
     * @param width the width of the terminal, in columns
     * @param color whether to show the titles in color
     */
    static String render(String leftTitle, String left, String rightTitle, String right, int width, boolean color) {
        int column = (width - SEPARATOR.length()) / 2;
        if (column < MIN_COLUMN) {
            return stacked(leftTitle, left, rightTitle, right, width, color);
        }
        // the titles of both, as many lines as the longer one, so the rules and the documents start on one line
        List<String> lt = titleLines(leftTitle, column);
        List<String> rt = titleLines(rightTitle, column);
        int titleRows = Math.max(lt.size(), rt.size());
        while (lt.size() < titleRows) {
            lt.add("");
        }
        while (rt.size() < titleRows) {
            rt.add("");
        }
        List<String> l = block(lt, left, column);
        List<String> r = block(rt, right, column);
        StringBuilder sb = new StringBuilder();
        int rows = Math.max(l.size(), r.size());
        for (int i = 0; i < rows; i++) {
            String a = i < l.size() ? l.get(i) : "";
            String b = i < r.size() ? r.get(i) : "";
            String padded = a + " ".repeat(column - a.length());
            if (i < titleRows) {
                sb.append(title(padded, color)).append(SEPARATOR).append(title(b, color));
            } else {
                sb.append(padded).append(SEPARATOR).append(b);
            }
            sb.append(System.lineSeparator());
        }
        return stripTrailing(sb);
    }

    private static String stacked(
            String leftTitle, String left, String rightTitle, String right, int width, boolean color) {
        StringBuilder sb = new StringBuilder();
        List<String> lt = titleLines(leftTitle, width);
        List<String> rt = titleLines(rightTitle, width);
        List<String> l = block(lt, left, width);
        List<String> r = block(rt, right, width);
        for (int i = 0; i < l.size(); i++) {
            sb.append(i < lt.size() ? title(l.get(i), color) : l.get(i)).append(System.lineSeparator());
        }
        sb.append(System.lineSeparator());
        for (int i = 0; i < r.size(); i++) {
            sb.append(i < rt.size() ? title(r.get(i), color) : r.get(i)).append(System.lineSeparator());
        }
        return stripTrailing(sb);
    }

    /** The lines of a title: one for each of its lines, wrapped at a space where it is too long. */
    static List<String> titleLines(String title, int column) {
        List<String> lines = new ArrayList<>();
        for (String line : title.split("\\R")) {
            String rest = line.strip();
            while (rest.length() > column) {
                int cut = rest.lastIndexOf(' ', column);
                if (cut <= 0) {
                    cut = column;
                }
                lines.add(rest.substring(0, cut).stripTrailing());
                rest = rest.substring(cut).strip();
            }
            lines.add(rest);
        }
        return lines;
    }

    /** The lines of the title, a rule under them, and the text wrapped to the width of the column. */
    static List<String> block(List<String> title, String text, int column) {
        List<String> lines = new ArrayList<>(title);
        int longest = title.stream().mapToInt(String::length).max().orElse(1);
        lines.add("─".repeat(Math.min(column, Math.max(longest, 1))));
        String body = text == null ? "null" : text.replace("\t", "    ");
        for (String line : body.split("\\R", -1)) {
            lines.addAll(wrap(line, column));
        }
        // a document that ends with a line break has no last empty line to show
        if (lines.size() > title.size() + 1 && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }
        return lines;
    }

    private static List<String> wrap(String line, int column) {
        List<String> parts = new ArrayList<>();
        String rest = line.stripTrailing();
        while (rest.length() > column) {
            parts.add(rest.substring(0, column));
            rest = rest.substring(column);
        }
        parts.add(rest);
        return parts;
    }

    private static String title(String text, boolean color) {
        return color ? Ansi.ansi().bold().a(text).reset().toString() : text;
    }

    private static String stripTrailing(StringBuilder sb) {
        String s = sb.toString();
        StringBuilder out = new StringBuilder();
        for (String line : s.split("\\R", -1)) {
            out.append(line.stripTrailing()).append(System.lineSeparator());
        }
        return out.toString().stripTrailing();
    }
}
