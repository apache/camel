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

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JavaSourceFileTest {

    private static final String SOURCE = """
            package org.example;

            import java.util.List;
            import java.util.Map;
            import org.apache.camel.spi.Metadata;

            /**
             * A sample with {@link Foo} and {@link Foo#bar(String, int) a label}. Uses {@code a  b}.
             *
             * <p>Second paragraph.
             *
             * @see Other
             */
            public class Sample extends Base<String> {

                public static final String NAME = "sample";

                /** The names. */
                @Metadata(description = "The names of the" + " sample", defaultValue = "a,b", secret = true)
                private List<String> names;
                private String text = "a\\"b";
                private long timeout = 0x10L;
                private byte[] data;
                private Map.Entry<String, String> entry;
                private ClassValue<String> cache;

                /**
                 * Sets the names, see {@link #setText(String, int)}.
                 *
                 * @param names the names
                 */
                public void setNames(List<String> names) {
                }

                public void setData(byte... data) {
                }

                /** One line **/
                public void oneLine() {
                }

                public static class Builder {
                }
            }

            enum Kind {
                /** The first. */
                @Deprecated
                FIRST,
                SECOND;

                private int value;
            }
            """;

    @Test
    void readsTypes() {
        JavaSourceFile file = JavaSourceFile.parse(SOURCE);
        assertThat(file.getPackage()).isEqualTo("org.example");
        assertThat(file.getTypes()).extracting(JavaSourceFile.JavaType::getName).containsExactly("Sample", "Kind");

        JavaSourceFile.JavaType type = file.getMainType();
        assertThat(type.getQualifiedName()).isEqualTo("org.example.Sample");
        assertThat(type.getSuperType()).isEqualTo("org.example.Base");
        assertThat(type.getNestedTypes()).extracting(JavaSourceFile.JavaType::getQualifiedName)
                .containsExactly("org.example.Sample.Builder");
        assertThat(type.getNestedType("Builder").getBinaryName()).isEqualTo("org.example.Sample$Builder");
    }

    @Test
    void resolvesTypesFromTheImports() {
        JavaSourceFile.JavaType type = JavaSourceFile.parse(SOURCE).getMainType();
        assertThat(type.getField("names").getQualifiedType()).isEqualTo("java.util.List");
        assertThat(type.getField("names").getSimpleType()).isEqualTo("List");
        assertThat(type.getField("text").getQualifiedType()).isEqualTo("java.lang.String");
        assertThat(type.getField("timeout").getQualifiedType()).isEqualTo("long");
        assertThat(type.getField("data").getQualifiedType()).isEqualTo("byte");
        assertThat(type.getField("data").getSimpleType()).isEqualTo("byte[]");
        assertThat(type.getField("data").isArray()).isTrue();
        assertThat(type.getField("entry").getQualifiedType()).isEqualTo("java.util.Map.Entry");
        assertThat(type.getField("cache").getQualifiedType()).isEqualTo("java.lang.ClassValue");
    }

    @Test
    void readsFields() {
        JavaSourceFile.JavaType type = JavaSourceFile.parse(SOURCE).getMainType();
        assertThat(type.getField("NAME").isStatic()).isTrue();
        assertThat(type.getField("NAME").isFinal()).isTrue();
        assertThat(type.getField("NAME").getInitializer()).isEqualTo("sample");
        assertThat(type.getField("names").isStatic()).isFalse();
        assertThat(type.getField("names").getInitializer()).isNull();
        assertThat(type.getField("text").getInitializer()).isEqualTo("a\"b");
        assertThat(type.getField("timeout").getInitializer()).isEqualTo("0x10L");
    }

    @Test
    void readsAnnotations() {
        JavaSourceFile.JavaField names = JavaSourceFile.parse(SOURCE).getMainType().getField("names");
        JavaSourceFile.JavaAnnotation metadata = names.getAnnotation("org.apache.camel.spi.Metadata");
        assertThat(metadata).isNotNull();
        // the parser joins the string literals
        assertThat(metadata.getStringValue("description")).isEqualTo("The names of the sample");
        assertThat(metadata.getStringValue("defaultValue")).isEqualTo("a,b");
        assertThat(metadata.getStringValue("secret")).isEqualTo("true");
        assertThat(metadata.getStringValue("enums")).isNull();
        assertThat(names.getAnnotation("Deprecated")).isNull();
    }

    @Test
    void findsMethods() {
        JavaSourceFile.JavaType type = JavaSourceFile.parse(SOURCE).getMainType();
        assertThat(type.getMethod("setNames", "java.util.List")).isNotNull();
        assertThat(type.getMethod("setNames", "java.lang.String")).isNull();
        // a varargs parameter is an array
        assertThat(type.getMethod("setData", "byte[]")).isNotNull();
        assertThat(type.getMethods("oneLine", 0)).hasSize(1);
        assertThat(type.getMethods("oneLine", 1)).isEmpty();
    }

    @Test
    void readsJavadoc() {
        JavaSourceFile.JavaType type = JavaSourceFile.parse(SOURCE).getMainType();
        assertThat(type.getJavadoc().getFullText()).isEqualTo(
                "A sample with {@link Foo} and {@link Foo#bar(String,int) a label}. Uses {@code a b}. <p>Second paragraph.\n"
                                                              + "@see Other");
        assertThat(type.getJavadoc().getText()).isEqualTo(
                "A sample with {@link Foo} and {@link Foo#bar(String,int) a label}. Uses {@code a b}. <p>Second paragraph.");
        assertThat(type.getJavadoc().getDescriptionSource()).isEqualTo(
                "A sample with {@link Foo} and {@link Foo#bar(String, int) a label}. Uses {@code a  b}.\n\n<p>Second paragraph.");

        JavaSourceFile.JavaMethod setter = type.getMethod("setNames", "List");
        assertThat(setter.getJavadoc().getFullText())
                .isEqualTo("Sets the names, see {@link #setText(String,int)}.\n@param names the names");
        assertThat(JavadocHelper.sanitizeDescription(setter.getJavadoc().getFullText(), false))
                .isEqualTo("Sets the names, see setText(String,int).");

        assertThat(type.getMethods("oneLine", 0).get(0).getJavadoc().getFullText()).isEqualTo("One line");
        assertThat(type.getMethods("oneLine", 0).get(0).getJavadoc().getDescriptionSource()).isEqualTo("One line");

        JavaSourceFile.Javadoc none = type.getMethod("setData", "byte[]").getJavadoc();
        assertThat(none.exists()).isFalse();
        assertThat(none.getFullText()).isEmpty();
        assertThat(none.getDescriptionSource()).isNull();
    }

    @Test
    void readsEnumConstants() {
        JavaSourceFile.JavaType kind = JavaSourceFile.parse(SOURCE).getTypes().get(1);
        assertThat(kind.isEnum()).isTrue();
        assertThat(kind.getEnumConstants()).extracting(JavaSourceFile.JavaField::getName).containsExactly("FIRST", "SECOND");
        assertThat(kind.getFields()).extracting(JavaSourceFile.JavaField::getName).containsExactly("value");
        assertThat(kind.getEnumConstant("FIRST").getJavadoc().getFullText()).isEqualTo("The first.");
        assertThat(kind.getEnumConstant("FIRST").getAnnotation("java.lang.Deprecated")).isNotNull();
    }

    @Test
    void readsImportsAndAnnotationNames() {
        JavaSourceFile file = JavaSourceFile.parse("""
                package org.example;

                import static java.util.Objects.*;
                import java.util.*;
                import org.apache.camel.spi.Metadata;

                @Metadata
                @Deprecated
                @Other
                public class Sample {
                }
                """);
        assertThat(file.getErrors()).isEmpty();
        // a static on-demand import brings members, not types
        assertThat(file.getWildcardImports()).containsExactly("java.util");
        assertThat(file.getMainType().getAnnotations()).extracting(JavaSourceFile.JavaAnnotation::getQualifiedName)
                .containsExactly("org.apache.camel.spi.Metadata", "java.lang.Deprecated", "java.util.Other");
    }

    @Test
    void keepsTheSyntaxErrors() {
        JavaSourceFile file = JavaSourceFile.parse("package org.example;\n@Metadata(description = \"x\")\n");
        assertThat(file.getErrors()).hasSize(1);
        assertThat(file.getErrors().get(0)).startsWith("line 3: ");
        assertThat(file.getTypes()).isEmpty();
        assertThat(JavaSourceFile.parse(SOURCE).getErrors()).isEmpty();
    }
}
