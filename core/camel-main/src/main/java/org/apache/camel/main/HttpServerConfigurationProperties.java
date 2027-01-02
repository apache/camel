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
 * Configuration for embedded HTTP server for standalone Camel applications (not Spring Boot / Quarkus).
 */
@Configurer(extended = true)
public class HttpServerConfigurationProperties implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    @Metadata(description = "Whether embedded HTTP server is enabled. By default, the server is not enabled.")
    private boolean enabled;

    @Metadata(defaultValue = "0.0.0.0",
              description = "The host name or IP address the embedded HTTP server binds to. The default 0.0.0.0 binds to all"
                            + " network interfaces.")
    private String host = "0.0.0.0";

    @Metadata(defaultValue = "8080",
              description = "Port to use for binding embedded HTTP server. Use 0 to dynamic assign a free random port"
                            + " number.")
    private int port = 8080;

    @Metadata(defaultValue = "/",
              description = "The context path under which the embedded HTTP server serves all its endpoints, such as /api."
                            + " The default / is the root path.")
    private String path = "/";

    @Metadata(description = "Whether serving static files is enabled. If enabled then Camel can host html/js and other web"
                            + " files that makes it possible to include small web applications.")
    private boolean staticEnabled;

    @Metadata(description = "Directory on the file system to serve the static content from, when staticEnabled is set. A"
                            + " file that is not in it is looked up on the classpath (at its root, in META-INF/resources, or"
                            + " under this directory name). When not set, files are served from the working directory, else"
                            + " from the classpath.")
    private String staticSourceDir;

    @Metadata(defaultValue = "/",
              description = "The context-path to use for serving static content. By default, the root path is used. And if"
                            + " there is an index.html page then this is automatically loaded.")
    private String staticContextPath = "/";

    @Metadata(label = "advanced", defaultValue = "true",
              description = "Whether to enable file uploads being supported (such as POST multipart/form-data) and stored"
                            + " into a temporary directory.")
    private boolean fileUploadEnabled = true;

    @Metadata(label = "advanced",
              description = "Directory to temporary store file uploads while Camel routes the incoming request. If no"
                            + " directory has been explicit configured, then a temporary directory is created in the"
                            + " java.io.tmpdir directory.")
    private String fileUploadDirectory;

    @Metadata(label = "advanced",
              description = "Maximum size in bytes of a request body the embedded HTTP server accepts; a larger request is"
                            + " rejected with HTTP 413. When not set, the Vert.x default of 10 MB applies; -1 means no limit.")
    private Long maxBodySize;

    @Metadata(label = "advanced", defaultValue = "true",
              description = "Whether the form attributes of a request (application/x-www-form-urlencoded or"
                            + " multipart/form-data) are merged into the request parameters.")
    private boolean mergeFormAttributes = true;

    @Metadata(label = "advanced", defaultValue = "true",
              description = "Whether the uploaded files are deleted from the file upload directory when the response has"
                            + " been sent.")
    private boolean deleteUploadedFilesOnEnd = true;

    @Metadata(label = "advanced", defaultValue = "true",
              description = "Whether the buffer for the request body is pre-allocated, using the Content-Length header of"
                            + " the request to size it.")
    private boolean preallocateBodyBuffer = true;

    @Metadata(label = "security",
              description = "Whether the embedded HTTP server handles CORS (Cross-Origin Resource Sharing): it answers"
                            + " preflight requests and adds the Access-Control-* headers to the responses of requests with an"
                            + " Origin header.")
    private boolean corsEnabled;

    @Metadata(label = "security",
              description = "Comma-separated list of origins (such as https://app.example.com) allowed to call the embedded"
                            + " HTTP server. A request from an origin in the list is answered with Access-Control-Allow-Origin"
                            + " and Access-Control-Allow-Credentials=true. When not set, the origin of every request is"
                            + " allowed (reflected back), without credentials.")
    private String corsOrigins;

    @Metadata(label = "security",
              description = "Comma-separated list of the HTTP methods (such as GET,POST) allowed in a CORS request. When not"
                            + " set, the methods of the Access-Control-Request-Method header of the preflight request are"
                            + " allowed.")
    private String corsMethods;

    @Metadata(label = "security",
              description = "Comma-separated list of the HTTP headers allowed in a CORS request. When not set, the headers"
                            + " of the Access-Control-Request-Headers header of the preflight request are allowed.")
    private String corsHeaders;

    @Metadata(label = "security",
              description = "Comma-separated list of the HTTP response headers a browser may expose to the calling script,"
                            + " sent as the Access-Control-Expose-Headers header.")
    private String corsExposedHeaders;

    @Metadata(label = "security",
              description = "How long (in seconds) a browser may cache the answer of a preflight request, sent as the"
                            + " Access-Control-Max-Age header. When not set, the header is not sent.")
    private Long corsAccessControlMaxAge;

    @Metadata(label = "security",
              description = "Whether the embedded HTTP server keeps a session for each client, identified by a session"
                            + " cookie.")
    private boolean sessionEnabled;

    @Metadata(label = "security", defaultValue = "local", enums = "local,clustered",
              description = "Where the sessions are stored: local (in memory of this application) or clustered (in the"
                            + " cluster of a clustered Vert.x instance, which must be provided in the registry).")
    private String sessionStoreType = "local";

    @Metadata(label = "security", defaultValue = "vertx-web.session", description = "The name of the session cookie.")
    private String sessionCookieName = "vertx-web.session";

    @Metadata(label = "security", defaultValue = "/", description = "The path of the session cookie.")
    private String sessionCookiePath = "/";

    @Metadata(label = "security", defaultValue = "1800000",
              description = "The time in milliseconds after which a session without activity expires.")
    private long sessionTimeout = 1800000;

    @Metadata(label = "security",
              description = "Whether the session cookie has the Secure flag, so browsers only send it over HTTPS.")
    private boolean sessionCookieSecure;

    @Metadata(label = "security", defaultValue = "true",
              description = "Whether the session cookie has the HttpOnly flag, so scripts in the browser cannot read it.")
    private boolean sessionCookieHttpOnly = true;

    @Metadata(label = "security", defaultValue = "strict", enums = "strict,lax,none",
              description = "The SameSite attribute of the session cookie: strict, lax or none.")
    private String sessionCookieSameSite = "strict";

    @Metadata(label = "security", defaultValue = "16", description = "The minimum length of the session id.")
    private int sessionIdMinLength = 16;

    @Metadata(label = "security",
              description = "Whether the embedded HTTP server serves HTTPS with the global SSL configuration (the camel.ssl"
                            + " options). When this option is not set, it is turned on automatically when the global SSL"
                            + " configuration is enabled, unless it is for clients only (such as only a trust store, without a"
                            + " key store).")
    private boolean useGlobalSslContextParameters;

    @Metadata(label = "security",
              description = "Whether the embedded HTTP server authenticates the requests to authenticationPath: with HTTP"
                            + " Basic authentication when basicPropertiesFile is set, else with JWT bearer tokens when"
                            + " jwtKeystoreType is set. When neither is set, the server logs a warning and starts without"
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
                            + " the embedded server fails to start when a JWT keystore is configured but neither jwtIssuer nor"
                            + " jwtAudience is set, because the tokens would only be checked for signature and expiry. Enable"
                            + " this to accept that and validate signature and expiry only.")
    private boolean jwtAllowMissingIssuerAndAudience;

    @Metadata(description = "Whether to expose ai-tool routes as MCP tools, ai-resource routes as MCP resources and"
                            + " ai-prompt routes as MCP prompts. Requires camel-mcp-server on the classpath. Use mcpTransport"
                            + " to choose streamable HTTP (default) or stdio for IDE subprocess integration. By default, the"
                            + " MCP server is not enabled.")
    private boolean mcpEnabled;

    @Metadata(defaultValue = "http", enums = "http,stdio",
              description = "MCP transport selection: http (streamable HTTP on the embedded server, serving tools, resources"
                            + " and prompts) or stdio (JSON-RPC on process stdin/stdout for local agent subprocesses, serving"
                            + " tools and prompts only).")
    private String mcpTransport = "http";

    @Metadata(description = "Comma-separated list of tag patterns selecting ai-tool routes as MCP tools, ai-resource routes"
                            + " as MCP resources and ai-prompt routes as MCP prompts. Matching is case-insensitive and"
                            + " supports exact match, wildcard prefix ( foo* ), and * to match all tags. Only routes"
                            + " registered under a matching tag are exposed; the untagged default pools are never exposed."
                            + " When not set, nothing is exposed.")
    private String mcpTags;

    @Metadata(defaultValue = "20000",
              description = "Per-call MCP tool execution timeout in milliseconds. A call exceeding the timeout returns an"
                            + " error result to the MCP client; the underlying route keeps running until it completes on its"
                            + " own.")
    private long mcpToolTimeout = 20000;

    @Metadata(defaultValue = "20000",
              description = "Per-read MCP resource execution timeout in milliseconds. A read exceeding the timeout returns"
                            + " an error to the MCP client; the underlying route keeps running until it completes on its own.")
    private long mcpResourceTimeout = 20000;

    @Metadata(defaultValue = "20000",
              description = "Per-request MCP prompt execution timeout in milliseconds. A request exceeding the timeout"
                            + " returns an error to the MCP client; the underlying route may continue running until it"
                            + " completes.")
    private long mcpPromptTimeout = 20000;

    @Metadata(defaultValue = "/mcp", description = "HTTP path where the MCP endpoint is served.")
    private String mcpPath = "/mcp";

    @Metadata(defaultValue = "30000",
              description = "Keep-alive ping interval in milliseconds for MCP sessions on the Vert.x streamable transport."
                            + " Dead sessions are evicted after consecutive ping failures. 0 disables keep-alive pings.")
    private long mcpSessionKeepAliveInterval = 30000;

    @Metadata(defaultValue = "300000",
              description = "Idle TTL in milliseconds for MCP sessions on the Vert.x streamable transport. Sessions with no"
                            + " activity for longer than this interval are evicted. 0 disables idle eviction.")
    private long mcpSessionIdleTtl = 300000;

    @Metadata(defaultValue = "dual", enums = "dual,legacy,modern",
              description = "The MCP protocol versions served by the Vert.x streamable transport. dual (default) serves, on"
                            + " the same endpoint, the protocol versions whose clients open with an initialize handshake"
                            + " (2025-11-25 and earlier), with a session, and protocol version 2026-07-28, without a session,"
                            + " choosing for each request from the protocol version it carries. legacy serves only the former,"
                            + " as before Camel 4.24. modern serves only protocol version 2026-07-28 and answers an initialize"
                            + " request with an error that lists the supported versions. Serving protocol version 2026-07-28"
                            + " is a preview: it is built on an API of the MCP Java SDK that may still change.")
    private String mcpProtocolEra = "dual";

    @Metadata(defaultValue = "false",
              description = "Whether the Vert.x streamable transport serves the clients that open with an initialize"
                            + " handshake without a session, as the MCP streamable HTTP transport allows. When true, such a"
                            + " client gets no Mcp-Session-Id: each request is served on its own, so a restart of the"
                            + " application, or a request reaching another instance, does not end its session, and several"
                            + " instances need no session affinity. Such a client then receives no notifications from the"
                            + " server, such as a changed list of tools, and a GET or DELETE on the MCP endpoint is answered"
                            + " with HTTP 405. The session keep-alive and idle TTL options do not apply. Clients of protocol"
                            + " version 2026-07-28 never get a session.")
    private boolean mcpStateless;

    @Metadata(description = "Comma-separated list of origins allowed to call the MCP endpoint on the Vert.x streamable"
                            + " transport. Each entry is an exact origin (scheme, host and port), or ends with a colon and an"
                            + " asterisk to match any port. Scheme and host are compared ignoring case, and a default port (80"
                            + " for http, 443 for https) may be left out. A wildcard for all origins is not supported: an"
                            + " entry that is not of the form scheme://host or scheme://host:port fails the startup. A request"
                            + " without an Origin header is always served; a request with an Origin header that is not allowed"
                            + " is rejected with HTTP 403. When not set, only loopback origins are allowed (localhost,"
                            + " 127.0.0.1 and ::1 on any port).")
    private String mcpAllowedOrigins;

    @Metadata(description = "Comma-separated list of hosts allowed in the Host header of a request to the MCP endpoint on"
                            + " the Vert.x streamable transport, such as mcp.example.com or localhost:*. Each entry is a host,"
                            + " or a host and a port, where the port may be an asterisk to match any port (or none). The host"
                            + " is compared ignoring case. When set, a request whose Host header is missing or not in the list"
                            + " is rejected with HTTP 421 (Misdirected Request), before its body is read and before any"
                            + " session is created; this protects a server on a private address against DNS rebinding. An"
                            + " entry with a scheme, a path or a wildcard for all hosts fails the startup. When not set, the"
                            + " Host header is not checked.")
    private String mcpAllowedHosts;

    @Metadata(label = "security",
              description = "Name of the camel-oauth profile used to authenticate OAuth bearer tokens on the MCP HTTP"
                            + " endpoint.")
    private String mcpOauthProfile;

    @Metadata(label = "security",
              description = "Comma-separated OAuth scopes required to access the MCP HTTP endpoint. Requires"
                            + " camel.server.mcp-oauth-profile to be configured.")
    private String mcpRequiredScopes;

    @Metadata(label = "security",
              description = "Comma-separated OAuth scopes advertised to clients for the MCP HTTP endpoint, in the"
                            + " scopes_supported of the RFC 9728 metadata and the scope of the WWW-Authenticate"
                            + " challenges. Set it when the authorization server expects other scope values in the"
                            + " authorization request than it puts in the access token, such as the resource-qualified"
                            + " scopes of Microsoft Entra ID. Access tokens are still checked against"
                            + " camel.server.mcp-required-scopes. When not set, the required scopes are advertised."
                            + " Requires camel.server.mcp-oauth-profile to be configured.")
    private String mcpAdvertisedScopes;

    @Metadata(label = "security",
              description = "Canonical public HTTPS resource identifier for the MCP endpoint, used by RFC 9728 metadata."
                            + " Requires camel.server.mcp-oauth-profile to be configured. It is never inferred from HTTP"
                            + " request headers.")
    private String mcpResourceUri;

    @Metadata(description = "MCP server name advertised to clients. Defaults to the CamelContext name.")
    private String mcpServerName;

    @Metadata(description = "MCP server display title advertised to clients in serverInfo.title.")
    private String mcpServerTitle;

    @Metadata(description = "MCP server description advertised to clients in serverInfo.description.")
    private String mcpServerDescription;

    @Metadata(description = "MCP server website URL advertised to clients in serverInfo.websiteUrl.")
    private String mcpServerWebsiteUrl;

    @Metadata(description = "Top-level MCP instructions returned to clients on initialize.")
    private String mcpInstructions;

    @Metadata(description = "JSON array of MCP server icons advertised to clients in serverInfo.icons. Each entry must"
                            + " include a src URL and may include mimeType, sizes and theme.")
    private String mcpServerIcons;

    public HttpServerConfigurationProperties(MainConfigurationProperties parent) {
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
     * Whether embedded HTTP server is enabled. By default, the server is not enabled.
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getHost() {
        return host;
    }

    /**
     * The host name or IP address the embedded HTTP server binds to. The default 0.0.0.0 binds to all network
     * interfaces.
     */
    public void setHost(String host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    /**
     * Port to use for binding embedded HTTP server. Use 0 to dynamic assign a free random port number.
     */
    public void setPort(int port) {
        this.port = port;
    }

    public String getPath() {
        return path;
    }

    /**
     * The context path under which the embedded HTTP server serves all its endpoints, such as /api. The default / is
     * the root path.
     */
    public void setPath(String path) {
        this.path = path;
    }

    public Long getMaxBodySize() {
        return maxBodySize;
    }

    /**
     * Maximum size in bytes of a request body the embedded HTTP server accepts; a larger request is rejected with HTTP
     * 413. When not set, the Vert.x default of 10 MB applies; -1 means no limit.
     */
    public void setMaxBodySize(Long maxBodySize) {
        this.maxBodySize = maxBodySize;
    }

    public boolean isMergeFormAttributes() {
        return mergeFormAttributes;
    }

    /**
     * Whether the form attributes of a request (application/x-www-form-urlencoded or multipart/form-data) are merged
     * into the request parameters.
     */
    public void setMergeFormAttributes(boolean mergeFormAttributes) {
        this.mergeFormAttributes = mergeFormAttributes;
    }

    public boolean isDeleteUploadedFilesOnEnd() {
        return deleteUploadedFilesOnEnd;
    }

    /**
     * Whether the uploaded files are deleted from the file upload directory when the response has been sent.
     */
    public void setDeleteUploadedFilesOnEnd(boolean deleteUploadedFilesOnEnd) {
        this.deleteUploadedFilesOnEnd = deleteUploadedFilesOnEnd;
    }

    public boolean isPreallocateBodyBuffer() {
        return preallocateBodyBuffer;
    }

    /**
     * Whether the buffer for the request body is pre-allocated, using the Content-Length header of the request to size
     * it.
     */
    public void setPreallocateBodyBuffer(boolean preallocateBodyBuffer) {
        this.preallocateBodyBuffer = preallocateBodyBuffer;
    }

    public boolean isCorsEnabled() {
        return corsEnabled;
    }

    /**
     * Whether the embedded HTTP server handles CORS (Cross-Origin Resource Sharing): it answers preflight requests and
     * adds the Access-Control-* headers to the responses of requests with an Origin header.
     */
    public void setCorsEnabled(boolean corsEnabled) {
        this.corsEnabled = corsEnabled;
    }

    public String getCorsOrigins() {
        return corsOrigins;
    }

    /**
     * Comma-separated list of origins (such as https://app.example.com) allowed to call the embedded HTTP server. A
     * request from an origin in the list is answered with Access-Control-Allow-Origin and
     * Access-Control-Allow-Credentials=true. When not set, the origin of every request is allowed (reflected back),
     * without credentials.
     */
    public void setCorsOrigins(String corsOrigins) {
        this.corsOrigins = corsOrigins;
    }

    public String getCorsMethods() {
        return corsMethods;
    }

    /**
     * Comma-separated list of the HTTP methods (such as GET,POST) allowed in a CORS request. When not set, the methods
     * of the Access-Control-Request-Method header of the preflight request are allowed.
     */
    public void setCorsMethods(String corsMethods) {
        this.corsMethods = corsMethods;
    }

    public String getCorsHeaders() {
        return corsHeaders;
    }

    /**
     * Comma-separated list of the HTTP headers allowed in a CORS request. When not set, the headers of the
     * Access-Control-Request-Headers header of the preflight request are allowed.
     */
    public void setCorsHeaders(String corsHeaders) {
        this.corsHeaders = corsHeaders;
    }

    public String getCorsExposedHeaders() {
        return corsExposedHeaders;
    }

    /**
     * Comma-separated list of the HTTP response headers a browser may expose to the calling script, sent as the
     * Access-Control-Expose-Headers header.
     */
    public void setCorsExposedHeaders(String corsExposedHeaders) {
        this.corsExposedHeaders = corsExposedHeaders;
    }

    public Long getCorsAccessControlMaxAge() {
        return corsAccessControlMaxAge;
    }

    /**
     * How long (in seconds) a browser may cache the answer of a preflight request, sent as the Access-Control-Max-Age
     * header. When not set, the header is not sent.
     */
    public void setCorsAccessControlMaxAge(Long corsAccessControlMaxAge) {
        this.corsAccessControlMaxAge = corsAccessControlMaxAge;
    }

    public boolean isSessionEnabled() {
        return sessionEnabled;
    }

    /**
     * Whether the embedded HTTP server keeps a session for each client, identified by a session cookie.
     */
    public void setSessionEnabled(boolean sessionEnabled) {
        this.sessionEnabled = sessionEnabled;
    }

    public String getSessionStoreType() {
        return sessionStoreType;
    }

    /**
     * Where the sessions are stored: local (in memory of this application) or clustered (in the cluster of a clustered
     * Vert.x instance, which must be provided in the registry).
     */
    public void setSessionStoreType(String sessionStoreType) {
        this.sessionStoreType = sessionStoreType;
    }

    public String getSessionCookieName() {
        return sessionCookieName;
    }

    /**
     * The name of the session cookie.
     */
    public void setSessionCookieName(String sessionCookieName) {
        this.sessionCookieName = sessionCookieName;
    }

    public String getSessionCookiePath() {
        return sessionCookiePath;
    }

    /**
     * The path of the session cookie.
     */
    public void setSessionCookiePath(String sessionCookiePath) {
        this.sessionCookiePath = sessionCookiePath;
    }

    public long getSessionTimeout() {
        return sessionTimeout;
    }

    /**
     * The time in milliseconds after which a session without activity expires.
     */
    public void setSessionTimeout(long sessionTimeout) {
        this.sessionTimeout = sessionTimeout;
    }

    public boolean isSessionCookieSecure() {
        return sessionCookieSecure;
    }

    /**
     * Whether the session cookie has the Secure flag, so browsers only send it over HTTPS.
     */
    public void setSessionCookieSecure(boolean sessionCookieSecure) {
        this.sessionCookieSecure = sessionCookieSecure;
    }

    public boolean isSessionCookieHttpOnly() {
        return sessionCookieHttpOnly;
    }

    /**
     * Whether the session cookie has the HttpOnly flag, so scripts in the browser cannot read it.
     */
    public void setSessionCookieHttpOnly(boolean sessionCookieHttpOnly) {
        this.sessionCookieHttpOnly = sessionCookieHttpOnly;
    }

    public String getSessionCookieSameSite() {
        return sessionCookieSameSite;
    }

    /**
     * The SameSite attribute of the session cookie: strict, lax or none.
     */
    public void setSessionCookieSameSite(String sessionCookieSameSite) {
        this.sessionCookieSameSite = sessionCookieSameSite;
    }

    public int getSessionIdMinLength() {
        return sessionIdMinLength;
    }

    /**
     * The minimum length of the session id.
     */
    public void setSessionIdMinLength(int sessionIdMinLength) {
        this.sessionIdMinLength = sessionIdMinLength;
    }

    public boolean isUseGlobalSslContextParameters() {
        return useGlobalSslContextParameters;
    }

    /**
     * Whether the embedded HTTP server serves HTTPS with the global SSL configuration (the camel.ssl options). When
     * this option is not set, it is turned on automatically when the global SSL configuration is enabled, unless it is
     * for clients only (such as only a trust store, without a key store).
     */
    public void setUseGlobalSslContextParameters(boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
    }

    public boolean isFileUploadEnabled() {
        return fileUploadEnabled;
    }

    /**
     * Whether to enable file uploads being supported (such as POST multipart/form-data) and stored into a temporary
     * directory.
     */
    public void setFileUploadEnabled(boolean fileUploadEnabled) {
        this.fileUploadEnabled = fileUploadEnabled;
    }

    public String getFileUploadDirectory() {
        return fileUploadDirectory;
    }

    /**
     * Directory to temporary store file uploads while Camel routes the incoming request. If no directory has been
     * explicit configured, then a temporary directory is created in the java.io.tmpdir directory.
     */
    public void setFileUploadDirectory(String fileUploadDirectory) {
        this.fileUploadDirectory = fileUploadDirectory;
    }

    public boolean isStaticEnabled() {
        return staticEnabled;
    }

    /**
     * Whether serving static files is enabled. If enabled then Camel can host html/js and other web files that makes it
     * possible to include small web applications.
     */
    public void setStaticEnabled(boolean staticEnabled) {
        this.staticEnabled = staticEnabled;
    }

    public String getStaticSourceDir() {
        return staticSourceDir;
    }

    /**
     * Directory on the file system to serve the static content from, when staticEnabled is set. A file that is not in
     * it is looked up on the classpath (at its root, in META-INF/resources, or under this directory name). When not
     * set, files are served from the working directory, else from the classpath.
     */
    public void setStaticSourceDir(String staticSourceDir) {
        this.staticSourceDir = staticSourceDir;
    }

    public String getStaticContextPath() {
        return staticContextPath;
    }

    /**
     * The context-path to use for serving static content. By default, the root path is used. And if there is an
     * index.html page then this is automatically loaded.
     */
    public void setStaticContextPath(String staticContextPath) {
        this.staticContextPath = staticContextPath;
    }

    public boolean isAuthenticationEnabled() {
        return authenticationEnabled;
    }

    /**
     * Whether the embedded HTTP server authenticates the requests to authenticationPath: with HTTP Basic authentication
     * when basicPropertiesFile is set, else with JWT bearer tokens when jwtKeystoreType is set. When neither is set,
     * the server logs a warning and starts without authentication, or fails to start in the prod profile.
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
     * Whether JWT authentication is allowed to run without an expected issuer or audience. By default the embedded
     * server fails to start when a JWT keystore is configured but neither jwtIssuer nor jwtAudience is set, because the
     * tokens would only be checked for signature and expiry. Enable this to accept that and validate signature and
     * expiry only.
     */
    public void setJwtAllowMissingIssuerAndAudience(boolean jwtAllowMissingIssuerAndAudience) {
        this.jwtAllowMissingIssuerAndAudience = jwtAllowMissingIssuerAndAudience;
    }

    public boolean isMcpEnabled() {
        return mcpEnabled;
    }

    /**
     * Whether to expose ai-tool routes as MCP tools, ai-resource routes as MCP resources and ai-prompt routes as MCP
     * prompts. Requires camel-mcp-server on the classpath. Use mcpTransport to choose streamable HTTP (default) or
     * stdio for IDE subprocess integration. By default, the MCP server is not enabled.
     */
    public void setMcpEnabled(boolean mcpEnabled) {
        this.mcpEnabled = mcpEnabled;
    }

    public String getMcpTransport() {
        return mcpTransport;
    }

    /**
     * MCP transport selection: http (streamable HTTP on the embedded server, serving tools, resources and prompts) or
     * stdio (JSON-RPC on process stdin/stdout for local agent subprocesses, serving tools and prompts only).
     */
    public void setMcpTransport(String mcpTransport) {
        this.mcpTransport = mcpTransport;
    }

    public String getMcpTags() {
        return mcpTags;
    }

    /**
     * Comma-separated list of tag patterns selecting ai-tool routes as MCP tools, ai-resource routes as MCP resources
     * and ai-prompt routes as MCP prompts. Matching is case-insensitive and supports exact match, wildcard prefix (
     * foo* ), and * to match all tags. Only routes registered under a matching tag are exposed; the untagged default
     * pools are never exposed. When not set, nothing is exposed.
     */
    public void setMcpTags(String mcpTags) {
        this.mcpTags = mcpTags;
    }

    public long getMcpToolTimeout() {
        return mcpToolTimeout;
    }

    /**
     * Per-call MCP tool execution timeout in milliseconds. A call exceeding the timeout returns an error result to the
     * MCP client; the underlying route keeps running until it completes on its own.
     */
    public void setMcpToolTimeout(long mcpToolTimeout) {
        this.mcpToolTimeout = mcpToolTimeout;
    }

    public long getMcpResourceTimeout() {
        return mcpResourceTimeout;
    }

    /**
     * Per-read MCP resource execution timeout in milliseconds. A read exceeding the timeout returns an error to the MCP
     * client; the underlying route keeps running until it completes on its own.
     */
    public void setMcpResourceTimeout(long mcpResourceTimeout) {
        this.mcpResourceTimeout = mcpResourceTimeout;
    }

    public long getMcpPromptTimeout() {
        return mcpPromptTimeout;
    }

    /**
     * Per-request MCP prompt execution timeout in milliseconds. A request exceeding the timeout returns an error to the
     * MCP client; the underlying route may continue running until it completes.
     */
    public void setMcpPromptTimeout(long mcpPromptTimeout) {
        this.mcpPromptTimeout = mcpPromptTimeout;
    }

    public String getMcpPath() {
        return mcpPath;
    }

    /**
     * HTTP path where the MCP endpoint is served.
     */
    public void setMcpPath(String mcpPath) {
        this.mcpPath = mcpPath;
    }

    public String getMcpServerName() {
        return mcpServerName;
    }

    /**
     * MCP server name advertised to clients. Defaults to the CamelContext name.
     */
    public void setMcpServerName(String mcpServerName) {
        this.mcpServerName = mcpServerName;
    }

    public String getMcpServerTitle() {
        return mcpServerTitle;
    }

    /**
     * MCP server display title advertised to clients in serverInfo.title.
     */
    public void setMcpServerTitle(String mcpServerTitle) {
        this.mcpServerTitle = mcpServerTitle;
    }

    public String getMcpServerDescription() {
        return mcpServerDescription;
    }

    /**
     * MCP server description advertised to clients in serverInfo.description.
     */
    public void setMcpServerDescription(String mcpServerDescription) {
        this.mcpServerDescription = mcpServerDescription;
    }

    public String getMcpServerWebsiteUrl() {
        return mcpServerWebsiteUrl;
    }

    /**
     * MCP server website URL advertised to clients in serverInfo.websiteUrl.
     */
    public void setMcpServerWebsiteUrl(String mcpServerWebsiteUrl) {
        this.mcpServerWebsiteUrl = mcpServerWebsiteUrl;
    }

    public String getMcpInstructions() {
        return mcpInstructions;
    }

    /**
     * Top-level MCP instructions returned to clients on initialize.
     */
    public void setMcpInstructions(String mcpInstructions) {
        this.mcpInstructions = mcpInstructions;
    }

    public String getMcpServerIcons() {
        return mcpServerIcons;
    }

    /**
     * JSON array of MCP server icons advertised to clients in serverInfo.icons. Each entry must include a src URL and
     * may include mimeType, sizes and theme.
     */
    public void setMcpServerIcons(String mcpServerIcons) {
        this.mcpServerIcons = mcpServerIcons;
    }

    public long getMcpSessionKeepAliveInterval() {
        return mcpSessionKeepAliveInterval;
    }

    /**
     * Keep-alive ping interval in milliseconds for MCP sessions on the Vert.x streamable transport. Dead sessions are
     * evicted after consecutive ping failures. 0 disables keep-alive pings.
     */
    public void setMcpSessionKeepAliveInterval(long mcpSessionKeepAliveInterval) {
        this.mcpSessionKeepAliveInterval = mcpSessionKeepAliveInterval;
    }

    public long getMcpSessionIdleTtl() {
        return mcpSessionIdleTtl;
    }

    /**
     * Idle TTL in milliseconds for MCP sessions on the Vert.x streamable transport. Sessions with no activity for
     * longer than this interval are evicted. 0 disables idle eviction.
     */
    public void setMcpSessionIdleTtl(long mcpSessionIdleTtl) {
        this.mcpSessionIdleTtl = mcpSessionIdleTtl;
    }

    public String getMcpProtocolEra() {
        return mcpProtocolEra;
    }

    /**
     * The MCP protocol versions served by the Vert.x streamable transport. dual (default) serves, on the same endpoint,
     * the protocol versions whose clients open with an initialize handshake (2025-11-25 and earlier), with a session,
     * and protocol version 2026-07-28, without a session, choosing for each request from the protocol version it
     * carries. legacy serves only the former, as before Camel 4.24. modern serves only protocol version 2026-07-28 and
     * answers an initialize request with an error that lists the supported versions. Serving protocol version
     * 2026-07-28 is a preview: it is built on an API of the MCP Java SDK that may still change.
     */
    public void setMcpProtocolEra(String mcpProtocolEra) {
        this.mcpProtocolEra = mcpProtocolEra;
    }

    public boolean isMcpStateless() {
        return mcpStateless;
    }

    /**
     * Whether the Vert.x streamable transport serves the clients that open with an initialize handshake without a
     * session, as the MCP streamable HTTP transport allows. When true, such a client gets no Mcp-Session-Id: each
     * request is served on its own, so a restart of the application, or a request reaching another instance, does not
     * end its session, and several instances need no session affinity. Such a client then receives no notifications
     * from the server, such as a changed list of tools, and a GET or DELETE on the MCP endpoint is answered with HTTP
     * 405. The session keep-alive and idle TTL options do not apply. Clients of protocol version 2026-07-28 never get a
     * session.
     */
    public void setMcpStateless(boolean mcpStateless) {
        this.mcpStateless = mcpStateless;
    }

    public String getMcpAllowedOrigins() {
        return mcpAllowedOrigins;
    }

    /**
     * Comma-separated list of origins allowed to call the MCP endpoint on the Vert.x streamable transport. Each entry
     * is an exact origin (scheme, host and port), or ends with a colon and an asterisk to match any port. Scheme and
     * host are compared ignoring case, and a default port (80 for http, 443 for https) may be left out. A wildcard for
     * all origins is not supported: an entry that is not of the form scheme://host or scheme://host:port fails the
     * startup. A request without an Origin header is always served; a request with an Origin header that is not allowed
     * is rejected with HTTP 403. When not set, only loopback origins are allowed (localhost, 127.0.0.1 and ::1 on any
     * port).
     */
    public void setMcpAllowedOrigins(String mcpAllowedOrigins) {
        this.mcpAllowedOrigins = mcpAllowedOrigins;
    }

    public String getMcpAllowedHosts() {
        return mcpAllowedHosts;
    }

    /**
     * Comma-separated list of hosts allowed in the Host header of a request to the MCP endpoint on the Vert.x
     * streamable transport, such as mcp.example.com or localhost:*. Each entry is a host, or a host and a port, where
     * the port may be an asterisk to match any port (or none). The host is compared ignoring case. When set, a request
     * whose Host header is missing or not in the list is rejected with HTTP 421 (Misdirected Request), before its body
     * is read and before any session is created; this protects a server on a private address against DNS rebinding. An
     * entry with a scheme, a path or a wildcard for all hosts fails the startup. When not set, the Host header is not
     * checked.
     */
    public void setMcpAllowedHosts(String mcpAllowedHosts) {
        this.mcpAllowedHosts = mcpAllowedHosts;
    }

    public String getMcpOauthProfile() {
        return mcpOauthProfile;
    }

    /**
     * Name of the camel-oauth profile used to authenticate OAuth bearer tokens on the MCP HTTP endpoint.
     */
    public void setMcpOauthProfile(String mcpOauthProfile) {
        this.mcpOauthProfile = mcpOauthProfile;
    }

    public String getMcpRequiredScopes() {
        return mcpRequiredScopes;
    }

    /**
     * Comma-separated OAuth scopes required to access the MCP HTTP endpoint. Requires camel.server.mcp-oauth-profile to
     * be configured.
     */
    public void setMcpRequiredScopes(String mcpRequiredScopes) {
        this.mcpRequiredScopes = mcpRequiredScopes;
    }

    public String getMcpAdvertisedScopes() {
        return mcpAdvertisedScopes;
    }

    /**
     * Comma-separated OAuth scopes advertised to clients for the MCP HTTP endpoint, in the scopes_supported of the RFC
     * 9728 metadata and the scope of the WWW-Authenticate challenges. Set it when the authorization server expects
     * other scope values in the authorization request than it puts in the access token, such as the resource-qualified
     * scopes of Microsoft Entra ID. Access tokens are still checked against camel.server.mcp-required-scopes. When not
     * set, the required scopes are advertised. Requires camel.server.mcp-oauth-profile to be configured.
     */
    public void setMcpAdvertisedScopes(String mcpAdvertisedScopes) {
        this.mcpAdvertisedScopes = mcpAdvertisedScopes;
    }

    public String getMcpResourceUri() {
        return mcpResourceUri;
    }

    /**
     * Canonical public HTTPS resource identifier for the MCP endpoint, used by RFC 9728 metadata. Requires
     * camel.server.mcp-oauth-profile to be configured. It is never inferred from HTTP request headers.
     */
    public void setMcpResourceUri(String mcpResourceUri) {
        this.mcpResourceUri = mcpResourceUri;
    }

    /**
     * Whether embedded HTTP server is enabled. By default, the server is not enabled.
     */
    public HttpServerConfigurationProperties withEnabled(boolean enabled) {
        this.enabled = enabled;
        return this;
    }

    /**
     * The host name or IP address the embedded HTTP server binds to. The default 0.0.0.0 binds to all network
     * interfaces.
     */
    public HttpServerConfigurationProperties withHost(String host) {
        this.host = host;
        return this;
    }

    /**
     * Port to use for binding embedded HTTP server. Use 0 to dynamic assign a free random port number.
     */
    public HttpServerConfigurationProperties withPort(int port) {
        this.port = port;
        return this;
    }

    /**
     * The context path under which the embedded HTTP server serves all its endpoints, such as /api. The default / is
     * the root path.
     */
    public HttpServerConfigurationProperties withPath(String path) {
        this.path = path;
        return this;
    }

    /**
     * Maximum size in bytes of a request body the embedded HTTP server accepts; a larger request is rejected with HTTP
     * 413. When not set, the Vert.x default of 10 MB applies; -1 means no limit.
     */
    public HttpServerConfigurationProperties withMaxBodySize(long maxBodySize) {
        this.maxBodySize = maxBodySize;
        return this;
    }

    /**
     * Whether the form attributes of a request (application/x-www-form-urlencoded or multipart/form-data) are merged
     * into the request parameters.
     */
    public HttpServerConfigurationProperties withMergeFormAttributes(boolean mergeFormAttributes) {
        this.mergeFormAttributes = mergeFormAttributes;
        return this;
    }

    /**
     * Whether the uploaded files are deleted from the file upload directory when the response has been sent.
     */
    public HttpServerConfigurationProperties withDeleteUploadedFilesOnEnd(boolean deleteUploadedFilesOnEnd) {
        this.deleteUploadedFilesOnEnd = deleteUploadedFilesOnEnd;
        return this;
    }

    /**
     * Whether the buffer for the request body is pre-allocated, using the Content-Length header of the request to size
     * it.
     */
    public HttpServerConfigurationProperties withPreallocateBodyBuffer(boolean preallocateBodyBuffer) {
        this.preallocateBodyBuffer = preallocateBodyBuffer;
        return this;
    }

    /**
     * Whether the embedded HTTP server handles CORS (Cross-Origin Resource Sharing): it answers preflight requests and
     * adds the Access-Control-* headers to the responses of requests with an Origin header.
     */
    public HttpServerConfigurationProperties withCorsEnabled(boolean corsEnabled) {
        this.corsEnabled = corsEnabled;
        return this;
    }

    /**
     * Comma-separated list of origins (such as https://app.example.com) allowed to call the embedded HTTP server. A
     * request from an origin in the list is answered with Access-Control-Allow-Origin and
     * Access-Control-Allow-Credentials=true. When not set, the origin of every request is allowed (reflected back),
     * without credentials.
     */
    public HttpServerConfigurationProperties withCorsOrigins(String corsOrigins) {
        this.corsOrigins = corsOrigins;
        return this;
    }

    /**
     * Comma-separated list of the HTTP methods (such as GET,POST) allowed in a CORS request. When not set, the methods
     * of the Access-Control-Request-Method header of the preflight request are allowed.
     */
    public HttpServerConfigurationProperties withCorsMethods(String corsMethods) {
        this.corsMethods = corsMethods;
        return this;
    }

    /**
     * Comma-separated list of the HTTP headers allowed in a CORS request. When not set, the headers of the
     * Access-Control-Request-Headers header of the preflight request are allowed.
     */
    public HttpServerConfigurationProperties withCorsHeaders(String corsHeaders) {
        this.corsHeaders = corsHeaders;
        return this;
    }

    /**
     * Comma-separated list of the HTTP response headers a browser may expose to the calling script, sent as the
     * Access-Control-Expose-Headers header.
     */
    public HttpServerConfigurationProperties withCorsExposedHeaders(String corsExposedHeaders) {
        this.corsExposedHeaders = corsExposedHeaders;
        return this;
    }

    /**
     * How long (in seconds) a browser may cache the answer of a preflight request.
     */
    public HttpServerConfigurationProperties withCorsAccessControlMaxAge(long corsAccessControlMaxAge) {
        this.corsAccessControlMaxAge = corsAccessControlMaxAge;
        return this;
    }

    /**
     * Whether the embedded HTTP server keeps a session for each client, identified by a session cookie.
     */
    public HttpServerConfigurationProperties withSessionEnabled(boolean sessionEnabled) {
        this.sessionEnabled = sessionEnabled;
        return this;
    }

    /**
     * Where the sessions are stored: local (in memory of this application) or clustered (in the cluster of a clustered
     * Vert.x instance, which must be provided in the registry).
     */
    public HttpServerConfigurationProperties withSessionStoreType(String sessionStoreType) {
        this.sessionStoreType = sessionStoreType;
        return this;
    }

    /**
     * The name of the session cookie.
     */
    public HttpServerConfigurationProperties withSessionCookieName(String sessionCookieName) {
        this.sessionCookieName = sessionCookieName;
        return this;
    }

    /**
     * The path of the session cookie.
     */
    public HttpServerConfigurationProperties withSessionCookiePath(String sessionCookiePath) {
        this.sessionCookiePath = sessionCookiePath;
        return this;
    }

    /**
     * The time in milliseconds after which a session without activity expires.
     */
    public HttpServerConfigurationProperties withSessionTimeout(long sessionTimeout) {
        this.sessionTimeout = sessionTimeout;
        return this;
    }

    /**
     * Whether the session cookie has the Secure flag, so browsers only send it over HTTPS.
     */
    public HttpServerConfigurationProperties withSessionCookieSecure(boolean sessionCookieSecure) {
        this.sessionCookieSecure = sessionCookieSecure;
        return this;
    }

    /**
     * Whether the session cookie has the HttpOnly flag, so scripts in the browser cannot read it.
     */
    public HttpServerConfigurationProperties withSessionCookieHttpOnly(boolean sessionCookieHttpOnly) {
        this.sessionCookieHttpOnly = sessionCookieHttpOnly;
        return this;
    }

    /**
     * The SameSite attribute of the session cookie: strict, lax or none.
     */
    public HttpServerConfigurationProperties withSessionCookieSameSite(String sessionCookieSameSite) {
        this.sessionCookieSameSite = sessionCookieSameSite;
        return this;
    }

    /**
     * The minimum length of the session id.
     */
    public HttpServerConfigurationProperties withSessionIdMinLength(int sessionIdMinLength) {
        this.sessionIdMinLength = sessionIdMinLength;
        return this;
    }

    /**
     * Whether the embedded HTTP server serves HTTPS with the global SSL configuration (the camel.ssl options). When
     * this option is not set, it is turned on automatically when the global SSL configuration is enabled, unless it is
     * for clients only (such as only a trust store, without a key store).
     */
    public HttpServerConfigurationProperties withUseGlobalSslContextParameters(boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
        return this;
    }

    /**
     * Whether to enable file uploads being supported (such as POST multipart/form-data) and stored into a temporary
     * directory.
     */
    public HttpServerConfigurationProperties withFileUploadEnabled(boolean fileUploadEnabled) {
        this.fileUploadEnabled = fileUploadEnabled;
        return this;
    }

    /**
     * Directory to temporary store file uploads while Camel routes the incoming request. If no directory has been
     * explicit configured, then a temporary directory is created in the java.io.tmpdir directory.
     */
    public HttpServerConfigurationProperties withFileUploadDirectory(String fileUploadDirectory) {
        this.fileUploadDirectory = fileUploadDirectory;
        return this;
    }

    /**
     * Whether serving static files is enabled. If enabled then Camel can host html/js and other web files that makes it
     * possible to include small web applications.
     */
    public HttpServerConfigurationProperties withStaticEnabled(boolean staticEnabled) {
        this.staticEnabled = staticEnabled;
        return this;
    }

    /**
     * Directory on the file system to serve the static content from, when staticEnabled is set. A file that is not in
     * it is looked up on the classpath (at its root, in META-INF/resources, or under this directory name). When not
     * set, files are served from the working directory, else from the classpath.
     */
    public HttpServerConfigurationProperties withStaticSourceDir(String staticSourceDir) {
        this.staticSourceDir = staticSourceDir;
        return this;
    }

    /**
     * The context-path to use for serving static content. By default, the root path is used. And if there is an
     * index.html page then this is automatically loaded.
     */
    public HttpServerConfigurationProperties withStaticContextPath(String staticContextPath) {
        this.staticContextPath = staticContextPath;
        return this;
    }

    /**
     * Whether the embedded HTTP server authenticates the requests to authenticationPath: with HTTP Basic authentication
     * when basicPropertiesFile is set, else with JWT bearer tokens when jwtKeystoreType is set. When neither is set,
     * the server logs a warning and starts without authentication, or fails to start in the prod profile.
     */
    public HttpServerConfigurationProperties withAuthenticationEnabled(boolean authenticationEnabled) {
        this.authenticationEnabled = authenticationEnabled;
        return this;
    }

    /**
     * The path that requires authentication when authenticationEnabled is set, relative to the context path (path),
     * such as /api/*. A path ending with * also matches all the paths below it. When not set, /* is used, so every
     * request requires authentication.
     */
    public HttpServerConfigurationProperties withAuthenticationPath(String authenticationPath) {
        this.authenticationPath = authenticationPath;
        return this;
    }

    /**
     * The realm sent in the WWW-Authenticate header of an HTTP 401 response. The default is vertx-web for HTTP Basic
     * authentication; with JWT authentication the header is only sent when a realm is set.
     */
    public HttpServerConfigurationProperties withAuthenticationRealm(String authenticationRealm) {
        this.authenticationRealm = authenticationRealm;
        return this;
    }

    /**
     * Properties file with the users, passwords and roles for HTTP Basic authentication, in the format of the Vert.x
     * PropertyFileAuthentication (user.name=password,role), as a file path or classpath resource. Setting it selects
     * HTTP Basic authentication when authenticationEnabled is set.
     */
    public HttpServerConfigurationProperties withBasicPropertiesFile(String basicPropertiesFile) {
        this.basicPropertiesFile = basicPropertiesFile;
        return this;
    }

    /**
     * The type of the keystore with the keys for JWT token validation, such as jks or pkcs12. Setting it selects JWT
     * bearer token authentication when authenticationEnabled is set and basicPropertiesFile is not; jwtKeystorePath and
     * jwtKeystorePassword are then required.
     */
    public HttpServerConfigurationProperties withJwtKeystoreType(String jwtKeystoreType) {
        this.jwtKeystoreType = jwtKeystoreType;
        return this;
    }

    /**
     * The keystore with the keys for JWT token validation, as a file path or classpath resource. Vert.x only uses the
     * keys whose alias is the name of a JWT algorithm, such as RS256 or HS256.
     */
    public HttpServerConfigurationProperties withJwtKeystorePath(String jwtKeystorePath) {
        this.jwtKeystorePath = jwtKeystorePath;
        return this;
    }

    /**
     * The password of the JWT keystore (jwtKeystorePath), also used to read its keys.
     */
    public HttpServerConfigurationProperties withJwtKeystorePassword(String jwtKeystorePassword) {
        this.jwtKeystorePassword = jwtKeystorePassword;
        return this;
    }

    /**
     * Expected JWT issuer (iss claim) for token validation. When set, tokens whose issuer does not match are rejected.
     */
    public HttpServerConfigurationProperties withJwtIssuer(String jwtIssuer) {
        this.jwtIssuer = jwtIssuer;
        return this;
    }

    /**
     * Expected JWT audience (aud claim) for token validation. Multiple values can be separated by comma. When set,
     * tokens whose audience does not contain any of the configured values are rejected.
     */
    public HttpServerConfigurationProperties withJwtAudience(String jwtAudience) {
        this.jwtAudience = jwtAudience;
        return this;
    }

    /**
     * Whether JWT authentication is allowed to run without an expected issuer or audience. By default the embedded
     * server fails to start when a JWT keystore is configured but neither jwtIssuer nor jwtAudience is set, because the
     * tokens would only be checked for signature and expiry. Enable this to accept that and validate signature and
     * expiry only.
     */
    public HttpServerConfigurationProperties withJwtAllowMissingIssuerAndAudience(
            boolean jwtAllowMissingIssuerAndAudience) {
        this.jwtAllowMissingIssuerAndAudience = jwtAllowMissingIssuerAndAudience;
        return this;
    }

    /**
     * Whether to expose ai-tool routes as MCP tools, ai-resource routes as MCP resources and ai-prompt routes as MCP
     * prompts. Requires camel-mcp-server on the classpath. Use mcpTransport to choose streamable HTTP (default) or
     * stdio for IDE subprocess integration. By default, the MCP server is not enabled.
     */
    public HttpServerConfigurationProperties withMcpEnabled(boolean mcpEnabled) {
        this.mcpEnabled = mcpEnabled;
        return this;
    }

    /**
     * MCP transport selection: http (streamable HTTP on the embedded server, serving tools, resources and prompts) or
     * stdio (JSON-RPC on process stdin/stdout for local agent subprocesses, serving tools and prompts only).
     */
    public HttpServerConfigurationProperties withMcpTransport(String mcpTransport) {
        this.mcpTransport = mcpTransport;
        return this;
    }

    /**
     * Comma-separated list of tag patterns selecting ai-tool routes as MCP tools, ai-resource routes as MCP resources
     * and ai-prompt routes as MCP prompts. Matching is case-insensitive and supports exact match, wildcard prefix (
     * foo* ), and * to match all tags. Only routes registered under a matching tag are exposed; the untagged default
     * pools are never exposed. When not set, nothing is exposed.
     */
    public HttpServerConfigurationProperties withMcpTags(String mcpTags) {
        this.mcpTags = mcpTags;
        return this;
    }

    /**
     * Per-call MCP tool execution timeout in milliseconds. A call exceeding the timeout returns an error result to the
     * MCP client; the underlying route keeps running until it completes on its own.
     */
    public HttpServerConfigurationProperties withMcpToolTimeout(long mcpToolTimeout) {
        this.mcpToolTimeout = mcpToolTimeout;
        return this;
    }

    /**
     * Per-read MCP resource execution timeout in milliseconds. A read exceeding the timeout returns an error to the MCP
     * client; the underlying route keeps running until it completes on its own.
     */
    public HttpServerConfigurationProperties withMcpResourceTimeout(long mcpResourceTimeout) {
        this.mcpResourceTimeout = mcpResourceTimeout;
        return this;
    }

    /**
     * Per-request MCP prompt execution timeout in milliseconds. A request exceeding the timeout returns an error to the
     * MCP client; the underlying route may continue running until it completes.
     */
    public HttpServerConfigurationProperties withMcpPromptTimeout(long mcpPromptTimeout) {
        this.mcpPromptTimeout = mcpPromptTimeout;
        return this;
    }

    /**
     * HTTP path where the MCP endpoint is served.
     */
    public HttpServerConfigurationProperties withMcpPath(String mcpPath) {
        this.mcpPath = mcpPath;
        return this;
    }

    /**
     * MCP server name advertised to clients. Defaults to the CamelContext name.
     */
    public HttpServerConfigurationProperties withMcpServerName(String mcpServerName) {
        this.mcpServerName = mcpServerName;
        return this;
    }

    /**
     * MCP server display title advertised to clients in serverInfo.title.
     */
    public HttpServerConfigurationProperties withMcpServerTitle(String mcpServerTitle) {
        this.mcpServerTitle = mcpServerTitle;
        return this;
    }

    /**
     * MCP server description advertised to clients in serverInfo.description.
     */
    public HttpServerConfigurationProperties withMcpServerDescription(String mcpServerDescription) {
        this.mcpServerDescription = mcpServerDescription;
        return this;
    }

    /**
     * MCP server website URL advertised to clients in serverInfo.websiteUrl.
     */
    public HttpServerConfigurationProperties withMcpServerWebsiteUrl(String mcpServerWebsiteUrl) {
        this.mcpServerWebsiteUrl = mcpServerWebsiteUrl;
        return this;
    }

    /**
     * Top-level MCP instructions returned to clients on initialize.
     */
    public HttpServerConfigurationProperties withMcpInstructions(String mcpInstructions) {
        this.mcpInstructions = mcpInstructions;
        return this;
    }

    /**
     * JSON array of MCP server icons advertised to clients in serverInfo.icons. Each entry must include a src URL and
     * may include mimeType, sizes and theme.
     */
    public HttpServerConfigurationProperties withMcpServerIcons(String mcpServerIcons) {
        this.mcpServerIcons = mcpServerIcons;
        return this;
    }

    /**
     * Keep-alive ping interval in milliseconds for MCP sessions on the Vert.x streamable transport. Dead sessions are
     * evicted after consecutive ping failures. 0 disables keep-alive pings.
     */
    public HttpServerConfigurationProperties withMcpSessionKeepAliveInterval(long mcpSessionKeepAliveInterval) {
        this.mcpSessionKeepAliveInterval = mcpSessionKeepAliveInterval;
        return this;
    }

    /**
     * Idle TTL in milliseconds for MCP sessions on the Vert.x streamable transport. Sessions with no activity for
     * longer than this interval are evicted. 0 disables idle eviction.
     */
    public HttpServerConfigurationProperties withMcpSessionIdleTtl(long mcpSessionIdleTtl) {
        this.mcpSessionIdleTtl = mcpSessionIdleTtl;
        return this;
    }

    /**
     * The MCP protocol versions served by the Vert.x streamable transport. dual (default) serves, on the same endpoint,
     * the protocol versions whose clients open with an initialize handshake (2025-11-25 and earlier), with a session,
     * and protocol version 2026-07-28, without a session, choosing for each request from the protocol version it
     * carries. legacy serves only the former, as before Camel 4.24. modern serves only protocol version 2026-07-28 and
     * answers an initialize request with an error that lists the supported versions. Serving protocol version
     * 2026-07-28 is a preview: it is built on an API of the MCP Java SDK that may still change.
     */
    public HttpServerConfigurationProperties withMcpProtocolEra(String mcpProtocolEra) {
        this.mcpProtocolEra = mcpProtocolEra;
        return this;
    }

    /**
     * Whether the Vert.x streamable transport serves the clients that open with an initialize handshake without a
     * session, as the MCP streamable HTTP transport allows. When true, such a client gets no Mcp-Session-Id: each
     * request is served on its own, so a restart of the application, or a request reaching another instance, does not
     * end its session, and several instances need no session affinity. Such a client then receives no notifications
     * from the server, such as a changed list of tools, and a GET or DELETE on the MCP endpoint is answered with HTTP
     * 405. The session keep-alive and idle TTL options do not apply. Clients of protocol version 2026-07-28 never get a
     * session.
     */
    public HttpServerConfigurationProperties withMcpStateless(boolean mcpStateless) {
        this.mcpStateless = mcpStateless;
        return this;
    }

    /**
     * Comma-separated list of origins allowed to call the MCP endpoint on the Vert.x streamable transport. Each entry
     * is an exact origin (scheme, host and port), or ends with a colon and an asterisk to match any port. Scheme and
     * host are compared ignoring case, and a default port (80 for http, 443 for https) may be left out. A wildcard for
     * all origins is not supported: an entry that is not of the form scheme://host or scheme://host:port fails the
     * startup. A request without an Origin header is always served; a request with an Origin header that is not allowed
     * is rejected with HTTP 403. When not set, only loopback origins are allowed (localhost, 127.0.0.1 and ::1 on any
     * port).
     */
    public HttpServerConfigurationProperties withMcpAllowedOrigins(String mcpAllowedOrigins) {
        this.mcpAllowedOrigins = mcpAllowedOrigins;
        return this;
    }

    /**
     * Comma-separated list of hosts allowed in the Host header of a request to the MCP endpoint on the Vert.x
     * streamable transport, such as mcp.example.com or localhost:*. Each entry is a host, or a host and a port, where
     * the port may be an asterisk to match any port (or none). The host is compared ignoring case. When set, a request
     * whose Host header is missing or not in the list is rejected with HTTP 421 (Misdirected Request), before its body
     * is read and before any session is created; this protects a server on a private address against DNS rebinding. An
     * entry with a scheme, a path or a wildcard for all hosts fails the startup. When not set, the Host header is not
     * checked.
     */
    public HttpServerConfigurationProperties withMcpAllowedHosts(String mcpAllowedHosts) {
        this.mcpAllowedHosts = mcpAllowedHosts;
        return this;
    }

    /**
     * Name of the camel-oauth profile used to authenticate OAuth bearer tokens on the MCP HTTP endpoint.
     */
    public HttpServerConfigurationProperties withMcpOauthProfile(String mcpOauthProfile) {
        this.mcpOauthProfile = mcpOauthProfile;
        return this;
    }

    /**
     * Comma-separated OAuth scopes required to access the MCP HTTP endpoint. Requires camel.server.mcp-oauth-profile to
     * be configured.
     */
    public HttpServerConfigurationProperties withMcpRequiredScopes(String mcpRequiredScopes) {
        this.mcpRequiredScopes = mcpRequiredScopes;
        return this;
    }

    /**
     * Comma-separated OAuth scopes advertised to clients for the MCP HTTP endpoint, in the scopes_supported of the RFC
     * 9728 metadata and the scope of the WWW-Authenticate challenges. Set it when the authorization server expects
     * other scope values in the authorization request than it puts in the access token, such as the resource-qualified
     * scopes of Microsoft Entra ID. Access tokens are still checked against camel.server.mcp-required-scopes. When not
     * set, the required scopes are advertised. Requires camel.server.mcp-oauth-profile to be configured.
     */
    public HttpServerConfigurationProperties withMcpAdvertisedScopes(String mcpAdvertisedScopes) {
        this.mcpAdvertisedScopes = mcpAdvertisedScopes;
        return this;
    }

    /**
     * Canonical public HTTPS resource identifier for the MCP endpoint, used by RFC 9728 metadata. Requires
     * camel.server.mcp-oauth-profile to be configured. It is never inferred from HTTP request headers.
     */
    public HttpServerConfigurationProperties withMcpResourceUri(String mcpResourceUri) {
        this.mcpResourceUri = mcpResourceUri;
        return this;
    }

}
