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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import io.vertx.core.Handler;
import io.vertx.ext.web.RoutingContext;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Processor;
import org.apache.camel.component.platform.http.PlatformHttpConstants;
import org.apache.camel.component.platform.http.PlatformHttpEndpoint;
import org.apache.camel.component.platform.http.spi.PlatformHttpConsumer;
import org.apache.camel.component.platform.http.spi.PlatformHttpEngine;
import org.apache.camel.component.platform.http.spi.PlatformHttpSecurityHandler;
import org.apache.camel.spi.annotations.JdkService;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.service.ServiceSupport;

/**
 * Implementation of the {@link PlatformHttpEngine} based on Vert.x Web.
 */
@JdkService(PlatformHttpConstants.PLATFORM_HTTP_ENGINE_FACTORY)
public class VertxPlatformHttpEngine extends ServiceSupport implements PlatformHttpEngine, CamelContextAware {

    private CamelContext camelContext;
    private List<Handler<RoutingContext>> handlers;
    private int port;

    public VertxPlatformHttpEngine() {
        this.handlers = Collections.emptyList();
    }

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    public List<Handler<RoutingContext>> getHandlers() {
        return Collections.unmodifiableList(handlers);
    }

    public void setHandlers(List<Handler<RoutingContext>> handlers) {
        if (handlers != null) {
            this.handlers = new ArrayList<>(handlers);
        }
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        // register this so we can find it
        camelContext.getRegistry().bind(PlatformHttpConstants.PLATFORM_HTTP_ENGINE_NAME, PlatformHttpEngine.class, this);
    }

    @Override
    protected void doStart() throws Exception {
        // no-op
    }

    @Override
    protected void doStop() throws Exception {
        // no-op
    }

    @Override
    public PlatformHttpConsumer createConsumer(PlatformHttpEndpoint endpoint, Processor processor) {
        return new VertxPlatformHttpConsumer(
                endpoint,
                processor,
                handlers,
                VertxPlatformHttpRouter.getRouterNameFromPort(getServerPort()));
    }

    @Override
    public PlatformHttpConsumer createConsumer(
            PlatformHttpEndpoint endpoint,
            Processor processor,
            PlatformHttpSecurityHandler securityHandler) {
        return new VertxPlatformHttpConsumer(
                endpoint,
                processor,
                handlers,
                VertxPlatformHttpRouter.getRouterNameFromPort(getServerPort()),
                securityHandler);
    }

    @Override
    public int getServerPort() {
        if (port == 0) {
            VertxPlatformHttpServer server = CamelContextHelper.findSingleByType(camelContext, VertxPlatformHttpServer.class);
            if (server != null && server.getServer() != null) {
                port = server.getServer().actualPort();
            }
            if (port == 0) {
                VertxPlatformHttpServerConfiguration config
                        = CamelContextHelper.findSingleByType(camelContext, VertxPlatformHttpServerConfiguration.class);
                if (config != null) {
                    port = config.getBindPort();
                }
            }
            if (port == 0) {
                VertxPlatformHttpRouter router
                        = CamelContextHelper.findSingleByType(camelContext, VertxPlatformHttpRouter.class);
                if (router != null && router.getServer() != null && router.getServer().getServer() != null) {
                    int actualPort = router.getServer().getServer().actualPort();
                    if (router.isManagementServer()) {
                        // not kept, as the main server can be started later, when the first route needs it
                        return actualPort;
                    }
                    port = actualPort;
                }
            }
            // When there are multiple servers (e.g., main server and management server),
            // findSingleByType returns null. In this case, look for available routers
            // registered in the registry and prefer the main server (SERVER_TYPE_SERVER)
            // over the management server (SERVER_TYPE_MANAGEMENT).
            if (port == 0) {
                Map<String, VertxPlatformHttpRouter> routers
                        = camelContext.getRegistry().findByTypeWithName(VertxPlatformHttpRouter.class);
                int fallbackPort = 0;
                for (VertxPlatformHttpRouter router : routers.values()) {
                    if (router.getServer() != null && router.getServer().getServer() != null) {
                        int actualPort = router.getServer().getServer().actualPort();
                        if (actualPort > 0) {
                            // Prefer routers marked as main server type
                            if (router.isMainServer()) {
                                port = actualPort;
                                break;
                            } else if (fallbackPort == 0 && !router.isManagementServer()) {
                                // Keep first non-management router as fallback
                                fallbackPort = actualPort;
                            } else if (fallbackPort == 0) {
                                // Last resort: use management router if nothing else available
                                fallbackPort = actualPort;
                            }
                        }
                    }
                }
                // If no main server router was found, use the fallback
                if (port == 0 && fallbackPort > 0) {
                    port = fallbackPort;
                }
            }

            if (port == 0) {
                //fallback to default
                return VertxPlatformHttpServerConfiguration.DEFAULT_BIND_PORT;
            }
        }

        return port;
    }
}
