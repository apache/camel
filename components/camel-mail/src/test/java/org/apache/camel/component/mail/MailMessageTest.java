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

import java.util.Enumeration;
import java.util.Iterator;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.activation.DataHandler;
import jakarta.mail.Address;
import jakarta.mail.Header;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.attachment.AttachmentMessage;
import org.apache.camel.attachment.DefaultAttachmentMessage;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.support.ObjectHelper;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.test.junit6.TestSupport;
import org.apache.camel.util.CastUtils;
import org.junit.jupiter.api.Test;

import static org.apache.camel.test.junit6.TestSupport.assertIsInstanceOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

public class MailMessageTest extends CamelTestSupport {
    private Session mailSession;
    private MimeMessage mimeMessage;
    private MailEndpoint endpoint;
    private String body = "Hello World!";

    @Test
    public void testMailMessageHandlesMultipleHeaders() throws Exception {
        mimeMessage.setRecipients(Message.RecipientType.TO,
                new Address[] { new InternetAddress("foo@localhost"), new InternetAddress("bar@localhost") });

        Exchange exchange = endpoint.createExchange(mimeMessage);
        MailMessage in = (MailMessage) exchange.getIn();
        assertNotNull(in);
        assertEquals(body, in.getBody(), "mail body");

        // need to use iterator as some mail impl returns String[] and others a single String with comma as separator
        // so we let Camel create an iterator so we can use the same code for the test
        Object to = in.getHeader("TO");
        Iterator<String> it = CastUtils.cast(ObjectHelper.createIterator(to));
        int i = 0;
        while (it.hasNext()) {
            if (i == 0) {
                assertEquals("foo@localhost", it.next().trim());
            } else {
                assertEquals("bar@localhost", it.next().trim());
            }
            i++;
        }
    }

    @Test
    public void testMailMessageHandlesSingleHeader() throws Exception {
        mimeMessage.setRecipients(Message.RecipientType.TO, new Address[] { new InternetAddress("frank@localhost") });

        Exchange exchange = endpoint.createExchange(mimeMessage);
        MailMessage in = (MailMessage) exchange.getIn();
        assertNotNull(in);
        Object header = in.getHeader("TO");
        String value = assertIsInstanceOf(String.class, header);
        assertEquals("frank@localhost", value, "value");

        assertEquals(body, in.getBody(), "body");
    }

    @Test
    public void testBodySetToNullStaysNull() {
        Exchange exchange = endpoint.createExchange(mimeMessage);
        MailMessage in = (MailMessage) exchange.getIn();
        assertEquals(body, in.getBody());

        in.setBody(null);
        assertNull(in.getBody());
        assertNull(in.copy().getBody());
        // the mail itself is still there
        assertNotNull(in.getMessage());
    }

    @Test
    public void testBodySetToNullBeforeReadStaysNull() {
        Exchange exchange = endpoint.createExchange(mimeMessage);
        MailMessage in = (MailMessage) exchange.getIn();

        in.setBody(null);
        assertNull(in.getBody());
    }

    @Test
    public void testBodySetOnRawMessageIsCopied() {
        MailEndpoint raw = checkEndpoint("pop3://someone@myhost:30/subject?mapMailMessage=false");
        Exchange exchange = raw.createExchange(mimeMessage);
        MailMessage in = (MailMessage) exchange.getIn();

        in.setBody(null);
        assertNull(in.copy().getBody());

        in.setBody("Bye World");
        assertEquals("Bye World", in.copy().getBody());
    }

    @Test
    public void testMulticastOfRawMessageKeepsChangesOfRoute() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:multicast")
                        .setHeader("foo", constant("bar"))
                        .removeHeader("Subject")
                        .process(e -> e.getIn(AttachmentMessage.class)
                                .addAttachment("note.txt", new DataHandler("Hello note", "text/plain")))
                        .multicast().to("direct:first", "mock:second");

                from("direct:first").setHeader("branch", constant("first")).to("mock:first");
            }
        });
        mimeMessage.setSubject("Camel rocks");
        mimeMessage.setFrom(new InternetAddress("frank@localhost"));

        MockEndpoint first = getMockEndpoint("mock:first");
        MockEndpoint second = getMockEndpoint("mock:second");
        first.expectedMessageCount(1);
        second.expectedMessageCount(1);
        template.send("direct:multicast", createRawMessage(mimeMessage).getExchange());
        MockEndpoint.assertIsSatisfied(context);

        for (MockEndpoint mock : new MockEndpoint[] { first, second }) {
            Exchange exchange = mock.getReceivedExchanges().get(0);
            assertEquals("bar", exchange.getIn().getHeader("foo"));
            assertNull(exchange.getIn().getHeader("Subject"));
            assertEquals("frank@localhost", exchange.getIn().getHeader("From"));
            assertNotNull(exchange.getIn(AttachmentMessage.class).getAttachment("note.txt"));
            assertSame(mimeMessage, exchange.getIn().getBody());
        }
        assertNull(second.getReceivedExchanges().get(0).getIn().getHeader("branch"));
    }

    @Test
    public void testHeadersOfRawMessageAreCopied() throws Exception {
        mimeMessage.setSubject("Camel rocks");
        MailMessage in = createRawMessage(mimeMessage);
        in.setHeader("foo", "bar");
        in.removeHeader("Subject");

        MailMessage copy = in.copy();
        assertEquals("bar", copy.getHeader("foo"));
        assertNull(copy.getHeader("Subject"));

        // the headers are not shared
        copy.setHeader("foo", "copy");
        in.setHeader("other", "original");
        assertEquals("bar", in.getHeader("foo"));
        assertNull(copy.getHeader("other"));

        in.removeHeaders("*");
        assertFalse(in.copy().hasHeaders());
    }

    @Test
    public void testAttachmentsOfRawMessageAreCopied() {
        MailMessage in = createRawMessage(mimeMessage);
        AttachmentMessage attachments = in.getExchange().getIn(AttachmentMessage.class);
        attachments.addAttachment("one.txt", new DataHandler("one", "text/plain"));

        AttachmentMessage copy = new DefaultAttachmentMessage(in.copy());
        assertEquals(Set.of("one.txt"), copy.getAttachmentNames());

        // the attachments are not shared
        copy.addAttachment("two.txt", new DataHandler("two", "text/plain"));
        assertEquals(Set.of("one.txt"), attachments.getAttachmentNames());
    }

    @Test
    public void testCopyOfRawMessageDoesNotReadMail() throws Exception {
        AtomicInteger headerReads = new AtomicInteger();
        AtomicInteger contentReads = new AtomicInteger();
        MimeMessage mail = new MimeMessage(mailSession) {
            @Override
            public Enumeration<Header> getAllHeaders() throws MessagingException {
                headerReads.incrementAndGet();
                return super.getAllHeaders();
            }

            @Override
            public synchronized DataHandler getDataHandler() throws MessagingException {
                // also used by getContent and getInputStream
                contentReads.incrementAndGet();
                return super.getDataHandler();
            }
        };
        mail.setSubject("Camel rocks");
        mail.setText(body);
        MailMessage in = createRawMessage(mail);

        // the headers are not in use yet, so they are left to be read on demand
        MailMessage copy = in.copy();
        assertEquals(0, headerReads.get());
        assertEquals("Camel rocks", copy.getHeader("Subject"));

        in.setHeader("foo", "bar");
        int reads = headerReads.get();
        copy = in.copy();
        assertEquals("bar", copy.getHeader("foo"));
        assertEquals("Camel rocks", copy.getHeader("Subject"));
        assertEquals(reads, headerReads.get());

        assertSame(mail, copy.getBody());
        assertEquals(0, contentReads.get());
    }

    private MailMessage createRawMessage(MimeMessage mail) {
        MailEndpoint raw = checkEndpoint("pop3://someone@myhost:30/subject?mapMailMessage=false");
        return (MailMessage) raw.createExchange(mail).getIn();
    }

    @Override
    public void doPostSetup() throws Exception {

        endpoint = checkEndpoint("pop3://someone@myhost:30/subject");

        Properties properties = new Properties();
        properties.put("mail.smtp.host", "localhost");
        mailSession = Session.getInstance(properties, null);

        mimeMessage = new MimeMessage(mailSession);
        mimeMessage.setText(body);
    }

    protected MailEndpoint checkEndpoint(String uri) {
        Endpoint endpoint = TestSupport.resolveMandatoryEndpoint(context, uri);
        return assertIsInstanceOf(MailEndpoint.class, endpoint);
    }
}
