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

import java.util.Comparator;

import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.TypeConverter;

/**
 * An implementation of {@link Comparator} that takes an {@link Expression} which is evaluated on each exchange to be
 * compared
 * <p>
 * The two values are compared by the first of these rules that applies:
 * <ul>
 * <li>with {@link ObjectHelper#typeCoerceCompare(TypeConverter, Object, Object)}, when both are a {@link Number}</li>
 * <li>by their {@link Long} values, when both convert to a {@link Long}</li>
 * <li>as text, when both are a {@link NodeList} and both have a text</li>
 * <li>with {@link ObjectHelper#compare(Object, Object)}</li>
 * </ul>
 * By the first rule, two numbers are compared with their decimals, so 1.2 comes before 1.9. By their {@link Long}
 * values, these two would be equal.
 * <p>
 * The default result type of an XPath expression is {@link NodeList}. A DOM node can be a {@link NodeList} too, for
 * example one from the DOM parser of the JDK. So the third rule can apply to two such nodes too, for example to two
 * message bodies that are DOM documents.
 * <p>
 * The text of a list of elements is the joined text content of the elements, so it has neither their tags nor their
 * attributes. The same holds for an element that is a {@link NodeList} itself, and a document counts as its root
 * element. For every other {@link NodeList}, the text is its conversion to a {@link String}.
 */
public class ExpressionComparator implements Comparator<Exchange> {
    private final Expression expression;

    public ExpressionComparator(Expression expression) {
        this.expression = expression;
    }

    @Override
    public int compare(Exchange e1, Exchange e2) {
        Object o1 = expression.evaluate(e1, Object.class);
        Object o2 = expression.evaluate(e2, Object.class);

        TypeConverter converter = e1.getContext().getTypeConverter();

        // compare two numbers with their decimals, as their Long values have none
        if (o1 instanceof Number && o2 instanceof Number) {
            return ObjectHelper.typeCoerceCompare(converter, o1, o2);
        }

        // if they are numeric then use numeric comparison instead of text
        Long l1 = converter.tryConvertTo(Long.class, e1, o1);
        Long l2 = converter.tryConvertTo(Long.class, e2, o2);
        if (l1 != null && l2 != null) {
            return l1.compareTo(l2);
        }

        // compare two NodeList values (the default result type of an xpath expression) as text when both have a
        // text, as ObjectHelper can end up comparing their hashCode
        if (o1 instanceof NodeList n1 && o2 instanceof NodeList n2) {
            String s1 = toText(converter, e1, n1);
            String s2 = toText(converter, e2, n2);
            if (s1 != null && s2 != null) {
                return s1.compareTo(s2);
            }
        }

        return ObjectHelper.compare(o1, o2);
    }

    private static String toText(TypeConverter converter, Exchange exchange, NodeList nodes) {
        // an element or a list of elements gives its text content, so a text without tags, and a document that of
        // its root element. Every other NodeList converts to a String
        String text = textContentOfElements(nodes);
        return text != null ? text : converter.tryConvertTo(String.class, exchange, nodes);
    }

    /**
     * The text content of the elements, or null when there is another node. A document counts as its root element.
     */
    private static String textContentOfElements(NodeList nodes) {
        if (nodes instanceof Node node) {
            // a DOM node can be a NodeList too, and its items are not the node, so read the node itself
            return textContentOfElement(node);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < nodes.getLength(); i++) {
            String text = textContentOfElement(nodes.item(i));
            if (text == null) {
                return null;
            }
            sb.append(text);
        }
        return sb.toString();
    }

    private static String textContentOfElement(Node node) {
        Node element = node;
        // look at the type of the node, as a class of a DOM implementation can stand for several kinds of nodes
        if (node instanceof Document document && node.getNodeType() == Node.DOCUMENT_NODE) {
            // a Document has no text content of its own, so read its root element
            element = document.getDocumentElement();
        }
        if (element == null || element.getNodeType() != Node.ELEMENT_NODE) {
            return null;
        }
        return element.getTextContent();
    }
}
