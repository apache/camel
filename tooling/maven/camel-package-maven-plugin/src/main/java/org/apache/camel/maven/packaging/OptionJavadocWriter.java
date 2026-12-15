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

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.PrimitiveTypeTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.Trees;
import org.apache.camel.tooling.util.Strings;

/**
 * Writes the description of each option, as its annotation has it, into the Javadoc of the methods and constants of the
 * option (CAMEL-28308): the setters of components and configuration classes, the fluent builder methods of the model,
 * and the header constants.
 * <p>
 * Only the description part of the Javadoc is replaced. The block tags, such as {@code @param}, {@code @return} and
 * {@code @deprecated}, are kept as they are. The text is wrapped as the formatter of the Camel build does, so that the
 * formatter leaves it alone.
 * <p>
 * The getters of an option that has a setter have no Javadoc of their own, as it would drift from the description: the
 * Javadoc of the getter ({@code getXxx()} or {@code isXxx()} of the class of the setter, which returns the type of the
 * parameter of the setter) is removed, with its block tags, except {@code @since}, which the public API of camel-api
 * has on each method. The reason of a deprecation belongs in the {@code deprecationNote} of the annotation of the
 * option: a getter whose {@code @deprecated} tag has a text, while the deprecated field of the option has no
 * {@code deprecationNote}, keeps its Javadoc, and is listed by {@link #deprecatedWithoutNote()}. A getter that is
 * deprecated while its option is not keeps its Javadoc too.
 */
public final class OptionJavadocWriter {

    /**
     * The members of a class that get the description of an option.
     */
    public enum Kind {
        /** The field or enum constant with the name, such as a header constant. */
        FIELD,
        /** The methods with the name and one parameter. */
        SETTER,
        /** The getter of an option with a setter: its Javadoc is removed. */
        GETTER,
        /**
         * The fluent builder methods with the name: they return their own class (or a type variable of it), and have no
         * parameter or one parameter of a type given with {@link #addBuilder}.
         */
        BUILDER
    }

    static final int LINE_LENGTH = 120;

    // a code span of one word, without braces or the end of a comment
    private static final Pattern CODE_SPAN = Pattern.compile("`([^`\\s{}*]+)`");
    // an & that does not start a character entity
    private static final Pattern AMPERSAND = Pattern.compile("&(?!#\\d+;|#x\\p{XDigit}+;|[a-zA-Z]\\w*;)");
    // a single-type import, which is not static, with its line break
    private static final Pattern IMPORT = Pattern.compile("(?m)^import ([\\w.]+\\.)(\\w+);\\R");

    private record Key(String className, Kind kind, String member) {
    }

    /**
     * @param text           the description, or {@code null} to remove the Javadoc of a getter
     * @param addWhenMissing whether the member gets a Javadoc when it has none
     * @param getter         the getter, as Class#method, whose Javadoc is removed
     * @param noted          whether the field of the option of the getter is known: {@code TRUE} with a
     *                       {@code deprecationNote}, {@code FALSE} without, {@code null} when the class has no such
     *                       field
     */
    private record Edit(String text, boolean addWhenMissing, String getter, Boolean noted) {
        Edit(String text, boolean addWhenMissing) {
            this(text, addWhenMissing, null, null);
        }
    }

    private final Map<Key, String> targets = new LinkedHashMap<>();
    private final Set<Key> conflicts = new HashSet<>();
    // the members that get a Javadoc when they have none
    private final Set<Key> addWhenMissing = new HashSet<>();
    // the simple names of the parameter types of the builder methods that take the value of the option
    private final Map<Key, Set<String>> builderParameterTypes = new HashMap<>();
    // the getters of the options with a setter, whose Javadoc is removed
    private final Set<Key> getters = new HashSet<>();
    // the getters that keep their Javadoc, as their @deprecated text is not in a deprecationNote
    private final Set<String> deprecatedWithoutNote = new TreeSet<>();

    /**
     * Adds the description of an option for a member of a class.
     *
     * @param className   the name of the class that declares the member, such as {@code org.foo.Outer$Inner}
     * @param kind        the kind of member
     * @param member      the name of the field or method
     * @param description the description from the annotation
     */
    public void add(String className, Kind kind, String member, String description) {
        add(className, kind, member, description, false);
    }

    /**
     * Adds the description of an option for a member of a class.
     *
     * @param className      the name of the class that declares the member, such as {@code org.foo.Outer$Inner}
     * @param kind           the kind of member
     * @param member         the name of the field or method
     * @param description    the description from the annotation
     * @param addWhenMissing whether the member gets a Javadoc when it has none, such as the setters of a component and
     *                       the header constants, but not the setters of the model
     */
    public void add(String className, Kind kind, String member, String description, boolean addWhenMissing) {
        if (Strings.isNullOrEmpty(description) || Strings.isNullOrEmpty(member)) {
            return;
        }
        Key key = new Key(className, kind, member);
        if (kind == Kind.SETTER && member.length() > 3 && member.startsWith("set")) {
            String name = member.substring(3);
            getters.add(new Key(className, Kind.GETTER, "get" + name));
            getters.add(new Key(className, Kind.GETTER, "is" + name));
        }
        if (addWhenMissing) {
            this.addWhenMissing.add(key);
        }
        String text = description.trim();
        String existing = targets.putIfAbsent(key, text);
        if (existing != null && !existing.equals(text)) {
            // the same member would get two different texts, such as a builder method of a base class that its
            // subclasses describe differently: leave its Javadoc alone
            conflicts.add(key);
        }
    }

    /**
     * Adds the description of an option for the fluent builder methods of a class. A builder method with one parameter
     * gets it only if the type of the parameter is one of the types, so that an overload that takes an object, such as
     * an {@code AggregationStrategy} instead of its reference, keeps its own Javadoc.
     *
     * @param className      the name of the class that declares the methods
     * @param member         the name of the methods
     * @param description    the description from the annotation
     * @param parameterTypes the simple names of the types of the value of the option, such as {@code String} or
     *                       {@code boolean}
     */
    public void addBuilder(String className, String member, String description, Set<String> parameterTypes) {
        add(className, Kind.BUILDER, member, description);
        builderParameterTypes.computeIfAbsent(new Key(className, Kind.BUILDER, member), k -> new HashSet<>())
                .addAll(parameterTypes);
    }

    public boolean isEmpty() {
        return targets.isEmpty();
    }

    /**
     * The members that would get more than one description, and that are left as they are.
     */
    public List<String> conflicts() {
        return conflicts.stream().map(k -> k.className + "#" + k.member).sorted().toList();
    }

    /**
     * The getters, as Class#method, whose Javadoc is kept after {@link #write}, as their {@code @deprecated} tag has a
     * text that the field of the option does not have as {@code deprecationNote}.
     */
    public List<String> deprecatedWithoutNote() {
        return List.copyOf(deprecatedWithoutNote);
    }

    /**
     * Writes the Javadoc into the source files.
     *
     * @param  sourceFile  finds the source file of a top-level class, or returns {@code null}
     * @return             the source files that changed
     * @throws IOException if a source file cannot be read or written
     */
    public List<Path> write(Function<String, Path> sourceFile) throws IOException {
        Set<String> topLevelClasses = new TreeSet<>();
        for (Key key : targets.keySet()) {
            int pos = key.className.indexOf('$');
            topLevelClasses.add(pos > 0 ? key.className.substring(0, pos) : key.className);
        }

        List<Path> changed = new ArrayList<>();
        for (String topLevel : topLevelClasses) {
            Path file = sourceFile.apply(topLevel);
            if (file == null || !Files.isRegularFile(file)) {
                continue;
            }
            String source = Files.readString(file, StandardCharsets.UTF_8);
            String updated = update(source);
            if (!updated.equals(source)) {
                Files.writeString(file, updated, StandardCharsets.UTF_8);
                changed.add(file);
            }
        }
        return changed;
    }

    /**
     * Updates the Javadoc of the members of the classes in one source file.
     */
    String update(String source) {
        if (source.contains("\r\n")) {
            // the Javadoc is written with \n: a file with \r\n line ends keeps them, and is left as it is when nothing
            // changes
            String lf = source.replace("\r\n", "\n");
            String updated = update(lf);
            return updated.equals(lf) ? source : updated.replace("\n", "\r\n");
        }
        Map<Key, String> targets = new LinkedHashMap<>(this.targets);
        conflicts.forEach(targets::remove);
        Map<Key, Set<String>> builderTypes = this.builderParameterTypes;
        CompilationUnitTree unit;
        SourcePositions positions;
        try {
            JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
            JavaFileObject file
                    = new SimpleJavaFileObject(URI.create("string:///Source.java"), JavaFileObject.Kind.SOURCE) {
                        @Override
                        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                            return source;
                        }
                    };
            JavacTask task = (JavacTask) javac.getTask(null, null, d -> {
            }, List.of("-proc:none"), null, List.of(file));
            unit = task.parse().iterator().next();
            positions = Trees.instance(task).getSourcePositions();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot parse the source", e);
        }

        String pkg = unit.getPackageName() != null ? unit.getPackageName().toString() + "." : "";
        // the start of each member that gets a description, in the order of the source
        Map<Integer, Edit> edits = new TreeMap<>(Comparator.reverseOrder());
        for (Tree type : unit.getTypeDecls()) {
            if (type instanceof ClassTree ct) {
                collect(ct, pkg + ct.getSimpleName(), targets, builderTypes, addWhenMissing, getters, unit, positions,
                        edits);
            }
        }

        StringBuilder sb = new StringBuilder(source);
        for (Map.Entry<Integer, Edit> edit : edits.entrySet()) {
            Edit e = edit.getValue();
            if (!apply(sb, edit.getKey(), e.text(), e.addWhenMissing(), e.noted())) {
                deprecatedWithoutNote.add(e.getter());
            }
        }
        return removeImportsNoLongerUsed(source, sb.toString());
    }

    /**
     * Removes the imports that only the replaced Javadoc used, such as the class of a {@code {@link Message}}, as the
     * build would remove them at its next run.
     */
    static String removeImportsNoLongerUsed(String before, String after) {
        if (before.equals(after)) {
            return after;
        }
        String result = after;
        Matcher m = IMPORT.matcher(after);
        while (m.find()) {
            String simpleName = m.group(2);
            Pattern use = Pattern.compile("\\b" + Pattern.quote(simpleName) + "\\b");
            if (use.matcher(withoutImports(before)).find() && !use.matcher(withoutImports(after)).find()) {
                result = result.replace(m.group(), "");
            }
        }
        return result;
    }

    private static String withoutImports(String source) {
        return IMPORT.matcher(source).replaceAll("");
    }

    private static void collect(
            ClassTree type, String className, Map<Key, String> targets, Map<Key, Set<String>> builderTypes,
            Set<Key> addWhenMissing, Set<Key> getters, CompilationUnitTree unit, SourcePositions positions,
            Map<Integer, Edit> edits) {
        // what a fluent builder method of the class returns: the class, or a type variable such as Type
        Set<String> fluentTypes = new HashSet<>();
        fluentTypes.add(type.getSimpleName().toString());
        type.getTypeParameters().forEach(tp -> fluentTypes.add(tp.getName().toString()));
        // the type of the parameter of each setter of the class with one parameter, such as String for setName
        Map<String, String> setterTypes = new HashMap<>();
        for (Tree member : type.getMembers()) {
            if (member instanceof MethodTree method && method.getParameters().size() == 1) {
                setterTypes.put(method.getName().toString(), method.getParameters().get(0).getType().toString());
            }
        }
        for (Tree member : type.getMembers()) {
            Key key = null;
            if (member instanceof ClassTree nested) {
                collect(nested, className + "$" + nested.getSimpleName(), targets, builderTypes, addWhenMissing, getters,
                        unit, positions, edits);
            } else if (member instanceof VariableTree field) {
                key = new Key(className, Kind.FIELD, field.getName().toString());
            } else if (member instanceof MethodTree method && method.getReturnType() != null) {
                Key getter = new Key(className, Kind.GETTER, method.getName().toString());
                if (method.getParameters().isEmpty() && getters.contains(getter)
                        && method.getReturnType().toString().equals(setterTypes.get(setterName(getter.member)))) {
                    long start = positions.getStartPosition(unit, member);
                    if (start >= 0) {
                        edits.put((int) start, new Edit(
                                null, false, className + "#" + getter.member, hasDeprecationNote(type, getter.member)));
                    }
                    continue;
                }
                key = methodKey(className, method, fluentTypes, targets, builderTypes);
            }
            String text = key != null ? targets.get(key) : null;
            if (text != null) {
                long start = positions.getStartPosition(unit, member);
                if (start >= 0) {
                    edits.put((int) start, new Edit(text, addWhenMissing.contains(key)));
                }
            }
        }
    }

    /**
     * Whether the field of the option of the getter, such as {@code name} for {@code getName}, has a
     * {@code deprecationNote} in one of its annotations: {@code FALSE} for a deprecated field without one, and
     * {@code null} when the class has no such field or the field is not deprecated (the getter is then deprecated on
     * its own, such as {@code getXxx()} in favour of {@code isXxx()}, and its Javadoc is about the method, not the
     * option).
     */
    private static Boolean hasDeprecationNote(ClassTree type, String getter) {
        String name = getter.substring(getter.startsWith("is") ? 2 : 3);
        String field = Character.toLowerCase(name.charAt(0)) + name.substring(1);
        for (Tree member : type.getMembers()) {
            if (member instanceof VariableTree variable
                    && (variable.getName().contentEquals(field) || variable.getName().contentEquals(name))) {
                for (AnnotationTree annotation : variable.getModifiers().getAnnotations()) {
                    for (ExpressionTree argument : annotation.getArguments()) {
                        if (argument instanceof AssignmentTree assignment
                                && assignment.getVariable() instanceof IdentifierTree id
                                && id.getName().contentEquals("deprecationNote")
                                && !(assignment.getExpression() instanceof LiteralTree literal
                                        && "".equals(literal.getValue()))) {
                            return Boolean.TRUE;
                        }
                    }
                }
                boolean deprecated = variable.getModifiers().getAnnotations().stream()
                        .anyMatch(a -> a.getAnnotationType().toString().equals("Deprecated")
                                || a.getAnnotationType().toString().equals("java.lang.Deprecated"));
                return deprecated ? Boolean.FALSE : null;
            }
        }
        return null;
    }

    /**
     * The name of the setter of a getter, such as setName for getName or isName.
     */
    private static String setterName(String getter) {
        return "set" + (getter.startsWith("is") ? getter.substring(2) : getter.substring(3));
    }

    private static Key methodKey(
            String className, MethodTree method, Set<String> fluentTypes, Map<Key, String> targets,
            Map<Key, Set<String>> builderTypes) {
        String name = method.getName().toString();
        int params = method.getParameters().size();
        if (params == 1) {
            Key setter = new Key(className, Kind.SETTER, name);
            if (targets.containsKey(setter)) {
                return setter;
            }
        }
        if (params <= 1 && fluentTypes.contains(simpleTypeName(method.getReturnType()))) {
            Key builder = new Key(className, Kind.BUILDER, name);
            String parameterType = params == 0 ? null : simpleTypeName(method.getParameters().get(0).getType());
            if (params == 0
                    || parameterType != null && builderTypes.getOrDefault(builder, Set.of()).contains(parameterType)) {
                return builder;
            }
        }
        return null;
    }

    private static String simpleTypeName(Tree type) {
        if (type instanceof PrimitiveTypeTree p) {
            return p.getPrimitiveTypeKind().name().toLowerCase(Locale.ROOT);
        } else if (type instanceof IdentifierTree id) {
            return id.getName().toString();
        } else if (type instanceof MemberSelectTree ms) {
            return ms.getIdentifier().toString();
        }
        // such as a generic or an array type
        return null;
    }

    /**
     * Replaces the description of the Javadoc before the member that starts at the position, or adds a Javadoc. Without
     * a description, removes the Javadoc of a getter but its {@code @since} tag, unless its {@code @deprecated} tag has
     * a text and the option has no {@code deprecationNote}.
     *
     * @param  noted whether the option of a getter has a {@code deprecationNote}, or {@code null} if not known
     * @return       {@code false} if the Javadoc of the getter is kept for a {@code @deprecated} text that the option
     *               does not have as {@code deprecationNote}
     */
    private static boolean apply(StringBuilder sb, int memberStart, String description, boolean addMissing, Boolean noted) {
        int lineStart = sb.lastIndexOf("\n", memberStart - 1) + 1;
        String before = sb.substring(lineStart, memberStart);
        if (!before.isBlank()) {
            // something else on the line of the member, such as an enum constant after another
            return true;
        }

        // the Javadoc ends right before the member, with only white space between them
        int end = lineStart - 1;
        while (end > 0 && Character.isWhitespace(sb.charAt(end - 1))) {
            end--;
        }
        boolean hasJavadoc = false;
        int commentStart = -1;
        if (end >= 2 && sb.charAt(end - 1) == '/' && sb.charAt(end - 2) == '*') {
            commentStart = commentStart(sb, end);
            hasJavadoc = commentStart >= 0 && sb.indexOf("/**", commentStart) == commentStart && commentStart + 3 < end - 1;
        }

        if (hasJavadoc) {
            int commentLineStart = sb.lastIndexOf("\n", commentStart - 1) + 1;
            String indent = sb.substring(commentLineStart, commentStart);
            if (!indent.isBlank()) {
                return true;
            }
            List<String> tags = blockTags(sb.substring(commentStart + 3, end - 2));
            if (description == null) {
                if (hasDeprecatedText(tags) && !Boolean.TRUE.equals(noted)) {
                    // the reason of the deprecation would be lost: it is to move into the deprecationNote first
                    return noted == null;
                }
                List<String> since = sinceTags(tags);
                if (since.isEmpty()) {
                    // the whole comment, with its lines, up to the line of the member
                    sb.delete(commentLineStart, lineStart);
                } else {
                    sb.replace(commentStart, end, javadoc(indent, null, since).substring(indent.length()));
                }
            } else {
                sb.replace(commentStart, end, javadoc(indent, description, tags).substring(indent.length()));
            }
        } else if (addMissing && description != null) {
            String indent = before;
            sb.insert(lineStart, javadoc(indent, description, List.of()) + "\n");
        }
        return true;
    }

    /**
     * The start of the comment that ends at the position, or -1. The text of the comment can have {@code /*} too, such
     * as in a file pattern, but only the start of the comment has nothing but white space before it on its line.
     */
    private static int commentStart(StringBuilder sb, int end) {
        int pos = sb.lastIndexOf("/*", end - 3);
        while (pos >= 0) {
            if (sb.indexOf("*/", pos + 2) != end - 2) {
                // the end of another comment in between: not the start of this one
                return -1;
            }
            int lineStart = sb.lastIndexOf("\n", pos - 1) + 1;
            if (sb.substring(lineStart, pos).isBlank()) {
                return pos;
            }
            pos = sb.lastIndexOf("/*", pos - 1);
        }
        return -1;
    }

    /**
     * The lines of the block tags of a Javadoc, from the first block tag to the end, without their leading {@code *}.
     */
    static List<String> blockTags(String body) {
        List<String> tags = new ArrayList<>();
        boolean inTags = false;
        for (String line : body.split("\n", -1)) {
            String s = line.strip();
            if (s.startsWith("*")) {
                s = s.substring(1);
                if (s.startsWith(" ")) {
                    s = s.substring(1);
                }
            }
            if (!inTags && s.stripLeading().startsWith("@")) {
                inTags = true;
            }
            if (inTags) {
                tags.add(s.stripTrailing());
            }
        }
        // no blank lines at the end
        while (!tags.isEmpty() && tags.get(tags.size() - 1).isBlank()) {
            tags.remove(tags.size() - 1);
        }
        return tags;
    }

    /**
     * The {@code @since} tags, with one space after the tag as the formatter writes a tag that is not aligned with
     * another.
     */
    static List<String> sinceTags(List<String> tags) {
        List<String> since = new ArrayList<>();
        for (String tag : tags) {
            String s = tag.strip();
            if (s.startsWith("@since") && !s.substring("@since".length()).isBlank()) {
                since.add("@since " + s.substring("@since".length()).strip());
            }
        }
        return since;
    }

    /**
     * Whether the block tags have a {@code @deprecated} tag with a text.
     */
    static boolean hasDeprecatedText(List<String> tags) {
        for (String tag : tags) {
            String s = tag.strip();
            if (s.startsWith("@deprecated") && !s.substring("@deprecated".length()).isBlank()) {
                return true;
            }
        }
        return false;
    }

    /**
     * The Javadoc with the description and the block tags, starting with the indent and without a line break at the
     * end. Without a description, the Javadoc has only the block tags.
     */
    static String javadoc(String indent, String description, List<String> tags) {
        StringBuilder sb = new StringBuilder();
        sb.append(indent).append("/**\n");
        int width = LINE_LENGTH - indent.length() - 3;
        boolean first = true;
        for (String paragraph : description == null ? new String[0] : escape(description).split("\\n\\s*\\n")) {
            if (paragraph.isBlank()) {
                continue;
            }
            if (!first) {
                sb.append(indent).append(" *\n");
            }
            first = false;
            for (String line : wrap(paragraph, width)) {
                sb.append(indent).append(" * ").append(line).append('\n');
            }
        }
        if (!tags.isEmpty()) {
            if (!first) {
                sb.append(indent).append(" *\n");
            }
            for (String tag : tags) {
                sb.append(indent).append(" *");
                if (!tag.isEmpty()) {
                    sb.append(' ').append(tag);
                }
                sb.append('\n');
            }
        }
        sb.append(indent).append(" */");
        return sb.toString();
    }

    /**
     * Fills the words of the text into lines of at most the width. A word longer than the width gets a line of its own.
     */
    static List<String> wrap(String text, int width) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.trim().split("\\s+")) {
            if (!line.isEmpty() && line.length() + 1 + word.length() > width) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (!line.isEmpty()) {
                line.append(' ');
            }
            line.append(word);
        }
        if (!line.isEmpty()) {
            lines.add(line.toString());
        }
        return lines;
    }

    /**
     * The description is plain text: escapes what Javadoc would read as HTML, the end of the comment, or a block tag. A
     * code span in backticks, such as {@code `CamelFileName`}, becomes {@code {@code CamelFileName}}, when it is one
     * word without braces, so that the wrapping cannot split it.
     */
    static String escape(String text) {
        StringBuilder sb = new StringBuilder();
        Matcher m = CODE_SPAN.matcher(text);
        int last = 0;
        while (m.find()) {
            sb.append(escapePlain(text.substring(last, m.start())));
            sb.append("{@code ").append(m.group(1)).append('}');
            last = m.end();
        }
        sb.append(escapePlain(text.substring(last)));
        return sb.toString();
    }

    private static String escapePlain(String text) {
        // a character entity, such as &lt; or &#42;, is already escaped
        String s = AMPERSAND.matcher(text).replaceAll("&amp;");
        s = s.replace("<", "&lt;").replace(">", "&gt;").replace("*/", "*&#47;");
        // a word that starts with @ would be a block tag when it starts a line
        return s.replaceAll("(^|\\s)@", "$1&#64;");
    }
}
