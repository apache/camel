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
package org.apache.camel.tooling.util;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.lang.model.element.Modifier;
import javax.tools.Diagnostic;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

import com.sun.source.doctree.DocCommentTree;
import com.sun.source.doctree.DocTree;
import com.sun.source.doctree.ParamTree;
import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ModifiersTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeParameterTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.DocSourcePositions;
import com.sun.source.util.DocTrees;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreePath;

/**
 * A Java source file read with the parser of the JDK ({@code javac}, parse only): its types, fields, methods,
 * annotations and Javadoc, for the build tooling that reads the documentation of the options from the sources.
 * <p/>
 * It only parses: it does not compile, so it needs no classpath. A type name is resolved from the imports of the file
 * alone: a single-type import of the same simple name, else {@code java.lang}, else the only on-demand import, else an
 * on-demand import of a JDK package that has the type, else the package of the file.
 */
public final class JavaSourceFile {

    private static final Pattern LINK_SIGNATURE = Pattern.compile("(\\{@link(?:plain)? [\\w.$]*#\\w+\\()([^)]*)\\)");

    private static final JavaCompiler COMPILER = ToolProvider.getSystemJavaCompiler();

    private static final Set<String> PRIMITIVES
            = Set.of("boolean", "byte", "char", "short", "int", "long", "float", "double", "void");

    private final String text;
    private final CompilationUnitTree unit;
    private final DocTrees trees;
    private final String packageName;
    private final List<String> imports = new ArrayList<>();
    private final List<String> wildcardImports = new ArrayList<>();
    private final List<JavaType> types = new ArrayList<>();
    private final List<String> errors = new ArrayList<>();

    private JavaSourceFile(String text) {
        this.text = text;
        JavaFileObject file = new SimpleJavaFileObject(URI.create("string:///Source.java"), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return text;
            }
        };
        // no output: a source with errors is read as far as the parser gets, and the errors are kept
        JavacTask task = (JavacTask) COMPILER.getTask(null, null, d -> {
            if (d.getKind() == Diagnostic.Kind.ERROR) {
                errors.add("line " + d.getLineNumber() + ": " + d.getMessage(Locale.ENGLISH));
            }
        }, List.of("-proc:none"), null, List.of(file));
        try {
            Iterable<? extends CompilationUnitTree> units = task.parse();
            this.unit = units.iterator().next();
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot parse the Java source", e);
        }
        this.trees = DocTrees.instance(task);
        this.packageName = unit.getPackageName() != null ? unit.getPackageName().toString() : null;
        for (ImportTree imp : unit.getImports()) {
            String name = imp.getQualifiedIdentifier().toString();
            if (name.endsWith(".*")) {
                // an on-demand static import brings members, not types
                if (!imp.isStatic()) {
                    wildcardImports.add(name.substring(0, name.length() - 2));
                }
            } else {
                imports.add(name);
            }
        }
        for (Tree tree : unit.getTypeDecls()) {
            if (tree instanceof ClassTree ct) {
                types.add(new JavaType(ct, null));
            }
        }
    }

    /**
     * Parses a Java source.
     */
    public static JavaSourceFile parse(String text) {
        return new JavaSourceFile(text);
    }

    /**
     * Parses a Java source file.
     */
    public static JavaSourceFile parse(Path file) throws IOException {
        return new JavaSourceFile(Files.readString(file));
    }

    /**
     * The package of the file, or {@code null} for the default package.
     */
    public String getPackage() {
        return packageName;
    }

    /**
     * The syntax errors of the source, empty when it parses.
     */
    public List<String> getErrors() {
        return Collections.unmodifiableList(errors);
    }

    /**
     * The packages of the on-demand imports (not static) of the file, such as {@code java.util} of
     * {@code import java.util.*}.
     */
    public List<String> getWildcardImports() {
        return Collections.unmodifiableList(wildcardImports);
    }

    /**
     * The top-level types of the file.
     */
    public List<JavaType> getTypes() {
        return Collections.unmodifiableList(types);
    }

    /**
     * The main type of the file: the first public top-level type, else the first top-level type, or {@code null}.
     */
    public JavaType getMainType() {
        return types.stream().filter(JavaType::isPublic).findFirst()
                .orElse(types.isEmpty() ? null : types.get(0));
    }

    /**
     * Resolves a type name as written in this file to a qualified name, without its type arguments and array
     * dimensions.
     */
    public String resolveType(String name) {
        return resolveType(name, null);
    }

    /**
     * Resolves a type name as written in this file to a qualified name, without its type arguments and array
     * dimensions. With two or more on-demand imports, the class loader (if any) finds the one that has the type.
     */
    public String resolveType(String name, ClassLoader classLoader) {
        String type = stripGenerics(stripArray(name));
        if (PRIMITIVES.contains(type)) {
            return type;
        }
        if (type.contains(".") && !isImportedOuter(type)) {
            return type;
        }
        // the outer type of a nested type such as Map.Entry
        String outer = type.contains(".") ? type.substring(0, type.indexOf('.')) : type;
        for (String imp : imports) {
            if (imp.endsWith("." + outer)) {
                return imp + type.substring(outer.length());
            }
        }
        if (isPlatformClass("java.lang." + outer)) {
            return "java.lang." + type;
        }
        if (wildcardImports.size() == 1) {
            return wildcardImports.get(0) + "." + type;
        }
        for (String pkg : wildcardImports) {
            if (isPlatformClass(pkg + "." + outer) || isClass(pkg + "." + outer, classLoader)) {
                return pkg + "." + type;
            }
        }
        return packageName != null ? packageName + "." + type : type;
    }

    /**
     * Whether the first part of a dotted name, such as {@code Map} of {@code Map.Entry}, is the simple name of an
     * import, so the name is a nested type and not a qualified name.
     */
    private boolean isImportedOuter(String type) {
        String outer = type.substring(0, type.indexOf('.'));
        return Character.isUpperCase(outer.charAt(0)) && imports.stream().anyMatch(i -> i.endsWith("." + outer));
    }

    private static boolean isClass(String name, ClassLoader classLoader) {
        if (classLoader == null) {
            return false;
        }
        try {
            Class.forName(name, false, classLoader);
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    private static boolean isPlatformClass(String name) {
        try {
            Class.forName(name, false, ClassLoader.getPlatformClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    /**
     * Removes the type arguments of a type name, such as {@code List<String>[]} to {@code List[]}.
     */
    public static String removeTypeArguments(String type) {
        StringBuilder sb = new StringBuilder(type.length());
        int depth = 0;
        for (char ch : type.toCharArray()) {
            if (ch == '<') {
                depth++;
            } else if (ch == '>') {
                depth--;
            } else if (depth == 0) {
                sb.append(ch);
            }
        }
        return sb.toString().trim();
    }

    static String stripArray(String type) {
        int pos = type.indexOf('[');
        return pos == -1 ? type : type.substring(0, pos).trim();
    }

    static String stripGenerics(String type) {
        int pos = type.indexOf('<');
        return pos == -1 ? type : type.substring(0, pos).trim();
    }

    private String source(Tree tree) {
        long start = trees.getSourcePositions().getStartPosition(unit, tree);
        long end = trees.getSourcePositions().getEndPosition(unit, tree);
        if (start < 0 || end < start) {
            return tree.toString();
        }
        return text.substring((int) start, (int) end);
    }

    private Javadoc javadoc(Tree tree) {
        TreePath path = TreePath.getPath(unit, tree);
        return new Javadoc(path != null ? trees.getDocCommentTree(path) : null);
    }

    private static boolean isPublic(ModifiersTree modifiers) {
        return modifiers.getFlags().contains(Modifier.PUBLIC);
    }

    private List<JavaAnnotation> annotations(ModifiersTree modifiers) {
        List<JavaAnnotation> answer = new ArrayList<>();
        for (AnnotationTree at : modifiers.getAnnotations()) {
            answer.add(new JavaAnnotation(at));
        }
        return answer;
    }

    private static JavaAnnotation find(List<JavaAnnotation> annotations, String name) {
        String simple = name.substring(name.lastIndexOf('.') + 1);
        for (JavaAnnotation a : annotations) {
            if (a.getName().equals(name) || a.getName().equals(simple)) {
                return a;
            }
        }
        return null;
    }

    /**
     * The value of an expression as a string: the value of a string literal, else the expression as source.
     */
    private String stringValue(ExpressionTree expression) {
        if (expression instanceof LiteralTree lt) {
            if (lt.getValue() instanceof String s) {
                return s;
            }
            // a number as written, such as 1f or 0xff
            return source(lt);
        }
        // a constant, an enum value, a number, a concatenation, ...
        return expression.toString();
    }

    private static List<JavaTypeParameter> typeParameters(List<? extends TypeParameterTree> trees) {
        return trees.stream()
                .map(tp -> new JavaTypeParameter(tp.getName().toString(), List.copyOf(tp.getBounds())))
                .toList();
    }

    /**
     * A type parameter of a type or method, such as {@code T extends Number}.
     *
     * @param name   the name, such as {@code T}
     * @param bounds the bounds, empty when it has none
     */
    public record JavaTypeParameter(String name, List<Tree> bounds) {
    }

    /**
     * A parameter of a method.
     *
     * @param name    the name
     * @param type    the type as a tree of the parser (a varargs parameter has an array type)
     * @param varArgs whether it is a varargs parameter
     */
    public record JavaParameter(String name, Tree type, boolean varArgs) {
    }

    /**
     * A class, interface, enum, record or annotation of the file.
     */
    public final class JavaType {
        private final ClassTree tree;
        private final JavaType outer;
        private List<JavaField> fields;
        private List<JavaField> enumConstants;
        private List<JavaMethod> methods;
        private List<JavaType> nested;

        JavaType(ClassTree tree, JavaType outer) {
            this.tree = tree;
            this.outer = outer;
        }

        public JavaSourceFile getSourceFile() {
            return JavaSourceFile.this;
        }

        public String getName() {
            return tree.getSimpleName().toString();
        }

        /**
         * The qualified name, with a dot between a nested type and its enclosing type.
         */
        public String getQualifiedName() {
            if (outer != null) {
                return outer.getQualifiedName() + "." + getName();
            }
            return packageName != null ? packageName + "." + getName() : getName();
        }

        /**
         * The binary name, with a {@code $} between a nested type and its enclosing type, as {@link Class#forName}
         * takes it.
         */
        public String getBinaryName() {
            if (outer != null) {
                return outer.getBinaryName() + "$" + getName();
            }
            return getQualifiedName();
        }

        public Tree.Kind getKind() {
            return tree.getKind();
        }

        public boolean isPublic() {
            return JavaSourceFile.isPublic(tree.getModifiers());
        }

        public boolean isEnum() {
            return tree.getKind() == Tree.Kind.ENUM;
        }

        public boolean isInterface() {
            return tree.getKind() == Tree.Kind.INTERFACE;
        }

        /**
         * The type parameters, such as the {@code T} of {@code class Foo<T>}.
         */
        public List<JavaTypeParameter> getTypeParameters() {
            return typeParameters(tree.getTypeParameters());
        }

        /**
         * The nested type of the given simple name, or {@code null}.
         */
        public JavaType getNestedType(String name) {
            return getNestedTypes().stream().filter(t -> t.getName().equals(name)).findFirst().orElse(null);
        }

        /**
         * The resolved qualified name of the class this class extends (no type arguments), or {@code null}.
         */
        public String getSuperType() {
            Tree ext = tree.getExtendsClause();
            return ext != null ? resolveType(ext.toString()) : null;
        }

        public Javadoc getJavadoc() {
            return javadoc(tree);
        }

        public List<JavaAnnotation> getAnnotations() {
            return annotations(tree.getModifiers());
        }

        /**
         * The annotation of the given qualified or simple name, or {@code null}.
         */
        public JavaAnnotation getAnnotation(String name) {
            return find(getAnnotations(), name);
        }

        /**
         * The fields, without the enum constants.
         */
        public List<JavaField> getFields() {
            if (fields == null) {
                init();
            }
            return fields;
        }

        public JavaField getField(String name) {
            return getFields().stream().filter(f -> f.getName().equals(name)).findFirst().orElse(null);
        }

        /**
         * The constants of an enum.
         */
        public List<JavaField> getEnumConstants() {
            if (fields == null) {
                init();
            }
            return enumConstants;
        }

        public JavaField getEnumConstant(String name) {
            return getEnumConstants().stream().filter(f -> f.getName().equals(name)).findFirst().orElse(null);
        }

        /**
         * The methods and constructors (a constructor has the simple name of its type).
         */
        public List<JavaMethod> getMethods() {
            if (methods == null) {
                init();
            }
            return methods;
        }

        /**
         * The methods of the given name and number of parameters.
         */
        public List<JavaMethod> getMethods(String name, int parameters) {
            return getMethods().stream()
                    .filter(m -> m.getName().equals(name) && m.getParameterTypes().size() == parameters)
                    .toList();
        }

        /**
         * The method of the given name with one parameter of the given type, compared by simple name.
         */
        public JavaMethod getMethod(String name, String parameterType) {
            String simple = simpleName(parameterType);
            for (JavaMethod m : getMethods(name, 1)) {
                if (simpleName(m.getParameterTypes().get(0)).equals(simple)) {
                    return m;
                }
            }
            return null;
        }

        public List<JavaType> getNestedTypes() {
            if (nested == null) {
                init();
            }
            return nested;
        }

        private void init() {
            fields = new ArrayList<>();
            enumConstants = new ArrayList<>();
            methods = new ArrayList<>();
            nested = new ArrayList<>();
            for (Tree member : tree.getMembers()) {
                if (member instanceof VariableTree vt) {
                    JavaField field = new JavaField(vt);
                    if (isEnum() && isEnumConstant(vt)) {
                        enumConstants.add(field);
                    } else {
                        fields.add(field);
                    }
                } else if (member instanceof MethodTree mt) {
                    methods.add(new JavaMethod(mt, this));
                } else if (member instanceof ClassTree ct) {
                    nested.add(new JavaType(ct, this));
                }
            }
        }

        private boolean isEnumConstant(VariableTree vt) {
            // the parser gives an enum constant the modifiers public static final and the type of the enum, which are
            // not in the source
            ModifiersTree mods = vt.getModifiers();
            return mods.getFlags().containsAll(Set.of(Modifier.PUBLIC, Modifier.STATIC, Modifier.FINAL))
                    && vt.getType() instanceof IdentifierTree id && id.getName().contentEquals(tree.getSimpleName())
                    && trees.getSourcePositions().getEndPosition(unit, vt.getType()) < 0;
        }

        @Override
        public String toString() {
            return getQualifiedName();
        }
    }

    private static String simpleName(String type) {
        String t = type.replace("...", "[]");
        String tail = t.contains(">") ? t.substring(t.lastIndexOf('>') + 1) : t;
        String dims = tail.contains("[") ? tail.substring(tail.indexOf('[')).replace(" ", "") : "";
        String name = stripArray(stripGenerics(t));
        return name.substring(name.lastIndexOf('.') + 1) + dims;
    }

    private boolean isVarArgs(VariableTree parameter) {
        // the parser gives a varargs parameter an array type: the ... before the name is only in the source
        String src = source(parameter);
        int name = src.lastIndexOf(parameter.getName().toString());
        return name > 0 && src.substring(0, name).contains("...");
    }

    /**
     * A field or enum constant.
     */
    public final class JavaField {
        private final VariableTree tree;

        JavaField(VariableTree tree) {
            this.tree = tree;
        }

        public String getName() {
            return tree.getName().toString();
        }

        /**
         * The type as written in the source, such as {@code List<String>} or {@code byte[]}.
         */
        public String getType() {
            return tree.getType() != null ? tree.getType().toString() : null;
        }

        /**
         * The resolved qualified name of the type, without type arguments and array dimensions.
         */
        public String getQualifiedType() {
            return resolveType(getType());
        }

        /**
         * The simple name of the type, without type arguments, with its array dimensions, such as {@code List} or
         * {@code byte[]}.
         */
        public String getSimpleType() {
            return simpleName(getType());
        }

        /**
         * The type as written in the source without its type arguments, such as {@code List} of {@code List<String>} or
         * {@code byte[]}.
         */
        public String getTypeName() {
            return removeTypeArguments(getType());
        }

        public boolean isArray() {
            return getType().endsWith("]");
        }

        public boolean isStatic() {
            return tree.getModifiers().getFlags().contains(Modifier.STATIC);
        }

        public boolean isFinal() {
            return tree.getModifiers().getFlags().contains(Modifier.FINAL);
        }

        /**
         * The initial value: the value of a string literal, else the expression, or {@code null}.
         */
        public String getInitializer() {
            ExpressionTree init = tree.getInitializer();
            return init != null ? stringValue(init) : null;
        }

        public Javadoc getJavadoc() {
            return javadoc(tree);
        }

        public List<JavaAnnotation> getAnnotations() {
            return annotations(tree.getModifiers());
        }

        public JavaAnnotation getAnnotation(String name) {
            return find(getAnnotations(), name);
        }

        @Override
        public String toString() {
            return getName();
        }
    }

    /**
     * A method or constructor.
     */
    public final class JavaMethod {
        private final MethodTree tree;
        private final JavaType owner;

        JavaMethod(MethodTree tree, JavaType owner) {
            this.tree = tree;
            this.owner = owner;
        }

        public String getName() {
            String name = tree.getName().toString();
            return "<init>".equals(name) ? owner.getName() : name;
        }

        public boolean isConstructor() {
            return "<init>".contentEquals(tree.getName());
        }

        public boolean isPublic() {
            return JavaSourceFile.isPublic(tree.getModifiers());
        }

        /**
         * The return type as a tree of the parser, {@code null} for a constructor.
         */
        public Tree getReturnType() {
            return tree.getReturnType();
        }

        /**
         * The type parameters, such as the {@code T} of {@code <T> T get()}.
         */
        public List<JavaTypeParameter> getTypeParameters() {
            return typeParameters(tree.getTypeParameters());
        }

        public List<JavaParameter> getParameters() {
            return tree.getParameters().stream()
                    .map(p -> new JavaParameter(p.getName().toString(), p.getType(), isVarArgs(p)))
                    .toList();
        }

        /**
         * The types of the parameters as written in the source.
         */
        public List<String> getParameterTypes() {
            return tree.getParameters().stream().map(p -> p.getType().toString()).toList();
        }

        public Javadoc getJavadoc() {
            return javadoc(tree);
        }

        public List<JavaAnnotation> getAnnotations() {
            return annotations(tree.getModifiers());
        }

        public JavaAnnotation getAnnotation(String name) {
            return find(getAnnotations(), name);
        }

        @Override
        public String toString() {
            return getName() + getParameterTypes();
        }
    }

    /**
     * An annotation on a type, field or method.
     */
    public final class JavaAnnotation {
        private final AnnotationTree tree;

        JavaAnnotation(AnnotationTree tree) {
            this.tree = tree;
        }

        /**
         * The name as written in the source, simple or qualified.
         */
        public String getName() {
            return tree.getAnnotationType().toString();
        }

        /**
         * The qualified name, resolved from the imports of the file.
         */
        public String getQualifiedName() {
            return resolveType(getName());
        }

        /**
         * The value of an element as a string: the value of a string literal, else the expression as written, or
         * {@code null} when the element is not set.
         */
        public String getStringValue(String element) {
            ExpressionTree value = getValue(element);
            return value != null ? stringValue(value) : null;
        }

        /**
         * The values of an array element (or of a single value) as strings, empty when the element is not set.
         */
        public List<String> getStringValues(String element) {
            ExpressionTree value = getValue(element);
            if (value == null) {
                return List.of();
            }
            if (value instanceof NewArrayTree array) {
                return array.getInitializers() == null
                        ? List.of() : array.getInitializers().stream().map(JavaSourceFile.this::stringValue).toList();
            }
            return List.of(stringValue(value));
        }

        /**
         * The expression of an element as written in the source, or {@code null} when the element is not set.
         */
        public String getSource(String element) {
            ExpressionTree value = getValue(element);
            return value != null ? source(value) : null;
        }

        private ExpressionTree getValue(String element) {
            for (ExpressionTree arg : tree.getArguments()) {
                if (arg instanceof AssignmentTree at) {
                    if (at.getVariable().toString().equals(element)) {
                        return at.getExpression();
                    }
                } else if ("value".equals(element)) {
                    return arg;
                }
            }
            return null;
        }

        @Override
        public String toString() {
            return "@" + getName();
        }
    }

    /**
     * The Javadoc comment of a type, field or method.
     */
    public final class Javadoc {
        private final DocCommentTree doc;

        Javadoc(DocCommentTree doc) {
            this.doc = doc;
        }

        /**
         * Whether the member has a Javadoc comment (it may be empty).
         */
        public boolean exists() {
            return doc != null;
        }

        /**
         * The whole comment as text: the main description on one line, then each block tag (such as {@code @param}) on
         * a line of its own. Inline tags such as <code>{&#64;link Foo}</code> stay as written, with their white space
         * collapsed.
         */
        public String getFullText() {
            if (doc == null) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            String body = raw(doc.getFullBody());
            if (!body.isEmpty()) {
                sb.append(body);
            }
            for (DocTree tag : doc.getBlockTags()) {
                String t = raw(List.of(tag));
                if (!t.isEmpty()) {
                    if (!sb.isEmpty()) {
                        sb.append('\n');
                    }
                    sb.append(t);
                }
            }
            return sb.toString();
        }

        /**
         * The whole comment as written, from <code>/&#42;&#42;</code> to <code>&#42;/</code>, or {@code null}.
         */
        public String getCommentSource() {
            if (doc == null) {
                return null;
            }
            long pos = trees.getSourcePositions().getStartPosition(unit, doc, doc);
            if (pos < 0) {
                return null;
            }
            int start = text.lastIndexOf("/**", (int) pos);
            long last = pos;
            List<DocTree> nodes = new ArrayList<>(doc.getFullBody());
            nodes.addAll(doc.getBlockTags());
            if (!nodes.isEmpty()) {
                last = Math.max(last, trees.getSourcePositions().getEndPosition(unit, doc, nodes.get(nodes.size() - 1)));
            }
            int end = text.indexOf("*/", (int) last);
            if (start < 0 || end < 0) {
                return null;
            }
            return text.substring(start, end + 2);
        }

        /**
         * The text of the {@code @param} tag of the given parameter on one line, or {@code null} when it has none.
         */
        public String getParamText(String name) {
            if (doc == null) {
                return null;
            }
            for (DocTree tag : doc.getBlockTags()) {
                if (tag instanceof ParamTree pt && !pt.isTypeParameter() && pt.getName().getName().contentEquals(name)) {
                    return raw(pt.getDescription());
                }
            }
            return null;
        }

        /**
         * The main description (before the block tags) on one line.
         */
        public String getText() {
            return doc != null ? raw(doc.getFullBody()) : "";
        }

        /**
         * The main description (before the block tags) as written, with the leading {@code *} of the lines removed and
         * the line breaks kept, an empty line between paragraphs. When there is no description, the first block tag.
         */
        public String getDescriptionSource() {
            if (doc == null) {
                return null;
            }
            List<? extends DocTree> part = doc.getFullBody();
            if (part.isEmpty() && !doc.getBlockTags().isEmpty()) {
                part = List.of(doc.getBlockTags().get(0));
            }
            if (part.isEmpty()) {
                return null;
            }
            String s = slice(part);
            return s == null ? null : stripStars(s);
        }

        /**
         * The source of the given doc tree nodes, from the start of the first to the end of the last.
         */
        private String slice(List<? extends DocTree> nodes) {
            DocSourcePositions pos = trees.getSourcePositions();
            long start = pos.getStartPosition(unit, doc, nodes.get(0));
            long end = pos.getEndPosition(unit, doc, nodes.get(nodes.size() - 1));
            if (start < 0 || end < start) {
                return null;
            }
            String s = text.substring((int) start, (int) end);
            if (text.startsWith("*/", (int) end)) {
                // a comment that ends with **/ leaves a * in the text
                s = s.stripTrailing();
                while (s.endsWith("*")) {
                    s = s.substring(0, s.length() - 1).stripTrailing();
                }
            }
            return s;
        }

        /**
         * The source of the nodes on one line, with the leading {@code *} of the lines removed and the white space
         * collapsed.
         */
        private String raw(List<? extends DocTree> nodes) {
            if (nodes.isEmpty()) {
                return "";
            }
            String s = slice(nodes);
            if (s == null) {
                return "";
            }
            s = stripStars(s).replaceAll("\\s+", " ").trim();
            // the parameters of a method in a link without spaces, as in {@link #escape(Kind,String)}
            Matcher m = LINK_SIGNATURE.matcher(s);
            StringBuilder sb = new StringBuilder(s.length());
            while (m.find()) {
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + m.group(2).replace(" ", "") + ")"));
            }
            m.appendTail(sb);
            return sb.toString();
        }

        @Override
        public String toString() {
            return getFullText();
        }
    }

    /**
     * Removes the leading white space and {@code *} of the lines of a comment, the white space after them, and the
     * white space at the ends of the lines. An empty line stays empty.
     */
    static String stripStars(String s) {
        String[] lines = s.split("\r?\n", -1);
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (i > 0) {
                line = line.stripLeading();
                while (line.startsWith("*")) {
                    line = line.substring(1);
                }
                line = line.stripLeading();
                sb.append('\n');
            }
            sb.append(line.stripTrailing());
        }
        return sb.toString();
    }
}
