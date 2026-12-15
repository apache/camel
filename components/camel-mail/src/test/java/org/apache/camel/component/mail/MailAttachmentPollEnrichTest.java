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
package org.apache.camel.component.mail;

import java.util.Map;
import java.util.concurrent.TimeUnit;

import jakarta.activation.DataHandler;
import jakarta.activation.FileDataSource;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Producer;
import org.apache.camel.attachment.Attachment;
import org.apache.camel.attachment.AttachmentMessage;
import org.apache.camel.attachment.DefaultAttachment;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mail.Mailbox.MailboxUser;
import org.apache.camel.component.mail.Mailbox.Protocol;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit test for Camel attachments and Mail attachments.
 */
public class MailAttachmentPollEnrichTest extends CamelTestSupport {
    private static final MailboxUser james = Mailbox.getOrCreateUser("MailAttachmentPollEnrichTest-james", "secret");

    @Test
    public void testPollEnrichMailWithAttachments() throws Exception {
        // clear mailbox
        Mailbox.clearAll(james);

        // START SNIPPET: e1

        // create an exchange with a normal body and attachment to be produced as email
        Endpoint endpoint = context.getEndpoint(james.uriPrefix(Protocol.smtp));

        // create the exchange with the mail message that is multipart with a file and a Hello World text/plain message.
        Exchange exchange = endpoint.createExchange();
        AttachmentMessage in = exchange.getIn(AttachmentMessage.class);
        in.setBody("Hello World");
        DefaultAttachment att = new DefaultAttachment(new FileDataSource("src/test/data/logo.jpeg"));
        att.addHeader("Content-Description", "some sample content");
        in.addAttachmentObject("logo.jpeg", att);

        // create a producer that can produce the exchange (= send the mail)
        Producer producer = endpoint.createProducer();
        // start the producer
        producer.start();
        // and let it go (processes the exchange by sending the email)
        producer.process(exchange);

        // END SNIPPET: e1

        // Two races to avoid with POP3:
        // 1. Snapshot race: a POP3 folder is a point-in-time snapshot taken when it is opened. If the
        //    pollEnrich opens the folder before the mail arrives, every subsequent poll within the timeout
        //    sees the same empty snapshot (closeFolder=false keeps the folder open across polls). Wait for
        //    the message to be in the inbox before triggering the pollEnrich.
        // 2. Lazy-read race: MimeMultipart body content is read lazily from the open POP3 connection. The
        //    folder must stay open (closeFolder=false) until the route's processor and mock have read the
        //    body; otherwise MailConverters.toString(Multipart) catches "Folder is not Open" and returns null.
        await().atMost(10, TimeUnit.SECONDS).until(() -> james.getInbox().getMessageCount() == 1);

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        template.sendBody("direct:start", "Trigger");

        mock.assertIsSatisfied();
        Exchange out = mock.assertExchangeReceived(0);

        // plain text
        assertEquals("Hello World", out.getIn().getBody(String.class));

        // attachment
        Map<String, Attachment> attachments = out.getIn(AttachmentMessage.class).getAttachmentObjects();
        assertNotNull(attachments, "Should have attachments");
        assertEquals(1, attachments.size());

        Attachment attachment = out.getIn(AttachmentMessage.class).getAttachmentObject("logo.jpeg");
        DataHandler handler = attachment.getDataHandler();
        assertNotNull(handler, "The logo should be there");

        // content type should match
        boolean match1 = "image/jpeg; name=logo.jpeg".equals(handler.getContentType());
        boolean match2 = "application/octet-stream; name=logo.jpeg".equals(handler.getContentType());
        assertTrue(match1 || match2, "Should match 1 or 2");

        assertEquals("logo.jpeg", handler.getName(), "Handler name should be the file name");

        assertEquals("some sample content", attachment.getHeader("content-description"));

        producer.stop();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("direct:start")
                        .pollEnrich(james.uriPrefix(Protocol.pop3) + "&initialDelay=100&delay=100&closeFolder=false", 5000)
                        .process(e -> {
                            AttachmentMessage attachmentMessage = e.getIn(AttachmentMessage.class);
                            Map<String, DataHandler> attachments = attachmentMessage.getAttachments();
                            assertEquals(1, attachments.size());
                            assertEquals("logo.jpeg", attachments.keySet().iterator().next());

                            DataHandler dh = attachments.values().iterator().next();
                            byte[] data = context.getTypeConverter().convertTo(byte[].class, e, dh.getInputStream());
                            assertNotNull(data);
                            // should be logo that are 10.000 bytes or longer
                            assertTrue(data.length > 10000, "Should be 10000 bytes or more");
                        })
                        .to("mock:result");
            }
        };
    }
}
