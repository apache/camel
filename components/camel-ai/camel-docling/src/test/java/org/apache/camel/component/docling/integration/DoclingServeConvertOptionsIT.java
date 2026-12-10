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

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import ai.docling.core.DoclingDocument;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.docling.DoclingHeaders;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that docling-serve accepts the presets and the other options of the standard pipeline that the component sends.
 * <p>
 * The stages that run a vision-language model (VLM pipeline, picture description, code and formula, chart extraction)
 * are left out, as they would make the server download the model.
 */
@DisabledIfEnvironmentVariable(named = "CI", matches = "true", disabledReason = "Too much resources on GitHub Actions")
class DoclingServeConvertOptionsIT extends DoclingITestSupport {

    @TempDir
    Path tempDir;

    @Test
    void pageRangeLimitsTheConvertedPages() throws Exception {
        Path pdf = copyResource("multi_page.pdf");

        DoclingDocument document = template.requestBodyAndHeader("direct:page-range", pdf.toString(),
                DoclingHeaders.INPUT_FILE_PATH, pdf.toString(), DoclingDocument.class);

        // multi_page.pdf has 5 pages
        assertThat(document.getPages()).containsOnlyKeys("2", "3");
    }

    @Test
    void theOptionsOfTheStandardPipelineAreAccepted() throws Exception {
        Path pdf = copyResource("multi_page.pdf");

        String markdown = template.requestBodyAndHeader("direct:standard-options", pdf.toString(),
                DoclingHeaders.INPUT_FILE_PATH, pdf.toString(), String.class);

        assertThat(markdown).isNotBlank();
    }

    private Path copyResource(String name) throws Exception {
        Path file = tempDir.resolve(name);
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(name)) {
            Files.copy(is, file);
        }
        return file;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:page-range")
                        .to("docling:convert?operation=CONVERT_TO_JSON&contentInBody=true&pageRange=2-3");

                from("direct:standard-options")
                        .to("docling:convert?operation=CONVERT_TO_MARKDOWN&contentInBody=true&pageRange=1-2"
                            + "&ocrPreset=auto&layoutPreset=default&tableStructurePreset=default"
                            + "&doPdfHeadingHierarchy=true&mdCompactTables=true&includePageImages=true");
            }
        };
    }
}
