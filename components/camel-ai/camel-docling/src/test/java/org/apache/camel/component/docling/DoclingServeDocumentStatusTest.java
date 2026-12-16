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
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.UnaryOperator;

import ai.docling.core.DoclingDocument;
import ai.docling.serve.api.chunk.response.ChunkDocumentResponse;
import ai.docling.serve.api.convert.response.ConvertDocumentResponse;
import ai.docling.serve.api.convert.response.DocumentResponse;
import ai.docling.serve.api.convert.response.ErrorItem;
import ai.docling.serve.api.convert.response.InBodyConvertDocumentResponse;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.DataType;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28209: docling-serve answers HTTP 200 with the status of the document, and the errors, also when it could not
 * convert the document. A document whose status is failure or skipped fails the exchange with the errors of the server,
 * and a document converted only in part keeps its content and gets the document status and errors headers. A stub
 * docling-serve answers instead of a real one.
 */
class DoclingServeDocumentStatusTest extends CamelTestSupport {

    private static final String SOURCE = "https://example.com/report.pdf";
    private static final String PAGE_TIMED_OUT = "StandardPdfPipeline: page 2 timed out";

    private static final String FAILED_CONVERSION = """
            {"document":{"filename":"report.pdf","md_content":null},"status":"failure",
             "errors":[{"component_type":"pipeline","module_name":"StandardPdfPipeline","error_message":"page 2 timed out"}],
             "processing_time":0.1,"timings":{}}""";
    private static final String SKIPPED_CONVERSION = """
            {"document":{"filename":"report.pdf"},"status":"skipped","errors":[],"processing_time":0.1,"timings":{}}""";
    private static final String PARTIAL_CONVERSION = """
            {"document":{"filename":"report.pdf","md_content":"# Page 1 only"},"status":"partial_success",
             "errors":[{"component_type":"pipeline","module_name":"StandardPdfPipeline","error_message":"page 2 timed out"}],
             "processing_time":0.1,"timings":{}}""";
    private static final String SUCCESSFUL_CONVERSION = """
            {"document":{"filename":"report.pdf","md_content":"# Report"},"status":"success","errors":[],
             "processing_time":0.1,"timings":{}}""";
    private static final String PARTIAL_JSON_CONVERSION = """
            {"document":{"filename":"report.pdf","json_content":{"schema_name":"DoclingDocument","version":"1.7.0",
             "name":"page-1-only"}},"status":"partial_success",
             "errors":[{"component_type":"pipeline","module_name":"StandardPdfPipeline","error_message":"page 2 timed out"}],
             "processing_time":0.1,"timings":{}}""";
    private static final String SUCCESSFUL_JSON_CONVERSION = """
            {"document":{"filename":"report.pdf","json_content":{"schema_name":"DoclingDocument","version":"1.7.0",
             "name":"report"}},"status":"success","errors":[],"processing_time":0.1,"timings":{}}""";

    private static final String FAILED_CHUNKING = """
            {"chunks":[],"documents":[{"kind":"ExportResult","content":{"filename":"report.pdf"},"status":"failure",
             "errors":[{"component_type":"pipeline","module_name":"StandardPdfPipeline","error_message":"page 2 timed out"}]}],
             "processing_time":0.1}""";
    private static final String PARTIAL_CHUNKING = """
            {"chunks":[],"documents":[{"kind":"ExportResult","content":{"filename":"report.pdf"},"status":"partial_success",
             "errors":[{"component_type":"pipeline","module_name":"StandardPdfPipeline","error_message":"page 2 timed out"}]}],
             "processing_time":0.1}""";
    private static final String SUCCESSFUL_CHUNKING = """
            {"chunks":[{"filename":"report.pdf","chunk_index":0,"text":"Report"}],
             "documents":[{"kind":"ExportResult","content":{"filename":"report.pdf"},"status":"success","errors":[]}],
             "processing_time":0.1}""";

    private HttpServer server;

    @AfterEach
    void stopStubServer() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    @ParameterizedTest
    @EnumSource(value = DoclingOperations.class,
                names = {
                        "CONVERT_TO_MARKDOWN", "CONVERT_TO_HTML", "EXTRACT_TEXT", "CONVERT_TO_JSON",
                        "EXTRACT_STRUCTURED_DATA", "EXTRACT_METADATA" })
    void aFailedDocumentFailsTheConversionWithTheErrorsOfTheServer(DoclingOperations operation) throws Exception {
        startStubServer(request -> FAILED_CONVERSION);

        Exchange exchange = send(operation, "");

        assertThat(exchange.getException()).isInstanceOf(DoclingConversionException.class)
                .hasMessageContaining("report.pdf")
                .hasMessageContaining("failure")
                .hasMessageContaining(PAGE_TIMED_OUT)
                .hasMessageNotContaining("No JSON content");
        DoclingConversionException exception = (DoclingConversionException) exchange.getException();
        assertThat(exception.getDocumentStatus()).isEqualTo("failure");
        assertThat(exception.getDocumentErrors()).containsExactly(PAGE_TIMED_OUT);
    }

    @Test
    void aFailedDocumentFailsTheConversionInAsyncModeToo() throws Exception {
        startStubServer(request -> FAILED_CONVERSION);

        Exchange exchange = send(DoclingOperations.CONVERT_TO_MARKDOWN, "&useAsyncMode=true");

        assertThat(exchange.getException()).isInstanceOf(DoclingConversionException.class)
                .hasMessageContaining(PAGE_TIMED_OUT);
    }

    @ParameterizedTest
    @EnumSource(value = DoclingOperations.class, names = { "CONVERT_TO_JSON", "EXTRACT_STRUCTURED_DATA" })
    void aFailedDocumentFailsTheTypedConversionInAsyncModeToo(DoclingOperations operation) throws Exception {
        startStubServer(request -> FAILED_CONVERSION);

        Exchange exchange = send(operation, "&useAsyncMode=true");

        assertThat(exchange.getException()).isInstanceOf(DoclingConversionException.class)
                .hasMessageContaining(PAGE_TIMED_OUT);
    }

    @Test
    void aPartialDocumentKeepsItsTypedContentInAsyncMode() throws Exception {
        startStubServer(request -> PARTIAL_JSON_CONVERSION);

        Exchange exchange = send(DoclingOperations.CONVERT_TO_JSON, "&useAsyncMode=true");

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getBody(DoclingDocument.class).getName()).isEqualTo("page-1-only");
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.DOCUMENT_STATUS)).isEqualTo("partial_success");
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.DOCUMENT_ERRORS, List.class))
                .containsExactly(PAGE_TIMED_OUT);
    }

    @Test
    void aFailedDocumentRemovesTheDocumentHeadersOfAnEarlierStep() throws Exception {
        startStubServer(request -> FAILED_CONVERSION);

        Exchange exchange = template.send(uri(DoclingOperations.CONVERT_TO_MARKDOWN, ""), e -> {
            e.getIn().setBody(SOURCE);
            // left by an earlier docling step of the route, about another document
            e.getIn().setHeader(DoclingHeaders.DOCUMENT_STATUS, "partial_success");
            e.getIn().setHeader(DoclingHeaders.DOCUMENT_ERRORS, List.of("stale"));
        });

        assertThat(exchange.getException()).isInstanceOf(DoclingConversionException.class);
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.DOCUMENT_STATUS)).isNull();
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.DOCUMENT_ERRORS)).isNull();
    }

    @Test
    void anUnknownOperationHeaderRemovesTheDocumentHeadersOfAnEarlierStep() throws Exception {
        startStubServer(request -> SUCCESSFUL_CONVERSION);

        Exchange exchange = template.send(uri(DoclingOperations.CONVERT_TO_MARKDOWN, ""), e -> {
            e.getIn().setBody(SOURCE);
            e.getIn().setHeader(DoclingHeaders.OPERATION, "NOT_AN_OPERATION");
            // left by an earlier docling step of the route, about another document
            e.getIn().setHeader(DoclingHeaders.DOCUMENT_STATUS, "partial_success");
            e.getIn().setHeader(DoclingHeaders.DOCUMENT_ERRORS, List.of("stale"));
        });

        assertThat(exchange.getException()).isNotNull();
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.DOCUMENT_STATUS)).isNull();
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.DOCUMENT_ERRORS)).isNull();
    }

    @Test
    void aSkippedDocumentFailsTheConversion() throws Exception {
        startStubServer(request -> SKIPPED_CONVERSION);

        Exchange exchange = send(DoclingOperations.CONVERT_TO_MARKDOWN, "");

        assertThat(exchange.getException()).isInstanceOf(DoclingConversionException.class)
                .hasMessageContaining("skipped")
                .hasMessageContaining("no error");
        assertThat(((DoclingConversionException) exchange.getException()).getDocumentErrors()).isEmpty();
    }

    @Test
    void aPartialDocumentKeepsItsContentAndGetsTheDocumentHeaders() throws Exception {
        startStubServer(request -> PARTIAL_CONVERSION);

        Exchange exchange = send(DoclingOperations.CONVERT_TO_MARKDOWN, "");

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getBody(String.class)).isEqualTo("# Page 1 only");
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.DOCUMENT_STATUS)).isEqualTo("partial_success");
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.DOCUMENT_ERRORS, List.class))
                .containsExactly(PAGE_TIMED_OUT);
        // the headers of the async tasks are not reused for the status of the document
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.TASK_STATUS)).isNull();
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.TASK_ERROR_MESSAGE)).isNull();
    }

    @Test
    void aPartialDocumentFailsWithFailOnPartialSuccess() throws Exception {
        startStubServer(request -> PARTIAL_CONVERSION);

        Exchange exchange = send(DoclingOperations.CONVERT_TO_MARKDOWN, "&failOnPartialSuccess=true");

        assertThat(exchange.getException()).isInstanceOf(DoclingConversionException.class)
                .hasMessageContaining("partial_success")
                .hasMessageContaining("failOnPartialSuccess")
                .hasMessageContaining(PAGE_TIMED_OUT);
        assertThat(((DoclingConversionException) exchange.getException()).getDocumentStatus())
                .isEqualTo("partial_success");
    }

    @Test
    void aSuccessfulDocumentGetsNoDocumentHeaders() throws Exception {
        startStubServer(request -> SUCCESSFUL_CONVERSION);

        Exchange exchange = template.send(uri(DoclingOperations.CONVERT_TO_MARKDOWN, ""), e -> {
            e.getIn().setBody(SOURCE);
            // left by an earlier docling step of the route, about another document
            e.getIn().setHeader(DoclingHeaders.DOCUMENT_STATUS, "partial_success");
            e.getIn().setHeader(DoclingHeaders.DOCUMENT_ERRORS, List.of("stale"));
        });

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getBody(String.class)).isEqualTo("# Report");
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.DOCUMENT_STATUS)).isNull();
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.DOCUMENT_ERRORS)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "CHUNK_HYBRID&contentInBody=true", "CHUNK_HYBRID&contentInBody=false",
            "CHUNK_HIERARCHICAL&contentInBody=true" })
    void aFailedDocumentFailsTheChunking(String operationAndOptions) throws Exception {
        startStubServer(request -> FAILED_CHUNKING);

        Exchange exchange = template.send(uri(operationAndOptions), e -> e.getIn().setBody(SOURCE));

        assertThat(exchange.getException()).isInstanceOf(DoclingConversionException.class)
                .hasMessageContaining("report.pdf")
                .hasMessageContaining("failure")
                .hasMessageContaining(PAGE_TIMED_OUT);
    }

    @Test
    void aPartialDocumentGivesNoChunksAndGetsTheDocumentHeaders() throws Exception {
        startStubServer(request -> PARTIAL_CHUNKING);

        Exchange exchange = template.send(uri("CHUNK_HYBRID&contentInBody=true"), e -> e.getIn().setBody(SOURCE));

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getBody(List.class)).isEmpty();
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.DOCUMENT_STATUS)).isEqualTo("partial_success");
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.DOCUMENT_ERRORS, List.class))
                .containsExactly(PAGE_TIMED_OUT);
    }

    @Test
    void aPartialDocumentFailsTheChunkingWithFailOnPartialSuccess() throws Exception {
        startStubServer(request -> PARTIAL_CHUNKING);

        Exchange exchange = template.send(uri("CHUNK_HIERARCHICAL&failOnPartialSuccess=true"),
                e -> e.getIn().setBody(SOURCE));

        assertThat(exchange.getException()).isInstanceOf(DoclingConversionException.class)
                .hasMessageContaining("partial_success");
    }

    @Test
    void aSuccessfulChunkingGetsNoDocumentHeaders() throws Exception {
        startStubServer(request -> SUCCESSFUL_CHUNKING);

        Exchange exchange = template.send(uri("CHUNK_HYBRID&contentInBody=false"), e -> e.getIn().setBody(SOURCE));

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getBody(ChunkDocumentResponse.class).getChunks()).hasSize(1);
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.DOCUMENT_STATUS)).isNull();
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.DOCUMENT_ERRORS)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "CHUNK_HYBRID&contentInBody=true", "CHUNK_HYBRID&contentInBody=false",
            "CHUNK_HIERARCHICAL&contentInBody=true", "CHUNK_HIERARCHICAL&contentInBody=false" })
    void aPartialDocumentGivesNoChunkTexts(String operationAndOptions) throws Exception {
        // CAMEL-28416: the route filters the empty List out, or sets failOnPartialSuccess, as embeddings fail without text
        startStubServer(request -> PARTIAL_CHUNKING);
        String route = "chunk-texts-" + operationAndOptions.replaceAll("\\W", "-");
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:" + route)
                        .to(uri(operationAndOptions))
                        .transformDataType(new DataType("docling:chunk-texts"));
            }
        });

        Exchange exchange = template.send("direct:" + route, e -> e.getIn().setBody(SOURCE));

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getBody(List.class)).isEmpty();
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.CHUNK_METADATAS, List.class)).isEmpty();
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.DOCUMENT_STATUS)).isEqualTo("partial_success");
    }

    @Test
    void aChunkingRemovesTheChunkMetadataOfAnEarlierStep() throws Exception {
        startStubServer(request -> SUCCESSFUL_CHUNKING);

        Exchange exchange = template.send(uri("CHUNK_HYBRID&contentInBody=true"), e -> {
            e.getIn().setBody(SOURCE);
            // left by the docling:chunk-texts transformer of an earlier step, about another document
            e.getIn().setHeader(DoclingHeaders.CHUNK_METADATAS, List.of("{\"chunk_index\":0}", "{\"chunk_index\":1}"));
        });

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getBody(List.class)).hasSize(1);
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.CHUNK_METADATAS)).isNull();
    }

    @ParameterizedTest
    @EnumSource(value = DoclingOperations.class, names = { "BATCH_CONVERT_TO_MARKDOWN", "BATCH_EXTRACT_STRUCTURED_DATA" })
    void aBatchCountsAFailedDocumentAsAFailureAndRecordsTheStatusOfEachDocument(DoclingOperations operation)
            throws Exception {
        startStubServer(DoclingServeDocumentStatusTest::answerByDocument);

        Exchange exchange = template.send(uri(operation, ""), e -> {
            e.getIn().setBody(List.of("https://example.com/good.pdf", "https://example.com/partial.pdf",
                    "https://example.com/bad.pdf"));
            e.getIn().setHeader(DoclingHeaders.BATCH_FAIL_ON_FIRST_ERROR, false);
        });

        assertThat(exchange.getException()).isNull();
        BatchProcessingResults results = exchange.getMessage().getBody(BatchProcessingResults.class);
        assertThat(results.getSuccessCount()).isEqualTo(2);
        assertThat(results.getFailureCount()).isEqualTo(1);
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.BATCH_FAILURE_COUNT)).isEqualTo(1);

        BatchConversionResult good = results.getResults().get(0);
        assertThat(good.isSuccess()).isTrue();
        assertThat(good.getDocumentStatus()).isEqualTo("success");
        assertThat(good.getDocumentErrors()).isEmpty();

        BatchConversionResult partial = results.getResults().get(1);
        assertThat(partial.isSuccess()).isTrue();
        assertThat(partial.getDocumentStatus()).isEqualTo("partial_success");
        assertThat(partial.getDocumentErrors()).containsExactly(PAGE_TIMED_OUT);
        // the content that was converted is kept
        assertThat(partial.getResult())
                .contains(operation == DoclingOperations.BATCH_CONVERT_TO_MARKDOWN ? "# Page 1 only" : "page-1-only");

        BatchConversionResult bad = results.getResults().get(2);
        assertThat(bad.isSuccess()).isFalse();
        assertThat(bad.getDocumentStatus()).isEqualTo("failure");
        assertThat(bad.getDocumentErrors()).containsExactly(PAGE_TIMED_OUT);
        assertThat(bad.getErrorMessage()).contains(PAGE_TIMED_OUT);
        // only the exception that stops a batch keeps the failure, not the results returned to the route
        assertThat(bad.getFailure()).isNull();
    }

    @Test
    void aBatchCountsAPartialDocumentAsAFailureWithFailOnPartialSuccess() throws Exception {
        startStubServer(DoclingServeDocumentStatusTest::answerByDocument);

        Exchange exchange = template.send(uri(DoclingOperations.BATCH_CONVERT_TO_MARKDOWN, "&failOnPartialSuccess=true"),
                e -> {
                    e.getIn().setBody(List.of("https://example.com/good.pdf", "https://example.com/partial.pdf"));
                    e.getIn().setHeader(DoclingHeaders.BATCH_FAIL_ON_FIRST_ERROR, false);
                });

        BatchProcessingResults results = exchange.getMessage().getBody(BatchProcessingResults.class);
        assertThat(results.getSuccessCount()).isEqualTo(1);
        assertThat(results.getFailureCount()).isEqualTo(1);
        assertThat(results.getResults().get(1).getDocumentStatus()).isEqualTo("partial_success");
    }

    @Test
    void aBatchStopsAtAFailedDocumentWithBatchFailOnFirstError() throws Exception {
        startStubServer(DoclingServeDocumentStatusTest::answerByDocument);

        Exchange exchange = template.send(uri(DoclingOperations.BATCH_CONVERT_TO_MARKDOWN, "&batchFailOnFirstError=true"),
                e -> e.getIn().setBody(List.of("https://example.com/bad.pdf")));

        assertThat(exchange.getException())
                .hasMessageContaining("failed for document: https://example.com/bad.pdf")
                .hasMessageContaining(PAGE_TIMED_OUT)
                // so that onException(DoclingConversionException.class) matches
                .hasCauseInstanceOf(DoclingConversionException.class);
    }

    @Test
    void checkConversionStatusReportsAFailedDocumentAsAFailedTask() {
        pendingAsyncTasks().put("task-failure", new AsyncTaskEntry("task-failure", completed("failure", null), "markdown"));

        Exchange exchange = template.send("docling:convert?operation=CHECK_CONVERSION_STATUS&useDoclingServe=true", e -> {
            e.getIn().setHeader(DoclingHeaders.TASK_ID, "task-failure");
            // left by the check of another task on the same exchange
            e.getIn().setHeader(DoclingHeaders.DOCUMENT_STATUS, "partial_success");
            e.getIn().setHeader(DoclingHeaders.TASK_RESULT, "# Another document");
        });

        ConversionStatus status = exchange.getMessage().getBody(ConversionStatus.class);
        assertThat(status.getStatus()).isEqualTo(ConversionStatus.Status.FAILED);
        assertThat(status.getResult()).isNull();
        assertThat(status.getErrorMessage()).contains("failure").contains(PAGE_TIMED_OUT);
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.TASK_STATUS)).isEqualTo("FAILED");
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.TASK_ERROR_MESSAGE, String.class))
                .contains(PAGE_TIMED_OUT);
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.DOCUMENT_STATUS)).isNull();
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.TASK_RESULT)).isNull();
    }

    @Test
    void checkConversionStatusKeepsThePartialContentAndSetsTheDocumentHeaders() {
        pendingAsyncTasks().put("task-partial",
                new AsyncTaskEntry("task-partial", completed("partial_success", "# Page 1 only"), "markdown"));

        Exchange exchange = template.send("docling:convert?operation=CHECK_CONVERSION_STATUS&useDoclingServe=true", e -> {
            e.getIn().setHeader(DoclingHeaders.TASK_ID, "task-partial");
            // left by the check of another task on the same exchange
            e.getIn().setHeader(DoclingHeaders.TASK_ERROR_MESSAGE, "another task failed");
        });

        ConversionStatus status = exchange.getMessage().getBody(ConversionStatus.class);
        assertThat(status.getStatus()).isEqualTo(ConversionStatus.Status.COMPLETED);
        assertThat(status.getResult()).isEqualTo("# Page 1 only");
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.TASK_RESULT)).isEqualTo("# Page 1 only");
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.TASK_STATUS)).isEqualTo("COMPLETED");
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.TASK_ERROR_MESSAGE)).isNull();
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.DOCUMENT_STATUS)).isEqualTo("partial_success");
        assertThat(exchange.getMessage().getHeader(DoclingHeaders.DOCUMENT_ERRORS, List.class))
                .containsExactly(PAGE_TIMED_OUT);
    }

    @Test
    void checkConversionStatusReportsAPartialDocumentAsAFailedTaskWithFailOnPartialSuccess() {
        pendingAsyncTasks().put("task-partial",
                new AsyncTaskEntry("task-partial", completed("partial_success", "# Page 1 only"), "markdown"));

        Exchange exchange = checkConversionStatus("task-partial", "&failOnPartialSuccess=true");

        ConversionStatus status = exchange.getMessage().getBody(ConversionStatus.class);
        assertThat(status.getStatus()).isEqualTo(ConversionStatus.Status.FAILED);
        assertThat(status.getErrorMessage()).contains("partial_success").contains(PAGE_TIMED_OUT);
    }

    private Exchange checkConversionStatus(String taskId, String options) {
        return template.send("docling:convert?operation=CHECK_CONVERSION_STATUS&useDoclingServe=true" + options,
                e -> e.getIn().setHeader(DoclingHeaders.TASK_ID, taskId));
    }

    private Map<String, AsyncTaskEntry> pendingAsyncTasks() {
        return context.getComponent("docling", DoclingComponent.class).getPendingAsyncTasks();
    }

    private static CompletableFuture<ConvertDocumentResponse> completed(String status, String markdown) {
        return CompletableFuture.completedFuture(InBodyConvertDocumentResponse.builder()
                .document(DocumentResponse.builder().filename("report.pdf").markdownContent(markdown).build())
                .status(status)
                .error(ErrorItem.builder()
                        .componentType("pipeline").moduleName("StandardPdfPipeline").errorMessage("page 2 timed out")
                        .build())
                .build());
    }

    private static String answerByDocument(String request) {
        boolean json = request.contains("\"json\"");
        if (request.contains("bad.pdf")) {
            return FAILED_CONVERSION;
        } else if (request.contains("partial.pdf")) {
            return json ? PARTIAL_JSON_CONVERSION : PARTIAL_CONVERSION;
        }
        return json ? SUCCESSFUL_JSON_CONVERSION : SUCCESSFUL_CONVERSION;
    }

    private Exchange send(DoclingOperations operation, String options) {
        return template.send(uri(operation, options), e -> e.getIn().setBody(SOURCE));
    }

    private String uri(DoclingOperations operation, String options) {
        return uri(operation.name() + options);
    }

    private String uri(String operationAndOptions) {
        return "docling:convert?useDoclingServe=true&allowUrlSource=true&doclingServeUrl=http://localhost:"
               + server.getAddress().getPort() + "&operation=" + operationAndOptions;
    }

    /**
     * Starts a stub docling-serve that answers every conversion and chunking request with the JSON the given function
     * returns for the request body. The async API answers that the task succeeded, and its result is that JSON too.
     */
    private void startStubServer(UnaryOperator<String> answer) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            String request;
            try (InputStream in = exchange.getRequestBody()) {
                request = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            String path = exchange.getRequestURI().getPath();
            String json;
            if (path.endsWith("/async") || path.startsWith("/v1/status/poll/")) {
                json = "{\"task_id\":\"stub-task\",\"task_status\":\"success\"}";
            } else if (path.startsWith("/v1/result/")) {
                json = answer.apply("");
            } else {
                json = answer.apply(request);
            }
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
    }
}
