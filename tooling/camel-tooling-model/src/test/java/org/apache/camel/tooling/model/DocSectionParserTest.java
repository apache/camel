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
package org.apache.camel.tooling.model;

import java.util.List;

import org.apache.camel.tooling.model.DocSectionParser.Section;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DocSectionParserTest {

    private static final String PAGE = String.join("\n",
            "= Mail Component",
            ":doctitle: Mail",
            "",
            "The mail component.",
            "",
            "== Usage",
            "",
            "How to use the *mail* component, e.g. with xref:manual::endpoint.adoc[endpoints]. More text.",
            "",
            "[[ssl]]",
            "[summary=\"TLS for imaps, pop3s and smtps: sslContextParameters, or \\\"mail.*\\\" properties\",summary-hash=deadbeef]",
            "=== SSL support",
            "",
            "Use sslContextParameters.",
            "",
            "==== Using the JSSE Configuration Utility",
            "",
            "----",
            "== not a heading in a listing",
            "----",
            "",
            "=== Legacy ===",
            "",
            "|===",
            "| a | b",
            "|===",
            "",
            "== {doctitle} examples",
            "",
            "Examples.");

    @Test
    void sectionsHaveTheirParentSummaryAndCleanTitle() {
        List<Section> sections = DocSectionParser.parse(PAGE);
        assertThat(sections).extracting(Section::title).containsExactly(
                "Usage", "SSL support", "Using the JSSE Configuration Utility", "Legacy", "Mail examples");
        assertThat(sections).extracting(Section::parent).containsExactly(
                null, "Usage", "SSL support", "Usage", null);

        Section ssl = sections.get(1);
        assertThat(ssl.summary()).isEqualTo("TLS for imaps, pop3s and smtps: sslContextParameters, or \"mail.*\" properties");
        assertThat(ssl.summaryHash()).isEqualTo("deadbeef");
        assertThat(ssl.line()).isEqualTo(12);
        // the summary line is not text of the section, nor of the section before it
        assertThat(ssl.text()).startsWith("=== SSL support").contains("JSSE").doesNotContain("summary=");
        assertThat(ssl.own()).doesNotContain("JSSE");
        Section usage = sections.get(0);
        assertThat(usage.own()).doesNotContain("[[ssl]]", "summary=");
        assertThat(usage.text()).contains("=== SSL support").doesNotContain("summary=");
        assertThat(usage.size()).isEqualTo(usage.text().length());
    }

    @Test
    void theTitleHasNoAnchors() {
        List<Section> sections = DocSectionParser.parse(String.join("\n",
                "= Page", "", "[[_new_id]]", "== [[_old_id]][[_older_id]]Example", "", "Text.", "",
                "=== Authenticating [[Auth]]", "", "More."));
        assertThat(sections).extracting(Section::title).containsExactly("Example", "Authenticating");
        assertThat(sections.get(1).parent()).isEqualTo("Example");
    }

    @Test
    void aSummaryIsStaleWhenTheOwnTextChanged() {
        Section ssl = DocSectionParser.parse(PAGE).get(1);
        // written with another hash
        assertThat(ssl.stale()).isTrue();

        String fresh = PAGE.replace("summary-hash=deadbeef", "summary-hash=" + ssl.hash());
        assertThat(DocSectionParser.parse(fresh).get(1).stale()).isFalse();
        // a change of the heading, the whitespace or a subsection keeps it
        String renamed = fresh.replace("=== SSL support\n\nUse", "=== TLS\nUse  ")
                .replace("Using the JSSE", "With the JSSE");
        assertThat(DocSectionParser.parse(renamed).get(1).stale()).isFalse();
        // a change of the own text does not
        String changed = fresh.replace("Use sslContextParameters.", "Use sslContextParameters or not.");
        assertThat(DocSectionParser.parse(changed).get(1).stale()).isTrue();

        // no summary is not stale, it is missing
        Section usage = DocSectionParser.parse(PAGE).get(0);
        assertThat(usage.summary()).isNull();
        assertThat(usage.stale()).isFalse();
    }

    @Test
    void theFirstSentenceIsTheFallbackSummary() {
        List<Section> sections = DocSectionParser.parse(PAGE);
        assertThat(sections.get(0).summaryOrFirstSentence())
                .isEqualTo("How to use the mail component, e.g. with endpoints.");
        assertThat(sections.get(1).summaryOrFirstSentence()).startsWith("TLS for imaps");
        // a section that starts with a listing or a table has no first sentence
        assertThat(sections.get(2).summaryOrFirstSentence()).isNull();
        assertThat(sections.get(3).summaryOrFirstSentence()).isNull();

        assertThat(DocSectionParser.firstSentence("== X\n\nNOTE: See https://example.com[the site] for <<more,more>>."))
                .isEqualTo("See the site for more.");
        // code samples in tabs have no sentence, a list item is one without its bullet
        assertThat(DocSectionParser.firstSentence(String.join("\n", "=== Producer Example", "", "[tabs]", "====",
                "Java::", "+", "[source,java]", "----", "from(\"x\");", "----", "", "YAML::", "+", "----", "- x", "----",
                "===="))).isNull();
        assertThat(DocSectionParser.firstSentence("=== Aliases\n\n* `IMAP`\n* `POP3`")).isEqualTo("`IMAP`");
        assertThat(DocSectionParser.firstSentence(String.join("\n", "=== Example", "", "[tabs]", "====", "Java::",
                "The route in Java. More.", "===="))).isEqualTo("The route in Java.");
        assertThat(DocSectionParser.firstSentence("== X\n\n" + "word ".repeat(100)))
                .hasSizeLessThanOrEqualTo(DocSectionParser.MAX_FIRST_SENTENCE).endsWith("...");
    }

    @Test
    void theSummaryLineParsesBack() {
        String line = DocSectionParser.summaryLine("Headers as \"parameters\",\n of the [XSLT]", "0a1b2c3d");
        assertThat(line).isEqualTo("[summary=\"Headers as \\\"parameters\\\", of the [XSLT]\",summary-hash=0a1b2c3d]");
        assertThat(DocSectionParser.namedAttributes(line))
                .containsEntry("summary", "Headers as \"parameters\", of the [XSLT]")
                .containsEntry("summary-hash", "0a1b2c3d");
        assertThat(DocSectionParser.namedAttributes("[[anchor]]")).isEmpty();
        assertThat(DocSectionParser.namedAttributes("[discrete]")).isEmpty();
    }
}
