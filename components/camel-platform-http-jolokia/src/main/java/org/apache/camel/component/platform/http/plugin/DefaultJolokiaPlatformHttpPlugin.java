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
package org.apache.camel.component.platform.http.plugin;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import javax.management.RuntimeMBeanException;

import io.vertx.core.Handler;
import io.vertx.core.MultiMap;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.impl.Utils;
import org.apache.camel.CamelContext;
import org.apache.camel.spi.annotations.JdkService;
import org.apache.camel.support.ObjectHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ReflectionHelper;
import org.jolokia.core.api.LogHandler;
import org.jolokia.server.core.config.ConfigKey;
import org.jolokia.server.core.config.Configuration;
import org.jolokia.server.core.config.StaticConfiguration;
import org.jolokia.server.core.http.HttpRequestHandler;
import org.jolokia.server.core.request.BaseRequestHandler;
import org.jolokia.server.core.request.ProcessingParameters;
import org.jolokia.server.core.restrictor.AllowAllRestrictor;
import org.jolokia.server.core.restrictor.DenyAllRestrictor;
import org.jolokia.server.core.restrictor.RestrictorFactory;
import org.jolokia.server.core.service.JolokiaServiceManagerFactory;
import org.jolokia.server.core.service.api.JolokiaContext;
import org.jolokia.server.core.service.api.JolokiaServiceManager;
import org.jolokia.server.core.service.api.Restrictor;
import org.jolokia.server.core.util.NetworkUtil;
import org.jolokia.service.jmx.LocalRequestHandler;
import org.jolokia.service.serializer.JolokiaSerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@JdkService("platform-http/" + JolokiaPlatformHttpPlugin.NAME)
public class DefaultJolokiaPlatformHttpPlugin extends ServiceSupport implements JolokiaPlatformHttpPlugin {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultJolokiaPlatformHttpPlugin.class);

    private CamelContext camelContext;
    private final JolokiaServiceManager serviceManager;
    private final LogHandler jolokiaLogHandler;
    private final Configuration config;
    private final Restrictor restrictor;
    private JolokiaContext jolokiaContext;
    private HttpRequestHandler requestHandler;
    private Handler<RoutingContext> handler;

    public DefaultJolokiaPlatformHttpPlugin() {
        config = new StaticConfiguration(ConfigKey.AGENT_ID, NetworkUtil.getAgentId(hashCode(), "vertx"));
        jolokiaLogHandler = new JolokiaLogHandler(LOG);
        restrictor = createRestrictor(config.getConfig(ConfigKey.POLICY_LOCATION));

        serviceManager = JolokiaServiceManagerFactory.createJolokiaServiceManager(
                config,
                jolokiaLogHandler,
                restrictor);
        serviceManager.addService(new JolokiaSerializer());
        serviceManager.addService(new LocalRequestHandler(1));

        LOG.info("Creating DefaultJolokiaPlatformHttpPlugin with Restrictor: {}", restrictor);
    }

    @Override
    public void doStart() {
        jolokiaContext = serviceManager.start();
        requestHandler
                = new HttpRequestHandler(jolokiaContext, restrictor, config.getSecurityDetails().isAuthenticationEnabled());
        handler = createVertxHandler();
    }

    @Override
    public void doStop() {
        if (serviceManager != null) {
            serviceManager.stop();
        }
    }

    @Override
    public Object getHandler() {
        return handler;
    }

    public HttpRequestHandler getJolokiaRequestHandler() {
        return requestHandler;
    }

    private Restrictor createRestrictor(String pLocation) {
        try {
            var restrictor = RestrictorFactory.lookupPolicyRestrictor(pLocation);
            if (restrictor != null) {
                LOG.info("Using access restrictor: " + pLocation);
                return restrictor;
            } else {
                LOG.warn("No access restrictor found at: " + pLocation + ", access to all MBeans is allowed." +
                         " Mind that this is an unsecure and dangerous configuration that you may only want to use for development environments."
                         +
                         " NEVER use this in a production environment as it would expose sensitive information with no authentication"
                         + " and is a potential vector of remote attacks.");
                return new AllowAllRestrictor();
            }
        } catch (IOException e) {
            LOG.error("Error while accessing access restrictor: at " + pLocation +
                      ". Denying all access to MBeans for security reasons. Exception: " + e,
                    e);
            return new DenyAllRestrictor();
        }
    }

    @Override
    public String getId() {
        return NAME;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    private record JolokiaLogHandler(Logger log) implements LogHandler {

        @Override
        public void debug(String message) {
            log.debug(message);
        }

        @Override
        public void info(String message) {
            log.info(message);
        }

        @Override
        public void error(String message, Throwable t) {
            log.error(message, t);
        }

        @Override
        public boolean isDebug() {
            return log.isDebugEnabled();
        }
    }

    /**
     * This method uses reflection to invoke the Jolokia HttpRequestHandler because its shading JSon library which at
     * runtime causes NoSuchMethodError due to JSONObject has been shaded into a different package.
     */
    private Handler<RoutingContext> createVertxHandler() {
        return routingContext -> {
            HttpServerRequest req = routingContext.request();
            String remainingPath = Utils.pathOffset(req.path(), routingContext);

            Object json = null;
            int status = 200;
            try {
                requestHandler.checkAccess(req.scheme(), req.remoteAddress().host(),
                        new String[] { req.remoteAddress().host() }, getOriginOrReferer(req), null);
                ProcessingParameters parameters
                        = BaseRequestHandler.getProcessingParameter(jolokiaContext, getParams(req.params()));
                if (req.method() == HttpMethod.GET) {
                    Method m = ReflectionHelper.findMethod(requestHandler.getClass(), "handleGetRequest", String.class,
                            String.class, ProcessingParameters.class);
                    if (m != null) {
                        json = ObjectHelper.invokeMethodSafe(m, requestHandler, req.uri(), remainingPath, parameters);
                    }
                } else {
                    if (routingContext.body() == null) {
                        throw new IllegalArgumentException("Missing body");
                    }
                    InputStream inputStream = new ByteArrayInputStream(routingContext.body().buffer().getBytes());
                    Method m = ReflectionHelper.findMethod(requestHandler.getClass(), "handlePostRequest", String.class,
                            InputStream.class, String.class, ProcessingParameters.class);
                    if (m != null) {
                        json = ObjectHelper.invokeMethodSafe(m, requestHandler, req.uri(), inputStream,
                                StandardCharsets.UTF_8.name(), parameters);
                    }
                }
            } catch (Throwable exp) {
                status = 500;
                try {
                    Method m = ReflectionHelper.findMethod(requestHandler.getClass(), "handleThrowable", Throwable.class);
                    if (m != null) {
                        json = ObjectHelper.invokeMethodSafe(m, requestHandler, exp instanceof RuntimeMBeanException rmbe
                                ? rmbe.getTargetException() : exp);
                    }
                } catch (Exception e) {
                    // ignore
                }
            } finally {
                if (json == null) {
                    try {
                        Method m = ReflectionHelper.findMethod(requestHandler.getClass(), "handleThrowable", Throwable.class);
                        if (m != null) {
                            json = ObjectHelper.invokeMethodSafe(m, requestHandler,
                                    new Exception("Internal error while handling an exception"));
                        }
                    } catch (Exception e) {
                        // ignore
                    }
                }

                // convert data to string
                if (json != null) {
                    try {
                        Method m = ReflectionHelper.findMethod(json.getClass(), "toJSONString");
                        if (m != null) {
                            json = ObjectHelper.invokeMethodSafe(m, json);
                        }
                    } catch (Exception e) {
                        // ignore
                    }
                }
                String data = json != null ? json.toString() : "";

                routingContext.response()
                        .setStatusCode(status)
                        .putHeader(HttpHeaders.CONTENT_TYPE, "application/json")
                        .end(data);
            }
        };
    }

    private Map<String, String[]> getParams(MultiMap params) {
        Map<String, String[]> response = new HashMap<>();
        for (String name : params.names()) {
            response.put(name, params.getAll(name).toArray(new String[0]));
        }
        // this handler always answers with JSON, so raw responses (Jolokia 2.7) are not supported
        response.remove(ConfigKey.RAW_DATA.getKeyValue());
        response.remove(ConfigKey.RAW_DATA_FILENAME.getKeyValue());
        return response;
    }

    private String getOriginOrReferer(HttpServerRequest req) {
        String origin = req.getHeader(HttpHeaders.ORIGIN);
        if (origin == null) {
            origin = req.getHeader(HttpHeaders.REFERER);
        }
        return origin != null ? origin.replaceAll("[\\n\\r]*", "") : "";
    }

}
