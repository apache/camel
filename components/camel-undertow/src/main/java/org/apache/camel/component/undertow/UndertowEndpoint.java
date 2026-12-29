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
package org.apache.camel.component.undertow;

import java.net.URI;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ServiceLoader;

import javax.net.ssl.SSLContext;

import io.undertow.server.HttpServerExchange;
import io.undertow.server.handlers.accesslog.AccessLogReceiver;
import io.undertow.util.StatusCodes;
import org.apache.camel.AsyncEndpoint;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.PollingConsumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.undertow.handlers.CamelWebSocketHandler;
import org.apache.camel.component.undertow.spi.UndertowSecurityProvider;
import org.apache.camel.http.base.OAuthHttpSecuritySupport;
import org.apache.camel.http.base.OAuthProfileAwareHttpEndpoint;
import org.apache.camel.http.base.cookie.CookieHandler;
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
import org.apache.camel.support.http.HttpMethodRestrictHelper;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.xnio.Option;
import org.xnio.OptionMap;
import org.xnio.Options;

/**
 * Expose HTTP and WebSocket endpoints, and send requests to HTTP servers or messages to the connected WebSocket peers.
 */
@UriEndpoint(firstVersion = "2.16.0", scheme = "undertow", title = "Undertow", syntax = "undertow:httpURI", category = {
        Category.HTTP, Category.NETWORKING }, lenientProperties = true, headersClass = UndertowConstants.class)
@BodyTypes(consumerOut = @BodyType(value = { Carrier.BYTES, Carrier.NULL, Carrier.MAP, Carrier.TEXT },
                                   dependsOn = "undertowHttpBinding",
                                   byOption = @BodyType.When(option = "useStreaming", value = "true",
                                                             carriers = { Carrier.STREAM, Carrier.NULL, Carrier.MAP }),
                                   description = "HTTP: the request body as a byte array; for a request without a body null,"
                                                 + " or an empty array for a POST, PUT or PATCH; a Map of the fields of a form"
                                                 + " or a multipart request, a file as a DataHandler (also an attachment)."
                                                 + " WebSocket: a String for a text message, a byte"
                                                 + " array for a binary one, null for the events of"
                                                 + " fireWebSocketChannelEvents"),
           consumerReply = @BodyType(value = { Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                     description = "HTTP: the response body: text, bytes, a stream or a file. A Map, a List or"
                                                   + " a POJO fails with a 500 response: marshal it first. A WebSocket"
                                                   + " consumer does not reply: send to the peers with a producer"),
           producerIn = @BodyType(value = { Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  description = "HTTP: the request body: text, bytes, a stream or a file; without the"
                                                + " CamelHttpMethod header, a query string or no body sends a GET, and a body"
                                                + " a POST. A Map, a List or a POJO fails: marshal it first (a GET, HEAD,"
                                                + " DELETE, OPTIONS or TRACE is sent without it). WebSocket: text and bytes"
                                                + " or a stream to the peers connected to this endpoint, other bodies as their"
                                                + " toString; no body sends nothing"),
           producerOut = @BodyType(value = { Carrier.BYTES, Carrier.NULL, Carrier.UNCHANGED },
                                   byOption = @BodyType.When(option = "useStreaming", value = "true",
                                                             carriers = { Carrier.STREAM, Carrier.NULL, Carrier.UNCHANGED }),
                                   description = "HTTP: the response body as a byte array (an empty one for an empty body),"
                                                 + " null for a 204 or 304 response and for the response to a HEAD request."
                                                 + " WebSocket: the body is kept"))
public class UndertowEndpoint extends DefaultEndpoint
        implements AsyncEndpoint, HeaderFilterStrategyAware, EndpointServiceLocation, OAuthProfileAwareHttpEndpoint {

    private static final Logger LOG = LoggerFactory.getLogger(UndertowEndpoint.class);

    private final UndertowComponent component;
    private SSLContext sslContext;
    private OptionMap optionMap;
    private HttpHandlerRegistrationInfo registrationInfo;
    private CamelWebSocketHandler webSocketHttpHandler;
    private OAuthHttpSecuritySupport oauthHttpSecurity;
    private boolean isWebSocket;

    @UriPath(description = "The URI of the endpoint: the scheme (http, https, ws or wss), the host, the port and the path."
                           + " An HTTP producer sends its requests to it. A consumer listens on its host and port and serves"
                           + " its path, and a WebSocket producer sends to the peers connected to its path.")
    @Metadata(required = true)
    private URI httpURI;
    @UriParam(label = "common", defaultValue = "false",
              description = "Whether the message bodies are streams rather than read into memory. HTTP: the consumer gets"
                            + " the request body as an InputStream instead of a byte array, and writes an InputStream reply as"
                            + " it reads it; the producer sends an InputStream body with chunked transfer encoding, and gets"
                            + " the response body as an InputStream, which must be read or closed to release the connection."
                            + " WebSocket: the consumer gets a text message as a Reader and a binary message as an InputStream,"
                            + " instead of a String and a byte array.")
    private boolean useStreaming;
    @UriParam(label = "advanced",
              description = "A custom UndertowHttpBinding that maps between the Camel message and the Undertow request and"
                            + " response. The headerFilterStrategy, muteException and transferException options are not"
                            + " passed to a custom binding: configure them on the binding.")
    private UndertowHttpBinding undertowHttpBinding;
    @UriParam(label = "advanced",
              description = "The Undertow AccessLogReceiver that gets the access log entries when accessLog is enabled. By"
                            + " default, a JBossLoggingAccessLogReceiver that logs them at INFO level in the"
                            + " io.undertow.accesslog category.")
    private AccessLogReceiver accessLogReceiver;
    @UriParam(label = "advanced",
              description = "To use a custom HeaderFilterStrategy to filter header to and from Camel message.")
    private HeaderFilterStrategy headerFilterStrategy = new UndertowHeaderFilterStrategy();
    @UriParam(label = "security",
              description = "The SSL/TLS configuration, such as the key store and the trust store: of the Undertow server"
                            + " that a consumer or a WebSocket producer uses, and of the connections of an https producer.")
    private SSLContextParameters sslContextParameters;
    @UriParam(label = "consumer",
              description = "A comma-separated list of the HTTP methods that the consumer accepts, such as GET,POST."
                            + " Each method is trimmed and compared ignoring case. A request with another method gets 405"
                            + " Method Not Allowed. Use all, or leave the option unset, to accept all methods. A blank value"
                            + " fails the consumer at startup.")
    private String httpMethodRestrict;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether the consumer also serves the requests to the paths below its path, such as /foo/bar"
                            + " for the path /foo, and not only the requests to its exact path. A consumer with an exact or"
                            + " a longer matching path takes precedence.")
    private Boolean matchOnUriPrefix = Boolean.FALSE;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether the consumer writes an access log entry for every request, in the common log format,"
                            + " to the accessLogReceiver.")
    private Boolean accessLog = Boolean.FALSE;
    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether the producer fails the exchange with an HttpOperationFailedException when the response"
                            + " has a status code outside 200-299. Set it to false to get every response as the message,"
                            + " regardless of its status code.")
    private Boolean throwExceptionOnFailure = Boolean.TRUE;
    @UriParam(label = "consumer", defaultValue = "false", security = "insecure:serialization",
              description = "Whether a consumer whose exchange failed sends the exception back in the response body as a"
                            + " serialized Java object, with the content type application/x-java-serialized-object, instead"
                            + " of its stack trace as text. The exception must be serializable. Applies only when"
                            + " muteException is false, as it is true by default. The undertow producer does not deserialize"
                            + " such a response: it handles it as any other error response.")
    private Boolean transferException = Boolean.FALSE;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether a consumer whose exchange failed answers with status 500 without the stack trace of"
                            + " the exception in the response body. Set it to false to send the stack trace as text/plain, or"
                            + " the serialized exception when transferException is enabled.")
    private Boolean muteException = Boolean.TRUE;
    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether the producer sets the SO_KEEPALIVE socket option on its connections, so that the"
                            + " operating system sends TCP keep-alive probes on an idle connection. This is not HTTP"
                            + " keep-alive.")
    private Boolean keepAlive = Boolean.TRUE;
    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether the producer sets the TCP_NODELAY socket option on its connections, which disables"
                            + " Nagle's algorithm so that small packets are sent without delay.")
    private Boolean tcpNoDelay = Boolean.TRUE;
    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether the producer sets the SO_REUSEADDR socket option on its connections.")
    private Boolean reuseAddresses = Boolean.TRUE;
    @UriParam(label = "producer", prefix = "option.", multiValue = true,
              description = "Additional XNIO options of the HTTP producer, for its XNIO worker and its connections. The name"
                            + " is a constant of org.xnio.Options, in any case and with dashes or underscores, prefixed with"
                            + " option., such as option.send-buffer=8192&option.close-abort=true. An option set here takes"
                            + " precedence over keepAlive, tcpNoDelay and reuseAddresses.")
    private Map<String, Object> options;
    @UriParam(label = "consumer",
              description = "Whether HTTP OPTIONS requests are routed to the consumer. By default, the consumer answers"
                            + " them itself, without routing them, with 200 and an Allow header that lists the methods of"
                            + " the path.")
    private boolean optionsEnabled;
    @UriParam(label = "producer",
              description = "The cookie handler, such as InstanceCookieHandler or ExchangeCookieHandler, that stores the"
                            + " cookies of the responses and sends them with the next requests, to keep an HTTP session.")
    private CookieHandler cookieHandler;
    @UriParam(label = "producer,websocket", defaultValue = "false",
              description = "Whether the WebSocket producer sends every message to all the peers connected to the endpoint"
                            + " path, instead of the peers named by the websocket.connectionKey or"
                            + " websocket.connectionKey.list header. The websocket.sendToAll header overrides this option.")
    private Boolean sendToAll;
    @UriParam(label = "producer,websocket", defaultValue = "30000",
              description = "Timeout in milliseconds when sending to a websocket channel. The default timeout is "
                            + "30000 (30 seconds). A message that is not sent to a peer within the timeout fails the "
                            + "exchange, and the connection to that peer is closed. Use 0 for no timeout.")
    private Integer sendTimeout = 30000;
    @UriParam(label = "consumer,websocket", defaultValue = "false",
              description = "Whether the WebSocket consumer also routes an exchange, without a body, when a peer connects"
                            + " (ONOPEN) or disconnects (ONCLOSE). The event is in the websocket.eventType and"
                            + " websocket.eventTypeEnum headers.")
    private boolean fireWebSocketChannelEvents;
    @UriParam(label = "consumer,advanced",
              description = "A comma-separated list of the names of beans in the registry that implement"
                            + " CamelUndertowHttpHandler, an io.undertow.server.HttpHandler with a next handler, for example"
                            + " to add security. The consumer wraps its handler with them: the last one in the list is the"
                            + " outermost, so it handles a request first. On a WebSocket endpoint, they handle the upgrade"
                            + " request. A handler bean can be shared by several endpoints, such as all the rest-dsl"
                            + " consumers when it is set with endpointProperty of the rest configuration: a request then"
                            + " continues with the handlers, the options and the route of the endpoint it was sent to.")
    private String handlers;
    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether the producer sends the Host header of the message as the Host header of the request,"
                            + " rather than the host and port of the endpoint URI, which it uses when the message has no Host"
                            + " header. Useful in a reverse proxy, so that the downstream server sees the host that the"
                            + " client called and can build correct URLs.")
    private boolean preserveHostHeader = true;
    @UriParam(label = "security",
              description = "The configuration object of the UndertowSecurityProvider, of a type specific to the provider."
                            + " When securityProvider is not set, the endpoint uses the first provider found with the Java"
                            + " ServiceLoader that accepts this configuration.")
    private Object securityConfiguration;
    @UriParam(label = "security",
              description = "A comma-separated list of the roles that are allowed to access the endpoint, which the"
                            + " UndertowSecurityProvider checks. When not set, the allowedRoles of the component apply.")
    private String allowedRoles;
    @UriParam(label = "security",
              description = "The UndertowSecurityProvider that authenticates the requests to the endpoint. When not set, a"
                            + " provider is found with the Java ServiceLoader from securityConfiguration, or else the one of"
                            + " the component is used.")
    private UndertowSecurityProvider securityProvider;
    @UriParam(label = "consumer,security", displayName = "OAuth Profile",
              description = "OAuth profile name for validating incoming Authorization: Bearer tokens. "
                            + "When set, the HTTP request or WebSocket upgrade request is authenticated before the route is processed. "
                            + "This requires an OAuthTokenValidationFactory; camel-oauth provides the default implementation.")
    private String oauthProfile;

    public UndertowEndpoint(String uri, UndertowComponent component) {
        super(uri, component);
        this.component = component;
    }

    @Override
    public String getServiceUrl() {
        if (httpURI != null) {
            return httpURI.toString();
        }
        return null;
    }

    @Override
    public String getServiceProtocol() {
        if (httpURI != null) {
            return httpURI.getScheme();
        }
        return null;
    }

    @Override
    public UndertowComponent getComponent() {
        return component;
    }

    public UndertowSecurityProvider getSecurityProvider() {
        return this.securityProvider;
    }

    /**
     * The UndertowSecurityProvider that authenticates the requests to the endpoint. When not set, a provider is found
     * with the Java ServiceLoader from securityConfiguration, or else the one of the component is used.
     */
    public void setSecurityProvider(UndertowSecurityProvider securityProvider) {
        this.securityProvider = securityProvider;
    }

    public String getOauthProfile() {
        return oauthProfile;
    }

    /**
     * OAuth profile name for validating incoming Authorization: Bearer tokens. When set, the HTTP request or WebSocket
     * upgrade request is authenticated before the route is processed. This requires an OAuthTokenValidationFactory;
     * camel-oauth provides the default implementation.
     */
    public void setOauthProfile(String oauthProfile) {
        this.oauthProfile = oauthProfile;
    }

    public OAuthHttpSecuritySupport getOauthHttpSecurity() {
        return oauthHttpSecurity;
    }

    @Override
    public Producer createProducer() throws Exception {
        if (ObjectHelper.isNotEmpty(oauthProfile)) {
            throw new IllegalArgumentException("The undertow oauthProfile option is only supported on consumers");
        }
        return new UndertowProducer(this, optionMap);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        HttpMethodRestrictHelper.validate(httpMethodRestrict);
        return new UndertowConsumer(this, processor);
    }

    @Override
    public PollingConsumer createPollingConsumer() throws Exception {
        throw new UnsupportedOperationException("This component does not support polling consumer");
    }

    @Override
    public boolean isLenientProperties() {
        // true to allow dynamic URI options to be configured and passed to external
        // system for eg. the UndertowProducer
        return true;
    }

    public SSLContext getSslContext() {
        return sslContext;
    }

    public URI getHttpURI() {
        return httpURI;
    }

    /**
     * The URI of the endpoint: the scheme (http, https, ws or wss), the host, the port and the path. An HTTP producer
     * sends its requests to it. A consumer listens on its host and port and serves its path, and a WebSocket producer
     * sends to the peers connected to its path.
     */
    public void setHttpURI(URI httpURI) {
        this.httpURI = UndertowHelper.makeHttpURI(httpURI);
    }

    public String getHttpMethodRestrict() {
        return httpMethodRestrict;
    }

    /**
     * A comma-separated list of the HTTP methods that the consumer accepts, such as GET,POST. Each method is trimmed
     * and compared ignoring case. A request with another method gets 405 Method Not Allowed. Use all, or leave the
     * option unset, to accept all methods. A blank value fails the consumer at startup.
     */
    public void setHttpMethodRestrict(String httpMethodRestrict) {
        this.httpMethodRestrict = httpMethodRestrict;
    }

    public Boolean getMatchOnUriPrefix() {
        return matchOnUriPrefix;
    }

    public boolean isMatchOnUriPrefix() {
        return matchOnUriPrefix != null && matchOnUriPrefix;
    }

    /**
     * Whether the consumer also serves the requests to the paths below its path, such as /foo/bar for the path /foo,
     * and not only the requests to its exact path. A consumer with an exact or a longer matching path takes precedence.
     */
    public void setMatchOnUriPrefix(Boolean matchOnUriPrefix) {
        this.matchOnUriPrefix = matchOnUriPrefix;
    }

    @Override
    public HeaderFilterStrategy getHeaderFilterStrategy() {
        return headerFilterStrategy;
    }

    /**
     * To use a custom HeaderFilterStrategy to filter header to and from Camel message.
     */
    @Override
    public void setHeaderFilterStrategy(HeaderFilterStrategy headerFilterStrategy) {
        this.headerFilterStrategy = headerFilterStrategy;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * The SSL/TLS configuration, such as the key store and the trust store: of the Undertow server that a consumer or a
     * WebSocket producer uses, and of the connections of an https producer.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public Boolean getThrowExceptionOnFailure() {
        return throwExceptionOnFailure;
    }

    /**
     * Whether the producer fails the exchange with an HttpOperationFailedException when the response has a status code
     * outside 200-299. Set it to false to get every response as the message, regardless of its status code.
     */
    public void setThrowExceptionOnFailure(Boolean throwExceptionOnFailure) {
        this.throwExceptionOnFailure = throwExceptionOnFailure;
    }

    public Boolean getTransferException() {
        return transferException;
    }

    /**
     * Whether a consumer whose exchange failed sends the exception back in the response body as a serialized Java
     * object, with the content type application/x-java-serialized-object, instead of its stack trace as text. The
     * exception must be serializable. Applies only when muteException is false, as it is true by default. The undertow
     * producer does not deserialize such a response: it handles it as any other error response.
     */
    public void setTransferException(Boolean transferException) {
        this.transferException = transferException;
    }

    public Boolean getMuteException() {
        return muteException;
    }

    /**
     * Whether a consumer whose exchange failed answers with status 500 without the stack trace of the exception in the
     * response body. Set it to false to send the stack trace as text/plain, or the serialized exception when
     * transferException is enabled.
     */
    public void setMuteException(Boolean muteException) {
        this.muteException = muteException;
    }

    public UndertowHttpBinding getUndertowHttpBinding() {
        if (undertowHttpBinding == null) {
            // create a new binding and use the options from this endpoint
            undertowHttpBinding = new DefaultUndertowHttpBinding(useStreaming);
            undertowHttpBinding.setHeaderFilterStrategy(getHeaderFilterStrategy());
            undertowHttpBinding.setTransferException(getTransferException());
            undertowHttpBinding.setMuteException(getMuteException());
        }
        return undertowHttpBinding;
    }

    /**
     * A custom UndertowHttpBinding that maps between the Camel message and the Undertow request and response. The
     * headerFilterStrategy, muteException and transferException options are not passed to a custom binding: configure
     * them on the binding.
     */
    public void setUndertowHttpBinding(UndertowHttpBinding undertowHttpBinding) {
        this.undertowHttpBinding = undertowHttpBinding;
    }

    public Boolean getKeepAlive() {
        return keepAlive;
    }

    /**
     * Whether the producer sets the SO_KEEPALIVE socket option on its connections, so that the operating system sends
     * TCP keep-alive probes on an idle connection. This is not HTTP keep-alive.
     */
    public void setKeepAlive(Boolean keepAlive) {
        this.keepAlive = keepAlive;
    }

    public Boolean getTcpNoDelay() {
        return tcpNoDelay;
    }

    /**
     * Whether the producer sets the TCP_NODELAY socket option on its connections, which disables Nagle's algorithm so
     * that small packets are sent without delay.
     */
    public void setTcpNoDelay(Boolean tcpNoDelay) {
        this.tcpNoDelay = tcpNoDelay;
    }

    public Boolean getReuseAddresses() {
        return reuseAddresses;
    }

    /**
     * Whether the producer sets the SO_REUSEADDR socket option on its connections.
     */
    public void setReuseAddresses(Boolean reuseAddresses) {
        this.reuseAddresses = reuseAddresses;
    }

    public Map<String, Object> getOptions() {
        return options;
    }

    /**
     * Additional XNIO options of the HTTP producer, for its XNIO worker and its connections. The name is a constant of
     * org.xnio.Options, in any case and with dashes or underscores, prefixed with option., such as
     * option.send-buffer=8192&amp;option.close-abort=true. An option set here takes precedence over keepAlive,
     * tcpNoDelay and reuseAddresses.
     */
    public void setOptions(Map<String, Object> options) {
        this.options = options;
    }

    public boolean isOptionsEnabled() {
        return optionsEnabled;
    }

    /**
     * Whether HTTP OPTIONS requests are routed to the consumer. By default, the consumer answers them itself, without
     * routing them, with 200 and an Allow header that lists the methods of the path.
     */
    public void setOptionsEnabled(boolean optionsEnabled) {
        this.optionsEnabled = optionsEnabled;
    }

    public CookieHandler getCookieHandler() {
        return cookieHandler;
    }

    /**
     * The cookie handler, such as InstanceCookieHandler or ExchangeCookieHandler, that stores the cookies of the
     * responses and sends them with the next requests, to keep an HTTP session.
     */
    public void setCookieHandler(CookieHandler cookieHandler) {
        this.cookieHandler = cookieHandler;
    }

    public Boolean getSendToAll() {
        return sendToAll;
    }

    /**
     * Whether the WebSocket producer sends every message to all the peers connected to the endpoint path, instead of
     * the peers named by the websocket.connectionKey or websocket.connectionKey.list header. The websocket.sendToAll
     * header overrides this option.
     */
    public void setSendToAll(Boolean sendToAll) {
        this.sendToAll = sendToAll;
    }

    public Integer getSendTimeout() {
        return sendTimeout;
    }

    /**
     * Timeout in milliseconds when sending to a websocket channel. The default timeout is 30000 (30 seconds). A message
     * that is not sent to a peer within the timeout fails the exchange, and the connection to that peer is closed. Use
     * 0 for no timeout.
     */
    public void setSendTimeout(Integer sendTimeout) {
        this.sendTimeout = sendTimeout;
    }

    public boolean isUseStreaming() {
        return useStreaming;
    }

    /**
     * Whether the message bodies are streams rather than read into memory. HTTP: the consumer gets the request body as
     * an InputStream instead of a byte array, and writes an InputStream reply as it reads it; the producer sends an
     * InputStream body with chunked transfer encoding, and gets the response body as an InputStream, which must be read
     * or closed to release the connection. WebSocket: the consumer gets a text message as a Reader and a binary message
     * as an InputStream, instead of a String and a byte array.
     */
    public void setUseStreaming(boolean useStreaming) {
        this.useStreaming = useStreaming;
    }

    public boolean isFireWebSocketChannelEvents() {
        return fireWebSocketChannelEvents;
    }

    /**
     * Whether the WebSocket consumer also routes an exchange, without a body, when a peer connects (ONOPEN) or
     * disconnects (ONCLOSE). The event is in the websocket.eventType and websocket.eventTypeEnum headers.
     */
    public void setFireWebSocketChannelEvents(boolean fireWebSocketChannelEvents) {
        this.fireWebSocketChannelEvents = fireWebSocketChannelEvents;
    }

    /**
     * Whether the producer sends the Host header of the message as the Host header of the request, rather than the host
     * and port of the endpoint URI, which it uses when the message has no Host header. Useful in a reverse proxy, so
     * that the downstream server sees the host that the client called and can build correct URLs.
     */
    public void setPreserveHostHeader(boolean preserveHostHeader) {
        this.preserveHostHeader = preserveHostHeader;
    }

    public boolean isPreserveHostHeader() {
        return preserveHostHeader;
    }

    public Object getSecurityConfiguration() {
        return this.securityConfiguration;
    }

    /**
     * The configuration object of the UndertowSecurityProvider, of a type specific to the provider. When
     * securityProvider is not set, the endpoint uses the first provider found with the Java ServiceLoader that accepts
     * this configuration.
     */
    public void setSecurityConfiguration(Object securityConfiguration) {
        this.securityConfiguration = securityConfiguration;
    }

    public String getAllowedRoles() {
        return allowedRoles;
    }

    /**
     * A comma-separated list of the roles that are allowed to access the endpoint, which the UndertowSecurityProvider
     * checks. When not set, the allowedRoles of the component apply.
     */
    public void setAllowedRoles(String allowedRoles) {
        this.allowedRoles = allowedRoles;
    }

    /**
     * The allowed roles of this endpoint, or of the component when the endpoint does not configure any.
     */
    public List<String> computeAllowedRoles() {
        String allowedRolesString = allowedRoles != null ? allowedRoles : getComponent().getAllowedRoles();
        return allowedRolesString == null ? null : Arrays.asList(allowedRolesString.split("\\s*,\\s*"));
    }

    /**
     * Whether requests to this endpoint are checked by the {@link UndertowSecurityProvider} or restricted to the
     * allowed roles.
     */
    public boolean requiresAuthentication() {
        List<String> roles = computeAllowedRoles();
        return securityProvider != null || roles != null && !roles.isEmpty();
    }

    /**
     * Applies the {@link UndertowSecurityProvider} and the allowed roles of this endpoint to a request.
     *
     * @return {@link StatusCodes#OK} if the request is allowed, otherwise the status code to reject it with
     */
    public int authenticate(HttpServerExchange httpExchange) throws Exception {
        List<String> roles = computeAllowedRoles();
        if (securityProvider != null) {
            // security provider decides, whether endpoint is accessible
            return securityProvider.authenticate(httpExchange, roles);
        }
        if (roles != null && !roles.isEmpty()) {
            // this case could happen due to bad configuration
            // if allowedRoles are present but securityProvider is not, access has to be denied in this case
            LOG.warn("Illegal state caused by missing securityProvider but existing allowed roles!");
            return StatusCodes.FORBIDDEN;
        }
        return StatusCodes.OK;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        if (this.securityProvider == null) {
            initSecurityProvider();
        }

        final String scheme = httpURI.getScheme();
        this.isWebSocket = UndertowConstants.WS_PROTOCOL.equalsIgnoreCase(scheme)
                || UndertowConstants.WSS_PROTOCOL.equalsIgnoreCase(scheme);

        oauthHttpSecurity = OAuthHttpSecuritySupport.create(getCamelContext(), oauthProfile);

        if (sslContextParameters != null) {
            sslContext = sslContextParameters.createSSLContext(getCamelContext());
        }

        // create options map
        if (options != null && !options.isEmpty()) {

            // favor to use the classloader that loaded the user application
            ClassLoader cl = getComponent().getCamelContext().getApplicationContextClassLoader();
            if (cl == null) {
                cl = Options.class.getClassLoader();
            }

            OptionMap.Builder builder = OptionMap.builder();
            for (Map.Entry<String, Object> entry : options.entrySet()) {
                String key = entry.getKey();
                Object value = entry.getValue();
                if (key != null && value != null) {
                    // upper case and dash as underscore
                    key = key.toUpperCase(Locale.ENGLISH).replace('-', '_');
                    // must be field name
                    key = Options.class.getName() + "." + key;
                    Option option = Option.fromString(key, cl);
                    value = option.parseValue(value.toString(), cl);
                    LOG.trace("Parsed option {}={}", option.getName(), value);
                    builder.set(option, value);
                }
            }
            optionMap = builder.getMap();
        } else {
            // use an empty map
            optionMap = OptionMap.EMPTY;
        }

        // and then configure these default options if they have not been explicit
        // configured
        if (keepAlive != null && !optionMap.contains(Options.KEEP_ALIVE)) {
            // rebuild map
            OptionMap.Builder builder = OptionMap.builder();
            builder.addAll(optionMap).set(Options.KEEP_ALIVE, keepAlive);
            optionMap = builder.getMap();
        }
        if (tcpNoDelay != null && !optionMap.contains(Options.TCP_NODELAY)) {
            // rebuild map
            OptionMap.Builder builder = OptionMap.builder();
            builder.addAll(optionMap).set(Options.TCP_NODELAY, tcpNoDelay);
            optionMap = builder.getMap();
        }
        if (reuseAddresses != null && !optionMap.contains(Options.REUSE_ADDRESSES)) {
            // rebuild map
            OptionMap.Builder builder = OptionMap.builder();
            builder.addAll(optionMap).set(Options.REUSE_ADDRESSES, reuseAddresses);
            optionMap = builder.getMap();
        }
    }

    private void initSecurityProvider() throws Exception {
        Object securityConfiguration = getSecurityConfiguration();
        if (securityConfiguration != null) {
            ServiceLoader<UndertowSecurityProvider> securityProvider = ServiceLoader
                    .load(UndertowSecurityProvider.class);

            Iterator<UndertowSecurityProvider> iter = securityProvider.iterator();
            List<String> providers = new LinkedList<>();
            while (iter.hasNext()) {
                UndertowSecurityProvider security = iter.next();
                // only securityProvider, who accepts security configuration, could be used
                if (security.acceptConfiguration(securityConfiguration, getEndpointUri())) {
                    this.securityProvider = security;
                    LOG.info("Security provider found {}", securityProvider.getClass().getName());
                    break;
                }
                providers.add(security.getClass().getName());
            }
            if (this.securityProvider == null) {
                LOG.info("Security provider for configuration {} not found {}", securityConfiguration, providers);
            }
        }
        if (this.securityProvider == null) {
            this.securityProvider = getComponent().getSecurityProvider();
        }
    }

    /**
     * @return {@code true} if {@link #getHttpURI()}'s scheme is {@code ws} or {@code wss}
     */
    public boolean isWebSocket() {
        return isWebSocket;
    }

    public HttpHandlerRegistrationInfo getHttpHandlerRegistrationInfo() {
        if (registrationInfo == null) {
            registrationInfo = new HttpHandlerRegistrationInfo(
                    getHttpURI(), getHttpMethodRestrict(),
                    getMatchOnUriPrefix());
        }
        return registrationInfo;
    }

    public CamelWebSocketHandler getWebSocketHttpHandler() {
        if (webSocketHttpHandler == null) {
            webSocketHttpHandler = new CamelWebSocketHandler();
        }
        return webSocketHttpHandler;
    }

    public Boolean getAccessLog() {
        return accessLog;
    }

    /**
     * Whether the consumer writes an access log entry for every request, in the common log format, to the
     * accessLogReceiver.
     */
    public void setAccessLog(Boolean accessLog) {
        this.accessLog = accessLog;
    }

    public AccessLogReceiver getAccessLogReceiver() {
        return accessLogReceiver;
    }

    /**
     * The Undertow AccessLogReceiver that gets the access log entries when accessLog is enabled. By default, a
     * JBossLoggingAccessLogReceiver that logs them at INFO level in the io.undertow.accesslog category.
     */
    public void setAccessLogReceiver(AccessLogReceiver accessLogReceiver) {
        this.accessLogReceiver = accessLogReceiver;
    }

    public String getHandlers() {
        return handlers;
    }

    /**
     * A comma-separated list of the names of beans in the registry that implement CamelUndertowHttpHandler, an
     * io.undertow.server.HttpHandler with a next handler, for example to add security. The consumer wraps its handler
     * with them: the last one in the list is the outermost, so it handles a request first. On a WebSocket endpoint,
     * they handle the upgrade request. A handler bean can be shared by several endpoints, such as all the rest-dsl
     * consumers when it is set with endpointProperty of the rest configuration: a request then continues with the
     * handlers, the options and the route of the endpoint it was sent to.
     */
    public void setHandlers(String handlers) {
        this.handlers = handlers;
    }

}
