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
package org.apache.camel.component.mina;

import java.nio.charset.Charset;
import java.util.List;

import org.apache.camel.LoggingLevel;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.mina.core.filterchain.IoFilter;
import org.apache.mina.filter.codec.ProtocolCodecFactory;

/**
 * Mina configuration
 */
@UriParams
public class MinaConfiguration implements Cloneable {

    @UriPath(enums = "tcp,udp,vm")
    @Metadata(required = true, description = "The transport protocol: tcp, udp or vm (a pipe within the same JVM).")
    private String protocol;
    @UriPath
    @Metadata(required = true,
              description = "The host name or IP address. A consumer listens on this address (use 0.0.0.0 for all network interfaces); a producer, or a consumer in client mode, connects to the server at this address. Not used by the vm protocol.")
    private String host;
    @UriPath
    @Metadata(required = true,
              description = "The port number. With the vm protocol the port identifies the pipe within the JVM.")
    private int port;
    @UriParam(defaultValue = "true",
              description = "Whether the endpoint is request-reply (true) or one-way (false). With true the producer waits for the reply of the server and the consumer writes the result of the route back to the client; with false the producer does not wait and the consumer writes nothing back.")
    private boolean sync = true;
    @UriParam(label = "codec",
              description = "Whether to use the text line codec, which reads and writes one line of text per message, when codec is not set. When false, the object serialization codec is used. Only used by the tcp and vm protocols.")
    private boolean textline;
    @UriParam(label = "codec",
              description = "The line delimiter of the text line codec: DEFAULT (the line separator of the platform), AUTO (reads a line that ends with LF or CRLF, writes LF), UNIX (LF), WINDOWS (CRLF) or MAC (CR). If not set, DEFAULT is used. Only used with textline=true.")
    private MinaTextLineDelimiter textlineDelimiter;
    @UriParam(label = "codec",
              description = "A custom Apache MINA ProtocolCodecFactory to encode and decode the messages, used instead of the default codec of the protocol.")
    private ProtocolCodecFactory codec;
    @UriParam(label = "codec",
              description = "The charset name used by the text line codec, and by the udp protocol to convert text to and from bytes. If not set, the default charset of the JVM is used.")
    private String encoding;
    @UriParam(defaultValue = "10000",
              description = "The maximum time in milliseconds to wait until a message is written to the session. The exchange fails if the write does not complete in time.")
    private long writeTimeout = 10000;
    @UriParam(defaultValue = "30000",
              description = "The time in milliseconds the producer waits for a reply when sync is enabled. It is also the connect timeout of the producer and of a consumer in client mode.")
    private long timeout = 30000;
    @UriParam(label = "producer,advanced", defaultValue = "true",
              description = "Whether the producer connects to the server on the first message instead of when it starts, so the producer can start while the server is not up yet.")
    private boolean lazySessionCreation = true;
    @UriParam(label = "advanced", security = "insecure:serialization",
              description = "Only used by the tcp and vm protocols. Transfers the exchange over the wire instead of just the body: the in and out body, the in and out headers, the exchange properties and variables, and the exception. The objects must be serializable; Camel leaves out the ones that are not and logs it at WARN level. The classes of the transferred objects must be allowed in objectCodecPattern.")
    @Deprecated
    private boolean transferExchange;
    @UriParam(description = "Whether to add the Apache MINA LoggingFilter to the filter chain, which logs the session events and the messages sent and received with SLF4J at INFO level (exceptions at WARN level).")
    private boolean minaLogger;
    @UriParam(label = "codec", defaultValue = "-1",
              description = "The maximum length of a line that the text line encoder writes. If 0 or less, the default of Apache MINA is used, which is Integer.MAX_VALUE.")
    private int encoderMaxLineLength = -1;
    @UriParam(label = "codec", defaultValue = "1024",
              description = "The maximum length of a line that the text line decoder reads. If 0 or less, the default of Apache MINA is used, which is 1024.")
    private int decoderMaxLineLength = 1024;
    @UriParam(label = "codec",
              description = "A list of Apache MINA IoFilter beans to add to the filter chain, given as bean references separated by comma.")
    private List<IoFilter> filters;
    @UriParam(label = "codec", defaultValue = "true",
              description = "Whether to install a default codec when codec is not set: the text line codec with textline=true, otherwise the object serialization codec. Set to false to install no codec, so the route receives and sends Apache MINA IoBuffer objects. Not used by the udp protocol, which installs its own byte array codec when codec is not set.")
    private boolean allowDefaultCodec = true;
    @UriParam(label = "codec", security = "insecure:serialization",
              description = "Accept the wildcard specified classes for Object deserialization, unless they are "
                            + "otherwise rejected. Multiple patterns can be separated by comma. This widens the "
                            + "codec's deserialization allow-list, so keep it as narrow as the route actually needs. "
                            + "Avoid *: it accepts every class the classpath can load from an untrusted peer, "
                            + "including Camel's own org.apache.camel types. Leaving the option unset is the safest "
                            + "choice - the codec then accepts only the small built-in set and refuses anything else.")
    private String objectCodecPattern;
    @UriParam(description = "Whether to close the session after each message: the consumer closes it after it writes the reply, and the producer after the exchange is done. The CamelMinaCloseSessionWhenComplete header overrides it.")
    private boolean disconnect;
    @UriParam(label = "advanced", defaultValue = "true",
              description = "Whether a synchronous consumer closes the session when the route ends with no body, so there is no reply to send back. Set to false to keep the session open. The producer always closes its session on a reply timeout.")
    private boolean disconnectOnNoReply = true;
    @UriParam(label = "advanced", defaultValue = "WARN",
              description = "The logging level to use when there is nothing to send: on the consumer (if sync is "
                            + "enabled) when there is no reply to send back, and on the producer when the message has "
                            + "no body.")
    private LoggingLevel noReplyLogLevel = LoggingLevel.WARN;
    @UriParam(label = "security",
              description = "The SSL/TLS configuration (key store, trust store, protocols and cipher suites). Only used by the tcp protocol.")
    private SSLContextParameters sslContextParameters;
    @UriParam(label = "security", defaultValue = "true", security = "insecure:ssl", insecureValue = "false",
              description = "Whether to check that the certificate of the server matches the host Camel connects "
                            + "to, when SSL is used by the producer, or by the consumer in client mode. When "
                            + "disabled, any certificate accepted by the trust store is accepted, whatever host it "
                            + "was issued for.")
    private boolean hostnameVerification = true;
    @UriParam(label = "advanced", defaultValue = "16",
              description = "The maximum number of threads of the worker pool that processes the I/O events of the sessions. Used by the tcp and udp protocols.")
    private int maximumPoolSize = 16; // 16 is the default mina setting
    @UriParam(label = "advanced", defaultValue = "true",
              description = "Whether the worker pool processes the events of a session in order, one at a time (Apache MINA OrderedThreadPoolExecutor). When false, an UnorderedThreadPoolExecutor processes them concurrently and in any order.")
    private boolean orderedThreadPoolExecutor = true;
    @UriParam(label = "producer,advanced", defaultValue = "true",
              description = "Whether the producer resolves the host name once and reuses the address. Set to false to resolve it again each time the producer opens a new connection, to pick up DNS changes.")
    private boolean cachedAddress = true;
    @UriParam(label = "consumer",
              description = "Whether the consumer connects as a TCP client to the server at host and port, and receives the messages the server sends, instead of listening for connections. Only used by the tcp protocol.")
    private boolean clientMode;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "If enabled and an Exchange failed processing on the consumer side the response written "
                            + "back to the remote peer won't contain the exception's class, message or stack trace.")
    private boolean muteException = true;

    /**
     * Returns a copy of this configuration
     */
    public MinaConfiguration copy() {
        try {
            return (MinaConfiguration) clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

    public String getCharsetName() {
        if (encoding == null) {
            return null;
        }
        if (!Charset.isSupported(encoding)) {
            throw new IllegalArgumentException("The encoding: " + encoding + " is not supported");
        }

        return Charset.forName(encoding).name();
    }

    public String getProtocol() {
        return protocol;
    }

    /**
     * The transport protocol: tcp, udp or vm (a pipe within the same JVM).
     */
    public void setProtocol(String protocol) {
        this.protocol = protocol;
    }

    public String getHost() {
        return host;
    }

    /**
     * The host name or IP address. A consumer listens on this address (use 0.0.0.0 for all network interfaces); a
     * producer, or a consumer in client mode, connects to the server at this address. Not used by the vm protocol.
     */
    public void setHost(String host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    /**
     * The port number. With the vm protocol the port identifies the pipe within the JVM.
     */
    public void setPort(int port) {
        this.port = port;
    }

    public boolean isSync() {
        return sync;
    }

    /**
     * Whether the endpoint is request-reply (true) or one-way (false). With true the producer waits for the reply of
     * the server and the consumer writes the result of the route back to the client; with false the producer does not
     * wait and the consumer writes nothing back.
     */
    public void setSync(boolean sync) {
        this.sync = sync;
    }

    public boolean isTextline() {
        return textline;
    }

    /**
     * Whether to use the text line codec, which reads and writes one line of text per message, when codec is not set.
     * When false, the object serialization codec is used. Only used by the tcp and vm protocols.
     */
    public void setTextline(boolean textline) {
        this.textline = textline;
    }

    public MinaTextLineDelimiter getTextlineDelimiter() {
        return textlineDelimiter;
    }

    /**
     * The line delimiter of the text line codec: DEFAULT (the line separator of the platform), AUTO (reads a line that
     * ends with LF or CRLF, writes LF), UNIX (LF), WINDOWS (CRLF) or MAC (CR). If not set, DEFAULT is used. Only used
     * with textline=true.
     */
    public void setTextlineDelimiter(MinaTextLineDelimiter textlineDelimiter) {
        this.textlineDelimiter = textlineDelimiter;
    }

    public ProtocolCodecFactory getCodec() {
        return codec;
    }

    /**
     * A custom Apache MINA ProtocolCodecFactory to encode and decode the messages, used instead of the default codec of
     * the protocol.
     */
    public void setCodec(ProtocolCodecFactory codec) {
        this.codec = codec;
    }

    public String getEncoding() {
        return encoding;
    }

    /**
     * The charset name used by the text line codec, and by the udp protocol to convert text to and from bytes. If not
     * set, the default charset of the JVM is used.
     */
    public void setEncoding(String encoding) {
        this.encoding = encoding;
    }

    public long getWriteTimeout() {
        return writeTimeout;
    }

    /**
     * The maximum time in milliseconds to wait until a message is written to the session. The exchange fails if the
     * write does not complete in time.
     */
    public void setWriteTimeout(long writeTimeout) {
        this.writeTimeout = writeTimeout;
    }

    public long getTimeout() {
        return timeout;
    }

    /**
     * The time in milliseconds the producer waits for a reply when sync is enabled. It is also the connect timeout of
     * the producer and of a consumer in client mode.
     */
    public void setTimeout(long timeout) {
        this.timeout = timeout;
    }

    public boolean isLazySessionCreation() {
        return lazySessionCreation;
    }

    /**
     * Whether the producer connects to the server on the first message instead of when it starts, so the producer can
     * start while the server is not up yet.
     */
    public void setLazySessionCreation(boolean lazySessionCreation) {
        this.lazySessionCreation = lazySessionCreation;
    }

    public boolean isTransferExchange() {
        return transferExchange;
    }

    /**
     * Only used by the tcp and vm protocols. Transfers the exchange over the wire instead of just the body: the in and
     * out body, the in and out headers, the exchange properties and variables, and the exception. The objects must be
     * serializable; Camel leaves out the ones that are not and logs it at WARN level. The classes of the transferred
     * objects must be allowed in objectCodecPattern.
     */
    public void setTransferExchange(boolean transferExchange) {
        this.transferExchange = transferExchange;
    }

    /**
     * The maximum length of a line that the text line encoder writes. If 0 or less, the default of Apache MINA is used,
     * which is Integer.MAX_VALUE.
     */
    public void setEncoderMaxLineLength(int encoderMaxLineLength) {
        this.encoderMaxLineLength = encoderMaxLineLength;
    }

    public int getEncoderMaxLineLength() {
        return encoderMaxLineLength;
    }

    /**
     * The maximum length of a line that the text line decoder reads. If 0 or less, the default of Apache MINA is used,
     * which is 1024.
     */
    public void setDecoderMaxLineLength(int decoderMaxLineLength) {
        this.decoderMaxLineLength = decoderMaxLineLength;
    }

    public int getDecoderMaxLineLength() {
        return decoderMaxLineLength;
    }

    public boolean isMinaLogger() {
        return minaLogger;
    }

    /**
     * Whether to add the Apache MINA LoggingFilter to the filter chain, which logs the session events and the messages
     * sent and received with SLF4J at INFO level (exceptions at WARN level).
     */
    public void setMinaLogger(boolean minaLogger) {
        this.minaLogger = minaLogger;
    }

    public List<IoFilter> getFilters() {
        return filters;
    }

    /**
     * A list of Apache MINA IoFilter beans to add to the filter chain, given as bean references separated by comma.
     */
    public void setFilters(List<IoFilter> filters) {
        this.filters = filters;
    }

    public boolean isDatagramProtocol() {
        return protocol.equals("udp");
    }

    /**
     * Whether to install a default codec when codec is not set: the text line codec with textline=true, otherwise the
     * object serialization codec. Set to false to install no codec, so the route receives and sends Apache MINA
     * IoBuffer objects. Not used by the udp protocol, which installs its own byte array codec when codec is not set.
     */
    public void setAllowDefaultCodec(boolean allowDefaultCodec) {
        this.allowDefaultCodec = allowDefaultCodec;
    }

    public boolean isAllowDefaultCodec() {
        return allowDefaultCodec;
    }

    public String getObjectCodecPattern() {
        return objectCodecPattern;
    }

    /**
     * Accept the wildcard specified classes for Object deserialization, unless they are otherwise rejected. Multiple
     * patterns can be separated by comma. This widens the codec's deserialization allow-list, so keep it as narrow as
     * the route actually needs. Avoid *: it accepts every class the classpath can load from an untrusted peer,
     * including Camel's own org.apache.camel types. Leaving the option unset is the safest choice - the codec then
     * accepts only the small built-in set and refuses anything else.
     */
    public void setObjectCodecPattern(String pattern) {
        this.objectCodecPattern = pattern;
    }

    public boolean isDisconnect() {
        return disconnect;
    }

    /**
     * Whether to close the session after each message: the consumer closes it after it writes the reply, and the
     * producer after the exchange is done. The CamelMinaCloseSessionWhenComplete header overrides it.
     */
    public void setDisconnect(boolean disconnect) {
        this.disconnect = disconnect;
    }

    public boolean isDisconnectOnNoReply() {
        return disconnectOnNoReply;
    }

    /**
     * Whether a synchronous consumer closes the session when the route ends with no body, so there is no reply to send
     * back. Set to false to keep the session open. The producer always closes its session on a reply timeout.
     */
    public void setDisconnectOnNoReply(boolean disconnectOnNoReply) {
        this.disconnectOnNoReply = disconnectOnNoReply;
    }

    public LoggingLevel getNoReplyLogLevel() {
        return noReplyLogLevel;
    }

    /**
     * The logging level to use when there is nothing to send: on the consumer (if sync is enabled) when there is no
     * reply to send back, and on the producer when the message has no body.
     */
    public void setNoReplyLogLevel(LoggingLevel noReplyLogLevel) {
        this.noReplyLogLevel = noReplyLogLevel;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * The SSL/TLS configuration (key store, trust store, protocols and cipher suites). Only used by the tcp protocol.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public boolean isHostnameVerification() {
        return hostnameVerification;
    }

    /**
     * Whether to check that the certificate of the server matches the host Camel connects to, when SSL is used by the
     * producer, or by the consumer in client mode. When disabled, any certificate accepted by the trust store is
     * accepted, whatever host it was issued for.
     */
    public void setHostnameVerification(boolean hostnameVerification) {
        this.hostnameVerification = hostnameVerification;
    }

    public int getMaximumPoolSize() {
        return maximumPoolSize;
    }

    /**
     * The maximum number of threads of the worker pool that processes the I/O events of the sessions. Used by the tcp
     * and udp protocols.
     */
    public void setMaximumPoolSize(int maximumPoolSize) {
        this.maximumPoolSize = maximumPoolSize;
    }

    public boolean isOrderedThreadPoolExecutor() {
        return orderedThreadPoolExecutor;
    }

    /**
     * Whether the worker pool processes the events of a session in order, one at a time (Apache MINA
     * OrderedThreadPoolExecutor). When false, an UnorderedThreadPoolExecutor processes them concurrently and in any
     * order.
     */
    public void setOrderedThreadPoolExecutor(boolean orderedThreadPoolExecutor) {
        this.orderedThreadPoolExecutor = orderedThreadPoolExecutor;
    }

    /**
     * Whether the producer resolves the host name once and reuses the address. Set to false to resolve it again each
     * time the producer opens a new connection, to pick up DNS changes.
     */
    public void setCachedAddress(boolean shouldCacheAddress) {
        this.cachedAddress = shouldCacheAddress;
    }

    public boolean isCachedAddress() {
        return cachedAddress;
    }

    /**
     * Whether the consumer connects as a TCP client to the server at host and port, and receives the messages the
     * server sends, instead of listening for connections. Only used by the tcp protocol.
     */
    public void setClientMode(boolean clientMode) {
        this.clientMode = clientMode;
    }

    public boolean isClientMode() {
        return clientMode;
    }

    /**
     * If enabled and an Exchange failed processing on the consumer side the response written back to the remote peer
     * won't contain the exception's class, message or stack trace.
     */
    public void setMuteException(boolean muteException) {
        this.muteException = muteException;
    }

    public boolean isMuteException() {
        return muteException;
    }

    // here we just shows the option setting of host, port, protocol
    public String getUriString() {
        return "mina:" + getProtocol() + ":" + getHost() + ":" + getPort();
    }
}
