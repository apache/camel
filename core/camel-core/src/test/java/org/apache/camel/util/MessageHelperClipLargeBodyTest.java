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
package org.apache.camel.util;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import org.apache.camel.Exchange;
import org.apache.camel.StreamCache;
import org.apache.camel.component.file.GenericFile;
import org.apache.camel.converter.stream.FileInputStreamCache;
import org.apache.camel.converter.stream.InputStreamCache;
import org.apache.camel.converter.stream.ReaderCache;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.util.json.JsonObject;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that {@link MessageHelper} reads only the start of a large body that it clips.
 */
class MessageHelperClipLargeBodyTest {

    private static final int LARGE = 300_000;

    @TempDir
    private Path dir;

    private DefaultCamelContext context;
    private Exchange exchange;

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
        context.start();
        exchange = new DefaultExchange(context);
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    @Test
    void readsOnlyTheStartOfStreamCache() {
        long length = 3L * Integer.MAX_VALUE;
        GeneratedStreamCache cache = new GeneratedStreamCache(length, length);

        assertThat(extract(cache, 1000))
                .isEqualTo("a".repeat(1000) + "... [Body clipped after 1000 chars, total size is " + length + " bytes]");
        assertThat(cache.read).isLessThan(20_000);
        assertThat(cache.closed).isTrue();
        assertThat(cache.reset).isTrue();
    }

    @Test
    void dumpReadsOnlyTheStartOfStreamCache() {
        long length = 3L * Integer.MAX_VALUE;
        exchange.getMessage().setBody(new GeneratedStreamCache(length, length));
        String clipped = "a".repeat(10) + "... [Body clipped after 10 chars, total size is " + length + " bytes]";

        JsonObject json
                = MessageHelper.dumpAsJSonObject(exchange.getMessage(), false, false, true, true, false, true, 10);
        assertThat(json.getMap("message").get("body"))
                .asInstanceOf(InstanceOfAssertFactories.MAP)
                .containsEntry("value", clipped)
                .containsEntry("size", length);
        assertThat(MessageHelper.dumpAsXml(exchange.getMessage(), false, false, true, 0, true, false, true, 10))
                .contains(">" + clipped + "</body>");
    }

    @Test
    void streamCacheOfUnknownLength() {
        assertThat(extract(new GeneratedStreamCache(Long.MAX_VALUE, 0), 10))
                .isEqualTo("aaaaaaaaaa... [Body clipped after 10 chars]");
        assertThat(extract(new GeneratedStreamCache(10, 0), 10)).isEqualTo("aaaaaaaaaa");
        assertThat(extract(new GeneratedStreamCache(0, 0), 10)).isEmpty();
        assertThat(extract(new GeneratedStreamCache(0, 0), Integer.MAX_VALUE)).isEmpty();
    }

    @Test
    void streamCacheIsResetWhenReadFails() {
        GeneratedStreamCache cache = new GeneratedStreamCache(LARGE, LARGE);
        cache.failAt = 0;

        assertThat(extract(cache, 1000)).isEqualTo(cache.toString());
        assertThat(cache.closed).isTrue();
        assertThat(cache.reset).isTrue();
    }

    @Test
    void spooledStreamCacheCanBeReadAgain() throws Exception {
        File file = write("b".repeat(LARGE), StandardCharsets.UTF_8).toFile();
        FileInputStreamCache cache = new FileInputStreamCache(file);

        assertThat(extract(cache, 3)).isEqualTo("bbb... [Body clipped after 3 chars, total size is 300000 bytes]");
        assertThat(cache.readAllBytes()).hasSize(LARGE);
        cache.close();
    }

    @Test
    void readerCacheTellsItsLengthInChars() {
        ReaderCache cache = new ReaderCache("\u20AC".repeat(LARGE));

        assertThat(extract(cache, 3)).isEqualTo("\u20AC\u20AC\u20AC... [Body clipped after 3 chars, total length is 300000]");
        assertThat(context.getTypeConverter().convertTo(String.class, exchange, cache)).hasSize(LARGE);
    }

    @Test
    void fileAndPath() throws Exception {
        Path path = write("c".repeat(LARGE), StandardCharsets.UTF_8);
        String expected = "ccc... [Body clipped after 3 chars, total size is 300000 bytes]";

        assertThat(extract(path, 3)).isEqualTo(expected);
        assertThat(extract(path.toFile(), 3)).isEqualTo(expected);
        assertThat(extract(genericFile(path.toFile(), path.toFile()), 3)).isEqualTo(expected);
        // such as a remote file that is downloaded to a local work directory
        assertThat(extract(genericFile("remote", path.toFile()), 3)).isEqualTo(expected);
    }

    @Test
    void usesTheCharsetOfTheTypeConverter() throws Exception {
        Path path = write("\u00E6".repeat(LARGE), StandardCharsets.ISO_8859_1);
        String expected = "\u00E6\u00E6\u00E6... [Body clipped after 3 chars, total size is 300000 bytes]";

        GenericFile<Object> file = genericFile(path.toFile(), path.toFile());
        file.setCharset("ISO-8859-1");
        assertThat(extract(file, 3)).isEqualTo(expected);

        // not valid as UTF-8: a path gets replacement characters, and the conversion of a generic file fails
        assertThat(extract(path, 3)).startsWith("\uFFFD\uFFFD\uFFFD... [Body clipped");
        file.setCharset(null);
        assertThat(extract(file, 1000)).isEqualTo(file.toString());

        exchange.getIn().setHeader(Exchange.CHARSET_NAME, "ISO-8859-1");
        assertThat(extract(path, 3)).isEqualTo(expected);
        assertThat(extract(path.toFile(), 3)).isEqualTo(expected);
        assertThat(extract(file, 3)).isEqualTo(expected);
        assertThat(extract(new InputStreamCache(Files.readAllBytes(path)), 3)).isEqualTo(expected);
    }

    @Test
    void otherBodiesAreConvertedAsAWhole() throws Exception {
        String expected = "ddd... [Body clipped after 3 chars, total length is ";
        Path path = write("d".repeat(1000), StandardCharsets.UTF_8);

        // not large
        assertThat(extract(path, 3)).isEqualTo(expected + "1000]");
        assertThat(extract(new InputStreamCache(Files.readAllBytes(path)), 3)).isEqualTo(expected + "1000]");
        assertThat(extract(path, 1000)).isEqualTo("d".repeat(1000));
        // large, but not a stream cache or a file
        assertThat(extract("d".repeat(LARGE), 3)).isEqualTo(expected + "300000]");
        assertThat(extract(new ByteArrayInputStream("d".repeat(LARGE).getBytes()), 3)).isEqualTo(expected + "300000]");
        // no limit
        assertThat(extract(new InputStreamCache(new byte[LARGE]), 0)).hasSize(LARGE);
    }

    private String extract(Object body, int maxChars) {
        return MessageHelper.extractValueForLogging(body, exchange.getMessage(), true, true, maxChars);
    }

    private Path write(String text, Charset charset) throws IOException {
        return Files.write(dir.resolve("body.txt"), text.getBytes(charset));
    }

    private static GenericFile<Object> genericFile(Object file, Object body) {
        GenericFile<Object> answer = new GenericFile<>();
        answer.setFileName("body.txt");
        answer.setFile(file);
        answer.setBody(body);
        return answer;
    }

    /**
     * A stream cache that generates its content, and fails when much more is read than a clipped text needs.
     */
    private static final class GeneratedStreamCache extends InputStream implements StreamCache {

        private final long size;
        private final long length;
        private long failAt = 1_000_000;
        private long read;
        private boolean closed;
        private boolean reset;

        private GeneratedStreamCache(long size, long length) {
            this.size = size;
            this.length = length;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) == -1 ? -1 : one[0];
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (read >= failAt) {
                throw new IOException("Read too much: " + read);
            }
            if (read >= size) {
                return -1;
            }
            int n = (int) Math.min(len, size - read);
            Arrays.fill(b, off, off + n, (byte) 'a');
            read += n;
            return n;
        }

        @Override
        public void close() {
            closed = true;
        }

        @Override
        public void reset() {
            reset = true;
        }

        @Override
        public void writeTo(OutputStream os) throws IOException {
            transferTo(os);
        }

        @Override
        public StreamCache copy(Exchange exchange) {
            return null;
        }

        @Override
        public boolean inMemory() {
            return false;
        }

        @Override
        public long length() {
            return length;
        }

        @Override
        public long position() {
            return -1;
        }
    }
}
