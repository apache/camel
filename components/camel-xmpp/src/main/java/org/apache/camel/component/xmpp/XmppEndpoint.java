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
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.spi.HeaderFilterStrategyAware;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.DefaultHeaderFilterStrategy;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.jivesoftware.smack.ConnectionConfiguration;
import org.jivesoftware.smack.SmackException;
import org.jivesoftware.smack.XMPPConnection;
import org.jivesoftware.smack.XMPPException;
import org.jivesoftware.smack.XMPPException.XMPPErrorException;
import org.jivesoftware.smack.packet.StanzaError;
import org.jivesoftware.smack.packet.StanzaError.Condition;
import org.jivesoftware.smack.tcp.XMPPTCPConnection;
import org.jivesoftware.smack.tcp.XMPPTCPConnectionConfiguration;
import org.jivesoftware.smackx.iqregister.AccountManager;
import org.jivesoftware.smackx.muc.MultiUserChatManager;
import org.jxmpp.jid.DomainBareJid;
import org.jxmpp.jid.parts.Localpart;
import org.jxmpp.jid.parts.Resourcepart;
import org.jxmpp.stringprep.XmppStringprepException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Send and receive XMPP (Jabber) messages, in private chats and in multi-user chat rooms.
 */
@UriEndpoint(firstVersion = "1.0", scheme = "xmpp", title = "XMPP", syntax = "xmpp:host:port/participant",
             alternativeSyntax = "xmpp:user:password@host:port/participant",
             category = { Category.CHAT, Category.MESSAGING }, headersClass = XmppConstants.class)
@BodyTypes(consumerOut = @BodyType(value = { Carrier.TEXT, Carrier.POJO },
                                   byOption = @BodyType.When(option = "doc", value = "true", carriers = Carrier.POJO,
                                                             javaType = "org.jivesoftware.smack.packet.Message"),
                                   description = "The text of the chat message; the Smack Message when it has no body"
                                                 + " text, such as a pubsub notification. With doc, the Smack Message. The"
                                                 + " subject, thread and sender are in the CamelXmpp* headers"),
           producerIn = @BodyType(value = Carrier.ANY,
                                  byOption = {
                                          @BodyType.When(option = "doc", value = "true", carriers = Carrier.POJO),
                                          @BodyType.When(option = "pubsub", value = "true", carriers = Carrier.POJO,
                                                         javaType = "org.jivesoftware.smackx.pubsub.packet.PubSub") },
                                  description = "The body is converted to text and sent as the chat message (a Map or a"
                                                + " POJO as its toString); the headers become message properties. Without a"
                                                + " room, doc sends a Smack Stanza (or an array of them) and pubsub a Smack"
                                                + " PubSub packet as they are; another body fails"),
           producerOut = @BodyType(value = Carrier.UNCHANGED))
public class XmppEndpoint extends DefaultEndpoint implements HeaderFilterStrategyAware, EndpointServiceLocation {

    private static final Logger LOG = LoggerFactory.getLogger(XmppEndpoint.class);

    private XmppBinding binding;

    @UriPath(description = "The host name or IP address of the XMPP server. It is also the XMPP domain when the serviceName"
                           + " option is not set. Not used when the connectionConfig option is set.")
    @Metadata(required = true)
    private String host;
    @UriPath(defaultValue = "5222",
             description = "The TCP port of the XMPP server for client connections. Not used when the connectionConfig option"
                           + " is set.")
    private int port;
    @UriPath(label = "common",
             description = "The JID (Jabber ID) of the person to chat with: the producer sends the chat messages to it, and the"
                           + " consumer routes only the chat messages from it (or of every sender, without a participant). The"
                           + " XMPP domain of the server is added to a name without a domain. The room option takes precedence"
                           + " over this option.")
    private String participant;
    @UriParam(label = "security", security = "secret",
              description = "The user name to log in with: the localpart of the JID, without the domain. It can also be set in"
                            + " the user info of the URI. If not set, the connection logs in anonymously (SASL ANONYMOUS); a"
                            + " connectionConfig must then enable it with performSaslAnonymousAuthentication().")
    private String user;
    @UriParam(label = "security", security = "secret",
              description = "The password of the user. It can also be set in the user info of the URI, as user:password. With"
                            + " createAccount, it is also the password of the new account.")
    private String password;
    @UriParam(label = "common,advanced", defaultValue = "Camel",
              description = "The resource part of the full JID (the part after the slash) that the connection logs in with. Used"
                            + " only when the user option is set.")
    private String resource = "Camel";
    @UriParam(label = "common", defaultValue = "true",
              description = "Whether to log in as the user after connecting. Used only when the user option is set; without a"
                            + " user, the connection always logs in anonymously. If false, the connection is not logged in,"
                            + " so it can neither send nor receive messages.")
    private boolean login = true;
    @UriParam(label = "common,advanced",
              description = "Whether to register the user as a new account on the server (XEP-0077 In-Band Registration),"
                            + " with the user and password options, before logging in. The registration is done for each new"
                            + " connection: when the account exists already, the connection logs in to it, and when the server"
                            + " refuses the registration for another reason, the connection fails. The account is only created over a secure (TLS)"
                            + " connection.")
    private boolean createAccount;
    @UriParam(label = "common",
              description = "The XEP-0045 Multi-User Chat room to enter, as a room JID with the domain of the chat service, for"
                            + " example conference.jabber.org. A name without a domain is completed with the first Multi-User"
                            + " Chat service that the server announces."
                            + " The producer sends the messages to the room, and the consumer routes the messages of the room"
                            + " and the chat messages of every sender.")
    private String room;
    @UriParam(label = "security", security = "secret",
              description = "The password to enter a password-protected room.")
    private String roomPassword;
    @UriParam(label = "common",
              description = "The nickname to enter the room with. Used only with the room option. If not set, the user option is"
                            + " used, so it is required with a room when the user option is not set.")
    private String nickname;
    @UriParam(label = "common",
              description = "The XMPP domain of the server (its service name), for example example.org when the host is"
                            + " xmpp.example.org. If not set, the host option is used. Not used when the connectionConfig"
                            + " option is set.")
    private String serviceName;
    @UriParam(label = "common",
              description = "Whether to work with XEP-0060 Publish-Subscribe. The consumer also routes the messages of type"
                            + " headline and normal, such as pubsub event notifications, and the producer, without a room,"
                            + " sends the body as a Smack PubSub packet. Setting it to true also sets the doc option to true.")
    private boolean pubsub;
    @UriParam(label = "common",
              description = "Whether the consumer puts the received Smack Message (org.jivesoftware.smack.packet.Message) in"
                            + " the body and in the CamelXmppDoc header, instead of the text of the message. The producer,"
                            + " without a room or pubsub, sends the body as it is: a Smack Stanza or an array of them.")
    private boolean doc;
    @UriParam(label = "common", defaultValue = "true",
              description = "Whether the consumer and the chat and room producers connect to the XMPP server when they start,"
                            + " so that a server that cannot be reached, a failed login or a refused room entry fails the start."
                            + " If false, such a producer connects (and enters its room) at the first message, and the consumer"
                            + " tries again every connectionPollDelay seconds until it is started. The doc and pubsub producers"
                            + " always connect at the first message.")
    private boolean testConnectionOnStartup = true;
    @UriParam(label = "consumer", defaultValue = "10",
              description = "The delay in seconds between the checks of the consumer's connection, which connect and log in"
                            + " again a lost connection and enter the room again. It is also the delay between the attempts of"
                            + " a consumer that could not connect at startup (testConnectionOnStartup=false).")
    private int connectionPollDelay = 10;
    @UriParam(label = "filter",
              description = "To use a custom HeaderFilterStrategy to filter the headers. The producer adds the headers that"
                            + " pass as Jive properties to the XMPP message (the subject and language headers set the subject"
                            + " and language of the message), and the consumer turns the Jive properties of a received message"
                            + " into headers.")
    private HeaderFilterStrategy headerFilterStrategy = new DefaultHeaderFilterStrategy();
    @UriParam(label = "advanced",
              description = "To use a custom Smack connection configuration, which must be an"
                            + " org.jivesoftware.smack.tcp.XMPPTCPConnectionConfiguration (XMPP over TCP), for example to change"
                            + " the TLS or SASL settings. When set, the host, port and serviceName options are not used to"
                            + " connect. Endpoints share a connection only when they refer to the same instance.")
    private ConnectionConfiguration connectionConfig;

    public XmppEndpoint() {
    }

    public XmppEndpoint(String uri, XmppComponent component) {
        super(uri, component);
    }

    @Override
    public String getServiceUrl() {
        return host + ":" + port;
    }

    @Override
    public String getServiceProtocol() {
        return "xmpp";
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (user != null) {
            return Map.of("username", user);
        }
        return null;
    }

    @Override
    public Producer createProducer() throws Exception {
        if (room != null) {
            checkNickname();
            return createGroupChatProducer();
        } else {
            if (isPubsub()) {
                return createPubSubProducer();
            }
            if (isDoc()) {
                return createDirectProducer();
            }
            if (getParticipant() == null) {
                throw new IllegalArgumentException("No room or participant configured on this endpoint: " + this);
            }
            return createPrivateChatProducer(getParticipant());
        }
    }

    public Producer createGroupChatProducer() {
        return new XmppGroupChatProducer(this);
    }

    public Producer createPrivateChatProducer(String participant) {
        return new XmppPrivateChatProducer(this, participant);
    }

    public Producer createDirectProducer() {
        return new XmppDirectProducer(this);
    }

    public Producer createPubSubProducer() {
        return new XmppPubSubProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        if (room != null) {
            checkNickname();
        }
        XmppConsumer answer = new XmppConsumer(this, processor);
        configureConsumer(answer);
        return answer;
    }

    private void checkNickname() {
        if (ObjectHelper.isEmpty(getNickname())) {
            throw new IllegalArgumentException(
                    "The nickname option must be set to enter the room " + room + " without the user option: " + this);
        }
    }

    @Override
    protected String createEndpointUri() {
        return "xmpp://" + host + ":" + port + "/" + getParticipant() + "?serviceName=" + serviceName;
    }

    /**
     * Gets the connection of this endpoint's account for the given consumer or producer. The endpoints of one account
     * share its connection (a server keeps one session per account and resource); each endpoint keeps its own
     * participant, room and other settings. Release it with {@link #releaseConnection(Object)} when the consumer or
     * producer stops: the connection is closed when no consumer or producer of the account uses it any more.
     */
    public XMPPTCPConnection acquireConnection(Object user)
            throws InterruptedException, IOException, SmackException, XMPPException {
        return getComponent().acquireConnection(this, user);
    }

    /**
     * Connects and logs in the given connection, acquired with {@link #acquireConnection(Object)}, again when it is not
     * connected or not logged in; safe when other consumers or producers of the account do the same at the same time.
     */
    public void reconnect(XMPPTCPConnection connection)
            throws InterruptedException, IOException, SmackException, XMPPException {
        getComponent().reconnect(this, connection);
    }

    /**
     * Releases the connection that the given consumer or producer acquired with {@link #acquireConnection(Object)}.
     */
    public void releaseConnection(Object user) {
        getComponent().releaseConnection(this, user);
    }

    /**
     * The settings that make up the connection of an account: the endpoints with the same settings share a connection.
     * Smack's {@code ConnectionConfiguration} does not implement {@code equals()}, so endpoints that set the
     * {@code connectionConfig} option share a connection only when they refer to the same instance (for example the
     * same bean in the registry).
     */
    List<Object> getConnectionKey() {
        return Arrays.asList(host, port == 0 ? 5222 : port, serviceName, user, password, resource, login, connectionConfig);
    }

    /**
     * Creates a new connection, connected and logged in. The consumers and producers use the connection of the account
     * instead, see {@link #acquireConnection(Object)}.
     */
    public XMPPTCPConnection createConnection()
            throws InterruptedException, IOException, SmackException, XMPPException {
        lock.lock();
        try {
            LOG.trace("Creating new connection ...");
            XMPPTCPConnection newConnection = createConnectionInternal();
            boolean created = false;
            try {
                newConnection.connect();

                newConnection.addSyncStanzaListener(new XmppLogger("INBOUND"), stanza -> true);
                newConnection.addSyncStanzaListener(new XmppLogger("OUTBOUND"), stanza -> true);

                if (!newConnection.isAuthenticated()) {
                    if (user != null && createAccount) {
                        createAccount(newConnection);
                    }
                    login(newConnection);
                }

                // okay new connection was created successfully
                LOG.debug("Created new connection successfully: {}", newConnection);
                created = true;
                return newConnection;
            } finally {
                if (!created) {
                    // nobody else has the connection to close it: Smack keeps a connection whose login failed open
                    // (its socket, reader and writer threads), so that the caller can log in again
                    newConnection.instantShutdown();
                }
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Registers the user as a new account. The registration is done for each new connection, so an account that exists
     * already (the server answers with a conflict error) is not an error: the connection logs in to it.
     */
    private void createAccount(XMPPTCPConnection connection)
            throws InterruptedException, SmackException, XMPPException, XmppStringprepException {
        AccountManager accountManager = AccountManager.getInstance(connection);
        try {
            accountManager.createAccount(Localpart.from(user), password);
            LOG.debug("Created the XMPP account: {} on connection: {}", user, getConnectionMessage(connection));
        } catch (XMPPErrorException e) {
            if (e.getStanzaError() == null || e.getStanzaError().getCondition() != Condition.conflict) {
                throw e;
            }
            LOG.debug("The XMPP account: {} exists already on connection: {}", user, getConnectionMessage(connection));
        }
    }

    /**
     * Logs the connection in: as the configured user, or anonymously. A connection that was lost and is connected again
     * must log in again before the server delivers anything to it.
     */
    public void login(XMPPTCPConnection connection)
            throws InterruptedException, IOException, SmackException, XMPPException {
        if (user != null) {
            if (LOG.isDebugEnabled()) {
                LOG.debug("Logging in to XMPP as user: {} on connection: {}", user, getConnectionMessage(connection));
            }
            if (password == null) {
                LOG.warn("No password configured for user: {} on connection: {}", user, getConnectionMessage(connection));
            }
            if (login) {
                if (resource != null) {
                    connection.login(user, password, Resourcepart.from(resource));
                } else {
                    connection.login(user, password);
                }
            }
        } else {
            if (LOG.isDebugEnabled()) {
                LOG.debug("Logging in anonymously to XMPP on connection: {}", getConnectionMessage(connection));
            }
            connection.login();
        }
        // presence is not needed to be sent after login
    }

    private XMPPTCPConnection createConnectionInternal() throws UnknownHostException, XmppStringprepException {
        if (connectionConfig != null) {
            return new XMPPTCPConnection(ObjectHelper.cast(XMPPTCPConnectionConfiguration.class, connectionConfig));
        }

        if (port == 0) {
            port = 5222;
        }
        return new XMPPTCPConnection(createConnectionConfiguration());
    }

    /**
     * The configuration of a new connection, when the connectionConfig option is not set. Without a user, the
     * connection logs in anonymously. Package-private for tests.
     */
    XMPPTCPConnectionConfiguration createConnectionConfiguration() throws UnknownHostException, XmppStringprepException {
        String sName = getServiceName() == null ? host : getServiceName();
        XMPPTCPConnectionConfiguration.Builder builder = XMPPTCPConnectionConfiguration.builder()
                .setHostAddress(InetAddress.getByName(host))
                .setPort(port)
                .setXmppDomain(sName);
        if (user == null) {
            // Smack logs in without a user name only with SASL ANONYMOUS enabled
            builder.performSaslAnonymousAuthentication();
        }
        return builder.build();
    }

    /**
     * If there is no "@" symbol in the participant, find the service domain JID and return the fully qualified JID for
     * the participant as user@server.domain
     */
    public String resolveParticipant(XMPPConnection connection) {
        String participant = getParticipant();

        if (participant.indexOf('@', 0) != -1) {
            return participant;
        }

        return participant + "@" + connection.getXMPPServiceDomain().toString();
    }

    /*
     * If there is no "@" symbol in the room, find the chat service JID and
     * return fully qualified JID for the room as room@conference.server.domain
     */
    public String resolveRoom(XMPPConnection connection) throws InterruptedException, SmackException, XMPPException {
        StringHelper.notEmpty(room, "room");

        if (room.indexOf('@', 0) != -1) {
            return room;
        }

        MultiUserChatManager multiUserChatManager = MultiUserChatManager.getInstanceFor(connection);
        List<DomainBareJid> xmppServiceDomains = multiUserChatManager.getMucServiceDomains();
        if (xmppServiceDomains.isEmpty()) {
            throw new XMPPErrorException(
                    null,
                    StanzaError.from(Condition.item_not_found,
                            "Cannot find any XMPPServiceDomain by MultiUserChatManager on connection: "
                                                               + getConnectionMessage(connection))
                            .build());
        }

        return room + "@" + xmppServiceDomains.iterator().next();
    }

    public String getConnectionDescription() {
        return host + ":" + port + "/" + serviceName;
    }

    public static String getConnectionMessage(XMPPConnection connection) {
        return connection.getHost() + ":" + connection.getPort() + "/" + connection.getXMPPServiceDomain();
    }

    public String getChatId() {
        return "Chat:" + getParticipant() + ":" + getUser();
    }

    // Properties
    // -------------------------------------------------------------------------
    public XmppBinding getBinding() {
        if (binding == null) {
            binding = new XmppBinding(headerFilterStrategy);
        }
        return binding;
    }

    /**
     * Sets the binding used to convert from a Camel message to and from an XMPP message
     */
    public void setBinding(XmppBinding binding) {
        this.binding = binding;
    }

    public String getHost() {
        return host;
    }

    /**
     * The host name or IP address of the XMPP server. It is also the XMPP domain when the serviceName option is not
     * set. Not used when the connectionConfig option is set.
     */
    public void setHost(String host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    /**
     * The TCP port of the XMPP server for client connections. Not used when the connectionConfig option is set.
     */
    public void setPort(int port) {
        this.port = port;
    }

    public String getUser() {
        return user;
    }

    /**
     * The user name to log in with: the localpart of the JID, without the domain. It can also be set in the user info
     * of the URI. If not set, the connection logs in anonymously (SASL ANONYMOUS); a connectionConfig must then enable
     * it with performSaslAnonymousAuthentication().
     */
    public void setUser(String user) {
        this.user = user;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password of the user. It can also be set in the user info of the URI, as user:password. With createAccount,
     * it is also the password of the new account.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getResource() {
        return resource;
    }

    /**
     * The resource part of the full JID (the part after the slash) that the connection logs in with. Used only when the
     * user option is set.
     */
    public void setResource(String resource) {
        this.resource = resource;
    }

    public boolean isLogin() {
        return login;
    }

    /**
     * Whether to log in as the user after connecting. Used only when the user option is set; without a user, the
     * connection always logs in anonymously. If false, the connection is not logged in, so it can neither send nor
     * receive messages.
     */
    public void setLogin(boolean login) {
        this.login = login;
    }

    public boolean isCreateAccount() {
        return createAccount;
    }

    /**
     * Whether to register the user as a new account on the server (XEP-0077 In-Band Registration), with the user and
     * password options, before logging in. The registration is done for each new connection: when the account exists
     * already, the connection logs in to it, and when the server refuses the registration for another reason, the
     * connection fails. The account is only created over a secure (TLS) connection.
     */
    public void setCreateAccount(boolean createAccount) {
        this.createAccount = createAccount;
    }

    public String getRoom() {
        return room;
    }

    /**
     * The XEP-0045 Multi-User Chat room to enter, as a room JID with the domain of the chat service, for example
     * conference.jabber.org. A name without a domain is completed with the first Multi-User Chat service that the
     * server announces. The producer sends the messages to the room, and the consumer routes the messages of the room
     * and the chat messages of every sender.
     */
    public void setRoom(String room) {
        this.room = room;
    }

    /**
     * The password to enter a password-protected room.
     */
    public void setRoomPassword(String roomPassword) {
        this.roomPassword = roomPassword;
    }

    protected String getRoomPassword() {
        return roomPassword;
    }

    public String getParticipant() {
        // participant is optional so use user if not provided
        return participant != null ? participant : user;
    }

    /**
     * The JID (Jabber ID) of the person to chat with: the producer sends the chat messages to it, and the consumer
     * routes only the chat messages from it (or of every sender, without a participant). The XMPP domain of the server
     * is added to a name without a domain. The room option takes precedence over this option.
     */
    public void setParticipant(String participant) {
        this.participant = participant;
    }

    /**
     * Whether a participant is configured on this endpoint ({@link #getParticipant()} falls back to the user).
     */
    public boolean hasParticipant() {
        return participant != null;
    }

    public String getNickname() {
        return nickname != null ? nickname : getUser();
    }

    /**
     * The nickname to enter the room with. Used only with the room option. If not set, the user option is used, so it
     * is required with a room when the user option is not set.
     */
    public void setNickname(String nickname) {
        this.nickname = nickname;
    }

    /**
     * The XMPP domain of the server (its service name), for example example.org when the host is xmpp.example.org. If
     * not set, the host option is used. Not used when the connectionConfig option is set.
     */
    public void setServiceName(String serviceName) {
        this.serviceName = serviceName;
    }

    public String getServiceName() {
        return serviceName;
    }

    @Override
    public HeaderFilterStrategy getHeaderFilterStrategy() {
        return headerFilterStrategy;
    }

    /**
     * To use a custom HeaderFilterStrategy to filter the headers. The producer adds the headers that pass as Jive
     * properties to the XMPP message (the subject and language headers set the subject and language of the message),
     * and the consumer turns the Jive properties of a received message into headers.
     */
    @Override
    public void setHeaderFilterStrategy(HeaderFilterStrategy headerFilterStrategy) {
        this.headerFilterStrategy = headerFilterStrategy;
    }

    public ConnectionConfiguration getConnectionConfig() {
        return connectionConfig;
    }

    /**
     * To use a custom Smack connection configuration, which must be an
     * org.jivesoftware.smack.tcp.XMPPTCPConnectionConfiguration (XMPP over TCP), for example to change the TLS or SASL
     * settings. When set, the host, port and serviceName options are not used to connect. Endpoints share a connection
     * only when they refer to the same instance.
     */
    public void setConnectionConfig(ConnectionConfiguration connectionConfig) {
        this.connectionConfig = connectionConfig;
    }

    public boolean isTestConnectionOnStartup() {
        return testConnectionOnStartup;
    }

    /**
     * Whether the consumer and the chat and room producers connect to the XMPP server when they start, so that a server
     * that cannot be reached, a failed login or a refused room entry fails the start. If false, such a producer
     * connects (and enters its room) at the first message, and the consumer tries again every connectionPollDelay
     * seconds until it is started. The doc and pubsub producers always connect at the first message.
     */
    public void setTestConnectionOnStartup(boolean testConnectionOnStartup) {
        this.testConnectionOnStartup = testConnectionOnStartup;
    }

    public int getConnectionPollDelay() {
        return connectionPollDelay;
    }

    /**
     * The delay in seconds between the checks of the consumer's connection, which connect and log in again a lost
     * connection and enter the room again. It is also the delay between the attempts of a consumer that could not
     * connect at startup (testConnectionOnStartup=false).
     */
    public void setConnectionPollDelay(int connectionPollDelay) {
        this.connectionPollDelay = connectionPollDelay;
    }

    /**
     * Whether to work with XEP-0060 Publish-Subscribe. The consumer also routes the messages of type headline and
     * normal, such as pubsub event notifications, and the producer, without a room, sends the body as a Smack PubSub
     * packet. Setting it to true also sets the doc option to true.
     */
    public void setPubsub(boolean pubsub) {
        this.pubsub = pubsub;
        if (pubsub) {
            setDoc(true);
        }
    }

    public boolean isPubsub() {
        return pubsub;
    }

    /**
     * Whether the consumer puts the received Smack Message (org.jivesoftware.smack.packet.Message) in the body and in
     * the CamelXmppDoc header, instead of the text of the message. The producer, without a room or pubsub, sends the
     * body as it is: a Smack Stanza or an array of them.
     */
    public void setDoc(boolean doc) {
        this.doc = doc;
    }

    public boolean isDoc() {
        return doc;
    }

    // Implementation methods
    // -------------------------------------------------------------------------

    @Override
    public XmppComponent getComponent() {
        return (XmppComponent) super.getComponent();
    }

    @Override
    protected void doStop() throws Exception {
        binding = null;
    }

}
