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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.yaml.validator.YamlTrees;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CitrusTestDocsTest {

    private static JsonObject call(String tool, Map<String, String> args) throws Exception {
        Object answer = ToolRegistry.execute(tool, new ToolContext(), new HashMap<>(args));
        return answer instanceof JsonObject o ? o : (JsonObject) Jsoner.deserialize(String.valueOf(answer));
    }

    private static List<String> strings(JsonObject o, String key) {
        return ((JsonArray) o.get(key)).stream().map(String::valueOf).toList();
    }

    @Test
    void theSampleIsAValidTest() {
        assertThat(CitrusTestChecks.hasSchema()).as(CitrusTestChecks.schemaProblem()).isTrue();
        String sample = CitrusTestDocs.sample();
        assertThat(sample).contains("sendRequest:", "receiveResponse:", "camel:", "logMessage:");
        assertThat(CitrusTestChecks.validate(sample)).isEmpty();
        assertThat(YamlTrees.newMapper().readTree(sample).path("actions").size()).isGreaterThan(3);
    }

    @Test
    void namesOfTheDsl() {
        assertThat(CitrusTestDocs.isCitrusTest("citrus-test")).isTrue();
        assertThat(CitrusTestDocs.isCitrusTest("citrus test yaml")).isTrue();
        assertThat(CitrusTestDocs.isCitrusTest("Citrus YAML DSL")).isTrue();
        assertThat(CitrusTestDocs.isCitrusTest("citrus")).as("the component").isFalse();
        assertThat(CitrusTestDocs.isCitrusTest("citrus-component")).isFalse();
        assertThat(CitrusTestDocs.isCitrusTest("kafka")).isFalse();
        assertThat(CitrusTestDocs.findsCitrusTest("citrus yaml test actions http")).isTrue();
        assertThat(CitrusTestDocs.findsCitrusTest("citrus")).isFalse();
    }

    @Test
    void theDslWithItsActionsAndTheSample() throws Exception {
        JsonObject doc = call("camel_catalog_doc", Map.of("name", "citrus-test"));
        assertThat(doc.getString("kind")).isEqualTo("citrus-test");
        assertThat(doc.getString("placement")).contains("camel test run", "../");
        assertThat(doc.getString("sample")).isEqualTo(CitrusTestDocs.sample());
        assertThat(((JsonObject) doc.get("testKeys")).keySet()).contains("name", "actions", "variables");
        JsonObject http = ((JsonArray) doc.get("actions")).stream().map(JsonObject.class::cast)
                .filter(a -> "http".equals(a.getString("name"))).findFirst().orElseThrow();
        assertThat(strings(http, "actions")).contains("sendRequest", "receiveResponse");
    }

    private static boolean hasOptionFlag(JsonArray options, String flag) {
        for (Object value : options) {
            JsonObject option = (JsonObject) value;
            if (Boolean.TRUE.equals(option.get(flag))) {
                return true;
            }
            Object nested = option.get("options");
            if (nested instanceof JsonArray array && hasOptionFlag(array, flag)) {
                return true;
            }
        }
        return false;
    }

    @Test
    void theCitrusCatalogIsQueryable() throws Exception {
        JsonObject actions = call("camel_catalog_doc",
                Map.of("name", "citrus-test", "docPage", "actions"));
        assertThat(strings(actions, "names")).contains("http:sendRequest", "camel:cli:verify",
                "testcontainers:start:kafka");
        assertThat(actions.getString("catalogVersion")).isEqualTo(CitrusTestChecks.version());

        JsonObject detail = call("camel_catalog_doc",
                Map.of("name", "citrus-test", "docPage", "http:sendRequest"));
        assertThat(detail.getString("catalogVersion")).isEqualTo(CitrusTestChecks.version());
        assertThat(detail.getString("sampleYaml")).isEqualTo(detail.getString("yaml"));
        JsonArray options = (JsonArray) detail.get("catalogOptions");
        assertThat(options).isNotEmpty();
        assertThat(hasOptionFlag(options, "required")).isTrue();
        assertThat(hasOptionFlag(options, "advanced")).isTrue();

        JsonObject containers = call("camel_catalog_doc",
                Map.of("name", "citrus-test", "docPage", "containers"));
        assertThat(strings(containers, "names")).contains("sequential");
        JsonObject functions = call("camel_catalog_doc",
                Map.of("name", "citrus-test", "docPage", "functions"));
        assertThat(strings(functions, "names")).isNotEmpty();
        JsonObject matchers = call("camel_catalog_doc",
                Map.of("name", "citrus-test", "docPage", "validationMatchers"));
        assertThat(strings(matchers, "names")).isNotEmpty();
    }

    @Test
    void anActionAsYaml() throws Exception {
        JsonObject send = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "http:sendRequest"));
        assertThat(send.getString("action")).isEqualTo("http:sendRequest");
        String yaml = send.getString("yaml");
        assertThat(yaml).startsWith("- http:").contains("  client: <string>", "  sendRequest:", "    POST:",
                "path: <string>", "data: <string>", "resource:")
                .doesNotContain("receiveResponse").as("the other actions of the group");
        assertThat(strings(send, "advancedKeys")).contains("http.sendRequest.POST.accept");
        // the YAML is the shape of a test action, so its keys pass the schema
        assertThat(YamlTrees.newMapper().readTree(yaml).isArray()).isTrue();

        JsonObject all = call("camel_catalog_doc",
                Map.of("name", "citrus-test", "docPage", "http sendRequest", "includeOptions", "all"));
        assertThat(all.getString("yaml")).contains("accept: <string>");
        assertThat(all.get("advancedKeys")).isNull();

        JsonObject run = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "camel cli run"));
        assertThat(run.getString("action")).isEqualTo("camel:cli:run");
        assertThat(run.getString("yaml")).contains("- camel:", "  cli:", "    run:", "integration:", "file: <string>");

        JsonObject group = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "camel"));
        assertThat(strings(group, "actions")).contains("cli");

        JsonObject unknown = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "assert-log"));
        assertThat(unknown.getString("error")).contains("no test action or endpoint type 'assert-log'");
        assertThat(strings(unknown, "actions")).contains("http", "camel", "echo");
    }

    @Test
    void whereAModelLooksForIt() throws Exception {
        // the calls of the q4f benchmark (Dec 2026), which found nothing about writing a Citrus test
        JsonObject component = call("camel_catalog_doc", Map.of("name", "citrus", "kind", "component"));
        assertThat(component.getString("kind")).isEqualTo("component");
        assertThat(component.getString("citrusTest")).contains("name=citrus-test");

        JsonObject action = call("camel_catalog_doc",
                Map.of("name", "citrus", "kind", "component", "docPage", "http:receiveResponse"));
        assertThat(action.getString("action")).isEqualTo("http:receiveResponse");
        JsonObject section = call("camel_catalog_doc",
                Map.of("name", "citrus", "kind", "component", "docPage", "Path validation"));
        assertThat(section.getString("section")).isEqualTo("Path validation");

        JsonObject byKind = call("camel_catalog_doc", Map.of("name", "http", "kind", "citrus-test"));
        assertThat(byKind.getString("action")).isEqualTo("http");

        for (String term : List.of("citrus test yaml", "citrus yaml test dsl http send", "citrus test")) {
            JsonArray matches = (JsonArray) CatalogDocs.find(new DefaultCamelCatalog(), term, null, 10).get("matches");
            assertThat(((JsonObject) matches.get(0)).getString("name")).as(term).isEqualTo("citrus-test");
        }
        JsonArray component2 = (JsonArray) CatalogDocs.find(new DefaultCamelCatalog(), "citrus", null, 10).get("matches");
        assertThat(component2.stream().map(o -> ((JsonObject) o).getString("name"))).doesNotContain("citrus-test");

        JsonObject sample = call("camel_catalog_sample", Map.of("name", "citrus test"));
        assertThat(sample.getString("kind")).isEqualTo("citrus-test");
        assertThat(((JsonObject) ((JsonArray) sample.get("samples")).get(0)).getString("yaml"))
                .isEqualTo(CitrusTestDocs.sample());
        JsonObject componentSample = call("camel_catalog_sample", Map.of("name", "citrus"));
        assertThat(componentSample.getString("citrusTest")).contains("name=citrus-test");
    }

    /**
     * Dec 2026: a step of the local-model benchmark asks for a Citrus test that sends an order to a Kafka topic. The
     * endpoints a test declares (endpoints: - kafka:) were not in the answers: docPage=kafka and docPage=endpoints were
     * "no test action".
     */
    @Test
    void theEndpointsOfATest() throws Exception {
        assertThat(CitrusTestChecks.validate("name: endpoint-example\n" + CitrusTestDocs.ENDPOINT_EXAMPLE)).isEmpty();

        JsonObject endpoints = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "endpoints"));
        assertThat(endpoints.getString("yaml")).isEqualTo(CitrusTestDocs.ENDPOINT_EXAMPLE);
        assertThat(endpoints.getString("description")).contains("endpoint: <name>", "client: <name>");
        JsonObject kafka = ((JsonArray) endpoints.get("endpoints")).stream().map(JsonObject.class::cast)
                .filter(e -> "kafka".equals(e.getString("name"))).findFirst().orElseThrow();
        assertThat(kafka.getString("module")).isEqualTo("citrus-kafka");
        assertThat(kafka.getString("description")).isNotEmpty();
        JsonObject http = ((JsonArray) endpoints.get("endpoints")).stream().map(JsonObject.class::cast)
                .filter(e -> "http".equals(e.getString("name"))).findFirst().orElseThrow();
        assertThat(strings(http, "variants")).contains("client", "server");
        assertThat(CitrusTestDocs.endpointTypes()).contains("kafka", "jms", "http", "webSocket")
                .doesNotContain("name", "uri", "autoClose");
        JsonArray catalogEndpoints = (JsonArray) endpoints.get("catalogEndpoints");
        assertThat(endpoints.getInteger("catalogEndpointCount")).isEqualTo(catalogEndpoints.size());
        assertThat(catalogEndpoints).isNotEmpty();
        assertThat(catalogEndpoints.stream().map(JsonObject.class::cast)
                .map(e -> e.getString("name"))).contains("kafka:synchronous");

        // the keys of one, asked for as a model does
        JsonObject one = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "endpoints:kafka"));
        assertThat(one.getString("endpoint")).isEqualTo("kafka");
        assertThat(one.getString("module")).isEqualTo("citrus-kafka");
        assertThat(one.getString("yaml")).startsWith("endpoints:\n  - kafka:").contains("    topic: <string>",
                "    server: <string>", "    name: <string>", "    asynchronous: {...}");
        assertThat(strings(one, "variants")).contains("asynchronous", "synchronous");
        for (String page : List.of("kafka endpoint", "kafka", "Endpoints: kafka")) {
            JsonObject same = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", page));
            assertThat(same.getString("endpoint")).as(page).isEqualTo("kafka");
        }
        JsonObject client
                = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "endpoints:http:client"));
        assertThat(client.getString("yaml")).contains("  - http:", "      client:", "        requestUrl: <string>");

        // http is an action and an endpoint type: the action, with a hint
        JsonObject action = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "http"));
        assertThat(action.getString("action")).isEqualTo("http");
        assertThat(action.getString("endpointHint")).contains("docPage=endpoints:http");

        JsonObject missing = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "endpoints:nosuch"));
        assertThat(missing.getString("error")).contains("no test action or endpoint type");
        assertThat(strings(missing, "endpoints")).contains("kafka");

        // the citrus component's docPage goes to the endpoints too
        JsonObject byComponent = call("camel_catalog_doc",
                Map.of("name", "citrus", "kind", "component", "docPage", "endpoints:jms"));
        assertThat(byComponent.getString("endpoint")).isEqualTo("jms");
        assertThat(call("camel_catalog_doc", Map.of("name", "citrus-test")).getString("endpointsHint"))
                .contains("docPage=endpoints");
    }

    @Test
    void theConfigurationOfATest() throws Exception {
        for (String page : List.of("configuration", "beans", "configuration:beans")) {
            JsonObject answer = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", page));
            assertThat(answer.getString("page")).as(page).isEqualTo("configuration");
        }
        JsonObject answer = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "configuration"));
        assertThat(answer.getString("yaml")).startsWith("configuration:").contains("  beans:", "    - name: <string>",
                "      type: <string>", "      properties:");
        assertThat(answer.getString("example")).isEqualTo(CitrusTestDocs.CONFIGURATION_EXAMPLE)
                .startsWith("# deps: org.apache.artemis:artemis-jakarta-client:")
                .doesNotContain("${");
        assertThat(answer.getString("classpathNote")).contains("# deps: <groupId>:<artifactId>:<version>");

        // the jms endpoint, and its variants, say what connectionFactory is
        for (String page : List.of("endpoints:jms", "endpoints:jms:synchronous")) {
            JsonObject jms = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", page));
            assertThat(jms.getString("connectionFactoryNote")).as(page)
                    .isEqualTo(CitrusTestDocs.CONNECTION_FACTORY_NOTE);
        }
        JsonObject kafka = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "endpoints:kafka"));
        assertThat(kafka.get("connectionFactoryNote")).isNull();

        JsonObject overview = call("camel_catalog_doc", Map.of("name", "citrus-test"));
        assertThat(overview.getString("configurationHint")).contains("docPage=configuration");
    }

    @Test
    void theNotesOfOpenapiReceiveAndRun() throws Exception {
        JsonObject openapi = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "openapi:sendRequest"));
        assertThat(openapi.getString("openapiNote")).contains("test variables of the same name", "name: id",
                "two openapi actions, one with sendRequest and one with receiveResponse");
        JsonObject receive = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "receive"));
        assertThat(receive.getString("selectNote")).contains("event-lookback-window");
        JsonObject kafka = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "endpoints:kafka"));
        assertThat(kafka.getString("selectNote")).isEqualTo(CitrusTestDocs.KAFKA_SELECT_NOTE);
        JsonObject run = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "camel:cli:run"));
        assertThat(run.getString("resourcesNote")).contains("not ../Order.java");
        JsonObject verify = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "camel:cli:verify"));
        assertThat(verify.getString("verifyNote")).isEqualTo(CitrusTestDocs.VERIFY_NOTE)
                .contains("\"Started <routeId>\"", "RouteWatcherReloadStrategy");
        assertThat(run.get("verifyNote")).isNull();
        JsonObject send = call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", "send"));
        assertThat(send.get("selectNote")).isNull();
    }
}
