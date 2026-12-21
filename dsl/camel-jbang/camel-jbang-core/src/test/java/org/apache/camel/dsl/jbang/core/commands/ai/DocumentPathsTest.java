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

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28598: a jsonpath or jq path that finds nothing in a sample document says what the document has there.
 */
class DocumentPathsTest {

    private static final Map<String, Object> ORDER = order();

    private static Map<String, Object> order() {
        Map<String, Object> customer = new LinkedHashMap<>();
        customer.put("id", "c-1");
        customer.put("name", "Donald");
        Map<String, Object> inner = new LinkedHashMap<>();
        inner.put("customer", customer);
        Map<String, Object> order = new LinkedHashMap<>();
        order.put("orderId", 7);
        order.put("customerId", "c-1");
        order.put("items", List.of(Map.of("sku", "CAMEL-MUG"), Map.of("sku", "CAMEL-CAP")));
        order.put("order", inner);
        order.put("note", null);
        return order;
    }

    @Test
    void aMissingFieldNamesTheFieldsAtThatLevelAndWhereElseItIs() {
        assertThat(DocumentPaths.missing("jsonpath", "$.customer.id", ORDER))
                .isEqualTo("the document has no field customer at the top level; it has orderId, customerId, items,"
                           + " order, note; a field customer is at $.order.customer");
        assertThat(DocumentPaths.missing("jq", ".customer.id", ORDER))
                .isEqualTo("the document has no field customer at the top level; it has orderId, customerId, items,"
                           + " order, note; a field customer is at .order.customer");
        assertThat(DocumentPaths.missing("jsonpath", "$['customer']['id']", ORDER)).contains("is at $.order.customer");
        assertThat(DocumentPaths.missing("jq", ".[\"customer\"].id", ORDER)).contains("is at .order.customer");
    }

    @Test
    void aFieldWrittenAnotherWayIsTheOneMeant() {
        assertThat(DocumentPaths.missing("jsonpath", "$.order.customer.nme", ORDER))
                .isEqualTo("the document has no field nme in $.order.customer; it has id, name; did you mean"
                           + " $.order.customer.name?; no field nme is anywhere in the document");
        assertThat(DocumentPaths.missing("jq", ".order_id", ORDER)).contains("did you mean .orderId?");
        assertThat(DocumentPaths.missing("jsonpath", "$.CustomerID", ORDER)).contains("did you mean $.customerId?");
    }

    @Test
    void aFieldReadOfAnArraySaysHowToReadItOfEachElement() {
        assertThat(DocumentPaths.missing("jsonpath", "$.items.sku", ORDER))
                .isEqualTo("$.items is an array of 2 elements, not an object, so it has no field sku; $.items[*].sku"
                           + " reads it of each element, $.items[0].sku of the first");
        assertThat(DocumentPaths.missing("jq", ".items.sku", ORDER))
                .isEqualTo(".items is an array of 2 elements, not an object, so it has no field sku; .items[].sku"
                           + " reads it of each element, .items[0].sku of the first");
        // the elements do not have the field either: that is what is said
        assertThat(DocumentPaths.missing("jsonpath", "$.items.price", ORDER))
                .startsWith("the document has no field price in $.items[*]; it has sku");
    }

    @Test
    void anIndexPastTheEndAndAValueThatIsNoObject() {
        assertThat(DocumentPaths.missing("jsonpath", "$.items[5].sku", ORDER))
                .isEqualTo("$.items is an array of 2 elements, so it has no element [5]");
        assertThat(DocumentPaths.missing("jq", ".items[-3]", ORDER))
                .isEqualTo(".items is an array of 2 elements, so it has no element [-3]");
        assertThat(DocumentPaths.missing("jq", ".order[0]", ORDER))
                .isEqualTo(".order is an object, not an array, so it has no element [0]; it has customer");
        assertThat(DocumentPaths.missing("jsonpath", "$.customerId.value", ORDER))
                .isEqualTo("$.customerId is text (\"c-1\") in the document, not an object, so it has no field value");
        assertThat(DocumentPaths.missing("jq", ".note.text", ORDER))
                .isEqualTo(".note is null in the document, not an object, so it has no field text");
    }

    @Test
    void aPathThatFindsSomethingGivesNoNote() {
        assertThat(DocumentPaths.missing("jsonpath", "$.order.customer.id", ORDER)).isNull();
        assertThat(DocumentPaths.missing("jsonpath", "$.items[*].sku", ORDER)).isNull();
        assertThat(DocumentPaths.missing("jsonpath", "items[1].sku", ORDER)).isNull();
        assertThat(DocumentPaths.missing("jq", ".items[].sku", ORDER)).isNull();
        assertThat(DocumentPaths.missing("jq", ".items[-1].sku?", ORDER)).isNull();
        assertThat(DocumentPaths.missing("jq", ".", ORDER)).isNull();
    }

    @Test
    void aPathThatIsNotOnlyFieldsAndIndexesIsLeftAlone() {
        assertThat(DocumentPaths.missing("jsonpath", "$..customer", ORDER)).isNull();
        assertThat(DocumentPaths.missing("jsonpath", "$.items[?(@.sku == 'X')].nope", ORDER)).isNull();
        assertThat(DocumentPaths.missing("jsonpath", "$.nope.length()", ORDER)).isNull();
        assertThat(DocumentPaths.missing("jsonpath", "$.items[0:1]", ORDER)).isNull();
        assertThat(DocumentPaths.missing("jq", ".nope | length", ORDER)).isNull();
        assertThat(DocumentPaths.missing("jq", "[.items[].nope]", ORDER)).isNull();
        assertThat(DocumentPaths.missing("xpath", "/nope", ORDER)).isNull();
        assertThat(DocumentPaths.missing("jsonpath", "$.nope", "not data")).isNull();
    }

    @Test
    void aFieldInManyElementsIsNamedOnceWithItsWildcard() {
        List<Object> rows = List.of(Map.of("order", Map.of("total", 1)), Map.of("order", Map.of("total", 2)));
        assertThat(DocumentPaths.missing("jsonpath", "$[0].total", rows))
                .isEqualTo("the document has no field total in $[0]; it has order; a field total is at"
                           + " $[*].order.total");
        assertThat(DocumentPaths.missing("jq", ".[0].total", rows)).endsWith("a field total is at .[].order.total");
    }

    @Test
    void aSimplePathOfTheBodyIsWrittenInTheFormOfTheExpression() {
        assertThat(DocumentPaths.missing("simple", "${body.customer.id}", ORDER))
                .isEqualTo("the document has no field customer at the top level; it has orderId, customerId, items,"
                           + " order, note; a field customer is at ${body.order.customer}");
        assertThat(DocumentPaths.missing("simple", "${body[customer][id]}", ORDER))
                .endsWith("a field customer is at ${body[order][customer]}");
        assertThat(DocumentPaths.missing("simple", "${body?.order?.customer?.nme}", ORDER))
                .contains("did you mean ${body.order.customer.name}?");
        // simple has no wildcard: a split reads each element
        assertThat(DocumentPaths.missing("simple", "${body[items][sku]}", ORDER))
                .isEqualTo("${body[items]} is a List of 2 elements, not a Map, so it has no field sku;"
                           + " ${body[items][0][sku]} reads it of the first; to read it of each element, split"
                           + " ${body[items]} (in the split the element is the body: ${body[sku]})");
        assertThat(DocumentPaths.missing("simple", "${body.items[5]}", ORDER))
                .isEqualTo("${body.items} is a List of 2 elements, so it has no element [5]");
        assertThat(DocumentPaths.missing("simple", "${body[order][customer][id]}", ORDER)).isNull();
        assertThat(DocumentPaths.missing("simple", "${body[items][last]}", ORDER)).isNull();
        assertThat(DocumentPaths.missing("simple", "${body.nope.size()}", ORDER)).isNull();
        assertThat(DocumentPaths.missing("simple", "${body[nope]} and more", ORDER)).isNull();
        assertThat(DocumentPaths.missing("simple", "${header.nope}", ORDER)).isNull();
    }

    @Test
    void aGroovyPathReadsAFieldOfEachElementOfAList() {
        assertThat(DocumentPaths.missing("groovy", "body.customer.id", ORDER))
                .endsWith("a field customer is at body.order.customer");
        assertThat(DocumentPaths.missing("groovy", "body?.customer?.id", ORDER))
                .startsWith("the document has no field customer at the top level");
        // body.items.sku is the list of the skus, as body.items*.sku
        assertThat(DocumentPaths.missing("groovy", "body.items.sku", ORDER)).isNull();
        assertThat(DocumentPaths.missing("groovy", "body.items*.sku", ORDER)).isNull();
        assertThat(DocumentPaths.missing("groovy", "body.items.price", ORDER))
                .isEqualTo("the document has no field price in body.items; it has sku; no field price is anywhere"
                           + " in the document");
        assertThat(DocumentPaths.missing("groovy", "body['order']['customer'].nme", ORDER))
                .contains("did you mean body.order.customer.name?");
        assertThat(DocumentPaths.missing("groovy", "request.body.items[2]", ORDER))
                .isEqualTo("body.items is a List of 2 elements, so it has no element [2]");
        assertThat(DocumentPaths.missing("groovy", "body.customerId.value", ORDER))
                .isEqualTo("body.customerId is text (\"c-1\") in the document, not a Map, so it has no field value");
        assertThat(DocumentPaths.missing("groovy", "body.items.find { it.sku == 'X' }", ORDER)).isNull();
        assertThat(DocumentPaths.missing("groovy", "body.nope.size()", ORDER)).isNull();
        assertThat(DocumentPaths.missing("groovy", "headers.nope", ORDER)).isNull();
    }
}
