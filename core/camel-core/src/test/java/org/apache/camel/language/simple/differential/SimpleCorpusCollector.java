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
package org.apache.camel.language.simple.differential;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Collects candidate Simple language texts from the sources of the repository into the corpus of the differential test.
 * It only needs the JDK, so it runs with the single-file source launcher:
 *
 * <pre>
 * java core/camel-core/src/test/java/org/apache/camel/language/simple/differential/SimpleCorpusCollector.java .
 * </pre>
 */
public class SimpleCorpusCollector {

    static final String CORPUS
            = "core/camel-core/src/test/resources/org/apache/camel/language/simple/differential/corpus.txt";
    static final int MAX_LENGTH = 2000;
    private static final long MAX_FILE_BYTES = 8L * 1024 * 1024;

    // directories that are build output, tooling state, or that hold secrets
    private static final Set<String> SKIPPED_DIRECTORIES
            = Set.of("target", "node_modules", ".git", ".m2", ".m2-overlay", ".claude", ".aws", ".ssh", ".next",
                    ".node_modules", "credentials");

    private static final Pattern XML_COMMENT = Pattern.compile("(<!\\[CDATA\\[.*?]]>)|<!--.*?-->", Pattern.DOTALL);
    private static final Pattern XML_ELEMENT = Pattern.compile(
            "<((?:[\\w.-]+:)?simple)(?:\\s+[\\w:.-]+\\s*=\\s*(?:\"[^\"]*\"|'[^']*'))*\\s*(?<!/)>"
                                                               + "((?:<!\\[CDATA\\[.*?]]>|[^<])*)</\\1\\s*>",
            Pattern.DOTALL);
    private static final Pattern XML_TAG = Pattern.compile(
            "<[A-Za-z_][\\w:.-]*(?:\\s+[\\w:.-]+\\s*=\\s*(?:\"[^\"]*\"|'[^']*'))*\\s*/?>");
    private static final Pattern XML_ATTRIBUTE = Pattern.compile("\\s([\\w:.-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");
    private static final Pattern XML_CDATA = Pattern.compile("<!\\[CDATA\\[(.*?)]]>", Pattern.DOTALL);
    private static final Pattern XML_ENTITY = Pattern.compile("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos);");

    private static final Pattern YAML_KEY = Pattern.compile("^( *(?:- +)*)([\"']?)([\\w.-]+)\\2 *:(?: +(.*))?$");
    private static final Pattern YAML_FLOW = Pattern.compile(
            "[{,]\\s*simple\\s*:\\s*(\"(?:\\\\.|[^\"\\\\])*\"|'(?:''|[^'])*')");

    private static final Pattern ADOC_INLINE = Pattern.compile("(?<!`)(`{1,2})(?!`)(.+?)(?<!`)\\1(?!`)");
    private static final Pattern ADOC_SIMPLE_CALL = Pattern.compile("\\bsimple\\(\\s*\"((?:\\\\.|[^\"\\\\\\n])*)\"");

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            throw new IllegalArgumentException("Usage: SimpleCorpusCollector <repository root>");
        }
        Path root = Path.of(args[0]).toAbsolutePath().normalize();

        Map<String, Set<String>> bySource = new LinkedHashMap<>();
        for (String kind : List.of("java", "xml", "yaml", "adoc")) {
            bySource.put(kind, new TreeSet<>());
        }
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                String relative = root.relativize(dir).toString().replace('\\', '/') + "/";
                boolean skip = !dir.equals(root) && (SKIPPED_DIRECTORIES.contains(dir.getFileName().toString())
                        || relative.contains("src/generated/")
                // the harness itself, which would otherwise feed the corpus with its own samples
                        || relative.contains("org/apache/camel/language/simple/differential/"));
                return skip ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException failure) throws IOException {
                // a file that may not be read (secrets are protected) only matters when it is a source of the corpus
                if (kindOf(file) != null) {
                    throw failure;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                String kind = kindOf(file);
                if (kind != null && attrs.isRegularFile()) {
                    String content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                    for (String text : extract(kind, content)) {
                        if (text.length() <= MAX_LENGTH) {
                            bySource.get(kind).add(text);
                        }
                    }
                }
                return FileVisitResult.CONTINUE;
            }
        });

        Set<String> all = new TreeSet<>();
        bySource.forEach((kind, entries) -> {
            all.addAll(entries);
            System.out.println(kind + ": " + entries.size() + " distinct entries");
        });
        StringBuilder sb = new StringBuilder();
        all.forEach(text -> sb.append(toJson(text)).append('\n'));
        byte[] bytes = sb.toString().getBytes(StandardCharsets.UTF_8);
        System.out.println("total: " + all.size() + " distinct entries, " + bytes.length + " bytes");
        if (bytes.length > MAX_FILE_BYTES) {
            throw new IllegalStateException("The corpus is larger than " + MAX_FILE_BYTES + " bytes, not written");
        }
        Path target = root.resolve(CORPUS);
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
    }

    private static String kindOf(Path file) {
        String name = file.getFileName().toString();
        // files that may hold secrets are never read
        if (name.startsWith(".env") || name.startsWith(".dev.vars") || name.startsWith("docker-compose")
                || file.endsWith(Path.of("config", "database.yml"))) {
            return null;
        }
        if (name.endsWith(".java")) {
            return "java";
        } else if (name.endsWith(".xml")) {
            return "xml";
        } else if (name.endsWith(".yaml") || name.endsWith(".yml")) {
            return "yaml";
        } else if (name.endsWith(".adoc")) {
            return "adoc";
        }
        return null;
    }

    static List<String> extract(String kind, String content) {
        String text = content.replace("\r\n", "\n");
        return switch (kind) {
            case "java" -> extractJava(text);
            case "xml" -> extractXml(text);
            case "yaml" -> extractYaml(text);
            case "adoc" -> extractAdoc(text);
            default -> throw new IllegalArgumentException("Unknown kind: " + kind);
        };
    }

    private static boolean hasFunction(String text) {
        return text.contains("${") || text.contains("$simple{") || text.contains("$init{");
    }

    // ---- Java ----

    static List<String> extractJava(String source) {
        String code = decodeUnicodeEscapes(source);
        List<String> answer = new ArrayList<>();
        int length = code.length();
        int i = 0;
        while (i < length) {
            char ch = code.charAt(i);
            if (code.startsWith("//", i)) {
                int end = code.indexOf('\n', i);
                i = end < 0 ? length : end;
            } else if (code.startsWith("/*", i)) {
                int end = code.indexOf("*/", i + 2);
                i = end < 0 ? length : end + 2;
            } else if (code.startsWith("\"\"\"", i)) {
                int start = code.indexOf('\n', i + 3);
                int end = start < 0 ? -1 : closing(code, start + 1, "\"\"\"");
                if (end < 0) {
                    break;
                }
                addLiteral(answer, code.substring(start + 1, end).stripIndent());
                i = end + 3;
            } else if (ch == '"' || ch == '\'') {
                int end = closing(code, i + 1, String.valueOf(ch));
                if (end < 0) {
                    break;
                }
                if (ch == '"') {
                    addLiteral(answer, code.substring(i + 1, end));
                }
                i = end + 1;
            } else {
                i++;
            }
        }
        return answer;
    }

    private static int closing(String code, int from, String delimiter) {
        for (int i = from; i < code.length(); i++) {
            if (code.charAt(i) == '\\') {
                i++;
            } else if (code.startsWith(delimiter, i)) {
                return i;
            }
        }
        return -1;
    }

    private static void addLiteral(List<String> answer, String raw) {
        String value = translateEscapes(raw);
        if (value != null && hasFunction(value)) {
            answer.add(value);
        }
    }

    private static String translateEscapes(String raw) {
        try {
            return raw.translateEscapes();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String decodeUnicodeEscapes(String source) {
        if (!source.contains("\\u")) {
            return source;
        }
        StringBuilder sb = new StringBuilder(source.length());
        int backslashes = 0;
        for (int i = 0; i < source.length(); i++) {
            char ch = source.charAt(i);
            if (ch == '\\' && backslashes % 2 == 0 && source.startsWith("u", i + 1)) {
                int digits = i + 1;
                while (source.startsWith("u", digits)) {
                    digits++;
                }
                if (digits + 4 <= source.length() && source.substring(digits, digits + 4).matches("[0-9a-fA-F]{4}")) {
                    sb.append((char) Integer.parseInt(source.substring(digits, digits + 4), 16));
                    i = digits + 3;
                    backslashes = 0;
                    continue;
                }
            }
            backslashes = ch == '\\' ? backslashes + 1 : 0;
            sb.append(ch);
        }
        return sb.toString();
    }

    // ---- XML ----

    static List<String> extractXml(String source) {
        // remove comments, but keep what looks like one inside a CDATA section
        String xml = XML_COMMENT.matcher(source)
                .replaceAll(m -> m.group(1) == null ? "" : Matcher.quoteReplacement(m.group(1)));
        List<String> answer = new ArrayList<>();
        Matcher element = XML_ELEMENT.matcher(xml);
        while (element.find()) {
            answer.add(xmlText(element.group(2)));
        }
        Matcher tag = XML_TAG.matcher(xml);
        while (tag.find()) {
            Matcher attribute = XML_ATTRIBUTE.matcher(tag.group());
            while (attribute.find()) {
                if ("simple".equals(attribute.group(1))) {
                    String raw = attribute.group(2) != null ? attribute.group(2) : attribute.group(3);
                    // as an XML parser does: literal line breaks and tabs in an attribute value are spaces
                    answer.add(unescapeXml(raw.replace('\n', ' ').replace('\t', ' ')));
                }
            }
        }
        return answer;
    }

    private static String xmlText(String raw) {
        StringBuilder sb = new StringBuilder();
        Matcher cdata = XML_CDATA.matcher(raw);
        int last = 0;
        while (cdata.find()) {
            sb.append(unescapeXml(raw.substring(last, cdata.start()))).append(cdata.group(1));
            last = cdata.end();
        }
        return sb.append(unescapeXml(raw.substring(last))).toString();
    }

    private static String unescapeXml(String text) {
        return XML_ENTITY.matcher(text).replaceAll(m -> {
            String name = m.group(1);
            String value = switch (name) {
                case "amp" -> "&";
                case "lt" -> "<";
                case "gt" -> ">";
                case "quot" -> "\"";
                case "apos" -> "'";
                default -> {
                    int code = name.startsWith("#x")
                            ? Integer.parseInt(name.substring(2), 16) : Integer.parseInt(name.substring(1));
                    yield Character.isValidCodePoint(code) ? Character.toString(code) : m.group();
                }
            };
            return Matcher.quoteReplacement(value);
        });
    }

    // ---- YAML ----

    static List<String> extractYaml(String source) {
        String[] lines = source.split("\n", -1);
        List<String> answer = new ArrayList<>();
        // the column of the "simple:" key whose value is a mapping, and of the keys of that mapping
        int simple = -1;
        int child = -1;
        int i = 0;
        while (i < lines.length) {
            String line = lines[i];
            Matcher flow = YAML_FLOW.matcher(line);
            while (flow.find()) {
                String quoted = flow.group(1);
                answer.add(quoted.charAt(0) == '"'
                        ? unescapeYaml(quoted.substring(1, quoted.length() - 1))
                        : quoted.substring(1, quoted.length() - 1).replace("''", "'"));
            }
            Matcher key = YAML_KEY.matcher(line);
            if (!key.matches()) {
                i++;
                continue;
            }
            int column = key.group(1).length();
            String name = key.group(3);
            String value = key.group(4) == null ? "" : key.group(4).strip();
            if (simple >= 0 && column <= simple) {
                simple = -1;
            }
            boolean expression = false;
            if (simple >= 0) {
                if (child < 0) {
                    child = column;
                }
                expression = column == child && "expression".equals(name);
            }
            if ("simple".equals(name) && (value.isEmpty() || value.startsWith("#"))) {
                simple = column;
                child = -1;
                i++;
            } else if ("simple".equals(name) && !value.startsWith("{") || expression) {
                i = yamlScalar(lines, i, column, value, answer);
            } else if (value.startsWith("|") || value.startsWith(">")) {
                // skip the block scalar of another key, its lines are not keys
                i = yamlScalar(lines, i, column, value, new ArrayList<>());
            } else {
                i++;
            }
        }
        return answer;
    }

    /**
     * Reads the scalar that starts on the given line and returns the number of the next line to read.
     */
    private static int yamlScalar(String[] lines, int at, int column, String value, List<String> answer) {
        int next = at + 1;
        if (value.startsWith("|") || value.startsWith(">")) {
            List<String> block = new ArrayList<>();
            while (next < lines.length && (lines[next].isBlank() || indent(lines[next]) > column)) {
                block.add(lines[next++]);
            }
            int indent = block.stream().filter(l -> !l.isBlank()).mapToInt(SimpleCorpusCollector::indent).findFirst()
                    .orElse(0);
            StringBuilder sb = new StringBuilder();
            boolean folded = value.startsWith(">");
            for (int j = 0; j < block.size(); j++) {
                String text = block.get(j).length() >= indent ? block.get(j).substring(indent) : "";
                sb.append(text);
                boolean fold = folded && !text.isEmpty() && j + 1 < block.size() && !block.get(j + 1).isBlank()
                        && !text.startsWith(" ") && !block.get(j + 1).startsWith(" ".repeat(indent + 1));
                sb.append(fold ? ' ' : '\n');
            }
            String text = sb.toString().replaceAll("\n+$", "");
            boolean strip = value.length() > 1 && value.charAt(1) == '-';
            answer.add(strip || block.isEmpty() ? text : text + "\n");
            return next;
        }
        if (value.startsWith("\"") || value.startsWith("'")) {
            char quote = value.charAt(0);
            StringBuilder sb = new StringBuilder(value.substring(1));
            int end = closingQuote(sb, quote);
            while (end < 0 && next < lines.length) {
                sb.append(' ').append(lines[next++].strip());
                end = closingQuote(sb, quote);
            }
            if (end >= 0) {
                String text = sb.substring(0, end);
                answer.add(quote == '"' ? unescapeYaml(text) : text.replace("''", "'"));
            }
            return next;
        }
        StringBuilder sb = new StringBuilder(stripComment(value));
        while (next < lines.length && !lines[next].isBlank() && indent(lines[next]) > column
                && !lines[next].strip().startsWith("#") && !YAML_KEY.matcher(lines[next]).matches()) {
            sb.append(' ').append(stripComment(lines[next++].strip()));
        }
        answer.add(sb.toString());
        return next;
    }

    private static int closingQuote(CharSequence text, char quote) {
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (quote == '"' && ch == '\\') {
                i++;
            } else if (ch == quote) {
                if (quote == '\'' && i + 1 < text.length() && text.charAt(i + 1) == '\'') {
                    i++;
                } else {
                    return i;
                }
            }
        }
        return -1;
    }

    private static String stripComment(String value) {
        int hash = value.indexOf(" #");
        return hash < 0 ? value : value.substring(0, hash).stripTrailing();
    }

    private static int indent(String line) {
        int i = 0;
        while (i < line.length() && line.charAt(i) == ' ') {
            i++;
        }
        return i;
    }

    private static String unescapeYaml(String text) {
        String translated = translateEscapes(text);
        return translated != null ? translated : text;
    }

    // ---- AsciiDoc ----

    static List<String> extractAdoc(String source) {
        String[] lines = source.split("\n", -1);
        List<String> answer = new ArrayList<>();
        int i = 0;
        while (i < lines.length) {
            if (lines[i].startsWith("[source")) {
                i++;
                // a block title may stand between the attributes and the delimiter
                while (i < lines.length && lines[i].startsWith(".") && !lines[i].startsWith("....")) {
                    i++;
                }
                String delimiter
                        = i < lines.length && lines[i].strip().matches("-{2,}|\\.{4,}|={4,}") ? lines[i++].strip() : null;
                StringBuilder block = new StringBuilder();
                while (i < lines.length
                        && (delimiter == null ? !lines[i].isBlank() : !lines[i].strip().equals(delimiter))) {
                    String line = lines[i++].replace("$\\{", "${");
                    block.append(line).append('\n');
                    if (hasFunction(line)) {
                        answer.add(line.strip());
                    }
                }
                i++;
                Matcher call = ADOC_SIMPLE_CALL.matcher(block);
                while (call.find()) {
                    String value = translateEscapes(call.group(1));
                    if (value != null) {
                        answer.add(value);
                    }
                }
            } else {
                Matcher inline = ADOC_INLINE.matcher(lines[i++]);
                while (inline.find()) {
                    String code = inline.group(2).replace("$\\{", "${").replace("\\|", "|");
                    while (code.length() > 1 && code.startsWith("+") && code.endsWith("+")) {
                        code = code.substring(1, code.length() - 1);
                    }
                    if (hasFunction(code)) {
                        answer.add(code);
                    }
                }
            }
        }
        return answer;
    }

    // ---- output ----

    static String toJson(String text) {
        StringBuilder sb = new StringBuilder(text.length() + 2).append('"');
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            switch (ch) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (ch < 0x20 || ch >= 0x7f) {
                        sb.append(String.format("\\u%04x", (int) ch));
                    } else {
                        sb.append(ch);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }
}
