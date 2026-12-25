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

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.jgroups.JChannel;
import org.jgroups.Message;
import org.jgroups.Receiver;
import org.jgroups.View;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Component providing support for messages multicasted from- or to JGroups channels ({@code org.jgroups.Channel}).
 */
@Component("jgroups")
public class JGroupsComponent extends DefaultComponent {

    private static final Logger LOG = LoggerFactory.getLogger(JGroupsComponent.class);

    @Metadata(description = "A JChannel that the application created, used by all the endpoints of the component instead of"
                            + " a JChannel that each endpoint creates, so channelProperties is not used. A JChannel joins one"
                            + " cluster: the first endpoint that connects it chooses the cluster name, and an endpoint with"
                            + " another cluster name fails to start. The consumers of all the endpoints receive the messages"
                            + " of the channel. Camel connects and disconnects this channel, but does not close it.")
    private JChannel channel;
    @Metadata(description = "The JGroups protocol stack configuration (XML) of the JChannel that each endpoint creates: a"
                            + " file, a URL, or a classpath resource whose name ends with xml. Not used when the channel option"
                            + " is set. If not set, JGroups uses its default udp.xml: the UDP transport with IP multicast"
                            + " (group 239.8.8.8, port 45588, unless the jgroups.udp.mcast_addr and jgroups.udp.mcast_port"
                            + " system properties are set), no AUTH, no encryption (SYM_ENCRYPT or ASYM_ENCRYPT), and the"
                            + " JGroups diagnostics (probe) enabled without a passcode; the endpoint then logs a WARN when it"
                            + " starts. That stack is meant for development and tests: in production, set your own protocol"
                            + " stack, with AUTH and SYM_ENCRYPT or ASYM_ENCRYPT.")
    private String channelProperties;
    @Metadata(label = "consumer",
              description = "Whether the consumer also routes an org.jgroups.View, the list of the members of the cluster,"
                            + " each time the view changes, starting with the view the channel receives when it joins the"
                            + " cluster. By default, the consumer routes only the objects sent in the messages.")
    private boolean enableViewMessages;
    @Metadata(label = "consumer,security",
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
    @Metadata(label = "consumer,security", defaultValue = "false", security = "insecure:serialization",
              description = "Whether the consumer accepts any object deserialized from the cluster. When false, the consumer"
                            + " does not start unless a JVM-wide serial filter (-Djdk.serialFilter) is set, the"
                            + " jgroups.deserialization.filter system property is set, or the protocol stack of the channel has"
                            + " AUTH, SYM_ENCRYPT or ASYM_ENCRYPT; and the class of each message body is checked with"
                            + " deserializationFilter. When true, the consumer skips both checks and routes any class that"
                            + " JGroups deserializes, which is insecure.")
    private boolean acceptAllObjects;

    // the connected producers and consumers of each channel that the endpoints did not create (such as the channel of
    // this component), as several endpoints use such a channel
    private final Map<JChannel, Integer> sharedChannelUsers = new IdentityHashMap<>();
    private final Lock sharedChannelLock = new ReentrantLock();
    // the consumers of each channel: a JChannel has one receiver, so it gets one that dispatches each message and view
    // to the consumers of all the endpoints that use the channel (the channel of this component, a channel given to
    // several endpoints, or the channel of an endpoint that several routes consume from)
    private final Map<JChannel, DispatchingReceiver> channelReceivers = new IdentityHashMap<>();
    private final Lock channelReceiversLock = new ReentrantLock();

    public JGroupsComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String clusterName, Map<String, Object> parameters) throws Exception {
        JGroupsEndpoint endpoint = new JGroupsEndpoint(uri, this, channel, clusterName, channelProperties, enableViewMessages);
        endpoint.setDeserializationFilter(deserializationFilter);
        endpoint.setAcceptAllObjects(acceptAllObjects);
        setProperties(endpoint, parameters);
        return endpoint;
    }

    public JChannel getChannel() {
        return channel;
    }

    /**
     * A JChannel that the application created, used by all the endpoints of the component instead of a JChannel that
     * each endpoint creates, so channelProperties is not used. A JChannel joins one cluster: the first endpoint that
     * connects it chooses the cluster name, and an endpoint with another cluster name fails to start. The consumers of
     * all the endpoints receive the messages of the channel. Camel connects and disconnects this channel, but does not
     * close it.
     */
    public void setChannel(JChannel channel) {
        this.channel = channel;
    }

    public String getChannelProperties() {
        return channelProperties;
    }

    /**
     * The JGroups protocol stack configuration (XML) of the JChannel that each endpoint creates: a file, a URL, or a
     * classpath resource whose name ends with xml. Not used when the channel option is set. If not set, JGroups uses
     * its default udp.xml: the UDP transport with IP multicast (group 239.8.8.8, port 45588, unless the
     * jgroups.udp.mcast_addr and jgroups.udp.mcast_port system properties are set), no AUTH, no encryption (SYM_ENCRYPT
     * or ASYM_ENCRYPT), and the JGroups diagnostics (probe) enabled without a passcode; the endpoint then logs a WARN
     * when it starts. That stack is meant for development and tests: in production, set your own protocol stack, with
     * AUTH and SYM_ENCRYPT or ASYM_ENCRYPT.
     */
    public void setChannelProperties(String channelProperties) {
        this.channelProperties = channelProperties;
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

    /**
     * Connects a channel that several endpoints can use, for a producer or a consumer of one of them.
     */
    void connectSharedChannel(JChannel sharedChannel, String clusterName, String endpointUri) throws Exception {
        sharedChannelLock.lock();
        try {
            // a JChannel joins one cluster, and JGroups ignores a connect to another cluster name when it is connected
            String connectedCluster = sharedChannel.isConnected() ? sharedChannel.getClusterName() : null;
            if (connectedCluster != null && !connectedCluster.equals(clusterName)) {
                throw new JGroupsException(
                        "The endpoint " + endpointUri + " cannot join the cluster '" + clusterName
                                           + "', as its JChannel (the channel option of the component or of the endpoint)"
                                           + " is connected to the cluster '" + connectedCluster
                                           + "'. A JChannel joins one cluster: use the same cluster name, or give the"
                                           + " endpoint another channel.");
            }
            sharedChannel.connect(clusterName);
            sharedChannelUsers.merge(sharedChannel, 1, Integer::sum);
        } finally {
            sharedChannelLock.unlock();
        }
    }

    /**
     * Disconnects a channel that several endpoints can use, when its last producer or consumer stops.
     */
    void disconnectSharedChannel(JChannel sharedChannel) {
        sharedChannelLock.lock();
        try {
            Integer users = sharedChannelUsers.get(sharedChannel);
            if (users == null) {
                return;
            }
            if (users > 1) {
                sharedChannelUsers.put(sharedChannel, users - 1);
            } else {
                sharedChannelUsers.remove(sharedChannel);
                sharedChannel.disconnect();
            }
        } finally {
            sharedChannelLock.unlock();
        }
    }

    /**
     * Adds the receiver of a consumer to the receivers of the channel.
     */
    void addReceiver(JChannel channel, Receiver receiver) {
        channelReceiversLock.lock();
        try {
            DispatchingReceiver dispatcher = channelReceivers.computeIfAbsent(channel, k -> new DispatchingReceiver());
            dispatcher.receivers.addIfAbsent(receiver);
            if (channel.getReceiver() != dispatcher) {
                channel.setReceiver(dispatcher);
            }
        } finally {
            channelReceiversLock.unlock();
        }
    }

    /**
     * Removes the receiver of a consumer from the receivers of the channel, and the receiver of the channel when it was
     * the last one.
     */
    void removeReceiver(JChannel channel, Receiver receiver) {
        channelReceiversLock.lock();
        try {
            DispatchingReceiver dispatcher = channelReceivers.get(channel);
            if (dispatcher == null) {
                return;
            }
            dispatcher.receivers.remove(receiver);
            if (dispatcher.receivers.isEmpty()) {
                channelReceivers.remove(channel);
                if (channel.getReceiver() == dispatcher) {
                    channel.setReceiver(null);
                }
            }
        } finally {
            channelReceiversLock.unlock();
        }
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        channelReceiversLock.lock();
        try {
            channelReceivers.clear();
        } finally {
            channelReceiversLock.unlock();
        }
        List<JChannel> connected;
        sharedChannelLock.lock();
        try {
            connected = new ArrayList<>(sharedChannelUsers.keySet());
            sharedChannelUsers.clear();
        } finally {
            sharedChannelLock.unlock();
        }
        // the channels that the endpoints did not create (the channel of this component, or a channel given to an
        // endpoint) belong to the user, who closes them: a closed JChannel cannot be connected again, so they are only
        // disconnected, and the routes can connect them again when Camel starts again. A channel is still connected
        // here when a producer that Camel does not stop (such as one that the application created and started itself)
        // still uses it; it is disconnected, as the node must leave the cluster when Camel stops
        for (JChannel sharedChannel : connected) {
            try {
                sharedChannel.disconnect();
            } catch (Exception e) {
                LOG.warn("Error disconnecting the JGroups channel {}: {}", sharedChannel, e.getMessage(), e);
            }
        }
    }

    /**
     * The receiver of a channel, which passes each message and view to the receivers of all the consumers of the
     * channel.
     */
    private static final class DispatchingReceiver implements Receiver {

        private final CopyOnWriteArrayList<Receiver> receivers = new CopyOnWriteArrayList<>();

        @Override
        public void receive(Message message) {
            dispatch(receiver -> receiver.receive(message));
        }

        @Override
        public void viewAccepted(View view) {
            dispatch(receiver -> receiver.viewAccepted(view));
        }

        private void dispatch(Consumer<Receiver> call) {
            // a consumer that fails does not keep the message or the view from the other consumers
            RuntimeException failure = null;
            for (Receiver receiver : receivers) {
                try {
                    call.accept(receiver);
                } catch (RuntimeException e) {
                    if (failure == null) {
                        failure = e;
                    } else {
                        failure.addSuppressed(e);
                    }
                }
            }
            if (failure != null) {
                throw failure;
            }
        }
    }

}
