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
import ai.docling.serve.api.convert.request.options.ProcessingPipeline;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the VLM preset of the docling-serve request.
 * <p>
 * With {@code pipeline=VLM} and no preset, docling-serve does not use its default VLM preset (Granite-Docling v2 since
 * docling-serve 1.41.0): it falls back to the legacy Granite-Docling model. The {@code vlmPipelinePreset} option lets a
 * route choose the preset, and is sent as it is configured.
 */
class DoclingVlmPipelinePresetTest extends CamelTestSupport {

    private static final String SOURCE = "https://example.com/report.pdf";

    @Test
    void noPresetIsSentByDefault() throws Exception {
        ConvertDocumentOptions options = serveOptions("docling:convert?pipeline=VLM");

        assertThat(options.getPipeline()).isEqualTo(ProcessingPipeline.VLM);
        assertThat(options.getVlmPipelinePreset()).isNull();
    }

    @Test
    void thePresetIsSentAsItIsConfigured() throws Exception {
        ConvertDocumentOptions options = serveOptions("docling:convert?pipeline=VLM&vlmPipelinePreset=granite_docling_v2_2b");

        assertThat(options.getPipeline()).isEqualTo(ProcessingPipeline.VLM);
        assertThat(options.getVlmPipelinePreset()).isEqualTo("granite_docling_v2_2b");
    }

    @Test
    void theDefaultPresetOfTheServerCanBeAskedFor() throws Exception {
        ConvertDocumentOptions options = serveOptions("docling:convert?pipeline=VLM&vlmPipelinePreset=default");

        assertThat(options.getVlmPipelinePreset()).isEqualTo("default");
    }

    @Test
    void thePresetReachesTheJsonOfTheRequest() throws Exception {
        ConvertDocumentOptions options = serveOptions("docling:convert?pipeline=VLM&vlmPipelinePreset=granite_docling_v2_500m");

        String json = JsonMapper.builder().build().writeValueAsString(options);

        assertThat(json).contains("\"pipeline\":\"vlm\"").contains("\"vlm_pipeline_preset\":\"granite_docling_v2_500m\"");
    }

    private ConvertDocumentOptions serveOptions(String endpointUri) throws Exception {
        DoclingEndpoint endpoint = context.getEndpoint(endpointUri + "&operation=CONVERT_TO_MARKDOWN", DoclingEndpoint.class);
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
