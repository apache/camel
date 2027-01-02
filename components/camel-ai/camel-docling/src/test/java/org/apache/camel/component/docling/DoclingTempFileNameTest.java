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
package org.apache.camel.component.docling;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import com.sun.net.httpserver.HttpServer;
import org.apache.camel.Exchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-29156: the temp file of a document that is the message body has the name of the CamelFileName header, as
 * Docling takes the format of a text document from it, but nothing else of the header, which the sender of the message
 * can set.
 */
class DoclingTempFileNameTest extends CamelTestSupport {

    private static final String DOCUMENT = "# Hello";

    @TempDir
    Path tempDir;

    private final AtomicReference<String> filename = new AtomicReference<>();
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    static Stream<Object> bodies() {
        return Stream.of(DOCUMENT, DOCUMENT.getBytes(StandardCharsets.UTF_8),
                new ByteArrayInputStream(DOCUMENT.getBytes(StandardCharsets.UTF_8)));
    }

    @ParameterizedTest
    @MethodSource("bodies")
    void theNameOfTheHeaderIsSentToTheServer(Object body) throws Exception {
        startServer("text/markdown");

        Exchange exchange = send("CONVERT_TO_MARKDOWN", body, "inbox/notes.md");

        assertThat(exchange.getException()).isNull();
        assertThat(filename.get()).isEqualTo("notes.md");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", "..", "inbox/" })
    void theNameIsGeneratedWithoutAUsableHeader(String name) throws Exception {
        startServer("text/markdown");

        Exchange exchange = send("CONVERT_TO_MARKDOWN", DOCUMENT, name);

        assertThat(exchange.getException()).isNull();
        assertThat(filename.get()).matches("docling-\\d+\\.tmp");
    }

    @Test
    void theMetadataHasTheNameAndTypeOfTheDocument() throws Exception {
        startServer("application/pdf");

        Exchange exchange = send("EXTRACT_METADATA", DOCUMENT, "report.docx");

        assertThat(exchange.getMessage().getHeader(DoclingHeaders.METADATA_FILE_NAME)).isEqualTo("report.docx");
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.METADATA_DOCUMENT_TYPE)).isEqualTo("DOCX");
    }

    @Test
    void theMetadataHasTheTypeOfTheMimeTypeWithoutAName() throws Exception {
        startServer("application/pdf");

        Exchange exchange = send("EXTRACT_METADATA", DOCUMENT, null);

        assertThat(exchange.getMessage().getHeader(DoclingHeaders.METADATA_DOCUMENT_TYPE)).isEqualTo("PDF");
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void twoDocumentsOfTheSameNameDoNotOverwriteTheOutputOfEachOther() throws Exception {
        // a stand-in for the docling CLI: copies the input (the last argument) into the directory given by --output
        Path docling = tempDir.resolve("docling");
        Files.writeString(docling, """
                #!/bin/sh
                out=""
                prev=""
                for arg in "$@"; do
                  if [ "$prev" = "--output" ]; then out="$arg"; fi
                  prev="$arg"
                done
                name=$(basename "$prev")
                cp "$prev" "$out/${name%.*}.md"
                echo "$name" >> "$(dirname "$0")/names"
                """);
        Files.setPosixFilePermissions(docling, PosixFilePermissions.fromString("rwx------"));
        Path output = Files.createDirectory(tempDir.resolve("output"));
        String uri = "docling:convert?operation=CONVERT_TO_MARKDOWN&doclingCommand=" + docling
                     + "&outputBaseDirectory=" + tempDir;

        for (String body : List.of("first", "second")) {
            String file = template.requestBodyAndHeaders(uri, body,
                    Map.of(Exchange.FILE_NAME, "notes.adoc", DoclingHeaders.OUTPUT_FILE_PATH, output.toString()),
                    String.class);
            assertThat(Path.of(file)).hasParent(output).hasContent(body);
        }
        try (Stream<Path> files = Files.list(output)) {
            assertThat(files).hasSize(2);
        }
        // the extension is still the one of the document
        assertThat(Files.readAllLines(tempDir.resolve("names"))).hasSize(2)
                .allMatch(name -> name.matches("docling-\\d+\\.adoc"));

        // the output goes to a directory of its own without the header
        template.requestBodyAndHeader(uri + "&contentInBody=true", "third", Exchange.FILE_NAME, "notes.adoc");
        assertThat(Files.readAllLines(tempDir.resolve("names"))).last().isEqualTo("notes.adoc");
    }

    @ParameterizedTest
    @CsvSource(textBlock = """
            report.pdf, report.pdf
            'my report (1).pdf', 'my report (1).pdf'
            årsrapport.md, årsrapport.md
            /etc/passwd, passwd
            ../../etc/cron.d/job, job
            C:\\docs\\report.pdf, report.pdf
            a/b\\c.md, c.md
            c:evil.md, c_evil.md
            notes.md:stream, notes.md_stream
            'what?*<now>|"x".md', 'what___now___x_.md'
            -rf.md, -rf.md
            'notes.md. . ', notes.md
            '  notes.md', notes.md
            """)
    void onlyTheLastPartOfTheNameIsUsed(String header, String expected) {
        assertThat(DoclingProducer.safeFileName(header)).isEqualTo(expected);
    }

    static Stream<Arguments> namesWithCharactersThatAreNotShown() {
        return Stream.of(
                Arguments.of("a\u0000b.md", "ab.md"),
                Arguments.of("a\r\nX-Header: b.md", "aX-Header_ b.md"),
                Arguments.of("a\u001b[31m.md", "a[31m.md"),
                // would be shown as reportexe.pdf
                Arguments.of("report\u202Efdp.exe", "reportfdp.exe"),
                Arguments.of("a\u2028b.md", "ab.md"),
                Arguments.of("a\uD800b.md", "ab.md"));
    }

    @ParameterizedTest
    @MethodSource("namesWithCharactersThatAreNotShown")
    void charactersThatAreNotShownAreRemoved(String header, String expected) {
        assertThat(DoclingProducer.safeFileName(header)).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", " ", ".", "..", "...", "../", "a/..", "a\\..", "\u0000", ". .", "NUL", "con.md", "LPT1.pdf" })
    void nothingUsable(String header) {
        assertThat(DoclingProducer.safeFileName(header)).isNull();
    }

    @Test
    void aLongNameIsShortenedAndKeepsItsExtension() {
        assertThat(DoclingProducer.safeFileName("x".repeat(5000) + ".md")).hasSize(200).endsWith("x.md");
        // 4 bytes each
        String emoji = DoclingProducer.safeFileName("\uD83D\uDE00".repeat(300) + ".md");
        assertThat(emoji.getBytes(StandardCharsets.UTF_8)).hasSizeLessThanOrEqualTo(200);
        assertThat(emoji).endsWith("\uD83D\uDE00.md");
        assertThat(DoclingProducer.safeFileName("x." + "y".repeat(5000))).hasSize(200);
    }

    private Exchange send(String operation, Object body, String name) {
        return template.send("docling:convert?useDoclingServe=true&contentInBody=true&operation=" + operation
                             + "&doclingServeUrl=http://localhost:" + server.getAddress().getPort(),
                e -> {
                    e.getMessage().setBody(body);
                    if (name != null) {
                        e.getMessage().setHeader(Exchange.FILE_NAME, name);
                    }
                });
    }

    /**
     * A stub docling-serve, that gives the name and the content it got.
     */
    private void startServer(String mimeType) throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            try (InputStream in = exchange.getRequestBody()) {
                filename.set(mapper.readTree(in).path("sources").path(0).path("filename").asString());
            }
            byte[] answer = """
                    {"document":{"filename":"%1$s","md_content":"# Hello","json_content":{"schema_name":"DoclingDocument",
                     "version":"1.7.0","name":"x","origin":{"mimetype":"%2$s","binary_hash":1,"filename":"%1$s"}}},
                     "status":"success","errors":[],"processing_time":0.1,"timings":{}}"""
                    .formatted(filename.get(), mimeType).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, answer.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(answer);
            }
        });
        server.start();
    }
}
