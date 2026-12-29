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

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AsciiDocToMarkdownTest {

    private final AsciiDocToMarkdown converter
            = new AsciiDocToMarkdown(target -> UpgradeGuideParser.url("camel-4x-upgrade-guide-4_22", target));

    @Test
    void inlineMarkup() {
        assertThat(converter.convert("A *bold* word, `*code*`, `+literal+`, `++$simple{x}++` and 2 * 3 * 4."))
                .isEqualTo("A **bold** word, `*code*`, `literal`, `$simple{x}` and 2 * 3 * 4.");
    }

    @Test
    void links() {
        assertThat(converter.convert("See xref:components::kafka-component.adoc[Kafka], xref:security.adoc#_a_b[Security],\n"
                                     + "https://x.org/a[X], link:https://y.org[Y] and <<_jackson_3,Jackson 3>>."))
                .isEqualTo("See [Kafka](https://camel.apache.org/components/next/kafka-component.html), "
                           + "[Security](https://camel.apache.org/manual/security.html#_a_b),\n"
                           + "[X](https://x.org/a), [Y](https://y.org) and "
                           + "[Jackson 3](https://camel.apache.org/manual/camel-4x-upgrade-guide-4_22.html#_jackson_3).");
        assertThat(converter.convert("xref:components:eips:split-eip.adoc[Split]"))
                .isEqualTo("[Split](https://camel.apache.org/components/next/eips/split-eip.html)");
        assertThat(converter.convert("xref:next@components:others:x.adoc[X]"))
                .isEqualTo("[X](https://camel.apache.org/components/next/others/x.html)");
    }

    @Test
    void sourceBlockKeepsItsContent() {
        assertThat(converter.convert("Before:\n[source, xml]\n----\n<a>*b*</a>\n// after\n\n=== x\n----\nAfter"))
                .isEqualTo("Before:\n\n```xml\n<a>*b*</a>\n// after\n\n=== x\n```\n\nAfter");
        assertThat(converter.convert("----\na\n----")).isEqualTo("```\na\n```");
    }

    @Test
    void sourceBlockWithBlockTitle() {
        assertThat(converter.convert(".Before (old)\n[source,java]\n----\na();\n----"))
                .isEqualTo("**Before (old)**\n\n```java\na();\n```");
    }

    @Test
    void lists() {
        assertThat(converter
                .convert("Changes:\n\n* one\n  goes on\n** nested\n* two\n+\n[source,java]\n----\na();\n----\n. first"))
                // another marker is a list in the item, as Asciidoctor has it
                .isEqualTo("Changes:\n\n- one\n  goes on\n  - nested\n- two\n\n  ```java\n  a();\n  ```\n  1. first");
    }

    @Test
    void admonitions() {
        assertThat(converter.convert("NOTE: Take\ncare.")).isEqualTo("> **NOTE:** Take\n> care.");
        assertThat(converter.convert("[IMPORTANT]\n====\nOne.\n\nTwo.\n===="))
                .isEqualTo("> **IMPORTANT:** One.\n>\n> Two.");
    }

    @Test
    void tabs() {
        assertThat(converter.convert("[tabs]\n====\nXML::\n+\n[source,xml]\n----\n<a/>\n----\nYAML::\n+\n"
                                     + "[source,yaml]\n----\na: b\n----\n===="))
                .isEqualTo("**XML**\n\n```xml\n<a/>\n```\n\n**YAML**\n\n```yaml\na: b\n```");
    }

    @Test
    void tables() {
        // one row per line
        assertThat(converter.convert("[options=\"header\"]\n|===\n| Old | New\n| `a` | b \\| c\n|==="))
                .isEqualTo("| Old | New |\n| --- | --- |\n| `a` | b \\| c |");
        // one cell per line, and a cell of several lines
        assertThat(converter.convert("[cols=\"1,1\"]\n|===\n| Old | New\n\n| a\n| b\ngoes on\n|==="))
                .isEqualTo("| Old | New |\n| --- | --- |\n| a | b goes on |");
        // no header
        assertThat(converter.convert("|===\n| a | b\n| c | d\n|==="))
                .isEqualTo("|   |   |\n| --- | --- |\n| a | b |\n| c | d |");
    }

    @Test
    void tableThatMarkdownCannotHold() {
        assertThat(converter.convert("[cols=\"1,1\"]\n|===\n| Old | New\n\n| a\na|\n* b\n* c\n|==="))
                .isEqualTo("```asciidoc\n|===\n| Old | New\n\n| a\na|\n* b\n* c\n|===\n```");
    }

    @Test
    void commentsAreLeftOut() {
        assertThat(converter.convert("// upgrade-guide-change: 4.24/x\nText")).isEqualTo("Text");
    }

    /** The ids are those of the pages on camel.apache.org, which Asciidoctor renders. */
    @Test
    void anchorsAsAsciidoctor() {
        assertThat(AsciiDocToMarkdown.anchor("Upgrading from 4.22.3 to 4.22.4")).isEqualTo("_upgrading_from_4_22_3_to_4_22_4");
        assertThat(AsciiDocToMarkdown.anchor("camel-main - an explicit useGlobalSslContextParameters=false is honoured"))
                .isEqualTo("_camel_main_an_explicit_useglobalsslcontextparametersfalse_is_honoured");
        assertThat(AsciiDocToMarkdown.anchor("camel-xml-io-dsl, camel-yaml-dsl - script beans: scriptLanguage attribute,"
                                             + " beanType removed"))
                .isEqualTo("_camel_xml_io_dsl_camel_yaml_dsl_script_beans_scriptlanguage_attribute_beantype_removed");
        assertThat(AsciiDocToMarkdown.anchor("Upgrading Camel 4.21 to 4.22")).isEqualTo("_upgrading_camel_4_21_to_4_22");
    }
}
