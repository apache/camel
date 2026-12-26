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
package org.apache.camel.converter.jaxp;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import javax.xml.stream.XMLEventReader;
import javax.xml.stream.XMLEventWriter;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.XMLStreamWriter;
import javax.xml.stream.util.EventReaderDelegate;
import javax.xml.stream.util.StreamReaderDelegate;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.TypeConversionException;
import org.apache.camel.TypeConverter;
import org.apache.camel.component.file.FileConsumer;
import org.apache.camel.component.file.GenericFile;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.*;

public class StaxConverterTest extends ContextTestSupport {

    private static final Charset ISO_8859_1 = StandardCharsets.ISO_8859_1;

    private static final Charset UTF_8 = StandardCharsets.UTF_8;

    private static final String TEST_XML = "<test>Test Message with umlaut \u00E4\u00F6\u00FC</test>"; // umlauts
                                                                                                      // have
                                                                                                      // different
                                                                                                      // encoding
                                                                                                      // in
                                                                                                      // UTF-8
                                                                                                      // and
                                                                                                      // ISO-8859-1
                                                                                                      // (Latin1)

    private static final String TEST_TEXT = "Test Message with umlaut \u00E4\u00F6\u00FC";

    private static final String TEST_XML_WITH_XML_HEADER_ISO_8859_1
            = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>" + TEST_XML;

    private static final ByteArrayInputStream TEST_XML_WITH_XML_HEADER_ISO_8859_1_AS_BYTE_ARRAY_STREAM
            = new ByteArrayInputStream(
                    TEST_XML_WITH_XML_HEADER_ISO_8859_1
                            .getBytes(ISO_8859_1));

    private static final String TEST_XML_WITH_XML_HEADER = "<?xml version=\"1.0\"?>" + TEST_XML;

    private static final String TEST_XML_7000;

    static {
        StringBuilder sb = new StringBuilder(7000);
        // using quote character to make the plain characters comparison work
        // with the generated xml
        sb.append("<?xml version='1.0' encoding='utf-8'?>").append("<list>");
        int n = 6963 - TEST_XML.length();
        while (n > 0) {
            sb.append(TEST_XML);
            n -= TEST_XML.length();
        }
        sb.append("</list>");

        TEST_XML_7000 = sb.toString();
    }

    @Test
    @Disabled("jackson 2.19 breaks this test")
    public void testEncodingXmlEventReader() throws Exception {
        TEST_XML_WITH_XML_HEADER_ISO_8859_1_AS_BYTE_ARRAY_STREAM.reset();
        XMLEventReader reader = null;
        XMLEventWriter writer = null;
        ByteArrayOutputStream output = null;
        try {
            // enter text encoded with Latin1
            reader = context.getTypeConverter().mandatoryConvertTo(XMLEventReader.class,
                    TEST_XML_WITH_XML_HEADER_ISO_8859_1_AS_BYTE_ARRAY_STREAM);

            output = new ByteArrayOutputStream();
            // ensure UTF-8 encoding
            Exchange exchange = new DefaultExchange(context);
            exchange.setProperty(Exchange.CHARSET_NAME, UTF_8.toString());
            writer = context.getTypeConverter().mandatoryConvertTo(XMLEventWriter.class, exchange, output);
            while (reader.hasNext()) {
                writer.add(reader.nextEvent());
            }
        } finally {
            if (reader != null) {
                reader.close();
            }
            if (writer != null) {
                writer.close();
            }
        }
        assertNotNull(output);

        String result = output.toString(UTF_8);
        // normalize the auotation mark
        if (result.indexOf('\'') > 0) {
            result = result.replace('\'', '"');
        }
        boolean equals = TEST_XML_WITH_XML_HEADER.equals(result) || TEST_XML_WITH_XML_HEADER_ISO_8859_1.equals(result);
        assertTrue(equals, "Should match header");
    }

    @Test
    public void testEncodingXmlStreamReader() throws Exception {
        TEST_XML_WITH_XML_HEADER_ISO_8859_1_AS_BYTE_ARRAY_STREAM.reset();

        XMLStreamReader reader = null;
        XMLStreamWriter writer = null;
        ByteArrayOutputStream output = null;
        try {
            // enter text encoded with Latin1
            reader = context.getTypeConverter().mandatoryConvertTo(XMLStreamReader.class,
                    TEST_XML_WITH_XML_HEADER_ISO_8859_1_AS_BYTE_ARRAY_STREAM);

            output = new ByteArrayOutputStream();
            // ensure UTF-8 encoding
            Exchange exchange = new DefaultExchange(context);
            exchange.setProperty(Exchange.CHARSET_NAME, UTF_8.name());
            writer = context.getTypeConverter().mandatoryConvertTo(XMLStreamWriter.class, exchange, output);
            // copy to writer
            while (reader.hasNext()) {
                reader.next();
                switch (reader.getEventType()) {
                    case XMLStreamConstants.START_DOCUMENT:
                        writer.writeStartDocument();
                        break;
                    case XMLStreamConstants.END_DOCUMENT:
                        writer.writeEndDocument();
                        break;
                    case XMLStreamConstants.START_ELEMENT:
                        writer.writeStartElement(reader.getName().getLocalPart());
                        break;
                    case XMLStreamConstants.CHARACTERS:
                        writer.writeCharacters(reader.getText());
                        break;
                    case XMLStreamConstants.END_ELEMENT:
                        writer.writeEndElement();
                        break;
                    default:
                        break;
                }
            }
        } finally {
            if (reader != null) {
                reader.close();
            }
            if (writer != null) {
                writer.close();
            }
        }
        assertNotNull(output);

        String result = output.toString(UTF_8);

        assertEquals(TEST_XML, result);
    }

    @Test
    public void testToReaderByXmlStreamReader() throws Exception {
        StringReader src = new StringReader(TEST_XML_7000);
        XMLStreamReader xreader = null;
        Reader reader = null;
        try {
            xreader = context.getTypeConverter().mandatoryConvertTo(XMLStreamReader.class, src);
            reader = context.getTypeConverter().mandatoryConvertTo(Reader.class, xreader);

            // verify
            StringReader expected = new StringReader(TEST_XML_7000);
            char[] tmp1 = new char[512];
            char[] tmp2 = new char[512];
            for (;;) {
                int n1 = 0;
                int n2 = 0;
                try {
                    n1 = expected.read(tmp1, 0, tmp1.length);
                    n2 = reader.read(tmp2, 0, tmp2.length);
                } catch (IOException e) {
                    fail("unable to read data");
                }
                assertEquals(n1, n2);
                if (n2 < 0) {
                    break;
                }
                assertArrayEquals(tmp1, tmp2);
            }
        } finally {
            if (xreader != null) {
                xreader.close();
            }
            if (reader != null) {
                reader.close();
            }
        }
    }

    @Test
    public void testToInputSreamByXmlStreamReader() throws Exception {
        StringReader src = new StringReader(TEST_XML_7000);
        XMLStreamReader xreader = null;
        InputStream in = null;
        try {
            xreader = context.getTypeConverter().mandatoryConvertTo(XMLStreamReader.class, src);
            in = context.getTypeConverter().mandatoryConvertTo(InputStream.class, xreader);

            // verify
            InputStream expected = new ByteArrayInputStream(TEST_XML_7000.getBytes(StandardCharsets.UTF_8));
            byte[] tmp1 = new byte[512];
            byte[] tmp2 = new byte[512];
            for (;;) {
                int n1 = 0;
                int n2 = 0;
                try {
                    n1 = expected.read(tmp1, 0, tmp1.length);
                    n2 = in.read(tmp2, 0, tmp2.length);
                } catch (IOException e) {
                    fail("unable to read data");
                }
                assertEquals(n1, n2);
                if (n2 < 0) {
                    break;
                }
                assertArrayEquals(tmp1, tmp2);
            }
        } finally {
            if (xreader != null) {
                xreader.close();
            }
            if (in != null) {
                in.close();
            }
        }
    }

    @Test
    @EnabledOnOs({ OS.LINUX, OS.WINDOWS })
    public void testClosingTheXmlStreamReaderOfAFileClosesTheFile() throws Exception {
        File file = createFile("stream.xml", TEST_XML_WITH_XML_HEADER);

        XMLStreamReader reader = context.getTypeConverter().mandatoryConvertTo(XMLStreamReader.class, file);
        reader.nextTag();
        reader.close();

        assertFileIsClosed(file);
    }

    @Test
    @EnabledOnOs({ OS.LINUX, OS.WINDOWS })
    public void testClosingTheXmlEventReaderOfAFileClosesTheFile() throws Exception {
        File file = createFile("event.xml", TEST_XML_WITH_XML_HEADER);

        XMLEventReader reader = context.getTypeConverter().mandatoryConvertTo(XMLEventReader.class, file);
        reader.nextEvent();
        reader.close();

        assertFileIsClosed(file);
    }

    @Test
    @EnabledOnOs({ OS.LINUX, OS.WINDOWS })
    public void testAFileIsClosedWhenCreatingTheXmlStreamReaderFails() throws Exception {
        File file = createFileWithUnknownEncoding("stream-unknown-encoding.xml");
        TypeConverter converter = context.getTypeConverter();

        assertThrows(TypeConversionException.class, () -> converter.mandatoryConvertTo(XMLStreamReader.class, file));

        assertFileIsClosed(file);
    }

    @Test
    @EnabledOnOs({ OS.LINUX, OS.WINDOWS })
    public void testAFileIsClosedWhenCreatingTheXmlEventReaderFails() throws Exception {
        File file = createFileWithUnknownEncoding("event-unknown-encoding.xml");
        TypeConverter converter = context.getTypeConverter();

        assertThrows(TypeConversionException.class, () -> converter.mandatoryConvertTo(XMLEventReader.class, file));

        assertFileIsClosed(file);
    }

    @Test
    @EnabledOnOs({ OS.LINUX, OS.WINDOWS })
    public void testClosingTheXmlStreamReaderOfAFileWithACharsetClosesTheFile() throws Exception {
        GenericFile<File> file = createFileWithCharset("stream-charset.xml");

        XMLStreamReader reader = context.getTypeConverter().mandatoryConvertTo(XMLStreamReader.class, file);
        // the delegate that closes the reader of the file
        assertInstanceOf(StreamReaderDelegate.class, reader);
        reader.nextTag();
        assertEquals(TEST_TEXT, reader.getElementText());
        reader.close();

        assertFileIsClosed(file.getFile());
    }

    @Test
    @EnabledOnOs({ OS.LINUX, OS.WINDOWS })
    public void testClosingTheXmlEventReaderOfAFileWithACharsetClosesTheFile() throws Exception {
        GenericFile<File> file = createFileWithCharset("event-charset.xml");

        XMLEventReader reader = context.getTypeConverter().mandatoryConvertTo(XMLEventReader.class, file);
        // the delegate that closes the reader of the file
        assertInstanceOf(EventReaderDelegate.class, reader);
        reader.nextTag();
        assertEquals(TEST_TEXT, reader.getElementText());
        reader.close();

        assertFileIsClosed(file.getFile());
    }

    private File createFile(String name, String xml) throws IOException {
        return Files.writeString(testFile(name), xml).toFile();
    }

    /**
     * A file in ISO-8859-1 without an XML declaration, as a file endpoint with this charset gives it. So only the
     * charset tells how to read its umlauts.
     */
    private GenericFile<File> createFileWithCharset(String name) throws IOException {
        File file = Files.writeString(testFile(name), TEST_XML, ISO_8859_1).toFile();
        return FileConsumer.asGenericFile(file.getParent(), file, ISO_8859_1.name(), false);
    }

    private File createFileWithUnknownEncoding(String name) throws IOException {
        return createFile(name, "<?xml version=\"1.0\" encoding=\"no-such-encoding\"?><test/>");
    }

    /**
     * Fails on Linux and on Windows if a FileInputStream of this JVM still has the file open. Linux lists the open
     * files of this process in /proc/self/fd. The helper then deletes the file, which Windows refuses while a
     * FileInputStream has it open. Windows can delete a file while a reader of {@link Files} has it open. The type
     * converter opens a file with a charset through {@link Files}. So for a file with a charset, only Linux shows a
     * file that is still open. The helper has no check for other systems, so its tests run on Linux and on Windows
     * only.
     */
    private static void assertFileIsClosed(File file) throws IOException {
        Path path = file.toPath().toRealPath();
        Path descriptors = Path.of("/proc/self/fd");
        if (Files.isDirectory(descriptors)) {
            try (Stream<Path> open = Files.list(descriptors)) {
                assertFalse(open.anyMatch(descriptor -> isLinkTo(descriptor, path)), "The file is still open: " + path);
            }
        }
        assertDoesNotThrow(() -> Files.delete(path), "The file is still open: " + path);
    }

    private static boolean isLinkTo(Path descriptor, Path file) {
        try {
            return Files.readSymbolicLink(descriptor).equals(file);
        } catch (IOException e) {
            // the descriptor was closed while listing
            return false;
        }
    }
}
