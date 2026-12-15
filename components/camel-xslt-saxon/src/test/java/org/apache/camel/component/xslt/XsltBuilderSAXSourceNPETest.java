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

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;

import javax.xml.transform.sax.SAXSource;

import org.xml.sax.EntityResolver;
import org.xml.sax.InputSource;
import org.xml.sax.helpers.DefaultHandler;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-27908: two regressions in the xslt component:
 * <ol>
 * <li>{@code XsltBuilder.tryAddEntityResolver()} must not NPE when a {@link SAXSource} has no XMLReader.
 * {@link SAXSource#SAXSource(InputSource)} leaves the reader null; the transformer creates its own reader internally.
 * When {@code secureProcessing=false} the source is not wrapped with a restricted reader, so the null reader reaches
 * {@code tryAddEntityResolver()} and caused a NPE before this fix. The fix creates a securely-configured
 * {@link org.xml.sax.XMLReader} and attaches it to the {@link SAXSource} so that the entity resolver is registered on
 * the reader rather than silently ignored when the source has no reader.</li>
 * <li>{@code XsltEndpoint.xpathTotalOpLimit} Java field default is {@code 0} (sentinel meaning "use component-level or
 * JDK default"), but the {@code @UriParam} annotation incorrectly declared {@code defaultValue="10000"}, making tools
 * and documentation show a wrong default.</li>
 * </ol>
 */
class XsltBuilderSAXSourceNPETest extends CamelTestSupport {

    private static final String XML = "<mail><subject>Hey</subject><body>Hello world!</body></mail>";

    /**
     * XML with an external entity whose content is supplied by the entity resolver. If the resolver is applied
     * correctly the entity content appears in the XSLT output.
     */
    private static final String XML_WITH_ENTITY
            = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
              + "<!DOCTYPE root [<!ENTITY ext SYSTEM \"urn:test:entity\">]>"
              + "<root>&ext;</root>";

    /**
     * XML with a file: entity whose content the entity resolver returns null for. ACCESS_EXTERNAL_DTD="" on the reader
     * must block the file: fetch when the resolver declines to handle it.
     */
    private static final String XML_WITH_FILE_ENTITY
            = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
              + "<!DOCTYPE root [<!ENTITY ext SYSTEM \"file:///etc/passwd\">]>"
              + "<root>&ext;</root>";

    /** Sentinel value returned by the entity resolver — must appear in the XSLT output. */
    private static final String RESOLVER_CONTENT = "resolver-was-applied";

    /**
     * Sending a SAXSource built from an InputSource only (no XMLReader attached) with an entityResolver and
     * {@code secureProcessing=false} must NOT throw a NullPointerException. With secure processing disabled the source
     * is not wrapped with a restricted reader, so the null XMLReader reaches {@code tryAddEntityResolver()} — this was
     * the CAMEL-27908 NPE trigger. The fix creates a secure XMLReader and attaches it to the source, then registers the
     * entity resolver on that reader so it is honoured rather than silently skipped.
     */
    @Test
    void testSAXSourceWithoutXMLReaderDoesNotNPEWhenEntityResolverSet() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        // SAXSource(InputSource) leaves getXMLReader() == null — this is the CAMEL-27908 trigger
        SAXSource saxSource = new SAXSource(new InputSource(new ByteArrayInputStream(XML.getBytes(StandardCharsets.UTF_8))));
        template.sendBody("direct:start", saxSource);

        MockEndpoint.assertIsSatisfied(context);

        String result = mock.getReceivedExchanges().get(0).getIn().getBody(String.class);
        assertNotNull(result, "Transformation must produce output even when SAXSource has no XMLReader");
        assertTrue(result.contains("transformed"),
                "Transformation must produce the expected XML output");
    }

    /**
     * Proves the entity resolver is actually <em>applied</em>, not just "no NPE". An XML document with an external
     * entity reference is sent as a reader-less {@link SAXSource}. The entity resolver returns known content for the
     * entity; we verify that content appears in the XSLT output, confirming the resolver was wired to the XMLReader
     * that the fix creates.
     */
    @Test
    void testEntityResolverContentAppearsInOutput() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:resolverProof");
        mock.expectedMessageCount(1);

        SAXSource saxSource
                = new SAXSource(new InputSource(new ByteArrayInputStream(XML_WITH_ENTITY.getBytes(StandardCharsets.UTF_8))));
        template.sendBody("direct:resolverProof", saxSource);

        MockEndpoint.assertIsSatisfied(context);

        String result = mock.getReceivedExchanges().get(0).getIn().getBody(String.class);
        assertNotNull(result, "Transformation must produce output");
        assertTrue(result.contains(RESOLVER_CONTENT),
                "Entity resolver content must appear in XSLT output, proving the resolver was applied. Got: " + result);
    }

    /**
     * Negative test: when the entity resolver returns {@code null} for a {@code file:} entity, the
     * {@code ACCESS_EXTERNAL_DTD=""} restriction on the XMLReader must block the file: fetch. The transformation must
     * fail (CamelExecutionException) and the mock must receive zero messages, proving that entities the resolver
     * declines are not silently fetched from the filesystem.
     */
    @Test
    void testFileEntityBlockedWhenResolverReturnsNull() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:fileEntityProof");
        mock.expectedMessageCount(0);

        CamelExecutionException ex = assertThrows(CamelExecutionException.class,
                () -> {
                    SAXSource saxSource = new SAXSource(
                            new InputSource(new ByteArrayInputStream(XML_WITH_FILE_ENTITY.getBytes(StandardCharsets.UTF_8))));
                    template.sendBody("direct:fileEntityProof", saxSource);
                },
                "Expected CamelExecutionException when ACCESS_EXTERNAL_DTD blocks the file: fetch");
        // The JDK parser refuses the file: URL with an error mentioning accessExternalDTD
        Throwable cause = ex;
        while (cause != null) {
            if (cause.getMessage() != null && cause.getMessage().contains("accessExternalDTD")) {
                break;
            }
            cause = cause.getCause();
        }
        assertTrue(cause != null,
                "Exception chain must reference accessExternalDTD restriction, was: " + ex.getMessage());

        MockEndpoint.assertIsSatisfied(context);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // Disable stream caching so the SAXSource body reaches XsltBuilder unchanged;
                // otherwise Camel's stream-caching middleware converts it to SourceCache (StreamSource)
                // before tryAddEntityResolver() is called, bypassing the SAXSource code path.
                context.setStreamCaching(false);

                // secureProcessing=false: the SAXSource is NOT wrapped with a restricted reader, so a
                // reader-less SAXSource reaches tryAddEntityResolver() with getXMLReader() == null.
                // entityResolver=#resolver exercises the tryAddEntityResolver code path.
                from("direct:start")
                        .to("xslt-saxon:org/apache/camel/component/xslt/transform.xsl"
                            + "?secureProcessing=false&entityResolver=#resolver")
                        .to("mock:result");

                // Uses the identity copy stylesheet so entity content passes through to the output
                from("direct:resolverProof")
                        .to("xslt-saxon:xslt/common/copy.xsl"
                            + "?output=string&secureProcessing=false&entityResolver=#proofResolver")
                        .to("mock:resolverProof");

                // Negative test: file: entity with a resolver that returns null — blocked by ACCESS_EXTERNAL_DTD=""
                from("direct:fileEntityProof")
                        .to("xslt-saxon:xslt/common/copy.xsl"
                            + "?output=string&secureProcessing=false&entityResolver=#proofResolver")
                        .to("mock:fileEntityProof");
            }
        };
    }

    @Override
    protected void bindToRegistry(Registry registry) {
        // DefaultHandler implements EntityResolver — acts as a no-op resolver, enough for the NPE test
        registry.bind("resolver", new DefaultHandler());

        // Resolver that returns known content for the urn:test:entity system ID
        EntityResolver proofResolver = (publicId, systemId) -> {
            if ("urn:test:entity".equals(systemId)) {
                return new InputSource(new StringReader(RESOLVER_CONTENT));
            }
            return null;
        };
        registry.bind("proofResolver", proofResolver);
    }
}
