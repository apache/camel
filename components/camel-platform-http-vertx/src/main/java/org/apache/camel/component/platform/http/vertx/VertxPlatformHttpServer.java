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
package org.apache.camel.component.platform.http.vertx;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicReference;

import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.core.VertxOptions;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerOptions;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.StaticService;
import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.component.platform.http.PlatformHttpConstants;
import org.apache.camel.component.platform.http.vertx.auth.AuthenticationConfig;
import org.apache.camel.component.platform.http.vertx.auth.AuthenticationConfig.AuthenticationConfigEntry;
import org.apache.camel.component.platform.http.vertx.auth.Default401ErrorHandler;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServerSupport.configureSSL;
import static org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServerSupport.createBodyHandler;
import static org.apache.camel.component.platform.http.vertx.VertxPlatformHttpServerSupport.createCorsHandler;

/**
 * This class implement a basic Vert.x Web based server that can be used by the {@link VertxPlatformHttpEngine} on
 * platforms that do not provide Vert.x based http services.
 */
@ManagedResource(description = "Vert.x HTTP Server")
public class VertxPlatformHttpServer extends ServiceSupport implements CamelContextAware, StaticService {
    private static final Logger LOGGER = LoggerFactory.getLogger(VertxPlatformHttpServer.class);

    /**
     * Routing context key set when the request passed an authentication handler of the server; the consumer then
     * removes the Authorization header from the Camel message.
     */
    static final String AUTHENTICATED_BY_SERVER = VertxPlatformHttpServer.class.getName() + ".authenticated";

    private final VertxPlatformHttpServerConfiguration configuration;

    private CamelContext context;
    private ExecutorService executor;

    private boolean localVertx;
    private Vertx vertx;
    private Router router;
    private Router subRouter;
    private HttpServer server;

    public VertxPlatformHttpServer(VertxPlatformHttpServerConfiguration configuration) {
        this.configuration = configuration;
    }

    @Override
    public CamelContext getCamelContext() {
        return context;
    }

    @Override
    public void setCamelContext(CamelContext context) {
        this.context = context;
    }

    public HttpServer getServer() {
        return server;
    }

    public Vertx getVertx() {
        return vertx;
    }

    public void setVertx(Vertx vertx) {
        if (ServiceHelper.isStarted(this)) {
            throw new IllegalArgumentException("Can't set the Vertx instance after the service has been started");
        }

        this.vertx = vertx;
        this.localVertx = false;
    }

    @Override
    protected void doInit() throws Exception {
        // we can only optimize to lookup existing vertx instance at init phase
        vertx = lookupVertx();
        if (vertx != null) {
            LOGGER.info("Found Vert.x instance in registry: {}", vertx);
        }
    }

    @Override
    protected void doStart() throws Exception {
        initializeServer();
        startServer();
    }

    @Override
    protected void doStop() throws Exception {
        stopServer();
        stopVertx();

        if (this.executor != null) {
            this.context.getExecutorServiceManager().shutdown(this.executor);
            this.executor = null;
        }
    }

    @ManagedAttribute(description = "HTTP port number (actual)")
    public int getPort() {
        if (server != null) {
            return server.actualPort();
        }
        return configuration.getBindPort();
    }

    @ManagedAttribute(description = "HTTP port number (configured)")
    public int getConfigurationPort() {
        return configuration.getBindPort();
    }

    @ManagedAttribute(description = "HTTP hostname")
    public String getHost() {
        return configuration.getBindHost();
    }

    @ManagedAttribute(description = "HTTP context-path")
    public String getPath() {
        return configuration.getPath();
    }

    @ManagedAttribute(description = "HTTP maximum HTTP body size")
    public Long getMaxBodySize() {
        return configuration.getMaxBodySize();
    }

    @ManagedAttribute(description = "Should SSL be used from global SSL configuration")
    public boolean isUseGlobalSslContextParameters() {
        return configuration.isUseGlobalSslContextParameters();
    }

    /**
     * The scheme the server is reached with: https when SSL is configured (by the same rule as the server setup), or
     * http.
     */
    @ManagedAttribute(description = "HTTP scheme (http or https)")
    public String getScheme() {
        boolean ssl = configuration.getSslContextParameters() != null
                || configuration.isUseGlobalSslContextParameters() && context != null
                        && context.getSSLContextParameters() != null;
        return ssl ? "https" : "http";
    }

    // *******************************
    //
    // Helpers
    //
    // *******************************

    protected Vertx lookupVertx() {
        return CamelContextHelper.findSingleByType(context, Vertx.class);
    }

    protected Vertx createVertxInstance() {
        VertxOptions options = CamelContextHelper.findSingleByType(context, VertxOptions.class);
        if (options == null) {
            options = new VertxOptions();
        }

        return Vertx.vertx(options);
    }

    protected void initializeServer() {
        if (vertx == null) {
            vertx = lookupVertx();
            if (vertx == null) {
                LOGGER.debug("Creating new Vert.x instance");
                vertx = createVertxInstance();
                localVertx = true;
            }
        }

        this.router = Router.router(vertx);
        this.subRouter = Router.router(vertx);

        if (configuration.getCors().isEnabled()) {
            subRouter.route().handler(createCorsHandler(configuration));
        }

        if (configuration.getSessionConfig().isEnabled()) {
            subRouter.route().handler(
                    configuration.getSessionConfig().createSessionHandler(vertx));
        }

        AuthenticationConfig authenticationConfig = configuration.getAuthenticationConfig();
        if (authenticationConfig.isEnabled()) {
            router.errorHandler(401, new Default401ErrorHandler());
            addAuthenticationHandlersStartingFromMoreSpecificPaths(authenticationConfig);
        }

        router.route(configuration.getPath() + "*").subRouter(subRouter);

        String routerName = VertxPlatformHttpRouter.getRouterNameFromPort(configuration.getPort());
        String serverType = configuration.getServerType();
        context.getRegistry().bind(
                routerName,
                new VertxPlatformHttpRouter(this, vertx, subRouter, routerName, serverType) {
                    @Override
                    public Handler<RoutingContext> bodyHandler() {
                        return createBodyHandler(getCamelContext(), configuration);
                    }
                });
    }

    protected void startServer() throws Exception {
        HttpServerOptions options = new HttpServerOptions();

        configureSSL(options, configuration, context);

        executor = context.getExecutorServiceManager().newSingleThreadExecutor(this, "platform-http-service");
        server = vertx.createHttpServer(options);

        // the result of listen is handled on a Vert.x thread: an exception thrown there does not reach this thread,
        // so keep the failure and throw it from here, or the server (and the CamelContext) starts with nothing listening
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CompletableFuture.runAsync(
                () -> {
                    CountDownLatch latch = new CountDownLatch(1);
                    server.requestHandler(router).listen(configuration.getBindPort(), configuration.getBindHost())
                            .onComplete(result -> {
                                try {
                                    if (result.failed()) {
                                        failure.set(result.cause());
                                    } else {
                                        LOGGER.info("Vert.x HttpServer started on {}:{}", configuration.getBindHost(),
                                                server.actualPort());
                                    }
                                } finally {
                                    latch.countDown();
                                }
                            });

                    try {
                        latch.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new RuntimeException(e);
                    }
                },
                executor).toCompletableFuture().join();

        Throwable cause = failure.get();
        if (cause != null) {
            throw new RuntimeCamelException(
                    "Failed to start Vert.x HttpServer on " + configuration.getBindHost() + ":" + configuration.getBindPort()
                                            + ", reason: " + cause,
                    cause);
        }
    }

    protected void stopServer() {
        if (this.server == null) {
            return;
        }

        try {
            CompletableFuture.runAsync(
                    () -> {
                        CountDownLatch latch = new CountDownLatch(1);

                        // remove the platform-http component
                        context.removeComponent(PlatformHttpConstants.PLATFORM_HTTP_COMPONENT_NAME);

                        server.close().onComplete(result -> {
                            try {
                                if (result.failed()) {
                                    LOGGER.warn("Failed to close Vert.x HttpServer reason: {}",
                                            result.cause().getMessage());

                                    throw new RuntimeException(result.cause());
                                }

                                LOGGER.info("Vert.x HttpServer stopped");
                            } finally {
                                latch.countDown();
                            }
                        });

                        try {
                            latch.await();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new RuntimeException(e);
                        }
                    },
                    executor).toCompletableFuture().join();
        } finally {
            this.server = null;
        }
    }

    protected void stopVertx() {
        if (this.vertx == null || !this.localVertx) {
            return;
        }

        try {
            CompletableFuture.runAsync(
                    () -> {
                        CountDownLatch latch = new CountDownLatch(1);

                        vertx.close().onComplete(result -> {
                            try {
                                if (result.failed()) {
                                    LOGGER.warn("Failed to close Vert.x reason: {}",
                                            result.cause().getMessage());

                                    throw new RuntimeException(result.cause());
                                }

                                LOGGER.debug("Vert.x stopped");
                            } finally {
                                latch.countDown();
                            }
                        });

                        try {
                            latch.await();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new RuntimeException(e);
                        }
                    },
                    executor).toCompletableFuture().join();
        } finally {
            this.vertx = null;
            this.localVertx = false;
        }
    }

    private void addAuthenticationHandlersStartingFromMoreSpecificPaths(AuthenticationConfig authenticationConfig) {
        authenticationConfig.getEntries()
                .stream()
                .sorted(this::compareUrlPathsSpecificity)
                .forEach(entry -> subRouter.route(entry.getPath())
                        .handler(entry.createAuthenticationHandler(vertx))
                        .handler(VertxPlatformHttpServer::markAuthenticated));
    }

    private static void markAuthenticated(RoutingContext ctx) {
        // the request passed the authentication handler: the credential it carried has been checked
        ctx.put(AUTHENTICATED_BY_SERVER, Boolean.TRUE);
        ctx.next();
    }

    private int compareUrlPathsSpecificity(AuthenticationConfigEntry entry1, AuthenticationConfigEntry entry2) {
        long entry1PathLength = entry1.getPath().chars().filter(ch -> ch == '/').count();
        long entry2PathLength = entry2.getPath().chars().filter(ch -> ch == '/').count();
        if (entry1PathLength == entry2PathLength) {
            if (entry1.getPath().endsWith("*")) {
                return 1;
            }
            if (entry2.getPath().endsWith("*")) {
                return -1;
            }
        }
        return (int) (entry2PathLength - entry1PathLength);
    }
}
