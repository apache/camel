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

import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.ai.BodyKinds.Kind;
import org.apache.camel.dsl.jbang.core.commands.ai.BodyKinds.Reader;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28806: one check of the body text, for every language and both eval tools. The bodies are those of the
 * local-model benchmark (q4q to q4s, Dec 2026).
 */
class BodyKindsTest {

    static final String PRINTED = "[[id: \"1\", amount: \"100\"], [id: \"2\", amount: \"200\"]]";
    static final String XML = "<s:stock xmlns:s=\"urn:acme:stock\"><s:item><s:sku>MUG</s:sku></s:item></s:stock>";
    static final String ORDERS = "[{\"orderId\": \"ORD-1001\", \"items\": [{\"sku\": \"CAMEL-MUG\", \"qty\": 3}]}]";

    @Test
    void theKindOfTheBody() {
        assertThat(BodyKinds.of("{\"a\": 1}")).isEqualTo(Kind.JSON);
        assertThat(BodyKinds.of("[1, 2]")).isEqualTo(Kind.JSON);
        assertThat(BodyKinds.of(XML)).isEqualTo(Kind.XML);
        assertThat(BodyKinds.of("PAY001,ORD001,Alice,not-a-number,EUR")).isEqualTo(Kind.CSV);
        assertThat(BodyKinds.of("id: 1\nname: foo\n")).isEqualTo(Kind.YAML);
        assertThat(BodyKinds.of("- id: 1\n  name: foo\n- id: 2\n")).isEqualTo(Kind.YAML);
        // as Groovy prints a List of Maps, and Java a Map
        assertThat(BodyKinds.of(PRINTED)).isEqualTo(Kind.PRINTED);
        assertThat(BodyKinds.of("[id:1, amount:100]")).isEqualTo(Kind.PRINTED);
        assertThat(BodyKinds.of("{id=1, amount=100}")).isEqualTo(Kind.PRINTED);
        assertThat(BodyKinds.of("[{id=1}, {id=2}]")).isEqualTo(Kind.PRINTED);
        // text of none of them
        assertThat(BodyKinds.of("Hello World")).isNull();
        assertThat(BodyKinds.of("Error: something")).isNull();
        assertThat(BodyKinds.of("<not xml")).isNull();
        assertThat(BodyKinds.of("[a, b]")).isNull();
        assertThat(BodyKinds.of("")).isNull();
        assertThat(BodyKinds.of(null)).isNull();
    }

    @Test
    void whatReadsTheBody() {
        assertThat(BodyKinds.reader("simple")).isEqualTo(Reader.DATA);
        assertThat(BodyKinds.reader("groovy")).isEqualTo(Reader.DATA);
        assertThat(BodyKinds.reader("jsonpath")).isEqualTo(Reader.JSON);
        assertThat(BodyKinds.reader("xpath")).isEqualTo(Reader.XML);
        assertThat(BodyKinds.reader("xquery")).isEqualTo(Reader.XML);
        assertThat(BodyKinds.reader("constant")).isNull();
    }

    /** q4q connect-sftp-transfer step 2: the answer said unmarshal: json, which does not read this text. */
    @Test
    void aListAsGroovyPrintsItIsPassedAsJsonText() {
        assertThat(BodyKinds.readerNote("groovy", "body.sum { it.amount as BigDecimal }", PRINTED))
                .startsWith("the body is a List of Maps as Groovy or Java prints it, which is not JSON, and no data"
                            + " format reads it: pass the body as JSON text ([{\"id\": 1}, {\"id\": 2}])");
        assertThat(BodyKinds.readerNote("jsonpath", "$[*].amount", PRINTED))
                .isEqualTo("jsonpath reads JSON, and the body is a List or Map as Groovy or Java prints it, not JSON:"
                           + " pass it as JSON text");
        // the language's own advice to unmarshal it as json is left out of the error
        String error = "No such property: amount for class: java.lang.String (the body is text (a String), not parsed"
                       + " data: unmarshal it first (unmarshal: json) to read its fields)";
        assertThat(BodyKinds.withoutUnmarshalAdvice(error, PRINTED))
                .isEqualTo("No such property: amount for class: java.lang.String");
        // for JSON text it is right
        assertThat(BodyKinds.withoutUnmarshalAdvice(error, "[{\"amount\": 1}]")).isEqualTo(error);
    }

    @Test
    void oneRuleForEachKindAndReader() {
        assertThat(BodyKinds.readerNote("simple", "${body[amount]}", "PAY001,ORD001,Alice,not-a-number,EUR"))
                .startsWith("the body is CSV text, not data: in a route, unmarshal: csv gives a List of rows");
        assertThat(BodyKinds.readerNote("groovy", "body.item.sku", XML))
                .startsWith("the body is XML text, not data: read it with language xpath, or in a route unmarshal:"
                            + " jacksonXml gives a Map");
        assertThat(BodyKinds.readerNote("groovy", "body.name", "id: 1\nname: foo\n"))
                .startsWith("the body is YAML text, not data: in a route, unmarshal: yaml gives a Map or a List");
        assertThat(BodyKinds.readerNote("jsonpath", "$.stock.item", XML))
                .isEqualTo("jsonpath reads JSON, and the body is XML: read it with xpath");
        assertThat(BodyKinds.readerNote("jsonpath", "$.id", "id,amount\n1,10"))
                .isEqualTo("jsonpath reads JSON, and the body is CSV text: unmarshal: csv in a route, then read it with"
                           + " simple or groovy");
        assertThat(BodyKinds.readerNote("xquery", "/order/id", "{\"order\": {\"id\": 1}}"))
                .startsWith("xquery reads XML, and the body is JSON: read it with jsonpath, or with simple or groovy");

        // what the language reads, and an expression that does not read the body
        assertThat(BodyKinds.readerNote("xpath", "/s:stock", XML)).isNull();
        assertThat(BodyKinds.readerNote("jsonpath", "$.a", "{\"a\": 1}")).isNull();
        assertThat(BodyKinds.readerNote("simple", "${body}", "{\"a\": 1}")).isNull();
        assertThat(BodyKinds.readerNote("simple", "${header.foo}", "a,b,c")).isNull();
        assertThat(BodyKinds.readerNote("simple", "${body}", "Hello World")).isNull();
        assertThat(BodyKinds.readerNote("constant", "body", "a,b,c")).isNull();
    }

    @Test
    void aDataFormatThatReadsAnotherKindOfText() {
        assertThat(BodyKinds.dataFormatNote("jackson", false, XML))
                .isEqualTo("jackson unmarshals JSON, and the body is XML: unmarshal it with jacksonXml");
        assertThat(BodyKinds.dataFormatNote("csv", false, "{\"a\": 1}"))
                .isEqualTo("csv unmarshals CSV text, and the body is JSON: unmarshal it with json");
        assertThat(BodyKinds.dataFormatNote("jacksonXml", false, PRINTED))
                .isEqualTo("jacksonXml unmarshals XML, and the body is a List or Map as Groovy or Java prints it, not"
                           + " JSON: pass it as JSON text, and unmarshal it with json");
        // it matches, a marshal, a data format of a format of its own, text of no known kind
        assertThat(BodyKinds.dataFormatNote("jacksonXml", false, XML)).isNull();
        assertThat(BodyKinds.dataFormatNote("jackson", true, XML)).isNull();
        assertThat(BodyKinds.dataFormatNote("base64", false, XML)).isNull();
        assertThat(BodyKinds.dataFormatNote("jackson", false, "Hello")).isNull();

        // camel_eval_dataformat says so: json is the jackson data format
        DefaultCamelCatalog catalog = new DefaultCamelCatalog();
        assertThat(DataFormatEvaluator.prepare(catalog, new DataFormatEvaluator.Request("json", false, XML, null))
                .result().getString("note"))
                .contains("jackson unmarshals JSON, and the body is XML: unmarshal it with jacksonXml");
    }

    @Test
    void whatTheBodyHas() {
        assertThat(BodyKinds.facts("jsonpath", null, "{\"orderId\": 1, \"lines\": []}"))
                .isEqualTo("the body is a JSON object with the keys orderId, lines");
        assertThat(BodyKinds.facts("groovy", null, ORDERS))
                .isEqualTo("the body is a JSON array of 1 element, each an object with the keys orderId, items (read"
                           + " one with an index: [0])");
        assertThat(BodyKinds.facts("xpath", null, XML))
                .isEqualTo("the body is XML with the root element s:stock in the namespace urn:acme:stock (every step"
                           + " of an XPath needs a prefix for it), whose child elements are s:item");
        // xquery binds the prefix in the query
        assertThat(BodyKinds.facts("xquery", null, XML))
                .isEqualTo("the body is XML with the root element s:stock in the namespace urn:acme:stock (declare"
                           + " namespace s='urn:acme:stock'; in the query binds the prefix s, which every step needs),"
                           + " whose child elements are s:item");
        assertThat(BodyKinds.facts("xpath", null, "<order><id>1</id><id>2</id><total/></order>"))
                .isEqualTo("the body is XML with the root element order, whose child elements are id, total");
        assertThat(BodyKinds.facts("simple", null, "id;amount\n1;10\n2;20"))
                .isEqualTo("the body is CSV text: 3 lines of 2 values");
        assertThat(BodyKinds.facts("simple", null, "Hello")).isNull();
    }

    /** CAMEL-28886: an attribute without a prefix is in no namespace, so @sku needs no prefix. */
    @Test
    void noPrefixNoteForAnXPathWithoutAnUnprefixedStep() {
        String item = "<item xmlns=\"urn:acme:stock\" sku=\"CAMEL-MUG\"><available>42</available></item>";
        for (String xpath : List.of("@sku", "string(@sku)", "./@sku", "s:available", "/s:item/@sku",
                "concat('Stock ', @sku, ': ', s:available)", "*[local-name()='item']/@sku and true()")) {
            assertThat(BodyKinds.facts("xpath", xpath, item)).as(xpath)
                    .isEqualTo("the body is XML with the root element item in the namespace urn:acme:stock, whose"
                               + " child elements are available");
        }
        for (String xpath : List.of("/item/@sku", "available", "s:item/available", "child::available", "$x/item")) {
            assertThat(BodyKinds.facts("xpath", xpath, item)).as(xpath)
                    .contains("(every step of an XPath needs a prefix for it)");
        }
    }

    /** q4r transform-order-mapping step 2: body.orderId on an array of one order gave [ORD-1001]. */
    @Test
    void anArrayReadAsOneObject() {
        assertThat(BodyKinds.arrayNote("groovy", "[shipmentRef: body.orderId]", ORDERS))
                .isEqualTo("the body is a JSON array of 1 element, not one object: body.orderId reads orderId of each"
                           + " element and gives a List; body[0].orderId reads the first, and a split over the body"
                           + " gives one element at a time");
        assertThat(BodyKinds.arrayNote("simple", "${body[orderId]}", ORDERS))
                .startsWith("the body is a JSON array of 1 element, not one object: body.orderId reads orderId of each"
                            + " element; body[0].orderId");
        // an index, a name the elements do not have, an object, a language that does not read data
        assertThat(BodyKinds.arrayNote("groovy", "body[0].orderId", ORDERS)).isNull();
        assertThat(BodyKinds.arrayNote("groovy", "body.size()", ORDERS)).isNull();
        assertThat(BodyKinds.arrayNote("groovy", "body.orderId", "{\"orderId\": 1}")).isNull();
        assertThat(BodyKinds.arrayNote("jsonpath", "$.orderId", ORDERS)).isNull();
    }
}
