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
package org.apache.camel.maven.packaging;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Converts AsciiDoc to Markdown, for the part of AsciiDoc that the upgrade guides use: paragraphs, lists, source
 * blocks, admonitions, tabs, tables, links and the inline markup. It is not a general AsciiDoc converter.
 */
final class AsciiDocToMarkdown {

    private static final Pattern FENCE = Pattern.compile("-{4,}|\\.{4,}|\\+{4,}|`{3}\\w*");
    private static final Pattern EXAMPLE = Pattern.compile("={4,}|\\*{4,}|_{4,}|--");
    private static final Pattern ATTRIBUTES = Pattern.compile("\\[.*]");
    private static final Pattern BLOCK_TITLE = Pattern.compile("\\.([^\\s.].*)");
    private static final Pattern HEADING = Pattern.compile("(={2,6}) +(\\S.*)");
    private static final Pattern LIST_ITEM = Pattern.compile("(\\*{1,5}|-|\\.{1,5}|\\d+\\.) +(\\S.*)");
    private static final Pattern TAB = Pattern.compile("(\\S.*)::");
    private static final Pattern ADMONITION = Pattern.compile("(NOTE|TIP|IMPORTANT|WARNING|CAUTION)");
    private static final Pattern ADMONITION_PARAGRAPH = Pattern.compile("(?s)" + ADMONITION.pattern() + ": +(.*)");
    /** A cell with a specifier, such as a| or 2+|, which a Markdown table cannot hold. */
    private static final Pattern CELL_SPECIFIER
            = Pattern.compile("(?:(?:\\d+(?:\\.\\d+)?|\\.\\d+)\\+[<^>.]*[aehlmsdv]?|[<^>.]+[aehlmsdv]?|[aehlmsdv])\\|.*");
    private static final Pattern CELL = Pattern.compile("(?<!\\\\)\\|");

    private static final Pattern CODE = Pattern.compile("(?s)(`+)(.+?)\\1");
    private static final Pattern XREF = Pattern.compile("(?s)xref:([^\\s\\[]+)\\[((?:[^]\\\\]|\\\\.)*)]");
    private static final Pattern LINK
            = Pattern.compile("(?s)(?:link:([^\\s\\[]+)|\\b(https?://[^\\s\\[<>]+))\\[((?:[^]\\\\]|\\\\.)*)]");
    private static final Pattern REFERENCE = Pattern.compile("(?s)<<([^,>]+)(?:,\\s*([^>]+))?>>");
    private static final Pattern BOLD = Pattern.compile("(?<![\\w*\\\\])\\*(?=[^\\s*])([^*]*[^\\s*])\\*(?![\\w*])");
    private static final Pattern PASSTHROUGH = Pattern.compile("(?<![\\w+])\\+{1,2}(?=\\S)([^+\\n]*[^\\s+])\\+{1,2}(?![\\w+])");
    private static final Pattern SAVED = Pattern.compile("\u0001(\\d+)\u0001");

    private final UnaryOperator<String> links;

    /**
     * @param links gives the url of the target of an xref (page.adoc#anchor) or of a reference on the page (#anchor)
     */
    AsciiDocToMarkdown(UnaryOperator<String> links) {
        this.links = links;
    }

    /** The text as Markdown, without blank lines at the start and the end. */
    String convert(String adoc) {
        return String.join("\n", blocks(Arrays.asList(adoc.split("\n", -1))))
                .replaceAll("\n{3,}", "\n\n").strip();
    }

    private List<String> blocks(List<String> lines) {
        List<String> out = new ArrayList<>();
        List<String> paragraph = new ArrayList<>();
        // the markers of the list the line is in, the outermost first
        List<String> markers = new ArrayList<>();
        String attributes = "";
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).stripTrailing();
            if (line.isEmpty()) {
                flush(paragraph, out);
                out.add("");
                continue;
            }
            if (line.matches("/{4,}")) {
                i = end(lines, i, line);
                continue;
            }
            if (line.startsWith("//") || line.equals("+") || line.startsWith("include::")) {
                continue;
            }
            Matcher title = BLOCK_TITLE.matcher(line);
            if (paragraph.isEmpty() && title.matches()) {
                blankLine(out);
                out.add("**" + inline(title.group(1)) + "**");
                out.add("");
                continue;
            }
            if (ATTRIBUTES.matcher(line).matches()) {
                flush(paragraph, out);
                attributes += line;
                continue;
            }
            boolean fence = FENCE.matcher(line).matches();
            boolean example = EXAMPLE.matcher(line).matches();
            if (fence || example || line.equals("|===")) {
                flush(paragraph, out);
                markers.clear();
                String close = line.startsWith("```") ? "```" : line;
                int end = end(lines, i, close);
                List<String> content = lines.subList(i + 1, Math.min(end, lines.size()));
                blankLine(out);
                if (fence) {
                    out.addAll(code(content, language(attributes, line)));
                } else if (example) {
                    out.addAll(example(content, attributes));
                } else {
                    out.addAll(table(content, attributes));
                }
                out.add("");
                attributes = "";
                i = end;
                continue;
            }
            attributes = "";
            Matcher heading = HEADING.matcher(line);
            if (heading.matches()) {
                flush(paragraph, out);
                markers.clear();
                out.add("#".repeat(heading.group(1).length()) + " " + inline(heading.group(2)));
                out.add("");
                continue;
            }
            Matcher item = LIST_ITEM.matcher(line.strip());
            if (item.matches() && (paragraph.isEmpty() || !Character.isDigit(line.strip().charAt(0)))) {
                flush(paragraph, out);
                i = listItem(lines, i, item, markers, out);
                continue;
            }
            if (paragraph.isEmpty()) {
                markers.clear();
                if (Character.isWhitespace(line.charAt(0))) {
                    // an indented paragraph is a literal block
                    int end = i;
                    while (end < lines.size() && !lines.get(end).isBlank()) {
                        end++;
                    }
                    blankLine(out);
                    out.addAll(code(lines.subList(i, end), ""));
                    i = end - 1;
                    continue;
                }
            }
            paragraph.add(line);
        }
        flush(paragraph, out);
        return out;
    }

    /** Adds a list item with the blocks attached to it by a +, and returns the index of its last line. */
    private int listItem(List<String> lines, int index, Matcher item, List<String> markers, List<String> out) {
        boolean ordered = !item.group(1).startsWith("*") && !item.group(1).equals("-");
        String marker = ordered && item.group(1).matches("\\d+\\.") ? "1." : item.group(1);
        int level = markers.indexOf(marker);
        if (level < 0) {
            level = markers.size();
            markers.add(marker);
        } else {
            markers.subList(level + 1, markers.size()).clear();
        }
        String bullet = ordered ? "1. " : "- ";
        int indent = 0;
        for (int i = 0; i < level; i++) {
            indent += markers.get(i).startsWith("*") || markers.get(i).equals("-") ? 2 : 3;
        }
        List<String> text = new ArrayList<>(List.of(item.group(2)));
        int i = index + 1;
        while (i < lines.size() && continues(lines.get(i))) {
            text.add(lines.get(i).strip());
            i++;
        }
        List<String> content = new ArrayList<>(Arrays.asList(inline(String.join("\n", text)).split("\n")));
        while (i < lines.size() - 1 && lines.get(i).strip().equals("+")) {
            int start = ++i;
            while (i < lines.size() && ATTRIBUTES.matcher(lines.get(i).strip()).matches()) {
                i++;
            }
            String line = i < lines.size() ? lines.get(i).strip() : "";
            if (FENCE.matcher(line).matches() || EXAMPLE.matcher(line).matches() || line.equals("|===")) {
                i = Math.min(end(lines, i, line.startsWith("```") ? "```" : line) + 1, lines.size());
            } else {
                while (i < lines.size() && continues(lines.get(i))) {
                    i++;
                }
            }
            content.add("");
            content.addAll(blocks(lines.subList(start, i)));
        }
        while (content.get(content.size() - 1).isEmpty()) {
            content.remove(content.size() - 1);
        }
        for (int c = 0; c < content.size(); c++) {
            String line = content.get(c);
            String prefix = c == 0 ? " ".repeat(indent) + bullet : " ".repeat(indent + bullet.length());
            out.add(line.isEmpty() ? "" : prefix + line);
        }
        return i - 1;
    }

    /** Whether the line goes on with the text of a list item or paragraph. */
    private static boolean continues(String line) {
        String s = line.strip();
        return !s.isEmpty() && !s.equals("+") && !s.equals("|===") && !s.startsWith("//")
                && !LIST_ITEM.matcher(s).matches() && !FENCE.matcher(s).matches() && !EXAMPLE.matcher(s).matches()
                && !ATTRIBUTES.matcher(s).matches();
    }

    /** The index of the line that closes the block opened at the index. */
    private static int end(List<String> lines, int index, String close) {
        int i = index + 1;
        while (i < lines.size() && !lines.get(i).strip().equals(close.strip())) {
            i++;
        }
        return i;
    }

    private static String language(String attributes, String fence) {
        if (fence.startsWith("```")) {
            return fence.substring(3);
        }
        Matcher m = Pattern.compile("\\[source,\\s*([^],\\s]+)").matcher(attributes);
        return m.find() ? m.group(1) : "";
    }

    private static List<String> code(List<String> content, String language) {
        // a longer fence when the code has a fence itself
        String fence = content.stream().anyMatch(l -> l.strip().startsWith("```")) ? "````" : "```";
        List<String> answer = new ArrayList<>();
        answer.add(fence + language);
        content.forEach(l -> answer.add(l.stripTrailing()));
        answer.add(fence);
        return answer;
    }

    private List<String> example(List<String> content, String attributes) {
        if (attributes.contains("[tabs")) {
            List<String> tabs = new ArrayList<>();
            for (String line : content) {
                Matcher tab = TAB.matcher(line);
                if (tab.matches()) {
                    tabs.addAll(List.of("", "*" + tab.group(1) + "*", ""));
                } else {
                    tabs.add(line);
                }
            }
            return blocks(tabs);
        }
        Matcher m = Pattern.compile("\\[" + ADMONITION.pattern()).matcher(attributes);
        List<String> inner = trim(blocks(content));
        return m.find() ? admonition(m.group(1), inner) : inner;
    }

    private static List<String> admonition(String kind, List<String> content) {
        List<String> answer = new ArrayList<>();
        for (int i = 0; i < content.size(); i++) {
            String line = i == 0 ? "**" + kind + ":** " + content.get(i) : content.get(i);
            answer.add(line.isEmpty() ? ">" : "> " + line);
        }
        return answer;
    }

    private List<String> table(List<String> content, String attributes) {
        if (content.stream().anyMatch(l -> CELL_SPECIFIER.matcher(l).matches())) {
            List<String> source = new ArrayList<>();
            source.add("|===");
            source.addAll(content);
            source.add("|===");
            return code(source, "asciidoc");
        }
        int first = 0;
        while (first < content.size() && content.get(first).isBlank()) {
            first++;
        }
        if (first == content.size()) {
            return List.of();
        }
        int inFirstLine = cells(content.get(first)).size();
        Matcher m = Pattern.compile("cols=\"([^\"]+)\"").matcher(attributes);
        int columns = m.find() ? m.group(1).split(",").length : inFirstLine;
        boolean header = attributes.matches(".*(options=\"[^\"]*header|%header).*")
                || first == 0 && inFirstLine == columns && content.size() > 1 && content.get(1).isBlank();

        List<String> cells = cells(String.join("\n", content));
        List<String> answer = new ArrayList<>();
        if (!header) {
            // a Markdown table always has a header
            answer.add("|" + "   |".repeat(columns));
            answer.add("|" + " --- |".repeat(columns));
        }
        for (int i = 0; i < cells.size(); i += columns) {
            StringBuilder row = new StringBuilder("|");
            for (int c = i; c < i + columns; c++) {
                String cell = c < cells.size() ? inline(cells.get(c).strip().replaceAll("\\s*\n\\s*", " ")) : "";
                row.append(' ').append(cell.replace("\\|", "|").replace("|", "\\|")).append(" |");
            }
            answer.add(row.toString());
            if (header && i == 0) {
                answer.add("|" + " --- |".repeat(columns));
            }
        }
        return answer;
    }

    private static List<String> cells(String text) {
        List<String> parts = Arrays.asList(CELL.split(text, -1));
        return parts.subList(1, parts.size());
    }

    private void flush(List<String> paragraph, List<String> out) {
        if (paragraph.isEmpty()) {
            return;
        }
        String text = String.join("\n", paragraph);
        paragraph.clear();
        Matcher m = ADMONITION_PARAGRAPH.matcher(text);
        if (m.matches()) {
            out.addAll(admonition(m.group(1), Arrays.asList(inline(m.group(2)).split("\n"))));
        } else {
            out.addAll(Arrays.asList(inline(text).split("\n")));
        }
    }

    private static void blankLine(List<String> out) {
        if (!out.isEmpty() && !out.get(out.size() - 1).isEmpty()) {
            out.add("");
        }
    }

    private static List<String> trim(List<String> lines) {
        int from = 0;
        int to = lines.size();
        while (from < to && lines.get(from).isEmpty()) {
            from++;
        }
        while (to > from && lines.get(to - 1).isEmpty()) {
            to--;
        }
        return lines.subList(from, to);
    }

    /** The inline markup of a text as Markdown. Code in backticks is kept as it is. */
    String inline(String text) {
        List<String> saved = new ArrayList<>();
        String s = CODE.matcher(text).replaceAll(r -> {
            String code = r.group(2);
            // a literal: `+text+` or `++text++`
            for (int i = 0; i < 2 && code.length() > 2 && code.startsWith("+") && code.endsWith("+"); i++) {
                code = code.substring(1, code.length() - 1);
            }
            return save(saved, r.group(1) + code.replace("\\{", "{") + r.group(1));
        });
        s = XREF.matcher(s).replaceAll(r -> save(saved, link(links.apply(r.group(1)), r.group(2))));
        s = REFERENCE.matcher(s).replaceAll(r -> save(saved,
                link(links.apply("#" + r.group(1).strip()), r.group(2) != null ? r.group(2) : r.group(1))));
        s = LINK.matcher(s).replaceAll(r -> save(saved, link(r.group(1) != null ? r.group(1) : r.group(2), r.group(3))));
        s = PASSTHROUGH.matcher(s).replaceAll(r -> save(saved, r.group(1)));
        s = BOLD.matcher(s).replaceAll(r -> Matcher.quoteReplacement("**" + r.group(1) + "**"));
        s = s.replace("\\{", "{").replaceAll("(?m) \\+$", "  ");
        // the text of a link can have code
        while (SAVED.matcher(s).find()) {
            s = SAVED.matcher(s).replaceAll(r -> Matcher.quoteReplacement(saved.get(Integer.parseInt(r.group(1)))));
        }
        return s;
    }

    private static String save(List<String> saved, String text) {
        saved.add(text);
        return "\u0001" + (saved.size() - 1) + "\u0001";
    }

    private static String link(String url, String text) {
        String label = text.replace("\\]", "]").replaceAll("(,\\s*window=\\S+|\\^)$", "").strip();
        return label.isEmpty() ? "<" + url + ">" : "[" + label + "](" + url + ")";
    }

    /** The text without its markup, as for a title. */
    static String plain(String text) {
        String s = text.replaceAll("`\\+{1,2}([^`]+?)\\+{1,2}`", "$1").replace("`", "");
        s = XREF.matcher(s).replaceAll(r -> Matcher.quoteReplacement(r.group(2)));
        return BOLD.matcher(s).replaceAll(r -> Matcher.quoteReplacement(r.group(1))).replace("\\{", "{").strip();
    }

    /**
     * The id that Asciidoctor gives a heading: _ and the text in lower case, without the characters that are not a
     * letter, a digit, an underscore, a space, a dot or a dash, and with the last three as one underscore.
     */
    static String anchor(String heading) {
        String s = plain(heading).toLowerCase(Locale.ENGLISH)
                // the characters that become typographic ones
                .replace("...", "")
                .replaceAll("[^\\p{L}\\p{N}_ .\\-]", "")
                .replaceAll("[ ._\\-]+", "_");
        s = s.startsWith("_") ? s : "_" + s;
        return s.endsWith("_") ? s.substring(0, s.length() - 1) : s;
    }
}
