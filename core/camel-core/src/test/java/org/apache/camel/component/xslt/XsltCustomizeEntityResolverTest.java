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
package org.apache.camel.component.xslt;

import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import javax.xml.parsers.SAXParserFactory;
import javax.xml.transform.TransformerException;
import javax.xml.transform.sax.SAXSource;

import org.xml.sax.EntityResolver;
import org.xml.sax.InputSource;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.Registry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class XsltCustomizeEntityResolverTest extends ContextTestSupport {

    private static final String EXPECTED_XML_CONSTANT = "<A>1</A>";

    private final AtomicInteger nullResolverCalls = new AtomicInteger();

    @Test
    public void testXsltCustomURIResolverDirectInRouteUri() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:resultURIResolverDirect");
        mock.expectedMessageCount(1);

        mock.message(0).body().contains(EXPECTED_XML_CONSTANT);

        String body = Files.readString(Path.of("src/test/data/xml_with_entity.xml"));
        template.sendBody("direct:start", body);

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testDoctypeIsOnlyAcceptedWithTheEntityResolver() throws Exception {
        String body = Files.readString(Path.of("src/test/data/xml_with_entity.xml"));

        getMockEndpoint("mock:resultURIResolverDirect").expectedMessageCount(1);
        getMockEndpoint("mock:resultNoResolver").expectedMessageCount(0);

        template.sendBody("direct:start", body);
        // the reader goes back to the shared pool, and must refuse a DOCTYPE again for an endpoint without the option
        assertDoctypeRejected("direct:noResolver", body);

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testExternalEntityIsNotReadWhenDoctypeIsAccepted(@TempDir Path dir) throws Exception {
        Path secret = Files.writeString(dir.resolve("secret.txt"), "TOP-SECRET-CONTENT");
        MockEndpoint mock = getMockEndpoint("mock:resultNullResolver");
        mock.expectedMessageCount(1);

        // the resolver returns null, which tells a parser that reads external entities to read the file itself
        template.sendBody("direct:nullResolver",
                "<!DOCTYPE A [<!ENTITY ok \"internal\"><!ENTITY ext SYSTEM \"" + secret.toUri() + "\">]><A>&ok;&ext;</A>");

        assertMockEndpointsSatisfied();
        String body = mock.getReceivedExchanges().get(0).getIn().getBody(String.class);
        assertTrue(body.contains("<A>internal</A>"), body);
        assertFalse(body.contains("TOP-SECRET-CONTENT"), body);
        assertEquals(0, nullResolverCalls.get(), "The resolver is not called for a body that Camel parses");
    }

    @Test
    public void testReaderOfTheUserKeepsItsFeatures() throws Exception {
        getMockEndpoint("mock:resultURIResolverDirect").expectedMessageCount(0);

        SAXParserFactory factory = SAXParserFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        InputSource input = new InputSource(new StringReader("<!DOCTYPE A [<!ELEMENT A (#PCDATA)>]><A>1</A>"));

        assertDoctypeRejected("direct:userReader", new SAXSource(factory.newSAXParser().getXMLReader(), input));

        assertMockEndpointsSatisfied();
    }

    private void assertDoctypeRejected(String uri, Object body) {
        CamelExecutionException e = assertThrows(CamelExecutionException.class, () -> template.sendBody(uri, body));
        assertInstanceOf(TransformerException.class, e.getCause());
        assertTrue(e.getCause().getMessage().contains("disallow-doctype-decl"), e.getCause().getMessage());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .to("xslt:xslt/common/copy.xsl?output=string&entityResolver=#customEntityResolver")
                        .to("mock:resultURIResolverDirect");

                // stream caching would parse the SAXSource before the xslt step
                from("direct:userReader").noStreamCaching()
                        .to("xslt:xslt/common/copy.xsl?output=string&entityResolver=#customEntityResolver")
                        .to("mock:resultURIResolverDirect");

                from("direct:nullResolver")
                        .to("xslt:xslt/common/copy.xsl?output=string&entityResolver=#nullEntityResolver")
                        .to("mock:resultNullResolver");

                from("direct:noResolver")
                        .to("xslt:xslt/common/copy.xsl?output=string")
                        .to("mock:resultNoResolver");
            }
        };
    }

    private EntityResolver getCustomEntityResolver() {
        return (publicId, systemId) -> new InputSource(new StringReader("<!ELEMENT A (#PCDATA)>"));
    }

    @Override
    protected Registry createCamelRegistry() throws Exception {
        Registry registry = super.createCamelRegistry();
        EntityResolver customEntityResolver = getCustomEntityResolver();
        registry.bind("customEntityResolver", customEntityResolver);
        registry.bind("nullEntityResolver", (EntityResolver) (publicId, systemId) -> {
            nullResolverCalls.incrementAndGet();
            return null;
        });
        return registry;
    }
}
