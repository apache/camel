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
package org.apache.camel.component.platform.http.main;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

import io.vertx.core.Handler;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.MimeMapping;
import io.vertx.ext.web.Route;
import io.vertx.ext.web.RoutingContext;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.StaticService;
import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.component.platform.http.PlatformHttpComponent;
import org.apache.camel.component.platform.http.spi.PlatformHttpPluginRegistry;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpRouter;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServer;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServerConfiguration;
import org.apache.camel.support.ResolverHelper;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@ManagedResource(description = "Camel Main Embedded HTTP server")
public class MainHttpServer extends ServiceSupport implements CamelContextAware, StaticService {

    private static final Logger LOG = LoggerFactory.getLogger(MainHttpServer.class);

    private VertxPlatformHttpServer server;
    private VertxPlatformHttpRouter router;

    private CamelContext camelContext;
    private PlatformHttpComponent platformHttpComponent;

    private VertxPlatformHttpServerConfiguration configuration = new VertxPlatformHttpServerConfiguration();
    private boolean staticEnabled;
    private String staticSourceDir;
    private String staticContextPath;

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    public VertxPlatformHttpServerConfiguration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(VertxPlatformHttpServerConfiguration configuration) {
        this.configuration = configuration;
    }

    @ManagedAttribute(description = "Whether file uploads is enabled")
    public boolean isFileUploadEnabled() {
        return configuration.getBodyHandler().isHandleFileUploads();
    }

    public void setFileUploadEnabled(boolean fileUploadEnabled) {
        configuration.getBodyHandler().setHandleFileUploads(fileUploadEnabled);
    }

    @ManagedAttribute(description = "Directory to temporary store file uploads")
    public String getFileUploadDirectory() {
        return configuration.getBodyHandler().getUploadsDirectory();
    }

    public void setFileUploadDirectory(String fileUploadDirectory) {
        configuration.getBodyHandler().setUploadsDirectory(fileUploadDirectory);
    }

    @ManagedAttribute(description = "Whether serving static content is enabled (such as html pages)")
    public boolean isStaticEnabled() {
        return staticEnabled;
    }

    public void setStaticEnabled(boolean staticEnabled) {
        this.staticEnabled = staticEnabled;
    }

    public String getStaticSourceDir() {
        return staticSourceDir;
    }

    @ManagedAttribute(description = "The source dir for serving static content")
    public void setStaticSourceDir(String staticSourceDir) {
        this.staticSourceDir = staticSourceDir;
    }

    @ManagedAttribute(description = "The context-path for serving static content")
    public String getStaticContextPath() {
        return staticContextPath;
    }

    public void setStaticContextPath(String staticContextPath) {
        this.staticContextPath = staticContextPath;
    }

    @ManagedAttribute(description = "Whether serving static content is enabled (such as html pages)")
    public boolean isStaticFilePattern() {
        return staticEnabled;
    }

    @ManagedAttribute(description = "HTTP server port number")
    public int getPort() {
        return server != null ? server.getPort() : configuration.getBindPort();
    }

    public void setPort(int port) {
        configuration.setBindPort(port);
    }

    @ManagedAttribute(description = "HTTP scheme (http or https)")
    public String getScheme() {
        return server != null ? server.getScheme() : "http";
    }

    @ManagedAttribute(description = "HTTP server hostname")
    public String getHost() {
        return configuration.getBindHost();
    }

    public void setHost(String host) {
        configuration.setBindHost(host);
    }

    @ManagedAttribute(description = "HTTP server base path")
    public String getPath() {
        return configuration.getPath();
    }

    public void setPath(String path) {
        configuration.setPath(path);
    }

    @ManagedAttribute(description = "HTTP server maximum body size")
    public Long getMaxBodySize() {
        return configuration.getMaxBodySize();
    }

    public void setMaxBodySize(Long maxBodySize) {
        configuration.setMaxBodySize(maxBodySize);
    }

    public SSLContextParameters getSslContextParameters() {
        return configuration.getSslContextParameters();
    }

    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        configuration.setSslContextParameters(sslContextParameters);
    }

    @ManagedAttribute(description = "HTTP server using global SSL context parameters")
    public boolean isUseGlobalSslContextParameters() {
        return configuration.isUseGlobalSslContextParameters();
    }

    public void setUseGlobalSslContextParameters(boolean useGlobalSslContextParameters) {
        configuration.setUseGlobalSslContextParameters(useGlobalSslContextParameters);
    }

    public VertxPlatformHttpServerConfiguration.Cors getCors() {
        return configuration.getCors();
    }

    public void setCors(VertxPlatformHttpServerConfiguration.Cors corsConfiguration) {
        configuration.setCors(corsConfiguration);
    }

    public VertxPlatformHttpServerConfiguration.BodyHandler getBodyHandler() {
        return configuration.getBodyHandler();
    }

    public void setBodyHandler(VertxPlatformHttpServerConfiguration.BodyHandler bodyHandler) {
        configuration.setBodyHandler(bodyHandler);
    }

    public VertxPlatformHttpRouter getRouter() {
        return router;
    }

    @Override
    protected void doInit() throws Exception {
        ObjectHelper.notNull(camelContext, "CamelContext");

        // Mark this as the main server (not management) so the engine can identify it
        configuration.setServerType(VertxPlatformHttpRouter.SERVER_TYPE_SERVER);

        server = new VertxPlatformHttpServer(configuration);
        // adding server to camel-context which will manage shutdown the server, so we should not do this here
        camelContext.addService(server);
    }

    /**
     * The base URL where the endpoints of the given server are served: scheme, bind host, port and context path
     * (without a trailing slash).
     */
    static String baseUrl(VertxPlatformHttpServer server) {
        return server.getScheme() + "://" + server.getHost() + ":" + server.getPort() + normalizePath(server.getPath());
    }

    /**
     * The context path with a leading slash and no trailing slash, or empty for the root path.
     */
    static String normalizePath(String path) {
        if (path == null || "/".equals(path)) {
            return "";
        }
        return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }

    @Override
    protected void doStart() throws Exception {
        ObjectHelper.notNull(camelContext, "CamelContext");
        ServiceHelper.startService(server);
        String routerName = VertxPlatformHttpRouter.getRouterNameFromPort(getPort());
        router = VertxPlatformHttpRouter.lookup(camelContext, routerName);
        platformHttpComponent = camelContext.getComponent("platform-http", PlatformHttpComponent.class);
        // tell the dev console where the endpoints are served
        platformHttpComponent.setServerUrl(baseUrl(server));

        setupConsoles();
        setupStartupSummary();
    }

    @Override
    protected void doStop() throws Exception {
        if (platformHttpComponent != null) {
            platformHttpComponent.setServerUrl(null);
        }
        super.doStop();
    }

    protected void setupConsoles() {
        if (staticEnabled) {
            setupStatic();
        }
    }

    /**
     * Resolves a request path inside the configured static source directory, or returns null when it would land outside
     * it. Vert.x has already normalised the path, so this is belt-and-braces against a name that still escapes once the
     * file system has had its say (a symlink, or a platform-specific separator).
     */
    static File containedIn(String dir, String path) {
        try {
            File root = new File(dir).getCanonicalFile();
            File candidate = new File(root, path).getCanonicalFile();
            if (!candidate.toPath().startsWith(root.toPath())) {
                LOG.debug("Refusing to serve {}: resolves outside staticSourceDir {}", path, dir);
                return null;
            }
            return candidate;
        } catch (IOException e) {
            LOG.debug("Unable to resolve {} inside staticSourceDir {}", path, dir, e);
            return null;
        }
    }

    protected void setupStatic() {
        String path = staticContextPath;
        if (!path.endsWith("*")) {
            path = path + "*";
        }
        final Route web = router.route(path);
        web.produces("*");
        web.consumes("*");
        web.order(Integer.MAX_VALUE); // run this last so all other are served first

        // the context path is not part of the name of the file
        final String prefix = normalizePath(configuration.getPath())
                              + normalizePath(path.substring(0, path.length() - 1));

        Handler<RoutingContext> handler = new Handler<RoutingContext>() {
            @Override
            public void handle(RoutingContext ctx) {
                String u = ctx.normalizedPath();
                String name = u.startsWith(prefix + "/") ? u.substring(prefix.length()) : u;

                byte[] data;
                if (name.isBlank() || name.endsWith("/")) {
                    name = name + "index.html";
                    data = loadStatic(name);
                    if (data == null) {
                        data = loadStatic("index.html");
                    }
                } else {
                    data = loadStatic(name);
                    if (data == null && !name.equals(u)) {
                        // the file may also be in a directory with the name of the context path
                        data = loadStatic(u);
                    }
                }

                if (data != null) {
                    String mime = MimeMapping.mimeTypeForFilename(name);
                    if (mime != null) {
                        ctx.response().putHeader("content-type", mime);
                    }
                    ctx.response().setStatusCode(200);
                    ctx.end(Buffer.buffer(data));
                } else {
                    ctx.response().setStatusCode(404);
                    ctx.end();
                }
            }
        };

        // use blocking handler as the task can take longer time to complete
        web.blockingHandler(handler);

        platformHttpComponent.addHttpEndpoint(staticContextPath, null, null, null, null);
    }

    /**
     * Loads a static file from the file system, or else from the classpath. Returns null when there is no such file.
     */
    private byte[] loadStatic(String name) {
        String u = FileUtil.stripLeadingSeparator(name);

        InputStream is = null;
        // When a source dir is configured, serve from it rather than falling back to it: resolving
        // against the process working directory first meant an explicitly configured directory was
        // consulted only for files the working directory did not already happen to hold.
        File f = staticSourceDir != null ? containedIn(staticSourceDir, u) : new File(u);
        if (f != null && f.exists()) {
            // load directly from file system first
            try {
                is = new FileInputStream(f);
            } catch (Exception e) {
                // ignore
            }
        } else {
            is = camelContext.getClassResolver().loadResourceAsStream(u);
            if (is == null) {
                // common folder for java app servers like quarkus and spring-boot
                is = camelContext.getClassResolver().loadResourceAsStream("META-INF/resources/" + u);
            }
            if (is == null && staticSourceDir != null) {
                is = camelContext.getClassResolver().loadResourceAsStream(staticSourceDir + "/" + u);
            }
        }
        if (is == null) {
            return null;
        }
        try {
            return is.readAllBytes();
        } catch (IOException e) {
            LOG.debug("Unable to read static file {}", u, e);
            return null;
        } finally {
            IOHelper.close(is);
        }
    }

    protected PlatformHttpPluginRegistry resolvePlatformHttpPluginRegistry() {
        return ResolverHelper.resolveMandatoryService(
                getCamelContext(),
                PlatformHttpPluginRegistry.FACTORY,
                PlatformHttpPluginRegistry.class,
                "camel-platform-http");
    }

    protected void setupStartupSummary() throws Exception {
        MainHttpServerUtil.setupStartupSummary(
                camelContext,
                platformHttpComponent.getHttpEndpoints(),
                (server != null ? server.getPort() : getPort()),
                configuration.isUseGlobalSslContextParameters(),
                "HTTP endpoints summary");
    }

}
