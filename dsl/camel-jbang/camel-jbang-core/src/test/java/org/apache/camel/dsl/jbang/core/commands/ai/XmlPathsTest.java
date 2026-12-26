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

import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28604: an XPath that finds nothing in a sample XML document says what the document has there, and how to read
 * elements that are in a namespace.
 */
class XmlPathsTest {

    private static final String ORDER = "<order id=\"7\"><customer><id>c-1</id><name>Donald</name></customer>"
                                        + "<item><sku>MUG</sku></item><item><sku>CAP</sku></item><empty/></order>";
    private static final String DEFAULT_NS = "<order xmlns=\"urn:acme:order\"><id>7</id></order>";
    private static final String SOAP = "<soap:Envelope xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\">"
                                       + "<soap:Body><o:order xmlns:o=\"urn:acme:order\"><o:id>7</o:id></o:order>"
                                       + "</soap:Body></soap:Envelope>";

    @Test
    void aMissingElementNamesTheChildrenAndWhereElseItIs() {
        assertThat(XmlPaths.missing("/order/client", ORDER, null, null))
                .isEqualTo("the element /order has no child element client; its child elements are customer, item (2),"
                           + " empty, and its attributes are @id; no element client is anywhere in the document");
        assertThat(XmlPaths.missing("/order/name", ORDER, null, null))
                .endsWith("an element name is at /order/customer/name");
        assertThat(XmlPaths.missing("/order/customer/nme", ORDER, null, null))
                .endsWith("did you mean name?; no element nme is anywhere in the document");
        assertThat(XmlPaths.missing("/orders/id", ORDER, null, null))
                .startsWith("the document has no element orders at the top: its root element is order");
        assertThat(XmlPaths.missing("/order/id/text()", ORDER, null, null))
                .contains("id is an attribute: /order/@id", "an element id is at /order/customer/id");
    }

    @Test
    void aPositionPastTheLastAndAMissingAttribute() {
        assertThat(XmlPaths.missing("/order/item[3]/sku", ORDER, null, null))
                .isEqualTo("there are 2 elements item in /order, so it has no item[3]");
        assertThat(XmlPaths.missing("/order/@nope", ORDER, null, null))
                .isEqualTo("the element /order has no attribute nope; its attributes are @id");
        assertThat(XmlPaths.missing("/order/@customer", ORDER, null, null))
                .endsWith("customer is a child element: /order/customer");
        assertThat(XmlPaths.missing("/order/customer/text()", ORDER, null, null))
                .isEqualTo("the element /order/customer has no text of its own; its child elements are id, name");
    }

    @Test
    void anElementInANamespaceIsReadWithAPrefixAndTheNamespaceOption() {
        assertThat(XmlPaths.missing("/order/id", DEFAULT_NS, null, null))
                .isEqualTo("the elements of this path are in a namespace (ns=urn:acme:order), and a name without a"
                           + " prefix in an XPath is in no namespace, so it finds nothing; /ns:order/ns:id with options"
                           + " {\"namespace\": {\"ns\": \"urn:acme:order\"}} reads it, as a route does with the"
                           + " namespace option of the xpath: namespace: [{key: ns, value: urn:acme:order}]; or"
                           + " /*[local-name()='order']/*[local-name()='id'], which needs no namespaces");
        // the prefixes of the document, one for each namespace
        assertThat(XmlPaths.missing("/Envelope/Body/order/id/text()", SOAP, null, null))
                .contains("(soap=http://schemas.xmlsoap.org/soap/envelope/, o=urn:acme:order)",
                        "/soap:Envelope/soap:Body/o:order/o:id/text() with options {\"namespace\": {\"soap\":"
                                                                                                + " \"http://schemas.xmlsoap.org/soap/envelope/\", \"o\": \"urn:acme:order\"}}",
                        "namespace: [{key: soap, value: http://schemas.xmlsoap.org/soap/envelope/}, {key: o, value:"
                                                                                                                                                                                 + " urn:acme:order}]");
        // a prefix that is not bound: the prefixes of the XPath are kept
        assertThat(XmlPaths.missing("/a:order/a:id", DEFAULT_NS, "Prefix must resolve to a namespace: a", null))
                .isEqualTo("its prefixes are not bound; the elements of this path are in the namespace a=urn:acme:order;"
                           + " /a:order/a:id with options {\"namespace\": {\"a\": \"urn:acme:order\"}} reads it, as a"
                           + " route does with the namespace option of the xpath: namespace: [{key: a, value:"
                           + " urn:acme:order}]; or /*[local-name()='order']/*[local-name()='id'], which needs no"
                           + " namespaces");
        // a missing element under elements in a namespace is named in the form that reads it here
        assertThat(XmlPaths.missing("/Envelope/Body/order/total", SOAP, null, null))
                .startsWith("the element /*[local-name()='Envelope']/*[local-name()='Body']/*[local-name()='order'] has"
                            + " no child element total; its child elements are id");
    }

    @Test
    void aPrefixBoundToAnotherNamespaceIsNamed() {
        assertThat(XmlPaths.missing("/o:order/o:id", DEFAULT_NS, null, Map.of("o", "urn:acme:orders")))
                .isEqualTo("the prefix o is bound to urn:acme:orders, but the element /*[local-name()='order'] is in the"
                           + " namespace urn:acme:order");
        assertThat(XmlPaths.missing("/o:order", ORDER, null, Map.of("o", "urn:acme:order")))
                .isEqualTo("the prefix o is bound to urn:acme:order, but the element /order is in no namespace, so its"
                           + " step has no prefix: order");
        // bound right: the path finds it, no note
        assertThat(XmlPaths.missing("/o:order/o:id", DEFAULT_NS, null, Map.of("o", "urn:acme:order"))).isNull();
    }

    @Test
    void aPathThatFindsSomethingOrIsNoLocationPathGivesNoNote() {
        assertThat(XmlPaths.missing("/order/customer/id", ORDER, null, null)).isNull();
        assertThat(XmlPaths.missing("/order/empty/text()", ORDER, null, null)).isNull();
        assertThat(XmlPaths.missing("/*[local-name()='order']/*[local-name()='id']", DEFAULT_NS, null, null)).isNull();
        // // after the start (a leading // is followed, CAMEL-28804)
        assertThat(XmlPaths.missing("/order//nope", ORDER, null, null)).isNull();
        assertThat(XmlPaths.missing("/order/item[sku='X']", ORDER, null, null)).isNull();
        assertThat(XmlPaths.missing("count(/order/nope)", ORDER, null, null)).isNull();
        assertThat(XmlPaths.missing("/order/nope = 'x'", ORDER, null, null)).isNull();
        assertThat(XmlPaths.missing("/order/nope", "not xml", null, null)).isNull();
        assertThat(XmlPaths.missing("/order/nope",
                "<!DOCTYPE order [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><order>&x;</order>",
                null, null)).isNull();
    }

    /**
     * CAMEL-28804, q4s night (Dec 2026), transform-order-mapping step 3: //s:item/available, with s bound to the
     * default namespace of the body, found nothing and gave no note, because the path starts with //. The prefix is on
     * item only: every step of the path needs it.
     */
    @Test
    void aPathThatStartsWithTwoSlashesIsFollowed() {
        String stock = "<stock xmlns=\"urn:acme:stock\" date=\"2026-12-19\"><item sku=\"CAMEL-MUG\">"
                       + "<available>42</available></item><item sku=\"CAMEL-CAP\"><available>0</available></item></stock>";
        Map<String, String> s = Map.of("s", "urn:acme:stock");
        String note = "the step available has no prefix, but its element is in a namespace (s=urn:acme:stock) as well,"
                      + " and a name without a prefix in an XPath is in no namespace, so it finds nothing: every step"
                      + " of the path needs a prefix; //s:item/s:available with options {\"namespace\": {\"s\":"
                      + " \"urn:acme:stock\"}} reads it, as a route does with the namespace option of the xpath:"
                      + " namespace: [{key: s, value: urn:acme:stock}]; or"
                      + " //*[local-name()='item']/*[local-name()='available'], which needs no namespaces";
        assertThat(XmlPaths.missing("//s:item/available", stock, null, s)).isEqualTo(note);
        // in string() or normalize-space(), which give empty text when the path finds nothing
        assertThat(XmlPaths.missing("string(//s:item/available)", stock, null, s)).isEqualTo(note);
        assertThat(XmlPaths.missing("normalize-space(//s:item/available/text())", stock, null, s))
                .contains("//s:item/s:available/text() with options");
        // no prefix at all
        assertThat(XmlPaths.missing("//item/available", stock, null, null))
                .startsWith("the elements of this path are in a namespace (ns=urn:acme:stock)")
                .contains("//ns:item/ns:available with options");
        // a path that finds it gives no note
        assertThat(XmlPaths.missing("//s:item/s:available", stock, null, s)).isNull();
    }

    @Test
    void aPathThatStartsWithTwoSlashesNamesWhatIsMissing() {
        assertThat(XmlPaths.missing("//item/price", ORDER, null, null))
                .startsWith("the element //item has no child element price; its child elements are sku");
        assertThat(XmlPaths.missing("//customer/nme", ORDER, null, null))
                .startsWith("the element //customer has no child element nme")
                .contains("did you mean name?");
        assertThat(XmlPaths.missing("//client", ORDER, null, null))
                .isEqualTo("no element client is anywhere in the document");
        assertThat(XmlPaths.missing("//nme", ORDER, null, null))
                .isEqualTo("no element nme is anywhere in the document; did you mean name?");
        assertThat(XmlPaths.missing("//item[3]", ORDER, null, null))
                .isEqualTo("no element has 3 child elements item, so //item[3] finds nothing");
        assertThat(XmlPaths.missing("//item[2]/sku", ORDER, null, null)).isNull();
        assertThat(XmlPaths.missing("//item/@nope", ORDER, null, null))
                .isEqualTo("the element //item has no attribute nope; it has no attributes");
    }

    /**
     * CAMEL-28886: a relative path starts at the document, not at its root element. In a split each part is a document
     * of its own with the node as its root element, so @sku finds nothing there.
     */
    @Test
    void aRelativePathStartsAtTheDocument() {
        String item = "<item xmlns=\"urn:acme:stock\" sku=\"CAMEL-MUG\"><available>42</available></item>";
        Map<String, String> ns = Map.of("s", "urn:acme:stock");
        assertThat(XmlPaths.missing("@sku", item, null, ns))
                .isEqualTo("a relative path starts at the document, not at the root element item: /*/@sku reads it"
                           + " (the same in a split, where each part is its own document)");
        assertThat(XmlPaths.missing("./@sku", item, null, ns)).startsWith("a relative path starts at the document")
                .contains(": /*/@sku reads it");
        assertThat(XmlPaths.missing("string(@sku)", item, null, ns)).contains(": string(/*/@sku) reads it");
        assertThat(XmlPaths.missing("s:available/text()", item, null, ns))
                .contains("root element item: /*/s:available/text() reads it");
        // a step without a prefix: from the root element it still misses the namespace
        assertThat(XmlPaths.missing("available", item, null, ns))
                .startsWith("a relative path starts at the document, not at the root element item: /*/available starts"
                            + " at the root element (the same in a split, where each part is its own document); the"
                            + " elements of this path are in a namespace (s=urn:acme:stock)")
                .contains("; /*/s:available with options {\"namespace\": {\"s\": \"urn:acme:stock\"}} reads it",
                        "; or /*/*[local-name()='available'], which needs no namespaces");

        // what the root element does not have, and a relative path that starts with the root element, as before
        assertThat(XmlPaths.missing("@nope", item, null, ns)).isNull();
        assertThat(XmlPaths.missing("s:nope", item, null, ns)).startsWith("the document has no element nope at the top");
        assertThat(XmlPaths.missing("order/client", ORDER, null, null))
                .startsWith("the element /order has no child element client");
        assertThat(XmlPaths.missing("order/@id", ORDER, null, null)).isNull();
    }

    /** CAMEL-28886: the prefix that the evaluation binds to the namespace, rather than a new one. */
    @Test
    void theNamespaceNoteUsesTheBoundPrefix() {
        assertThat(XmlPaths.missing("/order/id", DEFAULT_NS, null, Map.of("o", "urn:acme:order")))
                .contains("(o=urn:acme:order)", "; /o:order/o:id with options {\"namespace\": {\"o\": \"urn:acme:order\"}}")
                .doesNotContain("ns:");
    }

    /** CAMEL-28886: concat gives the rest of its text when a relative path in it is empty: "Stock : ". */
    @Test
    void aRelativePathInConcat() {
        String item = "<item xmlns=\"urn:acme:stock\" sku=\"CAMEL-MUG\"><available>42</available></item>";
        Map<String, String> ns = Map.of("s", "urn:acme:stock");
        assertThat(XmlPaths.relativeInConcat("concat('Stock ', @sku, ': ', s:available)", item, ns))
                .isEqualTo("the relative paths @sku, s:available in concat(...) start at the document, not at the root"
                           + " element item, and give empty text: concat('Stock ', /*/@sku, ': ', /*/s:available) reads"
                           + " them (the same in a split, where each part is its own document)");
        assertThat(XmlPaths.relativeInConcat("concat('Stock ', /*/@sku, ': ', string(s:available))", item, ns))
                .contains("the relative path string(s:available) in concat(...) starts at the document",
                        "concat('Stock ', /*/@sku, ': ', string(/*/s:available)) reads it");
        // a literal with a comma or a path in it is not a path
        assertThat(XmlPaths.relativeInConcat("concat('a, @sku', /*/@sku)", item, ns)).isNull();
        assertThat(XmlPaths.relativeInConcat("concat(/*/@sku, '-', /s:item/s:available)", item, ns)).isNull();
        assertThat(XmlPaths.relativeInConcat("/*/@sku", item, ns)).isNull();
        assertThat(XmlPaths.relativeInConcat("concat(@sku, 'a') = concat(@sku, 'b')", item, ns)).isNull();
    }
}
