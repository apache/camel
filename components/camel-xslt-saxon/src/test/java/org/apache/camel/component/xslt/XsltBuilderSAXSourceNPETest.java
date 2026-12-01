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

import javax.xml.transform.sax.SAXSource;

import org.xml.sax.InputSource;
import org.xml.sax.helpers.DefaultHandler;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-27908: two regressions in the xslt component:
 * <ol>
 * <li>{@code XsltBuilder.tryAddEntityResolver()} must not NPE when a {@link SAXSource} has no XMLReader.
 * {@link SAXSource#SAXSource(InputSource)} leaves the reader null; the transformer creates its own reader internally.
 * When {@code secureProcessing=false} the source is not wrapped with a restricted reader, so the null reader reaches
 * {@code tryAddEntityResolver()} and caused a NPE before this fix.</li>
 * <li>{@code XsltEndpoint.xpathTotalOpLimit} Java field default is {@code 0} (sentinel meaning "use component-level or
 * JDK default"), but the {@code @UriParam} annotation incorrectly declared {@code defaultValue="10000"}, making tools
 * and documentation show a wrong default.</li>
 * </ol>
 */
class XsltBuilderSAXSourceNPETest extends CamelTestSupport {

    private static final String XML = "<mail><subject>Hey</subject><body>Hello world!</body></mail>";

    /**
     * Sending a SAXSource built from an InputSource only (no XMLReader attached) with an entityResolver and
     * {@code secureProcessing=false} must NOT throw a NullPointerException. With secure processing disabled the source
     * is not wrapped with a restricted reader, so the null XMLReader reaches {@code tryAddEntityResolver()} — this was
     * the CAMEL-27908 NPE trigger.
     */
    @Test
    void testSAXSourceWithoutXMLReaderDoesNotNPEWhenEntityResolverSet() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        // SAXSource(InputSource) leaves getXMLReader() == null — this is the CAMEL-27908 trigger
        SAXSource saxSource = new SAXSource(new InputSource(new ByteArrayInputStream(XML.getBytes())));
        template.sendBody("direct:start", saxSource);

        MockEndpoint.assertIsSatisfied(context);

        String result = mock.getReceivedExchanges().get(0).getIn().getBody(String.class);
        assertNotNull(result, "Transformation must produce output even when SAXSource has no XMLReader");
        assertTrue(result.contains("transformed"),
                "Transformation must produce the expected XML output");
    }

    /**
     * The Java field {@code xpathTotalOpLimit} must default to {@code 0} so that the component-level value is consulted
     * when the endpoint does not set its own limit. The @UriParam annotation previously mis-declared
     * {@code defaultValue="10000"}.
     */
    @Test
    void testXpathTotalOpLimitJavaFieldDefaultIsZero() throws Exception {
        XsltEndpoint endpoint = context.getEndpoint(
                "xslt-saxon:org/apache/camel/component/xslt/transform.xsl", XsltEndpoint.class);
        assertEquals(0, endpoint.getXpathTotalOpLimit(),
                "xpathTotalOpLimit must default to 0 (sentinel) so the component-level value is consulted");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // secureProcessing=false: the SAXSource is NOT wrapped with a restricted reader, so a
                // reader-less SAXSource reaches tryAddEntityResolver() with getXMLReader() == null.
                // entityResolver=#resolver exercises the tryAddEntityResolver code path.
                from("direct:start")
                        .to("xslt-saxon:org/apache/camel/component/xslt/transform.xsl"
                            + "?secureProcessing=false&entityResolver=#resolver")
                        .to("mock:result");
            }
        };
    }

    @Override
    protected void bindToRegistry(Registry registry) {
        // DefaultHandler implements EntityResolver — acts as a no-op resolver, enough for this test
        registry.bind("resolver", new DefaultHandler());
    }
}
