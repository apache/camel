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
import java.util.List;

/**
 * docling-serve answered, but reported that it could not convert the document: its status is {@code failure} or
 * {@code skipped}, or {@code partial_success} with the {@code failOnPartialSuccess} option.
 * <p>
 * docling-serve answers such a conversion with HTTP 200, so the status and the errors that it reports for the document
 * are the only reason given. With this exception, a route can handle such a document apart from the failures to reach
 * the server.
 */
public class DoclingConversionException extends IOException {

    private static final long serialVersionUID = 1L;

    private final String documentStatus;
    private final List<String> documentErrors;

    public DoclingConversionException(String message, String documentStatus, List<String> documentErrors) {
        super(message);
        this.documentStatus = documentStatus;
        this.documentErrors = documentErrors != null ? List.copyOf(documentErrors) : List.of();
    }

    /**
     * The status that docling-serve reports for the document, such as {@code failure}, {@code skipped} or
     * {@code partial_success}.
     */
    public String getDocumentStatus() {
        return documentStatus;
    }

    /**
     * The errors that docling-serve reports for the document, empty when it reports none.
     */
    public List<String> getDocumentErrors() {
        return documentErrors;
    }
}
