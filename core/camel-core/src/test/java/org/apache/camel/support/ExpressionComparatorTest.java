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
package org.apache.camel.support;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.language.xpath.XPathBuilder;
import org.apache.camel.support.builder.xml.XMLConverterHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

public class ExpressionComparatorTest extends ContextTestSupport {

    private final ExpressionComparator byBody = new ExpressionComparator(body());
    // without a result type, the expression gives a NodeList
    private final ExpressionComparator byOrderId = new ExpressionComparator(XPathBuilder.xpath("/order/@id"));
    private final ExpressionComparator byIdElement = new ExpressionComparator(XPathBuilder.xpath("/order/id"));

    @Test
    public void testNodeListsAreComparedByTheirText() {
        Exchange a1 = createExchangeWithBody("<order id=\"A\"/>");
        Exchange a2 = createExchangeWithBody("<order id=\"A\"/>");
        Exchange b = createExchangeWithBody("<order id=\"B\"/>");

        assertOrdered(byOrderId, a1, b);
        assertEquals(0, byOrderId.compare(a1, a2));
    }

    @Test
    public void testNodeListsOfElementsAreComparedAsText() {
        Exchange a1 = createExchangeWithBody("<order><id>A</id></order>");
        Exchange a2 = createExchangeWithBody("<order><id>A</id></order>");
        Exchange b = createExchangeWithBody("<order><id>B</id></order>");

        assertOrdered(byIdElement, a1, b);
        assertEquals(0, byIdElement.compare(a1, a2));
    }

    @Test
    public void testNodeListsOfElementsAreComparedWithoutTheirTags() {
        // with its tags, <id>A1</id> comes after <id>A10</id>, as the character < comes after the character 0
        Exchange a1 = createExchangeWithBody("<order><id>A1</id></order>");
        Exchange a10 = createExchangeWithBody("<order><id>A10</id></order>");

        assertOrdered(byIdElement, a1, a10);
    }

    @Test
    public void testNodeListsOfElementsWithTheSameTextContentAreEqual() {
        Exchange plain = createExchangeWithBody("<order><id>A</id></order>");
        Exchange withAttribute = createExchangeWithBody("<order><id type=\"x\">A</id></order>");
        Exchange withOtherTags = createExchangeWithBody("<order><id><b>A</b></id></order>");

        assertEquals(0, byIdElement.compare(plain, withAttribute));
        assertEquals(0, byIdElement.compare(withAttribute, plain));
        assertEquals(0, byIdElement.compare(plain, withOtherTags));
        assertEquals(0, byIdElement.compare(withOtherTags, plain));
    }

    @Test
    public void testNodeListsOfElementsWithOnlyAttributesAreEqual() {
        // the attributes of an element are not part of its text content
        ExpressionComparator byItem = new ExpressionComparator(XPathBuilder.xpath("/order/item"));
        Exchange a = createExchangeWithBody("<order><item code=\"A\"/></order>");
        Exchange b = createExchangeWithBody("<order><item code=\"B\"/></order>");

        assertEquals(0, byItem.compare(a, b));
        assertEquals(0, byItem.compare(b, a));
    }

    @Test
    public void testNodeListsWithSeveralNodesAreComparedByTheTextOfAllNodes() {
        ExpressionComparator byItems = new ExpressionComparator(XPathBuilder.xpath("/order/item"));
        Exchange a1 = createExchangeWithBody("<order><item>A</item><item>1</item></order>");
        Exchange a2 = createExchangeWithBody("<order><item>A</item><item>2</item></order>");
        Exchange b1 = createExchangeWithBody("<order><item>B</item><item>1</item></order>");

        assertOrdered(byItems, a1, a2);
        assertOrdered(byItems, a2, b1);
    }

    @Test
    public void testNodeListsOfTextNodesAreComparedByTheirText() {
        // a list of text nodes converts to a String
        ExpressionComparator byText = new ExpressionComparator(XPathBuilder.xpath("/order/id/text()"));
        Exchange a1 = createExchangeWithBody("<order><id>A1</id></order>");
        Exchange a10 = createExchangeWithBody("<order><id>A10</id></order>");

        assertOrdered(byText, a1, a10);
    }

    @Test
    public void testElementAndAttributeAreComparedByTheirText() {
        ExpressionComparator byIdOfAnyKind = new ExpressionComparator(XPathBuilder.xpath("/order/@id | /order/id"));
        Exchange attribute = createExchangeWithBody("<order id=\"A1\"/>");
        Exchange element = createExchangeWithBody("<order><id>A10</id></order>");

        assertOrdered(byIdOfAnyKind, attribute, element);
    }

    @Test
    public void testNodeListWithADocumentIsComparedByTheTextContentOfItsRootElement() {
        // the XPath expression / gives a list that holds the document
        ExpressionComparator byDocument = new ExpressionComparator(XPathBuilder.xpath("/"));
        Exchange a1 = createExchangeWithBody("<order>A1</order>");
        Exchange a10 = createExchangeWithBody("<order>A10</order>");

        assertOrdered(byDocument, a1, a10);
    }

    @Test
    public void testDomDocumentsAreComparedByTheirTextContent() {
        Document a1 = context.getTypeConverter().convertTo(Document.class, "<order>A1</order>");
        Document a10 = context.getTypeConverter().convertTo(Document.class, "<order>A10</order>");
        // the third rule is for a NodeList, and a DOM node from the parser of the JDK is one
        assumeTrue(a1 instanceof NodeList, "This DOM node is no NodeList");

        assertOrdered(byBody, createExchangeWithBody(a1), createExchangeWithBody(a10));
    }

    @Test
    public void testDomElementsAreComparedByTheirTextContent() {
        Element a1 = context.getTypeConverter().convertTo(Document.class, "<order>A1</order>").getDocumentElement();
        Element a10 = context.getTypeConverter().convertTo(Document.class, "<order>A10</order>").getDocumentElement();
        assumeTrue(a1 instanceof NodeList, "This DOM node is no NodeList");

        assertOrdered(byBody, createExchangeWithBody(a1), createExchangeWithBody(a10));
    }

    @Test
    public void testDomDocumentWithoutRootElementComesFirst() throws Exception {
        Document empty = new XMLConverterHelper().createDocument();
        Document a = context.getTypeConverter().convertTo(Document.class, "<order>A</order>");
        assumeTrue(empty instanceof NodeList, "This DOM node is no NodeList");

        assertOrdered(byBody, createExchangeWithBody(empty), createExchangeWithBody(a));
    }

    @Test
    public void testEmptyNodeListsAreEqual() {
        // the expression selects nothing in these two messages
        Exchange one = createExchangeWithBody("<order/>");
        Exchange two = createExchangeWithBody("<order/>");

        assertEquals(0, byOrderId.compare(one, two));
    }

    @Test
    public void testNodeListsWithWholeNumbersAreComparedByTheirLongValues() {
        Exchange nine = createExchangeWithBody("<order id=\"9\"/>");
        Exchange ten = createExchangeWithBody("<order id=\"10\"/>");

        assertOrdered(byOrderId, nine, ten);
    }

    @Test
    public void testNodeListsOfElementsWithWholeNumbersAreComparedByTheirLongValues() {
        Exchange nine = createExchangeWithBody("<order><id>9</id></order>");
        Exchange ten = createExchangeWithBody("<order><id>10</id></order>");

        assertOrdered(byIdElement, nine, ten);
    }

    @Test
    public void testStringsWithWholeNumbersAreComparedByTheirLongValues() {
        Exchange nine = createExchangeWithBody("9");
        Exchange ten = createExchangeWithBody("10");

        assertOrdered(byBody, nine, ten);
    }

    @Test
    public void testNumbersAreComparedWithTheirDecimals() {
        // each pair converts to the Long value 1
        assertOrdered(byBody, createExchangeWithBody(1.2), createExchangeWithBody(1.9));
        assertOrdered(byBody, createExchangeWithBody(1.2f), createExchangeWithBody(1.9f));
        assertOrdered(byBody, createExchangeWithBody(new BigDecimal("1.2")), createExchangeWithBody(new BigDecimal("1.9")));
    }

    @Test
    public void testNumbersOfDifferentTypesAreComparedWithTheirDecimals() {
        // each pair converts to the Long value 2
        assertOrdered(byBody, createExchangeWithBody(2), createExchangeWithBody(2.5));
        assertOrdered(byBody, createExchangeWithBody(2L), createExchangeWithBody(2.5f));
        assertOrdered(byBody, createExchangeWithBody(new BigDecimal("2.25")), createExchangeWithBody(2.5));
    }

    @Test
    public void testNumbersWithTheSameValueAreEqual() {
        Exchange two = createExchangeWithBody(2);
        Exchange twoAsDouble = createExchangeWithBody(2.0);
        Exchange scaleOne = createExchangeWithBody(new BigDecimal("2.5"));
        Exchange scaleTwo = createExchangeWithBody(new BigDecimal("2.50"));

        // the types of the two numbers differ, or their scale
        assertEquals(0, byBody.compare(two, twoAsDouble));
        assertEquals(0, byBody.compare(twoAsDouble, two));
        assertEquals(0, byBody.compare(scaleOne, scaleTwo));
        assertEquals(0, byBody.compare(scaleTwo, scaleOne));
    }

    @Test
    public void testWholeNumbersAreComparedByTheirValues() {
        assertOrdered(byBody, createExchangeWithBody(9), createExchangeWithBody(10));
        assertOrdered(byBody, createExchangeWithBody(9L), createExchangeWithBody(10));
    }

    @Test
    public void testStringsWithDecimalsAreComparedAsText() {
        // a String is no Number, and these two do not convert to a Long
        assertOrdered(byBody, createExchangeWithBody("10.5"), createExchangeWithBody("9.5"));
    }

    @Test
    public void testANumberAndAStringWithAWholeNumberAreComparedAsNumbers() {
        // as texts, 10 would come before 9
        assertOrdered(byBody, createExchangeWithBody(9), createExchangeWithBody("10"));
        assertOrdered(byBody, createExchangeWithBody("9"), createExchangeWithBody(10));
    }

    @Test
    public void testStringsAreComparedByTheirNaturalOrder() {
        Exchange a = createExchangeWithBody("A");
        Exchange b = createExchangeWithBody("B");

        assertOrdered(byBody, a, b);
    }

    @Test
    public void testStreamsAreNotRead() throws Exception {
        InputStream a = new ByteArrayInputStream("A".getBytes(StandardCharsets.UTF_8));
        InputStream b = new ByteArrayInputStream("B".getBytes(StandardCharsets.UTF_8));

        byBody.compare(createExchangeWithBody(a), createExchangeWithBody(b));

        assertEquals('A', (char) a.read());
        assertEquals('B', (char) b.read());
    }

    @Test
    public void testReadersAreNotRead() throws Exception {
        Reader a = new StringReader("A");
        Reader b = new StringReader("B");

        byBody.compare(createExchangeWithBody(a), createExchangeWithBody(b));

        assertEquals('A', (char) a.read());
        assertEquals('B', (char) b.read());
    }

    private static void assertOrdered(ExpressionComparator comparator, Exchange first, Exchange second) {
        assertEquals(-1, Integer.signum(comparator.compare(first, second)), "The first value should come first");
        assertEquals(1, Integer.signum(comparator.compare(second, first)), "The second value should come last");
    }
}
