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
package org.apache.camel.dataformat.xsdjson;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FilterInputStream;
import java.io.FilterReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.util.StreamReaderDelegate;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.SimpleTypeConverter;
import org.apache.camel.test.junit5.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * When the XSD JSON data format converts the body to an InputStream, it closes this stream, also after a failed
 * unmarshal or when no XMLStreamReader can be created. A body that is itself an InputStream or a Reader belongs to the
 * caller, so the data format leaves it open.
 */
class XsdJsonUnmarshalClosesStreamTest extends CamelTestSupport {

    private static final String SCHEMA = "classpath:xsdjson/orders.wsdl";

    private static final String XML = "<getOrder xmlns=\"http://example.com/orders\"><orderId>42</orderId></getOrder>";

    private static final String EXPECTED_JSON = "{\"orderId\":\"42\"}";

    // the root element has no end tag
    private static final String NOT_WELL_FORMED = "<getOrder xmlns=\"http://example.com/orders\"><orderId>42";

    private static final String UNKNOWN_ENCODING
            = "<?xml version=\"1.0\" encoding=\"no-such-encoding\"?><getOrder xmlns=\"http://example.com/orders\"><orderId>42</orderId></getOrder>";

    @TempDir
    Path directory;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        // a body type that only this converter can read. The body holds the stream that the converter returns, so that
        // the test sees the close
        context.getTypeConverterRegistry().addTypeConverter(InputStream.class, StreamBody.class,
                new SimpleTypeConverter(false, (type, exchange, body) -> ((StreamBody) body).stream()));
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:unmarshal").unmarshal().xsdJson(SCHEMA);
            }
        };
    }

    @Test
    void theInputStreamConvertedFromTheBodyIsClosed() {
        StreamBody body = new StreamBody(new TrackingInputStream(XML));

        assertThat(template.requestBody("direct:unmarshal", body)).isEqualTo(EXPECTED_JSON);
        assertThat(body.stream().closed)
                .as("the stream the data format got by conversion is closed")
                .isTrue();
    }

    @Test
    void theInputStreamConvertedFromTheBodyIsClosedWhenTheUnmarshalFails() {
        StreamBody body = new StreamBody(new TrackingInputStream(NOT_WELL_FORMED));

        assertThatThrownBy(() -> template.requestBody("direct:unmarshal", body))
                .isInstanceOf(CamelExecutionException.class)
                .hasCauseInstanceOf(XMLStreamException.class);
        assertThat(body.stream().closed)
                .as("the stream the data format got by conversion is closed")
                .isTrue();
    }

    @Test
    void theInputStreamConvertedFromTheBodyIsClosedWhenNoReaderCanBeCreated() {
        StreamBody body = new StreamBody(new TrackingInputStream(UNKNOWN_ENCODING));

        assertThatThrownBy(() -> template.requestBody("direct:unmarshal", body))
                .isInstanceOf(CamelExecutionException.class)
                .hasCauseInstanceOf(XMLStreamException.class);
        assertThat(body.stream().closed)
                .as("the stream the data format got by conversion is closed")
                .isTrue();
    }

    @Test
    void anInputStreamBodyIsLeftOpenForTheCaller() throws Exception {
        XsdJsonDataFormat dataFormat = startedDataFormat();
        TrackingInputStream body = new TrackingInputStream(XML);

        // without a route, as a route would close this body
        assertThat(dataFormat.unmarshal(new DefaultExchange(context), body)).isEqualTo(EXPECTED_JSON);
        assertThat(body.closed)
                .as("the InputStream body is still open")
                .isFalse();

        TrackingInputStream streamBody = new TrackingInputStream(XML);
        assertThat(dataFormat.unmarshal(new DefaultExchange(context), (InputStream) streamBody)).isEqualTo(EXPECTED_JSON);
        assertThat(streamBody.closed)
                .as("the InputStream body passed to unmarshal(Exchange, InputStream) is still open")
                .isFalse();
    }

    @Test
    void aReaderBodyIsLeftOpenForTheCaller() throws Exception {
        XsdJsonDataFormat dataFormat = startedDataFormat();
        TrackingReader body = new TrackingReader(XML);

        // without a route, as a route would close this body
        assertThat(dataFormat.unmarshal(new DefaultExchange(context), body)).isEqualTo(EXPECTED_JSON);
        assertThat(body.closed)
                .as("the Reader body is still open")
                .isFalse();
    }

    @Test
    @EnabledOnOs({ OS.LINUX, OS.WINDOWS })
    void theFileOfAFileBodyIsClosed() throws Exception {
        File file = Files.writeString(directory.resolve("order.xml"), XML).toFile();

        assertThat(template.requestBody("direct:unmarshal", file)).isEqualTo(EXPECTED_JSON);
        assertFileIsClosed(file);
    }

    @Test
    void theInputStreamConvertedFromTheBodyIsClosedWhenClosingTheXmlStreamReaderFails() {
        XsdJsonDataFormat dataFormat = startedDataFormatWithFailingClose();
        StreamBody body = new StreamBody(new TrackingInputStream(XML));

        assertThatThrownBy(() -> dataFormat.unmarshal(new DefaultExchange(context), body))
                .isInstanceOf(XMLStreamException.class)
                .hasMessage("this reader cannot be closed");
        assertThat(body.stream().closed)
                .as("the stream the data format got by conversion is closed even when reader.close() fails")
                .isTrue();
    }

    @Test
    void thePrimaryFailureIsKeptAndStreamClosedWhenReadAndReaderCloseBothFail() {
        XsdJsonDataFormat dataFormat = startedDataFormatWithFailingClose();
        StreamBody body = new StreamBody(new TrackingInputStream(NOT_WELL_FORMED));

        assertThatThrownBy(() -> dataFormat.unmarshal(new DefaultExchange(context), body))
                .isInstanceOf(XMLStreamException.class)
                .hasMessageNotContaining("this reader cannot be closed")
                .satisfies(e -> assertThat(e.getSuppressed())
                        .anySatisfy(s -> assertThat(s).hasMessage("this reader cannot be closed")));
        assertThat(body.stream().closed)
                .as("the stream the data format got by conversion is closed when read and reader.close() both fail")
                .isTrue();
    }

    private XsdJsonDataFormat startedDataFormatWithFailingClose() {
        XsdJsonDataFormat df = new XsdJsonDataFormat() {
            @Override
            XMLStreamReader createXmlStreamReader(InputStream is, String charset) throws XMLStreamException {
                return new StreamReaderDelegate(super.createXmlStreamReader(is, charset)) {
                    @Override
                    public void close() throws XMLStreamException {
                        super.close();
                        throw new XMLStreamException("this reader cannot be closed");
                    }
                };
            }
        };
        df.setCamelContext(context);
        df.setSchema(SCHEMA);
        df.start();
        return df;
    }

    private XsdJsonDataFormat startedDataFormat() {
        XsdJsonDataFormat df = new XsdJsonDataFormat();
        df.setCamelContext(context);
        df.setSchema(SCHEMA);
        df.start();
        return df;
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
                assertThat(open.anyMatch(descriptor -> isLinkTo(descriptor, path)))
                        .as("the file is still open: %s", path)
                        .isFalse();
            }
        }
        assertThatCode(() -> Files.delete(path))
                .as("the file is still open: %s", path)
                .doesNotThrowAnyException();
    }

    private static boolean isLinkTo(Path descriptor, Path file) {
        try {
            return Files.readSymbolicLink(descriptor).equals(file);
        } catch (IOException e) {
            // the descriptor was closed while listing
            return false;
        }
    }

    record StreamBody(TrackingInputStream stream) {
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
}
