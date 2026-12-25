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
package org.apache.camel.component.jgroups;

import java.io.ObjectInputFilter;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.DeserializationFilterHelper;
import org.jgroups.JChannel;
import org.jgroups.Message;
import org.jgroups.Receiver;
import org.jgroups.View;
import org.jgroups.protocols.ASYM_ENCRYPT;
import org.jgroups.protocols.AUTH;
import org.jgroups.protocols.SYM_ENCRYPT;
import org.jgroups.stack.ProtocolStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Exchange messages with JGroups clusters.
 */
@UriEndpoint(firstVersion = "2.13.0", scheme = "jgroups", title = "JGroups", syntax = "jgroups:clusterName",
             category = { Category.CLUSTERING, Category.MESSAGING }, headersClass = JGroupsConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.UNKNOWN, dependsOn = "enableViewMessages",
                                   description = "The object the sender put in the message, Java-deserialized: what a jgroups"
                                                 + " producer sent, such as a String, a byte array, a Map or a Serializable"
                                                 + " POJO, if the deserialization filter accepts its class. With"
                                                 + " enableViewMessages an org.jgroups.View also arrives on each change of the"
                                                 + " members of the cluster"),
           producerIn = @BodyType(value = {
                   Carrier.TEXT, Carrier.BYTES, Carrier.VALUE, Carrier.MAP, Carrier.LIST,
                   Carrier.STREAM, Carrier.FILE, Carrier.POJO },
                                  description = "The body as is, Java-serialized into the message, so it must be"
                                                + " Serializable. A stream (an InputStream, a Reader or a stream cache), a"
                                                + " file from the file component or a Path is sent as a byte array of its"
                                                + " content, and a java.io.File as is;"
                                                + " another object that is not Serializable fails with an"
                                                + " InvalidPayloadException. A null body is not sent. The CamelJGroupsDest"
                                                + " header sends it to one member instead of the cluster"),
           producerOut = @BodyType(Carrier.UNCHANGED))
public class JGroupsEndpoint extends DefaultEndpoint {

    private static final Logger LOG = LoggerFactory.getLogger(JGroupsEndpoint.class);
    // the producers and consumers connected to the channel this endpoint created, guarded by connectLock
    private int connectCount;
    // connects and disconnects the channel this endpoint created together with its count, so that a producer that
    // stops and a consumer that starts at the same time leave the channel connected for the consumer
    private final Lock connectLock = new ReentrantLock();

    private JChannel channel;
    private JChannel resolvedChannel;

    @UriPath(description = "The name of the JGroups cluster to join: the endpoint connects its JChannel with this name, and"
                           + " its producer and consumer exchange messages with the members of this cluster.")
    @Metadata(required = true)
    private String clusterName;
    @UriParam(description = "The JGroups protocol stack configuration (XML) of the JChannel that the endpoint creates: a"
                            + " file, a URL, or a classpath resource whose name ends with xml. Overrides the channelProperties"
                            + " of the component, and is not used when the component has a channel. If not set, JGroups uses"
                            + " its default udp.xml: the UDP transport with IP multicast (group 239.8.8.8, port 45588, unless"
                            + " the jgroups.udp.mcast_addr and jgroups.udp.mcast_port system properties are set), no AUTH, no"
                            + " encryption (SYM_ENCRYPT or ASYM_ENCRYPT), and the JGroups diagnostics (probe) enabled without a"
                            + " passcode; the endpoint then logs a WARN when it starts. That stack is meant for development and"
                            + " tests: in production, set your own protocol stack, with AUTH and SYM_ENCRYPT or ASYM_ENCRYPT.")
    private String channelProperties;
    @UriParam(label = "consumer",
              description = "Whether the consumer also routes an org.jgroups.View, the list of the members of the cluster,"
                            + " each time the view changes, starting with the view the channel receives when it joins the"
                            + " cluster. By default, the consumer routes only the objects sent in the messages.")
    private boolean enableViewMessages;
    @UriParam(label = "consumer,security",
              description = "An ObjectInputFilter pattern (the jdk.serialFilter syntax) that the consumer checks against the"
                            + " class of the message body, the object that JGroups deserialized when it read the message from"
                            + " the network. Only the class of the body is checked, not the classes of the objects inside it. A"
                            + " refused message is not routed, and goes to the exception handler of the consumer. If not set,"
                            + " the JVM-wide serial filter is used, or when there is none, a default filter that rejects"
                            + " java.net.** and allows only java.**, javax.** and org.apache.camel.**. Use * to accept any"
                            + " class. As this check runs after the deserialization, it cannot stop code that runs during it:"
                            + " for that, set -Djdk.serialFilter or the jgroups.deserialization.filter system property. Not"
                            + " used when acceptAllObjects is true.")
    private String deserializationFilter;

    @UriParam(label = "consumer,security", defaultValue = "false", security = "insecure:serialization",
              description = "Whether the consumer accepts any object deserialized from the cluster. When false, the consumer"
                            + " does not start unless a JVM-wide serial filter (-Djdk.serialFilter) is set, the"
                            + " jgroups.deserialization.filter system property is set, or the protocol stack of the channel has"
                            + " AUTH, SYM_ENCRYPT or ASYM_ENCRYPT; and the class of each message body is checked with"
                            + " deserializationFilter. When true, the consumer skips both checks and routes any class that"
                            + " JGroups deserializes, which is insecure.")
    private boolean acceptAllObjects;

    private volatile ObjectInputFilter resolvedDeserializationFilter;

    public JGroupsEndpoint(String endpointUri, Component component, JChannel channel, String clusterName,
                           String channelProperties, boolean enableViewMessages) {
        super(endpointUri, component);
        this.channel = channel;
        this.clusterName = clusterName;
        this.channelProperties = channelProperties;
        this.enableViewMessages = enableViewMessages;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new JGroupsProducer(this, clusterName);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        JGroupsConsumer consumer = new JGroupsConsumer(this, processor, clusterName);
        configureConsumer(consumer);
        return consumer;
    }

    public Exchange createExchange(Message message) {
        Exchange exchange = createExchange();
        exchange.getIn().setHeader(JGroupsConstants.HEADER_JGROUPS_ORIGINAL_MESSAGE, message);
        exchange.getIn().setHeader(JGroupsConstants.HEADER_JGROUPS_SRC, message.getSrc());
        exchange.getIn().setHeader(JGroupsConstants.HEADER_JGROUPS_DEST, message.getDest());
        Object body = message.getObject();
        if (body != null && !acceptAllObjects) {
            checkDeserializedType(body.getClass());
        }
        exchange.getIn().setBody(body);
        return exchange;
    }

    private void checkDeserializedType(Class<?> type) {
        ObjectInputFilter filter = resolvedDeserializationFilter;
        if (filter == null) {
            // the endpoint was not started, so resolve the filter on the fly rather than skipping the check
            filter = resolveDeserializationFilter();
            resolvedDeserializationFilter = filter;
        }
        if (DeserializationFilterHelper.checkClass(filter, type) == ObjectInputFilter.Status.REJECTED) {
            throw new JGroupsException(
                    "JGroups message deserialization blocked for class: " + type.getName()
                                       + ". Configure the 'deserializationFilter' endpoint option or -Djdk.serialFilter"
                                       + " to allow it.");
        }
    }

    public Exchange createExchange(View view) {
        Exchange exchange = createExchange();
        exchange.getIn().setBody(view);
        return exchange;
    }

    @Override
    public Exchange createExchange() {
        Exchange exchange = super.createExchange();
        exchange.getIn().setHeader(JGroupsConstants.HEADER_JGROUPS_CHANNEL_ADDRESS, resolvedChannel.getAddress());
        return exchange;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        connectLock.lock();
        try {
            // the channel this endpoint created is kept when the endpoint was stopped while producers or consumers
            // still used it (such as when another route that consumes from this endpoint was removed)
            if (resolvedChannel == null || !isOwnChannel() || resolvedChannel.isClosed()) {
                resolvedChannel = resolveChannel();
            }
        } finally {
            connectLock.unlock();
        }
        resolvedDeserializationFilter = resolveDeserializationFilter();
    }

    @Override
    protected void doStop() throws Exception {
        // a channel this endpoint did not create (such as the channel of the component) is used by other endpoints,
        // and is disconnected by its last user or by the component, but not closed (it belongs to the user)
        if (resolvedChannel != null && isOwnChannel()) {
            connectLock.lock();
            try {
                // the endpoint is stopped when a route that consumes from it is removed, also when the producers and
                // consumers of other routes still use its channel: then the last of them that disconnects closes it.
                // When Camel stops, the consumers of all routes have stopped and their in-flight exchanges are done,
                // so the channel is closed also when a producer that Camel does not stop (such as one that the
                // application created and started itself) still uses it
                if (connectCount == 0 || getCamelContext().isStopping()) {
                    LOG.trace("Closing JGroups Channel {}", getEndpointUri());
                    resolvedChannel.close();
                }
            } finally {
                connectLock.unlock();
            }
        }
        super.doStop();
    }

    private boolean isOwnChannel() {
        return channel == null;
    }

    private ObjectInputFilter resolveDeserializationFilter() {
        return DeserializationFilterHelper.resolveDeserializationFilter(
                deserializationFilter, DeserializationFilterHelper.DEFAULT_CLASS_DESERIALIZATION_FILTER);
    }

    /**
     * Verifies, at consumer start, that inbound cluster messages will not be Java-deserialized without a pre-read
     * protection in place. JGroups materializes the message body with {@code ObjectInputStream.readObject()} inside its
     * own receive path, before Camel can inspect the result, so the post-read {@link #deserializationFilter} check is
     * defense-in-depth only. A pre-read control is considered present when any of the following holds: a JVM-wide
     * serialization filter ({@code -Djdk.serialFilter}) is configured, the JGroups
     * {@code jgroups.deserialization.filter} system property is set, or the channel protocol stack includes
     * authentication/encryption. Set {@link #acceptAllObjects} to {@code true} to start anyway and accept any type,
     * restoring the previous behaviour.
     *
     * @throws JGroupsException if none of the above is configured on the (unauthenticated) default channel
     */
    void verifyConsumerDeserializationGuard() {
        if (acceptAllObjects) {
            return;
        }
        // Only a pre-read control counts here. The deserializationFilter option is a post-read class check (it runs
        // after Message.getObject() has already deserialized the payload) and so does not satisfy this guard.
        if (ObjectInputFilter.Config.getSerialFilter() != null) {
            return;
        }
        String jgroupsFilter = System.getProperty("jgroups.deserialization.filter");
        if (jgroupsFilter != null && !jgroupsFilter.isBlank()) {
            return;
        }
        if (isSecuredChannel(resolvedChannel)) {
            return;
        }
        throw new JGroupsException(
                "Refusing to start the JGroups consumer for cluster '" + clusterName
                                   + "': inbound cluster messages are Java-deserialized and no pre-read protection is"
                                   + " in place. Configure one of -Djdk.serialFilter, the"
                                   + " 'jgroups.deserialization.filter' system property, or a channel secured with"
                                   + " AUTH/encryption (via channelProperties); or set 'acceptAllObjects=true' to accept"
                                   + " any type and keep the previous behaviour. See the camel-jgroups component"
                                   + " documentation (Security).");
    }

    static boolean isSecuredChannel(JChannel channel) {
        if (channel == null) {
            return false;
        }
        ProtocolStack stack = channel.getProtocolStack();
        return stack != null && stack.findProtocol(AUTH.class, SYM_ENCRYPT.class, ASYM_ENCRYPT.class) != null;
    }

    /**
     * The channel of the endpoint: the channel option, or a channel it creates. Package-private for tests.
     */
    JChannel resolveChannel() throws Exception {
        if (channel != null) {
            return channel;
        }
        if (channelProperties != null && !channelProperties.isEmpty()) {
            return new JChannel(channelProperties);
        }
        LOG.warn("The JGroups endpoint {} has no channel and no channelProperties, so its channel uses the default udp.xml"
                 + " in the JGroups JAR. That configuration is meant for development and tests: it uses UDP multicast"
                 + " without authentication or encryption. In production, set channelProperties to your own JGroups"
                 + " configuration, with AUTH and SYM_ENCRYPT or ASYM_ENCRYPT.",
                getEndpointUri());
        return new JChannel();
    }

    /**
     * Connects the channel of this endpoint, called by producer and consumer. A channel this endpoint did not create
     * (such as the channel of the component) is counted by the component, as other endpoints can use it; a channel this
     * endpoint created is counted by the endpoint.
     */
    public void connect() throws Exception {
        LOG.trace("Connecting JGroups Channel {}", getEndpointUri());
        if (!isOwnChannel()) {
            ((JGroupsComponent) getComponent()).connectSharedChannel(resolvedChannel, clusterName, getEndpointUri());
            return;
        }
        connectLock.lock();
        try {
            resolvedChannel.connect(clusterName);
            // counted after a successful connect, as a producer or consumer whose connect failed does not disconnect
            connectCount++;
        } finally {
            connectLock.unlock();
        }
    }

    /**
     * Adds the receiver of a consumer to the channel of this endpoint, which passes each message and view to the
     * consumers of all the endpoints that use the channel.
     */
    void addReceiver(Receiver receiver) {
        ((JGroupsComponent) getComponent()).addReceiver(resolvedChannel, receiver);
    }

    /**
     * Removes the receiver of a consumer from the channel of this endpoint.
     */
    void removeReceiver(Receiver receiver) {
        JChannel ch = resolvedChannel;
        if (ch != null) {
            ((JGroupsComponent) getComponent()).removeReceiver(ch, receiver);
        }
    }

    /**
     * Disconnects the channel of this endpoint when its last producer or consumer disconnects, called by producer and
     * consumer.
     */
    public void disconnect() {
        if (!isOwnChannel()) {
            ((JGroupsComponent) getComponent()).disconnectSharedChannel(resolvedChannel);
            return;
        }
        connectLock.lock();
        try {
            if (--connectCount == 0) {
                LOG.trace("Disconnecting JGroups Channel {}", getEndpointUri());
                try {
                    resolvedChannel.disconnect();
                } catch (Exception e) {
                    LOG.warn("Error disconnecting the JGroups channel of {}: {}", getEndpointUri(), e.getMessage(), e);
                }
                if (isStoppingOrStopped()) {
                    // the endpoint was stopped while this producer or consumer still used the channel
                    LOG.trace("Closing JGroups Channel {}", getEndpointUri());
                    resolvedChannel.close();
                }
            }
        } finally {
            connectLock.unlock();
        }
    }

    public JChannel getChannel() {
        return channel;
    }

    /**
     * The channel to use
     */
    public void setChannel(JChannel channel) {
        this.channel = channel;
    }

    public String getClusterName() {
        return clusterName;
    }

    /**
     * The name of the JGroups cluster to join: the endpoint connects its JChannel with this name, and its producer and
     * consumer exchange messages with the members of this cluster.
     */
    public void setClusterName(String clusterName) {
        this.clusterName = clusterName;
    }

    public String getChannelProperties() {
        return channelProperties;
    }

    /**
     * The JGroups protocol stack configuration (XML) of the JChannel that the endpoint creates: a file, a URL, or a
     * classpath resource whose name ends with xml. Overrides the channelProperties of the component, and is not used
     * when the component has a channel. If not set, JGroups uses its default udp.xml: the UDP transport with IP
     * multicast (group 239.8.8.8, port 45588, unless the jgroups.udp.mcast_addr and jgroups.udp.mcast_port system
     * properties are set), no AUTH, no encryption (SYM_ENCRYPT or ASYM_ENCRYPT), and the JGroups diagnostics (probe)
     * enabled without a passcode; the endpoint then logs a WARN when it starts. That stack is meant for development and
     * tests: in production, set your own protocol stack, with AUTH and SYM_ENCRYPT or ASYM_ENCRYPT.
     */
    public void setChannelProperties(String channelProperties) {
        this.channelProperties = channelProperties;
    }

    JChannel getResolvedChannel() {
        return resolvedChannel;
    }

    public boolean isEnableViewMessages() {
        return enableViewMessages;
    }

    /**
     * Whether the consumer also routes an org.jgroups.View, the list of the members of the cluster, each time the view
     * changes, starting with the view the channel receives when it joins the cluster. By default, the consumer routes
     * only the objects sent in the messages.
     */
    public void setEnableViewMessages(boolean enableViewMessages) {
        this.enableViewMessages = enableViewMessages;
    }

    public String getDeserializationFilter() {
        return deserializationFilter;
    }

    /**
     * An ObjectInputFilter pattern (the jdk.serialFilter syntax) that the consumer checks against the class of the
     * message body, the object that JGroups deserialized when it read the message from the network. Only the class of
     * the body is checked, not the classes of the objects inside it. A refused message is not routed, and goes to the
     * exception handler of the consumer. If not set, the JVM-wide serial filter is used, or when there is none, a
     * default filter that rejects java.net.** and allows only java.**, javax.** and org.apache.camel.**. Use * to
     * accept any class. As this check runs after the deserialization, it cannot stop code that runs during it: for
     * that, set -Djdk.serialFilter or the jgroups.deserialization.filter system property. Not used when
     * acceptAllObjects is true.
     */
    public void setDeserializationFilter(String deserializationFilter) {
        this.deserializationFilter = deserializationFilter;
    }

    public boolean isAcceptAllObjects() {
        return acceptAllObjects;
    }

    /**
     * Whether the consumer accepts any object deserialized from the cluster. When false, the consumer does not start
     * unless a JVM-wide serial filter (-Djdk.serialFilter) is set, the jgroups.deserialization.filter system property
     * is set, or the protocol stack of the channel has AUTH, SYM_ENCRYPT or ASYM_ENCRYPT; and the class of each message
     * body is checked with deserializationFilter. When true, the consumer skips both checks and routes any class that
     * JGroups deserializes, which is insecure.
     */
    public void setAcceptAllObjects(boolean acceptAllObjects) {
        this.acceptAllObjects = acceptAllObjects;
    }

}
