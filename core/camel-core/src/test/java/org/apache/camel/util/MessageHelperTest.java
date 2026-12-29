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
package org.apache.camel.util;

import java.io.OutputStream;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.Message;
import org.apache.camel.StreamCache;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.DefaultHeaderFilterStrategy;
import org.apache.camel.support.DefaultMessage;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Test cases for {@link MessageHelper}
 */
public class MessageHelperTest {

    private Message message;
    private final CamelContext camelContext = new DefaultCamelContext();

    @BeforeEach
    public void setUp() {
        message = new DefaultMessage(camelContext);
    }

    /*
     * Tests the {@link MessageHelper#resetStreamCache(Message)} method
     */
    @Test
    public void testResetStreamCache() {
        // should not throw exceptions when Message or message body is null
        MessageHelper.resetStreamCache(null);
        MessageHelper.resetStreamCache(message);

        // handle StreamCache
        final AtomicBoolean reset = new AtomicBoolean();
        message.setBody(new StreamCache() {
            public void reset() {
                reset.set(true);
            }

            public void writeTo(OutputStream os) {
                // noop
            }

            public StreamCache copy(Exchange exchange) {
                return null;
            }

            public boolean inMemory() {
                return true;
            }

            @Override
            public long length() {
                return 0;
            }

            @Override
            public long position() {
                return 0;
            }
        });
        MessageHelper.resetStreamCache(message);
        assertTrue(reset.get(), "Should have reset the stream cache");
    }

    @Test
    public void testGetContentType() {
        message.setHeader(Exchange.CONTENT_TYPE, "text/xml");
        assertEquals("text/xml", MessageHelper.getContentType(message));
    }

    @Test
    public void testGetContentEncpding() {
        message.setHeader(Exchange.CONTENT_ENCODING, "iso-8859-1");
        assertEquals("iso-8859-1", MessageHelper.getContentEncoding(message));
    }

    @Test
    public void testCopyHeaders() {
        Message source = message;
        Message target = new DefaultMessage(camelContext);

        source.setHeader("foo", 123);
        source.setHeader("bar", 456);
        target.setHeader("bar", "yes");

        MessageHelper.copyHeaders(source, target, false);

        assertEquals(123, target.getHeader("foo"));
        assertEquals("yes", target.getHeader("bar"));
    }

    @Test
    public void testCopyHeadersOverride() {
        Message source = message;
        Message target = new DefaultMessage(camelContext);

        source.setHeader("foo", 123);
        source.setHeader("bar", 456);
        target.setHeader("bar", "yes");

        MessageHelper.copyHeaders(source, target, true);

        assertEquals(123, target.getHeader("foo"));
        assertEquals(456, target.getHeader("bar"));
    }

    @Test
    public void testCopyHeadersWithHeaderFilterStrategy() {
        CamelContext context = new DefaultCamelContext();
        context.start();

        message = new DefaultExchange(context).getIn();

        Message source = message;
        Message target = message.getExchange().getOut();

        DefaultHeaderFilterStrategy headerFilterStrategy = new DefaultHeaderFilterStrategy();
        headerFilterStrategy.setInFilterPattern("foo");

        source.setHeader("foo", 123);
        source.setHeader("bar", 456);
        target.setHeader("bar", "yes");

        MessageHelper.copyHeaders(source, target, headerFilterStrategy, true);

        assertNull(target.getHeader("foo"));
        assertEquals(456, target.getHeader("bar"));
        context.stop();
    }

    @Test
    public void testDumpAsXmlPlainBody() {
        CamelContext context = new DefaultCamelContext();
        context.start();

        message = new DefaultExchange(context).getIn();

        // xml message body
        message.setBody("Hello World");
        message.setHeader("foo", 123);

        String out = MessageHelper.dumpAsXml(message);
        assertTrue(out.contains("<body type=\"java.lang.String\">Hello World</body>"), "Should contain body");

        context.stop();
    }

    @Test
    public void testDumpAsXmlBody() {
        CamelContext context = new DefaultCamelContext();
        context.start();

        message = new DefaultExchange(context).getIn();

        // xml message body
        message.setBody("<?xml version=\"1.0\"?><hi>Hello World</hi>");
        message.setHeader("foo", 123);

        String out = MessageHelper.dumpAsXml(message);
        assertTrue(out.contains(
                "<body type=\"java.lang.String\">&lt;?xml version=&quot;1.0&quot;?&gt;&lt;hi&gt;Hello World&lt;/hi&gt;</body>"),
                "Should contain body");
        assertTrue(out.contains(message.getExchange().getExchangeId()), "Should contain exchangeId");

        context.stop();
    }

    @Test
    public void testDumpAsXmlNoBody() {
        CamelContext context = new DefaultCamelContext();
        context.start();

        message = new DefaultExchange(context).getIn();

        // xml message body
        message.setBody("Hello World");
        message.setHeader("foo", 123);

        String out = MessageHelper.dumpAsXml(message, false);

        assertEquals("<message exchangeId=\"" + message.getExchange().getExchangeId()
                     + "\" exchangePattern=\"InOnly\" exchangeType=\"org.apache.camel.support.DefaultExchange\" messageType=\"org.apache.camel.support.DefaultMessage\">"
                     + "\n  <headers>\n    <header key=\"foo\" type=\"java.lang.Integer\">123</header>\n  </headers>\n</message>",
                out);

        context.stop();
    }

    @Test
    public void testDumpAsXmlNoBodyIndent() {
        CamelContext context = new DefaultCamelContext();
        context.start();

        message = new DefaultExchange(context, ExchangePattern.InOut).getIn();

        // xml message body
        message.setBody("Hello World");
        message.setHeader("foo", 123);

        String out = MessageHelper.dumpAsXml(message, false, 2);

        assertEquals("  <message exchangeId=\"" + message.getExchange().getExchangeId()
                     + "\" exchangePattern=\"InOut\" exchangeType=\"org.apache.camel.support.DefaultExchange\" messageType=\"org.apache.camel.support.DefaultMessage\">"
                     + "\n    <headers>\n      <header key=\"foo\" type=\"java.lang.Integer\">123</header>\n    </headers>\n  </message>",
                out);

        context.stop();
    }

    @Test
    public void testMessageDumpBody() {
        CamelContext context = new DefaultCamelContext();
        context.start();

        message = new DefaultExchange(context).getIn();

        // xml message body
        message.setBody("Hello World");
        message.setHeader("foo", 123);

        String out = MessageHelper.dumpAsXml(message, true);
        assertNotNull(out);
        assertTrue(out.contains("Hello World"));
    }

    @Test
    public void testMessageDumpBodyJSon() {
        CamelContext context = new DefaultCamelContext();
        context.start();

        message = new DefaultExchange(context).getIn();

        // xml message body
        message.setBody("Hello World");
        message.setHeader("foo", 123);

        String out = MessageHelper.dumpAsJSon(message, true);
        assertNotNull(out);
        assertTrue(out.contains("Hello World"));
    }

    /** A Map or List body is in the dump as JSON too, next to its text (CAMEL-28612). */
    @Test
    public void testMessageDumpBodyAsJsonForData() {
        CamelContext context = new DefaultCamelContext();
        context.start();
        message = new DefaultExchange(context).getIn();
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("sku", "MUG");
        line.put("qty", 2);
        message.setBody(new ArrayList<>(List.of(line)));

        JsonObject body = body(message, 1000);

        assertEquals("[{sku=MUG, qty=2}]", body.getString("value"));
        assertEquals("[{\"sku\":\"MUG\",\"qty\":2}]", Jsoner.serialize(body.get("json")));
        // the whole dump is JSON that reads back
        assertNotNull(MessageHelper.dumpAsJSon(message, true));
        context.stop();
    }

    @Test
    public void testMessageDumpBodyAsJsonOnlyForDataJsonCanHold() {
        CamelContext context = new DefaultCamelContext();
        context.start();
        message = new DefaultExchange(context).getIn();

        // text, bytes: no json
        message.setBody("[1,2]");
        assertNull(body(message, 1000).get("json"));
        message.setBody("[1,2]".getBytes());
        assertNull(body(message, 1000).get("json"));
        // a Map with a value JSON cannot hold: the text says it
        message.setBody(Map.of("when", new Object()));
        assertNull(body(message, 1000).get("json"));
        // larger than bodyMaxChars: JSON cut short is no JSON
        message.setBody(List.of("abcdefghij", "abcdefghij"));
        assertNull(body(message, 10).get("json"));
        assertNotNull(body(message, 0).get("json"));
        // an array of objects
        message.setBody(new String[] { "a", "b" });
        assertEquals("[\"a\",\"b\"]", Jsoner.serialize(body(message, 1000).get("json")));
        context.stop();
    }

    /** The Java types that JSON does not have are next to it, such as those of the rows of a database (CAMEL-29020). */
    @Test
    public void testMessageDumpBodyAsJsonWithTypes() {
        CamelContext context = new DefaultCamelContext();
        context.start();
        message = new DefaultExchange(context).getIn();
        Map<String, Object> row = new CaseInsensitiveMap();
        row.put("ID", 7);
        row.put("TOTAL", new BigDecimal("12.50"));
        row.put("CREATED", Timestamp.valueOf("2026-12-29 10:11:12.5"));
        row.put("a/b", new Date(0));
        row.put("NOTE", null);
        message.setBody(List.of(row, Map.of("ID", 8, "TOTAL", 5)));

        JsonObject body = body(message, 1000);

        JsonObject first = (JsonObject) ((List<?>) body.get("json")).get(0);
        assertEquals("2026-12-29 10:11:12.5", first.getString("CREATED"));
        assertEquals("1970-01-01T00:00:00Z", first.getString("a/b"));
        assertEquals("12.50", first.getString("TOTAL"));
        // TOTAL and the kind of Map are not the same for every row
        assertEquals(Map.of("/*/CREATED", "java.sql.Timestamp", "/*/a~1b", "java.util.Date"), body.get("jsonTypes"));

        message.setBody(row);
        body = body(message, 1000);
        assertEquals("org.apache.camel.util.CaseInsensitiveMap", body.getString("type"));
        assertEquals("java.math.BigDecimal", body.<JsonObject> getMap("jsonTypes").get("/TOTAL"));

        message.setBody(Map.of("sku", "MUG", "qty", 2));
        assertNull(body(message, 1000).get("jsonTypes"));
        context.stop();
    }

    private static JsonObject body(Message message, int maxChars) {
        JsonObject dump = MessageHelper.dumpAsJSonObject(message, false, false, true, true, false, false, maxChars);
        JsonObject msg = dump.getMap("message");
        return msg.getMap("body");
    }

    @Test
    public void testDumpAsXmlBodyJSon() {
        CamelContext context = new DefaultCamelContext();
        context.start();

        message = new DefaultExchange(context).getIn();

        // xml message body
        message.setBody("<?xml version=\"1.0\"?><hi>Hello World</hi>");
        message.setHeader("foo", 123);

        String out = MessageHelper.dumpAsJSon(message);
        // xml is escaped in json output
        assertTrue(out.contains(message.getExchange().getExchangeId()), "Should contain exchangeId");

        context.stop();
    }

    @Test
    public void testMessageDumpBodyIndentJSon() {
        CamelContext context = new DefaultCamelContext();
        context.start();

        message = new DefaultExchange(context).getIn();

        // xml message body
        message.setBody("Hello World");
        message.setHeader("foo", 123);

        String out = MessageHelper.dumpAsJSon(message, true, 4);
        assertNotNull(out);
        assertTrue(out.contains("Hello World"));
    }

    @Test
    public void testDumpAsJSonBodySizeAndNull() {
        // CAMEL-24844: the size from the message size strategy when it is enabled, and a null body says so
        camelContext.getMessageSizeStrategy().setEnabled(true);
        Exchange exchange = new DefaultExchange(camelContext);
        Message message = exchange.getIn();
        message.setBody("Hello World");
        String out = MessageHelper.dumpAsJSon(message, true);
        assertTrue(out.contains("\"type\": \"java.lang.String\""), out);
        assertTrue(out.contains("\"size\": 11"), out);

        message.setBody(null);
        out = MessageHelper.dumpAsJSon(message, true);
        assertTrue(out.contains("\"type\": \"null\""), out);
        assertTrue(!out.contains("\"size\""), "no body, no size: " + out);

        message.setBody("");
        out = MessageHelper.dumpAsJSon(message, true);
        assertTrue(out.contains("\"size\": 0"), "an empty text has a size of 0: " + out);
    }

    @Test
    public void testDumpSkipsRestOpenApiProperty() {
        // CAMEL-27909: the parsed contract is the same for every message, so a dump does not render it
        AtomicInteger rendered = new AtomicInteger();
        Object contract = new Object() {
            @Override
            public String toString() {
                rendered.incrementAndGet();
                return "the whole contract";
            }
        };
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.setProperty(Exchange.REST_OPENAPI, contract);
        exchange.setProperty("order", "4711");
        Message message = exchange.getIn();

        String json = MessageHelper.dumpAsJSon(message, true, false, true, 2, true, true, true, 0, true);
        String xml = MessageHelper.dumpAsXml(message, true, false, true, 2, true, true, true, 0);

        assertTrue(json.contains("4711"), json);
        assertTrue(xml.contains("4711"), xml);
        assertFalse(json.contains(Exchange.REST_OPENAPI), json);
        assertFalse(xml.contains(Exchange.REST_OPENAPI), xml);
        assertEquals(0, rendered.get(), "the contract is never rendered");
    }
}
