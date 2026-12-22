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

import java.io.IOException;

import org.apache.camel.Exchange;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.RuntimeExchangeException;
import org.apache.camel.support.DefaultProducer;
import org.jivesoftware.smack.ConnectionListener;
import org.jivesoftware.smack.SmackException;
import org.jivesoftware.smack.XMPPConnection;
import org.jivesoftware.smack.XMPPException;
import org.jivesoftware.smack.packet.Message;
import org.jivesoftware.smack.tcp.XMPPTCPConnection;
import org.jivesoftware.smackx.muc.MucEnterConfiguration;
import org.jivesoftware.smackx.muc.MultiUserChat;
import org.jivesoftware.smackx.muc.MultiUserChatManager;
import org.jxmpp.jid.impl.JidCreate;
import org.jxmpp.jid.parts.Resourcepart;
import org.jxmpp.stringprep.XmppStringprepException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class XmppGroupChatProducer extends DefaultProducer {
    private static final Logger LOG = LoggerFactory.getLogger(XmppGroupChatProducer.class);
    private final XmppEndpoint endpoint;
    private XMPPTCPConnection connection;
    private MultiUserChat chat;
    private String room;
    // set when the connection was lost (the server removed the producer from its room), until the producer entered its
    // room again. It is set when the connection is lost, not only when it logs in again: when another consumer or
    // producer of the account, or Smack's ReconnectionManager, logs the connection in, Smack reports the connection as
    // logged in before it calls the authenticated listeners, and a message sent in between would go to the room before
    // the producer entered it again. The authenticated listener must not set it again: it can be called after the
    // producer entered its room again, and entering a room it is in already is slow and can time out.
    private volatile boolean rejoinRoom;
    private final ConnectionListener connectionListener = new ConnectionListener() {
        @Override
        public void connectionClosedOnError(Exception e) {
            rejoinRoom = true;
        }

        @Override
        public void connectionClosed() {
            rejoinRoom = true;
        }

        @Override
        public void authenticated(XMPPConnection connection, boolean resumed) {
            // a resumed stream keeps the room membership
            if (resumed) {
                rejoinRoom = false;
            }
        }
    };

    public XmppGroupChatProducer(XmppEndpoint endpoint) {
        super(endpoint);
        this.endpoint = endpoint;
    }

    @Override
    public void process(Exchange exchange) {
        if (connection == null) {
            try {
                connection = endpoint.acquireConnection(this);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RuntimeExchangeException("Interrupted while connecting to XMPP server.", exchange, e);
            } catch (Exception e) {
                throw new RuntimeExchangeException("Could not connect to XMPP server.", exchange, e);
            }
        }

        if (chat == null) {
            try {
                initializeChat();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RuntimeExchangeException("Interrupted while initializing XMPP chat.", exchange, e);
            } catch (Exception e) {
                throw new RuntimeExchangeException("Could not initialize XMPP chat.", exchange, e);
            }
        }

        Message message = chat.createMessage();
        try {
            // the server sets the from address: the user option is only the localpart of the JID, or not set
            message.setTo(JidCreate.from(room));

            endpoint.getBinding().populateXmppMessage(message, exchange);

            // make sure we are connected and logged in (the connection is shared by the consumers and producers of
            // the account, and Smack's ReconnectionManager can connect it again without logging it in yet), and in
            // the room again after the connection was lost
            this.reconnect();
            rejoinRoomIfNeeded();

            if (LOG.isDebugEnabled()) {
                LOG.debug("Sending XMPP message: {}", message.getBody());
            }
            chat.sendMessage(message);
            // must invoke nextMessage to consume the response from the server
            // otherwise the client local queue will fill up (CAMEL-1467)
            chat.pollMessage();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeExchangeException("Interrupted while sending XMPP message: " + message, exchange, e);
        } catch (Exception e) {
            throw new RuntimeExchangeException("Could not send XMPP message: " + message, exchange, e);
        }
    }

    private void reconnect() throws InterruptedException, IOException, SmackException, XMPPException {
        lock.lock();
        try {
            // the connection is shared by the consumers and producers of the account
            endpoint.reconnect(connection);
        } finally {
            lock.unlock();
        }
    }

    private void rejoinRoomIfNeeded()
            throws InterruptedException, SmackException, XMPPException, XmppStringprepException {
        lock.lock();
        try {
            if (rejoinRoom && chat != null && connection.isAuthenticated()) {
                rejoinRoom = false;
                try {
                    joinRoom();
                } catch (Exception e) {
                    // try again at the next message
                    rejoinRoom = true;
                    throw e;
                }
                LOG.info("Joined room again: {} as: {}", room, endpoint.getNickname());
            }
        } finally {
            lock.unlock();
        }
    }

    private void joinRoom() throws InterruptedException, SmackException, XMPPException, XmppStringprepException {
        String roomPassword = endpoint.getRoomPassword();
        MucEnterConfiguration.Builder mucc
                = chat.getEnterConfigurationBuilder(Resourcepart.from(endpoint.getNickname()))
                        .requestNoHistory();
        if (roomPassword != null) {
            mucc.withPassword(roomPassword);
        }
        chat.join(mucc.build());
    }

    @Override
    protected void doStart() throws Exception {
        if (connection == null) {
            try {
                connection = endpoint.acquireConnection(this);
            } catch (SmackException e) {
                if (endpoint.isTestConnectionOnStartup()) {
                    throw new RuntimeCamelException(
                            "Could not connect to XMPP server:  " + endpoint.getConnectionDescription(), e);
                } else {
                    connectAtFirstMessage(e);
                }
            } catch (IOException | XMPPException e) {
                // a failed login, for example
                if (endpoint.isTestConnectionOnStartup()) {
                    throw e;
                } else {
                    connectAtFirstMessage(e);
                }
            }
        }

        if (chat == null && connection != null) {
            try {
                initializeChat();
            } catch (SmackException | IOException | XMPPException e) {
                // the room refused the entry, for example: the first message tries again
                if (endpoint.isTestConnectionOnStartup()) {
                    throw e;
                } else {
                    LOG.warn("Could not enter the XMPP room: {} Producer will try again at the first message.",
                            e.getMessage());
                }
            }
        }

        super.doStart();
    }

    private void connectAtFirstMessage(Exception e) {
        LOG.warn("Could not connect to XMPP server. {}  Producer will attempt lazy connection when needed.", e.getMessage());
    }

    protected void initializeChat()
            throws InterruptedException, SmackException, XMPPException, XmppStringprepException {
        lock.lock();
        try {
            if (chat == null) {
                room = endpoint.resolveRoom(connection);
                MultiUserChatManager chatManager = MultiUserChatManager.getInstanceFor(connection);
                chat = chatManager.getMultiUserChat(JidCreate.entityBareFrom(room));
                // the connection is logged in: a login from now on comes after the connection was lost
                connection.addConnectionListener(connectionListener);
                rejoinRoom = false;
                try {
                    joinRoom();
                } catch (Exception e) {
                    // the next message tries again
                    rejoinRoom = true;
                    throw e;
                }
                LOG.info("Joined room: {} as: {}", room, endpoint.getNickname());
            }
        } finally {
            lock.unlock();
        }
    }

    @Override
    protected void doStop() throws Exception {
        try {
            if (chat != null) {
                LOG.info("Leaving room: {}", room);
                chat.leave();
            }
        } finally {
            chat = null;
            rejoinRoom = false;
            // also when leaving failed: the connection is down, or Smack no longer has us in the room
            if (connection != null) {
                connection.removeConnectionListener(connectionListener);
                // the connection is shared with the other consumers and producers of the account
                endpoint.releaseConnection(this);
            }
            connection = null;
        }

        super.doStop();
    }

    // Properties
    // -------------------------------------------------------------------------

    public String getRoom() {
        return room;
    }

}
