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
package org.apache.camel.catalog;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

import com.sun.source.util.JavacTask;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Every {@code [source,java]} example in the documentation is Java that the compiler can parse: a bracket that is never
 * closed, a missing semicolon in the middle or {@code public Class Order} fails the build here instead of in the
 * reader's IDE. Only the syntax is checked, not the types: a snippet uses beans, variables and libraries that are not
 * there. The imports are checked by {@link DocExamplesJavaImportsTest} and the calls of the Java DSL by
 * CatalogDocJavaExamplesTest in camel-jbang-code-assist.
 * <p/>
 * A snippet is a fragment most of the time, so it is parsed as a file, as the members of a class, as statements, as the
 * rest of a route and as an expression, and is right when one of them is. What stands for something left out
 * ({@code ...}) is taken out first.
 */
class DocExamplesJavaSyntaxTest {

    private static final Pattern JAVA_BLOCK = Pattern.compile(
            "(?:^\\.(?<title>[^\\n]*)\\n)?\\[source,\\s*java(?=[\\],])[^\\]]*\\]\\s*\\n(?<fence>-{4,})\\n(?<code>.*?)\\n\\k<fence>(?=\\n|$)",
            Pattern.DOTALL | Pattern.MULTILINE);
    private static final Pattern CALLOUT = Pattern.compile("[ \\t]*(//[ \\t]*)?(<\\d+>[ \\t]*)+$", Pattern.MULTILINE);
    private static final Pattern IMPORT = Pattern.compile("^\\s*(import|package)\\s+[^;\\n]*;.*$", Pattern.MULTILINE);

    private static final Pattern STATEMENT_AFTER_BLANK_LINE = Pattern.compile("(?<=\\n)[ \\t]*\\n(?=[ \\t]*\\S)");

    /** Titles of examples that show code that is wrong on purpose. */
    private static final List<String> TITLES_SKIPPED = List.of("pseudo", "incorrect", "will not compile", "does not compile");

    /** What a fragment is put into, without a line break before the fragment so the lines stay the same. */
    private static final List<String[]> FRAMES = List.of(
            new String[] { "class A { ", "\n}" },
            new String[] { "class A { void m() throws Exception { ", "\n}}" },
            new String[] { "class A { void m() throws Exception { ", "\n;}}" },
            // the rest of a route, and an expression or predicate
            new String[] { "class A { Object o = o", "\n;}" },
            new String[] { "class A { Object o = ", "\n;}" },
            // a method or a class without its body
            new String[] { "interface A { ", "\n;}" },
            new String[] { "class A { ", "\n{}}" },
            // a method or a class up to its first line, to show the annotations
            new String[] { "class A { ", "\n}}" });

    /** A line of dots, with or without words on what is left out. */
    private static final Pattern ELLIPSIS_LINE = Pattern.compile("\\s*(\\.{2,4}|…)(\\s+[^.;]*(\\.{3}|…)?)?");
    /** {@code Foo foo = ...}, with or without a semicolon, a comment or words on the value. */
    private static final Pattern LEFT_OUT_VALUE = Pattern.compile("=\\s*\\.{3,4}(\\s*;|\\s*//.*|[\\w\\s.]*$)");
    /** {@code foo(...)}, {@code foo(a, ...)} and {@code { a, ... }}. */
    private static final Pattern LEFT_OUT_ARGUMENTS = Pattern.compile("([({]|(?=,))\\s*,?\\s*\\.{3,4}(?=\\s*[)}])");
    /** Dots at the end of a line. */
    private static final Pattern LEFT_OUT_REST = Pattern.compile("\\s*\\.{3}$");

    private static JavaCompiler compiler;
    // one for all the examples, as each opens the modules of the JDK
    private static StandardJavaFileManager fileManager;
    private static CamelCatalog catalog;

    private record DocExamples(int examples, List<String> failures) {
    }

    private record SyntaxError(int line, String message) {
    }

    @BeforeAll
    static void setup() {
        compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler != null) {
            fileManager = compiler.getStandardFileManager(null, Locale.ENGLISH, StandardCharsets.UTF_8);
        }
        catalog = new DefaultCamelCatalog();
    }

    @AfterAll
    static void tearDown() throws IOException {
        if (fileManager != null) {
            fileManager.close();
        }
    }

    @Test
    void everyJavaExampleOfTheDocumentationParses() throws IOException {
        assumeTrue(compiler != null, "the examples are only checked on a JDK");
        Map<String, String> pages = new LinkedHashMap<>();
        for (String page : catalog.findDocNames()) {
            String doc = catalog.asciiDoc(page);
            if (doc != null) {
                pages.put(page, doc);
            }
        }

        DocExamples result = check(pages);

        assertTrue(result.examples() > 3000, "Java examples found in the documentation: " + result.examples());
        assertTrue(result.failures().isEmpty(),
                "Documentation examples that are not valid Java:\n  " + String.join("\n  ", result.failures()));
    }

    @Test
    void everyJavaExampleOfTheUserManualParses() throws IOException {
        assumeTrue(compiler != null, "the examples are only checked on a JDK");
        Map<String, String> pages = UserManualPages.currentPages();
        assumeTrue(!pages.isEmpty(), "the user manual is only checked inside the Camel source tree");

        DocExamples result = check(pages);

        assertTrue(result.examples() > 300, "Java examples found in the user manual: " + result.examples());
        assertTrue(result.failures().isEmpty(),
                "User manual examples that are not valid Java:\n  " + String.join("\n  ", result.failures()));
    }

    @Test
    void theCheckSeesWhatItIsFor() throws IOException {
        assumeTrue(compiler != null, "the examples are only checked on a JDK");
        // fragments that are right
        for (String code : List.of(
                "import com.foo.A;\n\npublic class B extends A {\n}",
                "@Bean\npublic Foo foo() {\n    return new Foo();\n}",
                "from(\"direct:a\")\n    .to(\"mock:b\"); // <1>",
                "from(\"direct:a\")\n    .to(\"mock:b\")",
                ".split(body())\n    .to(\"mock:b\")\n.end()",
                "simple(\"${body}\")",
                "String hello(String body, Exchange exchange)",
                "public class Hello extends RouteBuilder",
                "@Consume\npublic void onService(String input) {",
                "context.addRoutes(...);\n...\nfoo.bar(1, ...);",
                "Foo foo = ...\nfoo.bar();",
                "Foo foo = ... // any Foo\nInputStream in = ... the data ...\nfoo.bar(in);",
                "@Foo(names = { \"a\", ... })\nclass Bar {\n    void bar(String... names) {\n        ...\n    }\n}",
                "@Bean\npublic Foo foo() {\n    return new Foo();\n}\n\nfrom(\"direct:a\")\n    .to(\"mock:b\");",
                "simple(\"${body}\")\n\n// and\nsimple(\"${header.a}\")",
                "public class MyBean {\n}\n\nfrom(\"direct:a\").bean(MyBean.class);")) {
            assertEquals(List.of(), check(Map.of("right", page(code))).failures(), code);
        }
        // and what a reader would trip over
        for (String code : List.of(
                "public Class Order {\n}",
                "from(\"direct:a\"\n    .to(\"mock:b\");",
                "from(\"direct:[name]?[options]])\n    .to(\"mock:b\");",
                "int i = 1\nint j = 2;",
                "@Bean\npublic Foo foo() {\n    return new Foo()\n}")) {
            assertEquals(1, check(Map.of("wrong", page(code))).failures().size(), code);
        }
        assertTrue(check(Map.of("wrong", "= Title\n\n" + page("int i = 1;\nint j 2;"))).failures().get(0)
                .startsWith("wrong.adoc:6: "));
    }

    private static String page(String code) {
        return "[source,java]\n----\n" + code + "\n----\n";
    }

    private static DocExamples check(Map<String, String> pages) throws IOException {
        int examples = 0;
        List<String> failures = new ArrayList<>();
        for (Map.Entry<String, String> entry : pages.entrySet()) {
            String doc = entry.getValue();
            Matcher m = JAVA_BLOCK.matcher(doc);
            while (m.find()) {
                String title = m.group("title") != null ? m.group("title").toLowerCase(Locale.ROOT) : "";
                if (TITLES_SKIPPED.stream().anyMatch(title::contains)) {
                    continue;
                }
                examples++;
                String code = m.group("code");
                SyntaxError error = parse(code);
                if (error != null) {
                    String[] lines = code.split("\n");
                    int line = Math.min(Math.max(error.line(), 1), lines.length);
                    failures.add(entry.getKey() + ".adoc:" + (countLines(doc, m.start("code")) + line) + ": " + error.message()
                                 + " at " + lines[line - 1].strip());
                }
            }
        }
        return new DocExamples(examples, failures);
    }

    /** What is wrong with the example, as the reading that comes closest to Java sees it, or null when it is right. */
    private static SyntaxError parse(String code) throws IOException {
        code = withoutEllipsis(CALLOUT.matcher(code).replaceAll(""));
        List<List<SyntaxError>> readings = new ArrayList<>();
        readings.add(errors(code));
        String body = IMPORT.matcher(code).replaceAll("");
        for (String[] frame : FRAMES) {
            if (readings.get(readings.size() - 1).isEmpty()) {
                return null;
            }
            readings.add(errors(frame[0] + body + frame[1]));
        }
        if (readings.get(readings.size() - 1).isEmpty() || eachLineIsAnExpression(body) || membersAndThenStatements(body)) {
            return null;
        }
        // classes and then the statements that use them: a class in a method cannot be public
        readings.add(errors("class A { void m() throws Exception { "
                            + body.replaceAll("(?m)^public (?=(static |final |abstract )*(class|interface|enum|record) )", "")
                            + "\n;}}"));
        List<SyntaxError> best = readings.stream().min(Comparator.comparingInt(List::size)).orElseThrow();
        return best.isEmpty() ? null : best.get(0);
    }

    /** One expression on each line, as the pages of the Simple language show them. */
    private static boolean eachLineIsAnExpression(String code) throws IOException {
        List<String> lines = code.lines().map(String::strip).filter(l -> !l.isEmpty() && !l.startsWith("//")).toList();
        if (lines.size() < 2 || !lines.stream().allMatch(l -> l.startsWith("simple("))) {
            return false;
        }
        for (String line : lines) {
            if (!errors("class A { Object o = " + line + "\n;}").isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /** The members of a class, then a blank line and the statements of a route or of a method that uses them. */
    private static boolean membersAndThenStatements(String code) throws IOException {
        Matcher m = STATEMENT_AFTER_BLANK_LINE.matcher(code);
        while (m.find()) {
            if (errors("class A { " + code.substring(0, m.start()) + "\n}").isEmpty()
                    && errors("class A { void m() throws Exception { " + code.substring(m.start()) + "\n;}}").isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** Takes out the dots that stand for code that is left out, but not the ones in a string or of varargs. */
    private static String withoutEllipsis(String code) {
        StringBuilder answer = new StringBuilder();
        for (String line : code.split("\n", -1)) {
            if (ELLIPSIS_LINE.matcher(line).matches()) {
                line = "";
            } else {
                line = LEFT_OUT_VALUE.matcher(line).replaceAll("= null;");
                line = LEFT_OUT_ARGUMENTS.matcher(line).replaceAll("$1");
                line = LEFT_OUT_REST.matcher(line).replaceAll("");
            }
            answer.append(line).append('\n');
        }
        return answer.toString();
    }

    private static List<SyntaxError> errors(String source) throws IOException {
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        JavaFileObject file = new SimpleJavaFileObject(URI.create("string:///A.java"), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return source;
            }
        };
        JavacTask task
                = (JavacTask) compiler.getTask(null, fileManager, diagnostics, List.of("-proc:none"), null, List.of(file));
        task.parse();
        return diagnostics.getDiagnostics().stream()
                .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
                .map(d -> new SyntaxError((int) d.getLineNumber(), d.getMessage(Locale.ENGLISH).lines().findFirst().orElse("")))
                .toList();
    }

    private static int countLines(String text, int end) {
        return (int) text.substring(0, end).chars().filter(c -> c == '\n').count();
    }
}
