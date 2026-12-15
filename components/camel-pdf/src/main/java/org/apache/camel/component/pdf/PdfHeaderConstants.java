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
package org.apache.camel.component.pdf;

import org.apache.camel.spi.Metadata;

public final class PdfHeaderConstants {
    /**
     * The PDFBox ProtectionPolicy to encrypt the PDF document of the create and append operations with, such as a
     * StandardProtectionPolicy (owner password, user password and AccessPermission). The create operation uses only a
     * StandardProtectionPolicy and ignores any other type; append also takes a PublicKeyProtectionPolicy (encryption
     * for the certificates of the recipients). Not used by the extractText and merge operations.
     */
    @Metadata(description = """
            The PDFBox ProtectionPolicy to encrypt the PDF document of the create and append operations with, such as a \
            StandardProtectionPolicy (owner password, user password and AccessPermission). The create operation uses \
            only a StandardProtectionPolicy and ignores any other type; append also takes a PublicKeyProtectionPolicy \
            (encryption for the certificates of the recipients). Not used by the extractText and merge operations.""",
              javaType = "org.apache.pdfbox.pdmodel.encryption.ProtectionPolicy")
    public static final String PROTECTION_POLICY_HEADER_NAME = "CamelPdfProtectionPolicy";
    /**
     * The PDF document that the append operation writes the text of the message body to, on new pages at the end.
     * Required for append, and not used by the other operations. A PDFBox PDDocument, or a byte[], InputStream, File,
     * Path or ByteArrayOutputStream with the PDF, which the type converter of this component loads without a password.
     * The operation closes the document after it saves the result. When the document is encrypted, the result is not
     * encrypted, unless the CamelPdfProtectionPolicy header is set.
     */
    @Metadata(description = """
            The PDF document that the append operation writes the text of the message body to, on new pages at the \
            end. Required for append, and not used by the other operations. A PDFBox PDDocument, or a byte[], \
            InputStream, File, Path or ByteArrayOutputStream with the PDF, which the type converter of this component \
            loads without a password. The operation closes the document after it saves the result. When the document \
            is encrypted, the result is not encrypted, unless the CamelPdfProtectionPolicy header is set.""",
              javaType = "org.apache.pdfbox.pdmodel.PDDocument")
    public static final String PDF_DOCUMENT_HEADER_NAME = "CamelPdfDocument";
    /**
     * Not used: a PDFBox DecryptionMaterial (such as a StandardDecryptionMaterial with the password) that was meant to
     * decrypt the PDF document. The component never reads this header.
     */
    @Metadata(description = """
            Not used: a PDFBox DecryptionMaterial (such as a StandardDecryptionMaterial with the password) that was \
            meant to decrypt the PDF document. The component never reads this header.""",
              javaType = "org.apache.pdfbox.pdmodel.encryption.DecryptionMaterial",
              deprecationNote = "No longer read by the component since Camel 2.21: PDFBox decrypts a document when it"
                                + " loads it, with the password given to Loader.loadPDF(bytes, password) in PDFBox 3."
                                + " The byte[] converter loads without a password."
                                + " Decrypt in a Processor before the PDF endpoint instead.")
    @Deprecated
    public static final String DECRYPTION_MATERIAL_HEADER_NAME = "CamelPdfDecryptionMaterial";

    /**
     * The PDF files that the merge operation merges into one document, in the order of the list: a java.util.List of at
     * least two elements, each a java.io.File or a java.nio.file.Path. Required for merge, and not used by the other
     * operations.
     */
    @Metadata(description = """
            The PDF files that the merge operation merges into one document, in the order of the list: a java.util.List \
            of at least two elements, each a java.io.File or a java.nio.file.Path. Required for merge, and not used by \
            the other operations.""",
              javaType = "java.util.List<java.lang.Object>")
    public static final String FILES_TO_MERGE_HEADER_NAME = "CamelPdfFilesToMerge";

    private PdfHeaderConstants() {
    }

}
