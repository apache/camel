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
package org.apache.camel.component.undertow;

import java.util.List;
import java.util.Map;

import jakarta.activation.DataHandler;

import org.apache.camel.Exchange;
import org.apache.camel.attachment.AttachmentMessage;
import org.apache.camel.builder.RouteBuilder;
import org.apache.hc.client5.http.entity.mime.MultipartEntityBuilder;
import org.apache.hc.core5.http.ContentType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A form can send several files under one field name, as with an input of type file that has the multiple attribute.
 */
class MultiPartFormSameFieldNameTest extends BaseUndertowTest {

    @Test
    void testAllFilesAreBound() {
        assertEquals("size=3 files=a.txt:A files[1]=b.txt:B files[2]=c.txt:C body=[a.txt, b.txt, c.txt]",
                upload(file(file(file(form(), "a.txt", "A"), "b.txt", "B"), "c.txt", "C")));
    }

    @Test
    void testOneFileIsBoundAsBefore() {
        assertEquals("size=1 files=a.txt:A body=a.txt", upload(file(form(), "a.txt", "A")));
    }

    @Test
    void testEmptyFileIsBound() {
        assertEquals("size=2 files=a.txt:A files[1]=empty.txt: body=[a.txt, empty.txt]",
                upload(file(file(form(), "a.txt", "A"), "empty.txt", "")));
    }

    @Test
    void testFileWithoutFileNameHasTheFieldNameAsName() {
        assertEquals("size=1 files=files: body=files", upload(file(form().addTextBody("comment", "Hi"), "", "")));
    }

    @Test
    void testFormWithoutFilesHasNoAttachmentsSize() {
        assertEquals("size=null body=null", upload(form().addTextBody("comment", "Hi")));
    }

    private static MultipartEntityBuilder form() {
        return MultipartEntityBuilder.create();
    }

    private static MultipartEntityBuilder file(MultipartEntityBuilder form, String fileName, String content) {
        return form.addBinaryBody("files", content.getBytes(), ContentType.APPLICATION_OCTET_STREAM, fileName);
    }

    private String upload(MultipartEntityBuilder form) {
        return template.requestBody("http://localhost:" + getPort() + "/upload", form.build(), String.class);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("undertow:http://localhost:{{port}}/upload")
                        .process(MultiPartFormSameFieldNameTest::replyWithAttachments);
            }
        };
    }

    private static void replyWithAttachments(Exchange exchange) throws Exception {
        StringBuilder reply = new StringBuilder("size=" + exchange.getMessage().getHeader(UndertowConstants.ATTACHMENTS_SIZE));
        AttachmentMessage message = exchange.getMessage(AttachmentMessage.class);
        for (Map.Entry<String, DataHandler> entry : message.getAttachments().entrySet()) {
            DataHandler data = entry.getValue();
            String content = exchange.getContext().getTypeConverter().mandatoryConvertTo(String.class, data.getInputStream());
            reply.append(' ').append(entry.getKey()).append('=').append(data.getName()).append(':').append(content);
        }
        Object files = message.getBody(Map.class).get("files");
        Object names = files instanceof List<?> list
                ? list.stream().map(f -> ((DataHandler) f).getName()).toList()
                : files == null ? null : ((DataHandler) files).getName();
        exchange.getMessage().setBody(reply.append(" body=").append(names).toString());
    }
}
