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

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import io.vertx.core.Handler;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServerOptions;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.handler.BodyHandler;
import org.apache.camel.CamelContext;
import org.apache.camel.component.vertx.common.VertxHelper;
import org.apache.camel.support.TempDirHelper;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class VertxPlatformHttpServerSupport {

    private static final Logger LOG = LoggerFactory.getLogger(VertxPlatformHttpServerSupport.class);

    private static final Pattern COMMA_SEPARATED_SPLIT_REGEX = Pattern.compile("\\s*,\\s*");

    private static final String DEFAULT_UPLOAD_DIR = "${java.io.tmpdir}/camel/camel-tmp-#uuid#/";

    private VertxPlatformHttpServerSupport() {
    }

    // *****************************
    //
    // Body Handler
    //
    // *****************************

    static Handler<RoutingContext> createBodyHandler(
            CamelContext camelContext, VertxPlatformHttpServerConfiguration configuration) {
        BodyHandler bodyHandler = BodyHandler.create();

        if (configuration.getMaxBodySize() != null) {
            bodyHandler.setBodyLimit(configuration.getMaxBodySize());
        }
        if (configuration.getBodyHandler().isHandleFileUploads()) {
            String dir = configuration.getBodyHandler().getUploadsDirectory();
            if (dir == null) {
                dir = DEFAULT_UPLOAD_DIR;
            }
            dir = TempDirHelper.resolveTempDir(camelContext, null, dir);
            bodyHandler.setUploadsDirectory(dir);
        }
        bodyHandler.setDeleteUploadedFilesOnEnd(configuration.getBodyHandler().isDeleteUploadedFilesOnEnd());
        bodyHandler.setMergeFormAttributes(configuration.getBodyHandler().isMergeFormAttributes());
        bodyHandler.setPreallocateBodyBuffer(configuration.getBodyHandler().isPreallocateBodyBuffer());

        if (configuration.getBodyHandler().isHandleFileUploads()) {
            LOG.debug("Vert.x HttpServer file-upload dir: {}",
                    configuration.getBodyHandler().getUploadsDirectory());
        }

        return (RoutingContext event) -> {
            event.request().resume();
            bodyHandler.handle(event);
        };
    }

    // *****************************
    //
    // CORS
    //
    // *****************************

    static Handler<RoutingContext> createCorsHandler(VertxPlatformHttpServerConfiguration configuration) {
        final VertxPlatformHttpServerConfiguration.Cors corsConfig = configuration.getCors();

        return (RoutingContext event) -> {
            final HttpServerRequest request = event.request();
            final HttpServerResponse response = event.response();
            final String origin = request.getHeader(HttpHeaders.ORIGIN);

            if (origin == null) {
                event.next();
            } else {
                final String requestedMethods = request.getHeader(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD);
                if (requestedMethods != null) {
                    processHeaders(response, HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, requestedMethods,
                            corsConfig.getMethods());
                }

                final String requestedHeaders = request.getHeader(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS);
                if (requestedHeaders != null) {
                    processHeaders(response, HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, requestedHeaders,
                            corsConfig.getHeaders());
                }

                // With no origin list configured the request origin is simply reflected back. That is the
                // standard way around the fetch spec's rule that "*" and credentials are mutually exclusive,
                // so credentials are only allowed when the operator actually named the origins.
                final boolean explicitOrigins = ObjectHelper.isNotEmpty(corsConfig.getOrigins());
                final boolean allowsOrigin = !explicitOrigins || corsConfig.getOrigins().contains(origin);
                if (allowsOrigin) {
                    response.headers().set(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin);
                    // The response body varies with the request origin, so it must not be cached against
                    // one origin and served to another.
                    response.headers().add(HttpHeaders.VARY, HttpHeaders.ORIGIN);
                    if (explicitOrigins) {
                        response.headers().set(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true");
                    }
                }

                if (ObjectHelper.isNotEmpty(corsConfig.getExposedHeaders())) {
                    response.headers().set(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS,
                            String.join(",", corsConfig.getExposedHeaders()));
                }

                if (request.method().equals(HttpMethod.OPTIONS)) {
                    if ((requestedHeaders != null || requestedMethods != null)
                            && corsConfig.getAccessControlMaxAge() != null) {
                        response.putHeader(HttpHeaders.ACCESS_CONTROL_MAX_AGE,
                                String.valueOf(corsConfig.getAccessControlMaxAge().getSeconds()));
                    }
                    response.end();
                } else {
                    event.next();
                }
            }
        };
    }

    private static void processHeaders(
            HttpServerResponse response, CharSequence header, String allowValues, Collection<String> values) {
        if (ObjectHelper.isEmpty(values)) {
            response.headers().set(header, allowValues);
        } else {
            Set<String> requestedValues = new HashSet<>();
            for (String requestedValue : COMMA_SEPARATED_SPLIT_REGEX.split(allowValues)) {
                requestedValues.add(requestedValue.toLowerCase());
            }

            String result = values.stream()
                    .filter(value -> requestedValues.contains(value.toLowerCase()))
                    .collect(Collectors.joining(","));

            if (ObjectHelper.isNotEmpty(result)) {
                response.headers().set(header, result);
            }
        }
    }

    // *****************************
    //
    // SSL
    //
    // *****************************

    static HttpServerOptions configureSSL(
            HttpServerOptions options, VertxPlatformHttpServerConfiguration configuration, CamelContext camelContext)
            throws Exception {
        final SSLContextParameters sslParameters = configuration.getSslContextParameters() != null
                ? configuration.getSslContextParameters()
                : configuration.isUseGlobalSslContextParameters() ? camelContext.getSSLContextParameters() : null;

        if (sslParameters != null) {
            VertxHelper.setupSSLOptions(camelContext, sslParameters, options);
        } else if (isGlobalSslMissing(configuration, camelContext)) {
            LOG.warn("useGlobalSslContextParameters is enabled, but there is no global SSL configuration (such as"
                     + " camel.ssl.enabled=true with a key store): the HTTP server on port {} does not use TLS.",
                    configuration.getBindPort());
        }

        return options;
    }

    /**
     * Whether TLS is asked for with useGlobalSslContextParameters, but the CamelContext has no global SSL configuration
     * and the server has none of its own, so the server does not use TLS.
     */
    static boolean isGlobalSslMissing(VertxPlatformHttpServerConfiguration configuration, CamelContext camelContext) {
        return configuration.isUseGlobalSslContextParameters()
                && configuration.getSslContextParameters() == null
                && camelContext.getSSLContextParameters() == null;
    }
}
