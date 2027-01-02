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

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;

import jakarta.mail.Flags;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Provider;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.URLName;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.search.SearchTerm;
import jakarta.mail.search.SubjectTerm;

import org.apache.camel.Exchange;
import org.apache.camel.component.mail.Mailbox.MailboxUser;
import org.apache.camel.component.mail.Mailbox.Protocol;
import org.apache.camel.component.mail.SearchTermBuilder.Comparison;
import org.apache.camel.component.mail.SearchTermBuilder.Op;
import org.apache.camel.spi.ExceptionHandler;
import org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.eclipse.angus.mail.imap.IMAPStore;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A search term with a date relative to now: an IMAP server searches for the days that can match, and only the mails it
 * finds are checked against the time.
 */
public class MailSearchTermNowTest extends CamelTestSupport {

    private static final MailboxUser user = Mailbox.getOrCreateUser("searchnow", "secret");
    private static final long HOUR = Duration.ofHours(1).toMillis();

    // what the consumer and the IMAP server said to each other
    private final ByteArrayOutputStream trace = new ByteArrayOutputStream();

    @Override
    public void setupResources() throws Exception {
        Mailbox.clearAll(user);
        Session session = Session.getInstance(new Properties());
        try (Store store = session.getStore("imap")) {
            store.connect("localhost", Mailbox.getPort(Protocol.imap), user.getLogin(), user.getPassword());
            try (Folder folder = store.getFolder("INBOX")) {
                folder.open(Folder.READ_WRITE);
                folder.appendMessages(new Message[] {
                        mail(session, "Old 1", "Camel", 240),
                        mail(session, "Old 2", "Camel", 239),
                        mail(session, "Old 3", "Camel", 238),
                        // not within the last 24 hours, but on a day the server must search for them
                        mail(session, "Before", "Camel", 30),
                        mail(session, "Later", "Camel", 1),
                        mail(session, "Earlier", "Camel", 20),
                        mail(session, "Other", "Donkey", 10) });
            }
        }
    }

    private static MimeMessage mail(Session session, String subject, String text, int hoursAgo) throws Exception {
        MimeMessage mail = new MimeMessage(session);
        mail.setSubject(subject);
        mail.setText(text);
        mail.setHeader("Message-ID", "<" + subject.replace(' ', '-') + "@test>");
        mail.setSentDate(new Date(System.currentTimeMillis() - hoursAgo * HOUR));
        return mail;
    }

    @Test
    void serverSearchesForTheDays() throws Exception {
        poll("imap", "&searchTerm.fromSentDate=now-24h", "Later", "Earlier", "Other");

        assertTrue(trace.toString(StandardCharsets.UTF_8).contains(" SEARCH UNSEEN SENTSINCE "),
                "searched by the server: " + trace);
        assertEquals(List.of("4:7"), envelopesRead(), "only the mails found by the server are checked: " + trace);
    }

    @Test
    void serverSearchesForTheDaysWithEndDate() throws Exception {
        poll("imap", "&searchTerm.fromSentDate=now-24h&searchTerm.toSentDate=now-15h", "Earlier");

        assertEquals(List.of("4:7"), envelopesRead(), "only the mails found by the server are checked: " + trace);
    }

    @Test
    void receivedDate() throws Exception {
        // the mails were added with their sent date as the received date
        poll("imap", "&searchTerm.fromReceivedDate=now-24h&searchTerm.toReceivedDate=now-5h", "Earlier", "Other");

        assertEquals(List.of("4:7"), envelopesRead(), "only the mails found by the server are checked: " + trace);
    }

    @Test
    void serverSorts() throws Exception {
        poll("imap", "&searchTerm.fromSentDate=now-24h&sortTerm=date", "Earlier", "Other", "Later");

        assertTrue(trace.toString(StandardCharsets.UTF_8).contains(" SORT (DATE) "), "sorted by the server: " + trace);
    }

    @Test
    void consumerSortsWhenTheServerCannot() throws Exception {
        Session session = session();
        session.setProvider(new Provider(Provider.Type.STORE, "imap", NoSortStore.class.getName(), "Camel", null));
        poll("imap", "&searchTerm.fromSentDate=now-24h&sortTerm=reverse,date", session, "Later", "Other", "Earlier");

        assertFalse(trace.toString(StandardCharsets.UTF_8).contains(" SORT (DATE) "), "sorted by the consumer: " + trace);
        assertEquals(List.of("4:7"), envelopesRead(), "only the mails found by the server are checked: " + trace);
    }

    @Test
    void mailsOutsideTheTimeDoNotCountForTheLimit() throws Exception {
        MemoryIdempotentRepository repository = new MemoryIdempotentRepository();
        context.getRegistry().bind("repository", repository);
        // the first mail the server returns is the one from 30 hours ago
        poll("imap", "&searchTerm.fromSentDate=now-24h&sortTerm=date&maxMessagesPerPoll=1"
                     + "&idempotentRepository=#repository&idempotentRepositoryRemoveOnCommit=false",
                "Earlier");

        assertEquals(1, repository.getCacheSize(), "no key is added for a mail that is not consumed");
    }

    @Test
    void mailWithOtherBodyIsNotFlaggedSeen() throws Exception {
        poll("imap", "&searchTerm.fromSentDate=now-24h&searchTerm.body=Camel", "Later", "Earlier");

        assertFalse(isSeen("Other"), "a mail that is not consumed must stay unseen");
    }

    @Test
    void mailCheckedByTheConsumerIsNotFlaggedSeen() throws Exception {
        // the body of a mail that is only outside the time is read by the consumer
        SearchTerm term = new SearchTermBuilder().sentNow(Comparison.GE, -15 * HOUR).body(Op.or, "Horse").build();
        pollWithTerm("imap", term, "Later", "Other");

        assertFalse(isSeen("Before"), "a mail that is not consumed must stay unseen");
    }

    @Test
    void orTerm() throws Exception {
        SearchTerm term = new SearchTermBuilder().subject("Old 2").sentNow(Op.or, Comparison.GE, -15 * HOUR).build();
        pollWithTerm("imap", term, "Old 2", "Later", "Other");
    }

    @Test
    void notTerm() throws Exception {
        SearchTerm term = new SearchTermBuilder().subject("Old").not(new NowSearchTerm(
                Comparison.LT.asNum(), true, -239 * HOUR - HOUR / 2)).build();
        pollWithTerm("imap", term, "Old 2", "Old 3");
    }

    @Test
    void onlyNotEqual() throws Exception {
        // nothing is left to search for on the server
        SearchTerm term = new SearchTermBuilder().sentNow(Comparison.NE, 0).build();
        pollWithTerm("imap", term, "Old 1", "Old 2", "Old 3", "Before", "Later", "Earlier", "Other");
    }

    @Test
    void customTermRunsInTheConsumer() throws Exception {
        SearchTerm term = new SearchTermBuilder().sentNow(Comparison.GE, -24 * HOUR).and(new SearchTerm() {
            @Override
            public boolean match(Message mail) {
                return new SubjectTerm("Later").match(mail);
            }
        }).build();
        pollWithTerm("imap", term, "Later");
    }

    @Test
    void pop3() throws Exception {
        poll("pop3", "&searchTerm.fromSentDate=now-24h&sortTerm=date", "Earlier", "Other", "Later");
    }

    private void pollWithTerm(String protocol, SearchTerm term, String... subjects) throws Exception {
        context.getRegistry().bind("term", term);
        MailEndpoint endpoint = poll(protocol, "&searchTerm=#term", subjects);

        assertSame(term, endpoint.getSearchTerm(), "the next poll uses the same term, at another time");
    }

    private MailEndpoint poll(String protocol, String options, String... subjects) throws Exception {
        return poll(protocol, options, session(), subjects);
    }

    /**
     * Polls once, and expects the mails with the given subjects in this order.
     */
    private MailEndpoint poll(String protocol, String options, Session session, String... subjects) throws Exception {
        MailEndpoint endpoint = context.getEndpoint(
                user.uriPrefix(Protocol.valueOf(protocol)) + "&startScheduler=false" + options, MailEndpoint.class);
        DefaultJavaMailSender sender = new DefaultJavaMailSender();
        sender.setSession(session);
        List<String> received = new ArrayList<>();
        MailConsumer consumer = (MailConsumer) endpoint.createConsumer(
                exchange -> received.add(exchange.getIn().getHeader("Subject", String.class)), sender);
        // fail the test instead of logging the error
        List<Throwable> errors = new ArrayList<>();
        consumer.setExceptionHandler(new ExceptionHandler() {
            @Override
            public void handleException(Throwable exception) {
                errors.add(exception);
            }

            @Override
            public void handleException(String message, Throwable exception) {
                errors.add(exception);
            }

            @Override
            public void handleException(String message, Exchange exchange, Throwable exception) {
                errors.add(exception);
            }
        });
        consumer.start();
        try {
            consumer.poll();
        } finally {
            consumer.stop();
        }
        assertEquals(List.of(), errors);
        assertEquals(List.of(subjects), received);
        return endpoint;
    }

    private Session session() {
        Session session = Session.getInstance(new Properties());
        session.setDebugOut(new PrintStream(trace, true, StandardCharsets.UTF_8));
        session.setDebug(true);
        return session;
    }

    /**
     * The message sets for which the consumer read the envelope, which has the dates.
     */
    private List<String> envelopesRead() {
        return Pattern.compile("^\\w+ FETCH (\\S+) \\(ENVELOPE ", Pattern.MULTILINE)
                .matcher(trace.toString(StandardCharsets.UTF_8)).results().map(r -> r.group(1)).toList();
    }

    private boolean isSeen(String subject) throws Exception {
        Mailbox inbox = user.getInbox();
        MimeMessage found = null;
        for (int i = 0; i < inbox.getMessageCount(); i++) {
            if (subject.equals(inbox.get(i).getSubject())) {
                found = inbox.get(i);
            }
        }
        assertNotNull(found);
        return found.getFlags().contains(Flags.Flag.SEEN);
    }

    /**
     * A store of a server without the SORT capability.
     */
    public static class NoSortStore extends IMAPStore {

        public NoSortStore(Session session, URLName url) {
            super(session, url);
        }

        @Override
        public synchronized boolean hasCapability(String capability) throws MessagingException {
            return !capability.startsWith("SORT") && super.hasCapability(capability);
        }
    }
}
