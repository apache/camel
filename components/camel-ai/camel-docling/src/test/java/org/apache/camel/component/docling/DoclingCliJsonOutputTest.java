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
import java.util.List;
import java.util.stream.Stream;

import ai.docling.core.DoclingDocument;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The operations that parse the JSON output of the docling CLI into the body (CONVERT_TO_JSON, EXTRACT_STRUCTURED_DATA
 * and EXTRACT_METADATA) read that output whatever contentInBody says: with contentInBody=false, the default, the body
 * would otherwise be the path of the output file, which is not JSON.
 */
@DisabledOnOs(OS.WINDOWS)
class DoclingCliJsonOutputTest extends CamelTestSupport {

    private static final String DOCUMENT_JSON = """
            {"schema_name":"DoclingDocument","version":"1.7.0","name":"report",
             "texts":[{"self_ref":"#/texts/0","label":"title","orig":"Quarterly Report","text":"Quarterly Report"}]}""";

    @TempDir
    Path tempDir;

    @Test
    void convertToJsonParsesTheOutputWithTheDefaultContentInBody() throws Exception {
        Path input = input("report.pdf");

        Object body = template.requestBody(endpoint("CONVERT_TO_JSON", DOCUMENT_JSON), input.toString());

        assertThat(body).isInstanceOfSatisfying(DoclingDocument.class, d -> assertThat(d.getName()).isEqualTo("report"));
        assertThat(filesNextTo(input)).containsExactly(input);
    }

    @Test
    void convertToJsonOfATempInputParsesTheOutput() throws Exception {
        Object body = template.requestBody(endpoint("CONVERT_TO_JSON", DOCUMENT_JSON), "some text".getBytes());

        assertThat(body).isInstanceOfSatisfying(DoclingDocument.class, d -> assertThat(d.getName()).isEqualTo("report"));
    }

    @Test
    void extractStructuredDataParsesTheOutputWithTheDefaultContentInBody() throws Exception {
        Path input = input("report.pdf");

        Object body = template.requestBody(endpoint("EXTRACT_STRUCTURED_DATA", DOCUMENT_JSON), input.toString());

        assertThat(body).isInstanceOf(DoclingDocument.class);
    }

    @Test
    void extractMetadataReadsTheOutputWithTheDefaultContentInBody() throws Exception {
        Path input = input("report.pdf");

        Object body = template.requestBody(endpoint("EXTRACT_METADATA", DOCUMENT_JSON), input.toString());

        assertThat(body).isInstanceOfSatisfying(DocumentMetadata.class, m -> {
            assertThat(m.getTitle()).isEqualTo("Quarterly Report");
            assertThat(m.getFileName()).isEqualTo("report.pdf");
        });
        assertThat(filesNextTo(input)).containsExactly(input);
    }

    @Test
    void extractMetadataFailsOnOutputThatIsNotJson() throws Exception {
        Path input = input("report.pdf");
        String uri = endpoint("EXTRACT_METADATA", "not json");

        assertThatThrownBy(() -> template.requestBody(uri, input.toString()))
                .isInstanceOf(CamelExecutionException.class)
                .cause()
                .isInstanceOf(IOException.class)
                .hasMessage("Failed to extract metadata from the JSON output of the docling CLI");
    }

    private Path input(String name) throws IOException {
        Path dir = Files.createDirectories(tempDir.resolve("in"));
        Path input = dir.resolve(name);
        Files.writeString(input, "dummy");
        return input;
    }

    private static List<Path> filesNextTo(Path input) throws IOException {
        try (Stream<Path> files = Files.list(input.getParent())) {
            return files.toList();
        }
    }

    /**
     * A docling endpoint whose CLI is a script that writes the given JSON as {@code <stem>.json} into the
     * {@code --output} directory.
     */
    private String endpoint(String operation, String json) throws IOException {
        Path jsonFile = Files.writeString(Files.createTempFile(tempDir, "output", ".json"), json);
        Path script = tempDir.resolve("fake-docling-" + operation + "-" + System.nanoTime() + ".sh");
        Files.writeString(script, """
                #!/bin/bash
                OUTPUT_DIR=""
                INPUT=""
                while [[ $# -gt 0 ]]; do
                  case "$1" in
                    --output) OUTPUT_DIR="$2"; shift 2;;
                    --to|--ocr-lang) shift 2;;
                    -*) shift;;
                    *) INPUT="$1"; shift;;
                  esac
                done
                mkdir -p "$OUTPUT_DIR"
                BASENAME=$(basename "$INPUT" | sed 's/\\.[^.]*$//')
                cp "%s" "$OUTPUT_DIR/$BASENAME.json"
                """.formatted(jsonFile));
        Files.setPosixFilePermissions(script, EnumSet.of(PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE));
        return "docling:convert?operation=" + operation + "&doclingCommand=" + script + "&allowFilePathSource=true";
    }
}
