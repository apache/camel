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

import ai.docling.serve.api.convert.request.options.ConvertDocumentOptions;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests the stage presets and the other options of the docling-serve request.
 * <p>
 * docling-serve deprecates {@code ocr_engine} in favour of {@code ocr_preset}, and selects the model of each stage of
 * its pipeline with a preset. It copies {@code ocr_engine} to {@code ocr_preset} only when no preset is sent, so
 * {@code ocrPreset} wins over the deprecated {@code ocrEngine}, which is then not sent at all.
 */
class DoclingServeConvertOptionsTest extends CamelTestSupport {

    private static final String SOURCE = "https://example.com/report.pdf";

    // --- OCR: ocrPreset replaces the deprecated ocrEngine

    @Test
    void ocrPresetIsSent() throws Exception {
        ConvertDocumentOptions options = serveOptions("ocrPreset=easyocr");

        assertThat(options.getOcrPreset()).isEqualTo("easyocr");
        assertThat(ocrEngineOf(options)).isNull();
    }

    @Test
    void ocrEngineAloneIsStillSent() throws Exception {
        ConvertDocumentOptions options = serveOptions("ocrEngine=TESSERACT");

        assertThat(ocrEngineOf(options)).isEqualTo("TESSERACT");
        assertThat(options.getOcrPreset()).isNull();
    }

    @Test
    void ocrPresetWinsOverOcrEngine() throws Exception {
        ConvertDocumentOptions options = serveOptions("ocrEngine=TESSERACT&ocrPreset=rapidocr");

        assertThat(options.getOcrPreset()).isEqualTo("rapidocr");
        assertThat(ocrEngineOf(options)).isNull();
        assertThat(json(options)).contains("\"ocr_preset\":\"rapidocr\"").doesNotContain("ocr_engine");
    }

    // --- the presets of the other stages

    @Test
    void noPresetIsSentByDefault() throws Exception {
        ConvertDocumentOptions options = serveOptions(null);

        assertThat(options.getOcrPreset()).isNull();
        assertThat(options.getLayoutPreset()).isNull();
        assertThat(options.getTableStructurePreset()).isNull();
        assertThat(options.getCodeFormulaPreset()).isNull();
        assertThat(options.getPictureClassificationPreset()).isNull();
        assertThat(options.getPictureDescriptionPreset()).isNull();
        assertThat(options.getChartExtractionPreset()).isNull();
        assertThat(json(options)).doesNotContain("_preset");
    }

    @Test
    void eachPresetIsSentAsItIsConfigured() throws Exception {
        ConvertDocumentOptions options = serveOptions("layoutPreset=layout_heron_default"
                                                      + "&tableStructurePreset=tableformer_v2"
                                                      + "&codeFormulaPreset=default"
                                                      + "&pictureClassificationPreset=document_figure_classifier_v2"
                                                      + "&pictureDescriptionPreset=smolvlm"
                                                      + "&chartExtractionPreset=granite_vision_v4");

        assertThat(options.getLayoutPreset()).isEqualTo("layout_heron_default");
        assertThat(options.getTableStructurePreset()).isEqualTo("tableformer_v2");
        assertThat(options.getCodeFormulaPreset()).isEqualTo("default");
        assertThat(options.getPictureClassificationPreset()).isEqualTo("document_figure_classifier_v2");
        assertThat(options.getPictureDescriptionPreset()).isEqualTo("smolvlm");
        assertThat(options.getChartExtractionPreset()).isEqualTo("granite_vision_v4");
        assertThat(json(options))
                .contains("\"layout_preset\":\"layout_heron_default\"")
                .contains("\"table_structure_preset\":\"tableformer_v2\"")
                .contains("\"code_formula_preset\":\"default\"")
                .contains("\"picture_classification_preset\":\"document_figure_classifier_v2\"")
                .contains("\"picture_description_preset\":\"smolvlm\"")
                .contains("\"chart_extraction_preset\":\"granite_vision_v4\"");
    }

    // --- the page range

    @Test
    void pageRangeIsSentAsFirstAndLastPage() throws Exception {
        assertThat(serveOptions("pageRange=2-5").getPageRange()).containsExactly(2, 5);
        assertThat(json(serveOptions("pageRange=2-5"))).contains("\"page_range\":[2,5]");
    }

    @Test
    void aSinglePageIsARangeOfOnePage() throws Exception {
        assertThat(serveOptions("pageRange=3").getPageRange()).containsExactly(3, 3);
    }

    @Test
    void spacesAroundThePagesAreIgnored() {
        // as int() of the docling CLI does
        assertThat(DoclingProducer.parsePageRange(" 1 - 4 ")).containsExactly(1, 4);
        assertThat(DoclingProducer.parsePageRange(" 7 ")).containsExactly(7, 7);
    }

    @Test
    void noPageRangeConvertsAllThePages() throws Exception {
        assertThat(serveOptions(null).getPageRange()).isEmpty();
        assertThat(json(serveOptions(null))).doesNotContain("page_range");
    }

    @Test
    void anInvalidPageRangeIsRejected() {
        // the same rules as the --page-range flag of the docling CLI: pages start at 1, and the last is not before the first
        assertThatThrownBy(() -> DoclingProducer.parsePageRange("0-2"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("0-2");
        assertThatThrownBy(() -> DoclingProducer.parsePageRange("5-2"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("5-2");
        assertThatThrownBy(() -> DoclingProducer.parsePageRange("a-b"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("a-b");
        assertThatThrownBy(() -> DoclingProducer.parsePageRange("1,3"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DoclingProducer.parsePageRange("-3"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anInvalidPageRangeFailsTheProducerAtStart() throws Exception {
        DoclingEndpoint endpoint = context.getEndpoint(
                "docling:convert?operation=CONVERT_TO_MARKDOWN&useDoclingServe=true&pageRange=4-1", DoclingEndpoint.class);
        DoclingProducer producer = (DoclingProducer) endpoint.createProducer();

        assertThatThrownBy(producer::start)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("4-1");
    }

    // --- the PDF heading hierarchy

    @Test
    void theHeadingHierarchyIsOffByDefault() throws Exception {
        ConvertDocumentOptions options = serveOptions(null);

        assertThat(options.getHeadingHierarchyOptions()).isNull();
        assertThat(options.doPdfHeadingHierarchy()).isFalse();
    }

    @Test
    void theHeadingHierarchyIsTurnedOnWithTheDefaultsOfTheServer() throws Exception {
        // docling-java derives do_pdf_heading_hierarchy from the presence of the options
        ConvertDocumentOptions options = serveOptions("doPdfHeadingHierarchy=true");

        assertThat(options.getHeadingHierarchyOptions()).isNotNull();
        assertThat(options.doPdfHeadingHierarchy()).isTrue();
        assertThat(json(options)).contains("\"do_pdf_heading_hierarchy\":true");
    }

    // --- page images, compact tables and chart extraction

    @Test
    void theBooleanOptionsAreNotSentByDefault() throws Exception {
        ConvertDocumentOptions options = serveOptions(null);

        assertThat(options.getIncludePageImages()).isNull();
        assertThat(options.getMdCompactTables()).isNull();
        assertThat(options.getDoChartExtraction()).isNull();
    }

    @Test
    void theBooleanOptionsAreSent() throws Exception {
        ConvertDocumentOptions options = serveOptions("includePageImages=true&mdCompactTables=true&doChartExtraction=true");

        assertThat(options.getIncludePageImages()).isTrue();
        assertThat(options.getMdCompactTables()).isTrue();
        assertThat(options.getDoChartExtraction()).isTrue();
        assertThat(json(options))
                .contains("\"include_page_images\":true")
                .contains("\"md_compact_tables\":true")
                .contains("\"do_chart_extraction\":true");
    }

    @Test
    void falseIsSentToo() throws Exception {
        ConvertDocumentOptions options = serveOptions("includePageImages=false&mdCompactTables=false&doChartExtraction=false");

        assertThat(options.getIncludePageImages()).isFalse();
        assertThat(options.getMdCompactTables()).isFalse();
        assertThat(options.getDoChartExtraction()).isFalse();
    }

    @SuppressWarnings("deprecation")
    private static String ocrEngineOf(ConvertDocumentOptions options) {
        return options.getOcrEngine() != null ? options.getOcrEngine().name() : null;
    }

    private static String json(ConvertDocumentOptions options) {
        return JsonMapper.builder().build().writeValueAsString(options);
    }

    private ConvertDocumentOptions serveOptions(String query) throws Exception {
        String uri = "docling:convert?operation=CONVERT_TO_MARKDOWN" + (query != null ? "&" + query : "");
        DoclingEndpoint endpoint = context.getEndpoint(uri, DoclingEndpoint.class);
        DoclingProducer producer = (DoclingProducer) endpoint.createProducer();

        return producer.buildConvertRequest(SOURCE, "markdown", producer.resolveOcrSettings(endpoint.createExchange()))
                .getOptions();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:noop").to("mock:noop");
            }
        };
    }
}
