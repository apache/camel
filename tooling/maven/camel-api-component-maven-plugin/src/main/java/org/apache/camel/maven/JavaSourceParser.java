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
package org.apache.camel.maven;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.lang.model.type.TypeKind;

import com.sun.source.tree.ArrayTypeTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.PrimitiveTypeTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.WildcardTree;
import org.apache.camel.tooling.util.JavaSourceFile;
import org.apache.camel.util.StringHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.tooling.util.JavadocHelper.sanitizeDescription;

/**
 * Java source parser that are used for parsing the proxy API class.
 *
 * Implementation note:
 *
 * This parser reads the source with the parser of the JDK, which only parses: a type name is resolved from the imports
 * of the file (and the class loader for on-demand imports), not compiled. The code is specially complex in regards to
 * resolve types from method signatures that use Java generics which can have both type variables or reference to a
 * class (either qualified or not). The type variables can also be bounded (T extends Foo) which further complicate
 * matters. The parser has been built with trial and errors to get it to function and work for the current set of Camel
 * API based components.
 *
 * The parser was also designed to plugin and work with the old parsers that was based on javadoc harvesting. Therefore
 * how it functions and what information it returns is adapted to be as it was with the old parser.
 */
public class JavaSourceParser {

    private static final Logger LOG = LoggerFactory.getLogger(JavaSourceParser.class);

    private String errorMessage;

    private String classDoc;
    private final List<String> methodSignatures = new ArrayList<>();
    private final Map<String, String> methodDocs = new HashMap<>();
    private final Map<String, Map<String, String>> parameterTypes = new LinkedHashMap<>();
    private final Map<String, Map<String, String>> parameterDocs = new LinkedHashMap<>();
    private final Map<String, Map<String, String>> setterMethods = new LinkedHashMap<>();
    private final Map<String, Map<String, String>> setterDocs = new LinkedHashMap<>();

    private final ClassLoader classLoader;

    public JavaSourceParser(ClassLoader classLoader) {
        this.classLoader = classLoader;
    }

    public void parse(InputStream in, String innerClass) throws IOException {
        parse(new String(in.readAllBytes()), innerClass, false);
    }

    public void parse(InputStream in, String innerClass, boolean includeSetters) throws IOException {
        parse(new String(in.readAllBytes()), innerClass, includeSetters);
    }

    public synchronized void parse(String in, String innerClass, boolean includeSetters) {
        JavaSourceFile.JavaType rootClazz = JavaSourceFile.parse(in).getMainType();
        JavaSourceFile.JavaType clazz = rootClazz;

        if (innerClass != null) {
            // we want the inner class from the parent class
            clazz = findInnerClass(rootClazz, innerClass);
            if (clazz == null) {
                errorMessage = "Cannot find inner class " + innerClass + " in class: " + rootClazz.getQualifiedName();
                return;
            }
        }

        LOG.debug("Parsing class: {}", clazz.getQualifiedName());

        classDoc = sanitizeJavaDocValue(clazz.getJavadoc().getCommentSource(), true);
        if (classDoc == null || classDoc.isEmpty()) {
            classDoc = sanitizeJavaDocValue(rootClazz.getJavadoc().getCommentSource(), true);
        }
        if (classDoc != null && classDoc.indexOf('.') > 0) {
            classDoc = StringHelper.before(classDoc, ".");
        }

        for (JavaSourceFile.JavaMethod ms : clazz.getMethods()) {
            String methodName = ms.getName();
            LOG.debug("Parsing method: {}", methodName);

            // should not be constructor and must not be private
            boolean accept = clazz.isInterface() || !ms.isConstructor() && ms.isPublic();
            if (!accept) {
                continue;
            }

            Types types = new Types(rootClazz, clazz, ms, classLoader);

            String doc = sanitizeJavaDocValue(ms.getJavadoc().getCommentSource(), true);
            if (doc != null && doc.indexOf('.') > 0) {
                doc = StringHelper.before(doc, ".");
            }
            if (doc != null && !doc.isEmpty()) {
                methodDocs.put(ms.getName(), doc);
            }

            String result = types.resolveParameterizedType(ms.getReturnType(), false);
            if (result.isEmpty()) {
                result = "void";
            }
            LOG.trace("Parsed return type as: {}", result);

            Map<String, String> docs = new LinkedHashMap<>();
            Map<String, String> args = new LinkedHashMap<>();
            StringBuilder sb = new StringBuilder();
            sb.append("public ").append(result).append(" ").append(ms.getName()).append("(");
            List<JavaSourceFile.JavaParameter> list = ms.getParameters();
            for (int i = 0; i < list.size(); i++) {
                JavaSourceFile.JavaParameter ps = list.get(i);
                String name = ps.name();
                String type = types.resolveParameterizedType(ps.type(), ps.varArgs());
                LOG.trace("Parsing parameter #{} ({} {})", i, type, name);

                sb.append(type);
                sb.append(" ").append(name);
                if (i < list.size() - 1) {
                    sb.append(", ");
                }

                // need documentation for this parameter
                docs.put(name, getJavadocValue(ms, name));
                args.put(name, type);
            }
            sb.append(")");

            Map<String, String> existing = parameterDocs.get(ms.getName());
            if (existing != null) {
                existing.putAll(docs);
            } else {
                parameterDocs.put(ms.getName(), docs);
            }

            String signature = sb.toString();
            methodSignatures.add(signature);
            parameterTypes.put(signature, args);

            docs = new LinkedHashMap<>();
            args = new LinkedHashMap<>();
            if (includeSetters) {
                // special for camel-google which has many API options as optional getter/setter pairs
                // which we need special code to discover and parse due to complex nested class structure
                // in the Google Java SDK.
                String qn = simpleName(ms.getReturnType());
                for (JavaSourceFile.JavaType js2 : clazz.getNestedTypes()) {
                    if (qn.equals(js2.getName())) {
                        addProperties(js2, signature, docs, args);
                    }
                }
            }
            setterMethods.put(signature, args);
            setterDocs.put(signature, docs);
        }
    }

    /**
     * Adds the properties of a nested request class: the non-static fields with a public getter and a public setter.
     */
    private void addProperties(
            JavaSourceFile.JavaType js2, String signature, Map<String, String> docs, Map<String, String> args) {
        for (String propertyName : propertyNames(js2)) {
            LOG.debug("Parsing property: {}", propertyName);

            // should have getter/setter and be public
            JavaSourceFile.JavaMethod accessor = accessor(js2, propertyName);
            JavaSourceFile.JavaField field = js2.getField(propertyName);
            if (accessor == null || !accessor.isPublic() || field == null || field.isStatic()) {
                continue;
            }
            String type = field.getTypeName();
            String setterName = "set" + StringHelper.capitalize(propertyName);
            if (!hasMutator(js2, setterName, field)) {
                JavaSourceFile.JavaMethod m = js2.getMethod(setterName, type);
                if (m == null || !m.isPublic()) {
                    continue;
                }
            }

            // already known
            Map<String, String> oldArgs = parameterTypes.get(signature);
            if (oldArgs.containsKey(propertyName)) {
                LOG.debug("Duplicate property: {}", propertyName);
                continue;
            }

            LOG.debug("Adding new property: {}", propertyName);

            // grab doc from getter
            String doc = sanitizeJavaDocValue(accessor.getJavadoc().getText(), true);
            if (doc != null && doc.indexOf('.') > 0) {
                doc = StringHelper.before(doc, ".");
            }
            if (doc != null && !doc.isEmpty()) {
                docs.put(propertyName, doc);
            }
            args.put(propertyName, type);
        }
    }

    /**
     * The names of the properties of a class: from its getters (no parameter, a return value) and setters (one
     * parameter, no return value), in their order, then from its fields that are not static.
     */
    private static Set<String> propertyNames(JavaSourceFile.JavaType type) {
        Set<String> names = new LinkedHashSet<>();
        for (JavaSourceFile.JavaMethod m : type.getMethods()) {
            String name = m.getName();
            if (m.isConstructor() || name.length() <= 3 || !name.startsWith("get") && !name.startsWith("set")) {
                continue;
            }
            boolean isVoid = isVoid(m);
            int count = m.getParameters().size();
            if (count == 0 && !isVoid || count == 1 && isVoid) {
                names.add(Character.toLowerCase(name.charAt(3)) + name.substring(4));
            }
        }
        for (JavaSourceFile.JavaField f : type.getFields()) {
            if (!f.isStatic()) {
                names.add(f.getName());
            }
        }
        return names;
    }

    private static JavaSourceFile.JavaMethod accessor(JavaSourceFile.JavaType type, String property) {
        String cap = StringHelper.capitalize(property);
        for (JavaSourceFile.JavaMethod m : type.getMethods()) {
            if (m.isConstructor() || isVoid(m) || !m.getParameters().isEmpty()) {
                continue;
            }
            if ("boolean".equals(m.getReturnType().toString()) && m.getName().equals("is" + cap)
                    || m.getName().equals("get" + cap)) {
                return m;
            }
        }
        return null;
    }

    /**
     * Whether the class has a setter of the property with no return value that takes the type of the field.
     */
    private static boolean hasMutator(JavaSourceFile.JavaType type, String setterName, JavaSourceFile.JavaField field) {
        JavaSourceFile file = type.getSourceFile();
        for (JavaSourceFile.JavaMethod m : type.getMethods(setterName, 1)) {
            if (isVoid(m) && file.resolveType(m.getParameterTypes().get(0)).equals(field.getQualifiedType())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isVoid(JavaSourceFile.JavaMethod m) {
        Tree rt = m.getReturnType();
        return rt == null || rt instanceof PrimitiveTypeTree pt && pt.getPrimitiveTypeKind() == TypeKind.VOID;
    }

    /**
     * The simple name of a type without its type arguments, such as {@code Foo} of {@code a.b.Foo<Bar>}.
     */
    private static String simpleName(Tree type) {
        if (type == null) {
            return "";
        }
        String name = JavaSourceFile.removeTypeArguments(type.toString());
        return name.substring(name.lastIndexOf('.') + 1);
    }

    private static JavaSourceFile.JavaType findInnerClass(JavaSourceFile.JavaType rootClazz, String innerClass) {
        String[] parts = innerClass.split("\\$");
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            JavaSourceFile.JavaType nested = rootClazz.getNestedType(part);
            if (nested != null && i < parts.length - 1) {
                rootClazz = nested;
            } else {
                return nested;
            }
        }
        return null;
    }

    /**
     * Resolves the types of the signature of a method to the names used in the generated sources.
     */
    private static final class Types {
        private final JavaSourceFile file;
        private final JavaSourceFile.JavaType rootClazz;
        private final JavaSourceFile.JavaType clazz;
        private final JavaSourceFile.JavaMethod ms;
        private final ClassLoader classLoader;

        Types(JavaSourceFile.JavaType rootClazz, JavaSourceFile.JavaType clazz, JavaSourceFile.JavaMethod ms,
              ClassLoader classLoader) {
            this.file = rootClazz.getSourceFile();
            this.rootClazz = rootClazz;
            this.clazz = clazz;
            this.ms = ms;
            this.classLoader = classLoader;
        }

        /**
         * The type of a parameter or return value. A type variable becomes its bound; the type arguments that are type
         * variables with a bound are replaced by their bound, and the type arguments are removed when one of them is a
         * type variable without a bound (or looks like one).
         */
        String resolveParameterizedType(Tree type, boolean varArgs) {
            if (type == null) {
                return "";
            }
            int dims = 0;
            Tree element = type;
            while (element instanceof ArrayTypeTree at) {
                element = at.getType();
                dims++;
            }
            String answer = resolveType(element);

            if (element instanceof ParameterizedTypeTree pt) {
                // for parameterized types then it can get complex if they are variables (T, T extends Foo etc)
                // or if there are no bounds for these types which we then can't resolve.
                List<? extends Tree> args = pt.getTypeArguments();
                boolean bounds = false;
                boolean found = false;
                for (Tree t : args) {
                    String name = t.toString();
                    if (hasTypeVariableBounds(name)) {
                        bounds = true;
                        // okay now it gets complex as we have a type like T which is a type variable and we need to
                        // resolve that into what base class that is
                        String tn = resolveTypeVariable(name);
                        if (tn != null) {
                            answer = replaceTypeVariable(answer, name, tn);
                            found = true;
                        }
                    }
                }
                if (!bounds && !found) {
                    // it may be T or just java.lang.String, so let see if we can find out if all the types are a
                    // qualified type or only a variable
                    boolean fqn = args.stream().allMatch(t -> {
                        if (t instanceof WildcardTree) {
                            return true;
                        }
                        String name = JavaSourceFile.removeTypeArguments(t.toString());
                        String qualified = file.resolveType(name, classLoader);
                        // if its from java itself then its okay
                        if (qualified.startsWith("java")) {
                            return true;
                        }
                        // okay lets assume its a type variable if the name is upper case only
                        return !isUpperCaseOnly(name) && qualified.indexOf('.') != -1;
                    });
                    if (!fqn) {
                        bounds = true;
                        found = false;
                    }
                }
                if (bounds && !found) {
                    // remove generics we could not resolve that even if we have bounds information
                    answer = file.resolveType(pt.getType().toString(), classLoader);
                }
            } else if (isTypeVariable(answer)) {
                // okay now it gets complex as we have a type like T which is a type variable and we need to resolve
                // that into what base class that is
                String tn = resolveTypeVariable(answer);
                answer = tn != null ? tn : "Object";
            }
            if (varArgs || dims > 0) {
                // the old way with javadoc did not use varargs in the signature, so lets transform this to an array style
                answer = answer + "[]".repeat(Math.max(1, dims));
            }

            // remove java.lang. prefix as it should not be there
            answer = answer.replaceAll("java.lang.", "");
            return answer;
        }

        /**
         * Resolves a type with its type arguments and array dimensions. Type variables and the {@code ?} of a wildcard
         * are kept as-is.
         */
        String resolveType(Tree type) {
            if (type instanceof PrimitiveTypeTree) {
                return type.toString();
            }
            if (type instanceof ArrayTypeTree at) {
                return resolveType(at.getType()) + "[]";
            }
            if (type instanceof WildcardTree wt) {
                if (wt.getBound() == null) {
                    return "?";
                }
                String keyword = wt.getKind() == Tree.Kind.SUPER_WILDCARD ? "? super " : "? extends ";
                return keyword + resolveType(wt.getBound());
            }
            if (type instanceof ParameterizedTypeTree pt) {
                StringJoiner sj = new StringJoiner(", ");
                for (Tree arg : pt.getTypeArguments()) {
                    sj.add(resolveType(arg));
                }
                return resolveType(pt.getType()) + "<" + sj + ">";
            }
            String name = type.toString();
            if (isTypeVariable(name)) {
                return name;
            }
            return resolveTypeName(name);
        }

        /**
         * Resolves a class name: a nested class of the source with a {@code $}, else from the imports.
         */
        private String resolveTypeName(String type) {
            if ("void".equals(type)) {
                return "void";
            }

            // is this an inner class
            if (rootClazz.getNestedType(type) != null) {
                return rootClazz.getBinaryName() + "$" + type;
            }
            if (clazz.getNestedType(type) != null) {
                return clazz.getBinaryName() + "$" + type;
            }
            int dot = type.indexOf('.');
            if (Character.isUpperCase(type.charAt(0)) && dot != -1) {
                // okay its likely a inner class with a nested sub type, so resolving is even more complex
                String parent = type.substring(0, dot);
                String child = type.substring(dot + 1);
                if (rootClazz.getNestedType(parent) != null) {
                    return rootClazz.getBinaryName() + "$" + type.replace('.', '$');
                }
                if (parent.equals(rootClazz.getName())) {
                    if (rootClazz.getNestedType(child) != null) {
                        return rootClazz.getBinaryName() + "$" + child.replace('.', '$');
                    }
                    if (clazz.getNestedType(child) != null) {
                        return clazz.getBinaryName() + "$" + child.replace('.', '$');
                    }
                }
                return file.resolveType(parent, classLoader) + "$" + child;
            }

            // okay attempt to resolve the type
            String resolvedType = file.resolveType(type, classLoader);
            if (resolvedType.indexOf('.') != -1) {
                try {
                    Class.forName(resolvedType, false, classLoader);
                } catch (ClassNotFoundException | LinkageError e) {
                    // Fallback to package if by any chance the previous parsing
                    // returned some type which does not exist in the classpath.
                    String fallbackType = file.getPackage() + "." + type;
                    LOG.info("Class not found for type {}, using instead {}", resolvedType, fallbackType);
                    resolvedType = fallbackType;
                }
            }
            return resolvedType;
        }

        private JavaSourceFile.JavaTypeParameter typeVariable(String name) {
            for (JavaSourceFile.JavaTypeParameter tp : ms.getTypeParameters()) {
                if (tp.name().equals(name)) {
                    return tp;
                }
            }
            for (JavaSourceFile.JavaTypeParameter tp : clazz.getTypeParameters()) {
                if (tp.name().equals(name)) {
                    return tp;
                }
            }
            return null;
        }

        private boolean isTypeVariable(String name) {
            return typeVariable(name) != null;
        }

        private boolean hasTypeVariableBounds(String name) {
            JavaSourceFile.JavaTypeParameter tv = typeVariable(name);
            return tv != null && !tv.bounds().isEmpty();
        }

        /**
         * The qualified name (no type arguments) of the first bound of a type variable, or {@code null}.
         */
        private String resolveTypeVariable(String name) {
            JavaSourceFile.JavaTypeParameter tv = typeVariable(name);
            if (tv != null) {
                for (Tree bound : tv.bounds()) {
                    String bn = file.resolveType(JavaSourceFile.removeTypeArguments(bound.toString()), classLoader);
                    if (!name.equals(bn)) {
                        return bn;
                    }
                }
            }
            return null;
        }
    }

    private static final Pattern NAME = Pattern.compile("[\\w$]+");

    /**
     * Replaces a type variable, such as the {@code T} of {@code Result<T>}, where it is a whole name (not a part of
     * another name).
     */
    private static String replaceTypeVariable(String type, String name, String replacement) {
        Matcher m = NAME.matcher(type);
        StringBuilder sb = new StringBuilder(type.length());
        while (m.find()) {
            boolean qualifiedPart = m.start() > 0 && type.charAt(m.start() - 1) == '.';
            String found = m.group();
            m.appendReplacement(sb, Matcher.quoteReplacement(
                    found.equals(name) && !qualifiedPart ? replacement : found));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String getJavadocValue(JavaSourceFile.JavaMethod ms, String name) {
        String text = ms.getJavadoc().getParamText(name);
        return text != null ? sanitizeJavaDocValue(text, false) : "";
    }

    private static String sanitizeJavaDocValue(String desc, boolean summary) {
        if (desc == null) {
            return null;
        }

        // remove leading/trailing garbage
        desc = desc.trim();
        while (desc.startsWith("\n") || desc.startsWith("}") || desc.startsWith("-") || desc.startsWith("/")) {
            desc = desc.substring(1);
            desc = desc.trim();
        }
        while (desc.endsWith("-") || desc.endsWith("/")) {
            desc = desc.substring(0, desc.length() - 1);
            desc = desc.trim();
        }

        desc = sanitizeDescription(desc, summary);
        if (desc != null) {
            // the descriptions of the API methods go into Java string literals of the generated sources, and keep the
            // text they had before the sanitizer kept double quotes, at signs and backticks
            desc = desc.replace("\"", "").replace("@", "").replace("`", "").replaceAll("\\s+", " ").trim();
        }

        // skip if its just a http link (such as seen in zendesk client)
        if (desc != null && desc.matches("https?:.*")) {
            return null;
        }

        if (desc != null && !desc.isEmpty()) {
            // upper case first letter
            char ch = desc.charAt(0);
            if (Character.isAlphabetic(ch) && !Character.isUpperCase(ch)) {
                desc = Character.toUpperCase(ch) + desc.substring(1);
            }
            // remove ending dot if there is the text is just alpha or whitespace
            boolean removeDot = true;
            char[] arr = desc.toCharArray();
            for (int i = 0; i < arr.length; i++) {
                ch = arr[i];
                boolean accept = Character.isAlphabetic(ch) || Character.isWhitespace(ch) || ch == '\''
                        || ch == '-' || ch == '_';
                boolean last = i == arr.length - 1;
                accept |= last && ch == '.';
                if (!accept) {
                    removeDot = false;
                    break;
                }
            }
            if (removeDot && desc.endsWith(".")) {
                desc = desc.substring(0, desc.length() - 1);
            }
            desc = desc.trim();
        }
        return desc;
    }

    private static boolean isUpperCaseOnly(String name) {
        for (int i = 0; i < name.length(); i++) {
            if (!Character.isUpperCase(name.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    public void reset() {
        methodSignatures.clear();
        parameterDocs.clear();
        parameterTypes.clear();
        setterDocs.clear();
        setterMethods.clear();
        methodDocs.clear();
        errorMessage = null;
        classDoc = null;
    }

    /**
     * Contains the error message if parsing failed
     */
    public String getErrorMessage() {
        return errorMessage;
    }

    /**
     * Contains all the method signatures, such as: public String addUser(int userId, String name)
     */
    public List<String> getMethodSignatures() {
        return methodSignatures;
    }

    /**
     * Parameter types for every method
     *
     * The key is the method signature, the inner map has key = parameter name, value = parameter type
     */
    public Map<String, Map<String, String>> getParameterTypes() {
        return parameterTypes;
    }

    /**
     * Documentation for every method and their arguments (parameters).
     *
     * The key is the method name, the inner map has key = parameter name, value = documentation
     */
    public Map<String, Map<String, String>> getParameterDocs() {
        return parameterDocs;
    }

    /**
     * Documentation for the class (api description)
     */
    public String getClassDoc() {
        return classDoc;
    }

    /**
     * Documentation for every method
     *
     * The key is the method name, the value is the documentation
     */
    public Map<String, String> getMethodDocs() {
        return methodDocs;
    }

    public Map<String, Map<String, String>> getSetterMethods() {
        return setterMethods;
    }

    public Map<String, Map<String, String>> getSetterDocs() {
        return setterDocs;
    }
}
