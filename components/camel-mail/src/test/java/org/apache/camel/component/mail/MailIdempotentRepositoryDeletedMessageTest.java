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

import java.util.ArrayList;
import java.util.List;

import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.Store;
import jakarta.mail.internet.MimeMessage;

import org.apache.camel.Exchange;
import org.apache.camel.component.mail.Mailbox.MailboxUser;
import org.apache.camel.component.mail.Mailbox.Protocol;
import org.apache.camel.spi.ExceptionHandler;
import org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.KeyValueHolder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * When {@link MailConsumer#createExchange} returns null (for example because a mail was flagged DELETED between the
 * search and its retrieval, or an attachment failed with {@code skipFailedMessage=true}), the idempotent key added by
 * {@code isValidMessage} must be removed from the repository so the mail is not permanently blacklisted as a duplicate.
 */
class MailIdempotentRepositoryDeletedMessageTest extends CamelTestSupport {
    private static final MailboxUser bob
            = Mailbox.getOrCreateUser("MailIdempotentRepositoryDeletedMessageTest-bob", "secret");

    private final MemoryIdempotentRepository repo = new MemoryIdempotentRepository();

    private final List<Throwable> pollErrors = new ArrayList<>();

    @Override
    public void setupResources() throws Exception {
        repo.start();
        Mailbox.clearAll(bob);
    }

    /**
     * When {@code createExchange} returns null for a mail, the key added by {@code isValidMessage} must be removed so
     * the mail is not permanently blacklisted on the next poll.
     */
    @Test
    void keyIsRemovedWhenCreateExchangeReturnsNull() throws Exception {
        appendMessages(1);

        // first poll: override createExchange to return null, simulating a DELETED mail or skipFailedMessage
        MailConsumer consumer = createNullExchangeConsumer();
        try {
            consumer.poll();
        } finally {
            consumer.stop();
        }

        assertEquals(0, pollErrors.size(), "No poll errors expected");
        assertEquals(0, repo.getCacheSize(),
                "The key of the mail whose createExchange returned null must be removed from the idempotent repository");

        // second poll: mail must not be skipped as a duplicate (the key must be gone)
        List<String> routed = new ArrayList<>();
        MailConsumer consumer2 = createConsumer(
                exchange -> routed.add(exchange.getProperty(MailConsumer.MAIL_MESSAGE_UID, String.class)));
        try {
            consumer2.poll();
        } finally {
            consumer2.stop();
        }

        assertEquals(1, routed.size(),
                "The mail must be consumed on the second poll, not permanently blacklisted as a duplicate");
    }

    private void appendMessages(int count) throws Exception {
        JavaMailSender sender = new DefaultJavaMailSender();
        Store store = sender.getSession().getStore("imap");
        store.connect("localhost", Mailbox.getPort(Protocol.imap), bob.getLogin(), bob.getPassword());
        try {
            Folder folder = store.getFolder("INBOX");
            folder.open(Folder.READ_WRITE);
            Message[] messages = new Message[count];
            for (int i = 0; i < count; i++) {
                messages[i] = new MimeMessage(sender.getSession());
                messages[i].setText("Message " + i);
            }
            folder.appendMessages(messages);
            folder.close(true);
        } finally {
            store.close();
        }
    }

    private MailConsumer createNullExchangeConsumer() throws Exception {
        context.getRegistry().bind("deletedMessageRepo", repo);
        MailEndpoint endpoint = context.getEndpoint(
                bob.uriPrefix(Protocol.imap) + "&idempotentRepository=#deletedMessageRepo", MailEndpoint.class);
        JavaMailSender sender = endpoint.getConfiguration().createJavaMailSender(context);
        endpoint.getConfiguration().configureJavaMailSender(context, sender);
        MailConsumer consumer = new MailConsumer(endpoint, exchange -> {
        }, sender) {
            @Override
            protected Exchange createExchange(KeyValueHolder<String, Message> holder) {
                // simulate createExchange returning null, e.g. mail DELETED between search and retrieval
                return null;
            }

            @Override
            protected void processExchange(Exchange exchange) {
            }
        };
        return startConsumer(consumer);
    }

    private MailConsumer createConsumer(RouteAction action) throws Exception {
        MailEndpoint endpoint = context.getEndpoint(
                bob.uriPrefix(Protocol.imap) + "&idempotentRepository=#deletedMessageRepo", MailEndpoint.class);
        JavaMailSender sender = endpoint.getConfiguration().createJavaMailSender(context);
        endpoint.getConfiguration().configureJavaMailSender(context, sender);
        MailConsumer consumer = new MailConsumer(endpoint, exchange -> {
        }, sender) {
            @Override
            protected void processExchange(Exchange exchange) throws Exception {
                action.route(exchange);
            }
        };
        return startConsumer(consumer);
    }

    private MailConsumer startConsumer(MailConsumer consumer) throws Exception {
        consumer.setStartScheduler(false);
        consumer.setExceptionHandler(new ExceptionHandler() {
            @Override
            public void handleException(Throwable exception) {
                pollErrors.add(exception);
            }

            @Override
            public void handleException(String message, Throwable exception) {
                pollErrors.add(exception);
            }

            @Override
            public void handleException(String message, Exchange exchange, Throwable exception) {
                pollErrors.add(exception);
            }
        });
        consumer.start();
        return consumer;
    }

    @FunctionalInterface
    interface RouteAction {
        void route(Exchange exchange) throws Exception;
    }
}
