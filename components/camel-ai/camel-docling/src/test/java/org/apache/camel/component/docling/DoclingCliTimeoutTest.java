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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * Verifies the timeout-and-kill ordering fix: {@code destroyForcibly()} must run <em>before</em> joining the stream
 * reader threads, so that a hung process does not add 10 seconds of join-wait on top of the configured timeout.
 * <p>
 * Also verifies that the header output-path resolution respects {@code workingDirectory} when the resolved path is
 * relative, and that {@code contentInBody=false} with a header output directory returns the file path.
 */
@DisabledOnOs(OS.WINDOWS)
class DoclingCliTimeoutTest extends CamelTestSupport {

    @TempDir
    Path tempDir;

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

    // --------------------------------------------------- timeout kill-before-join

    @Test
    void timeoutKillsProcessTree() throws Exception {
        // A script that forks a long sleep, records its PID, and waits.
        // After the timeout the producer kills the process tree; we verify the sleep is dead.
        Path pidFile = tempDir.resolve("sleep.pid");
        Path script = createScript("slow.sh",
                "#!/bin/bash\n"
                                              + "sleep 300 & echo $! > \"" + pidFile + "\"; wait\n");

        Path inputFile = tempDir.resolve("input.pdf");
        Files.writeString(inputFile, "dummy");

        assertThatThrownBy(() -> template.requestBody("direct:timeout", inputFile.toString()))
                .isInstanceOf(CamelExecutionException.class)
                .cause()
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("timed out");

        // The PID file must exist (the script ran far enough to fork)
        assertThat(pidFile).exists();
        long sleepPid = Long.parseLong(Files.readString(pidFile).trim());

        // Verify the child process (sleep 300) was killed by the fix
        await().atMost(5, TimeUnit.SECONDS)
                .until(() -> ProcessHandle.of(sleepPid).map(h -> !h.isAlive()).orElse(true));
    }

    // ------------------------------------------------- header output path + workingDirectory

    @Test
    void headerOutputDirResolvedAgainstWorkingDirectory() throws Exception {
        // The route builder already created the fake-docling.sh script and the work directory
        Path workDir = tempDir.resolve("work");

        // Create input file inside workDir
        Path inputFile = workDir.resolve("input.pdf");
        Files.writeString(inputFile, "dummy");

        // Create the output subdirectory relative to workDir  (the header value is relative)
        String relativeOutputDir = "out/sub";

        String result = template.requestBodyAndHeaders(
                "direct:header-output",
                inputFile.toString(),
                Map.of(
                        DoclingHeaders.OUTPUT_FILE_PATH, relativeOutputDir,
                        DoclingHeaders.INPUT_FILE_PATH, inputFile.toString()),
                String.class);

        // With the workingDirectory fix, the read-back resolves out/sub against workDir
        assertThat(result).isEqualTo("# Hello\n");
    }

    // ------------------------------------------------- URL check before process start

    @Test
    void urlInputWithContentInBodyFalseFailsBeforeProcessStart() {
        // Should fail immediately with a clear message, not after running docling
        assertThatThrownBy(() -> template.requestBody("direct:no-content-in-body", "https://example.com/doc.pdf"))
                .isInstanceOf(CamelExecutionException.class)
                .cause()
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Cannot use contentInBody=false with URL input");
    }

    // ------------------------------------------------- temp-input data-loss prevention

    @Test
    void tempInputWithContentInBodyFalseFailsBeforeProcessStart() {
        // When the body is a String/byte[]/InputStream, the input is written to a temp file
        // that is deleted when the exchange completes. With contentInBody=false and no header
        // output directory, the output would be placed next to the temp file and then deleted.
        // The fix throws early to prevent silent data loss.
        byte[] body = "dummy content".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> template.requestBody("direct:no-content-in-body-bytes", body))
                .isInstanceOf(CamelExecutionException.class)
                .cause()
                .isInstanceOf(IOException.class)
                .hasMessageContaining("contentInBody=false with a temp input");
    }

    // ----------------------------------------------- header output + contentInBody=false

    @Test
    void headerOutputDirContentInBodyFalseReturnsFilePath() throws Exception {
        // The script writes <stem>.md into its --output directory
        // Reuse the "work" dir created by createRouteBuilder (it matches the workingDirectory of the endpoint)
        Path workDir = tempDir.resolve("work");
        Path inputFile = workDir.resolve("report.pdf");
        Files.writeString(inputFile, "dummy");

        // Create a subdirectory that the header points to (relative to workDir)
        String relativeOutputDir = "results";

        String result = template.requestBodyAndHeaders(
                "direct:header-output-no-content",
                inputFile.toString(),
                Map.of(
                        DoclingHeaders.OUTPUT_FILE_PATH, relativeOutputDir,
                        DoclingHeaders.INPUT_FILE_PATH, inputFile.toString()),
                String.class);

        // With contentInBody=false and a header output dir, the body should be the file path
        Path expectedFile = workDir.resolve(relativeOutputDir).resolve("report.md");
        assertThat(result).isEqualTo(expectedFile.toString());
        assertThat(expectedFile).exists().hasContent("# Hello\n");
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

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() throws Exception {
                Path slowScript = createScript("slow.sh", "#!/bin/bash\nsleep 300\n");
                Path fakeDocling = createScript("fake-docling.sh", FAKE_DOCLING_SCRIPT);
                Path workDir = Files.createDirectories(tempDir.resolve("work"));

                from("direct:timeout")
                        .to("docling:convert?operation=CONVERT_TO_MARKDOWN"
                            + "&doclingCommand=" + slowScript
                            + "&processTimeout=2000"
                            + "&allowFilePathSource=true");

                from("direct:header-output")
                        .to("docling:convert?operation=CONVERT_TO_MARKDOWN"
                            + "&contentInBody=true"
                            + "&doclingCommand=" + fakeDocling
                            + "&workingDirectory=" + workDir
                            + "&allowFilePathSource=true");

                from("direct:no-content-in-body")
                        .to("docling:convert?operation=CONVERT_TO_MARKDOWN"
                            + "&contentInBody=false"
                            + "&allowUrlSource=true"
                            + "&doclingCommand=" + slowScript);

                from("direct:no-content-in-body-bytes")
                        .to("docling:convert?operation=CONVERT_TO_MARKDOWN"
                            + "&contentInBody=false"
                            + "&doclingCommand=" + slowScript);

                from("direct:header-output-no-content")
                        .to("docling:convert?operation=CONVERT_TO_MARKDOWN"
                            + "&contentInBody=false"
                            + "&doclingCommand=" + fakeDocling
                            + "&workingDirectory=" + workDir
                            + "&allowFilePathSource=true");
            }
        };
    }
}
