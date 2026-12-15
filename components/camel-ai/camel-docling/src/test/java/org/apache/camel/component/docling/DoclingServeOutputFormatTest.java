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
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

import ai.docling.serve.api.convert.request.options.OutputFormat;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests the format the docling-serve request asks for, for each documented value of the {@code outputFormat} option.
 * <p>
 * docling-serve fills only the content fields of the formats it was asked for, and it has no field for the split pages:
 * {@code html_split_page} was asked of the service, the response carried no content at all, and the body came out
 * empty. It now fails with the reason instead, and the five values the service can return still map to the format that
 * fills their field.
 * <p>
 * CAMEL-28209: any other value, such as a typo, used to convert to Markdown. It is rejected too.
 */
class DoclingServeOutputFormatTest extends CamelTestSupport {

    @Test
    void htmlSplitPageFailsWithTheReasonInsteadOfAnEmptyBody() {
        assertThatThrownBy(() -> toFormat("html_split_page"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("html_split_page")
                .hasMessageContaining("docling-serve")
                .hasMessageContaining("outputFormat=html");
    }

    @Test
    void htmlSplitPageIsRejectedInUpperCaseToo() {
        assertThatThrownBy(() -> toFormat("HTML_SPLIT_PAGE"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theFormatsDoclingServeCanReturnAreStillRequested() throws Exception {
        assertThat(toFormat("markdown")).isEqualTo(OutputFormat.MARKDOWN);
        assertThat(toFormat("md")).isEqualTo(OutputFormat.MARKDOWN);
        assertThat(toFormat("html")).isEqualTo(OutputFormat.HTML);
        assertThat(toFormat("json")).isEqualTo(OutputFormat.JSON);
        assertThat(toFormat("text")).isEqualTo(OutputFormat.TEXT);
        assertThat(toFormat("txt")).isEqualTo(OutputFormat.TEXT);
        assertThat(toFormat("doctags")).isEqualTo(OutputFormat.DOCTAGS);
    }

    @ParameterizedTest
    @ValueSource(strings = { "latex", "markdwon", "pdf" })
    void anUnknownFormatIsRejectedInsteadOfConvertingToMarkdown(String outputFormat) {
        assertThatThrownBy(() -> toFormat(outputFormat))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outputFormat " + outputFormat + " is not supported")
                .hasMessageContaining("markdown");
    }

    @Test
    void theMarkdownDefaultStays() throws Exception {
        assertThat(toFormat(null)).isEqualTo(OutputFormat.MARKDOWN);
    }

    @Test
    void anAsyncSubmissionWithAnUnknownOutputFormatOptionIsRejected() {
        Exchange exchange = template.send(
                "docling:convert?operation=SUBMIT_ASYNC_CONVERSION&useDoclingServe=true&allowUrlSource=true"
                                          + "&outputFormat=latex",
                e -> e.getIn().setBody("https://example.com/report.pdf"));

        assertThat(exchange.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outputFormat latex is not supported");
        assertThat(context.getComponent("docling", DoclingComponent.class).getPendingAsyncTasks()).isEmpty();
    }

    @Test
    void anAsyncSubmissionWithAnUnknownOutputFormatHeaderIsRejected() {
        Exchange exchange = template.send(
                "docling:convert?operation=SUBMIT_ASYNC_CONVERSION&useDoclingServe=true&allowUrlSource=true",
                e -> {
                    e.getIn().setBody("https://example.com/report.pdf");
                    e.getIn().setHeader(DoclingHeaders.OUTPUT_FORMAT, "htm");
                });

        assertThat(exchange.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outputFormat htm is not supported");
        assertThat(context.getComponent("docling", DoclingComponent.class).getPendingAsyncTasks()).isEmpty();
    }

    @Test
    void anAsyncSubmissionWithAnUnknownOutputFormatDoesNotReadTheDocument() {
        AtomicBoolean touched = new AtomicBoolean();
        InputStream document = new FilterInputStream(new ByteArrayInputStream("%PDF-1.7".getBytes(StandardCharsets.US_ASCII))) {
            @Override
            public int read() throws IOException {
                touched.set(true);
                return super.read();
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                touched.set(true);
                return super.read(b, off, len);
            }

            @Override
            public void close() throws IOException {
                touched.set(true);
                super.close();
            }
        };

        Exchange exchange = template.send("docling:convert?operation=SUBMIT_ASYNC_CONVERSION&useDoclingServe=true", e -> {
            e.getIn().setBody(document);
            e.getIn().setHeader(DoclingHeaders.OUTPUT_FORMAT, "latex");
        });

        assertThat(exchange.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outputFormat latex is not supported");
        // the error handler can still read the document, to store it or to send it elsewhere
        assertThat(touched).isFalse();
    }

    @Test
    void anEmptyOutputFormatHeaderLeavesTheOutputFormatOption() throws Exception {
        DoclingEndpoint endpoint = context.getEndpoint(
                "docling:convert?operation=SUBMIT_ASYNC_CONVERSION&outputFormat=html", DoclingEndpoint.class);
        DoclingProducer producer = (DoclingProducer) endpoint.createProducer();
        Exchange exchange = endpoint.createExchange();
        exchange.getIn().setHeader(DoclingHeaders.OUTPUT_FORMAT, "");

        assertThat(producer.resolveOutputFormat(exchange)).isEqualTo("html");

        exchange.getIn().setHeader(DoclingHeaders.OUTPUT_FORMAT, "json");
        assertThat(producer.resolveOutputFormat(exchange)).isEqualTo("json");
    }

    @Test
    void doclangAsksForDocLang() throws Exception {
        // DocLang is the native format of Granite-Docling v2, returned by docling-serve in doclang_content
        assertThat(toFormat("doclang")).isEqualTo(OutputFormat.DOCLANG);
        assertThat(toFormat("DOCLANG")).isEqualTo(OutputFormat.DOCLANG);
    }

    private OutputFormat toFormat(String outputFormat) throws Exception {
        DoclingEndpoint endpoint
                = context.getEndpoint("docling:convert?operation=CONVERT_TO_MARKDOWN", DoclingEndpoint.class);
        DoclingProducer producer = (DoclingProducer) endpoint.createProducer();

        return producer.mapToOutputFormat(outputFormat);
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
