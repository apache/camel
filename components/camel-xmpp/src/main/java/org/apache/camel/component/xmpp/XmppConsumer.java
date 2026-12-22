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
package org.apache.camel.component.xmpp;

import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.util.URISupport;
import org.jivesoftware.smack.ConnectionListener;
import org.jivesoftware.smack.MessageListener;
import org.jivesoftware.smack.SmackException;
import org.jivesoftware.smack.StanzaListener;
import org.jivesoftware.smack.XMPPConnection;
import org.jivesoftware.smack.chat2.Chat;
import org.jivesoftware.smack.chat2.ChatManager;
import org.jivesoftware.smack.chat2.IncomingChatMessageListener;
import org.jivesoftware.smack.filter.AndFilter;
import org.jivesoftware.smack.filter.FromTypeFilter;
import org.jivesoftware.smack.filter.MessageTypeFilter;
import org.jivesoftware.smack.filter.MessageWithBodiesFilter;
import org.jivesoftware.smack.filter.NotFilter;
import org.jivesoftware.smack.filter.OrFilter;
import org.jivesoftware.smack.filter.StanzaExtensionFilter;
import org.jivesoftware.smack.filter.StanzaFilter;
import org.jivesoftware.smack.filter.StanzaTypeFilter;
import org.jivesoftware.smack.packet.Message;
import org.jivesoftware.smack.packet.Presence;
import org.jivesoftware.smack.packet.Stanza;
import org.jivesoftware.smack.tcp.XMPPTCPConnection;
import org.jivesoftware.smackx.muc.MucEnterConfiguration;
import org.jivesoftware.smackx.muc.MultiUserChat;
import org.jivesoftware.smackx.muc.MultiUserChatException;
import org.jivesoftware.smackx.muc.MultiUserChatManager;
import org.jivesoftware.smackx.xhtmlim.packet.XHTMLExtension;
import org.jxmpp.jid.EntityBareJid;
import org.jxmpp.jid.impl.JidCreate;
import org.jxmpp.jid.parts.Resourcepart;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A {@link org.apache.camel.Consumer Consumer} which listens to XMPP packets
 */
public class XmppConsumer extends DefaultConsumer implements IncomingChatMessageListener, MessageListener, StanzaListener {

    private static final Logger LOG = LoggerFactory.getLogger(XmppConsumer.class);

    // the messages that Smack's ChatManager passes to its incoming listeners (its INCOMING_MESSAGE_FILTER)
    private static final StanzaFilter CHAT_MESSAGE_FILTER = new AndFilter(
            MessageTypeFilter.NORMAL_OR_CHAT,
            new OrFilter(
                    MessageWithBodiesFilter.INSTANCE,
                    new StanzaExtensionFilter(XHTMLExtension.ELEMENT, XHTMLExtension.NAMESPACE)),
            FromTypeFilter.ENTITY_FULL_JID);

    private final XmppEndpoint endpoint;
    private MultiUserChat muc;
    // set when the connection logged in again after it was lost, until the consumer entered its room again
    private volatile boolean rejoinRoom;
    // the connection logs in again after it was lost: by the connection monitor of this consumer, or by Smack's
    // ReconnectionManager (enabled by the component), whichever connects first
    private final ConnectionListener connectionListener = new ConnectionListener() {
        @Override
        public void authenticated(XMPPConnection connection, boolean resumed) {
            if (!resumed) {
                loggedInAgain();
            }
        }
    };
    private ChatManager chatManager;
    // the participant whose chat messages are routed, or null to route the chat messages of every sender
    private volatile EntityBareJid participantJid;
    // package-private for tests
    XMPPTCPConnection connection;
    private volatile ScheduledExecutorService scheduledExecutor;
    // the failed attempts of the delayed start (in the connection poller thread)
    private int delayedStartFailures;
    // the start subscribes and starts its connection monitor under this lock, after it checked that the consumer is not
    // stopping, and the stop takes it before it releases the connection: the stop waits for a delayed start that is
    // subscribing, and a delayed start that got the connection after the stop began gives it back
    private final Object startLock = new Object();

    public XmppConsumer(XmppEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
        this.endpoint = endpoint;
    }

    @Override
    protected void doStart() throws Exception {
        XMPPTCPConnection acquired;
        try {
            acquired = endpoint.acquireConnection(this);
        } catch (SmackException e) {
            if (endpoint.isTestConnectionOnStartup()) {
                throw new RuntimeCamelException("Could not connect to XMPP server.", e);
            }
            startLater(e);
            return;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw e;
        } catch (Exception e) {
            // a failed login, for example
            if (endpoint.isTestConnectionOnStartup()) {
                throw e;
            }
            startLater(e);
            return;
        }

        synchronized (startLock) {
            if (!isRunAllowed()) {
                releaseStoppedStart();
                return;
            }
            connection = acquired;
            if (endpoint.isTestConnectionOnStartup()) {
                subscribe();
                super.doStart();
            } else {
                try {
                    subscribe();
                    super.doStart();
                } catch (InterruptedException e) {
                    releaseFailedStart();
                    Thread.currentThread().interrupt();
                    throw e;
                } catch (Exception e) {
                    // a refused room entry, for example: the delayed start tries again from the beginning
                    releaseFailedStart();
                    startLater(e);
                    return;
                }
            }
            startRobustConnectionMonitor();
        }
    }

    /**
     * The first start failed with testConnectionOnStartup=false: the delayed start tries again, as it does after any
     * failure.
     */
    private void startLater(Exception e) {
        LOG.warn(e.getMessage());
        if (getExceptionHandler() != null) {
            getExceptionHandler().handleException(e.getMessage(), e);
        }
        scheduleDelayedStart();
    }

    /**
     * Gives back the connection that a start got after the consumer began to stop: the stop had no connection to
     * release yet (a delayed start waits for the account's lock while another consumer or producer of the account
     * connects or logs in).
     */
    private void releaseStoppedStart() {
        LOG.debug("The XMPP consumer was stopped while it was starting. Releasing its connection.");
        endpoint.releaseConnection(this);
    }

    /**
     * Listens on the acquired connection, and enters the room when the endpoint has one.
     */
    private void subscribe() throws Exception {
        if (endpoint.getRoom() == null && endpoint.hasParticipant()) {
            // the chat manager of the account passes the chat messages of every sender to every consumer of the account
            participantJid = JidCreate.entityBareFrom(endpoint.resolveParticipant(connection));
        }
        chatManager = ChatManager.getInstanceFor(connection);
        chatManager.addIncomingListener(this);

        if (endpoint.isPubsub()) {
            //xep-0060: pubsub#notification_type can be 'headline' or 'normal'
            OrFilter pubsubPacketFilter = new OrFilter();
            pubsubPacketFilter.addFilter(MessageTypeFilter.HEADLINE);
            pubsubPacketFilter.addFilter(MessageTypeFilter.NORMAL);
            // the chat manager routes the normal messages with a body (or XHTML) from a full JID already, with the
            // participant filter: route each message only once
            connection.addSyncStanzaListener(this, new AndFilter(pubsubPacketFilter, new NotFilter(CHAT_MESSAGE_FILTER)));
        }

        if (endpoint.getRoom() == null) {
            chatManager.chatWith(JidCreate.entityBareFrom(endpoint.resolveParticipant(connection)));
        } else {
            // add the presence packet listener to the connection so we only get packets that concerns us
            // we must add the listener before creating the muc

            final AndFilter packetFilter = new AndFilter(new StanzaTypeFilter(Presence.class));
            connection.addSyncStanzaListener(this, packetFilter);
            MultiUserChatManager mucm = MultiUserChatManager.getInstanceFor(connection);
            muc = mucm.getMultiUserChat(JidCreate.entityBareFrom(endpoint.resolveRoom(connection)));
            muc.addMessageListener(this);
            joinRoom();
            LOG.info("Joined room: {} as: {}", muc.getRoom(), endpoint.getNickname());
        }

        connection.addConnectionListener(connectionListener);
    }

    protected void scheduleDelayedStart() {
        delayedStartFailures = 0;
        if (scheduleDelayedStartAttempt()) {
            LOG.info("Delaying XMPP consumer startup for endpoint {}. Trying again in {} seconds.",
                    URISupport.sanitizeUri(endpoint.getEndpointUri()), endpoint.getConnectionPollDelay());
        }
    }

    /**
     * Schedules the next attempt of the delayed start, unless the consumer is stopping: under startLock, so that no
     * attempt (and no new executor) is created after the stop shut the executor down.
     */
    private boolean scheduleDelayedStartAttempt() {
        synchronized (startLock) {
            if (!isRunAllowed()) {
                LOG.debug("Not trying again to start the XMPP consumer, as it is stopping.");
                return false;
            }
            try {
                getExecutor().schedule(this::delayedStart, endpoint.getConnectionPollDelay(), TimeUnit.SECONDS);
            } catch (RejectedExecutionException e) {
                LOG.debug("Not trying again to start the XMPP consumer, as it is stopping.");
                return false;
            }
            return true;
        }
    }

    /**
     * Starts the consumer in the connection poller thread when the start could not connect to the server
     * (testConnectionOnStartup=false). Every failure is tried again after connectionPollDelay until the consumer is
     * stopped: a server can be reachable before it accepts logins (a temporary authentication failure) or before its
     * rooms can be entered, and nothing else starts the consumer (the connection monitor is only started at the end of
     * a successful start). The first failure is logged at WARN and passed to the exception handler, the next ones are
     * logged at DEBUG.
     */
    private void delayedStart() {
        try {
            XMPPTCPConnection acquired = endpoint.acquireConnection(this);
            synchronized (startLock) {
                if (!isRunAllowed()) {
                    releaseStoppedStart();
                    return;
                }
                connection = acquired;
                try {
                    subscribe();
                    super.doStart();
                } catch (Throwable e) {
                    // release what this attempt acquired, under startLock so that a stop waiting for it finds nothing
                    // of it left: the next attempt starts again from the beginning, and a consumer that is not started
                    // must not keep the account's connection
                    releaseFailedStart();
                    throw e;
                }
                // once the start succeeded: a failed attempt must not leave a monitor running on the released connection
                startRobustConnectionMonitor();
            }
            if (delayedStartFailures > 0) {
                LOG.info("Started the XMPP consumer for endpoint {} after {} failed attempts.",
                        URISupport.sanitizeUri(endpoint.getEndpointUri()), delayedStartFailures);
            }
        } catch (VirtualMachineError e) {
            throw e;
        } catch (Throwable e) {
            // a failed acquireConnection released the consumer from the connection's users itself, and a failed
            // subscribe() released what it got before it was thrown here
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            if (!isRunAllowed()) {
                LOG.debug("Not trying again to start the XMPP consumer, as it is stopping: {}", e.toString());
                return;
            }
            String uri = URISupport.sanitizeUri(endpoint.getEndpointUri());
            if (++delayedStartFailures == 1) {
                LOG.warn("Could not start the XMPP consumer for endpoint {}. Trying again every {} seconds.", uri,
                        endpoint.getConnectionPollDelay(), e);
                if (getExceptionHandler() != null) {
                    getExceptionHandler().handleException("Could not start the XMPP consumer for endpoint " + uri, e);
                }
            } else {
                LOG.debug("Could not start the XMPP consumer for endpoint {} ({} attempts). Trying again in {} seconds.",
                        uri, delayedStartFailures, endpoint.getConnectionPollDelay(), e);
            }
            scheduleDelayedStartAttempt();
        }
    }

    private void releaseFailedStart() {
        try {
            if (connection != null) {
                connection.removeConnectionListener(connectionListener);
            }
            if (muc != null) {
                muc.removeMessageListener(this);
                muc = null;
            }
        } finally {
            releaseConnection();
        }
    }

    private void startRobustConnectionMonitor() {
        Runnable connectionCheckRunnable = new Runnable() {
            @Override
            public void run() {
                try {
                    checkConnection();
                } catch (Exception e) {
                    LOG.warn("Ignoring an exception caught in the connection poller thread.", e);
                }
            }
        };
        // background thread to detect and repair lost connections
        getExecutor().scheduleAtFixedRate(connectionCheckRunnable, endpoint.getConnectionPollDelay(),
                endpoint.getConnectionPollDelay(), TimeUnit.SECONDS);
    }

    /**
     * Connects and logs in the connection again when it was lost, and enters the room again when needed. The connection
     * is shared by the consumers and producers of the account, so it is connected and logged in again under the
     * account's lock, as the producers do ({@link XmppEndpoint#reconnect(XMPPTCPConnection)}). Smack's
     * ReconnectionManager can connect and log in the same connection at the same time: whichever comes second gets
     * AlreadyConnectedException or AlreadyLoggedInException, which only means that the other one did it.
     * Package-private for tests.
     */
    void checkConnection() throws Exception {
        if (!connection.isConnected()) {
            LOG.info("Attempting to reconnect to: {}", XmppEndpoint.getConnectionMessage(connection));
        }
        if (!connection.isConnected() || !connection.isAuthenticated()) {
            // connecting again does not log in: the server delivers nothing to the connection until it logs in again
            // (Smack's ReconnectionManager only logs in when its attempt found the connection not connected). A login
            // calls authenticated, which enters the room again
            try {
                endpoint.reconnect(connection);
            } catch (SmackException e) {
                LOG.warn("Connection to XMPP server failed. Will try to reconnect later again.", e);
                return;
            }
        }
        rejoinRoomIfNeeded();
    }

    /**
     * Called when the connection logged in again after it was lost, by whoever connected it again.
     */
    private void loggedInAgain() {
        LOG.info("Logged in again to: {}", XmppEndpoint.getConnectionMessage(connection));
        if (muc != null) {
            // the server removed the consumer from its room when the connection was lost. Enter it again in the thread of
            // the connection monitor, not in the thread that logged in; the monitor also tries again if it fails
            rejoinRoom = true;
            ScheduledExecutorService executor = scheduledExecutor;
            if (executor != null && !executor.isShutdown()) {
                executor.execute(() -> {
                    try {
                        rejoinRoomIfNeeded();
                    } catch (Exception e) {
                        LOG.warn("Could not enter the room again. Will try again at the next connection check.", e);
                    }
                });
            }
        }
    }

    private void rejoinRoomIfNeeded() throws Exception {
        if (rejoinRoom && muc != null && connection.isAuthenticated()) {
            joinRoom();
            rejoinRoom = false;
            LOG.info("Joined room again: {} as: {}", muc.getRoom(), endpoint.getNickname());
        }
    }

    private void joinRoom() throws Exception {
        MucEnterConfiguration.Builder mucc = muc.getEnterConfigurationBuilder(Resourcepart.from(endpoint.getNickname()))
                .requestNoHistory();
        String roomPassword = endpoint.getRoomPassword();
        if (roomPassword != null) {
            mucc.withPassword(roomPassword);
        }
        muc.join(mucc.build());
    }

    private ScheduledExecutorService getExecutor() {
        if (this.scheduledExecutor == null) {
            scheduledExecutor = getEndpoint().getCamelContext().getExecutorServiceManager()
                    .newSingleThreadScheduledExecutor(this, "connectionPoll");
        }
        return scheduledExecutor;
    }

    @Override
    protected void doStop() throws Exception {
        // stop scheduler first: this cancels a pending delayed start and interrupts a running one
        shutdownExecutor();
        synchronized (startLock) {
            // waits for a delayed start that was subscribing when the stop began (it started its connection monitor on
            // a new executor); a delayed start that gets here later sees that the consumer is stopping
            shutdownExecutor();
        }
        super.doStop();

        if (connection != null) {
            connection.removeConnectionListener(connectionListener);
        }

        if (muc != null) {
            LOG.info("Leaving room: {}", muc.getRoom());
            muc.removeMessageListener(this);
            try {
                muc.leave();
            } finally {
                muc = null;
                // also when leaving failed: the connection is down, or Smack no longer has us in the room
                releaseConnection();
            }
        }
        releaseConnection();
    }

    private void shutdownExecutor() {
        ScheduledExecutorService executor = scheduledExecutor;
        if (executor != null) {
            getEndpoint().getCamelContext().getExecutorServiceManager().shutdownNow(executor);
            scheduledExecutor = null;
        }
    }

    private void releaseConnection() {
        if (connection != null) {
            // the connection is shared with the other consumers and producers of the account: stop listening on it,
            // and release it (it is closed when nobody uses it any more)
            if (chatManager != null) {
                chatManager.removeIncomingListener(this);
                chatManager = null;
            }
            connection.removeSyncStanzaListener(this);
            endpoint.releaseConnection(this);
            connection = null;
        }
    }

    @Override
    public void newIncomingMessage(EntityBareJid from, Message message, Chat chat) {
        EntityBareJid participant = participantJid;
        if (participant != null && !participant.equals(from)) {
            LOG.trace("Ignoring XMPP chat message for {} from {}, which is not the participant {}",
                    endpoint.getUser(), from, participant);
            return;
        }
        processMessage(message);
    }

    @Override
    public void processMessage(Message message) {
        processMessage(null, message);
    }

    @Override
    public void processStanza(Stanza stanza) throws SmackException.NotConnectedException, InterruptedException {
        if (stanza instanceof Message) {
            processMessage((Message) stanza);
        }
    }

    public void processMessage(Chat chat, Message message) {
        if (LOG.isDebugEnabled()) {
            LOG.debug("Received XMPP message for {} from {} : {}",
                    endpoint.getUser(), message.getFrom(), message.getBody());
        }

        Exchange exchange = createExchange(message);
        try {
            if (endpoint.isDoc()) {
                exchange.getIn().setHeader(XmppConstants.DOC_HEADER, message);
            }
            getProcessor().process(exchange);
        } catch (Exception e) {
            exchange.setException(e);
        } finally {
            if (exchange.getException() != null) {
                getExceptionHandler().handleException("Error processing exchange", exchange, exchange.getException());
            }
            releaseExchange(exchange, false);

            // must remove message from muc to avoid messages stacking up and causing OutOfMemoryError
            // pollMessage is a non blocking method
            // (see http://issues.igniterealtime.org/browse/SMACK-129)
            if (muc != null) {
                try {
                    muc.pollMessage();
                } catch (MultiUserChatException.MucNotJoinedException e) {
                    LOG.debug("Error while polling message from MultiUserChat. This exception will be ignored.", e);
                } catch (Exception e) {
                    // ignore others
                }
            }
        }
    }

    private Exchange createExchange(Stanza packet) {
        Exchange exchange = createExchange(false);
        exchange.setProperty(Exchange.BINDING, endpoint.getBinding());
        exchange.setIn(new XmppMessage(exchange, packet));
        return exchange;
    }

}
