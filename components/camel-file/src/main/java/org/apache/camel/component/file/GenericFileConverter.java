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
import java.io.InputStream;
import java.io.Reader;
import java.io.Serializable;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import javax.xml.stream.XMLEventReader;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.util.EventReaderDelegate;
import javax.xml.stream.util.StreamReaderDelegate;

import org.apache.camel.Converter;
import org.apache.camel.Exchange;
import org.apache.camel.TypeConverter;
import org.apache.camel.spi.TypeConverterRegistry;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.util.IOHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A set of converter methods for working with generic file types
 */
@Converter(generateLoader = true)
public final class GenericFileConverter {

    private static final Logger LOG = LoggerFactory.getLogger(GenericFileConverter.class);

    private GenericFileConverter() {
        // Helper Class
    }

    @Converter(fallback = true)
    public static Object convertTo(Class<?> type, Exchange exchange, Object value, TypeConverterRegistry registry)
            throws IOException {

        // use a fallback type converter so we can convert the embedded body if
        // the value is GenericFile
        if (GenericFile.class.isAssignableFrom(value.getClass())) {

            GenericFile<?> file = (GenericFile<?>) value;
            Object body = file.getBody();
            if (body == null) {
                return null;
            }
            Class<?> from = body.getClass();

            // maybe from is already the type we want
            if (from.isAssignableFrom(type)) {
                return body;
            }

            // no then try to lookup a type converter
            TypeConverter tc = registry.lookup(type, from);
            if (tc != null) {
                // if its a file and we have a charset then use a reader to
                // ensure we read the content using the given charset
                // this is a bit complicated, but a file consumer can be
                // configured with an explicit charset, which means
                // we should read the file content with that given charset, and
                // ignore any other charset properties

                // if the desired type is InputStream or Reader we can use the
                // optimized methods
                if (Reader.class.isAssignableFrom(type)) {
                    Reader reader = genericFileToReader(file, exchange);
                    if (reader != null) {
                        return reader;
                    }
                }
                if (InputStream.class.isAssignableFrom(type)) {
                    InputStream is = genericFileToInputStream(file, exchange);
                    if (is != null) {
                        return is;
                    }
                }

                // okay if the file has a charset configured then we must try to
                // load the file using that charset
                // which mean we have to use the Reader first, and then convert
                // from there
                if (body instanceof File && file.getCharset() != null) {
                    // we dont want a reader back, so use the type converter
                    // registry to find a suitable converter
                    TypeConverter readerTc = registry.lookup(type, Reader.class);
                    if (readerTc != null) {
                        // open the reader only when a type converter can convert from it
                        Reader reader = genericFileToReader(file, exchange);
                        // use the reader based type converter
                        return convertFromReader(readerTc, type, exchange, reader);
                    }
                }
                // fallback and use the type suitable type converter
                return tc.convertTo(type, exchange, body);
            }
        }

        return null;
    }

    @Converter
    public static InputStream genericFileToInputStream(GenericFile<?> file, Exchange exchange) throws IOException {
        if (file.getFile() instanceof File f) {
            // prefer to use a file input stream if its a java.io.File
            // the file must exists
            if (f.exists()) {
                // read the file using the specified charset
                String charset = file.getCharset();
                if (charset != null) {
                    LOG.debug("Read file {} with charset {}", f, file.getCharset());
                } else {
                    LOG.debug("Read file {} (no charset)", f);
                }
                CharsetErrorAction action = file.getCharsetErrorAction();
                InputStream inputStream;
                if (charset != null && action != null && action != CharsetErrorAction.REPORT) {
                    // keep the EncodingInputStream type, as converters can read the original bytes from it
                    inputStream = new IOHelper.EncodingInputStream(f.toPath(), action.newDecoder(Charset.forName(charset)));
                } else {
                    inputStream = IOHelper.toInputStream(f, charset);
                }
                try {
                    // skipNBytes, not skip: a single skip() is allowed to advance fewer bytes than asked for, which
                    // would leave the body starting in the middle of the data the offset was meant to skip over
                    inputStream.skipNBytes(file.getLastOffsetValue());
                } catch (IOException e) {
                    // the stream is not returned, so nothing else can close it
                    IOHelper.close(inputStream);
                    throw e;
                }

                return inputStream;
            }
        }
        if (exchange != null) {
            // otherwise ensure the body is loaded as we want the input stream
            // of the body
            file.getBinding().loadContent(exchange, file);
            return exchange.getContext().getTypeConverter().convertTo(InputStream.class, exchange, file.getBody());
        } else {
            // should revert to fallback converter if we don't have an exchange
            return null;
        }
    }

    @Converter
    public static String genericFileToString(GenericFile<?> file, Exchange exchange)
            throws IOException {
        // use reader first as it supports the file charset
        Reader reader = genericFileToReader(file, exchange);
        if (reader != null) {
            // Note: When resuming, the offset should've been reset at this point, so it may not be
            // necessary to skip the bytes again
            return IOHelper.toString(reader);
        }
        if (exchange != null) {
            // otherwise, ensure the body is loaded as we want the content of the
            // body
            file.getBinding().loadContent(exchange, file);
            return exchange.getContext().getTypeConverter().convertTo(String.class, exchange, file.getBody());
        } else {
            // should revert to fallback converter if we don't have an exchange
            return null;
        }
    }

    @Converter
    public static Serializable genericFileToSerializable(GenericFile<?> file, Exchange exchange) throws IOException {
        if (exchange != null) {
            // load the file using input stream
            InputStream is = genericFileToInputStream(file, exchange);
            if (is != null) {
                try {
                    // need to double convert to convert correctly
                    byte[] data = exchange.getContext().getTypeConverter().convertTo(byte[].class, exchange, is);
                    if (data != null) {
                        return exchange.getContext().getTypeConverter().convertTo(Serializable.class, exchange, data);
                    }
                } finally {
                    IOHelper.close(is);
                }
            }
        }
        // should revert to fallback converter if we don't have an exchange
        return null;
    }

    @Converter
    public static Reader genericFileToReader(GenericFile<?> file, Exchange exchange) throws IOException {
        if (file.getFile() instanceof File f) {
            // prefer to use a file input stream if its a java.io.File
            // the file must exists
            if (!f.exists()) {
                return null;
            }
            // and use the charset if the file was explicit configured with a
            // charset
            String charset = file.getCharset();
            if (charset != null) {
                LOG.debug("Read file {} with charset {}", f, file.getCharset());
            } else {
                LOG.debug("Read file {} (no charset)", f);
                charset = ExchangeHelper.getCharsetName(exchange);
            }
            CharsetErrorAction action = file.getCharsetErrorAction();
            Reader reader;
            if (action != null && action != CharsetErrorAction.REPORT) {
                Charset cs = charset != null ? Charset.forName(charset) : StandardCharsets.UTF_8;
                reader = IOHelper.toReader(f.toPath(), action.newDecoder(cs));
            } else {
                reader = IOHelper.toReader(f, charset);
            }

            try {
                IOHelper.skipFully(reader, file.getLastOffsetValue());
            } catch (IOException e) {
                // the reader is not returned, so nothing else can close it
                IOHelper.close(reader);
                throw e;
            }
            return reader;
        }
        return null;
    }

    /**
     * Converts from the reader that {@link #genericFileToReader(GenericFile, Exchange)} gave for the file. This
     * converter closes the reader when the conversion fails or gives no result. For the type {@link XMLStreamReader} or
     * {@link XMLEventReader}, a delegate wraps the StAX reader, and its close closes the reader too. Another result,
     * such as a {@code StreamSource}, can read from the reader later, so this converter does not close the reader.
     */
    private static Object convertFromReader(TypeConverter readerTc, Class<?> type, Exchange exchange, Reader reader) {
        Object answer = null;
        try {
            answer = readerTc.convertTo(type, exchange, reader);
        } finally {
            if (isNoResult(answer)) {
                // there is no result that can close the reader
                IOHelper.close(reader);
            }
        }
        if (type == XMLStreamReader.class && answer instanceof XMLStreamReader xmlReader) {
            return new FileStreamReader(xmlReader, reader);
        }
        if (type == XMLEventReader.class && answer instanceof XMLEventReader xmlReader) {
            return new FileEventReader(xmlReader, reader);
        }
        return answer;
    }

    /**
     * Whether a type converter gave no result. That is null, {@code Void.class} for the null of a type converter that
     * allows null, or {@link TypeConverter#MISS_VALUE}.
     */
    private static boolean isNoResult(Object answer) {
        return answer == null || answer == Void.class || answer == TypeConverter.MISS_VALUE;
    }

    /**
     * The StAX reader of a file that this converter has opened a {@link Reader} for. By its contract,
     * {@link XMLStreamReader#close()} does not close the input. This reader closes the {@link Reader} too.
     */
    private static final class FileStreamReader extends StreamReaderDelegate {
        private final Reader in;

        private FileStreamReader(XMLStreamReader reader, Reader in) {
            super(reader);
            this.in = in;
        }

        @Override
        public void close() throws XMLStreamException {
            try {
                super.close();
            } finally {
                IOHelper.close(in);
            }
        }
    }

    /**
     * The StAX reader of a file that this converter has opened a {@link Reader} for. By its contract,
     * {@link XMLEventReader#close()} does not close the input. This reader closes the {@link Reader} too.
     */
    private static final class FileEventReader extends EventReaderDelegate {
        private final Reader in;

        private FileEventReader(XMLEventReader reader, Reader in) {
            super(reader);
            this.in = in;
        }

        @Override
        public void close() throws XMLStreamException {
            try {
                super.close();
            } finally {
                IOHelper.close(in);
            }
        }
    }

}
