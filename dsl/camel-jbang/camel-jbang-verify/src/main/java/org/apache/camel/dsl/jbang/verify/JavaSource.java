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
package org.apache.camel.dsl.jbang.verify;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a Java route source has that decides whether an object of its routes runs code of the route builder: the names
 * it imports with {@code import static} (and whether it imports any with {@code *}), the methods it declares, the
 * classes it imports by name and those it declares, the classes of it that extend another, and its text with the
 * content of its strings and its comments blanked, at their positions. The classes of Java and Camel are looked up in
 * the class loader given, without initialising them, so no code of the project runs. With the helpers that read a Java
 * source as text: its tokens, its text without strings and comments, and the methods it declares.
 */
public record JavaSource(
        Set<String> staticImports, boolean staticWildcard, Set<String> methods, Map<String, String> imports,
        Set<String> classes, Set<String> subclasses, String text, ClassLoader loader) {

    /** A source of no Java: nothing in it is read. */
    public static final JavaSource NONE
            = new JavaSource(Set.of(), false, Set.of(), Map.of(), Set.of(), Set.of(), "", JavaSource.class.getClassLoader());

    /** The Java source of the content, whose classes of Java and Camel are looked up in the loader. */
    public static JavaSource of(String content, ClassLoader loader) {
        String text = blank(content);
        Set<String> staticImports = new HashSet<>();
        Map<String, String> imports = new HashMap<>();
        boolean wildcard = false;
        Matcher m = IMPORT.matcher(text);
        while (m.find()) {
            String name = m.group(2);
            String simple = name.substring(name.lastIndexOf('.') + 1);
            wildcard |= m.group(1) != null && "*".equals(simple);
            if (m.group(1) != null) {
                staticImports.add(simple);
            } else {
                imports.put(simple, name);
            }
        }
        Set<String> classes = new HashSet<>();
        m = TYPE_WORD_NAME.matcher(text);
        while (m.find()) {
            classes.add(m.group(1));
        }
        Set<String> subclasses = new HashSet<>();
        m = SUBCLASS.matcher(text);
        while (m.find()) {
            subclasses.add(m.group(1));
        }
        return new JavaSource(
                staticImports, wildcard, declaredMethods(content), imports, classes, subclasses, text, loader);
    }

    /**
     * The value of the one declaration of a variable or field of that name in the source, when it is {@code final} and
     * no other declaration, parameter or pattern variable has the name; else null.
     */
    public String finalValue(String name) {
        List<Integer> found = declarations(name);
        if (found.size() != 1) {
            return null;
        }
        int end = found.get(0);
        if (end < 0) {
            return null;
        }
        int statement = Math.max(Math.max(text.lastIndexOf(';', end), text.lastIndexOf('{', end)),
                text.lastIndexOf('}', end));
        Matcher value = VALUE.matcher(text).region(end, text.length());
        return value.lookingAt() && FINAL.matcher(text.substring(statement + 1, end)).find()
                ? value.group(1).strip() : null;
    }

    /**
     * Where the declarations of a variable, field, parameter or pattern variable of that name end ({@code Type name},
     * {@code instanceof Type name}), with one more for each lambda that has a parameter of that name.
     */
    public List<Integer> declarations(String name) {
        List<Integer> found = new ArrayList<>();
        Matcher m = DECLARATION.computeIfAbsent(name, n -> Pattern.compile(
                "(?<=[\\w$>\\]])\\s+" + Pattern.quote(n) + "(?![\\w$])(?!\\s*[(<\\[.\\w$])")).matcher(text);
        while (m.find()) {
            int word = m.start();
            while (word > 0 && Character.isJavaIdentifierPart(text.charAt(word - 1))) {
                word--;
            }
            if (!NOT_DECLARING.contains(text.substring(word, m.start()))) {
                found.add(m.end());
            }
        }
        // a parameter of a lambda: s -> ..., (a, s) -> ...
        m = LAMBDA_PARAMETER.computeIfAbsent(name, n -> Pattern.compile("(?<![\\w$.])" + Pattern.quote(n)
                                                                        + "\\s*->|\\([^()]*(?<![\\w$.])" + Pattern.quote(n)
                                                                        + "\\s*\\)\\s*->"))
                .matcher(text);
        while (m.find()) {
            found.add(-1);
        }
        return found;
    }

    /** Whether the name is the logger of RouteBuilder, which the source does not declare. */
    public boolean builderField(String name) {
        return "log".equals(name) && declarations(name).isEmpty();
    }

    /** Whether the name is a {@code final} field or local of a literal. */
    public boolean constant(String name) {
        String value = finalValue(name);
        return value != null && LITERAL.matcher(value).matches();
    }

    /**
     * Whether calling a method on the variable or field runs only the making of an object: it is a {@code final} lambda
     * of the source ({@link #finalValue}) of at most one parameter, whose body is a lambda ({@code () -> e -> ...}) or
     * {@code new X(...)} of literals and the parameter ({@code n -> new X(n, "a")}).
     */
    public boolean makesObject(String name) {
        return makesObject(name, true);
    }

    /** As {@link #makesObject(String)}, with a body that is a lambda only when {@code lambda}. */
    public boolean makesObject(String name, boolean lambda) {
        String value = finalValue(name);
        Matcher m = value != null ? MAKES_OBJECT.matcher(value) : null;
        if (m == null || !m.matches()) {
            return false;
        }
        if (m.group(2) != null) {
            return lambda;
        }
        String parameter = m.group(1);
        return !subclasses.contains(m.group(3).substring(m.group(3).lastIndexOf('.') + 1))
                && Arrays.stream(m.group(4).split(",")).map(String::strip)
                        .allMatch(a -> a.isEmpty() || a.equals(parameter) || LITERAL.matcher(a).matches());
    }

    /**
     * Whether {@code new X(...)}, with the class ending at {@code end} in the text, makes no class of the source that
     * extends another, and no anonymous class but of an interface that verify loads from Java or Camel, or an empty one
     * of a class it loads: a superclass, as its constructor runs, may call a method that the class overrides.
     */
    public boolean plainNew(String type, String text, int end) {
        String name = type.replaceAll("\\s|<[^<>]*>", "");
        if (subclasses.contains(name.substring(name.lastIndexOf('.') + 1))) {
            return false;
        }
        Matcher arguments = NEW_ARGUMENTS.matcher(text).region(end, text.length());
        int close = arguments.lookingAt() ? closing(text, arguments.end() - 1, '(', ')') : -1;
        Matcher body = close < 0 ? null : ANONYMOUS_BODY.matcher(text).region(close + 1, text.length());
        if (body == null || !body.lookingAt()) {
            return true;
        }
        String resolved = name.contains(".") ? name : imports.getOrDefault(name, "java.lang." + name);
        return loadsInterface(name) || body.group(1) != null && loads(resolved);
    }

    /** Whether the arguments of a call are literals only. */
    public boolean literals(String arguments) {
        return Arrays.stream(arguments.split(",")).map(String::strip)
                .allMatch(a -> a.isEmpty() || LITERAL.matcher(a).matches());
    }

    /**
     * Whether a chain of names starts with a class: a class or a static method of it ({@code Factory.create},
     * {@code java.util.UUID.randomUUID}), or a constant of a class that verify loads from Java or Camel
     * ({@code TimeUnit.SECONDS.toMillis}). A name the source imports with {@code import static} is not a class, and
     * with {@code import static ...*} only a class imported by name, declared or of {@code java.lang} is one.
     */
    public boolean ofClass(String[] chain) {
        int type = 0;
        while (type < chain.length && !Character.isUpperCase(chain[type].charAt(0))) {
            type++;
        }
        if (type == chain.length || type == 0 && (staticImports.contains(chain[0])
                || !declarations(chain[0]).isEmpty()
                || staticWildcard && !imports.containsKey(chain[0]) && !classes.contains(chain[0])
                        && !loads("java.lang." + chain[0]))) {
            return false;
        }
        String name = type > 0
                ? String.join(".", Arrays.copyOf(chain, type + 1))
                : imports.getOrDefault(chain[0], "java.lang." + chain[0]);
        for (int i = type + 1; i < chain.length; i++) {
            if (!Character.isUpperCase(chain[i].charAt(0)) || chain[i].chars().noneMatch(Character::isLowerCase)) {
                // a member of the class that is not a class: a constant
                return loads(name);
            }
            name += "$" + chain[i];
        }
        return true;
    }

    /**
     * The classes that an object makes ({@code new X(...)}) or calls a static method of ({@code X.create(...)}), as the
     * source names them, that verify does not load from Java or Camel and the source does not declare; also in the
     * value of a lambda of the source that the object calls ({@code s.get()}, {@code bean(s)}).
     */
    public Set<String> unreadClasses(String object) {
        String text = STRING.matcher(object).replaceAll("\"\"");
        Matcher used = USED_NAME.matcher(text);
        StringBuilder values = new StringBuilder(text);
        while (used.find()) {
            if (makesObject(used.group(1))) {
                values.append(' ').append(finalValue(used.group(1)));
            }
        }
        Set<String> names = new LinkedHashSet<>();
        Matcher m = CLASS_USE.matcher(values);
        while (m.find()) {
            String name = (m.group(1) != null ? m.group(1) : m.group(2)).replaceAll("\\s", "");
            String simple = name.substring(name.lastIndexOf('.') + 1);
            if (!classes.contains(simple)
                    && !loads(name.contains(".") ? name : imports.getOrDefault(name, "java.lang." + name))) {
                names.add(name);
            }
        }
        return names;
    }

    /** Whether a type, as the source names it, is an interface that verify loads from Java or Camel. */
    public boolean loadsInterface(String type) {
        String name = type.contains(".") ? type : imports.getOrDefault(type, "java.lang." + type);
        return loads(name) && load(name).isInterface();
    }

    private boolean loads(String name) {
        return (name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("org.apache.camel."))
                && load(name) != null;
    }

    private Class<?> load(String name) {
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }

    /** The patterns of a name in {@link #declarations}, by the name. */
    private static final Map<String, Pattern> DECLARATION = new ConcurrentHashMap<>();
    private static final Map<String, Pattern> LAMBDA_PARAMETER = new ConcurrentHashMap<>();
    /** A name, or this.name, as group 1. */
    private static final Pattern USED_NAME = Pattern.compile("(?<![\\w$.])(?:this\\s*\\.\\s*)?([a-zA-Z_$][\\w$]*)");
    private static final Pattern IMPORT = Pattern.compile("\\bimport\\s+(static\\s+)?([\\w$.]+(?:\\.\\*)?)\\s*;");
    private static final Pattern TYPE_WORD_NAME
            = Pattern.compile("\\b(?:class|interface|enum|record)\\s+([\\w$]+)");
    private static final Pattern FINAL = Pattern.compile("\\bfinal\\b");
    /** A class of the source that extends another, as group 1. */
    private static final Pattern SUBCLASS = Pattern.compile("\\bclass\\s+([\\w$]+)[^{;]*?\\bextends\\b");
    /** {@code new X} with X as group 1, or a static call {@code X.m(} with X as group 2. */
    private static final Pattern CLASS_USE = Pattern.compile(
            "\\bnew\\s+([\\w$.]+)|(?<![\\w$.])((?:[a-z][\\w$]*\\s*\\.\\s*)*[A-Z][\\w$]*)\\s*\\.\\s*[a-zA-Z_$][\\w$]*\\s*\\(");
    /** The body of an anonymous class, with group 1 when it is empty. */
    private static final Pattern ANONYMOUS_BODY = Pattern.compile("\\s*\\{(\\s*})?");
    /** The type arguments of a new and its opening parenthesis. */
    private static final Pattern NEW_ARGUMENTS = Pattern.compile("\\s*(?:<[^(){}]*>)?\\s*\\(");
    private static final Pattern VALUE = Pattern.compile("\\s*=(?!=)([^;]*);");
    /** The words before a name that do not declare it. */
    private static final Set<String> NOT_DECLARING = Set.of(
            "return", "new", "throw", "else", "case", "yield", "assert", "import", "package", "extends",
            "implements", "class", "interface", "enum", "record", "instanceof", "throws");
    /**
     * A lambda of at most one parameter (group 1) whose body is a lambda (group 2) or new X(arguments, group 3).
     */
    private static final Pattern MAKES_OBJECT = Pattern.compile(
            "(?:\\(\\s*\\)|\\(?\\s*(?:[\\w$.<>\\[\\]]+\\s+)?([a-zA-Z_$][\\w$]*)\\s*\\)?)\\s*->\\s*(?:"
                                                                + "(\\(?[\\w$\\s,]*\\)?\\s*->.*)"
                                                                + "|new\\s+([\\w$.]+)\\s*(?:<[^<>(){}]*>)?"
                                                                + "\\s*\\(([^(){}]*)\\))",
            Pattern.DOTALL);

    /**
     * The first write on System in a Java source, or null: {@code System.setProperty}, {@code setProperties},
     * {@code clearProperty} or {@code getProperties} (also of {@code java.lang.System}, and with {@code ::}), and an
     * {@code import static} of one of these or of all of System. The source is read as tokens, without comments and
     * literals. The authors of the routes are trusted: a write that hides itself (reflection, an MBean, a unicode
     * escape) is not looked for.
     */
    public static String systemPropertyWrite(String source) {
        List<String> tokens = tokens(source);
        for (int i = 0; i + 2 < tokens.size(); i++) {
            if ("System".equals(tokens.get(i)) && (".".equals(tokens.get(i + 1)) || "::".equals(tokens.get(i + 1)))
                    && SYSTEM_WRITES.contains(tokens.get(i + 2))) {
                boolean imported = false;
                for (int j = i - 1; j >= 0 && !";".equals(tokens.get(j)) && !imported; j--) {
                    imported = "import".equals(tokens.get(j));
                }
                return (imported ? "import static " : "") + "System" + tokens.get(i + 1) + tokens.get(i + 2);
            }
        }
        return null;
    }

    /** The methods of System that change the system properties, or give them to change. */
    private static final Set<String> SYSTEM_WRITES = Set.of(
            "setProperty", "setProperties", "clearProperty", "getProperties", "*");

    /**
     * The tokens of a Java source: names, numbers, {@code ::} and single characters other than blanks; comments,
     * strings, text blocks and chars are left out.
     */
    public static List<String> tokens(String source) {
        String text = source;
        List<String> tokens = new ArrayList<>();
        int i = 0;
        int n = text.length();
        while (i < n) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (text.startsWith("//", i)) {
                int end = text.indexOf('\n', i);
                i = end < 0 ? n : end + 1;
            } else if (text.startsWith("/*", i)) {
                int end = text.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 2;
            } else if (text.startsWith("\"\"\"", i)) {
                int j = i + 3;
                while (j < n && !text.startsWith("\"\"\"", j)) {
                    j += text.charAt(j) == '\\' ? 2 : 1;
                }
                i = Math.min(n, j + 3);
            } else if (c == '"' || c == '\'') {
                int j = i + 1;
                while (j < n && text.charAt(j) != c && text.charAt(j) != '\n') {
                    j += text.charAt(j) == '\\' ? 2 : 1;
                }
                i = Math.min(n, j + 1);
            } else if (Character.isJavaIdentifierStart(c) || Character.isDigit(c)) {
                int j = i + 1;
                while (j < n && Character.isJavaIdentifierPart(text.charAt(j))) {
                    j++;
                }
                tokens.add(text.substring(i, j));
                i = j;
            } else if (text.startsWith("::", i)) {
                tokens.add("::");
                i += 2;
            } else {
                tokens.add(String.valueOf(c));
                i++;
            }
        }
        return tokens;
    }

    /** The names of the methods a Java source declares: {@code String helper() {}}. */
    public static Set<String> declaredMethods(String content) {
        String code = STRING.matcher(COMMENT.matcher(content).replaceAll(" ")).replaceAll("\"\"");
        Set<String> names = new HashSet<>();
        Matcher m = BUILDER_CODE.matcher(code);
        while (m.find()) {
            String name = m.group(1);
            if (name == null || KEYWORDS.contains(name) || NOT_TYPES.contains(name)) {
                continue;
            }
            int close = closing(code, m.end() - 1, '(', ')');
            int next = skipThrows(code, close + 1);
            if (close > 0 && next < code.length() && code.charAt(next) == '{' && declared(code, m.start())) {
                names.add(name);
            }
        }
        return names;
    }

    /** The text with its strings and characters as {@code ""} and its comments as blanks. */
    public static String blank(String content) {
        return TEXT_OR_COMMENT.matcher(content).replaceAll(m -> m.group().startsWith("/") ? " " : "\"\"");
    }

    private static final Pattern TEXT_OR_COMMENT = Pattern.compile(
            "\"\"\"[\\s\\S]*?\"\"\"|\"(\\\\.|[^\"\\\\\\n])*\"|'(\\\\.|[^'\\\\])*'|//[^\\n]*|/\\*[\\s\\S]*?\\*/");

    /** The position of the bracket that closes the one at {@code open}; -1 when there is none. */
    public static int closing(String code, int open, char left, char right) {
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == left) {
                depth++;
            } else if (c == right && --depth == 0) {
                return i;
            }
        }
        return -1;
    }

    /** The position after the blanks and the throws clause at {@code at}. */
    public static int skipThrows(String code, int at) {
        Matcher m = THROWS.matcher(code);
        return at >= 0 && m.find(at) && m.start() == at ? m.end() : Math.max(at, 0);
    }

    private static final Pattern THROWS = Pattern.compile("\\s*(throws\\s+[\\w.$]+(\\s*,\\s*[\\w.$]+)*\\s*)?");

    /** Whether the name at {@code at} follows a type, as the name of a method being declared does. */
    public static boolean declared(String code, int at) {
        int i = at - 1;
        while (i >= 0 && Character.isWhitespace(code.charAt(i))) {
            i--;
        }
        if (i < 0 || !(Character.isJavaIdentifierPart(code.charAt(i)) || code.charAt(i) == '>'
                || code.charAt(i) == ']')) {
            return false;
        }
        // not new Foo() { }: the word before is a type, not new or return
        int end = i + 1;
        while (i >= 0 && Character.isJavaIdentifierPart(code.charAt(i))) {
            i--;
        }
        return !NOT_TYPES.contains(code.substring(i + 1, end));
    }

    /**
     * A call of a method of the builder ({@code helper(}, not {@code new X(} or {@code Factory.create(}), as group 1,
     * or this.
     */
    public static final Pattern BUILDER_CODE = Pattern.compile(
            "(?<![\\w$.])(?<!new\\s{1,20})([a-zA-Z_$][\\w$]*)\\s*\\(|\\bthis\\b|\\bsuper\\b");

    /** The text with each string and character as {@code ""}. */
    public static String blankStrings(String text) {
        return STRING.matcher(text).replaceAll("\"\"");
    }

    private static final Pattern STRING = Pattern.compile("\"(\\\\.|[^\"\\\\])*\"|'(\\\\.|[^'\\\\])*'");

    /** The keywords that a parenthesis follows, which are not calls. */
    public static final Set<String> KEYWORDS = Set.of(
            "if", "for", "while", "switch", "catch", "synchronized", "return", "throw", "try", "assert");
    /** The words before a name that is called, not declared. */
    public static final Set<String> NOT_TYPES = Set.of("new", "return", "throw", "else", "case", "yield");
    private static final Pattern COMMENT = Pattern.compile("//[^\\n]*|/\\*.*?\\*/", Pattern.DOTALL);
    /** A literal: a string (its content blanked), a character, a number, a boolean or null. */
    public static final Pattern LITERAL = Pattern.compile(
            "\"[^\"\\n]*\"|'(\\\\.|[^'\\\\])*'|[-+]?\\.?\\d[\\w.]*|true|false|null");

}
