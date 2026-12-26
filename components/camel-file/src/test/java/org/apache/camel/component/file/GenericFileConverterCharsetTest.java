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
package org.apache.camel.component.file;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import javax.xml.stream.XMLEventReader;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.util.EventReaderDelegate;
import javax.xml.stream.util.StreamReaderDelegate;

import org.apache.camel.CamelContext;
import org.apache.camel.TypeConversionException;
import org.apache.camel.TypeConverter;
import org.apache.camel.TypeConverterExists;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.TypeConverterRegistry;
import org.apache.camel.support.SimpleTypeConverter;
import org.apache.camel.util.IOHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * For a file with a charset, the fallback type converter can convert from a reader of the file. It opens this reader
 * only when a type converter from a reader to the wanted type exists. It closes this reader when the conversion fails
 * or gives no result. For the type {@link XMLStreamReader} or {@link XMLEventReader}, a delegate wraps the StAX reader,
 * and its close closes this reader too.
 */
public class GenericFileConverterCharsetTest {

    private static final String XML = "<order>1</order>";

    @TempDir
    Path folder;

    private CamelContext context;
    private TypeConverterRegistry registry;

    // the reader that the type converter of a test got
    private final AtomicReference<Reader> opened = new AtomicReference<>();

    @BeforeEach
    public void createRegistry() {
        context = new DefaultCamelContext();
        registry = context.getTypeConverterRegistry();
        // the type converters of a test replace those that the class path has for the same types
        registry.setTypeConverterExists(TypeConverterExists.Override);
    }

    @AfterEach
    public void closeContext() throws Exception {
        // a test that fails can leave its reader open
        IOHelper.close(opened.get());
        context.close();
    }

    @Test
    public void shouldNotOpenAReaderWithoutATypeConverterFromAReader() throws Exception {
        registry.addTypeConverter(Order.class, File.class, converter(file -> new Order(null)));
        GenericFile<File> file = fileWithCharset();
        // the offset is past the end of the file, so opening a reader of the file fails
        file.updateLastOffsetValue(50L);

        Object order = GenericFileConverter.convertTo(Order.class, null, file, registry);

        assertInstanceOf(Order.class, order);
    }

    @Test
    public void shouldCloseTheReaderWhenTheConversionFails() throws Exception {
        registry.addTypeConverter(Order.class, File.class, notUsed());
        registry.addTypeConverter(Order.class, Reader.class, converter(reader -> {
            opened.set((Reader) reader);
            throw new IOException("Cannot read the order");
        }));
        GenericFile<File> file = fileWithCharset();

        assertThrows(TypeConversionException.class, () -> GenericFileConverter.convertTo(Order.class, null, file, registry));

        assertClosed(opened.get());
    }

    /**
     * What a type converter can return when it has no result. That is null, {@code Void.class} for the null of a type
     * converter that allows null, and {@link TypeConverter#MISS_VALUE}.
     */
    static Stream<Arguments> noResults() {
        return Stream.of(Arguments.of((Object) null), Arguments.of(Void.class), Arguments.of(TypeConverter.MISS_VALUE));
    }

    @ParameterizedTest
    @MethodSource("noResults")
    public void shouldCloseTheReaderWhenTheConversionGivesNoResult(Object noResult) throws Exception {
        registry.addTypeConverter(Order.class, File.class, notUsed());
        registry.addTypeConverter(Order.class, Reader.class, converter(reader -> {
            opened.set((Reader) reader);
            return noResult;
        }));

        assertSame(noResult, GenericFileConverter.convertTo(Order.class, null, fileWithCharset(), registry));

        assertClosed(opened.get());
    }

    @Test
    public void shouldLeaveTheReaderOpenForAResultThatReadsItLater() throws Exception {
        registry.addTypeConverter(Order.class, File.class, notUsed());
        registry.addTypeConverter(Order.class, Reader.class, converter(reader -> new Order((Reader) reader)));

        Order order = assertInstanceOf(Order.class,
                GenericFileConverter.convertTo(Order.class, null, fileWithCharset(), registry));

        try (Reader reader = order.reader()) {
            assertEquals('<', (char) reader.read(), "The result reads the file from its start");
        }
    }

    @Test
    public void shouldCloseTheReaderWithTheXmlStreamReader() throws Exception {
        AtomicReference<XMLStreamReader> created = new AtomicReference<>();
        registry.addTypeConverter(XMLStreamReader.class, File.class, notUsed());
        registry.addTypeConverter(XMLStreamReader.class, Reader.class, converter(reader -> {
            opened.set((Reader) reader);
            created.set(XMLInputFactory.newFactory().createXMLStreamReader((Reader) reader));
            return created.get();
        }));

        Object answer = GenericFileConverter.convertTo(XMLStreamReader.class, null, fileWithCharset(), registry);

        XMLStreamReader xml = assertInstanceOf(XMLStreamReader.class, answer);
        assertEquals(XMLStreamConstants.START_ELEMENT, xml.nextTag());
        assertEquals("order", xml.getLocalName());
        xml.close();
        assertClosed(opened.get());
        // the upgrade guide names this way to the reader of the StAX implementation
        assertSame(created.get(), assertInstanceOf(StreamReaderDelegate.class, answer).getParent());
    }

    @Test
    public void shouldCloseTheReaderWithTheXmlEventReader() throws Exception {
        AtomicReference<XMLEventReader> created = new AtomicReference<>();
        registry.addTypeConverter(XMLEventReader.class, File.class, notUsed());
        registry.addTypeConverter(XMLEventReader.class, Reader.class, converter(reader -> {
            opened.set((Reader) reader);
            created.set(XMLInputFactory.newFactory().createXMLEventReader((Reader) reader));
            return created.get();
        }));

        Object answer = GenericFileConverter.convertTo(XMLEventReader.class, null, fileWithCharset(), registry);

        XMLEventReader xml = assertInstanceOf(XMLEventReader.class, answer);
        assertEquals(XMLStreamConstants.START_DOCUMENT, xml.nextEvent().getEventType());
        xml.close();
        assertClosed(opened.get());
        // the upgrade guide names this way to the reader of the StAX implementation
        assertSame(created.get(), assertInstanceOf(EventReaderDelegate.class, answer).getParent());
    }

    /**
     * A file with a charset, as the file consumer makes it. So its body is the {@link File}.
     */
    private GenericFile<File> fileWithCharset() throws IOException {
        File file = Files.writeString(folder.resolve("order.xml"), XML).toFile();
        return FileConsumer.asGenericFile(folder.toString(), file, "UTF-8", false);
    }

    private static void assertClosed(Reader reader) {
        assertNotNull(reader, "The type converter from a reader got no reader");
        // a closed reader refuses to read
        assertThrows(IOException.class, reader::read, "The reader of the file is still open");
    }

    private static TypeConverter converter(Conversion conversion) {
        return new SimpleTypeConverter(false, (type, exchange, value) -> conversion.convert(value));
    }

    /**
     * The type converter from a {@link File}. The fallback type converter needs to find it, and must not use it when it
     * converts from a reader.
     */
    private static TypeConverter notUsed() {
        return converter(file -> {
            throw new IllegalStateException("The type converter from a File must not run for a conversion from a reader");
        });
    }

    @FunctionalInterface
    private interface Conversion {
        Object convert(Object value) throws Exception;
    }

    private record Order(Reader reader) {
    }
}
