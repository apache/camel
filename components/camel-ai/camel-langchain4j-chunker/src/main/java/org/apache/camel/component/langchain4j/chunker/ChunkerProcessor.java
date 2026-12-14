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
package org.apache.camel.component.langchain4j.chunker;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.Reader;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import dev.langchain4j.data.document.BlankDocumentException;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentParser;
import dev.langchain4j.data.document.DocumentSplitter;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.StreamCache;
import org.apache.camel.Traceable;
import org.apache.camel.WrappedFile;
import org.apache.camel.component.file.GenericFile;
import org.apache.camel.converter.stream.FileInputStreamCache;
import org.apache.camel.converter.stream.InputStreamCache;
import org.apache.camel.processor.BaseProcessorSupport;
import org.apache.camel.spi.IdAware;
import org.apache.camel.spi.RouteIdAware;
import org.apache.camel.util.IOHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The Chunk EIP: reads the body into a LangChain4j {@link Document}, parsing it first when a parser is set, splits it
 * with a LangChain4j {@link DocumentSplitter} and leaves the segments in order, as a List of String or of
 * {@link TextSegment}.
 * <p>
 * The body is read as follows. A null body, a text that is empty or blank, and a document in which the parser finds no
 * text give an empty List. A Document is split as it is. Text (a CharSequence or a Reader) is never parsed. Bytes, a
 * stream, a stream cache or a file are parsed with the parser, or read as text with Camel's type converters without
 * one. Any other body fails with an {@link InvalidPayloadException}, rather than its toString() being split.
 * <p>
 * The chunker closes an InputStream body after reading it, on success and on failure, as Camel's type converters do,
 * and a stream it opens itself on a file. A {@link StreamCache} body is not consumed, and never closed, as the unit of
 * work deletes its spool file as usual. The chunker reads a {@link StreamCache#copy copy} of an
 * {@link InputStreamCache} or of a {@link FileInputStreamCache}, the caches of stream caching, which shares their
 * content (the byte array, or the spool file of a large body) with a position of its own: the content is not copied in
 * memory before parsing, and the position of the body does not move, so the error handler, a redelivery, or the other
 * exchanges that share the body (the recipients of a parallel recipient list) read it as before. Any other cache is
 * copied with {@link StreamCache#writeTo}, and reset before and after, as its copy may hold resources of its own, or
 * start at its position.
 */
public class ChunkerProcessor extends BaseProcessorSupport implements Traceable, IdAware, RouteIdAware {

    private static final Logger LOG = LoggerFactory.getLogger(ChunkerProcessor.class);

    private final String splitterName;
    private final DocumentSplitter splitter;
    private final DocumentParser parser;
    private final boolean textSegments;
    private String id;
    private String routeId;

    public ChunkerProcessor(String splitterName, DocumentSplitter splitter, DocumentParser parser, boolean textSegments) {
        this.splitterName = splitterName;
        this.splitter = splitter;
        this.parser = parser;
        this.textSegments = textSegments;
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        try {
            Document document = readDocument(exchange);
            exchange.getMessage().setBody(document != null ? split(document) : new ArrayList<>());
        } catch (Exception e) {
            exchange.setException(e);
        }
        callback.done(true);
        return true;
    }

    private List<?> split(Document document) {
        List<TextSegment> segments = splitter.split(document);
        LOG.debug("Chunked a text of {} characters into {} segments", document.text().length(), segments.size());
        if (textSegments) {
            return new ArrayList<>(segments);
        }
        List<String> texts = new ArrayList<>(segments.size());
        for (TextSegment segment : segments) {
            texts.add(segment.text());
        }
        return texts;
    }

    /**
     * The document of the body, or null when there is no text to split.
     */
    Document readDocument(Exchange exchange) throws Exception {
        Message message = exchange.getMessage();
        Object body = message.getBody();
        if (body == null) {
            return null;
        }
        if (body instanceof Document document) {
            // a blank document has nothing to split, as a blank text
            return document.text() == null || document.text().isBlank() ? null : document;
        }
        if (body instanceof CharSequence || body instanceof Reader) {
            return document(readText(exchange, body), metadataOf(exchange, body));
        }
        if (body instanceof StreamCache cache) {
            InputStream copy = copyOf(exchange, cache);
            if (copy != null) {
                return readCopy(exchange, copy, metadataOf(exchange, body));
            }
        }
        byte[] bytes = bytesOf(body);
        if (bytes != null) {
            Metadata metadata = metadataOf(exchange, body);
            return parser != null
                    ? parse(new ByteArrayInputStream(bytes), metadata)
                    : document(exchange.getContext().getTypeConverter().mandatoryConvertTo(String.class, exchange, bytes),
                            metadata);
        }
        if (body instanceof InputStream || body instanceof File || body instanceof Path || body instanceof WrappedFile) {
            Metadata metadata = metadataOf(exchange, body);
            return parser != null ? parseBinary(exchange, body, metadata) : document(readText(exchange, body), metadata);
        }
        throw new InvalidPayloadException(
                exchange, String.class, message,
                "the chunker reads text, bytes, a stream, a file or a LangChain4j Document: convert the body to one of"
                                                 + " them before the chunker");
    }

    /**
     * A copy of a stream cache that shares its content and reads it from its start, as a stream that the chunker owns;
     * null for a cache that the chunker reads with writeTo. The copy of an {@link InputStreamCache} shares its byte
     * array, and the copy of a {@link FileInputStreamCache} its spool file, counting the exchange once more, so that
     * the spool file is deleted when the exchange is done. Other caches may copy their content, hold a resource that
     * closing the copy does not release (the buffer of a Netty cache), or start at their position (a
     * ByteArrayInputStreamCache).
     */
    private static InputStream copyOf(Exchange exchange, StreamCache cache) {
        if (!(cache instanceof InputStreamCache || cache instanceof FileInputStreamCache)) {
            return null;
        }
        try {
            return cache.copy(exchange) instanceof InputStream copy && copy != cache ? copy : null;
        } catch (Exception e) {
            // such as a spool file that is deleted already: reading the body itself reports it
            LOG.debug("Cannot copy the stream cache: {}", e.getMessage(), e);
            return null;
        }
    }

    /**
     * Reads the copy of a stream cache, which the parser, or the type converter for text, may close.
     */
    private Document readCopy(Exchange exchange, InputStream copy, Metadata metadata) throws Exception {
        try {
            return parser != null
                    ? parse(copy, metadata)
                    : document(exchange.getContext().getTypeConverter().mandatoryConvertTo(String.class, exchange, copy),
                            metadata);
        } finally {
            IOHelper.close(copy);
        }
    }

    /**
     * The content of a body that is bytes in memory, or of a stream cache that cannot be copied as a stream, without
     * changing the body; null for any other body.
     */
    private static byte[] bytesOf(Object body) throws Exception {
        if (body instanceof byte[] bytes) {
            return bytes;
        }
        if (body instanceof ByteBuffer buffer) {
            // the remaining bytes, as reading the buffer would give, and its position stays where it is
            ByteBuffer remaining = buffer.duplicate();
            byte[] bytes = new byte[remaining.remaining()];
            remaining.get(bytes);
            return bytes;
        }
        if (body instanceof ByteArrayOutputStream out) {
            return out.toByteArray();
        }
        if (body instanceof StreamCache cache) {
            // writeTo is what every stream cache can do; the cache is not closed, nor read by the parser itself
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try {
                cache.reset();
                cache.writeTo(out);
            } finally {
                resetQuietly(cache);
            }
            return out.toByteArray();
        }
        return null;
    }

    /**
     * The body read as text by Camel's type converters, which use the charset of the exchange, or the one of the file
     * endpoint for a file. A stream body is closed afterwards, and a stream cache (a ReaderCache) reset.
     */
    private static String readText(Exchange exchange, Object body) throws Exception {
        try {
            if (body instanceof StreamCache cache) {
                cache.reset();
            }
            return exchange.getMessage().getMandatoryBody(String.class);
        } finally {
            if (body instanceof StreamCache cache) {
                resetQuietly(cache);
            } else if (body instanceof InputStream stream) {
                IOHelper.close(stream);
            }
        }
    }

    /**
     * Parses a stream body or a file from its bytes: a local file is read as it is, without the charset of the file
     * endpoint, which is for text and would change the bytes of a PDF, but from its resume offset, as Camel's converter
     * does.
     */
    private Document parseBinary(Exchange exchange, Object body, Metadata metadata) throws Exception {
        InputStream stream = null;
        try {
            stream = openStream(exchange, body);
            return parse(stream, metadata);
        } finally {
            IOHelper.close(stream);
            if (body instanceof InputStream bodyStream && bodyStream != stream) {
                IOHelper.close(bodyStream);
            }
        }
    }

    private static InputStream openStream(Exchange exchange, Object body) throws Exception {
        if (body instanceof InputStream stream) {
            return stream;
        }
        if (body instanceof Path path) {
            return IOHelper.buffered(Files.newInputStream(path));
        }
        if (body instanceof File file) {
            return IOHelper.buffered(Files.newInputStream(file.toPath()));
        }
        if (body instanceof GenericFile<?> genericFile && genericFile.getFile() instanceof File file) {
            InputStream stream = Files.newInputStream(file.toPath());
            try {
                // skipNBytes fails at the end of the file, as Camel's converter does
                stream.skipNBytes(genericFile.getLastOffsetValue());
            } catch (Exception e) {
                IOHelper.close(stream);
                throw e;
            }
            return IOHelper.buffered(stream);
        }
        // a remote file, whose converter loads its content first
        return exchange.getContext().getTypeConverter().mandatoryConvertTo(InputStream.class, exchange, body);
    }

    private Document parse(InputStream stream, Metadata metadata) {
        Document parsed;
        try {
            parsed = parser.parse(stream);
        } catch (BlankDocumentException e) {
            LOG.debug("The parser found no text in the body: no segments");
            return null;
        }
        if (parsed == null || parsed.text() == null) {
            return null;
        }
        // what the parser extracted, and the file name when the parser did not set one
        Metadata merged = parsed.metadata().copy();
        metadata.toMap().forEach((key, value) -> {
            if (!merged.containsKey(key)) {
                merged.put(key, String.valueOf(value));
            }
        });
        return document(parsed.text(), merged);
    }

    private static Document document(String text, Metadata metadata) {
        // LangChain4j refuses a blank text: there is nothing to split
        return text == null || text.isBlank() ? null : Document.from(text, metadata);
    }

    /**
     * The metadata the chunker adds: the name of a file, as LangChain4j's file system loader does. The file is the
     * body, or the file of the exchange of a file consumer (File, FTP, SFTP, SMB) whose body is its content: as bytes,
     * as a stream, as text, or as the stream cache that stream caching made of a downloaded stream.
     */
    private static Metadata metadataOf(Exchange exchange, Object body) {
        Metadata metadata = new Metadata();
        String name = null;
        if (body instanceof File file) {
            name = file.getName();
        } else if (body instanceof Path path && path.getFileName() != null) {
            name = path.getFileName().toString();
        } else if (body instanceof WrappedFile<?> wrapped) {
            name = fileNameOf(wrapped);
        } else {
            // the file of the exchange names the body only while the message still carries the name of that file: an
            // enricher can leave the file of another exchange behind, such as pollEnrich with variableReceive, which
            // keeps the original body and headers
            WrappedFile<?> wrapped = exchange.getProperty(ExchangePropertyKey.FILE_EXCHANGE_FILE, WrappedFile.class);
            String header = exchange.getMessage().getHeader(Exchange.FILE_NAME_ONLY, String.class);
            if (wrapped != null && header != null && header.equals(fileNameOf(wrapped))) {
                name = header;
            }
        }
        if (name != null && !name.isBlank()) {
            metadata.put(Document.FILE_NAME, name);
        }
        return metadata;
    }

    private static String fileNameOf(WrappedFile<?> wrapped) {
        if (wrapped instanceof GenericFile<?> genericFile && genericFile.getFileNameOnly() != null) {
            return genericFile.getFileNameOnly();
        }
        return wrapped.getFile() instanceof File file ? file.getName() : null;
    }

    private static void resetQuietly(StreamCache cache) {
        try {
            cache.reset();
        } catch (Exception e) {
            LOG.debug("Cannot reset the stream cache: {}", e.getMessage(), e);
        }
    }

    @Override
    public String getTraceLabel() {
        return "chunker[" + splitterName + "]";
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public void setId(String id) {
        this.id = id;
    }

    @Override
    public String getRouteId() {
        return routeId;
    }

    @Override
    public void setRouteId(String routeId) {
        this.routeId = routeId;
    }

    @Override
    public String toString() {
        return id != null ? id : getTraceLabel();
    }
}
