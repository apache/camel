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

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.LinkedHashSet;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;

import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.MimeMapping;
import io.vertx.ext.web.Route;
import io.vertx.ext.web.RoutingContext;
import org.apache.camel.CamelContext;
import org.apache.camel.component.platform.http.PlatformHttpComponent;
import org.apache.camel.component.platform.http.vertx.VertxPlatformHttpRouter;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Serves Swagger UI at {@value #OPENAPI_UI_PATH} for exploring REST DSL OpenAPI documents.
 * <p>
 * The assets come from the {@code org.webjars:swagger-ui} webjar, which is looked up with the application context class
 * loader of the CamelContext first: with camel run, the webjar is downloaded into a class loader that the class loader
 * of this module does not see (CAMEL-28785).
 */
final class OpenApiUiSupport {

    static final String OPENAPI_UI_PATH = "/q/openapi";
    static final String DEFAULT_SPEC_PATH = "/q/openapi.json";
    static final String SWAGGER_UI_POM_PROPERTIES = "META-INF/maven/org.webjars/swagger-ui/pom.properties";

    private static final Logger LOG = LoggerFactory.getLogger(OpenApiUiSupport.class);
    private static final String WEBJARS_PATH = OPENAPI_UI_PATH + "/webjars/";
    // the name of an asset: path segments of letters, digits, dot, dash and underscore, which cannot leave the webjar
    private static final Pattern ASSET_NAME
            = Pattern.compile("[A-Za-z0-9_\\-][A-Za-z0-9_.\\-]*(/[A-Za-z0-9_\\-][A-Za-z0-9_.\\-]*)*");

    /**
     * The swagger-ui webjar: the class loader that has it, and the directory of its assets.
     */
    record SwaggerUiWebjar(ClassLoader classLoader, String version) {

        String assetsRoot() {
            return "META-INF/resources/webjars/swagger-ui/" + version + "/";
        }
    }

    private OpenApiUiSupport() {
    }

    static void setup(
            VertxPlatformHttpRouter router, PlatformHttpComponent platformHttpComponent, CamelContext camelContext,
            String specPath) {
        ObjectHelper.notNull(router, "router");
        ObjectHelper.notNull(platformHttpComponent, "platformHttpComponent");
        String spec = normalizeSpecPath(specPath);

        SwaggerUiWebjar webjar = resolveSwaggerUiWebjar(camelContext);
        LOG.debug("Serving Swagger UI {} at {}", webjar.version(), OPENAPI_UI_PATH);

        Route assetsRoute = router.route(WEBJARS_PATH + "*");
        assetsRoute.method(HttpMethod.GET);
        // reading from the class loader (a JAR) is blocking
        assetsRoute.blockingHandler(ctx -> serveAsset(ctx, webjar), false);

        String html = buildIndexHtml(spec);

        Route ui = router.route(OPENAPI_UI_PATH);
        ui.method(HttpMethod.GET);
        ui.handler(ctx -> {
            ctx.response().putHeader("content-type", "text/html;charset=utf-8");
            ctx.end(html);
        });

        Route uiSlash = router.route(OPENAPI_UI_PATH + "/");
        uiSlash.method(HttpMethod.GET);
        uiSlash.handler(ctx -> {
            ctx.response().putHeader("content-type", "text/html;charset=utf-8");
            ctx.end(html);
        });

        platformHttpComponent.addHttpManagementEndpoint(OPENAPI_UI_PATH, "GET", null, "text/html", null);
    }

    private static String buildIndexHtml(String specPath) {
        String prefix = OPENAPI_UI_PATH + "/webjars";
        String escapedSpecPath = escapeForJavaScriptString(specPath);
        return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                  <meta charset="UTF-8"/>
                  <title>Camel OpenAPI</title>
                  <link rel="stylesheet" href="%s/swagger-ui.css"/>
                </head>
                <body>
                <div id="swagger-ui"></div>
                <script src="%s/swagger-ui-bundle.js"></script>
                <script src="%s/swagger-ui-standalone-preset.js"></script>
                <script>
                window.onload = function () {
                  window.ui = SwaggerUIBundle({
                    url: "%s",
                    dom_id: '#swagger-ui',
                    deepLinking: true,
                    presets: [SwaggerUIBundle.presets.apis, SwaggerUIStandalonePreset],
                    layout: "StandaloneLayout"
                  });
                };
                </script>
                </body>
                </html>
                """.formatted(prefix, prefix, prefix, escapedSpecPath);
    }

    static String normalizeSpecPath(String specPath) {
        String spec = ObjectHelper.isNotEmpty(specPath) ? specPath : DEFAULT_SPEC_PATH;
        if (spec.startsWith("http://") || spec.startsWith("https://")) {
            return spec;
        }
        if (!spec.startsWith("/")) {
            spec = "/" + spec;
        }
        return spec;
    }

    static String escapeForJavaScriptString(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("'", "\\'")
                .replace("<", "\\u003c")
                .replace(">", "\\u003e")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
    }

    /**
     * Finds the swagger-ui webjar with the application context class loader of the CamelContext, the thread context
     * class loader and the class loader of this module, in this order.
     *
     * @throws IllegalStateException when none of them has the webjar
     */
    static SwaggerUiWebjar resolveSwaggerUiWebjar(CamelContext camelContext) {
        for (ClassLoader classLoader : classLoaders(camelContext)) {
            try (InputStream is = classLoader.getResourceAsStream(SWAGGER_UI_POM_PROPERTIES)) {
                if (is != null) {
                    Properties properties = new Properties();
                    properties.load(is);
                    String version = properties.getProperty("version");
                    if (version != null && !version.isBlank()) {
                        return new SwaggerUiWebjar(classLoader, version.trim());
                    }
                }
            } catch (IOException e) {
                LOG.debug("Error reading {} due to: {}. This exception is ignored.", SWAGGER_UI_POM_PROPERTIES,
                        e.getMessage(), e);
            }
        }
        throw new IllegalStateException(
                "Swagger UI at " + OPENAPI_UI_PATH + " needs the org.webjars:swagger-ui webjar, which is not on the"
                                        + " classpath. Add the org.webjars:swagger-ui dependency, or turn off"
                                        + " camel.management.openapiUiEnabled.");
    }

    private static Set<ClassLoader> classLoaders(CamelContext camelContext) {
        Set<ClassLoader> answer = new LinkedHashSet<>();
        if (camelContext != null && camelContext.getApplicationContextClassLoader() != null) {
            answer.add(camelContext.getApplicationContextClassLoader());
        }
        if (Thread.currentThread().getContextClassLoader() != null) {
            answer.add(Thread.currentThread().getContextClassLoader());
        }
        answer.add(OpenApiUiSupport.class.getClassLoader());
        return answer;
    }

    /**
     * The name of the asset a request asks for, such as {@code swagger-ui.css}, or null when the path is not the name
     * of an asset of the webjar, such as one with {@code ..}.
     */
    static String assetName(String path) {
        if (path == null || !path.startsWith(WEBJARS_PATH)) {
            return null;
        }
        String name = path.substring(WEBJARS_PATH.length());
        if (name.contains("..") || !ASSET_NAME.matcher(name).matches()) {
            return null;
        }
        return name;
    }

    private static void serveAsset(RoutingContext ctx, SwaggerUiWebjar webjar) {
        String name = assetName(ctx.normalizedPath());
        URL url = name != null ? webjar.classLoader().getResource(webjar.assetsRoot() + name) : null;
        if (url == null) {
            ctx.response().setStatusCode(404).end();
            return;
        }
        byte[] data;
        try (InputStream is = url.openStream()) {
            data = is.readAllBytes();
        } catch (IOException e) {
            LOG.debug("Error reading Swagger UI asset {} due to: {}", name, e.getMessage(), e);
            ctx.response().setStatusCode(500).end();
            return;
        }
        ctx.response().putHeader("content-type", contentType(name));
        ctx.end(Buffer.buffer(data));
    }

    static String contentType(String name) {
        String type = MimeMapping.mimeTypeForFilename(name);
        if (type == null) {
            return "application/octet-stream";
        }
        if (type.startsWith("text/") || type.equals("application/javascript") || type.equals("application/json")) {
            return type + ";charset=utf-8";
        }
        return type;
    }
}
