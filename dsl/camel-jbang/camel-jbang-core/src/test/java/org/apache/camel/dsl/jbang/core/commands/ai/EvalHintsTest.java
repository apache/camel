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

import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28806: camel_eval_expression gives the hints of its two general checks, the body ({@link BodyKinds}) and the
 * limits of the language ({@link LanguageLimits}), for the evaluations of the local-model benchmark (q4q to q4s, Dec
 * 2026) that got none. Evaluated locally, with simple and groovy, which this process has.
 */
class EvalHintsTest {

    private static final String ORDER = "{\"orderId\": \"ORD-2002\", \"lines\": [{\"sku\": \"CAMEL-MUG\", \"qty\": 3,"
                                        + " \"price\": 9.5}, {\"sku\": \"CAMEL-CAP\", \"qty\": 1, \"price\": 14.0}]}";
    private static final String ORDERS = "[{\"orderId\": \"ORD-1001\", \"items\": [{\"sku\": \"CAMEL-MUG\", \"qty\": 3,"
                                         + " \"price\": 12.5}, {\"sku\": \"CAMEL-TSHIRT\", \"qty\": 1, \"price\": 20.0}]}]";

    private static JsonObject eval(String language, String expression, String body) {
        return ExpressionEvaluator.evaluate(new ToolContext(), language, expression, body);
    }

    @Test
    void aSumOverTheLinesInSimpleGetsTheGroovyForm() {
        JsonObject result = eval("simple", "${body[lines].{qty * price}.sum()}", ORDER);
        assertThat(result.getString("status")).isEqualTo("error");
        assertThat(result.getString("note")).contains("simple cannot calculate over a list")
                .contains("such as body.lines.sum { it.qty * it.price }")
                // the advice to unmarshal the text as json was tried: the body was parsed
                .doesNotContain("unmarshal it first");

        // the text of a calculation simple did not do, which looks like a value
        result = eval("simple", "${body[0].items[0].qty} * ${body[0].items[0].price}", ORDERS);
        assertThat(result.getString("status")).isEqualTo("ok");
        assertThat(result.getString("result")).isEqualTo("3 * 12.5");
        assertThat(result.getString("note")).contains("such as body[0].items.sum { it.qty * it.price }");

        // the groovy form works
        result = eval("groovy", "body.lines.sum { it.qty * it.price }", ORDER);
        assertThat(result.getString("status")).isEqualTo("ok");
        assertThat(result.getString("result")).isEqualTo("42.5");
    }

    /** CAMEL-28826: arithmetic of numbers in a math function fails; the note says to calculate it in groovy. */
    @Test
    void arithmeticInARoundGetsTheGroovyCalculation() {
        JsonObject result = eval("simple", "${round(3 * 12.5, 2)}", null);
        assertThat(result.getString("status")).isEqualTo("error");
        assertThat(result.getString("error")).contains("Function round: the argument 3 * 12.5 is not a number");
        assertThat(result.getString("note")).contains("simple has no arithmetic operators (+ - * /), so 3 * 12.5 is not"
                                                      + " calculated: groovy can, such as 3 * 12.5")
                .doesNotContain(".sum {");

        result = eval("groovy", "3 * 12.5", null);
        assertThat(result.getString("result")).isEqualTo("37.5");
    }

    /** A projection that calculates gets the note that simple cannot, not the one about picking an element. */
    @Test
    void aProjectionThatCalculatesGetsOneNote() {
        JsonObject result = eval("simple", "${body[0].items.![qty * price]}", ORDERS);
        assertThat(result.getString("note")).contains("simple cannot calculate over a list")
                .doesNotContain("Simple has no projection");
    }

    @Test
    void simpleSyntaxInGroovy() {
        JsonObject result = eval("groovy", "${body.lines.sum { it.qty * it.price }}", ORDER);
        assertThat(result.getString("status")).isEqualTo("error");
        // the error on the parsed body is the same as on the text: only the hash codes of the closures differ
        assertThat(result.getString("evaluatedIn")).isNotEqualTo(ExpressionEvaluator.PARSED_BODY);
        assertThat(result.getString("note")).isEqualTo("${...} is the syntax of simple, not of groovy: a groovy expression"
                                                       + " is the script alone, body.lines.sum { it.qty * it.price }");
    }

    /** q4q connect-sftp-transfer step 2: 65 evaluations on a List of Maps as Groovy prints it. */
    @Test
    void aBodyAsGroovyPrintsIt() {
        JsonObject result = eval("groovy", "body.collect { it['amount'] as BigDecimal }.sum()",
                "[[id: \"1\", amount: \"100\"], [id: \"2\", amount: \"200\"]]");
        assertThat(result.getString("status")).isEqualTo("error");
        assertThat(result.getString("error")).isEqualTo("No such property: amount for class: java.lang.String");
        assertThat(result.getString("note")).startsWith("the body is a List of Maps as Groovy or Java prints it");
    }

    /** q4r transform-order-mapping step 2: each field of the one order came as a List of one. */
    @Test
    void anArrayOfOneOrderReadAsTheOrder() {
        JsonObject result = eval("groovy", "[shipmentRef: body.orderId]", ORDERS);
        assertThat(result.getString("status")).isEqualTo("ok");
        assertThat(result.getString("result")).contains("[\"ORD-1001\"]");
        assertThat(result.getString("note")).contains("the body is a JSON array of 1 element, not one object:"
                                                      + " body.orderId reads orderId of each element and gives a List");
    }

    @Test
    void xmlAndYamlReadAsData() {
        assertThat(eval("groovy", "body.item.sku", "<stock><item><sku>MUG</sku></item></stock>").getString("note"))
                .startsWith("the body is XML text, not data: read it with language xpath");
        assertThat(eval("groovy", "body.name", "id: 1\nname: foo\n").getString("note"))
                .startsWith("the body is YAML text, not data");
        // an expression that works on the text gets no note
        assertThat(eval("simple", "${body}", "id: 1\nname: foo\n").get("note")).isNull();
    }

    @Test
    void aResultOfNothingSaysWhatTheBodyHas() {
        JsonObject result = eval("simple", "${body.get('total')}", ORDER);
        assertThat(result.getString("status")).isEqualTo("ok");
        assertThat(result.getString("note")).contains("evaluated to null: the body is a JSON object with the keys"
                                                      + " orderId, lines");
    }
}
