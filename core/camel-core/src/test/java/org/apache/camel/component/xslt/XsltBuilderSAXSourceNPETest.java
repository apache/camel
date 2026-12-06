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
import java.nio.charset.StandardCharsets;

import javax.xml.transform.sax.SAXSource;

import org.xml.sax.InputSource;
import org.xml.sax.helpers.DefaultHandler;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.Registry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-27908: {@code XsltBuilder.tryAddEntityResolver()} must not NPE when a {@link SAXSource} has no XMLReader.
 * {@link SAXSource#SAXSource(InputSource)} leaves the reader null. When the plain {@code xslt} component processes a
 * SAXSource body, no restricted-reader wrapping occurs (unlike {@code xslt-saxon} with {@code secureProcessing=true}),
 * so the null reader would reach {@code tryAddEntityResolver()} and cause a NPE when an {@code entityResolver} is
 * configured. The fix creates a securely-configured {@link org.xml.sax.XMLReader} and attaches it to the SAXSource so
 * that the entity resolver is registered on that reader rather than causing a crash.
 */
public class XsltBuilderSAXSourceNPETest extends ContextTestSupport {

    private static final String XML = "<mail><subject>Hey</subject><body>Hello world!</body></mail>";

    /**
     * Sending a SAXSource built from an InputSource only (no XMLReader attached) with an entityResolver must NOT throw
     * a NullPointerException. The plain {@code xslt} component does not wrap a reader-less SAXSource before
     * {@code tryAddEntityResolver()}, so this exercises the JDK XSLT path of the CAMEL-27908 fix.
     */
    @Test
    public void testSAXSourceWithoutXMLReaderDoesNotNPEWhenEntityResolverSet() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        // SAXSource(InputSource) leaves getXMLReader() == null — the CAMEL-27908 NPE trigger
        SAXSource saxSource = new SAXSource(new InputSource(new ByteArrayInputStream(XML.getBytes(StandardCharsets.UTF_8))));
        template.sendBody("direct:start", saxSource);

        MockEndpoint.assertIsSatisfied(context);

        String result = mock.getReceivedExchanges().get(0).getIn().getBody(String.class);
        assertNotNull(result, "Transformation must produce output even when SAXSource has no XMLReader");
        assertTrue(result.contains("transformed"),
                "Transformation must produce the expected XML output");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // entityResolver=#resolver exercises the tryAddEntityResolver code path with the plain xslt component
                from("direct:start")
                        .to("xslt:org/apache/camel/component/xslt/transform.xsl?entityResolver=#resolver")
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
