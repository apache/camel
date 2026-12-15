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
package org.apache.camel.component.mllp;

import java.util.Objects;

import org.apache.camel.ExchangePattern;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The MLLP Component configuration.
 */
@UriParams
public class MllpConfiguration implements Cloneable {
    static final Logger LOG = LoggerFactory.getLogger(MllpConfiguration.class);

    // URI Parameters overridden from DefaultEndpoint
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Allows for bridging the consumer to the Camel routing Error Handler, which means any exceptions occurred"
                            + " while the consumer is trying to receive incoming messages, or the likes, will now be processed as a"
                            + " message and handled by the routing Error Handler. If disabled, the consumer will use the"
                            + " org.apache.camel.spi.ExceptionHandler to deal with exceptions by logging them at WARN or ERROR level"
                            + " and ignoring them.")
    boolean bridgeErrorHandler = true;

    @UriParam(label = "consumer,advanced", defaultValue = "InOut",
              description = "The exchange pattern of the endpoint. The consumer always creates InOut exchanges: with"
                            + " autoAck disabled, InOnly sends no acknowledgement when the route sets none, while InOut"
                            + " reports a missing acknowledgement as an error. With InOnly, the producer sends the message"
                            + " without waiting for an acknowledgement.")
    ExchangePattern exchangePattern = ExchangePattern.InOut;

    // camel-mllp specific URI parameters
    @UriParam(label = "advanced,consumer", defaultValue = "5",
              description = "The backlog of the server socket of the consumer: the maximum length of the queue of"
                            + " incoming connections that are not accepted yet. A connection that arrives when the queue is"
                            + " full is refused. A value of 0 or less uses the default of the JVM (50).")
    Integer backlog = 5;

    @UriParam(label = "advanced,consumer", defaultValue = "30000",
              description = "How long, in milliseconds, the consumer keeps trying to bind its server socket to the port"
                            + " when it starts. Without lenientBind, the consumer fails to start when the port is not bound"
                            + " within this time.")
    int bindTimeout = 30000;

    @UriParam(label = "advanced,consumer", defaultValue = "5000",
              description = "The time, in milliseconds, the consumer waits between two attempts to bind its server socket"
                            + " to the port (see bindTimeout).")
    int bindRetryInterval = 5000;

    @UriParam(label = "advanced,consumer", defaultValue = "false",
              description = "Whether the consumer starts without waiting for its server socket to be bound. When enabled,"
                            + " the consumer binds the port in a background thread, retrying until bindTimeout, and the"
                            + " route starts even when the port is not available yet. When disabled, the consumer fails to"
                            + " start when it cannot bind the port within bindTimeout.")
    boolean lenientBind;

    @UriParam(label = "advanced,consumer", defaultValue = "60000",
              description = "The SO_TIMEOUT, in milliseconds, of the server socket of the consumer: how long one accept()"
                            + " call waits for a new connection before the consumer checks that it is still running and"
                            + " waits again. It is also how long an idle thread of the consumer is kept.")
    int acceptTimeout = 60000;

    @UriParam(label = "advanced,producer", defaultValue = "30000",
              description = "The timeout, in milliseconds, for the producer to establish the TCP connection. 0 means no"
                            + " timeout.")
    int connectTimeout = 30000;

    @UriParam(label = "advanced", defaultValue = "15000",
              description = "The SO_TIMEOUT, in milliseconds, of the first read of a message: how long the producer waits"
                            + " for the acknowledgement to start arriving, and how long the consumer waits for data on a"
                            + " connection before it checks the idleTimeout and waits again.")
    int receiveTimeout = 15000;

    @UriParam(label = "advanced,consumer", defaultValue = "5",
              description = "The maximum number of client connections the consumer serves at the same time, each in its"
                            + " own thread. A new connection that arrives when this number of connections is active is"
                            + " reset.")
    int maxConcurrentConsumers = 5;

    @UriParam(label = "advanced,tcp", defaultValue = "null",
              description = "The time, in milliseconds, after which a connection with no activity is ended. The producer"
                            + " closes or resets its connection, as set by idleTimeoutStrategy, and opens a new one for the"
                            + " next message. The consumer resets a client connection that has received no message for this"
                            + " time, checked each time the receiveTimeout expires. Not set, or 0 or less, disables the idle"
                            + " timeout.")
    Integer idleTimeout;

    @UriParam(label = "advanced", defaultValue = "5000",
              description = "The SO_TIMEOUT, in milliseconds, used once the start of an MLLP frame has been received: how"
                            + " long each further read waits for the rest of the frame. When it expires, the producer fails"
                            + " the exchange with an MllpAcknowledgementTimeoutException, and the consumer resets the"
                            + " connection.")
    int readTimeout = 5000;

    @UriParam(label = "advanced,producer", defaultValue = "true",
              description = "Whether to enable the SO_KEEPALIVE socket option on the TCP connections of the producer and"
                            + " of the consumer.")
    Boolean keepAlive = true;

    @UriParam(label = "advanced,producer", defaultValue = "true",
              description = "Whether to enable the TCP_NODELAY socket option (which disables Nagle's algorithm) on the"
                            + " TCP connections of the producer and of the consumer.")
    Boolean tcpNoDelay = true;

    @UriParam(label = "advanced,consumer", defaultValue = "false",
              description = "Whether to enable the SO_REUSEADDR socket option, on the server socket of the consumer and"
                            + " on the socket of the producer.")
    Boolean reuseAddress = false;

    @UriParam(label = "advanced", defaultValue = "8192",
              description = "The SO_RCVBUF socket option, in bytes: the size of the receive buffer of the operating"
                            + " system for the sockets of the producer and of the consumer. The operating system takes it as"
                            + " a hint. A value of 0 or less keeps the default of the operating system.")
    Integer receiveBufferSize = 8192;

    @UriParam(label = "advanced", defaultValue = "8192",
              description = "The SO_SNDBUF socket option, in bytes: the size of the send buffer of the operating system"
                            + " for the TCP connections of the producer and of the consumer. The operating system takes it"
                            + " as a hint. A value of 0 or less keeps the default of the operating system.")
    Integer sendBufferSize = 8192;

    @UriParam(defaultValue = "true",
              description = "Whether the consumer generates the HL7 acknowledgement it sends back: AA when the exchange"
                            + " completes, AE when it fails, or the type set in the CamelMllpAcknowledgementType exchange"
                            + " property. An acknowledgement that the route sets in the CamelMllpAcknowledgement or"
                            + " CamelMllpAcknowledgementString exchange property is sent instead. The"
                            + " CamelMllpAutoAcknowledge exchange property overrides this option for one exchange.")
    boolean autoAck = true;

    @UriParam(defaultValue = "true",
              description = "Whether the consumer sets the CamelMllp headers from the fields of the MSH segment of the"
                            + " received message, such as CamelMllpMessageType from MSH-9.")
    boolean hl7Headers = true;

    @UriParam(defaultValue = "true",
              description = "Whether an MLLP frame must end with END_OF_BLOCK (0x1c) followed by END_OF_DATA (a carriage"
                            + " return, 0x0d), as the MLLP standard specifies. Some systems do not send the final"
                            + " END_OF_DATA byte: disable this option to accept a frame that ends with END_OF_BLOCK. Applies"
                            + " to the messages the consumer receives and the acknowledgements the producer receives.")
    boolean requireEndOfData = true;

    @UriParam(defaultValue = "true",
              description = "Whether the consumer sets the body to a String, decoded in the charset named in MSH-18 of"
                            + " the message, or in charsetName when the message has no MSH-18 or MSH-18 names a charset that"
                            + " is not supported. When disabled, the body is the byte array as received, and the"
                            + " CamelCharsetName exchange property holds that charset.")
    boolean stringPayload = true;

    @UriParam(defaultValue = "false",
              description = "Whether to validate the HL7 payloads received (an MSH segment first, a segment delimiter at"
                            + " the end, no MLLP framing bytes inside). The consumer fails the exchange of an invalid"
                            + " message with an MllpInvalidMessageException. The producer fails the exchange with an"
                            + " MllpInvalidAcknowledgementException when the acknowledgement is invalid or has no MSA"
                            + " segment.")
    boolean validatePayload;

    @UriParam(description = "The charset of an HL7 message that has no MSH-18. The consumer decodes, and the producer encodes, a"
                            + " message in the charset named in MSH-18 of the message, and in this charset when the message has no"
                            + " MSH-18, or MSH-18 names a charset that is not supported. The CamelCharsetName header and exchange"
                            + " property are not used. The default is the defaultCharset of the component (ISO-8859-1).")
    String charsetName;

    @UriParam(label = "advanced,producer", defaultValue = "RESET",
              description = "What the producer does with a connection that has been idle for idleTimeout: RESET sets"
                            + " SO_LINGER to 0 and closes the socket, which resets the connection; CLOSE closes the socket"
                            + " gracefully. The consumer always resets an idle connection.")
    MllpIdleTimeoutStrategy idleTimeoutStrategy = MllpIdleTimeoutStrategy.RESET;

    @UriParam(label = "advanced", defaultValue = "2048",
              description = "Minimum size, in bytes, of the buffer used when receiving or sending data over the wire.")
    int minBufferSize = 2048;
    @UriParam(label = "advanced", defaultValue = "" + 0x40000000,
              description = "Maximum size, in bytes, of the buffer used when receiving or sending data over the wire.")
    int maxBufferSize = 0x40000000;

    @UriParam(label = "security",
              description = "Sets the SSLContextParameters for securing TCP connections. If set, the MLLP component will use SSL/TLS"
                            + " for securing both producer and consumer TCP connections. This allows the configuration of trust stores,"
                            + " key stores, protocols, and other SSL/TLS settings. If not set, the MLLP component will use plain TCP"
                            + " communication.")
    private SSLContextParameters sslContextParameters;

    @UriParam(label = "producer,security", defaultValue = "true", security = "insecure:ssl", insecureValue = "false",
              description = "Whether the producer checks that the certificate of the server matches the host it connects to, when"
                            + " SSL/TLS is used. When disabled, any certificate accepted by the trust store is accepted, whatever host"
                            + " it was issued for.")
    boolean hostnameVerification = true;

    public MllpConfiguration() {
    }

    public static void copy(MllpConfiguration source, MllpConfiguration target) {
        if (source == null) {
            LOG.warn(
                    "Values were not copied by MllpConfiguration.copy(MllpConfiguration source, MllpConfiguration target) - source argument is null");
        } else if (target == null) {
            LOG.warn(
                    "Values were not copied by MllpConfiguration.copy(MllpConfiguration source, MllpConfiguration target) - target argument is null");
        } else {
            target.bridgeErrorHandler = source.bridgeErrorHandler;
            target.exchangePattern = source.exchangePattern;

            target.backlog = source.backlog;
            target.bindTimeout = source.bindTimeout;
            target.bindRetryInterval = source.bindRetryInterval;
            target.acceptTimeout = source.acceptTimeout;
            target.connectTimeout = source.connectTimeout;
            target.receiveTimeout = source.receiveTimeout;
            target.idleTimeout = source.idleTimeout;
            target.idleTimeoutStrategy = source.idleTimeoutStrategy;
            target.readTimeout = source.readTimeout;
            target.keepAlive = source.keepAlive;
            target.tcpNoDelay = source.tcpNoDelay;
            target.reuseAddress = source.reuseAddress;
            target.receiveBufferSize = source.receiveBufferSize;
            target.sendBufferSize = source.sendBufferSize;
            target.autoAck = source.autoAck;
            target.hl7Headers = source.hl7Headers;
            target.requireEndOfData = source.requireEndOfData;
            target.stringPayload = source.stringPayload;
            target.validatePayload = source.validatePayload;
            target.charsetName = source.charsetName;
            target.maxConcurrentConsumers = source.maxConcurrentConsumers;
            target.sslContextParameters = source.sslContextParameters;
            target.hostnameVerification = source.hostnameVerification;
        }
    }

    public MllpConfiguration copy() {
        MllpConfiguration target = new MllpConfiguration();

        MllpConfiguration.copy(this, target);

        return target;
    }

    public void copy(MllpConfiguration source) {
        MllpConfiguration.copy(source, this);
    }

    public boolean isBridgeErrorHandler() {
        return bridgeErrorHandler;
    }

    /**
     * Allows for bridging the consumer to the Camel routing Error Handler, which means any exceptions occurred while
     * the consumer is trying to receive incoming messages, or the likes, will now be processed as a message and handled
     * by the routing Error Handler. If disabled, the consumer will use the org.apache.camel.spi.ExceptionHandler to
     * deal with exceptions by logging them at WARN or ERROR level and ignoring them.
     */
    public void setBridgeErrorHandler(boolean bridgeErrorHandler) {
        this.bridgeErrorHandler = bridgeErrorHandler;
    }

    public ExchangePattern getExchangePattern() {
        return exchangePattern;
    }

    /**
     * The exchange pattern of the endpoint. The consumer always creates InOut exchanges: with autoAck disabled, InOnly
     * sends no acknowledgement when the route sets none, while InOut reports a missing acknowledgement as an error.
     * With InOnly, the producer sends the message without waiting for an acknowledgement.
     */
    public void setExchangePattern(ExchangePattern exchangePattern) {
        this.exchangePattern = exchangePattern;
    }

    public boolean hasCharsetName() {
        return charsetName != null && !charsetName.isEmpty();
    }

    public String getCharsetName() {
        return charsetName;
    }

    /**
     * The charset of an HL7 message that has no MSH-18. The consumer decodes, and the producer encodes, a message in
     * the charset named in MSH-18 of the message, and in this charset when the message has no MSH-18, or MSH-18 names a
     * charset that is not supported. The CamelCharsetName header and exchange property are not used. The default is the
     * defaultCharset of the component (ISO-8859-1).
     */
    public void setCharsetName(String charsetName) {
        this.charsetName = charsetName;
    }

    public boolean hasBacklog() {
        return backlog != null && backlog > 0;
    }

    public Integer getBacklog() {
        return backlog;
    }

    /**
     * The backlog of the server socket of the consumer: the maximum length of the queue of incoming connections that
     * are not accepted yet. A connection that arrives when the queue is full is refused. A value of 0 or less uses the
     * default of the JVM (50).
     */
    public void setBacklog(Integer backlog) {
        this.backlog = backlog;
    }

    public int getBindTimeout() {
        return bindTimeout;
    }

    /**
     * How long, in milliseconds, the consumer keeps trying to bind its server socket to the port when it starts.
     * Without lenientBind, the consumer fails to start when the port is not bound within this time.
     */
    public void setBindTimeout(int bindTimeout) {
        this.bindTimeout = bindTimeout;
    }

    public int getBindRetryInterval() {
        return bindRetryInterval;
    }

    /**
     * The time, in milliseconds, the consumer waits between two attempts to bind its server socket to the port (see
     * bindTimeout).
     */
    public void setBindRetryInterval(int bindRetryInterval) {
        this.bindRetryInterval = bindRetryInterval;
    }

    public int getAcceptTimeout() {
        return acceptTimeout;
    }

    public boolean isLenientBind() {
        return lenientBind;
    }

    /**
     * Whether the consumer starts without waiting for its server socket to be bound. When enabled, the consumer binds
     * the port in a background thread, retrying until bindTimeout, and the route starts even when the port is not
     * available yet. When disabled, the consumer fails to start when it cannot bind the port within bindTimeout.
     */
    public void setLenientBind(boolean lenientBind) {
        this.lenientBind = lenientBind;
    }

    /**
     * The SO_TIMEOUT, in milliseconds, of the server socket of the consumer: how long one accept() call waits for a new
     * connection before the consumer checks that it is still running and waits again. It is also how long an idle
     * thread of the consumer is kept.
     */
    public void setAcceptTimeout(int acceptTimeout) {
        this.acceptTimeout = acceptTimeout;
    }

    public int getConnectTimeout() {
        return connectTimeout;
    }

    /**
     * The timeout, in milliseconds, for the producer to establish the TCP connection. 0 means no timeout.
     */
    public void setConnectTimeout(int connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public int getReceiveTimeout() {
        return receiveTimeout;
    }

    /**
     * The SO_TIMEOUT, in milliseconds, of the first read of a message: how long the producer waits for the
     * acknowledgement to start arriving, and how long the consumer waits for data on a connection before it checks the
     * idleTimeout and waits again.
     */
    public void setReceiveTimeout(int receiveTimeout) {
        this.receiveTimeout = receiveTimeout;
    }

    public int getMaxConcurrentConsumers() {
        return maxConcurrentConsumers;
    }

    /**
     * The maximum number of client connections the consumer serves at the same time, each in its own thread. A new
     * connection that arrives when this number of connections is active is reset.
     */
    public void setMaxConcurrentConsumers(int maxConcurrentConsumers) {
        this.maxConcurrentConsumers = maxConcurrentConsumers;
    }

    public boolean hasIdleTimeout() {
        return idleTimeout != null && idleTimeout > 0;
    }

    public Integer getIdleTimeout() {
        return idleTimeout;
    }

    /**
     * The time, in milliseconds, after which a connection with no activity is ended. The producer closes or resets its
     * connection, as set by idleTimeoutStrategy, and opens a new one for the next message. The consumer resets a client
     * connection that has received no message for this time, checked each time the receiveTimeout expires. Not set, or
     * 0 or less, disables the idle timeout.
     */
    public void setIdleTimeout(Integer idleTimeout) {
        this.idleTimeout = idleTimeout;
    }

    public int getReadTimeout() {
        return readTimeout;
    }

    /**
     * The SO_TIMEOUT, in milliseconds, used once the start of an MLLP frame has been received: how long each further
     * read waits for the rest of the frame. When it expires, the producer fails the exchange with an
     * MllpAcknowledgementTimeoutException, and the consumer resets the connection.
     */
    public void setReadTimeout(int readTimeout) {
        this.readTimeout = readTimeout;
    }

    public boolean hasKeepAlive() {
        return keepAlive != null;
    }

    public Boolean getKeepAlive() {
        return keepAlive;
    }

    /**
     * Whether to enable the SO_KEEPALIVE socket option on the TCP connections of the producer and of the consumer.
     */
    public void setKeepAlive(Boolean keepAlive) {
        this.keepAlive = keepAlive;
    }

    public boolean hasTcpNoDelay() {
        return tcpNoDelay != null;
    }

    public Boolean getTcpNoDelay() {
        return tcpNoDelay;
    }

    /**
     * Whether to enable the TCP_NODELAY socket option (which disables Nagle's algorithm) on the TCP connections of the
     * producer and of the consumer.
     */
    public void setTcpNoDelay(Boolean tcpNoDelay) {
        this.tcpNoDelay = tcpNoDelay;
    }

    public boolean hasReuseAddress() {
        return reuseAddress != null;
    }

    public Boolean getReuseAddress() {
        return reuseAddress;
    }

    /**
     * Whether to enable the SO_REUSEADDR socket option, on the server socket of the consumer and on the socket of the
     * producer.
     */
    public void setReuseAddress(Boolean reuseAddress) {
        this.reuseAddress = reuseAddress;
    }

    public boolean hasReceiveBufferSize() {
        return receiveBufferSize != null && receiveBufferSize > 0;
    }

    public int getReceiveBufferSize() {
        return receiveBufferSize;
    }

    /**
     * The SO_RCVBUF socket option, in bytes: the size of the receive buffer of the operating system for the sockets of
     * the producer and of the consumer. The operating system takes it as a hint. A value of 0 or less keeps the default
     * of the operating system.
     */
    public void setReceiveBufferSize(Integer receiveBufferSize) {
        this.receiveBufferSize = receiveBufferSize;
    }

    public boolean hasSendBufferSize() {
        return sendBufferSize != null && sendBufferSize > 0;
    }

    public int getSendBufferSize() {
        return sendBufferSize;
    }

    /**
     * The SO_SNDBUF socket option, in bytes: the size of the send buffer of the operating system for the TCP
     * connections of the producer and of the consumer. The operating system takes it as a hint. A value of 0 or less
     * keeps the default of the operating system.
     */
    public void setSendBufferSize(Integer sendBufferSize) {
        this.sendBufferSize = sendBufferSize;
    }

    public boolean isAutoAck() {
        return autoAck;
    }

    /**
     * Whether the consumer generates the HL7 acknowledgement it sends back: AA when the exchange completes, AE when it
     * fails, or the type set in the CamelMllpAcknowledgementType exchange property. An acknowledgement that the route
     * sets in the CamelMllpAcknowledgement or CamelMllpAcknowledgementString exchange property is sent instead. The
     * CamelMllpAutoAcknowledge exchange property overrides this option for one exchange.
     */
    public void setAutoAck(boolean autoAck) {
        this.autoAck = autoAck;
    }

    public boolean isHl7Headers() {
        return hl7Headers;
    }

    public boolean getHl7Headers() {
        return isHl7Headers();
    }

    /**
     * Whether the consumer sets the CamelMllp headers from the fields of the MSH segment of the received message, such
     * as CamelMllpMessageType from MSH-9.
     */
    public void setHl7Headers(boolean hl7Headers) {
        this.hl7Headers = hl7Headers;
    }

    public boolean isRequireEndOfData() {
        return requireEndOfData;
    }

    /**
     * Whether an MLLP frame must end with END_OF_BLOCK (0x1c) followed by END_OF_DATA (a carriage return, 0x0d), as the
     * MLLP standard specifies. Some systems do not send the final END_OF_DATA byte: disable this option to accept a
     * frame that ends with END_OF_BLOCK. Applies to the messages the consumer receives and the acknowledgements the
     * producer receives.
     */
    public void setRequireEndOfData(boolean requireEndOfData) {
        this.requireEndOfData = requireEndOfData;
    }

    public boolean isStringPayload() {
        return stringPayload;
    }

    /**
     * Whether the consumer sets the body to a String, decoded in the charset named in MSH-18 of the message, or in
     * charsetName when the message has no MSH-18 or MSH-18 names a charset that is not supported. When disabled, the
     * body is the byte array as received, and the CamelCharsetName exchange property holds that charset.
     */
    public void setStringPayload(boolean stringPayload) {
        this.stringPayload = stringPayload;
    }

    public boolean isValidatePayload() {
        return validatePayload;
    }

    /**
     * Whether to validate the HL7 payloads received (an MSH segment first, a segment delimiter at the end, no MLLP
     * framing bytes inside). The consumer fails the exchange of an invalid message with an MllpInvalidMessageException.
     * The producer fails the exchange with an MllpInvalidAcknowledgementException when the acknowledgement is invalid
     * or has no MSA segment.
     */
    public void setValidatePayload(boolean validatePayload) {
        this.validatePayload = validatePayload;
    }

    public MllpIdleTimeoutStrategy getIdleTimeoutStrategy() {
        return idleTimeoutStrategy;
    }

    /**
     * What the producer does with a connection that has been idle for idleTimeout: RESET sets SO_LINGER to 0 and closes
     * the socket, which resets the connection; CLOSE closes the socket gracefully. The consumer always resets an idle
     * connection.
     */
    public void setIdleTimeoutStrategy(MllpIdleTimeoutStrategy idleTimeoutStrategy) {
        this.idleTimeoutStrategy = idleTimeoutStrategy;
    }

    public int getMinBufferSize() {
        return minBufferSize;
    }

    /**
     * Minimum size, in bytes, of the buffer used when receiving or sending data over the wire.
     */
    public void setMinBufferSize(int minBufferSize) {
        this.minBufferSize = minBufferSize;
    }

    public int getMaxBufferSize() {
        return maxBufferSize;
    }

    /**
     * Maximum size, in bytes, of the buffer used when receiving or sending data over the wire.
     */
    public void setMaxBufferSize(int maxBufferSize) {
        this.maxBufferSize = maxBufferSize;
    }

    /**
     * Gets the SSLContextParameters for securing TCP connections.
     *
     * Returns the SSLContextParameters that configure SSL/TLS settings for the MLLP component. If null, plain TCP
     * communication will be used.
     *
     * @return the configured SSLContextParameters, or null if not set.
     */
    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * Sets the SSLContextParameters for securing TCP connections. If set, the MLLP component will use SSL/TLS for
     * securing both producer and consumer TCP connections. This allows the configuration of trust stores, key stores,
     * protocols, and other SSL/TLS settings. If not set, the MLLP component will use plain TCP communication.
     *
     * @param sslContextParameters the SSLContextParameters to use for secure connections.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public boolean isHostnameVerification() {
        return hostnameVerification;
    }

    /**
     * Whether the producer checks that the certificate of the server matches the host it connects to, when SSL/TLS is
     * used. When disabled, any certificate accepted by the trust store is accepted, whatever host it was issued for.
     */
    public void setHostnameVerification(boolean hostnameVerification) {
        this.hostnameVerification = hostnameVerification;
    }

    @Override
    public int hashCode() {
        return Objects.hash(bridgeErrorHandler,
                exchangePattern,
                backlog,
                bindTimeout,
                bindRetryInterval,
                acceptTimeout,
                connectTimeout,
                receiveTimeout,
                maxConcurrentConsumers,
                idleTimeout,
                idleTimeoutStrategy,
                readTimeout,
                keepAlive,
                tcpNoDelay,
                reuseAddress,
                receiveBufferSize,
                sendBufferSize,
                autoAck,
                hl7Headers,
                requireEndOfData,
                stringPayload,
                validatePayload,
                charsetName,
                minBufferSize,
                maxBufferSize,
                sslContextParameters,
                hostnameVerification);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }

        if (!(o instanceof MllpConfiguration)) {
            return false;
        }

        MllpConfiguration rhs = (MllpConfiguration) o;

        return bridgeErrorHandler == rhs.bridgeErrorHandler
                && exchangePattern == rhs.exchangePattern
                && bindTimeout == rhs.bindTimeout
                && bindRetryInterval == rhs.bindRetryInterval
                && acceptTimeout == rhs.acceptTimeout
                && connectTimeout == rhs.connectTimeout
                && receiveTimeout == rhs.receiveTimeout
                && readTimeout == rhs.readTimeout
                && autoAck == rhs.autoAck
                && hl7Headers == rhs.hl7Headers
                && requireEndOfData == rhs.requireEndOfData
                && stringPayload == rhs.stringPayload
                && validatePayload == rhs.validatePayload
                && idleTimeoutStrategy == rhs.idleTimeoutStrategy
                && minBufferSize == rhs.minBufferSize
                && maxBufferSize == rhs.maxBufferSize
                && hostnameVerification == rhs.hostnameVerification
                && Objects.equals(backlog, rhs.backlog)
                && Objects.equals(maxConcurrentConsumers, rhs.maxConcurrentConsumers)
                && Objects.equals(idleTimeout, rhs.idleTimeout)
                && Objects.equals(keepAlive, rhs.keepAlive)
                && Objects.equals(tcpNoDelay, rhs.tcpNoDelay)
                && Objects.equals(reuseAddress, rhs.reuseAddress)
                && Objects.equals(receiveBufferSize, rhs.receiveBufferSize)
                && Objects.equals(sendBufferSize, rhs.sendBufferSize)
                && Objects.equals(charsetName, rhs.charsetName)
                && Objects.equals(sslContextParameters, rhs.sslContextParameters);
    }

    @Override
    public String toString() {
        return "MllpConfiguration{"
               + "bridgeErrorHandler=" + bridgeErrorHandler
               + ", exchangePattern=" + exchangePattern
               + ", backlog=" + backlog
               + ", bindTimeout=" + bindTimeout
               + ", bindRetryInterval=" + bindRetryInterval
               + ", acceptTimeout=" + acceptTimeout
               + ", connectTimeout=" + connectTimeout
               + ", receiveTimeout=" + receiveTimeout
               + ", maxConcurrentConsumers=" + maxConcurrentConsumers
               + ", idleTimeout=" + idleTimeout
               + ", idleTimeoutStrategy=" + idleTimeoutStrategy
               + ", readTimeout=" + readTimeout
               + ", keepAlive=" + keepAlive
               + ", tcpNoDelay=" + tcpNoDelay
               + ", reuseAddress=" + reuseAddress
               + ", receiveBufferSize=" + receiveBufferSize
               + ", sendBufferSize=" + sendBufferSize
               + ", autoAck=" + autoAck
               + ", hl7Headers=" + hl7Headers
               + ", requireEndOfData=" + requireEndOfData
               + ", stringPayload=" + stringPayload
               + ", validatePayload=" + validatePayload
               + ", minBufferSize=" + minBufferSize
               + ", maxBufferSize=" + maxBufferSize
               + ", charsetName='" + charsetName + '\''
               + ", sslContextParameters=" + sslContextParameters
               + ", hostnameVerification=" + hostnameVerification
               + '}';
    }
}
