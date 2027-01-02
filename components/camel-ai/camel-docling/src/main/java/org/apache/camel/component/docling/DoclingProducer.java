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

import java.io.BufferedReader;
import java.io.File;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import ai.docling.core.DoclingDocument;
import ai.docling.core.DoclingDocument.BaseTextItem;
import ai.docling.core.DoclingDocument.DocItemLabel;
import ai.docling.core.DoclingDocument.DocumentOrigin;
import ai.docling.serve.api.DoclingServeApi;
import ai.docling.serve.api.chunk.request.ChunkDocumentRequest;
import ai.docling.serve.api.chunk.request.HierarchicalChunkDocumentRequest;
import ai.docling.serve.api.chunk.request.HybridChunkDocumentRequest;
import ai.docling.serve.api.chunk.request.options.HierarchicalChunkerOptions;
import ai.docling.serve.api.chunk.request.options.HybridChunkerOptions;
import ai.docling.serve.api.chunk.response.ChunkDocumentResponse;
import ai.docling.serve.api.convert.request.ConvertDocumentRequest;
import ai.docling.serve.api.convert.request.options.ConvertDocumentOptions;
import ai.docling.serve.api.convert.request.options.HeadingHierarchyOptions;
import ai.docling.serve.api.convert.request.options.ImageRefMode;
import ai.docling.serve.api.convert.request.options.OcrEngine;
import ai.docling.serve.api.convert.request.options.OutputFormat;
import ai.docling.serve.api.convert.request.options.PdfBackend;
import ai.docling.serve.api.convert.request.options.ProcessingPipeline;
import ai.docling.serve.api.convert.request.options.TableFormerMode;
import ai.docling.serve.api.convert.request.source.FileSource;
import ai.docling.serve.api.convert.request.source.HttpSource;
import ai.docling.serve.api.convert.response.ConvertDocumentResponse;
import ai.docling.serve.api.convert.response.DocumentResponse;
import ai.docling.serve.api.convert.response.InBodyConvertDocumentResponse;
import ai.docling.serve.api.task.request.TaskStatusPollRequest;
import ai.docling.serve.api.task.response.TaskStatus;
import ai.docling.serve.api.task.response.TaskStatusPollResponse;
import ai.docling.serve.client.DoclingServeClientBuilderFactory;
import ai.docling.serve.client.DoclingServeClientException;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.StreamCache;
import org.apache.camel.WrappedFile;
import org.apache.camel.spi.ThreadPoolProfile;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.support.OAuthHelper;
import org.apache.camel.support.SynchronizationAdapter;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.concurrent.ThreadPoolRejectedPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Producer for Docling document processing operations.
 */
public class DoclingProducer extends DefaultProducer {

    private static final Logger LOG = LoggerFactory.getLogger(DoclingProducer.class);

    // the name of a temp file that createSecureTempFile generates
    private static final Pattern GENERATED_FILE_NAME = Pattern.compile("docling-\\d+\\.tmp");
    private static final Pattern WINDOWS_DEVICE_NAME
            = Pattern.compile("(con|prn|aux|nul|com\\d|lpt\\d)(\\..*)?", Pattern.CASE_INSENSITIVE);
    // most file systems allow 255 bytes
    private static final int MAX_FILE_NAME_BYTES = 200;
    private static final int MAX_EXTENSION_LENGTH = 20;

    /**
     * The OCR language of the docling CLI command when neither the endpoint nor the message names one.
     */
    static final String DEFAULT_CLI_OCR_LANGUAGE = "en";

    /**
     * What the sync endpoint of docling-serve answers, with a 404, when the conversion task failed on the server.
     */
    private static final String TASK_RESULT_NOT_FOUND = "Task result not found";

    /**
     * Exchange property set to {@code true} by {@link #getInputPath(Exchange)} when the input was written to a temp
     * file (String, byte[] or InputStream body). Used by {@link #executeDoclingCommand(String, String, Exchange)} to
     * fail when {@code contentInBody=false} would place the output in the temp input directory, which is deleted when
     * the exchange completes. The property is cleared at the start of every {@link #getInputPath} call so it always
     * reflects the current call, not a previous one on the same exchange.
     */
    static final String TEMP_INPUT_PROPERTY = "DoclingTempInput";

    /**
     * Recognized docling CLI flags. Only these flags are permitted in custom arguments (allowlist approach). Flags
     * managed by the producer ({@code --output}, {@code -o}, {@code --output-file}) are excluded and checked
     * separately. Left out on purpose: {@code --trust-remote-code}, which runs the code of a model repository, and
     * {@code --html-image-fetch}, {@code --html-image-headers} and {@code --html-image-headers-origin}, which make
     * docling fetch the images of an HTML document, with the given headers.
     */
    private static final Set<String> ALLOWED_DOCLING_FLAGS = Set.of(
            // Input/output format
            "--from", "--to",
            // Pipeline
            "--pipeline", "--vlm-model", "--asr-model",
            "--vlm-max-new-tokens", "--doclang-tasks", "--asr-language",
            // OCR (--force-ocr and --psm are deprecated by docling in favour of --ocr-mode and --ocr-option)
            "--ocr", "--no-ocr", "--force-ocr", "--no-force-ocr",
            "--ocr-engine", "--ocr-lang", "--psm",
            "--ocr-mode", "--ocr-option",
            "--replace-broken-text-layer", "--no-replace-broken-text-layer",
            // Layout
            "--layout-engine", "--layout-option",
            // Tables
            "--tables", "--no-tables", "--table-mode",
            "--table-structure-engine", "--table-structure-option",
            // PDF
            "--pdf-backend", "--pdf-password",
            "--page-range", "--parser-threads",
            "--heading-hierarchy", "--no-heading-hierarchy",
            "--extract-form-fields", "--no-extract-form-fields",
            // Enrichment
            "--enrich-code", "--no-enrich-code",
            "--enrich-formula", "--no-enrich-formula",
            "--enrich-picture-classes", "--no-enrich-picture-classes",
            "--enrich-picture-description", "--no-enrich-picture-description",
            "--enrich-chart-extraction", "--no-enrich-chart-extraction",
            "--chart-extraction-preset",
            // Output formatting
            "--image-export-mode",
            "--show-layout", "--no-show-layout",
            // Advanced
            "--headers", "--artifacts-path",
            "--enable-remote-services", "--no-enable-remote-services",
            "--allow-external-plugins", "--no-allow-external-plugins",
            "--show-external-plugins", "--no-show-external-plugins",
            "--document-timeout", "--device", "--num-threads", "--page-batch-size",
            // Debug
            "--verbose", "--quiet",
            "--debug-visualize-cells", "--no-debug-visualize-cells",
            "--debug-visualize-ocr", "--no-debug-visualize-ocr",
            "--debug-visualize-layout", "--no-debug-visualize-layout",
            "--debug-visualize-tables", "--no-debug-visualize-tables",
            // Performance / error handling
            "--abort-on-error", "--no-abort-on-error", "--fail-on",
            "--profiling", "--no-profiling",
            "--save-profiling", "--no-save-profiling",
            // Info
            "--version", "--help", "--logo");

    /**
     * Flags managed by the producer that must not be overridden through custom arguments. The output directory is
     * controlled by the producer via endpoint configuration or the {@link DoclingHeaders#OUTPUT_FILE_PATH} header, and
     * the producer reads the output files from it.
     */
    private static final Set<String> PRODUCER_MANAGED_FLAGS = Set.of("--output", "-o", "--output-file");

    /**
     * The flags whose value is a {@code KEY=VALUE} option of the engine of a stage. docling decodes the value as JSON
     * first, and as a plain string otherwise.
     */
    private static final Set<String> ENGINE_OPTION_FLAGS
            = Set.of("--ocr-option", "--layout-option", "--table-structure-option");

    /**
     * The engine options that a custom argument must not set: those that choose an executable, such as
     * {@code tesseract_cmd} of the Tesseract engine, a remote endpoint, such as {@code url} of the KServe engines, or
     * the headers sent to it. The keys are matched by pattern, so that a new option of docling or an option of an
     * external plugin is rejected as well. No other option of the engines of docling 2.157.0 matches.
     */
    private static final Pattern REJECTED_ENGINE_OPTION_KEY
            = Pattern.compile(".*_cmd|.*url.*|.*endpoint.*|headers", Pattern.CASE_INSENSITIVE);

    private static final Pattern ENGINE_OPTION_KEY = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private static final Pattern PATH_SEPARATORS = Pattern.compile("[/\\\\]");

    private static final Pattern WINDOWS_DRIVE = Pattern.compile("[A-Za-z]:");

    private static final boolean POSIX_SUPPORTED = FileSystems.getDefault().supportedFileAttributeViews().contains("posix");

    // Owner-only permissions: rwx for directories, rw for files
    private static final Set<PosixFilePermission> DIR_PERMISSIONS_700 = EnumSet.of(
            PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE,
            PosixFilePermission.OWNER_EXECUTE);

    private static final Set<PosixFilePermission> FILE_PERMISSIONS_600 = EnumSet.of(
            PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE);

    private DoclingConfiguration configuration;
    private DoclingServeApi doclingServeApi;
    private ObjectMapper objectMapper;
    private Map<String, AsyncTaskEntry> pendingAsyncTasks;
    private AtomicLong taskIdCounter;

    public DoclingProducer(DoclingEndpoint endpoint) {
        super(endpoint);
        this.configuration = endpoint.getConfiguration();
        this.objectMapper = JsonMapper.builderWithJackson2Defaults().build();
        DoclingComponent component = (DoclingComponent) endpoint.getComponent();
        this.pendingAsyncTasks = component.getPendingAsyncTasks();
        this.taskIdCounter = component.getTaskIdCounter();
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        if (configuration.isUseDoclingServe()) {
            if (ObjectHelper.isNotEmpty(configuration.getPageRange())) {
                // fail at start instead of on every message
                parsePageRange(configuration.getPageRange());
            }

            String baseUrl = configuration.getDoclingServeUrl();
            if (baseUrl.endsWith("/")) {
                baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
            }

            var builder = DoclingServeClientBuilderFactory.newBuilder()
                    .baseUrl(baseUrl)
                    .readTimeout(Duration.ofMillis(configuration.getProcessTimeout()))
                    .asyncPollInterval(Duration.ofMillis(configuration.getAsyncPollInterval()))
                    .asyncTimeout(Duration.ofMillis(configuration.getAsyncTimeout()));

            // Apply the authentication configured on the endpoint.
            // Note: when oauthProfile is set, the BearerTokenDoclingServeClient below always sends
            // Authorization: Bearer. If authenticationScheme=API_KEY and authenticationToken are also set,
            // the X-Api-Key header is added in addition to the Bearer header by the builder below.
            // This is intentional: oauthProfile overrides the scheme to Bearer for per-request token refresh.
            if (configuration.getAuthenticationScheme() == AuthenticationScheme.API_KEY
                    && configuration.getAuthenticationToken() != null) {
                builder.apiKey(configuration.getAuthenticationToken());
            }

            boolean useBearerToken = configuration.getAuthenticationScheme() == AuthenticationScheme.BEARER
                    || ObjectHelper.isNotEmpty(configuration.getOauthProfile());
            // Only create the bearer-token client when there is actually something to send: a static token
            // or an OAuth profile that will supply one at request time.
            if (useBearerToken && (ObjectHelper.isNotEmpty(configuration.getOauthProfile())
                    || configuration.getAuthenticationToken() != null)) {
                // the client can only send a static bearer token, so the Authorization header is added by this
                // subclass.
                // When oauthProfile is set the token supplier re-resolves the token on every request so that
                // short-lived OAuth tokens are refreshed automatically (camel-oauth caches them until expiry).
                // Otherwise the configured static authenticationToken is used directly.
                doclingServeApi = new BearerTokenDoclingServeClient(builder, resolveBearerTokenSupplier());
            } else {
                doclingServeApi = builder.build();
            }

            String authDesc = ObjectHelper.isNotEmpty(configuration.getOauthProfile())
                    ? "BEARER (OAuth, profile=" + configuration.getOauthProfile() + ", per-request)"
                    : configuration.getAuthenticationScheme().name();
            LOG.info("DoclingProducer configured to use docling-serve API at: {} with authentication: {} (async mode: {})",
                    configuration.getDoclingServeUrl(),
                    authDesc,
                    configuration.isUseAsyncMode());
        } else {
            LOG.info("DoclingProducer configured to use docling CLI command");
        }
    }

    /**
     * Returns a {@link Supplier} for the bearer token used by the {@link BearerTokenDoclingServeClient}. When an
     * {@code oauthProfile} is configured the supplier re-resolves the token on every call so that short-lived OAuth
     * tokens are refreshed automatically; otherwise it returns the configured static {@code authenticationToken}.
     */
    private Supplier<String> resolveBearerTokenSupplier() {
        if (ObjectHelper.isNotEmpty(configuration.getOauthProfile())) {
            String profile = configuration.getOauthProfile();
            return () -> {
                try {
                    return OAuthHelper.resolveOAuthToken(getEndpoint().getCamelContext(), profile);
                } catch (Exception e) {
                    throw new RuntimeException(
                            "Failed to resolve OAuth token for oauthProfile '" + profile + "': " + e.getMessage(), e);
                }
            };
        }
        return () -> configuration.getAuthenticationToken();
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        if (doclingServeApi != null) {
            doclingServeApi = null;
            LOG.info("DoclingServeApi reference cleared");
        }
    }

    DoclingServeApi getDoclingServeApi() {
        return doclingServeApi;
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        LOG.debug("DoclingProducer processing exchange with message ID: {}", exchange.getExchangeId());
        // the document status headers tell about the document of this operation only, not of an earlier docling step
        exchange.getIn().removeHeader(DoclingHeaders.DOCUMENT_STATUS);
        exchange.getIn().removeHeader(DoclingHeaders.DOCUMENT_ERRORS);
        // the metadata of the chunks of an earlier document, which would be paired with the texts of this one
        exchange.getIn().removeHeader(DoclingHeaders.CHUNK_METADATAS);

        DoclingOperations operation = getOperation(exchange);
        LOG.debug("DoclingProducer performing operation: {}", operation);

        switch (operation) {
            case CONVERT_TO_MARKDOWN:
                processConvertToMarkdown(exchange);
                break;
            case CONVERT_TO_HTML:
                processConvertToHTML(exchange);
                break;
            case CONVERT_TO_JSON:
                processConvertToJSON(exchange);
                break;
            case EXTRACT_TEXT:
                processExtractText(exchange);
                break;
            case EXTRACT_STRUCTURED_DATA:
                processExtractStructuredData(exchange);
                break;
            case SUBMIT_ASYNC_CONVERSION:
                processSubmitAsyncConversion(exchange);
                break;
            case CHECK_CONVERSION_STATUS:
                processCheckConversionStatus(exchange);
                break;
            case BATCH_CONVERT_TO_MARKDOWN:
                processBatchConversion(exchange, "markdown");
                break;
            case BATCH_CONVERT_TO_HTML:
                processBatchConversion(exchange, "html");
                break;
            case BATCH_CONVERT_TO_JSON:
                processBatchConversion(exchange, "json");
                break;
            case BATCH_EXTRACT_TEXT:
                processBatchConversion(exchange, "text");
                break;
            case BATCH_EXTRACT_STRUCTURED_DATA:
                processBatchStructuredData(exchange);
                break;
            case EXTRACT_METADATA:
                processExtractMetadata(exchange);
                break;
            case CHUNK_HYBRID:
                processChunkHybrid(exchange);
                break;
            case CHUNK_HIERARCHICAL:
                processChunkHierarchical(exchange);
                break;
            default:
                throw new IllegalArgumentException("Unsupported operation: " + operation);
        }
    }

    private DoclingOperations getOperation(Exchange exchange) {
        DoclingOperations operation = exchange.getIn().getHeader(DoclingHeaders.OPERATION, DoclingOperations.class);
        if (operation == null) {
            operation = configuration.getOperation();
        }
        return operation;
    }

    private void processConvertToMarkdown(Exchange exchange) throws Exception {
        LOG.debug("DoclingProducer converting to markdown");
        if (configuration.isUseDoclingServe()) {
            String inputPath = getInputPath(exchange);
            String result = convertUsingDoclingServe(inputPath, "markdown", exchange);
            exchange.getIn().setBody(result);
        } else {
            String inputPath = getInputPath(exchange);
            exchange.getIn().setBody(executeDoclingCommand(inputPath, "markdown", exchange));
        }
    }

    private void processConvertToHTML(Exchange exchange) throws Exception {
        LOG.debug("DoclingProducer converting to HTML");
        if (configuration.isUseDoclingServe()) {
            String inputPath = getInputPath(exchange);
            String result = convertUsingDoclingServe(inputPath, "html", exchange);
            exchange.getIn().setBody(result);
        } else {
            String inputPath = getInputPath(exchange);
            exchange.getIn().setBody(executeDoclingCommand(inputPath, "html", exchange));
        }
    }

    private void processConvertToJSON(Exchange exchange) throws Exception {
        String inputPath = getInputPath(exchange);
        if (configuration.isUseDoclingServe()) {
            ConvertDocumentRequest request = buildConvertRequest(inputPath, "json", resolveOcrSettings(exchange));
            exchange.getIn().setBody(convertToDoclingDocument(request, exchange));
        } else {
            String result = executeDoclingCommandForContent(inputPath, "json", exchange);
            exchange.getIn().setBody(parseDoclingDocument(result));
        }
    }

    private void processExtractText(Exchange exchange) throws Exception {
        if (configuration.isUseDoclingServe()) {
            String inputPath = getInputPath(exchange);
            String result = convertUsingDoclingServe(inputPath, "text", exchange);
            exchange.getIn().setBody(result);
        } else {
            String inputPath = getInputPath(exchange);
            exchange.getIn().setBody(executeDoclingCommand(inputPath, "text", exchange));
        }
    }

    private void processExtractStructuredData(Exchange exchange) throws Exception {
        String inputPath = getInputPath(exchange);
        if (configuration.isUseDoclingServe()) {
            ConvertDocumentRequest request = buildStructuredDataRequest(inputPath, resolveOcrSettings(exchange));
            exchange.getIn().setBody(convertToDoclingDocument(request, exchange));
        } else {
            String result = executeDoclingCommandForContent(inputPath, "json", exchange);
            exchange.getIn().setBody(parseDoclingDocument(result));
        }
    }

    private void processSubmitAsyncConversion(Exchange exchange) throws Exception {
        LOG.debug("DoclingProducer submitting async conversion");

        if (!configuration.isUseDoclingServe()) {
            throw new IllegalStateException(
                    "SUBMIT_ASYNC_CONVERSION operation requires docling-serve mode (useDoclingServe=true)");
        }

        String outputFormat = resolveOutputFormat(exchange);
        if (ObjectHelper.isNotEmpty(outputFormat)) {
            // reject an unknown format before the document is read: a stream body stays readable for the error handler
            mapToOutputFormat(outputFormat);
        }

        String inputPath = getInputPath(exchange);

        // Start async conversion
        ConvertDocumentRequest request = buildConvertRequest(inputPath, outputFormat, resolveOcrSettings(exchange));
        CompletableFuture<ConvertDocumentResponse> asyncResult
                = doclingServeApi.convertSourceAsync(request).toCompletableFuture();

        // Generate a unique task ID and store the future with timestamp for later status checks
        String taskId = "task-" + taskIdCounter.incrementAndGet();
        AsyncTaskEntry taskEntry = new AsyncTaskEntry(taskId, asyncResult, outputFormat);
        pendingAsyncTasks.put(taskId, taskEntry);
        LOG.debug("Started async conversion with task ID: {} at {}", taskId, taskEntry.getCreatedAtMs());

        // Set task ID in body and header
        exchange.getIn().setBody(taskId);
        exchange.getIn().setHeader(DoclingHeaders.TASK_ID, taskId);
    }

    /**
     * The output format of SUBMIT_ASYNC_CONVERSION: the header, or the outputFormat option when the header is not set
     * or empty. Package-private so that DoclingServeOutputFormatTest can resolve it the way the producer does.
     */
    String resolveOutputFormat(Exchange exchange) {
        String outputFormat = exchange.getIn().getHeader(DoclingHeaders.OUTPUT_FORMAT, String.class);
        if (ObjectHelper.isEmpty(outputFormat)) {
            outputFormat = configuration.getOutputFormat();
        }
        return outputFormat;
    }

    private void processCheckConversionStatus(Exchange exchange) throws Exception {
        LOG.debug("DoclingProducer checking conversion status");

        if (!configuration.isUseDoclingServe()) {
            throw new IllegalStateException(
                    "CHECK_CONVERSION_STATUS operation requires docling-serve mode (useDoclingServe=true)");
        }

        // Get task ID from header or body
        String taskId = exchange.getIn().getHeader(DoclingHeaders.TASK_ID, String.class);
        if (taskId == null) {
            Object body = exchange.getIn().getBody();
            if (body instanceof String bodyString) {
                taskId = bodyString;
            } else {
                throw new IllegalArgumentException("Task ID must be provided in header CamelDoclingTaskId or in message body");
            }
        }

        LOG.debug("Checking status for task ID: {}", taskId);

        // Check conversion status using docling-java Task API
        ConversionStatus status = checkConversionStatusInternal(taskId, exchange.getIn());

        // Set status object in body
        exchange.getIn().setBody(status);

        // Set individual status fields as headers for easy access, without those of an earlier check of another task
        exchange.getIn().removeHeader(DoclingHeaders.TASK_PROGRESS);
        exchange.getIn().removeHeader(DoclingHeaders.TASK_RESULT);
        exchange.getIn().removeHeader(DoclingHeaders.TASK_ERROR_MESSAGE);
        exchange.getIn().setHeader(DoclingHeaders.TASK_ID, status.getTaskId());
        exchange.getIn().setHeader(DoclingHeaders.TASK_STATUS, status.getStatus().toString());

        if (status.getProgress() != null) {
            exchange.getIn().setHeader(DoclingHeaders.TASK_PROGRESS, status.getProgress());
        }

        if (status.isCompleted() && status.getResult() != null) {
            exchange.getIn().setHeader(DoclingHeaders.TASK_RESULT, status.getResult());
        }

        if (status.isFailed() && status.getErrorMessage() != null) {
            exchange.getIn().setHeader(DoclingHeaders.TASK_ERROR_MESSAGE, status.getErrorMessage());
        }
    }

    private ConversionStatus checkConversionStatusInternal(String taskId, Message message) {
        LOG.debug("Checking status for task: {}", taskId);

        // Check the local pending tasks map first (tasks submitted via SUBMIT_ASYNC_CONVERSION)
        AsyncTaskEntry taskEntry = pendingAsyncTasks.get(taskId);
        if (taskEntry != null) {
            return checkLocalAsyncTask(taskEntry, message);
        }

        // Fall back to server-side task polling
        try {
            TaskStatusPollRequest pollRequest = TaskStatusPollRequest.builder()
                    .taskId(taskId)
                    .build();

            TaskStatusPollResponse pollResponse = doclingServeApi.pollTaskStatus(pollRequest);
            TaskStatus taskStatus = pollResponse.getTaskStatus();

            ConversionStatus.Status status;
            switch (taskStatus) {
                case PENDING:
                    status = ConversionStatus.Status.PENDING;
                    break;
                case STARTED:
                    status = ConversionStatus.Status.IN_PROGRESS;
                    break;
                case SUCCESS:
                    status = ConversionStatus.Status.COMPLETED;
                    break;
                case FAILURE:
                    status = ConversionStatus.Status.FAILED;
                    break;
                default:
                    status = ConversionStatus.Status.UNKNOWN;
            }

            return new ConversionStatus(taskId, status);
        } catch (Exception e) {
            LOG.warn("Failed to check task status for {}: {}", taskId, e.getMessage());
            String errorMsg = e.getMessage() != null ? e.getMessage() : e.getClass().getName();
            return new ConversionStatus(taskId, ConversionStatus.Status.FAILED, null, errorMsg, null);
        }
    }

    private ConversionStatus checkLocalAsyncTask(AsyncTaskEntry taskEntry, Message message) {
        String taskId = taskEntry.getTaskId();
        CompletableFuture<ConvertDocumentResponse> future = taskEntry.getFuture();
        if (!future.isDone()) {
            return new ConversionStatus(taskId, ConversionStatus.Status.IN_PROGRESS);
        }

        if (future.isCompletedExceptionally() || future.isCancelled()) {
            // Remove completed task from map
            pendingAsyncTasks.remove(taskId);
            String errorMessage;
            try {
                future.join();
                errorMessage = "Unknown error";
            } catch (Exception e) {
                errorMessage = e.getCause() != null ? e.getCause().getMessage() : e.getMessage();
            }
            return new ConversionStatus(taskId, ConversionStatus.Status.FAILED, null, errorMessage, null);
        }

        // Completed successfully — extract the result and remove from map
        pendingAsyncTasks.remove(taskId);
        try {
            ConvertedDocument converted = toConvertedDocument(future.join(), taskEntry.getOutputFormat());
            converted.status().applyTo(message);
            return new ConversionStatus(taskId, ConversionStatus.Status.COMPLETED, converted.content(), null, null);
        } catch (Exception e) {
            // a document that docling-serve could not convert is a failed task, with the errors of the server
            return new ConversionStatus(taskId, ConversionStatus.Status.FAILED, null, e.getMessage(), null);
        }
    }

    private void processExtractMetadata(Exchange exchange) throws Exception {
        LOG.debug("DoclingProducer extracting metadata");

        String inputPath = getInputPath(exchange);
        DocumentMetadata metadata;

        if (configuration.isUseDoclingServe()) {
            // Use docling-serve API for metadata extraction
            metadata = extractMetadataUsingApi(inputPath, exchange);
        } else {
            // Use CLI for metadata extraction
            metadata = extractMetadataUsingCLI(inputPath, exchange);
        }

        // Set metadata object in body
        exchange.getIn().setBody(metadata);

        // Optionally set metadata fields as headers
        if (configuration.isIncludeMetadataInHeaders()) {
            setMetadataHeaders(exchange, metadata);
        }

        LOG.debug("Metadata extraction completed for: {}", inputPath);
    }

    private void processChunkHybrid(Exchange exchange) throws Exception {
        LOG.debug("DoclingProducer chunking with HybridChunker");

        if (!configuration.isUseDoclingServe()) {
            throw new IllegalStateException(
                    "CHUNK_HYBRID operation requires docling-serve mode (useDoclingServe=true)");
        }

        String inputPath = getInputPath(exchange);

        // Build HybridChunkerOptions from configuration and headers
        HybridChunkerOptions.Builder chunkerOptionsBuilder = HybridChunkerOptions.builder();

        String tokenizer = exchange.getIn().getHeader(DoclingHeaders.CHUNKING_TOKENIZER, String.class);
        if (tokenizer == null) {
            tokenizer = configuration.getChunkingTokenizer();
        }
        if (tokenizer != null) {
            chunkerOptionsBuilder.tokenizer(tokenizer);
        }

        Integer maxTokens = exchange.getIn().getHeader(DoclingHeaders.CHUNKING_MAX_TOKENS, Integer.class);
        if (maxTokens == null) {
            maxTokens = configuration.getChunkingMaxTokens();
        }
        if (maxTokens != null) {
            chunkerOptionsBuilder.maxTokens(maxTokens);
        }

        Boolean mergePeers = exchange.getIn().getHeader(DoclingHeaders.CHUNKING_MERGE_PEERS, Boolean.class);
        if (mergePeers == null) {
            mergePeers = configuration.getChunkingMergePeers();
        }
        if (mergePeers != null) {
            chunkerOptionsBuilder.mergePeers(mergePeers);
        }

        if (configuration.getChunkingIncludeRawText() != null) {
            chunkerOptionsBuilder.includeRawText(configuration.getChunkingIncludeRawText());
        }
        if (configuration.getChunkingUseMarkdownTables() != null) {
            chunkerOptionsBuilder.useMarkdownTables(configuration.getChunkingUseMarkdownTables());
        }

        // Build conversion options to apply OCR, pipeline and other settings to the chunking operation
        ConvertDocumentOptions convertOptions = buildConvertOptions(exchange);

        // Build the request
        HybridChunkDocumentRequest.Builder requestBuilder = HybridChunkDocumentRequest.builder();
        addSourceToChunkRequest(requestBuilder, inputPath);
        requestBuilder.chunkingOptions(chunkerOptionsBuilder.build());
        requestBuilder.options(convertOptions);

        HybridChunkDocumentRequest request = requestBuilder.build();
        ChunkDocumentResponse response = doclingServeApi.chunkSourceWithHybridChunker(request);
        // docling-serve chunks only the documents that it converted, and answers 200 with no chunks for the others
        DoclingDocumentStatus.of(response).verify(configuration.isFailOnPartialSuccess()).applyTo(exchange.getIn());

        if (configuration.isContentInBody()) {
            exchange.getIn().setBody(response.getChunks());
        } else {
            exchange.getIn().setBody(response);
        }

        LOG.debug("HybridChunker produced {} chunks", response.getChunks() != null ? response.getChunks().size() : 0);
    }

    private void processChunkHierarchical(Exchange exchange) throws Exception {
        LOG.debug("DoclingProducer chunking with HierarchicalChunker");

        if (!configuration.isUseDoclingServe()) {
            throw new IllegalStateException(
                    "CHUNK_HIERARCHICAL operation requires docling-serve mode (useDoclingServe=true)");
        }

        String inputPath = getInputPath(exchange);

        // Build HierarchicalChunkerOptions from configuration
        HierarchicalChunkerOptions.Builder chunkerOptionsBuilder = HierarchicalChunkerOptions.builder();

        if (configuration.getChunkingIncludeRawText() != null) {
            chunkerOptionsBuilder.includeRawText(configuration.getChunkingIncludeRawText());
        }
        if (configuration.getChunkingUseMarkdownTables() != null) {
            chunkerOptionsBuilder.useMarkdownTables(configuration.getChunkingUseMarkdownTables());
        }

        // Build conversion options to apply OCR, pipeline and other settings to the chunking operation
        ConvertDocumentOptions convertOptions = buildConvertOptions(exchange);

        // Build the request
        HierarchicalChunkDocumentRequest.Builder requestBuilder = HierarchicalChunkDocumentRequest.builder();
        addSourceToChunkRequest(requestBuilder, inputPath);
        requestBuilder.chunkingOptions(chunkerOptionsBuilder.build());
        requestBuilder.options(convertOptions);

        HierarchicalChunkDocumentRequest request = requestBuilder.build();
        ChunkDocumentResponse response = doclingServeApi.chunkSourceWithHierarchicalChunker(request);
        // docling-serve chunks only the documents that it converted, and answers 200 with no chunks for the others
        DoclingDocumentStatus.of(response).verify(configuration.isFailOnPartialSuccess()).applyTo(exchange.getIn());

        if (configuration.isContentInBody()) {
            exchange.getIn().setBody(response.getChunks());
        } else {
            exchange.getIn().setBody(response);
        }

        LOG.debug("HierarchicalChunker produced {} chunks",
                response.getChunks() != null ? response.getChunks().size() : 0);
    }

    private void addSourceToChunkRequest(
            ChunkDocumentRequest.Builder requestBuilder, String inputSource)
            throws IOException {
        if (isRemoteSource(inputSource)) {
            requestBuilder.source(
                    HttpSource.builder()
                            .url(URI.create(inputSource))
                            .build());
        } else {
            File file = new File(inputSource);
            if (!file.exists()) {
                throw new IOException("File not found: " + inputSource);
            }

            byte[] fileBytes = Files.readAllBytes(file.toPath());
            String base64Content = Base64.getEncoder().encodeToString(fileBytes);

            requestBuilder.source(
                    FileSource.builder()
                            .filename(file.getName())
                            .base64String(base64Content)
                            .build());
        }
    }

    private DocumentMetadata extractMetadataUsingApi(String inputPath, Exchange exchange) throws IOException {
        LOG.debug("Extracting metadata using docling-java: {}", inputPath);

        // Convert the document to JSON format to get structured data including metadata
        ConvertDocumentRequest request = buildConvertRequest(inputPath, "json", resolveOcrSettings(exchange));
        ConvertDocumentResponse response;
        try {
            response = doclingServeApi.convertSource(request);
        } catch (Exception e) {
            throw syncConversionFailed("Failed to convert document for metadata extraction", e);
        }

        DoclingDocument doclingDocument = extractDoclingDocument(response, exchange);

        // Parse the JSON to extract metadata
        DocumentMetadata metadata = new DocumentMetadata();
        metadata.setFilePath(inputPath);

        try {
            // Extract basic file information for file paths
            if (!isRemoteSource(inputPath)) {
                File file = new File(inputPath);
                if (file.exists()) {
                    metadata.setFileName(file.getName());
                    metadata.setFileSizeBytes(file.length());
                }
            }

            if (doclingDocument.getPages() != null) {
                metadata.setPageCount(doclingDocument.getPages().size());
            }

            DocumentOrigin origin = doclingDocument.getOrigin();
            if (origin != null && origin.getMimetype() != null) {
                metadata.setFormat(origin.getMimetype());
            }

            metadata.setDocumentType(deriveDocumentType(origin));
            metadata.setTitle(extractTitle(doclingDocument));

            // Store raw metadata if requested
            if (configuration.isIncludeRawMetadata()) {
                @SuppressWarnings("unchecked")
                Map<String, Object> rawMap = objectMapper.convertValue(doclingDocument, Map.class);
                metadata.setRawMetadata(rawMap);
            }

        } catch (Exception e) {
            LOG.warn("Failed to parse metadata from docling-java response: {}", e.getMessage(), e);
            throw new IOException("Failed to extract metadata", e);
        }

        return metadata;
    }

    private DocumentMetadata extractMetadataUsingCLI(String inputPath, Exchange exchange) throws Exception {
        LOG.debug("Extracting metadata using Docling CLI for: {}", inputPath);

        // For CLI mode, we'll convert to JSON and parse the metadata from the structured output
        String jsonOutput = executeDoclingCommandForContent(inputPath, "json", exchange);

        // Parse the JSON output to extract metadata
        return parseMetadataFromJson(jsonOutput, inputPath);
    }

    private DocumentMetadata parseMetadataFromJson(String jsonOutput, String inputPath) throws IOException {
        DocumentMetadata metadata = new DocumentMetadata();
        metadata.setFilePath(inputPath);

        try {
            DoclingDocument doclingDocument = objectMapper.readValue(jsonOutput, DoclingDocument.class);

            // Extract basic file information
            File file = new File(inputPath);
            if (file.exists()) {
                metadata.setFileName(file.getName());
                metadata.setFileSizeBytes(file.length());
            }

            if (doclingDocument.getPages() != null) {
                metadata.setPageCount(doclingDocument.getPages().size());
            }

            DocumentOrigin origin = doclingDocument.getOrigin();
            if (origin != null && origin.getMimetype() != null) {
                metadata.setFormat(origin.getMimetype());
            }

            metadata.setDocumentType(deriveDocumentType(origin));
            metadata.setTitle(extractTitle(doclingDocument));

            // Store raw metadata if configured
            if (configuration.isIncludeRawMetadata()) {
                JsonNode rootNode = objectMapper.readTree(jsonOutput);
                @SuppressWarnings("unchecked")
                Map<String, Object> rawMap = objectMapper.convertValue(rootNode, Map.class);
                metadata.setRawMetadata(rawMap);
            }

        } catch (Exception e) {
            // as with docling-serve: a metadata with only the file path would look like a document without metadata
            throw new IOException("Failed to extract metadata from the JSON output of the docling CLI", e);
        }

        return metadata;
    }

    private void setMetadataHeaders(Exchange exchange, DocumentMetadata metadata) {
        if (metadata.getTitle() != null) {
            exchange.getIn().setHeader(DoclingHeaders.METADATA_TITLE, metadata.getTitle());
        }
        if (metadata.getDocumentType() != null) {
            exchange.getIn().setHeader(DoclingHeaders.METADATA_DOCUMENT_TYPE, metadata.getDocumentType());
        }
        if (metadata.getPageCount() != null) {
            exchange.getIn().setHeader(DoclingHeaders.METADATA_PAGE_COUNT, metadata.getPageCount());
        }
        if (metadata.getFormat() != null) {
            exchange.getIn().setHeader(DoclingHeaders.METADATA_FORMAT, metadata.getFormat());
        }
        if (metadata.getFileSizeBytes() != null) {
            exchange.getIn().setHeader(DoclingHeaders.METADATA_FILE_SIZE, metadata.getFileSizeBytes());
        }
        if (metadata.getFileName() != null) {
            exchange.getIn().setHeader(DoclingHeaders.METADATA_FILE_NAME, metadata.getFileName());
        }
        if (configuration.isIncludeRawMetadata() && metadata.getRawMetadata() != null
                && !metadata.getRawMetadata().isEmpty()) {
            exchange.getIn().setHeader(DoclingHeaders.METADATA_RAW, metadata.getRawMetadata());
        }
    }

    /**
     * Extracts the document title from the Docling document, defined as the first text item labelled as
     * {@link DocItemLabel#TITLE}. Returns {@code null} when the document does not expose a title.
     */
    private String extractTitle(DoclingDocument doclingDocument) {
        List<BaseTextItem> texts = doclingDocument.getTexts();
        if (texts == null) {
            return null;
        }
        for (BaseTextItem item : texts) {
            if (item != null && item.getLabel() == DocItemLabel.TITLE) {
                String text = item.getText();
                if (text != null && !text.isBlank()) {
                    return text.trim();
                }
            }
        }
        return null;
    }

    /**
     * Derives a short, human-readable document type (e.g., {@code PDF}, {@code DOCX}) from the document origin,
     * preferring the source file extension and falling back to the MIME subtype, also when the name was generated for a
     * temp file, as its extension says nothing about the document. Returns {@code null} when the type cannot be
     * determined.
     */
    private String deriveDocumentType(DocumentOrigin origin) {
        if (origin == null) {
            return null;
        }
        String filename = origin.getFilename();
        if (filename != null && !GENERATED_FILE_NAME.matcher(filename).matches()) {
            int dot = filename.lastIndexOf('.');
            if (dot > 0 && dot < filename.length() - 1) {
                return filename.substring(dot + 1).toUpperCase(Locale.ROOT);
            }
        }
        String mimetype = origin.getMimetype();
        if (mimetype != null && !mimetype.isBlank()) {
            int slash = mimetype.lastIndexOf('/');
            String subtype = slash >= 0 && slash < mimetype.length() - 1
                    ? mimetype.substring(slash + 1) : mimetype;
            return subtype.toUpperCase(Locale.ROOT);
        }
        return null;
    }

    private void processBatchConversion(Exchange exchange, String outputFormat) throws Exception {
        LOG.debug("DoclingProducer processing batch conversion with format: {}", outputFormat);

        if (!configuration.isUseDoclingServe()) {
            throw new IllegalStateException(
                    "Batch operations require docling-serve mode (useDoclingServe=true)");
        }

        // Extract document list from body
        List<String> documentPaths = extractDocumentList(exchange);

        if (documentPaths.isEmpty()) {
            throw new IllegalArgumentException("No documents provided for batch processing");
        }

        LOG.debug("Processing batch of {} documents", documentPaths.size());

        // Get batch configuration from headers or use defaults
        int batchSize = exchange.getIn().getHeader(DoclingHeaders.BATCH_SIZE, configuration.getBatchSize(), Integer.class);
        int parallelism
                = exchange.getIn().getHeader(DoclingHeaders.BATCH_PARALLELISM, configuration.getBatchParallelism(),
                        Integer.class);
        boolean failOnFirstError = exchange.getIn().getHeader(DoclingHeaders.BATCH_FAIL_ON_FIRST_ERROR,
                configuration.isBatchFailOnFirstError(), Boolean.class);
        long batchTimeout = exchange.getIn().getHeader(DoclingHeaders.BATCH_TIMEOUT, configuration.getBatchTimeout(),
                Long.class);

        // Check if we should use async mode for individual conversions
        boolean useAsync = configuration.isUseAsyncMode();
        Boolean asyncModeHeader = exchange.getIn().getHeader(DoclingHeaders.USE_ASYNC_MODE, Boolean.class);
        if (asyncModeHeader != null) {
            useAsync = asyncModeHeader;
        }

        // The OCR headers are read here, on the thread that owns the exchange: the workers below run in parallel and
        // an exchange must not be shared between threads.
        OcrSettings ocrSettings = resolveOcrSettings(exchange);

        // Process batch
        BatchProcessingResults results = convertDocumentsBatch(
                documentPaths, outputFormat, batchSize, parallelism, failOnFirstError, useAsync, batchTimeout,
                ocrSettings);

        // Check if we should split results into individual exchanges
        boolean splitResults = configuration.isSplitBatchResults();
        Boolean splitResultsHeader = exchange.getIn().getHeader(DoclingHeaders.BATCH_SPLIT_RESULTS, Boolean.class);
        if (splitResultsHeader != null) {
            splitResults = splitResultsHeader;
        }

        // Set summary headers (always set these regardless of split mode)
        exchange.getIn().setHeader(DoclingHeaders.BATCH_TOTAL_DOCUMENTS, results.getTotalDocuments());
        exchange.getIn().setHeader(DoclingHeaders.BATCH_SUCCESS_COUNT, results.getSuccessCount());
        exchange.getIn().setHeader(DoclingHeaders.BATCH_FAILURE_COUNT, results.getFailureCount());
        exchange.getIn().setHeader(DoclingHeaders.BATCH_PROCESSING_TIME, results.getTotalProcessingTimeMs());

        // Set results in exchange body based on split mode
        if (splitResults) {
            // Return list of individual results for splitting
            exchange.getIn().setBody(results.getResults());
            LOG.info(
                    "Batch conversion completed: {} documents, {} succeeded, {} failed - returning individual results for splitting",
                    results.getTotalDocuments(), results.getSuccessCount(), results.getFailureCount());
        } else {
            // Return complete BatchProcessingResults object
            exchange.getIn().setBody(results);
            LOG.info("Batch conversion completed: {} documents, {} succeeded, {} failed",
                    results.getTotalDocuments(), results.getSuccessCount(), results.getFailureCount());
        }

        // Note: Exception is thrown in convertDocumentsBatch if failOnFirstError=true
    }

    private BatchProcessingResults convertDocumentsBatch(
            List<String> inputSources, String outputFormat, int batchSize, int parallelism,
            boolean failOnFirstError, boolean useAsync, long batchTimeout, OcrSettings ocrSettings) {

        return processBatch(inputSources, batchSize, parallelism, failOnFirstError, batchTimeout, "Batch processing",
                inputSource -> useAsync
                        ? convertDocumentAsyncAndWait(inputSource, outputFormat, ocrSettings)
                        : convertDocumentSync(inputSource, outputFormat, ocrSettings));
    }

    private BatchProcessingResults processBatch(
            List<String> inputSources, int batchSize, int parallelism, boolean failOnFirstError, long batchTimeout,
            String operation, BatchDocumentConverter converter) {
        LOG.info("Starting {} of {} documents with batchSize={}, parallelism={}, failOnFirstError={}, timeout={}ms",
                operation, inputSources.size(), batchSize, parallelism, failOnFirstError, batchTimeout);

        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be positive");
        }

        if (parallelism <= 0) {
            throw new IllegalArgumentException("batchParallelism must be positive");
        }

        long startNanos = System.nanoTime();
        long timeoutNanos = TimeUnit.MILLISECONDS.toNanos(batchTimeout);
        BatchProcessingResults results = new BatchProcessingResults();
        results.setStartTimeMs(System.currentTimeMillis());

        var executorManager = getEndpoint().getCamelContext().getExecutorServiceManager();
        ThreadPoolProfile profile = new ThreadPoolProfile("DoclingBatch");
        profile.setPoolSize(parallelism);
        profile.setMaxPoolSize(parallelism);
        // A completion can be observed before its worker is available for the next task.
        profile.setMaxQueueSize(parallelism);
        profile.setAllowCoreThreadTimeOut(false);
        profile.setRejectedPolicy(ThreadPoolRejectedPolicy.Abort);
        ExecutorService executor = executorManager.newThreadPool(this, profile.getId(), profile);
        var completionService = new ExecutorCompletionService<BatchConversionResult>(executor);
        List<Future<BatchConversionResult>> pending = new ArrayList<>();

        try {
            for (int batchStart = 0; batchStart < inputSources.size();) {
                if (System.nanoTime() - startNanos >= timeoutNanos) {
                    throw new TimeoutException();
                }
                int size = Math.min(batchSize, inputSources.size() - batchStart);
                int batchEnd = batchStart + size;
                // Keep output in input order even though failures must be observed in completion order.
                BatchConversionResult[] ordered = new BatchConversionResult[size];
                int next = batchStart;

                while (next < batchEnd && pending.size() < parallelism) {
                    int index = next++;
                    pending.add(
                            completionService.submit(() -> convertBatchDocument(inputSources.get(index), index, converter)));
                }

                for (int completed = 0; completed < size; completed++) {
                    long remaining = timeoutNanos - (System.nanoTime() - startNanos);
                    Future<BatchConversionResult> finished
                            = remaining > 0 ? completionService.poll(remaining, TimeUnit.NANOSECONDS) : null;
                    if (finished == null) {
                        throw new TimeoutException();
                    }
                    pending.remove(finished);
                    BatchConversionResult result = finished.get();
                    if (failOnFirstError && !result.isSuccess()) {
                        // keep the failure as the cause, so that onException can match a DoclingConversionException
                        throw new RuntimeException(
                                operation + " failed for document: " + result.getOriginalPath()
                                                   + " - " + result.getErrorMessage(),
                                result.getFailure());
                    }
                    // the results returned to the route do not hold on to the exceptions
                    result.setFailure(null);
                    ordered[result.getBatchIndex() - batchStart] = result;

                    if (next < batchEnd && System.nanoTime() - startNanos < timeoutNanos) {
                        int index = next++;
                        pending.add(completionService
                                .submit(() -> convertBatchDocument(inputSources.get(index), index, converter)));
                    }
                }

                for (BatchConversionResult result : ordered) {
                    results.addResult(result);
                }
                batchStart = batchEnd;
            }
        } catch (TimeoutException e) {
            throw new RuntimeException(operation + " timed out after " + batchTimeout + "ms", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(operation + " interrupted", e);
        } catch (ExecutionException e) {
            throw new RuntimeException(operation + " failed", e.getCause());
        } finally {
            pending.forEach(future -> future.cancel(true));
            // Do not wait for graceful termination after the batch deadline or first failure.
            executorManager.shutdown(executor);
        }

        results.setEndTimeMs(System.currentTimeMillis());
        return results;
    }

    private BatchConversionResult convertBatchDocument(String inputSource, int index, BatchDocumentConverter converter) {
        BatchConversionResult result = new BatchConversionResult("doc-" + index, inputSource);
        result.setBatchIndex(index);
        long start = System.nanoTime();
        try {
            ConvertedDocument converted = converter.convert(inputSource);
            result.setResult(converted.content());
            result.setDocumentStatus(converted.status().getStatus());
            result.setDocumentErrors(converted.status().getErrors());
            result.setSuccess(true);
        } catch (Exception e) {
            result.setSuccess(false);
            result.setErrorMessage(e.getMessage());
            result.setFailure(e);
            if (e instanceof DoclingConversionException conversionException) {
                result.setDocumentStatus(conversionException.getDocumentStatus());
                result.setDocumentErrors(conversionException.getDocumentErrors());
            }
            LOG.error("Failed to process document {} (index {}): {}", result.getDocumentId(), index, e.getMessage(), e);
        }
        result.setProcessingTimeMs(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
        return result;
    }

    @FunctionalInterface
    private interface BatchDocumentConverter {
        ConvertedDocument convert(String inputSource) throws Exception;
    }

    /**
     * The content of a document that docling-serve converted, with the status that it reports for it.
     */
    private record ConvertedDocument(String content, DoclingDocumentStatus status) {
    }

    private List<String> extractDocumentList(Exchange exchange) throws IOException {
        return containBatchPaths(extractDocumentPaths(exchange));
    }

    /**
     * Applies the {@code inputBaseDirectory} restriction to every path of a batch. When no base directory is configured
     * the paths are returned untouched.
     */
    private List<String> containBatchPaths(List<String> paths) throws IOException {
        String base = configuration.getInputBaseDirectory();
        if (base == null || base.isEmpty()) {
            return paths;
        }
        List<String> contained = new ArrayList<>(paths.size());
        for (String path : paths) {
            contained.add(resolveWithinInputBaseDirectory(path).toString());
        }
        return contained;
    }

    private List<String> extractDocumentPaths(Exchange exchange) {
        Object body = exchange.getIn().getBody();

        // Handle List<String>
        if (body instanceof List) {
            List<?> list = (List<?>) body;
            if (list.isEmpty()) {
                return new ArrayList<>();
            }

            // Check if it's a List<String>
            if (list.get(0) instanceof String) {
                return (List<String>) list;
            }

            // Check if it's a List<File>
            if (list.get(0) instanceof File) {
                return ((List<File>) list).stream()
                        .map(File::getAbsolutePath)
                        .collect(Collectors.toList());
            }

            // Try to convert to string
            return list.stream()
                    .map(Object::toString)
                    .collect(Collectors.toList());
        }

        // Handle Collection
        if (body instanceof Collection<?> collection) {
            return collection.stream()
                    .map(obj -> {
                        if (obj instanceof String str) {
                            return str;
                        } else if (obj instanceof File file) {
                            return file.getAbsolutePath();
                        } else {
                            return obj.toString();
                        }
                    })
                    .collect(Collectors.toList());
        }

        // Handle String array
        if (body instanceof String[] strings) {
            return List.of(strings);
        }

        // Handle File array
        if (body instanceof File[] files) {
            List<String> paths = new ArrayList<>();
            for (File file : files) {
                paths.add(file.getAbsolutePath());
            }
            return paths;
        }

        // Handle single String (directory path to scan)
        if (body instanceof String path) {
            // as in getInputPath, a bare String body is ambiguous - reading it as a location must be opted into.
            // Typed bodies (List<String>, String[], List<File>, File[]) are explicit path collections and are
            // handled above without a gate.
            if (!configuration.isAllowFilePathSource()) {
                throw new IllegalArgumentException(
                        "Batch message body is a String path but allowFilePathSource is disabled."
                                                   + " Set allowFilePathSource=true, or pass the documents as a List<String>,"
                                                   + " String[], List<File> or File[] body.");
            }
            File dir = new File(path);
            if (dir.isDirectory()) {
                File[] files = dir.listFiles();
                if (files != null) {
                    List<String> paths = new ArrayList<>();
                    for (File file : files) {
                        if (file.isFile()) {
                            paths.add(file.getAbsolutePath());
                        }
                    }
                    return paths;
                }
            } else {
                // Single file path
                return List.of(path);
            }
        }

        throw new IllegalArgumentException(
                "Unsupported body type for batch processing: " + (body != null ? body.getClass().getName() : "null")
                                           + ". Expected List<String>, List<File>, String[], File[], or directory path");
    }

    private String convertUsingDoclingServe(String inputPath, String outputFormat, Exchange exchange) throws Exception {
        // Check for header override
        boolean useAsync = configuration.isUseAsyncMode();
        if (exchange != null) {
            Boolean asyncModeHeader = exchange.getIn().getHeader(DoclingHeaders.USE_ASYNC_MODE, Boolean.class);
            if (asyncModeHeader != null) {
                useAsync = asyncModeHeader;
            }
        }

        OcrSettings ocrSettings = resolveOcrSettings(exchange);
        ConvertedDocument converted;
        if (useAsync) {
            LOG.debug("Using async mode for conversion");
            converted = convertDocumentAsyncAndWait(inputPath, outputFormat, ocrSettings);
        } else {
            LOG.debug("Using sync mode for conversion");
            converted = convertDocumentSync(inputPath, outputFormat, ocrSettings);
        }
        if (exchange != null) {
            converted.status().applyTo(exchange.getIn());
        }
        return converted.content();
    }

    private DoclingDocument convertToDoclingDocument(
            ConvertDocumentRequest request, Exchange exchange)
            throws Exception {
        boolean useAsync = configuration.isUseAsyncMode();
        if (exchange != null) {
            Boolean asyncModeHeader = exchange.getIn().getHeader(DoclingHeaders.USE_ASYNC_MODE, Boolean.class);
            if (asyncModeHeader != null) {
                useAsync = asyncModeHeader;
            }
        }

        ConvertDocumentResponse response;
        if (useAsync) {
            LOG.debug("Using async mode for DoclingDocument conversion");
            try {
                response = doclingServeApi.convertSourceAsync(request)
                        .toCompletableFuture()
                        .get(configuration.getAsyncTimeout(), TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                throw new IOException(
                        "Async conversion timed out after " + configuration.getAsyncTimeout() + "ms", e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Async conversion was interrupted", e);
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof IOException ioException) {
                    throw ioException;
                }
                throw new IOException("Async conversion failed: " + cause.getMessage(), cause);
            }
        } else {
            LOG.debug("Using sync mode for DoclingDocument conversion");
            try {
                response = doclingServeApi.convertSource(request);
            } catch (DoclingServeClientException e) {
                if (isLostSyncResult(e)) {
                    throw syncConversionFailed("Failed to convert document", e);
                }
                throw e;
            }
        }

        return extractDoclingDocument(response, exchange);
    }

    private DoclingDocument extractDoclingDocument(ConvertDocumentResponse response, Exchange exchange)
            throws IOException {
        // a document that docling-serve could not convert has no JSON content: fail with the reason of the server
        DoclingDocumentStatus status = verifyDocumentStatus(response);
        if (response instanceof InBodyConvertDocumentResponse inBodyResponse) {
            DocumentResponse document = inBodyResponse.getDocument();
            if (document == null) {
                throw new IOException("No document in response");
            }
            DoclingDocument result = document.getJsonContent();
            if (result == null) {
                throw new IOException("No JSON content in document response");
            }
            if (exchange != null) {
                status.applyTo(exchange.getIn());
            }
            return result;
        } else {
            throw new IOException("Unsupported response type: cannot extract DoclingDocument");
        }
    }

    private void processBatchStructuredData(Exchange exchange) throws Exception {
        LOG.debug("DoclingProducer processing batch structured data extraction");

        if (!configuration.isUseDoclingServe()) {
            throw new IllegalStateException(
                    "Batch operations require docling-serve mode (useDoclingServe=true)");
        }

        // Extract document list from body
        List<String> documentPaths = extractDocumentList(exchange);

        if (documentPaths.isEmpty()) {
            throw new IllegalArgumentException("No documents provided for batch processing");
        }

        LOG.debug("Processing batch structured data extraction of {} documents", documentPaths.size());

        // Get batch configuration from headers or use defaults
        int batchSize = exchange.getIn().getHeader(DoclingHeaders.BATCH_SIZE, configuration.getBatchSize(), Integer.class);
        int parallelism
                = exchange.getIn().getHeader(DoclingHeaders.BATCH_PARALLELISM, configuration.getBatchParallelism(),
                        Integer.class);
        boolean failOnFirstError = exchange.getIn().getHeader(DoclingHeaders.BATCH_FAIL_ON_FIRST_ERROR,
                configuration.isBatchFailOnFirstError(), Boolean.class);
        long batchTimeout = exchange.getIn().getHeader(DoclingHeaders.BATCH_TIMEOUT, configuration.getBatchTimeout(),
                Long.class);

        boolean useAsync = configuration.isUseAsyncMode();
        Boolean asyncModeHeader = exchange.getIn().getHeader(DoclingHeaders.USE_ASYNC_MODE, Boolean.class);
        if (asyncModeHeader != null) {
            useAsync = asyncModeHeader;
        }

        // The OCR headers are read here, on the thread that owns the exchange: the workers below run in parallel and
        // an exchange must not be shared between threads.
        OcrSettings ocrSettings = resolveOcrSettings(exchange);

        // Process batch using structured data extraction
        BatchProcessingResults results = convertStructuredDataBatch(
                documentPaths, batchSize, parallelism, failOnFirstError, useAsync, batchTimeout, ocrSettings);

        // Check if we should split results
        boolean splitResults = configuration.isSplitBatchResults();
        Boolean splitResultsHeader = exchange.getIn().getHeader(DoclingHeaders.BATCH_SPLIT_RESULTS, Boolean.class);
        if (splitResultsHeader != null) {
            splitResults = splitResultsHeader;
        }

        // Set summary headers
        exchange.getIn().setHeader(DoclingHeaders.BATCH_TOTAL_DOCUMENTS, results.getTotalDocuments());
        exchange.getIn().setHeader(DoclingHeaders.BATCH_SUCCESS_COUNT, results.getSuccessCount());
        exchange.getIn().setHeader(DoclingHeaders.BATCH_FAILURE_COUNT, results.getFailureCount());
        exchange.getIn().setHeader(DoclingHeaders.BATCH_PROCESSING_TIME, results.getTotalProcessingTimeMs());

        if (splitResults) {
            exchange.getIn().setBody(results.getResults());
            LOG.info(
                    "Batch structured data extraction completed: {} documents, {} succeeded, {} failed - returning individual results for splitting",
                    results.getTotalDocuments(), results.getSuccessCount(), results.getFailureCount());
        } else {
            exchange.getIn().setBody(results);
            LOG.info("Batch structured data extraction completed: {} documents, {} succeeded, {} failed",
                    results.getTotalDocuments(), results.getSuccessCount(), results.getFailureCount());
        }
    }

    private BatchProcessingResults convertStructuredDataBatch(
            List<String> inputSources, int batchSize, int parallelism,
            boolean failOnFirstError, boolean useAsync, long batchTimeout, OcrSettings ocrSettings) {

        return processBatch(inputSources, batchSize, parallelism, failOnFirstError, batchTimeout,
                "Batch structured data extraction", inputSource -> {
                    ConvertDocumentRequest request = buildStructuredDataRequest(inputSource, ocrSettings);
                    return useAsync
                            ? convertDocumentAsyncAndWait(request, "json") : convertDocumentSync(request, "json");
                });
    }

    /**
     * The exception of a failed sync conversion.
     * <p>
     * When the conversion fails on the server, the sync endpoint of docling-serve does not return the error: it answers
     * with a 404 "Task result not found", which reads as if the client asked for the wrong task. That answer is turned
     * into a message saying that the conversion failed on the server and where to find the reason.
     */
    private static IOException syncConversionFailed(String message, Exception e) {
        if (isLostSyncResult(e)) {
            return new IOException(
                    message + ": the conversion failed on the docling-serve server, which answered \""
                                   + TASK_RESULT_NOT_FOUND + "\" in sync mode. The cause is in the docling-serve log,"
                                   + " or use useAsyncMode=true to get the error of the conversion",
                    e);
        }
        return new IOException(message + ": " + e.getMessage(), e);
    }

    private static boolean isLostSyncResult(Exception e) {
        return e instanceof DoclingServeClientException clientException
                && clientException.getStatusCode() == 404
                && clientException.getResponseBody() != null
                && clientException.getResponseBody().contains(TASK_RESULT_NOT_FOUND);
    }

    private ConvertedDocument convertDocumentSync(String inputSource, String outputFormat, OcrSettings ocrSettings)
            throws IOException {
        LOG.debug("Converting document using docling-java (sync): {}", inputSource);

        ConvertDocumentRequest request = buildConvertRequest(inputSource, outputFormat, ocrSettings);
        return convertDocumentSync(request, outputFormat);
    }

    private ConvertedDocument convertDocumentSync(ConvertDocumentRequest request, String outputFormat) throws IOException {
        LOG.debug("Converting document using docling-java (sync)");

        ConvertDocumentResponse response;
        try {
            response = doclingServeApi.convertSource(request);
        } catch (Exception e) {
            throw syncConversionFailed("Failed to convert document", e);
        }
        return toConvertedDocument(response, outputFormat);
    }

    private ConvertedDocument convertDocumentAsyncAndWait(
            String inputSource, String outputFormat, OcrSettings ocrSettings)
            throws IOException {
        LOG.debug("Converting document using docling-java (async): {}", inputSource);

        ConvertDocumentRequest request = buildConvertRequest(inputSource, outputFormat, ocrSettings);
        return convertDocumentAsyncAndWait(request, outputFormat);
    }

    private ConvertedDocument convertDocumentAsyncAndWait(ConvertDocumentRequest request, String outputFormat)
            throws IOException {
        LOG.debug("Converting document using docling-java (async)");

        try {
            CompletionStage<ConvertDocumentResponse> asyncResult = doclingServeApi.convertSourceAsync(request);

            ConvertDocumentResponse response = asyncResult.toCompletableFuture()
                    .get(configuration.getAsyncTimeout(), TimeUnit.MILLISECONDS);

            return toConvertedDocument(response, outputFormat);
        } catch (TimeoutException e) {
            throw new IOException("Async conversion timed out after " + configuration.getAsyncTimeout() + "ms", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Async conversion was interrupted", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException ioException) {
                throw ioException;
            }
            throw new IOException("Async conversion failed: " + cause.getMessage(), cause);
        }
    }

    // package-private so DoclingOcrHeadersTest can assert the OCR options of the request without reflection
    ConvertDocumentRequest buildConvertRequest(String inputSource, String outputFormat, OcrSettings ocrSettings)
            throws IOException {
        ConvertDocumentRequest.Builder requestBuilder = ConvertDocumentRequest.builder();

        addSourceToRequest(requestBuilder, inputSource);

        // Build options with user configuration
        ConvertDocumentOptions.Builder optionsBuilder = ConvertDocumentOptions.builder();
        if (outputFormat != null && !outputFormat.isEmpty()) {
            optionsBuilder.toFormat(mapToOutputFormat(outputFormat));
        }
        applyConfigurationToOptions(optionsBuilder, ocrSettings);
        requestBuilder.options(optionsBuilder.build());

        return requestBuilder.build();
    }

    private ConvertDocumentRequest buildStructuredDataRequest(String inputSource, OcrSettings ocrSettings)
            throws IOException {
        ConvertDocumentRequest.Builder requestBuilder = ConvertDocumentRequest.builder();

        addSourceToRequest(requestBuilder, inputSource);

        // Enable table structure recognition by default for structured data extraction.
        // Other enrichment features (code, formula, picture classification) can be
        // enabled via configuration as they may require additional server-side resources.
        ConvertDocumentOptions.Builder optionsBuilder = ConvertDocumentOptions.builder()
                .toFormat(OutputFormat.JSON)
                .doTableStructure(true);

        // Apply user configuration (can enable additional enrichment features)
        applyConfigurationToOptions(optionsBuilder, ocrSettings);
        requestBuilder.options(optionsBuilder.build());

        return requestBuilder.build();
    }

    private void addSourceToRequest(ConvertDocumentRequest.Builder requestBuilder, String inputSource) throws IOException {
        // Check if input is a URL or file path
        if (isRemoteSource(inputSource)) {
            requestBuilder.source(
                    HttpSource.builder()
                            .url(URI.create(inputSource))
                            .build());
        } else {
            File file = new File(inputSource);
            if (!file.exists()) {
                throw new IOException("File not found: " + inputSource);
            }

            // Read file and encode as base64
            byte[] fileBytes = Files.readAllBytes(file.toPath());
            String base64Content = Base64.getEncoder().encodeToString(fileBytes);

            requestBuilder.source(
                    FileSource.builder()
                            .filename(file.getName())
                            .base64String(base64Content)
                            .build());
        }
    }

    private DoclingDocument parseDoclingDocument(String json) throws IOException {
        try {
            return objectMapper.readValue(json, DoclingDocument.class);
        } catch (Exception e) {
            throw new IOException("Failed to parse DoclingDocument from JSON output", e);
        }
    }

    /**
     * Resolves the OCR decisions of one message from the endpoint configuration and the two per-message headers.
     * <p>
     * The headers are read here, on the calling thread, and not where the request is built: a batch reads them once and
     * hands the result down to its workers, which run in parallel and must not share the exchange. Package-private so
     * that DoclingOcrHeadersTest can resolve them the way the producer does.
     */
    OcrSettings resolveOcrSettings(Exchange exchange) {
        // Send doOcr only when explicitly configured via the doOcr property, when enableOCR has been explicitly
        // disabled, or when an OCR language is configured. When all are at their defaults (doOcr=null,
        // enableOCR=true, no ocrLanguage), let the server use its own defaults to preserve backward compatibility.
        Boolean doOcr = configuration.getDoOcr();
        String ocrLanguage = configuration.getOcrLanguage();
        if (doOcr == null && !configuration.isEnableOCR()) {
            doOcr = Boolean.FALSE;
        }
        if (doOcr == null && ObjectHelper.isNotEmpty(ocrLanguage)) {
            // a configured language is asking for OCR, as the language header is; ocrLanguage has no default, so a
            // language here was set on purpose and does not override the server defaults on every request
            doOcr = Boolean.TRUE;
        }

        // The per-message headers win over the endpoint configuration, as they do on the CLI path: a scanned
        // attachment in an otherwise text-based route, or a foreign-language one, can then be OCRed without a
        // second endpoint.
        if (exchange != null) {
            Boolean headerEnableOcr = exchange.getIn().getHeader(DoclingHeaders.ENABLE_OCR, Boolean.class);
            if (headerEnableOcr != null) {
                doOcr = headerEnableOcr;
                if (!headerEnableOcr) {
                    // an explicit "no OCR" must not carry a language along
                    ocrLanguage = null;
                }
            }

            String headerOcrLanguage = exchange.getIn().getHeader(DoclingHeaders.OCR_LANGUAGE, String.class);
            if (ObjectHelper.isNotEmpty(headerOcrLanguage)) {
                ocrLanguage = headerOcrLanguage;
                if (doOcr == null) {
                    // asking for a language is asking for OCR
                    doOcr = Boolean.TRUE;
                }
            }
        }

        return new OcrSettings(doOcr, ocrLanguage);
    }

    /**
     * Builds the {@link ConvertDocumentOptions} for a chunking request by resolving the OCR settings from the exchange
     * and applying the endpoint configuration. Extracted from the identical blocks that
     * {@link #processChunkHybrid(Exchange)} and {@link #processChunkHierarchical(Exchange)} both needed.
     */
    ConvertDocumentOptions buildConvertOptions(Exchange exchange) {
        OcrSettings ocrSettings = resolveOcrSettings(exchange);
        ConvertDocumentOptions.Builder optionsBuilder = ConvertDocumentOptions.builder();
        applyConfigurationToOptions(optionsBuilder, ocrSettings);
        return optionsBuilder.build();
    }

    private void applyConfigurationToOptions(ConvertDocumentOptions.Builder optionsBuilder, OcrSettings ocrSettings) {
        Boolean doOcr = ocrSettings.getDoOcr();
        String ocrLanguage = ocrSettings.getOcrLanguage();
        if (doOcr != null) {
            optionsBuilder.doOcr(doOcr);
            if (doOcr && ObjectHelper.isNotEmpty(ocrLanguage)) {
                optionsBuilder.ocrLang(ocrLanguage);
            }
        }

        if (configuration.getForceOcr() != null) {
            optionsBuilder.forceOcr(configuration.getForceOcr());
        }
        applyOcrPreset(optionsBuilder);
        if (configuration.getPdfBackend() != null) {
            optionsBuilder.pdfBackend(PdfBackend.valueOf(configuration.getPdfBackend()));
        }
        if (configuration.getTableMode() != null) {
            optionsBuilder.tableMode(TableFormerMode.valueOf(configuration.getTableMode()));
        }
        if (configuration.getTableCellMatching() != null) {
            optionsBuilder.tableCellMatching(configuration.getTableCellMatching());
        }
        if (configuration.getDoTableStructure() != null) {
            optionsBuilder.doTableStructure(configuration.getDoTableStructure());
        }
        if (ObjectHelper.isNotEmpty(configuration.getTableStructurePreset())) {
            optionsBuilder.tableStructurePreset(configuration.getTableStructurePreset());
        }
        if (ObjectHelper.isNotEmpty(configuration.getLayoutPreset())) {
            optionsBuilder.layoutPreset(configuration.getLayoutPreset());
        }
        if (configuration.isDoPdfHeadingHierarchy()) {
            // docling-java sends do_pdf_heading_hierarchy=true when the options are set; empty options keep the server
            // defaults of each setting
            optionsBuilder.headingHierarchyOptions(HeadingHierarchyOptions.builder().build());
        }
        if (configuration.getPipeline() != null) {
            optionsBuilder.pipeline(ProcessingPipeline.valueOf(configuration.getPipeline()));
        }
        if (ObjectHelper.isNotEmpty(configuration.getVlmPipelinePreset())) {
            // without a preset, docling-serve falls back to the legacy Granite-Docling model, not to its default preset
            optionsBuilder.vlmPipelinePreset(configuration.getVlmPipelinePreset());
        }
        if (configuration.getDoCodeEnrichment() != null) {
            optionsBuilder.doCodeEnrichment(configuration.getDoCodeEnrichment());
        }
        if (configuration.getDoFormulaEnrichment() != null) {
            optionsBuilder.doFormulaEnrichment(configuration.getDoFormulaEnrichment());
        }
        if (ObjectHelper.isNotEmpty(configuration.getCodeFormulaPreset())) {
            optionsBuilder.codeFormulaPreset(configuration.getCodeFormulaPreset());
        }
        if (configuration.getDoPictureClassification() != null) {
            optionsBuilder.doPictureClassification(configuration.getDoPictureClassification());
        }
        if (ObjectHelper.isNotEmpty(configuration.getPictureClassificationPreset())) {
            optionsBuilder.pictureClassificationPreset(configuration.getPictureClassificationPreset());
        }
        if (configuration.getDoPictureDescription() != null) {
            optionsBuilder.doPictureDescription(configuration.getDoPictureDescription());
        }
        if (ObjectHelper.isNotEmpty(configuration.getPictureDescriptionPreset())) {
            optionsBuilder.pictureDescriptionPreset(configuration.getPictureDescriptionPreset());
        }
        if (configuration.getDoChartExtraction() != null) {
            optionsBuilder.doChartExtraction(configuration.getDoChartExtraction());
        }
        if (ObjectHelper.isNotEmpty(configuration.getChartExtractionPreset())) {
            optionsBuilder.chartExtractionPreset(configuration.getChartExtractionPreset());
        }
        if (configuration.getIncludeImages() != null) {
            optionsBuilder.includeImages(configuration.getIncludeImages());
        }
        if (configuration.getIncludePageImages() != null) {
            optionsBuilder.includePageImages(configuration.getIncludePageImages());
        }
        if (configuration.getImageExportMode() != null) {
            optionsBuilder.imageExportMode(ImageRefMode.valueOf(configuration.getImageExportMode()));
        }
        if (configuration.getAbortOnError() != null) {
            optionsBuilder.abortOnError(configuration.getAbortOnError());
        }
        if (configuration.getDocumentTimeout() != null) {
            optionsBuilder.documentTimeout(Duration.ofSeconds(configuration.getDocumentTimeout()));
        }
        if (configuration.getImagesScale() != null) {
            optionsBuilder.imagesScale(configuration.getImagesScale());
        }
        if (configuration.getMdPageBreakPlaceholder() != null) {
            optionsBuilder.mdPageBreakPlaceholder(configuration.getMdPageBreakPlaceholder());
        }
        if (configuration.getMdCompactTables() != null) {
            optionsBuilder.mdCompactTables(configuration.getMdCompactTables());
        }
        if (ObjectHelper.isNotEmpty(configuration.getPageRange())) {
            optionsBuilder.pageRange(parsePageRange(configuration.getPageRange()));
        }
    }

    /**
     * Sends {@code ocrPreset}, or else the deprecated {@code ocrEngine}. docling-serve copies {@code ocr_engine} to
     * {@code ocr_preset} only when no preset is sent, so the preset wins anyway: {@code ocr_engine} is then not sent at
     * all.
     */
    @SuppressWarnings("deprecation")
    private void applyOcrPreset(ConvertDocumentOptions.Builder optionsBuilder) {
        if (ObjectHelper.isNotEmpty(configuration.getOcrPreset())) {
            optionsBuilder.ocrPreset(configuration.getOcrPreset());
        } else if (configuration.getOcrEngine() != null) {
            optionsBuilder.ocrEngine(OcrEngine.valueOf(configuration.getOcrEngine()));
        }
    }

    /**
     * Parses the {@code pageRange} option the way the docling CLI parses {@code --page-range}: FIRST-LAST or a single
     * page, the first page being 1, and LAST not before FIRST.
     *
     * @return the first and the last page, as {@code page_range} of docling-serve expects them
     */
    static List<Integer> parsePageRange(String pageRange) {
        String text = pageRange.trim();
        int dash = text.indexOf('-');
        int first;
        int last;
        try {
            if (dash >= 0) {
                first = Integer.parseInt(text.substring(0, dash).trim());
                last = Integer.parseInt(text.substring(dash + 1).trim());
            } else {
                first = Integer.parseInt(text);
                last = first;
            }
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    "Invalid pageRange " + pageRange + ": use FIRST-LAST, such as 1-4, or a single page", e);
        }
        if (first < 1 || last < first) {
            throw new IllegalArgumentException(
                    "Invalid pageRange " + pageRange + ": the first page is 1, and the last page must not be before"
                                               + " the first one");
        }
        return List.of(first, last);
    }

    /**
     * The content of the document in the response, once docling-serve reported that it converted it.
     */
    private ConvertedDocument toConvertedDocument(ConvertDocumentResponse response, String outputFormat)
            throws IOException {
        DoclingDocumentStatus status = verifyDocumentStatus(response);
        return new ConvertedDocument(DoclingContentExtractor.extract(response, outputFormat), status);
    }

    /**
     * Fails when docling-serve answered that it could not convert the document: it answers HTTP 200 also then, with the
     * status and the errors of the document and no content.
     */
    private DoclingDocumentStatus verifyDocumentStatus(ConvertDocumentResponse response)
            throws DoclingConversionException {
        return DoclingDocumentStatus.of(response).verify(configuration.isFailOnPartialSuccess());
    }

    /**
     * Maps the {@code outputFormat} of the exchange to the format asked of docling-serve.
     * <p>
     * docling-serve fills only the content fields of the formats it was asked for, and it has no field for the split
     * pages: {@code DocumentResponse} carries {@code doclangContent}, {@code doctagsContent}, {@code htmlContent},
     * {@code jsonContent}, {@code markdownContent} and {@code textContent}, and the html one is filled only when HTML
     * is requested. Asking it for {@code html_split_page} therefore returns a response whose content fields are all
     * null, and the exchange body comes out empty, so it fails with the reason instead. An unknown value, such as a
     * typo, fails too, rather than converting to Markdown.
     */
    OutputFormat mapToOutputFormat(String outputFormat) {
        if (outputFormat == null) {
            return OutputFormat.MARKDOWN;
        }

        switch (outputFormat.toLowerCase()) {
            case "markdown":
            case "md":
                return OutputFormat.MARKDOWN;
            case "html":
                return OutputFormat.HTML;
            case "json":
                return OutputFormat.JSON;
            case "text":
            case "txt":
                return OutputFormat.TEXT;
            case "doctags":
                return OutputFormat.DOCTAGS;
            case "doclang":
                return OutputFormat.DOCLANG;
            case "html_split_page":
                throw new IllegalArgumentException(
                        "outputFormat " + outputFormat + " is not supported: docling-serve does not return the split"
                                                   + " page HTML in the response body, so the exchange body would be"
                                                   + " empty. Use outputFormat=html to get the HTML of the whole"
                                                   + " document");
            default:
                throw new IllegalArgumentException(
                        "outputFormat " + outputFormat + " is not supported. Use one of markdown, md, html, json, text,"
                                                   + " txt, doctags or doclang");
        }
    }

    private String getInputPath(Exchange exchange) throws InvalidPayloadException, IOException {
        // Clear any stale temp-input marker from a previous call on the same exchange.
        // Without this, a docling-serve call with a byte[] body sets the marker, and a later
        // CLI call on the same exchange with contentInBody=false and a file path header would
        // incorrectly see the stale marker and throw.
        exchange.removeProperty(TEMP_INPUT_PROPERTY);
        String inputPath = exchange.getIn().getHeader(DoclingHeaders.INPUT_FILE_PATH, String.class);

        if (inputPath != null) {
            // the header is an explicit "the document lives here" signal from the route, so it keeps its
            // meaning - but a local path is still bound by inputBaseDirectory when one is configured
            if (!isRemoteSource(inputPath)) {
                return validateLocalInputPath(inputPath);
            }
            return inputPath;
        }

        Object body = exchange.getIn().getBody();
        if (body instanceof WrappedFile<?> wf) {
            // unwrap camel-file/camel-ftp and other file based components
            body = wf.getBody();
        }
        if (body instanceof String content) {
            // A String body is ambiguous: it may be the document itself, a location to fetch, or a path to
            // read. Only the content reading is unconditional; the two location readings must be opted into.
            if (isRemoteSource(content)) {
                if (!configuration.isAllowUrlSource()) {
                    throw new IllegalArgumentException(
                            "Message body starts with http:// or https:// but allowUrlSource is disabled."
                                                       + " Set allowUrlSource=true to have Docling fetch it, or pass the document itself as the body.");
                }
                return content;
            } else if (isLocalPathSource(content)) {
                if (!configuration.isAllowFilePathSource()) {
                    throw new IllegalArgumentException(
                            "Message body looks like a file path but allowFilePathSource is disabled."
                                                       + " Set allowFilePathSource=true to have Docling read it, or pass the document itself as the body.");
                }
                return validateLocalInputPath(content);
            } else {
                // Treat as content to be written to a temp file
                Path secureTempDir = createSecureTempDir();
                Path tempFile = createSecureTempFile(secureTempDir, exchange);
                Files.write(tempFile, content.getBytes());
                registerTempDirCleanup(exchange, secureTempDir);
                exchange.setProperty(TEMP_INPUT_PROPERTY, Boolean.TRUE);
                validateFileSizeIfPresent(tempFile.toString());
                return tempFile.toString();
            }
        } else if (body instanceof byte[] content) {
            if (content.length > configuration.getMaxFileSize()) {
                throw new IllegalArgumentException("File size exceeds maximum allowed size: " + configuration.getMaxFileSize());
            }
            Path secureTempDir = createSecureTempDir();
            Path tempFile = createSecureTempFile(secureTempDir, exchange);
            Files.write(tempFile, content);
            registerTempDirCleanup(exchange, secureTempDir);
            exchange.setProperty(TEMP_INPUT_PROPERTY, Boolean.TRUE);
            return tempFile.toString();
        } else if (body instanceof File file) {
            return validateLocalInputPath(file.getAbsolutePath());
        } else if (body instanceof StreamCache || body instanceof InputStream) {
            return writeStreamToTempFile(exchange, body);
        }

        throw new InvalidPayloadException(exchange, String.class);
    }

    /**
     * Writes a stream body (an {@link InputStream} or a {@link StreamCache}) to a temp file, as a byte[] body is, and
     * fails when it is larger than {@code maxFileSize}. A stream cache is reset afterwards, so it can be read again; a
     * plain stream is consumed and closed.
     */
    private String writeStreamToTempFile(Exchange exchange, Object body) throws IOException {
        Path secureTempDir = createSecureTempDir();
        registerTempDirCleanup(exchange, secureTempDir);
        exchange.setProperty(TEMP_INPUT_PROPERTY, Boolean.TRUE);
        Path tempFile = createSecureTempFile(secureTempDir, exchange);
        try (OutputStream out = new MaxFileSizeOutputStream(Files.newOutputStream(tempFile), configuration.getMaxFileSize())) {
            if (body instanceof StreamCache cache) {
                cache.writeTo(out);
            } else {
                ((InputStream) body).transferTo(out);
            }
        } finally {
            if (body instanceof StreamCache cache) {
                cache.reset();
            } else {
                IOHelper.close((InputStream) body);
            }
        }
        return tempFile.toString();
    }

    /**
     * Fails a write that takes the written size over the maximum file size.
     */
    private static final class MaxFileSizeOutputStream extends FilterOutputStream {
        private final long maxFileSize;
        private long size;

        MaxFileSizeOutputStream(OutputStream out, long maxFileSize) {
            super(out);
            this.maxFileSize = maxFileSize;
        }

        @Override
        public void write(int b) throws IOException {
            checkSize(1);
            out.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            checkSize(len);
            out.write(b, off, len);
        }

        private void checkSize(int len) {
            size += len;
            if (size > maxFileSize) {
                throw new IllegalArgumentException("File size exceeds maximum allowed size: " + maxFileSize);
            }
        }
    }

    /**
     * Creates a secure per-exchange subdirectory under the system temp dir with a UUID for uniqueness and restrictive
     * POSIX permissions (700) when the platform supports it.
     */
    private Path createSecureTempDir() throws IOException {
        Path tempDir;
        if (POSIX_SUPPORTED) {
            FileAttribute<Set<PosixFilePermission>> dirAttr = PosixFilePermissions.asFileAttribute(DIR_PERMISSIONS_700);
            tempDir = Files.createTempDirectory("docling-" + UUID.randomUUID() + "-", dirAttr);
        } else {
            tempDir = Files.createTempDirectory("docling-" + UUID.randomUUID() + "-");
        }
        LOG.debug("Created secure temp directory: {}", tempDir);
        return tempDir;
    }

    /**
     * Creates a temp file for a document that is the message body, inside the given private directory, with restrictive
     * POSIX permissions (600) when the platform supports it. The file has the name of the CamelFileName header, if any:
     * Docling takes the format of a text document (such as Markdown) from the extension, and the name is in the
     * metadata and in the chunks.
     */
    private Path createSecureTempFile(Path parentDir, Exchange exchange) throws IOException {
        FileAttribute<?>[] attributes = POSIX_SUPPORTED
                ? new FileAttribute<?>[] { PosixFilePermissions.asFileAttribute(FILE_PERMISSIONS_600) }
                : new FileAttribute<?>[0];

        String name = safeFileName(exchange.getIn().getHeader(Exchange.FILE_NAME, String.class));
        if (name == null) {
            return Files.createTempFile(parentDir, "docling-", ".tmp", attributes);
        }
        // the CLI names its output file after the input. With this header it writes into a directory that several
        // exchanges can use, where two documents of the same name must not overwrite the output of each other
        boolean sharedOutput = !configuration.isUseDoclingServe()
                && exchange.getIn().getHeader(DoclingHeaders.OUTPUT_FILE_PATH) != null;
        try {
            if (!sharedOutput) {
                return Files.createFile(parentDir.resolve(name), attributes);
            }
            String extension = extensionOf(name);
            return Files.createTempFile(parentDir, "docling-", extension.isEmpty() ? ".tmp" : extension, attributes);
        } catch (InvalidPathException | IOException e) {
            LOG.debug("Cannot create a temp file with the name of the document, so the name is generated: {}",
                    e.getMessage());
            return Files.createTempFile(parentDir, "docling-", ".tmp", attributes);
        }
    }

    /**
     * The last part of the name, without what is not safe in a file name, as the header can come from the sender of the
     * message.
     *
     * @return the safe name, or {@code null} when nothing usable is left
     */
    static String safeFileName(String name) {
        if (name == null) {
            return null;
        }
        // no directory, neither of Unix nor of Windows
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);

        StringBuilder sb = new StringBuilder();
        name.codePoints().forEach(c -> {
            switch (Character.getType(c)) {
                case Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE,
                        Character.UNASSIGNED, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> {
                    // such as a NUL, a line break or a mark that changes the direction of the text
                }
                // Windows does not allow these in a file name
                default -> sb.appendCodePoint("<>:\"|?*".indexOf(c) != -1 ? '_' : c);
            }
        });
        // a name that is only dots is a directory, and Windows drops the dots and spaces at the end
        int end = sb.length();
        while (end > 0 && (sb.charAt(end - 1) == '.' || Character.isWhitespace(sb.charAt(end - 1)))) {
            end--;
        }
        String answer = sb.substring(0, end).strip();
        if (answer.isEmpty() || WINDOWS_DEVICE_NAME.matcher(answer).matches()) {
            return null;
        }
        return shortenFileName(answer);
    }

    /**
     * Shortens a name that is too long for a file system, and keeps its extension.
     */
    private static String shortenFileName(String name) {
        if (name.getBytes(StandardCharsets.UTF_8).length <= MAX_FILE_NAME_BYTES) {
            return name;
        }
        String extension = extensionOf(name);
        StringBuilder sb = new StringBuilder();
        int size = extension.getBytes(StandardCharsets.UTF_8).length;
        for (int c : name.substring(0, name.length() - extension.length()).codePoints().toArray()) {
            size += Character.toString(c).getBytes(StandardCharsets.UTF_8).length;
            if (size > MAX_FILE_NAME_BYTES) {
                break;
            }
            sb.appendCodePoint(c);
        }
        return sb.append(extension).toString();
    }

    /**
     * The extension with the dot, or an empty text when there is none (or what is after the dot is too long for one).
     */
    private static String extensionOf(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 && name.length() - dot <= MAX_EXTENSION_LENGTH ? name.substring(dot) : "";
    }

    /**
     * Registers cleanup of an entire temp directory (and its contents) when the exchange completes.
     */
    private void registerTempDirCleanup(Exchange exchange, Path tempDir) {
        exchange.getExchangeExtension().addOnCompletion(new SynchronizationAdapter() {
            @Override
            public void onDone(Exchange exchange) {
                deleteDirectoryRecursively(tempDir);
            }
        });
    }

    private static void deleteDirectoryRecursively(Path dir) {
        try {
            if (Files.isDirectory(dir)) {
                try (Stream<Path> entries = Files.list(dir)) {
                    entries.forEach(DoclingProducer::deleteDirectoryRecursively);
                }
            }
            Files.deleteIfExists(dir);
            LOG.debug("Cleaned up temp path: {}", dir);
        } catch (IOException e) {
            LOG.warn("Failed to clean up temp path: {}", dir, e);
        }
    }

    /**
     * Returns whether the given input source is a remote location that Docling should fetch itself, rather than
     * something to be read from the local filesystem.
     */
    private static boolean isRemoteSource(String inputSource) {
        return inputSource.startsWith("http://") || inputSource.startsWith("https://");
    }

    /**
     * Returns whether the given String body looks like a local filesystem path rather than document content.
     */
    private static boolean isLocalPathSource(String content) {
        return content.startsWith("/") || content.contains("\\");
    }

    /**
     * Validates a local filesystem path used as Docling input: it must stay inside {@code inputBaseDirectory} when one
     * is configured, it must exist, and it must not exceed {@code maxFileSize}.
     *
     * @return the normalized path, as a string
     */
    private String validateLocalInputPath(String filePath) throws IOException {
        Path path = resolveWithinInputBaseDirectory(filePath);
        if (!Files.exists(path)) {
            throw new IOException("File not found: " + filePath);
        }
        validateFileSizeIfPresent(path.toString());
        return path.toString();
    }

    /**
     * Normalizes the given path and, when {@code inputBaseDirectory} is configured, verifies that it stays inside that
     * directory. Normalization is lexical and the comparison is made on path-segment boundaries, so a sibling directory
     * sharing a name prefix with the base directory is not accepted.
     */
    private Path resolveWithinInputBaseDirectory(String filePath) throws IOException {
        String base = configuration.getInputBaseDirectory();
        if (base == null || base.isEmpty()) {
            // no directory restriction: normalize lexically only, and leave relative paths relative so that
            // they keep resolving the way they did before - against the CLI working directory, when one is set
            return Paths.get(filePath).normalize();
        }
        Path baseDir = Paths.get(base).toAbsolutePath().normalize();
        // resolve relative paths against the base directory itself, so that the path checked here is exactly
        // the path used downstream regardless of the process working directory
        Path path = baseDir.resolve(Paths.get(filePath)).normalize();
        if (!path.startsWith(baseDir)) {
            throw new IOException("Input path resolves outside of inputBaseDirectory (" + baseDir + "): " + filePath);
        }
        return path;
    }

    /**
     * Enforces {@code maxFileSize} on the given path <em>if the path currently resolves to something on disk</em>. A
     * path that does not exist is not an error here - callers that require the input to exist must use
     * {@link #validateLocalInputPath(String)} instead.
     */
    private void validateFileSizeIfPresent(String filePath) throws IOException {
        Path path = Paths.get(filePath);
        if (Files.exists(path)) {
            long fileSize = Files.size(path);
            if (fileSize > configuration.getMaxFileSize()) {
                throw new IllegalArgumentException(
                        "File size (" + fileSize + " bytes) exceeds maximum allowed size: " + configuration.getMaxFileSize());
            }
        }
    }

    private String executeDoclingCommand(String inputPath, String outputFormat, Exchange exchange) throws Exception {
        return executeDoclingCommand(inputPath, outputFormat, exchange, configuration.isContentInBody());
    }

    /**
     * Runs the docling CLI and returns the content of its output, whatever contentInBody says: for the operations that
     * parse the JSON output into the body, so their body is never the path of a file.
     */
    private String executeDoclingCommandForContent(String inputPath, String outputFormat, Exchange exchange)
            throws Exception {
        return executeDoclingCommand(inputPath, outputFormat, exchange, true);
    }

    private String executeDoclingCommand(String inputPath, String outputFormat, Exchange exchange, boolean contentInBody)
            throws Exception {
        LOG.debug("DoclingProducer executing Docling command for input: {} with format: {}", inputPath, outputFormat);

        // Track whether the header specifies an output directory
        String headerOutputPath = exchange.getIn().getHeader(DoclingHeaders.OUTPUT_FILE_PATH, String.class);
        boolean useHeaderOutputDir = headerOutputPath != null;

        // Create a secure temporary output directory only when we actually need one.
        // When the header provides the output directory, addOutputDirectoryArguments uses that
        // path directly and the temp directory would remain unused.
        Path tempOutputDir = useHeaderOutputDir ? null : createSecureTempDir();

        try {
            // Fail early for URL inputs when contentInBody=false and no header output directory:
            // the CLI has no parent directory to place the output file in.
            if (!contentInBody && !useHeaderOutputDir && isRemoteSource(inputPath)) {
                throw new IOException(
                        "Cannot use contentInBody=false with URL input (" + inputPath
                                      + "). URLs have no parent directory to place the output file. "
                                      + "Either set contentInBody=true to get the content in the message body, "
                                      + "or use the " + DoclingHeaders.OUTPUT_FILE_PATH
                                      + " header to specify an output directory.");
            }

            // Fail early when the input came from a temp file and the output would be placed next to it,
            // because the temp input directory is deleted when the exchange completes.
            if (!contentInBody && !useHeaderOutputDir
                    && Boolean.TRUE.equals(exchange.getProperty(TEMP_INPUT_PROPERTY, Boolean.class))) {
                throw new IOException(
                        "contentInBody=false with a temp input (String/byte[]/InputStream body): "
                                      + "the output file would be placed next to the temp input file, which is deleted "
                                      + "when the exchange completes. "
                                      + "Either set contentInBody=true to get the content in the message body, "
                                      + "or use the " + DoclingHeaders.OUTPUT_FILE_PATH
                                      + " header to specify an output directory.");
            }

            List<String> command = buildDoclingCommand(inputPath, outputFormat, exchange,
                    tempOutputDir != null ? tempOutputDir.toString() : "");

            LOG.debug("Executing Docling command: {}", command);

            ProcessBuilder processBuilder = new ProcessBuilder(command);

            if (configuration.getWorkingDirectory() != null) {
                processBuilder.directory(new File(configuration.getWorkingDirectory()));
            }

            Process process = processBuilder.start();

            StringBuilder output = new StringBuilder();
            StringBuilder error = new StringBuilder();

            // Read stdout and stderr concurrently to prevent deadlock and apply timeout correctly.
            // If we read stdout synchronously (blocking until EOF) before calling waitFor with timeout,
            // the timeout would only begin after stdout closes, so a hung process keeping stdout open
            // would never time out. Reading both streams in separate threads allows the timeout to apply
            // to the whole process lifetime.
            Thread stderrReader = new Thread(() -> {
                try (BufferedReader errorReader = new BufferedReader(new InputStreamReader(process.getErrorStream()))) {
                    String line;
                    while ((line = errorReader.readLine()) != null) {
                        error.append(line).append("\n");
                    }
                } catch (IOException e) {
                    LOG.debug("Error reading stderr: {}", e.getMessage());
                }
            }, "docling-stderr-reader");
            stderrReader.setDaemon(true);
            stderrReader.start();

            Thread stdoutReader = new Thread(() -> {
                try (BufferedReader outputReader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                    String line;
                    while ((line = outputReader.readLine()) != null) {
                        LOG.debug("Docling output: {}", line);
                        output.append(line).append("\n");
                    }
                } catch (IOException e) {
                    LOG.debug("Error reading stdout: {}", e.getMessage());
                }
            }, "docling-stdout-reader");
            stdoutReader.setDaemon(true);
            stdoutReader.start();

            boolean finished = process.waitFor(configuration.getProcessTimeout(), TimeUnit.MILLISECONDS);

            if (!finished) {
                // Capture descendants before destroying the parent; once the parent is dead its
                // children are reparented to init and no longer appear as descendants.
                List<ProcessHandle> kids = process.descendants().toList();
                process.destroyForcibly();
                kids.forEach(ProcessHandle::destroyForcibly);
            }

            // Wait for stream readers to finish (with a bounded wait to avoid hanging).
            // Thread.join() establishes a happens-before edge, so the StringBuilder contents
            // are safely visible to this thread after join returns.  If a reader thread is still
            // alive after the 5-second join (possible only when destroyForcibly did not close the
            // streams fast enough), the StringBuilder read below is technically unsynchronized;
            // in practice the reader would be blocked on a closed stream and the StringBuilder
            // would already contain everything written before the process was killed.
            stdoutReader.join(5000);
            stderrReader.join(5000);

            if (!finished) {
                throw new RuntimeException(
                        "Docling process timed out after " + configuration.getProcessTimeout() + " milliseconds");
            }

            int exitCode = process.exitValue();
            if (exitCode != 0) {
                throw new RuntimeException(
                        "Docling process failed with exit code " + exitCode + ". Error: " + error.toString());
            }

            // Determine which directory to look for the output file
            Path actualOutputDir;
            if (useHeaderOutputDir) {
                // The header was validated and used by buildDoclingCommand, so get the resolved path
                actualOutputDir = resolveWithinOutputBaseDirectory(headerOutputPath);
                // When the resolved path is relative, the CLI process ran in workingDirectory (if set),
                // so the output file is relative to that directory, not the JVM working directory.
                if (!actualOutputDir.isAbsolute() && configuration.getWorkingDirectory() != null) {
                    actualOutputDir = Paths.get(configuration.getWorkingDirectory()).resolve(actualOutputDir);
                }
            } else {
                actualOutputDir = tempOutputDir;
            }

            // Read the generated output file or return file path based on configuration
            String result
                    = readGeneratedOutputFile(actualOutputDir, inputPath, outputFormat, useHeaderOutputDir, contentInBody);

            // If contentInBody is false, we need to move the file to a permanent location (unless already using header dir)
            if (!contentInBody && !useHeaderOutputDir) {
                result = moveOutputFileToFinalLocation(actualOutputDir, inputPath, outputFormat);
            }
            // else: contentInBody=true (already read content) or useHeaderOutputDir=true (already in final location)

            return result;

        } finally {
            // Always clean up the temporary output directory (when one was created)
            if (tempOutputDir != null) {
                deleteDirectory(tempOutputDir);
            }
        }
    }

    private String readGeneratedOutputFile(
            Path outputDir, String inputPath, String outputFormat, boolean requireExpectedFileName,
            boolean contentInBody)
            throws IOException {
        // Docling generates files with the same base name as input but different extension
        Path inputFilePath = Paths.get(inputPath);
        String baseName = inputFilePath.getFileName().toString();
        int lastDot = baseName.lastIndexOf('.');
        if (lastDot > 0) {
            baseName = baseName.substring(0, lastDot);
        }

        // Determine the expected output file extension
        String extension = getOutputFileExtension(outputFormat);
        String expectedFileName = baseName + "." + extension;

        Path outputFile = outputDir.resolve(expectedFileName);
        Path actualOutputFile = null;

        if (Files.exists(outputFile)) {
            actualOutputFile = outputFile;
        } else if (requireExpectedFileName) {
            throw new RuntimeException("Expected output file not found: " + outputFile);
        } else {
            // Fallback: look for any file in the output directory (safe only for temp dirs managed by the producer)
            try (var stream = Files.list(outputDir)) {
                actualOutputFile = stream.filter(Files::isRegularFile).findFirst().orElse(null);
                if (actualOutputFile == null) {
                    throw new RuntimeException("No output file generated in: " + outputDir);
                }
            }
        }

        if (contentInBody) {
            // Read content into body and delete the file
            String content = Files.readString(actualOutputFile);
            try {
                Files.delete(actualOutputFile);
                LOG.debug("Deleted output file: {}", actualOutputFile);
            } catch (IOException e) {
                LOG.warn("Failed to delete output file: {}", actualOutputFile, e);
            }
            return content;
        } else {
            // Return the file path and let the user manage the file
            return actualOutputFile.toString();
        }
    }

    private String moveOutputFileToFinalLocation(
            Path tempOutputDir, String inputPath, String outputFormat)
            throws IOException {
        // Find the generated output file
        Path inputFilePath = Paths.get(inputPath);
        String baseName = inputFilePath.getFileName().toString();
        int lastDot = baseName.lastIndexOf('.');
        if (lastDot > 0) {
            baseName = baseName.substring(0, lastDot);
        }

        String extension = getOutputFileExtension(outputFormat);
        String expectedFileName = baseName + "." + extension;
        Path tempOutputFile = tempOutputDir.resolve(expectedFileName);

        if (!Files.exists(tempOutputFile)) {
            // Fallback: look for any regular file in the output directory
            try (var stream = Files.list(tempOutputDir)) {
                tempOutputFile = stream.filter(Files::isRegularFile).findFirst().orElse(null);
                if (tempOutputFile == null) {
                    throw new RuntimeException("No output file generated in: " + tempOutputDir);
                }
            }
        }

        // For temp inputs (String/byte[]/InputStream body) the output ends up next to the temp input
        // file, which is deleted when the exchange completes. executeDoclingCommand logs a WARN for
        // this case; callers should use contentInBody=true or set the OUTPUT_FILE_PATH header.

        // Create final output file in the same directory as input
        Path inputParent = inputFilePath.getParent();
        if (inputParent == null) {
            // bare filename with no parent directory; resolve against the current working directory
            inputParent = Paths.get(".");
        }
        Path finalOutputFile = inputParent.resolve(tempOutputFile.getFileName());

        // Ensure we don't overwrite an existing file
        int counter = 1;
        while (Files.exists(finalOutputFile)) {
            String nameWithoutExt = baseName;
            String ext = extension;
            finalOutputFile = inputParent.resolve(nameWithoutExt + "_" + counter + "." + ext);
            counter++;
        }

        // Move the file from temp location to final location
        Files.move(tempOutputFile, finalOutputFile);
        LOG.debug("Moved output file from {} to {}", tempOutputFile, finalOutputFile);

        return finalOutputFile.toString();
    }

    private String getOutputFileExtension(String outputFormat) {
        switch (outputFormat.toLowerCase()) {
            case "markdown":
            case "md":
                return "md";
            case "html":
                return "html";
            case "json":
                return "json";
            case "text":
                return "txt";
            default:
                return "md";
        }
    }

    private void deleteDirectory(Path directory) {
        if (Files.exists(directory)) {
            try (Stream<Path> paths = Files.walk(directory)) {
                paths.sorted((a, b) -> b.compareTo(a)) // Delete files before directories
                        .forEach(path -> {
                            try {
                                Files.delete(path);
                            } catch (IOException e) {
                                LOG.warn("Failed to delete temporary file: {}", path, e);
                            }
                        });
            } catch (IOException e) {
                LOG.warn("Failed to clean up temporary directory: {}", directory, e);
            }
        }
    }

    // package-private so DoclingOutputPathValidationTest can assert the built command without reflection
    List<String> buildDoclingCommand(String inputPath, String outputFormat, Exchange exchange, String outputDirectory)
            throws IOException {
        List<String> command = new ArrayList<>();
        command.add(configuration.getDoclingCommand());

        // Add custom arguments from headers if provided
        addCustomArguments(command, exchange);

        // Output format
        addOutputFormatArguments(command, outputFormat);

        // OCR configuration
        addOcrArguments(command, exchange);

        // Layout information
        addLayoutArguments(command);

        // Output directory
        addOutputDirectoryArguments(command, exchange, outputDirectory);

        // Input source (positional argument - must be last)
        command.add(inputPath);

        return command;
    }

    private void addCustomArguments(List<String> command, Exchange exchange) {
        // Allow custom arguments to be passed via headers
        @SuppressWarnings("unchecked")
        List<String> customArgs = exchange.getIn().getHeader(DoclingHeaders.CUSTOM_ARGUMENTS, List.class);
        if (customArgs != null && !customArgs.isEmpty()) {
            validateCustomArguments(customArgs);
            LOG.debug("Adding custom Docling arguments: {}", customArgs);
            command.addAll(customArgs);
        }
    }

    /**
     * Validates custom CLI arguments using an allowlist approach. Only recognized docling CLI flags are permitted.
     * Producer-managed flags, shell metacharacters, absolute paths, and path traversal sequences are rejected. The
     * values of the engine option flags are also checked as {@code KEY=VALUE} options.
     */
    private void validateCustomArguments(List<String> customArgs) {
        boolean engineOptionValue = false;
        for (int i = 0; i < customArgs.size(); i++) {
            String arg = customArgs.get(i);

            if (arg == null) {
                throw new IllegalArgumentException("Custom argument at index " + i + " is null");
            }

            rejectShellMetacharacters(arg, i);

            if (engineOptionValue) {
                // the docling CLI takes the next argument as the value of the flag, even when it starts with a dash
                validateEngineOption(arg, i);
            }
            engineOptionValue = ENGINE_OPTION_FLAGS.contains(arg.toLowerCase(Locale.ROOT));

            if (arg.startsWith("--")) {
                validateLongFlag(arg, i);
            } else if (arg.startsWith("-")) {
                validateShortFlag(arg, i);
            } else {
                validatePathSafety(arg, i);
            }
        }
        if (engineOptionValue) {
            // the docling CLI would take the next argument of the producer as the value
            throw new IllegalArgumentException(
                    "Custom argument at index " + (customArgs.size() - 1)
                                               + " must be followed by an engine option in the KEY=VALUE form");
        }
    }

    private void validateLongFlag(String arg, int index) {
        String flag = arg.contains("=") ? arg.substring(0, arg.indexOf('=')) : arg;
        String flagLower = flag.toLowerCase();

        if (PRODUCER_MANAGED_FLAGS.contains(flagLower)) {
            throw new IllegalArgumentException(
                    "Custom argument '" + flag
                                               + "' is not allowed because the output directory is managed by the producer. "
                                               + "Use the " + DoclingHeaders.OUTPUT_FILE_PATH
                                               + " header or endpoint configuration instead.");
        }

        if (!ALLOWED_DOCLING_FLAGS.contains(flagLower)) {
            throw new IllegalArgumentException(
                    "Custom argument '" + flag
                                               + "' is not a recognized docling CLI flag. "
                                               + "Only known docling flags are permitted as custom arguments.");
        }

        if (arg.contains("=")) {
            String value = arg.substring(arg.indexOf('=') + 1);
            validatePathSafety(value, index);
            if (ENGINE_OPTION_FLAGS.contains(flagLower)) {
                validateEngineOption(value, index);
            }
        }
    }

    /**
     * Validates the {@code KEY=VALUE} value of an engine option flag. The key must be the name of an option, and not
     * one that chooses an executable or a remote endpoint. The value is checked on its own with the path restrictions
     * of the other arguments, as the {@code KEY=} prefix would make an absolute path look relative. docling decodes the
     * value as JSON first, so a JSON string, list or object is rejected: a quoted path would not look like one, and the
     * structured options choose models and remote engines.
     */
    private static void validateEngineOption(String option, int index) {
        int separator = option.indexOf('=');
        String key = separator >= 0 ? option.substring(0, separator) : option;
        if (separator < 0 || !ENGINE_OPTION_KEY.matcher(key).matches()) {
            throw new IllegalArgumentException(
                    "Custom argument at index " + index
                                               + " must be an engine option in the KEY=VALUE form, where KEY is the name of an option");
        }
        if (REJECTED_ENGINE_OPTION_KEY.matcher(key).matches()) {
            throw new IllegalArgumentException(
                    "Custom argument at index " + index + " sets the engine option " + key
                                               + ", which is not allowed: it chooses the executable or the remote endpoint of the engine, or the headers sent to it");
        }

        String value = option.substring(separator + 1);
        // the whitespace that JSON allows before a value
        String json = value.replaceFirst("^[ \\t\\n\\r]+", "");
        if (json.startsWith("\"") || json.startsWith("[") || json.startsWith("{")) {
            throw new IllegalArgumentException(
                    "Custom argument at index " + index + " sets the engine option " + key
                                               + " to a JSON string, list or object, which is not allowed: use a plain value");
        }
        validatePathSafety(value, index);
    }

    private void validateShortFlag(String arg, int index) {
        String flagLower = arg.toLowerCase();

        // Allow -v, -vv, -vvv (verbosity levels), and -q (quiet)
        if (flagLower.matches("-v+") || "-q".equals(arg)) {
            return;
        }

        if (PRODUCER_MANAGED_FLAGS.contains(flagLower)) {
            throw new IllegalArgumentException(
                    "Custom argument '" + arg
                                               + "' is not allowed because the output directory is managed by the producer. "
                                               + "Use the " + DoclingHeaders.OUTPUT_FILE_PATH
                                               + " header or endpoint configuration instead.");
        }

        throw new IllegalArgumentException(
                "Custom argument '" + arg
                                           + "' is not a recognized docling CLI flag. "
                                           + "Only known docling flags are permitted as custom arguments.");
    }

    private static void rejectShellMetacharacters(String arg, int index) {
        if (arg.contains(";") || arg.contains("|") || arg.contains("`") || arg.contains("$(")) {
            throw new IllegalArgumentException(
                    "Custom argument at index " + index
                                               + " contains a disallowed character or pattern. "
                                               + "Shell metacharacters (;, |, `, $()) are not permitted.");
        }
    }

    private static void validatePathSafety(String value, int index) {
        if (value.contains("../") || value.contains("..\\") || PATH_SEPARATORS.splitAsStream(value).anyMatch(".."::equals)) {
            throw new IllegalArgumentException(
                    "Custom argument at index " + index + " contains a relative path traversal sequence");
        }
        // a path rooted without a drive, or relative to a drive, is not absolute for Windows, but it leaves the working
        // directory all the same
        if (value.startsWith("/") || value.startsWith("\\") || WINDOWS_DRIVE.matcher(value).lookingAt()) {
            throw new IllegalArgumentException(
                    "Custom argument at index " + index + " must not be an absolute path");
        }
        // Normalize path-like values to detect absolute paths or traversal via redundant separators
        if (value.contains("/") || value.contains("\\")) {
            Path path = Paths.get(value);
            if (path.isAbsolute()) {
                throw new IllegalArgumentException(
                        "Custom argument at index " + index + " must not be an absolute path");
            }
            Path normalized = path.normalize();
            for (Path component : normalized) {
                if ("..".equals(component.toString())) {
                    throw new IllegalArgumentException(
                            "Custom argument at index " + index
                                                       + " resolves to a path containing traversal after normalization");
                }
            }
        }
    }

    private void addOutputFormatArguments(List<String> command, String outputFormat) {
        if (outputFormat != null && !outputFormat.isEmpty()) {
            command.add("--to");
            command.add(mapToDoclingFormat(outputFormat));
        }
    }

    /**
     * Adds the OCR arguments, honouring the per-message headers when they are set: a scanned attachment in an otherwise
     * text-based route, or a foreign-language one, can then be OCRed without a second endpoint.
     */
    private void addOcrArguments(List<String> command, Exchange exchange) {
        Boolean enableOcr = exchange.getIn().getHeader(DoclingHeaders.ENABLE_OCR, Boolean.class);
        if (enableOcr == null) {
            enableOcr = configuration.isEnableOCR();
        }

        String ocrLanguage = exchange.getIn().getHeader(DoclingHeaders.OCR_LANGUAGE, String.class);
        if (ObjectHelper.isEmpty(ocrLanguage)) {
            ocrLanguage = configuration.getOcrLanguage();
        }
        if (ObjectHelper.isEmpty(ocrLanguage)) {
            // the docling CLI has always been given a language, so keep English when none is configured
            ocrLanguage = DEFAULT_CLI_OCR_LANGUAGE;
        }

        if (!enableOcr) {
            command.add("--no-ocr");
        } else if (ObjectHelper.isNotEmpty(ocrLanguage)) {
            command.add("--ocr-lang");
            command.add(ocrLanguage);
        }
    }

    @SuppressWarnings("deprecation")
    private void addLayoutArguments(List<String> command) {
        if (configuration.isIncludeLayoutInfo()) {
            command.add("--show-layout");
        }
    }

    private void addOutputDirectoryArguments(List<String> command, Exchange exchange, String outputDirectory)
            throws IOException {
        String outputPath = exchange.getIn().getHeader(DoclingHeaders.OUTPUT_FILE_PATH, String.class);
        command.add("--output");
        if (outputPath != null) {
            // the header is caller-provided, so it gets the same normalization and optional base-directory
            // containment as input paths do, instead of reaching the CLI verbatim
            command.add(resolveWithinOutputBaseDirectory(outputPath).toString());
        } else {
            command.add(outputDirectory);
        }
    }

    /**
     * Normalizes the given output directory and verifies where it may point. When {@code outputBaseDirectory} is
     * configured, the directory must stay inside it, as {@link #resolveWithinInputBaseDirectory(String)} does for input
     * paths. Without it, the directory must be a relative path that does not leave the CLI working directory, the same
     * rule as for the custom arguments. The checks are lexical: symbolic links are not resolved, so - like
     * {@link #resolveWithinInputBaseDirectory(String)} - a symlink inside the base directory that points outside it is
     * not detected.
     */
    private Path resolveWithinOutputBaseDirectory(String outputPath) throws IOException {
        String base = configuration.getOutputBaseDirectory();
        if (base == null || base.isEmpty()) {
            // no base directory: only a relative path that stays relative after normalizing, so that it keeps resolving
            // against the CLI working directory, when one is set
            Path path = Paths.get(outputPath).normalize();
            if (path.isAbsolute() || path.getRoot() != null) {
                throw new IOException(
                        "Output path must be a relative path when outputBaseDirectory is not set: " + outputPath);
            }
            if (path.getNameCount() > 0 && "..".equals(path.getName(0).toString())) {
                throw new IOException(
                        "Output path must not leave the working directory when outputBaseDirectory is not set: "
                                      + outputPath);
            }
            return path;
        }
        Path baseDir = Paths.get(base).toAbsolutePath().normalize();
        // resolve relative paths against the base directory itself, so that the path checked here is exactly the path
        // used downstream regardless of the process working directory; an absolute header value that escapes is rejected
        Path path = baseDir.resolve(Paths.get(outputPath)).normalize();
        if (!path.startsWith(baseDir)) {
            throw new IOException("Output path resolves outside of outputBaseDirectory (" + baseDir + "): " + outputPath);
        }
        return path;
    }

    private String mapToDoclingFormat(String outputFormat) {
        switch (outputFormat.toLowerCase()) {
            case "markdown":
                return "md";
            case "html":
                return "html";
            case "json":
                return "json";
            case "text":
                return "text";
            default:
                return "md"; // Default to markdown
        }
    }

    /**
     * The OCR decisions of one message, resolved from the endpoint configuration and the two OCR headers by
     * {@link #resolveOcrSettings(Exchange)}.
     * <p>
     * A {@code null} {@code doOcr} means "not decided here, leave it to the docling-serve defaults". The CLI path
     * reaches the same outcome through {@link #addOcrArguments(List, Exchange)}, which renders it as {@code --no-ocr} /
     * {@code --ocr-lang}.
     */
    static final class OcrSettings {

        private final Boolean doOcr;
        private final String ocrLanguage;

        OcrSettings(Boolean doOcr, String ocrLanguage) {
            this.doOcr = doOcr;
            this.ocrLanguage = ocrLanguage;
        }

        Boolean getDoOcr() {
            return doOcr;
        }

        String getOcrLanguage() {
            return ocrLanguage;
        }
    }

}
