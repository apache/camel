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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the advisory front-matter parsing of {@link SecurityAdvisoryParser} against canned copies of two real published
 * advisories: CVE-2025-27636 (recent front matter style) and CVE-2013-4330 (old style).
 */
class SecurityAdvisoryParserTest {

    private static String fixture(String name) throws IOException {
        try (InputStream in = SecurityAdvisoryParserTest.class
                .getResourceAsStream("/security-advisories/" + name)) {
            assertThat(in).as("fixture /security-advisories/" + name).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void parsesRecentAdvisoryStyle() throws Exception {
        SecurityAdvisoryModel model = SecurityAdvisoryParser.parse(fixture("CVE-2025-27636.md"));

        assertThat(model).isNotNull();
        assertThat(model.getCve()).isEqualTo("CVE-2025-27636");
        assertThat(model.getSeverity()).isEqualTo("MEDIUM");
        assertThat(model.getSummary()).contains("Header Injection");
        assertThat(model.getAffected()).contains("4.10.0 before 4.10.2");
        assertThat(model.getFixed()).contains("4.10.2");
        assertThat(model.getMitigation()).isNotBlank();
        assertThat(model.getUrl()).isEqualTo("https://camel.apache.org/security/CVE-2025-27636.html");
        assertThat(model.getComponents())
                .contains("camel-bean", "camel-undertow", "camel-kafka", "camel-platform-http");
    }

    @Test
    void parsesOldAdvisoryStyle() throws Exception {
        SecurityAdvisoryModel model = SecurityAdvisoryParser.parse(fixture("CVE-2013-4330.md"));

        assertThat(model).isNotNull();
        assertThat(model.getCve()).isEqualTo("CVE-2013-4330");
        assertThat(model.getSeverity()).isEqualTo("CRITICAL");
        assertThat(model.getAffected()).startsWith("2.9.0 up to 2.9.7");
        assertThat(model.getFixed()).contains("2.12.1");
        assertThat(model.getUrl()).isEqualTo("https://camel.apache.org/security/CVE-2013-4330.html");
        // the old advisory does not name camel-* components
        assertThat(model.getComponents()).isEmpty();
    }

    @Test
    void skipsDraftsAndNonAdvisories() {
        String draft = """
                ---
                type: security-advisory
                draft: true
                cve: CVE-2099-99999
                severity: LOW
                ---
                body
                """;
        assertThat(SecurityAdvisoryParser.parse(draft)).isNull();

        String wrongType = """
                ---
                type: blog-post
                draft: false
                cve: CVE-2099-99999
                ---
                body
                """;
        assertThat(SecurityAdvisoryParser.parse(wrongType)).isNull();

        assertThat(SecurityAdvisoryParser.parse("no front matter")).isNull();
        assertThat(SecurityAdvisoryParser.parse(null)).isNull();
    }

    @Test
    void componentExtractionSkipsJiraIdsAndProse() {
        // lowercased JIRA ids and English prose following "Camel-" must not become component names
        assertThat(SecurityAdvisoryParser.extractComponents(
                "See CAMEL-12444 and CAMEL-23200 for the fix.",
                "Camel-internal headers with non-Camel-prefixed names are Camel-specific.",
                "The camel-side filter uses the Camel-namespace and camel-case naming on camel-kafka and camel-aws2-sqs."))
                .containsExactly("camel-aws2-sqs", "camel-kafka");
    }

    @Test
    void componentsThatAreOnlyMentionedAreNotListed() {
        String advisory = """
                ---
                type: security-advisory
                draft: false
                cve: CVE-2099-10001
                summary: "%s"
                description: "The other consumers, camel-file and camel-ftp, already had the check."
                %s
                ---
                body
                """;

        assertThat(SecurityAdvisoryParser.parse(advisory.formatted("Camel-Google-Storage: a path is not checked", ""))
                .getComponents()).containsExactly("camel-google-storage");
        assertThat(SecurityAdvisoryParser.parse(advisory.formatted("Apache Camel: Camel-SQL: a query is not checked", ""))
                .getComponents()).containsExactly("camel-sql");
        assertThat(SecurityAdvisoryParser.parse(advisory.formatted("Camel-CXF and Camel-Knative Header Injection", ""))
                .getComponents()).containsExactly("camel-cxf", "camel-knative");
        // the summary starts with none: all that the text names, so none is missed
        assertThat(SecurityAdvisoryParser.parse(advisory.formatted("A path of camel-smb is not checked", ""))
                .getComponents()).containsExactly("camel-file", "camel-ftp", "camel-smb");

        Map<String, List<String>> corrections = Map.of("CVE-2099-10001", List.of("camel-cxf-soap"));
        assertThat(SecurityAdvisoryParser.parse(advisory.formatted("Camel-CXF: an error is described", ""), corrections)
                .getComponents()).containsExactly("camel-cxf-soap");
        assertThat(SecurityAdvisoryParser.parse(
                advisory.formatted("Camel-CXF: an error is described", "components: [camel-cxf-rest]"), corrections)
                .getComponents()).containsExactly("camel-cxf-rest");
    }

    @Test
    void readsTheCorrectionsOfTheWebsite() {
        assertThat(SecurityAdvisoryParser.parseCorrections("""
                # a comment
                CVE-2099-10001:
                  # why
                  components: [camel-jms, camel-activemq]
                CVE-2099-10002:
                  affected_ranges:
                    - {from: "4.0.0", before: "4.18.2"}
                """)).containsOnlyKeys("CVE-2099-10001")
                .containsEntry("CVE-2099-10001", List.of("camel-activemq", "camel-jms"));
        assertThat(SecurityAdvisoryParser.parseCorrections("# no corrections")).isEmpty();

        assertThat(SecurityAdvisoryParser.correctionsUrl(
                "https://raw.githubusercontent.com/apache/camel-website/main/content/security/CVE-2099-10001.md"))
                .isEqualTo("https://raw.githubusercontent.com/apache/camel-website/main/data/security-advisory-overrides.yaml");
        assertThat(SecurityAdvisoryParser.correctionsUrl("https://example.com/raw/CVE-2099-10001.md")).isNull();
    }

    @Test
    void modelRoundTripsThroughJsonMapper() throws Exception {
        SecurityAdvisoryModel model = SecurityAdvisoryParser.parse(fixture("CVE-2025-27636.md"));

        JsonObject json = JsonMapper.asJsonObject(model);
        SecurityAdvisoryModel copy = JsonMapper.generateSecurityAdvisoryModel(json);

        assertThat(copy.getCve()).isEqualTo(model.getCve());
        assertThat(copy.getSeverity()).isEqualTo(model.getSeverity());
        assertThat(copy.getSummary()).isEqualTo(model.getSummary());
        assertThat(copy.getAffected()).isEqualTo(model.getAffected());
        assertThat(copy.getFixed()).isEqualTo(model.getFixed());
        assertThat(copy.getMitigation()).isEqualTo(model.getMitigation());
        assertThat(copy.getUrl()).isEqualTo(model.getUrl());
        assertThat(copy.getComponents()).isEqualTo(model.getComponents());
    }
}
