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
package org.apache.camel.support;

import java.io.File;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.CamelContext;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.ResourceLoader;
import org.apache.camel.spi.RouteTemplateLoaderListener;
import org.apache.camel.util.FileUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Helper for working with route templates.
 */
public final class RouteTemplateHelper {

    private static final Logger LOG = LoggerFactory.getLogger(RouteTemplateHelper.class);

    private RouteTemplateHelper() {
    }

    /**
     * Loads the route template with the given template id from a given location. After the template is loaded, it is
     * automatically added to the {@link CamelContext}.
     *
     * @param  camelContext the camel context
     * @param  listener     optional listener for when a route template is being loaded
     * @param  templateId   the template id
     * @param  location     location of the route template to load as a resource such as from classpath or file system
     * @throws Exception    is thrown if any kind of error loading the route template
     */
    public static void loadRouteTemplateFromLocation(
            CamelContext camelContext, RouteTemplateLoaderListener listener,
            String templateId, String location)
            throws Exception {

        if (location == null) {
            throw new IllegalArgumentException("Location is empty");
        }

        Resource res = resolveRouteTemplateResource(camelContext, templateId, location);
        if (res == null) {
            // fallback to old behaviour
            String path = location;
            // using dot as current dir must be expanded into absolute path
            if (".".equals(path) || "file:.".equals(path)) {
                path = new File(".").getAbsolutePath();
                path = "file:" + FileUtil.onlyPath(path);
            }
            if (!path.endsWith("/")) {
                path += "/";
            }
            String target = path + templateId + ".kamelet.yaml";
            res = PluginHelper.getResourceLoader(camelContext).resolveResource(target);
        }
        try {
            if (listener != null) {
                listener.loadRouteTemplate(res);
            }
        } catch (Exception e) {
            LOG.warn("RouteTemplateLoaderListener error due to {}. This exception is ignored", e.getMessage(), e);
        }
        PluginHelper.getRoutesLoader(camelContext).loadRoutes(res);
    }

    /**
     * Finds the route template with the given template id in a given location, the same way
     * {@link #loadRouteTemplateFromLocation(CamelContext, RouteTemplateLoaderListener, String, String)} does, without
     * loading it. Shared so that tooling that reads a template ahead of loading it, such as the download of the
     * dependencies of a Kamelet in camel-jbang, finds the same resource.
     * <p/>
     * The location is a comma-separated list, searched in order. An entry is either the template file itself, when it
     * has an extension and is not a directory, or a directory holding {@code <templateId>.kamelet.yaml}. A dot (or
     * {@code file:.}) is the current directory.
     *
     * @param  camelContext the camel context
     * @param  templateId   the template id
     * @param  location     location of the route template as a resource such as from classpath or file system
     * @return              the first existing resource, or <tt>null</tt> when the location is <tt>null</tt> or none of
     *                      its entries has the route template
     * @since               4.25
     */
    public static Resource resolveRouteTemplateResource(CamelContext camelContext, String templateId, String location) {
        if (location == null) {
            return null;
        }
        final ResourceLoader resourceLoader = PluginHelper.getResourceLoader(camelContext);
        for (String path : location.split(",")) {
            // using dot as current dir must be expanded into absolute path
            if (".".equals(path) || "file:.".equals(path)) {
                path = new File(".").getAbsolutePath();
                path = "file:" + FileUtil.onlyPath(path);
            }
            String name = path;
            Resource res = null;
            // first try resource as-is if the path has an extension
            String ext = FileUtil.onlyExt(path);
            if (ext != null && !ext.isEmpty()) {
                res = resourceLoader.resolveResource(name);
            }
            if (res == null || !res.exists() || isDirectory(res)) {
                if (!path.endsWith("/")) {
                    path += "/";
                }
                name = path + templateId + ".kamelet.yaml";
                res = resourceLoader.resolveResource(name);
            }
            if (res != null && res.exists()) {
                return res;
            }
        }
        return null;
    }

    /**
     * Whether the resource is a directory on the file system. A location entry such as {@code file:/kamelets/lib-1.0}
     * has a dot in its name, so it looks like a file with an extension. It must be searched for the template file
     * rather than loaded as routes. Only {@code file} URIs can be checked; other resources are not seen as directories.
     */
    private static boolean isDirectory(Resource res) {
        try {
            URI uri = res.getURI();
            return uri != null && "file".equals(uri.getScheme()) && Files.isDirectory(Path.of(uri));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
