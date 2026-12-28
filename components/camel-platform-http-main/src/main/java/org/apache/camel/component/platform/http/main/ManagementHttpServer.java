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
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.net.JarURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.vertx.core.Handler;
import io.vertx.core.http.HttpMethod;
import io.vertx.ext.web.RequestBody;
import io.vertx.ext.web.Route;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.handler.BodyHandler;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.ConsumerTemplate;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.NoSuchEndpointException;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.StaticService;
import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedCamelContext;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.api.management.mbean.ManagedCamelContextMBean;
import org.apache.camel.component.platform.http.PlatformHttpComponent;
import org.apache.camel.component.platform.http.plugin.JolokiaPlatformHttpPlugin;
import org.apache.camel.component.platform.http.spi.PlatformHttpPluginRegistry;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpRouter;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServer;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServerConfiguration;
import org.apache.camel.console.DevConsole;
import org.apache.camel.console.DevConsoleRegistry;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.health.HealthCheckHelper;
import org.apache.camel.health.HealthCheckRegistry;
import org.apache.camel.http.base.HttpProtocolHeaderFilterStrategy;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.spi.ReloadStrategy;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.ResourceLoader;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.ExceptionHelper;
import org.apache.camel.support.LoggerHelper;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.ResolverHelper;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.AntPathMatcher;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.HomeHelper;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StopWatch;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@ManagedResource(description = "Camel Management Embedded HTTP server")
public class ManagementHttpServer extends ServiceSupport implements CamelContextAware, StaticService {

    private static final Logger LOG = LoggerFactory.getLogger(ManagementHttpServer.class);
    // the files camel run adds to the classpath
    private static final String CLASSPATH_FILES = "camel.jbang.classpathFiles";

    private static final int BODY_MAX_CHARS = 128 * 1024;
    private static final int DEFAULT_POLL_TIMEOUT = 20000;

    private final HeaderFilterStrategy filter = new HttpProtocolHeaderFilterStrategy();

    private VertxPlatformHttpServer server;
    private VertxPlatformHttpRouter router;

    private ProducerTemplate producer;
    private ConsumerTemplate consumer;

    private CamelContext camelContext;
    private PlatformHttpComponent platformHttpComponent;
    private PlatformHttpPluginRegistry pluginRegistry;
    private JolokiaPlatformHttpPlugin jolokiaPlugin;

    private VertxPlatformHttpServerConfiguration configuration = new VertxPlatformHttpServerConfiguration();
    private boolean infoEnabled;
    private boolean devConsoleEnabled;
    private boolean healthCheckEnabled;
    private boolean jolokiaEnabled;
    private boolean metricsEnabled;
    private String infoPath;
    private String healthPath;
    private String jolokiaPath;
    private boolean uploadEnabled;
    private String uploadSourceDir;
    private boolean downloadEnabled;
    private boolean sendEnabled;
    private boolean openapiUiEnabled;
    private String openapiUiSpecPath = OpenApiUiSupport.DEFAULT_SPEC_PATH;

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

    @ManagedAttribute(description = "Whether info is enabled")
    public boolean isInfoEnabled() {
        return infoEnabled;
    }

    public void setInfoEnabled(boolean infoEnabled) {
        this.infoEnabled = infoEnabled;
    }

    @ManagedAttribute(description = "Whether dev console is enabled")
    public boolean isDevConsoleEnabled() {
        return devConsoleEnabled;
    }

    /**
     * Whether developer web console is enabled (q/dev)
     */
    public void setDevConsoleEnabled(boolean devConsoleEnabled) {
        this.devConsoleEnabled = devConsoleEnabled;
    }

    @ManagedAttribute(description = "Whether health check is enabled")
    public boolean isHealthCheckEnabled() {
        return healthCheckEnabled;
    }

    @ManagedAttribute(description = "Whether Jolokia is enabled")
    public boolean isJolokiaEnabled() {
        return jolokiaEnabled;
    }

    /**
     * Whether health-check is enabled (q/health)
     */
    public void setHealthCheckEnabled(boolean healthCheckEnabled) {
        this.healthCheckEnabled = healthCheckEnabled;
    }

    /**
     * Whether jolokia is enabled (q/jolokia)
     */
    public void setJolokiaEnabled(boolean jolokiaEnabledEnabled) {
        this.jolokiaEnabled = jolokiaEnabledEnabled;
    }

    @ManagedAttribute(description = "The context-path for serving info status")
    public String getInfoPath() {
        return infoPath;
    }

    public void setInfoPath(String infoPath) {
        this.infoPath = infoPath;
    }

    @ManagedAttribute(description = "The context-path for serving health check status")
    public String getHealthPath() {
        return healthPath;
    }

    /**
     * The path endpoint used to expose the health status.
     */
    public void setHealthPath(String healthPath) {
        this.healthPath = healthPath;
    }

    @ManagedAttribute(description = "The context-path for serving Jolokia data")
    public String getJolokiaPath() {
        return jolokiaPath;
    }

    /**
     * The path endpoint used to expose the Jolokia data.
     */
    public void setJolokiaPath(String jolokiaPath) {
        this.jolokiaPath = jolokiaPath;
    }

    @ManagedAttribute(description = "Whether metrics is enabled")
    public boolean isMetricsEnabled() {
        return metricsEnabled;
    }

    /**
     * Whether metrics is enabled (observe/metrics)
     */
    public void setMetricsEnabled(boolean metricsEnabled) {
        this.metricsEnabled = metricsEnabled;
    }

    @ManagedAttribute(description = "HTTP server port number")
    public int getPort() {
        return configuration.getBindPort();
    }

    public void setPort(int port) {
        configuration.setBindPort(port);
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

    @ManagedAttribute(description = "Whether file upload is enabled (only for development) (q/upload)")
    public boolean isUploadEnabled() {
        return uploadEnabled;
    }

    /**
     * Whether file upload is enabled (only for development) (q/upload)
     */
    public void setUploadEnabled(boolean uploadEnabled) {
        this.uploadEnabled = uploadEnabled;
    }

    @ManagedAttribute(description = "Directory for upload.")
    public String getUploadSourceDir() {
        return uploadSourceDir;
    }

    /**
     * Directory for upload.
     */
    public void setUploadSourceDir(String uploadSourceDir) {
        this.uploadSourceDir = uploadSourceDir;
    }

    @ManagedAttribute(description = "Whether file download is enabled (q/download)")
    public boolean isDownloadEnabled() {
        return downloadEnabled;
    }

    /**
     * Whether file download is enabled (q/download)
     */
    public void setDownloadEnabled(boolean downloadEnabled) {
        this.downloadEnabled = downloadEnabled;
    }

    @ManagedAttribute(description = "Whether send message is enabled (q/send)")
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

    @ManagedAttribute(description = "Whether OpenAPI Swagger UI is enabled (q/openapi)")
    public boolean isOpenapiUiEnabled() {
        return openapiUiEnabled;
    }

    /**
     * Whether Swagger UI is enabled at {@link OpenApiUiSupport#OPENAPI_UI_PATH}.
     */
    public void setOpenapiUiEnabled(boolean openapiUiEnabled) {
        this.openapiUiEnabled = openapiUiEnabled;
    }

    @ManagedAttribute(description = "OpenAPI document URL used by Swagger UI")
    public String getOpenapiUiSpecPath() {
        return openapiUiSpecPath;
    }

    /**
     * Path or URL of the OpenAPI document loaded by Swagger UI (default {@value OpenApiUiSupport#DEFAULT_SPEC_PATH}).
     */
    public void setOpenapiUiSpecPath(String openapiUiSpecPath) {
        this.openapiUiSpecPath = openapiUiSpecPath;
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

        if (sendEnabled && producer == null) {
            producer = camelContext.createProducerTemplate();
        }
        if (sendEnabled && consumer == null) {
            consumer = camelContext.createConsumerTemplate();
        }

        // Mark this as the management server so the engine can identify it
        configuration.setServerType(VertxPlatformHttpRouter.SERVER_TYPE_MANAGEMENT);

        VertxPlatformHttpServer mainServer = camelContext.hasService(VertxPlatformHttpServer.class);
        if (mainServer != null && mainServer.getConfigurationPort() == configuration.getPort()) {
            // reuse main server as we should use same port
            checkSettingsApplyOnSharedServer(mainServer);
            server = mainServer;
        } else {
            server = new VertxPlatformHttpServer(configuration);
            // adding server to camel-context which will manage shutdown the server, so we should not do this here
            camelContext.addService(server);
        }

        pluginRegistry = getCamelContext().getCamelContextExtension().getContextPlugin(PlatformHttpPluginRegistry.class);
        if (pluginRegistry == null && pluginsEnabled()) {
            pluginRegistry = resolvePlatformHttpPluginRegistry();
            pluginRegistry.setCamelContext(getCamelContext());
            getCamelContext().getCamelContextExtension().addContextPlugin(PlatformHttpPluginRegistry.class, pluginRegistry);
        }
        ServiceHelper.initService(pluginRegistry);
    }

    /**
     * On a shared port the management endpoints are added to the main server, which keeps its own host, path, SSL and
     * authentication. Fail instead of ignoring the management server settings it cannot apply.
     */
    private void checkSettingsApplyOnSharedServer(VertxPlatformHttpServer mainServer) {
        List<String> ignored = new ArrayList<>();
        String host = configuration.getBindHost();
        if (!VertxPlatformHttpServerConfiguration.DEFAULT_BIND_HOST.equals(host)
                && !Objects.equals(host, mainServer.getHost())) {
            ignored.add("camel.management.host=" + host + " (the HTTP server binds to " + mainServer.getHost() + ")");
        }
        String path = configuration.getPath();
        if (!VertxPlatformHttpServerConfiguration.DEFAULT_PATH.equals(path)
                && !Objects.equals(path, mainServer.getPath())) {
            ignored.add("camel.management.path=" + path + " (the HTTP server uses " + mainServer.getPath() + ")");
        }
        if (configuration.getSslContextParameters() != null) {
            ignored.add("sslContextParameters (the HTTP server uses its own SSL configuration)");
        } else if (configuration.isUseGlobalSslContextParameters() && !mainServer.isUseGlobalSslContextParameters()) {
            ignored.add("camel.management.useGlobalSslContextParameters=true (the HTTP server does not use the global SSL"
                        + " configuration)");
        }
        if (configuration.getAuthenticationConfig().isEnabled()) {
            ignored.add("authentication (camel.management.authenticationEnabled)");
        }
        if (!ignored.isEmpty()) {
            throw new IllegalArgumentException(
                    "The HTTP management server uses the same port " + configuration.getPort()
                                               + " as the HTTP server, which serves the management endpoints but cannot apply"
                                               + " these management server settings: " + String.join(", ", ignored)
                                               + ". Set camel.management.port to another port so that the management server"
                                               + " applies them, or remove them and configure the HTTP server (camel.server.*)"
                                               + " instead.");
        }
    }

    @Override
    protected void doStart() throws Exception {
        ObjectHelper.notNull(camelContext, "CamelContext");
        ServiceHelper.startService(server, pluginRegistry);
        String routerName = VertxPlatformHttpRouter.getRouterNameFromPort(getPort());
        router = VertxPlatformHttpRouter.lookup(camelContext, routerName);
        platformHttpComponent = camelContext.getComponent("platform-http", PlatformHttpComponent.class);
        // tell the dev console where the endpoints are served
        platformHttpComponent.setManagementServerUrl(MainHttpServer.baseUrl(server));

        setupConsoles();
        setupStartupSummary();
    }

    @Override
    protected void doStop() throws Exception {
        if (platformHttpComponent != null) {
            platformHttpComponent.setManagementServerUrl(null);
        }
        super.doStop();
    }

    @Override
    protected void doShutdown() throws Exception {
        ServiceHelper.stopAndShutdownServices(pluginRegistry);
    }

    private boolean pluginsEnabled() {
        return jolokiaEnabled;
    }

    protected void setupConsoles() {
        if (infoEnabled) {
            setupInfo();
        }
        if (devConsoleEnabled) {
            setupDevConsole();
        }
        if (healthCheckEnabled) {
            setupHealthCheckConsole();
        }
        if (jolokiaEnabled) {
            setupJolokia();
        }
        if (uploadEnabled) {
            if (uploadSourceDir == null) {
                throw new IllegalArgumentException("UploadSourceDir must be configured when uploadEnabled=true");
            }
            setupUploadConsole(uploadSourceDir);
        }
        if (downloadEnabled) {
            setupDownloadConsole();
        }
        if (sendEnabled) {
            setupSendConsole();
        }
        if (openapiUiEnabled) {
            OpenApiUiSupport.setup(router, platformHttpComponent, camelContext, openapiUiSpecPath);
        }
        // metrics will be setup in camel-micrometer-prometheus
    }

    protected void setupInfo() {
        final Route info = router.route(this.infoPath);
        info.method(HttpMethod.GET);
        info.produces("application/json");

        Handler<RoutingContext> handler = new Handler<RoutingContext>() {

            private String extractState(int status) {
                if (status <= 4) {
                    return "Starting";
                } else if (status == 5) {
                    return "Running";
                } else if (status == 6) {
                    return "Suspending";
                } else if (status == 7) {
                    return "Suspended";
                } else if (status == 8) {
                    return "Terminating";
                } else if (status == 9) {
                    return "Terminated";
                } else {
                    return "Terminated";
                }
            }

            @Override
            public void handle(RoutingContext ctx) {
                ctx.response().putHeader("content-type", "application/json");

                JsonObject root = new JsonObject();

                JsonObject jo = new JsonObject();
                root.put("os", jo);
                jo.put("name", System.getProperty("os.name"));
                jo.put("version", System.getProperty("os.version"));
                jo.put("arch", System.getProperty("os.arch"));

                jo = new JsonObject();
                root.put("java", jo);
                RuntimeMXBean rmb = ManagementFactory.getRuntimeMXBean();
                if (rmb != null) {
                    jo.put("pid", rmb.getPid());
                    jo.put("vendor", rmb.getVmVendor());
                    jo.put("name", rmb.getVmName());
                    jo.put("vmVersion", rmb.getVmVersion());
                    jo.put("version", String.format("%s", System.getProperty("java.version")));
                    jo.put("user", System.getProperty("user.name"));
                    jo.put("dir", System.getProperty("user.dir"));
                    jo.put("home", HomeHelper.resolveHomeDir());
                }

                jo = new JsonObject();
                root.put("camel", jo);
                jo.put("name", camelContext.getName());
                jo.put("version", camelContext.getVersion());
                if (camelContext.getCamelContextExtension().getProfile() != null) {
                    jo.put("profile", camelContext.getCamelContextExtension().getProfile());
                }
                if (camelContext.getCamelContextExtension().getDescription() != null) {
                    jo.put("description", camelContext.getCamelContextExtension().getDescription());
                }
                Collection<HealthCheck.Result> results = HealthCheckHelper.invoke(getCamelContext());
                boolean up = results.stream().allMatch(h -> HealthCheck.State.UP.equals(h.getState()));
                jo.put("ready", up ? "1/1" : "0/1");
                jo.put("status", extractState(getCamelContext().getCamelContextExtension().getStatusPhase()));
                int reloaded = 0;
                Set<ReloadStrategy> rs = getCamelContext().hasServices(ReloadStrategy.class);
                for (ReloadStrategy r : rs) {
                    reloaded += r.getReloadCounter();
                }
                jo.put("reload", reloaded);
                jo.put("age", CamelContextHelper.getUptime(camelContext));

                ManagedCamelContext mcc
                        = getCamelContext().getCamelContextExtension().getContextPlugin(ManagedCamelContext.class);
                if (mcc != null) {
                    ManagedCamelContextMBean mb = mcc.getManagedCamelContext();

                    long total = camelContext.getRoutes().stream()
                            .filter(r -> !r.isCreatedByRestDsl() && !r.isCreatedByKamelet()).count();
                    long started = camelContext.getRoutes().stream()
                            .filter(r -> !r.isCreatedByRestDsl() && !r.isCreatedByKamelet())
                            .filter(ServiceHelper::isStarted).count();
                    jo.put("routes", started + "/" + total);
                    String thp = mb.getThroughput();
                    thp = thp.replace(',', '.');
                    if (!thp.isEmpty()) {
                        jo.put("exchangesThroughput", thp + "/s");
                    }
                    jo.put("exchangesTotal", mb.getExchangesTotal());
                    jo.put("exchangesFailed", mb.getExchangesFailed());
                    jo.put("exchangesInflight", mb.getExchangesInflight());
                    if (mb.getExchangesTotal() > 0) {
                        jo.put("lastProcessingTime", mb.getLastProcessingTime());
                        jo.put("deltaProcessingTime", mb.getDeltaProcessingTime());
                    }
                    Date last = mb.getLastExchangeCreatedTimestamp();
                    if (last != null) {
                        jo.put("sinceLastExchangeCreated", TimeUtils.printSince(last.getTime()));
                    }
                    last = mb.getLastExchangeFailureTimestamp();
                    if (last != null) {
                        jo.put("sinceLastExchangeFailed", TimeUtils.printSince(last.getTime()));
                    }
                    last = mb.getLastExchangeCompletedTimestamp();
                    if (last != null) {
                        jo.put("sinceLastExchangeCompleted", TimeUtils.printSince(last.getTime()));
                    }
                }

                ctx.end(root.toJson());
            }
        };

        // use blocking handler as the task can take longer time to complete
        info.blockingHandler(handler);

        platformHttpComponent.addHttpManagementEndpoint(this.infoPath, "GET", null,
                "application/json", null);
    }

    protected void setupHealthCheckConsole() {
        // ensure camel has health check available
        HealthCheckRegistry registry = HealthCheckRegistry.get(camelContext);
        if (registry == null) {
            throw new IllegalArgumentException(
                    "Camel health-check is not available. Add camel-health or camel-observability-services JAR");
        }

        final Route health = router.route(this.healthPath);
        health.method(HttpMethod.GET);
        health.produces("application/json");
        final Route live = router.route(this.healthPath + "/live");
        live.method(HttpMethod.GET);
        live.produces("application/json");
        final Route ready = router.route(this.healthPath + "/ready");
        ready.method(HttpMethod.GET);
        ready.produces("application/json");

        Handler<RoutingContext> handler = new Handler<RoutingContext>() {
            @Override
            public void handle(RoutingContext ctx) {
                ctx.response().putHeader("content-type", "application/json");

                HealthCheckRegistry registry = HealthCheckRegistry.get(camelContext);
                String level = ctx.request().getParam("exposureLevel");
                if (level == null) {
                    level = registry.getExposureLevel();
                }
                String includeStackTrace = ctx.request().getParam("stackTrace");
                String includeData = ctx.request().getParam("data");

                boolean all = ctx.currentRoute() == health;
                boolean liv = ctx.currentRoute() == live;
                boolean rdy = ctx.currentRoute() == ready;

                Collection<HealthCheck.Result> res;
                if (all) {
                    res = HealthCheckHelper.invoke(camelContext, level);
                } else if (liv) {
                    res = HealthCheckHelper.invokeLiveness(camelContext, level);
                } else {
                    res = HealthCheckHelper.invokeReadiness(camelContext, level);
                }

                JsonObject root = new JsonObject();

                // are we UP
                boolean up = HealthCheckHelper.isResultsUp(res, rdy);

                if ("oneline".equals(level)) {
                    // only brief status
                    healthCheckStatus(root, up);
                } else if ("full".equals(level)) {
                    // include all details
                    List<HealthCheck.Result> list = new ArrayList<>(res);
                    healthCheckDetails(root, list, up, level, includeStackTrace, includeData);
                } else {
                    // include only DOWN details
                    List<HealthCheck.Result> downs = res.stream().filter(r -> r.getState().equals(HealthCheck.State.DOWN))
                            .collect(Collectors.toList());
                    healthCheckDetails(root, downs, up, level, includeStackTrace, includeData);
                }

                if (!up) {
                    // we need to fail with a http status so lets use 503 (service unavailable)
                    ctx.response().setStatusCode(503);
                }
                ctx.end(root.toJson());
            }
        };
        // use blocking handler as the task can take longer time to complete
        health.blockingHandler(handler);
        live.blockingHandler(handler);
        ready.blockingHandler(handler);

        platformHttpComponent.addHttpManagementEndpoint(this.healthPath, "GET", null,
                "application/json", null);

        LOG.info("Health service enabled on port {} with path {}", server != null ? server.getPort() : getPort(),
                this.healthPath);
    }

    protected void setupJolokia() {
        // load plugin
        jolokiaPlugin = ResolverHelper.resolveMandatoryService(camelContext,
                "platform-http/" + JolokiaPlatformHttpPlugin.NAME, JolokiaPlatformHttpPlugin.class,
                "camel-platform-http-jolokia");
        pluginRegistry.register(jolokiaPlugin);

        Route jolokia = router.route(jolokiaPath + "/*");
        jolokia.method(HttpMethod.GET).method(HttpMethod.POST)
                // need body handler to accept POST data
                .handler(BodyHandler.create(false));

        Handler<RoutingContext> handler = (Handler<RoutingContext>) jolokiaPlugin.getHandler();
        jolokia.blockingHandler(handler);

        platformHttpComponent.addHttpManagementEndpoint(jolokiaPath, "GET,POST", null,
                "text/plain,application/json", null);
    }

    protected void setupUploadConsole(final String dir) {
        final Route upload = router.route("/q/upload/:filename")
                .method(HttpMethod.PUT)
                // need body handler to handle file uploads
                .handler(BodyHandler.create(true));

        final Route uploadDelete = router.route("/q/upload/:filename");
        uploadDelete.method(HttpMethod.DELETE);

        Handler<RoutingContext> handler = new Handler<RoutingContext>() {
            @Override
            public void handle(RoutingContext ctx) {
                String name = ctx.pathParam("filename");
                if (name == null) {
                    ctx.response().setStatusCode(400);
                    ctx.end();
                    return;
                }

                int status = 200;
                boolean delete = HttpMethod.DELETE == ctx.request().method();
                if (delete) {
                    if (name.contains("*")) {
                        if (name.equals("*")) {
                            name = "**";
                        }
                        AntPathMatcher match = AntPathMatcher.INSTANCE;
                        File[] files = new File(dir).listFiles();
                        if (files != null) {
                            for (File f : files) {
                                if (f.getName().startsWith(".") || f.isHidden()) {
                                    continue;
                                }
                                if (match.match(name, f.getName())) {
                                    LOG.info("Deleting file: {}/{}", dir, name);
                                    FileUtil.deleteFile(f);
                                }
                            }
                        }
                    } else {
                        File f = new File(dir, name);
                        if (f.exists() && f.isFile()) {
                            LOG.info("Deleting file: {}/{}", dir, name);
                            FileUtil.deleteFile(f);
                        }
                    }
                } else {
                    File f = new File(dir, name);
                    boolean exists = f.isFile() && f.exists();
                    LOG.info("{} file: {}/{}", exists ? "Updating" : "Creating", dir, name);

                    File tmp = new File(dir, name + ".tmp");
                    FileOutputStream fos = null;
                    try {
                        fos = new FileOutputStream(tmp, false);
                        RequestBody rb = ctx.body();
                        IOHelper.writeText(rb.asString(), fos);

                        FileUtil.renameFileUsingCopy(tmp, f);
                        FileUtil.deleteFile(tmp);
                    } catch (Exception e) {
                        // some kind of error
                        LOG.warn("Error saving file: {}/{} due to: {}", dir, name, e.getMessage(), e);
                        status = 500;
                    } finally {
                        IOHelper.close(fos);
                        FileUtil.deleteFile(tmp);
                    }
                }

                ctx.response().setStatusCode(status);
                ctx.end();
            }
        };
        // use blocking handler as the task can take longer time to complete
        upload.blockingHandler(handler);
        uploadDelete.blockingHandler(handler);

        platformHttpComponent.addHttpManagementEndpoint("/q/upload", "PUT,DELETE",
                "multipart/form-data", null, null);
    }

    protected void setupDownloadConsole() {
        final Route download = router.route("/q/download/*")
                .produces("text/plain")
                .produces("application/octet-stream")
                .method(HttpMethod.GET);

        final AntPathMatcher matcher = AntPathMatcher.INSTANCE;
        Handler<RoutingContext> handler = new Handler<RoutingContext>() {
            @Override
            public void handle(RoutingContext ctx) {
                String name = StringHelper.after(ctx.normalizedPath(), "/q/download/");
                boolean cp = "true".equals(ctx.queryParams().get("classpath"));
                if (name == null || name.isBlank() || matcher.isPattern(name)) {
                    Set<String> names = new TreeSet<>();
                    if (cp) {
                        // also include the resources of the application itself
                        String pattern = "**/*";
                        if (name != null && !name.isBlank()) {
                            pattern = "**/" + name;
                        }
                        for (String n : findApplicationResources()) {
                            if (matcher.match(pattern, n)) {
                                names.add(n);
                            }
                        }
                    }
                    // always include routes
                    for (org.apache.camel.Route route : camelContext.getRoutes()) {
                        String loc = route.getSourceLocation();
                        if (loc != null) {
                            final String n = sourceName(loc);
                            // skip routes from a classpath directory that are already listed as a resource
                            boolean listed = cp && FileUtil.isAbsolute(new File(n))
                                    && names.stream().anyMatch(r -> n.endsWith("/" + r));
                            if (!listed && (name == null || name.isBlank() || matcher.match(name, n))) {
                                names.add(n);
                            }
                        }
                    }

                    String acp = ctx.request().getHeader("Accept");
                    boolean html = acp != null && acp.contains("html");
                    StringJoiner sj;
                    if (html) {
                        String prefix = StringHelper.after(ctx.normalizedPath(), "/q/download/");
                        if (prefix == null) {
                            prefix = "/q/download/";
                        } else {
                            prefix = "";
                        }
                        ctx.response().putHeader("Content-Type", "text/html");
                        sj = new StringJoiner("<br/>");
                        for (String n : names) {
                            sj.add("<a href=" + prefix + n + ">" + n + "</a>");
                        }
                    } else {
                        ctx.response().putHeader("Content-Type", "text/plain");
                        sj = new StringJoiner("\n");
                        names.forEach(sj::add);
                    }
                    ctx.response().setStatusCode(200);
                    ctx.end(sj.toString());
                } else {
                    // load file as resource (try both classpath and file)
                    ResourceLoader loader = PluginHelper.getResourceLoader(camelContext);
                    Resource res = loader.resolveResource("classpath:" + name);
                    if (res == null || !res.exists()) {
                        // attempt without path
                        res = loader.resolveResource("classpath:" + FileUtil.stripPath(name));
                    }
                    if (res == null || !res.exists()) {
                        for (org.apache.camel.Route route : camelContext.getRoutes()) {
                            String loc = route.getSourceLocation();
                            if (loc != null) {
                                loc = sourceName(loc);
                                if (matcher.match(name, loc)) {
                                    res = route.getSourceResource();
                                    break;
                                }
                            }
                        }
                    }
                    if (res == null || !res.exists()) {
                        // files from the project directory (such as application.properties) when using camel run
                        for (String f : findProjectFiles()) {
                            if (name.equals(f)) {
                                res = loader.resolveResource("file:" + f);
                                break;
                            }
                        }
                    }
                    if (res != null && res.exists()) {
                        ctx.response().putHeader("Content-Type", "application/octet-stream");
                        ctx.response().putHeader("Content-Disposition",
                                "attachment; filename=\"" + FileUtil.stripPath(name) + "\"");
                        ctx.response().setStatusCode(200);
                        String data = null;
                        try {
                            data = IOHelper.loadText(res.getInputStream());
                        } catch (IOException e) {
                            // ignore
                        }
                        ctx.end(data);
                    } else {
                        ctx.response().setStatusCode(204);
                        ctx.end();
                    }
                }
            }
        };
        // use blocking handler as the task can take longer time to complete
        download.blockingHandler(handler);

        platformHttpComponent.addHttpManagementEndpoint("/q/download", "GET",
                null, "text/plain,application/octet-stream", null);
    }

    /**
     * The name of the source such as a route file, which for a packaged application is the path inside the JAR.
     */
    private static String sourceName(String location) {
        String answer = LoggerHelper.sourceNameOnly(location);
        int pos = answer.lastIndexOf("!/");
        if (pos != -1) {
            answer = answer.substring(pos + 2);
        }
        return answer;
    }

    /**
     * Finds the resources of the application itself, that is the classpath directories and the classes folder of a
     * packaged JAR, and the files from the project directory when using camel run. The content of dependency JARs is
     * not included.
     */
    protected Set<String> findApplicationResources() {
        Set<String> answer = new TreeSet<>();
        // the application context classloader may not be the classloader of a packaged application
        Set<ClassLoader> loaders = new LinkedHashSet<>();
        if (camelContext.getApplicationContextClassLoader() != null) {
            loaders.add(camelContext.getApplicationContextClassLoader());
        }
        if (Thread.currentThread().getContextClassLoader() != null) {
            loaders.add(Thread.currentThread().getContextClassLoader());
        }
        loaders.add(ManagementHttpServer.class.getClassLoader());
        // the base package of the application (such as the package of the main class) is used to find the JAR of
        // a packaged application, as a JAR is not returned as a classpath root
        String base = camelContext.getCamelContextExtension().getBasePackageScan();
        String basePath = base != null && !base.isBlank() ? base.replace('.', '/') + "/" : null;
        Map<String, Boolean> roots = new LinkedHashMap<>();
        for (ClassLoader cl : loaders) {
            try {
                for (URL url : Collections.list(cl.getResources(""))) {
                    roots.putIfAbsent(url.toExternalForm(), false);
                }
                if (basePath != null) {
                    for (URL url : Collections.list(cl.getResources(basePath))) {
                        String s = url.toExternalForm();
                        int pos = s.lastIndexOf("!/");
                        if (pos != -1) {
                            roots.put(s.substring(0, pos + 2), true);
                        } else if (s.endsWith(basePath)) {
                            roots.putIfAbsent(s.substring(0, s.length() - basePath.length()), false);
                        }
                    }
                }
            } catch (Exception e) {
                LOG.debug("Error finding application resources due to: {}. This exception is ignored.", e.getMessage(),
                        e);
            }
        }
        for (Map.Entry<String, Boolean> root : roots.entrySet()) {
            try {
                for (String n : listResourceRoot(URI.create(root.getKey()).toURL(), root.getValue())) {
                    if (isApplicationResource(n)) {
                        answer.add(n);
                    }
                }
            } catch (Exception e) {
                LOG.debug("Error listing resources in: {} due to: {}. This exception is ignored.", root.getKey(),
                        e.getMessage(), e);
            }
        }
        answer.addAll(findProjectFiles());
        return answer;
    }

    private static List<String> listResourceRoot(URL url, boolean applicationJar) throws Exception {
        List<String> answer = new ArrayList<>();
        if ("file".equals(url.getProtocol())) {
            Path root = Path.of(url.toURI());
            if (Files.isDirectory(root)) {
                try (Stream<Path> files = Files.walk(root)) {
                    files.filter(Files::isRegularFile)
                            .map(p -> FileUtil.normalizePath(root.relativize(p).toString()).replace('\\', '/'))
                            .forEach(answer::add);
                }
            }
        } else if ("jar".equals(url.getProtocol())) {
            // the root of a dependency JAR is not part of the application, but the classes folder of a packaged
            // application (such as jar:nested:/app.jar/!BOOT-INF/classes/!/) and the application JAR are
            String s = url.toExternalForm();
            if (s.endsWith("!/")) {
                s = s.substring(0, s.length() - 2);
            }
            if (s.endsWith(".jar") && !applicationJar) {
                return answer;
            }
            URLConnection con = url.openConnection();
            if (con instanceof JarURLConnection jar) {
                String prefix = jar.getEntryName() != null ? jar.getEntryName() : "";
                // the JAR file is cached by the JDK so it must not be closed
                jar.getJarFile().stream()
                        .filter(e -> !e.isDirectory() && e.getName().startsWith(prefix))
                        .map(e -> e.getName().substring(prefix.length()))
                        .forEach(answer::add);
            }
        }
        return answer;
    }

    /**
     * The files from the project directory that camel run has added to the classpath or loaded as properties.
     */
    private List<String> findProjectFiles() {
        List<String> answer = new ArrayList<>();
        List<String> files = new ArrayList<>();
        camelContext.getPropertiesComponent().resolveProperty(CLASSPATH_FILES)
                .ifPresent(s -> files.addAll(Arrays.asList(s.split(","))));
        for (String loc : camelContext.getPropertiesComponent().getLocations()) {
            loc = StringHelper.before(loc, ";", loc);
            if (loc.startsWith("file:")) {
                files.add(loc.substring(5));
            }
        }
        // only files inside the project directory
        Path dir = Path.of("").toAbsolutePath().normalize();
        for (String f : files) {
            f = f.trim();
            Path p = dir.resolve(f).normalize();
            if (!f.isEmpty() && p.startsWith(dir) && Files.isRegularFile(p)) {
                String n = FileUtil.normalizePath(dir.relativize(p).toString()).replace('\\', '/');
                if (isApplicationResource(n)) {
                    answer.add(n);
                }
            }
        }
        return answer;
    }

    /**
     * Whether the file is a resource that can be listed and downloaded, which excludes classes and JARs (camel run can
     * add both to the classpath) and META-INF files.
     */
    private static boolean isApplicationResource(String name) {
        return !name.endsWith(".class") && !name.endsWith(".jar") && !name.startsWith("META-INF/");
    }

    protected void setupSendConsole() {
        final Route send = router.route("/q/send/")
                .produces("application/json")
                .method(HttpMethod.GET).method(HttpMethod.POST)
                // need body handler to have access to the body
                .handler(BodyHandler.create(false));

        Handler<RoutingContext> handler = new Handler<RoutingContext>() {
            @Override
            public void handle(RoutingContext ctx) {
                try {
                    doSend(ctx);
                } catch (Exception e) {
                    LOG.warn("Error sending Camel message due to: " + e.getMessage(), e);
                    if (!ctx.response().ended()) {
                        ctx.response().setStatusCode(500);
                        ctx.end();
                    }
                }
            }
        };
        // use blocking handler as the task can take longer time to complete
        send.blockingHandler(handler);

        platformHttpComponent.addHttpManagementEndpoint("/q/send", "GET,POST",
                null, "application/json", null);
    }

    protected PlatformHttpPluginRegistry resolvePlatformHttpPluginRegistry() {
        return ResolverHelper.resolveMandatoryService(
                getCamelContext(),
                PlatformHttpPluginRegistry.FACTORY,
                PlatformHttpPluginRegistry.class,
                "camel-platform-http");
    }

    private static void healthCheckStatus(JsonObject jo, boolean up) {
        if (up) {
            jo.put("status", "UP");
        } else {
            jo.put("status", "DOWN");
        }
    }

    private static void healthCheckDetails(
            JsonObject jo, List<HealthCheck.Result> checks, boolean up, String level, String includeStackTrace,
            String includeData) {
        healthCheckStatus(jo, up);

        if (!checks.isEmpty()) {
            JsonArray arr = new JsonArray();
            jo.put("checks", arr);
            for (int i = 0; i < checks.size(); i++) {
                HealthCheck.Result d = checks.get(i);
                reportHealthCheck(arr, d, level, includeStackTrace, includeData);
            }
        }
    }

    private static void reportHealthCheck(
            JsonArray arr, HealthCheck.Result d, String level, String includeStackTrace, String includeData) {

        JsonObject jo = new JsonObject();
        arr.add(jo);

        jo.put("name", d.getCheck().getId());
        jo.put("status", d.getState().name());
        if (("full".equals(level) || "true".equals(includeStackTrace)) && d.getError().isPresent()) {
            // include error message in full exposure
            String msg = allCausedByErrorMessages(d.getError().get());
            jo.put("error-message", Jsoner.escape(msg));
            if ("true".equals(includeStackTrace)) {
                jo.put("error-stacktrace", Jsoner.escape(errorStackTrace(d.getError().get())));
            }
        }
        if (d.getMessage().isPresent()) {
            jo.put("message", Jsoner.escape(d.getMessage().get()));
        }
        // only include data if was enabled
        if (("true".equals(includeData)) && d.getDetails() != null && !d.getDetails().isEmpty()) {
            // lets use sorted keys
            Iterator<String> it = new TreeSet<>(d.getDetails().keySet()).iterator();
            JsonObject jo2 = new JsonObject();
            jo.put("data", jo2);
            while (it.hasNext()) {
                String k = it.next();
                Object v = d.getDetails().get(k);
                if (v == null) {
                    v = ""; // in case of null value
                }
                jo2.put(k, v);
            }
        }
    }

    private static String allCausedByErrorMessages(Throwable e) {
        StringBuilder sb = new StringBuilder();
        sb.append(e.getMessage());

        while (e.getCause() != null) {
            e = e.getCause();
            if (e.getMessage() != null) {
                sb.append("; Caused by: ");
                sb.append(ObjectHelper.classCanonicalName(e));
                sb.append(": ");
                sb.append(e.getMessage());
            }
        }

        return sb.toString();
    }

    private static String errorStackTrace(Throwable e) {
        String trace = ExceptionHelper.stackTraceToString(e);
        // because the stacktrace is printed in json we need to make it safe
        trace = trace.replace('"', '\'');
        trace = trace.replace('\t', ' ');
        trace = trace.replace(System.lineSeparator(), " ");
        return trace;
    }

    protected void setupDevConsole() {
        Route dev = router.route("/q/dev");
        dev.method(HttpMethod.GET).method(HttpMethod.POST);
        dev.produces("text/plain");
        dev.produces("application/json");
        dev.handler(BodyHandler.create(false));
        Route devSub = router.route("/q/dev/*");
        devSub.method(HttpMethod.GET).method(HttpMethod.POST);
        devSub.produces("text/plain");
        devSub.produces("application/json");
        devSub.handler(BodyHandler.create(false));

        Handler<RoutingContext> handler = new Handler<RoutingContext>() {
            @Override
            public void handle(RoutingContext ctx) {
                String acp = ctx.request().getHeader("Accept");
                int pos1 = acp != null ? acp.indexOf("html") : Integer.MAX_VALUE;
                if (pos1 == -1) {
                    pos1 = Integer.MAX_VALUE;
                }
                int pos2 = acp != null ? acp.indexOf("json") : Integer.MAX_VALUE;
                if (pos2 == -1) {
                    pos2 = Integer.MAX_VALUE;
                }
                final boolean html = pos1 < pos2;
                final boolean json = pos2 < pos1;
                final DevConsole.MediaType mediaType = json ? DevConsole.MediaType.JSON : DevConsole.MediaType.TEXT;

                ctx.response().putHeader("content-type", "text/plain;charset=utf-8");

                if (!camelContext.isDevConsole()) {
                    ctx.end("Developer Console is not enabled on CamelContext. Set camel.main.devConsoleEnabled=true in application.properties");
                    return;
                }
                DevConsoleRegistry dcr = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class);
                if (dcr == null) {
                    ctx.end("Developer Console is not included. Add camel-console to classpath.");
                    return;
                } else if (!dcr.isEnabled()) {
                    ctx.end("Developer Console is not enabled");
                    return;
                }

                String path = StringHelper.after(ctx.request().path(), "/q/dev/");
                String s = path;
                if (s != null && s.contains("/")) {
                    s = StringHelper.before(s, "/");
                }
                String id = s;

                // index/home should list each console
                if (id == null || id.isEmpty() || id.equals("index")) {
                    StringBuilder sb = new StringBuilder();
                    JsonObject root = new JsonObject();

                    dcr.stream().forEach(c -> {
                        if (json) {
                            JsonObject jo = new JsonObject();
                            jo.put("id", c.getId());
                            jo.put("displayName", c.getDisplayName());
                            jo.put("description", c.getDescription());
                            root.put(c.getId(), jo);
                        } else {
                            String link = c.getId();
                            String eol = "\n";
                            if (html) {
                                link = "<a href=\"dev/" + link + "\">" + c.getId() + "</a>";
                                eol = "<br/>\n";
                            }
                            sb.append(link).append(": ").append(c.getDescription()).append(eol);
                            // special for top in processor mode
                            if ("top".equals(c.getId())) {
                                link = link.replace("top", "top/*");
                                sb.append(link).append(": ").append("Display the top processors").append(eol);
                            }
                        }
                    });
                    if (!sb.isEmpty()) {
                        String out = sb.toString();
                        if (html) {
                            ctx.response().putHeader("content-type", "text/html");
                        }
                        ctx.end(out);
                    } else if (!root.isEmpty()) {
                        ctx.response().putHeader("content-type", "application/json");
                        String out = root.toJson();
                        ctx.end(out);
                    } else {
                        ctx.end();
                    }
                } else {
                    Map<String, Object> params = new HashMap<>();
                    ctx.queryParams().forEach(params::put);
                    if (ctx.request().method() == HttpMethod.POST) {
                        String jsonBody = ctx.body() != null ? ctx.body().asString() : null;
                        if (jsonBody != null && !jsonBody.isBlank()) {
                            try {
                                Object parsed = Jsoner.deserialize(jsonBody);
                                if (parsed instanceof JsonObject jo) {
                                    params.putAll(jo);
                                }
                            } catch (Exception e) {
                                // ignore invalid JSON
                            }
                        }
                    }
                    params.put(Exchange.HTTP_PATH, path);
                    StringBuilder sb = new StringBuilder();
                    JsonObject root = new JsonObject();

                    // sort according to index by given id
                    dcr.stream().sorted((o1, o2) -> {
                        int p1 = id.indexOf(o1.getId());
                        int p2 = id.indexOf(o2.getId());
                        return Integer.compare(p1, p2);
                    }).forEach(c -> {
                        boolean include = "all".equals(id) || c.getId().equalsIgnoreCase(id);
                        if (include && c.supportMediaType(mediaType)) {
                            Object out = c.call(mediaType, params);
                            // special if returning html
                            if (out instanceof String text && text.startsWith("<html>")) {
                                ctx.response().putHeader("content-type", "text/html");
                                sb.append(out);
                            } else if (out != null && mediaType == DevConsole.MediaType.TEXT) {
                                sb.append(c.getDisplayName()).append(":");
                                sb.append("\n\n");
                                sb.append(out);
                                sb.append("\n\n");
                            } else if (out != null && mediaType == DevConsole.MediaType.JSON) {
                                root.put(c.getId(), out);
                            }
                        }
                    });
                    if (!sb.isEmpty()) {
                        String out = sb.toString();
                        ctx.end(out);
                    } else if (!root.isEmpty()) {
                        ctx.response().putHeader("content-type", "application/json");
                        String out = root.toJson();
                        ctx.end(out);
                    } else {
                        ctx.end("Developer Console not found: " + id);
                    }
                }
            }
        };
        // use blocking handler as the task can take longer time to complete
        dev.blockingHandler(handler);
        devSub.blockingHandler(handler);

        platformHttpComponent.addHttpManagementEndpoint("/q/dev", "GET,POST", null,
                "text/plain,application/json", null);
    }

    protected void doSend(RoutingContext ctx) {
        StopWatch watch = new StopWatch();
        long timestamp = System.currentTimeMillis();

        String endpoint = ctx.request().getHeader("endpoint");
        String exchangePattern = ctx.request().getHeader("exchangePattern");
        String resultType = ctx.request().getHeader("resultType");
        String poll = ctx.request().getHeader("poll");
        String pollTimeout = ctx.request().getHeader("pollTimeout");
        final Map<String, Object> headers = new LinkedHashMap<>();
        for (var entry : ctx.request().headers()) {
            String k = entry.getKey();
            boolean exclude
                    = "endpoint".equals(k) || "exchangePattern".equals(k) || "poll".equals(k)
                            || "pollTimeout".equals(k) || "resultType".equals(k) || "Accept".equals(k)
                            || filter.applyFilterToExternalHeaders(entry.getKey(), entry.getValue(), null);
            if (!exclude) {
                headers.put(entry.getKey(), entry.getValue());
            }
        }
        final String body = ctx.body().asString();

        Exchange out = null;
        Endpoint target = null;
        if (endpoint == null) {
            List<org.apache.camel.Route> routes = camelContext.getRoutes();
            if (!routes.isEmpty()) {
                // grab endpoint from 1st route
                target = routes.get(0).getEndpoint();
            }
        } else {
            // is the endpoint a pattern or route id
            boolean scheme = endpoint.contains(":");
            boolean pattern = endpoint.endsWith("*");
            if (!scheme || pattern) {
                if (!scheme) {
                    endpoint = endpoint + "*";
                }
                String quotedEndpoint = Pattern.quote(endpoint);
                for (org.apache.camel.Route route : camelContext.getRoutes()) {
                    Endpoint e = route.getEndpoint();
                    if (EndpointHelper.matchEndpoint(camelContext, e.getEndpointUri(), quotedEndpoint)) {
                        target = e;
                        break;
                    }
                }
                if (target == null) {
                    // okay it may refer to a route id
                    for (org.apache.camel.Route route : camelContext.getRoutes()) {
                        String id = route.getRouteId();
                        Endpoint e = route.getEndpoint();
                        if (EndpointHelper.matchEndpoint(camelContext, id, quotedEndpoint)) {
                            target = e;
                            break;
                        }
                    }
                }
            } else {
                target = camelContext.getEndpoint(endpoint);
            }
        }

        JsonObject jo = new JsonObject();
        if (target != null) {
            Class<?> clazz = null;
            try {
                if (resultType != null) {
                    clazz = camelContext.getClassResolver().resolveMandatoryClass(resultType);
                    // we want the result as a specific type then make sure to use InOut
                    if (exchangePattern == null) {
                        exchangePattern = "InOut";
                    }
                }
                if (exchangePattern == null) {
                    exchangePattern = "InOnly"; // use in-only by default
                }
                final ExchangePattern mep = ExchangePattern.valueOf(exchangePattern);
                long timeout = pollTimeout != null ? Long.parseLong(pollTimeout) : DEFAULT_POLL_TIMEOUT;
                if ("true".equals(poll)) {
                    exchangePattern = "InOut"; // we want to receive the data so enable out mode
                    out = consumer.receive(target, timeout);
                } else {
                    out = producer.send(target, exchange -> {
                        exchange.setPattern(mep);
                        exchange.getMessage().setBody(body);
                        if (!headers.isEmpty()) {
                            exchange.getMessage().setHeaders(headers);
                        }
                    });
                }
                if (clazz != null && out != null) {
                    Object b = out.getMessage().getBody(clazz);
                    out.getMessage().setBody(b);
                }
            } catch (Exception e) {
                jo.put("endpoint", target.getEndpointUri());
                jo.put("exchangePattern", exchangePattern);
                jo.put("timestamp", timestamp);
                jo.put("elapsed", watch.taken());
                jo.put("status", "failed");
                jo.put("exception",
                        MessageHelper.dumpExceptionAsJSonObject(e).getMap("exception"));
            }
            if (out != null && out.getException() != null) {
                jo.put("endpoint", target.getEndpointUri());
                jo.put("exchangeId", out.getExchangeId());
                jo.put("exchangePattern", exchangePattern);
                jo.put("timestamp", timestamp);
                jo.put("elapsed", watch.taken());
                jo.put("status", "failed");
                // avoid double wrap
                jo.put("exception",
                        MessageHelper.dumpExceptionAsJSonObject(out.getException()).getMap("exception"));
            } else if (out != null && "InOut".equals(exchangePattern)) {
                jo.put("endpoint", target.getEndpointUri());
                jo.put("exchangeId", out.getExchangeId());
                jo.put("exchangePattern", exchangePattern);
                jo.put("timestamp", timestamp);
                jo.put("elapsed", watch.taken());
                jo.put("status", "success");
                // dump response and remove unwanted data
                JsonObject msg = MessageHelper.dumpAsJSonObject(out.getMessage(), false, false, true, true, true, true,
                        BODY_MAX_CHARS).getMap("message");
                msg.remove("exchangeId");
                msg.remove("exchangePattern");
                msg.remove("exchangeType");
                msg.remove("messageType");
                jo.put("message", msg);
            } else if (out != null) {
                jo.put("endpoint", target.getEndpointUri());
                jo.put("exchangeId", out.getExchangeId());
                jo.put("exchangePattern", exchangePattern);
                jo.put("timestamp", timestamp);
                jo.put("elapsed", watch.taken());
                jo.put("status", "success");
            } else {
                // timeout as there is no data
                jo.put("endpoint", target.getEndpointUri());
                jo.put("timestamp", timestamp);
                jo.put("elapsed", watch.taken());
                jo.put("status", "timeout");
            }
        } else {
            // there is no valid endpoint
            ctx.response().setStatusCode(400);
            jo.put("endpoint", endpoint);
            jo.put("exchangeId", "");
            jo.put("exchangePattern", exchangePattern);
            jo.put("timestamp", timestamp);
            jo.put("elapsed", watch.taken());
            jo.put("status", "failed");
            // avoid double wrap
            jo.put("exception",
                    MessageHelper.dumpExceptionAsJSonObject(new NoSuchEndpointException(endpoint))
                            .getMap("exception"));
        }
        ctx.end(jo.toJson());
    }

    protected void setupStartupSummary() throws Exception {
        MainHttpServerUtil.setupStartupSummary(
                camelContext,
                platformHttpComponent.getHttpManagementEndpoints(),
                (server != null ? server.getPort() : getPort()),
                configuration.isUseGlobalSslContextParameters(),
                "HTTP Management endpoints summary");
    }

}
