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

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.assist.KameletDefinitions;
import org.apache.camel.dsl.jbang.run.catalog.KameletModel;
import org.apache.camel.dsl.yaml.validator.YamlValidator;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.tooling.model.BodyTypeModel;
import org.apache.camel.tooling.model.DocSectionParser;
import org.apache.camel.tooling.model.EipModel;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The shared camel_catalog_doc tool, as the TUI's AI panel and every Camel MCP server expose it: written for what a
 * small model gets wrong most (a path option as a query parameter, an operator inside a simple placeholder).
 */
class CatalogDocsTest {

    private static JsonObject catalogDoc(Map<String, Object> args) throws Exception {
        Map<String, String> stringArgs = new HashMap<>();
        args.forEach((k, v) -> stringArgs.put(k, String.valueOf(v)));
        String json = String.valueOf(ToolRegistry.execute("camel_catalog_doc", new ToolContext(), stringArgs));
        return (JsonObject) Jsoner.deserialize(json);
    }

    private static String json(Map<String, Object> args) throws Exception {
        return catalogDoc(args).toJson();
    }

    @Test
    void theToolIsSharedAndInTheCoreSubset() {
        ToolDescriptor td = ToolRegistry.findTool("camel_catalog_doc");
        assertTrue(td.isCore(), "local models get it too");
        assertTrue(td.isReadOnly());
        assertTrue(ToolRegistry.authoringTools().contains(td));
        JsonObject schema = td.inputSchema();
        assertEquals("object", schema.getString("type"));
        assertTrue(schema.getMap("properties").containsKey("endpoint"));
        assertNull(schema.get("required"), "name or endpoint, neither alone is required");
    }

    /** CAMEL-24898: the YAML names of the data formats are answered, with the YAML shape. */
    @Test
    void theYamlNameOfADataFormatIsAnsweredWithItsShape() throws Exception {
        for (String name : List.of("json", "json-jackson", "jackson")) {
            JsonObject json = catalogDoc(Map.of("name", name));
            assertEquals("jackson", json.getString("name"), name);
            assertEquals("dataformat", json.getString("kind"), name);
            assertTrue(json.getString("yaml").startsWith("marshal: {json: {library: Jackson}}"), name);
        }
        JsonObject yaml = catalogDoc(Map.of("name", "yaml", "kind", "dataformat"));
        assertEquals("snakeYaml", yaml.getString("name"));
        assertTrue(yaml.getString("yaml").contains("yaml: {library: SnakeYAML}"));
        JsonObject xml = catalogDoc(Map.of("name", "xml"));
        assertEquals("jacksonXml", xml.getString("name"));
    }

    @Test
    void simpleLanguageListsItsFunctionsAndOperatorsCompactly() throws Exception {
        JsonObject result = catalogDoc(Map.of("name", "simple", "kind", "language"));

        assertEquals("language", result.getString("kind"));
        assertTrue(result.getInteger("functionCount") > 100, "the simple language has well over 100 functions");
        assertTrue(result.getInteger("operatorCount") > 20);
        JsonObject groups = result.getMap("functionGroups");
        assertTrue(groups.containsKey("number"));
        assertTrue(((Collection<?>) groups.get("number")).contains("random(min,max)"));
        assertTrue(result.getCollection("operatorSyntax").contains("LHS == RHS"));
        assertNull(result.get("functions"), "full entries only with a filter");
        assertTrue(result.getString("functionsHint").contains("optionsFilter"));
        assertTrue(result.getString("syntax").contains("BETWEEN placeholders"));
        assertEquals(List.of("functions", "operators", "ognl", "advanced"), result.getCollection("docPages"));
        assertNull(result.get("doc"));
        // a plain component or language without functions is unchanged
        assertNull(catalogDoc(Map.of("name", "constant", "kind", "language")).get("functionCount"));
    }

    @Test
    void componentOptionsSayWhetherTheyArePathOrQueryAndTheUriRulesComeAlong() throws Exception {
        JsonObject timer = catalogDoc(Map.of("name", "timer", "kind", "component"));

        assertEquals("timer:timerName", timer.getString("syntax"));
        String uriSyntax = timer.getString("uriSyntax");
        assertTrue(uriSyntax.startsWith("URI: timer:timerName?option=value"));
        assertTrue(uriSyntax.contains("(timerName) go in the path, never as ?name=value"));
        assertTrue(uriSyntax.contains("parameters: map"));
        assertTrue(uriSyntax.contains("camel.component.timer.<option>"));

        Map<String, JsonObject> byName = new HashMap<>();
        for (Object o : timer.getCollection("options")) {
            JsonObject opt = (JsonObject) o;
            byName.put(opt.getString("name") + "/" + opt.getString("scope"), opt);
        }
        assertEquals("path", byName.get("timerName/endpoint").getString("kind"));
        assertEquals("parameter", byName.get("period/endpoint").getString("kind"));
        // bridgeErrorHandler is advanced on the endpoint, so the common options list it as a component option
        assertNull(byName.get("bridgeErrorHandler/component").get("kind"), "component options are neither");
        // an option of both scopes is listed once, as the URI parameter it also is
        assertEquals("parameter", byName.get("includeMetadata/endpoint,component").getString("kind"));

        // a component whose syntax has no path options says so
        JsonObject direct = catalogDoc(Map.of("name", "direct", "kind", "component", "includeOptions", false));
        assertTrue(direct.getString("uriSyntax").contains("(name) go in the path"));
    }

    @Test
    void theFakeWorldsOfAComponent() throws Exception {
        // CAMEL-27257: the fake worlds of camel-test-dst for the consumer, as the catalog has them
        JsonObject sqs = catalogDoc(Map.of("name", "aws2-sqs", "kind", "component", "includeOptions", false));
        JsonArray worlds = (JsonArray) sqs.get("dstWorlds");
        assertNotNull(worlds, sqs.toJson());
        JsonObject world = (JsonObject) worlds.get(0);
        assertEquals("SqsWorld", world.getString("name"));
        assertEquals("org.apache.camel.component.aws2.sqs.dst.SqsWorld", world.getString("javaType"));
        assertTrue(world.getString("fake").startsWith("FakeSqs"), world.getString("fake"));
        assertTrue(((JsonArray) world.get("faults")).contains("ReceiveMessage fails"), world.toJson());
        assertTrue(((JsonArray) world.get("tests")).contains("SqsVisibilityDstTest"), world.toJson());
        assertTrue(sqs.getString("dstWorldsHint").contains("-Ddst.seed=<seed>"));
        assertTrue(sqs.getString("dstWorldsHint").contains("camel_catalog_doc name=test-dst"));

        // a component without a world says nothing of them
        JsonObject timer = catalogDoc(Map.of("name", "timer", "kind", "component", "includeOptions", false));
        assertNull(timer.get("dstWorlds"));
        assertNull(timer.get("dstWorldsHint"));
    }

    @Test
    void theBodyTypesSayWhatTheBodyIsAfterAStep() throws Exception {
        // CAMEL-24961: what the options of a component do not say, a line per side
        JsonObject xslt = catalogDoc(Map.of("name", "xslt", "kind", "component", "includeOptions", false));
        JsonObject sides = (JsonObject) xslt.get("bodyTypes");
        assertEquals("text, bytes, stream, file or pojo, as xml. The XML to transform: text, bytes, a stream, a file, a"
                     + " DOM or another javax.xml.transform.Source. A Map, a List or no body fails. With"
                     + " failOnNullBody=false: null, text, bytes, stream, file or pojo. Not known when source is set",
                sides.getString("producerIn"));
        assertTrue(sides.getString("producerOut").startsWith("text (java.lang.String). The result of the transformation."
                                                             + " With output=bytes: bytes (byte[]); output=DOM: pojo"));
        assertTrue(xslt.getString("bodyTypesHint").contains("a side not listed is not known"));

        // the options that make a side not known read as a list
        JsonObject jms = catalogDoc(Map.of("name", "jms", "kind", "component", "includeOptions", false));
        assertTrue(((JsonObject) jms.get("bodyTypes")).getString("producerIn")
                .endsWith(". Not known when jmsMessageType, messageConverter or transferExchange is set"));

        JsonObject json = catalogDoc(Map.of("name", "json", "kind", "dataformat", "includeOptions", false));
        assertTrue(((JsonObject) json.get("bodyTypes")).getString("unmarshalOut").startsWith("map or list. "));

        // a language: what its expressions read, and their result
        JsonObject xpath = catalogDoc(Map.of("name", "xpath", "kind", "language", "includeOptions", false));
        assertTrue(((JsonObject) xpath.get("bodyTypes")).getString("expressionOut")
                .startsWith("pojo (org.w3c.dom.NodeList). The nodes the expression selects. With resultType set: an object"
                            + " of the class it names, or null. With resultQName=STRING: text"));
        // CAMEL-25928: the option that names the class of the body
        JsonObject simple = catalogDoc(Map.of("name", "simple", "kind", "language", "includeOptions", false));
        assertTrue(((JsonObject) simple.get("bodyTypes")).getString("expressionOut")
                .endsWith(". With resultType set: an object of the class it names, or null"));

        // an EIP: the body after it, the body its steps start with, and the side of another model it comes from
        JsonObject split = catalogDoc(Map.of("name", "split", "kind", "eip", "includeOptions", false));
        JsonObject splitSides = (JsonObject) split.get("bodyTypes");
        assertTrue(splitSides.getString("eipSteps").startsWith("unknown. Each part of what the expression gives"));
        assertTrue(splitSides.getString("eipOut").startsWith("unchanged. The body as it was before the split"));
        assertTrue(splitSides.getString("eipOut").endsWith(". Not known when aggregationStrategy is set"));
        assertTrue(split.getString("bodyTypesHint").contains("eipOut the body after it"));
        JsonObject marshal = catalogDoc(Map.of("name", "marshal", "kind", "eip", "includeOptions", false));
        assertTrue(((JsonObject) marshal.get("bodyTypes")).getString("eipOut")
                .startsWith("what its data format marshals to. "));
        // CAMEL-25928: transformDataType leaves what the data type transformer of its toType makes
        JsonObject transformDataType
                = catalogDoc(Map.of("name", "transformDataType", "kind", "eip", "includeOptions", false));
        assertTrue(((JsonObject) transformDataType.get("bodyTypes")).getString("eipOut")
                .startsWith("what its data type transformer makes. "));
        assertEquals("what its data type transformer transforms",
                ((JsonObject) transformDataType.get("bodyTypes")).getString("eipIn"));
        JsonObject convertBodyTo = catalogDoc(Map.of("name", "convertBodyTo", "kind", "eip", "includeOptions", false));
        assertTrue(((JsonObject) convertBodyTo.get("bodyTypes")).getString("eipOut")
                .endsWith(". With type set: an object of the class it names, or null"));

        // a model that does not declare them, such as the batch settings of resequence, has none, rather than a guess
        JsonObject batchConfig = catalogDoc(Map.of("name", "batchConfig", "kind", "eip", "includeOptions", false));
        assertNull(batchConfig.get("bodyTypes"));
        assertNull(batchConfig.get("bodyTypesHint"));
    }

    @Test
    void aBodyWithoutCarriersIsUnknown() {
        // the build rejects it, but a catalog read from elsewhere may have one: the line says unknown
        BodyTypeModel side = new BodyTypeModel();
        side.setCarriers(List.of("text"));
        BodyTypeModel.OptionBodyTypeModel bytes = new BodyTypeModel.OptionBodyTypeModel();
        bytes.setOption("output");
        bytes.setValue("bytes");
        side.getByOption().add(bytes);
        JsonObject lines = CatalogDocs.bodyTypes(Map.of(BodyTypeModel.PRODUCER_OUT, side));
        assertEquals("text. With output=bytes: unknown", lines.getString(BodyTypeModel.PRODUCER_OUT));
    }

    @Test
    void aBodyForAnyValueOfAnOption() {
        // CAMEL-25928: with variableReceive set, the body stays as it was, whatever the value
        BodyTypeModel side = new BodyTypeModel();
        side.setFrom(BodyTypeModel.PRODUCER_OUT);
        BodyTypeModel.OptionBodyTypeModel variable = new BodyTypeModel.OptionBodyTypeModel();
        variable.setOption("variableReceive");
        variable.setValue(BodyTypeModel.ANY_VALUE);
        variable.setCarriers(List.of("unchanged"));
        side.getByOption().add(variable);
        JsonObject lines = CatalogDocs.bodyTypes(Map.of(BodyTypeModel.EIP_OUT, side));
        assertEquals("what the producer of its endpoint leaves. With variableReceive set: unchanged",
                lines.getString(BodyTypeModel.EIP_OUT));
    }

    @Test
    void anOptionValueCanNameTheClassOfTheBody() throws Exception {
        // CAMEL-25928: the class of the one row of sql with outputType=SelectOne
        JsonObject sql = catalogDoc(Map.of("name", "sql", "kind", "component", "includeOptions", false));
        assertTrue(((JsonObject) sql.get("bodyTypes")).getString("producerOut")
                .contains("outputType=SelectOne: map, value or null, or an object of the class outputClass names when it is"
                          + " set"));
    }

    @Test
    void endpointArgumentValidatesAUriAgainstTheComponent() throws Exception {
        JsonObject bad = catalogDoc(Map.of("endpoint", "timer:tick?period=5s&fixedRte=true&repeatCount=abc"));
        assertEquals("timer", bad.getString("name"));
        assertFalse(bad.getBoolean("valid"));
        Collection<?> problems = bad.getCollection("problems");
        assertTrue(problems.stream().anyMatch(p -> p.toString().contains("Unknown option 'fixedRte'")
                && p.toString().contains("fixedRate")), problems.toString());
        assertTrue(problems.stream().anyMatch(p -> p.toString().contains("Invalid integer value 'abc'")
                && p.toString().contains("repeatCount")), problems.toString());
        assertTrue(bad.getString("uriSyntax").contains("(timerName) go in the path"));
        // the options the URI uses come with their docs, the path option included
        Collection<?> used = bad.getCollection("usedOptions");
        assertTrue(used.stream().map(JsonObject.class::cast).anyMatch(o -> "timerName".equals(o.getString("name"))
                && "path".equals(o.getString("kind")) && "tick".equals(o.getString("value"))));
        assertTrue(used.stream().map(JsonObject.class::cast).anyMatch(o -> "period".equals(o.getString("name"))
                && "5s".equals(o.getString("value")) && o.getString("description") != null));

        JsonObject good = catalogDoc(Map.of("endpoint", "timer:tick?period=5s", "name", "ignored"));
        assertTrue(good.getBoolean("valid"));
        assertTrue(good.getCollection("problems").isEmpty());
        assertTrue(good.getString("message").contains("valid"));

        // a wrong scheme is answered with the closest components, a non-URI with an error
        JsonObject scheme = catalogDoc(Map.of("endpoint", "mqt:temperature"));
        assertTrue(scheme.getString("error").contains("no component named 'mqt'"));
        assertFalse(scheme.getCollection("suggestions").isEmpty());
        assertTrue(catalogDoc(Map.of("endpoint", "no-scheme-here")).getString("error").contains("Not an endpoint URI"));
        assertTrue(catalogDoc(Map.of()).getString("error").contains("required"));
    }

    @Test
    void aMisspelledNameSuggestsTheNameItIsATypoOf() throws Exception {
        // the suggestions match by name, alias and title: a typo had none (CAMEL-26932)
        JsonObject artifact = catalogDoc(Map.of("name", "kafak"));
        assertTrue(artifact.getString("error").contains("not found"), artifact.toJson());
        assertEquals(List.of("kafka"), artifact.getCollection("suggestions"), artifact.toJson());

        JsonObject component = catalogDoc(Map.of("name", "platfrom-http", "kind", "component"));
        assertEquals(List.of("platform-http"), component.getCollection("suggestions"), component.toJson());
        JsonObject dataFormat = catalogDoc(Map.of("name", "jakson", "kind", "dataformat"));
        assertEquals(List.of("jackson"), dataFormat.getCollection("suggestions"), dataFormat.toJson());
        JsonObject language = catalogDoc(Map.of("name", "simpel", "kind", "language"));
        assertEquals(List.of("simple"), language.getCollection("suggestions"), language.toJson());
        JsonObject eip = catalogDoc(Map.of("name", "spilt", "kind", "eip"));
        assertEquals(List.of("split"), eip.getCollection("suggestions"), eip.toJson());

        // a name that is close to nothing still has no suggestions
        assertNull(catalogDoc(Map.of("name", "nosuchthing")).get("suggestions"));
    }

    @Test
    void docPageReturnsALanguageSubPageAsText() throws Exception {
        JsonObject operators = catalogDoc(Map.of("name", "simple", "kind", "language", "docPage", "operators"));
        assertTrue(operators.getString("doc").contains("There *must* be spaces around the operator"));
        assertNull(operators.get("operatorCount"), "the page is the answer; no function or operator lists around it");
        assertNull(operators.get("options"));
        assertTrue(operators.getString("syntax").contains("BETWEEN placeholders"), "the primer stays");

        JsonObject missing = catalogDoc(Map.of("name", "simple", "kind", "language", "docPage", "nope"));
        assertTrue(missing.getString("error").contains("nope"));
        assertTrue(missing.getCollection("docPages").contains("functions"));
        // languages without sub-pages advertise none
        assertNull(catalogDoc(Map.of("name", "constant", "kind", "language")).get("docPages"));
    }

    @Test
    void docPageReturnsASectionOfAnEipPage() throws Exception {
        // the EIP answer left docPage out without a word, so a model asked for one section after another (qwen4 night)
        JsonObject section = catalogDoc(Map.of("name", "split", "kind", "eip", "docPage", "Splitting With a Delimiter"));
        assertEquals("Splitting With a Delimiter", section.getString("section"));
        assertTrue(section.getString("doc").contains("delimiter"), section.toJson());
        assertNull(section.get("options"), "the section is the answer");

        JsonObject missing = catalogDoc(Map.of("name", "split", "kind", "eip", "docPage", "Split producer binding"));
        assertTrue(missing.getString("error").contains("No section 'split producer binding'"), missing.toJson());
        assertTrue(missing.getCollection("sections").contains("Splitting With a Delimiter"), missing.toJson());
        assertNotNull(missing.get("sampleHint"));
    }

    /**
     * q4h night (qwen4, Dec 2026): a model asked for the Rest DSL with kind=bean 15 times, and each answer said only
     * that there is no such bean. A name of another kind is answered as it is without kind, with a note.
     */
    @Test
    void aNameOfAnotherKindIsAnsweredWithoutKind() throws Exception {
        JsonObject restDsl = catalogDoc(Map.of("name", "rest-dsl", "kind", "bean",
                "docPage", "Binding to POJOs using data formats"));
        assertNull(restDsl.get("error"), restDsl.toJson());
        assertTrue(restDsl.getString("source").startsWith("rest-dsl-binding.adoc"), restDsl.toJson());
        assertEquals("rest-dsl is not of kind bean: this is the answer for it without kind.", restDsl.getString("kindNote"));

        JsonObject file = catalogDoc(Map.of("name", "file", "kind", "eip"));
        assertEquals("file", file.getString("name"), file.toJson());
        assertEquals("file is not of kind eip: this is the answer for it without kind.", file.getString("kindNote"));

        // the right kind, or a name that is nothing: no note
        assertNull(catalogDoc(Map.of("name", "file", "kind", "component")).get("kindNote"));
        JsonObject nothing = catalogDoc(Map.of("name", "nosuchthing", "kind", "bean"));
        assertTrue(nothing.getString("error").startsWith("Bean not found: nosuchthing"), nothing.toJson());
        assertNull(nothing.get("kindNote"));
    }

    /**
     * q4i night (qwen4, Dec 2026): a model asked for a bean OllamaChatModel up to 15 times in a step, and each answer
     * said only that there is no such bean. The error says it is a class of a library, and where the docs name it.
     */
    @Test
    void aLibraryClassSaysWhereTheDocsNameIt() throws Exception {
        JsonObject model = catalogDoc(Map.of("name", "OllamaChatModel", "kind", "bean"));
        String error = model.getString("error");
        assertTrue(error.startsWith("Bean not found: OllamaChatModel. OllamaChatModel is a model class of LangChain4j"),
                model.toJson());
        assertTrue(error.contains("camel_catalog_doc name=langchain4j-chat docPage=\"Configuring the model by provider\""),
                error);
        // with its package, and an embedding model
        assertTrue(catalogDoc(Map.of("name", "dev.langchain4j.model.ollama.OllamaChatModel", "kind", "bean"))
                .getString("error").contains("name=langchain4j-chat docPage="));
        assertTrue(catalogDoc(Map.of("name", "OllamaEmbeddingModel", "kind", "bean"))
                .getString("error").contains("name=langchain4j-embeddings docPage="));

        // another class: the components whose docs name it, with the sections
        String template = catalogDoc(Map.of("name", "JdbcTemplate", "kind", "bean")).getString("error");
        assertTrue(template.contains("JdbcTemplate is not a bean of the Camel catalog: it is a class of a library."), template);
        assertTrue(template.contains("camel_catalog_doc name=sql docPage=\""), template);

        // a class no doc names, and a name that is not a class: the error as it was
        assertEquals("Bean not found: NoSuchLibraryClass",
                catalogDoc(Map.of("name", "NoSuchLibraryClass", "kind", "bean")).getString("error"));
        assertTrue(catalogDoc(Map.of("name", "nosuchthing", "kind", "bean")).getString("error")
                .endsWith("nosuchthing"));
    }

    @Test
    void docPageOfAnEipWithoutSectionsSaysSo() throws Exception {
        JsonObject missing = catalogDoc(Map.of("name", "otherwise", "kind", "eip", "docPage", "Usage"));
        assertTrue(missing.getString("error").contains("The EIP otherwise has no doc page with sections"),
                missing.toJson());
        assertNull(missing.get("sections"));
    }

    @Test
    void aSectionIsFoundByItsEarlierTitles() {
        // the heading keeps the ids of the titles a section had, and a model asks for the title it knows
        List<DocSectionParser.Section> sections = DocSectionParser.parse("""
                == Example

                Text with [[_not_a_heading]] an id.

                == [[_binding_to_pojo_classes]][[_binding]]Java Objects

                More text.

                == Binding to POJO classes with a tool

                The last text.
                """);
        assertEquals("Java Objects", CatalogDocs.findSection(sections, "Binding to POJO classes").title());
        assertEquals("Java Objects", CatalogDocs.findSection(sections, "_binding_to_pojo_classes").title());
        assertEquals("Java Objects", CatalogDocs.findSection(sections, "binding").title());
        assertEquals("Java Objects", CatalogDocs.findSection(sections, "Java objects").title());
        assertEquals("Binding to POJO classes with a tool", CatalogDocs.findSection(sections, "with a tool").title());
        assertNull(CatalogDocs.findSection(sections, "Not a heading"));
    }

    @Test
    void docPageOfTheRestEipIsASectionOfTheRestDslPages() throws Exception {
        // the rest EIP has no EIP page: a model asked for its Rest DSL section 12 times in a row (q4f benchmark)
        JsonObject section = catalogDoc(Map.of("name", "rest", "kind", "eip", "docPage", "Rest DSL"));
        assertEquals("Example", section.getString("section"), section.toJson());
        assertTrue(section.getString("source").startsWith("rest-dsl.adoc"), section.toJson());
        assertTrue(section.getString("doc").contains("- rest:"), "the YAML tab of the page");

        JsonObject binding
                = catalogDoc(Map.of("name", "post", "kind", "eip", "docPage", "Binding to POJOs using data formats"));
        assertTrue(binding.getString("source").startsWith("rest-dsl-binding.adoc"), binding.toJson());
        // q4k night (qwen4, Dec 2026): this section held the restConfiguration options and OAuth as subsections, and
        // its answer was cut at 18000 characters; contracts-rest-code-first s2 read it again and again without a write
        assertNull(binding.get("truncated"), "the binding section is answered whole");
        assertFalse(binding.getString("doc").contains("apiContextPath"),
                "the restConfiguration options are on their own page");
        // the other sections of the binding page, to ask for next; not those of the other Rest DSL pages
        assertTrue(binding.getCollection("pageSections").contains("The Body in the Route"), binding.toJson());
        assertTrue(binding.getCollection("pageSections").contains("JSON or XML"), binding.toJson());
        assertFalse(binding.getCollection("pageSections").contains("Example"), "not the section of the answer");
        assertFalse(binding.getCollection("pageSections").contains("Rest DSL configuration options"));

        JsonObject pojoType = catalogDoc(Map.of("name", "rest-dsl", "docPage", "The POJO type of a REST verb"));
        assertTrue(pojoType.getString("doc").contains("record"), pojoType.toJson());

        // the contract-first section that a code-first step asked for (q4k): it points to the type of a verb
        JsonObject contractFirst = catalogDoc(Map.of("name", "rest-dsl", "docPage", "Binding to POJO classes"));
        assertTrue(contractFirst.getString("source").startsWith("rest-dsl-openapi.adoc"), contractFirst.toJson());
        assertTrue(contractFirst.getString("doc").contains("The POJO type of a REST verb"), contractFirst.toJson());

        JsonObject options = catalogDoc(Map.of("name", "rest-dsl", "docPage", "Rest DSL configuration options"));
        assertTrue(options.getString("source").startsWith("rest-dsl-configuration.adoc"), options.toJson());
        assertTrue(options.getString("doc").contains("apiContextPath"), options.toJson());
        JsonObject oauth = catalogDoc(Map.of("name", "rest-dsl", "docPage", "OAuth Bearer token validation"));
        assertTrue(oauth.getString("source").startsWith("rest-dsl-configuration.adoc"), oauth.toJson());

        // the page names as a model writes them
        JsonObject byPage = catalogDoc(Map.of("name", "rest-dsl", "docPage", "Returning an HTTP status code"));
        assertEquals("Status Codes", byPage.getString("section"), byPage.toJson());

        JsonObject missing = catalogDoc(Map.of("name", "rest", "kind", "eip", "docPage", "main"));
        assertTrue(missing.getString("error").contains("Rest DSL pages of the user manual"), missing.toJson());
        assertTrue(missing.getCollection("sections").contains("Status Codes"), missing.toJson());
        assertTrue(missing.getString("componentDoc").contains("kind=component"), missing.toJson());

        JsonObject rest = catalogDoc(Map.of("name", "rest", "kind", "eip"));
        assertTrue(rest.getString("restDslDoc").contains("Status Codes"), rest.toJson());
        assertNull(catalogDoc(Map.of("name", "split", "kind", "eip")).get("restDslDoc"));
    }

    @Test
    void filterReturnsMatchingFunctionsWithParametersAndExamples() throws Exception {
        JsonObject result = catalogDoc(Map.of("name", "simple", "kind", "language", "optionsFilter", "random"));

        assertTrue(result.getInteger("matchedFunctions") >= 1);
        JsonObject random = result.getCollection("functions").stream()
                .map(JsonObject.class::cast)
                .filter(fn -> "random(min,max)".equals(fn.getString("name")))
                .findFirst().orElseThrow();
        assertEquals("number", random.getString("group"));
        assertEquals(2, random.getCollection("params").size());
        assertFalse(random.getCollection("examples").isEmpty());
        assertEquals(0, result.getInteger("matchedOperators"));
        assertNull(result.get("functionGroups"));

        // a group name matches every function of the group, and operators are found by their kind
        JsonObject dates = catalogDoc(Map.of("name", "simple", "kind", "language", "optionsFilter", "date"));
        assertTrue(dates.getInteger("matchedFunctions") >= 2);
        JsonObject binary = catalogDoc(Map.of("name", "simple", "kind", "language", "optionsFilter", "binary"));
        assertTrue(binary.getInteger("matchedOperators") > 5);
        JsonObject eq = (JsonObject) binary.getCollection("operators").iterator().next();
        assertEquals("LHS == RHS", eq.getString("syntax"));

        // CAMEL-24874: the init block operators are in the catalog, so a model asking about a local function or the
        // init block gets the syntax and a complete example instead of the whole advanced page
        JsonObject init = catalogDoc(Map.of("name", "simple", "kind", "language", "optionsFilter", "init"));
        assertEquals("init", init.getString("operatorKind"));
        assertEquals(2, init.getInteger("matchedOperators"));
        JsonObject function = init.getCollection("operators").stream()
                .map(JsonObject.class::cast)
                .filter(op -> "~:=".equals(op.getString("name")))
                .findFirst().orElseThrow();
        assertEquals("$name ~:= expr ~> expr;", function.getString("syntax"));
        String example = (String) function.getCollection("examples").iterator().next();
        assertTrue(example.startsWith("$init{\n") && example.contains("}init$\n"), example);
        JsonObject summary = catalogDoc(Map.of("name", "simple", "kind", "language"));
        assertTrue(summary.getCollection("operatorSyntax").contains("$name := expr;"));
    }

    @Test
    void aGroupNameReturnsTheGroupOnlyAndAFunctionNameComesFirst() throws Exception {
        // CAMEL-24804: date is a group of two functions, and two more mention a date in their description
        JsonObject dates = catalogDoc(Map.of("name", "simple", "kind", "language", "optionsFilter", "date"));
        assertEquals("date", dates.getString("functionGroup"));
        assertEquals(2, dates.getInteger("matchedFunctions"));
        dates.getCollection("functions").forEach(fn -> assertEquals("date", ((JsonObject) fn).getString("group")));

        // string is a group of a dozen or so, while most descriptions say "string" somewhere
        JsonObject strings = catalogDoc(Map.of("name", "simple", "kind", "language", "optionsFilter", "string"));
        assertEquals("string", strings.getString("functionGroup"));
        assertTrue(strings.getInteger("matchedFunctions") < 25,
                "the group, not the catalog: " + strings.getInteger("matchedFunctions"));
        strings.getCollection("functions").forEach(fn -> assertEquals("string", ((JsonObject) fn).getString("group")));

        // a function name comes first, with or without its parameters, then the word matches
        for (String name : List.of("random", "RANDOM", "random(min,max)")) {
            JsonObject random = catalogDoc(Map.of("name", "simple", "kind", "language", "optionsFilter", name));
            assertNull(random.get("functionGroup"));
            JsonObject first = (JsonObject) random.getCollection("functions").iterator().next();
            assertEquals("random(min,max)", first.getString("name"), name);
        }

        // a function name comes first even when a group has the same name
        JsonObject function = catalogDoc(Map.of("name", "simple", "kind", "language", "optionsFilter", "function"));
        assertEquals("function(name,exp)",
                ((JsonObject) function.getCollection("functions").iterator().next()).getString("name"));

        // an operator kind is that kind only, and an operator itself comes first
        JsonObject logical = catalogDoc(Map.of("name", "simple", "kind", "language", "optionsFilter", "logical"));
        assertEquals("logical", logical.getString("operatorKind"));
        assertTrue(logical.getInteger("matchedOperators") >= 2);
        logical.getCollection("operators").forEach(op -> assertEquals("logical", ((JsonObject) op).getString("kind")));
        JsonObject eq = catalogDoc(Map.of("name", "simple", "kind", "language", "optionsFilter", "=="));
        assertNull(eq.get("operatorKind"));
        assertEquals("==", ((JsonObject) eq.getCollection("operators").iterator().next()).getString("name"));
    }

    @Test
    void aBrokerWithoutAComponentOfItsOwnFindsJms() {
        // CAMEL-25783: nothing in the catalog is named artemis, so a model asking for it found nothing
        DefaultCamelCatalog catalog = new DefaultCamelCatalog();
        for (String term : List.of("artemis", "ibm mq")) {
            JsonArray matches = (JsonArray) CatalogDocs.find(catalog, term, null, 10).get("matches");
            JsonObject first = (JsonObject) matches.get(0);
            assertEquals("jms", first.getString("name"), term);
            assertTrue(first.getString("note").contains("Connecting to a broker"), first.toJson());
        }
    }

    /** The one element of a JSON list by a field: models wrote $[?(...)][0], an empty list (the r20 REST runs). */
    @Test
    void theJsonPathAnswerSaysHowToPickOneElement() throws Exception {
        JsonObject doc = catalogDoc(Map.of("name", "jsonpath"));
        assertTrue(doc.getString("usage").contains("resultType: java.util.Map"), doc.getString("usage"));
        assertTrue(doc.getString("usage").contains("an index after the filter gives an empty list"), doc.getString("usage"));
    }

    @Test
    void aWrongHeaderNameIsAnsweredWithTheRightOne() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        JsonObject result = CatalogDocs.find(catalog, "CamelHttpStatusCode", null, 10);
        assertTrue(result.getString("header").startsWith("Camel has no header CamelHttpStatusCode"), result.toJson());
        assertTrue(result.getString("header").contains("CamelHttpResponseCode (Exchange.HTTP_RESPONSE_CODE)"));
        assertNull(CatalogDocs.find(catalog, "CamelHttpResponseCode", null, 10).get("header"));
    }

    @Test
    void anInterfaceNameFindsTheBuiltInBeans() {
        org.apache.camel.catalog.CamelCatalog catalog = new org.apache.camel.catalog.DefaultCamelCatalog();
        var result = CatalogDocs.find(catalog, "AggregationStrategy", "bean", 20);
        var matches = (org.apache.camel.util.json.JsonArray) result.get("matches");
        assertTrue(matches.size() >= 5, "found " + matches.size());
        var first = (org.apache.camel.util.json.JsonObject) matches.get(0);
        assertEquals("org.apache.camel.AggregationStrategy", first.getString("interfaceType"));
        assertTrue(matches.stream().anyMatch(
                m -> "StringAggregationStrategy".equals(((org.apache.camel.util.json.JsonObject) m).getString("name"))));

        var doc = CatalogDocs.catalogDoc(catalog, "StringAggregationStrategy", null, "bean", null, null, false, false, null);
        assertEquals("org.apache.camel.processor.aggregate.StringAggregationStrategy", doc.getString("javaType"));
        assertTrue(doc.getString("declare")
                .contains("type: \"#class:org.apache.camel.processor.aggregate.StringAggregationStrategy\""));
        assertTrue(doc.getString("use").contains("aggregationStrategy: stringAggregationStrategy"));

        assertTrue(CatalogDocs.beansOfInterface(catalog, "org.apache.camel.AggregationStrategy").stream()
                .anyMatch(b -> b.startsWith("GroupedBodyAggregationStrategy (")));
    }

    @Test
    void theBeansEntryOfTheYamlDslIsKnown() throws Exception {
        // CAMEL-25719: a model that had to declare a bean looked up beans four times in one step and was told "EIP not
        // found", while camel_catalog_sample had the example; the items of beans are bean factories
        for (Map<String, Object> args : List.<Map<String, Object>> of(Map.of("name", "beans"),
                Map.of("name", "beans", "kind", "eip"))) {
            JsonObject doc = catalogDoc(args);
            assertEquals("beans", doc.getString("name"), String.valueOf(doc));
            assertTrue(doc.getString("placement").startsWith("top-level entry"), doc.getString("placement"));
            assertTrue(doc.getString("description").contains("${bean:name.method}"), doc.getString("description"));
            assertTrue(String.valueOf(doc.get("options")).contains("properties"), String.valueOf(doc.get("options")));
            assertTrue(doc.getString("sample").contains("- beans:"), doc.getString("sample"));
            assertNull(doc.get("sampleHint"), "the example is in the answer");
        }

        CamelCatalog catalog = new DefaultCamelCatalog();
        for (String term : List.of("beans", "bean")) {
            JsonArray matches = (JsonArray) CatalogDocs.find(catalog, term, null, 10).get("matches");
            assertTrue(matches.stream().anyMatch(m -> "beans".equals(((JsonObject) m).getString("name"))),
                    term + ": " + matches);
        }
        // the bean EIP comes first for bean, which is also the name of an EIP
        JsonArray eips = (JsonArray) CatalogDocs.find(catalog, "bean", "eip", 10).get("matches");
        assertEquals("bean", ((JsonObject) eips.get(0)).getString("name"));
    }

    @Test
    void sslContextParametersIsKnown() throws Exception {
        // CAMEL-25735: a top-level entry of the YAML DSL whose model is an application model of the catalog (models-app),
        // not an EIP model; camel_catalog_doc and camel_catalog_find answered that nothing was found
        JsonObject doc = catalogDoc(Map.of("name", "sslContextParameters"));
        assertEquals("sslContextParameters", doc.getString("name"), String.valueOf(doc));
        assertTrue(doc.getString("placement").startsWith("top-level entry"), doc.getString("placement"));
        assertTrue(String.valueOf(doc.get("options")).contains("keyStore"), String.valueOf(doc.get("options")));
        assertFalse(doc.getString("description").contains("&lt;"), doc.getString("description"));
        assertNotNull(doc.get("sampleHint"), "camel-configuration-utilities.adoc has an example");

        JsonArray matches = (JsonArray) CatalogDocs.find(new DefaultCamelCatalog(), "ssl", null, 10).get("matches");
        assertTrue(matches.stream().anyMatch(m -> "sslContextParameters".equals(((JsonObject) m).getString("name"))),
                String.valueOf(matches));
    }

    @Test
    void anEipAliasFindsTheEip() throws Exception {
        // the aliases of the EIP models (fan-out, dedup, rate-limit) are what a model asks with; the former
        // camel_catalog_eips tool matched them, now camel_catalog_find and camel_catalog_doc do
        org.apache.camel.catalog.CamelCatalog catalog = new org.apache.camel.catalog.DefaultCamelCatalog();
        var result = CatalogDocs.find(catalog, "fan-out", "eip", 5);
        var matches = (org.apache.camel.util.json.JsonArray) result.get("matches");
        var first = (org.apache.camel.util.json.JsonObject) matches.get(0);
        assertEquals("eip", first.getString("kind"));
        assertEquals("multicast", first.getString("name"));
        assertTrue(first.getCollection("aliases").contains("fan-out"));

        // without a kind the EIPs are searched with the rest
        result = CatalogDocs.find(catalog, "dedup", null, 5);
        matches = (org.apache.camel.util.json.JsonArray) result.get("matches");
        assertTrue(matches.stream().anyMatch(
                m -> "idempotentConsumer".equals(((org.apache.camel.util.json.JsonObject) m).getString("name"))));

        // the doc of an alias is the doc of the EIP, saying which term it matched
        JsonObject doc = catalogDoc(Map.of("name", "rate-limit", "kind", "eip"));
        assertEquals("throttle", doc.getString("name"));
        assertEquals("rate-limit", doc.getString("matchedTerm"));
        doc = catalogDoc(Map.of("name", "fan-out"));
        assertEquals("multicast", doc.getString("name"));
        assertEquals("fan-out", doc.getString("matchedTerm"));
        assertNull(catalogDoc(Map.of("name", "multicast")).get("matchedTerm"), "an exact name matched no term");

        JsonObject missing = catalogDoc(Map.of("name", "no-such-pattern", "kind", "eip"));
        assertTrue(missing.getString("error").contains("no-such-pattern"));
    }

    @Test
    void aComponentListsItsHeadersOnRequest() throws Exception {
        JsonObject doc = catalogDoc(Map.of("name", "kafka", "kind", "component"));
        assertNull(doc.get("headers"), "headers only on request, they are many");
        assertEquals("org.apache.camel", doc.getString("groupId"));
        assertEquals("camel-kafka", doc.getString("artifactId"));
        assertFalse(doc.getString("version").isBlank(), "the Maven coordinates are complete");

        doc = catalogDoc(Map.of("name", "kafka", "kind", "component", "includeHeaders", true, "includeOptions", false));
        assertNull(doc.get("options"));
        var headers = (org.apache.camel.util.json.JsonArray) doc.get("headers");
        var key = headers.stream().map(h -> (org.apache.camel.util.json.JsonObject) h)
                .filter(h -> "CamelKafkaKey".equals(h.getString("name"))).findFirst().orElseThrow();
        assertEquals("org.apache.camel.component.kafka.KafkaConstants#KEY", key.getString("constantName"));
        assertEquals("Object", key.getString("javaType"));
        assertEquals("common", key.getString("group"));
        assertTrue(key.getBoolean("required"));
        assertTrue(key.getString("description").contains("key"));
    }

    /**
     * CAMEL-26877: an EIP lists the exchange properties it sets, as a component lists its headers. No answer for split
     * named CamelSplitSize, which a streaming split sets on its last message only (r32 of the local-model benchmark).
     */
    @Test
    void anEipListsTheExchangePropertiesItSets() throws Exception {
        JsonObject split = catalogDoc(Map.of("name", "split", "kind", "eip"));
        JsonObject size = exchangeProperty(split, "CamelSplitSize");
        assertEquals("int", size.getString("javaType"));
        assertTrue(size.getString("description").contains("not applied for stream based splitting"), size.toJson());
        // the name, type and description of a message header, nothing more
        assertEquals(List.of("name", "javaType", "description"), List.copyOf(size.keySet()));
        assertEquals("boolean", exchangeProperty(split, "CamelSplitComplete").getString("javaType"));
        assertEquals("int", exchangeProperty(split, "CamelSplitIndex").getString("javaType"));

        // a filter matches their names and descriptions, as it matches the options
        JsonObject camel = catalogDoc(Map.of("name", "split", "kind", "eip", "optionsFilter", "Camel"));
        assertTrue(exchangePropertyNames(camel).containsAll(List.of("CamelSplitIndex", "CamelSplitComplete",
                "CamelSplitSize")), camel.toJson());
        JsonObject byCounter = catalogDoc(Map.of("name", "split", "kind", "eip", "optionsFilter", "counter"));
        assertEquals(List.of("CamelSplitIndex"), exchangePropertyNames(byCounter));
        assertEquals(0, byCounter.getInteger("matchedOptions"));
        // the filter matched something, so no closest options and no other place to look
        assertNull(byCounter.get("closestOptions"), byCounter.toJson());
        assertNull(byCounter.get("elsewhere"), byCounter.toJson());
        // an option the filter matches leaves out the exchange properties it does not match
        JsonObject streaming = catalogDoc(Map.of("name", "split", "kind", "eip", "optionsFilter", "streaming"));
        assertNotNull(option(streaming, "streaming"));
        assertNull(streaming.get("exchangeProperties"), streaming.toJson());

        // an EIP without exchange properties is unchanged
        assertNull(catalogDoc(Map.of("name", "filter", "kind", "eip")).get("exchangeProperties"));
        assertNull(catalogDoc(Map.of("name", "choice", "kind", "eip", "optionsFilter", "Camel")).get("exchangeProperties"));
    }

    /** CAMEL-26877: the page of an EIP lists its exchange properties, not the include line that renders them. */
    @Test
    void theEipPageHasItsExchangeProperties() throws Exception {
        String loop = catalogDoc(Map.of("name", "loop", "kind", "eip", "includeDoc", true)).getString("doc");
        assertFalse(loop.contains("eip-exchangeProperties"), "the include line is replaced");
        assertTrue(loop.contains("== Exchange properties"), "the section is kept");
        assertTrue(loop.contains(
                "\n* CamelLoopSize (int): Total number of loops. This is not available if running the loop in while loop mode."),
                "listed in the section");
        String choice = catalogDoc(Map.of("name", "choice", "kind", "eip", "includeDoc", true)).getString("doc");
        assertFalse(choice.contains("xchange properties"), "no section for an EIP that has none");
    }

    private static JsonObject exchangeProperty(JsonObject doc, String name) {
        return ((JsonArray) doc.get("exchangeProperties")).stream().map(JsonObject.class::cast)
                .filter(p -> name.equals(p.getString("name"))).findFirst().orElseThrow(() -> new AssertionError(
                        name + " not in " + doc.toJson()));
    }

    private static List<String> exchangePropertyNames(JsonObject doc) {
        JsonArray properties = (JsonArray) doc.get("exchangeProperties");
        assertNotNull(properties, doc.toJson());
        return properties.stream().map(p -> ((JsonObject) p).getString("name")).toList();
    }

    @Test
    void theCommonOptionsAreTheDefaultAndTheScopeWidensThem() throws Exception {
        // the answer for kafka stays readable: deprecated and advanced options only on request, said in the answer
        JsonObject common = catalogDoc(Map.of("name", "kafka", "kind", "component"));
        int matched = common.getInteger("matchedOptions");
        int omitted = common.getInteger("omittedOptions");
        assertTrue(omitted > 10, "kafka has many advanced options, omitted " + omitted);
        assertTrue(common.getString("optionsHint").contains("includeOptions=all"));
        assertTrue(common.getCollection("options").stream()
                .noneMatch(o -> "isolationLevel".equals(((JsonObject) o).getString("name"))), "advanced");

        JsonObject all = catalogDoc(Map.of("name", "kafka", "kind", "component", "includeOptions", "all"));
        assertEquals(matched + omitted, all.getInteger("matchedOptions"));
        assertNull(all.get("omittedOptions"));
        // listed in full or, past the limit, by name (CAMEL-25541)
        assertTrue(all.getCollection("options").stream()
                .anyMatch(o -> "isolationLevel".equals(((JsonObject) o).getString("name")))
                || all.getCollection("moreOptions").contains("isolationLevel"));

        JsonObject required = catalogDoc(Map.of("name", "kafka", "kind", "component", "includeOptions", "required"));
        assertTrue(required.getInteger("matchedOptions") < 5);
        assertTrue(required.getCollection("options").stream().allMatch(o -> ((JsonObject) o).getBoolean("required")));
        assertTrue(required.getString("optionsHint").contains("required options only"));

        // a filter names what it wants, so it searches the advanced options too
        JsonObject filtered = catalogDoc(Map.of("name", "kafka", "kind", "component", "optionsFilter", "isolationLevel"));
        assertTrue(filtered.getInteger("matchedOptions") >= 1);
        assertNull(filtered.get("omittedOptions"));

        // the other kinds scope the same way, true is common and a wrong value is an error
        assertNotNull(catalogDoc(Map.of("name", "split", "kind", "eip", "includeOptions", "true")).get("options"));
        assertNull(catalogDoc(Map.of("name", "split", "kind", "eip", "includeOptions", "false")).get("options"));
        assertTrue(catalogDoc(Map.of("name", "split", "includeOptions", "some")).getString("error")
                .contains("includeOptions"));
    }

    @Test
    void aMainOptionGroupAskedForAsAComponentListsItsKeys() throws Exception {
        // a model asked for resilience4j as a component when it wanted the camel.resilience4j.* keys
        Map<String, String> args = new HashMap<>();
        args.put("name", "resilience4j");
        args.put("kind", "component");
        String json = String.valueOf(ToolRegistry.execute("camel_catalog_doc", new ToolContext(), args));
        JsonObject o = (JsonObject) Jsoner.deserialize(json);
        assertEquals("main-options", o.getString("kind"));
        assertEquals("camel.resilience4j", o.getString("group"));
        assertTrue(o.getString("note").contains("not a component"), o.getString("note"));
        assertTrue(json.contains("camel.resilience4j.failureRateThreshold"), json);
        // the route first: asked this way to "add a resilience4jConfiguration", a model wrote the keys to
        // application.properties instead of configuring the circuit breaker of its route (the local-model benchmark)
        String note = o.getString("note");
        assertTrue(note.contains("set its options in the route, under circuitBreaker: resilience4jConfiguration:"), note);
        assertTrue(note.indexOf("circuitBreaker:") < note.indexOf("camel.resilience4j.*"), note);
        // a reload applies the defaults of the circuit breakers (CAMEL-26320)
        assertFalse(note.contains("does not apply"), note);
        assertFalse(catalogDoc(Map.of("name", "camel.resilience4j.slidingWindowSize")).getString("note")
                .contains("does not apply"));
        assertEquals("circuitBreaker: {resilience4jConfiguration: {...}}", o.getString("inTheRoute"));
        JsonObject faultTolerance = catalogDoc(Map.of("name", "faulttolerance", "kind", "component"));
        assertEquals("circuitBreaker: {faultToleranceConfiguration: {...}}", faultTolerance.getString("inTheRoute"));
        // a group without a route option says only where its keys go, and that a reload does not apply them
        JsonObject threadPool = catalogDoc(Map.of("name", "threadpool", "kind", "component"));
        assertEquals("camel.threadpool", threadPool.getString("group"));
        assertNull(threadPool.get("inTheRoute"));
        assertTrue(threadPool.getString("note").contains("does not apply them"), threadPool.getString("note"));

        // no kind: the same answer
        args.remove("kind");
        json = String.valueOf(ToolRegistry.execute("camel_catalog_doc", new ToolContext(), args));
        assertEquals("camel.resilience4j", ((JsonObject) Jsoner.deserialize(json)).getString("group"));

        // a real component keeps its answer, an unknown name keeps the not-found answer
        args.put("name", "timer");
        json = String.valueOf(ToolRegistry.execute("camel_catalog_doc", new ToolContext(), args));
        assertEquals("component", ((JsonObject) Jsoner.deserialize(json)).getString("kind"));
        args.put("name", "nosuchthing");
        json = String.valueOf(ToolRegistry.execute("camel_catalog_doc", new ToolContext(), args));
        assertTrue(json.contains("not found"), json);
    }

    @Test
    void apiKindIsTheCompactReferenceOfACoreClass() throws Exception {
        JsonObject exchange = catalogDoc(Map.of("name", "Exchange", "kind", "api"));

        assertEquals("api", exchange.getString("kind"));
        assertEquals("org.apache.camel.Exchange", exchange.getString("javaType"));
        // the Camel 4 changes for a model trained on older Camel
        assertTrue(exchange.getString("description").contains("getOut() is deprecated"), exchange.getString("description"));
        List<JsonObject> methods = exchange.getCollection("methods").stream().map(JsonObject.class::cast).toList();
        // the important methods first
        assertEquals("getMessage", methods.get(0).getString("name"));
        assertTrue(methods.get(0).getCollection("signatures").contains("Message getMessage()"));
        assertTrue(methods.get(0).getCollection("examples").contains("exchange.getMessage().getBody(String.class)"));
        // the overloads of an annotated method come from the compiled class
        JsonObject getProperty = methods.stream().filter(m -> "getProperty".equals(m.getString("name"))).findFirst()
                .orElseThrow();
        assertTrue(getProperty.getCollection("signatures").contains("<T> T getProperty(String name, Class<T> type)"));
        assertTrue(methods.stream().noneMatch(m -> "getOut".equals(m.getString("name"))), "deprecated is left out");
        // the other cards, so a model can navigate
        Collection<?> apis = exchange.getCollection("apis");
        assertTrue(apis.contains("Message") && apis.contains("CamelContext") && apis.contains("groovy"), apis.toString());
        assertNull(exchange.get("implementations"), "Exchange has no built-in implementations");

        // a qualified name and a lower case name work too, and the kind is detected
        assertEquals("api", catalogDoc(Map.of("name", "org.apache.camel.Message")).getString("kind"));
        assertEquals("Message", catalogDoc(Map.of("name", "message", "kind", "api")).getString("name"));
        assertTrue(json(Map.of("name", "message", "kind", "api")).contains("<T> T getHeader(String name, Class<T> type)"));

        // an interface lists the catalog beans that implement it: the strategies exist, no need to write one
        JsonObject strategy = catalogDoc(Map.of("name", "AggregationStrategy"));
        assertEquals("api", strategy.getString("kind"), "the api card wins over a bean implementing the interface");
        assertTrue(strategy.getString("description").contains("oldExchange is null"));
        assertTrue(strategy.getCollection("implementations").stream()
                .anyMatch(i -> i.toString().startsWith("GroupedBodyAggregationStrategy (")), strategy.toJson());
        // the registry card carries the methods inherited from BeanRepository
        assertTrue(json(Map.of("name", "Registry", "kind", "api")).contains("lookupByNameAndType"));

        // a miss says which cards exist
        JsonObject miss = catalogDoc(Map.of("name", "Nope", "kind", "api"));
        assertTrue(miss.getString("error").contains("No API reference"));
        assertTrue(miss.getCollection("apis").contains("Exchange"));
        // and without the kind the usual not found
        assertTrue(json(Map.of("name", "Nope")).contains("not found"));
    }

    @Test
    void scriptVariablesAreACardOfTheirOwnAndComeWithTheLanguageDoc() throws Exception {
        JsonObject groovy = catalogDoc(Map.of("name", "groovy", "kind", "api"));
        assertEquals("api", groovy.getString("kind"));
        JsonObject vars = groovy.getMap("variables");
        assertTrue(vars.containsKey("camelContext") && vars.containsKey("message") && vars.containsKey("log"));
        assertTrue(vars.getString("message").contains("request"), "the older name is given as an alias");
        assertTrue(groovy.getString("note").contains("lookupByName('myBean')"), "a bean name is not a variable");
        assertTrue(groovy.getCollection("apis").contains("Exchange"));

        // javascript has context and message, not camelContext; joor and javascript are aliases
        JsonObject js = catalogDoc(Map.of("name", "javascript", "kind", "api"));
        assertEquals("js", js.getString("name"));
        assertTrue(js.getMap("variables").containsKey("context"));
        assertFalse(js.getMap("variables").containsKey("camelContext"));
        assertTrue(catalogDoc(Map.of("name", "joor", "kind", "api")).getMap("variables").containsKey("optionalBody"));
        // the template components share one card
        assertEquals("template", catalogDoc(Map.of("name", "velocity", "kind", "api")).getString("name"));

        // the language doc carries the same variables, so no kind is needed to find them
        JsonObject lang = catalogDoc(Map.of("name", "groovy", "kind", "language"));
        assertEquals("language", lang.getString("kind"));
        assertTrue(lang.getMap("scriptVariables").containsKey("camelContext"));
        assertTrue(lang.getString("scriptNote").contains("lookupByName('myBean')"));
        assertNull(catalogDoc(Map.of("name", "simple", "kind", "language")).get("scriptVariables"));
    }

    @Test
    void scriptVariableCardsDoNotDriftFromTheVariableMapCamelBinds() throws Exception {
        // groovy and the template components bind ExchangeHelper.populateVariableMap (groovy adds attachments and log)
        try (var context = new DefaultCamelContext()) {
            Exchange exchange = new DefaultExchange(context);
            exchange.getMessage().setBody("hi");
            Map<String, Object> bound = new HashMap<>();
            ExchangeHelper.populateVariableMap(exchange, bound, true);
            assertTrue(bound.size() > 10);
            for (String card : List.of("groovy", "template")) {
                JsonObject vars = CatalogDocs.scriptVariables(card).getMap("variables");
                String text = vars.toJson();
                for (String name : bound.keySet()) {
                    assertTrue(vars.containsKey(name) || text.contains(name + " is an alias"),
                            card + " card misses the variable " + name);
                }
            }
            JsonObject groovy = CatalogDocs.scriptVariables("groovy").getMap("variables");
            assertTrue(groovy.containsKey("message") && groovy.containsKey("attachments") && groovy.containsKey("log"),
                    "the groovy extras");
        }
    }

    /** CAMEL-25370: an element that is one of several kinds says to write the kind as the key. */
    @Test
    void errorHandlerTypeIsWrittenAsItsKind() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        var doc = CatalogDocs.catalogDoc(catalog, "errorHandler", null, "eip", null, null, false, false, null);
        JsonObject type = ((JsonArray) doc.get("options")).stream().map(JsonObject.class::cast)
                .filter(o -> "errorHandlerType".equals(o.getString("name"))).findFirst().orElseThrow();
        assertTrue(((JsonArray) type.get("oneOf")).contains("noErrorHandler"), type.toJson());
        assertTrue(type.getString("yaml").contains("not 'errorHandlerType'"), type.toJson());
    }

    /** CAMEL-25370: a filter that matches no option of onException finds the one of its redeliveryPolicy. */
    @Test
    void optionsFilterFindsTheRedeliveryPolicyOptions() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        var doc = CatalogDocs.catalogDoc(catalog, "onException", null, "eip", "logStackTrace", null, false, false, null);
        JsonArray nested = (JsonArray) doc.get("nestedOptions");
        assertTrue(nested != null && !nested.isEmpty(), doc.toJson());
        JsonObject first = (JsonObject) nested.get(0);
        assertTrue("redeliveryPolicy".equals(first.getString("under")), first.toJson());
        assertTrue(first.getString("name").toLowerCase().contains("logstacktrace"), first.toJson());
        assertTrue(doc.getString("nestedHint").contains("redeliveryPolicy: {"), doc.toJson());
    }

    /**
     * CAMEL-25370: the kind hint is only for a single element written as one of its kinds: not for outputs (written
     * under steps:), setHeaders' headers (written as headers:) or choice's when (its kind is its own name).
     */
    @Test
    void elementsThatAreNotWrittenAsTheirKindHaveNoKindHint() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        assertNoKindHint(catalog, "filter", "outputs");
        assertNoKindHint(catalog, "setHeaders", "headers");
        assertNoKindHint(catalog, "choice", "when");
        assertNoKindHint(catalog, "doTry", "doCatch");
    }

    private static void assertNoKindHint(CamelCatalog catalog, String eip, String option) {
        var doc = CatalogDocs.catalogDoc(catalog, eip, null, "eip", option, "all", false, false, null);
        JsonObject o = ((JsonArray) doc.get("options")).stream().map(JsonObject.class::cast)
                .filter(j -> option.equals(j.getString("name"))).findFirst().orElseThrow();
        assertFalse(o.containsKey("oneOf"), o.toJson());
        assertFalse(o.containsKey("yaml"), o.toJson());
    }

    /** CAMEL-25370: an element named like another model is not searched (templatedRoute.bean is not the bean EIP). */
    @Test
    void theNestedSearchOnlyFollowsTheModelTheElementHolds() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        var doc = CatalogDocs.catalogDoc(catalog, "templatedRoute", null, "eip", "method", null, false, false, null);
        JsonArray nested = (JsonArray) doc.get("nestedOptions");
        assertTrue(nested == null || nested.stream().map(JsonObject.class::cast)
                .noneMatch(o -> "bean".equals(o.getString("under"))), doc.toJson());
    }

    /** CAMEL-25370: the nested search is only for a filter none of the EIP's own options match, in any scope. */
    @Test
    void theNestedSearchKeepsTheScope() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        // redelivery matches options of onException itself, which the required scope leaves out
        var doc = CatalogDocs.catalogDoc(catalog, "onException", null, "eip", "redelivery", "required", false, false,
                null);
        assertFalse(doc.containsKey("nestedOptions"), doc.toJson());
        // logStackTrace matches no option of onException, and no required option of its redeliveryPolicy
        doc = CatalogDocs.catalogDoc(catalog, "onException", null, "eip", "logStackTrace", "required", false, false,
                null);
        assertFalse(doc.containsKey("nestedOptions"), doc.toJson());
    }

    /** CAMEL-25377: a nested option is named under the element's YAML key, not its catalog name. */
    @Test
    void theNestedOptionsAreUnderTheYamlKey() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        var doc = CatalogDocs.catalogDoc(catalog, "routeTemplate", null, "eip", "defaultValue", null, false, false, null);
        JsonArray nested = (JsonArray) doc.get("nestedOptions");
        assertTrue(nested != null && !nested.isEmpty(), doc.toJson());
        JsonObject first = (JsonObject) nested.get(0);
        assertEquals("parameters", first.getString("under"), first.toJson());
        assertTrue(doc.getString("nestedHint").contains("parameters: [{defaultValue: ...}]"), doc.toJson());
    }

    /** CAMEL-25377: the error handler's options are found in its kinds, under the kind to write. */
    @Test
    void theNestedOptionsOfTheErrorHandlerAreInItsKinds() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        var doc = CatalogDocs.catalogDoc(catalog, "errorHandler", null, "eip", "deadLetterUri", null, false, false, null);
        JsonArray nested = (JsonArray) doc.get("nestedOptions");
        assertTrue(nested != null && !nested.isEmpty(), doc.toJson());
        JsonObject first = (JsonObject) nested.get(0);
        assertEquals("deadLetterChannel", first.getString("under"), first.toJson());
        assertEquals("deadLetterUri", first.getString("name"), first.toJson());
        assertTrue(doc.getString("nestedHint").contains("deadLetterChannel: {deadLetterUri: ...}"), doc.toJson());

        // an option that several kinds have is listed once
        doc = CatalogDocs.catalogDoc(catalog, "errorHandler", null, "eip", "useOriginalMessage", null, false, false, null);
        nested = (JsonArray) doc.get("nestedOptions");
        assertEquals(1, nested.stream().map(JsonObject.class::cast)
                .filter(o -> "useOriginalMessage".equals(o.getString("name"))).count(), doc.toJson());
        first = (JsonObject) nested.get(0);
        assertEquals("useOriginalMessage", first.getString("name"), first.toJson());
        assertEquals("deadLetterChannel", first.getString("under"), first.toJson());
        assertTrue(((JsonArray) first.get("alsoUnder")).contains("defaultErrorHandler"), first.toJson());
    }

    @Test
    void yamlKeyFallsBackToTheCatalogName() {
        EipModel element = new DefaultCamelCatalog().eipModel("templateParameter");
        assertEquals("templateParameter", CatalogDocs.yamlKey(null, "routeTemplate", "templateParameter", element));
    }

    /** CAMEL-25739: an option that takes several of its enum values says so, and one that takes one value does not. */
    @Test
    void anOptionWithSeveralEnumValuesSaysSo() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        var doc = CatalogDocs.catalogDoc(catalog, "ehcache", null, "component", "eventTypes", "all", false, false, null);
        assertTrue(option(doc, "eventTypes").getString("multiple").contains("separated by comma"), doc.toJson());
        doc = CatalogDocs.catalogDoc(catalog, "consul", null, "component", "action", "all", false, false, null);
        assertNull(option(doc, "action").get("multiple"), doc.toJson());
    }

    /** CAMEL-25539: onException says it is a top-level entry, and handled that it is an expression. */
    @Test
    void onExceptionSaysWhereItGoesAndTheShapeOfHandled() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        var doc = CatalogDocs.catalogDoc(catalog, "onException", null, "eip", null, "all", false, false, null);
        assertTrue(doc.getString("placement").startsWith("top-level entry"), doc.toJson());
        assertTrue(doc.getString("sampleHint").contains("camel_catalog_sample name=onException"), doc.toJson());
        assertEquals("handled: {constant: {expression: \"true\"}}", yamlExample(option(doc, "handled")));
        assertEquals("continued: {constant: {expression: \"true\"}}", yamlExample(option(doc, "continued")));
        assertEquals("onWhen: {expression: {simple: {expression: \"${header.foo} == 'bar'\"}}}",
                yamlExample(option(doc, "onWhen")));
        // the elements written in their own way keep no hint
        assertFalse(option(doc, "redeliveryPolicy").containsKey("yaml"), doc.toJson());
        assertFalse(option(doc, "exception").containsKey("yaml"), doc.toJson());
    }

    /** CAMEL-25539: each kind of EIP says where it goes, and a step has no shape hint it does not need. */
    @Test
    void placementByKindOfEip() {
        CamelCatalog catalog = new DefaultCamelCatalog();
        var doc = CatalogDocs.catalogDoc(catalog, "errorHandler", null, "eip", null, null, false, false, null);
        assertTrue(doc.getString("placement").startsWith("errorHandler: with the kind"), doc.toJson());
        // r24 jms step 3: when it acts, for the error handlers and onException only
        assertTrue(doc.getString("trigger").contains("only when a step fails with an exception"), doc.toJson());
        doc = CatalogDocs.catalogDoc(catalog, "onException", null, "eip", null, null, false, false, null);
        assertTrue(doc.getString("trigger").contains("throwException"), doc.toJson());
        doc = CatalogDocs.catalogDoc(catalog, "noErrorHandler", null, "eip", null, null, false, false, null);
        assertFalse(doc.containsKey("trigger"), doc.toJson());
        doc = CatalogDocs.catalogDoc(catalog, "routeConfiguration", null, "eip", null, null, false, false, null);
        assertTrue(doc.getString("placement").startsWith("top-level entry"), doc.toJson());
        doc = CatalogDocs.catalogDoc(catalog, "when", null, "eip", null, null, false, false, null);
        assertTrue(doc.getString("placement").startsWith("a part of choice"), doc.toJson());
        doc = CatalogDocs.catalogDoc(catalog, "split", null, "eip", null, "all", false, false, null);
        assertTrue(doc.getString("placement").startsWith("a step inside the steps of a route"), doc.toJson());
        for (Object o : (JsonArray) doc.get("options")) {
            assertFalse(((JsonObject) o).containsKey("yaml"), ((JsonObject) o).toJson());
        }
        assertTrue(doc.getString("sampleHint").contains("camel_catalog_sample name=split"), doc.toJson());
        // the sample hint only for an EIP camel_catalog_sample has a sample of: pausable has one since its page has YAML
        // examples (CAMEL-25774); a tokenizer implementation, written inside tokenizer, has none
        doc = CatalogDocs.catalogDoc(catalog, "pausable", null, "eip", null, null, false, false, null);
        assertTrue(doc.getString("placement").startsWith("a step inside the steps of a route"), doc.toJson());
        assertTrue(doc.getString("sampleHint").contains("camel_catalog_sample name=pausable"), doc.toJson());
        doc = CatalogDocs.catalogDoc(catalog, "langChain4jParagraphTokenizer", null, "eip", null, null, false, false, null);
        assertFalse(doc.containsKey("sampleHint"), doc.toJson());
    }

    /**
     * CAMEL-25539: the shape hints show the expected YAML, which passes the YAML DSL schema, the catalog checks and the
     * canonical schema.
     */
    @Test
    void theShapeHintsAreValidYaml() throws Exception {
        CamelCatalog catalog = new DefaultCamelCatalog();
        var onException = CatalogDocs.catalogDoc(catalog, "onException", null, "eip", null, "all", false, false, null);
        var aggregate = CatalogDocs.catalogDoc(catalog, "aggregate", null, "eip", null, "all", false, false, null);
        var xpath = CatalogDocs.catalogDoc(catalog, "xpath", null, "language", null, null, false, false, null);
        // the namespace of xpath, xquery and xtokenize is a list of key/value pairs
        assertEquals("namespace: [{key: c, value: \"http://acme.com/cheese\"}]", yamlExample(option(xpath, "namespace")));
        for (String language : List.of("xquery", "xtokenize")) {
            var doc = CatalogDocs.catalogDoc(catalog, language, null, "language", null, "all", false, false, null);
            assertTrue(yamlExample(option(doc, "namespace")).startsWith("namespace: [{key: c, "), doc.toJson());
        }
        String yaml = """
                - onException:
                    exception: [java.io.IOException]
                    %s
                    %s
                    %s
                    steps:
                      - log:
                          message: failed
                - onException:
                    exception: [java.net.ConnectException]
                    %s
                - route:
                    from:
                      uri: direct:start
                      steps:
                        - setHeader:
                            name: price
                            expression:
                              xpath:
                                expression: /c:order/c:price/text()
                                %s
                        - aggregate:
                            aggregationStrategy: "#class:org.apache.camel.processor.aggregate.GroupedBodyAggregationStrategy"
                            %s
                            %s
                            steps:
                              - log:
                                  message: done
                """.formatted(
                yamlExample(option(onException, "handled")), yamlExample(option(onException, "onWhen")),
                yamlExample(option(onException, "retryWhile")), yamlExample(option(onException, "continued")),
                yamlExample(option(xpath, "namespace")), yamlExample(option(aggregate, "correlationExpression")),
                yamlExample(option(aggregate, "completionPredicate")));
        assertEquals(List.of(), SourceValidator.validateCamelYaml(yaml, catalog), yaml);
        // and the canonical schema, which rejects the classic shorthand (handled: {constant: "true"})
        YamlValidator canonical = new YamlValidator(true);
        canonical.init();
        assertEquals(List.of(), YamlValidator.describeAll(yaml, canonical.validate(yaml)), yaml);
    }

    private static JsonObject option(JsonObject doc, String name) {
        return ((JsonArray) doc.get("options")).stream().map(JsonObject.class::cast)
                .filter(o -> name.equals(o.getString("name"))).findFirst().orElseThrow(() -> new AssertionError(
                        name + " not in " + doc.toJson()));
    }

    /** The YAML of a shape hint, without the comment that explains it. */
    private static String yamlExample(JsonObject option) {
        String yaml = option.getString("yaml");
        assertNotNull(yaml, option.toJson());
        int comment = yaml.indexOf("  # ");
        return comment > 0 ? yaml.substring(0, comment) : yaml;
    }

    private static void kameletCatalogOfTwo() {
        Map<String, KameletDefinitions.Definition> kamelets = new LinkedHashMap<>();
        kamelets.put("b-sink", new KameletDefinitions.Definition(
                "b-sink", "sink", null, "Sends to a broker", "the Kamelet catalog test",
                List.of(new KameletDefinitions.Property(
                        "brokers", true, "string", null, "The brokers", List.of(), "host:9092")),
                List.of(), "Stable", List.of("camel:kafka")));
        kamelets.put("a-source", new KameletDefinitions.Definition(
                "a-source", "source", null, "Reads from a broker", "the Kamelet catalog test", List.of()));
        KameletDefinitions.setTestCatalog(kamelets);
    }

    /** CAMEL-28346: the list camel_catalog_kamelets gave. */
    @Test
    void kameletsAreListedWithoutATerm() {
        kameletCatalogOfTwo();
        try {
            JsonObject r = CatalogDocs.find(new DefaultCamelCatalog(), null, "kamelet", 0, null, null);
            assertEquals(2, r.getInteger("total"));
            JsonObject first = (JsonObject) r.getCollection("matches").iterator().next();
            assertEquals("a-source", first.getString("name"));
        } finally {
            KameletDefinitions.setTestCatalog(null);
        }
    }

    @Test
    void kameletsAreFilteredByTypeAndLimited() {
        kameletCatalogOfTwo();
        try {
            JsonObject r = CatalogDocs.find(new DefaultCamelCatalog(), null, null, 1, null, "sink");
            assertEquals(1, r.getInteger("total"));
            assertTrue(r.toJson().contains("b-sink"), r.toJson());
            assertTrue(r.toJson().contains("Stable"), r.toJson());
            assertFalse(r.toJson().contains("a-source"), r.toJson());
        } finally {
            KameletDefinitions.setTestCatalog(null);
        }
    }

    @Test
    void theTotalOfAKameletSearchIsBeyondTheLimit() {
        kameletCatalogOfTwo();
        try {
            JsonObject r = CatalogDocs.find(new DefaultCamelCatalog(), "broker", "kamelet", 1, null, null);
            assertEquals(2, r.getInteger("total"));
            assertEquals(1, r.getCollection("matches").size());
        } finally {
            KameletDefinitions.setTestCatalog(null);
        }
    }

    @Test
    void typeWithAnotherKindIsAnError() {
        String json = CatalogDocs.find(new DefaultCamelCatalog(), "x", "component", 0, null, "sink").toJson();
        assertTrue(json.contains("'type' is for kind=kamelet"), json);
    }

    @Test
    void aTermIsStillRequiredForOtherKinds() {
        String json = CatalogDocs.find(new DefaultCamelCatalog(), null, "component", 0, null, null).toJson();
        assertTrue(json.contains("'term' parameter is required"), json);
    }

    @Test
    void kameletDocHasSupportLevelDependenciesAndExample() {
        kameletCatalogOfTwo();
        try {
            String json = CatalogDocs.kameletDoc(KameletDefinitions.catalog().get("b-sink")).toJson();
            assertTrue(json.contains("\"supportLevel\":\"Stable\""), json);
            assertTrue(json.contains("camel:kafka"), json);
            assertTrue(json.contains("\"example\":\"host:9092\""), json);
        } finally {
            KameletDefinitions.setTestCatalog(null);
        }
    }

    /** CAMEL-28346: offline is not the same as no such Kamelet. */
    @Test
    void anUnloadableKameletCatalogIsSaid() {
        KameletDefinitions.setTestCatalog("9.9.9-test", Map.of());
        try {
            CamelCatalog catalog = new DefaultCamelCatalog();
            String found = CatalogDocs.find(catalog, null, "kamelet", 0, "9.9.9-test", null).toJson();
            String doc = CatalogDocs.catalogDoc(catalog, "log-sink", null, "kamelet", null, null, false, false, null, -1,
                    "9.9.9-test").toJson();
            for (String json : List.of(found, doc)) {
                assertTrue(json.contains("could not be loaded"), json);
                assertTrue(json.contains("9.9.9-test"), json);
            }
        } finally {
            KameletDefinitions.setTestCatalog("9.9.9-test", null);
        }
    }

    /** CAMEL-28346: offline, a search reads the index of the camel-kamelets JAR, as the list does. */
    @Test
    void aTermKeepsTheIndexedKameletsWithItInTheNameOrTheDescription() {
        List<KameletModel> index = List.of(
                indexed("jira-add-comment-sink", "sink", "Adds a comment to an issue."),
                indexed("aws-s3-source", "source", "Receives data from a bucket, or from a Jira export."),
                indexed("log-sink", "sink", "Logs the data."));

        String all = CatalogDocs.listKameletsFromIndex(index, 50, "9.9.9", null, null).toJson();
        assertTrue(all.contains("\"total\":3"), all);

        String found = CatalogDocs.listKameletsFromIndex(index, 50, "9.9.9", null, "JIRA").toJson();
        assertTrue(found.contains("\"total\":2"), found);
        assertTrue(found.contains("jira-add-comment-sink"), found);
        assertTrue(found.contains("aws-s3-source"), found);
        assertFalse(found.contains("log-sink"), found);

        String sinks = CatalogDocs.listKameletsFromIndex(index, 50, "9.9.9", "sink", "add comment").toJson();
        assertTrue(sinks.contains("\"total\":1"), sinks);
        assertTrue(sinks.contains("jira-add-comment-sink"), sinks);
    }

    /**
     * Offline, a term matches the description as whole words and lists the name matches first, as the search of the
     * downloaded catalog does: the same search gives the same Kamelets with or without the network.
     */
    @Test
    void theIndexIsSearchedAsTheCatalogIs() {
        List<KameletModel> index = List.of(
                indexed("a-jira-sink", "sink", "Logs in with an account, then adds a comment."),
                indexed("b-sink", "sink", "Sends the data to the log."),
                indexed("log-sink", "sink", "Logs the data."));

        String found = CatalogDocs.listKameletsFromIndex(index, 50, "9.9.9", null, "log").toJson();

        assertTrue(found.contains("\"total\":2"), found);
        assertFalse(found.contains("a-jira-sink"), found);
        assertTrue(found.indexOf("log-sink") < found.indexOf("b-sink"), found);
    }

    private static KameletModel indexed(String name, String type, String description) {
        KameletModel k = new KameletModel();
        k.name = name;
        k.type = type;
        k.description = description;
        return k;
    }

    @Test
    void aSearchOfAllKindsSaysTheKameletsWereNotSearched() {
        KameletDefinitions.setTestCatalog("9.9.7-test", Map.of());
        try {
            CamelCatalog catalog = new DefaultCamelCatalog();
            String json = CatalogDocs.find(catalog, "s3", null, 0, "9.9.7-test", null).toJson();
            assertTrue(json.contains("Kamelet catalog 9.9.7-test could not be loaded"), json);
        } finally {
            KameletDefinitions.setTestCatalog("9.9.7-test", null);
        }
    }

    @Test
    void aNameThatIsNotFoundSaysTheKameletsWereNotSearched() {
        KameletDefinitions.setTestCatalog("9.9.8-test", Map.of());
        try {
            // without a kind the answer is about any artifact, but a Kamelet cannot be ruled out
            CamelCatalog catalog = new DefaultCamelCatalog();
            String json = CatalogDocs.catalogDoc(catalog, "aws-s3-source", null, null, null, null, false, false, null, -1,
                    "9.9.8-test").toJson();
            assertTrue(json.contains("Kamelet catalog 9.9.8-test could not be loaded"), json);
        } finally {
            KameletDefinitions.setTestCatalog("9.9.8-test", null);
        }
    }
}
