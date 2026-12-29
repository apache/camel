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
package org.apache.camel.component.platform.http.vertx;

import java.util.Map;

import jakarta.activation.DataHandler;

import io.restassured.specification.RequestSpecification;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.attachment.AttachmentMessage;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A form can send several files under one field name, as with an input of type file that has the multiple attribute.
 */
class VertxPlatformHttpSameFieldNameUploadTest {

    private CamelContext context;

    @BeforeEach
    void startContext() throws Exception {
        context = VertxPlatformHttpEngineTest.createCamelContext();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/upload")
                        .process(VertxPlatformHttpSameFieldNameUploadTest::replyWithAttachments);
                from("platform-http:/text?fileNameExtWhitelist=txt")
                        .process(VertxPlatformHttpSameFieldNameUploadTest::replyWithAttachments);
            }
        });
        VertxPlatformHttpEngineTest.startCamelContext(context);
    }

    @AfterEach
    void stopContext() {
        context.stop();
    }

    @Test
    void testAllFilesAreBound() {
        assertEquals("size=3 files=a.txt:A files[1]=b.txt:B files[2]=c.txt:C",
                upload("/upload", form().multiPart("files", "a.txt", "A".getBytes())
                        .multiPart("files", "b.txt", "B".getBytes())
                        .multiPart("files", "c.txt", "C".getBytes())));
    }

    @Test
    void testOneFileIsBoundAsBefore() {
        assertEquals("size=1 files=a.txt:A", upload("/upload", form().multiPart("files", "a.txt", "A".getBytes())));
    }

    @Test
    void testFileInputWithNoFileChosenHasTheFieldNameAsName() {
        assertEquals("size=1 files=files:", upload("/upload", form().multiPart("files", "", new byte[0])));
    }

    @Test
    void testFileThatIsNotAcceptedIsNotCounted() {
        assertEquals("size=2 files=a.txt:A files[1]=c.txt:C",
                upload("/text", form().multiPart("files", "a.txt", "A".getBytes())
                        .multiPart("files", "b.exe", "B".getBytes())
                        .multiPart("files", "c.txt", "C".getBytes())));
    }

    private static RequestSpecification form() {
        return given();
    }

    private static String upload(String path, RequestSpecification form) {
        return form.when().post(path).then().statusCode(200).extract().asString();
    }

    private static void replyWithAttachments(Exchange exchange) throws Exception {
        AttachmentMessage message = exchange.getMessage(AttachmentMessage.class);
        StringBuilder reply = new StringBuilder("size=" + message.getHeader(Exchange.ATTACHMENTS_SIZE));
        for (Map.Entry<String, DataHandler> entry : message.getAttachments().entrySet()) {
            DataHandler data = entry.getValue();
            String content = exchange.getContext().getTypeConverter().mandatoryConvertTo(String.class, data.getInputStream());
            reply.append(' ').append(entry.getKey()).append('=').append(data.getName()).append(':').append(content);
        }
        message.setBody(reply.toString());
    }
}
