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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import ai.docling.serve.api.chunk.response.ChunkDocumentResponse;
import ai.docling.serve.api.chunk.response.Document;
import ai.docling.serve.api.convert.response.ConvertDocumentResponse;
import ai.docling.serve.api.convert.response.ErrorItem;
import ai.docling.serve.api.convert.response.InBodyConvertDocumentResponse;
import org.apache.camel.Message;
import org.apache.camel.util.ObjectHelper;

/**
 * The status and the errors that docling-serve reports for a document.
 * <p>
 * docling-serve answers HTTP 200 also when it could not convert the document. The response then carries the status
 * {@code failure} (or {@code skipped}) and the errors, and no content, so reading only the content gives an empty body.
 * A document converted only in part, for example because the {@code document_timeout} ran out, has the status
 * {@code partial_success} and the content of the pages that were converted. The chunking endpoints return the status
 * and the errors of the document next to the chunks, and chunk only the documents converted successfully.
 */
final class DoclingDocumentStatus {

    static final String SUCCESS = "success";
    static final String PARTIAL_SUCCESS = "partial_success";
    static final String FAILURE = "failure";
    static final String SKIPPED = "skipped";

    private static final DoclingDocumentStatus NONE = new DoclingDocumentStatus(null, null, List.of());

    private final String filename;
    private final String status;
    private final List<String> errors;

    private DoclingDocumentStatus(String filename, String status, List<String> errors) {
        this.filename = filename;
        this.status = status;
        this.errors = errors;
    }

    /**
     * The status of the document of a conversion response. A response that does not carry the document in its body,
     * such as a zip archive, has no status.
     */
    static DoclingDocumentStatus of(ConvertDocumentResponse response) {
        if (response instanceof InBodyConvertDocumentResponse inBody) {
            String filename = inBody.getDocument() != null ? inBody.getDocument().getFilename() : null;
            return new DoclingDocumentStatus(filename, inBody.getStatus(), render(inBody.getErrors()));
        }
        return NONE;
    }

    /**
     * The status of the document of a chunking response. The component sends one document per request; should the
     * response carry more, the status of the worst one is kept, with the errors of all of them.
     */
    static DoclingDocumentStatus of(ChunkDocumentResponse response) {
        if (response == null || response.getDocuments() == null || response.getDocuments().isEmpty()) {
            return NONE;
        }
        Document worst = null;
        List<String> errors = new ArrayList<>();
        for (Document document : response.getDocuments()) {
            if (document == null) {
                continue;
            }
            if (worst == null || severity(document.getStatus()) > severity(worst.getStatus())) {
                worst = document;
            }
            errors.addAll(render(document.getErrors()));
        }
        if (worst == null) {
            return NONE;
        }
        String filename = worst.getContent() != null ? worst.getContent().getFilename() : null;
        return new DoclingDocumentStatus(filename, worst.getStatus(), List.copyOf(errors));
    }

    String getStatus() {
        return status;
    }

    List<String> getErrors() {
        return errors;
    }

    boolean isFailure() {
        return FAILURE.equalsIgnoreCase(status) || SKIPPED.equalsIgnoreCase(status);
    }

    boolean isPartialSuccess() {
        return PARTIAL_SUCCESS.equalsIgnoreCase(status);
    }

    /**
     * Fails when docling-serve could not convert the document, or converted only part of it and
     * {@code failOnPartialSuccess} is enabled.
     *
     * @return this status, when the content of the document can be used
     */
    DoclingDocumentStatus verify(boolean failOnPartialSuccess) throws DoclingConversionException {
        if (isFailure()) {
            throw new DoclingConversionException(
                    "docling-serve could not convert the document" + filenameText() + " (status " + status + ")"
                                                 + errorsText(),
                    status, errors);
        }
        if (failOnPartialSuccess && isPartialSuccess()) {
            throw new DoclingConversionException(
                    "docling-serve converted only part of the document" + filenameText() + " (status " + status
                                                 + "), and failOnPartialSuccess is enabled" + errorsText(),
                    status, errors);
        }
        return this;
    }

    /**
     * Sets the document status and errors headers when there is something to tell: a status other than success, such as
     * partial_success, or errors. A document converted successfully, or a response with no status, gets none, and those
     * that an earlier docling step of the route left are removed.
     */
    void applyTo(Message message) {
        boolean success = status == null || SUCCESS.equalsIgnoreCase(status);
        if (!success) {
            message.setHeader(DoclingHeaders.DOCUMENT_STATUS, status);
        } else {
            message.removeHeader(DoclingHeaders.DOCUMENT_STATUS);
        }
        if (!errors.isEmpty()) {
            message.setHeader(DoclingHeaders.DOCUMENT_ERRORS, errors);
        } else {
            message.removeHeader(DoclingHeaders.DOCUMENT_ERRORS);
        }
    }

    private String filenameText() {
        return ObjectHelper.isNotEmpty(filename) ? " " + filename : "";
    }

    private String errorsText() {
        return errors.isEmpty() ? ", and reported no error" : ": " + String.join("; ", errors);
    }

    private static int severity(String status) {
        if (status == null) {
            return 0;
        }
        return switch (status.toLowerCase(Locale.ROOT)) {
            case FAILURE, SKIPPED -> 3;
            case PARTIAL_SUCCESS -> 2;
            default -> 1;
        };
    }

    /**
     * Renders the errors as docling-serve does in its own messages: the module that failed, when there is one, and the
     * error message.
     */
    private static List<String> render(List<ErrorItem> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<String> rendered = new ArrayList<>(items.size());
        for (ErrorItem item : items) {
            if (item == null) {
                continue;
            }
            String message = item.getErrorMessage() != null ? item.getErrorMessage() : "unknown error";
            rendered.add(ObjectHelper.isNotEmpty(item.getModuleName()) ? item.getModuleName() + ": " + message : message);
        }
        return List.copyOf(rendered);
    }
}
