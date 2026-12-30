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
package org.apache.camel.converter.stream;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.Serializable;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.xml.transform.Source;
import javax.xml.transform.sax.SAXSource;
import javax.xml.transform.stream.StreamSource;

import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.StreamCache;
import org.apache.camel.TypeConversionException;
import org.apache.camel.converter.IOConverter;
import org.apache.camel.converter.jaxp.XmlConverter;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.xml.StreamSourceConverter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Test cases for {@link StreamCacheConverter}
 */
public class StreamCacheConverterTest extends ContextTestSupport {

    private static final String TEST_FILE = "org/apache/camel/converter/stream/test.xml";
    private static final String MESSAGE = "<test>This is a test</test>";
    private Exchange exchange;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        this.exchange = new DefaultExchange(context);
    }

    @Test
    public void testConvertToStreamCache() throws Exception {
        context.start();

        ByteArrayInputStream inputStream = new ByteArrayInputStream(MESSAGE.getBytes());
        StreamCache streamCache
                = StreamSourceConverter.convertToStreamCache(new SAXSource(new InputSource(inputStream)), exchange);
        String message = exchange.getContext().getTypeConverter().convertTo(String.class, streamCache);
        assertNotNull(message);
        assertEquals(MESSAGE, message, "The converted message is wrong");
    }

    @Test
    public void testConvertToStreamCacheSAXSourceWithoutXMLReaderRejectsDoctype(@TempDir Path dir)
            throws Exception {
        context.start();

        Path secret = dir.resolve("secret.txt");
        Files.writeString(secret, "TOP-SECRET-CONTENT");
        String xml = "<?xml version=\"1.0\"?>\n"
                     + "<!DOCTYPE test [<!ENTITY ext SYSTEM \"" + secret.toUri() + "\">]>\n"
                     + "<test>&ext;</test>";

        // a SAXSource without an XMLReader is parsed with the secure XMLReader of XmlConverter,
        // like the SAXSource instances that XmlConverter creates
        SAXSource source = new SAXSource(new InputSource(new StringReader(xml)));
        // stream caching converts the body with the type converter
        TypeConversionException e = assertThrows(TypeConversionException.class,
                () -> context.getTypeConverter().mandatoryConvertTo(StreamCache.class, exchange, source));
        // the secure XMLReader refuses the DOCTYPE, so the external entity is never read
        SAXParseException cause = ObjectHelper.getException(SAXParseException.class, e);
        assertNotNull(cause, "The parser must reject the document");
        assertTrue(cause.getMessage().contains("disallow-doctype-decl"), cause.getMessage());
    }

    @Test
    public void testConvertToStreamCacheStreamSource() throws Exception {
        context.start();

        StreamSource source = new StreamSource(getTestFileStream());
        StreamCache cache = StreamSourceConverter.convertToStreamCache(source, exchange);
        // assert re-readability of the cached StreamSource
        XmlConverter converter = new XmlConverter();
        assertNotNull(converter.toString((Source) cache, null));
        cache.reset();
        assertNotNull(converter.toString((Source) cache, null));
    }

    @Test
    public void testConvertToStreamCacheInputStream() throws Exception {
        context.start();

        InputStream is = getTestFileStream();
        InputStream cache = (InputStream) StreamCacheConverter.convertToStreamCache(is, exchange);
        // assert re-readability of the cached InputStream
        String data = IOConverter.toString(cache, null);
        cache.reset();
        String data2 = IOConverter.toString(cache, null);
        assertEquals(data, data2);
    }

    @Test
    public void testConvertToStreamCacheInputStreamWithFileCache() throws Exception {
        exchange.getContext().getStreamCachingStrategy().setSpoolThreshold(1);

        context.start();

        InputStream is = getTestFileStream();
        InputStream cache = (InputStream) StreamCacheConverter.convertToStreamCache(is, exchange);
        assertNotNull(IOConverter.toString(cache, null));

        assertThrows(Exception.class, () -> {
            cache.reset();
            exchange.getUnitOfWork().done(exchange);
        }, "We except the exception here");
    }

    @Test
    public void testConvertToSerializable() throws Exception {
        context.start();

        InputStream is = getTestFileStream();
        StreamCache cache = StreamCacheConverter.convertToStreamCache(is, exchange);
        Serializable ser = StreamSourceConverter.convertToSerializable(cache, exchange);
        assertNotNull(ser);
    }

    @Test
    public void testConvertToByteArray() throws Exception {
        context.start();

        InputStream is = getTestFileStream();
        StreamCache cache = StreamCacheConverter.convertToStreamCache(is, exchange);
        byte[] bytes = StreamCacheConverter.convertToByteArray(cache, exchange);
        assertNotNull(bytes);
    }

    protected InputStream getTestFileStream() {
        InputStream answer = getClass().getClassLoader().getResourceAsStream(TEST_FILE);
        assertNotNull(answer, "Should have found the file: " + TEST_FILE + " on the classpath");
        return answer;
    }

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }
}
