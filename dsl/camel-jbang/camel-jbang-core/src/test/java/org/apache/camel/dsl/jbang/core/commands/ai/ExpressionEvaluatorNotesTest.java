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
import java.util.Map;

import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-26411: the answer of camel_eval_expression says what the evaluation did not have, so a model does not take it
 * for what the route will have.
 */
class ExpressionEvaluatorNotesTest {

    /** r24: jsonpath with no body answered "json string can not be null or empty", 3 times. */
    @Test
    void aLanguageThatReadsItsDocumentFromTheBodyNamesIt() {
        JsonObject none = ExpressionEvaluator.evaluate(new ToolContext(), "xpath", "/order/id", null);
        assertThat(none.getString("status")).isEqualTo("error");
        assertThat(none.getString("note")).isEqualTo("no body was passed: xpath reads the XML of the message body, so"
                                                     + " this was evaluated on empty text; pass the XML as body");

        JsonObject body = ExpressionEvaluator.evaluate(new ToolContext(), "xpath", "/order/id", "<order><id>1</id></order>");
        assertThat(body.get("note")).isNull();

        assertThat(ExpressionEvaluator.noBodyNote("xquery", "/order/id", null))
                .isEqualTo("no body was passed: xquery reads the XML of the message body, so this was evaluated on"
                           + " empty text; pass the XML as body");
    }

    /**
     * r24 to r26: ${header.CamelRedeliveryCounter} evaluated to null, then the model read it as an exchange property,
     * or made 11 lookups of the Exchange API, and wrote nothing.
     */
    @Test
    void anUnsetHeaderSaysHowToPassItAndWhoSetsIt() {
        assertThat(ExpressionEvaluator.evaluate(new ToolContext(), "simple", "${header.CamelRedeliveryCounter}", null)
                .getString("note")).isEqualTo(
                        "evaluated to null: the header CamelRedeliveryCounter is not set: an evaluation has only the"
                                              + " headers passed in headers; the error handler sets it on the message"
                                              + " it redelivers, from the first redelivery on (the redelivered step and"
                                              + " onRedelivery see it), so it is not set on the first attempt; an"
                                              + " onException that handles or continues the exchange, and a dead"
                                              + " letter channel, do not see it, because the error handler removes it"
                                              + " before they run");
        assertThat(ExpressionEvaluator.nullNote("simple", "${exchangeProperty.CamelRedeliveryCounter}", null, null))
                .isEqualTo("evaluated to null: the exchange property CamelRedeliveryCounter is not set: an evaluation has"
                           + " no exchange properties; CamelRedeliveryCounter is a header: ${header.CamelRedeliveryCounter}");
        // a header that was passed: what is null is something else
        assertThat(ExpressionEvaluator.nullNote("simple", "${header.order[missing]}", Map.of("order", Map.of()), null))
                .isEqualTo(ExpressionEvaluator.NULL_NOTE);
    }

    /** A name in brackets is the whole name, as for simple: camel-kafka's headers have a dot in it. */
    @Test
    void aHeaderNameInBracketsIsTheWholeName() {
        String note = "evaluated to null: the header kafka.KEY is not set: an evaluation has only the headers passed in"
                      + " headers";
        assertThat(ExpressionEvaluator.nullNote("simple", "${header['kafka.KEY']}", null, null)).isEqualTo(note);
        assertThat(ExpressionEvaluator.nullNote("simple", "${header[kafka.KEY]}", null, null)).isEqualTo(note);
        assertThat(ExpressionEvaluator.nullNote("simple", "${header['kafka.KEY']}", Map.of("kafka.KEY", ""), null))
                .isEqualTo(ExpressionEvaluator.NULL_NOTE);
    }

    @Test
    void anUnsetVariableSaysHowToPassIt() {
        assertThat(ExpressionEvaluator.evaluate(new ToolContext(), "simple", "${variable.orderId}", null)
                .getString("note"))
                .isEqualTo("evaluated to null: the variable orderId is not set: an evaluation has only the variables"
                           + " passed in variables");
        // a variable that was passed: what is null is something else
        assertThat(ExpressionEvaluator.nullNote("simple", "${variable.order[missing]}", null, Map.of("order", Map.of())))
                .isEqualTo(ExpressionEvaluator.NULL_NOTE);
        // a scoped variable keeps the generic note
        assertThat(ExpressionEvaluator.nullNote("simple", "${variable.global:orderId}", null, null))
                .isEqualTo(ExpressionEvaluator.NULL_NOTE);
    }

    /**
     * A number added inside ${...} fails, and the note says what to write. Before Camel 4.25 it was part of the name:
     * the note said the exchange property is not set, and the model wrote it into its route (contracts-soap-client step
     * 1 of the local-model benchmark, qwen4, Dec 2026).
     */
    @Test
    void aNumberAddedInsideAFunctionIsNotASum() {
        JsonObject result
                = ExpressionEvaluator.evaluate(new ToolContext(), "simple", "${exchangeProperty.CamelLoopIndex + 1001}", null);
        assertThat(result.getString("status")).isEqualTo("error");
        assertThat(result.getString("note"))
                .isEqualTo("simple has no + operator: ${exchangeProperty.CamelLoopIndex + 1001} is not a sum: it fails,"
                           + " and before Camel 4.25 it read a value of that name. Write ${sum(${exchangeProperty.CamelLoopIndex},1001)}: ++"
                           + " adds one, -- takes one away, and ${sum(...)} adds its values (a negative one"
                           + " subtracts)");
        // also when it is part of a longer text
        assertThat(ExpressionEvaluator.evaluate(new ToolContext(), "simple",
                "{\"orderId\": \"ORD-100${exchangeProperty.CamelLoopIndex + 1}\"}", null).getString("note"))
                .startsWith("simple has no + operator: ${exchangeProperty.CamelLoopIndex + 1} is not a sum: it fails, and"
                            + " before Camel 4.25 it read a value of that name. Write ${sum(${exchangeProperty.CamelLoopIndex},1)}:");
    }

    /** CAMEL-28598: a jsonpath or jq path that finds nothing in a JSON body says what the body has there. */
    @Test
    void aPathThatFindsNothingInTheBodySaysWhatTheBodyHas() {
        String body = "{\"orderId\":7,\"order\":{\"customer\":{\"id\":\"c-1\"}}}";
        JsonObject failed = new JsonObject();
        failed.put("status", "error");
        failed.put("error", "No results for path: $['customer']['id']");
        assertThat(ExpressionEvaluator.pathNote(new ExpressionEvaluator.Request("jsonpath", "$.customer.id", body), failed))
                .isEqualTo("the document has no field customer at the top level; it has orderId, order; a field"
                           + " customer is at $.order.customer");

        JsonObject none = new JsonObject();
        none.put("status", "ok");
        none.put("result", null);
        ExpressionEvaluator.Request jq = new ExpressionEvaluator.Request("jq", ".customer.id", body);
        ExpressionEvaluator.addNullAndElvisNotes(new ToolContext(), none, jq);
        // in place of the note about headers and variables, which a jq path does not read
        assertThat(none.getString("note")).isEqualTo("the document has no field customer at the top level; it has"
                                                     + " orderId, order; a field customer is at .order.customer");
        assertThat(none.getBoolean("nullResult")).isTrue();

        JsonObject empty = new JsonObject();
        empty.put("status", "ok");
        empty.put("result", "[]");
        assertThat(ExpressionEvaluator.pathNote(
                new ExpressionEvaluator.Request("jsonpath", "$.order[*].id", body), empty)).isNull();
        assertThat(ExpressionEvaluator.pathNote(
                new ExpressionEvaluator.Request("jsonpath", "$.orders[*].id", body), empty))
                .startsWith("the document has no field orders at the top level");

        // a value, a predicate, a body that is no JSON, another language: no note
        JsonObject value = new JsonObject();
        value.put("status", "ok");
        value.put("result", "c-1");
        assertThat(ExpressionEvaluator.pathNote(
                new ExpressionEvaluator.Request("jsonpath", "$.order.customer.id", body), value)).isNull();
        assertThat(ExpressionEvaluator.pathNote(new ExpressionEvaluator.Request(
                "jsonpath", "$.customer", body, null, null, true, null), failed)).isNull();
        assertThat(ExpressionEvaluator.pathNote(new ExpressionEvaluator.Request("jsonpath", "$.customer", "text"), failed))
                .isNull();
        assertThat(ExpressionEvaluator.pathNote(new ExpressionEvaluator.Request("xpath", "/customer", body), failed))
                .isNull();

        // simple and Groovy fail on the text with "unmarshal it first", which was tried: the note says so
        assertThat(ExpressionEvaluator.pathNote(new ExpressionEvaluator.Request("simple", "${body.customer.id}", body),
                failed)).isEqualTo("on the body parsed from its JSON text, as after unmarshal: json, it fails too: the"
                                   + " document has no field customer at the top level; it has orderId, order; a field"
                                   + " customer is at ${body.order.customer}");
        JsonObject nulls = new JsonObject();
        nulls.put("status", "ok");
        nulls.put("result", "[null, null]");
        String rows = "{\"items\":[{\"sku\":\"MUG\"},{\"sku\":\"CAP\"}]}";
        assertThat(ExpressionEvaluator.pathNote(new ExpressionEvaluator.Request("groovy", "body.items.price", rows), nulls))
                .isEqualTo("the document has no field price in body.items; it has sku; no field price is anywhere in"
                           + " the document");
    }

    /**
     * CAMEL-28827: an XPath whose prefixes are bound, with a resultType that cannot hold the nodes, is null; the note
     * says so, and not that each step needs a prefix.
     */
    @Test
    void aRelativePathSaysItStartsAtTheDocument() {
        // CAMEL-28886: the body of a split part, a document with the item as its root element
        String body = "<item xmlns=\"urn:acme:stock\" sku=\"CAMEL-MUG\"><available>42</available></item>";
        Map<String, Object> options = Map.of("namespace", Map.of("s", "urn:acme:stock"));
        for (String xpath : List.of("@sku", "string(@sku)")) {
            JsonObject r = ExpressionEvaluator.evaluate(new ToolContext(), new ExpressionEvaluator.Request(
                    "xpath", xpath, body, null, null, null, "java.lang.String", options));
            assertThat(r.getString("result")).as(xpath).isEmpty();
            assertThat(r.getString("note")).as(xpath)
                    .startsWith("a relative path starts at the document, not at the root element item: ")
                    .contains("/*/@sku", "(the same in a split, where each part is its own document)")
                    .doesNotContain("prefix");
        }
        JsonObject concat = ExpressionEvaluator.evaluate(new ToolContext(), new ExpressionEvaluator.Request(
                "xpath", "concat('Stock ', @sku, ': ', s:available)", body, null, null, null, "java.lang.String",
                options));
        assertThat(concat.getString("result")).isEqualTo("Stock : ");
        assertThat(concat.getString("note"))
                .contains("concat('Stock ', /*/@sku, ': ', /*/s:available) reads them");

        // the path from the root element reads it, with no note
        JsonObject fixed = ExpressionEvaluator.evaluate(new ToolContext(), new ExpressionEvaluator.Request(
                "xpath", "concat('Stock ', /*/@sku, ': ', /*/s:available)", body, null, null, null, "java.lang.String",
                options));
        assertThat(fixed.getString("result")).isEqualTo("Stock CAMEL-MUG: 42");
        assertThat(fixed.get("note")).isNull();
    }

    @Test
    void aResultTypeThatCannotHoldTheNodesSaysSo() {
        String body = "<stock xmlns=\"urn:acme:stock\" date=\"2026-12-19\"><item sku=\"CAMEL-MUG\">"
                      + "<available>42</available></item><item sku=\"CAMEL-CAP\"><available>0</available></item></stock>";
        Map<String, Object> options = Map.of("namespace", Map.of("s", "urn:acme:stock"));
        for (String type : List.of("java.util.ArrayList", "java.util.Collection", "org.w3c.dom.Node[]")) {
            JsonObject r = ExpressionEvaluator.evaluate(new ToolContext(), new ExpressionEvaluator.Request(
                    "xpath", "//s:item", body, null, null, null, type, options));
            assertThat(r.getString("status")).as(type).isEqualTo("ok");
            assertThat(r.get("nullResult")).as(type).isEqualTo(true);
            assertThat(r.getString("note")).as(type)
                    .isEqualTo("evaluated to null: the expression finds nodes, which the resultType " + type
                               + " cannot hold; org.w3c.dom.NodeList or java.util.List gives the nodes, java.lang.String"
                               + " the text of the first, and no resultType the nodes as XML")
                    .doesNotContain("prefix");
        }

        // a List holds them, and shows the XML of each node
        JsonObject list = ExpressionEvaluator.evaluate(new ToolContext(), new ExpressionEvaluator.Request(
                "xpath", "//s:item", body, null, null, null, "java.util.List", options));
        assertThat(list.getString("result")).startsWith("[<item").contains("sku=\"CAMEL-MUG\"", "sku=\"CAMEL-CAP\"")
                .doesNotContain("[item: null]");
        assertThat(list.get("note")).isNull();

        // a prefix that is not bound still gets what the body has
        JsonObject unbound = ExpressionEvaluator.evaluate(new ToolContext(), new ExpressionEvaluator.Request(
                "xpath", "//item", body, null, null, null, "java.util.ArrayList", options));
        assertThat(unbound.getString("note")).doesNotContain("cannot hold");
    }

    /** CAMEL-28827: the same for another language: the resultType cannot hold the text of the header. */
    @Test
    void aResultTypeThatCannotHoldTheValueSaysSo() {
        JsonObject r = ExpressionEvaluator.evaluate(new ToolContext(), new ExpressionEvaluator.Request(
                "simple", "${header.sku}", null, Map.of("sku", "CAMEL-MUG"), null, null, "java.util.Locale"));
        assertThat(r.get("nullResult")).isEqualTo(true);
        assertThat(r.getString("note")).isEqualTo("evaluated to null: the resultType java.util.Locale cannot hold what"
                                                  + " the expression gives, a java.lang.String; java.lang.String or no"
                                                  + " resultType gives a value");
    }

    /** CAMEL-28604: an XPath that finds nothing gives empty text and no error; the note says why. */
    @Test
    void anXPathThatFindsNothingSaysWhatTheBodyHas() {
        String body = "<order xmlns=\"urn:acme:order\"><id>7</id></order>";
        JsonObject ns = ExpressionEvaluator.evaluate(new ToolContext(), new ExpressionEvaluator.Request(
                "xpath", "/order/id", body, null, null, null, "java.lang.String"));
        assertThat(ns.getString("status")).isEqualTo("ok");
        assertThat(ns.getString("note")).contains("/ns:order/ns:id with options {\"namespace\": {\"ns\":"
                                                  + " \"urn:acme:order\"}} reads it",
                "namespace: [{key: ns, value: urn:acme:order}]", "or /*[local-name()='order']/*[local-name()='id']");

        JsonObject local = ExpressionEvaluator.evaluate(new ToolContext(), new ExpressionEvaluator.Request(
                "xpath", "/*[local-name()='order']/*[local-name()='id']", body, null, null, null, "java.lang.String"));
        assertThat(local.getString("result")).isEqualTo("7");
        assertThat(local.get("note")).isNull();

        JsonObject prefix = ExpressionEvaluator.evaluate(new ToolContext(), "xpath", "/o:order/o:id", body);
        assertThat(prefix.getString("status")).isEqualTo("error");
        assertThat(prefix.getString("note")).startsWith("its prefixes are not bound");

        // the options of the language as a route sets them: the namespace option of the xpath
        JsonObject bound = ExpressionEvaluator.evaluate(new ToolContext(), new ExpressionEvaluator.Request(
                "xpath", "/o:order/o:id", body, null, null, null, "java.lang.String",
                Map.of("namespace", Map.of("o", "urn:acme:order"))));
        assertThat(bound.getString("status")).isEqualTo("ok");
        assertThat(bound.getString("result")).isEqualTo("7");
        assertThat(bound.get("note")).isNull();
        // as YAML has it: a list of key and value
        JsonObject yaml = ExpressionEvaluator.evaluate(new ToolContext(), new ExpressionEvaluator.Request(
                "xpath", "/o:order/o:id/text()", body, null, null, null, null,
                Map.of("namespace", List.of(Map.of("key", "o", "value", "urn:acme:order")))));
        assertThat(yaml.getString("result")).isEqualTo("7");
        JsonObject wrong = ExpressionEvaluator.evaluate(new ToolContext(), new ExpressionEvaluator.Request(
                "xpath", "/o:order/o:id", body, null, null, null, "java.lang.String",
                Map.of("namespace", Map.of("o", "urn:acme:orders"))));
        assertThat(wrong.getString("note")).isEqualTo("the prefix o is bound to urn:acme:orders, but the element"
                                                      + " /*[local-name()='order'] is in the namespace urn:acme:order");
        // an option the language does not have is an error that names it
        JsonObject unknown = ExpressionEvaluator.evaluate(new ToolContext(), new ExpressionEvaluator.Request(
                "xpath", "/order", body, null, null, null, null, Map.of("nope", "x")));
        assertThat(unknown.getString("status")).isEqualTo("error");
        assertThat(unknown.getString("error")).contains("nope");

        JsonObject missing = ExpressionEvaluator.evaluate(new ToolContext(), "xpath", "/order/client",
                "<order><customer/></order>");
        assertThat(missing.getString("note")).isEqualTo("the element /order has no child element client; its child"
                                                        + " elements are customer; no element client is anywhere in"
                                                        + " the document");
    }

    /**
     * CAMEL-28804, q4s night (Dec 2026), route-batch-file step 2: ${body[amount]} on a CSV line failed 17 times in a
     * row; JSON text gets evaluated on its parsed body, CSV text got no hint.
     */
    @Test
    void anExpressionThatReadsFieldsOfACsvBodySaysToUnmarshalItFirst() {
        JsonObject result = ExpressionEvaluator.evaluate(new ToolContext(), "simple", "${body[amount]}",
                "PAY001,ORD001,Alice,not-a-number,EUR");
        assertThat(result.getString("status")).isEqualTo("error");
        assertThat(result.getString("note"))
                .contains("the body is CSV text, not data: in a route, unmarshal: csv gives a List of rows",
                        "camel_eval_dataformat with dataFormat csv");
        // an expression that works on the text gets no note
        assertThat(ExpressionEvaluator.evaluate(new ToolContext(), "simple", "${body}", "a,b,c").get("note")).isNull();
    }

    @Test
    void whatLooksLikeCsv() {
        assertThat(BodyKinds.looksLikeCsv("PAY001,ORD001,Alice,not-a-number,EUR")).isTrue();
        assertThat(BodyKinds.looksLikeCsv("id,amount\n1,10\n2,20\n")).isTrue();
        assertThat(BodyKinds.looksLikeCsv("id;amount\n1;10")).isTrue();
        assertThat(BodyKinds.looksLikeCsv("\"PAY001\",\"Alice\",\"EUR\"")).isTrue();
        // text with a comma, lines with another number of values, JSON, a List as Groovy prints it, XML
        assertThat(BodyKinds.looksLikeCsv("Hello, world")).isFalse();
        assertThat(BodyKinds.looksLikeCsv("a,b\nc")).isFalse();
        assertThat(BodyKinds.looksLikeCsv("{\"a\": 1, \"b\": 2, \"c\": 3}")).isFalse();
        assertThat(BodyKinds.looksLikeCsv("[[id:1, amount:100], [id:2, amount:200]]")).isFalse();
        assertThat(BodyKinds.looksLikeCsv("<a>1,2,3</a>")).isFalse();
        assertThat(BodyKinds.looksLikeCsv(null)).isFalse();
        assertThat(BodyKinds.looksLikeCsv("  ")).isFalse();
    }
}
