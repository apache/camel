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
package org.apache.camel.component.docling.integration;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.camel.Exchange;
import org.apache.camel.component.docling.BatchConversionResult;
import org.apache.camel.component.docling.BatchProcessingResults;
import org.apache.camel.component.docling.DoclingConversionException;
import org.apache.camel.component.docling.DoclingHeaders;
import org.apache.camel.component.docling.DoclingOperations;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28209: docling-serve answers HTTP 200 with the status failure for a document that it cannot load, such as a
 * damaged PDF. The exchange fails with the errors of the server instead of returning an empty body.
 */
@DisabledIfEnvironmentVariable(named = "CI", matches = "true", disabledReason = "Too much resources on GitHub Actions")
class DocumentStatusIT extends DoclingITestSupport {

    @TempDir
    Path tempDir;

    @ParameterizedTest
    @EnumSource(value = DoclingOperations.class, names = { "CONVERT_TO_MARKDOWN", "CONVERT_TO_JSON", "CHUNK_HIERARCHICAL" })
    void aDamagedDocumentFailsWithTheErrorsOfTheServer(DoclingOperations operation) throws Exception {
        Path damaged = damagedPdf();

        Exchange exchange = template.send("docling:convert?operation=" + operation + "&contentInBody=true",
                e -> e.getIn().setHeader(DoclingHeaders.INPUT_FILE_PATH, damaged.toString()));

        assertThat(exchange.getException()).isInstanceOf(DoclingConversionException.class)
                .hasMessageContaining("broken.pdf")
                .hasMessageContaining("failure");
        DoclingConversionException exception = (DoclingConversionException) exchange.getException();
        assertThat(exception.getDocumentStatus()).isEqualTo("failure");
        assertThat(exception.getDocumentErrors()).isNotEmpty();
    }

    @Test
    void aBatchCountsADamagedDocumentAsAFailure() throws Exception {
        Path damaged = damagedPdf();

        Exchange exchange = template.send(
                "docling:convert?operation=BATCH_CONVERT_TO_MARKDOWN&batchFailOnFirstError=false",
                e -> e.getIn().setBody(List.of(damaged.toString())));

        BatchProcessingResults results = exchange.getMessage().getBody(BatchProcessingResults.class);
        assertThat(results.getFailureCount()).isEqualTo(1);
        BatchConversionResult result = results.getResults().get(0);
        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getDocumentStatus()).isEqualTo("failure");
        assertThat(result.getDocumentErrors()).isNotEmpty();
    }

    @Test
    void aConvertedDocumentGetsNoDocumentStatusHeader() throws Exception {
        Path pdf = tempDir.resolve("multi_chapter_lorem.pdf");
        try (var in = getClass().getResourceAsStream("/multi_chapter_lorem.pdf")) {
            Files.copy(in, pdf);
        }

        Exchange exchange = template.send("docling:convert?operation=CONVERT_TO_MARKDOWN",
                e -> e.getIn().setHeader(DoclingHeaders.INPUT_FILE_PATH, pdf.toString()));

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getBody(String.class)).isNotBlank();
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.DOCUMENT_STATUS)).isNull();
    }

    private Path damagedPdf() throws Exception {
        // a PDF header and no body: docling-parse cannot load it
        Path damaged = tempDir.resolve("broken.pdf");
        Files.writeString(damaged, "%PDF-1.7\nthis is not really a pdf\n", StandardCharsets.US_ASCII);
        return damaged;
    }
}
