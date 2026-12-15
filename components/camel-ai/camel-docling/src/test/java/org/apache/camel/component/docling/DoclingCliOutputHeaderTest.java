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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the CLI output-path header behaviour, temp-input tracking, and the fallback file filter in
 * {@code moveOutputFileToFinalLocation}.
 */
@DisabledOnOs(OS.WINDOWS)
class DoclingCliOutputHeaderTest extends CamelTestSupport {

    @TempDir
    Path tempDir;

    /**
     * A fake docling script that parses {@code --output} and writes {@code <stem>.md} into it.
     */
    private static final String FAKE_DOCLING_SCRIPT = "#!/bin/bash\n"
                                                      + "OUTPUT_DIR=\"\"\n"
                                                      + "INPUT=\"\"\n"
                                                      + "while [[ $# -gt 0 ]]; do\n"
                                                      + "  case \"$1\" in\n"
                                                      + "    --output) OUTPUT_DIR=\"$2\"; shift 2;;\n"
                                                      + "    --to|--ocr-lang) shift 2;;\n"
                                                      + "    *) INPUT=\"$1\"; shift;;\n"
                                                      + "  esac\n"
                                                      + "done\n"
                                                      + "mkdir -p \"$OUTPUT_DIR\"\n"
                                                      + "BASENAME=$(basename \"$INPUT\" | sed 's/\\.[^.]*$//')\n"
                                                      + "echo '# Hello' > \"$OUTPUT_DIR/$BASENAME.md\"\n";

    // ------------------------------------------------- header output + contentInBody=true

    @Test
    void headerOutputDirWithContentInBodyReturnsContent() throws Exception {
        Path workDir = Files.createDirectories(tempDir.resolve("work"));
        Path inputFile = workDir.resolve("doc.pdf");
        Files.writeString(inputFile, "dummy");

        Path fakeDocling = createScript("fake-docling.sh", FAKE_DOCLING_SCRIPT);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:header-cib-true")
                        .to("docling:convert?operation=CONVERT_TO_MARKDOWN"
                            + "&contentInBody=true"
                            + "&doclingCommand=" + fakeDocling
                            + "&workingDirectory=" + workDir
                            + "&allowFilePathSource=true");
            }
        });

        String result = template.requestBodyAndHeaders(
                "direct:header-cib-true",
                inputFile.toString(),
                Map.of(
                        DoclingHeaders.OUTPUT_FILE_PATH, "out",
                        DoclingHeaders.INPUT_FILE_PATH, inputFile.toString()),
                String.class);

        assertThat(result).isEqualTo("# Hello\n");
    }

    // ------------------------------------------------- header output + contentInBody=false

    @Test
    void headerOutputDirWithContentInBodyFalseReturnsFilePath() throws Exception {
        Path workDir = Files.createDirectories(tempDir.resolve("work2"));
        Path inputFile = workDir.resolve("report.pdf");
        Files.writeString(inputFile, "dummy");

        Path fakeDocling = createScript("fake-docling2.sh", FAKE_DOCLING_SCRIPT);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:header-cib-false")
                        .to("docling:convert?operation=CONVERT_TO_MARKDOWN"
                            + "&contentInBody=false"
                            + "&doclingCommand=" + fakeDocling
                            + "&workingDirectory=" + workDir
                            + "&allowFilePathSource=true");
            }
        });

        String result = template.requestBodyAndHeaders(
                "direct:header-cib-false",
                inputFile.toString(),
                Map.of(
                        DoclingHeaders.OUTPUT_FILE_PATH, "results",
                        DoclingHeaders.INPUT_FILE_PATH, inputFile.toString()),
                String.class);

        Path expectedFile = workDir.resolve("results").resolve("report.md");
        assertThat(result).isEqualTo(expectedFile.toString());
        assertThat(expectedFile).exists().hasContent("# Hello\n");
    }

    // ------------------------------------------------- temp input tracking

    @Test
    void stringBodyWithContentInBodyTrueProducesContent() throws Exception {
        Path fakeDocling = createScript("fake-docling3.sh", FAKE_DOCLING_SCRIPT);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:temp-input")
                        .to("docling:convert?operation=CONVERT_TO_MARKDOWN"
                            + "&contentInBody=true"
                            + "&doclingCommand=" + fakeDocling);
            }
        });

        // Send a String body (not a file path, not a URL) — the producer should write it to a temp file
        // and set the TEMP_INPUT_PROPERTY during processing, then clear it after
        Exchange result = template.send("direct:temp-input", exchange -> exchange.getIn().setBody("some document content"));

        // With contentInBody=true the producer reads the output content and returns it
        assertThat(result.getIn().getBody(String.class)).isEqualTo("# Hello\n");

        // The TEMP_INPUT_PROPERTY must be cleared by executeDoclingCommand after the exchange completes
        assertThat(result.getProperty(DoclingProducer.TEMP_INPUT_PROPERTY)).isNull();
    }

    // ------------------------------------------------------------ helpers

    private Path createScript(String name, String content) throws IOException {
        Path script = tempDir.resolve(name);
        Files.writeString(script, content);
        Set<PosixFilePermission> perms = EnumSet.of(
                PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE,
                PosixFilePermission.OWNER_EXECUTE);
        Files.setPosixFilePermissions(script, perms);
        return script;
    }
}
