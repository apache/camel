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

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

import jakarta.mail.FetchProfile;
import jakarta.mail.Flags;
import jakarta.mail.Folder;
import jakarta.mail.FolderClosedException;
import jakarta.mail.FolderNotFoundException;
import jakarta.mail.Message;
import jakarta.mail.MessageRemovedException;
import jakarta.mail.MessagingException;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Store;
import jakarta.mail.UIDFolder;
import jakarta.mail.search.FlagTerm;
import jakarta.mail.search.SearchTerm;

import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Processor;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.attachment.Attachment;
import org.apache.camel.attachment.AttachmentMessage;
import org.apache.camel.spi.BeanIntrospection;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.ScheduledBatchPollingConsumer;
import org.apache.camel.support.SynchronizationAdapter;
import org.apache.camel.util.CastUtils;
import org.apache.camel.util.KeyValueHolder;
import org.apache.camel.util.ObjectHelper;
import org.eclipse.angus.mail.imap.IMAPFolder;
import org.eclipse.angus.mail.imap.IMAPStore;
import org.eclipse.angus.mail.imap.SortTerm;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A {@link org.apache.camel.Consumer Consumer} which consumes messages from JavaMail using a
 * {@link jakarta.mail.Transport Transport} and dispatches them to the {@link Processor}
 */
public class MailConsumer extends ScheduledBatchPollingConsumer {
    public static final String MAIL_MESSAGE_UID = "CamelMailMessageId";

    public static final long DEFAULT_CONSUMER_DELAY = 60 * 1000L;

    private static final Logger LOG = LoggerFactory.getLogger(MailConsumer.class);

    private final JavaMailSender sender;
    // the poll connects, opens the folder, closes it and disconnects (folder and store are set or nulled) while holding
    // folderLock, and an exchange that completes on another thread than the poll (pollEnrich, ConsumerTemplate) marks
    // its mail while holding it, so a mail is checked and marked against one open of the folder. It is never held while
    // a mail is routed: the completion of a mail routed by the poll thread takes it too, and passes the errors of the
    // mark to the exception handler (which routes them with bridgeErrorHandler=true) after it released it. doStop
    // closes the folder and the store while holding it
    private final ReentrantLock folderLock = new ReentrantLock();
    // the errors of marking a mail found while holding folderLock, passed to the exception handler by commit after it
    // released the lock. Guarded by folderLock
    private final List<CommitError> commitErrors = new ArrayList<>();
    // set by doStop and cleared by doStart, while holding folderLock: a poll that was already running when the consumer
    // stopped does not connect again, and does not ask the server for the message count or the UIDVALIDITY
    private boolean closed;
    private Folder folder;
    private Store store;
    private boolean skipFailedMessage;
    private boolean handleFailedMessage;
    // the number of times this consumer opened the folder: the mail objects of a poll belong to the open in which
    // they were retrieved. After the folder was opened again (the connection dropped while a mail was routed), an IMAP
    // mail object looks up its message number in the new open, where it can designate another mail. Atomic, as an
    // exchange can complete (and its mail be marked, which can open the folder) on another thread than the poll
    private final AtomicInteger folderOpens = new AtomicInteger();
    // the IMAP UIDs of the mails of the current poll, and the UIDVALIDITY of the folder when they were retrieved
    private final Map<Message, Long> batchUids = new IdentityHashMap<>();
    private volatile long batchUidValidity = -1;
    // the open of the folder in which the mails of the current poll were retrieved, read with the message count before
    // they are retrieved: an exchange completing on another thread can open the folder again while they are retrieved
    private int batchFolderOpen;

    /**
     * Is true if server is an IMAP server and supports IMAP SORT extension.
     */
    private boolean serverCanSort;

    public MailConsumer(MailEndpoint endpoint, Processor processor, JavaMailSender sender) {
        super(endpoint, processor);
        this.sender = sender;
    }

    @Override
    protected void doStart() throws Exception {
        folderLock.lock();
        try {
            closed = false;
        } finally {
            folderLock.unlock();
        }
        super.doStart();
    }

    @Override
    protected void doStop() throws Exception {
        // close while no poll connects or closes and no completing exchange marks its mail. Afterwards neither opens the
        // folder nor connects again (commit checks isRunAllowed, the poll checks closed): IMAPStore would log in again
        // with the credentials the closed store kept, and nobody would close that connection
        folderLock.lock();
        try {
            closed = true;
            if (folder != null && folder.isOpen()) {
                folder.close(true);
            }
            if (store != null && store.isConnected()) {
                store.close();
            }
        } finally {
            folderLock.unlock();
        }

        super.doStop();
    }

    /**
     * Returns the max number of messages to be processed. Will return -1 if no maximum is set
     */
    private int getMaxNumberOfMessages() {
        int fetchSize = getEndpoint().getConfiguration().getFetchSize();
        if (hasMessageLimit(fetchSize)) {
            return fetchSize;
        }

        int maximumMessagesPerPoll = (getMaxMessagesPerPoll() == 0) ? -1 : getMaxMessagesPerPoll();
        if (hasMessageLimit(maximumMessagesPerPoll)) {
            return maximumMessagesPerPoll;
        }

        return -1;
    }

    private boolean hasMessageLimit(int limitValue) {
        return limitValue >= 0;
    }

    @Override
    protected int poll() throws Exception {
        // must reset for each poll
        shutdownRunningTask = null;
        pendingExchanges = 0;
        int polledMessages = 0;

        // connect and open the folder while no exchange of an earlier poll marks its mail
        folderLock.lock();
        try {
            if (closed) {
                LOG.debug("The consumer of {} was stopped while it started to poll: not connecting again",
                        getEndpoint().getConfiguration().getMailStoreLogInformation());
                return 0;
            }
            ensureIsConnected();

            if (store == null || folder == null) {
                throw new IllegalStateException(
                        "MailConsumer did not connect properly to the MailStore: "
                                                + getEndpoint().getConfiguration().getMailStoreLogInformation());
            }

            if (LOG.isDebugEnabled()) {
                LOG.debug("Polling mailbox folder: {}", getEndpoint().getConfiguration().getMailStoreLogInformation());
            }

            if (getEndpoint().getConfiguration().getFetchSize() == 0) {
                LOG.warn(
                        "Fetch size is 0 meaning the configuration is set to poll no new messages at all. Camel will skip this poll.");
                return 0;
            }

            // ensure folder is open
            try {
                if (!folder.isOpen()) {
                    openFolder();
                }
            } catch (MessagingException e) {
                // some kind of connectivity error, so lets re-create connection
                String msg = "Error opening mail folder due to " + e.getMessage() + ". Will re-create connection on next poll.";
                LOG.warn(msg);
                if (LOG.isDebugEnabled()) {
                    LOG.debug(msg, e);
                }
                disconnect();
                return 0; // return since we cannot poll mail messages, but will re-connect on next poll.
            }
        } finally {
            folderLock.unlock();
        }

        // okay consumer is connected to the mail server
        forceConsumerAsReady();

        try {
            int count;
            // read the message count and the UIDVALIDITY of this open while doStop cannot close the folder: on a closed
            // IMAP folder both ask the server through the store (STATUS), which logs in again with the credentials the
            // closed store kept, and nobody would close that connection. The calls on the folder that follow fail on a
            // closed folder instead (they check that it is open)
            folderLock.lock();
            try {
                if (closed) {
                    LOG.debug("The consumer of {} was stopped while it polled: not reading the folder",
                            getEndpoint().getConfiguration().getMailStoreLogInformation());
                    return 0;
                }
                count = folder.getMessageCount();
                batchFolderOpen = folderOpens.get();
                batchUidValidity = readUidValidity();
            } finally {
                folderLock.unlock();
            }
            if (count > 0) {
                Queue<Exchange> messages = retrieveMessages(count);
                polledMessages = processBatch(CastUtils.cast(messages));

                final MailBoxPostProcessAction postProcessor = getEndpoint().getPostProcessAction();
                if (postProcessor != null) {
                    postProcessor.process(folder);
                }
            } else if (count == -1) {
                throw new MessagingException("Folder: " + folder.getFullName() + " is closed");
            }
        } catch (Exception e) {
            handleException(e);
        } finally {
            // close and disconnect while no exchange that completes on another thread marks its mail: it marks it
            // before (the folder is still open) or after (it opens the folder again, or connects again)
            folderLock.lock();
            try {
                // need to ensure we release resources, but only if closeFolder or disconnect = true
                if (getEndpoint().getConfiguration().isCloseFolder() || getEndpoint().getConfiguration().isDisconnect()) {
                    closeFolder();
                }
                // should we disconnect, the header can override the configuration
                if (getEndpoint().getConfiguration().isDisconnect()) {
                    disconnect();
                }
            } finally {
                folderLock.unlock();
            }
        }

        return polledMessages;
    }

    private void closeFolder() {
        try {
            if (folder != null && folder.isOpen()) {
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Close mailbox folder {} from {}", folder.getName(),
                            getEndpoint().getConfiguration().getMailStoreLogInformation());
                }
                folder.close(true);
            }
        } catch (Exception e) {
            // some mail servers will lock the folder so we ignore in this case (CAMEL-1263)
            LOG.debug("Could not close mailbox folder: {}. This exception is ignored.", folder.getName(), e);
        }
    }

    private void disconnect() {
        if (LOG.isDebugEnabled()) {
            LOG.debug("Disconnecting from {}", getEndpoint().getConfiguration().getMailStoreLogInformation());
        }
        try {
            if (store != null) {
                store.close();
            }
        } catch (Exception e) {
            LOG.debug("Could not disconnect from {}. This exception is ignored.",
                    getEndpoint().getConfiguration().getMailStoreLogInformation(), e);
        }
        store = null;
        folder = null;
    }

    @Override
    public int processBatch(Queue<Object> exchanges) throws Exception {
        int total = exchanges.size();
        try {
            routeBatch(exchanges, total);
        } finally {
            // the remaining exchanges are not routed, as the consumer is stopping, routing an exchange failed, or the
            // folder was opened again: their mails must be consumed by a later poll (or by another consumer sharing
            // the idempotent repository)
            releaseNotRouted(CastUtils.cast(exchanges));
            batchUids.clear();
            // none of them is pending any more: a graceful shutdown (CompleteAllTasks) must not wait for them
            pendingExchanges = 0;
        }

        return total;
    }

    private void routeBatch(Queue<Object> exchanges, int total) throws Exception {
        final int batchOpen = batchFolderOpen;
        // the mails of the batch are routed only while the folder stays open: once it was opened again, the remaining
        // mail objects of the batch are stale (a later poll retrieves those mails again)
        for (int index = 0; index < total && isBatchAllowed() && folderOpens.get() == batchOpen; index++) {
            // only loop if we are started (allowed to run)
            Exchange exchange = ObjectHelper.cast(Exchange.class, exchanges.poll());
            // add current index and total as properties
            exchange.setProperty(ExchangePropertyKey.BATCH_INDEX, index);
            exchange.setProperty(ExchangePropertyKey.BATCH_SIZE, total);
            exchange.setProperty(ExchangePropertyKey.BATCH_COMPLETE, index == total - 1);

            // update pending number of exchanges
            pendingExchanges = total - index - 1;

            // must use the original message in case we need to work around a charset issue when extracting mail content
            var msg = exchange.getIn();
            final Message mail = ((MailMessage) msg).getOriginalMessage();
            final Long uid = batchUids.get(mail);
            // the next poll replaces batchUidValidity, while this exchange may still be routed (asynchronous routing)
            final long uidValidity = batchUidValidity;

            // add on completion to handle after work when the exchange is done
            exchange.getExchangeExtension().addOnCompletion(new SynchronizationAdapter() {
                @Override
                public void onComplete(Exchange exchange) {
                    commit(mail, uid, uidValidity, batchOpen, exchange);
                }

                @Override
                public void onFailure(Exchange exchange) {
                    processRollback(mail, exchange);
                }

                @Override
                public boolean allowHandover() {
                    // do not allow handover as the commit/rollback logic needs to be executed
                    // on the same session that polled the messages
                    return false;
                }

                @Override
                public String toString() {
                    return "MailConsumerOnCompletion";
                }
            });

            // process the exchange
            try {
                processExchange(exchange);
            } catch (Exception e) {
                // this exchange is already taken from the batch, so processBatch does not give it back: when it was
                // neither committed nor rolled back (both take the key from the exchange), remove its key too, so its
                // mail is not skipped as a duplicate by a later poll
                removeIdempotentKey((String) exchange.removeProperty(MAIL_MESSAGE_UID));
                throw e;
            }
        }
    }

    /**
     * Gives back exchanges that are not routed: removes the key of each mail from the idempotent repository (where
     * {@link #isValidMessage(String, Message)} added it when the mail was retrieved), so the mail is not skipped as a
     * duplicate later, and releases the exchange.
     */
    private void releaseNotRouted(Queue<Exchange> notRouted) {
        Exchange exchange;
        while ((exchange = notRouted.poll()) != null) {
            removeIdempotentKey(exchange.getProperty(MAIL_MESSAGE_UID, String.class));
            try {
                releaseExchange(exchange, true);
            } catch (Exception e) {
                // keep giving back the other mails
                LOG.warn("Cannot release an exchange that is not routed: {}.", e.toString());
            }
        }
    }

    private void openFolder() throws MessagingException {
        folder.open(Folder.READ_WRITE);
        folderOpens.incrementAndGet();
    }

    /**
     * Marks the mail of an exchange that completed. The mail is checked and marked under the folder lock, so the poll
     * cannot close the folder, disconnect or connect again in between. With pollEnrich or a ConsumerTemplate the
     * exchange completes after the poll, which may have disconnected meanwhile (disconnect=true, or the folder could
     * not be opened): the consumer then connects again to mark the mail, which is found again by its UID (IMAP) or its
     * key (POP3) as after any other new open of the folder, and disconnects again with disconnect=true. When the
     * consumer is stopped, the mail is not marked and its idempotent key is settled as on commit: nothing opens the
     * folder or connects after a stop. An error of the mark is passed to the exception handler after the lock is
     * released: with bridgeErrorHandler=true the handler routes it, and the next poll and doStop must not wait for
     * that. The error is passed also when settling the idempotent key then throws (an idempotentRepository that is
     * down): that exception is thrown once the recorded error was passed.
     */
    void commit(Message mail, Long uid, long uidValidity, int batchOpen, Exchange exchange) {
        List<CommitError> errors;
        RuntimeException failure = null;
        folderLock.lock();
        try {
            commitLocked(mail, uid, uidValidity, batchOpen, exchange);
        } catch (RuntimeException e) {
            failure = e;
        } finally {
            errors = new ArrayList<>(commitErrors);
            commitErrors.clear();
            folderLock.unlock();
        }
        for (CommitError error : errors) {
            getExceptionHandler().handleException(error.message(), error.exchange(), error.cause());
        }
        if (failure != null) {
            throw failure;
        }
    }

    private void commitLocked(Message mail, Long uid, long uidValidity, int batchOpen, Exchange exchange) {
        if (!isRunAllowed()) {
            // doStop closed the folder and the store (or closes them once this returns): opening the folder or
            // connecting here would log in again and leave that connection open
            LOG.warn("The consumer of {} is stopped: the mail of an exchange that completed after the consumer stopped"
                     + " is not marked as {}.",
                    getEndpoint().getConfiguration().getMailStoreLogInformation(),
                    getEndpoint().getConfiguration().isDelete() ? "DELETED" : "SEEN");
            commitIdempotentKey((String) exchange.removeProperty(MAIL_MESSAGE_UID));
            return;
        }
        boolean connected = false;
        if (folder == null) {
            if (!connectToCommit(mail, exchange)) {
                return;
            }
            connected = true;
        }
        try {
            Message current = mailToCommit(mail, uid, uidValidity, batchOpen, exchange);
            if (current != null) {
                processCommit(current, exchange);
            }
        } finally {
            if (connected && getEndpoint().getConfiguration().isDisconnect()) {
                closeFolder();
                disconnect();
            }
        }
    }

    /**
     * Reports an error of marking a mail. While holding the folder lock (in {@link #commit}), the error is recorded and
     * commit passes it to the exception handler once it released the lock.
     */
    private void handleCommitException(Message mail, Exchange exchange, Throwable cause) {
        String message = "Error occurred during committing mail message: " + mail;
        if (folderLock.isHeldByCurrentThread()) {
            commitErrors.add(new CommitError(message, exchange, cause));
        } else {
            getExceptionHandler().handleException(message, exchange, cause);
        }
    }

    private record CommitError(String message, Exchange exchange, Throwable cause) {
    }

    /**
     * Connects again to mark the mail of an exchange that completed after the poll disconnected. Returns false when the
     * consumer cannot connect: the mail is then not marked, and its idempotent key is settled as on commit.
     */
    private boolean connectToCommit(Message mail, Exchange exchange) {
        LOG.debug("Connecting to {} again to mark the mail of an exchange that completed after the poll disconnected",
                getEndpoint().getConfiguration().getMailStoreLogInformation());
        try {
            ensureIsConnected();
            return true;
        } catch (Exception e) {
            handleCommitException(mail, exchange, e);
            commitIdempotentKey((String) exchange.removeProperty(MAIL_MESSAGE_UID));
            // the store may be connected without the folder: the next poll connects again
            disconnect();
            return false;
        }
    }

    /**
     * The mail to mark once its exchange completed. When the folder was opened again since the mail was retrieved (its
     * connection dropped while the mail was routed), the mail object of the poll is stale: for IMAP, the mail is looked
     * up again by its UID. Returns null when it cannot be found (its UID is unknown, the UIDVALIDITY of the folder
     * changed, or it was expunged meanwhile): then no mail is marked, as marking the stale mail object would mark
     * another mail, and the idempotent key of the mail is settled as on commit. The key is settled in the same way when
     * the mail cannot be looked up again because of an error.
     */
    Message mailToCommit(Message mail, Long uid, long uidValidity, int batchOpen, Exchange exchange) {
        if (getEndpoint().getConfiguration().getProtocol().startsWith("pop3")) {
            // processCommit finds a POP3 mail again by its key
            return mail;
        }
        try {
            if (!folder.isOpen()) {
                openFolder();
            }
            if (folderOpens.get() == batchOpen) {
                return mail;
            }
            String notFound;
            Message found = null;
            if (uid == null || !(folder instanceof UIDFolder uidFolder)) {
                notFound = "its UID could not be read when it was retrieved";
            } else if (uidFolder.getUIDValidity() != uidValidity) {
                notFound = "the UIDVALIDITY of the folder changed from " + uidValidity + " to " + uidFolder.getUIDValidity();
            } else {
                found = uidFolder.getMessageByUID(uid);
                notFound = "no mail has the UID " + uid + " any more (it was expunged)";
            }
            if (found == null) {
                LOG.warn("The mail folder {} was opened again after the mail was retrieved, and the mail cannot be found"
                         + " again: {}. It is not marked as {}.",
                        folder.getFullName(), notFound, getEndpoint().getConfiguration().isDelete() ? "DELETED" : "SEEN");
                commitIdempotentKey((String) exchange.removeProperty(MAIL_MESSAGE_UID));
            }
            return found;
        } catch (MessagingException | IllegalStateException e) {
            // IllegalStateException: the poll thread opened or closed the folder (closeFolder=true) at the same time
            // (IMAPFolder checkClosed / checkOpened)
            handleCommitException(mail, exchange, e);
            // the mail is not marked: settle its key as on commit, so it is not skipped as a duplicate for good
            commitIdempotentKey((String) exchange.removeProperty(MAIL_MESSAGE_UID));
            return null;
        }
    }

    /**
     * Remembers the IMAP UIDs of the mails of the batch while the folder is in the open in which they were retrieved,
     * so a mail can be found again when the folder had to be opened again before the mail is marked.
     */
    private void rememberUids(Queue<Exchange> batch) {
        if (batch.isEmpty() || batchUidValidity < 0 || !(folder instanceof UIDFolder uidFolder)) {
            return;
        }
        List<Message> mails = new ArrayList<>(batch.size());
        for (Exchange exchange : batch) {
            mails.add(((MailMessage) exchange.getIn()).getOriginalMessage());
        }
        try {
            FetchProfile profile = new FetchProfile();
            profile.add(UIDFolder.FetchProfileItem.UID);
            folder.fetch(mails.toArray(new Message[0]), profile);
            for (Message mail : mails) {
                batchUids.put(mail, uidFolder.getUID(mail));
            }
        } catch (MessagingException e) {
            // without the UID a mail cannot be found again after the folder was opened again: it is then not marked
            LOG.debug("Cannot get the UIDs of the mails of folder {}. This exception is ignored.", folder.getFullName(), e);
        }
    }

    /**
     * The UIDVALIDITY of the open IMAP folder (JavaMail keeps it from the select), or -1 for POP3 or when it cannot be
     * read: the UIDs of the mails of the poll are then not remembered. Called while holding the folder lock, before the
     * mails are retrieved.
     */
    private long readUidValidity() {
        if (!(folder instanceof UIDFolder uidFolder) || getEndpoint().getConfiguration().getProtocol().startsWith("pop3")) {
            return -1;
        }
        try {
            return uidFolder.getUIDValidity();
        } catch (MessagingException e) {
            LOG.debug("Cannot get the UIDVALIDITY of folder {}. This exception is ignored.", folder.getFullName(), e);
            return -1;
        }
    }

    /**
     * Settles the idempotent key of a mail whose exchange completed, as processCommit does.
     */
    private void commitIdempotentKey(String key) {
        if (key != null && getEndpoint().getIdempotentRepository() != null) {
            if (getEndpoint().isIdempotentRepositoryRemoveOnCommit()) {
                getEndpoint().getIdempotentRepository().remove(key);
            } else {
                getEndpoint().getIdempotentRepository().confirm(key);
            }
        }
    }

    private void removeIdempotentKey(String key) {
        if (key != null && getEndpoint().getIdempotentRepository() != null) {
            try {
                getEndpoint().getIdempotentRepository().remove(key);
            } catch (Exception e) {
                // keep giving back the other mails, and do not hide the failure of the poll
                LOG.warn("Cannot remove the key {} of a mail that is not routed from the idempotent repository: {}."
                         + " The mail is skipped as a duplicate until the key is removed.",
                        key, e.toString());
            }
        }
    }

    private void peekMessage(Message mail) {
        // this only applies to IMAP messages which has a setPeek method
        if (mail.getClass().getSimpleName().startsWith("IMAP")) {
            try {
                LOG.trace("Calling setPeek(true) on mail message {}", mail);
                BeanIntrospection beanIntrospection
                        = PluginHelper.getBeanIntrospection(getEndpoint().getCamelContext());
                beanIntrospection.setProperty(getEndpoint().getCamelContext(), mail, "peek", true);
            } catch (Exception e) {
                // ignore
                LOG.trace("Error setting peak property to true on: {}. This exception is ignored.", mail, e);
            }
        }
    }

    /**
     * @param  count              the message count of the folder, read by the poll while holding the folder lock
     * @return                    Messages from input folder according to the search and sort criteria stored in the
     *                            endpoint
     * @throws MessagingException If message retrieval fails
     */
    private Queue<Exchange> retrieveMessages(int count) throws MessagingException {
        Queue<Exchange> answer = new LinkedList<>();

        Message[] messages;
        final SortTerm[] sortTerm = getEndpoint().getSortTerm();
        SearchTerm searchTerm = computeSearchTerm();
        SearchTerm clientTerm = null;
        if (folder instanceof IMAPFolder) {
            clientTerm = NowSearchTermHelper.toClientTerm(searchTerm);
            if (clientTerm != null) {
                // the server cannot search for a date relative to now: search for the days that can match, and check
                // the time of the mails found
                searchTerm = NowSearchTermHelper.toServerTerm(searchTerm);
            }
        }
        if (sortTerm != null && serverCanSort) {
            final IMAPFolder imapFolder = (IMAPFolder) folder;
            if (searchTerm != null) {
                // Sort and search using server capability
                messages = imapFolder.getSortedMessages(sortTerm, searchTerm);
            } else {
                // Only sort using server capability
                messages = imapFolder.getSortedMessages(sortTerm);
            }
            if (clientTerm != null) {
                messages = matchMessages(messages, clientTerm);
            }
        } else {
            if (searchTerm != null) {
                messages = folder.search(searchTerm, retrieveAllMessages(count));
            } else {
                messages = retrieveAllMessages(count);
            }
            if (clientTerm != null) {
                messages = matchMessages(messages, clientTerm);
            }
            // Now we can sort (emulate email sort but restrict sort terms)
            if (sortTerm != null) {
                MailSorter.sortMessages(messages, sortTerm);
            }
        }

        int maxMessage = getMaxNumberOfMessages();
        boolean hasMessageLimit = hasMessageLimit(maxMessage);
        for (Message message : messages) {
            if (hasMessageLimit && answer.size() >= maxMessage) {
                break;
            }
            // the key of this mail once it has been added to the idempotent repository
            String addedKey = null;
            try {
                // need to call setPeek on java-mail to avoid the message being flagged eagerly as SEEN on the server in
                // case we process the message and rollback due an exception; before the key is generated, so a
                // mailUidGenerator that reads the mail does not flag it SEEN either
                if (getEndpoint().getConfiguration().isPeek()) {
                    peekMessage(message);
                }
                String key = getEndpoint().getMailUidGenerator().generateUuid(getEndpoint(), message);
                if (isValidMessage(key, message)) {
                    addedKey = key;
                    if (isSeenSinceSearched(message)) {
                        // another consumer sharing the idempotent repository consumed the mail after this poll
                        // searched the unseen mails: it marked the mail SEEN, then removed its key
                        // (idempotentRepositoryRemoveOnCommit), so the key could be added again. The mail is not routed
                        // again, and the key is removed again
                        LOG.debug(
                                "Skipping message with key: {} as it was flagged as SEEN after the unseen mails were searched",
                                key);
                        removeIdempotentKey(key);
                        continue;
                    }
                    Exchange exchange = createExchange(new KeyValueHolder<>(key, message));
                    if (exchange != null) {
                        answer.add(exchange);
                    } else {
                        // createExchange returned null (e.g. mail is DELETED): remove the key so the mail is not
                        // permanently blacklisted as a duplicate by the idempotent repository
                        LOG.debug("Removing idempotent key {} from repository: createExchange returned null for mail",
                                addedKey);
                        removeIdempotentKey(addedKey);
                    }
                }
            } catch (Exception e) {
                // the poll fails and none of the mails retrieved so far is routed
                removeIdempotentKey(addedKey);
                releaseNotRouted(answer);
                throw e;
            }
        }

        rememberUids(answer);

        if (LOG.isDebugEnabled()) {
            LOG.debug("Fetching {} messages. Total {} messages.", answer.size(), messages.length);
        }

        return answer;
    }

    /**
     * Matches the mails found by the IMAP server in the consumer, and keeps their order.
     */
    private Message[] matchMessages(Message[] messages, SearchTerm term) throws MessagingException {
        // read the dates of all the mails at once, instead of one by one
        FetchProfile profile = new FetchProfile();
        profile.add(FetchProfile.Item.ENVELOPE);
        folder.fetch(messages, profile);

        List<Message> answer = new ArrayList<>();
        for (Message message : messages) {
            // a term combined with OR can read the body, which must not flag the mail as SEEN
            if (getEndpoint().getConfiguration().isPeek()) {
                peekMessage(message);
            }
            if (term.match(message)) {
                answer.add(message);
            }
        }
        return answer.toArray(new Message[0]);
    }

    private Message[] retrieveAllMessages(int total) throws MessagingException {
        List<Message> msgs = new ArrayList<>();

        // Note that message * numbers start at 1, not 0
        for (int i = 1; i <= total; i++) {
            try {
                Message msg = folder.getMessage(i);
                msgs.add(msg);
            } catch (Exception e) {
                if (skipFailedMessage) {
                    LOG.debug("Skipping failed message at index {} due {}", i, e.getMessage(), e);
                } else if (handleFailedMessage) {
                    handleException(e);
                } else {
                    throw e;
                }
            }
        }
        return msgs.toArray(new Message[0]);
    }

    private boolean isValidMessage(String key, Message msg) {
        boolean answer = true;

        if (getEndpoint().getIdempotentRepository() != null) {
            if (!getEndpoint().getIdempotentRepository().add(key)) {
                LOG.trace(
                        "This consumer is idempotent and the mail message has been consumed before matching idempotentKey: {}. Will skip this message: {}",
                        key, msg);
                answer = false;
            }
        }

        LOG.debug("Message: {} with key: {} is valid: {}", msg, key, answer);
        return answer;
    }

    /**
     * Whether a mail that the unseen search of this poll found is flagged SEEN once its key was added to the idempotent
     * repository. Consumers sharing the repository can search the same mail; the one that consumes it marks it SEEN,
     * then removes its key (by default), so another one can add the key afterwards and would route the mail again.
     * <p/>
     * Only for IMAP, when the consumer searches the unseen mails (unseen=true and no custom searchTerm), and with
     * peek=true, so the consumer itself did not flag the mail SEEN by reading it. The server is asked, with a SEARCH
     * restricted to this one mail (one round trip, only for a mail whose key was just added): the flags of the mail
     * object can be cached, as IMAPMessage.getFlags() fetches them only once per mail object, and with
     * closeFolder=false the folder stays open, so the search of this poll returns the mail objects of earlier polls.
     */
    private boolean isSeenSinceSearched(Message mail) {
        MailConfiguration config = getEndpoint().getConfiguration();
        if (getEndpoint().getIdempotentRepository() == null || getEndpoint().getSearchTerm() != null || !config.isUnseen()
                || !config.isPeek() || config.getProtocol().startsWith("pop3")) {
            return false;
        }
        try {
            Message[] seen = folder.search(new FlagTerm(new Flags(Flags.Flag.SEEN), true), new Message[] { mail });
            return seen != null && seen.length > 0;
        } catch (MessagingException e) {
            // the mail is handled as not SEEN: the DELETED check of createExchange reads its flags, and handles a
            // failure as for any mail (skipFailedMessage, handleFailedMessage)
            LOG.trace("Cannot search whether the mail with the key just added is SEEN. This exception is ignored here.", e);
            return false;
        }
    }

    /**
     * @return Search term from endpoint (including "seen" check) or null if there is no search term
     */
    private SearchTerm computeSearchTerm() {
        if (getEndpoint().getSearchTerm() != null) {
            return getEndpoint().getSearchTerm();
        } else if (getEndpoint().getConfiguration().isUnseen()) {
            return new SearchTermBuilder().unseen().build();
        }
        return null;
    }

    protected Exchange createExchange(KeyValueHolder<String, Message> holder) throws MessagingException {
        try {
            String key = holder.getKey();
            Message message = holder.getValue();

            if (LOG.isTraceEnabled()) {
                LOG.trace("Mail is of type: {} - {}", ObjectHelper.classCanonicalName(message), message);
            }

            if (!message.getFlags().contains(Flags.Flag.DELETED)) {
                Exchange exchange = createExchange(message);
                if (getEndpoint().getConfiguration().isMapMailMessage()) {
                    // ensure the mail message is mapped, which can be ensured by touching the body/header/attachment
                    LOG.trace("Mapping from jakarta.mail.Message to Camel MailMessage");
                    exchange.getIn().getBody();
                    exchange.getIn().getHeaders();
                    // must also map attachments
                    try {
                        Map<String, Attachment> att = new HashMap<>();
                        getEndpoint().getBinding().extractAttachmentsFromMail(message, att);
                        if (!att.isEmpty()) {
                            exchange.getIn(AttachmentMessage.class).setAttachmentObjects(att);
                        }
                    } catch (MessagingException | IOException e) {
                        // must release exchange before throwing exception
                        releaseExchange(exchange, true);
                        throw new RuntimeCamelException("Error accessing attachments due to: " + e.getMessage(), e);
                    }
                }

                // If the protocol is POP3 we need to remember the uid on the exchange
                // so we can find the mail message again later to be able to delete it
                // we also need to remember the UUID for idempotent repository
                exchange.setProperty(MAIL_MESSAGE_UID, key);

                return exchange;
            } else {
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Skipping message as it was flagged as deleted: {}", MailUtils.dumpMessage(message));
                }
            }
        } catch (Exception e) {
            if (skipFailedMessage) {
                LOG.debug("Skipping failed message due {}", e.getMessage(), e);
            } else if (handleFailedMessage) {
                handleException(e);
            } else {
                throw e;
            }
        }
        return null;
    }

    /**
     * Strategy to process the mail message.
     */
    protected void processExchange(Exchange exchange) throws Exception {
        if (LOG.isDebugEnabled()) {
            var msg = exchange.getIn();
            if (msg instanceof MailMessage mm) {
                LOG.debug("Processing message: {}", MailUtils.dumpMessage(mm.getMessage()));
            }
        }
        getProcessor().process(exchange);
    }

    /**
     * Strategy to flag the message after being processed.
     *
     * @param mail     the mail message
     * @param exchange the exchange
     */
    protected void processCommit(Message mail, Exchange exchange) {
        String uid = (String) exchange.removeProperty(MAIL_MESSAGE_UID);
        boolean pop3 = getEndpoint().getConfiguration().getProtocol().startsWith("pop3");
        try {
            // ensure folder is open
            if (!folder.isOpen()) {
                if (!pop3) {
                    // mailToCommit checked this IMAP mail object against the open folder, and neither the poll nor
                    // doStop can close it meanwhile: its connection dropped. In a new open, the message number of the
                    // mail object can designate another mail, so it is not marked
                    throw new FolderClosedException(
                            folder, "The folder was closed after the mail was checked, so the mail is not marked");
                }
                openFolder();
            }

            // If the protocol is POP3, the message needs to be synced with the folder via the UID.
            // Otherwise setting the DELETE/SEEN flag won't delete the message.
            if (pop3) {
                int count = folder.getMessageCount();
                Message found = null;
                LOG.trace("Looking for POP3Message with UID {} from folder with {} mails", uid, count);
                for (int i = 1; i <= count; ++i) {
                    Message msg = folder.getMessage(i);
                    if (uid.equals(getEndpoint().getMailUidGenerator().generateUuid(getEndpoint(), msg))) {
                        LOG.debug("Found POP3Message with UID {} from folder with {} mails", uid, count);
                        found = msg;
                        break;
                    }
                }

                if (found == null) {
                    boolean delete = getEndpoint().getConfiguration().isDelete();
                    LOG.warn("POP3message not found in folder. Message cannot be marked as {}",
                            delete ? "DELETED" : "SEEN");
                } else {
                    mail = found;
                }
            }

            org.apache.camel.Message in = exchange.getIn();
            MailConfiguration config = getEndpoint().getConfiguration();
            // header values override configuration values
            String copyTo = in.getHeader(MailConstants.MAIL_COPY_TO, config.getCopyTo(), String.class);
            String moveTo = in.getHeader(MailConstants.MAIL_MOVE_TO, config.getMoveTo(), String.class);
            boolean delete = in.getHeader(MailConstants.MAIL_DELETE, config.isDelete(), boolean.class);

            copyOrMoveMessageIfRequired(config, mail, copyTo, false);

            if (delete) {
                LOG.trace("Exchange processed, so flagging message as DELETED");
                copyOrMoveMessageIfRequired(config, mail, moveTo, true);
                mail.setFlag(Flags.Flag.DELETED, true);
            } else {
                LOG.trace("Exchange processed, so flagging message as SEEN");
                mail.setFlag(Flags.Flag.SEEN, true);
                copyOrMoveMessageIfRequired(config, mail, moveTo, true);
            }
        } catch (MessageRemovedException e) {
            MessagingException wrapped = new MessagingException(
                    "Message already removed/expunged on server (message state could not be updated)", e);
            handleCommitException(mail, exchange, wrapped);
        } catch (MessagingException | IllegalStateException e) {
            // IllegalStateException: the folder or the store is not open any more (IMAPFolder checkOpened, IMAPStore
            // not connected)
            handleCommitException(mail, exchange, e);
        }

        // need to confirm or remove on commit at last; also when the mail could not be marked, so it is not skipped as
        // a duplicate for good (as mailToCommit does)
        commitIdempotentKey(uid);
    }

    private Exchange createExchange(Message message) {
        Exchange exchange = createExchange(true);
        exchange.setProperty(Exchange.BINDING, getEndpoint().getBinding());
        exchange.setIn(new MailMessage(exchange, message, getEndpoint().getConfiguration().isMapMailMessage()));
        return exchange;
    }

    private void copyOrMoveMessageIfRequired(
            MailConfiguration config, Message mail, String destinationFolder, boolean moveMessage)
            throws MessagingException {
        if (config.getProtocol().equals(MailUtils.PROTOCOL_IMAP) || config.getProtocol().equals(MailUtils.PROTOCOL_IMAPS)) {
            if (destinationFolder != null) {
                LOG.trace("IMAP message needs to be {} to {}", moveMessage ? "moved" : "copied", destinationFolder);
                Folder destFolder = store.getFolder(destinationFolder);
                if (!destFolder.exists()) {
                    destFolder.create(Folder.HOLDS_MESSAGES);
                }
                folder.copyMessages(new Message[] { mail }, destFolder);
                if (moveMessage) {
                    mail.setFlag(Flags.Flag.DELETED, true);
                }
                LOG.trace("IMAP message {} {} to {}", mail, moveMessage ? "moved" : "copied", destinationFolder);
            }
        }
    }

    /**
     * Strategy when processing the exchange failed.
     *
     * @param mail     the mail message
     * @param exchange the exchange
     */
    protected void processRollback(Message mail, Exchange exchange) {

        String uid = (String) exchange.removeProperty(MAIL_MESSAGE_UID);

        // need to remove on rollback
        if (getEndpoint().getIdempotentRepository() != null) {
            getEndpoint().getIdempotentRepository().remove(uid);
        }

        Exception cause = exchange.getException();
        if (cause != null) {
            LOG.warn("Exchange failed, so rolling back message status: {}", exchange, cause);
        } else {
            LOG.warn("Exchange failed, so rolling back message status: {}", exchange);
        }
    }

    private void ensureIsConnected() throws MessagingException {
        MailConfiguration config = getEndpoint().getConfiguration();

        boolean connected = false;
        try {
            if (store != null && store.isConnected()) {
                connected = true;
            }
        } catch (Exception e) {
            LOG.debug("Exception while testing for is connected to MailStore: {}. Caused by: {}",
                    getEndpoint().getConfiguration().getMailStoreLogInformation(), e.getMessage(), e);
        }

        if (!connected) {
            // ensure resources get recreated on reconnection
            store = null;
            folder = null;

            if (LOG.isDebugEnabled()) {
                LOG.debug("Connecting to MailStore: {}", getEndpoint().getConfiguration().getMailStoreLogInformation());
            }
            store = sender.getSession().getStore(config.getProtocol());
            PasswordAuthentication passwordAuth = config.getPasswordAuthentication();
            store.connect(config.getHost(), config.getPort(), passwordAuth.getUserName(), passwordAuth.getPassword());

            serverCanSort = hasSortCapability(store);
        }

        if (folder == null) {
            if (LOG.isDebugEnabled()) {
                LOG.debug("Getting folder {}", config.getFolderName());
            }
            folder = store.getFolder(config.getFolderName());
            if (folder == null || !folder.exists()) {
                throw new FolderNotFoundException(folder, "Folder not found or invalid: " + config.getFolderName());
            }
        }
    }

    /**
     * Check whether the email store has the sort capability or not.
     *
     * @param  store              Email store
     * @return                    true if the store is an IMAP store and it has the store capability
     * @throws MessagingException In case capability check fails
     */
    private static boolean hasSortCapability(Store store) throws MessagingException {
        if (store instanceof IMAPStore imapStore) {
            if (imapStore.hasCapability("SORT*")) {
                return true;
            }
        }
        return false;
    }

    @Override
    public MailEndpoint getEndpoint() {
        return (MailEndpoint) super.getEndpoint();
    }

    public boolean isSkipFailedMessage() {
        return skipFailedMessage;
    }

    public void setSkipFailedMessage(boolean skipFailedMessage) {
        this.skipFailedMessage = skipFailedMessage;
    }

    public boolean isHandleFailedMessage() {
        return handleFailedMessage;
    }

    public void setHandleFailedMessage(boolean handleFailedMessage) {
        this.handleFailedMessage = handleFailedMessage;
    }
}
