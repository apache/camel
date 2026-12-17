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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the beans that the route files declare, with their class, without compiling or loading anything.
 * <p>
 * In a Java source, a bean is a method or a field with one of these annotations. A bean gets each name it is bound with
 * by {@code camel run} (the annotation dependency injection of camel-kamelet-main), by Quarkus (CDI) or by Spring, as a
 * route may refer to any of them:
 * <ul>
 * <li>{@code @BindToRegistry} of Camel, on a method or a field: named by its value, else by the name of the method or
 * field, as Camel binds it;</li>
 * <li>{@code @Produces}, {@code @Named} or {@code @Inject} on a method that returns a value: {@code camel run} binds it
 * by the value of {@code @Named}, else by the name of the method ({@code getKeys}); with {@code @Produces} and
 * {@code @Named} without a value, CDI names it by the property name of a getter ({@code keys}), so it gets both
 * names;</li>
 * <li>{@code @Produces} with {@code @Named} on a field: named by the value of {@code @Named}, else by the name of the
 * field, as CDI names it ({@code camel run} does not bind a field);</li>
 * <li>{@code @Bean} of Spring, on a method: named by its {@code name} or {@code value} (each of them, when there are
 * several; {@code camel run} binds the first), else by the name of the method.</li>
 * </ul>
 * The class of the bean is read from the source only for these exact shapes: a method whose body is
 * {@code return new X(...);}, or the declaration {@code T x = new X(...);} then only calls {@code x.setY(...);} that do
 * not assign {@code x} then {@code return x;}, and a field whose initializer is {@code new X(...)}. In each of them,
 * {@code new X(...)} may also be a call of a static factory that always returns an instance of its class, from a short
 * list (such as {@code MemoryIdempotentRepository.memoryIdempotentRepository(200)} or
 * {@code FileIdempotentRepository.fileIdempotentRepository(file)}), written with its class or by a static import. Any
 * other body (branches, loops, a switch, a lambda, an anonymous class, a builder, a call on the new object, an
 * assignment of a field) gives the declared type. An array type stays an array. A name given by a constant, not a
 * string, is not known, and that bean is skipped.
 * <p>
 * The reader is a small scanner of its own: it skips comments, strings and text blocks, and looks only at annotated
 * members, so the rest of the source may be anything the compiler takes. The route methods are read by
 * {@code LwJavaParser} through {@code RouteModel}, which does not read these members.
 * <p>
 * An XML DSL source declares a bean with a {@code bean} element and its {@code type}, which {@code RouteModel} keeps;
 * {@link #xmlBean(String, String)} turns one into a {@link DeclaredBean}.
 */
public final class BeanReader {

    private static final Set<String> MODIFIERS = Set.of(
            "public", "protected", "private", "static", "final", "abstract", "synchronized", "native", "transient",
            "volatile", "strictfp", "default", "sealed");
    private static final Set<String> TYPE_KEYWORDS = Set.of("class", "interface", "enum", "record");
    /** The words a call may follow, which a method declaration does not. */
    private static final Set<String> STATEMENT_WORDS = Set.of(
            "return", "new", "throw", "yield", "case", "else", "assert", "do", "await");
    /**
     * The static factory methods of the repository classes that always return an instance of the class that declares
     * them, by that class.
     */
    private static final Map<String, Set<String>> FACTORIES = Map.of(
            "org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository",
            Set.of("memoryIdempotentRepository", "memoryIdempotentRepositoryFifo"),
            "org.apache.camel.support.processor.idempotent.FileIdempotentRepository",
            Set.of("fileIdempotentRepository"),
            "org.apache.camel.processor.idempotent.jpa.JpaMessageIdRepository", Set.of("jpaMessageIdRepository"),
            "org.apache.camel.component.redis.processor.idempotent.SpringRedisIdempotentRepository",
            Set.of("redisIdempotentRepository"),
            "org.apache.camel.support.KeyValueIdempotentRepository", Set.of("keyValueIdempotentRepository"),
            "org.apache.camel.support.KeyValueAggregationRepository", Set.of("keyValueAggregationRepository"));

    private static final Pattern NEW_CALL = Pattern.compile("^new\\s+([\\w.$]+)\\s*(?:<[^()]*>)?\\s*\\(");
    private static final Pattern FACTORY_CALL = Pattern.compile("^(?:([\\w.$]+)\\.)?(\\w+)\\s*\\(");

    private BeanReader() {
    }

    /** Whether the parenthesis at {@code open} closes at the end of the text, so the call is the whole expression. */
    private static boolean wholeCall(String text, int open) {
        int depth = 0;
        char quote = 0;
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == '\\') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '(') {
                depth++;
            } else if (c == ')' && --depth == 0) {
                return text.substring(i + 1).isBlank();
            }
        }
        return false;
    }

    /**
     * The beans a Java source declares, in source order.
     */
    public static List<DeclaredBean> readJava(String source) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        return readJavaBeans(source).stream().map(JavaBean::bean).toList();
    }

    /**
     * The beans a Java source declares, in source order, as {@link #readJava(String)} reads them, but each with the
     * type its declaration gives (the return type of the method, the type of the field), not the class it is found to
     * create: an object of any class of that type may be bound, such as a lambda for an interface.
     */
    public static List<DeclaredBean> readJavaDeclared(String source) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        return readJavaBeans(source).stream()
                .map(b -> new DeclaredBean(b.bean().name(), b.declared(), b.bean().source())).toList();
    }

    /**
     * The beans a Java source declares, in source order, as {@link #readJava(String)} reads them, but each with the
     * class it is found to create only, and a null type when the declaration does not show it (a lambda, a builder, any
     * body but the shapes that {@link #readJava(String)} reads), rather than the declared type.
     */
    public static List<DeclaredBean> readJavaCreated(String source) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        return readJavaBeans(source).stream()
                .map(b -> new DeclaredBean(b.bean().name(), b.created(), b.bean().source())).toList();
    }

    /**
     * The class of an expression that creates an object, as a route passes it to a step: {@code new X(...)}, or a call
     * of a known static factory that always returns an instance of its class ({@code X.factory(...)}, or
     * {@code factory(...)} by a static import), with the class as the source writes it (with its package or not), or
     * the full name of the class of the factory. Null for anything else, such as a variable, an anonymous class
     * ({@code new X() { ... }}) or a call on the new object ({@code new X().y()}).
     */
    public static String classOf(String expression) {
        if (expression == null) {
            return null;
        }
        String text = expression.strip();
        Matcher m = NEW_CALL.matcher(text);
        if (m.find()) {
            // new X(...) { ... } is an anonymous subclass of X, and new X(...).y() what y returns: not an X
            return wholeCall(text, m.end() - 1) ? m.group(1) : null;
        }
        m = FACTORY_CALL.matcher(text);
        if (m.find() && wholeCall(text, m.end() - 1)) {
            String type = m.group(1);
            String method = m.group(2);
            for (Map.Entry<String, Set<String>> f : FACTORIES.entrySet()) {
                boolean sameClass = type == null || f.getKey().equals(type)
                        || type.indexOf('.') < 0 && f.getKey().endsWith("." + type);
                if (sameClass && f.getValue().contains(method)) {
                    return f.getKey();
                }
            }
        }
        return null;
    }

    /**
     * A bean of the XML DSL, from its {@code bean} element: its name and its {@code type} as the source writes it, a
     * class name that may start with {@code #class:} or {@code #type:} and end with the arguments of a constructor.
     *
     * @param type the type, or null for a bean made by a script or a builder without a type
     */
    public static DeclaredBean xmlBean(String name, String type) {
        return new DeclaredBean(name, className(type), "its bean element");
    }

    /**
     * The class of a type as the XML DSL or an option writes it ({@code #class:a.b.C(1)}, {@code #type:a.b.C},
     * {@code a.b.C}), or null when there is none.
     */
    static String className(String type) {
        if (type == null) {
            return null;
        }
        String name = type.strip();
        if (name.startsWith("#class:")) {
            name = name.substring("#class:".length());
        } else if (name.startsWith("#type:")) {
            name = name.substring("#type:".length());
        }
        int args = name.indexOf('(');
        if (args >= 0) {
            name = name.substring(0, args);
        }
        name = name.strip();
        return name.isEmpty() ? null : name;
    }

    /**
     * What the declaration of a bean runs as Camel binds it, read by {@link #readJavaCode(String)}.
     *
     * @param name         the name the bean is bound with
     * @param init         what Camel runs of the bean as it binds or stops it, as "has an initMethod (init) that Camel
     *                     runs as it binds it", or null
     * @param context      what gives the CamelContext to the code of the declaration (a parameter of the method, a call
     *                     in its body or in the initializer of the field), as written, or null
     * @param parameters   the parameters of the method that makes the bean, as written, or null when it has none or the
     *                     bean is a field: Camel fills them from the registry, and a parameter of a type that the
     *                     CamelContext has, such as {@code Object}, with the CamelContext
     * @param typeVariable the first parameter of the method whose type is a type variable, of the method or of a class
     *                     of the source, as written, or null: its erasure may be {@code Object}
     */
    public record Code(String name, String init, String context, String parameters, String typeVariable) {
    }

    /**
     * What the declarations of the beans of a Java source run as Camel binds them, in the order of
     * {@link #readJava(String)}: the init and destroy methods and the post processing that their annotations ask for,
     * and what gives the code of the declaration the CamelContext.
     */
    public static List<Code> readJavaCode(String source) {
        return readJavaBeans(source).stream().map(JavaBean::code).toList();
    }

    /** The annotations that make Camel or the runtime inject a field, a method or a constructor. */
    private static final List<String> INJECTIONS = List.of("Inject", "Autowired", "Resource", "BeanInject");

    /**
     * A member of a Java source that Camel or the runtime injects.
     *
     * @param annotation the annotation that injects it, as written, such as {@code @Autowired(required=false)}
     * @param type       the type of the field or the parameter, as written, with its type arguments, such as
     *                   {@code Optional<CamelContext>}, which Spring and Quarkus resolve
     * @param text       the type and the name of the field or the parameter
     * @param variable   whether the type is a type variable of the method or of a class of the source
     */
    public record Injection(String annotation, String type, String text, boolean variable) {
    }

    /**
     * What Camel or the runtime injects into the members of a Java source, in source order: the fields, and the
     * parameters of the methods and constructors, with {@code @Inject}, {@code @Autowired}, {@code @Resource} or
     * {@code @BeanInject}, with or without arguments, by their simple or qualified name.
     */
    public static List<Injection> readJavaInjections(String source) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        Scan scan = new Scan(tokenize(source));
        scan.beans();
        return scan.injections;
    }

    /**
     * A bean of a Java source, as one scan reads it.
     *
     * @param bean     the bean as {@link #readJava(String)} reads it: the class it is found to create, else its
     *                 declared type
     * @param created  the class it is found to create, or null, as {@link #readJavaCreated(String)} reads it
     * @param declared the type its declaration gives, as {@link #readJavaDeclared(String)} reads it
     * @param code     what its declaration runs, as {@link #readJavaCode(String)} reads it
     */
    public record JavaBean(DeclaredBean bean, String created, String declared, Code code) {
    }

    /**
     * The beans a Java source declares, in source order, each with all that {@link #readJava(String)},
     * {@link #readJavaCreated(String)}, {@link #readJavaDeclared(String)} and {@link #readJavaCode(String)} read of it.
     */
    public static List<JavaBean> readJavaBeans(String source) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        return new Scan(tokenize(source)).beans();
    }

    /** What an init method, a destroy method or the post processing of a bean is, as "has an initMethod (init)". */
    public static String init(String initMethod, String destroyMethod, boolean postProcess) {
        List<String> runs = new ArrayList<>();
        if (initMethod != null && !initMethod.isBlank()) {
            runs.add("has an initMethod (" + initMethod + ") that Camel runs as it binds it");
        }
        if (destroyMethod != null && !destroyMethod.isBlank()) {
            runs.add("has a destroyMethod (" + destroyMethod + ") that Camel runs as it stops");
        }
        if (postProcess) {
            runs.add("has beanPostProcess, so Camel runs the annotations of its class, such as @BeanInject or"
                     + " @Consume, as it binds it");
        }
        return runs.isEmpty() ? null : String.join(", ", runs);
    }

    private enum Kind {
        IDENT,
        STRING,
        SYMBOL,
        OTHER
    }

    private record Token(Kind kind, String text) {

        boolean is(String symbol) {
            return kind == Kind.SYMBOL && text.equals(symbol);
        }

        boolean isWord(String word) {
            return kind == Kind.IDENT && text.equals(word);
        }
    }

    /**
     * The tokens of a Java source: identifiers and keywords, strings (with their text as written between the quotes),
     * one character symbols, and the rest (numbers, characters). Comments and white space are dropped.
     */
    private static List<Token> tokenize(String s) {
        List<Token> tokens = new ArrayList<>();
        int n = s.length();
        int i = 0;
        while (i < n) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (s.startsWith("//", i)) {
                int end = s.indexOf('\n', i);
                i = end < 0 ? n : end + 1;
            } else if (s.startsWith("/*", i)) {
                int end = s.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 2;
            } else if (s.startsWith("\"\"\"", i)) {
                int j = i + 3;
                while (j < n && !s.startsWith("\"\"\"", j)) {
                    j += s.charAt(j) == '\\' ? 2 : 1;
                }
                tokens.add(new Token(Kind.STRING, s.substring(i + 3, Math.min(j, n))));
                i = Math.min(j + 3, n);
            } else if (c == '"' || c == '\'') {
                int j = i + 1;
                while (j < n && s.charAt(j) != c && s.charAt(j) != '\n') {
                    j += s.charAt(j) == '\\' ? 2 : 1;
                }
                String text = s.substring(i + 1, Math.min(j, n));
                tokens.add(new Token(c == '"' ? Kind.STRING : Kind.OTHER, text));
                i = Math.min(j + 1, n);
            } else if (Character.isJavaIdentifierStart(c)) {
                int j = i + 1;
                while (j < n && Character.isJavaIdentifierPart(s.charAt(j))) {
                    j++;
                }
                tokens.add(new Token(Kind.IDENT, s.substring(i, j)));
                i = j;
            } else if (Character.isDigit(c)) {
                int j = i + 1;
                while (j < n && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '.' || s.charAt(j) == '_')) {
                    j++;
                }
                tokens.add(new Token(Kind.OTHER, s.substring(i, j)));
                i = j;
            } else {
                tokens.add(new Token(Kind.SYMBOL, String.valueOf(c)));
                i++;
            }
        }
        return tokens;
    }

    /**
     * An annotation as written: its name without the package, its qualified name as written, and the tokens between its
     * parentheses (null without parentheses).
     */
    private record Annotation(String name, String written, List<Token> args) {
    }

    /**
     * The values of the attributes of an annotation that are given as strings: an empty list when none of the
     * attributes is given, or null when one is given by something other than strings (a constant).
     */
    private static List<String> strings(Annotation a, String... attributes) {
        if (a.args() == null || a.args().isEmpty()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (List<Token> part : split(a.args())) {
            String attribute = "value";
            List<Token> value = part;
            if (part.size() >= 2 && part.get(0).kind() == Kind.IDENT && part.get(1).is("=")) {
                attribute = part.get(0).text();
                value = part.subList(2, part.size());
            }
            if (!List.of(attributes).contains(attribute)) {
                continue;
            }
            for (Token t : value) {
                if (t.kind() == Kind.STRING) {
                    if (!t.text().isBlank()) {
                        values.add(t.text());
                    }
                } else if (!t.is("{") && !t.is("}") && !t.is(",")) {
                    return null;
                }
            }
        }
        return values;
    }

    /** The tokens split at the commas that are not inside brackets. */
    private static List<List<Token>> split(List<Token> tokens) {
        List<List<Token>> parts = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.is("(") || t.is("{") || t.is("[")) {
                depth++;
            } else if (t.is(")") || t.is("}") || t.is("]")) {
                depth--;
            } else if (t.is(",") && depth == 0) {
                parts.add(tokens.subList(start, i));
                start = i + 1;
            }
        }
        parts.add(tokens.subList(start, tokens.size()));
        return parts;
    }

    /** One pass over the tokens of a source. */
    private static final class Scan {

        private final List<Token> tokens;
        private final Map<String, String> imports = new HashMap<>();
        /** The class of each method a single static import names, by the name of the method. */
        private final Map<String, String> staticImports = new HashMap<>();
        private final List<String> wildcards = new ArrayList<>();
        private final List<JavaBean> beans = new ArrayList<>();
        private final List<Injection> injections = new ArrayList<>();
        private String packageName = "";
        /** The tokens of the member being declared: the parameters and the body of a method, or a field initializer. */
        private List<Token> memberCode = List.of();
        /** The parameters of the method being declared, or empty. */
        private List<Token> memberParameters = List.of();
        /** The type variables of the classes of the source, and of the method being declared. */
        private final Set<String> classTypeVariables = new HashSet<>();
        private final Set<String> methodTypeVariables = new HashSet<>();

        Scan(List<Token> tokens) {
            this.tokens = tokens;
        }

        private Token at(int i) {
            return i < tokens.size() ? tokens.get(i) : new Token(Kind.OTHER, "");
        }

        List<JavaBean> beans() {
            List<Annotation> pending = new ArrayList<>();
            int i = 0;
            while (i < tokens.size()) {
                Token t = tokens.get(i);
                if (t.isWord("package")) {
                    StringBuilder name = new StringBuilder();
                    for (i++; i < tokens.size() && !at(i).is(";"); i++) {
                        name.append(at(i).text());
                    }
                    packageName = name.toString();
                } else if (t.isWord("import")) {
                    i = importDeclaration(i + 1);
                } else if (t.is("@") && at(i + 1).kind() == Kind.IDENT && !at(i + 1).text().equals("interface")) {
                    i = annotation(i + 1, pending);
                } else if (t.kind() == Kind.IDENT && MODIFIERS.contains(t.text())) {
                    i++;
                } else if (t.kind() == Kind.IDENT && TYPE_KEYWORDS.contains(t.text())) {
                    // annotations of a type, not of a member: some make the runtime bind the class as a bean
                    if (!t.isWord("interface") && at(i + 1).kind() == Kind.IDENT) {
                        declareClass(pending, at(i + 1).text());
                    }
                    pending.clear();
                    if (at(i + 1).kind() == Kind.IDENT && at(i + 2).is("<")) {
                        // the type variables of a class, which a method of it may take a parameter of
                        typeVariables(i + 2, classTypeVariables);
                    }
                    i++;
                } else if (!pending.isEmpty() && (t.kind() == Kind.IDENT || t.is("<"))) {
                    i = member(i, List.copyOf(pending));
                    pending.clear();
                } else {
                    pending.clear();
                    i++;
                }
            }
            return beans;
        }

        private int importDeclaration(int i) {
            StringBuilder name = new StringBuilder();
            boolean isStatic = at(i).isWord("static");
            if (isStatic) {
                i++;
            }
            while (i < tokens.size() && !at(i).is(";")) {
                name.append(at(i).text());
                i++;
            }
            String qualified = name.toString();
            int dot = qualified.lastIndexOf('.');
            if (isStatic && !qualified.endsWith(".*") && dot > 0) {
                staticImports.put(qualified.substring(dot + 1), qualified.substring(0, dot));
            } else if (!isStatic && qualified.endsWith(".*")) {
                wildcards.add(qualified.substring(0, qualified.length() - 1));
            } else if (!isStatic) {
                imports.put(qualified.substring(dot + 1), qualified);
            }
            return i + 1;
        }

        private int annotation(int i, List<Annotation> pending) {
            StringBuilder written = new StringBuilder(at(i).text());
            i++;
            while (at(i).is(".") && at(i + 1).kind() == Kind.IDENT) {
                written.append('.').append(at(i + 1).text());
                i += 2;
            }
            List<Token> args = null;
            if (at(i).is("(")) {
                int close = matching(i, "(", ")");
                args = tokens.subList(i + 1, close);
                i = close + 1;
            }
            String name = written.substring(written.lastIndexOf(".") + 1);
            pending.add(new Annotation(name, written.toString(), args));
            return i;
        }

        /** The index of the symbol that closes the one at {@code i}, or the end of the tokens. */
        private int matching(int i, String open, String close) {
            return matching(tokens, i, open, close);
        }

        private static int matching(List<Token> list, int i, String open, String close) {
            int depth = 0;
            for (int j = i; j < list.size(); j++) {
                if (list.get(j).is(open)) {
                    depth++;
                } else if (list.get(j).is(close) && --depth == 0) {
                    return j;
                }
            }
            return list.size();
        }

        /** The index after a type: a qualified name with its type arguments and array brackets. */
        private int type(int i, StringBuilder type) {
            type.append(at(i).text());
            i++;
            while (at(i).is(".") && at(i + 1).kind() == Kind.IDENT) {
                type.append('.').append(at(i + 1).text());
                i += 2;
            }
            if (at(i).is("<")) {
                i = matching(i, "<", ">") + 1;
            }
            while (at(i).is("[") && at(i + 1).is("]")) {
                // an array of beans is not a bean of the element class
                type.append("[]");
                i += 2;
            }
            return i;
        }

        /**
         * Reads the member that starts at {@code i}, with its annotations, and returns where the scan goes on: at the
         * body of a method, so that what is in the body is scanned as well.
         */
        private int member(int i, List<Annotation> annotations) {
            methodTypeVariables.clear();
            if (at(i).is("<")) {
                // the type parameters of a generic method
                typeVariables(i, methodTypeVariables);
                i = matching(i, "<", ">") + 1;
            }
            if (at(i).kind() != Kind.IDENT) {
                return i;
            }
            StringBuilder declared = new StringBuilder();
            int typeStart = i;
            i = type(i, declared);
            // the type as written, with its type arguments, which an injector may resolve
            String written = written(tokens.subList(typeStart, i));
            if (at(i).is("(")) {
                // a constructor
                int close = matching(i, "(", ")");
                injections(annotations, tokens.subList(i + 1, close), null, null);
                return close + 1;
            }
            if (at(i).kind() != Kind.IDENT) {
                // not a declaration
                return i;
            }
            String memberName = at(i).text();
            i++;
            if (at(i).is("(")) {
                int params = i;
                i = matching(i, "(", ")") + 1;
                while (i < tokens.size() && !at(i).is("{") && !at(i).is(";")) {
                    i++;
                }
                List<Token> body = at(i).is("{") ? tokens.subList(i + 1, matching(i, "{", "}")) : List.of();
                int end = at(i).is("{") ? matching(i, "{", "}") : i;
                // the parameters, which Camel gives the method from the registry, and the body
                memberCode = tokens.subList(Math.min(params, end), end);
                memberParameters = tokens.subList(params + 1, Math.max(params + 1, matching(params, "(", ")")));
                injections(annotations, memberParameters, null, null);
                declare(annotations, true, memberName, declared.toString(), created(body, null));
                return i;
            } else if (at(i).is("=") || at(i).is(";") || at(i).is(",")) {
                int end = i;
                while (end < tokens.size() && !at(end).is(";")) {
                    end = at(end).is("{") ? matching(end, "{", "}") + 1
                            : at(end).is("(") ? matching(end, "(", ")") + 1 : end + 1;
                }
                memberCode = tokens.subList(i, Math.min(end, tokens.size()));
                memberParameters = List.of();
                // each declarator of the declaration, such as a and b of Object a, b, with its own initializer
                String name = memberName;
                int at = i;
                while (name != null) {
                    String type = at(at).is("=") ? newExpression(tokens, at + 1, ";", ",") : null;
                    injections(annotations, List.of(), written, name);
                    declare(annotations, false, name, declared.toString(), type);
                    while (at < end && !at(at).is(",")) {
                        at = at(at).is("{") ? matching(at, "{", "}") + 1
                                : at(at).is("(") ? matching(at, "(", ")") + 1
                                : at(at).is("<") ? Math.min(matching(at, "<", ">"), end - 1) + 1 : at + 1;
                    }
                    name = at < end && at(at + 1).kind() == Kind.IDENT ? at(at + 1).text() : null;
                    at += 2;
                }
            }
            return i;
        }

        /**
         * The class a method body creates when the body is exactly {@code return new X(...);}, or exactly the
         * declaration {@code T x = new X(...);}, then only statements {@code x.setY(...);} that do not assign
         * {@code x}, then {@code return x;}; else the declared type.
         */
        private String created(List<Token> body, String declared) {
            List<List<Token>> statements = statements(body);
            if (statements == null || statements.isEmpty()) {
                return declared;
            }
            List<Token> last = statements.get(statements.size() - 1);
            if (last.isEmpty() || !last.get(0).isWord("return")) {
                return declared;
            }
            if (statements.size() == 1) {
                String found = exactNew(last.subList(1, last.size()));
                return found != null ? found : declared;
            }
            // T x = new X(...); a declaration of a local variable, not an assignment
            List<Token> first = statements.get(0);
            int eq = first.indexOf(new Token(Kind.SYMBOL, "="));
            if (eq < 2 || first.get(eq - 1).kind() != Kind.IDENT || !isLocalType(first.subList(0, eq - 1))) {
                return declared;
            }
            String variable = first.get(eq - 1).text();
            String found = exactNew(first.subList(eq + 1, first.size()));
            // x.setY(...); only, and none that assigns x
            for (List<Token> call : statements.subList(1, statements.size() - 1)) {
                if (call.size() < 3 || !call.get(0).isWord(variable) || !call.get(1).is(".")
                        || call.get(2).kind() != Kind.IDENT || !call.get(2).text().startsWith("set")
                        || assigns(call, variable)) {
                    return declared;
                }
            }
            // return x;
            boolean returnsIt = last.size() == 2 && last.get(1).isWord(variable);
            return found != null && returnsIt ? found : declared;
        }

        /**
         * The statements of a body, split at the semicolons outside brackets; null when the body has anything else
         * after its last semicolon, such as a block of an {@code if} or a {@code switch}.
         */
        private static List<List<Token>> statements(List<Token> body) {
            List<List<Token>> statements = new ArrayList<>();
            int depth = 0;
            int start = 0;
            for (int i = 0; i < body.size(); i++) {
                Token t = body.get(i);
                if (t.is("(") || t.is("{") || t.is("[")) {
                    depth++;
                } else if (t.is(")") || t.is("}") || t.is("]")) {
                    depth--;
                } else if (t.is(";") && depth == 0) {
                    statements.add(body.subList(start, i));
                    start = i + 1;
                }
            }
            return start == body.size() ? statements : null;
        }

        /**
         * The class of an expression that is exactly {@code new X<...>(...)} or a call of a known static factory
         * {@code X.factory(...)}, or null.
         */
        private String exactNew(List<Token> expression) {
            if (expression.isEmpty() || !expression.get(expression.size() - 1).is(")")) {
                return null;
            }
            List<Token> terminated = new ArrayList<>(expression);
            terminated.add(new Token(Kind.SYMBOL, ";"));
            String found = newExpression(terminated, 0, ";");
            // the arguments of the new or of the factory close at the end of the expression, and nothing follows them
            int open = terminated.indexOf(new Token(Kind.SYMBOL, "("));
            return found != null && open >= 0 && matching(terminated, open, "(", ")") == expression.size() - 1
                    ? found : null;
        }

        /**
         * Whether the tokens are the type of a local variable: {@code var}, or a type name with its type arguments and
         * array brackets, after an optional {@code final}; not {@code this.}, a field of another object, or an
         * assignment.
         */
        private static boolean isLocalType(List<Token> tokens) {
            int i = 0;
            if (i < tokens.size() && tokens.get(i).isWord("final")) {
                i++;
            }
            if (i >= tokens.size() || tokens.get(i).kind() != Kind.IDENT || tokens.get(i).isWord("this")) {
                return false;
            }
            i++;
            while (i + 1 < tokens.size() && tokens.get(i).is(".") && tokens.get(i + 1).kind() == Kind.IDENT) {
                i += 2;
            }
            if (i < tokens.size() && tokens.get(i).is("<")) {
                i = matching(tokens, i, "<", ">") + 1;
            }
            while (i + 1 < tokens.size() && tokens.get(i).is("[") && tokens.get(i + 1).is("]")) {
                i += 2;
            }
            return i == tokens.size();
        }

        /** Whether a statement assigns {@code variable} ({@code x =}, not {@code x ==}). */
        private static boolean assigns(List<Token> statement, String variable) {
            for (int i = 0; i + 1 < statement.size(); i++) {
                if (statement.get(i).isWord(variable) && statement.get(i + 1).is("=")
                        && !(i + 2 < statement.size() && statement.get(i + 2).is("="))) {
                    return true;
                }
            }
            return false;
        }

        /**
         * The class of {@code new X<...>(...)}, or of a call of a known static factory {@code X.factory(...)} (or
         * {@code factory(...)} by a static import), at {@code i} when the expression ends there, with one of
         * {@code ends} right after its arguments; null otherwise (a call on the new object, an anonymous class, any
         * other call, anything else).
         */
        private String newExpression(List<Token> list, int i, String... ends) {
            if (i >= list.size() || list.get(i).kind() != Kind.IDENT) {
                return null;
            }
            boolean isNew = list.get(i).isWord("new");
            if (isNew && (i + 1 >= list.size() || list.get(i + 1).kind() != Kind.IDENT)) {
                return null;
            }
            int start = isNew ? i + 1 : i;
            String name = qualifiedName(list, start);
            int j = start + 2 * (int) name.chars().filter(c -> c == '.').count() + 1;
            if (isNew && j < list.size() && list.get(j).is("<")) {
                j = matching(list, j, "<", ">") + 1;
            }
            if (j >= list.size() || !list.get(j).is("(")) {
                return null;
            }
            if (!isNew) {
                name = factoryClass(name);
                if (name == null) {
                    return null;
                }
            }
            int close = matching(list, j, "(", ")");
            if (close + 1 < list.size() && List.of(ends).contains(list.get(close + 1).text())
                    && list.get(close + 1).kind() == Kind.SYMBOL) {
                return name;
            }
            return null;
        }

        /**
         * The class of a call {@code X.factory} or {@code factory} (by a static import) when it is one of the known
         * factories, else null. The class is as the source writes it, or as its static import names it.
         */
        private String factoryClass(String call) {
            int dot = call.lastIndexOf('.');
            String method = call.substring(dot + 1);
            // a method of that name declared in the source shadows the static import (JLS 15.12.1)
            String owner = dot < 0 ? (declaresMethod(method) ? null : staticImports.get(method)) : call.substring(0, dot);
            if (owner == null) {
                return null;
            }
            String resolved = resolve(owner);
            for (Map.Entry<String, Set<String>> factory : FACTORIES.entrySet()) {
                String className = factory.getKey();
                boolean sameClass = resolved.indexOf('.') >= 0
                        ? className.equals(resolved)
                        : className.substring(className.lastIndexOf('.') + 1).equals(resolved);
                if (sameClass && factory.getValue().contains(method)) {
                    return owner;
                }
            }
            return null;
        }

        /**
         * Whether the source declares a method of that name: the name, then {@code (}, after a type (a name that is not
         * a keyword of a statement, {@code >} or {@code ]}), not after {@code return}, {@code =}, {@code .}, {@code (}
         * or {@code ,}, as a call is.
         */
        private boolean declaresMethod(String name) {
            for (int i = 1; i + 1 < tokens.size(); i++) {
                Token previous = tokens.get(i - 1);
                boolean afterType = previous.kind() == Kind.IDENT && !STATEMENT_WORDS.contains(previous.text())
                        || previous.is(">") || previous.is("]");
                if (tokens.get(i).isWord(name) && tokens.get(i + 1).is("(") && afterType) {
                    return true;
                }
            }
            return false;
        }

        /** The qualified name that starts at {@code i}, as written. */
        private static String qualifiedName(List<Token> list, int i) {
            StringBuilder name = new StringBuilder(list.get(i).text());
            i++;
            while (i + 1 < list.size() && list.get(i).is(".") && list.get(i + 1).kind() == Kind.IDENT) {
                name.append('.').append(list.get(i + 1).text());
                i += 2;
            }
            return name.toString();
        }

        private String resolve(String type) {
            if (type.endsWith("[]")) {
                return resolve(type.substring(0, type.length() - 2)) + "[]";
            }
            return type.indexOf('.') >= 0 ? type : imports.getOrDefault(type, type);
        }

        /**
         * Adds the beans that a member declares, with its declared type and the class it is found to create, or null.
         */
        private void declare(
                List<Annotation> annotations, boolean method, String memberName, String declared, String found) {
            Annotation bind = find(annotations, "BindToRegistry");
            Annotation produces = find(annotations, "Produces");
            Annotation named = find(annotations, "Named");
            Annotation inject = find(annotations, "Inject");
            Annotation bean = find(annotations, "Bean");
            boolean cdiProduces = produces != null && isCdi(produces);
            // each rule that applies adds its names, as each of camel run, Quarkus and Spring binds the bean by its own
            Set<String> names = new LinkedHashSet<>();
            String source = null;
            if (bind != null && names(names, strings(bind, "value"), List.of(memberName))) {
                source = method ? "its @BindToRegistry method" : "its @BindToRegistry field";
            }
            if (method && (cdiProduces || named != null || inject != null) && !"void".equals(declared)) {
                // camel run: @Named, else the method; CDI: @Named, else the property of a getter
                List<String> defaults = cdiProduces && named != null
                        ? List.of(propertyName(memberName, declared), memberName) : List.of(memberName);
                if (names(names, named != null ? strings(named, "value") : List.of(), defaults) && source == null) {
                    source = cdiProduces
                            ? "its @Produces method" : named != null ? "its @Named method" : "its @Inject method";
                }
            }
            if (!method && cdiProduces && named != null && names(names, strings(named, "value"), List.of(memberName))
                    && source == null) {
                source = "its @Produces field";
            }
            if (method && bean != null && isSpringBean(bean)
                    && names(names, strings(bean, "value", "name"), List.of(memberName)) && source == null) {
                source = "its @Bean method";
            }
            String created = found == null ? null : resolve(found);
            String type = declared == null ? null : resolve(declared);
            String init = null;
            if (bind != null) {
                List<String> initMethod = strings(bind, "initMethod");
                List<String> destroyMethod = strings(bind, "destroyMethod");
                init = init(initMethod == null ? "?" : String.join(",", initMethod),
                        destroyMethod == null ? "?" : String.join(",", destroyMethod), isTrue(bind, "beanPostProcess"));
            } else if (bean != null && source != null && source.equals("its @Bean method")) {
                List<String> initMethod = strings(bean, "initMethod");
                List<String> destroyMethod = strings(bean, "destroyMethod");
                init = init(initMethod == null ? "?" : String.join(",", initMethod),
                        destroyMethod == null ? "?" : String.join(",", destroyMethod), false);
            }
            StringBuilder text = new StringBuilder();
            for (Token t : memberCode) {
                if (t.kind() != Kind.STRING) {
                    text.append(t.text()).append(' ');
                }
            }
            String context = RegistryBeans.context(text.toString());
            StringBuilder parameters = new StringBuilder();
            Token previous = null;
            for (Token t : memberParameters) {
                boolean joined = previous == null || previous.is(".") || previous.is("<") || previous.is("@")
                        || t.is(",") || t.is(".") || t.is("<") || t.is(">");
                parameters.append(joined ? "" : " ").append(t.text());
                previous = t;
            }
            String typeVariable = typeVariableParameter();
            for (String name : names) {
                Code what = new Code(name, init, context, parameters.isEmpty() ? null : parameters.toString(), typeVariable);
                beans.add(new JavaBean(
                        new DeclaredBean(name, created != null ? created : type, source), created, type, what));
            }
        }

        /**
         * Adds the names an annotation gives, else the default names; false when it names the bean by a constant, which
         * this reader does not resolve.
         */
        private static boolean names(Set<String> names, List<String> given, List<String> defaults) {
            if (given == null) {
                return false;
            }
            names.addAll(given.isEmpty() ? defaults : given);
            return true;
        }

        /** The qualified name of an annotation, by the source and its single type imports; null when not known. */
        private String qualified(Annotation a) {
            return a.written().indexOf('.') >= 0 ? a.written() : imports.get(a.written());
        }

        /**
         * Whether a {@code @Produces} is the one of CDI: the one of JAX-RS has a value, or is imported from a
         * {@code ws.rs} package, by its name or with a wildcard.
         */
        private boolean isCdi(Annotation produces) {
            if (produces.args() != null && !produces.args().isEmpty()) {
                return false;
            }
            String qualified = qualified(produces);
            if (qualified != null) {
                return !qualified.contains(".ws.rs.");
            }
            return wildcards.stream().noneMatch(w -> w.contains(".ws.rs."));
        }

        /** Whether a {@code @Bean} is the one of Spring, or one whose package the source does not say. */
        private boolean isSpringBean(Annotation bean) {
            String qualified = qualified(bean);
            return qualified == null || qualified.equals("org.springframework.context.annotation.Bean");
        }

        /** Whether an attribute of an annotation is given, and is not {@code false}. */
        private static boolean isTrue(Annotation a, String attribute) {
            if (a.args() == null) {
                return false;
            }
            for (List<Token> part : split(a.args())) {
                if (part.size() >= 3 && part.get(0).isWord(attribute) && part.get(1).is("=")) {
                    return !(part.size() == 3 && part.get(2).isWord("false"));
                }
            }
            return false;
        }

        /** Adds the names of the type parameters that start with the {@code <} at {@code i}. */
        private void typeVariables(int i, Set<String> names) {
            int close = matching(i, "<", ">");
            int depth = 0;
            for (int j = i; j < close; j++) {
                if (at(j).is("<")) {
                    depth++;
                } else if (at(j).is(">")) {
                    depth--;
                } else if (depth == 1 && at(j).kind() == Kind.IDENT && (at(j - 1).is("<") || at(j - 1).is(","))) {
                    names.add(at(j).text());
                }
            }
        }

        /**
         * The first parameter whose type is a type variable of the method or of a class of the source, as written, or
         * null: Camel gives such a parameter, whatever its bound, what its erasure takes, which may be the
         * CamelContext.
         */
        private String typeVariableParameter() {
            if (memberParameters.isEmpty()) {
                return null;
            }
            for (List<Token> part : split(memberParameters)) {
                int j = 0;
                while (j < part.size()) {
                    if (part.get(j).is("@")) {
                        j += 2;
                        while (j + 1 < part.size() && part.get(j).is(".")) {
                            j += 2;
                        }
                        if (j < part.size() && part.get(j).is("(")) {
                            j = matching(part, j, "(", ")") + 1;
                        }
                    } else if (part.get(j).isWord("final")) {
                        j++;
                    } else {
                        break;
                    }
                }
                if (j < part.size() && part.get(j).kind() == Kind.IDENT
                        && (methodTypeVariables.contains(part.get(j).text())
                                || classTypeVariables.contains(part.get(j).text()))
                        && (j + 1 >= part.size() || part.get(j + 1).kind() == Kind.IDENT)) {
                    StringBuilder text = new StringBuilder();
                    for (Token t : part.subList(j, part.size())) {
                        text.append(text.isEmpty() ? "" : " ").append(t.text());
                    }
                    return text.toString();
                }
            }
            return null;
        }

        /**
         * Adds the bean of a class that the runtime binds by an annotation of the class, with no
         * {@code @BindToRegistry}: camel run binds a Spring {@code @Component} or {@code @Service}, and a CDI
         * {@code @ApplicationScoped} or {@code @Singleton} class (by its {@code @Named}), and post-processes it. Its
         * name is the one the annotation gives, else the full name of the class, which the loader of a Java source
         * gives the runtime; a CDI {@code @Named} without a value gives the class name with a lower case first letter.
         */
        private void declareClass(List<Annotation> annotations, String className) {
            String source = null;
            List<String> given = null;
            for (String kind : List.of("Component", "Service")) {
                Annotation a = find(annotations, kind);
                if (a != null && source == null) {
                    source = "its @" + kind + " class";
                    given = strings(a, "value");
                }
            }
            boolean decapitalized = false;
            for (String kind : List.of("ApplicationScoped", "Singleton")) {
                if (find(annotations, kind) != null && source == null) {
                    source = "its @" + kind + " class";
                    Annotation named = find(annotations, "Named");
                    given = named == null ? List.of() : strings(named, "value");
                    decapitalized = named != null;
                }
            }
            if (source == null) {
                return;
            }
            String name;
            if (given != null && !given.isEmpty()) {
                name = given.get(0);
            } else if (decapitalized) {
                name = Character.toLowerCase(className.charAt(0)) + className.substring(1);
            } else {
                name = packageName.isEmpty() ? className : packageName + "." + className;
            }
            String type = resolve(className);
            Code code = new Code(name, init(null, null, true), null, null, null);
            beans.add(new JavaBean(new DeclaredBean(name, type, source), type, type, code));
        }

        /**
         * Adds what Camel or the runtime injects into a member: a field with an injection annotation, each parameter of
         * a method or a constructor with one, and, of such a member that has another annotation as well, each parameter
         * that has one of its own. {@code camel run} injects no constructor and no parameter by its own annotation, so
         * a parameter of a member with no annotation is not read, and an injected constructor is read for a runtime
         * that may inject it.
         *
         * @param field the type of a field, or null for a method or a constructor
         */
        private void injections(List<Annotation> annotations, List<Token> parameters, String field, String name) {
            Annotation member = injection(annotations);
            if (field != null) {
                if (member != null) {
                    injections.add(new Injection(text(member), field, field + " " + name, variable(field)));
                }
                return;
            }
            if (parameters.isEmpty()) {
                return;
            }
            for (List<Token> part : split(parameters)) {
                List<Annotation> own = new ArrayList<>();
                int j = 0;
                while (j < part.size()) {
                    if (part.get(j).is("@") && j + 1 < part.size() && part.get(j + 1).kind() == Kind.IDENT) {
                        StringBuilder written = new StringBuilder(part.get(j + 1).text());
                        j += 2;
                        while (j + 1 < part.size() && part.get(j).is(".") && part.get(j + 1).kind() == Kind.IDENT) {
                            written.append('.').append(part.get(j + 1).text());
                            j += 2;
                        }
                        List<Token> args = null;
                        if (j < part.size() && part.get(j).is("(")) {
                            int close = matching(part, j, "(", ")");
                            args = part.subList(j + 1, Math.min(close, part.size()));
                            j = close + 1;
                        }
                        own.add(new Annotation(
                                written.substring(written.lastIndexOf(".") + 1), written.toString(), args));
                    } else if (part.get(j).isWord("final")) {
                        j++;
                    } else {
                        break;
                    }
                }
                Annotation by = member != null ? member : injection(own);
                // the type, then the name of the parameter
                if (by != null && part.size() - j >= 2 && part.get(part.size() - 1).kind() == Kind.IDENT) {
                    String type = written(part.subList(j, part.size() - 1));
                    injections.add(new Injection(
                            text(by), type, type + " " + part.get(part.size() - 1).text(), variable(type)));
                }
            }
        }

        /**
         * The tokens of a type as one text, such as {@code Map<String,Object>}, without the annotations of its type
         * arguments, such as {@code @Nullable} of {@code Optional<@Nullable CamelContext>}.
         */
        private static String written(List<Token> type) {
            StringBuilder text = new StringBuilder();
            Token previous = null;
            int i = 0;
            while (i < type.size()) {
                Token t = type.get(i);
                if (t.is("@") && i + 1 < type.size() && type.get(i + 1).kind() == Kind.IDENT) {
                    // a type annotation, with its qualified name and its arguments
                    i += 2;
                    while (i + 1 < type.size() && type.get(i).is(".") && type.get(i + 1).kind() == Kind.IDENT) {
                        i += 2;
                    }
                    if (i < type.size() && type.get(i).is("(")) {
                        int depth = 0;
                        do {
                            depth += type.get(i).is("(") ? 1 : type.get(i).is(")") ? -1 : 0;
                            i++;
                        } while (i < type.size() && depth > 0);
                    }
                    continue;
                }
                if (previous != null && (previous.kind() == Kind.IDENT || previous.is("?")) && t.kind() == Kind.IDENT) {
                    // ? extends X
                    text.append(' ');
                }
                text.append(t.text());
                previous = t;
                i++;
            }
            return text.toString();
        }

        /** Whether a type as written is a type variable of the method being read or of a class of the source. */
        private boolean variable(String type) {
            String raw = type.contains("<") ? type.substring(0, type.indexOf('<')) : type;
            return methodTypeVariables.contains(raw) || classTypeVariables.contains(raw);
        }

        /** The annotation that makes Camel or the runtime inject the member, of any form, or null. */
        private static Annotation injection(List<Annotation> annotations) {
            for (String name : INJECTIONS) {
                Annotation a = find(annotations, name);
                if (a != null) {
                    return a;
                }
            }
            return null;
        }

        private static String text(Annotation a) {
            if (a.args() == null) {
                return "@" + a.written();
            }
            StringBuilder args = new StringBuilder();
            for (Token t : a.args()) {
                args.append(t.text());
            }
            return "@" + a.written() + "(" + args + ")";
        }

        private static Annotation find(List<Annotation> annotations, String name) {
            for (Annotation a : annotations) {
                if (a.name().equals(name)) {
                    return a;
                }
            }
            return null;
        }

        /**
         * The name CDI gives a producer method: the property name of a getter ({@code getKeys}, or {@code isReady} that
         * returns a {@code boolean}), else the name of the method.
         */
        private static String propertyName(String method, String declared) {
            int prefix = 0;
            if (method.length() > 3 && method.startsWith("get") && Character.isUpperCase(method.charAt(3))) {
                prefix = 3;
            } else if ("boolean".equals(declared) && method.length() > 2 && method.startsWith("is")
                    && Character.isUpperCase(method.charAt(2))) {
                prefix = 2;
            }
            if (prefix > 0) {
                String property = method.substring(prefix);
                if (property.length() > 1 && Character.isUpperCase(property.charAt(1))) {
                    // getURL is the property URL, as java.beans.Introspector.decapitalize gives it
                    return property;
                }
                return property.substring(0, 1).toLowerCase(Locale.ROOT) + property.substring(1);
            }
            return method;
        }
    }
}
