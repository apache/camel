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
package org.apache.camel.component.scp;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Random;

import org.apache.camel.Exchange;
import org.apache.camel.component.file.GenericFileOperationFailedException;
import org.apache.camel.component.file.remote.RemoteFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The scp protocol sends the length of the file before its content: the producer must take it from the body when it is
 * known, without copying the body into memory first, and send exactly that many bytes.
 */
public class ScpProduceLengthTest extends ScpServerTestSupport {

    public ScpProduceLengthTest() {
        // the host key is not verified, so the known hosts file that other tests share is not written
        super(false);
    }

    // 4 times the default channel window of the SSH server (2 MiB), so the server must have started writing the file
    // before the producer is done reading the body
    private static final int LARGE = 8 * 1024 * 1024;
    private static final int SMALL = 3 * 1024 * 1024;

    @TempDir
    Path tempDir;

    @Test
    public void testKnownLengthStreamIsSentWhileItIsRead() throws Exception {
        assumeTrue(isSetupComplete());
        byte[] data = randomBytes(LARGE);
        Path target = Paths.get(getScpPath(), "known.bin");

        RemoteFileProbe body = new RemoteFileProbe(data, target);
        template.sendBodyAndHeader(scpUri(), body, Exchange.FILE_NAME, "known.bin");

        assertTrue(body.remoteFileExistedAtEnd, "the file is sent while the body is read, not after");
        assertArrayEquals(data, Files.readAllBytes(target));
    }

    @Test
    public void testFile() throws Exception {
        assumeTrue(isSetupComplete());
        byte[] data = randomBytes(SMALL);
        File file = Files.write(tempDir.resolve("source.bin"), data).toFile();

        template.sendBodyAndHeader(scpUri(), file, Exchange.FILE_NAME, "file.bin");

        assertArrayEquals(data, Files.readAllBytes(Paths.get(getScpPath(), "file.bin")));
    }

    @Test
    public void testStreamOfUnknownLength() throws Exception {
        assumeTrue(isSetupComplete());
        byte[] data = randomBytes(SMALL);
        InputStream body = new OneShotStream(data);

        template.sendBodyAndHeader(scpUri(), body, Exchange.FILE_NAME, "unknown.bin");

        assertArrayEquals(data, Files.readAllBytes(Paths.get(getScpPath(), "unknown.bin")));
    }

    @Test
    public void testFileReadByFileConsumer() throws Exception {
        assumeTrue(isSetupComplete());
        byte[] data = randomBytes(SMALL);
        Files.write(tempDir.resolve("consumed.bin"), data);

        sendConsumedFile("file:" + tempDir + "?noop=true&fileName=consumed.bin", "consumed.bin");

        assertArrayEquals(data, Files.readAllBytes(Paths.get(getScpPath(), "consumed.bin")));
    }

    @Test
    public void testFileReadByFileConsumerWithCharset() throws Exception {
        assumeTrue(isSetupComplete());
        // the file consumer converts the file from ISO-8859-1 to the JVM default charset, so the bytes sent are more
        // than the size of the file
        String text = "Grüße aus Zürich: àéîõü ".repeat(1000);
        Files.writeString(tempDir.resolve("latin1.txt"), text, StandardCharsets.ISO_8859_1);

        sendConsumedFile("file:" + tempDir + "?noop=true&fileName=latin1.txt&charset=ISO-8859-1", "latin1.txt");

        assertArrayEquals(text.getBytes(Charset.defaultCharset()),
                Files.readAllBytes(Paths.get(getScpPath(), "latin1.txt")));
    }

    @Test
    public void testRemoteFileIsLoadedOnce() throws Exception {
        assumeTrue(isSetupComplete());
        byte[] data = randomBytes(SMALL);
        // a remote file that loads its content when its body is asked for, as an SmbFile does
        LazyRemoteFile file = new LazyRemoteFile(data);

        template.sendBodyAndHeader(scpUri(), file, Exchange.FILE_NAME, "remote.bin");

        assertEquals(1, file.loads, "the remote file is loaded once, to send it");
        assertArrayEquals(data, Files.readAllBytes(Paths.get(getScpPath(), "remote.bin")));
    }

    @Test
    public void testStreamShorterThanItsLengthFails() {
        assumeTrue(isSetupComplete());
        // reports 10 bytes more than it has
        InputStream body = new LengthMismatchStream(randomBytes(SMALL), 10);

        Exchange exchange = send(body, "shorter.bin");

        assertLengthMismatch(exchange, "The body has " + SMALL + " bytes, but its length is " + (SMALL + 10) + " bytes");
    }

    @Test
    public void testStreamLongerThanItsLengthFails() {
        assumeTrue(isSetupComplete());
        // reports 10 bytes less than it has
        InputStream body = new LengthMismatchStream(randomBytes(SMALL), -10);

        Exchange exchange = send(body, "longer.bin");

        assertLengthMismatch(exchange, "The body has more bytes than its length of " + (SMALL - 10) + " bytes");
    }

    private static void assertLengthMismatch(Exchange exchange, String message) {
        GenericFileOperationFailedException e
                = assertInstanceOf(GenericFileOperationFailedException.class, exchange.getException());
        IOException cause = assertInstanceOf(IOException.class, e.getCause());
        assertEquals(message, cause.getMessage());
    }

    private Exchange send(InputStream body, String fileName) {
        return template.send(scpUri(), e -> {
            e.getIn().setBody(body);
            e.getIn().setHeader(Exchange.FILE_NAME, fileName);
        });
    }

    private void sendConsumedFile(String fileUri, String fileName) {
        Exchange consumed = consumer.receive(fileUri, 10000);
        assertNotNull(consumed, "the file consumer must pick up the file");
        try {
            template.sendBodyAndHeader(scpUri(), consumed.getIn().getBody(), Exchange.FILE_NAME, fileName);
        } finally {
            consumer.doneUoW(consumed);
        }
    }

    private String scpUri() {
        return getScpUri() + "?username=admin&password=admin&useUserKnownHostsFile=false";
    }

    private static byte[] randomBytes(int size) {
        byte[] data = new byte[size];
        new Random(size).nextBytes(data);
        return data;
    }

    /**
     * A stream of known length (from available()) that records whether the remote file exists when it is read to the
     * end.
     */
    private static final class RemoteFileProbe extends ByteArrayInputStream {
        private final Path target;
        private boolean endReached;
        private boolean remoteFileExistedAtEnd;

        RemoteFileProbe(byte[] data, Path target) {
            super(data);
            this.target = target;
        }

        @Override
        public synchronized int read() {
            int answer = super.read();
            if (answer == -1) {
                atEnd();
            }
            return answer;
        }

        @Override
        public synchronized int read(byte[] b, int off, int len) {
            int answer = super.read(b, off, len);
            if (answer == -1) {
                atEnd();
            }
            return answer;
        }

        private void atEnd() {
            if (!endReached) {
                endReached = true;
                remoteFileExistedAtEnd = Files.exists(target);
            }
        }
    }

    /**
     * A remote file whose content is loaded each time its body is asked for, and not kept.
     */
    private static final class LazyRemoteFile extends RemoteFile<Object> {
        private final byte[] data;
        private int loads;

        LazyRemoteFile(byte[] data) {
            this.data = data;
            setFile(new Object());
            setFileName("remote.bin");
            setFileLength(data.length);
        }

        @Override
        public Object getBody() {
            loads++;
            return new ByteArrayInputStream(data);
        }
    }

    /**
     * A stream that can be read only once and whose length is unknown.
     */
    private static final class OneShotStream extends InputStream {
        private final byte[] data;
        private int pos;

        OneShotStream(byte[] data) {
            this.data = data;
        }

        @Override
        public int read() {
            return pos < data.length ? data[pos++] & 0xff : -1;
        }

        @Override
        public int read(byte[] b, int off, int len) {
            if (pos >= data.length) {
                return -1;
            }
            int n = Math.min(len, data.length - pos);
            System.arraycopy(data, pos, b, off, n);
            pos += n;
            return n;
        }
    }

    /**
     * A stream of known length (from available()) whose length is off by the given number of bytes.
     */
    private static final class LengthMismatchStream extends ByteArrayInputStream {
        private final int difference;

        LengthMismatchStream(byte[] data, int difference) {
            super(data);
            this.difference = difference;
        }

        @Override
        public synchronized int available() {
            return Math.max(0, super.available() + difference);
        }
    }
}
