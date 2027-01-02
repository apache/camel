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
package org.apache.camel.main;

import org.apache.camel.spi.BootstrapCloseable;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;

/**
 * Configuration for embedded HTTP management server for standalone Camel applications (not Spring Boot / Quarkus).
 */
@Configurer(extended = true)
public class HttpManagementServerConfigurationProperties implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    @Metadata(description = "Whether the embedded HTTP management server is enabled. It serves the management endpoints,"
                            + " such as health checks and metrics, that the other camel.management options turn on. By"
                            + " default, the server is not enabled.")
    private boolean enabled;

    @Metadata(defaultValue = "0.0.0.0",
              description = "The host name or IP address the embedded HTTP management server binds to. The default 0.0.0.0"
                            + " binds to all network interfaces.")
    private String host = "0.0.0.0";

    @Metadata(defaultValue = "8080",
              description = "Port to use for binding embedded HTTP management server. Use 0 to dynamic assign a free random"
                            + " port number. When the embedded HTTP server is enabled with the same port (both default to"
                            + " 8080), the management endpoints are served by the HTTP server, which cannot apply a host,"
                            + " path, SSL or authentication of the management server's own. The management server then fails"
                            + " to start when such a setting is configured. Use a different port to apply it.")
    private int port = 8080;

    @Metadata(defaultValue = "/",
              description = "The context path under which the embedded HTTP management server serves all its endpoints, such"
                            + " as /management. The default / is the root path.")
    private String path = "/";

    @Metadata(defaultValue = "/observe/info", description = "The path endpoint used to expose the info status")
    private String infoPath = "/observe/info";

    @Metadata(defaultValue = "/observe/health", description = "The path endpoint used to expose the health status")
    private String healthPath = "/observe/health";

    @Metadata(defaultValue = "/observe/jolokia", description = "The path endpoint used to expose the jolokia data.")
    private String jolokiaPath = "/observe/jolokia";

    @Metadata(description = "Whether to enable info console. If enabled then you can see some basic Camel information at"
                            + " /observe/info")
    private boolean infoEnabled;

    @Metadata(security = "insecure:dev",
              description = "Whether to enable developer console (not intended for production use). Dev console must also be"
                            + " enabled on CamelContext. For example by setting camel.main.devConsoleEnabled=true in"
                            + " application.properties, or via code camelContext.setDevConsole(true);. If enabled then you can"
                            + " access a basic developer console on context-path: /q/dev.")
    private boolean devConsoleEnabled;

    @Metadata(description = "Whether to enable health-check console. If enabled then you can access health-check status on"
                            + " context-path: /observe/health")
    private boolean healthCheckEnabled;

    @Metadata(description = "Whether to enable jolokia. If enabled then you can access jolokia api on context-path:"
                            + " /observe/jolokia")
    private boolean jolokiaEnabled;

    @Metadata(description = "Whether to serve the metrics on the management server, at the path of camel.metrics.path"
                            + " (/observe/metrics by default).")
    private boolean metricsEnabled;

    @Metadata(security = "insecure:dev",
              description = "Whether to enable file upload via HTTP (not intended for production use). This functionality is"
                            + " for development to be able to reload Camel routes and code with source changes (if reload is"
                            + " enabled). If enabled then you can upload/delete files via HTTP PUT/DELETE on context-path:"
                            + " /q/upload/{name}. You must also configure the uploadSourceDir option.")
    private boolean uploadEnabled;

    @Metadata(description = "The directory that files uploaded with HTTP PUT to /q/upload/{name} are written to, and deleted"
                            + " from with HTTP DELETE. Required when uploadEnabled is set.")
    private String uploadSourceDir;

    @Metadata(security = "insecure:dev",
              description = "Whether to enable file download via HTTP. This makes it possible to browse and download"
                            + " resource source files such as Camel XML or YAML routes. Only enable this for development,"
                            + " troubleshooting or special situations for management and monitoring.")
    private boolean downloadEnabled;

    @Metadata(security = "insecure:dev",
              description = "Whether to enable sending messages to Camel via HTTP. This makes it possible to use Camel to"
                            + " send messages to Camel endpoint URIs via HTTP.")
    private boolean sendEnabled;

    @Metadata(security = "insecure:dev",
              description = "Whether to enable Swagger UI for REST DSL OpenAPI documents. If enabled then you can browse the"
                            + " API at context-path: /q/openapi. The OpenAPI document is expected at openapiUiSpecPath (by"
                            + " default /q/openapi.json from REST DSL apiContextPath ).")
    private boolean openapiUiEnabled;

    @Metadata(defaultValue = "/q/openapi.json",
              description = "Path or URL of the OpenAPI document loaded by Swagger UI at /q/openapi.")
    private String openapiUiSpecPath = "/q/openapi.json";

    @Metadata(label = "security",
              description = "Whether the embedded HTTP management server serves HTTPS with the global SSL configuration (the"
                            + " camel.ssl options). When this option is not set, it is turned on automatically when the global"
                            + " SSL configuration is enabled, unless it is for clients only (such as only a trust store,"
                            + " without a key store).")
    private boolean useGlobalSslContextParameters;

    @Metadata(label = "security",
              description = "Whether the embedded HTTP management server authenticates the requests to authenticationPath:"
                            + " with HTTP Basic authentication when basicPropertiesFile is set, else with JWT bearer tokens"
                            + " when jwtKeystoreType is set. When neither is set, the server logs a warning and starts without"
                            + " authentication, or fails to start in the prod profile.")
    private boolean authenticationEnabled;

    @Metadata(label = "security",
              description = "The path that requires authentication when authenticationEnabled is set, relative to the"
                            + " context path (path), such as /api/*. A path ending with * also matches all the paths below it."
                            + " When not set, /* is used, so every request requires authentication.")
    private String authenticationPath;

    @Metadata(label = "security",
              description = "The realm sent in the WWW-Authenticate header of an HTTP 401 response. The default is vertx-web"
                            + " for HTTP Basic authentication; with JWT authentication the header is only sent when a realm is"
                            + " set.")
    private String authenticationRealm;

    @Metadata(label = "security",
              description = "Properties file with the users, passwords and roles for HTTP Basic authentication, in the"
                            + " format of the Vert.x PropertyFileAuthentication (user.name=password,role), as a file path or"
                            + " classpath resource. Setting it selects HTTP Basic authentication when authenticationEnabled is"
                            + " set.")
    private String basicPropertiesFile;

    @Metadata(label = "security",
              description = "The type of the keystore with the keys for JWT token validation, such as jks or pkcs12. Setting"
                            + " it selects JWT bearer token authentication when authenticationEnabled is set and"
                            + " basicPropertiesFile is not; jwtKeystorePath and jwtKeystorePassword are then required.")
    private String jwtKeystoreType;

    @Metadata(label = "security",
              description = "The keystore with the keys for JWT token validation, as a file path or classpath resource."
                            + " Vert.x only uses the keys whose alias is the name of a JWT algorithm, such as RS256 or HS256.")
    private String jwtKeystorePath;

    @Metadata(label = "security", security = "secret",
              description = "The password of the JWT keystore (jwtKeystorePath), also used to read its keys.")
    private String jwtKeystorePassword;

    @Metadata(label = "security",
              description = "Expected JWT issuer (iss claim) for token validation. When set, tokens whose issuer does not"
                            + " match are rejected.")
    private String jwtIssuer;

    @Metadata(label = "security",
              description = "Expected JWT audience (aud claim) for token validation. Multiple values can be separated by"
                            + " comma. When set, tokens whose audience does not contain any of the configured values are"
                            + " rejected.")
    private String jwtAudience;

    @Metadata(label = "security", defaultValue = "false", security = "insecure:dev",
              description = "Whether JWT authentication is allowed to run without an expected issuer or audience. By default"
                            + " the management server fails to start when a JWT keystore is configured but neither jwtIssuer"
                            + " nor jwtAudience is set, because the tokens would only be checked for signature and expiry."
                            + " Enable this to accept that and validate signature and expiry only.")
    private boolean jwtAllowMissingIssuerAndAudience;

    @Metadata(security = "insecure:dev",
              description = "Whether to expose dev/diagnostics MCP tools on this management server (requires"
                            + " camel-mcp-server on the classpath). Currently honored only when Camel JBang registers"
                            + " JbangDevMcpMainListener (for example camel run --mcp). For route-based MCP on the main HTTP"
                            + " server in plain camel-main, configure camel.server.mcpEnabled instead. Not intended for"
                            + " production use.")
    private boolean mcpEnabled;

    @Metadata(defaultValue = "/mcp", description = "HTTP path where the management MCP endpoint is served.")
    private String mcpPath = "/mcp";

    public HttpManagementServerConfigurationProperties(MainConfigurationProperties parent) {
        this.parent = parent;
    }

    public MainConfigurationProperties end() {
        return parent;
    }

    @Override
    public void close() {
        parent = null;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Whether the embedded HTTP management server is enabled. It serves the management endpoints, such as health checks
     * and metrics, that the other camel.management options turn on. By default, the server is not enabled.
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getHost() {
        return host;
    }

    /**
     * The host name or IP address the embedded HTTP management server binds to. The default 0.0.0.0 binds to all
     * network interfaces.
     */
    public void setHost(String host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    /**
     * Port to use for binding embedded HTTP management server. Use 0 to dynamic assign a free random port number. When
     * the embedded HTTP server is enabled with the same port (both default to 8080), the management endpoints are
     * served by the HTTP server, which cannot apply a host, path, SSL or authentication of the management server's own.
     * The management server then fails to start when such a setting is configured. Use a different port to apply it.
     */
    public void setPort(int port) {
        this.port = port;
    }

    public String getPath() {
        return path;
    }

    /**
     * The context path under which the embedded HTTP management server serves all its endpoints, such as /management.
     * The default / is the root path.
     */
    public void setPath(String path) {
        this.path = path;
    }

    public boolean isUseGlobalSslContextParameters() {
        return useGlobalSslContextParameters;
    }

    /**
     * Whether the embedded HTTP management server serves HTTPS with the global SSL configuration (the camel.ssl
     * options). When this option is not set, it is turned on automatically when the global SSL configuration is
     * enabled, unless it is for clients only (such as only a trust store, without a key store).
     */
    public void setUseGlobalSslContextParameters(boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
    }

    public boolean isInfoEnabled() {
        return infoEnabled;
    }

    /**
     * Whether to enable info console. If enabled then you can see some basic Camel information at /observe/info
     */
    public void setInfoEnabled(boolean infoEnabled) {
        this.infoEnabled = infoEnabled;
    }

    public boolean isDevConsoleEnabled() {
        return devConsoleEnabled;
    }

    /**
     * Whether to enable developer console (not intended for production use). Dev console must also be enabled on
     * CamelContext. For example by setting camel.main.devConsoleEnabled=true in application.properties, or via code
     * camelContext.setDevConsole(true);. If enabled then you can access a basic developer console on context-path:
     * /q/dev.
     */
    public void setDevConsoleEnabled(boolean devConsoleEnabled) {
        this.devConsoleEnabled = devConsoleEnabled;
    }

    public boolean isHealthCheckEnabled() {
        return healthCheckEnabled;
    }

    /**
     * Whether to enable health-check console. If enabled then you can access health-check status on context-path:
     * /observe/health
     */
    public void setHealthCheckEnabled(boolean healthCheckEnabled) {
        this.healthCheckEnabled = healthCheckEnabled;
    }

    public boolean isJolokiaEnabled() {
        return jolokiaEnabled;
    }

    /**
     * Whether to enable jolokia. If enabled then you can access jolokia api on context-path: /observe/jolokia
     */
    public void setJolokiaEnabled(boolean jolokiaEnabled) {
        this.jolokiaEnabled = jolokiaEnabled;
    }

    public boolean isMetricsEnabled() {
        return metricsEnabled;
    }

    /**
     * Whether to serve the metrics on the management server, at the path of camel.metrics.path (/observe/metrics by
     * default).
     */
    public void setMetricsEnabled(boolean metricsEnabled) {
        this.metricsEnabled = metricsEnabled;
    }

    public String getInfoPath() {
        return infoPath;
    }

    /**
     * The path endpoint used to expose the info status
     */
    public void setInfoPath(String infoPath) {
        this.infoPath = infoPath;
    }

    public String getHealthPath() {
        return healthPath;
    }

    /**
     * The path endpoint used to expose the health status
     */
    public void setHealthPath(String healthPath) {
        this.healthPath = healthPath;
    }

    public String getJolokiaPath() {
        return jolokiaPath;
    }

    /**
     * The path endpoint used to expose the jolokia data.
     */
    public void setJolokiaPath(String jolokiaPath) {
        this.jolokiaPath = jolokiaPath;
    }

    public boolean isUploadEnabled() {
        return uploadEnabled;
    }

    /**
     * Whether to enable file upload via HTTP (not intended for production use). This functionality is for development
     * to be able to reload Camel routes and code with source changes (if reload is enabled). If enabled then you can
     * upload/delete files via HTTP PUT/DELETE on context-path: /q/upload/{name}. You must also configure the
     * uploadSourceDir option.
     */
    public void setUploadEnabled(boolean uploadEnabled) {
        this.uploadEnabled = uploadEnabled;
    }

    public String getUploadSourceDir() {
        return uploadSourceDir;
    }

    /**
     * The directory that files uploaded with HTTP PUT to /q/upload/{name} are written to, and deleted from with HTTP
     * DELETE. Required when uploadEnabled is set.
     */
    public void setUploadSourceDir(String uploadSourceDir) {
        this.uploadSourceDir = uploadSourceDir;
    }

    public boolean isDownloadEnabled() {
        return downloadEnabled;
    }

    /**
     * Whether to enable file download via HTTP. This makes it possible to browse and download resource source files
     * such as Camel XML or YAML routes. Only enable this for development, troubleshooting or special situations for
     * management and monitoring.
     */
    public void setDownloadEnabled(boolean downloadEnabled) {
        this.downloadEnabled = downloadEnabled;
    }

    public boolean isSendEnabled() {
        return sendEnabled;
    }

    /**
     * Whether to enable sending messages to Camel via HTTP. This makes it possible to use Camel to send messages to
     * Camel endpoint URIs via HTTP.
     */
    public void setSendEnabled(boolean sendEnabled) {
        this.sendEnabled = sendEnabled;
    }

    public boolean isOpenapiUiEnabled() {
        return openapiUiEnabled;
    }

    /**
     * Whether to enable Swagger UI for REST DSL OpenAPI documents. If enabled then you can browse the API at
     * context-path: /q/openapi. The OpenAPI document is expected at openapiUiSpecPath (by default /q/openapi.json from
     * REST DSL apiContextPath ).
     */
    public void setOpenapiUiEnabled(boolean openapiUiEnabled) {
        this.openapiUiEnabled = openapiUiEnabled;
    }

    public String getOpenapiUiSpecPath() {
        return openapiUiSpecPath;
    }

    /**
     * Path or URL of the OpenAPI document loaded by Swagger UI at /q/openapi.
     */
    public void setOpenapiUiSpecPath(String openapiUiSpecPath) {
        this.openapiUiSpecPath = openapiUiSpecPath;
    }

    public boolean isAuthenticationEnabled() {
        return authenticationEnabled;
    }

    /**
     * Whether the embedded HTTP management server authenticates the requests to authenticationPath: with HTTP Basic
     * authentication when basicPropertiesFile is set, else with JWT bearer tokens when jwtKeystoreType is set. When
     * neither is set, the server logs a warning and starts without authentication, or fails to start in the prod
     * profile.
     */
    public void setAuthenticationEnabled(boolean authenticationEnabled) {
        this.authenticationEnabled = authenticationEnabled;
    }

    public String getAuthenticationPath() {
        return authenticationPath;
    }

    /**
     * The path that requires authentication when authenticationEnabled is set, relative to the context path (path),
     * such as /api/*. A path ending with * also matches all the paths below it. When not set, /* is used, so every
     * request requires authentication.
     */
    public void setAuthenticationPath(String authenticationPath) {
        this.authenticationPath = authenticationPath;
    }

    public String getAuthenticationRealm() {
        return authenticationRealm;
    }

    /**
     * The realm sent in the WWW-Authenticate header of an HTTP 401 response. The default is vertx-web for HTTP Basic
     * authentication; with JWT authentication the header is only sent when a realm is set.
     */
    public void setAuthenticationRealm(String authenticationRealm) {
        this.authenticationRealm = authenticationRealm;
    }

    public String getBasicPropertiesFile() {
        return basicPropertiesFile;
    }

    /**
     * Properties file with the users, passwords and roles for HTTP Basic authentication, in the format of the Vert.x
     * PropertyFileAuthentication (user.name=password,role), as a file path or classpath resource. Setting it selects
     * HTTP Basic authentication when authenticationEnabled is set.
     */
    public void setBasicPropertiesFile(String basicPropertiesFile) {
        this.basicPropertiesFile = basicPropertiesFile;
    }

    public String getJwtKeystoreType() {
        return jwtKeystoreType;
    }

    /**
     * The type of the keystore with the keys for JWT token validation, such as jks or pkcs12. Setting it selects JWT
     * bearer token authentication when authenticationEnabled is set and basicPropertiesFile is not; jwtKeystorePath and
     * jwtKeystorePassword are then required.
     */
    public void setJwtKeystoreType(String jwtKeystoreType) {
        this.jwtKeystoreType = jwtKeystoreType;
    }

    public String getJwtKeystorePath() {
        return jwtKeystorePath;
    }

    /**
     * The keystore with the keys for JWT token validation, as a file path or classpath resource. Vert.x only uses the
     * keys whose alias is the name of a JWT algorithm, such as RS256 or HS256.
     */
    public void setJwtKeystorePath(String jwtKeystorePath) {
        this.jwtKeystorePath = jwtKeystorePath;
    }

    public String getJwtKeystorePassword() {
        return jwtKeystorePassword;
    }

    /**
     * The password of the JWT keystore (jwtKeystorePath), also used to read its keys.
     */
    public void setJwtKeystorePassword(String jwtKeystorePassword) {
        this.jwtKeystorePassword = jwtKeystorePassword;
    }

    public String getJwtIssuer() {
        return jwtIssuer;
    }

    /**
     * Expected JWT issuer (iss claim) for token validation. When set, tokens whose issuer does not match are rejected.
     */
    public void setJwtIssuer(String jwtIssuer) {
        this.jwtIssuer = jwtIssuer;
    }

    public String getJwtAudience() {
        return jwtAudience;
    }

    /**
     * Expected JWT audience (aud claim) for token validation. Multiple values can be separated by comma. When set,
     * tokens whose audience does not contain any of the configured values are rejected.
     */
    public void setJwtAudience(String jwtAudience) {
        this.jwtAudience = jwtAudience;
    }

    public boolean isJwtAllowMissingIssuerAndAudience() {
        return jwtAllowMissingIssuerAndAudience;
    }

    /**
     * Whether JWT authentication is allowed to run without an expected issuer or audience. By default the management
     * server fails to start when a JWT keystore is configured but neither jwtIssuer nor jwtAudience is set, because the
     * tokens would only be checked for signature and expiry. Enable this to accept that and validate signature and
     * expiry only.
     */
    public void setJwtAllowMissingIssuerAndAudience(boolean jwtAllowMissingIssuerAndAudience) {
        this.jwtAllowMissingIssuerAndAudience = jwtAllowMissingIssuerAndAudience;
    }

    /**
     * Whether the embedded HTTP management server is enabled. It serves the management endpoints, such as health checks
     * and metrics, that the other camel.management options turn on. By default, the server is not enabled.
     */
    public HttpManagementServerConfigurationProperties withEnabled(boolean enabled) {
        this.enabled = enabled;
        return this;
    }

    /**
     * The host name or IP address the embedded HTTP management server binds to. The default 0.0.0.0 binds to all
     * network interfaces.
     */
    public HttpManagementServerConfigurationProperties withHost(String host) {
        this.host = host;
        return this;
    }

    /**
     * Port to use for binding embedded HTTP management server. Use 0 to dynamic assign a free random port number. When
     * the embedded HTTP server is enabled with the same port (both default to 8080), the management endpoints are
     * served by the HTTP server, which cannot apply a host, path, SSL or authentication of the management server's own.
     * The management server then fails to start when such a setting is configured. Use a different port to apply it.
     */
    public HttpManagementServerConfigurationProperties withPort(int port) {
        this.port = port;
        return this;
    }

    /**
     * The context path under which the embedded HTTP management server serves all its endpoints, such as /management.
     * The default / is the root path.
     */
    public HttpManagementServerConfigurationProperties withPath(String path) {
        this.path = path;
        return this;
    }

    /**
     * Whether the embedded HTTP management server serves HTTPS with the global SSL configuration (the camel.ssl
     * options). When this option is not set, it is turned on automatically when the global SSL configuration is
     * enabled, unless it is for clients only (such as only a trust store, without a key store).
     */
    public HttpManagementServerConfigurationProperties withUseGlobalSslContextParameters(
            boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
        return this;
    }

    /**
     * Whether to enable info console. If enabled then you can see some basic Camel information at /observe/info
     */
    public HttpManagementServerConfigurationProperties withInfoEnabled(boolean infoEnabled) {
        this.infoEnabled = infoEnabled;
        return this;
    }

    /**
     * Whether to enable developer console (not intended for production use). Dev console must also be enabled on
     * CamelContext. For example by setting camel.main.devConsoleEnabled=true in application.properties, or via code
     * camelContext.setDevConsole(true);. If enabled then you can access a basic developer console on context-path:
     * /q/dev.
     */
    public HttpManagementServerConfigurationProperties withDevConsoleEnabled(boolean devConsoleEnabled) {
        this.devConsoleEnabled = devConsoleEnabled;
        return this;
    }

    /**
     * Whether to enable health-check console. If enabled then you can access health-check status on context-path:
     * /observe/health
     */
    public HttpManagementServerConfigurationProperties withHealthCheckEnabled(boolean healthCheckEnabled) {
        this.healthCheckEnabled = healthCheckEnabled;
        return this;
    }

    /**
     * Whether to enable jolokia. If enabled then you can access jolokia api on context-path: /observe/jolokia
     */
    public HttpManagementServerConfigurationProperties withJolokiaEnabled(boolean jolokiaEnabled) {
        this.jolokiaEnabled = jolokiaEnabled;
        return this;
    }

    /**
     * Whether to serve the metrics on the management server, at the path of camel.metrics.path (/observe/metrics by
     * default).
     */
    public HttpManagementServerConfigurationProperties withMetricsEnabled(boolean metricsEnabled) {
        this.metricsEnabled = metricsEnabled;
        return this;
    }

    /**
     * Whether to enable file upload via HTTP (not intended for production use). This functionality is for development
     * to be able to reload Camel routes and code with source changes (if reload is enabled). If enabled then you can
     * upload/delete files via HTTP PUT/DELETE on context-path: /q/upload/{name}. You must also configure the
     * uploadSourceDir option.
     */
    public HttpManagementServerConfigurationProperties withUploadEnabled(boolean uploadEnabled) {
        this.uploadEnabled = uploadEnabled;
        return this;
    }

    /**
     * The directory that files uploaded with HTTP PUT to /q/upload/{name} are written to, and deleted from with HTTP
     * DELETE. Required when uploadEnabled is set.
     */
    public HttpManagementServerConfigurationProperties withUploadSourceDir(String uploadSourceDir) {
        this.uploadSourceDir = uploadSourceDir;
        return this;
    }

    /**
     * Whether to enable file download via HTTP. This makes it possible to browse and download resource source files
     * such as Camel XML or YAML routes. Only enable this for development, troubleshooting or special situations for
     * management and monitoring.
     */
    public HttpManagementServerConfigurationProperties withDownloadEnabled(boolean downloadEnabled) {
        this.downloadEnabled = downloadEnabled;
        return this;
    }

    /**
     * Whether to enable sending messages to Camel via HTTP. This makes it possible to use Camel to send messages to
     * Camel endpoint URIs via HTTP.
     */
    public HttpManagementServerConfigurationProperties withSendEnabled(boolean sendEnabled) {
        this.sendEnabled = sendEnabled;
        return this;
    }

    /**
     * Whether to enable Swagger UI for REST DSL OpenAPI documents. If enabled then you can browse the API at
     * context-path: /q/openapi. The OpenAPI document is expected at openapiUiSpecPath (by default /q/openapi.json from
     * REST DSL apiContextPath ).
     */
    public HttpManagementServerConfigurationProperties withOpenapiUiEnabled(boolean openapiUiEnabled) {
        this.openapiUiEnabled = openapiUiEnabled;
        return this;
    }

    /**
     * Path or URL of the OpenAPI document loaded by Swagger UI at /q/openapi.
     */
    public HttpManagementServerConfigurationProperties withOpenapiUiSpecPath(String openapiUiSpecPath) {
        this.openapiUiSpecPath = openapiUiSpecPath;
        return this;
    }

    public boolean isMcpEnabled() {
        return mcpEnabled;
    }

    /**
     * Whether to expose dev/diagnostics MCP tools on this management server (requires camel-mcp-server on the
     * classpath). Currently honored only when Camel JBang registers JbangDevMcpMainListener (for example camel run
     * --mcp). For route-based MCP on the main HTTP server in plain camel-main, configure camel.server.mcpEnabled
     * instead. Not intended for production use.
     */
    public void setMcpEnabled(boolean mcpEnabled) {
        this.mcpEnabled = mcpEnabled;
    }

    public String getMcpPath() {
        return mcpPath;
    }

    /**
     * HTTP path where the management MCP endpoint is served.
     */
    public void setMcpPath(String mcpPath) {
        this.mcpPath = mcpPath;
    }

    public HttpManagementServerConfigurationProperties withMcpEnabled(boolean mcpEnabled) {
        this.mcpEnabled = mcpEnabled;
        return this;
    }

    public HttpManagementServerConfigurationProperties withMcpPath(String mcpPath) {
        this.mcpPath = mcpPath;
        return this;
    }

    /**
     * Whether the embedded HTTP management server authenticates the requests to authenticationPath: with HTTP Basic
     * authentication when basicPropertiesFile is set, else with JWT bearer tokens when jwtKeystoreType is set. When
     * neither is set, the server logs a warning and starts without authentication, or fails to start in the prod
     * profile.
     */
    public HttpManagementServerConfigurationProperties withAuthenticationEnabled(boolean authenticationEnabled) {
        this.authenticationEnabled = authenticationEnabled;
        return this;
    }

    /**
     * The path that requires authentication when authenticationEnabled is set, relative to the context path (path),
     * such as /api/*. A path ending with * also matches all the paths below it. When not set, /* is used, so every
     * request requires authentication.
     */
    public HttpManagementServerConfigurationProperties withAuthenticationPath(String authenticationPath) {
        this.authenticationPath = authenticationPath;
        return this;
    }

    /**
     * The realm sent in the WWW-Authenticate header of an HTTP 401 response. The default is vertx-web for HTTP Basic
     * authentication; with JWT authentication the header is only sent when a realm is set.
     */
    public HttpManagementServerConfigurationProperties withAuthenticationRealm(String authenticationRealm) {
        this.authenticationRealm = authenticationRealm;
        return this;
    }

    /**
     * Properties file with the users, passwords and roles for HTTP Basic authentication, in the format of the Vert.x
     * PropertyFileAuthentication (user.name=password,role), as a file path or classpath resource. Setting it selects
     * HTTP Basic authentication when authenticationEnabled is set.
     */
    public HttpManagementServerConfigurationProperties withBasicPropertiesFile(String basicPropertiesFile) {
        this.basicPropertiesFile = basicPropertiesFile;
        return this;
    }

    /**
     * The type of the keystore with the keys for JWT token validation, such as jks or pkcs12. Setting it selects JWT
     * bearer token authentication when authenticationEnabled is set and basicPropertiesFile is not; jwtKeystorePath and
     * jwtKeystorePassword are then required.
     */
    public HttpManagementServerConfigurationProperties withJwtKeystoreType(String jwtKeystoreType) {
        this.jwtKeystoreType = jwtKeystoreType;
        return this;
    }

    /**
     * The keystore with the keys for JWT token validation, as a file path or classpath resource. Vert.x only uses the
     * keys whose alias is the name of a JWT algorithm, such as RS256 or HS256.
     */
    public HttpManagementServerConfigurationProperties withJwtKeystorePath(String jwtKeystorePath) {
        this.jwtKeystorePath = jwtKeystorePath;
        return this;
    }

    /**
     * The password of the JWT keystore (jwtKeystorePath), also used to read its keys.
     */
    public HttpManagementServerConfigurationProperties withJwtKeystorePassword(String jwtKeystorePassword) {
        this.jwtKeystorePassword = jwtKeystorePassword;
        return this;
    }

    /**
     * Expected JWT issuer (iss claim) for token validation. When set, tokens whose issuer does not match are rejected.
     */
    public HttpManagementServerConfigurationProperties withJwtIssuer(String jwtIssuer) {
        this.jwtIssuer = jwtIssuer;
        return this;
    }

    /**
     * Expected JWT audience (aud claim) for token validation. Multiple values can be separated by comma. When set,
     * tokens whose audience does not contain any of the configured values are rejected.
     */
    public HttpManagementServerConfigurationProperties withJwtAudience(String jwtAudience) {
        this.jwtAudience = jwtAudience;
        return this;
    }

    /**
     * Whether JWT authentication is allowed to run without an expected issuer or audience. By default the management
     * server fails to start when a JWT keystore is configured but neither jwtIssuer nor jwtAudience is set, because the
     * tokens would only be checked for signature and expiry. Enable this to accept that and validate signature and
     * expiry only.
     */
    public HttpManagementServerConfigurationProperties withJwtAllowMissingIssuerAndAudience(
            boolean jwtAllowMissingIssuerAndAudience) {
        this.jwtAllowMissingIssuerAndAudience = jwtAllowMissingIssuerAndAudience;
        return this;
    }

    /**
     * The path endpoint used to expose the info status
     */
    public HttpManagementServerConfigurationProperties withInfoPath(String infoPath) {
        this.infoPath = infoPath;
        return this;
    }

    /**
     * The path endpoint used to expose the health status
     */
    public HttpManagementServerConfigurationProperties withHealthPath(String healthPath) {
        this.healthPath = healthPath;
        return this;
    }

    /**
     * The path endpoint used to expose the jolokia data.
     */
    public HttpManagementServerConfigurationProperties withJolokiaPath(String jolokiaPath) {
        this.jolokiaPath = jolokiaPath;
        return this;
    }

}
