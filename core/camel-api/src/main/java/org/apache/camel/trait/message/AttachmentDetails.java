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
package org.apache.camel.trait.message;

import java.util.Collection;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * The metadata of an attachment stored on a message with {@link MessageTrait#ATTACHMENTS} (such as a file of an email,
 * or a part of a multipart/form-data HTTP request), which the tracer and the debugger can show without depending on
 * camel-attachments. Only the metadata, never the data of the attachment.
 * <p/>
 * The methods must not read the data of the attachment, nor open its data source (such as a URL), and must not include
 * secrets (such as the query of a URL) in the values they return.
 *
 * @since 4.25
 */
public interface AttachmentDetails {

    /**
     * The content type, such as text/plain.
     */
    @Nullable
    String getContentType();

    /**
     * The name of the file, when the attachment is a file.
     */
    @Nullable
    String getFileName();

    /**
     * The names of the headers of the attachment.
     */
    Collection<String> getHeaderNames();

    /**
     * The values of the header of the attachment.
     */
    @Nullable
    List<String> getHeaderAsList(String name);
}
