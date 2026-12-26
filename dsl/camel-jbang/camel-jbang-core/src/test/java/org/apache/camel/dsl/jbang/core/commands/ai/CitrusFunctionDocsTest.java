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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.dsl.jbang.core.commands.ai.CitrusFunctionDocs.Kind;
import org.apache.camel.dsl.jbang.core.commands.ai.CitrusFunctionDocs.Page;
import org.apache.camel.tooling.model.CitrusCatalogItemModel;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CitrusFunctionDocsTest {

    private static JsonObject call(String tool, Map<String, String> args) throws Exception {
        Object answer = ToolRegistry.execute(tool, new ToolContext(), new HashMap<>(args));
        return answer instanceof JsonObject o ? o : (JsonObject) Jsoner.deserialize(String.valueOf(answer));
    }

    private static JsonObject doc(String docPage) throws Exception {
        return call("camel_catalog_doc", Map.of("name", "citrus-test", "docPage", docPage));
    }

    private static List<JsonObject> objects(JsonObject o, String key) {
        return ((JsonArray) o.get(key)).stream().map(JsonObject.class::cast).toList();
    }

    private static List<String> argumentNames(JsonObject o) {
        return objects(o, "arguments").stream().map(a -> a.getString("name")).toList();
    }

    /**
     * The order tables cover each entry with more than one argument and name the same arguments as the catalog (and the
     * ones it lacks): a Citrus upgrade that adds a function of two arguments, or renames one, fails here.
     */
    @Test
    void theOrderTablesMatchTheCatalog() {
        assertThat(CitrusFunctionDocs.names(Kind.FUNCTION)).hasSizeGreaterThan(40);
        assertThat(CitrusFunctionDocs.names(Kind.MATCHER)).hasSizeGreaterThan(25);
        checkOrder(Kind.FUNCTION, CitrusFunctionDocs.FUNCTION_ARGUMENTS);
        checkOrder(Kind.MATCHER, CitrusFunctionDocs.MATCHER_ARGUMENTS);
    }

    private static void checkOrder(Kind kind, Map<String, List<String>> table) {
        for (String name : CitrusFunctionDocs.names(kind)) {
            CitrusCatalogItemModel entry = CitrusFunctionDocs.entry(kind, name);
            Set<String> args = new LinkedHashSet<>();
            entry.getOptions().forEach(o -> args.add(o.getName()));
            args.addAll(CitrusFunctionDocs.MISSING_ARGUMENTS.getOrDefault(name, Map.of()).keySet());
            if (table.containsKey(name)) {
                assertThat(table.get(name)).as("the arguments of %s", name).containsExactlyInAnyOrderElementsOf(args);
            } else {
                assertThat(args).as("%s has more than one argument: put their order in the table", name)
                        .hasSizeLessThan(2);
            }
        }
        for (String name : table.keySet()) {
            assertThat(CitrusFunctionDocs.entry(kind, name)).as("%s is in the catalog", name).isNotNull();
        }
    }

    @Test
    void aFunctionWithItsArgumentsInTheOrderOfACall() throws Exception {
        JsonObject changeDate = doc("functions:changeDate");
        assertThat(changeDate.getString("function")).isEqualTo("changeDate");
        assertThat(changeDate.getString("module")).isEqualTo("citrus-base");
        assertThat(changeDate.getString("call")).isEqualTo("citrus:changeDate(value, offset, dateFormat)");
        assertThat(argumentNames(changeDate)).containsExactly("value", "offset", "dateFormat");
        List<JsonObject> args = objects(changeDate, "arguments");
        assertThat(args.get(0).getBoolean("required")).isTrue();
        assertThat(args.get(1).getBoolean("required")).isFalse();
        assertThat(args.get(0).getString("description")).isNotBlank();
        assertThat(changeDate.getString("argumentsNote")).contains("by position", "single quotes", "at the end");
        assertThat(changeDate.getString("usage")).contains("citrus:<name>(<arguments>)");

        // the arguments the catalog does not have
        JsonObject generator = doc("functions:randomNumberGenerator");
        assertThat(generator.getString("call")).isEqualTo("citrus:randomNumberGenerator(decimalPlaces, minValue,"
                                                          + " maxValue, excludeMin, excludeMax, multiple, formatPattern)");
        assertThat(objects(generator, "arguments").get(0).getString("description")).contains("Default 2");
        assertThat(argumentNames(doc("functions:randomString")))
                .containsExactly("length", "notationMethod", "includeNumbers", "minNumberOfLetters");

        // a list of values, and no arguments
        assertThat(doc("functions:concat").getString("call")).isEqualTo("citrus:concat(values...)");
        JsonObject uuid = doc("functions:randomUUID");
        assertThat(uuid.getString("call")).isEqualTo("citrus:randomUUID()");
        assertThat(uuid.containsKey("argumentsNote")).isFalse();

        // operations in threes
        JsonObject patch = doc("functions:jsonPatch");
        assertThat(patch.getString("call")).isEqualTo("citrus:jsonPatch(source, operations...)");
        assertThat(patch.getString("argumentsNote")).contains("three arguments", "'remove', '$.note', ''");
    }

    @Test
    void aMatcherWithItsArguments() throws Exception {
        JsonObject dateRange = doc("matchers:dateRange");
        assertThat(dateRange.getString("matcher")).isEqualTo("dateRange");
        assertThat(dateRange.getString("call")).isEqualTo("@dateRange(dateFrom, dateTo, dateFormat)@");
        assertThat(objects(dateRange, "arguments").get(2).getString("description")).contains("Default yyyy-MM-dd");
        assertThat(dateRange.getString("usage")).contains("@<name>(<arguments>)@");

        assertThat(doc("matchers:ignore").getString("call")).isEqualTo("@ignore@");
        assertThat(doc("matchers:isNumber").getString("call")).isEqualTo("@isNumber()@");
        assertThat(doc("matchers:greaterThan").getString("call")).isEqualTo("@greaterThan(value)@");
        JsonObject not = doc("matchers:not");
        assertThat(not.getString("call")).isEqualTo("@not(matcher)@");
        assertThat(objects(not, "arguments").get(0).getBoolean("required")).isTrue();
        assertThat(doc("matchers:allOf").getString("call")).isEqualTo("@allOf(matchers...)@");
        assertThat(doc("matchers:assertThat").getString("argumentsNote")).contains("With one argument");
    }

    @Test
    void theListsOfFunctionsAndMatchers() throws Exception {
        JsonObject functions = doc("functions");
        assertThat(functions.getString("page")).isEqualTo("functions");
        List<JsonObject> all = objects(functions, "functions");
        assertThat(all).hasSize(CitrusFunctionDocs.names(Kind.FUNCTION).size());
        assertThat(all).allSatisfy(f -> {
            assertThat(f.getString("call")).startsWith("citrus:" + f.getString("name") + "(");
            assertThat(f.getString("description")).isNotBlank();
        });
        JsonObject xpath = all.stream().filter(f -> "xpath".equals(f.getString("name"))).findFirst().orElseThrow();
        assertThat(xpath.getString("call")).isEqualTo("citrus:xpath(source, expression)");
        assertThat(xpath.getString("module")).isEqualTo("citrus-validation-xml");
        assertThat(all.get(0).containsKey("module") && "citrus-base".equals(all.get(0).getString("module"))).isFalse();
        assertThat(functions.getString("docHint")).contains("docPage=functions:<name>");

        List<JsonObject> matchers = objects(doc("validation-matchers"), "matchers");
        assertThat(matchers).hasSize(CitrusFunctionDocs.names(Kind.MATCHER).size());
        assertThat(matchers).extracting(m -> m.getString("call")).contains("@ignore@", "@isNumber()@");
    }

    @Test
    void howAModelAsksForThem() throws Exception {
        assertThat(CitrusFunctionDocs.page("functions", false)).isEqualTo(new Page(Kind.FUNCTION, null));
        assertThat(CitrusFunctionDocs.page("function changeDate", false)).isEqualTo(new Page(Kind.FUNCTION, "changeDate"));
        assertThat(CitrusFunctionDocs.page("citrus:changeDate('01.01.2025', '+1d')", false))
                .isEqualTo(new Page(Kind.FUNCTION, "changeDate"));
        assertThat(CitrusFunctionDocs.page("citrus:randomUUID", false)).isEqualTo(new Page(Kind.FUNCTION, "randomUUID"));
        assertThat(CitrusFunctionDocs.page("@greaterThan(3)@", false)).isEqualTo(new Page(Kind.MATCHER, "greaterThan"));
        assertThat(CitrusFunctionDocs.page("@ignore@", false)).isEqualTo(new Page(Kind.MATCHER, "ignore"));
        assertThat(CitrusFunctionDocs.page("validation matchers", false)).isEqualTo(new Page(Kind.MATCHER, null));
        assertThat(CitrusFunctionDocs.page("matchers:dateRange", false)).isEqualTo(new Page(Kind.MATCHER, "dateRange"));
        // a name alone only when asked for, and nothing else
        assertThat(CitrusFunctionDocs.page("changeDate", false)).isNull();
        assertThat(CitrusFunctionDocs.page("changeDate", true)).isEqualTo(new Page(Kind.FUNCTION, "changeDate"));
        assertThat(CitrusFunctionDocs.page("isNumber", true)).isEqualTo(new Page(Kind.MATCHER, "isNumber"));
        assertThat(CitrusFunctionDocs.page("kafka", true)).isNull();
        assertThat(CitrusFunctionDocs.page("http:sendRequest", true)).isNull();

        // a name alone that no action or endpoint has
        assertThat(doc("changeDate").getString("call")).isEqualTo("citrus:changeDate(value, offset, dateFormat)");
        // actions and endpoints are still found as before
        assertThat(doc("http:sendRequest").containsKey("function")).isFalse();
        assertThat(doc("endpoints:kafka").getString("endpoint")).isEqualTo("kafka");

        // the citrus component's docPage goes to them too
        JsonObject viaComponent = call("camel_catalog_doc",
                Map.of("name", "citrus", "kind", "component", "docPage", "functions:randomNumber"));
        assertThat(viaComponent.getString("call")).isEqualTo("citrus:randomNumber(length, paddingOn)");

        JsonObject overview = call("camel_catalog_doc", Map.of("name", "citrus-test"));
        assertThat(overview.getString("functionsHint")).contains("docPage=functions", "docPage=matchers");
        assertThat(CitrusTestDocs.findsCitrusTest("citrus functions")).isTrue();
        assertThat(CitrusTestDocs.findsCitrusTest("citrus validation matcher")).isTrue();
    }

    @Test
    void aNameThatIsNotThere() throws Exception {
        JsonObject missing = doc("functions:noSuchFunction");
        assertThat(missing.getString("error")).contains("has no function 'noSuchFunction'");
        assertThat(((JsonArray) missing.get("functions"))).contains("changeDate");
        assertThat(missing.getString("hint")).contains("docPage=functions");

        JsonObject wrongKind = doc("functions:greaterThan");
        assertThat(wrongKind.getString("hint")).contains("greaterThan is a matcher", "docPage=matchers:greaterThan");

        List<String> names = new ArrayList<>(CitrusFunctionDocs.names(Kind.MATCHER));
        assertThat(names).contains("dateRange");
    }
}
