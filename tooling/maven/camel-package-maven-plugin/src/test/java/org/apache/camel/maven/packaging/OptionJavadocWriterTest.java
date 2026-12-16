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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.apache.camel.maven.packaging.OptionJavadocWriter.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class OptionJavadocWriterTest {

    private static final String SOURCE = """
            package org.foo;

            public class FooDefinition {

                /**
                 * Old text of the header.
                 */
                @Metadata
                public static final String HEADER = "CamelFoo";

                private String size;

                /**
                 * Old text that says something else.
                 *
                 * When parallel processing is enabled, more old text.
                 *
                 * @return the builder
                 */
                public FooDefinition parallelProcessing() {
                    return parallelProcessing(true);
                }

                /**
                 * Old text that says something else.
                 *
                 * @param  parallelProcessing whether to process in parallel
                 * @return                    the builder
                 */
                public FooDefinition parallelProcessing(boolean parallelProcessing) {
                    return this;
                }

                /**
                 * A builder with two parameters is not an option.
                 */
                public FooDefinition parallelProcessing(boolean parallelProcessing, int threads) {
                    return this;
                }

                /**
                 * Old text of the builder that takes the strategy itself.
                 */
                public FooDefinition aggregationStrategy(AggregationStrategy aggregationStrategy) {
                    return this;
                }

                /**
                 * Old text of the builder that returns a clause.
                 */
                public AggregationStrategyClause<FooDefinition> aggregationStrategy() {
                    return null;
                }

                /**
                 * Old text of the builder that takes a list.
                 */
                public FooDefinition aggregationStrategy(java.util.List<String> aggregationStrategies) {
                    return this;
                }

                /**
                 * Old text of the builder that takes a reference.
                 */
                public FooDefinition aggregationStrategy(String aggregationStrategy) {
                    return this;
                }

                /** Old single line text. */
                public void setSize(String size) {
                    this.size = size;
                }

                public String getSize() {
                    return size;
                }

                public static class Nested {

                    public void setName(String name) {
                    }
                }

                public enum Headers {
                    /**
                     * Old text of the constant.
                     */
                    FIRST,
                    SECOND
                }
            }
            """;

    private final OptionJavadocWriter writer = new OptionJavadocWriter();

    @Test
    void replacesTheDescriptionAndKeepsTheTags() {
        writer.addBuilder("org.foo.FooDefinition", "parallelProcessing",
                "If enabled then processing each split message occurs concurrently.", Set.of("String", "boolean"));
        writer.add("org.foo.FooDefinition", Kind.SETTER, "setSize", "The size of the foo.");
        writer.add("org.foo.FooDefinition", Kind.FIELD, "HEADER", "The name of the foo.");

        String out = writer.update(SOURCE);

        assertThat(out).contains("""
                    /**
                     * The name of the foo.
                     */
                    @Metadata
                    public static final String HEADER = "CamelFoo";
                """)
                .contains("""
                            /**
                             * If enabled then processing each split message occurs concurrently.
                             *
                             * @return the builder
                             */
                            public FooDefinition parallelProcessing() {
                        """)
                .contains("""
                            /**
                             * If enabled then processing each split message occurs concurrently.
                             *
                             * @param  parallelProcessing whether to process in parallel
                             * @return                    the builder
                             */
                            public FooDefinition parallelProcessing(boolean parallelProcessing) {
                        """)
                .contains("""
                            /**
                             * The size of the foo.
                             */
                            public void setSize(String size) {
                        """)
                // not an option: left alone
                .contains("A builder with two parameters is not an option.")
                .doesNotContain("Old text of the header").doesNotContain("Old text that says")
                .doesNotContain("more old text")
                .doesNotContain("Old single line")
                // the getter has no Javadoc, and none is added
                .contains("    }\n\n    public String getSize() {");
    }

    @Test
    void removesTheJavadocOfTheGetters() {
        String source = """
                package org.foo;

                public class FooConfiguration {

                    private String name;
                    private boolean enabled;
                    @Metadata(deprecationNote = "Use something else.")
                    private int size;
                    @Deprecated
                    private String old;
                    private boolean auto;
                    private String other;

                    /**
                     * The old text of the getter.
                     *
                     * @return the name
                     * @since  4.23
                     */
                    public String getName() {
                        return name;
                    }

                    public void setName(String name) {
                        this.name = name;
                    }

                    /**
                     * Whether it is enabled.
                     */
                    @Deprecated
                    public boolean isEnabled() {
                        return enabled;
                    }

                    public void setEnabled(boolean enabled) {
                        this.enabled = enabled;
                    }

                    /**
                     * The old size.
                     *
                     * @return     the size
                     * @deprecated use something else
                     */
                    @Deprecated
                    public int getSize() {
                        return size;
                    }

                    public void setSize(int size) {
                        this.size = size;
                    }

                    /**
                     * @deprecated use the new one
                     */
                    @Deprecated
                    public String getOld() {
                        return old;
                    }

                    public void setOld(String old) {
                        this.old = old;
                    }

                    public boolean isAuto() {
                        return auto;
                    }

                    /**
                     * @deprecated use isAuto()
                     */
                    @Deprecated
                    public boolean getAuto() {
                        return auto;
                    }

                    public void setAuto(boolean auto) {
                        this.auto = auto;
                    }

                    /**
                     * An option without a setter keeps it.
                     */
                    public String getOther() {
                        return other;
                    }

                    /**
                     * Not a getter.
                     */
                    public String getName(String prefix) {
                        return prefix + name;
                    }

                    /**
                     * Computed from the option, not its getter.
                     */
                    public boolean isName() {
                        return name != null;
                    }
                }
                """;
        writer.add("org.foo.FooConfiguration", Kind.SETTER, "setName", "The name.", true);
        writer.add("org.foo.FooConfiguration", Kind.SETTER, "setEnabled", "Whether to enable it.", true);
        writer.add("org.foo.FooConfiguration", Kind.SETTER, "setSize", "The size.", true);
        writer.add("org.foo.FooConfiguration", Kind.SETTER, "setOld", "The old option.", true);
        writer.add("org.foo.FooConfiguration", Kind.SETTER, "setAuto", "Whether it is automatic.", true);

        String out = writer.update(source);

        // the whole Javadoc of a getter goes, its tags too, but @since (written as the formatter does once it is no
        // longer aligned with @return)
        assertThat(out).doesNotContain("The old text of the getter").doesNotContain("@return the name")
                .doesNotContain("Whether it is enabled.").doesNotContain("The old size")
                .doesNotContain("use something else")
                .contains("""
                            private String other;

                            /**
                             * @since 4.23
                             */
                            public String getName() {
                        """)
                .contains("""
                            }

                            @Deprecated
                            public boolean isEnabled() {
                        """)
                // the reason of the deprecation is in the deprecationNote of the option
                .contains("""
                            }

                            @Deprecated
                            public int getSize() {
                        """)
                // or it would be lost: the getter keeps its Javadoc, which strict mode reports
                .contains("""
                            /**
                             * @deprecated use the new one
                             */
                            @Deprecated
                            public String getOld() {
                        """);
        assertThat(writer.deprecatedWithoutNote()).containsExactly("org.foo.FooConfiguration#getOld");
        // a getter deprecated in favour of another, while the option is not deprecated, keeps its Javadoc
        assertThat(out).contains("""
                    /**
                     * @deprecated use isAuto()
                     */
                    @Deprecated
                    public boolean getAuto() {
                """)
                .contains("""
                            /**
                             * The name.
                             */
                            public void setName(String name) {
                        """)
                .contains("An option without a setter keeps it.").contains("Not a getter.")
                .contains("Computed from the option, not its getter.");
        // a second run changes nothing
        assertThat(writer.update(out)).isEqualTo(out);
    }

    @Test
    void builderThatTakesAnObjectKeepsItsJavadoc() {
        writer.addBuilder("org.foo.FooDefinition", "aggregationStrategy", "Reference to the AggregationStrategy to use.",
                Set.of("String"));

        String out = writer.update(SOURCE);

        assertThat(out).contains("Old text of the builder that takes the strategy itself.")
                .contains("Old text of the builder that takes a list.")
                .contains("Old text of the builder that returns a clause.")
                .doesNotContain("Old text of the builder that takes a reference.")
                .contains("""
                            /**
                             * Reference to the AggregationStrategy to use.
                             */
                            public FooDefinition aggregationStrategy(String aggregationStrategy) {
                        """);
    }

    @Test
    void builderOfANestedBuilderClass() {
        String source = """
                package org.foo;

                public class FooDataFormat {

                    private String prettyPrint;

                    public static class Builder {

                        /**
                         * Old text of the builder.
                         * <p>
                         * Is by default false.
                         */
                        public Builder prettyPrint(String prettyPrint) {
                            return this;
                        }
                    }

                    protected abstract static class AbstractBuilder<T extends AbstractBuilder<T>> {

                        /**
                         * Old text of the generic builder.
                         */
                        public T prettyPrint(boolean prettyPrint) {
                            return (T) this;
                        }
                    }
                }
                """;
        writer.addBuilder("org.foo.FooDataFormat$Builder", "prettyPrint", "To enable pretty printing.",
                Set.of("String", "boolean"));
        writer.addBuilder("org.foo.FooDataFormat$AbstractBuilder", "prettyPrint", "To enable pretty printing.",
                Set.of("String", "boolean"));

        String out = writer.update(source);

        assertThat(out).doesNotContain("Old text").contains("""
                        /**
                         * To enable pretty printing.
                         */
                        public Builder prettyPrint(String prettyPrint) {
                """).contains("""
                        /**
                         * To enable pretty printing.
                         */
                        public T prettyPrint(boolean prettyPrint) {
                """);
    }

    @Test
    void sameOutputWhenRunAgain() {
        writer.addBuilder("org.foo.FooDefinition", "parallelProcessing",
                "If enabled then processing each split message occurs concurrently.", Set.of("String", "boolean"));
        writer.add("org.foo.FooDefinition", Kind.SETTER, "setSize", "The size of the foo.");

        String once = writer.update(SOURCE);
        assertThat(writer.update(once)).isEqualTo(once);
    }

    @Test
    void keepsTheLineEndsOfTheFile() {
        writer.add("org.foo.FooDefinition", Kind.SETTER, "setSize", "The size of the foo.");
        writer.add("org.foo.FooDefinition", Kind.FIELD, "HEADER", "The name of the foo, which is a header of the message.");
        String crlf = SOURCE.replace("\n", "\r\n");

        String out = writer.update(crlf);

        assertThat(out).contains("The size of the foo.").doesNotContain("Old single line")
                .doesNotContainPattern("[^\r]\n");
        assertThat(out.replace("\r\n", "\n")).isEqualTo(writer.update(SOURCE));
        assertThat(writer.update(out)).isEqualTo(out);
    }

    @Test
    void fileWithNothingToChangeIsLeftAsItIs() {
        writer.add("org.foo.Other", Kind.SETTER, "setSize", "The size of the foo.");
        // mixed line ends, nothing to change
        String mixed = SOURCE.replaceFirst("\n", "\r\n");

        assertThat(writer.update(mixed)).isSameAs(mixed);
    }

    @Test
    void javadocWithCommentStartInItsText() {
        // a Javadoc that has /* in its text is still found, and not added again on the next run
        String source = """
                package org.foo;

                public class FooConfiguration {

                    private String files;

                    /**
                     * Old text of the files, such as /var/app/secret/*.properties.
                     */
                    public void setFiles(String files) {
                        this.files = files;
                    }
                }
                """;
        writer.add("org.foo.FooConfiguration", Kind.SETTER, "setFiles", "The files, such as /var/app/secret/*.properties.",
                true);

        String once = writer.update(source);
        assertThat(once).contains("""
                    /**
                     * The files, such as /var/app/secret/*.properties.
                     */
                    public void setFiles(String files) {
                """).doesNotContain("Old text");
        assertThat(once.split("/\\*\\*", -1)).hasSize(2);
        assertThat(writer.update(once)).isEqualTo(once);
    }

    @Test
    void nothingToDo() {
        assertThat(writer.update(SOURCE)).isEqualTo(SOURCE);
    }

    @Test
    void addsMissingJavadocOnlyWhenAsked() {
        writer.add("org.foo.FooDefinition$Nested", Kind.SETTER, "setName", "The name.");
        assertThat(writer.update(SOURCE)).isEqualTo(SOURCE);

        OptionJavadocWriter adding = new OptionJavadocWriter();
        adding.add("org.foo.FooDefinition$Nested", Kind.SETTER, "setName", "The name.", true);
        assertThat(adding.update(SOURCE)).contains("""
                    public static class Nested {

                        /**
                         * The name.
                         */
                        public void setName(String name) {
                """);
    }

    @Test
    void enumConstant() {
        writer.add("org.foo.FooDefinition$Headers", Kind.FIELD, "FIRST", "The first header.", true);
        writer.add("org.foo.FooDefinition$Headers", Kind.FIELD, "SECOND", "The second header.", true);

        assertThat(writer.update(SOURCE)).contains("""
                        /**
                         * The first header.
                         */
                        FIRST,
                        /**
                         * The second header.
                         */
                        SECOND
                """);
    }

    @Test
    void differentDescriptionsForTheSameMemberLeaveItAlone() {
        writer.add("org.foo.FooDefinition", Kind.SETTER, "setSize", "The size of the foo.");
        writer.add("org.foo.FooDefinition", Kind.SETTER, "setSize", "The size of the bar.");

        assertThat(writer.update(SOURCE)).isEqualTo(SOURCE);
        assertThat(writer.conflicts()).containsExactly("org.foo.FooDefinition#setSize");
    }

    @Test
    void removesAnImportOnlyTheOldJavadocUsed() {
        String source = """
                package org.foo;

                import org.apache.camel.Message;
                import org.apache.camel.Exchange;
                import org.apache.camel.Processor;

                public class FooDefinition {

                    /**
                     * The header of the {@link Message} with the {@link Processor}.
                     */
                    public void setHeader(String header) {
                    }

                    /**
                     * The {@link Processor} to use.
                     */
                    public void setProcessor(Processor processor) {
                    }

                    public void process(Exchange exchange) {
                    }
                }
                """;
        writer.add("org.foo.FooDefinition", Kind.SETTER, "setHeader", "The name of the header.");

        String out = writer.update(source);

        assertThat(out).doesNotContain("import org.apache.camel.Message;")
                .contains("import org.apache.camel.Exchange;\nimport org.apache.camel.Processor;\n")
                .contains(" * The name of the header.");
    }

    @Test
    void wrapsAtTheLineLength() {
        String text = "word ".repeat(60).trim();
        String javadoc = OptionJavadocWriter.javadoc("    ", text, List.of());
        String[] lines = javadoc.split("\n");
        assertThat(lines).allSatisfy(line -> assertThat(line.length()).isLessThanOrEqualTo(120));
        // filled greedily: after the 7 characters of "     * ", 22 words of 4 characters fit (116), 23 do not (121)
        assertThat(lines[1]).isEqualTo("     * " + "word ".repeat(21) + "word");
        assertThat(lines[lines.length - 1]).isEqualTo("     */");
    }

    @Test
    void paragraphs() {
        String javadoc = OptionJavadocWriter.javadoc("", "First paragraph.\n\nSecond\nparagraph.", List.of());
        assertThat(javadoc).isEqualTo("""
                /**
                 * First paragraph.
                 *
                 * Second paragraph.
                 */""");
    }

    @Test
    void escapesPlainText() {
        assertThat(OptionJavadocWriter.escape("Use <name> & @Foo, not a*/b or me@host"))
                .isEqualTo("Use &lt;name&gt; &amp; &#64;Foo, not a*&#47;b or me@host");
    }

    @Test
    void keepsCharacterEntities() {
        // the catalog text can have entities already, such as to keep ** from being bold in AsciiDoc
        assertThat(OptionJavadocWriter.escape("camel validate &lt;file&gt; with &#42;&#42;/&#x2A;.yaml, R&D & co"))
                .isEqualTo("camel validate &lt;file&gt; with &#42;&#42;/&#x2A;.yaml, R&amp;D &amp; co");
    }

    @Test
    void codeSpans() {
        assertThat(OptionJavadocWriter.escape("A `Long` or a `java.util.Date<T>`, see `two words` and `{x}`"))
                .isEqualTo("A {@code Long} or a {@code java.util.Date<T>}, see `two words` and `{x}`");
    }

    @Test
    void blockTags() {
        assertThat(OptionJavadocWriter.blockTags("""
                 * Description.
                 *
                 * @param  name the name
                 *              which wraps
                 * @deprecated  use bar
                 *
                """)).containsExactly("@param  name the name", "             which wraps", "@deprecated  use bar");
    }

    @Test
    void writesTheSourceFiles(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("org/foo/FooDefinition.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, SOURCE);
        writer.add("org.foo.FooDefinition", Kind.SETTER, "setSize", "The size of the foo.");
        writer.add("org.foo.FooDefinition$Nested", Kind.SETTER, "setName", "The name.");
        writer.add("org.foo.Missing", Kind.SETTER, "setName", "The name.");

        List<Path> changed = writer.write(c -> dir.resolve(c.replace('.', '/') + ".java"));

        assertThat(changed).containsExactly(file);
        assertThat(Files.readString(file)).contains(" * The size of the foo.");
        assertThat(writer.write(c -> dir.resolve(c.replace('.', '/') + ".java"))).isEmpty();
    }
}
