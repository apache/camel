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

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

/**
 * Configuration for the Docling component.
 */
@Configurer
@UriParams
public class DoclingConfiguration implements Cloneable {

    @UriParam
    @Metadata(required = true, defaultValue = "CONVERT_TO_MARKDOWN",
              description = "The operation to perform. The CamelDoclingOperation header overrides it per message.",
              enums = "CONVERT_TO_MARKDOWN,CONVERT_TO_HTML,CONVERT_TO_JSON,EXTRACT_TEXT,EXTRACT_STRUCTURED_DATA,SUBMIT_ASYNC_CONVERSION,CHECK_CONVERSION_STATUS,BATCH_CONVERT_TO_MARKDOWN,BATCH_CONVERT_TO_HTML,BATCH_CONVERT_TO_JSON,BATCH_EXTRACT_TEXT,BATCH_EXTRACT_STRUCTURED_DATA,EXTRACT_METADATA,CHUNK_HYBRID,CHUNK_HIERARCHICAL")
    private DoclingOperations operation = DoclingOperations.CONVERT_TO_MARKDOWN;

    @UriParam(label = "advanced")
    @Metadata(description = "The docling CLI command to run: a name found on the PATH, or the path of the executable."
                            + " Not used with useDoclingServe.")
    private String doclingCommand = "docling";

    @UriParam(label = "advanced")
    @Metadata(description = "Working directory of the docling CLI process. When not set, the process runs in the working"
                            + " directory of the JVM. Not used with useDoclingServe.")
    private String workingDirectory;

    @UriParam
    @Metadata(description = "Whether to run OCR on the bitmap content of the documents, such as scanned pages. When"
                            + " false, the docling CLI gets --no-ocr and docling-serve gets do_ocr=false. When true, the"
                            + " docling CLI runs OCR, and docling-serve uses doOcr, ocrLanguage or its own default. The"
                            + " CamelDoclingEnableOCR header overrides it per message.",
              defaultValue = "true")
    private boolean enableOCR = true;

    @UriParam
    @Metadata(description = "Language code for OCR processing. With the docling CLI, en is used when it is not set."
                            + " With docling-serve, setting it turns OCR on (do_ocr=true) unless enableOCR or doOcr is false,"
                            + " and when it is not set the server uses its own default languages.",
              enums = "en,es,fr,de,it,pt,ru,zh,ja,ko,ar,hi,th,vi,tr,pl,nl,sv,da,no,fi,cs,hu,el,he,fa,ur,bn,ta,te,ml,kn,gu,pa,or,as,ne,si,my,lo,km,ka,hy,eu,mt,is,ga,cy,gd,br,oc,ca,gl,ast,an,lad,la,eo,ia,ie,vo,jbo,tlh")
    private String ocrLanguage;

    @UriParam
    @Metadata(description = "Output format of the SUBMIT_ASYNC_CONVERSION operation; the other operations always use their own format. The html_split_page value is rejected, as docling-serve does not return the split pages; use html instead. doclang is DocLang, the native format of Granite-Docling v2. An unknown value, such as a typo, is rejected as well",
              defaultValue = "markdown",
              enums = "markdown,md,json,html,html_split_page,text,doctags,doclang")
    private String outputFormat = "markdown";

    @UriParam(label = "advanced")
    @Metadata(description = "Timeout in milliseconds. With the docling CLI, the time to wait for the process to exit"
                            + " before it is killed. With docling-serve, the read timeout of each HTTP request, which"
                            + " also bounds a sync conversion; it must be greater than 0.",
              defaultValue = "30000")
    private long processTimeout = 30000;

    @UriParam
    @Metadata(description = "Whether to pass --show-layout to the docling CLI, which draws the bounding boxes of the"
                            + " items on the page images. The docling CLI applies it only to the html_split_page output,"
                            + " which this component does not request. Not used with useDoclingServe.",
              defaultValue = "false",
              deprecationNote = "No effect: the docling CLI draws the layout only for the html_split_page output, which"
                                + " this component does not request")
    @Deprecated
    private boolean includeLayoutInfo = false;

    @UriParam(label = "security")
    @Metadata(description = "Maximum file size in bytes for processing", defaultValue = "52428800")
    private long maxFileSize = 50 * 1024 * 1024; // 50MB

    @UriParam(label = "security", security = "insecure:dev")
    @Metadata(description = "Whether a String message body that starts with http:// or https:// is interpreted as a"
                            + " remote URL for Docling to fetch. When disabled, such a body is rejected instead of"
                            + " being fetched. This does not affect the CamelDoclingInputFilePath header, nor bodies"
                            + " of any other type.",
              defaultValue = "false")
    private boolean allowUrlSource;

    @UriParam(label = "security", security = "insecure:dev")
    @Metadata(description = "Whether a String message body that starts with / or contains \\ is interpreted as a"
                            + " local filesystem path to read. When disabled, such a body is rejected instead of"
                            + " being read. This does not affect the CamelDoclingInputFilePath header, nor File,"
                            + " byte[] or explicit path collection bodies used by the batch operations.",
              defaultValue = "false")
    private boolean allowFilePathSource;

    @UriParam(label = "security")
    @Metadata(description = "When set, every local input file path must resolve inside this directory once"
                            + " normalized. Applies to the CamelDoclingInputFilePath header, to file path message"
                            + " bodies, and to the paths used by the batch operations. When empty, no directory"
                            + " restriction is applied.")
    private String inputBaseDirectory;

    @UriParam(label = "security")
    @Metadata(description = "When set, the output directory passed to the docling CLI must resolve inside this"
                            + " directory once normalized. Applies to the CamelDoclingOutputFilePath header. The"
                            + " check is lexical and does not resolve symbolic links, matching inputBaseDirectory."
                            + " When empty, the header value must be a relative path that does not leave the"
                            + " working directory once normalized; set this option to use absolute output"
                            + " directories.")
    private String outputBaseDirectory;

    @UriParam
    @Metadata(description = "With the docling CLI, whether the message body is the content of the output file, which is"
                            + " then deleted. When false, the body is the path of the output file; when the"
                            + " CamelDoclingOutputFilePath header is set the file stays in that directory, otherwise it is"
                            + " moved next to the input file. When the body is a String, byte[] or InputStream (temp input),"
                            + " the conversion fails because the output would be placed in the temp input directory, which"
                            + " is deleted when the exchange completes. Use contentInBody=true or set the"
                            + " CamelDoclingOutputFilePath header instead. CONVERT_TO_JSON, EXTRACT_STRUCTURED_DATA and"
                            + " EXTRACT_METADATA do not use it: they always read the JSON output and delete the file."
                            + " With the chunking operations, whether the body is the List of"
                            + " chunks instead of the ChunkDocumentResponse. The other docling-serve operations always"
                            + " return the content.",
              defaultValue = "false")
    private boolean contentInBody = false;

    @UriParam
    @Metadata(description = "Whether to call the docling-serve API at doclingServeUrl instead of running the docling CLI."
                            + " The async, batch and chunking operations require it.",
              defaultValue = "false")
    private boolean useDoclingServe = false;

    @UriParam
    @Metadata(description = "Base URL of the docling-serve API, used with useDoclingServe.",
              defaultValue = "http://localhost:5001")
    private String doclingServeUrl = "http://localhost:5001";

    @UriParam(label = "security")
    @Metadata(description = "The token sent to docling-serve: in the Authorization header as a Bearer token with"
                            + " authenticationScheme BEARER, or in the X-Api-Key header with API_KEY. It is not sent with"
                            + " NONE.",
              security = "secret")
    private String authenticationToken;

    @UriParam(label = "security")
    @Metadata(description = "OAuth profile name for obtaining an access token via the OAuth 2.0 Client Credentials grant. "
                            + "When set, the token is acquired from the configured identity provider for each request and"
                            + " sent to docling-serve in the Authorization header as a Bearer token, whatever"
                            + " authenticationScheme is. Requires camel-oauth on the classpath.")
    private String oauthProfile;

    @UriParam(label = "security")
    @Metadata(description = "How authenticationToken is sent to docling-serve: BEARER in the Authorization header, API_KEY"
                            + " in the X-Api-Key header, or NONE to send no token.",
              defaultValue = "NONE",
              enums = "BEARER,API_KEY,NONE")
    private AuthenticationScheme authenticationScheme = AuthenticationScheme.NONE;

    @UriParam(label = "security")
    @Metadata(description = "Header name for API key authentication", defaultValue = "X-Api-Key",
              deprecationNote = "Not used: the docling-serve client always sends the API key in the X-Api-Key header")
    @Deprecated
    private String apiKeyHeader = "X-Api-Key";

    @UriParam(label = "advanced")
    @Metadata(description = "Whether the conversions use the async API of docling-serve: the task is submitted, its status"
                            + " is polled every asyncPollInterval, and the producer waits for the result up to"
                            + " asyncTimeout. Applies to the conversion and batch operations, not to EXTRACT_METADATA and"
                            + " the chunking operations. The CamelDoclingUseAsyncMode header overrides it per message.",
              defaultValue = "false")
    private boolean useAsyncMode = false;

    @UriParam(label = "advanced")
    @Metadata(description = "Interval in milliseconds between the status polls of an async docling-serve task, with"
                            + " useAsyncMode and SUBMIT_ASYNC_CONVERSION. It must be greater than 0.",
              defaultValue = "2000")
    private long asyncPollInterval = 2000;

    @UriParam(label = "advanced")
    @Metadata(description = "Maximum time in milliseconds for an async docling-serve task to complete, with useAsyncMode"
                            + " and SUBMIT_ASYNC_CONVERSION. A task that takes longer fails. It must be greater than 0.",
              defaultValue = "300000")
    private long asyncTimeout = 300000; // 5 minutes

    @UriParam(label = "advanced")
    @Metadata(description = "Time in milliseconds that a task of SUBMIT_ASYNC_CONVERSION is kept in memory. A task that is"
                            + " older is cancelled and removed, and can no longer be checked or consumed. Only the value"
                            + " of the component configuration is used.",
              defaultValue = "86400000")
    private long asyncTaskTtl = 86400000; // 24 hours

    @UriParam(label = "batch")
    @Metadata(description = "Number of documents to submit per sub-batch. Documents are partitioned into sub-batches of this size"
                            + " and each sub-batch is processed before starting the next one. Within each sub-batch, up to"
                            + " batchParallelism threads are used concurrently. This controls memory usage and back-pressure"
                            + " when processing large document sets.",
              defaultValue = "10")
    private int batchSize = 10;

    @UriParam(label = "batch")
    @Metadata(description = "Maximum time in milliseconds for the whole batch, across all its sub-batches. When it is"
                            + " exceeded, the pending documents are cancelled and the exchange fails. The"
                            + " CamelDoclingBatchTimeout header overrides it per message.",
              defaultValue = "300000")
    private long batchTimeout = 300000;

    @UriParam(label = "batch")
    @Metadata(description = "Number of threads that convert the documents of a batch in parallel. The"
                            + " CamelDoclingBatchParallelism header overrides it per message.",
              defaultValue = "4")
    private int batchParallelism = 4;

    @UriParam(label = "batch")
    @Metadata(description = "Whether the batch stops at the first failed document: the documents not started yet are"
                            + " skipped and the exchange fails. When false, all documents are converted and the failures"
                            + " are in the results. The CamelDoclingBatchFailOnFirstError header overrides it per"
                            + " message.",
              defaultValue = "true")
    private boolean batchFailOnFirstError = true;

    @UriParam(label = "batch")
    @Metadata(description = "Whether the body of a batch operation is a List of BatchConversionResult, one per document,"
                            + " to use with the Split EIP, instead of a single BatchProcessingResults. The"
                            + " CamelDoclingBatchSplitResults header overrides it per message.",
              defaultValue = "false")
    private boolean splitBatchResults = false;

    @UriParam(label = "metadata")
    @Metadata(description = "Whether EXTRACT_METADATA also sets the extracted fields as CamelDoclingMetadata headers.",
              defaultValue = "true")
    private boolean includeMetadataInHeaders = true;

    @UriParam(label = "metadata")
    @Metadata(description = "Whether EXTRACT_METADATA also returns the whole Docling document as a Map, in the"
                            + " rawMetadata of the DocumentMetadata and, with includeMetadataInHeaders, in the"
                            + " CamelDoclingMetadataRaw header.",
              defaultValue = "false")
    private boolean includeRawMetadata = false;

    @UriParam(label = "advanced")
    @Metadata(description = "The do_ocr value sent to docling-serve. When not set, false is sent if enableOCR is false,"
                            + " true if ocrLanguage is set, and otherwise nothing, so the server default applies. Used by"
                            + " the docling-serve conversions only.")
    private Boolean doOcr;

    @UriParam(label = "advanced")
    @Metadata(description = "Whether docling-serve replaces the existing text of the documents with the text from OCR"
                            + " (force_ocr). When not set, the server default applies. Used by the docling-serve conversions"
                            + " only.")
    private Boolean forceOcr;

    @UriParam(label = "advanced")
    @Metadata(description = "The OCR engine of docling-serve (ocr_engine). When not set, the server default applies. Used"
                            + " by the docling-serve conversions only.",
              enums = "AUTO,EASYOCR,OCRMAC,RAPIDOCR,TESSEROCR,TESSERACT",
              deprecationNote = "docling-serve deprecates ocr_engine in favour of ocr_preset: use ocrPreset, with the"
                                + " engine in lower case, such as ocrPreset=tesseract. ocrPreset wins when both are set."
                                + " The --ocr-engine flag of the docling CLI is not deprecated")
    @Deprecated
    private String ocrEngine;

    @UriParam(label = "advanced")
    @Metadata(description = "The OCR preset of docling-serve (ocr_preset): an OCR engine such as auto, easyocr, rapidocr,"
                            + " tesserocr, tesseract or ocrmac, or a custom OCR preset of the server (docling-serve 1.37.0"
                            + " or later). Unlike the other presets, there is no built-in default preset: docling-serve"
                            + " rejects default unless a custom OCR preset has that name. It replaces ocrEngine, and wins"
                            + " over it when both are set. When not set, the server default applies. Used by the"
                            + " docling-serve conversions only.")
    private String ocrPreset;

    @UriParam(label = "advanced")
    @Metadata(description = "The backend docling-serve uses to parse PDF files. When not set, the server default"
                            + " applies. Used by the docling-serve conversions only.",
              enums = "DLPARSE_V1,DLPARSE_V2,DLPARSE_V4,PYPDFIUM2")
    private String pdfBackend;

    @UriParam(label = "advanced")
    @Metadata(description = "The mode of the TableFormer model that recognizes the table structure: ACCURATE or FAST."
                            + " When not set, the server default applies. Used by the docling-serve conversions only.",
              enums = "ACCURATE,FAST")
    private String tableMode;

    @UriParam(label = "advanced")
    @Metadata(description = "Whether docling-serve matches the predicted table cells back to the cells of the PDF. When"
                            + " false, the table structure model defines the text cells. When not set, the server default"
                            + " applies. Used by the docling-serve conversions only.")
    private Boolean tableCellMatching;

    @UriParam(label = "advanced")
    @Metadata(description = "Whether docling-serve extracts the structure of the tables. When not set, the server default"
                            + " applies, except EXTRACT_STRUCTURED_DATA and BATCH_EXTRACT_STRUCTURED_DATA, which send true."
                            + " Used by the docling-serve conversions only.")
    private Boolean doTableStructure;

    @UriParam(label = "advanced")
    @Metadata(description = "The preset of the table structure model of docling-serve (table_structure_preset), such as"
                            + " tableformer_v1_accurate, tableformer_v1_fast, tableformer_v2, or default for the default"
                            + " preset of the server. The server must allow the preset. When set, docling-serve ignores"
                            + " tableMode and tableCellMatching. When not set, the server default applies. Used by the"
                            + " docling-serve conversions only.")
    private String tableStructurePreset;

    @UriParam(label = "advanced")
    @Metadata(description = "The preset of the layout model of docling-serve (layout_preset): default for the default"
                            + " preset of the server, or another preset that the server allows. When not set, the server"
                            + " default applies. Used by the docling-serve conversions only.")
    private String layoutPreset;

    @UriParam(label = "advanced")
    @Metadata(description = "Whether docling-serve infers the levels of the section headers of PDF and image documents"
                            + " from the bookmarks, the numbering and the font style of the headings"
                            + " (do_pdf_heading_hierarchy), with the default settings of the server. When false, every"
                            + " heading has level 1. Standard pipeline only. Used by the docling-serve conversions only.",
              defaultValue = "false")
    // a primitive boolean, unlike the other Boolean options that are sent only when set: docling-java 0.7.4 always
    // sends do_pdf_heading_hierarchy, derived from the heading hierarchy options, and false is the server default
    private boolean doPdfHeadingHierarchy;

    @UriParam(label = "advanced")
    @Metadata(description = "The pipeline docling-serve uses to process the documents: STANDARD, VLM (vision-language"
                            + " model) or ASR (speech recognition for audio). When not set, the server default applies."
                            + " Used by the docling-serve conversions only.",
              enums = "ASR,STANDARD,VLM")
    private String pipeline;

    @UriParam(label = "advanced")
    @Metadata(description = "The preset of the VLM pipeline of docling-serve (vlm_pipeline_preset), sent as it is: default"
                            + " for the default preset of the server (Granite-Docling v2 granite_docling_v2_500m since"
                            + " docling-serve 1.41.0), or the ID of a preset such as granite_docling_v2_2b. The server must"
                            + " allow the preset. When not set, docling-serve runs the VLM pipeline with the legacy"
                            + " Granite-Docling model, not with its default preset. Used by the docling-serve conversions"
                            + " only.")
    private String vlmPipelinePreset;

    @UriParam(label = "advanced")
    @Metadata(description = "Whether docling-serve runs the code enrichment model on the code blocks. When not set, the"
                            + " server default applies. Used by the docling-serve conversions only.")
    private Boolean doCodeEnrichment;

    @UriParam(label = "advanced")
    @Metadata(description = "Whether docling-serve recognizes the formulas and returns them as LaTeX. When not set, the"
                            + " server default applies. Used by the docling-serve conversions only.")
    private Boolean doFormulaEnrichment;

    @UriParam(label = "advanced")
    @Metadata(description = "The preset of the model of docling-serve that recognizes code and formulas"
                            + " (code_formula_preset), with doCodeEnrichment or doFormulaEnrichment: default for the default"
                            + " preset of the server, or another preset that the server allows. When not set, the server"
                            + " default applies. Used by the docling-serve conversions only.")
    private String codeFormulaPreset;

    @UriParam(label = "advanced")
    @Metadata(description = "Whether docling-serve classifies the pictures of the documents. When not set, the server"
                            + " default applies. Used by the docling-serve conversions only.")
    private Boolean doPictureClassification;

    @UriParam(label = "advanced")
    @Metadata(description = "The preset of the picture classification model of docling-serve"
                            + " (picture_classification_preset), with doPictureClassification: default for the default"
                            + " preset of the server, or another preset that the server allows. When not set, the server"
                            + " default applies. Used by the docling-serve conversions only.")
    private String pictureClassificationPreset;

    @UriParam(label = "advanced")
    @Metadata(description = "Whether docling-serve describes the pictures of the documents with a vision-language model."
                            + " When not set, the server default applies. Used by the docling-serve conversions only.")
    private Boolean doPictureDescription;

    @UriParam(label = "advanced")
    @Metadata(description = "The preset of the vision-language model that describes the pictures in docling-serve"
                            + " (picture_description_preset), with doPictureDescription, such as smolvlm or granite_vision, or"
                            + " default for the default preset of the server. The server must allow the preset. When not"
                            + " set, the server default applies. Used by the docling-serve conversions only.")
    private String pictureDescriptionPreset;

    @UriParam(label = "advanced")
    @Metadata(description = "Whether docling-serve extracts the data of the bar, pie and line charts with a"
                            + " vision-language model (do_chart_extraction). When not set, the server default (false)"
                            + " applies. Used by the docling-serve conversions only.")
    private Boolean doChartExtraction;

    @UriParam(label = "advanced")
    @Metadata(description = "The preset of the chart extraction model of docling-serve (chart_extraction_preset), with"
                            + " doChartExtraction, such as granite_vision_v4, or default for the default preset of the"
                            + " server. The server must allow the preset. When not set, the server default applies. Used"
                            + " by the docling-serve conversions only.")
    private String chartExtractionPreset;

    @UriParam(label = "advanced")
    @Metadata(description = "Whether docling-serve extracts the images of the documents. When not set, the server default"
                            + " applies. Used by the docling-serve conversions only.")
    private Boolean includeImages;

    @UriParam(label = "advanced")
    @Metadata(description = "Whether docling-serve generates an image of each whole page and includes it in the output"
                            + " (include_page_images), independently of includeImages, which covers the pictures only. When"
                            + " not set, the server default (false) applies. Used by the docling-serve conversions only.")
    private Boolean includePageImages;

    @UriParam(label = "advanced")
    @Metadata(description = "How docling-serve puts the images in the Markdown, HTML or JSON output: EMBEDDED, PLACEHOLDER"
                            + " or REFERENCED. When not set, the server default applies. Used by the docling-serve conversions only.",
              enums = "EMBEDDED,PLACEHOLDER,REFERENCED")
    private String imageExportMode;

    @UriParam(label = "advanced")
    @Metadata(description = "Whether docling-serve aborts the conversion on the first error. When not set, the server"
                            + " default applies. Used by the docling-serve conversions only.")
    private Boolean abortOnError;

    @UriParam(label = "advanced")
    @Metadata(description = "Timeout in seconds for docling-serve to process each document. When not set, the server"
                            + " default applies. Used by the docling-serve conversions only.")
    private Long documentTimeout;

    @UriParam(label = "advanced")
    @Metadata(description = "Whether a document that docling-serve converted only in part (status partial_success), for"
                            + " example because the documentTimeout ran out, fails like a document that it could not"
                            + " convert. When false, the content that was converted is returned, and the"
                            + " CamelDoclingDocumentStatus and CamelDoclingDocumentErrors headers tell that it is partial."
                            + " docling-serve chunks only the documents that it converted completely, so the chunking"
                            + " operations return no chunks for such a document. Used with docling-serve by the"
                            + " conversion, chunking and batch operations, by CHECK_CONVERSION_STATUS and by the"
                            + " consumer.",
              defaultValue = "false")
    private boolean failOnPartialSuccess;

    @UriParam(label = "advanced")
    @Metadata(description = "Scale factor of the images that docling-serve exports. When not set, the server default"
                            + " applies. Used by the docling-serve conversions only.")
    private Double imagesScale;

    @UriParam(label = "advanced")
    @Metadata(description = "Text that docling-serve puts between the pages of the Markdown output. Used by the"
                            + " docling-serve conversions only.")
    private String mdPageBreakPlaceholder;

    @UriParam(label = "advanced")
    @Metadata(description = "Whether the tables of the Markdown output of docling-serve are compact, without padding in the"
                            + " columns (md_compact_tables), which suits large tables and further processing. When not set,"
                            + " the server default (false) applies. Used by the docling-serve conversions only.")
    private Boolean mdCompactTables;

    @UriParam(label = "advanced")
    @Metadata(description = "The pages that docling-serve converts (page_range): FIRST-LAST, such as 2-5, or a single page."
                            + " The first page is 1. When not set, all the pages are converted. Used by the docling-serve"
                            + " conversions only.")
    private String pageRange;

    @UriParam(label = "chunking")
    @Metadata(description = "Hugging Face model whose tokenizer CHUNK_HYBRID uses to count tokens. When not set, the"
                            + " server uses sentence-transformers/all-MiniLM-L6-v2. The CamelDoclingChunkingTokenizer header"
                            + " overrides it per message.")
    private String chunkingTokenizer;

    @UriParam(label = "chunking")
    @Metadata(description = "Maximum number of tokens per chunk of CHUNK_HYBRID. When not set, the server takes it from"
                            + " the tokenizer. The CamelDoclingChunkingMaxTokens header overrides it per message.")
    private Integer chunkingMaxTokens;

    @UriParam(label = "chunking")
    @Metadata(description = "Whether CHUNK_HYBRID merges undersized successive chunks that have the same headings. When"
                            + " not set, nothing is sent and the server default (true) applies. The"
                            + " CamelDoclingChunkingMergePeers header overrides it per message.",
              defaultValue = "true")
    private Boolean chunkingMergePeers;

    @UriParam(label = "chunking")
    @Metadata(description = "Whether each chunk of the chunking operations also holds raw_text, the text without the"
                            + " context of its headings, besides text.",
              defaultValue = "false")
    private Boolean chunkingIncludeRawText;

    @UriParam(label = "chunking")
    @Metadata(description = "Whether the chunking operations serialize the tables in Markdown instead of as triplets.",
              defaultValue = "false")
    private Boolean chunkingUseMarkdownTables;

    public DoclingOperations getOperation() {
        return operation;
    }

    /**
     * The operation to perform. The CamelDoclingOperation header overrides it per message.
     */
    public void setOperation(DoclingOperations operation) {
        this.operation = operation;
    }

    public String getDoclingCommand() {
        return doclingCommand;
    }

    /**
     * The docling CLI command to run: a name found on the PATH, or the path of the executable. Not used with
     * useDoclingServe.
     */
    public void setDoclingCommand(String doclingCommand) {
        this.doclingCommand = doclingCommand;
    }

    public String getWorkingDirectory() {
        return workingDirectory;
    }

    /**
     * Working directory of the docling CLI process. When not set, the process runs in the working directory of the JVM.
     * Not used with useDoclingServe.
     */
    public void setWorkingDirectory(String workingDirectory) {
        this.workingDirectory = workingDirectory;
    }

    public boolean isEnableOCR() {
        return enableOCR;
    }

    /**
     * Whether to run OCR on the bitmap content of the documents, such as scanned pages. When false, the docling CLI
     * gets --no-ocr and docling-serve gets do_ocr=false. When true, the docling CLI runs OCR, and docling-serve uses
     * doOcr, ocrLanguage or its own default. The CamelDoclingEnableOCR header overrides it per message.
     */
    public void setEnableOCR(boolean enableOCR) {
        this.enableOCR = enableOCR;
    }

    public String getOcrLanguage() {
        return ocrLanguage;
    }

    /**
     * Language code for OCR processing. With the docling CLI, en is used when it is not set. With docling-serve,
     * setting it turns OCR on (do_ocr=true) unless enableOCR or doOcr is false, and when it is not set the server uses
     * its own default languages.
     */
    public void setOcrLanguage(String ocrLanguage) {
        this.ocrLanguage = ocrLanguage;
    }

    public String getOutputFormat() {
        return outputFormat;
    }

    /**
     * Output format of the SUBMIT_ASYNC_CONVERSION operation; the other operations always use their own format. The
     * html_split_page value is rejected, as docling-serve does not return the split pages; use html instead. doclang is
     * DocLang, the native format of Granite-Docling v2. An unknown value, such as a typo, is rejected as well
     */
    public void setOutputFormat(String outputFormat) {
        this.outputFormat = outputFormat;
    }

    public long getProcessTimeout() {
        return processTimeout;
    }

    /**
     * Timeout in milliseconds. With the docling CLI, the time to wait for the process to exit before it is killed. With
     * docling-serve, the read timeout of each HTTP request, which also bounds a sync conversion; it must be greater
     * than 0.
     */
    public void setProcessTimeout(long processTimeout) {
        this.processTimeout = processTimeout;
    }

    @Deprecated
    public boolean isIncludeLayoutInfo() {
        return includeLayoutInfo;
    }

    /**
     * Whether to pass --show-layout to the docling CLI, which draws the bounding boxes of the items on the page images.
     * The docling CLI applies it only to the html_split_page output, which this component does not request. Not used
     * with useDoclingServe.
     */
    @Deprecated
    public void setIncludeLayoutInfo(boolean includeLayoutInfo) {
        this.includeLayoutInfo = includeLayoutInfo;
    }

    public long getMaxFileSize() {
        return maxFileSize;
    }

    /**
     * Maximum file size in bytes for processing
     */
    public void setMaxFileSize(long maxFileSize) {
        this.maxFileSize = maxFileSize;
    }

    public boolean isAllowUrlSource() {
        return allowUrlSource;
    }

    /**
     * Whether a String message body that starts with http:// or https:// is interpreted as a remote URL for Docling to
     * fetch. When disabled, such a body is rejected instead of being fetched. This does not affect the
     * CamelDoclingInputFilePath header, nor bodies of any other type.
     */
    public void setAllowUrlSource(boolean allowUrlSource) {
        this.allowUrlSource = allowUrlSource;
    }

    public boolean isAllowFilePathSource() {
        return allowFilePathSource;
    }

    /**
     * Whether a String message body that starts with / or contains \ is interpreted as a local filesystem path to read.
     * When disabled, such a body is rejected instead of being read. This does not affect the CamelDoclingInputFilePath
     * header, nor File, byte[] or explicit path collection bodies used by the batch operations.
     */
    public void setAllowFilePathSource(boolean allowFilePathSource) {
        this.allowFilePathSource = allowFilePathSource;
    }

    public String getInputBaseDirectory() {
        return inputBaseDirectory;
    }

    /**
     * When set, every local input file path must resolve inside this directory once normalized. Applies to the
     * CamelDoclingInputFilePath header, to file path message bodies, and to the paths used by the batch operations.
     * When empty, no directory restriction is applied.
     */
    public void setInputBaseDirectory(String inputBaseDirectory) {
        this.inputBaseDirectory = inputBaseDirectory;
    }

    public String getOutputBaseDirectory() {
        return outputBaseDirectory;
    }

    /**
     * When set, the output directory passed to the docling CLI must resolve inside this directory once normalized.
     * Applies to the CamelDoclingOutputFilePath header. The check is lexical and does not resolve symbolic links,
     * matching inputBaseDirectory. When empty, the header value must be a relative path that does not leave the working
     * directory once normalized; set this option to use absolute output directories.
     */
    public void setOutputBaseDirectory(String outputBaseDirectory) {
        this.outputBaseDirectory = outputBaseDirectory;
    }

    public boolean isContentInBody() {
        return contentInBody;
    }

    /**
     * With the docling CLI, whether the message body is the content of the output file, which is then deleted. When
     * false, the body is the path of the output file; when the CamelDoclingOutputFilePath header is set the file stays
     * in that directory, otherwise it is moved next to the input file. When the body is a String, byte[] or InputStream
     * (temp input), the conversion fails because the output would be placed in the temp input directory, which is
     * deleted when the exchange completes. Use contentInBody=true or set the CamelDoclingOutputFilePath header instead.
     * CONVERT_TO_JSON, EXTRACT_STRUCTURED_DATA and EXTRACT_METADATA do not use it: they always read the JSON output and
     * delete the file. With the chunking operations, whether the body is the List of chunks instead of the
     * ChunkDocumentResponse. The other docling-serve operations always return the content.
     */
    public void setContentInBody(boolean contentInBody) {
        this.contentInBody = contentInBody;
    }

    public boolean isUseDoclingServe() {
        return useDoclingServe;
    }

    /**
     * Whether to call the docling-serve API at doclingServeUrl instead of running the docling CLI. The async, batch and
     * chunking operations require it.
     */
    public void setUseDoclingServe(boolean useDoclingServe) {
        this.useDoclingServe = useDoclingServe;
    }

    public String getDoclingServeUrl() {
        return doclingServeUrl;
    }

    /**
     * Base URL of the docling-serve API, used with useDoclingServe.
     */
    public void setDoclingServeUrl(String doclingServeUrl) {
        this.doclingServeUrl = doclingServeUrl;
    }

    public String getAuthenticationToken() {
        return authenticationToken;
    }

    /**
     * The token sent to docling-serve: in the Authorization header as a Bearer token with authenticationScheme BEARER,
     * or in the X-Api-Key header with API_KEY. It is not sent with NONE.
     */
    public void setAuthenticationToken(String authenticationToken) {
        this.authenticationToken = authenticationToken;
    }

    public String getOauthProfile() {
        return oauthProfile;
    }

    /**
     * OAuth profile name for obtaining an access token via the OAuth 2.0 Client Credentials grant. When set, the token
     * is acquired from the configured identity provider for each request and sent to docling-serve in the Authorization
     * header as a Bearer token, whatever authenticationScheme is. Requires camel-oauth on the classpath.
     */
    public void setOauthProfile(String oauthProfile) {
        this.oauthProfile = oauthProfile;
    }

    public AuthenticationScheme getAuthenticationScheme() {
        return authenticationScheme;
    }

    /**
     * How authenticationToken is sent to docling-serve: BEARER in the Authorization header, API_KEY in the X-Api-Key
     * header, or NONE to send no token.
     */
    public void setAuthenticationScheme(AuthenticationScheme authenticationScheme) {
        this.authenticationScheme = authenticationScheme;
    }

    @Deprecated
    public String getApiKeyHeader() {
        return apiKeyHeader;
    }

    /**
     * Header name for API key authentication
     *
     * @deprecated not used: the docling-serve client always sends the API key in the {@code X-Api-Key} header
     */
    @Deprecated
    public void setApiKeyHeader(String apiKeyHeader) {
        this.apiKeyHeader = apiKeyHeader;
    }

    public boolean isUseAsyncMode() {
        return useAsyncMode;
    }

    /**
     * Whether the conversions use the async API of docling-serve: the task is submitted, its status is polled every
     * asyncPollInterval, and the producer waits for the result up to asyncTimeout. Applies to the conversion and batch
     * operations, not to EXTRACT_METADATA and the chunking operations. The CamelDoclingUseAsyncMode header overrides it
     * per message.
     */
    public void setUseAsyncMode(boolean useAsyncMode) {
        this.useAsyncMode = useAsyncMode;
    }

    public long getAsyncPollInterval() {
        return asyncPollInterval;
    }

    /**
     * Interval in milliseconds between the status polls of an async docling-serve task, with useAsyncMode and
     * SUBMIT_ASYNC_CONVERSION. It must be greater than 0.
     */
    public void setAsyncPollInterval(long asyncPollInterval) {
        this.asyncPollInterval = asyncPollInterval;
    }

    public long getAsyncTimeout() {
        return asyncTimeout;
    }

    /**
     * Maximum time in milliseconds for an async docling-serve task to complete, with useAsyncMode and
     * SUBMIT_ASYNC_CONVERSION. A task that takes longer fails. It must be greater than 0.
     */
    public void setAsyncTimeout(long asyncTimeout) {
        this.asyncTimeout = asyncTimeout;
    }

    public int getBatchSize() {
        return batchSize;
    }

    /**
     * Number of documents to submit per sub-batch. Documents are partitioned into sub-batches of this size and each
     * sub-batch is processed before starting the next one. Within each sub-batch, up to batchParallelism threads are
     * used concurrently. This controls memory usage and back-pressure when processing large document sets.
     */
    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public long getBatchTimeout() {
        return batchTimeout;
    }

    /**
     * Maximum time in milliseconds for the whole batch, across all its sub-batches. When it is exceeded, the pending
     * documents are cancelled and the exchange fails. The CamelDoclingBatchTimeout header overrides it per message.
     */
    public void setBatchTimeout(long batchTimeout) {
        this.batchTimeout = batchTimeout;
    }

    public int getBatchParallelism() {
        return batchParallelism;
    }

    /**
     * Number of threads that convert the documents of a batch in parallel. The CamelDoclingBatchParallelism header
     * overrides it per message.
     */
    public void setBatchParallelism(int batchParallelism) {
        this.batchParallelism = batchParallelism;
    }

    public boolean isBatchFailOnFirstError() {
        return batchFailOnFirstError;
    }

    /**
     * Whether the batch stops at the first failed document: the documents not started yet are skipped and the exchange
     * fails. When false, all documents are converted and the failures are in the results. The
     * CamelDoclingBatchFailOnFirstError header overrides it per message.
     */
    public void setBatchFailOnFirstError(boolean batchFailOnFirstError) {
        this.batchFailOnFirstError = batchFailOnFirstError;
    }

    public boolean isSplitBatchResults() {
        return splitBatchResults;
    }

    /**
     * Whether the body of a batch operation is a List of BatchConversionResult, one per document, to use with the Split
     * EIP, instead of a single BatchProcessingResults. The CamelDoclingBatchSplitResults header overrides it per
     * message.
     */
    public void setSplitBatchResults(boolean splitBatchResults) {
        this.splitBatchResults = splitBatchResults;
    }

    public boolean isIncludeMetadataInHeaders() {
        return includeMetadataInHeaders;
    }

    /**
     * Whether EXTRACT_METADATA also sets the extracted fields as CamelDoclingMetadata headers.
     */
    public void setIncludeMetadataInHeaders(boolean includeMetadataInHeaders) {
        this.includeMetadataInHeaders = includeMetadataInHeaders;
    }

    public boolean isIncludeRawMetadata() {
        return includeRawMetadata;
    }

    /**
     * Whether EXTRACT_METADATA also returns the whole Docling document as a Map, in the rawMetadata of the
     * DocumentMetadata and, with includeMetadataInHeaders, in the CamelDoclingMetadataRaw header.
     */
    public void setIncludeRawMetadata(boolean includeRawMetadata) {
        this.includeRawMetadata = includeRawMetadata;
    }

    public Boolean getDoOcr() {
        return doOcr;
    }

    /**
     * The do_ocr value sent to docling-serve. When not set, false is sent if enableOCR is false, true if ocrLanguage is
     * set, and otherwise nothing, so the server default applies. Used by the docling-serve conversions only.
     */
    public void setDoOcr(Boolean doOcr) {
        this.doOcr = doOcr;
    }

    public Boolean getForceOcr() {
        return forceOcr;
    }

    /**
     * Whether docling-serve replaces the existing text of the documents with the text from OCR (force_ocr). When not
     * set, the server default applies. Used by the docling-serve conversions only.
     */
    public void setForceOcr(Boolean forceOcr) {
        this.forceOcr = forceOcr;
    }

    @Deprecated
    public String getOcrEngine() {
        return ocrEngine;
    }

    /**
     * The OCR engine of docling-serve (ocr_engine). When not set, the server default applies. Used by the docling-serve
     * conversions only.
     *
     * @deprecated docling-serve deprecates {@code ocr_engine} in favour of {@code ocr_preset}: use
     *             {@link #setOcrPreset(String)}
     */
    @Deprecated
    public void setOcrEngine(String ocrEngine) {
        this.ocrEngine = ocrEngine;
    }

    public String getOcrPreset() {
        return ocrPreset;
    }

    /**
     * The OCR preset of docling-serve (ocr_preset): an OCR engine such as auto, easyocr, rapidocr, tesserocr, tesseract
     * or ocrmac, or a custom OCR preset of the server (docling-serve 1.37.0 or later). Unlike the other presets, there
     * is no built-in default preset: docling-serve rejects default unless a custom OCR preset has that name. It
     * replaces ocrEngine, and wins over it when both are set. When not set, the server default applies. Used by the
     * docling-serve conversions only.
     */
    public void setOcrPreset(String ocrPreset) {
        this.ocrPreset = ocrPreset;
    }

    public String getPdfBackend() {
        return pdfBackend;
    }

    /**
     * The backend docling-serve uses to parse PDF files. When not set, the server default applies. Used by the
     * docling-serve conversions only.
     */
    public void setPdfBackend(String pdfBackend) {
        this.pdfBackend = pdfBackend;
    }

    public String getTableMode() {
        return tableMode;
    }

    /**
     * The mode of the TableFormer model that recognizes the table structure: ACCURATE or FAST. When not set, the server
     * default applies. Used by the docling-serve conversions only.
     */
    public void setTableMode(String tableMode) {
        this.tableMode = tableMode;
    }

    public Boolean getTableCellMatching() {
        return tableCellMatching;
    }

    /**
     * Whether docling-serve matches the predicted table cells back to the cells of the PDF. When false, the table
     * structure model defines the text cells. When not set, the server default applies. Used by the docling-serve
     * conversions only.
     */
    public void setTableCellMatching(Boolean tableCellMatching) {
        this.tableCellMatching = tableCellMatching;
    }

    public Boolean getDoTableStructure() {
        return doTableStructure;
    }

    /**
     * Whether docling-serve extracts the structure of the tables. When not set, the server default applies, except
     * EXTRACT_STRUCTURED_DATA and BATCH_EXTRACT_STRUCTURED_DATA, which send true. Used by the docling-serve conversions
     * only.
     */
    public void setDoTableStructure(Boolean doTableStructure) {
        this.doTableStructure = doTableStructure;
    }

    public String getTableStructurePreset() {
        return tableStructurePreset;
    }

    /**
     * The preset of the table structure model of docling-serve (table_structure_preset), such as
     * tableformer_v1_accurate, tableformer_v1_fast, tableformer_v2, or default for the default preset of the server.
     * The server must allow the preset. When set, docling-serve ignores tableMode and tableCellMatching. When not set,
     * the server default applies. Used by the docling-serve conversions only.
     */
    public void setTableStructurePreset(String tableStructurePreset) {
        this.tableStructurePreset = tableStructurePreset;
    }

    public String getLayoutPreset() {
        return layoutPreset;
    }

    /**
     * The preset of the layout model of docling-serve (layout_preset): default for the default preset of the server, or
     * another preset that the server allows. When not set, the server default applies. Used by the docling-serve
     * conversions only.
     */
    public void setLayoutPreset(String layoutPreset) {
        this.layoutPreset = layoutPreset;
    }

    public boolean isDoPdfHeadingHierarchy() {
        return doPdfHeadingHierarchy;
    }

    /**
     * Whether docling-serve infers the levels of the section headers of PDF and image documents from the bookmarks, the
     * numbering and the font style of the headings (do_pdf_heading_hierarchy), with the default settings of the server.
     * When false, every heading has level 1. Standard pipeline only. Used by the docling-serve conversions only.
     */
    public void setDoPdfHeadingHierarchy(boolean doPdfHeadingHierarchy) {
        this.doPdfHeadingHierarchy = doPdfHeadingHierarchy;
    }

    public String getPipeline() {
        return pipeline;
    }

    /**
     * The pipeline docling-serve uses to process the documents: STANDARD, VLM (vision-language model) or ASR (speech
     * recognition for audio). When not set, the server default applies. Used by the docling-serve conversions only.
     */
    public void setPipeline(String pipeline) {
        this.pipeline = pipeline;
    }

    public String getVlmPipelinePreset() {
        return vlmPipelinePreset;
    }

    /**
     * The preset of the VLM pipeline of docling-serve (vlm_pipeline_preset), sent as it is: default for the default
     * preset of the server (Granite-Docling v2 granite_docling_v2_500m since docling-serve 1.41.0), or the ID of a
     * preset such as granite_docling_v2_2b. The server must allow the preset. When not set, docling-serve runs the VLM
     * pipeline with the legacy Granite-Docling model, not with its default preset. Used by the docling-serve
     * conversions only.
     */
    public void setVlmPipelinePreset(String vlmPipelinePreset) {
        this.vlmPipelinePreset = vlmPipelinePreset;
    }

    public Boolean getDoCodeEnrichment() {
        return doCodeEnrichment;
    }

    /**
     * Whether docling-serve runs the code enrichment model on the code blocks. When not set, the server default
     * applies. Used by the docling-serve conversions only.
     */
    public void setDoCodeEnrichment(Boolean doCodeEnrichment) {
        this.doCodeEnrichment = doCodeEnrichment;
    }

    public Boolean getDoFormulaEnrichment() {
        return doFormulaEnrichment;
    }

    /**
     * Whether docling-serve recognizes the formulas and returns them as LaTeX. When not set, the server default
     * applies. Used by the docling-serve conversions only.
     */
    public void setDoFormulaEnrichment(Boolean doFormulaEnrichment) {
        this.doFormulaEnrichment = doFormulaEnrichment;
    }

    public String getCodeFormulaPreset() {
        return codeFormulaPreset;
    }

    /**
     * The preset of the model of docling-serve that recognizes code and formulas (code_formula_preset), with
     * doCodeEnrichment or doFormulaEnrichment: default for the default preset of the server, or another preset that the
     * server allows. When not set, the server default applies. Used by the docling-serve conversions only.
     */
    public void setCodeFormulaPreset(String codeFormulaPreset) {
        this.codeFormulaPreset = codeFormulaPreset;
    }

    public Boolean getDoPictureClassification() {
        return doPictureClassification;
    }

    /**
     * Whether docling-serve classifies the pictures of the documents. When not set, the server default applies. Used by
     * the docling-serve conversions only.
     */
    public void setDoPictureClassification(Boolean doPictureClassification) {
        this.doPictureClassification = doPictureClassification;
    }

    public String getPictureClassificationPreset() {
        return pictureClassificationPreset;
    }

    /**
     * The preset of the picture classification model of docling-serve (picture_classification_preset), with
     * doPictureClassification: default for the default preset of the server, or another preset that the server allows.
     * When not set, the server default applies. Used by the docling-serve conversions only.
     */
    public void setPictureClassificationPreset(String pictureClassificationPreset) {
        this.pictureClassificationPreset = pictureClassificationPreset;
    }

    public Boolean getDoPictureDescription() {
        return doPictureDescription;
    }

    /**
     * Whether docling-serve describes the pictures of the documents with a vision-language model. When not set, the
     * server default applies. Used by the docling-serve conversions only.
     */
    public void setDoPictureDescription(Boolean doPictureDescription) {
        this.doPictureDescription = doPictureDescription;
    }

    public String getPictureDescriptionPreset() {
        return pictureDescriptionPreset;
    }

    /**
     * The preset of the vision-language model that describes the pictures in docling-serve
     * (picture_description_preset), with doPictureDescription, such as smolvlm or granite_vision, or default for the
     * default preset of the server. The server must allow the preset. When not set, the server default applies. Used by
     * the docling-serve conversions only.
     */
    public void setPictureDescriptionPreset(String pictureDescriptionPreset) {
        this.pictureDescriptionPreset = pictureDescriptionPreset;
    }

    public Boolean getDoChartExtraction() {
        return doChartExtraction;
    }

    /**
     * Whether docling-serve extracts the data of the bar, pie and line charts with a vision-language model
     * (do_chart_extraction). When not set, the server default (false) applies. Used by the docling-serve conversions
     * only.
     */
    public void setDoChartExtraction(Boolean doChartExtraction) {
        this.doChartExtraction = doChartExtraction;
    }

    public String getChartExtractionPreset() {
        return chartExtractionPreset;
    }

    /**
     * The preset of the chart extraction model of docling-serve (chart_extraction_preset), with doChartExtraction, such
     * as granite_vision_v4, or default for the default preset of the server. The server must allow the preset. When not
     * set, the server default applies. Used by the docling-serve conversions only.
     */
    public void setChartExtractionPreset(String chartExtractionPreset) {
        this.chartExtractionPreset = chartExtractionPreset;
    }

    public Boolean getIncludeImages() {
        return includeImages;
    }

    /**
     * Whether docling-serve extracts the images of the documents. When not set, the server default applies. Used by the
     * docling-serve conversions only.
     */
    public void setIncludeImages(Boolean includeImages) {
        this.includeImages = includeImages;
    }

    public Boolean getIncludePageImages() {
        return includePageImages;
    }

    /**
     * Whether docling-serve generates an image of each whole page and includes it in the output (include_page_images),
     * independently of includeImages, which covers the pictures only. When not set, the server default (false) applies.
     * Used by the docling-serve conversions only.
     */
    public void setIncludePageImages(Boolean includePageImages) {
        this.includePageImages = includePageImages;
    }

    public String getImageExportMode() {
        return imageExportMode;
    }

    /**
     * How docling-serve puts the images in the Markdown, HTML or JSON output: EMBEDDED, PLACEHOLDER or REFERENCED. When
     * not set, the server default applies. Used by the docling-serve conversions only.
     */
    public void setImageExportMode(String imageExportMode) {
        this.imageExportMode = imageExportMode;
    }

    public Boolean getAbortOnError() {
        return abortOnError;
    }

    /**
     * Whether docling-serve aborts the conversion on the first error. When not set, the server default applies. Used by
     * the docling-serve conversions only.
     */
    public void setAbortOnError(Boolean abortOnError) {
        this.abortOnError = abortOnError;
    }

    public Long getDocumentTimeout() {
        return documentTimeout;
    }

    /**
     * Timeout in seconds for docling-serve to process each document. When not set, the server default applies. Used by
     * the docling-serve conversions only.
     */
    public void setDocumentTimeout(Long documentTimeout) {
        this.documentTimeout = documentTimeout;
    }

    public boolean isFailOnPartialSuccess() {
        return failOnPartialSuccess;
    }

    /**
     * Whether a document that docling-serve converted only in part (status partial_success), for example because the
     * documentTimeout ran out, fails like a document that it could not convert. When false, the content that was
     * converted is returned, and the CamelDoclingDocumentStatus and CamelDoclingDocumentErrors headers tell that it is
     * partial. docling-serve chunks only the documents that it converted completely, so the chunking operations return
     * no chunks for such a document. Used with docling-serve by the conversion, chunking and batch operations, by
     * CHECK_CONVERSION_STATUS and by the consumer.
     */
    public void setFailOnPartialSuccess(boolean failOnPartialSuccess) {
        this.failOnPartialSuccess = failOnPartialSuccess;
    }

    public Double getImagesScale() {
        return imagesScale;
    }

    /**
     * Scale factor of the images that docling-serve exports. When not set, the server default applies. Used by the
     * docling-serve conversions only.
     */
    public void setImagesScale(Double imagesScale) {
        this.imagesScale = imagesScale;
    }

    public String getMdPageBreakPlaceholder() {
        return mdPageBreakPlaceholder;
    }

    /**
     * Text that docling-serve puts between the pages of the Markdown output. Used by the docling-serve conversions
     * only.
     */
    public void setMdPageBreakPlaceholder(String mdPageBreakPlaceholder) {
        this.mdPageBreakPlaceholder = mdPageBreakPlaceholder;
    }

    public Boolean getMdCompactTables() {
        return mdCompactTables;
    }

    /**
     * Whether the tables of the Markdown output of docling-serve are compact, without padding in the columns
     * (md_compact_tables), which suits large tables and further processing. When not set, the server default (false)
     * applies. Used by the docling-serve conversions only.
     */
    public void setMdCompactTables(Boolean mdCompactTables) {
        this.mdCompactTables = mdCompactTables;
    }

    public String getPageRange() {
        return pageRange;
    }

    /**
     * The pages that docling-serve converts (page_range): FIRST-LAST, such as 2-5, or a single page. The first page is
     * 1. When not set, all the pages are converted. Used by the docling-serve conversions only.
     */
    public void setPageRange(String pageRange) {
        this.pageRange = pageRange;
    }

    public String getChunkingTokenizer() {
        return chunkingTokenizer;
    }

    /**
     * Hugging Face model whose tokenizer CHUNK_HYBRID uses to count tokens. When not set, the server uses
     * sentence-transformers/all-MiniLM-L6-v2. The CamelDoclingChunkingTokenizer header overrides it per message.
     */
    public void setChunkingTokenizer(String chunkingTokenizer) {
        this.chunkingTokenizer = chunkingTokenizer;
    }

    public Integer getChunkingMaxTokens() {
        return chunkingMaxTokens;
    }

    /**
     * Maximum number of tokens per chunk of CHUNK_HYBRID. When not set, the server takes it from the tokenizer. The
     * CamelDoclingChunkingMaxTokens header overrides it per message.
     */
    public void setChunkingMaxTokens(Integer chunkingMaxTokens) {
        this.chunkingMaxTokens = chunkingMaxTokens;
    }

    public Boolean getChunkingMergePeers() {
        return chunkingMergePeers;
    }

    /**
     * Whether CHUNK_HYBRID merges undersized successive chunks that have the same headings. When not set, nothing is
     * sent and the server default (true) applies. The CamelDoclingChunkingMergePeers header overrides it per message.
     */
    public void setChunkingMergePeers(Boolean chunkingMergePeers) {
        this.chunkingMergePeers = chunkingMergePeers;
    }

    public Boolean getChunkingIncludeRawText() {
        return chunkingIncludeRawText;
    }

    /**
     * Whether each chunk of the chunking operations also holds raw_text, the text without the context of its headings,
     * besides text.
     */
    public void setChunkingIncludeRawText(Boolean chunkingIncludeRawText) {
        this.chunkingIncludeRawText = chunkingIncludeRawText;
    }

    public Boolean getChunkingUseMarkdownTables() {
        return chunkingUseMarkdownTables;
    }

    /**
     * Whether the chunking operations serialize the tables in Markdown instead of as triplets.
     */
    public void setChunkingUseMarkdownTables(Boolean chunkingUseMarkdownTables) {
        this.chunkingUseMarkdownTables = chunkingUseMarkdownTables;
    }

    public long getAsyncTaskTtl() {
        return asyncTaskTtl;
    }

    /**
     * Time in milliseconds that a task of SUBMIT_ASYNC_CONVERSION is kept in memory. A task that is older is cancelled
     * and removed, and can no longer be checked or consumed. Only the value of the component configuration is used.
     */
    public void setAsyncTaskTtl(long asyncTaskTtl) {
        this.asyncTaskTtl = asyncTaskTtl;
    }

    public DoclingConfiguration copy() {
        try {
            return (DoclingConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

}
