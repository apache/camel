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

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import jakarta.activation.DataHandler;
import jakarta.servlet.MultipartConfigElement;

import io.undertow.servlet.api.DeploymentInfo;
import org.apache.camel.Exchange;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.attachment.AttachmentMessage;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A form can send several files under one field name, as with an input of type file that has the multiple attribute.
 */
public class MultipartUploadSameFieldNameTest extends ServletCamelRouterTestSupport {

    @Override
    protected DeploymentInfo getDeploymentInfo() {
        DeploymentInfo deploymentInfo = super.getDeploymentInfo();
        deploymentInfo.setDefaultMultipartConfig(new MultipartConfigElement(System.getProperty("java.io.tmpdir")));
        return deploymentInfo;
    }

    @Test
    void testAllFilesAreBound() throws Exception {
        assertEquals("size=3 files=a.txt:A files[1]=b.txt:B files[2]=c.txt:C",
                upload("upload", file("files", "a.txt", "A"), file("files", "b.txt", "B"), file("files", "c.txt", "C")));
    }

    @Test
    void testFilesWithTheSameFileNameAreBound() throws Exception {
        assertEquals("size=2 files=a.txt:A files[1]=a.txt:B",
                upload("upload", file("files", "a.txt", "A"), file("files", "a.txt", "B")));
    }

    @Test
    void testFormFieldHasTheFieldNameAsName() throws Exception {
        assertEquals("size=2 comment=comment:Hi file=a.txt:A",
                upload("upload", field("comment", "Hi"), file("file", "a.txt", "A")));
    }

    @Test
    void testFileInputWithNoFileChosenHasTheFieldNameAsName() throws Exception {
        assertEquals("size=1 file=file:", upload("upload", file("file", "", "")));
    }

    @Test
    void testFieldNameThatLooksLikeAnIndexIsNotReplaced() throws Exception {
        // Undertow returns the parts grouped by field name
        assertEquals("size=3 files=a.txt:A files[1]=c.txt:C files[1][1]=b.txt:B",
                upload("upload", file("files", "a.txt", "A"), file("files[1]", "b.txt", "B"), file("files", "c.txt", "C")));
    }

    @Test
    void testRejectedFileIsNotCounted() throws Exception {
        assertEquals("size=2 files=a.txt:A files[1]=c.txt:C",
                upload("whitelist", file("files", "a.txt", "A"), file("files", "b.exe", "B"), file("files", "c.txt", "C")));
    }

    private static String file(String field, String fileName, String content) {
        return "Content-Disposition: form-data; name=\"" + field + "\"; filename=\"" + fileName
               + "\"\r\nContent-Type: text/plain\r\n\r\n" + content;
    }

    private static String field(String field, String content) {
        return "Content-Disposition: form-data; name=\"" + field + "\"\r\n\r\n" + content;
    }

    private String upload(String path, String... parts) throws Exception {
        String body = "--Boundary\r\n" + String.join("\r\n--Boundary\r\n", parts) + "\r\n--Boundary--\r\n";
        HttpRequest request = HttpRequest.newBuilder(URI.create(contextUrl + "/services/" + path))
                .header("Content-Type", "multipart/form-data; boundary=Boundary")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        return response.body();
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("servlet:upload?attachmentMultipartBinding=true")
                        .process(MultipartUploadSameFieldNameTest::replyWithAttachments);
                from("servlet:whitelist?attachmentMultipartBinding=true&fileNameExtWhitelist=txt")
                        .process(MultipartUploadSameFieldNameTest::replyWithAttachments);
            }
        };
    }

    private static void replyWithAttachments(Exchange exchange) throws Exception {
        StringBuilder reply = new StringBuilder("size=" + exchange.getMessage().getHeader(ServletConstants.ATTACHMENTS_SIZE));
        AttachmentMessage message = exchange.getMessage(AttachmentMessage.class);
        for (Map.Entry<String, DataHandler> entry : message.getAttachments().entrySet()) {
            DataHandler data = entry.getValue();
            String content = exchange.getContext().getTypeConverter().mandatoryConvertTo(String.class, data.getInputStream());
            reply.append(' ').append(entry.getKey()).append('=').append(data.getName()).append(':').append(content);
        }
        exchange.getMessage().setBody(reply.toString());
    }
}
