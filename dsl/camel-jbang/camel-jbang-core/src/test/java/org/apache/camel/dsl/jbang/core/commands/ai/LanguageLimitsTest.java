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

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28806: the table of what a language cannot do. The expressions are those of the local-model benchmark (q4q to
 * q4s, Dec 2026), where about 270 evaluations tried to sum qty * price over lines in simple or jsonpath.
 */
class LanguageLimitsTest {

    private static final CamelCatalog CATALOG = new DefaultCamelCatalog();

    private static String calculation(String language, String expression) {
        return LanguageLimits.calculation(CATALOG, language, expression, null);
    }

    @Test
    void simpleAndJsonPathCannotCalculateAndTheHintIsTheGroovyForm() {
        assertThat(calculation("simple", "${body[lines].{qty * price}.sum()}"))
                .isEqualTo("simple cannot calculate over a list (no lambdas, streams or sums of fields): groovy can, on"
                           + " the body as a route has it after unmarshal: json, such as body.lines.sum { it.qty *"
                           + " it.price } (evaluate it with language groovy; in a route, a groovy expression computes"
                           + " it)");
        assertThat(calculation("simple", "${body[0].items.![qty * price]}"))
                .contains("body[0].items.sum { it.qty * it.price }");
        assertThat(calculation("simple", "${sum(forEach(body[lines], ${body[qty]} * ${body[price]}))}"))
                .contains("body.lines.sum { it.qty * it.price }");
        assertThat(calculation("simple", "${body[0].items[0].qty} * ${body[0].items[0].price}"))
                .contains("body[0].items.sum { it.qty * it.price }");
        assertThat(calculation("simple", "${body[lines].stream().mapToDouble(line -> line['qty'] * line['price']).sum()}"))
                .contains("body.lines.sum { it.qty * it.price }");
        assertThat(calculation("simple", "${body.lines.map(l -> l.amount).sum()}"))
                .contains("body.lines.sum { it.qty * it.price }");
        assertThat(calculation("jsonpath", "$[0].items.![qty * price]"))
                .startsWith("JSONPath selects values and cannot calculate: groovy can")
                .contains("body[0].items.sum { it.qty * it.price }");
        assertThat(calculation("jsonpath", "$[0].items[?(@.qty > 0)].{#qty * #price}"))
                .contains("body[0].items.sum { it.qty * it.price }");
        assertThat(calculation("jsonpath", "$.order.lines[*].{cost * count}"))
                .contains("body.order.lines.sum { it.cost * it.count }");

        // what selects, a wildcard, and simple without a calculation
        assertThat(calculation("jsonpath", "$[0].items[*].qty")).isNull();
        assertThat(calculation("jsonpath", "$.items[*].qty.sum()")).isNull();
        assertThat(calculation("simple", "${body[lines]}")).isNull();
        assertThat(calculation("simple", "${body} matches regex '.*'")).isNull();
    }

    /** CAMEL-28826: arithmetic of numbers inside a simple function; there is no list to sum, so no groovy sum. */
    @Test
    void simpleHasNoArithmeticOfNumbers() {
        assertThat(calculation("simple", "${round(3 * 12.5, 2)}"))
                .isEqualTo("simple has no arithmetic operators (+ - * /), so 3 * 12.5 is not calculated: groovy can,"
                           + " such as 3 * 12.5 (evaluate it with language groovy; in a route, a groovy expression"
                           + " computes it)");
        assertThat(calculation("simple", "${round(3 * 12.5 + 1 * 20.0, 2)}")).contains("so 3 * 12.5 is not calculated");
        assertThat(calculation("simple", "${sum(3*12.5, 1*20.0)}")).contains("so 3*12.5 is not calculated");
        assertThat(calculation("simple", "${abs(10 - 4)}")).contains("so 10 - 4 is not calculated");
        assertThat(calculation("simple", "${floor(7 / 2)}")).contains("so 7 / 2 is not calculated");
        assertThat(calculation("simple", "${round(3 * 12.5, 2)}")).doesNotContain(".sum {");

        // not a calculation: numbers as arguments, a negative number, an exponent, a date, plain text
        assertThat(calculation("simple", "${sum(${body},-2)}")).isNull();
        assertThat(calculation("simple", "${sum(1,-2)}")).isNull();
        assertThat(calculation("simple", "${round(1.4072709914313566E-8,4)}")).isNull();
        assertThat(calculation("simple", "${date:now:yyyy-MM-dd}")).isNull();
        assertThat(calculation("simple", "${random(18,50)}")).isNull();
        assertThat(calculation("simple", "Order 2026-12-23 has 3 * 2 items")).isNull();
        assertThat(calculation("simple", "${header.from} 10-20 ${header.to}")).isNull();
        assertThat(calculation("jsonpath", "$.a[1-2]")).isNull();
    }

    @Test
    void simpleSyntaxInAnotherLanguage() {
        String groovyError = "No signature of method: $ for class: Script_d7a3b02 is applicable for argument types";
        assertThat(LanguageLimits.hints(CATALOG, "groovy", "${body.lines.sum { it.qty * it.price }}", groovyError))
                .containsExactly("${...} is the syntax of simple, not of groovy: a groovy expression is the script"
                                 + " alone, body.lines.sum { it.qty * it.price }");
        assertThat(LanguageLimits.hints(CATALOG, "groovy", "${groovy:body.size()}", groovyError))
                .containsExactly("${...} is the syntax of simple, not of groovy: a groovy expression is the script"
                                 + " alone, body.size()");
        // inside other text, as groovy fails on it
        assertThat(LanguageLimits.hints(CATALOG, "groovy", "${body[0].qty} * ${body[0].price}", groovyError))
                .containsExactly("${...} is the syntax of simple, not of groovy: a groovy expression is the script"
                                 + " alone, such as body.lines.sum { it.qty * it.price }");
        // the hint is the only one: what jsonpath cannot calculate does not matter for a simple expression
        assertThat(LanguageLimits.hints(CATALOG, "jsonpath",
                "${sum(forEach(body[lines], ${body[qty]} * ${body[price]}))}", "Illegal character at position 1"))
                .containsExactly("${...} is the syntax of simple, not of jsonpath: this is a simple expression, so"
                                 + " evaluate it with language simple");
        // a GString, and a jsonpath with a placeholder
        assertThat(LanguageLimits.hints(CATALOG, "groovy", "\"Hello ${body.name}\"", null)).isEmpty();
        assertThat(LanguageLimits.hints(CATALOG, "jsonpath", "$[?(@.id == '${header.id}')]", null)).isEmpty();
    }

    @Test
    void anotherLanguageInSimple() {
        assertThat(LanguageLimits.hints(CATALOG, "simple", "${groovy:body.sum{it.amount as BigDecimal}}",
                "Unknown function: groovy:body.sum{it.amount as BigDecimal"))
                .containsExactly("groovy is a language of its own, not a function of simple: evaluate the script alone"
                                 + " with language groovy, and in a route write it as a groovy expression");
        // a newer simple says so itself
        assertThat(LanguageLimits.hints(CATALOG, "simple", "${groovy(\"body.size()\")}",
                "Unknown function (groovy is a language, not a simple function)")).isEmpty();
    }

    @Test
    void theJsonPathFunctionOfSimple() {
        assertThat(LanguageLimits.hints(CATALOG, "simple", "${jsonpath($, '$[0].orderId')}", "Illegal character"))
                .containsExactly("${jsonpath(...)} takes the path alone, and reads the body: ${jsonpath($[0].orderId)}");
        assertThat(LanguageLimits.hints(CATALOG, "simple", "${jsonpath($, 'lines')}", "Illegal character"))
                .containsExactly("${jsonpath(...)} takes the path alone, and reads the body: ${jsonpath($.lines)}");
        assertThat(LanguageLimits.hints(CATALOG, "simple", "${jsonpath($[0].items[*].qty).size()}",
                "Arguments to function: 'size' are not closed properly."))
                .containsExactly("a method after ${jsonpath(...)} is read as part of the path: JSONPath has functions of"
                                 + " its own (${jsonpath($[0].items[*].qty.length())} counts), and groovy does the rest");
        assertThat(LanguageLimits.hints(CATALOG, "simple", "${jsonpath($.orderId)}", null)).isEmpty();
    }

    /** q4r transform-order-mapping step 2: 12 options groovy does not have, one after the other. */
    @Test
    void anOptionTheLanguageDoesNotHave() {
        assertThat(LanguageLimits.hints(CATALOG, "groovy", "body.orderId",
                "Error binding property (parseBody=true) with name: parseBody on bean: groovy{body.orderId} with value:"
                                                                           + " true"))
                .singleElement().asString()
                .startsWith("groovy has no option parseBody; its options are ")
                .contains("resultType")
                .endsWith("; no option parses the body: this tool evaluates on JSON text parsed as after unmarshal:"
                          + " json, and a route unmarshals it in a step before");
        assertThat(LanguageLimits.hints(CATALOG, "xpath", "/a",
                "Error binding property (nameSpace=x) with name: nameSpace on bean: xpath{/a}"))
                .singleElement().asString()
                .startsWith("xpath has no option nameSpace; its options are ").contains("namespace")
                .doesNotContain("parses the body");
    }

    /** CAMEL-28823: an option the language has, with a value it cannot take, is not an option it does not have. */
    @Test
    void anInvalidValueOfAnOptionIsNotAnUnknownOption() {
        assertThat(LanguageLimits.hints(CATALOG, "groovy", "body.orderId",
                "Error binding property (resultType=com.foo.NoSuchClass) with name: resultType on bean: groovy{body.orderId}"
                                                                           + " with value: com.foo.NoSuchClass:"
                                                                           + " com.foo.NoSuchClass"))
                .noneMatch(hint -> hint.contains("has no option"));
    }

    @Test
    void theResultTypesOfXQuery() {
        assertThat(LanguageLimits.hints(CATALOG, "xquery", "//item",
                "java.lang.IllegalArgumentException: ResultType: java.util.List not supported"))
                .containsExactly("xquery takes resultType java.lang.String, java.util.Collection (a List of the items)"
                                 + " or org.w3c.dom.Node; leave it out for the result as XML");
        // text in the default result, a DOM Document
        assertThat(LanguageLimits.hints(CATALOG, "xquery", "declare namespace s='urn:acme:stock'; string(//s:item/@sku)",
                "HIERARCHY_REQUEST_ERR: An attempt was made to insert a node where it is not permitted."))
                .containsExactly("the result of xquery is a DOM Document by default, which cannot hold text, a number or"
                                 + " more than one element: pass resultType java.lang.String (in a route too)");
    }
}
