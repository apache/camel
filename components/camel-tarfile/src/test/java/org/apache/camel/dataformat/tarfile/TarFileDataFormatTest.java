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
package org.apache.camel.dataformat.tarfile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.builder.NotifyBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.dataformat.tarfile.TarUtils.EntryMetadata;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.StreamCachingStrategy;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.commons.compress.archivers.ArchiveStreamFactory;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.apache.camel.Exchange.FILE_NAME;
import static org.apache.camel.dataformat.tarfile.TarUtils.TEXT;
import static org.apache.camel.dataformat.tarfile.TarUtils.getBytes;
import static org.apache.camel.dataformat.tarfile.TarUtils.getTaredText;
import static org.apache.camel.dataformat.tarfile.TarUtils.getTaredTextInFolder;
import static org.apache.camel.dataformat.tarfile.TarUtils.getTaredTexts;
import static org.apache.camel.dataformat.tarfile.TarUtils.toEntries;
import static org.apache.camel.test.junit6.TestSupport.deleteDirectory;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link TarFileDataFormat}.
 */
class TarFileDataFormatTest extends CamelTestSupport {

    private static final File TEST_DIR = new File("target/tar");
    private TarFileDataFormat tar;

    @Test
    void testTarWithoutFileName() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:tar");
        mock.expectedMessageCount(1);

        template.sendBody("direct:tar", TEXT);

        MockEndpoint.assertIsSatisfied(context);

        Exchange exchange = mock.getReceivedExchanges().get(0);
        assertEquals(exchange.getIn().getMessageId() + ".tar", exchange.getIn().getHeader(FILE_NAME));

        final byte[] resultArray = exchange.getIn().getBody(byte[].class);

        Map<String, EntryMetadata> tarData = toEntries(resultArray);
        assertTrue(tarData.containsKey(exchange.getIn().getMessageId()));

        EntryMetadata entryMetadata = tarData.get(exchange.getIn().getMessageId());
        assertEquals(TEXT.getBytes(StandardCharsets.UTF_8).length, entryMetadata.size);
        assertFalse(entryMetadata.isDirectory);
    }

    @Test
    void testTarOfSpooledBodyWithBlockCipher(@TempDir Path dir) throws Exception {
        // a block cipher writes its last block only when the output stream of the spool file is closed, so the body can be
        // written to the tar file only if that stream is closed first
        // the spool settings are read when the context starts, so this needs a context of its own
        try (CamelContext spooling = new DefaultCamelContext()) {
            StreamCachingStrategy strategy = spooling.getStreamCachingStrategy();
            strategy.setSpoolEnabled(true);
            strategy.setSpoolDirectory(dir.toFile());
            strategy.setSpoolThreshold(16);
            strategy.setSpoolCipher("AES/CBC/PKCS5Padding");
            spooling.start();
            Exchange exchange = new DefaultExchange(spooling);
            exchange.getIn().setHeader(FILE_NAME, "poem.txt");

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            new TarFileDataFormat().marshal(
                    exchange, new ByteArrayInputStream(TEXT.getBytes(StandardCharsets.UTF_8)), out);

            try (TarArchiveInputStream tis = new TarArchiveInputStream(new ByteArrayInputStream(out.toByteArray()))) {
                assertEquals("poem.txt", tis.getNextEntry().getName());
                assertEquals(TEXT, new String(tis.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }

    @Test
    void testTarWithFileName() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:tar");
        mock.expectedMessageCount(1);
        mock.expectedHeaderReceived(FILE_NAME, "poem.txt.tar");

        template.sendBodyAndHeader("direct:tar", TEXT, FILE_NAME, "poem.txt");

        MockEndpoint.assertIsSatisfied(context);

        Exchange exchange = mock.getReceivedExchanges().get(0);

        final byte[] convertedArray = exchange.getIn().getBody(byte[].class);

        Map<String, EntryMetadata> tarData = toEntries(convertedArray);
        assertTrue(tarData.containsKey("poem.txt"));

        EntryMetadata entryMetadata = tarData.get("poem.txt");
        assertEquals(TEXT.getBytes(StandardCharsets.UTF_8).length, entryMetadata.size);
        assertFalse(entryMetadata.isDirectory);
    }

    @Test
    void testTarWithPathElements() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:tar");
        mock.expectedMessageCount(1);
        mock.expectedHeaderReceived(FILE_NAME, "poem.txt.tar");

        template.sendBodyAndHeader("direct:tar", TEXT, FILE_NAME, "poems/poem.txt");

        MockEndpoint.assertIsSatisfied(context);

        Exchange exchange = mock.getReceivedExchanges().get(0);
        final byte[] convertedArray = exchange.getIn().getBody(byte[].class);

        Map<String, EntryMetadata> tarData = toEntries(convertedArray);
        assertTrue(tarData.containsKey("poem.txt"));

        EntryMetadata entryMetadata = tarData.get("poem.txt");
        assertEquals(TEXT.getBytes(StandardCharsets.UTF_8).length, entryMetadata.size);
        assertFalse(entryMetadata.isDirectory);
    }

    @Test
    void testTarWithPreservedPathElements() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:tar");
        mock.expectedMessageCount(1);
        mock.expectedHeaderReceived(FILE_NAME, "poem.txt.tar");

        tar.setPreservePathElements(true);

        template.sendBodyAndHeader("direct:tar", TEXT, FILE_NAME, "poems/poem.txt");

        MockEndpoint.assertIsSatisfied(context);

        Exchange exchange = mock.getReceivedExchanges().get(0);

        final byte[] convertedArray = exchange.getIn().getBody(byte[].class);

        Map<String, EntryMetadata> tarData = toEntries(convertedArray);
        assertTrue(tarData.containsKey("poems/"));
        assertTrue(tarData.containsKey("poems/poem.txt"));

        EntryMetadata entryFileMetadata = tarData.get("poems/poem.txt");
        assertEquals(TEXT.getBytes(StandardCharsets.UTF_8).length, entryFileMetadata.size);
        assertFalse(entryFileMetadata.isDirectory);

        EntryMetadata entryDirMetadata = tarData.get("poems/");
        assertTrue(entryDirMetadata.isDirectory);
    }

    @Test
    void testUntar() throws Exception {
        getMockEndpoint("mock:untar").expectedBodiesReceived(TEXT);
        getMockEndpoint("mock:untar").expectedHeaderReceived(FILE_NAME, "file");

        template.sendBody("direct:untar", getTaredText("file"));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void testUntarWithCorruptedTarFile() {
        final File body = new File("src/test/resources/data/corrupt.tar");

        assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:corruptUntar", body));
    }

    @Test
    void testTarAndUntar() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:tarAndUntar");
        mock.expectedMessageCount(1);

        template.sendBody("direct:tarAndUntar", TEXT);

        MockEndpoint.assertIsSatisfied(context);

        Exchange exchange = mock.getReceivedExchanges().get(0);
        assertEquals(exchange.getIn().getMessageId(), exchange.getIn().getHeader(FILE_NAME));
        assertEquals(TEXT, new String(exchange.getIn().getBody(byte[].class), StandardCharsets.UTF_8));
    }

    @Test
    void testTarToFileWithoutFileName() throws Exception {
        NotifyBuilder notify = new NotifyBuilder(context).whenDone(1).create();

        String[] files = TEST_DIR.list();
        assertTrue(files == null || files.length == 0);

        MockEndpoint mock = getMockEndpoint("mock:intercepted");
        mock.expectedMessageCount(1);

        template.sendBody("direct:tarToFile", TEXT);

        MockEndpoint.assertIsSatisfied(context);

        // use builder to ensure the exchange is fully done before we check for file exists
        assertTrue(notify.matches(5, TimeUnit.SECONDS));

        Exchange exchange = mock.getReceivedExchanges().get(0);
        File file = new File(TEST_DIR, exchange.getIn().getMessageId() + ".tar");
        assertTrue(file.exists());

        final byte[] resultArray = getBytes(file);

        Map<String, EntryMetadata> tarData = toEntries(resultArray);
        assertTrue(tarData.containsKey(exchange.getIn().getMessageId()));

        EntryMetadata entryMetadata = tarData.get(exchange.getIn().getMessageId());
        assertEquals(TEXT.getBytes(StandardCharsets.UTF_8).length, entryMetadata.size);
        assertFalse(entryMetadata.isDirectory);
    }

    @Test
    void testTarToFileWithFileName() throws Exception {
        NotifyBuilder notify = new NotifyBuilder(context).whenDone(1).create();

        MockEndpoint mock = getMockEndpoint("mock:tarToFile");
        mock.expectedMessageCount(1);

        File file = new File(TEST_DIR, "poem.txt.tar");
        assertFalse(file.exists());

        template.sendBodyAndHeader("direct:tarToFile", TEXT, FILE_NAME, "poem.txt");

        // just make sure the file is created
        mock.assertIsSatisfied();

        // use builder to ensure the exchange is fully done before we check for file exists
        assertTrue(notify.matches(5, TimeUnit.SECONDS));

        assertTrue(file.exists());

        final byte[] resultArray = getBytes(file);

        Map<String, EntryMetadata> tarData = toEntries(resultArray);
        assertTrue(tarData.containsKey("poem.txt"));

        EntryMetadata entryMetadata = tarData.get("poem.txt");
        assertEquals(TEXT.getBytes(StandardCharsets.UTF_8).length, entryMetadata.size);
        assertFalse(entryMetadata.isDirectory);

    }

    @Test
    void testDslTar() throws Exception {
        getMockEndpoint("mock:dslTar").expectedHeaderReceived(FILE_NAME, "poem.txt.tar");

        template.sendBodyAndHeader("direct:dslTar", TEXT, FILE_NAME, "poem.txt");

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void testDslUntar() throws Exception {
        getMockEndpoint("mock:dslUntar").expectedBodiesReceived(TEXT);
        getMockEndpoint("mock:dslUntar").expectedHeaderReceived(FILE_NAME, "test.txt");

        template.sendBody("direct:dslUntar", getTaredText("test.txt"));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void testUntarWithEmptyDirectorySupported() {
        deleteDirectory(new File("hello_out"));
        tar.setUsingIterator(true);
        tar.setAllowEmptyDirectory(true);
        template.sendBody("direct:untarWithEmptyDirectory", new File("src/test/resources/data/hello.tar"));
        assertTrue(Files.exists(Paths.get("hello_out/Configurations2")));
        deleteDirectory(new File("hello_out"));
    }

    @Test
    void testUntarWithEmptyDirectoryUnsupported() {
        deleteDirectory(new File("hello_out"));
        tar.setUsingIterator(true);
        tar.setAllowEmptyDirectory(false);
        template.sendBody("direct:untarWithEmptyDirectory", new File("src/test/resources/data/hello.tar"));
        assertFalse(Files.exists(Paths.get("hello_out/Configurations2")));
        deleteDirectory(new File("hello_out"));
    }

    @Test
    void testUnzipMaxDecompressedSize() throws Exception {
        final byte[] files = getTaredText("file");

        // We are only allowing 10 bytes to be decompressed, so we expect an error
        assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:untarMaxDecompressedSize", files));
    }

    @Test
    void testUntarMaxDecompressedSizeWithIterator() throws Exception {
        final byte[] files = getTaredText("file");

        // maxDecompressedSize must also be enforced in iterator/splitter mode
        assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:untarMaxDecompressedSizeIterator", files));
    }

    @Test
    void testUntarMaxDecompressedSizeWithSplitter() throws Exception {
        final byte[] files = getTaredText("file");

        // maxDecompressedSize must also be enforced via TarSplitter
        assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:tarSplitterMaxDecompressedSize", files));
    }

    @Test
    void testUntarWithFolderEntry() throws Exception {
        // CAMEL-26008: the folder entry of an archive of a folder with one file is not an entry of its own
        MockEndpoint mock = getMockEndpoint("mock:untar");
        mock.expectedBodiesReceived(TEXT);
        mock.expectedHeaderReceived(FILE_NAME, "poem.txt");

        template.sendBody("direct:untar", getTaredTextInFolder("poems/", "poems/poem.txt"));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void testUntarWithMoreThanOneFileEntry() throws Exception {
        final byte[] files = getTaredTexts("a.txt", "b.txt");

        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:untar", files));
        assertInstanceOf(IllegalStateException.class, e.getCause());
        assertEquals("Tar file has more than 1 entry.", e.getCause().getMessage());
    }

    @Test
    void testUntarIteratorSplitNotStreaming() throws Exception {
        // CAMEL-26004: a split that is not streaming takes all the entries before it processes them
        MockEndpoint mock = getMockEndpoint("mock:untarIteratorSplit");
        mock.expectedBodiesReceived(TEXT, TEXT);
        mock.expectedHeaderValuesReceivedInAnyOrder(TarIterator.TARFILE_ENTRY_NAME_HEADER, "a.txt", "b.txt");

        template.sendBody("direct:untarIteratorSplit", getTaredTexts("a.txt", "b.txt"));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void testUntarIteratorEntryFileLength() throws Exception {
        // CAMEL-26009: each entry has its own size, not the CamelFileLength of the archive
        MockEndpoint mock = getMockEndpoint("mock:untarIteratorSplit");
        mock.expectedMessageCount(1);
        mock.expectedHeaderReceived(Exchange.FILE_LENGTH, (long) TEXT.getBytes(StandardCharsets.UTF_8).length);

        template.sendBodyAndHeader("direct:untarIteratorSplit", getTaredText("poem.txt"), Exchange.FILE_LENGTH, 12345L);

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void testTarWithFileLengthHeaderSmallerThanBody() throws Exception {
        // CAMEL-26009: the body changed after a file consumer, so CamelFileLength is not its size
        assertTarOfText(TEXT, Map.of(FILE_NAME, "poem.txt", Exchange.FILE_LENGTH, 5L));
    }

    @Test
    void testTarWithFileLengthHeaderLargerThanBody() throws Exception {
        assertTarOfText(TEXT, Map.of(FILE_NAME, "poem.txt", Exchange.FILE_LENGTH, 100000L));
    }

    @Test
    void testTarFileWithFileLengthHeaderNotMatchingBody() throws Exception {
        File file = new File(TEST_DIR, "poem.txt");
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), TEXT.getBytes(StandardCharsets.UTF_8));
        assertTarOfText(file, Map.of(FILE_NAME, "poem.txt", Exchange.FILE_LENGTH, 5L));
    }

    private void assertTarOfText(Object body, Map<String, Object> headers) throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:tar");
        mock.expectedMessageCount(1);

        template.sendBodyAndHeaders("direct:tar", body, headers);

        MockEndpoint.assertIsSatisfied(context);

        byte[] tared = mock.getReceivedExchanges().get(0).getIn().getBody(byte[].class);
        try (TarArchiveInputStream tis = new TarArchiveInputStream(new ByteArrayInputStream(tared))) {
            TarArchiveEntry entry = tis.getNextEntry();
            assertEquals("poem.txt", entry.getName());
            assertEquals(TEXT.getBytes(StandardCharsets.UTF_8).length, entry.getSize());
            assertEquals(TEXT, new String(tis.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @AfterEach
    public void cleanOutputDirectory() {
        deleteDirectory(TEST_DIR);
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[1024];
        while (true) {
            try {
                int readCount = in.read(buffer);
                if (readCount < 0) {
                    break;
                }
                out.write(buffer, 0, readCount);
            } catch (IllegalStateException e) {
                //There is a change in TarArchiveInputStreamClass (since 1.20). It is possible to receive
                //IllegalStateException("No current tar entry") instead of result -1
                break;
            }
        }
    }

    private static void copy(InputStream in, File file) throws IOException {
        try (OutputStream out = new FileOutputStream(file)) {
            copy(in, out);
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                interceptSendToEndpoint("file:*").to("mock:intercepted");

                tar = new TarFileDataFormat();

                from("direct:tar").marshal(tar).to("mock:tar");
                from("direct:untar").unmarshal(tar).to("mock:untar");
                from("direct:untarWithEmptyDirectory").unmarshal(tar)
                        .split(bodyAs(Iterator.class))
                        //.streaming()
                        //.to("file:hello_out?autoCreate=true")
                        .process(new Processor() {
                            @Override
                            public void process(Exchange exchange) throws Exception {
                                InputStream is = new FileInputStream("src/test/resources/data/hello.tar");

                                TarArchiveEntry entry
                                        // CamelFileName is now the stripped basename (Tar Slip prevention); rebuild structure from the full entry name
                                        = new TarArchiveEntry(
                                                (String) exchange.getIn().getHeader(TarIterator.TARFILE_ENTRY_NAME_HEADER));
                                File outputFile = new File("hello_out", entry.getName());
                                if (entry.isDirectory()) {
                                    outputFile.mkdirs();
                                } else {
                                    outputFile.getParentFile().mkdirs();
                                    try (TarArchiveInputStream debInputStream
                                            = new ArchiveStreamFactory().createArchiveInputStream("tar",
                                                    is)) {
                                        copy(debInputStream, outputFile);
                                    }
                                }
                            }
                        })
                        .end();
                from("direct:tarAndUntar").marshal(tar).unmarshal(tar).to("mock:tarAndUntar");
                from("direct:tarToFile").marshal(tar).to("file:" + TEST_DIR.getPath()).to("mock:tarToFile");
                from("direct:dslTar").marshal(tar).to("mock:dslTar");
                from("direct:dslUntar").unmarshal(tar).to("mock:dslUntar");
                from("direct:corruptUntar").unmarshal(tar).to("mock:corruptUntar");

                TarFileDataFormat iteratorTar = new TarFileDataFormat();
                iteratorTar.setUsingIterator(true);
                from("direct:untarIteratorSplit").unmarshal(iteratorTar)
                        .split(body())
                            .to("mock:untarIteratorSplit")
                        .end();

                TarFileDataFormat maxDecompressedSizeTar = new TarFileDataFormat();
                // Only allow 10 bytes to be decompressed
                maxDecompressedSizeTar.setMaxDecompressedSize(10L);
                from("direct:untarMaxDecompressedSize").unmarshal(maxDecompressedSizeTar).to("mock:untar");

                TarFileDataFormat maxDecompSizeIterTar = new TarFileDataFormat();
                maxDecompSizeIterTar.setUsingIterator(true);
                maxDecompSizeIterTar.setMaxDecompressedSize(10L);
                from("direct:untarMaxDecompressedSizeIterator")
                        .unmarshal(maxDecompSizeIterTar)
                        .split(bodyAs(Iterator.class)).streaming()
                            .to("mock:untarMaxDecompressedSizeIterator")
                        .end();

                TarSplitter tarSplitter = new TarSplitter();
                tarSplitter.setMaxDecompressedSize(10L);
                from("direct:tarSplitterMaxDecompressedSize")
                        .split(tarSplitter).streaming()
                            .to("mock:tarSplitterMaxDecompressedSize")
                        .end();
            }
        };
    }
}
