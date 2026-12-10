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

import java.util.List;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests the flags of docling 2.157.0 that the {@link DoclingHeaders#CUSTOM_ARGUMENTS} header may pass to the docling
 * CLI, and the {@code KEY=VALUE} values of the engine options.
 * <p>
 * The header can come from the sender of a message, so a value must not choose an executable or a remote endpoint, nor
 * reach a path the other custom arguments cannot reach. docling reads the value of an engine option as JSON first and
 * as a plain string otherwise, so a JSON string such as {@code "/etc"} would hide an absolute path from the path
 * checks: JSON strings, lists and objects are rejected.
 */
class DoclingCustomArgsAllowListTest extends CamelTestSupport {

    // --- the new flags

    @Test
    void theReplacementsOfForceOcrAndPsmAreAccepted() throws Exception {
        assertThat(commandWith("--ocr-mode", "full_page")).contains("--ocr-mode", "full_page");
        assertThat(commandWith("--ocr-engine", "tesseract", "--ocr-option", "psm=6"))
                .contains("--ocr-option", "psm=6");
        assertThat(commandWith("--ocr-option=psm=6")).contains("--ocr-option=psm=6");
    }

    @Test
    void theDeprecatedForceOcrAndPsmAreStillAccepted() throws Exception {
        assertThat(commandWith("--force-ocr", "--psm", "6")).contains("--force-ocr", "--psm", "6");
    }

    @Test
    void theOtherFlagsOfDocling2157AreAccepted() throws Exception {
        List<String> args = List.of(
                "--page-range", "1-4",
                "--heading-hierarchy", "--no-heading-hierarchy",
                "--layout-engine", "layout_object_detection",
                "--table-structure-engine", "docling_tableformer",
                "--layout-option", "keep_empty_clusters=true",
                "--table-structure-option", "mode=fast",
                "--extract-form-fields", "--no-extract-form-fields",
                "--replace-broken-text-layer", "--no-replace-broken-text-layer",
                "--vlm-max-new-tokens", "4096",
                "--doclang-tasks", "table,layout",
                "--chart-extraction-preset", "granite_vision_v4",
                "--asr-language", "en",
                "--fail-on", "partial",
                "--parser-threads", "2",
                "--quiet", "-q");

        assertThat(commandWith(args.toArray(String[]::new))).containsSubsequence(args);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "--trust-remote-code", "--html-image-fetch", "--html-image-headers", "--html-image-headers-origin" })
    void theFlagsLeftOutOnPurposeAreRejected(String flag) {
        assertThatThrownBy(() -> commandWith(flag, "all"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(flag)
                .hasMessageContaining("not a recognized docling CLI flag");
    }

    @Test
    void outputFileIsManagedByTheProducer() {
        assertThatThrownBy(() -> commandWith("--output-file", "result.md"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("--output-file")
                .hasMessageContaining("managed by the producer");
        assertThatThrownBy(() -> commandWith("--output-file=result.md"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("managed by the producer");
    }

    @Test
    void onlyQuietAndVerboseAreShortFlags() {
        assertThatThrownBy(() -> commandWith("-qq")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> commandWith("-x")).isInstanceOf(IllegalArgumentException.class);
    }

    // --- the KEY=VALUE values of the engine options

    @ParameterizedTest
    @ValueSource(strings = { "--ocr-option", "--layout-option", "--table-structure-option" })
    void scalarValuesAndRelativePathsAreAccepted(String flag) throws Exception {
        assertThat(commandWith(flag, "mode=fast", flag, "text_score=0.6", flag, "use_det=false",
                flag, "det_model_path=models/det.onnx"))
                .containsSubsequence(flag, "det_model_path=models/det.onnx");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "path=/usr/share/tessdata", "det_model_path=/etc/passwd", "path=../tessdata", "path=models/../../tessdata" })
    void pathValuesKeepThePathRestrictions(String option) {
        // the value is checked on its own: the KEY= prefix made an absolute path look relative
        assertThatThrownBy(() -> commandWith("--ocr-option", option)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> commandWith("--ocr-option=" + option)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "path=\"/usr/share/tessdata\"", "path= \"/usr/share/tessdata\"", "lang=[\"/etc\"]",
            "rapidocr_params={\"Det.model_path\":\"/etc/passwd\"}", "model_spec={\"repo_id\":\"someone/model\"}",
            "engine_options={\"engine_type\":\"api_kserve_v2\"}" })
    void jsonStringsListsAndObjectsAreRejected(String option) {
        // docling decodes the value as JSON first, so a quoted absolute path would pass a check of the raw text
        assertThatThrownBy(() -> commandWith("--ocr-option", option))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("JSON");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "tesseract_cmd=sh", "TESSERACT_CMD=sh", "url=http://example.com:8000",
            "url=example.com:8001" })
    void anExecutableOrARemoteEndpointCannotBeChosen(String option) {
        assertThatThrownBy(() -> commandWith("--ocr-option", option))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not allowed");
        assertThatThrownBy(() -> commandWith("--layout-option=" + option)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ocr_cmd=sh", "Engine_CMD=sh", "base_url=example.com", "URL=example.com", "service_url_path=v2",
            "endpoint=example.com", "api_endpoint=example.com", "headers=x", "HEADERS=x" })
    void theOptionsOfANewEngineThatChooseAnExecutableOrAnEndpointAreRejectedToo(String option) {
        // a new option of docling, or an option of an external plugin, is matched by its name
        assertThatThrownBy(() -> commandWith("--table-structure-option", option))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not allowed");
        assertThatThrownBy(() -> commandWith("--ocr-option=" + option))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not allowed");
    }

    @Test
    void theOtherOptionsOfTheEnginesOfDoclingAreAccepted() throws Exception {
        // the scalar options of the built-in OCR, layout and table structure engines of docling 2.157.0
        List<String> args = List.of(
                "--ocr-option", "scale=1.0", "--ocr-option", "psm=6", "--ocr-option", "path=tessdata",
                "--ocr-option", "model_storage_directory=models", "--ocr-option", "recog_network=standard",
                "--ocr-option", "download_enabled=false", "--ocr-option", "rec_font_path=fonts/font.ttf",
                "--ocr-option", "framework=vision", "--ocr-option", "embed_render_dpi=300",
                "--ocr-option", "model_name=ocr", "--ocr-option", "transport=http", "--ocr-option", "timeout=30",
                "--layout-option", "keep_empty_clusters=true", "--layout-option", "create_orphan_clusters=false",
                "--table-structure-option", "do_cell_matching=false", "--table-structure-option", "mode=accurate");

        assertThat(commandWith(args.toArray(String[]::new))).containsSubsequence(args);
    }

    @ParameterizedTest
    @ValueSource(strings = { "psm", "=6", " psm=6", "psm =6", " tesseract_cmd=sh", "\u0085tesseract_cmd=sh" })
    void theKeyMustBeTheNameOfAnOption(String option) {
        // docling strips the key, so a key with spaces around it could hide a forbidden one
        assertThatThrownBy(() -> commandWith("--ocr-option", option))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("KEY=VALUE");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "model_storage_directory=..", "path=models/..", "path=\\tessdata", "path=\\\\server\\share",
            "model_storage_directory=D:models" })
    void aParentDirectoryOrARootedPathIsRejectedWithoutASeparatorBeforeIt(String option) {
        // .. alone has no separator, and a path rooted without a drive, or relative to a drive, is not absolute for
        // Windows
        assertThatThrownBy(() -> commandWith("--ocr-option", option)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> commandWith("--ocr-option=" + option)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "..", "models/..", "\\models", "/models", "D:models", "c:\\models" })
    void theOtherArgumentsFollowTheSamePathRestrictions(String path) {
        assertThatThrownBy(() -> commandWith("--artifacts-path", path)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> commandWith("--artifacts-path=" + path)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "--ocr-option", "--layout-option", "--table-structure-option" })
    void anOptionFlagCannotBeTheLastArgument(String flag) {
        // the docling CLI would take the next argument of the producer, --to, as the value
        assertThatThrownBy(() -> commandWith("--verbose", flag))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("KEY=VALUE");
    }

    @Test
    void theArgumentAfterAnOptionFlagIsItsValueWhateverItLooksLike() {
        // the docling CLI takes the next argument as the value even when it starts with a dash
        assertThatThrownBy(() -> commandWith("--ocr-option", "--verbose"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("KEY=VALUE");
        assertThatThrownBy(() -> commandWith("--ocr-option", "--to=tesseract_cmd=sh"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private List<String> commandWith(String... customArguments) throws Exception {
        DoclingEndpoint endpoint = context.getEndpoint("docling:convert?operation=CONVERT_TO_MARKDOWN", DoclingEndpoint.class);
        DoclingProducer producer = (DoclingProducer) endpoint.createProducer();

        Exchange exchange = endpoint.createExchange();
        exchange.getIn().setHeader(DoclingHeaders.CUSTOM_ARGUMENTS, List.of(customArguments));

        return producer.buildDoclingCommand("input.pdf", "markdown", exchange, "/tmp/managed");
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
