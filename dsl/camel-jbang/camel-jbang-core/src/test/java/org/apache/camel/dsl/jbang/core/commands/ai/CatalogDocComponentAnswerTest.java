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
package org.apache.camel.dsl.jbang.core.commands.ai;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.tooling.model.DocSectionParser.Section;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-25541: the component answer of camel_catalog_doc is bounded, says when nothing matches and where else to look
 * (the closest options, the prefix options, the sections of the page), resolves the names the tools hand out, and
 * answers a full application.properties key.
 */
class CatalogDocComponentAnswerTest {

    private static String call(Map<String, String> args) {
        return String.valueOf(ToolRegistry.execute("camel_catalog_doc", new ToolContext(), new HashMap<>(args)));
    }

    private static JsonObject catalogDoc(Map<String, String> args) throws Exception {
        return (JsonObject) Jsoner.deserialize(call(args));
    }

    private static List<String> strings(JsonObject answer, String key) {
        return ((JsonArray) answer.get(key)).stream().map(String::valueOf).toList();
    }

    private static List<JsonObject> sections(JsonObject answer) {
        return ((JsonArray) answer.get("sections")).stream().map(JsonObject.class::cast).toList();
    }

    /** The titles of the sections of a component answer: those in full, then those by title. */
    private static List<String> sectionTitles(JsonObject answer) {
        List<String> answer2 = new ArrayList<>(
                ((JsonArray) answer.get("sections")).stream().map(o -> ((JsonObject) o).getString("title")).toList());
        if (answer.get("moreSections") instanceof JsonArray more) {
            more.forEach(t -> answer2.add(String.valueOf(t)));
        }
        return answer2;
    }

    private static List<String> names(JsonObject answer, String key) {
        return ((JsonArray) answer.get(key)).stream().map(o -> ((JsonObject) o).getString("name")).toList();
    }

    @Test
    void theDefaultAnswerOfALargeComponentIsBounded() throws Exception {
        // activemq answered 88 options in about 38 000 characters
        String json = call(Map.of("name", "activemq"));
        assertThat(json.length()).isLessThan(CatalogDocs.MAX_ANSWER_LENGTH);
        JsonObject answer = (JsonObject) Jsoner.deserialize(json);
        assertThat(answer.getBoolean("truncated")).isTrue();
        assertThat(answer.getInteger("listedOptions")).isEqualTo(CatalogDocs.DEFAULT_OPTIONS_LIMIT);
        // counted by name: 88 before an option of both the endpoint and the component was listed once
        assertThat(answer.getInteger("matchedOptions")).isGreaterThan(40);
        // the required option first, the rest by name, and how to get one of them in full
        assertThat(names(answer, "options").get(0)).isEqualTo("destinationName");
        assertThat(strings(answer, "moreOptions")).contains("brokerURL");
        assertThat(answer.getString("optionsHint")).contains("optionsFilter=", "limit=");

        // all options, also by name, still fit, and a limit lists more in full
        assertThat(call(Map.of("name", "activemq", "includeOptions", "all")).length())
                .isLessThanOrEqualTo(CatalogDocs.MAX_ANSWER_LENGTH);
        assertThat(catalogDoc(Map.of("name", "activemq", "limit", "25")).getInteger("listedOptions"))
                .isGreaterThan(CatalogDocs.DEFAULT_OPTIONS_LIMIT);
    }

    @Test
    void aFilterThatMatchesNothingSaysSoAndWhereElseToLook() throws Exception {
        JsonObject answer = catalogDoc(Map.of("name", "smtp", "optionsFilter", "subjct"));
        assertThat(answer.getInteger("matchedOptions")).isZero();
        assertThat(answer.getString("note")).contains("no option matches 'subjct'");
        JsonObject closest = (JsonObject) ((JsonArray) answer.get("closestOptions")).get(0);
        assertThat(closest.getString("name")).isEqualTo("subject");
        assertThat(closest.getString("group")).isEqualTo("producer");

        // TLS is configured through the mail.* parameters, which no option is named after: the prefix option is
        // said also when the filter matches something, and the sections about TLS come first
        answer = catalogDoc(Map.of("name", "smtp", "optionsFilter", "tls"));
        assertThat(answer.get("note")).isNull();
        assertThat(names(answer, "prefixOptions")).contains("additionalJavaMailProperties");
        assertThat(sectionTitles(answer).get(0)).isEqualTo("SSL support");
        assertThat(answer.getString("sectionsHint")).contains("contain 'tls'");
    }

    @Test
    void theSectionsOfThePageAreListedAndOneIsReturnedAsText() throws Exception {
        // xslt takes the headers as stylesheet parameters, which only a section further down the page says
        JsonObject answer = catalogDoc(Map.of("name", "xslt", "optionsFilter", "param"));
        assertThat(answer.getString("note")).contains("no option matches 'param'");
        // the sections that mention the filter come first, ahead of the order of the page
        List<String> sections = sectionTitles(answer);
        assertThat(sections).contains("Getting Usable Parameters into the XSLT");
        assertThat(sections.indexOf("Getting Usable Parameters into the XSLT")).isLessThan(sections.indexOf("URI format"));

        JsonObject section = catalogDoc(Map.of("name", "xslt", "docPage", "Getting Usable Parameters into the XSLT"));
        assertThat(section.getString("section")).isEqualTo("Getting Usable Parameters into the XSLT");
        assertThat(section.getString("doc")).contains("all headers and variables are added as parameters")
                .doesNotContain("== Spring XML versions");
        assertThat(section.get("options")).isNull();

        // a sub-page keeps its name: platform-http links to the page of camel run's HTTP server
        JsonObject main = catalogDoc(Map.of("name", "platform-http", "docPage", "main"));
        assertThat(main.getString("doc")).contains("camel.server.enabled=true");
        JsonObject unknown = catalogDoc(Map.of("name", "xslt", "docPage", "no such section"));
        assertThat(unknown.getString("error")).contains("no such section");
        assertThat(strings(unknown, "sections")).contains("Dynamic stylesheets");
    }

    @Test
    void theSectionsSayWhatTheyHoldWhereTheyAreAndHowLongTheyAre() throws Exception {
        // a title such as Usage says little: the sections that rank first come with their summary (CAMEL-25714)
        JsonObject answer = catalogDoc(Map.of("name", "smtp", "optionsFilter", "tls"));
        JsonObject ssl = sections(answer).get(0);
        assertThat(ssl.getString("title")).isEqualTo("SSL support");
        assertThat(ssl.getString("parent")).isEqualTo("Usage");
        assertThat(ssl.getString("summary")).contains("TLS", "sslContextParameters");
        assertThat(ssl.getInteger("size")).isGreaterThan(1000);
        JsonObject jsse = sections(answer).stream()
                .filter(s -> "Using the JSSE Configuration Utility".equals(s.getString("title"))).findFirst().orElseThrow();
        assertThat(jsse.getString("parent")).isEqualTo("SSL support");
        assertThat(answer.getString("sectionsHint")).contains("size in characters");

        // a section is returned without the summary lines of the page
        JsonObject section = catalogDoc(Map.of("name", "smtp", "docPage", "SSL support"));
        assertThat(section.getString("doc")).startsWith("=== SSL support").contains("JSSE").doesNotContain("summary=");
        assertThat(section.get("moreSections")).isNull();

        // a section without a summary has the first sentence of its text instead
        JsonObject usage = sections(catalogDoc(Map.of("name", "kafka", "includeOptions", "false"))).stream()
                .filter(s -> "Groups, Partitions and Threads".equals(s.getString("title"))).findFirst().orElseThrow();
        assertThat(usage.getString("summary")).isNotBlank().doesNotContain("[", "----");
    }

    @Test
    void aLongPageListsTheFirstSectionsInFullAndTheOthersByTitle() throws Exception {
        // mina-sftp has more sections than are listed in full: the first in full, the others by title
        JsonObject answer = catalogDoc(Map.of("name", "mina-sftp", "includeOptions", "false"));
        assertThat(sections(answer)).hasSize(DocSectionList.MAX_DETAILED);
        assertThat(strings(answer, "moreSections")).isNotEmpty().doesNotHaveDuplicates()
                .doesNotContainAnyElementsOf(sectionTitles(answer).subList(0, DocSectionList.MAX_DETAILED));
        assertThat(answer.getString("sectionsHint")).contains("moreSections");
        int summaries = sections(answer).stream().mapToInt(s -> s.getString("summary") != null
                ? s.getString("summary").length() : 0).sum();
        assertThat(summaries).isLessThanOrEqualTo(DocSectionList.SUMMARY_BUDGET);

        // the options go first: when the summaries do not fit next to them, the hint says how to get them
        String json = call(Map.of("name", "kafka"));
        assertThat(json.length()).isLessThanOrEqualTo(CatalogDocs.MAX_ANSWER_LENGTH);
        JsonObject withOptions = (JsonObject) Jsoner.deserialize(json);
        // as many options in full as before the sections said what they hold (17), less one for the docPages that
        // name the sub-pages of kafka (CAMEL-28900)
        assertThat(withOptions.getInteger("listedOptions")).isGreaterThanOrEqualTo(16);
        if (sections(withOptions).stream().anyMatch(s -> s.getString("summary") == null)) {
            assertThat(withOptions.getString("sectionsHint")).contains("includeOptions=false");
        }
    }

    @Test
    void theSummariesGoBeforeTheOptions() {
        JsonArray sections = new JsonArray();
        for (int i = 0; i < 3; i++) {
            sections.add(new JsonObject(Map.of("title", "S" + i, "size", 10, "summary", "x".repeat(100))));
        }
        JsonObject answer = new JsonObject();
        answer.put("sections", sections);
        answer.put("sectionsHint", "docPage=<section title>");
        // from the last, until the excess is freed
        DocSectionList.shrink(answer, 100);
        assertThat(sections(answer)).extracting(s -> s.getString("summary") != null).containsExactly(true, false, false);
        assertThat(answer.getString("sectionsHint")).endsWith(DocSectionList.SUMMARIES_LEFT_OUT);

        // then the sections in full go by title, from the last
        DocSectionList.shrink(answer, 150);
        List<String> titles = new ArrayList<>(sections(answer).stream().map(s -> s.getString("title")).toList());
        assertThat(titles).startsWith("S0").hasSizeLessThan(3);
        titles.addAll(strings(answer, "moreSections"));
        assertThat(titles).containsExactly("S0", "S1", "S2");
        assertThat(sections(answer).get(0).getString("summary")).isNull();
        assertThat(answer.getString("sectionsHint")).endsWith(DocSectionList.SUMMARIES_LEFT_OUT)
                .containsOnlyOnce(DocSectionList.SUMMARIES_LEFT_OUT);
    }

    @Test
    void theSectionsOfTheSubPagesOfASplitPageAreFound() throws Exception {
        // the kafka page is split into sub-pages (CAMEL-28900): they are listed with their titles
        JsonObject answer = catalogDoc(Map.of("name", "kafka"));
        List<String> pages = ((JsonArray) answer.get("docPages")).stream()
                .map(o -> ((JsonObject) o).getString("page")).toList();
        assertThat(pages).contains("security", "schema-registry", "transactions", "commits");
        // without a filter, the sections of the main page only
        assertThat(sectionTitles(answer)).contains("Groups, Partitions and Threads")
                .doesNotContain("Manual commits with the Kafka consumer");

        // a section of a sub-page is found by its title, and says which sub-page it is on
        JsonObject section = catalogDoc(Map.of("name", "kafka", "docPage", "Manual commits with the Kafka consumer"));
        assertThat(section.getString("section")).isEqualTo("Manual commits with the Kafka consumer");
        assertThat(section.getString("page")).isEqualTo("commits");
        assertThat(section.getString("doc")).contains("allowManualCommit");
        // a section of the main page has no page
        assertThat(catalogDoc(Map.of("name", "kafka", "docPage", "Groups, Partitions and Threads")).get("page")).isNull();

        // a filter lists the sections of the sub-pages that match it
        assertThat(sectionTitles(catalogDoc(Map.of("name", "kafka", "optionsFilter", "kerberos"))))
                .contains("Setting Kerberos config file");

        // the whole sub-page by its name
        JsonObject security = catalogDoc(Map.of("name", "kafka", "docPage", "security"));
        assertThat(security.getString("doc")).startsWith("= Kafka - Security").contains("saslAuthType");
        // and a section that is on no page is an error that lists the sections of the sub-pages too
        JsonObject unknown = catalogDoc(Map.of("name", "kafka", "docPage", "no such section"));
        assertThat(strings(unknown, "sections")).contains("Groups, Partitions and Threads", "Kafka Transaction",
                "Schema registry");
    }

    @Test
    void thePageNamesOfTheCatalogAndAnyCaseResolve() throws Exception {
        assertThat(catalogDoc(Map.of("name", "wireTap-eip")).getString("name")).isEqualTo("wireTap");
        assertThat(catalogDoc(Map.of("name", "jackson-dataformat")).getString("kind")).isEqualTo("dataformat");
        assertThat(catalogDoc(Map.of("name", "file-component")).getString("name")).isEqualTo("file");
        assertThat(catalogDoc(Map.of("name", "WireTap", "kind", "eip")).getString("name")).isEqualTo("wireTap");

        // a bare word of an EIP title is not that EIP: retry was optimisticLockRetryPolicy
        JsonObject retry = catalogDoc(Map.of("name", "retry"));
        assertThat(retry.getString("error")).contains("retry");
        assertThat(strings(retry, "suggestions")).startsWith("errorHandler", "onException", "redeliveryPolicy");
        assertThat(retry.getString("errorHandling")).contains("redeliveryPolicy: {maximumRedeliveries");
        // an alias still names its EIP
        assertThat(catalogDoc(Map.of("name", "fan-out")).getString("name")).isEqualTo("multicast");
    }

    @Test
    void aFullKeyAnswersItsGroupWithTheKeyFirst() throws Exception {
        JsonObject server = catalogDoc(Map.of("name", "camel.server.port"));
        assertThat(server.getString("group")).isEqualTo("camel.server");
        assertThat(server.getString("matchedKey")).isEqualTo("camel.server.port");
        assertThat(names(server, "options").get(0)).isEqualTo("camel.server.port");
        assertThat(names(server, "options")).contains("camel.server.enabled");

        JsonObject jbang = catalogDoc(Map.of("name", "camel.jbang.dependencies"));
        assertThat(jbang.getString("kind")).isEqualTo("jbang-options");
        assertThat(names(jbang, "options").get(0)).isEqualTo("camel.jbang.dependencies");

        JsonObject typo = catalogDoc(Map.of("name", "camel.server.prot"));
        assertThat(typo.getString("error")).contains("camel.server.prot");
        assertThat(strings(typo, "suggestions")).contains("camel.server.port");

        // the port of platform-http is not an option of the component
        JsonObject http = catalogDoc(Map.of("name", "platform-http", "optionsFilter", "port"));
        // camel run starts the server on its own, Camel Main needs it enabled
        assertThat(http.getString("mainConfig")).contains("with camel run it starts when a route uses platform-http",
                "with Camel Main set camel.server.enabled=true", "camel.server.port");
        assertThat(names(http, "mainOptions")).contains("camel.server.port");
        // and the start of its page says so, where the excerpt carries it
        assertThat(http.getString("documentation")).contains("starts", "camel.server.enabled=true");
    }

    @Test
    void aComponentOptionCarriesItsApplicationPropertiesKey() throws Exception {
        // an option of both the endpoint and the component is listed once, with both scopes and its key (the filter
        // names it, so its advanced endpoint scope is listed too)
        JsonObject answer = catalogDoc(Map.of("name", "timer", "optionsFilter", "bridgeErrorHandler"));
        List<JsonObject> options = options(answer).stream()
                .filter(o -> "bridgeErrorHandler".equals(o.getString("name"))).toList();
        assertThat(options).singleElement().satisfies(o -> {
            assertThat(o.getString("scope")).isEqualTo("endpoint,component");
            assertThat(o.getString("configKey")).isEqualTo("camel.component.timer.bridgeErrorHandler");
        });
        // an endpoint option only is not a camel.component.* key
        JsonObject period = catalogDoc(Map.of("name", "timer", "optionsFilter", "period"));
        assertThat(options(period)).filteredOn(o -> "period".equals(o.getString("name"))).singleElement()
                .satisfies(o -> {
                    assertThat(o.getString("scope")).isEqualTo("endpoint");
                    assertThat(o.getString("configKey")).isNull();
                });
    }

    @Test
    void theDefaultAnswerCarriesTheKeyOfAnOptionOfBothScopesAndCountsNames() throws Exception {
        // the kafka options listed in full were endpoint options, and their component twins past the limit
        JsonObject answer = catalogDoc(Map.of("name", "kafka"));
        assertThat(options(answer)).filteredOn(o -> "brokers".equals(o.getString("name"))).singleElement()
                .satisfies(o -> {
                    assertThat(o.getString("scope")).isEqualTo("endpoint,component");
                    assertThat(o.getString("configKey")).isEqualTo("camel.component.kafka.brokers");
                });
        // matchedOptions counts each name once: the listed and the named ones, without repeats
        List<String> all = new ArrayList<>(names(answer, "options"));
        all.addAll(strings(answer, "moreOptions"));
        assertThat(all).doesNotHaveDuplicates().hasSize(answer.getInteger("matchedOptions"));
        assertThat(answer.getString("optionsHint"))
                .startsWith(answer.getInteger("listedOptions") + " of " + answer.getInteger("matchedOptions") + " ");
    }

    @Test
    void theSectionsOfAPageSkipTheBlocksTheyContain() {
        String adoc = String.join("\n",
                "== Usage",
                "----",
                "....",
                "== not a heading inside a listing",
                "....",
                "----",
                "////",
                "== not a heading inside a comment",
                "////",
                "=== Sub section",
                "text");
        assertThat(CatalogDocs.docSections(adoc)).extracting(Section::title)
                .containsExactly("Usage", "Sub section");
    }

    @Test
    void aCutAnswerStaysWithinTheMaximumAndItsHintMatchesTheListedOptions() {
        // no list with more than one entry left: the longest text is cut
        JsonObject text = new JsonObject();
        text.put("documentation", "x".repeat(CatalogDocs.MAX_ANSWER_LENGTH * 2));
        text.put("options", new JsonArray(List.of(new JsonObject(Map.of("name", "a")))));
        assertThat(CatalogDocs.capAnswer(text).toJson()).hasSizeLessThanOrEqualTo(CatalogDocs.MAX_ANSWER_LENGTH);

        // options cut from the list are named in moreOptions, and the hint says how many are left
        JsonArray options = new JsonArray();
        for (int i = 0; i < 40; i++) {
            options.add(new JsonObject(Map.of("name", "option" + i, "description", "y".repeat(1000))));
        }
        JsonObject answer = new JsonObject();
        answer.put("options", options);
        answer.put("listedOptions", 40);
        answer.put("moreOptions", new JsonArray(List.of("other")));
        answer.put("optionsHint", "40 of 41 options listed in full");
        CatalogDocs.capAnswer(answer);
        int listed = answer.getInteger("listedOptions");
        assertThat(listed).isLessThan(40);
        assertThat(answer.getString("optionsHint")).isEqualTo(listed + " of 41 options listed in full");
        assertThat(strings(answer, "moreOptions")).hasSize(41 - listed).endsWith("other");
    }

    private static List<JsonObject> options(JsonObject answer) {
        return ((JsonArray) answer.get("options")).stream().map(JsonObject.class::cast).toList();
    }
}
