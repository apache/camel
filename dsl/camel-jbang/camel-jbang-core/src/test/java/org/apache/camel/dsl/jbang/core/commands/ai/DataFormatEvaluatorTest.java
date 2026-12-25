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

    /**
     * CAMEL-28616: an unknown Jackson feature names the types only, and a model guessed the name in ten spellings; the
     * hint says which type has the name, or the names of the type meant, or the names like it.
     */
    @Test
    void anUnknownJacksonFeatureGetsTheNamesOfItsType() {
        // a name of another type than the one given
        JsonObject other = evaluate("json", true, "{\"a\":1}", Map.of("enableFeatures", "MapperFeature.WRAP_ROOT_VALUE"));
        assertThat(other.getString("status")).as(other.toJson()).isEqualTo("error");
        assertThat(other.getString("error")).startsWith("Enable feature: MapperFeature.WRAP_ROOT_VALUE cannot be converted");
        assertThat(other.getString("hint")).startsWith("a feature is NAME or TYPE.NAME, with TYPE one of SerializationFeature,")
                .endsWith("; WRAP_ROOT_VALUE is a SerializationFeature: SerializationFeature.WRAP_ROOT_VALUE");

        // a type without the name: its names
        JsonObject type = evaluate("json", true, "{\"a\":1}", Map.of("enableFeatures", "SerializationFeature.PRETTY"));
        assertThat(type.getString("hint")).contains("; SerializationFeature has no PRETTY, its names are: ")
                .contains("INDENT_OUTPUT", "WRAP_ROOT_VALUE").doesNotContain("MapperFeature.");

        // no type: the names that share a word
        JsonObject words = evaluate("json", false, "{\"a\":1}", Map.of("disableFeatures", "FAIL_ON_UNKNOWN"));
        assertThat(words.getString("hint")).contains("; no type has FAIL_ON_UNKNOWN, names like it: ")
                .contains("DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES");

        // nothing like it: the names to marshal with
        JsonObject none = evaluate("json", true, "{\"a\":1}", Map.of("enableFeatures", "XYZ"));
        assertThat(none.getString("hint")).contains("; no type has XYZ, the names to marshal with are: ")
                .contains("SerializationFeature.INDENT_OUTPUT", "StreamWriteFeature.")
                .doesNotContain("DeserializationFeature.");

        // a name with two dots
        JsonObject dots = evaluate("json", true, "{\"a\":1}", Map.of("enableFeatures", "XmlMapper.Feature.WRAP_ROOT_VALUE"));
        assertThat(dots.getString("error")).endsWith("cannot contain more than one '.'");
        assertThat(dots.getString("hint"))
                .endsWith("WRAP_ROOT_VALUE is a SerializationFeature: SerializationFeature.WRAP_ROOT_VALUE");
    }

    /** The XML features are not in the Jackson of this process: no hint from it, rather than one without them. */
    @Test
    void theFeatureHintNeedsTheTypesTheErrorNames() {
        String error = "Enable feature: XmlWriteFeature.WRAP_ROOT_VALUE cannot be converted to an accepted enum of types"
                       + " [SerializationFeature,DeserializationFeature,MapperFeature,DateTimeFeature,EnumFeature,"
                       + "JsonNodeFeature,StreamReadFeature,StreamWriteFeature,XmlReadFeature,XmlWriteFeature]";
        assertThat(DataFormatNotes.features(error, getClass().getClassLoader(), true)).isNull();
        assertThat(DataFormatNotes.features("Cannot marshal", getClass().getClassLoader(), true)).isNull();
    }

    /**
     * CAMEL-28616: jacksonXml writes the class name as the root of a Map, and no option renames it; a model tried to,
     * in many calls, where XML of a given shape is built instead.
     */
    @Test
    void aJacksonXmlMarshalOfDataSaysHowToShapeTheXml() {
        DefaultCamelCatalog catalog = new DefaultCamelCatalog();
        JsonObject map = DataFormatEvaluator.prepare(catalog,
                new DataFormatEvaluator.Request("jacksonXml", true, "{\"parcels\": [{\"sku\": \"MUG\"}]}", null)).result();
        assertThat(map.getString("note")).contains("jacksonXml writes a Map or List with the name of its Java class as the"
                                                   + " root element (<LinkedHashMap>, <ArrayList>)")
                .contains("no option renames them", "groovy MarkupBuilder", "@JacksonXmlRootElement");

        // unmarshal, or marshal of text, has no Map to name
        assertThat(DataFormatEvaluator.prepare(catalog,
                new DataFormatEvaluator.Request("jacksonXml", false, "<a/>", null)).result().getString("note")).isNull();
        assertThat(DataFormatEvaluator.prepare(catalog,
                new DataFormatEvaluator.Request("json", true, "{\"a\": 1}", null)).result().getString("note"))
                .doesNotContain("jacksonXml");
    }

    /** CAMEL-28616: csv header: true named one column true, which looked like an answer. */
    @Test
    void csvHeaderTrueSaysThatHeaderTakesTheNames() {
        DefaultCamelCatalog catalog = new DefaultCamelCatalog();
        JsonObject result = DataFormatEvaluator.prepare(catalog,
                new DataFormatEvaluator.Request("csv", false, "sku,qty\nMUG,2", Map.of("header", "true"))).result();
        assertThat(result.getString("note")).isEqualTo(
                "header takes the names of the columns, such as header: sku,qty,price (header: true names one column"
                                                       + " true); to take the names from the first line, use useMaps:"
                                                       + " true (a Map for each line) without header");
        assertThat(DataFormatEvaluator.prepare(catalog,
                new DataFormatEvaluator.Request("csv", false, "sku,qty", Map.of("header", "sku,qty"))).result()
                .getString("note")).isNull();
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
     * CAMEL-28823: an option the data format has, with a value it cannot take, said the data format has no such option
     * (and named it among its options), so the option was dropped instead of its value corrected.
     */
    @Test
    void anInvalidValueOfAnOptionIsTheReason() {
        JsonObject result = evaluate("json", false, "{\"a\":1}", Map.of("unmarshalType", "com.foo.NoSuchClass"));

        assertThat(result.getString("status")).as(result.toJson()).isEqualTo("error");
        assertThat(result.getString("error"))
                .startsWith("The option unmarshalType of the data format jackson cannot be set to com.foo.NoSuchClass: ")
                .contains("com.foo.NoSuchClass")
                .doesNotContain("has no option");
        assertThat(result.get("unknownOption")).isNull();
    }

    @Test
    void aReferenceToABeanIsNotAnUnknownOption() {
        JsonObject result = evaluate("json", false, "{\"a\":1}", Map.of("objectMapper", "#myMapper"));

        assertThat(result.getString("status")).as(result.toJson()).isEqualTo("error");
        assertThat(result.getString("error"))
                .startsWith("The option objectMapper of the data format jackson cannot be set to #myMapper: "
                            + "No bean could be found in the registry for: myMapper");
        assertThat(result.getString("note")).contains("a local scratch context has no beans of the integration");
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
