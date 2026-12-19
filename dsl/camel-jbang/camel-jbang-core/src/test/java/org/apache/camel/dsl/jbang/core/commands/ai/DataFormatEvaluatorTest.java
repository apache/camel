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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A data format tried on a sample body in a local scratch context (CAMEL-24908): the output with its Java class and the
 * shape of a Map or a List, as the next step of the route gets it.
 */
class DataFormatEvaluatorTest {

    private static JsonObject evaluate(String dataFormat, boolean marshal, String body, Map<String, Object> options) {
        return DataFormatEvaluator.evaluate(new ToolContext(),
                new DataFormatEvaluator.Request(dataFormat, marshal, body, options));
    }

    @Test
    void unmarshalJsonGivesTheClassAndShape() {
        JsonObject result = evaluate("json", false, "[{\"sku\":\"MUG\",\"qty\":1}]", null);

        assertThat(result.getString("status")).as(result.toJson()).isEqualTo("ok");
        assertThat(result.getString("evaluatedIn")).startsWith("a local scratch context");
        assertThat(result.getString("dataFormat")).isEqualTo("jackson");
        assertThat(result.getString("direction")).isEqualTo("unmarshal");
        assertThat(result.getString("outputClass")).isEqualTo("java.util.ArrayList");
        assertThat(result.getString("outputShape")).isEqualTo("a List of 1 element, a Map of 2 keys: sku, qty");
        assertThat(result.getString("output")).isEqualTo("[{\"sku\":\"MUG\",\"qty\":1}]");
        assertThat(result.getString("note")).contains("json is the jackson data format");
    }

    @Test
    void marshalTakesTheJsonOfTheBodyAsData() {
        JsonObject result = evaluate("json", true, "{\"a\":1}", Map.of("prettyPrint", true));

        assertThat(result.getString("status")).as(result.toJson()).isEqualTo("ok");
        assertThat(result.getString("direction")).isEqualTo("marshal");
        assertThat(result.getString("output")).isEqualTo("{\n  \"a\" : 1\n}");
        assertThat(result.getString("note")).contains("the Map it parses to is marshalled");
        assertThat(result.get("outputShape")).isNull();
    }

    @Test
    void anUnknownOptionNamesTheOptions() {
        JsonObject result = evaluate("json", false, "{\"a\":1}", Map.of("prettyPrnt", true));

        assertThat(result.getString("status")).isEqualTo("error");
        assertThat(result.getString("error"))
                .startsWith("The data format jackson has no option prettyPrnt; its options are: ")
                .contains("prettyPrint", "unmarshalType")
                .doesNotContain(" id,");
    }

    /**
     * CAMEL-28605: the options of the catalog, case ignored as the binding does; none for a data format it does not
     * know.
     */
    @Test
    void theUnknownOptionsOfADataFormat() {
        DefaultCamelCatalog catalog = new DefaultCamelCatalog();
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("useMaps", "true");
        options.put("USEORDEREDMAPS", "true");
        options.put("useMap", "true");
        options.put("id", "x");

        assertThat(DataFormatEvaluator.unknownOptions(catalog, "csv", options)).containsExactly("useMap", "id");
        assertThat(DataFormatEvaluator.unknownOptions(catalog, "myOwnFormat", options)).isEmpty();
    }

    @Test
    void theLibraryOptionPicksTheDataFormatOfJson() {
        JsonObject result = evaluate("json", false, "{\"a\":1}", Map.of("library", "Jackson"));

        assertThat(result.getString("dataFormat")).isEqualTo("jackson");
        assertThat(result.getString("note")).contains("(library Jackson)");
        assertThat(result.getString("status")).as(result.toJson()).isEqualTo("ok");
    }

    @Test
    void aBodyThatIsNotJsonIsTheErrorOfTheDataFormat() {
        JsonObject result = evaluate("json", false, "not json", null);

        assertThat(result.getString("status")).isEqualTo("error");
        assertThat(result.getString("error")).contains("Unrecognized token 'not'");
    }

    @Test
    void anUnknownDataFormatIsSaid() {
        JsonObject result = evaluate("nosuch", false, "x", null);

        assertThat(result.getString("status")).isEqualTo("error");
        assertThat(result.getString("error")).startsWith("The data format 'nosuch' is not on the classpath");
    }

    /** A slash is shown as it is, and a backslash before it stays a backslash of the value. */
    @Test
    void theJsonOfTheOutputHasPlainSlashes() {
        String serialized = Jsoner.serialize(List.of("a/b", "c\\/d"));

        String shown = DataFormatEvaluator.json(serialized);

        assertThat(shown).isEqualTo("[\"a/b\",\"c\\\\/d\"]");
        assertThat(Jsoner.deserialize(shown, (JsonArray) null)).containsExactly("a/b", "c\\/d");
    }

    /** csv is downloaded as camel run does; useMaps turns the rows into Maps. */
    @Test
    @EnabledIfSystemProperty(named = "camel.test.download", matches = "true")
    void csvIsDownloadedAndItsOptionsApply() {
        JsonObject rows = evaluate("csv", false, "a,b\n1,2\n", null);
        assertThat(rows.getString("status")).as(rows.toJson()).isEqualTo("ok");
        assertThat(rows.getString("downloaded")).startsWith("org.apache.camel:camel-csv:");
        assertThat(rows.getString("outputShape")).isEqualTo("a List of 2 elements, each an ArrayList");

        JsonObject maps = evaluate("csv", false, "a,b\n1,2\n", Map.of("useMaps", true));
        assertThat(maps.getString("outputShape")).isEqualTo("a List of 1 element, a Map of 2 keys: a, b");

        JsonObject text = evaluate("csv", true, "[{\"a\":1,\"b\":2}]", null);
        assertThat(text.getString("status")).as(text.toJson()).isEqualTo("ok");
        assertThat(text.getString("output")).isEqualTo("1,2\r\n");
    }
}
