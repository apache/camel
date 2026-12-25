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
package org.apache.camel.converter.jaxb;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FilterInputStream;
import java.io.FilterReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Function;
import java.util.stream.Stream;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.util.StreamReaderDelegate;
import javax.xml.transform.stream.StreamSource;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.TypeConversionException;
import org.apache.camel.TypeConverter;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.example.PurchaseOrder;
import org.apache.camel.spi.TypeConverterRegistry;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.SimpleTypeConverter;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A body that is an InputStream, a Reader, an XMLStreamReader or a Source belongs to the caller. So the data format
 * closes nothing for it. For every other body, the data format closes what the type converter gives it. The JAXB
 * fallback type converter closes the XMLStreamReader that it gets by conversion, by the same rule.
 */
class JaxbUnmarshalClosesInputTest extends CamelTestSupport {

    private static final String XML = "<purchaseOrder name='Wine' amount='123.45' price='2.22'/>";

    // the JAXB runtime reads one event after the root element. At the end of the document, the parser of the JDK
    // closes its input. The comment keeps the unmarshal before that end
    private static final String XML_AND_COMMENT = XML + "<!-- after the root element -->";

    // the root element has no end tag
    private static final String NOT_WELL_FORMED = "<purchaseOrder name='Wine' amount='123.45' price='2.22'>";

    private static final String UNKNOWN_ENCODING = "<?xml version='1.0' encoding='no-such-encoding'?><purchaseOrder/>";

    private final JaxbDataFormat jaxb = new JaxbDataFormat("org.apache.camel.example");
    private final JaxbDataFormat filtering = new JaxbDataFormat("org.apache.camel.example");

    @TempDir
    Path directory;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        // body types that only these converters can read. Each body holds what its converter returns, so that the
        // test sees the close
        TypeConverterRegistry registry = context.getTypeConverterRegistry();
        registry.addTypeConverter(XMLStreamReader.class, StaxBody.class, converter(body -> ((StaxBody) body).reader()));
        registry.addTypeConverter(Reader.class, ReaderBody.class, converter(body -> ((ReaderBody) body).reader()));
        registry.addTypeConverter(InputStream.class, StreamBody.class, converter(body -> ((StreamBody) body).stream()));
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                filtering.setFilterNonXmlChars(true);

                from("direct:unmarshal").unmarshal(jaxb);
                from("direct:filter").unmarshal(filtering);
            }
        };
    }

    @Test
    void theXmlStreamReaderConvertedFromTheBodyIsClosed() {
        StaxBody body = new StaxBody(xmlStreamReader(XML));

        assertEquals(wine(), template.requestBody("direct:unmarshal", body));
        assertTrue(body.reader().closed, "the reader the data format got by conversion is closed");
    }

    @Test
    void theXmlStreamReaderConvertedFromTheBodyIsClosedWhenTheUnmarshalFails() {
        StaxBody body = new StaxBody(xmlStreamReader(NOT_WELL_FORMED));

        Exception e = assertThrows(CamelExecutionException.class, () -> template.requestBody("direct:unmarshal", body));
        assertInstanceOf(IOException.class, e.getCause());
        assertTrue(body.reader().closed, "the reader the data format got by conversion is closed");
    }

    @Test
    void theUnmarshalSucceedsWhenTheCloseOfTheXmlStreamReaderFails() {
        XMLStreamReader parser = context.getTypeConverter().convertTo(XMLStreamReader.class, XML);
        StaxBody body = new StaxBody(new TrackingXmlStreamReader(parser) {
            @Override
            public void close() throws XMLStreamException {
                super.close();
                throw new XMLStreamException("this reader cannot be closed");
            }
        });

        assertEquals(wine(), template.requestBody("direct:unmarshal", body));
        assertTrue(body.reader().closed, "the data format tried to close the reader");
    }

    @Test
    @EnabledOnOs({ OS.LINUX, OS.WINDOWS })
    void theFileOfAFileBodyIsClosed() throws Exception {
        File file = Files.writeString(directory.resolve("order.xml"), XML_AND_COMMENT).toFile();

        assertEquals(wine(), template.requestBody("direct:unmarshal", file));
        assertFileIsClosed(file);
    }

    @Test
    void anXmlStreamReaderBodyIsLeftOpenForTheCaller() {
        TrackingXmlStreamReader body = xmlStreamReader(XML);

        assertEquals(wine(), template.requestBody("direct:unmarshal", body));
        assertFalse(body.closed, "an XMLStreamReader body belongs to the caller");
    }

    @Test
    void theInputStreamConvertedFromTheBodyIsClosed() {
        StreamBody body = new StreamBody(new TrackingInputStream(XML_AND_COMMENT));

        assertEquals(wine(), template.requestBody("direct:unmarshal", body));
        assertTrue(body.stream().closed, "the stream the data format got by conversion is closed");
    }

    @Test
    void theInputStreamConvertedFromTheBodyIsClosedWhenNoReaderCanBeCreated() {
        StreamBody body = new StreamBody(new TrackingInputStream(UNKNOWN_ENCODING));

        Exception e = assertThrows(CamelExecutionException.class, () -> template.requestBody("direct:unmarshal", body));
        assertInstanceOf(TypeConversionException.class, e.getCause());
        assertTrue(body.stream().closed, "the stream the data format got by conversion is closed");
    }

    @Test
    void withFilterNonXmlCharsTheReaderConvertedFromTheBodyIsClosed() {
        ReaderBody body = new ReaderBody(new TrackingReader(XML_AND_COMMENT));

        assertEquals(wine(), template.requestBody("direct:filter", body));
        assertTrue(body.reader().closed, "the reader the data format got by conversion is closed");
    }

    @Test
    void withFilterNonXmlCharsTheInputStreamConvertedFromTheBodyIsClosed() {
        StreamBody body = new StreamBody(new TrackingInputStream(XML_AND_COMMENT));

        assertEquals(wine(), template.requestBody("direct:filter", body));
        assertTrue(body.stream().closed, "the stream the data format got by conversion is closed");
    }

    @Test
    void withFilterNonXmlCharsAReaderBodyIsLeftOpenForTheCaller() throws Exception {
        TrackingReader body = new TrackingReader(XML_AND_COMMENT);

        // without a route, as stream caching would read this body
        assertEquals(wine(), filtering.unmarshal(new DefaultExchange(context), body));
        assertFalse(body.closed, "a Reader body belongs to the caller");
    }

    @Test
    void withFilterNonXmlCharsAnInputStreamBodyIsLeftOpenForTheCaller() throws Exception {
        TrackingInputStream body = new TrackingInputStream(XML_AND_COMMENT);

        // without a route, as stream caching would read this body
        assertEquals(wine(), filtering.unmarshal(new DefaultExchange(context), body));
        assertFalse(body.closed, "an InputStream body belongs to the caller");
    }

    @Test
    void withFilterNonXmlCharsTheReaderOfASourceBodyIsLeftOpenForTheCaller() throws Exception {
        TrackingReader reader = new TrackingReader(XML_AND_COMMENT);

        // without a route, as stream caching would read this body
        assertEquals(wine(), filtering.unmarshal(new DefaultExchange(context), new StreamSource(reader)));
        assertFalse(reader.closed, "the reader of a Source body belongs to the caller");
    }

    @Test
    void theFallbackConverterClosesTheXmlStreamReaderConvertedFromTheValue() {
        StaxBody value = new StaxBody(xmlStreamReader(XML));

        assertEquals(wine(), context.getTypeConverter().convertTo(PurchaseOrder.class, value));
        assertTrue(value.reader().closed, "the reader the fallback converter got by conversion is closed");
    }

    @Test
    void theFallbackConverterLeavesAnXmlStreamReaderValueOpenForTheCaller() {
        TrackingXmlStreamReader value = xmlStreamReader(XML);

        assertEquals(wine(), context.getTypeConverter().convertTo(PurchaseOrder.class, value));
        assertFalse(value.closed, "an XMLStreamReader value belongs to the caller");
    }

    /**
     * Fails on Linux and on Windows if a FileInputStream of this JVM still has the file open. Linux lists the open
     * files of this process in /proc/self/fd. The helper then deletes the file, which Windows refuses while a
     * FileInputStream has it open. It has no check for other systems, so its test runs on Linux and on Windows only.
     */
    private static void assertFileIsClosed(File file) throws IOException {
        Path path = file.toPath().toRealPath();
        Path descriptors = Path.of("/proc/self/fd");
        if (Files.isDirectory(descriptors)) {
            try (Stream<Path> open = Files.list(descriptors)) {
                assertFalse(open.anyMatch(descriptor -> isLinkTo(descriptor, path)), "the file is still open: " + path);
            }
        }
        assertDoesNotThrow(() -> Files.delete(path), "the file is still open: " + path);
    }

    private static boolean isLinkTo(Path descriptor, Path file) {
        try {
            return Files.readSymbolicLink(descriptor).equals(file);
        } catch (IOException e) {
            // the descriptor was closed while listing
            return false;
        }
    }

    private TrackingXmlStreamReader xmlStreamReader(String xml) {
        return new TrackingXmlStreamReader(context.getTypeConverter().convertTo(XMLStreamReader.class, xml));
    }

    private static PurchaseOrder wine() {
        PurchaseOrder order = new PurchaseOrder();
        order.setName("Wine");
        order.setAmount(123.45);
        order.setPrice(2.22);
        return order;
    }

    private static TypeConverter converter(Function<Object, Object> conversion) {
        return new SimpleTypeConverter(false, (type, exchange, value) -> conversion.apply(value));
    }

    record StaxBody(TrackingXmlStreamReader reader) {
    }

    record ReaderBody(TrackingReader reader) {
    }

    record StreamBody(TrackingInputStream stream) {
    }

    static class TrackingXmlStreamReader extends StreamReaderDelegate {

        private boolean closed;

        TrackingXmlStreamReader(XMLStreamReader reader) {
            super(reader);
        }

        @Override
        public void close() throws XMLStreamException {
            closed = true;
            super.close();
        }
    }

    static final class TrackingReader extends FilterReader {

        private boolean closed;

        TrackingReader(String xml) {
            super(new StringReader(xml));
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }

    static final class TrackingInputStream extends FilterInputStream {

        private boolean closed;

        TrackingInputStream(String xml) {
            super(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }
}
