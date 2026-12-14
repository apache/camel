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
package org.apache.camel.component.cxf.common.message;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.List;
import java.util.Map;

import javax.xml.stream.XMLStreamReader;
import javax.xml.transform.dom.DOMSource;

import org.apache.camel.Exchange;
import org.apache.camel.component.cxf.transport.header.CxfHeaderFilterStrategy;
import org.apache.camel.component.cxf.transport.message.CxfMessageHelper;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.IOHelper;
import org.apache.cxf.helpers.CastUtils;
import org.apache.cxf.io.CachedOutputStream;
import org.apache.cxf.message.Message;
import org.apache.cxf.staxutils.StaxUtils;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class CxfMessageHelperTest {
    private static final String REQUEST_STRING = "<testMethod xmlns=\"http://camel.apache.org/testService\"/>";
    private DefaultCamelContext context = new DefaultCamelContext();

    // setup the default context for testing
    @Test
    public void testGetCxfInMessage() throws Exception {
        HeaderFilterStrategy headerFilterStrategy = new CxfHeaderFilterStrategy();
        Exchange exchange = new DefaultExchange(context);
        // String
        exchange.getIn().setBody("hello world");
        Message message = CxfMessageHelper.getCxfInMessage(
                headerFilterStrategy, exchange, false);
        // test message
        InputStream is = message.getContent(InputStream.class);
        assertNotNull(is, "The input stream should not be null");
        assertEquals("hello world", toString(is), "Don't get the right message");

        // DOMSource
        URL request = this.getClass().getResource("RequestBody.xml");
        File requestFile = new File(request.toURI());
        FileInputStream inputStream = new FileInputStream(requestFile);
        XMLStreamReader xmlReader = StaxUtils.createXMLStreamReader(inputStream);
        DOMSource source = new DOMSource(StaxUtils.read(xmlReader));
        exchange.getIn().setBody(source);
        message = CxfMessageHelper.getCxfInMessage(headerFilterStrategy, exchange, false);
        is = message.getContent(InputStream.class);
        assertNotNull(is, "The input stream should not be null");
        assertEquals(REQUEST_STRING, toString(is), "Don't get the right message");

        // File
        exchange.getIn().setBody(requestFile);
        message = CxfMessageHelper.getCxfInMessage(headerFilterStrategy, exchange, false);
        is = message.getContent(InputStream.class);
        assertNotNull(is, "The input stream should not be null");
        assertEquals(REQUEST_STRING, toString(is), "Don't get the right message");

        // transport header's case insensitiveness
        // String
        exchange.getIn().setBody("hello world");
        exchange.getIn().setHeader("soapAction", "urn:hello:world");
        message = CxfMessageHelper.getCxfInMessage(headerFilterStrategy, exchange, false);
        // test message
        Map<String, List<String>> headers = CastUtils.cast((Map<?, ?>) message.get(Message.PROTOCOL_HEADERS));

        // verify there is no duplicate
        assertNotNull(headers, "The headers must be present");
        assertEquals(1, headers.size(), "There must be one header entry");

        // verify the soapaction can be retrieved in case-insensitive ways
        verifyHeader(headers, "soapaction", "urn:hello:world");
        verifyHeader(headers, "SoapAction", "urn:hello:world");
        verifyHeader(headers, "SOAPAction", "urn:hello:world");
    }

    private void verifyHeader(Map<String, List<String>> headers, String name, String value) {
        List<String> values = headers.get(name);
        assertTrue(values != null && values.size() == 1, "The entry must be available");
        assertEquals(values.get(0), value, "The value must match");
    }

    @Test
    public void testGetCxfInMessageWithPojoBody() throws Exception {
        HeaderFilterStrategy headerFilterStrategy = new CxfHeaderFilterStrategy();
        Exchange exchange = new DefaultExchange(context);

        Object pojo = List.of("item1", "item2");
        exchange.getIn().setBody(pojo);

        Message message = CxfMessageHelper.getCxfInMessage(headerFilterStrategy, exchange, false);

        assertNull(message.getContent(InputStream.class), "POJO should not be convertible to InputStream");
        assertSame(pojo, message.getContent(Object.class), "Fallback must set the original POJO body");
    }

    @Test
    public void testGetCxfInMessageWithNullBody() throws Exception {
        HeaderFilterStrategy headerFilterStrategy = new CxfHeaderFilterStrategy();
        Exchange exchange = new DefaultExchange(context);

        exchange.getIn().setBody(null);

        Message message = CxfMessageHelper.getCxfInMessage(headerFilterStrategy, exchange, false);

        assertNull(message.getContent(InputStream.class), "Null body should produce no InputStream content");
        assertNull(message.getContent(Object.class), "Null body should produce no Object content");
    }

    @Test
    public void testGetCxfInMessageDoesNotCopyHeadersIntoMessageProperties() {
        HeaderFilterStrategy headerFilterStrategy = new CxfHeaderFilterStrategy();
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody("hello world");
        exchange.getIn().setHeader("MyHeader", "myValue");
        exchange.getIn().setHeader("CamelMyHeader", "camelValue");

        Message message = CxfMessageHelper.getCxfInMessage(headerFilterStrategy, exchange, false);

        verifyHeadersAreNotMessageProperties(message);
    }

    @Test
    public void testGetCxfInMessageForClientDoesNotCopyHeadersIntoMessageProperties() {
        HeaderFilterStrategy headerFilterStrategy = new CxfHeaderFilterStrategy();
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody("hello world");
        exchange.getMessage().setHeader("MyHeader", "myValue");
        exchange.getMessage().setHeader("CamelMyHeader", "camelValue");

        Message message = CxfMessageHelper.getCxfInMessage(headerFilterStrategy, exchange, true);

        verifyHeadersAreNotMessageProperties(message);
    }

    private void verifyHeadersAreNotMessageProperties(Message message) {
        Map<String, List<String>> headers = CastUtils.cast((Map<?, ?>) message.get(Message.PROTOCOL_HEADERS));
        assertNotNull(headers, "The protocol headers must be present");
        // the header filter strategy passes this header to CXF as a protocol header
        verifyHeader(headers, "MyHeader", "myValue");
        // and filters the Camel headers
        assertNull(headers.get("CamelMyHeader"), "A filtered header must not be a protocol header");

        assertNull(message.get("MyHeader"), "A Camel header must not be a property of the CXF message");
        assertNull(message.getContextualProperty("MyHeader"),
                "A Camel header must not be a contextual property of the CXF message");
        assertNull(message.get("CamelMyHeader"), "A Camel header must not be a property of the CXF message");
    }

    @Test
    public void testGetCxfInMessageKeepsContentTypeAndResponseCode() {
        HeaderFilterStrategy headerFilterStrategy = new CxfHeaderFilterStrategy();
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody("hello world");
        exchange.getMessage().setHeader(Exchange.CONTENT_TYPE, "text/xml; charset=UTF-8");
        exchange.getMessage().setHeader(Exchange.HTTP_RESPONSE_CODE, 500);

        Message message = CxfMessageHelper.getCxfInMessage(headerFilterStrategy, exchange, true);

        assertEquals("text/xml; charset=UTF-8", message.get(Message.CONTENT_TYPE),
                "The Content-Type header must be the content type of the CXF message");
        assertEquals(500, message.get(Message.RESPONSE_CODE),
                "The CamelHttpResponseCode header must be the response code of the CXF message");
    }

    private String toString(InputStream is) throws IOException {
        StringBuilder out = new StringBuilder();
        CachedOutputStream os = new CachedOutputStream();
        IOHelper.copy(is, os);
        is.close();
        os.writeCacheTo(out);
        return out.toString().replaceAll("(?s)<\\?.*\\?>", "").replaceAll("(?s)<!--.*-->", "").replaceAll("(\\r)?\\n", "");

    }

}
