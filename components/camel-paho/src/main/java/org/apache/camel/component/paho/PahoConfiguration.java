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
package org.apache.camel.component.paho;

import java.util.Properties;

import javax.net.SocketFactory;
import javax.net.ssl.HostnameVerifier;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

@UriParams
@Deprecated(since = "4.21")
public class PahoConfiguration implements Cloneable {

    @UriParam(description = "The MQTT client identifier that the client sends to the broker when it connects. When it is not "
                            + "set, each consumer and producer generates an identifier (camel-paho followed by a number) that "
                            + "changes with every start. The broker allows one connection per client identifier and "
                            + "disconnects the older one, so give each consumer and producer its own identifier. A fixed "
                            + "identifier is needed to resume a session that the broker kept (cleanSession=false).")
    private String clientId;
    @UriParam(defaultValue = PahoConstants.DEFAULT_BROKER_URL,
              description = "The URI of the MQTT broker: tcp:// for MQTT over TCP, ssl:// for MQTT over TLS, ws:// for MQTT "
                            + "over WebSocket or wss:// for MQTT over secure WebSocket, for example tcp://localhost:1883. "
                            + "Without a port, the client uses 1883 for tcp://, 8883 for ssl://, 80 for ws:// and 443 for "
                            + "wss://. When serverURIs is set, the client connects to those URIs instead.")
    private String brokerUrl = PahoConstants.DEFAULT_BROKER_URL;
    @UriParam(defaultValue = "2",
              description = "The MQTT quality of service (QoS) level: 0 (at most once), 1 (at least once) or 2 (exactly "
                            + "once). The consumer subscribes to the topic with this QoS, which is the highest QoS with which "
                            + "the broker delivers messages to it. The producer publishes messages with this QoS, unless the "
                            + "CamelPahoQos header sets another one.")
    private int qos = PahoConstants.DEFAULT_QOS;
    @UriParam(description = "Whether the producer publishes messages as retained messages: the broker keeps the last "
                            + "retained message of a topic and sends it to each client that subscribes to the topic later. The "
                            + "CamelPahoRetained header overrides this option for a message.")
    private boolean retained;
    @UriParam(defaultValue = "MEMORY",
              description = "Where the client stores its QoS 1 and QoS 2 messages that are in flight, so that it can "
                            + "complete their delivery after a reconnect. MEMORY keeps them in memory, so they are lost when "
                            + "the client stops. FILE stores them in files below filePersistenceDirectory, so that a client "
                            + "with the same client identifier can complete them after a restart, when cleanSession is false "
                            + "(a clean session clears them on connect).")
    private PahoPersistence persistence = PahoPersistence.MEMORY;
    @UriParam(description = "The base directory of the FILE persistence. The client stores its messages in a subdirectory "
                            + "named after the client identifier and the broker URI. When not set, the working directory of "
                            + "the JVM (the user.dir system property) is used. Not used with MEMORY persistence.")
    private String filePersistenceDirectory;

    @UriParam(defaultValue = "60",
              description = "The MQTT keep alive interval in seconds: the longest time between two control packets that the "
                            + "client sends. When the client has sent nothing else in this time, it sends a PINGREQ, and the "
                            + "broker disconnects a client that it hears nothing from in one and a half times this interval. 0 "
                            + "turns keep alive off. A negative value fails the start.")
    private int keepAliveInterval = 60;
    @UriParam(defaultValue = "10",
              description = "The maximum number of messages that the client publishes at the same time: a QoS 0 message "
                            + "counts until it is written to the network, a QoS 1 or QoS 2 message until the broker "
                            + "acknowledges it. When the limit is "
                            + "reached, publishing a message fails with an MqttException (reason code 32202, too many "
                            + "publishes in progress). Increase it when many threads send to the producer at the same time. 0 "
                            + "makes every publish fail.")
    private int maxInflight = 10;
    @UriParam(description = "The topic of the will message (Last Will and Testament), which the broker publishes when the "
                            + "connection of the client ends without a DISCONNECT, for example when the network fails or the "
                            + "keep alive times out. It cannot contain wildcards. The will message is set only when "
                            + "willPayload is set too.")
    private String willTopic;
    @UriParam(description = "The payload of the will message (Last Will and Testament), as text that is converted to bytes "
                            + "with the default charset of the JVM. The will message is set only when willTopic is set too.")
    private String willPayload;
    @UriParam(description = "The QoS level (0, 1 or 2) with which the broker publishes the will message.")
    private int willQos;
    @UriParam(description = "Whether the broker publishes the will message as a retained message.")
    private boolean willRetained;
    @UriParam(label = "security",
              description = "The user name for authentication with the MQTT broker. It is sent only when the password option "
                            + "is set too.")
    @Metadata(security = "secret")
    private String userName;
    @UriParam(label = "security",
              description = "The password for authentication with the MQTT broker. It is sent only when the userName option "
                            + "is set too.")
    @Metadata(security = "secret")
    private String password;
    @UriParam(label = "security",
              description = "A custom javax.net.SocketFactory that the client uses to create its network sockets. For ssl:// "
                            + "and wss:// broker URIs it must be a javax.net.ssl.SSLSocketFactory, and the sslClientProps "
                            + "option is then not used. For tcp:// and ws:// it must not be an SSLSocketFactory. A factory of "
                            + "the wrong type fails the connect.")
    private SocketFactory socketFactory;
    @UriParam(label = "security",
              description = "The TLS settings for ssl:// and wss:// connections, as Paho SSL properties from which the "
                            + "client creates its SSLSocketFactory. Not used when the socketFactory option is set. The keys "
                            + "are com.ibm.ssl.protocol (TLS when not set), com.ibm.ssl.contextProvider, com.ibm.ssl.keyStore, "
                            + "com.ibm.ssl.keyStorePassword, com.ibm.ssl.keyStoreType, com.ibm.ssl.keyStoreProvider, "
                            + "com.ibm.ssl.keyManager, com.ibm.ssl.trustStore, com.ibm.ssl.trustStorePassword, "
                            + "com.ibm.ssl.trustStoreType, com.ibm.ssl.trustStoreProvider, com.ibm.ssl.trustManager, "
                            + "com.ibm.ssl.enabledCipherSuites (a comma-separated list) and com.ibm.ssl.clientAuthentication. "
                            + "Any other key fails the connect. A key store or trust store that is not set falls back to the "
                            + "javax.net.ssl system properties of the JVM.")
    private Properties sslClientProps;
    @UriParam(label = "security", defaultValue = "true", security = "insecure:ssl", insecureValue = "false",
              description = "Whether the client verifies, in the TLS handshake of ssl:// and wss:// connections, that the "
                            + "certificate of the broker matches the host name of the broker URI, as HTTPS does. When false, "
                            + "the client verifies the host name with sslHostnameVerifier if that is set, and otherwise not at "
                            + "all.")
    private boolean httpsHostnameVerificationEnabled = true;
    @UriParam(label = "security",
              description = "A custom javax.net.ssl.HostnameVerifier for ssl:// and wss:// connections. It is used only when "
                            + "httpsHostnameVerificationEnabled is false: after the TLS handshake the client calls it with the "
                            + "host name of the broker URI, and closes the connection with an SSLPeerUnverifiedException when "
                            + "it returns false.")
    private HostnameVerifier sslHostnameVerifier;
    @UriParam(defaultValue = "true",
              description = "The MQTT clean session flag. When true, the broker discards the session of the client "
                            + "identifier when the client connects, and the session lasts only as long as the connection; the "
                            + "consumer unsubscribes from the topic when it stops. When false, the broker keeps the "
                            + "subscriptions of the client identifier and queues the QoS 1 and QoS 2 messages for it while the "
                            + "client is offline, and delivers them when a client with the same identifier connects again; "
                            + "this needs a fixed clientId, and the consumer does not unsubscribe when it stops.")
    private boolean cleanSession = true;
    @UriParam(defaultValue = "30",
              description = "The maximum time in seconds that the client waits to open the network connection to the broker: "
                            + "the TCP connect, and also the TLS handshake for ssl:// and wss://. 0 means no timeout: the "
                            + "client waits until the connection succeeds or fails. A negative value fails the start.")
    private int connectionTimeout = 30;
    @UriParam(description = "A comma-separated list of broker URIs (in the format of brokerUrl, without spaces) that the "
                            + "client connects to instead of brokerUrl. The client tries them in order and connects to the "
                            + "first one that accepts the connection; the connect fails when none does. Use it for brokers "
                            + "that share their session state (high availability; set cleanSession to false for durable "
                            + "subscriptions), or for independent brokers to try in turn (set cleanSession to true, as their "
                            + "state is not shared).")
    private String serverURIs;
    @UriParam(description = "The MQTT protocol version: 0 connects with MQTT 3.1.1 and falls back to MQTT 3.1 when that "
                            + "connect fails, 4 uses only MQTT 3.1.1 and 3 uses only MQTT 3.1. Any other value fails the "
                            + "start.")
    private int mqttVersion;
    @UriParam(defaultValue = "true",
              description = "Whether the client reconnects to the broker by itself when the connection is lost. It waits 1 "
                            + "second before the first attempt, and the wait doubles after each failed attempt while it is "
                            + "below maxReconnectDelay. After a reconnect the consumer subscribes to its topic again. A "
                            + "failure of the first connect, when the consumer or producer starts, is not retried.")
    private boolean automaticReconnect = true;
    @UriParam(defaultValue = "128000",
              description = "The limit in milliseconds of the wait between two automatic reconnect attempts. The wait starts "
                            + "at 1 second and doubles after each failed attempt while it is below this limit, so it stops "
                            + "growing at the first value that reaches or passes the limit (with the default, at 128 seconds). Used only "
                            + "when automaticReconnect is true.")
    private int maxReconnectDelay = 128000;
    @UriParam(label = "advanced",
              description = "Extra HTTP headers that the client sends in the WebSocket opening handshake of ws:// and wss:// "
                            + "connections. Not used for tcp:// and ssl://.")
    private Properties customWebSocketHeaders;
    @UriParam(label = "advanced", defaultValue = "1",
              description = "The time in seconds that the Paho client waits for its executor service to terminate when it "
                            + "shuts down. It has no effect: the Paho client version that this component uses never shuts down "
                            + "an executor service with it, and the clients that the component creates have no executor "
                            + "service.")
    private int executorServiceTimeout = 1;
    @UriParam(label = "consumer",
              description = "Whether the consumer acknowledges each QoS 1 and QoS 2 message itself when the exchange "
                            + "completes successfully, instead of the Paho client acknowledging it when the message callback "
                            + "returns. When the exchange fails, the message is not acknowledged, and the broker sends it "
                            + "again only when the client reconnects to a session that the broker kept (cleanSession=false). "
                            + "With a client set by the client option, the consumer does not switch that client to manual "
                            + "acknowledgements: set that on the client itself.")
    private boolean manualAcksEnabled;

    public String getClientId() {
        return clientId;
    }

    /**
     * The MQTT client identifier that the client sends to the broker when it connects. When it is not set, each
     * consumer and producer generates an identifier (camel-paho followed by a number) that changes with every start.
     * The broker allows one connection per client identifier and disconnects the older one, so give each consumer and
     * producer its own identifier. A fixed identifier is needed to resume a session that the broker kept
     * (cleanSession=false).
     */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public String getBrokerUrl() {
        return brokerUrl;
    }

    /**
     * The URI of the MQTT broker: tcp:// for MQTT over TCP, ssl:// for MQTT over TLS, ws:// for MQTT over WebSocket or
     * wss:// for MQTT over secure WebSocket, for example tcp://localhost:1883. Without a port, the client uses 1883 for
     * tcp://, 8883 for ssl://, 80 for ws:// and 443 for wss://. When serverURIs is set, the client connects to those
     * URIs instead.
     */
    public void setBrokerUrl(String brokerUrl) {
        this.brokerUrl = brokerUrl;
    }

    public int getQos() {
        return qos;
    }

    /**
     * The MQTT quality of service (QoS) level: 0 (at most once), 1 (at least once) or 2 (exactly once). The consumer
     * subscribes to the topic with this QoS, which is the highest QoS with which the broker delivers messages to it.
     * The producer publishes messages with this QoS, unless the CamelPahoQos header sets another one.
     */
    public void setQos(int qos) {
        this.qos = qos;
    }

    public boolean isRetained() {
        return retained;
    }

    /**
     * Whether the producer publishes messages as retained messages: the broker keeps the last retained message of a
     * topic and sends it to each client that subscribes to the topic later. The CamelPahoRetained header overrides this
     * option for a message.
     */
    public void setRetained(boolean retained) {
        this.retained = retained;
    }

    public PahoPersistence getPersistence() {
        return persistence;
    }

    /**
     * Where the client stores its QoS 1 and QoS 2 messages that are in flight, so that it can complete their delivery
     * after a reconnect. MEMORY keeps them in memory, so they are lost when the client stops. FILE stores them in files
     * below filePersistenceDirectory, so that a client with the same client identifier can complete them after a
     * restart, when cleanSession is false (a clean session clears them on connect).
     */
    public void setPersistence(PahoPersistence persistence) {
        this.persistence = persistence;
    }

    public String getFilePersistenceDirectory() {
        return filePersistenceDirectory;
    }

    /**
     * The base directory of the FILE persistence. The client stores its messages in a subdirectory named after the
     * client identifier and the broker URI. When not set, the working directory of the JVM (the user.dir system
     * property) is used. Not used with MEMORY persistence.
     */
    public void setFilePersistenceDirectory(String filePersistenceDirectory) {
        this.filePersistenceDirectory = filePersistenceDirectory;
    }

    public String getUserName() {
        return userName;
    }

    /**
     * The user name for authentication with the MQTT broker. It is sent only when the password option is set too.
     */
    public void setUserName(String userName) {
        this.userName = userName;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password for authentication with the MQTT broker. It is sent only when the userName option is set too.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public int getKeepAliveInterval() {
        return keepAliveInterval;
    }

    /**
     * The MQTT keep alive interval in seconds: the longest time between two control packets that the client sends. When
     * the client has sent nothing else in this time, it sends a PINGREQ, and the broker disconnects a client that it
     * hears nothing from in one and a half times this interval. 0 turns keep alive off. A negative value fails the
     * start.
     */
    public void setKeepAliveInterval(int keepAliveInterval) {
        this.keepAliveInterval = keepAliveInterval;
    }

    public int getMaxInflight() {
        return maxInflight;
    }

    /**
     * The maximum number of messages that the client publishes at the same time: a QoS 0 message counts until it is
     * written to the network, a QoS 1 or QoS 2 message until the broker acknowledges it. When the limit is reached,
     * publishing a message fails with an MqttException (reason code 32202, too many publishes in progress). Increase it
     * when many threads send to the producer at the same time. 0 makes every publish fail.
     */
    public void setMaxInflight(int maxInflight) {
        this.maxInflight = maxInflight;
    }

    public String getWillTopic() {
        return willTopic;
    }

    /**
     * The topic of the will message (Last Will and Testament), which the broker publishes when the connection of the
     * client ends without a DISCONNECT, for example when the network fails or the keep alive times out. It cannot
     * contain wildcards. The will message is set only when willPayload is set too.
     */
    public void setWillTopic(String willTopic) {
        this.willTopic = willTopic;
    }

    public String getWillPayload() {
        return willPayload;
    }

    /**
     * The payload of the will message (Last Will and Testament), as text that is converted to bytes with the default
     * charset of the JVM. The will message is set only when willTopic is set too.
     */
    public void setWillPayload(String willPayload) {
        this.willPayload = willPayload;
    }

    public int getWillQos() {
        return willQos;
    }

    /**
     * The QoS level (0, 1 or 2) with which the broker publishes the will message.
     */
    public void setWillQos(int willQos) {
        this.willQos = willQos;
    }

    public boolean isWillRetained() {
        return willRetained;
    }

    /**
     * Whether the broker publishes the will message as a retained message.
     */
    public void setWillRetained(boolean willRetained) {
        this.willRetained = willRetained;
    }

    public SocketFactory getSocketFactory() {
        return socketFactory;
    }

    /**
     * A custom javax.net.SocketFactory that the client uses to create its network sockets. For ssl:// and wss:// broker
     * URIs it must be a javax.net.ssl.SSLSocketFactory, and the sslClientProps option is then not used. For tcp:// and
     * ws:// it must not be an SSLSocketFactory. A factory of the wrong type fails the connect.
     */
    public void setSocketFactory(SocketFactory socketFactory) {
        this.socketFactory = socketFactory;
    }

    public Properties getSslClientProps() {
        return sslClientProps;
    }

    /**
     * The TLS settings for ssl:// and wss:// connections, as Paho SSL properties from which the client creates its
     * SSLSocketFactory. Not used when the socketFactory option is set. The keys are com.ibm.ssl.protocol (TLS when not
     * set), com.ibm.ssl.contextProvider, com.ibm.ssl.keyStore, com.ibm.ssl.keyStorePassword, com.ibm.ssl.keyStoreType,
     * com.ibm.ssl.keyStoreProvider, com.ibm.ssl.keyManager, com.ibm.ssl.trustStore, com.ibm.ssl.trustStorePassword,
     * com.ibm.ssl.trustStoreType, com.ibm.ssl.trustStoreProvider, com.ibm.ssl.trustManager,
     * com.ibm.ssl.enabledCipherSuites (a comma-separated list) and com.ibm.ssl.clientAuthentication. Any other key
     * fails the connect. A key store or trust store that is not set falls back to the javax.net.ssl system properties
     * of the JVM.
     */
    public void setSslClientProps(Properties sslClientProps) {
        this.sslClientProps = sslClientProps;
    }

    public boolean isHttpsHostnameVerificationEnabled() {
        return httpsHostnameVerificationEnabled;
    }

    /**
     * Whether the client verifies, in the TLS handshake of ssl:// and wss:// connections, that the certificate of the
     * broker matches the host name of the broker URI, as HTTPS does. When false, the client verifies the host name with
     * sslHostnameVerifier if that is set, and otherwise not at all.
     */
    public void setHttpsHostnameVerificationEnabled(boolean httpsHostnameVerificationEnabled) {
        this.httpsHostnameVerificationEnabled = httpsHostnameVerificationEnabled;
    }

    public HostnameVerifier getSslHostnameVerifier() {
        return sslHostnameVerifier;
    }

    /**
     * A custom javax.net.ssl.HostnameVerifier for ssl:// and wss:// connections. It is used only when
     * httpsHostnameVerificationEnabled is false: after the TLS handshake the client calls it with the host name of the
     * broker URI, and closes the connection with an SSLPeerUnverifiedException when it returns false.
     */
    public void setSslHostnameVerifier(HostnameVerifier sslHostnameVerifier) {
        this.sslHostnameVerifier = sslHostnameVerifier;
    }

    public boolean isCleanSession() {
        return cleanSession;
    }

    /**
     * The MQTT clean session flag. When true, the broker discards the session of the client identifier when the client
     * connects, and the session lasts only as long as the connection; the consumer unsubscribes from the topic when it
     * stops. When false, the broker keeps the subscriptions of the client identifier and queues the QoS 1 and QoS 2
     * messages for it while the client is offline, and delivers them when a client with the same identifier connects
     * again; this needs a fixed clientId, and the consumer does not unsubscribe when it stops.
     */
    public void setCleanSession(boolean cleanSession) {
        this.cleanSession = cleanSession;
    }

    public int getConnectionTimeout() {
        return connectionTimeout;
    }

    /**
     * The maximum time in seconds that the client waits to open the network connection to the broker: the TCP connect,
     * and also the TLS handshake for ssl:// and wss://. 0 means no timeout: the client waits until the connection
     * succeeds or fails. A negative value fails the start.
     */
    public void setConnectionTimeout(int connectionTimeout) {
        this.connectionTimeout = connectionTimeout;
    }

    public String getServerURIs() {
        return serverURIs;
    }

    /**
     * A comma-separated list of broker URIs (in the format of brokerUrl, without spaces) that the client connects to
     * instead of brokerUrl. The client tries them in order and connects to the first one that accepts the connection;
     * the connect fails when none does. Use it for brokers that share their session state (high availability; set
     * cleanSession to false for durable subscriptions), or for independent brokers to try in turn (set cleanSession to
     * true, as their state is not shared).
     */
    public void setServerURIs(String serverURIs) {
        this.serverURIs = serverURIs;
    }

    public int getMqttVersion() {
        return mqttVersion;
    }

    /**
     * The MQTT protocol version: 0 connects with MQTT 3.1.1 and falls back to MQTT 3.1 when that connect fails, 4 uses
     * only MQTT 3.1.1 and 3 uses only MQTT 3.1. Any other value fails the start.
     */
    public void setMqttVersion(int mqttVersion) {
        this.mqttVersion = mqttVersion;
    }

    public boolean isAutomaticReconnect() {
        return automaticReconnect;
    }

    /**
     * Whether the client reconnects to the broker by itself when the connection is lost. It waits 1 second before the
     * first attempt, and the wait doubles after each failed attempt while it is below maxReconnectDelay. After a
     * reconnect the consumer subscribes to its topic again. A failure of the first connect, when the consumer or
     * producer starts, is not retried.
     */
    public void setAutomaticReconnect(boolean automaticReconnect) {
        this.automaticReconnect = automaticReconnect;
    }

    public int getMaxReconnectDelay() {
        return maxReconnectDelay;
    }

    /**
     * The limit in milliseconds of the wait between two automatic reconnect attempts. The wait starts at 1 second and
     * doubles after each failed attempt while it is below this limit, so it stops growing at the first value that
     * reaches or passes the limit (with the default, at 128 seconds). Used only when automaticReconnect is true.
     */
    public void setMaxReconnectDelay(int maxReconnectDelay) {
        this.maxReconnectDelay = maxReconnectDelay;
    }

    public Properties getCustomWebSocketHeaders() {
        return customWebSocketHeaders;
    }

    /**
     * Extra HTTP headers that the client sends in the WebSocket opening handshake of ws:// and wss:// connections. Not
     * used for tcp:// and ssl://.
     */
    public void setCustomWebSocketHeaders(Properties customWebSocketHeaders) {
        this.customWebSocketHeaders = customWebSocketHeaders;
    }

    public int getExecutorServiceTimeout() {
        return executorServiceTimeout;
    }

    /**
     * The time in seconds that the Paho client waits for its executor service to terminate when it shuts down. It has
     * no effect: the Paho client version that this component uses never shuts down an executor service with it, and the
     * clients that the component creates have no executor service.
     */
    public void setExecutorServiceTimeout(int executorServiceTimeout) {
        this.executorServiceTimeout = executorServiceTimeout;
    }

    public PahoConfiguration copy() {
        try {
            return (PahoConfiguration) clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

    public boolean isManualAcksEnabled() {
        return this.manualAcksEnabled;
    }

    /**
     * Whether the consumer acknowledges each QoS 1 and QoS 2 message itself when the exchange completes successfully,
     * instead of the Paho client acknowledging it when the message callback returns. When the exchange fails, the
     * message is not acknowledged, and the broker sends it again only when the client reconnects to a session that the
     * broker kept (cleanSession=false). With a client set by the client option, the consumer does not switch that
     * client to manual acknowledgements: set that on the client itself.
     */
    public void setManualAcksEnabled(boolean manualAcksEnabled) {
        this.manualAcksEnabled = manualAcksEnabled;
    }

}
