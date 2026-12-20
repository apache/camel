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
package org.apache.camel.attachment;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.activation.DataHandler;
import jakarta.activation.URLDataSource;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.BacklogTracer;
import org.apache.camel.spi.BacklogTracerEventMessage;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.trait.message.MessageTrait;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-21722: the tracer includes the metadata of the attachments (not their data).
 */
public class AttachmentTracerTest extends CamelTestSupport {

    private static final String DATA = "the data of the attachment";

    // a URL to attach (not in a header, so the URL is not in the trace as a header)
    private volatile URL remoteUrl;

    @Test
    public void testTracerIncludesAttachments() throws Exception {
        BacklogTracer tracer = context.getCamelContextExtension().getContextPlugin(BacklogTracer.class);
        tracer.setEnabled(true);

        getMockEndpoint("mock:result").expectedMessageCount(1);
        template.sendBody("direct:start", "Hello World");
        MockEndpoint.assertIsSatisfied(context);

        BacklogTracerEventMessage event = lastEvent(tracer);
        JsonArray attachments = attachments(event);
        assertNotNull(attachments, "The traced message has no attachments: " + event.toJSon(0));
        assertEquals(2, attachments.size());

        // sorted by name
        JsonObject report = (JsonObject) attachments.get(1);
        assertEquals("report.txt", report.getString("name"));
        assertEquals(DefaultAttachment.class.getName(), report.getString("type"));
        assertEquals("text/plain", report.getString("contentType"));
        assertEquals("report.txt", report.getString("fileName"));
        JsonArray headers = report.getCollection("headers");
        assertEquals(2, headers.size());
        assertEquals("Content-ID", ((JsonObject) headers.get(0)).getString("key"));
        assertEquals("part1", ((JsonObject) headers.get(0)).getString("value"));
        assertEquals("orderId", ((JsonObject) headers.get(1)).getString("key"));
        assertEquals("123, 456", ((JsonObject) headers.get(1)).getString("value"));

        JsonObject logo = (JsonObject) attachments.get(0);
        assertEquals("logo", logo.getString("name"));
        assertEquals("image/png", logo.getString("contentType"));
        assertEquals("logo.png", logo.getString("fileName"));
        assertNull(logo.getCollection("headers"));

        String xml = event.toXml(0);
        assertTrue(xml.contains(
                "<attachment name=\"report.txt\" type=\"" + DefaultAttachment.class.getName()
                                + "\" contentType=\"text/plain\" fileName=\"report.txt\">"),
                xml);
        assertTrue(xml.contains("<header key=\"orderId\">123, 456</header>"), xml);
        assertTrue(xml.contains("<attachment name=\"logo\" type=\"" + DefaultAttachment.class.getName()
                                + "\" contentType=\"image/png\" fileName=\"logo.png\"/>"),
                xml);

        // only the metadata, never the data
        assertFalse(event.toJSon(0).contains(DATA));
        assertFalse(xml.contains(DATA));
    }

    @Test
    public void testTracerWithoutAttachments() throws Exception {
        BacklogTracer tracer = context.getCamelContextExtension().getContextPlugin(BacklogTracer.class);
        tracer.setIncludeAttachments(false);
        tracer.setEnabled(true);

        getMockEndpoint("mock:result").expectedMessageCount(1);
        template.sendBody("direct:start", "Hello World");
        MockEndpoint.assertIsSatisfied(context);

        BacklogTracerEventMessage event = lastEvent(tracer);
        assertNull(attachments(event));
        assertFalse(event.toXml(0).contains("<attachments>"));
    }

    @Test
    public void testAttachmentWithoutDetails() {
        // a value that is not an attachment of camel-attachments has its name and type only
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setPayloadForTrait(MessageTrait.ATTACHMENTS, Map.of("other", 42));

        JsonObject jo = MessageHelper.dumpAsJSonObject(exchange.getMessage(), false, false, true, false, false, false,
                false, 0);
        JsonArray attachments = ((JsonObject) jo.getMap("message")).getCollection("attachments");
        assertEquals(1, attachments.size());
        JsonObject other = (JsonObject) attachments.get(0);
        assertEquals("other", other.getString("name"));
        assertEquals("java.lang.Integer", other.getString("type"));
        assertNull(other.getString("contentType"));

        // the existing method does not include them
        jo = MessageHelper.dumpAsJSonObject(exchange.getMessage(), false, false, false, false, false, false, 0);
        assertNull(((JsonObject) jo.getMap("message")).getCollection("attachments"));
    }

    @Test
    public void testTracerDoesNotOpenUrlDataSource() throws Exception {
        // a URLDataSource answers its content type by opening the URL, and its name has the query of the URL
        AtomicInteger connections = new AtomicInteger();
        URL url = URL.of(
                URI.create("http://example.invalid/files/report.pdf?X-Amz-Credential=AKIAEXAMPLE&X-Amz-Signature=s3cr3t"),
                new URLStreamHandler() {
                    @Override
                    protected URLConnection openConnection(URL u) throws IOException {
                        connections.incrementAndGet();
                        throw new IOException("The tracer must not open the URL " + u);
                    }
                });

        BacklogTracer tracer = context.getCamelContextExtension().getContextPlugin(BacklogTracer.class);
        tracer.setEnabled(true);

        getMockEndpoint("mock:result").expectedMessageCount(1);
        remoteUrl = url;
        template.sendBody("direct:start", "Hello World");
        MockEndpoint.assertIsSatisfied(context);

        BacklogTracerEventMessage event = lastEvent(tracer);
        assertEquals(0, connections.get(), "The tracer opened the URL of the attachment");

        JsonArray attachments = attachments(event);
        assertNotNull(attachments, "The traced message has no attachments: " + event.toJSon(0));
        assertEquals(3, attachments.size());
        JsonObject remote = (JsonObject) attachments.get(1);
        assertEquals("remote", remote.getString("name"));
        assertNull(remote.getString("contentType"));
        assertEquals("report.pdf", remote.getString("fileName"));

        // the query of the URL (which can hold a secret) is not in the trace
        String json = event.toJSon(0);
        String xml = event.toXml(0);
        assertFalse(json.contains("X-Amz"), json);
        assertFalse(json.contains("s3cr3t"), json);
        assertFalse(xml.contains("X-Amz"), xml);
        assertFalse(xml.contains("s3cr3t"), xml);
        assertTrue(xml.contains("<attachment name=\"remote\" type=\"" + DefaultAttachment.class.getName()
                                + "\" fileName=\"report.pdf\"/>"),
                xml);

        // the other attachments are unchanged
        JsonObject report = (JsonObject) attachments.get(2);
        assertEquals("text/plain", report.getString("contentType"));
        assertEquals("report.txt", report.getString("fileName"));
        assertEquals(0, connections.get());
    }

    @Test
    public void testUrlDataSourceDetails() throws Exception {
        AtomicInteger connections = new AtomicInteger();
        URLStreamHandler handler = new URLStreamHandler() {
            @Override
            protected URLConnection openConnection(URL u) throws IOException {
                connections.incrementAndGet();
                throw new IOException("The URL must not be opened: " + u);
            }
        };

        Attachment attachment = new DefaultAttachment(
                new URLDataSource(URL.of(URI.create("https://example.invalid/a/b/data.csv?token=s3cr3t#top"), handler)));
        assertNull(attachment.getContentType());
        assertEquals("data.csv", attachment.getFileName());

        // a DataHandler created from a URL has a URLDataSource too
        attachment = new DefaultAttachment(
                new DataHandler(URL.of(URI.create("https://example.invalid/data.csv?token=s3cr3t"), handler)));
        assertNull(attachment.getContentType());
        assertEquals("data.csv", attachment.getFileName());

        // no file name in the path
        attachment = new DefaultAttachment(
                new URLDataSource(URL.of(URI.create("https://example.invalid/?token=s3cr3t"), handler)));
        assertNull(attachment.getFileName());

        assertEquals(0, connections.get());
    }

    private static BacklogTracerEventMessage lastEvent(BacklogTracer tracer) {
        List<BacklogTracerEventMessage> events = tracer.dumpAllTracedMessages();
        assertFalse(events.isEmpty());
        return events.get(events.size() - 1);
    }

    private static JsonArray attachments(BacklogTracerEventMessage event) {
        JsonObject root = (JsonObject) event.asJSon();
        return ((JsonObject) root.getMap("message")).getCollection("attachments");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                context.setBacklogTracing(true);

                from("direct:start").routeId("start")
                        .process(e -> {
                            AttachmentMessage am = e.getIn(AttachmentMessage.class);
                            DefaultAttachment report = new DefaultAttachment(
                                    new DataHandler(
                                            new ByteArrayDataSource("report.txt", DATA.getBytes(StandardCharsets.UTF_8))));
                            report.addHeader("orderId", "123");
                            report.addHeader("orderId", "456");
                            report.setHeader("Content-ID", "part1");
                            am.addAttachmentObject("report.txt", report);
                            am.addAttachment("logo", new DataHandler(
                                    new ByteArrayDataSource("logo.png", DATA.getBytes(StandardCharsets.UTF_8))));
                            URL url = remoteUrl;
                            if (url != null) {
                                am.addAttachment("remote", new DataHandler(new URLDataSource(url)));
                            }
                        })
                        .to("mock:result");
            }
        };
    }
}
