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
import java.nio.charset.StandardCharsets;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.language.xpath.XPathBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ExpressionComparatorTest extends ContextTestSupport {

    private final ExpressionComparator byBody = new ExpressionComparator(body());
    // without a result type, the expression gives a NodeList
    private final ExpressionComparator byOrderId = new ExpressionComparator(XPathBuilder.xpath("/order/@id"));

    @Test
    public void testNodeListsAreComparedByTheirText() {
        Exchange a1 = createExchangeWithBody("<order id=\"A\"/>");
        Exchange a2 = createExchangeWithBody("<order id=\"A\"/>");
        Exchange b = createExchangeWithBody("<order id=\"B\"/>");

        assertTrue(byOrderId.compare(a1, b) < 0);
        assertTrue(byOrderId.compare(b, a1) > 0);
        assertEquals(0, byOrderId.compare(a1, a2));
    }

    @Test
    public void testNodeListsOfElementsAreComparedAsText() {
        ExpressionComparator byIdElement = new ExpressionComparator(XPathBuilder.xpath("/order/id"));
        Exchange a1 = createExchangeWithBody("<order><id>A</id></order>");
        Exchange a2 = createExchangeWithBody("<order><id>A</id></order>");
        Exchange b = createExchangeWithBody("<order><id>B</id></order>");

        assertTrue(byIdElement.compare(a1, b) < 0);
        assertTrue(byIdElement.compare(b, a1) > 0);
        assertEquals(0, byIdElement.compare(a1, a2));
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

        assertTrue(byOrderId.compare(nine, ten) < 0);
        assertTrue(byOrderId.compare(ten, nine) > 0);
    }

    @Test
    public void testStringsWithWholeNumbersAreComparedByTheirLongValues() {
        Exchange nine = createExchangeWithBody("9");
        Exchange ten = createExchangeWithBody("10");

        assertTrue(byBody.compare(nine, ten) < 0);
        assertTrue(byBody.compare(ten, nine) > 0);
    }

    @Test
    public void testStringsAreComparedByTheirNaturalOrder() {
        Exchange a = createExchangeWithBody("A");
        Exchange b = createExchangeWithBody("B");

        assertTrue(byBody.compare(a, b) < 0);
        assertTrue(byBody.compare(b, a) > 0);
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
}
