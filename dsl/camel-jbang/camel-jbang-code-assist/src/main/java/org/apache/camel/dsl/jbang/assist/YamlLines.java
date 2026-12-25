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
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.util.StringHelper;
import org.apache.camel.util.json.Jsoner;

/**
 * Line-level helpers over a YAML source shared by the checks of {@link SourceValidator}: the enclosing EIP of a line,
 * the value of a key, quotes, indentation.
 */
public final class YamlLines {

    private YamlLines() {
    }

    /** The key of a YAML line whose value is an endpoint uri: uri: of a step, or the compact form of from:, to:... */
    private static final Pattern YAML_ENDPOINT_KEY = Pattern.compile(
            "^\\s*-?\\s*(?:uri|from|to|toD|poll|wireTap|enrich|pollEnrich|deadLetterChannel):\\s*");

    /** A scheme, with what follows its colon: timer?period=10 is the endpoint timer, as the catalog reads it. */
    private static final Pattern URI_PREFIX = Pattern.compile("(?s)[a-zA-Z][a-zA-Z0-9+.-]*(?::.*)?");

    /**
     * The endpoint uri of a YAML line (uri:, or the compact from:, to:, toD:, poll:...) as YAML reads it, or null when
     * the line has none. A value in quotes is read whole and unquoted, as YAML reads it: "file:in?include=.*\\.xml" is
     * the regex .*\.xml, and a value in single quotes is a uri like any other (CAMEL-28477). A value without quotes is
     * read to the end of the line, without the comment that may follow it, as YAML reads a plain scalar: sql:select *
     * from t?outputType=SelectOne is one uri (CAMEL-28555). A value whose quote closes on a later line (and a uri being
     * typed) is read up to its first space.
     */
    public static String endpointUri(String line) {
        if (line == null || line.isBlank() || line.trim().startsWith("#")) {
            return null;
        }
        Matcher m = YAML_ENDPOINT_KEY.matcher(line);
        if (!m.find()) {
            return null;
        }
        String value = line.substring(m.end()).strip();
        String uri;
        if (isQuoted(value)) {
            uri = unquote(value.substring(0, closingQuote(value) + 1));
        } else if (value.startsWith("\"") || value.startsWith("'")) {
            uri = firstWord(value.substring(1), value.charAt(0));
        } else {
            uri = stripComment(value);
        }
        Matcher scheme = URI_PREFIX.matcher(uri);
        return scheme.lookingAt() ? scheme.group() : null;
    }

    /**
     * The endpoint uri of line {@code lineIdx}, as {@link #endpointUri(String)}, with the lines that continue a value
     * without quotes: YAML reads the following lines indented deeper than its key as part of the value, joined by one
     * space, up to a comment, a blank line or a line that is not indented deeper (CAMEL-28555).
     */
    public static String endpointUri(String[] lines, int lineIdx) {
        String line = lines[lineIdx];
        String uri = endpointUri(line);
        if (uri == null) {
            return null;
        }
        Matcher m = YAML_ENDPOINT_KEY.matcher(line);
        String value = m.find() ? line.substring(m.end()).strip() : "";
        if (value.startsWith("\"") || value.startsWith("'") || !stripComment(value).equals(value)) {
            // a quoted value, or a value that a comment ends
            return uri;
        }
        int keyColumn = keyColumn(line);
        StringBuilder sb = new StringBuilder(uri);
        for (int j = lineIdx + 1; j < lines.length; j++) {
            String next = lines[j];
            String trimmed = next.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || countLeadingSpaces(next) <= keyColumn) {
                break;
            }
            String part = stripComment(trimmed);
            sb.append(' ').append(part);
            if (!part.equals(trimmed)) {
                break;
            }
        }
        return sb.toString();
    }

    /** The column of the key of a line: after the indentation and the - of a sequence entry. */
    private static int keyColumn(String line) {
        int i = countLeadingSpaces(line);
        if (line.startsWith("- ", i)) {
            i += 2;
            while (i < line.length() && line.charAt(i) == ' ') {
                i++;
            }
        }
        return i;
    }

    /** Whether the value is a quoted scalar that closes on the line: "..." or '...', with what may follow it. */
    static boolean isQuoted(String value) {
        return value != null && !value.isEmpty() && (value.charAt(0) == '"' || value.charAt(0) == '\'')
                && closingQuote(value) > 0;
    }

    /**
     * The index of the quote that closes the quoted scalar the value starts with, or -1 when it does not close: \"
     * inside double quotes and '' inside single quotes are a quote of the text.
     */
    static int closingQuote(String value) {
        char quote = value.charAt(0);
        for (int i = 1; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (quote == '"' && ch == '\\') {
                i++;
            } else if (ch == quote && quote == '\'' && i + 1 < value.length() && value.charAt(i + 1) == '\'') {
                i++;
            } else if (ch == quote) {
                return i;
            }
        }
        return -1;
    }

    /** The text up to the first space or the given quote. */
    private static String firstWord(String text, char quote) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.isWhitespace(text.charAt(i)) || text.charAt(i) == quote) {
                return text.substring(0, i);
            }
        }
        return text;
    }

    /** Whether a line reads as text rather than code: no braces, semicolons or annotations, and more than two words. */
    public static boolean looksLikeProse(String line) {
        String t = line.trim();
        if (t.isEmpty() || t.startsWith("//") || t.startsWith("/*") || t.startsWith("*") || t.startsWith("@")) {
            return false;
        }
        for (char code : new char[] { '{', '}', ';', '(', ')', '=', '<', '>' }) {
            if (t.indexOf(code) >= 0) {
                return false;
            }
        }
        return t.split("\\s+").length > 2 || t.startsWith("#") || t.startsWith("```");
    }

    static String findParentEip(String[] lines, int lineIdx, int lineIndent) {
        int parent = findParentEipLine(lines, lineIdx, lineIndent);
        return parent >= 0 ? extractEipFromLine(lines[parent].trim()) : null;
    }

    /** The index of the line with the EIP the line is nested in, or -1 (as {@link #findParentEip} but the line). */
    static int findParentEipLine(String[] lines, int lineIdx, int lineIndent) {
        int indent = lineIndent;
        for (int j = lineIdx - 1; j >= 0; j--) {
            String prev = lines[j];
            if (prev.isBlank()) {
                continue;
            }
            int prevIndent = countLeadingSpaces(prev);
            if (prevIndent < indent) {
                String eip = extractEipFromLine(prev.trim());
                if ("expression".equals(eip)) {
                    // when: - expression: simple: ...  : the wrapper is not the EIP, keep looking for when
                    indent = prevIndent;
                    continue;
                }
                return j;
            }
        }
        return -1;
    }

    /**
     * The value of the given option among the siblings of the line (the entries at the same indent of the same block),
     * or null when there is none. The option is matched in camelCase and kebab-case.
     */
    static String findSiblingValue(String[] lines, int lineIdx, int lineIndent, String option) {
        for (int j = lineIdx - 1; j >= 0; j--) {
            String value = siblingValue(lines[j], lineIndent, option);
            if (value != null) {
                return value;
            }
            if (!lines[j].isBlank() && countLeadingSpaces(lines[j]) < lineIndent) {
                break;
            }
        }
        for (int j = lineIdx + 1; j < lines.length; j++) {
            String value = siblingValue(lines[j], lineIndent, option);
            if (value != null) {
                return value;
            }
            if (!lines[j].isBlank() && countLeadingSpaces(lines[j]) < lineIndent) {
                break;
            }
        }
        return null;
    }

    private static String siblingValue(String line, int indent, String option) {
        if (line.isBlank() || countLeadingSpaces(line) != indent) {
            return null;
        }
        String trimmed = line.trim();
        String key = extractEipFromLine(trimmed);
        if (key == null || !option.equals(StringHelper.dashToCamelCase(key))) {
            return null;
        }
        return unquote(trimmed.substring(trimmed.indexOf(':') + 1).trim());
    }

    /** The roots of a Simple expression: ${body...}, ${header.x}, ${date:...}: a value evaluated as Simple is fine. */
    private static final Set<String> SIMPLE_ROOTS = Set.of("body", "bodyAs", "mandatoryBodyAs",
            "originalBody", "header", "headers", "headerAs", "exchangeProperty", "exchangeProperties", "exchangePropertyAs",
            "variable", "variables", "variableAs", "exchange", "camelContext", "camelId", "routeId", "routeGroup", "stepId",
            "id", "messageId", "exchangeId", "messageTimestamp", "messageHistory", "threadName", "threadId", "hostname",
            "null", "date", "bean", "random", "file", "env", "sys", "sysenv", "ref", "type", "uuid", "empty", "collate",
            "exception", "in", "out",
            "skip", "jsonpath", "xpath", "jq", "iif", "join", "replace", "substring", "pretty", "hash", "messageAs",
            "properties", "propertiesExist");

    private static final Pattern DOTTED_KEY = Pattern.compile("^\\$\\{([A-Za-z_][\\w-]*)(?:[.-][\\w-]+)+\\}$");

    /**
     * Whether a ${...} value is a property key wearing Simple's syntax (${welcome.period}, ${properties:x}) rather than
     * a Simple expression (${body.id}, ${date:now:yyyy}): the first segment is not a Simple root (CAMEL-24857).
     */
    public static boolean isPropertyKeyInSimpleSyntax(String value) {
        if (value == null) {
            return false;
        }
        if (value.startsWith("${properties:") && value.endsWith("}")) {
            return true;
        }
        Matcher m = DOTTED_KEY.matcher(value);
        return m.find() && !SIMPLE_ROOTS.contains(m.group(1));
    }

    /** The key of such a value: welcome.period for ${welcome.period} or ${properties:welcome.period}. */
    public static String propertyKeyOf(String value) {
        return value.startsWith("${properties:")
                ? value.substring("${properties:".length(), value.length() - 1)
                : value.substring(2, value.length() - 1);
    }

    static String extractEipFromLine(String trimmed) {
        if (trimmed.startsWith("- ")) {
            trimmed = trimmed.substring(2).trim();
        }
        int colon = trimmed.indexOf(':');
        if (colon > 0) {
            return trimmed.substring(0, colon).trim();
        }
        return null;
    }

    /**
     * Whether a scalar value is a YAML block indicator: |, |-, |+, >, >- or >+ (the text follows on the next lines).
     */
    static boolean isBlockIndicator(String value) {
        return value != null && (value.equals("|") || value.equals("|-") || value.equals("|+")
                || value.equals(">") || value.equals(">-") || value.equals(">+"));
    }

    /**
     * The text of a block scalar whose indicator is on line {@code lineIdx}: the following lines indented deeper than
     * that line, with their common indentation removed, joined by newlines for | and by spaces for > (CAMEL-24883).
     */
    static String blockScalar(String[] lines, int lineIdx, String indicator) {
        int indent = countLeadingSpaces(lines[lineIdx]);
        List<String> block = new ArrayList<>();
        int common = Integer.MAX_VALUE;
        for (int j = lineIdx + 1; j < lines.length; j++) {
            if (lines[j].isBlank()) {
                block.add("");
                continue;
            }
            int n = countLeadingSpaces(lines[j]);
            if (n <= indent) {
                break;
            }
            common = Math.min(common, n);
            block.add(lines[j]);
        }
        while (!block.isEmpty() && block.get(block.size() - 1).isEmpty()) {
            block.remove(block.size() - 1);
        }
        if (block.isEmpty()) {
            return "";
        }
        final int strip = common;
        String sep = indicator.startsWith(">") ? " " : "\n";
        return block.stream().map(l -> l.isEmpty() ? "" : l.substring(Math.min(strip, l.length())))
                .collect(java.util.stream.Collectors.joining(sep)).trim();
    }

    public static String extractYamlValue(String trimmed, String key) {
        String prefix = key + ":";
        if (!trimmed.startsWith(prefix)) {
            return null;
        }
        return unquote(trimmed.substring(prefix.length()).trim());
    }

    /**
     * A scalar without the YAML comment that may follow it: {@code 30000 # the default is 300000} is 30000, and a
     * quoted scalar keeps a # inside its quotes. A quoted scalar ends at its closing quote, as YAML reads it: '' inside
     * single quotes and \" inside double quotes are a quote of the text.
     */
    public static String stripComment(String val) {
        if (val.isEmpty()) {
            return val;
        }
        char quote = val.charAt(0);
        if (quote == '"' || quote == '\'') {
            int end = closingQuote(val);
            return end > 0 ? val.substring(0, end + 1) : val;
        }
        for (int i = 1; i < val.length(); i++) {
            if (val.charAt(i) == '#' && Character.isWhitespace(val.charAt(i - 1))) {
                return val.substring(0, i).stripTrailing();
            }
        }
        return val;
    }

    /** Whether a value is the indicator of a block scalar: |, >, and the variants with a chomping or indent hint. */
    static boolean isBlockScalarIndicator(String val) {
        return !val.isEmpty() && (val.charAt(0) == '|' || val.charAt(0) == '>') && val.length() <= 3
                && val.substring(1).chars().allMatch(c -> c == '-' || c == '+' || Character.isDigit(c));
    }

    /**
     * The value of a quoted scalar: inside double quotes YAML reads \\ as one backslash and \" as a quote (so
     * ".*\\.pdf" is the regex .*\.pdf), inside single quotes a backslash is a backslash and '' is a quote.
     */
    public static String unquote(String val) {
        if (val.length() >= 2 && val.startsWith("\"") && val.endsWith("\"")) {
            String inner = val.substring(1, val.length() - 1);
            if (inner.indexOf('\\') < 0) {
                return inner;
            }
            try {
                // the JSON escapes are the YAML ones that matter here (\\ \" \n \t and unicode)
                return Jsoner.unescape(inner);
            } catch (RuntimeException e) {
                // a YAML-only escape such as \e or \x41: the text as written
                return inner;
            }
        }
        if (val.length() >= 2 && val.startsWith("'") && val.endsWith("'")) {
            return val.substring(1, val.length() - 1).replace("''", "'");
        }
        return val;
    }

    /** The text as a quoted YAML value: in single quotes when it holds a double quote, as the YAML validator quotes. */
    public static String quoted(String text) {
        return text.contains("\"") || text.contains("\\") ? "'" + text.replace("'", "''") + "'" : "\"" + text + "\"";
    }

    public static int countLeadingSpaces(String line) {
        int count = 0;
        for (int i = 0; i < line.length(); i++) {
            if (line.charAt(i) == ' ') {
                count++;
            } else {
                break;
            }
        }
        return count;
    }

}
