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

import java.io.InputStream;
import java.io.StringReader;

import javax.xml.parsers.SAXParserFactory;
import javax.xml.transform.TransformerException;
import javax.xml.transform.sax.SAXSource;

import org.xml.sax.InputSource;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.converter.IOConverter;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class XsltDTDTest extends ContextTestSupport {
    private static final String MESSAGE
            = "<!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///etc//user//test\">]><task><name>&xxe;</name></task>";

    @Test
    public void testSendingStringMessage() throws Exception {
        sendEntityMessage(MESSAGE);
    }

    @Test
    public void testSendingInputStreamMessage() throws Exception {
        InputStream is = IOConverter.toInputStream(MESSAGE, new DefaultExchange(context));
        sendEntityMessage(is);
    }

    @Test
    public void testSendingSAXSourceWithOwnXMLReader() throws Exception {
        MockEndpoint endpoint = getMockEndpoint("mock:result");
        endpoint.expectedMessageCount(1);

        // the way to transform a trusted document with a DOCTYPE: Camel uses the XMLReader of the SAXSource as it is
        SAXParserFactory factory = SAXParserFactory.newInstance();
        factory.setNamespaceAware(true);
        String xml = "<!DOCTYPE task [<!ENTITY ok \"internal\">]><task><name>&ok;</name></task>";
        template.sendBody("direct:start",
                new SAXSource(factory.newSAXParser().getXMLReader(), new InputSource(new StringReader(xml))));

        assertMockEndpointsSatisfied();

        String body = endpoint.getReceivedExchanges().get(0).getIn().getBody(String.class);
        assertTrue(body.contains("<transformed subject=\"internal\">"), body);
    }

    private void sendEntityMessage(Object message) throws Exception {
        MockEndpoint endpoint = getMockEndpoint("mock:result");
        endpoint.expectedMessageCount(0);

        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:start", message));

        // the body is parsed with the SAX parser of XmlConverter, which refuses the DOCTYPE
        assertInstanceOf(TransformerException.class, e.getCause());
        assertTrue(e.getCause().getMessage().contains("disallow-doctype-decl"), e.getCause().getMessage());

        assertMockEndpointsSatisfied();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {

                from("direct:start").to("xslt:org/apache/camel/component/xslt/transform_dtd.xsl").to("mock:result");
            }
        };
    }

}
