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

import org.apache.camel.spi.Metadata;

public final class DoclingHeaders {

    /**
     * The operation to perform, overriding the operation option
     */
    @Metadata(description = "The operation to perform, overriding the operation option",
              javaType = "org.apache.camel.component.docling.DoclingOperations")
    public static final String OPERATION = "CamelDoclingOperation";

    /**
     * The output format of SUBMIT_ASYNC_CONVERSION, overriding the outputFormat option
     */
    @Metadata(description = "The output format of SUBMIT_ASYNC_CONVERSION, overriding the outputFormat option",
              javaType = "String")
    public static final String OUTPUT_FORMAT = "CamelDoclingOutputFormat";

    /**
     * The input file path of the document. When it is set, the message body is not read
     */
    @Metadata(description = "The input file path of the document. When it is set, the message body is not read",
              javaType = "String")
    public static final String INPUT_FILE_PATH = "CamelDoclingInputFilePath";

    /**
     * The output directory for saving the CLI result. The docling CLI writes the converted file into this directory;
     * with contentInBody=true the producer reads and deletes it, with contentInBody=false the body is the path of the
     * file inside this directory
     */
    @Metadata(description = "The output directory for saving the CLI result. The docling CLI writes the converted file"
                            + " into this directory; with contentInBody=true the producer reads and deletes it, with"
                            + " contentInBody=false the body is the path of the file inside this directory",
              javaType = "String")
    public static final String OUTPUT_FILE_PATH = "CamelDoclingOutputFilePath";

    /**
     * Not used by the component
     */
    @Deprecated
    @Metadata(description = "Not used by the component", javaType = "Map<String, Object>",
              deprecationNote = "Not used: configure the conversion on the endpoint, or per message with the"
                                + " CamelDoclingEnableOCR and CamelDoclingOCRLanguage headers")
    public static final String PROCESSING_OPTIONS = "CamelDoclingProcessingOptions";

    /**
     * Whether to run OCR on this message, overriding the enableOCR option
     */
    @Metadata(description = "Whether to run OCR on this message, overriding the enableOCR option", javaType = "Boolean")
    public static final String ENABLE_OCR = "CamelDoclingEnableOCR";

    /**
     * The OCR language of this message, overriding the ocrLanguage option. With docling-serve, it also turns OCR on
     * unless OCR is turned off
     */
    @Metadata(description = "The OCR language of this message, overriding the ocrLanguage option. With docling-serve, it"
                            + " also turns OCR on unless OCR is turned off",
              javaType = "String")
    public static final String OCR_LANGUAGE = "CamelDoclingOCRLanguage";

    /**
     * Custom command line arguments to pass to the docling CLI. Not used with docling-serve
     */
    @Metadata(description = "Custom command line arguments to pass to the docling CLI. Not used with docling-serve",
              javaType = "List<String>")
    public static final String CUSTOM_ARGUMENTS = "CamelDoclingCustomArguments";

    /**
     * Whether to use the async API of docling-serve for this message, overriding the useAsyncMode option
     */
    @Metadata(description = "Whether to use the async API of docling-serve for this message, overriding the useAsyncMode"
                            + " option",
              javaType = "Boolean")
    public static final String USE_ASYNC_MODE = "CamelDoclingUseAsyncMode";

    /**
     * Not used by the component: the asyncPollInterval option applies
     */
    @Deprecated
    @Metadata(description = "Not used by the component: the asyncPollInterval option applies", javaType = "Long",
              deprecationNote = "Not used: the asyncPollInterval option applies to every message, as the docling-serve"
                                + " client is created with it when the producer starts")
    public static final String ASYNC_POLL_INTERVAL = "CamelDoclingAsyncPollInterval";

    /**
     * Not used by the component: the asyncTimeout option applies
     */
    @Deprecated
    @Metadata(description = "Not used by the component: the asyncTimeout option applies", javaType = "Long",
              deprecationNote = "Not used: the asyncTimeout option applies to every message, as the docling-serve"
                                + " client is created with it when the producer starts")
    public static final String ASYNC_TIMEOUT = "CamelDoclingAsyncTimeout";

    /**
     * The id of an async conversion task. SUBMIT_ASYNC_CONVERSION and the consumer set it, and CHECK_CONVERSION_STATUS
     * reads it, or the message body when it is not set
     */
    @Metadata(description = "The id of an async conversion task. SUBMIT_ASYNC_CONVERSION and the consumer set it, and"
                            + " CHECK_CONVERSION_STATUS reads it, or the message body when it is not set",
              javaType = "String")
    public static final String TASK_ID = "CamelDoclingTaskId";

    /**
     * The number of documents per sub-batch of this message, overriding the batchSize option
     */
    @Metadata(description = "The number of documents per sub-batch of this message, overriding the batchSize option",
              javaType = "Integer")
    public static final String BATCH_SIZE = "CamelDoclingBatchSize";

    /**
     * The number of threads of the batch of this message, overriding the batchParallelism option
     */
    @Metadata(description = "The number of threads of the batch of this message, overriding the batchParallelism option",
              javaType = "Integer")
    public static final String BATCH_PARALLELISM = "CamelDoclingBatchParallelism";

    /**
     * Whether the batch of this message stops at the first failed document, overriding the batchFailOnFirstError option
     */
    @Metadata(description = "Whether the batch of this message stops at the first failed document, overriding the"
                            + " batchFailOnFirstError option",
              javaType = "Boolean")
    public static final String BATCH_FAIL_ON_FIRST_ERROR = "CamelDoclingBatchFailOnFirstError";

    /**
     * The timeout in milliseconds of the batch of this message, overriding the batchTimeout option
     */
    @Metadata(description = "The timeout in milliseconds of the batch of this message, overriding the batchTimeout option",
              javaType = "Long")
    public static final String BATCH_TIMEOUT = "CamelDoclingBatchTimeout";

    /**
     * Total number of documents in the batch
     */
    @Metadata(description = "Total number of documents in the batch", javaType = "Integer")
    public static final String BATCH_TOTAL_DOCUMENTS = "CamelDoclingBatchTotalDocuments";

    /**
     * Number of successfully processed documents in the batch
     */
    @Metadata(description = "Number of successfully processed documents in the batch", javaType = "Integer")
    public static final String BATCH_SUCCESS_COUNT = "CamelDoclingBatchSuccessCount";

    /**
     * Number of failed documents in the batch
     */
    @Metadata(description = "Number of failed documents in the batch", javaType = "Integer")
    public static final String BATCH_FAILURE_COUNT = "CamelDoclingBatchFailureCount";

    /**
     * Total processing time for the batch in milliseconds
     */
    @Metadata(description = "Total processing time for the batch in milliseconds", javaType = "Long")
    public static final String BATCH_PROCESSING_TIME = "CamelDoclingBatchProcessingTime";

    /**
     * Whether the body of the batch of this message is a List of BatchConversionResult, overriding the
     * splitBatchResults option
     */
    @Metadata(description = "Whether the body of the batch of this message is a List of BatchConversionResult, overriding"
                            + " the splitBatchResults option",
              javaType = "Boolean")
    public static final String BATCH_SPLIT_RESULTS = "CamelDoclingBatchSplitResults";

    /**
     * Number of pages in the document
     */
    @Metadata(description = "Number of pages in the document", javaType = "Integer")
    public static final String METADATA_PAGE_COUNT = "CamelDoclingMetadataPageCount";

    /**
     * The title of the document: its first text labelled as a title
     */
    @Metadata(description = "The title of the document: its first text labelled as a title", javaType = "String")
    public static final String METADATA_TITLE = "CamelDoclingMetadataTitle";

    /**
     * Not set by the component
     */
    @Deprecated
    @Metadata(description = "Not set by the component", javaType = "String",
              deprecationNote = "Not set: docling does not tell the language of a document")
    public static final String METADATA_LANGUAGE = "CamelDoclingMetadataLanguage";

    /**
     * The type of the document in upper case, such as PDF or DOCX: the extension of its file name, or else the subtype
     * of its MIME type
     */
    @Metadata(description = "The type of the document in upper case, such as PDF or DOCX: the extension of its file name,"
                            + " or else the subtype of its MIME type",
              javaType = "String")
    public static final String METADATA_DOCUMENT_TYPE = "CamelDoclingMetadataDocumentType";

    /**
     * The MIME type of the document
     */
    @Metadata(description = "The MIME type of the document", javaType = "String")
    public static final String METADATA_FORMAT = "CamelDoclingMetadataFormat";

    /**
     * The size in bytes of the input file, when it is a local file
     */
    @Metadata(description = "The size in bytes of the input file, when it is a local file", javaType = "Long")
    public static final String METADATA_FILE_SIZE = "CamelDoclingMetadataFileSize";

    /**
     * The name of the input file, when it is a local file
     */
    @Metadata(description = "The name of the input file, when it is a local file", javaType = "String")
    public static final String METADATA_FILE_NAME = "CamelDoclingMetadataFileName";

    /**
     * The whole Docling document as a Map, with the includeRawMetadata option
     */
    @Metadata(description = "The whole Docling document as a Map, with the includeRawMetadata option",
              javaType = "Map<String, Object>")
    public static final String METADATA_RAW = "CamelDoclingMetadataRaw";

    /**
     * The tokenizer model of CHUNK_HYBRID for this message, overriding the chunkingTokenizer option
     */
    @Metadata(description = "The tokenizer model of CHUNK_HYBRID for this message, overriding the chunkingTokenizer option",
              javaType = "String")
    public static final String CHUNKING_TOKENIZER = "CamelDoclingChunkingTokenizer";

    /**
     * The maximum number of tokens per chunk of CHUNK_HYBRID for this message, overriding the chunkingMaxTokens option
     */
    @Metadata(description = "The maximum number of tokens per chunk of CHUNK_HYBRID for this message, overriding the"
                            + " chunkingMaxTokens option",
              javaType = "Integer")
    public static final String CHUNKING_MAX_TOKENS = "CamelDoclingChunkingMaxTokens";

    /**
     * Whether CHUNK_HYBRID merges undersized peer chunks for this message, overriding the chunkingMergePeers option
     */
    @Metadata(description = "Whether CHUNK_HYBRID merges undersized peer chunks for this message, overriding the"
                            + " chunkingMergePeers option",
              javaType = "Boolean")
    public static final String CHUNKING_MERGE_PEERS = "CamelDoclingChunkingMergePeers";

    /**
     * Status of the async conversion task checked by CHECK_CONVERSION_STATUS: PENDING, IN_PROGRESS, COMPLETED, FAILED
     * or UNKNOWN
     */
    @Metadata(description = "Status of the async conversion task checked by CHECK_CONVERSION_STATUS: PENDING,"
                            + " IN_PROGRESS, COMPLETED, FAILED or UNKNOWN",
              javaType = "String")
    public static final String TASK_STATUS = "CamelDoclingTaskStatus";

    /**
     * Progress of the async conversion task, when the server reports one
     */
    @Metadata(description = "Progress of the async conversion task, when the server reports one", javaType = "Integer")
    public static final String TASK_PROGRESS = "CamelDoclingTaskProgress";

    /**
     * The converted document of a completed async conversion task
     */
    @Metadata(description = "The converted document of a completed async conversion task", javaType = "String")
    public static final String TASK_RESULT = "CamelDoclingResult";

    /**
     * The error message of a failed async conversion task
     */
    @Metadata(description = "The error message of a failed async conversion task", javaType = "String")
    public static final String TASK_ERROR_MESSAGE = "CamelDoclingErrorMessage";

    /**
     * The status that docling-serve reports for the document, when it is not success: partial_success when it converted
     * only part of it, for example when the documentTimeout ran out. Set by the operations that convert or chunk a
     * document with docling-serve, by CHECK_CONVERSION_STATUS for a completed task, and by the consumer. A document
     * whose status is failure or skipped fails the exchange instead. The batch operations give the status of each
     * document in its BatchConversionResult
     */
    @Metadata(description = "The status that docling-serve reports for the document, when it is not success:"
                            + " partial_success when it converted only part of it, for example when the documentTimeout"
                            + " ran out. Set by the operations that convert or chunk a document with docling-serve, by"
                            + " CHECK_CONVERSION_STATUS for a completed task, and by the consumer. A document whose status"
                            + " is failure or skipped fails the exchange instead. The batch operations give the status of"
                            + " each document in its BatchConversionResult",
              javaType = "String")
    public static final String DOCUMENT_STATUS = "CamelDoclingDocumentStatus";

    /**
     * The errors that docling-serve reports for the document, such as the reason why it converted only part of it. Set
     * when the server reports errors
     */
    @Metadata(description = "The errors that docling-serve reports for the document, such as the reason why it converted"
                            + " only part of it. Set when the server reports errors",
              javaType = "List<String>")
    public static final String DOCUMENT_ERRORS = "CamelDoclingDocumentErrors";

    /**
     * The metadata of the chunks, set by the docling:chunk-texts transformer: one JSON object per text of the body, in
     * the same order, with the filename (a string), chunk_index (a number), page_numbers and headings (JSON arrays
     * written as strings) of the chunk, without the absent ones. Every docling operation removes it
     */
    @Metadata(description = "The metadata of the chunks, set by the docling:chunk-texts transformer: one JSON object per"
                            + " text of the body, in the same order, with the filename (a string), chunk_index (a"
                            + " number), page_numbers and headings (JSON arrays written as strings) of the chunk, without"
                            + " the absent ones. Every docling operation removes it",
              javaType = "List<String>")
    public static final String CHUNK_METADATAS = "CamelDoclingChunkMetadatas";

    private DoclingHeaders() {
    }

}
