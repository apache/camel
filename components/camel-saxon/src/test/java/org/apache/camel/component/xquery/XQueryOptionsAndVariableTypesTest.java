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
package org.apache.camel.component.xquery;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import javax.xml.namespace.QName;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamSource;

import org.w3c.dom.Document;
import org.w3c.dom.Node;

import net.sf.saxon.Configuration;
import net.sf.saxon.lib.ModuleURIResolver;
import net.sf.saxon.om.NamespaceUri;
import net.sf.saxon.query.StaticQueryContext;
import net.sf.saxon.s9api.XdmAtomicValue;
import net.sf.saxon.value.StringValue;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class XQueryOptionsAndVariableTypesTest extends CamelTestSupport {

    @Test
    public void testStaticQueryContextIsHonouredAndNotMutated() throws Exception {
        Configuration configuration = new Configuration();
        StaticQueryContext supplied = configuration.newStaticQueryContext();
        supplied.declareNamespace("ex", NamespaceUri.of("http://example.com"));
        supplied.setBaseURI("http://example.com/");

        XQueryBuilder builder = XQueryBuilder.xquery("<out><ex:foo>bar</ex:foo></out>");
        builder.setStaticQueryContext(supplied);
        builder.setNamespaces(Map.of("other", "http://other.example.com"));
        builder.init(context);

        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody("<in/>");
        builder.process(exchange);

        assertTrue(exchange.getMessage().getBody(String.class).contains("bar"));
        assertNotSame(supplied, builder.getStaticQueryContext());
        assertEquals("http://example.com/", builder.getStaticQueryContext().getBaseURI());
        assertNull(supplied.getNamespaceForPrefix("other"));
    }

    @Test
    public void testEndpointModuleURIResolverWinsOverComponent() throws Exception {
        ModuleURIResolver componentResolver = (moduleURI, baseURI, locations) -> null;
        ModuleURIResolver endpointResolver = (moduleURI, baseURI, locations) -> null;
        context.getRegistry().bind("endpointResolver", endpointResolver);

        XQueryComponent component = context.getComponent("xquery", XQueryComponent.class);
        component.setModuleURIResolver(componentResolver);

        XQueryEndpoint endpoint = context.getEndpoint(
                "xquery:org/apache/camel/component/xquery/transform.xquery?moduleURIResolver=#endpointResolver",
                XQueryEndpoint.class);
        assertSame(endpointResolver, endpoint.getModuleURIResolver());

        XQueryEndpoint defaultEndpoint
                = context.getEndpoint("xquery:org/apache/camel/component/xquery/transform.xquery", XQueryEndpoint.class);
        assertSame(componentResolver, defaultEndpoint.getModuleURIResolver());
    }

    @Test
    public void testModuleURIResolverWithNoLocationsReturnsNull() throws Exception {
        XQueryModuleURIResolver resolver = new XQueryModuleURIResolver(new XQueryComponent());
        assertNull(resolver.resolve("http://example.com/module", null, new String[0]));
        assertNull(resolver.resolve("http://example.com/module", null, null));
    }

    @Test
    public void testResultFormatDOMSource() throws Exception {
        Object result = evaluate("<out>hi</out>", "<in/>", Map.of(),
                builder -> builder.setResultsFormat(ResultFormat.DOMSource));
        DOMSource source = assertInstanceOf(DOMSource.class, result);
        assertEquals("hi", source.getNode().getFirstChild().getTextContent());
    }

    @Test
    public void testResultTypeListDocumentAndDOMSource() throws Exception {
        Object list = evaluate("(1, 2, 3)", "<in/>", Map.of(), builder -> builder.setResultType(List.class));
        assertEquals(3, assertInstanceOf(List.class, list).size());

        Object document = evaluate("<out>hi</out>", "<in/>", Map.of(),
                builder -> builder.setResultType(Document.class));
        assertEquals("hi", assertInstanceOf(Document.class, document).getDocumentElement().getTextContent());

        Object domSource = evaluate("<out>hi</out>", "<in/>", Map.of(),
                builder -> builder.setResultType(DOMSource.class));
        assertEquals("hi", assertInstanceOf(DOMSource.class, domSource).getNode().getFirstChild().getTextContent());
    }

    @Test
    public void testNumericParametersAreTyped() throws Exception {
        assertEquals("42", evaluate("declare variable $in.headers.count external; $in.headers.count + 1", "<in/>",
                Map.of("count", 41)));
        assertEquals("42", evaluate("declare variable $in.headers.count external; $in.headers.count + 1", "<in/>",
                Map.of("count", (short) 41)));
        assertEquals("42", evaluate("declare variable $in.headers.count external; $in.headers.count + 1", "<in/>",
                Map.of("count", (byte) 41)));
        assertEquals("2.5", evaluate("declare variable $in.headers.price external; $in.headers.price + 1", "<in/>",
                Map.of("price", new BigDecimal("1.5"))));
    }

    @Test
    public void testResultTypeObjectReturnsList() throws Exception {
        Object result = evaluate("string(<out>hi</out>)", "<in/>", Map.of(), builder -> builder.setResultType(Object.class));
        assertEquals(List.of("hi"), result);
    }

    @Test
    public void testSourceBodyIsReadOnce() throws Exception {
        StreamSource body = new StreamSource(
                new ByteArrayInputStream("<in><v>42</v></in>".getBytes(StandardCharsets.UTF_8)));
        assertEquals("4242", evaluate(
                "declare variable $in.body external; concat(string($in.body/in/v), string(/in/v))", body, Map.of(),
                builder -> builder.setResultType(String.class)));
    }

    @Test
    public void testUndeclaredSourceHeaderIsNotConverted() throws Exception {
        StreamSource header = new StreamSource(new ByteArrayInputStream("<x>".getBytes(StandardCharsets.UTF_8)));
        assertEquals("2", evaluate("1 + 1", "<in/>", Map.of("bad", header), builder -> builder.setResultType(String.class)));
    }

    @Test
    public void testNamespacedExternalVariableDoesNotMatchSameLocalNameProperty() throws Exception {
        XQueryBuilder builder = XQueryBuilder.xquery(
                "declare namespace ex = \"http://example.com\"; declare variable $ex:count external; $ex:count + 1");
        builder.parameter("{http://example.com}count", 41);
        builder.setResultType(String.class);
        builder.init(context);
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody("<in/>");
        // a consumable exchange property with the same local name must not be converted for $ex:count,
        // as the variable is matched by its Clark name {http://example.com}count
        exchange.setProperty("count",
                new StreamSource(new ByteArrayInputStream("<x>".getBytes(StandardCharsets.UTF_8))));
        builder.process(exchange);
        assertEquals("42", exchange.getMessage().getBody());
    }

    @Test
    public void testNamespacedExternalVariableBoundByClarkName() throws Exception {
        // a consumable value bound by Clark name is recognised as the declared variable, so it is not filtered out
        assertEquals("hello", evaluate(
                "declare namespace ex = \"http://example.com\"; declare variable $ex:doc external; $ex:doc/doc/a",
                "<in/>", Map.of(), builder -> {
                    builder.parameter("{http://example.com}doc",
                            new StreamSource(
                                    new ByteArrayInputStream(
                                            "<doc><a>hello</a></doc>".getBytes(StandardCharsets.UTF_8))));
                    builder.setResultType(String.class);
                }));
    }

    @Test
    public void testNamespacedExternalVariableBoundByEQName() throws Exception {
        // the EQName form, Q{namespace}local, binds the same declared variable
        assertEquals("hello", evaluate(
                "declare namespace ex = \"http://example.com\"; declare variable $ex:doc external; $ex:doc/doc/a",
                "<in/>", Map.of(), builder -> {
                    builder.parameter("Q{http://example.com}doc",
                            new StreamSource(
                                    new ByteArrayInputStream(
                                            "<doc><a>hello</a></doc>".getBytes(StandardCharsets.UTF_8))));
                    builder.setResultType(String.class);
                }));
    }

    @Test
    public void testNestedConsumableHeaderIsNotConverted() throws Exception {
        assertEquals("2", evaluate("1 + 1", "<in/>", Map.of("bad",
                List.of(new StreamSource(new ByteArrayInputStream("<x>".getBytes(StandardCharsets.UTF_8)))))));
        assertEquals("2", evaluate("1 + 1", "<in/>", Map.of("bad",
                new Object[] { new StreamSource(new ByteArrayInputStream("<x>".getBytes(StandardCharsets.UTF_8))) })));
    }

    @Test
    public void testNodeCollectionAndSaxonParameters() throws Exception {
        Document document = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream("<item>hello</item>".getBytes(StandardCharsets.UTF_8)));
        Node node = document.getDocumentElement();
        assertEquals("hello", evaluate("declare variable $in.headers.node external; string($in.headers.node)", "<in/>",
                Map.of("node", node)));
        assertEquals("6", evaluate("declare variable $in.headers.numbers external; sum($in.headers.numbers)", "<in/>",
                Map.of("numbers", List.of(1, 2, 3))));
        assertEquals("2", evaluate("declare variable $in.headers.names external; count($in.headers.names)", "<in/>",
                Map.of("names", new String[] { "a", "b" })));
        assertEquals("HI", evaluate("declare variable $in.headers.item external; upper-case($in.headers.item)", "<in/>",
                Map.of("item", new StringValue("hi"))));
        assertEquals("43", evaluate("declare variable $in.headers.xdm external; $in.headers.xdm + 1", "<in/>",
                Map.of("xdm", new XdmAtomicValue(42L))));
    }

    @Test
    public void testOtherTypedParameters() throws Exception {
        assertEquals("foo", evaluate("declare variable $in.headers.qname external; local-name-from-QName($in.headers.qname)",
                "<in/>", Map.of("qname", new QName("http://example.com", "foo", "ex"))));
        assertEquals("http://example.com/", evaluate("declare variable $in.headers.uri external; string($in.headers.uri)",
                "<in/>", Map.of("uri", URI.create("http://example.com/"))));
        assertEquals("aGk=", evaluate("declare variable $in.headers.bytes external; string($in.headers.bytes)", "<in/>",
                Map.of("bytes", "hi".getBytes(StandardCharsets.UTF_8))));
        assertEquals("false", evaluate("declare variable $in.body external; empty($in.body)", "<in/>", Map.of()));
    }

    @Test
    public void testSuppliedStaticQueryContextModuleURIResolverThroughEndpoint() throws Exception {
        StaticQueryContext supplied = new StaticQueryContext(new Configuration());
        supplied.setModuleURIResolver((moduleURI, baseURI, locations) -> {
            StreamSource source = new StreamSource(
                    new StringReader(
                            "module namespace lib = \"http://example.com/lib\";"
                                     + " declare function lib:answer() as xs:string { 'from-supplied-resolver' };"));
            source.setSystemId("lib.xquery");
            return new StreamSource[] { source };
        });
        context.getRegistry().bind("suppliedContext", supplied);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:suppliedContext")
                        .to("xquery:org/apache/camel/component/xquery/import-module.xquery?staticQueryContext=#suppliedContext");
            }
        });
        String result = template.requestBody("direct:suppliedContext", "<in/>", String.class);
        assertTrue(result.contains("from-supplied-resolver"), result);
    }

    private Object evaluate(String query, Object body, Map<String, Object> headers) throws Exception {
        return evaluate(query, body, headers, builder -> builder.setResultType(String.class));
    }

    private Object evaluate(String query, Object body, Map<String, Object> headers, Consumer<XQueryBuilder> configurer)
            throws Exception {
        XQueryBuilder builder = XQueryBuilder.xquery(query);
        configurer.accept(builder);
        builder.init(context);
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody(body);
        headers.forEach((name, value) -> exchange.getMessage().setHeader(name, value));
        builder.process(exchange);
        return exchange.getMessage().getBody();
    }
}
