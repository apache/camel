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

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class CatalogSamplesTest {

    /**
     * The q4h night of the local-model benchmark (qwen4, Dec 2026): asked for a recipient list, a model asked for the
     * sample of the Dynamic Router, and wrote a route that loops. The answer says when to use toD or recipientList
     * instead.
     */
    @Test
    void theDynamicRouterSaysWhenToUseToDOrARecipientList() {
        String dynamicRouter = CatalogDocs.DYNAMIC_ROUTER_CHOICE + CatalogDocs.COMPUTED_ENDPOINTS;
        for (String name : List.of("dynamicRouter", "dynamic-router", "Dynamic Router")) {
            JsonObject o = CatalogSamples.sample(new DefaultCamelCatalog(), null, name, 2);
            assertThat(o.getString("choice")).as(name).isEqualTo(dynamicRouter)
                    .contains("use toD for one endpoint, as it is the simplest", "recipientList when there are several");
            JsonObject doc = CatalogDocs.catalogDoc(new DefaultCamelCatalog(), name, null, "eip", null, null, false, false,
                    null);
            assertThat(doc.getString("choice")).as(name).isEqualTo(dynamicRouter);
        }
        // the dynamic-router component has the name of the EIP: its answer says where the EIP is
        JsonObject component = CatalogDocs.catalogDoc(new DefaultCamelCatalog(), "dynamic-router", null, null, null, null,
                false, false, null);
        assertThat(component.getString("kind")).isEqualTo("component");
        assertThat(component.getString("choice"))
                .isEqualTo(CatalogDocs.DYNAMIC_ROUTER_COMPONENT_CHOICE + CatalogDocs.COMPUTED_ENDPOINTS)
                .contains("name=dynamicRouter kind=eip", "use toD", "recipientList");
        assertThat(CatalogDocs.catalogDoc(new DefaultCamelCatalog(), "split", null, null, null, null, false, false, null)
                .get("choice")).isNull();
    }

    /**
     * The q4i night (qwen4, Dec 2026): asked to send each order "with a recipient list" to two endpoints computed from
     * it, the model asked only for the Multicast sample in all 5 failed runs, and wrote a multicast of two toD steps.
     * The Multicast and Recipient List answers say when to use toD (one endpoint) or recipientList (several).
     */
    @Test
    void multicastAndRecipientListSayWhenToUseToD() {
        for (String name : List.of("multicast", "Multicast")) {
            String sample = CatalogSamples.sample(new DefaultCamelCatalog(), null, name, 2).getString("choice");
            assertThat(sample).as(name).isEqualTo(CatalogDocs.MULTICAST_CHOICE + CatalogDocs.COMPUTED_ENDPOINTS)
                    .contains("a list fixed in the route", "use toD for one endpoint", "recipientList when there are");
            assertThat(CatalogDocs.catalogDoc(new DefaultCamelCatalog(), name, null, "eip", null, null, false, false, null)
                    .getString("choice")).isEqualTo(sample);
        }
        for (String name : List.of("recipientList", "recipient-list")) {
            String sample = CatalogSamples.sample(new DefaultCamelCatalog(), null, name, 2).getString("choice");
            assertThat(sample).as(name).isEqualTo(CatalogDocs.RECIPIENT_LIST_CHOICE + CatalogDocs.COMPUTED_ENDPOINTS);
            assertThat(CatalogDocs.catalogDoc(new DefaultCamelCatalog(), name, null, null, null, null, false, false, null)
                    .getString("choice")).isEqualTo(sample);
        }
    }

    @Test
    void onExceptionIsATopLevelEntryWithASample() {
        JsonObject o = CatalogSamples.sample("onException", 2);
        assertThat(o.getString("name")).isEqualTo("onException");
        assertThat(o.getString("placement")).contains("top-level");
        JsonArray samples = (JsonArray) o.get("samples");
        assertThat(samples).isNotEmpty().hasSizeLessThanOrEqualTo(2);
        assertThat(((JsonObject) samples.get(0)).getString("yaml")).startsWith("- onException:");
    }

    @Test
    void theInterceptEntriesAndDataFormatsHaveSamples() {
        // CAMEL-25735: interceptFrom and interceptSendToEndpoint are on the page of intercept, after its own examples,
        // and the data format page of the user manual has an example of dataFormats now
        CamelCatalog catalog = new DefaultCamelCatalog();
        for (String entry : List.of("interceptFrom", "interceptSendToEndpoint", "dataFormats")) {
            JsonObject o = CatalogSamples.sample(catalog, entry, 2);
            assertThat(o.getString("placement")).as(entry).contains("top-level");
            JsonArray samples = (JsonArray) o.get("samples");
            assertThat(samples).as(entry).isNotEmpty();
            for (Object s : samples) {
                assertThat(((JsonObject) s).getString("yaml")).as(entry).startsWith("- " + entry + ":");
            }
        }
    }

    @Test
    void theEipsWithoutExamplesOfTheirOwnHaveSamplesFromThePagesTheyBelongTo() {
        // CAMEL-25774: loadBalance is on the pages of its policies, the circuit breaker settings on the Resilience4j and
        // Fault Tolerance pages, and the resequencer settings on its page; a sample writes the key it is asked for
        CamelCatalog catalog = new DefaultCamelCatalog();
        for (String entry : List.of("loadBalance", "resilience4jConfiguration", "faultToleranceConfiguration",
                "batchConfig", "streamConfig")) {
            JsonArray samples = (JsonArray) CatalogSamples.sample(catalog, entry, 5).get("samples");
            assertThat(samples).as(entry).isNotEmpty();
            for (Object s : samples) {
                assertThat(((JsonObject) s).getString("yaml")).as(entry).contains(entry + ":");
            }
        }
        // the first sample of each policy page first, so the first two show two policies
        JsonArray lb = (JsonArray) CatalogSamples.sample(catalog, "loadBalance", 2).get("samples");
        assertThat(((JsonObject) lb.get(0)).getString("source")).startsWith("failoverLoadBalancer-eip");
        assertThat(((JsonObject) lb.get(1)).getString("source")).startsWith("roundRobinLoadBalancer-eip");
        // the settings are written inside the EIP, not as a step
        assertThat(CatalogSamples.sample(catalog, "streamConfig", 1).getString("placement"))
                .contains("written inside resequence").contains("not as a step");
    }

    @Test
    void theIdempotentConsumerHasSamples() {
        // CAMEL-25774: its page had no example, so the sample tool answered "no YAML sample"
        JsonArray samples = (JsonArray) CatalogSamples.sample(new DefaultCamelCatalog(), "idempotentConsumer", 4)
                .get("samples");
        assertThat(samples).hasSize(4);
        // each sample declares the repository it uses, so it works on its own
        assertThat(samples).allSatisfy(sample -> assertThat(((JsonObject) sample).getString("yaml"))
                .contains("- name: myRepo").contains("idempotentRepository: myRepo"));
        assertThat(((JsonObject) samples.get(0)).getString("yaml")).contains("KeyValueIdempotentRepository");
        assertThat(((JsonObject) samples.get(3)).getString("yaml")).contains("skipDuplicate: false")
                .contains("CamelDuplicateMessage");
    }

    @Test
    void recipePrefixReturnsTheFullMarkdownRecipeAndOmittingNameReturnsTheIndex() throws Exception {
        CamelCatalog catalog = new DefaultCamelCatalog();

        JsonObject index = CatalogSamples.sample(catalog, null, null, 1);
        assertThat(index.getString("markdown"))
                .contains("# Pattern recipes", "file-polling-with-idempotent-repository");
        JsonObject recipeDocument = (JsonObject) Jsoner.deserialize(catalog.patternRecipesJSon());
        JsonArray catalogRecipes = (JsonArray) recipeDocument.get("recipes");
        assertThat((JsonArray) index.get("recipes")).hasSize(catalogRecipes.size());

        JsonObject detail = CatalogSamples.sample(
                catalog, null, "recipe:file-polling-with-idempotent-repository", 1);

        assertThat(detail.getString("markdown"))
                .contains("Recipe ID: `file-polling-with-idempotent-repository`",
                        "```yaml", "## Pitfalls");
        assertThat(detail.get("error")).isNull();
    }

    @Test
    void explicitEipKindTakesPrecedenceOverAnIdMatchingARecipe() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        JsonObject answer = CatalogSamples.sample(catalog, "eip", "idempotent-consumer", 1);

        assertThat(answer.getString("name")).isEqualTo("idempotentConsumer");
        assertThat(answer.get("samples")).isNotNull();
        assertThat(answer.get("markdown")).isNull();
        assertThat(answer.get("error")).isNull();
    }

    @Test
    void theTopLevelEntriesDocumentedOnAnotherPageHaveSamples() {
        // CAMEL-25719: their examples are on the page of what they belong to (route templates, the REST DSL,
        // transformers, validators, the configuration utilities), which the samples did not read
        for (String entry : List.of("templatedRoute", "restConfiguration", "transformers", "validators",
                "sslContextParameters")) {
            JsonObject o = CatalogSamples.sample(entry, 1);
            assertThat(o.getString("placement")).as(entry).contains("top-level");
            JsonArray samples = (JsonArray) o.get("samples");
            assertThat(samples).as(entry).isNotEmpty();
            assertThat(((JsonObject) samples.get(0)).getString("yaml")).as(entry).startsWith("- " + entry + ":");
        }
    }

    /**
     * The q4p night (qwen4, Dec 2026): the answer for request-reply was named requestReply and placed as a step, and
     * the model wrote a requestReply: step, which the validator refused. A pattern page of the book is not a step: the
     * answer says so, and for request-reply how it is written.
     */
    @Test
    void aPatternPageIsNotAStep() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        JsonObject o = CatalogSamples.sample(catalog, "eip", "request-reply", 2);
        assertThat(o.getString("name")).isEqualTo("requestReply");
        assertThat(o.getString("placement")).contains("not a step", "there is no requestReply: step in a route",
                "pattern: InOut", "variableReceive");
        assertThat(o.get("note")).isNull();
        assertThat((JsonArray) o.get("samples")).isNotEmpty();
        assertThat(CatalogSamples.sample(catalog, "event-message", 1).getString("placement"))
                .contains("there is no eventMessage: step in a route", "pattern: InOnly");
        // a pattern that is described on the page of another one
        for (String key : CatalogSamples.PATTERNS_ON_PAGE_OF.keySet()) {
            JsonObject pattern = CatalogSamples.sample(catalog, "eip", key, 1);
            assertThat(pattern.getString("name")).isEqualTo(key);
            assertThat(pattern.getString("placement")).as(key).contains("there is no " + key + ": step in a route");
            assertThat((JsonArray) pattern.get("samples")).as(key).isNotEmpty();
            assertThat((JsonArray) CatalogSamples.sample(key, 1).get("samples")).as(key).isNotEmpty();
        }
        // every pattern page with shipped samples, and none of the EIPs, top-level entries and settings
        for (String key : CatalogSamples.names()) {
            String placement = CatalogSamples.sample(catalog, "eip", key, 1).getString("placement");
            boolean model = catalog.eipModel(key) != null;
            if (model || CatalogSamples.TOP_LEVEL.contains(key)) {
                assertThat(placement).as(key).doesNotContain("a pattern of the Enterprise Integration Patterns book");
            } else {
                assertThat(placement).as(key).startsWith("a pattern of the Enterprise Integration Patterns book")
                        .contains("there is no " + key + ": step in a route");
            }
        }
        assertThat(CatalogSamples.sample(catalog, "eip", "split", 1).getString("placement"))
                .isEqualTo("a step inside the steps of a route (or of another EIP)");
    }

    @Test
    void kebabCaseAndPartsResolveToTheEip() {
        JsonObject o = CatalogSamples.sample("circuit-breaker", 1);
        assertThat(o.getString("name")).isEqualTo("circuitBreaker");
        assertThat(o.getString("placement")).contains("step");
        assertThat(((JsonObject) ((JsonArray) o.get("samples")).get(0)).getString("yaml")).contains("onFallback");

        // a part whose page has examples gives these, and still says what it is a part of
        o = CatalogSamples.sample("onFallback", 1);
        assertThat(o.getString("name")).isEqualTo("onFallback");
        assertThat(o.getString("partOf")).isEqualTo("circuitBreaker");
        assertThat(o.getString("placement")).contains("written inside circuitBreaker");
        assertThat(yaml(o, 0)).contains("circuitBreaker:", "onFallback:");
    }

    @Test
    void intentWordsResolveToTheEip() {
        JsonObject o = CatalogSamples.sample("read file", 1);
        assertThat(o.getString("name")).isEqualTo("poll");
        assertThat(o.getString("note")).contains("poll EIP");
        assertThat(((JsonObject) ((JsonArray) o.get("samples")).get(0)).getString("yaml")).contains("poll");
        assertThat(CatalogSamples.sample("batch", 1).getString("name")).isEqualTo("aggregate");
        assertThat(CatalogSamples.sample("retry", 1).getString("name")).isEqualTo("onException");
    }

    @Test
    void eipAliasesResolveThroughTheCatalog() {
        // the aliases of the EIP models, so the intent map need not repeat them
        CamelCatalog catalog = new DefaultCamelCatalog();
        JsonObject o = CatalogSamples.sample(catalog, "fan-out", 1);
        assertThat(o.getString("name")).isEqualTo("multicast");
        assertThat(o.getString("note")).contains("multicast EIP");
        assertThat(CatalogSamples.sample(catalog, "broadcast", 1).getString("name")).isEqualTo("multicast");
        // an exact component name (chunk is the Chunk templating component) beats an alias of an EIP, unless asked
        assertThat(CatalogSamples.sample(catalog, "chunk", 1).getString("kind")).isEqualTo("component");
        assertThat(CatalogSamples.sample(catalog, "eip", "chunk", 1).getString("name")).isEqualTo("split");
        // dedup is the idempotent consumer, which has samples since its page has examples (CAMEL-25774)
        JsonObject dedup = CatalogSamples.sample(catalog, "dedup", 1);
        assertThat(dedup.getString("name")).isEqualTo("idempotentConsumer");
        assertThat(dedup.getString("note")).contains("idempotentConsumer EIP");
        assertThat((JsonArray) dedup.get("samples")).isNotEmpty();
        assertThat(CatalogSamples.sample(catalog, "rate-limit", 1).getString("name")).isEqualTo("throttle");
        assertThat(CatalogSamples.sample(catalog, "router", 1).getString("name")).isEqualTo("choice");
        // an aliased part of an EIP shows the part inside the whole
        JsonObject fallback = CatalogSamples.sample(catalog, "fallback", 1);
        assertThat(fallback.getString("name")).isEqualTo("onFallback");
        assertThat(fallback.getString("placement")).contains("written inside circuitBreaker");
        assertThat(yaml(fallback, 0)).contains("circuitBreaker:", "onFallback:");
        // an exact name says nothing about a match
        assertThat(CatalogSamples.sample(catalog, "multicast", 1).get("note")).isNull();
        // without a catalog only the shipped names and intents resolve
        assertThat(CatalogSamples.sample("fan-out", 1).getString("error")).contains("fan-out");
        assertThat(CatalogSamples.INTENTS).doesNotContainKeys("fan out", "broadcast", "router", "fallback", "split");
    }

    @Test
    void switchIntentsAliasesAndPartsReturnTheDispatchSample() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        for (String term : List.of("route by value", "switch case", "decision table",
                "decision-table", "dispatch-table", "lookup-table", "case", "switchOtherwise", "switch-otherwise")) {
            JsonObject sample = CatalogSamples.sample(catalog, "eip", term, 1);
            assertThat(sample.getString("name")).as(term).isEqualTo("switch");
            assertThat(yaml(sample, 0)).contains("switch:", "uri: direct:billing", "uri: direct:technical",
                    "uri: direct:review");
        }
        assertThat(catalog.eipModel("case").getName()).isEqualTo("case");
        assertThat(catalog.suggestEipNames("case", 0)).containsExactly("case");
        for (String term : List.of("case", "switchOtherwise")) {
            assertThat(CatalogSamples.sample(catalog, term, 1).getString("partOf")).isEqualTo("switch");
        }
        for (String alias : List.of("decision-table", "dispatch-table", "lookup-table")) {
            assertThat(catalog.suggestEipNames(alias, 1)).containsExactly("switch");
        }
        assertThat(CatalogSamples.sample(catalog, "route by content", 1).getString("name")).isEqualTo("choice");
        assertThat(CatalogSamples.sample(catalog, "if", 1).getString("name")).isEqualTo("choice");
        assertThat(CatalogSamples.sample(catalog, "lookup", 1).getString("name")).isEqualTo("enrich");
    }

    @Test
    void artemisIsTheJmsComponentWithItsConnectionFactory() {
        // CAMEL-25783: a broker without a component of its own
        JsonObject o = CatalogSamples.sample(new DefaultCamelCatalog(), "artemis", 1);
        assertThat(o.getString("name")).isEqualTo("jms");
        assertThat(o.getString("note")).contains("ConnectionFactory", "Connecting to a broker");
    }

    @Test
    void callingAServiceIsTheHttpComponentNotEnrich() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        for (String term : List.of("call service", "http call", "Call API")) {
            JsonObject o = CatalogSamples.sample(catalog, term, 2);
            assertThat(o.getString("name")).as(term).isEqualTo("http");
            assertThat(o.getString("note")).as(term).contains("to:", "toD:");
            // the uri may be quoted, as in the toD of the GET example on the http page (CAMEL-25745)
            assertThat(((JsonObject) ((JsonArray) o.get("samples")).get(0)).getString("yaml"))
                    .containsPattern("uri: \"?http");
        }
        // calling an API by its contract: the rest-openapi producer
        JsonObject o = CatalogSamples.sample(catalog, "openapi client", 5);
        assertThat(o.getString("name")).isEqualTo("rest-openapi");
        assertThat(((JsonArray) o.get("samples")).stream().map(s -> ((JsonObject) s).getString("yaml")))
                .anyMatch(y -> y.contains("operationId: getPetById"));
        // asked for an EIP: no component
        assertThat(CatalogSamples.sample(catalog, "eip", "call service", 1).getString("name")).isNotEqualTo("http");
    }

    @Test
    void unknownNameGetsSuggestions() {
        JsonObject o = CatalogSamples.sample("aggregat", 2);
        assertThat(o.getString("error")).contains("aggregat");
        assertThat(String.valueOf(o.get("suggestions"))).contains("aggregate");
    }

    @Test
    void limitIsCapped() {
        JsonObject o = CatalogSamples.sample("aggregate", 50);
        assertThat((JsonArray) o.get("samples")).hasSizeLessThanOrEqualTo(CatalogSamples.MAX_LIMIT);
    }

    @Test
    void everySampleIsACompleteTopLevelList() {
        assertThat(CatalogSamples.names()).hasSizeGreaterThan(80);
        CatalogSamples.samples().forEach((name, list) -> list.forEach(s -> assertThat(s.get("yaml"))
                .as("%s from %s", name, s.get("source")).startsWith("- ")));
    }

    @Test
    void eipSamplesComeFromTheCatalogDocsAndTheRestFromTheShippedSet() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        JsonObject o = CatalogSamples.sample(catalog, "poll", 2);
        JsonArray samples = (JsonArray) o.get("samples");
        assertThat(samples).isNotEmpty();
        assertThat(((JsonObject) samples.get(0)).getString("source")).startsWith("poll-eip.adoc (Camel ");
        assertThat(((JsonObject) samples.get(0)).getString("yaml")).startsWith("- ");
        assertThat(((JsonObject) ((JsonArray) CatalogSamples.sample(catalog, "circuitBreaker", 1).get("samples")).get(0))
                .getString("source"))
                .startsWith("circuitBreaker-eip.adoc (Camel ");
        assertThat(((JsonObject) ((JsonArray) CatalogSamples.sample(catalog, "rest", 1).get("samples")).get(0))
                .getString("source"))
                .isEqualTo("rest-dsl.adoc");
        // the default two show the path-based and the contract-first rest
        JsonArray rest = (JsonArray) CatalogSamples.sample(catalog, "rest", 0).get("samples");
        assertThat(((JsonObject) rest.get(1)).getString("source")).isEqualTo("rest-dsl-openapi.adoc");
        assertThat(((JsonObject) rest.get(1)).getString("yaml")).contains("openApi:");
    }

    @Test
    void theToolIsOnTheSharedRegistry() {
        ToolDescriptor td = ToolRegistry.authoringTools().stream()
                .filter(t -> t.name().equals("camel_catalog_sample")).findFirst().orElseThrow();
        assertThat(td.params()).anyMatch(p -> p.name().equals("name") && !p.required());
        assertThat(td.params()).anyMatch(p -> p.name().equals("limit") && !p.required());
    }

    @Test
    void beansIsATopLevelEntryWithASample() {
        // a model asked for "beans" after a "beans is a list" error and got "No sample"
        JsonObject o = CatalogSamples.sample("beans", 3);
        assertThat(o.getString("name")).isEqualTo("beans");
        assertThat(o.getString("placement")).contains("top-level");
        JsonArray samples = (JsonArray) o.get("samples");
        assertThat(samples).hasSize(3);
        // the second example of yaml-dsl.adoc declares a bean and calls it from a route, within the default limit
        String yaml = ((JsonObject) samples.get(1)).getString("yaml");
        assertThat(yaml).contains("- beans:").contains("- name: myBean").contains("ref: myBean");
    }

    @Test
    void theGeneratedSamplesCoverTheEipsAndTheFileEntries() {
        // eip-samples.json is generated from the documentation by the build (CAMEL-24713): the EIP pages, the user
        // manual pages of the file entries, and the beans of yaml-dsl.adoc
        assertThat(CatalogSamples.names())
                .contains("aggregate", "split", "choice", "circuitBreaker", "deadLetterChannel", "intercept",
                        "keyValueRepository", "route", "rest", "routeTemplate", "routeConfiguration", "onException",
                        "onCompletion", "doTry", "beans")
                .hasSizeGreaterThan(100);
        assertThat(CatalogSamples.samples().get("deadLetterChannel").get(0).get("source"))
                .isEqualTo("dead-letter-channel.adoc");
        assertThat(CatalogSamples.samples().get("doTry")).extracting(s -> s.get("source"))
                .contains("doTry-eip.adoc", "try-catch-finally.adoc");
        assertThat(CatalogSamples.samples().values().stream().mapToInt(List::size).sum()).isGreaterThan(300);
    }

    @Test
    void patternPagesWithoutTheEipSuffixAreReadFromTheCatalog() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        JsonArray samples = (JsonArray) CatalogSamples.sample(catalog, "deadLetterChannel", 1).get("samples");
        assertThat(((JsonObject) samples.get(0)).getString("source")).startsWith("dead-letter-channel.adoc (Camel ");
        samples = (JsonArray) CatalogSamples.sample(catalog, "keyValueRepository", 1).get("samples");
        assertThat(((JsonObject) samples.get(0)).getString("source")).startsWith("keyValueRepository.adoc (Camel ");
    }

    // CAMEL-24720: components, data formats and languages from their documentation

    private static String yaml(JsonObject answer, int i) {
        return ((JsonObject) ((JsonArray) answer.get("samples")).get(i)).getString("yaml");
    }

    private static String source(JsonObject answer, int i) {
        return ((JsonObject) ((JsonArray) answer.get("samples")).get(i)).getString("source");
    }

    @Test
    void componentSamplesComeFromTheComponentPageWithItsEndpointFirst() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        JsonObject o = CatalogSamples.sample(catalog, "kafka", 2);
        assertThat(o.getString("name")).isEqualTo("kafka");
        assertThat(o.getString("kind")).isEqualTo("component");
        assertThat(o.getString("placement")).contains("from:").contains("to:");
        assertThat((JsonArray) o.get("samples")).hasSize(2);
        // the first example of the kafka page is a consumer with a dead letter channel: a kafka endpoint first, and the
        // examples of its sub-pages (kafka-commits, kafka-security) after those of the page (CAMEL-28900)
        assertThat(yaml(o, 0)).contains("kafka:");
        assertThat(source(o, 0)).startsWith("kafka-component.adoc (Camel ");
        assertThat(o.get("note")).isNull();
        assertThat((Integer) o.get("count")).isGreaterThan(5);
        // any case, and the kind when given
        assertThat(CatalogSamples.sample(catalog, "component", "Kafka", 1).getString("name")).isEqualTo("kafka");
        // without a catalog there is no component page to read
        assertThat(CatalogSamples.sample("kafka", 1).getString("error")).contains("kafka");
    }

    @Test
    void restOpenApiShowsTheConsumerEndpointAndTheContractFirstRest() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        JsonObject o = CatalogSamples.sample(catalog, "component", "rest-openapi", 2);
        // the contract-first Rest DSL counts as a use of rest-openapi and keeps its place, first on the page, ahead of
        // the examples of a rest-openapi consumer (such as the one for unmatched requests)
        assertThat(yaml(o, 0)).contains("openApi:").contains("direct:getPetById");
        assertThat(yaml(o, 1)).contains("rest-openapi:");
    }

    @Test
    void theSubPagesOfAComponentBelongToIt() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        assertThat(CatalogSamples.subPages(catalog, "aws2-s3"))
                .contains("aws2-s3-consumer-examples", "aws2-s3-producer-operations", "aws2-s3-streaming");
        // mina-sftp is a component of its own: its pages are not mina's
        assertThat(CatalogSamples.subPages(catalog, "mina")).isEmpty();
        assertThat(CatalogSamples.subPages(catalog, "mina-sftp")).contains("mina-sftp-authentication");
        // the examples of the sub-pages count, after the ones of the main page
        Matcher m = Pattern.compile("\\[source,yaml\\]").matcher(catalog.asciiDoc("aws2-s3-component"));
        int onMainPage = 0;
        while (m.find()) {
            onMainPage++;
        }
        JsonObject o = CatalogSamples.sample(catalog, "aws2-s3", 5);
        assertThat((Integer) o.get("count")).isGreaterThan(onMainPage);
        assertThat(source(o, 0)).startsWith("aws2-s3-component.adoc");
    }

    @Test
    void aConsumerOrProducerOnlyComponentSaysItsSide() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        JsonObject timer = CatalogSamples.sample(catalog, "timer", 1);
        assertThat(timer.getString("placement")).contains("from: only");
        assertThat(yaml(timer, 0)).contains("timer:");
        JsonObject log = CatalogSamples.sample(catalog, "component", "log", 1);
        assertThat(log.getString("kind")).isEqualTo("component");
        assertThat(log.getString("placement")).contains("to: only");
        // without a kind the log EIP answers first, and says the component is there too
        JsonObject eip = CatalogSamples.sample(catalog, "log", 1);
        assertThat(eip.getString("kind")).isEqualTo("eip");
        assertThat((JsonArray) eip.get("also")).containsExactly("component");
        assertThat(eip.getString("hint")).contains("kind");
        // an EIP that is no component says nothing
        assertThat(CatalogSamples.sample(catalog, "split", 1).get("also")).isNull();
    }

    @Test
    void dataFormatAndLanguageSamplesShowTheStepAndTheExpression() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        JsonObject csv = CatalogSamples.sample(catalog, "csv", 1);
        assertThat(csv.getString("kind")).isEqualTo("dataformat");
        assertThat(csv.getString("placement")).contains("marshal");
        assertThat(yaml(csv, 0)).contains("csv:").containsAnyOf("marshal:", "unmarshal:");
        assertThat(source(csv, 0)).startsWith("csv-dataformat.adoc (Camel ");
        JsonObject jq = CatalogSamples.sample(catalog, "jq", 1);
        assertThat(jq.getString("kind")).isEqualTo("language");
        assertThat(jq.getString("placement")).contains("expression");
        assertThat(yaml(jq, 0)).contains("jq:");
        assertThat(source(jq, 0)).startsWith("jq-language.adoc (Camel ");
    }

    @Test
    void aNameInSeveralKindsReturnsTheChoiceUnlessOnlyOneHasSamples() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        JsonObject avro = CatalogSamples.sample(catalog, "avro", 1);
        assertThat(avro.get("samples")).isNull();
        assertThat((JsonArray) avro.get("kinds")).containsExactly("component", "dataformat");
        assertThat(avro.getString("hint")).contains("kind");
        assertThat(CatalogSamples.sample(catalog, "dataformat", "avro", 1).getString("kind")).isEqualTo("dataformat");
        assertThat(CatalogSamples.sample(catalog, "Data-Formats", "avro", 1).getString("kind")).isEqualTo("dataformat");
        assertThat(yaml(CatalogSamples.sample(catalog, "component", "avro", 1), 0)).contains("avro:");
        // file is a component and a language, and only the component page has examples
        JsonObject file = CatalogSamples.sample(catalog, "file", 1);
        assertThat(file.getString("kind")).isEqualTo("component");
        assertThat(yaml(file, 0)).contains("file:");
        assertThat(CatalogSamples.sample(catalog, "steps", "file", 1).getString("error")).contains("kind must be one of");
    }

    @Test
    void componentsSharingAPageAndPagesThatOnceLackedAnEndpointExample() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        // smtp, imap and pop3 are documented on the mail page
        JsonObject smtp = CatalogSamples.sample(catalog, "smtp", 1);
        assertThat(smtp.getString("kind")).isEqualTo("component");
        assertThat(source(smtp, 0)).startsWith("mail-component.adoc (Camel ");
        assertThat(yaml(smtp, 0)).containsAnyOf("smtp:", "imap:", "pop3:");
        assertThat(smtp.get("note")).isNull();
        JsonObject mail = CatalogSamples.sample(catalog, "mail", 1);
        assertThat(mail.getString("name")).isEqualTo("mail");
        assertThat(mail.get("note")).isNull();
        // mapstruct used to be shown only through convertBodyTo; the page now has a mapstruct: endpoint example too
        JsonObject mapstruct = CatalogSamples.sample(catalog, "mapstruct", 1);
        assertThat((Integer) mapstruct.get("count")).isPositive();
        assertThat(mapstruct.get("note")).isNull();
        assertThat(yaml(mapstruct, 0)).contains("mapstruct:");
        // knative used to show only Kubernetes manifests; the page now has route examples
        JsonObject knative = CatalogSamples.sample(catalog, "knative", 1);
        assertThat((Integer) knative.get("count")).isPositive();
        assertThat(knative.get("hint")).isNull();
        assertThat(yaml(knative, 0)).contains("knative:");
    }

    @Test
    void anUnknownNameGetsTheCatalogSuggestionsToo() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        JsonObject o = CatalogSamples.sample(catalog, "mqtt", 1);
        assertThat(o.getString("error")).contains("mqtt");
        assertThat(String.valueOf(o.get("suggestions"))).contains("(component)");
        // a suggestion is a name with a page to come back for, and no EIP is guessed for another kind
        JsonObject typo = CatalogSamples.sample(catalog, "dataformat", "univocity", 1);
        assertThat(typo.getString("error")).contains("as a dataformat");
        assertThat(String.valueOf(typo.get("suggestions"))).contains("univocityCsv (dataformat)");
        assertThat(typo.get("eip")).isNull();
    }

    @Test
    void aDataFormatDocumentedUnderAnotherPageNameStillAnswers() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        // jackson is on the jackson2 and jackson3 pages, and the examples of both count
        assertThat(CatalogSamples.dataFormatPages(catalog, "jackson"))
                .containsExactly("jackson2-dataformat", "jackson3-dataformat");
        JsonObject jackson = CatalogSamples.sample(catalog, "jackson", 5);
        assertThat(jackson.getString("kind")).isEqualTo("dataformat");
        assertThat(source(jackson, 0)).startsWith("jackson2-dataformat.adoc");
        assertThat((Integer) jackson.get("count")).isGreaterThanOrEqualTo(2);
        // bindyCsv, bindyFixed and bindyKvp are on the bindy page, and the samples of the asked type come first
        assertThat(CatalogSamples.dataFormatPages(catalog, "bindyCsv")).containsExactly("bindy-dataformat");
        JsonObject bindy = CatalogSamples.sample(catalog, "bindyCsv", 1);
        assertThat(bindy.getString("kind")).isEqualTo("dataformat");
        assertThat(source(bindy, 0)).startsWith("bindy-dataformat.adoc");
        assertThat(yaml(bindy, 0)).contains("type: Csv");
        assertThat(yaml(CatalogSamples.sample(catalog, "bindyFixed", 1), 0)).contains("type: Fixed");
        assertThat(yaml(CatalogSamples.sample(catalog, "bindyKvp", 1), 0)).contains("type: KeyValue");
        // the univocityTsv page shows the csv and fixed formats first, and its own sample comes first
        assertThat(yaml(CatalogSamples.sample(catalog, "univocityTsv", 1), 0)).contains("univocityTsv:");
        assertThat(CatalogSamples.dataFormatUse(catalog, "jackson")).isNull();
    }

    @Test
    void aPageWithoutYamlExampleSaysSo() {
        // a catalog whose python page has no YAML example; without a version its answers are not cached
        CamelCatalog catalog = new DefaultCamelCatalog() {
            @Override
            public String getCatalogVersion() {
                return null;
            }

            @Override
            public String asciiDoc(String name) {
                return "python-language".equals(name) ? "= Python Language\n\nNo route example.\n" : super.asciiDoc(name);
            }
        };
        JsonObject python = CatalogSamples.sample(catalog, "language", "python", 1);
        assertThat((Integer) python.get("count")).isZero();
        assertThat(python.getString("hint")).contains("no YAML route example");
    }

    /** CAMEL-25370: the error handler has samples, both of its places, and its kinds resolve to it. */
    @Test
    void errorHandlerHasSamplesAndItsTwoPlaces() {
        JsonObject o = CatalogSamples.sample("errorHandler", 5);
        assertThat(o.getString("name")).isEqualTo("errorHandler");
        assertThat(o.getString("placement")).contains("top-level").contains("under one route").contains("never a step");
        JsonArray samples = (JsonArray) o.get("samples");
        assertThat(samples).isNotEmpty();
        assertThat(samples.stream().map(s -> ((JsonObject) s).getString("yaml")))
                .anyMatch(y -> y.contains("errorHandler:") && y.contains("noErrorHandler"));

        o = CatalogSamples.sample("noErrorHandler", 1);
        assertThat(o.getString("name")).isEqualTo("errorHandler");
        assertThat(o.getString("partOf")).isEqualTo("errorHandler");

        o = CatalogSamples.sample("deadLetterChannel", 1);
        assertThat(o.getString("placement")).contains("never a step").contains("routeConfiguration");
        assertThat(o.getString("note")).contains("the sample shows it in place");
    }

    /** r24 jms step 3: the error handler answers say that only an exception reaches them, and what to do with a no. */
    @Test
    void theErrorHandlerSaysItActsOnlyOnAnException() {
        for (String name : List.of("errorHandler", "deadLetterChannel", "onException")) {
            assertThat(CatalogSamples.sample(name, 1).getString("trigger")).as(name)
                    .contains("only when a step fails with an exception").contains("\"not enough\"")
                    .contains("throwException");
        }
        assertThat(CatalogSamples.sample("split", 1).get("trigger")).isNull();
    }

    /**
     * r25: the sample of noErrorHandler is the errorHandler sample, and it got the note; noErrorHandler handles
     * nothing.
     */
    @Test
    void noErrorHandlerHasNoTriggerNote() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        for (String name : List.of("noErrorHandler", "no-error-handler", "NoErrorHandler")) {
            JsonObject o = CatalogSamples.sample(catalog, "eip", name, 1);
            assertThat(o.getString("name")).as(name).isEqualTo("errorHandler");
            assertThat(o.get("trigger")).as(name).isNull();
            assertThat(CatalogSamples.sample(name, 1).get("trigger")).as(name).isNull();
        }
        // the kinds that handle, and the parts of onException, still get it
        for (String name : List.of("errorHandler", "deadLetterChannel", "defaultErrorHandler", "onException",
                "redeliveryPolicy")) {
            assertThat(CatalogSamples.sample(catalog, "eip", name, 1).getString("trigger")).as(name)
                    .contains("only when a step fails with an exception");
        }
    }

    /** CAMEL-25370: a kind the samples do not show is not said to be shown; where it goes and its options are. */
    @Test
    void anErrorHandlerKindTheSamplesDoNotShow() {
        JsonObject o = CatalogSamples.sample("refErrorHandler", 5);
        assertThat(o.getString("partOf")).isEqualTo("errorHandler");
        assertThat(o.getString("note")).doesNotContain("the sample shows it in place")
                .contains("write refErrorHandler where they write theirs")
                .contains("camel_catalog_doc refErrorHandler");
    }

    @Test
    void onlyPrimaryEipsAdvertiseTheirPatternRecipe() {
        CamelCatalog catalog = new DefaultCamelCatalog();

        assertThat(PatternRecipes.idsForEip(catalog, "idempotentConsumer"))
                .containsExactly("idempotent-consumer");
        assertThat(PatternRecipes.idsForEip(catalog, "circuitBreaker"))
                .containsExactly("circuit-breaker-with-fallback");
        assertThat(PatternRecipes.idsForEip(catalog, "saga"))
                .containsExactly("saga-coordination-with-compensation");
        assertThat(PatternRecipes.idsForEip(catalog, "throttle"))
                .containsExactly("throttling-rate-limiting");

        assertThat(PatternRecipes.idsForEip(catalog, "unmarshal")).isEmpty();
        assertThat(PatternRecipes.idsForEip(catalog, "to")).isEmpty();
        assertThat(PatternRecipes.idsForEip(catalog, "setBody")).isEmpty();
    }

}
