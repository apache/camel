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
package org.apache.camel.component.jetty;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Map;

import jakarta.servlet.Filter;

import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.http.base.OAuthHttpSecuritySupport;
import org.apache.camel.http.base.OAuthProfileAwareHttpEndpoint;
import org.apache.camel.http.common.HttpCommonEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.eclipse.jetty.server.Handler;

public abstract class JettyHttpEndpoint extends HttpCommonEndpoint implements OAuthProfileAwareHttpEndpoint {

    private OAuthHttpSecuritySupport oauthHttpSecurity;

    @UriParam(label = "consumer",
              description = "Whether to enable HTTP sessions, by adding a Jetty SessionHandler to the servlet context of the port."
                            + " The sessions are then enabled for all the jetty endpoints on that port, and a running Jetty server"
                            + " is restarted to add it.")
    private boolean sessionSupport;
    @UriParam(label = "consumer",
              description = "Whether to register the Jetty server of the port as MBeans (Jetty JMX) in the MBeanServer of the"
                            + " CamelContext, which needs JMX to be enabled in the CamelContext. Only the endpoint that creates the"
                            + " server of a port decides it.")
    private boolean enableJmx;
    @UriParam(description = "Whether to add the Camel MultiPartFilter to the endpoint path, which parses multipart/form-data"
                            + " requests so that their parts become attachments of the message. The component enables it unless the"
                            + " endpoint sets it to false. Set it to false when bridging endpoints, so that the multipart request is"
                            + " proxied as it is.")
    private boolean enableMultipartFilter;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the Jetty server sends the Server response header with the Jetty version. It is set on the"
                            + " connector of the port, so the endpoint that creates the connector decides it for all the endpoints on"
                            + " that port.")
    private boolean sendServerVersion = true;
    @UriParam(label = "consumer",
              description = "Whether the Jetty server sends the Date response header. Camel turns it off unless this option is"
                            + " true. It is set on the connector of the port, so the endpoint that creates the connector decides it"
                            + " for all the endpoints on that port.")
    private boolean sendDateHeader;
    @UriParam(label = "consumer", defaultValue = "30000",
              description = "The timeout in milliseconds of the asynchronous processing of a request (Servlet AsyncContext"
                            + " timeout). When it expires, the client gets a 504 Gateway Timeout response (with the default"
                            + " errorHandler of the component) and the result of the route is discarded. 0 or a negative value means"
                            + " no timeout. When not set, the continuationTimeout of the component is used. Only used when"
                            + " useContinuation is enabled.")
    private Long continuationTimeout;
    @UriParam(label = "consumer",
              description = "Whether to process the requests asynchronously (Servlet async, known as Jetty continuations), so that"
                            + " a request that waits for an asynchronous route does not block a Jetty thread. When not set, the"
                            + " useContinuation of the component is used (true by default).")
    private Boolean useContinuation;
    @UriParam(label = "consumer",
              description = "Whether to add the Jetty CrossOriginFilter to the endpoint, which answers CORS requests. Configure it"
                            + " (allowedOrigins, allowedMethods, allowedHeaders and so on) with the filter init parameters; Camel sets"
                            + " allowCredentials to false unless it is configured.")
    private boolean enableCORS;
    @UriParam(label = "consumer,advanced",
              description = "Jetty Handler beans from the registry, comma-separated, to add to the Jetty server of the port (for"
                            + " example a SecurityHandler): a Handler.Wrapper wraps the existing handlers, another handler is added"
                            + " next to them. The handlers belong to the port, so all the jetty endpoints on that port share them; use"
                            + " another port for other handlers.")
    private List<Handler> handlers;
    @UriParam(label = "consumer,advanced",
              description = "Servlet Filter beans from the registry, comma-separated, that run once for each request this endpoint"
                            + " serves (also when the request matches a Rest DSL path template, or the paths below it with"
                            + " matchOnUriPrefix). Each filter gets the filter init parameters. A filter bean that several endpoints on the same"
                            + " port use is initialized once, with the filter init parameters of the endpoint that starts first.")
    private List<Filter> filters;
    @UriParam(label = "consumer,advanced", prefix = "filter.", multiValue = true,
              description = "The init parameters of the filters of the endpoint (filters, and the CrossOriginFilter of enableCORS),"
                            + " given to each filter when it is added.")
    private Map<String, String> filterInitParameters;
    @UriParam(label = "consumer,advanced",
              description = "A custom servlet Filter to use instead of the Camel MultiPartFilter for multipart/form-data requests."
                            + " Setting it also enables enableMultipartFilter.")
    private Filter multipartFilter;
    @UriParam(label = "security",
              description = "The SSL/TLS configuration (SSLContextParameters) of the connector that this endpoint creates for its"
                            + " port. When not set, the sslContextParameters of the component is used, or the global ones with"
                            + " useGlobalSslContextParameters. All consumers on the same host and port share one connector, so they"
                            + " must use the same SSLContextParameters instance, or none.")
    private SSLContextParameters sslContextParameters;
    @UriParam(label = "consumer,security", displayName = "OAuth Profile",
              description = "OAuth profile name for validating incoming Authorization: Bearer tokens. "
                            + "When set, the request is authenticated before the route is processed. "
                            + "This requires an OAuthTokenValidationFactory; camel-oauth provides the default implementation. "
                            + "This is Camel endpoint-level validation and does not replace Jetty handlers or container security.")
    private String oauthProfile;
    @UriParam(label = "consumer,advanced", defaultValue = "-1",
              description = "The idle timeout in milliseconds of an HTTP request for I/O operations (the idleTimeout of the Jetty"
                            + " HttpConfiguration). 0 means no timeout; -1 keeps the idle timeout of the connector (30 seconds by"
                            + " default). It is set on the connector of the port, so the endpoint that creates the connector decides"
                            + " it for all the endpoints on that port.")
    private long idleTimeout = -1;
    @UriParam(label = "consumer,advanced",
              description = "The directory where the parts of multipart/form-data requests are written to. When not set, the"
                            + " filesLocation of the component is used, by default the temporary directory of the JVM. Only the"
                            + " endpoint that creates the server of a port decides it.")
    private String filesLocation;
    @UriParam(label = "consumer,advanced",
              description = "The maximum size in bytes of one part (such as an uploaded file) of a multipart/form-data request; -1"
                            + " means no limit. When not set, the maxFileSize of the component is used. Only the endpoint that"
                            + " creates the server of a port decides it.")
    private Long maxFileSize;
    @UriParam(label = "consumer,advanced",
              description = "The size in bytes above which a part of a multipart/form-data request is written to a file in"
                            + " filesLocation instead of kept in memory. When not set, the fileSizeThreshold of the component is used"
                            + " (0: every part is written to a file). Only the endpoint that creates the server of a port decides it.")
    private Integer fileSizeThreshold;
    @UriParam(label = "consumer,advanced",
              description = "The maximum size in bytes of a multipart/form-data request; -1 means no limit. When not set, the"
                            + " maxRequestSize of the component is used. Only the endpoint that creates the server of a port decides"
                            + " it.")
    private Long maxRequestSize;

    protected JettyHttpEndpoint(JettyHttpComponent component, String uri, URI httpURL) {
        super(uri, component, httpURL);
    }

    @Override
    public JettyHttpComponent getComponent() {
        return (JettyHttpComponent) super.getComponent();
    }

    @Override
    public Producer createProducer() throws Exception {
        throw new UnsupportedOperationException("This component does not support producer.");
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        JettyHttpConsumer answer = new JettyHttpConsumer(this, processor);
        configureConsumer(answer);
        return answer;
    }

    /**
     * Whether to enable HTTP sessions, by adding a Jetty SessionHandler to the servlet context of the port. The
     * sessions are then enabled for all the jetty endpoints on that port, and a running Jetty server is restarted to
     * add it.
     */
    public void setSessionSupport(boolean support) {
        sessionSupport = support;
    }

    public boolean isSessionSupport() {
        return sessionSupport;
    }

    public List<Handler> getHandlers() {
        return handlers;
    }

    /**
     * Jetty Handler beans from the registry, comma-separated, to add to the Jetty server of the port (for example a
     * SecurityHandler): a Handler.Wrapper wraps the existing handlers, another handler is added next to them. The
     * handlers belong to the port, so all the jetty endpoints on that port share them; use another port for other
     * handlers.
     */
    public void setHandlers(List<Handler> handlers) {
        this.handlers = handlers;
    }

    public boolean isEnableJmx() {
        return this.enableJmx;
    }

    /**
     * Whether to register the Jetty server of the port as MBeans (Jetty JMX) in the MBeanServer of the CamelContext,
     * which needs JMX to be enabled in the CamelContext. Only the endpoint that creates the server of a port decides
     * it.
     */
    public void setEnableJmx(boolean enableJmx) {
        this.enableJmx = enableJmx;
    }

    public boolean isSendServerVersion() {
        return sendServerVersion;
    }

    /**
     * Whether the Jetty server sends the Server response header with the Jetty version. It is set on the connector of
     * the port, so the endpoint that creates the connector decides it for all the endpoints on that port.
     */
    public void setSendServerVersion(boolean sendServerVersion) {
        this.sendServerVersion = sendServerVersion;
    }

    public boolean isSendDateHeader() {
        return sendDateHeader;
    }

    /**
     * Whether the Jetty server sends the Date response header. Camel turns it off unless this option is true. It is set
     * on the connector of the port, so the endpoint that creates the connector decides it for all the endpoints on that
     * port.
     */
    public void setSendDateHeader(boolean sendDateHeader) {
        this.sendDateHeader = sendDateHeader;
    }

    public boolean isEnableMultipartFilter() {
        return enableMultipartFilter;
    }

    /**
     * Whether to add the Camel MultiPartFilter to the endpoint path, which parses multipart/form-data requests so that
     * their parts become attachments of the message. The component enables it unless the endpoint sets it to false. Set
     * it to false when bridging endpoints, so that the multipart request is proxied as it is.
     */
    public void setEnableMultipartFilter(boolean enableMultipartFilter) {
        this.enableMultipartFilter = enableMultipartFilter;
    }

    /**
     * A custom servlet Filter to use instead of the Camel MultiPartFilter for multipart/form-data requests. Setting it
     * also enables enableMultipartFilter.
     */
    public void setMultipartFilter(Filter filter) {
        this.multipartFilter = filter;
    }

    public Filter getMultipartFilter() {
        return multipartFilter;
    }

    /**
     * Servlet Filter beans from the registry, comma-separated, that run once for each request this endpoint serves
     * (also when the request matches a Rest DSL path template, or the paths below it with matchOnUriPrefix). Each
     * filter gets the filter init parameters. A filter bean that several endpoints on the same port use is initialized
     * once, with the filter init parameters of the endpoint that starts first.
     */
    public void setFilters(List<Filter> filterList) {
        this.filters = filterList;
    }

    public List<Filter> getFilters() {
        return filters;
    }

    public Long getContinuationTimeout() {
        return continuationTimeout;
    }

    /**
     * The timeout in milliseconds of the asynchronous processing of a request (Servlet AsyncContext timeout). When it
     * expires, the client gets a 504 Gateway Timeout response (with the default errorHandler of the component) and the
     * result of the route is discarded. 0 or a negative value means no timeout. When not set, the continuationTimeout
     * of the component is used. Only used when useContinuation is enabled.
     */
    public void setContinuationTimeout(Long continuationTimeout) {
        this.continuationTimeout = continuationTimeout;
    }

    public Boolean getUseContinuation() {
        return useContinuation;
    }

    /**
     * Whether to process the requests asynchronously (Servlet async, known as Jetty continuations), so that a request
     * that waits for an asynchronous route does not block a Jetty thread. When not set, the useContinuation of the
     * component is used (true by default).
     */
    public void setUseContinuation(Boolean useContinuation) {
        this.useContinuation = useContinuation;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * The SSL/TLS configuration (SSLContextParameters) of the connector that this endpoint creates for its port. When
     * not set, the sslContextParameters of the component is used, or the global ones with
     * useGlobalSslContextParameters. All consumers on the same host and port share one connector, so they must use the
     * same SSLContextParameters instance, or none.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    @Override
    public String getOauthProfile() {
        return oauthProfile;
    }

    /**
     * OAuth profile name for validating incoming Authorization: Bearer tokens. When set, the request is authenticated
     * before the route is processed. This requires an OAuthTokenValidationFactory; camel-oauth provides the default
     * implementation. This is Camel endpoint-level validation and does not replace Jetty handlers or container
     * security.
     */
    public void setOauthProfile(String oauthProfile) {
        this.oauthProfile = oauthProfile;
    }

    @Override
    public OAuthHttpSecuritySupport getOauthHttpSecurity() {
        return oauthHttpSecurity;
    }

    public long getIdleTimeout() {
        return idleTimeout;
    }

    /**
     * The idle timeout in milliseconds of an HTTP request for I/O operations (the idleTimeout of the Jetty
     * HttpConfiguration). 0 means no timeout; -1 keeps the idle timeout of the connector (30 seconds by default). It is
     * set on the connector of the port, so the endpoint that creates the connector decides it for all the endpoints on
     * that port.
     */
    public void setIdleTimeout(long idleTimeout) {
        this.idleTimeout = idleTimeout;
    }

    public Map<String, String> getFilterInitParameters() {
        return filterInitParameters;
    }

    /**
     * The init parameters of the filters of the endpoint (filters, and the CrossOriginFilter of enableCORS), given to
     * each filter when it is added.
     */
    public void setFilterInitParameters(Map<String, String> filterInitParameters) {
        this.filterInitParameters = filterInitParameters;
    }

    public boolean isEnableCORS() {
        return enableCORS;
    }

    /**
     * Whether to add the Jetty CrossOriginFilter to the endpoint, which answers CORS requests. Configure it
     * (allowedOrigins, allowedMethods, allowedHeaders and so on) with the filter init parameters; Camel sets
     * allowCredentials to false unless it is configured.
     */
    public void setEnableCORS(boolean enableCORS) {
        this.enableCORS = enableCORS;
    }

    public String getFilesLocation() {
        return filesLocation;
    }

    /**
     * The directory where the parts of multipart/form-data requests are written to. When not set, the filesLocation of
     * the component is used, by default the temporary directory of the JVM. Only the endpoint that creates the server
     * of a port decides it.
     */
    public void setFilesLocation(String filesLocation) {
        this.filesLocation = filesLocation;
    }

    public Long getMaxFileSize() {
        return maxFileSize;
    }

    /**
     * The maximum size in bytes of one part (such as an uploaded file) of a multipart/form-data request; -1 means no
     * limit. When not set, the maxFileSize of the component is used. Only the endpoint that creates the server of a
     * port decides it.
     */
    public void setMaxFileSize(Long maxFileSize) {
        this.maxFileSize = maxFileSize;
    }

    public Integer getFileSizeThreshold() {
        return fileSizeThreshold;
    }

    /**
     * The size in bytes above which a part of a multipart/form-data request is written to a file in filesLocation
     * instead of kept in memory. When not set, the fileSizeThreshold of the component is used (0: every part is written
     * to a file). Only the endpoint that creates the server of a port decides it.
     */
    public void setFileSizeThreshold(Integer fileSizeThreshold) {
        this.fileSizeThreshold = fileSizeThreshold;
    }

    public Long getMaxRequestSize() {
        return maxRequestSize;
    }

    /**
     * The maximum size in bytes of a multipart/form-data request; -1 means no limit. When not set, the maxRequestSize
     * of the component is used. Only the endpoint that creates the server of a port decides it.
     */
    public void setMaxRequestSize(Long maxRequestSize) {
        this.maxRequestSize = maxRequestSize;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        oauthHttpSecurity = OAuthHttpSecuritySupport.create(getCamelContext(), oauthProfile);
    }

    @Override
    public String getServiceUrl() {
        if (getPort() == 0) {
            var httpUri = getHttpUri();
            var serverConnector = getComponent().findServerConnector(this);
            if (httpUri != null && serverConnector != null) {
                try {
                    return new URI(
                            httpUri.getScheme(),
                            httpUri.getUserInfo(),
                            httpUri.getHost(),
                            serverConnector.getLocalPort(),
                            httpUri.getPath(),
                            httpUri.getQuery(),
                            httpUri.getFragment()).toString();
                } catch (URISyntaxException e) {
                    throw new IllegalStateException("Invalid service URL", e);
                }
            }
        }
        return super.getServiceUrl();
    }
}
