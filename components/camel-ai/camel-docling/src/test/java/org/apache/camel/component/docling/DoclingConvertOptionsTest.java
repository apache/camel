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
import ai.docling.serve.api.convert.request.options.TableFormerMode;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the extracted {@link DoclingProducer#buildConvertOptions(Exchange)} helper that is shared by both chunking
 * operations.
 */
class DoclingConvertOptionsTest extends CamelTestSupport {

    private static final String OCR_ENDPOINT
            = "docling:convert?operation=CHUNK_HYBRID&useDoclingServe=true&doOcr=true&ocrLanguage=de";
    private static final String NO_OCR_ENDPOINT
            = "docling:convert?operation=CHUNK_HYBRID&useDoclingServe=true&enableOCR=false";

    @Test
    void buildConvertOptionsAppliesEndpointOcrSettings() throws Exception {
        DoclingEndpoint endpoint = context.getEndpoint(OCR_ENDPOINT, DoclingEndpoint.class);
        DoclingProducer producer = (DoclingProducer) endpoint.createProducer();
        Exchange exchange = endpoint.createExchange();

        ConvertDocumentOptions options = producer.buildConvertOptions(exchange);

        assertThat(options.getDoOcr()).isTrue();
        assertThat(options.getOcrLang()).containsExactly("de");
    }

    @Test
    void buildConvertOptionsRespectsOcrDisabled() throws Exception {
        DoclingEndpoint endpoint = context.getEndpoint(NO_OCR_ENDPOINT, DoclingEndpoint.class);
        DoclingProducer producer = (DoclingProducer) endpoint.createProducer();
        Exchange exchange = endpoint.createExchange();

        ConvertDocumentOptions options = producer.buildConvertOptions(exchange);

        assertThat(options.getDoOcr()).isFalse();
    }

    @Test
    void buildConvertOptionsHonoursOcrHeader() throws Exception {
        DoclingEndpoint endpoint = context.getEndpoint(NO_OCR_ENDPOINT, DoclingEndpoint.class);
        DoclingProducer producer = (DoclingProducer) endpoint.createProducer();
        Exchange exchange = endpoint.createExchange();
        exchange.getIn().setHeader(DoclingHeaders.ENABLE_OCR, true);
        exchange.getIn().setHeader(DoclingHeaders.OCR_LANGUAGE, "es");

        ConvertDocumentOptions options = producer.buildConvertOptions(exchange);

        assertThat(options.getDoOcr()).isTrue();
        assertThat(options.getOcrLang()).containsExactly("es");
    }

    @Test
    void buildConvertOptionsAppliesPipelineAndTableSettings() throws Exception {
        // Verifies that buildConvertOptions — used by both CHUNK_HYBRID and CHUNK_HIERARCHICAL —
        // passes the pipeline and table structure settings through to the ConvertDocumentOptions
        DoclingEndpoint endpoint = context.getEndpoint(
                "docling:convert?operation=CHUNK_HYBRID&useDoclingServe=true"
                                                       + "&pipeline=VLM&doTableStructure=true&tableMode=FAST",
                DoclingEndpoint.class);
        DoclingProducer producer = (DoclingProducer) endpoint.createProducer();
        Exchange exchange = endpoint.createExchange();

        ConvertDocumentOptions options = producer.buildConvertOptions(exchange);

        assertThat(options.getPipeline()).isEqualTo(ProcessingPipeline.VLM);
        assertThat(options.getDoTableStructure()).isTrue();
        assertThat(options.getTableMode()).isEqualTo(TableFormerMode.FAST);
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
