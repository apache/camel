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
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentParser;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.segment.TextSegment;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.StreamCache;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.file.GenericFile;
import org.apache.camel.converter.stream.ByteArrayInputStreamCache;
import org.apache.camel.converter.stream.FileInputStreamCache;
import org.apache.camel.converter.stream.InputStreamCache;
import org.apache.camel.converter.stream.ReaderCache;
import org.apache.camel.model.ChunkDefinition;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Registry;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The bodies the chunker reads, and who closes a stream.
 */
class ChunkerBodyTypesTest extends CamelTestSupport {

    private static final String TEXT = ChunkerSplittersTest.FOXES;
    private static final List<String> SEGMENTS
            = List.of("One red fox. Two red foxes.", "Two red foxes. Three red foxes.", "Four red foxes.");

    @TempDir
    Path dir;

    private final FailingOnceParser failingOnce = new FailingOnceParser();

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("textParser", (DocumentParser) stream -> {
            try {
                return Document.from(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
        registry.bind("failingParser", (DocumentParser) stream -> {
            throw new IllegalStateException("cannot parse");
        });
        registry.bind("failingOnce", failingOnce);
    }

    @Test
    void theBodyTypesAreDeclared() {
        BodyTypes bodyTypes = ChunkDefinition.class.getAnnotation(BodyTypes.class);
        assertThat(bodyTypes.eipIn().value())
                .containsExactly(Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.POJO, Carrier.NULL);
        assertThat(bodyTypes.eipOut().value()).containsExactly(Carrier.LIST);
        assertThat(bodyTypes.eipOut().javaType()).isEqualTo("java.util.List");
        assertThat(template.requestBody("direct:text", TEXT)).isInstanceOf(List.class);
        assertThat(template.requestBody("direct:segments", TEXT)).isInstanceOf(List.class);
    }

    @Test
    void nullEmptyAndBlankBodiesGiveAnEmptyList() {
        for (Object body : new Object[] { null, "", "  \n\t ", new byte[0], "   ".getBytes(StandardCharsets.UTF_8) }) {
            assertThat((List<?>) template.requestBody("direct:text", body)).as("body %s", body).isEmpty();
            assertThat((List<?>) template.requestBody("direct:segments", body)).as("body %s", body).isEmpty();
        }
    }

    @Test
    void textBytesAndReadersAreReadAsText() {
        assertThat(template.requestBody("direct:text", TEXT)).isEqualTo(SEGMENTS);
        assertThat(template.requestBody("direct:text", new StringBuilder(TEXT))).isEqualTo(SEGMENTS);
        assertThat(template.requestBody("direct:text", TEXT.getBytes(StandardCharsets.UTF_8))).isEqualTo(SEGMENTS);
        assertThat(template.requestBody("direct:text", new StringReader(TEXT))).isEqualTo(SEGMENTS);
        ByteArrayOutputStream tikaOutput = new ByteArrayOutputStream();
        tikaOutput.writeBytes(TEXT.getBytes(StandardCharsets.UTF_8));
        assertThat(template.requestBody("direct:text", tikaOutput)).isEqualTo(SEGMENTS);
    }

    @Test
    void anInputStreamIsReadAndClosed() {
        // without stream caching, which would make a stream cache of the stream first
        TrackingStream stream = new TrackingStream(TEXT);
        assertThat(template.requestBody("direct:streamText", stream)).isEqualTo(SEGMENTS);
        assertThat(stream.closed).isTrue();

        TrackingStream parsed = new TrackingStream(TEXT);
        assertThat(template.requestBody("direct:streamParsed", parsed)).isEqualTo(SEGMENTS);
        assertThat(parsed.closed).isTrue();
    }

    @Test
    void anInputStreamIsClosedWhenTheParserFails() {
        TrackingStream stream = new TrackingStream(TEXT);
        Exchange exchange = template.send("direct:streamFailing", e -> e.getMessage().setBody(stream));
        assertThat(exchange.getException()).hasMessage("cannot parse");
        assertThat(stream.closed).isTrue();
    }

    @Test
    void aStreamCacheIsResetNotConsumed() throws Exception {
        // a cache an earlier step has read is read from its start
        InputStreamCache memory = new InputStreamCache(TEXT.getBytes(StandardCharsets.UTF_8));
        memory.readAllBytes();
        assertThat(template.requestBody("direct:text", memory)).isEqualTo(SEGMENTS);
        assertThat(template.requestBody("direct:parsed", memory)).isEqualTo(SEGMENTS);
        assertThat(template.requestBody("direct:text", new ReaderCache(TEXT))).isEqualTo(SEGMENTS);

        // what stream caching makes of a ByteArrayInputStream: its reset goes back to the mark of the stream
        ByteArrayInputStreamCache wrapper
                = new ByteArrayInputStreamCache(new ByteArrayInputStream(TEXT.getBytes(StandardCharsets.UTF_8)));
        failingOnce.reset();
        Exchange failed = template.send("direct:failingOnce", e -> e.getMessage().setBody(wrapper));
        assertThat(failed.getException()).hasMessage("failed once");
        assertThat(template.requestBody("direct:failingOnce", wrapper)).isEqualTo(SEGMENTS);
        assertThat(template.requestBody("direct:text", wrapper)).isEqualTo(SEGMENTS);
    }

    @Test
    void aFileStreamCacheCanBeReadAgainAfterAFailure() throws Exception {
        failingOnce.reset();
        // a stream cache spooled to disk, as stream caching makes of a large body, and owned by an exchange that is not
        // done yet, which keeps the spool file
        Path spooled = Files.writeString(dir.resolve("spooled.tmp"), TEXT);
        StreamCache cache = new FileInputStreamCache(spooled.toFile()).copy(new DefaultExchange(context));
        assertThat(cache.inMemory()).isFalse();

        // the parser reads part of the stream and fails: the cache is reset for the error handler or a redelivery
        Exchange failed = template.send("direct:failingOnce", e -> e.getMessage().setBody(cache));
        assertThat(failed.getException()).hasMessage("failed once");
        assertThat(failed.getMessage().getBody()).isSameAs(cache);
        assertThat(template.requestBody("direct:failingOnce", cache)).isEqualTo(SEGMENTS);
        assertThat(template.requestBody("direct:text", cache)).isEqualTo(SEGMENTS);
    }

    @Test
    void filesAndPathsAreReadAsTextOrParsed() throws IOException {
        Path file = Files.writeString(dir.resolve("foxes.txt"), TEXT);
        assertThat(template.requestBody("direct:text", file.toFile())).isEqualTo(SEGMENTS);
        assertThat(template.requestBody("direct:text", file)).isEqualTo(SEGMENTS);
        assertThat(template.requestBody("direct:parsed", file.toFile())).isEqualTo(SEGMENTS);
        assertThat(template.requestBody("direct:parsed", file)).isEqualTo(SEGMENTS);

        List<?> segments = template.requestBody("direct:segments", file.toFile(), List.class);
        assertThat(((TextSegment) segments.get(0)).metadata().getString(Document.FILE_NAME)).isEqualTo("foxes.txt");
    }

    @Test
    void aDocumentIsSplitAsItIsAndKeepsItsMetadata() {
        Document document = Document.from(TEXT, Metadata.from(Map.of("source", "fables", "index", "7")));
        List<?> segments = template.requestBody("direct:segments", document, List.class);
        assertThat(segments).hasSize(3);
        for (int i = 0; i < segments.size(); i++) {
            TextSegment segment = (TextSegment) segments.get(i);
            assertThat(segment.text()).isEqualTo(SEGMENTS.get(i));
            assertThat(segment.metadata().getString("source")).isEqualTo("fables");
            // LangChain4j numbers the segments: the index of the document is replaced
            assertThat(segment.metadata().getString("index")).isEqualTo(String.valueOf(i));
        }
        // the parser is not used for a document
        assertThat(template.requestBody("direct:failing", document)).isEqualTo(SEGMENTS);
    }

    @Test
    void anInMemoryStreamCacheCanBeReadAgainAfterAFailure() {
        failingOnce.reset();
        InputStreamCache cache = new InputStreamCache(TEXT.getBytes(StandardCharsets.UTF_8));
        Exchange failed = template.send("direct:failingOnce", e -> e.getMessage().setBody(cache));
        assertThat(failed.getException()).hasMessage("failed once");
        assertThat(template.requestBody("direct:failingOnce", cache)).isEqualTo(SEGMENTS);
    }

    @Test
    void theChunkerReadsACopyOfAStreamCacheAndDoesNotMoveTheBody() throws Exception {
        // the processor called directly, without the resets of the stream cache that Camel does around a route and
        // before a redelivery
        ChunkerProcessor text = new ChunkerProcessor("recursive", DocumentSplitters.recursive(32, 14), null, false);
        ChunkerProcessor rewinding
                = new ChunkerProcessor("recursive", DocumentSplitters.recursive(32, 14), new RewindingParser(), false);
        Path spooled = Files.writeString(dir.resolve("position.tmp"), TEXT);
        for (StreamCache cache : List.of(new InputStreamCache(TEXT.getBytes(StandardCharsets.UTF_8)),
                new FileInputStreamCache(spooled.toFile()))) {
            InputStream body = (InputStream) cache;
            try {
                assertThat(read(body, 4)).isEqualTo("One ");
                Exchange exchange = new DefaultExchange(context);
                exchange.getMessage().setBody(cache);

                // the whole content, from its start, and the body is still where it was
                assertThat(text.readDocument(exchange).text()).as(cache.getClass().getSimpleName()).isEqualTo(TEXT);
                assertThat(read(body, 4)).isEqualTo("red ");

                // a parser that reads, rewinds and closes its stream, and fails, does not move the body either
                assertThatThrownBy(() -> rewinding.readDocument(exchange)).hasMessage("rewound and failed");
                assertThat(read(body, 5)).isEqualTo("fox. ");
            } finally {
                body.close();
            }
        }
    }

    @Test
    void anyOtherStreamCacheIsReadWithWriteToFromItsStart() throws Exception {
        ChunkerProcessor text = new ChunkerProcessor("recursive", DocumentSplitters.recursive(32, 14), null, false);
        // what stream caching makes of a ByteArrayInputStream, whose first copy would start at its position, and a cache
        // whose copy would hold resources of its own: neither is copied, both are read whole
        ByteArrayInputStreamCache wrapper
                = new ByteArrayInputStreamCache(new ByteArrayInputStream(TEXT.getBytes(StandardCharsets.UTF_8)));
        NotToCopyCache notToCopy = new NotToCopyCache(TEXT);
        for (StreamCache cache : List.<StreamCache> of(wrapper, notToCopy)) {
            assertThat(read((InputStream) cache, 4)).isEqualTo("One ");
            Exchange exchange = new DefaultExchange(context);
            exchange.getMessage().setBody(cache);
            assertThat(text.readDocument(exchange).text()).as(cache.getClass().getSimpleName()).isEqualTo(TEXT);
            // reset afterwards, for the error handler or a redelivery
            assertThat(read((InputStream) cache, 4)).isEqualTo("One ");
        }
        assertThat(notToCopy.copied).isFalse();
    }

    private static String read(InputStream stream, int length) throws IOException {
        return new String(stream.readNBytes(length), StandardCharsets.UTF_8);
    }

    @Test
    void aStreamCacheThatIsNotAStreamIsReadWithWriteTo() {
        StreamCache cache = new WriteToOnlyCache(TEXT);
        assertThat(template.requestBody("direct:text", cache)).isEqualTo(SEGMENTS);
        assertThat(template.requestBody("direct:parsed", cache)).isEqualTo(SEGMENTS);
    }

    @Test
    void aByteBufferIsReadFromItsPosition() {
        byte[] prefix = "IGNORED PREFIX ".getBytes(StandardCharsets.UTF_8);
        byte[] text = TEXT.getBytes(StandardCharsets.UTF_8);
        ByteBuffer buffer = ByteBuffer.allocate(prefix.length + text.length).put(prefix).put(text);
        buffer.flip();
        buffer.position(prefix.length);
        assertThat(template.requestBody("direct:text", buffer)).isEqualTo(SEGMENTS);
        assertThat(template.requestBody("direct:parsed", buffer)).isEqualTo(SEGMENTS);
        // the buffer is not consumed
        assertThat(buffer.position()).isEqualTo(prefix.length);
    }

    @Test
    void aResumedFileIsParsedFromItsOffset() throws IOException {
        String prefix = "ALREADY CONSUMED ";
        Path file = Files.writeString(dir.resolve("resumed.txt"), prefix + TEXT);
        GenericFile<File> resumed = genericFile(file.toFile());
        resumed.updateLastOffsetValue((long) prefix.length());
        assertThat(template.requestBody("direct:parsed", resumed)).isEqualTo(SEGMENTS);

        GenericFile<File> pastTheEnd = genericFile(file.toFile());
        pastTheEnd.updateLastOffsetValue(Files.size(file) + 1);
        Exchange exchange = template.send("direct:parsed", e -> e.getMessage().setBody(pastTheEnd));
        assertThat(exchange.getException()).isInstanceOf(EOFException.class);
    }

    @Test
    void theFileOfTheExchangeNamesItsContent() throws IOException {
        // the exchange of a file consumer whose body is the content of the file, such as the stream cache that stream
        // caching makes of the stream of an FTP download (streamDownload=true)
        GenericFile<File> file = genericFile(Files.writeString(dir.resolve("manual.txt"), TEXT).toFile());
        for (Object body : List.of(new InputStreamCache(TEXT.getBytes(StandardCharsets.UTF_8)),
                TEXT.getBytes(StandardCharsets.UTF_8), TEXT)) {
            List<?> segments = template.send("direct:segments", e -> {
                e.setProperty(ExchangePropertyKey.FILE_EXCHANGE_FILE, file);
                e.getMessage().setHeader(Exchange.FILE_NAME_ONLY, "manual.txt");
                e.getMessage().setBody(body);
            }).getMessage().getBody(List.class);
            assertThat(segments).as(body.getClass().getSimpleName()).isNotEmpty().allSatisfy(
                    s -> assertThat(((TextSegment) s).metadata().getString(Document.FILE_NAME)).isEqualTo("manual.txt"));
        }

        // not from a file consumer, such as the bytes of the AWS S3 consumer: no file name
        List<?> segments = template.requestBody("direct:segments", TEXT.getBytes(StandardCharsets.UTF_8), List.class);
        assertThat(((TextSegment) segments.get(0)).metadata().containsKey(Document.FILE_NAME)).isFalse();
    }

    @Test
    void theFileOfTheExchangeDoesNotNameAMessageThatLostItsName() throws IOException {
        // the file of the exchange names the body only while the message carries the name of that file
        GenericFile<File> file = genericFile(Files.writeString(dir.resolve("other.txt"), TEXT).toFile());
        for (String header : Arrays.asList(null, "manual.txt")) {
            List<?> segments = template.send("direct:segments", e -> {
                e.setProperty(ExchangePropertyKey.FILE_EXCHANGE_FILE, file);
                e.getMessage().setHeader(Exchange.FILE_NAME_ONLY, header);
                e.getMessage().setBody(TEXT);
            }).getMessage().getBody(List.class);
            assertThat(segments).as("header %s", header).isNotEmpty().allSatisfy(
                    s -> assertThat(((TextSegment) s).metadata().containsKey(Document.FILE_NAME)).isFalse());
        }

        // the file itself as the body is named after the file, whatever the header says
        List<?> segments = template.send("direct:segments", e -> {
            e.getMessage().setHeader(Exchange.FILE_NAME_ONLY, "manual.txt");
            e.getMessage().setBody(file);
        }).getMessage().getBody(List.class);
        assertThat(segments).isNotEmpty().allSatisfy(
                s -> assertThat(((TextSegment) s).metadata().getString(Document.FILE_NAME)).isEqualTo("other.txt"));
    }

    private static GenericFile<File> genericFile(File file) {
        GenericFile<File> genericFile = new GenericFile<>();
        genericFile.setFile(file);
        genericFile.setFileName(file.getName());
        genericFile.setFileNameOnly(file.getName());
        genericFile.setAbsoluteFilePath(file.getAbsolutePath());
        return genericFile;
    }

    @Test
    void textIsNotParsed() {
        assertThat(template.requestBody("direct:failing", TEXT)).isEqualTo(SEGMENTS);
    }

    @Test
    void anObjectThatIsNotTextFailsInsteadOfSplittingItsToString() {
        Exchange exchange = template.send("direct:text", e -> e.getMessage().setBody(new Order()));
        assertThat(exchange.getException()).isInstanceOf(InvalidPayloadException.class)
                .hasMessageContaining("the chunker reads text, bytes, a stream, a file or a LangChain4j Document");
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:text").chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).end());
                from("direct:segments")
                        .chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).textSegments().end());
                from("direct:parsed")
                        .chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).parser("#textParser").end());
                from("direct:failing")
                        .chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).parser("#failingParser").end());
                from("direct:streamText").streamCache(false)
                        .chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).end());
                from("direct:streamParsed").streamCache(false)
                        .chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).parser("#textParser").end());
                from("direct:streamFailing").streamCache(false)
                        .chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).parser("#failingParser").end());
                from("direct:failingOnce")
                        .chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).parser("#failingOnce").end());
            }
        };
    }

    /** A stream that tells whether it was closed. */
    private static final class TrackingStream extends ByteArrayInputStream {
        private boolean closed;

        TrackingStream(String text) {
            super(text.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }

    /** Reads a few bytes and fails the first time, then reads the whole stream as text. */
    private static final class FailingOnceParser implements DocumentParser {
        private final AtomicBoolean failed = new AtomicBoolean();

        void reset() {
            failed.set(false);
        }

        @Override
        public Document parse(InputStream stream) {
            try {
                if (failed.compareAndSet(false, true)) {
                    // reads a prefix and marks there: a retry must still get the whole content
                    stream.readNBytes(5);
                    stream.mark(100);
                    stream.readNBytes(3);
                    throw new IllegalStateException("failed once");
                }
                return Document.from(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /** Reads a little of its stream, rewinds it, closes it and fails. */
    private static final class RewindingParser implements DocumentParser {
        @Override
        public Document parse(InputStream stream) {
            try {
                stream.readNBytes(8);
                stream.reset();
                stream.close();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            throw new IllegalStateException("rewound and failed");
        }
    }

    /** A stream cache whose copy the chunker must not use. */
    private static final class NotToCopyCache extends ByteArrayInputStream implements StreamCache {
        private volatile boolean copied;

        NotToCopyCache(String text) {
            super(text.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public synchronized void reset() {
            super.reset();
        }

        @Override
        public void writeTo(OutputStream os) throws IOException {
            os.write(buf, 0, count);
        }

        @Override
        public StreamCache copy(Exchange exchange) {
            copied = true;
            return new NotToCopyCache("not the content");
        }

        @Override
        public boolean inMemory() {
            return true;
        }

        @Override
        public long length() {
            return count;
        }

        @Override
        public long position() {
            return pos;
        }
    }

    /** A stream cache that is neither a stream nor a reader, whose toString() is not its content. */
    private static final class WriteToOnlyCache implements StreamCache {
        private final byte[] content;

        WriteToOnlyCache(String text) {
            this.content = text.getBytes(StandardCharsets.UTF_8);
        }

        @Override
        public void reset() {
        }

        @Override
        public void writeTo(OutputStream os) throws IOException {
            os.write(content);
        }

        @Override
        public StreamCache copy(Exchange exchange) {
            return this;
        }

        @Override
        public boolean inMemory() {
            return true;
        }

        @Override
        public long length() {
            return content.length;
        }

        @Override
        public long position() {
            return 0;
        }

        @Override
        public String toString() {
            return "not the content";
        }
    }

    /** A body that is not text. */
    private static final class Order {
    }
}
