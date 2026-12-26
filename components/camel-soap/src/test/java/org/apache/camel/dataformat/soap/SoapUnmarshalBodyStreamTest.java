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
package org.apache.camel.dataformat.soap;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;

import javax.xml.stream.XMLStreamReader;

import com.example.customerservice.GetCustomersByName;
import org.apache.camel.CamelContext;
import org.apache.camel.TypeConverter;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.TypeConverterRegistry;
import org.apache.camel.support.SimpleTypeConverter;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * The data format unmarshals the body with JAXB, and its adapter works on the unmarshalled object. So after the JAXB
 * unmarshal, the data format asks the type converter for no stream of the body.
 */
class SoapUnmarshalBodyStreamTest extends CamelTestSupport {

    private static final String SERVICE_PACKAGE = GetCustomersByName.class.getPackage().getName();

    private static final String ENVELOPE = """
            <soap:Envelope xmlns:soap="%s">
              <soap:Body>
                <ns2:getCustomersByName xmlns:ns2="http://customerservice.example.com/">
                  <name>Smith</name>
                </ns2:getCustomersByName>
              </soap:Body>
            </soap:Envelope>
            """;

    private final SoapDataFormat soap11 = new SoapDataFormat(SERVICE_PACKAGE);
    private final SoapDataFormat soap12 = new SoapDataFormat(SERVICE_PACKAGE);

    @TempDir
    Path directory;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        // body types that only these converters can read
        TypeConverterRegistry registry = context.getTypeConverterRegistry();
        registry.addTypeConverter(XMLStreamReader.class, StaxBody.class, converter(body -> ((StaxBody) body).reader()));
        registry.addTypeConverter(InputStream.class, StreamBody.class, converter(body -> ((StreamBody) body).open()));
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                soap12.setVersion("1.2");

                from("direct:soap11").unmarshal(soap11);
                from("direct:soap12").unmarshal(soap12);
            }
        };
    }

    @ParameterizedTest
    @EnumSource(Soap.class)
    void everyStreamConvertedFromTheBodyIsClosed(Soap soap) {
        StreamBody body = new StreamBody(soap.envelope);

        assertSmith(template.requestBody(soap.endpoint, body));
        assertFalse(body.streams.isEmpty(), "the type converter gave no stream of the body");
        assertEquals(0, body.countOpen(), "streams still open, of the " + body.streams.size() + " of the type converter");
    }

    @ParameterizedTest
    @EnumSource(Soap.class)
    void aBodyThatOnlyConvertsToAnXmlStreamReaderIsUnmarshalled(Soap soap) {
        StaxBody body = new StaxBody(context.getTypeConverter().convertTo(XMLStreamReader.class, soap.envelope));

        assertSmith(template.requestBody(soap.endpoint, body));
    }

    @ParameterizedTest
    @EnumSource(Soap.class)
    @EnabledOnOs({ OS.LINUX, OS.WINDOWS })
    void theFileOfAFileBodyIsClosed(Soap soap) throws Exception {
        File file = Files.writeString(directory.resolve("request.xml"), soap.envelope).toFile();

        assertSmith(template.requestBody(soap.endpoint, file));
        assertFileIsClosed(file);
    }

    /**
     * Fails on Linux and on Windows if a FileInputStream of this JVM still has the file open. Linux lists the open
     * files of this process in /proc/self/fd. Unless that list has the file, the helper then deletes it, which Windows
     * refuses while a FileInputStream has it open. It has no check for other systems, so its test runs on Linux and on
     * Windows only.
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

    private static void assertSmith(Object payload) {
        GetCustomersByName request = assertInstanceOf(GetCustomersByName.class, payload);
        assertEquals("Smith", request.getName());
    }

    private static TypeConverter converter(Function<Object, Object> conversion) {
        return new SimpleTypeConverter(false, (type, exchange, value) -> conversion.apply(value));
    }

    enum Soap {
        VERSION_11("direct:soap11", "http://schemas.xmlsoap.org/soap/envelope/"),
        VERSION_12("direct:soap12", "http://www.w3.org/2003/05/soap-envelope");

        private final String endpoint;
        private final String envelope;

        Soap(String endpoint, String namespace) {
            this.endpoint = endpoint;
            this.envelope = ENVELOPE.formatted(namespace);
        }
    }

    record StaxBody(XMLStreamReader reader) {
    }

    /**
     * A body that gives a new stream of its XML for each conversion, and keeps these streams.
     */
    static final class StreamBody {

        private final String xml;
        private final List<TrackingInputStream> streams = new ArrayList<>();

        StreamBody(String xml) {
            this.xml = xml;
        }

        InputStream open() {
            TrackingInputStream stream = new TrackingInputStream(xml);
            streams.add(stream);
            return stream;
        }

        long countOpen() {
            return streams.stream().filter(stream -> !stream.closed).count();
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
