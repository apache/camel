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
package org.apache.camel.component.netty;

import java.io.File;
import java.net.URI;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandler;
import io.netty.handler.codec.Delimiters;
import io.netty.handler.ssl.SslHandler;
import io.netty.util.CharsetUtil;
import org.apache.camel.Exchange;
import org.apache.camel.LoggingLevel;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.PropertyConfigurer;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.PropertyBindingSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.PropertiesHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@UriParams
@Configurer
public class NettyConfiguration extends NettyServerBootstrapConfiguration implements Cloneable {
    private static final Logger LOG = LoggerFactory.getLogger(NettyConfiguration.class);

    private transient List<ChannelHandler> encodersList = new ArrayList<>();
    private transient List<ChannelHandler> decodersList = new ArrayList<>();
    private transient boolean defaultStringCodec;

    @UriParam(label = "producer",
              description = "The time in milliseconds that the producer waits for the reply of the remote server. It uses Netty's"
                            + " ReadTimeoutHandler: the exchange fails with a ReadTimeoutException when no data is read on the"
                            + " channel within this time. 0 (the default) means no timeout. The CamelNettyRequestTimeout header"
                            + " overrides it per message.")
    private long requestTimeout;
    @UriParam(defaultValue = "true",
              description = "Whether the endpoint uses request-reply (true) or one-way (false). With true the producer waits for"
                            + " the reply of the remote server, and the consumer writes the result of the route back as the reply."
                            + " With false the producer does not wait for a reply, and the consumer sends none.")
    private boolean sync = true;
    @UriParam(label = "codec",
              description = "Whether to use the text line codec when no encoders and decoders are set: each message is a line of"
                            + " text that ends with the delimiter, and the body is converted to a String before it is sent. When"
                            + " false, the default codec is a String codec without framing, so over TCP each read from the socket"
                            + " becomes one message.")
    private boolean textline;
    @UriParam(label = "codec", defaultValue = "LINE", enums = "LINE,NULL",
              description = "The delimiter of the textline codec: LINE (a line break, LF or CR LF) or NULL (a null byte).")
    private TextLineDelimiter delimiter = TextLineDelimiter.LINE;
    @UriParam(label = "codec", defaultValue = "true",
              description = "Whether or not to auto append missing end delimiter when sending using the textline codec.")
    private boolean autoAppendDelimiter = true;
    @UriParam(label = "codec", defaultValue = "1024",
              description = "The maximum length in bytes of a line that the textline codec decodes. A longer line is dropped and"
                            + " fails with a Netty TooLongFrameException.")
    private int decoderMaxLineLength = 1024;
    @UriParam(label = "codec",
              description = "The charset (such as UTF-8 or ISO-8859-1) of the String codec that Camel installs (the textline"
                            + " codec or the default String codec). UTF-8 when not set. When set, it is also set as the charset of"
                            + " the exchanges (the CamelCharsetName exchange property).")
    private String encoding;
    @UriParam(label = "codec",
              description = "The encoders (Netty ChannelHandler) to add to the channel pipeline, as a comma-separated list of"
                            + " references to beans in the registry, each prefixed with #.")
    private String encoders;
    @UriParam(label = "codec",
              description = "The decoders (Netty ChannelHandler) to add to the channel pipeline, as a comma-separated list of"
                            + " references to beans in the registry, each prefixed with #.")
    private String decoders;
    @UriParam(label = "common,security",
              description = "To enable hostname verification on the client SSLEngine. It is also enabled by the"
                            + " endpointIdentificationAlgorithm of the client parameters of the sslContextParameters.",
              security = "insecure:ssl", insecureValue = "false")
    private boolean hostnameVerification;
    @UriParam(label = "common",
              description = "Whether to close the channel after use: the producer closes it when the reply is received (or when"
                            + " the request is written, if sync is false), and the consumer closes it after it writes the reply."
                            + " The CamelNettyCloseChannelWhenComplete header overrides it per message.")
    private boolean disconnect;
    @UriParam(label = "producer,advanced", defaultValue = "true",
              description = "Whether the producer opens its first connection when the first message is sent (true), or when it"
                            + " starts (false). With false, the producer fails to start when the remote server cannot be reached.")
    private boolean lazyChannelCreation = true;
    @UriParam(label = "advanced", security = "insecure:serialization",
              description = "Only used for TCP. You can transfer the exchange over the wire instead of just the body. The following fields are"
                            + " transferred: In body, Out body, fault body, In headers, Out headers, fault headers, exchange properties, exchange"
                            + " exception. This requires that the objects are serializable. Camel will exclude any non-serializable objects and"
                            + " log it at WARN level. The connection headers (CamelNettyRemoteAddress, CamelNettyLocalAddress,"
                            + " CamelNettyChannelHandlerContext, CamelNettySSLSession and the CamelNettySSLClientCert headers) and the"
                            + " CamelNettyRemoteAddress and CamelNettyChannel exchange properties are always the ones of the receiving"
                            + " side: the connection it accepted is the source of truth, and these values are never taken from the"
                            + " transferred exchange.")
    private boolean transferExchange;
    @UriParam(label = "advanced", security = "insecure:serialization",
              description = "Only used for TCP when transferExchange is true. When set to true, serializable objects in headers and properties"
                            + " will be added to the exchange. Otherwise Camel will exclude any non-serializable objects and log it at WARN level.")
    private boolean allowSerializedHeaders;
    @UriParam(label = "consumer,advanced", defaultValue = "true",
              description = "Whether the consumer closes the channel when sync is true and there is no reply to write back (the"
                            + " body is null), so the client does not wait for a reply.")
    private boolean disconnectOnNoReply = true;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "If enabled and an Exchange failed processing on the consumer side the response written back to the remote peer"
                            + " won't contain the exception's class, message or stack trace.")
    private boolean muteException = true;
    @UriParam(label = "advanced", defaultValue = "WARN", enums = "TRACE,DEBUG,INFO,WARN,ERROR,OFF",
              description = "The logging level to use when there is nothing to send: on the consumer (if sync is enabled) when there is no reply to send back, and on the producer when the message has no body.")
    private LoggingLevel noReplyLogLevel = LoggingLevel.WARN;
    @UriParam(label = "consumer,advanced", defaultValue = "WARN", enums = "TRACE,DEBUG,INFO,WARN,ERROR,OFF",
              description = "The logging level at which the consumer logs the exceptions it catches, other than a"
                            + " java.nio.channels.ClosedChannelException (see serverClosedChannelExceptionCaughtLogLevel).")
    private LoggingLevel serverExceptionCaughtLogLevel = LoggingLevel.WARN;
    @UriParam(label = "consumer,advanced", defaultValue = "DEBUG", enums = "TRACE,DEBUG,INFO,WARN,ERROR,OFF",
              description = "If the server (NettyConsumer) catches an java.nio.channels.ClosedChannelException then its logged using this"
                            + " logging level. This is used to avoid logging the closed channel exceptions, as clients can disconnect abruptly"
                            + " and then cause a flood of closed exceptions in the Netty server.")
    private LoggingLevel serverClosedChannelExceptionCaughtLogLevel = LoggingLevel.DEBUG;
    @UriParam(label = "codec", defaultValue = "true",
              description = "Whether to install the default codec (a String codec, or the textline or UDP byte array codec) when"
                            + " no encoders and decoders are set. When false, no codec is installed and the messages are Netty"
                            + " ByteBuf.")
    private boolean allowDefaultCodec = true;
    @UriParam(label = "producer,advanced",
              description = "A custom ClientInitializerFactory that builds the channel pipeline (handlers, encoders and decoders)"
                            + " of the producer, instead of the default one.")
    private ClientInitializerFactory clientInitializerFactory;
    @UriParam(label = "consumer,advanced", defaultValue = "true",
              description = "Whether the consumer routes the messages on the threads of the EventExecutorGroup of the component"
                            + " (see maximumPoolSize and executorService), which keeps the messages of a channel in order and keeps"
                            + " the Netty event loop free when the route blocks. When false, the messages are routed on the Netty"
                            + " worker (event loop) threads.")
    private boolean usingExecutorService = true;
    @UriParam(label = "producer,advanced", defaultValue = "-1",
              description = "The maximum number of channels (connections) in the producer pool, in use or idle. A negative value"
                            + " means no limit. Do not set it too low (such as 1): the pool needs room for a new channel, for"
                            + " example when a retry happens, and with producerPoolBlockWhenExhausted=true (the default) the"
                            + " producer then waits for a free channel, which can make the application hang.")
    private int producerPoolMaxTotal = -1;
    @UriParam(label = "producer,advanced",
              description = "The minimum number of idle channels that the producer pool keeps: every 30 seconds, the pool opens"
                            + " new connections to the remote server to keep this many. 0 keeps none.")
    private int producerPoolMinIdle;
    @UriParam(label = "producer,advanced", defaultValue = "100",
              description = "The maximum number of idle channels that the producer pool keeps; a channel given back to a full"
                            + " pool is closed. A negative value means no limit.")
    private int producerPoolMaxIdle = 100;
    @UriParam(label = "producer,advanced", defaultValue = "" + 5 * 60 * 1000L,
              description = "The time in milliseconds that a channel must be idle in the producer pool before the pool closes it"
                            + " (the pool checks every 30 seconds). 0 or a negative value keeps idle channels open.")
    private long producerPoolMinEvictableIdle = 5 * 60 * 1000L;
    @UriParam(label = "producer,advanced", defaultValue = "-1",
              description = "The maximum time in milliseconds that the producer waits for a free channel when the producer pool"
                            + " is exhausted and producerPoolBlockWhenExhausted is true; it then fails with a"
                            + " NoSuchElementException. A negative value waits forever, and 0 fails at once.")
    private long producerPoolMaxWait = -1;
    @UriParam(label = "producer,advanced", defaultValue = "true",
              description = "Whether the producer waits for a free channel when the producer pool has producerPoolMaxTotal"
                            + " channels in use (true), or fails at once with a NoSuchElementException (false). producerPoolMaxWait"
                            + " sets how long it waits.")
    private boolean producerPoolBlockWhenExhausted = true;
    @UriParam(label = "producer,advanced", defaultValue = "true",
              description = "Whether the producer uses a pool of channels, one channel for each request in flight (true), or a"
                            + " single shared channel for all requests (false). With a shared channel and request-reply, the"
                            + " replies can come back out of order: you then need a correlationManager that matches each reply to"
                            + " its request by a correlation id in both messages.")
    private boolean producerPoolEnabled = true;
    @UriParam(label = "producer,advanced",
              description = "Whether the UDP producer sends from an unconnected channel (fire and forget). A channel connected to"
                            + " the remote host and port (false) gets a PortUnreachableException when nothing listens on the remote"
                            + " port.")
    private boolean udpConnectionlessSending;
    @UriParam(label = "consumer",
              description = "Whether the consumer connects to the remote host and port as a TCP client, instead of listening as a"
                            + " server, and receives the messages that the remote server sends on that connection. Only used for"
                            + " TCP.")
    private boolean clientMode;
    @UriParam(label = "producer,advanced",
              description = "Whether to convert the message body to a Netty ByteBuf (with the type converters) before writing it:"
                            + " the request of the producer, and the reply of the consumer. The exchange fails when the body cannot"
                            + " be converted.")
    private boolean useByteBuf;
    @UriParam(label = "advanced",
              description = "Whether the default codec of a UDP endpoint sends and receives the datagram content as a byte array"
                            + " instead of a String. Only used for UDP, when textline is false and no encoders and decoders are"
                            + " set.")
    private boolean udpByteArrayCodec;
    @UriParam(label = "common",
              description = "Whether to use the same channel (connection) for the whole processing of an exchange. The producer"
                            + " keeps the channel in the CamelNettyChannel exchange property and uses it again when the same"
                            + " exchange is sent again, for example to call a server several times in one route. The channel goes"
                            + " back to the producer pool when the exchange is done, or is closed if disconnect is true. The"
                            + " consumer stores the channel of the received message in the same exchange property.")
    private boolean reuseChannel;
    @UriParam(label = "producer,advanced",
              description = "A custom NettyCamelStateCorrelationManager that matches each reply to its request, needed to send"
                            + " several requests concurrently over one channel (producerPoolEnabled=false): the requests and"
                            + " replies must carry a correlation id. Extending TimeoutCorrelationManagerSupport adds the handling"
                            + " of timeouts.")
    private NettyCamelStateCorrelationManager correlationManager;

    /**
     * Returns a copy of this configuration
     */
    public NettyConfiguration copy() {
        try {
            NettyConfiguration answer = (NettyConfiguration) clone();
            // make sure the lists is copied in its own instance
            answer.setEncodersAsList(new ArrayList<>(getEncodersAsList()));
            answer.setDecodersAsList(new ArrayList<>(getDecodersAsList()));
            return answer;
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

    public void validateConfiguration() {
        // validate that the encoders is either shareable or is a handler factory
        for (ChannelHandler encoder : encodersList) {
            if (encoder instanceof ChannelHandlerFactory) {
                continue;
            }
            if (ObjectHelper.getAnnotation(encoder, ChannelHandler.Sharable.class) != null) {
                continue;
            }
            LOG.warn(
                    "The encoder {} is not @Shareable or an ChannelHandlerFactory instance. The encoder cannot safely be used.",
                    encoder);
        }

        // validate that the decoders is either shareable or is a handler factory
        for (ChannelHandler decoder : decodersList) {
            if (decoder instanceof ChannelHandlerFactory) {
                continue;
            }
            if (ObjectHelper.getAnnotation(decoder, ChannelHandler.Sharable.class) != null) {
                continue;
            }
            LOG.warn(
                    "The decoder {} is not @Shareable or an ChannelHandlerFactory instance. The decoder cannot safely be used.",
                    decoder);
        }
        if (sslHandler != null) {
            boolean factory = sslHandler instanceof ChannelHandlerFactory;
            boolean shareable = ObjectHelper.getAnnotation(sslHandler, ChannelHandler.Sharable.class) != null;
            if (!factory && !shareable) {
                LOG.warn(
                        "The sslHandler {} is not @Shareable or an ChannelHandlerFactory instance. The sslHandler cannot safely be used.",
                        sslHandler);
            }
        }
    }

    public void parseURI(URI uri, Map<String, Object> parameters, NettyComponent component, String... supportedProtocols)
            throws Exception {
        protocol = uri.getScheme();

        boolean found = false;
        for (String supportedProtocol : supportedProtocols) {
            if (protocol != null && protocol.equalsIgnoreCase(supportedProtocol)) {
                found = true;
                break;
            }
        }

        if (!found) {
            throw new IllegalArgumentException("Unrecognized Netty protocol: " + protocol + " for uri: " + uri);
        }

        setHost(uri.getHost());
        if (uri.getPort() != -1) {
            setPort(uri.getPort());
        }

        ssl = component.getAndRemoveOrResolveReferenceParameter(parameters, "ssl", boolean.class, ssl);
        sslHandler = component.getAndRemoveOrResolveReferenceParameter(parameters, "sslHandler", SslHandler.class, sslHandler);
        passphrase = component.getAndRemoveOrResolveReferenceParameter(parameters, "passphrase", String.class, passphrase);
        keyStoreFormat = component.getAndRemoveOrResolveReferenceParameter(parameters, "keyStoreFormat", String.class,
                keyStoreFormat == null ? "JKS" : keyStoreFormat);
        securityProvider = component.getAndRemoveOrResolveReferenceParameter(parameters, "securityProvider", String.class,
                securityProvider == null ? "SunX509" : securityProvider);
        keyStoreResource = uriRef(component, parameters, "keyStoreResource", keyStoreResource);
        trustStoreResource = uriRef(component, parameters, "trustStoreResource", trustStoreResource);
        clientInitializerFactory = component.getAndRemoveOrResolveReferenceParameter(parameters, "clientInitializerFactory",
                ClientInitializerFactory.class, clientInitializerFactory);
        serverInitializerFactory = component.getAndRemoveOrResolveReferenceParameter(parameters, "serverInitializerFactory",
                ServerInitializerFactory.class, serverInitializerFactory);

        // set custom encoders and decoders first
        List<ChannelHandler> referencedEncoders
                = component.resolveAndRemoveReferenceListParameter(parameters, "encoders", ChannelHandler.class, null);
        addToHandlersList(encodersList, referencedEncoders, ChannelHandler.class);
        List<ChannelHandler> referencedDecoders
                = component.resolveAndRemoveReferenceListParameter(parameters, "decoders", ChannelHandler.class, null);
        addToHandlersList(decodersList, referencedDecoders, ChannelHandler.class);

        // set custom encoders and decoders from config
        List<ChannelHandler> configEncoders
                = EndpointHelper.resolveReferenceListParameter(component.getCamelContext(), encoders, ChannelHandler.class);
        addToHandlersList(encodersList, configEncoders, ChannelHandler.class);
        List<ChannelHandler> configDecoders
                = EndpointHelper.resolveReferenceListParameter(component.getCamelContext(), decoders, ChannelHandler.class);
        addToHandlersList(decodersList, configDecoders, ChannelHandler.class);

        // then set parameters with the help of the camel context type converters
        // and use configurer to avoid any reflection calls
        PropertyConfigurer configurer = PluginHelper.getConfigurerResolver(component.getCamelContext())
                .resolvePropertyConfigurer(this.getClass().getName(), component.getCamelContext());
        PropertyBindingSupport.build()
                .withCamelContext(component.getCamelContext())
                .withTarget(this)
                .withReflection(false)
                .withIgnoreCase(true)
                .withConfigurer(configurer)
                .withProperties(parameters)
                .bind();

        addAdditionalOptions(PropertiesHelper.extractProperties(parameters, "option."));

        // add default encoders and decoders
        if (encodersList.isEmpty() && decodersList.isEmpty()) {
            if (isAllowDefaultCodec()) {
                if ("udp".equalsIgnoreCase(protocol)) {
                    encodersList.add(ChannelHandlerFactories.newDatagramPacketEncoder());
                }
                // are we textline or byte array
                if (isTextline()) {
                    Charset charset = getEncoding() != null ? Charset.forName(getEncoding()) : CharsetUtil.UTF_8;
                    encodersList.add(ChannelHandlerFactories.newStringEncoder(charset, protocol));
                    ByteBuf[] delimiters
                            = delimiter == TextLineDelimiter.LINE ? Delimiters.lineDelimiter() : Delimiters.nulDelimiter();
                    decodersList.add(
                            ChannelHandlerFactories.newDelimiterBasedFrameDecoder(decoderMaxLineLength, delimiters, protocol));
                    decodersList.add(ChannelHandlerFactories.newStringDecoder(charset, protocol));

                    LOG.debug(
                            "Using textline encoders and decoders with charset: {}, delimiter: {} and decoderMaxLineLength: {}",
                            charset, delimiter, decoderMaxLineLength);

                } else if ("udp".equalsIgnoreCase(protocol) && isUdpByteArrayCodec()) {
                    encodersList.add(ChannelHandlerFactories.newByteArrayEncoder(protocol));
                    decodersList.add(ChannelHandlerFactories.newByteArrayDecoder(protocol));
                } else {
                    // Fall back to allowing Strings to be serialized only
                    Charset charset = getEncoding() != null ? Charset.forName(getEncoding()) : CharsetUtil.UTF_8;
                    encodersList.add(ChannelHandlerFactories.newStringEncoder(charset, protocol));
                    decodersList.add(ChannelHandlerFactories.newStringDecoder(charset, protocol));
                    defaultStringCodec = true;
                }
                if ("udp".equalsIgnoreCase(protocol)) {
                    decodersList.add(ChannelHandlerFactories.newDatagramPacketDecoder());
                }
            } else {
                LOG.debug("No encoders and decoders will be used");
            }
        } else {
            LOG.debug("Using configured encoders and/or decoders");
        }
    }

    private String uriRef(NettyComponent component, Map<String, Object> parameters, String key, String defaultValue) {
        Object value = parameters.remove(key);
        if (value == null) {
            value = defaultValue;
        } else if (value instanceof String str && EndpointHelper.isReferenceParameter(str)) {
            String name = str.replace("#", "");
            value = CamelContextHelper.mandatoryLookup(component.getCamelContext(), name);
        }
        if (value instanceof File) {
            return "file:" + value.toString();
        } else if (value != null) {
            return value.toString();
        } else {
            return null;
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

    public long getRequestTimeout() {
        return requestTimeout;
    }

    /**
     * The time in milliseconds that the producer waits for the reply of the remote server. It uses Netty's
     * ReadTimeoutHandler: the exchange fails with a ReadTimeoutException when no data is read on the channel within
     * this time. 0 (the default) means no timeout. The CamelNettyRequestTimeout header overrides it per message.
     */
    public void setRequestTimeout(long requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    public boolean isSync() {
        return sync;
    }

    /**
     * Whether the endpoint uses request-reply (true) or one-way (false). With true the producer waits for the reply of
     * the remote server, and the consumer writes the result of the route back as the reply. With false the producer
     * does not wait for a reply, and the consumer sends none.
     */
    public void setSync(boolean sync) {
        this.sync = sync;
    }

    public boolean isTextline() {
        return textline;
    }

    /**
     * Whether to use the text line codec when no encoders and decoders are set: each message is a line of text that
     * ends with the delimiter, and the body is converted to a String before it is sent. When false, the default codec
     * is a String codec without framing, so over TCP each read from the socket becomes one message.
     */
    public void setTextline(boolean textline) {
        this.textline = textline;
    }

    public int getDecoderMaxLineLength() {
        return decoderMaxLineLength;
    }

    /**
     * The maximum length in bytes of a line that the textline codec decodes. A longer line is dropped and fails with a
     * Netty TooLongFrameException.
     */
    public void setDecoderMaxLineLength(int decoderMaxLineLength) {
        this.decoderMaxLineLength = decoderMaxLineLength;
    }

    public TextLineDelimiter getDelimiter() {
        return delimiter;
    }

    /**
     * The delimiter of the textline codec: LINE (a line break, LF or CR LF) or NULL (a null byte).
     */
    public void setDelimiter(TextLineDelimiter delimiter) {
        this.delimiter = delimiter;
    }

    public boolean isAutoAppendDelimiter() {
        return autoAppendDelimiter;
    }

    /**
     * Whether or not to auto append missing end delimiter when sending using the textline codec.
     */
    public void setAutoAppendDelimiter(boolean autoAppendDelimiter) {
        this.autoAppendDelimiter = autoAppendDelimiter;
    }

    public String getEncoding() {
        return encoding;
    }

    /**
     * The charset (such as UTF-8 or ISO-8859-1) of the String codec that Camel installs (the textline codec or the
     * default String codec). UTF-8 when not set. When set, it is also set as the charset of the exchanges (the
     * CamelCharsetName exchange property).
     */
    public void setEncoding(String encoding) {
        this.encoding = encoding;
    }

    public List<ChannelHandler> getDecodersAsList() {
        return decodersList;
    }

    public void setDecodersAsList(List<ChannelHandler> decoders) {
        this.decodersList = decoders;
    }

    /**
     * The decoders (Netty ChannelHandler) to add to the channel pipeline, as a comma-separated list of references to
     * beans in the registry, each prefixed with #.
     */
    public void setDecoders(List<ChannelHandler> decoders) {
        this.decodersList = decoders;
    }

    /**
     * The decoders (Netty ChannelHandler) to add to the channel pipeline, as a comma-separated list of references to
     * beans in the registry, each prefixed with #.
     */
    public void setDecoders(String decoders) {
        this.decoders = decoders;
    }

    public String getDecoders() {
        return decoders;
    }

    /**
     * Whether the default codec, which only writes a String, is in use: no textline, no custom encoders or decoders,
     * and allowDefaultCodec enabled.
     */
    public boolean isDefaultStringCodec() {
        return defaultStringCodec;
    }

    public List<ChannelHandler> getEncodersAsList() {
        return encodersList;
    }

    public void setEncodersAsList(List<ChannelHandler> encoders) {
        this.encodersList = encoders;
    }

    /**
     * The encoders (Netty ChannelHandler) to add to the channel pipeline, as a comma-separated list of references to
     * beans in the registry, each prefixed with #.
     */
    public void setEncoders(List<ChannelHandler> encoders) {
        this.encodersList = encoders;
    }

    /**
     * The encoders (Netty ChannelHandler) to add to the channel pipeline, as a comma-separated list of references to
     * beans in the registry, each prefixed with #.
     */
    public void setEncoders(String encoders) {
        this.encoders = encoders;
    }

    public String getEncoders() {
        return encoders;
    }

    /**
     * Adds a custom ChannelHandler class that can be used to perform special marshalling of outbound payloads.
     */
    public void addEncoder(ChannelHandler encoder) {
        if (!encodersList.contains(encoder)) {
            encodersList.add(encoder);
        }
    }

    /**
     * Adds a custom ChannelHandler class that can be used to perform special marshalling of inbound payloads.
     */
    public void addDecoder(ChannelHandler decoder) {
        if (!decodersList.contains(decoder)) {
            decodersList.add(decoder);
        }
    }

    public boolean isDisconnect() {
        return disconnect;
    }

    /**
     * Whether to close the channel after use: the producer closes it when the reply is received (or when the request is
     * written, if sync is false), and the consumer closes it after it writes the reply. The
     * CamelNettyCloseChannelWhenComplete header overrides it per message.
     */
    public void setDisconnect(boolean disconnect) {
        this.disconnect = disconnect;
    }

    public boolean isLazyChannelCreation() {
        return lazyChannelCreation;
    }

    /**
     * Whether the producer opens its first connection when the first message is sent (true), or when it starts (false).
     * With false, the producer fails to start when the remote server cannot be reached.
     */
    public void setLazyChannelCreation(boolean lazyChannelCreation) {
        this.lazyChannelCreation = lazyChannelCreation;
    }

    public boolean isTransferExchange() {
        return transferExchange;
    }

    /**
     * Only used for TCP. You can transfer the exchange over the wire instead of just the body. The following fields are
     * transferred: In body, Out body, fault body, In headers, Out headers, fault headers, exchange properties, exchange
     * exception. This requires that the objects are serializable. Camel will exclude any non-serializable objects and
     * log it at WARN level. The connection headers (CamelNettyRemoteAddress, CamelNettyLocalAddress,
     * CamelNettyChannelHandlerContext, CamelNettySSLSession and the CamelNettySSLClientCert headers) and the
     * CamelNettyRemoteAddress and CamelNettyChannel exchange properties are always the ones of the receiving side: the
     * connection it accepted is the source of truth, and these values are never taken from the transferred exchange.
     */
    public void setTransferExchange(boolean transferExchange) {
        this.transferExchange = transferExchange;
    }

    public boolean isAllowSerializedHeaders() {
        return allowSerializedHeaders;
    }

    /**
     * Only used for TCP when transferExchange is true. When set to true, serializable objects in headers and properties
     * will be added to the exchange. Otherwise Camel will exclude any non-serializable objects and log it at WARN
     * level.
     */
    public void setAllowSerializedHeaders(final boolean allowSerializedHeaders) {
        this.allowSerializedHeaders = allowSerializedHeaders;
    }

    public boolean isDisconnectOnNoReply() {
        return disconnectOnNoReply;
    }

    /**
     * Whether the consumer closes the channel when sync is true and there is no reply to write back (the body is null),
     * so the client does not wait for a reply.
     */
    public void setDisconnectOnNoReply(boolean disconnectOnNoReply) {
        this.disconnectOnNoReply = disconnectOnNoReply;
    }

    public boolean isMuteException() {
        return muteException;
    }

    /**
     * If enabled and an Exchange failed processing on the consumer side the response written back to the remote peer
     * won't contain the exception's class, message or stack trace.
     */
    public void setMuteException(boolean muteException) {
        this.muteException = muteException;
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

    public LoggingLevel getServerExceptionCaughtLogLevel() {
        return serverExceptionCaughtLogLevel;
    }

    /**
     * The logging level at which the consumer logs the exceptions it catches, other than a
     * java.nio.channels.ClosedChannelException (see serverClosedChannelExceptionCaughtLogLevel).
     */
    public void setServerExceptionCaughtLogLevel(LoggingLevel serverExceptionCaughtLogLevel) {
        this.serverExceptionCaughtLogLevel = serverExceptionCaughtLogLevel;
    }

    public LoggingLevel getServerClosedChannelExceptionCaughtLogLevel() {
        return serverClosedChannelExceptionCaughtLogLevel;
    }

    /**
     * If the server (NettyConsumer) catches an java.nio.channels.ClosedChannelException then its logged using this
     * logging level. This is used to avoid logging the closed channel exceptions, as clients can disconnect abruptly
     * and then cause a flood of closed exceptions in the Netty server.
     */
    public void setServerClosedChannelExceptionCaughtLogLevel(LoggingLevel serverClosedChannelExceptionCaughtLogLevel) {
        this.serverClosedChannelExceptionCaughtLogLevel = serverClosedChannelExceptionCaughtLogLevel;
    }

    public boolean isAllowDefaultCodec() {
        return allowDefaultCodec;
    }

    /**
     * Whether to install the default codec (a String codec, or the textline or UDP byte array codec) when no encoders
     * and decoders are set. When false, no codec is installed and the messages are Netty ByteBuf.
     */
    public void setAllowDefaultCodec(boolean allowDefaultCodec) {
        this.allowDefaultCodec = allowDefaultCodec;
    }

    public ClientInitializerFactory getClientInitializerFactory() {
        return clientInitializerFactory;
    }

    /**
     * A custom ClientInitializerFactory that builds the channel pipeline (handlers, encoders and decoders) of the
     * producer, instead of the default one.
     */
    public void setClientInitializerFactory(ClientInitializerFactory clientInitializerFactory) {
        this.clientInitializerFactory = clientInitializerFactory;
    }

    public boolean isUsingExecutorService() {
        return usingExecutorService;
    }

    /**
     * Whether the consumer routes the messages on the threads of the EventExecutorGroup of the component (see
     * maximumPoolSize and executorService), which keeps the messages of a channel in order and keeps the Netty event
     * loop free when the route blocks. When false, the messages are routed on the Netty worker (event loop) threads.
     */
    public void setUsingExecutorService(boolean usingExecutorService) {
        this.usingExecutorService = usingExecutorService;
    }

    public int getProducerPoolMaxTotal() {
        return producerPoolMaxTotal;
    }

    /**
     * The maximum number of channels (connections) in the producer pool, in use or idle. A negative value means no
     * limit. Do not set it too low (such as 1): the pool needs room for a new channel, for example when a retry
     * happens, and with producerPoolBlockWhenExhausted=true (the default) the producer then waits for a free channel,
     * which can make the application hang.
     */
    public void setProducerPoolMaxTotal(int producerPoolMaxTotal) {
        this.producerPoolMaxTotal = producerPoolMaxTotal;
    }

    public int getProducerPoolMinIdle() {
        return producerPoolMinIdle;
    }

    /**
     * The minimum number of idle channels that the producer pool keeps: every 30 seconds, the pool opens new
     * connections to the remote server to keep this many. 0 keeps none.
     */
    public void setProducerPoolMinIdle(int producerPoolMinIdle) {
        this.producerPoolMinIdle = producerPoolMinIdle;
    }

    public int getProducerPoolMaxIdle() {
        return producerPoolMaxIdle;
    }

    /**
     * The maximum number of idle channels that the producer pool keeps; a channel given back to a full pool is closed.
     * A negative value means no limit.
     */
    public void setProducerPoolMaxIdle(int producerPoolMaxIdle) {
        this.producerPoolMaxIdle = producerPoolMaxIdle;
    }

    public long getProducerPoolMinEvictableIdle() {
        return producerPoolMinEvictableIdle;
    }

    /**
     * The time in milliseconds that a channel must be idle in the producer pool before the pool closes it (the pool
     * checks every 30 seconds). 0 or a negative value keeps idle channels open.
     */
    public void setProducerPoolMinEvictableIdle(long producerPoolMinEvictableIdle) {
        this.producerPoolMinEvictableIdle = producerPoolMinEvictableIdle;
    }

    public long getProducerPoolMaxWait() {
        return producerPoolMaxWait;
    }

    /**
     * The maximum time in milliseconds that the producer waits for a free channel when the producer pool is exhausted
     * and producerPoolBlockWhenExhausted is true; it then fails with a NoSuchElementException. A negative value waits
     * forever, and 0 fails at once.
     */
    public void setProducerPoolMaxWait(long producerPoolMaxWait) {
        this.producerPoolMaxWait = producerPoolMaxWait;
    }

    public boolean isProducerPoolBlockWhenExhausted() {
        return producerPoolBlockWhenExhausted;
    }

    /**
     * Whether the producer waits for a free channel when the producer pool has producerPoolMaxTotal channels in use
     * (true), or fails at once with a NoSuchElementException (false). producerPoolMaxWait sets how long it waits.
     */
    public void setProducerPoolBlockWhenExhausted(boolean producerPoolBlockWhenExhausted) {
        this.producerPoolBlockWhenExhausted = producerPoolBlockWhenExhausted;
    }

    public boolean isProducerPoolEnabled() {
        return producerPoolEnabled;
    }

    /**
     * Whether the producer uses a pool of channels, one channel for each request in flight (true), or a single shared
     * channel for all requests (false). With a shared channel and request-reply, the replies can come back out of
     * order: you then need a correlationManager that matches each reply to its request by a correlation id in both
     * messages.
     */
    public void setProducerPoolEnabled(boolean producerPoolEnabled) {
        this.producerPoolEnabled = producerPoolEnabled;
    }

    public boolean isUdpConnectionlessSending() {
        return udpConnectionlessSending;
    }

    /**
     * Whether the UDP producer sends from an unconnected channel (fire and forget). A channel connected to the remote
     * host and port (false) gets a PortUnreachableException when nothing listens on the remote port.
     */
    public void setUdpConnectionlessSending(boolean udpConnectionlessSending) {
        this.udpConnectionlessSending = udpConnectionlessSending;
    }

    public boolean isClientMode() {
        return clientMode;
    }

    /**
     * Whether the consumer connects to the remote host and port as a TCP client, instead of listening as a server, and
     * receives the messages that the remote server sends on that connection. Only used for TCP.
     */
    public void setClientMode(boolean clientMode) {
        this.clientMode = clientMode;
    }

    public boolean isUseByteBuf() {
        return useByteBuf;
    }

    /**
     * Whether to convert the message body to a Netty ByteBuf (with the type converters) before writing it: the request
     * of the producer, and the reply of the consumer. The exchange fails when the body cannot be converted.
     */
    public void setUseByteBuf(boolean useByteBuf) {
        this.useByteBuf = useByteBuf;
    }

    public boolean isUdpByteArrayCodec() {
        return udpByteArrayCodec;
    }

    /**
     * Whether the default codec of a UDP endpoint sends and receives the datagram content as a byte array instead of a
     * String. Only used for UDP, when textline is false and no encoders and decoders are set.
     */
    public void setUdpByteArrayCodec(boolean udpByteArrayCodec) {
        this.udpByteArrayCodec = udpByteArrayCodec;
    }

    public boolean isReuseChannel() {
        return reuseChannel;
    }

    /**
     * Whether to use the same channel (connection) for the whole processing of an exchange. The producer keeps the
     * channel in the CamelNettyChannel exchange property and uses it again when the same exchange is sent again, for
     * example to call a server several times in one route. The channel goes back to the producer pool when the exchange
     * is done, or is closed if disconnect is true. The consumer stores the channel of the received message in the same
     * exchange property.
     */
    public void setReuseChannel(boolean reuseChannel) {
        this.reuseChannel = reuseChannel;
    }

    public NettyCamelStateCorrelationManager getCorrelationManager() {
        return correlationManager;
    }

    /**
     * A custom NettyCamelStateCorrelationManager that matches each reply to its request, needed to send several
     * requests concurrently over one channel (producerPoolEnabled=false): the requests and replies must carry a
     * correlation id. Extending TimeoutCorrelationManagerSupport adds the handling of timeouts.
     */
    public void setCorrelationManager(NettyCamelStateCorrelationManager correlationManager) {
        this.correlationManager = correlationManager;
    }

    public boolean isHostnameVerification() {
        return hostnameVerification;
    }

    /**
     * To enable hostname verification on the client SSLEngine. It is also enabled by the
     * endpointIdentificationAlgorithm of the client parameters of the sslContextParameters.
     */
    public void setHostnameVerification(boolean hostnameVerification) {
        this.hostnameVerification = hostnameVerification;
    }

    private static <T> void addToHandlersList(List<T> configured, List<T> handlers, Class<T> handlerType) {
        if (handlers != null) {
            for (T handler : handlers) {
                if (handlerType.isInstance(handler)) {
                    configured.add(handler);
                }
            }
        }
    }
}
