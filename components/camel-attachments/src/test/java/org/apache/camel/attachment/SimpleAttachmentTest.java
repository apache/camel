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
package org.apache.camel.attachment;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import jakarta.activation.DataHandler;

import org.apache.camel.Exchange;
import org.apache.camel.language.simple.SimpleConstants;
import org.apache.camel.test.junit6.LanguageTestSupport;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class SimpleAttachmentTest extends LanguageTestSupport {

    @Override
    protected String getLanguageName() {
        return "simple";
    }

    @Override
    protected void populateExchange(Exchange exchange) {
        super.populateExchange(exchange);

        DefaultAttachment da
                = new DefaultAttachment(new DataHandler(new CamelFileDataSource(new File("src/test/data/message1.xml"))));
        da.addHeader("orderId", "123");
        exchange.getIn(AttachmentMessage.class).addAttachmentObject("message1.xml", da);

        da = new DefaultAttachment(new DataHandler(new CamelFileDataSource(new File("src/test/data/message2.xml"))));
        da.addHeader("orderId", "456");
        exchange.getIn(AttachmentMessage.class).addAttachmentObject("message2.xml", da);

        da = new DefaultAttachment(new DataHandler(new CamelFileDataSource(new File("src/test/data/123.txt"))));
        da.addHeader("orderId", "0");
        exchange.getIn(AttachmentMessage.class).addAttachmentObject("123.txt", da);
    }

    @Test
    public void testFunctionNamesInCatalog() {
        // the catalog has the functions as written in these constants, so they must work when the arguments are filled in
        AttachmentMessage msg = exchange.getMessage(AttachmentMessage.class);
        String text = evaluate(SimpleConstants.ATTACHMENTS_CONTENT_AS_TEXT, String.class);
        Assertions.assertTrue(text.contains("<"), text);
        Assertions.assertEquals(text, evaluate(SimpleConstants.ATTACHMENTS_CONTENT, String.class));
        Assertions.assertEquals(text, evaluate(SimpleConstants.ATTACHMENTS_CONTENT_AS, String.class));
        Assertions.assertEquals("123", evaluate(SimpleConstants.ATTACHMENTS_HEADER, String.class));
        Assertions.assertEquals("123", evaluate(SimpleConstants.ATTACHMENTS_HEADER_AS, String.class));
        Assertions.assertEquals(msg.getAttachmentNames(), evaluate(SimpleConstants.ATTACHMENTS_KEYS, Object.class));
        Assertions.assertEquals(3, evaluate(SimpleConstants.ATTACHMENTS_SIZE, Object.class));
    }

    private <T> T evaluate(String function, Class<T> type) {
        String exp = function.replace("key", "message1.xml").replace("name", "orderId").replace("type", "String");
        return context.resolveLanguage("simple").createExpression("${" + exp + "}").evaluate(exchange, type);
    }

    @Test
    public void testAttachments() {
        var map = exchange.getMessage(AttachmentMessage.class).getAttachments();
        assertExpression("${attachments}", map);
        assertExpression("${attachments.size}", 3);
        assertExpression("${attachments.length}", 3);

        exchange.getMessage(AttachmentMessage.class).removeAttachment("message1.xml");
        assertExpression("${attachments.size}", 2);
        assertExpression("${attachments.length}", 2);

        exchange.getMessage(AttachmentMessage.class).removeAttachment("message2.xml");
        assertExpression("${attachments.size}", 1);
        assertExpression("${attachments.length}", 1);

        exchange.getMessage(AttachmentMessage.class).removeAttachment("123.txt");
        assertExpression("${attachments.size}", 0);
        assertExpression("${attachments.length}", 0);

        var set = exchange.getMessage(AttachmentMessage.class).getAttachmentNames();
        assertExpression("${attachmentsKeys}", set);
    }

    @Test
    public void testAttachmentContent() throws Exception {
        var map = exchange.getMessage(AttachmentMessage.class).getAttachments();
        Object is1 = map.get("message1.xml").getContent();
        String xml1 = context.getTypeConverter().convertTo(String.class, is1);
        Object is2 = map.get("message2.xml").getContent();
        String xml2 = context.getTypeConverter().convertTo(String.class, is2);

        assertExpression("${attachmentContent(message1.xml)}", xml1);
        assertExpression("${attachmentContentAs(message2.xml,String)}", xml2);
        assertExpression("${attachmentContentAsText(message2.xml)}", xml2);
        assertExpression("${attachmentContent(123.txt)}", "456");
        assertExpression("${attachmentContentAs(123.txt,String)}", "456");
        assertExpression("${attachmentContentAsText(123.txt)}", "456");
    }

    @Test
    public void testAttachmentContentHeader() {
        assertExpression("${attachmentHeader(message1.xml,orderId)}", "123");
        assertExpression("${attachmentHeader(message1.xml,foo)}", null);
        assertExpression("${attachmentHeaderAs(message2.xml,orderId,int)}", 456);
        assertExpression("${attachmentHeader(123.txt,orderId)}", 0);
        assertExpression("${attachmentHeader(123.txt,unknown)}", null);
    }

    @Test
    public void testAttachmentContentType() {
        assertExpression("${attachmentContentType(message1.xml)}", "application/xml");
        assertExpression("${attachmentContentType(message2.xml)}", "application/xml");
        assertExpression("${attachmentContentType(123.txt)}", "text/plain");
    }

    @Test
    public void testAttachmentOgnlByName() throws Exception {
        var map = exchange.getMessage(AttachmentMessage.class).getAttachments();
        Object is1 = map.get("message1.xml").getContent();
        String xml1 = context.getTypeConverter().convertTo(String.class, is1);
        Object is2 = map.get("message2.xml").getContent();
        String xml2 = context.getTypeConverter().convertTo(String.class, is2);

        assertExpression("${attachment[message1.xml].name}", "message1.xml");
        assertExpression("${attachment[message1.xml].contentType}", "application/xml");
        assertExpression("${attachment[message1.xml].content}", xml1);

        assertExpression("${attachment[message2.xml].name}", "message2.xml");
        assertExpression("${attachment[message2.xml].contentType}", "application/xml");
        assertExpression("${attachment[message2.xml].content}", xml2);

        assertExpression("${attachment[123.txt].name}", "123.txt");
        assertExpression("${attachment[123.txt].contentType}", "text/plain");
        assertExpression("${attachment[123.txt].content}", "456");
    }

    @Test
    public void testAttachmentNameInBracketsFollowedByKey() {
        AttachmentMessage msg = exchange.getMessage(AttachmentMessage.class);
        msg.addAttachment("my.list", new DataHandler(List.of("x", "y"), "text/plain"));
        msg.addAttachment("my.map", new DataHandler(Map.of("a", "z"), "text/plain"));

        // the last bracket belongs to the index or key, and not to the name of the attachment
        assertExpression("${attachment[my.list].content[1]}", "y");
        assertExpression("${attachment['my.list'].content[1]}", "y");
        assertExpression("${attachment[3].content[0]}", "x");
        assertExpression("${attachment[my.map].content[a]}", "z");
        assertExpression("${attachment[my.map].content['a']}", "z");
        assertExpression("${attachment[unknown].content[a]}", null);
    }

    @Test
    public void testAttachmentNameWithBracketsFollowedByKey() {
        AttachmentMessage msg = exchange.getMessage(AttachmentMessage.class);
        msg.addAttachment("report", new DataHandler(List.of("other"), "text/plain"));
        msg.addAttachment("report[1].txt", new DataHandler(List.of("x"), "text/plain"));

        // must not read the attachment named report
        assertExpression("${attachment['report[1].txt'].content}", List.of("x"));
        assertExpression("${attachment['report[1].txt'].content[0]}", "x");
    }

    @Test
    public void testAttachmentOgnlByIndex() throws Exception {
        assertExpression("${attachment[0].name}", "message1.xml");
        assertExpression("${attachment[0].contentType}", "application/xml");

        assertExpression("${attachment[1].name}", "message2.xml");
        assertExpression("${attachment[1].contentType}", "application/xml");

        assertExpression("${attachment[2].name}", "123.txt");
        assertExpression("${attachment[2].contentType}", "text/plain");
        assertExpression("${attachment[2].content}", "456");

        var map = exchange.getMessage(AttachmentMessage.class).getAttachments();
        Object is1 = map.get("message1.xml").getContent();
        String xml1 = context.getTypeConverter().convertTo(String.class, is1);
        assertExpression("${attachmentContent(0)}", xml1);

        Object is2 = map.get("message2.xml").getContent();
        String xml2 = context.getTypeConverter().convertTo(String.class, is2);
        assertExpression("${attachmentContent(1)}", xml2);
    }

    @Test
    public void testSetAttachmentFromBody() throws Exception {
        exchange.getMessage(AttachmentMessage.class).clearAttachments();
        assertExpression("${attachments.size}", 0);

        exchange.getMessage().setBody("{id: 123, sku: 456}");

        assertExpression("${setAttachment(myorder.json)}", null);

        assertExpression("${attachment[0].name}", "myorder.json");
        assertExpression("${attachment[0].contentType}", "application/json");
        assertExpression("${attachment[0].content}", "{id: 123, sku: 456}");

        var map = exchange.getMessage(AttachmentMessage.class).getAttachments();
        Object is1 = map.get("myorder.json").getContent();
        String json1 = context.getTypeConverter().convertTo(String.class, is1);
        assertExpression("{id: 123, sku: 456}", json1);
    }

    @Test
    public void testSetAttachmentFromVariable() throws Exception {
        exchange.getMessage(AttachmentMessage.class).clearAttachments();
        assertExpression("${attachments.size}", 0);

        exchange.getMessage().setBody(null);
        exchange.setVariable("myOrder", "{id: 123, sku: 456}");

        assertExpression("${setAttachment(myorder.json,${variable.myOrder})}", null);

        assertExpression("${attachment[0].name}", "myorder.json");
        assertExpression("${attachment[0].contentType}", "application/json");
        assertExpression("${attachment[0].content}", "{id: 123, sku: 456}");

        var map = exchange.getMessage(AttachmentMessage.class).getAttachments();
        Object is1 = map.get("myorder.json").getContent();
        String json1 = context.getTypeConverter().convertTo(String.class, is1);
        assertExpression("{id: 123, sku: 456}", json1);
    }

    @Test
    public void testSetAttachmentFile() throws Exception {
        exchange.getMessage(AttachmentMessage.class).clearAttachments();
        assertExpression("${attachments.size}", 0);

        assertExpression("${setAttachment(logger.properties,resource:file:src/test/resources/log4j2.properties)}", null);

        assertExpression("${attachment[0].name}", "logger.properties");
        assertExpression("${attachment[0].contentType}", "text/plain");

        var map = exchange.getMessage(AttachmentMessage.class).getAttachments();
        Object is1 = map.get("logger.properties").getContent();
        String data = context.getTypeConverter().convertTo(String.class, is1);
        Assertions.assertTrue(data.contains("target/camel-attachments-test.log"));
    }

    @Test
    public void testSetAttachmentFileFromVariableName() throws Exception {
        exchange.getMessage(AttachmentMessage.class).clearAttachments();
        exchange.setVariable("fileName", "src/test/resources/log4j2.properties");

        assertExpression("${setAttachment(logger.properties,resource:file:${variable.fileName})}", null);

        assertExpression("${attachment[0].name}", "logger.properties");

        var map = exchange.getMessage(AttachmentMessage.class).getAttachments();
        Object is1 = map.get("logger.properties").getContent();
        String data = context.getTypeConverter().convertTo(String.class, is1);
        Assertions.assertTrue(data.contains("target/camel-attachments-test.log"));
    }

    @Test
    public void testSetAttachmentFromBodyWithUriTextKeepsText() throws Exception {
        exchange.getMessage(AttachmentMessage.class).clearAttachments();
        exchange.getMessage().setBody("file:src/test/resources/log4j2.properties");

        assertExpression("${setAttachment(data.txt)}", null);

        assertExpression("${attachments.size}", 1);
        assertExpression("${attachmentContentAsText(data.txt)}", "file:src/test/resources/log4j2.properties");
    }

    @Test
    public void testSetAttachmentFromVariableWithUriTextKeepsText() throws Exception {
        exchange.getMessage(AttachmentMessage.class).clearAttachments();
        exchange.setVariable("myData", "classpath:log4j2.properties");

        assertExpression("${setAttachment(data.txt,${variable.myData})}", null);

        assertExpression("${attachments.size}", 1);
        assertExpression("${attachmentContentAsText(data.txt)}", "classpath:log4j2.properties");
    }

    @Test
    public void testSetAttachmentFromBodyWithResourcePrefixKeepsText() throws Exception {
        exchange.getMessage(AttachmentMessage.class).clearAttachments();
        exchange.getMessage().setBody("resource:classpath:log4j2.properties");

        assertExpression("${setAttachment(data.txt)}", null);

        assertExpression("${attachments.size}", 1);
        assertExpression("${attachmentContentAsText(data.txt)}", "resource:classpath:log4j2.properties");
    }

    @Test
    public void testSetAttachmentFileTextInRouteKeepsText() throws Exception {
        exchange.getMessage(AttachmentMessage.class).clearAttachments();

        assertExpression("${setAttachment(data.txt,file:src/test/resources/log4j2.properties)}", null);

        assertExpression("${attachments.size}", 1);
        assertExpression("${attachmentContentAsText(data.txt)}", "file:src/test/resources/log4j2.properties");
    }

    @Test
    public void testSetAttachmentFromBodyWithNonAsciiTextIsUtf8() throws Exception {
        exchange.getMessage(AttachmentMessage.class).clearAttachments();
        String text = "Gr\u00fc\u00dfe \u65e5\u672c";
        exchange.getMessage().setBody(text);

        assertExpression("${setAttachment(data.txt)}", null);

        var map = exchange.getMessage(AttachmentMessage.class).getAttachments();
        byte[] data = context.getTypeConverter().convertTo(byte[].class, map.get("data.txt").getInputStream());
        Assertions.assertArrayEquals(text.getBytes(StandardCharsets.UTF_8), data);
    }

    @Test
    public void testClearAttachments() {
        assertExpression("${attachments.size}", 3);
        assertExpression("${clearAttachments}", null);
        assertExpression("${attachments.size}", 0);
    }

}
