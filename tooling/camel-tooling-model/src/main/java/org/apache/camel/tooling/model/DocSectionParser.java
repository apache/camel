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
package org.apache.camel.tooling.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The sections of an AsciiDoc doc page, from {@code ==} to {@code ====}, with the one-line summary a section may have.
 * <p>
 * A summary is a named attribute on the line above the heading, with a short hash of the text it summarizes:
 *
 * <pre>
 * [summary="TLS for imaps, pop3s and smtps: sslContextParameters, or JavaMail properties for STARTTLS",summary-hash=3f2a9c1d]
 * === SSL support
 * </pre>
 *
 * Asciidoctor keeps an unknown named attribute on the section and renders nothing, and the attribute sets no id, so the
 * generated id of the section and the xrefs to it keep working. The hash is that of the own text of the section (up to
 * its first subsection, without its heading), so a summary can be told stale when that text changed, and a heading can
 * be renamed or a subsection edited without it.
 */
public final class DocSectionParser {

    /** The named attribute with the summary of a section. */
    public static final String SUMMARY = "summary";
    /** The named attribute with the hash of the own text of the section the summary was written for. */
    public static final String SUMMARY_HASH = "summary-hash";

    /** How long a fallback summary, the first sentence of the text of a section, is at most. */
    public static final int MAX_FIRST_SENTENCE = 160;

    private static final Pattern HEADING = Pattern.compile("^(={2,4}) +(\\S.*)$");
    /** The closing equal signs of the symmetric form of a heading: === Legacy ===. */
    private static final Pattern CLOSING = Pattern.compile("\\s+=+\\s*$");
    /** An anchor in a heading, such as an old id of the section that links still use: == [[_old_id]]Title. */
    private static final Pattern INLINE_ANCHOR = Pattern.compile("\\[\\[[^\\[\\]]+]]");
    /** The delimiter line of an AsciiDoc listing (----), literal (....), comment (////) or passthrough (++++) block. */
    private static final Pattern BLOCK_DELIMITER = Pattern.compile("-{4,}|\\.{4,}|/{4,}|\\+{4,}");
    /** The delimiter line of an example (====), sidebar (****), quote (____) or open (--) block. */
    private static final Pattern OPEN_DELIMITER = Pattern.compile("={4,}|\\*{4,}|_{4,}|--");
    /** A list item: * item, - item, . item or 1. item. */
    private static final Pattern LIST_ITEM = Pattern.compile("^(?:[*\\-.]+|\\d+\\.) +");
    /** A block attribute line, such as [summary="..."], [[anchor]], [#id] or [discrete]. */
    private static final Pattern ATTRIBUTE_LINE = Pattern.compile("^\\[.*]\\s*$");
    /** A named attribute of a block attribute line: name="value, with \"quotes\"" or name=value. */
    private static final Pattern NAMED_ATTRIBUTE
            = Pattern.compile("([A-Za-z][\\w-]*)\\s*=\\s*(?:\"((?:[^\"\\\\]|\\\\.)*)\"|([^,\\]]*))");
    /** A document attribute of the page header: :doctitle: AWS. */
    private static final Pattern DOC_ATTRIBUTE = Pattern.compile("^:([\\w-]+):\\s*(.*)$");
    private static final Pattern ATTRIBUTE_REFERENCE = Pattern.compile("\\{([\\w-]+)}");

    private DocSectionParser() {
    }

    /**
     * A section of a page.
     *
     * @param title       the title, without the closing equal signs of the symmetric form and without anchors ([[id]]),
     *                    with the page attributes it names resolved ({doctitle})
     * @param level       2 for ==, 3 for === and 4 for ====
     * @param parent      the title of the section it is part of, null for a top section
     * @param line        the line of the heading in the page, from 1
     * @param text        the heading and the text of the section, with its subsections
     * @param own         the heading and the text of the section up to its first subsection
     * @param summary     the summary on the line above the heading, null when there is none
     * @param summaryHash the hash written with the summary, null when there is none
     * @param hash        the hash of the own text now, as {@link #hash(String)} computes it
     */
    public record Section(
            String title, int level, String parent, int line, String text, String own, String summary,
            String summaryHash, String hash) {

        /** The size of the section, its subsections included, in characters. */
        public int size() {
            return text.length();
        }

        /** Whether the section has a summary that was written for another text, or without a hash. */
        public boolean stale() {
            return summary != null && !hash.equals(summaryHash);
        }

        /** The summary, else the first sentence of the own text; null when there is neither. */
        public String summaryOrFirstSentence() {
            return summary != null ? summary : firstSentence(own);
        }
    }

    /** The sections of a page, in the order of the page; empty when there is no page. */
    public static List<Section> parse(String adoc) {
        List<Section> answer = new ArrayList<>();
        if (adoc == null) {
            return answer;
        }
        String[] lines = adoc.split("\n", -1);
        Map<String, String> docAttributes = docAttributes(lines);
        List<Integer> starts = new ArrayList<>();
        List<Integer> levels = new ArrayList<>();
        List<String> titles = new ArrayList<>();
        // the delimiter of the listing, literal, comment or passthrough block the line is in: a block closes only on
        // the delimiter that opened it, so a .... line inside a ---- listing does not end it
        String fence = null;
        for (int i = 0; i < lines.length; i++) {
            String trimmed = lines[i].strip();
            if (fence == null && BLOCK_DELIMITER.matcher(trimmed).matches()) {
                fence = trimmed;
                continue;
            }
            if (fence != null) {
                if (trimmed.equals(fence)) {
                    fence = null;
                }
                continue;
            }
            Matcher m = HEADING.matcher(lines[i]);
            if (m.matches()) {
                starts.add(i);
                levels.add(m.group(1).length());
                titles.add(cleanTitle(m.group(2), docAttributes));
            }
        }
        // the attribute lines above a heading belong to it, not to the end of the section before
        Set<Integer> summaryLines = new HashSet<>();
        int[] blockStarts = new int[starts.size()];
        String[] summaries = new String[starts.size()];
        String[] summaryHashes = new String[starts.size()];
        for (int h = 0; h < starts.size(); h++) {
            int first = starts.get(h);
            int floor = h > 0 ? starts.get(h - 1) + 1 : 0;
            while (first - 1 >= floor && ATTRIBUTE_LINE.matcher(lines[first - 1]).matches()) {
                first--;
                Map<String, String> named = namedAttributes(lines[first]);
                if (named.containsKey(SUMMARY)) {
                    summaries[h] = named.get(SUMMARY);
                    summaryHashes[h] = named.get(SUMMARY_HASH);
                    summaryLines.add(first);
                }
            }
            blockStarts[h] = first;
        }
        for (int h = 0; h < starts.size(); h++) {
            int end = lines.length;
            for (int n = h + 1; n < starts.size(); n++) {
                if (levels.get(n) <= levels.get(h)) {
                    end = blockStarts[n];
                    break;
                }
            }
            int ownEnd = h + 1 < starts.size() ? Math.min(end, blockStarts[h + 1]) : end;
            String text = join(lines, starts.get(h), end, summaryLines);
            String own = join(lines, starts.get(h), ownEnd, summaryLines);
            String parent = null;
            for (int p = h - 1; p >= 0; p--) {
                if (levels.get(p) < levels.get(h)) {
                    parent = titles.get(p);
                    break;
                }
            }
            answer.add(new Section(
                    titles.get(h), levels.get(h), parent, starts.get(h) + 1, text, own, summaries[h], summaryHashes[h],
                    hash(own)));
        }
        return answer;
    }

    /**
     * The hash of the own text of a section that a summary is written for: the first 8 hex digits of the SHA-256 of its
     * lines without the heading, each stripped and its spaces collapsed, blank lines left out, so a change of the
     * whitespace or of the heading keeps the summary.
     */
    public static String hash(String own) {
        StringBuilder sb = new StringBuilder();
        String[] lines = own.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip().replaceAll("\\s+", " ");
            if (line.isEmpty() || i == 0 && HEADING.matcher(lines[i]).matches()) {
                continue;
            }
            sb.append(line).append('\n');
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                hex.append(String.format("%02x", digest[i]));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The first sentence of the text of a section, without its markup, as a fallback summary: from the first paragraph
     * after the heading (not a listing, a table, an attribute line or an include), cut at {@link #MAX_FIRST_SENTENCE}
     * characters; null when the section starts with no paragraph.
     */
    public static String firstSentence(String own) {
        String[] lines = own.split("\n", -1);
        StringBuilder para = new StringBuilder();
        String fence = null;
        boolean table = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip();
            if (i == 0 && HEADING.matcher(lines[i]).matches()) {
                continue;
            }
            if (fence == null && BLOCK_DELIMITER.matcher(line).matches()) {
                if (!para.isEmpty()) {
                    break;
                }
                fence = line;
                continue;
            }
            if (fence != null) {
                if (line.equals(fence)) {
                    fence = null;
                }
                continue;
            }
            if (line.startsWith("|===")) {
                table = !table;
                continue;
            }
            if (table) {
                continue;
            }
            if (OPEN_DELIMITER.matcher(line).matches() || line.endsWith("::")) {
                // the delimiter of an example, sidebar, quote or open block (the [tabs] of the code samples), or the
                // label of a tab (Java::): the text inside is the paragraph, if any
                if (!para.isEmpty()) {
                    break;
                }
                continue;
            }
            if (line.isEmpty()) {
                if (!para.isEmpty()) {
                    break;
                }
                continue;
            }
            if (para.isEmpty() && skipped(line)) {
                continue;
            }
            if (!para.isEmpty() && (skipped(line) || line.startsWith("* ") || line.startsWith("- "))) {
                break;
            }
            para.append(para.isEmpty() ? "" : " ").append(line);
        }
        if (para.isEmpty()) {
            return null;
        }
        String text = plain(LIST_ITEM.matcher(para.toString()).replaceFirst(""));
        int dot = sentenceEnd(text);
        if (dot > 0) {
            text = text.substring(0, dot + 1);
        }
        if (text.length() > MAX_FIRST_SENTENCE) {
            int at = text.lastIndexOf(' ', MAX_FIRST_SENTENCE - 3);
            text = text.substring(0, at > MAX_FIRST_SENTENCE / 2 ? at : MAX_FIRST_SENTENCE - 3) + "...";
        }
        return text.isBlank() ? null : text;
    }

    /**
     * The lines of a page that do not start the text of a section: attributes, includes, images, block titles, a list
     * continuation (+).
     */
    private static boolean skipped(String line) {
        return ATTRIBUTE_LINE.matcher(line).matches() || line.equals("+") || line.startsWith(":")
                || line.startsWith("include::")
                || line.startsWith("image::") || line.startsWith("//") || line.startsWith("ifdef::")
                || line.startsWith("ifndef::") || line.startsWith("endif::")
                || line.startsWith(".") && !line.startsWith("..") && !line.startsWith(". ");
    }

    /** Where the first sentence of a text ends: a period, question or exclamation mark before a space; -1 if none. */
    private static int sentenceEnd(String text) {
        for (int i = 0; i < text.length() - 1; i++) {
            char c = text.charAt(i);
            if ((c == '.' || c == '?' || c == '!') && text.charAt(i + 1) == ' ') {
                // not the dot of an abbreviation: e.g. or i.e.
                String before = text.substring(Math.max(0, i - 3), i + 1).toLowerCase();
                if (!before.endsWith("e.g.") && !before.endsWith("i.e.") && !before.endsWith("etc.")) {
                    return i;
                }
            }
        }
        return -1;
    }

    /** The text of a paragraph without its AsciiDoc markup: links and xrefs by their text, no bold or admonition. */
    private static String plain(String text) {
        String s = text.replaceFirst("^(NOTE|TIP|IMPORTANT|WARNING|CAUTION): +", "");
        // xref:page.adoc[Text], link:url[Text] and https://url[Text] by their text, the url alone when it has none
        s = s.replaceAll("(?:xref|link):\\S+?\\[([^]]*)]", "$1");
        s = s.replaceAll("(https?://[^\\s\\[]+)\\[]", "$1");
        s = s.replaceAll("https?://[^\\s\\[]+\\[([^]]+)]", "$1");
        // <<id,Text>> by its text, <<id>> by its id
        s = s.replaceAll("<<[^,>]+,\\s*([^>]+)>>", "$1");
        s = s.replaceAll("<<([^>]+)>>", "$1");
        // *bold* and _italic_ around words, keeping the words
        s = s.replaceAll("(?<![\\w*])\\*([^*]+)\\*(?![\\w*])", "$1");
        s = s.replaceAll("(?<![\\w_])_([^_]+)_(?![\\w_])", "$1");
        s = s.replaceAll(" +\\+$", "");
        return s.strip();
    }

    private static String cleanTitle(String raw, Map<String, String> docAttributes) {
        String title = CLOSING.matcher(raw.strip()).replaceFirst("");
        title = INLINE_ANCHOR.matcher(title).replaceAll("");
        Matcher m = ATTRIBUTE_REFERENCE.matcher(title);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String value = docAttributes.get(m.group(1));
            m.appendReplacement(sb, Matcher.quoteReplacement(value != null ? value : m.group()));
        }
        m.appendTail(sb);
        return sb.toString().strip();
    }

    /** The document attributes of the page (:name: value), from its header and its body alike. */
    private static Map<String, String> docAttributes(String[] lines) {
        Map<String, String> answer = new HashMap<>();
        for (String line : lines) {
            Matcher m = DOC_ATTRIBUTE.matcher(line);
            if (m.matches()) {
                answer.putIfAbsent(m.group(1), m.group(2).strip());
            }
        }
        return answer;
    }

    /** The named attributes of a block attribute line; empty for an anchor ([[id]]) or a style alone ([discrete]). */
    static Map<String, String> namedAttributes(String line) {
        Map<String, String> answer = new HashMap<>();
        String s = line.strip();
        if (!s.startsWith("[") || s.startsWith("[[") || !s.endsWith("]")) {
            return answer;
        }
        Matcher m = NAMED_ATTRIBUTE.matcher(s.substring(1, s.length() - 1));
        while (m.find()) {
            String value = m.group(2) != null ? m.group(2).replace("\\\"", "\"") : m.group(3).strip();
            answer.put(m.group(1), value);
        }
        return answer;
    }

    /**
     * The summary attribute line for a section, as the AI pass writes it above the heading: the summary in double
     * quotes, a quote inside written as backslash and quote, and the hash of the own text.
     */
    public static String summaryLine(String summary, String hash) {
        String oneLine = summary.replaceAll("\\s+", " ").strip().replace("\"", "\\\"");
        return "[" + SUMMARY + "=\"" + oneLine + "\"," + SUMMARY_HASH + "=" + hash + "]";
    }

    private static String join(String[] lines, int from, int to, Set<Integer> skip) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < to; i++) {
            if (skip.contains(i)) {
                continue;
            }
            if (!sb.isEmpty()) {
                sb.append('\n');
            }
            sb.append(lines[i]);
        }
        return sb.toString().strip();
    }
}
