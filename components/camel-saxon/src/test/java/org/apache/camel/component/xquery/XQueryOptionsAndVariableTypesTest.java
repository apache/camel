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
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import javax.xml.namespace.QName;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.dom.DOMSource;

import net.sf.saxon.Configuration;
import net.sf.saxon.lib.ModuleURIResolver;
import net.sf.saxon.om.NamespaceUri;
import net.sf.saxon.query.StaticQueryContext;
import net.sf.saxon.s9api.XdmAtomicValue;
import net.sf.saxon.value.StringValue;
import org.apache.camel.Exchange;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Node;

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

        XQueryBuilder builder = new XQueryBuilder("<out><ex:foo>bar</ex:foo></out>");
        builder.setStaticQueryContext(supplied);
        builder.setNamespacePrefixes(Map.of("other", "http://other.example.com"));
        builder.init(context);

        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody("<in/>");
        builder.process(exchange);

        assertTrue(exchange.getMessage().getBody(String.class).contains("bar"));
        assertNotSame(supplied, builder.getStaticQueryContext());
        assertEquals("http://example.com/", builder.getStaticQueryContext().getBaseURI());
        assertEquals(NamespaceUri.NULL, supplied.getNamespaceResolver().getURIForPrefix("other", true));
    }

    @Test
    public void testEndpointModuleURIResolverWinsOverComponent() throws Exception {
        ModuleURIResolver componentResolver = (moduleURI, baseURI, locations) -> null;
        ModuleURIResolver endpointResolver = (moduleURI, baseURI, locations) -> null;
        context.getRegistry().bind("endpointResolver", endpointResolver);

        XQueryComponent component = context.getComponent("xquery", XQueryComponent.class);
        component.setModuleURIResolver(componentResolver);

        XQueryEndpoint endpoint = context.getEndpoint("xquery:simple1.xq?moduleURIResolver=#endpointResolver",
                XQueryEndpoint.class);
        assertSame(endpointResolver, endpoint.getModuleURIResolver());

        XQueryEndpoint defaultEndpoint = context.getEndpoint("xquery:simple2.xq", XQueryEndpoint.class);
        assertSame(componentResolver, defaultEndpoint.getModuleURIResolver());
    }

    @Test
    public void testModuleURIResolverWithNoLocationsReturnsNull() throws Exception {
        XQueryModuleURIResolver resolver = new XQueryModuleURIResolver(new XQueryComponent());
        assertNull(resolver.resolve("http://example.com/module", null, new String[0]));
        assertNull(resolver.resolve("http://example.com/module", null, null));
    }

    @Test
    public void testResultsFormatDOMSource() throws Exception {
        Object result = evaluate("<out>hi</out>", "<in/>", Map.of(),
                builder -> builder.setResultsFormat(ResultsFormat.DOMSource));
        DOMSource source = assertInstanceOf(DOMSource.class, result);
        assertEquals("hi", source.getNode().getTextContent());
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
        assertEquals("hi", assertInstanceOf(DOMSource.class, domSource).getNode().getTextContent());
    }

    @Test
    public void testNumericParametersAreTyped() throws Exception {
        assertEquals("42", evaluate("declare variable $in.header.count external; $in.header.count + 1", "<in/>",
                Map.of("count", 41)));
        assertEquals("42", evaluate("declare variable $in.header.count external; $in.header.count + 1", "<in/>",
                Map.of("count", (short) 41)));
        assertEquals("42", evaluate("declare variable $in.header.count external; $in.header.count + 1", "<in/>",
                Map.of("count", (byte) 41)));
        assertEquals("2.5", evaluate("declare variable $in.header.price external; $in.header.price + 1", "<in/>",
                Map.of("price", new BigDecimal("1.5"))));
    }

    @Test
    public void testJavaTimeParametersAreTyped() throws Exception {
        assertEquals("2026", evaluate("declare variable $in.header.date external; year-from-date($in.header.date)",
                "<in/>", Map.of("date", LocalDate.of(2026, 12, 28))));
        assertEquals("2026",
                evaluate("declare variable $in.header.instant external; year-from-dateTime($in.header.instant)",
                        "<in/>", Map.of("instant", Instant.parse("2026-12-28T09:00:00Z"))));
        assertEquals("3",
                evaluate("declare variable $in.header.duration external; days-from-duration($in.header.duration)",
                        "<in/>", Map.of("duration", Duration.ofDays(3))));
        assertEquals("2", evaluate("declare variable $in.header.period external; years-from-duration($in.header.period)",
                "<in/>", Map.of("period", Period.ofYears(2))));
    }

    @Test
    public void testNodeCollectionAndSaxonParameters() throws Exception {
        Document document = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream("<item>hello</item>".getBytes(StandardCharsets.UTF_8)));
        Node node = document.getDocumentElement();
        assertEquals("hello", evaluate("declare variable $in.header.node external; string($in.header.node)", "<in/>",
                Map.of("node", node)));
        assertEquals("6", evaluate("declare variable $in.header.numbers external; sum($in.header.numbers)", "<in/>",
                Map.of("numbers", List.of(1, 2, 3))));
        assertEquals("2", evaluate("declare variable $in.header.names external; count($in.header.names)", "<in/>",
                Map.of("names", new String[] { "a", "b" })));
        assertEquals("HI", evaluate("declare variable $in.header.item external; upper-case($in.header.item)", "<in/>",
                Map.of("item", new StringValue("hi"))));
        assertEquals("43", evaluate("declare variable $in.header.xdm external; $in.header.xdm + 1", "<in/>",
                Map.of("xdm", new XdmAtomicValue(42L))));
    }

    @Test
    public void testOtherTypedParameters() throws Exception {
        assertEquals("foo", evaluate("declare variable $in.header.qname external; local-name-from-QName($in.header.qname)",
                "<in/>", Map.of("qname", new QName("http://example.com", "foo", "ex"))));
        assertEquals("http://example.com/", evaluate("declare variable $in.header.uri external; string($in.header.uri)",
                "<in/>", Map.of("uri", URI.create("http://example.com/"))));
        assertEquals("aGk=", evaluate("declare variable $in.header.bytes external; string($in.header.bytes)", "<in/>",
                Map.of("bytes", "hi".getBytes(StandardCharsets.UTF_8))));
        assertEquals("true", evaluate("declare variable $in.body external; empty($in.body)", null, Map.of()));
    }

    private Object evaluate(String query, Object body, Map<String, Object> headers) throws Exception {
        return evaluate(query, body, headers, builder -> {
        });
    }

    private Object evaluate(String query, Object body, Map<String, Object> headers, Consumer<XQueryBuilder> configurer)
            throws Exception {
        XQueryBuilder builder = new XQueryBuilder(query);
        configurer.accept(builder);
        builder.init(context);
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody(body);
        headers.forEach((name, value) -> exchange.getMessage().setHeader(name, value));
        builder.process(exchange);
        return exchange.getMessage().getBody();
    }
}
