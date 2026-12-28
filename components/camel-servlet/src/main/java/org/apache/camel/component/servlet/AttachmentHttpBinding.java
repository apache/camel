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
package org.apache.camel.component.servlet;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Collection;
import java.util.function.Predicate;

import jakarta.activation.DataSource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Part;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.attachment.Attachment;
import org.apache.camel.attachment.AttachmentHelper;
import org.apache.camel.attachment.AttachmentMessage;
import org.apache.camel.attachment.DefaultAttachment;
import org.apache.camel.attachment.DefaultAttachmentMessage;
import org.apache.camel.http.common.DefaultHttpBinding;
import org.apache.camel.http.common.HttpHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * To handle attachments with Servlet.
 * <p/>
 * This implementation is needed to deal with attachments when using Servlet.
 */
public final class AttachmentHttpBinding extends DefaultHttpBinding {

    private static final Logger LOG = LoggerFactory.getLogger(AttachmentHttpBinding.class);
    private static final String MULTIPART_FORM_DATA = "multipart/form-data";

    AttachmentHttpBinding() {
    }

    @Override
    protected void populateAttachments(HttpServletRequest request, Message message) {
        populateMultipartAttachments(request, message, this::isFileNameAccepted, getFileNameExtWhitelist());
    }

    /**
     * Binds the parts of a multipart/form-data request as attachments on the message. Also used by
     * {@link ServletRestHttpBinding} when attachmentMultipartBinding is enabled.
     */
    static void populateMultipartAttachments(
            HttpServletRequest request, Message message, Predicate<String> fileNameAccepted, String fileNameExtWhitelist) {
        // the servlet container throws from getParts() when the request is not multipart/form-data, so a plain
        // request (GET, or a POST of text, JSON and so on) has no parts to read and must not fail
        if (!isMultipartFormData(request)) {
            return;
        }
        try {
            AttachmentMessage am = new DefaultAttachmentMessage(message);
            int size = 0;
            Collection<Part> parts = request.getParts();
            for (Part part : parts) {
                // the whitelist accepts file name extensions, so it must be checked against the submitted file
                // name and not against Part.getName(), which is the multipart field name
                String fileName = part.getSubmittedFileName();
                // is the file name accepted
                boolean accepted = fileNameAccepted.test(fileName);

                if (accepted) {
                    DataSource ds = new PartDataSource(part);
                    Attachment attachment = new DefaultAttachment(ds);
                    for (String headerName : part.getHeaderNames()) {
                        for (String headerValue : part.getHeaders(headerName)) {
                            attachment.addHeader(headerName, headerValue);
                        }
                    }
                    // several parts can have the same field name, such as the files of <input type="file" multiple>
                    am.addAttachmentObject(AttachmentHelper.uniqueAttachmentName(am, part.getName()), attachment);
                    size++;
                } else {
                    LOG.debug(
                            "Cannot add file as attachment: {} because the file is not accepted according to fileNameExtWhitelist: {}",
                            HttpHelper.sanitizeLog(fileName), fileNameExtWhitelist);
                }
            }
            message.setHeader(Exchange.ATTACHMENTS_SIZE, size);
        } catch (Exception e) {
            throw new RuntimeCamelException("Cannot populate attachments", e);
        }
    }

    private static boolean isMultipartFormData(HttpServletRequest request) {
        String contentType = request.getContentType();
        return contentType != null && contentType.regionMatches(true, 0, MULTIPART_FORM_DATA, 0, MULTIPART_FORM_DATA.length());
    }

    public static final class PartDataSource implements DataSource {
        private final Part part;

        PartDataSource(Part part) {
            this.part = part;
        }

        public String getSubmittedFileName() {
            return part.getSubmittedFileName();
        }

        @Override
        public OutputStream getOutputStream() throws IOException {
            return null;
        }

        @Override
        public String getName() {
            // a form field that is not a file has no file name, and a file input with no file chosen an empty one
            String fileName = part.getSubmittedFileName();
            return fileName != null && !fileName.isEmpty() ? fileName : part.getName();
        }

        @Override
        public InputStream getInputStream() throws IOException {
            return part.getInputStream();
        }

        @Override
        public String getContentType() {
            return part.getContentType();
        }
    }
}
