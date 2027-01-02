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
package org.apache.camel.impl;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.ErrorHandlerFactory;
import org.apache.camel.NamedNode;
import org.apache.camel.model.BeanFactoryDefinition;
import org.apache.camel.model.DataFormatDefinition;
import org.apache.camel.model.ErrorHandlerDefinition;
import org.apache.camel.model.Model;
import org.apache.camel.model.OnExceptionDefinition;
import org.apache.camel.model.ProcessorDefinition;
import org.apache.camel.model.RouteConfigurationDefinition;
import org.apache.camel.model.RouteConfigurationsDefinition;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.RouteTemplateDefinition;
import org.apache.camel.model.RouteTemplatesDefinition;
import org.apache.camel.model.RoutesDefinition;
import org.apache.camel.model.errorhandler.ErrorHandlerHelper;
import org.apache.camel.model.rest.RestConfigurationDefinition;
import org.apache.camel.model.rest.RestDefinition;
import org.apache.camel.model.rest.RestsDefinition;
import org.apache.camel.spi.DumpRoutesStrategy;
import org.apache.camel.spi.ModelDumpLine;
import org.apache.camel.spi.ModelToJavaDumper;
import org.apache.camel.spi.ModelToStructureDumper;
import org.apache.camel.spi.ModelToXMLDumper;
import org.apache.camel.spi.ModelToYAMLDumper;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.RouteDiagramDumper;
import org.apache.camel.spi.RouteTopologyDumper;
import org.apache.camel.spi.annotations.JdkService;
import org.apache.camel.support.LoggerHelper;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.ResourceSupport;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.support.LoggerHelper.extractSourceLocationLineNumber;
import static org.apache.camel.support.LoggerHelper.stripSourceLocationLineNumber;

/**
 * Default {@link DumpRoutesStrategy} that dumps the routes to standard logger.
 */
@JdkService("default-" + DumpRoutesStrategy.FACTORY)
public class DefaultDumpRoutesStrategy extends ServiceSupport implements DumpRoutesStrategy, CamelContextAware {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultDumpRoutesStrategy.class);
    private static final String DIVIDER = "--------------------------------------------------------------------------------";

    private final AtomicInteger counter = new AtomicInteger();
    private CamelContext camelContext;

    private String include = "routes";
    private boolean resolvePlaceholders = true;
    private boolean uriAsParameters;
    private boolean generatedIds = true;
    private boolean log = true;
    private String output;
    private String outputFileName;
    private boolean topology = true;
    private boolean topologyExternal = true;
    private boolean errors;

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    public String getInclude() {
        return include;
    }

    public void setInclude(String include) {
        this.include = include;
    }

    public boolean isResolvePlaceholders() {
        return resolvePlaceholders;
    }

    public void setResolvePlaceholders(boolean resolvePlaceholders) {
        this.resolvePlaceholders = resolvePlaceholders;
    }

    public boolean isGeneratedIds() {
        return generatedIds;
    }

    public void setGeneratedIds(boolean generatedIds) {
        this.generatedIds = generatedIds;
    }

    public boolean isLog() {
        return log;
    }

    public void setLog(boolean log) {
        this.log = log;
    }

    public String getOutput() {
        return output;
    }

    public void setOutput(String output) {
        String name = FileUtil.stripPath(output);
        if (name != null && name.contains(".")) {
            outputFileName = name;
            this.output = FileUtil.onlyPath(output);
            if (this.output == null || this.output.isEmpty()) {
                this.output = ".";
            }
        } else {
            // a directory starts a fresh directory output, so forget a file name from a previous setOutput
            outputFileName = null;
            this.output = output;
        }
    }

    public boolean isUriAsParameters() {
        return uriAsParameters;
    }

    public void setUriAsParameters(boolean uriAsParameters) {
        this.uriAsParameters = uriAsParameters;
    }

    public boolean isTopology() {
        return topology;
    }

    public void setTopology(boolean topology) {
        this.topology = topology;
    }

    public boolean isTopologyExternal() {
        return topologyExternal;
    }

    public void setTopologyExternal(boolean topologyExternal) {
        this.topologyExternal = topologyExternal;
    }

    @Override
    public boolean isErrors() {
        return errors;
    }

    @Override
    public void setErrors(boolean errors) {
        this.errors = errors;
    }

    @Override
    public void dumpRoutes(String format) {
        if ("yaml".equalsIgnoreCase(format)) {
            doDumpRoutesAsYaml(camelContext);
        } else if ("xml".equalsIgnoreCase(format)) {
            doDumpRoutesAsXml(camelContext);
        } else if ("java".equalsIgnoreCase(format)) {
            doDumpRoutesAsJava(camelContext);
        } else if ("json".equalsIgnoreCase(format)) {
            doDumpRoutesStructureAsJSon(camelContext);
        } else if ("png".equalsIgnoreCase(format)) {
            doDumpRoutesDiagram(camelContext);
        }
    }

    private boolean shouldInclude(String entity) {
        return include.contains("*") || include.contains("all") || include.contains(entity);
    }

    private void doDumpRoutesDiagram(CamelContext camelContext) {
        String name = outputFileName;
        String folder = output;
        if (name == null && folder == null) {
            name = "camel-route-diagrams.png";
        }

        RouteDiagramDumper dumper = PluginHelper.getRouteDiagramDumper(camelContext);
        try {
            // use include option as filter
            String filter = "*";
            if (!"routes".equals(include)) {
                filter = include;
            }
            if (name != null) {
                if (log) {
                    LOG.info("Dumping route diagrams as PNG to file: {}", name);
                }
                dumper.dumpRoutesToFile(filter, RouteDiagramDumper.Theme.LIGHT, errors, new File(name));
            } else {
                if (log) {
                    LOG.info("Dumping route diagrams as PNG files to folder: {}", folder);
                }
                dumper.dumpRoutesToFolder(filter, RouteDiagramDumper.Theme.LIGHT, errors, new File(folder));
            }
            if (topology) {
                if (log) {
                    LOG.info("Dumping route topology diagram as PNG to folder: {}", folder != null ? folder : ".");
                }
                dumper.dumpTopologyToFolder(RouteDiagramDumper.Theme.LIGHT, topologyExternal, errors,
                        new File(folder != null ? folder : "."));
            }
        } catch (IOException e) {
            LOG.warn("Error dumping routes diagrams. This exception is ignored.", e);
        }
    }

    protected void doDumpRoutesStructureAsJSon(CamelContext camelContext) {
        ModelToStructureDumper dumper = PluginHelper.getModelToStructureDumper(getCamelContext());
        final DummyResource dummy = new DummyResource(null, null);
        final Model model = camelContext.getCamelContextExtension().getContextPlugin(Model.class);
        final Set<String> files = new HashSet<>();

        int size = model.getRouteDefinitions().size();
        if (size > 0) {
            Map<Resource, RoutesDefinition> groups = new LinkedHashMap<>();
            for (RouteDefinition route : model.getRouteDefinitions()) {
                if ((route.isRest() != null && route.isRest()) || (route.isTemplate() != null && route.isTemplate())) {
                    // skip routes that are rest/templates
                    continue;
                }
                Resource res = route.getResource();
                if (res == null) {
                    res = dummy;
                }
                RoutesDefinition routes = groups.computeIfAbsent(res, resource -> new RoutesDefinition());
                routes.getRoutes().add(route);
            }
            StringBuilder sbLog = new StringBuilder();
            for (Map.Entry<Resource, RoutesDefinition> entry : groups.entrySet()) {
                RoutesDefinition def = entry.getValue();
                Resource resource = entry.getKey();

                StringBuilder sbLocal = new StringBuilder();
                doDumpStructureJSon(camelContext, def, resource == dummy ? null : resource, dumper, "routes", sbLocal, sbLog);
                // dump each resource into its own file
                doDumpToDirectory(resource, sbLocal, "route-structure", "json", files);
            }
            if (!sbLog.isEmpty() && log) {
                LOG.info("Dumping {} route structure as JSon", size);
                LOG.info("{}", sbLog);
            }
        }
        if (topology) {
            doDumpTopologyAsJSon(camelContext);
        }

    }

    /**
     * Dumps the inter-route topology (nodes, edges and optionally external endpoints) as a single
     * {@code route-topology.json} file in the configured output directory. This mirrors the JSON shape produced by the
     * {@code route-topology} developer console (minus live metrics, which are not available at dump time). The file is
     * always written (with empty {@code nodes}/{@code edges} arrays if there are no routes) as long as an output
     * directory and a dumper are available, so its presence signals that the whole route-structure dump (which always
     * runs first) has completed.
     */
    protected void doDumpTopologyAsJSon(CamelContext camelContext) {
        if (output == null) {
            // unlike route-structure dumping, topology has no console/log-only mode: it is only ever written
            // as a file, so without an output directory there is nowhere to put it
            return;
        }

        RouteTopologyDumper dumper = PluginHelper.getRouteTopologyDumper(camelContext);
        if (dumper == null) {
            LOG.warn("Cannot dump route topology as JSon as there is no RouteTopologyDumper available");
            return;
        }

        RouteTopologyDumper.TopologyResult result = dumper.dumpTopology(camelContext);
        if (result.nodes().isEmpty() && log) {
            LOG.info("Dumping route topology JSon as there are no routes to connect");
        }

        // always write the file, even with empty nodes/edges: its presence is how callers (e.g. camel-jbang)
        // distinguish "the dump ran and there are genuinely no routes" from "the dump never completed"
        JsonObject root = new JsonObject();

        JsonArray nodesArr = new JsonArray();
        for (RouteTopologyDumper.TopologyNode node : result.nodes()) {
            JsonObject jo = new JsonObject();
            jo.put("routeId", node.routeId());
            if (node.description() != null) {
                jo.put("description", node.description());
            }
            jo.put("from", node.from());
            jo.put("fromScheme", node.fromScheme());
            jo.put("nodeType", node.nodeType());
            nodesArr.add(jo);
        }
        root.put("nodes", nodesArr);

        JsonArray edgesArr = new JsonArray();
        for (RouteTopologyDumper.TopologyEdge edge : result.edges()) {
            JsonObject jo = new JsonObject();
            jo.put("fromRouteId", edge.fromRouteId());
            jo.put("toRouteId", edge.toRouteId());
            jo.put("endpoint", edge.endpoint());
            jo.put("connectionType", edge.connectionType());
            jo.put("kind", edge.kind());
            if (edge.via() != null) {
                jo.put("via", edge.via());
            }
            if (edge.handling() != null) {
                jo.put("handling", edge.handling());
            }
            jo.put("reply", edge.reply());
            edgesArr.add(jo);
        }
        root.put("edges", edgesArr);

        if (topologyExternal && !result.externalEndpoints().isEmpty()) {
            JsonArray extArr = new JsonArray();
            for (RouteTopologyDumper.TopologyExternalEndpoint ep : result.externalEndpoints()) {
                JsonObject jo = new JsonObject();
                jo.put("id", ep.id());
                jo.put("uri", ep.uri());
                jo.put("scheme", ep.scheme());
                jo.put("direction", ep.direction());
                jo.put("routeId", ep.routeId());
                if (ep.description() != null) {
                    jo.put("description", ep.description());
                }
                if (ep.poll()) {
                    jo.put("poll", true);
                }
                extArr.add(jo);
            }
            root.put("externalEndpoints", extArr);
        }

        try {
            File dir = new File(output);
            dir.mkdirs();
            File target = new File(dir, "route-topology.json");
            IOHelper.writeText(Jsoner.prettyPrint(root.toJson(), 2), target);
            if (log) {
                LOG.info("Dumped route topology as JSon to file: {}", target);
            }
        } catch (Exception e) {
            LOG.warn("Error dumping route topology to JSon due to {}. This exception is ignored.", e.getMessage(), e);
        }
    }

    protected void doDumpRoutesAsYaml(CamelContext camelContext) {
        final ModelToYAMLDumper dumper = PluginHelper.getModelToYAMLDumper(camelContext);
        final Model model = camelContext.getCamelContextExtension().getContextPlugin(Model.class);
        final DummyResource dummy = new DummyResource(null, null);
        final Set<String> files = new HashSet<>();

        if (shouldInclude("beans")) {
            int size = model.getCustomBeans().size();
            if (size > 0) {
                Map<Resource, List<BeanFactoryDefinition>> groups = new LinkedHashMap<>();
                for (BeanFactoryDefinition bean : model.getCustomBeans()) {
                    Resource res = bean.getResource();
                    if (res == null) {
                        res = dummy;
                    }
                    List<BeanFactoryDefinition> beans = groups.computeIfAbsent(res, resource -> new ArrayList<>());
                    beans.add(bean);
                }
                StringBuilder sbLog = new StringBuilder();
                for (Map.Entry<Resource, List<BeanFactoryDefinition>> entry : groups.entrySet()) {
                    List<BeanFactoryDefinition> beans = entry.getValue();
                    Resource resource = entry.getKey();

                    StringBuilder sbLocal = new StringBuilder();
                    doDumpYamlBeans(camelContext, beans, resource == dummy ? null : resource, dumper, "beans", sbLocal, sbLog);
                    // dump each resource into its own file
                    doDumpToDirectory(resource, sbLocal, "beans", "yaml", files);
                }
                if (!sbLog.isEmpty() && log) {
                    LOG.info("Dumping {} beans as YAML", size);
                    LOG.info("{}", sbLog);
                }
            }
        }

        if (shouldInclude("dataFormats")) {
            int size = model.getDataFormats().size();
            if (size > 0) {
                Map<Resource, Map<String, DataFormatDefinition>> groups = new LinkedHashMap<>();
                for (Map.Entry<String, DataFormatDefinition> entry : model.getDataFormats().entrySet()) {
                    Resource res = entry.getValue().getResource();
                    if (res == null) {
                        res = dummy;
                    }
                    Map<String, DataFormatDefinition> dfs = groups.computeIfAbsent(res, resource -> new LinkedHashMap<>());
                    dfs.put(entry.getKey(), entry.getValue());
                }
                StringBuilder sbLog = new StringBuilder();
                for (Map.Entry<Resource, Map<String, DataFormatDefinition>> entry : groups.entrySet()) {
                    Map<String, DataFormatDefinition> dfs = entry.getValue();
                    Resource resource = entry.getKey();

                    StringBuilder sbLocal = new StringBuilder();
                    doDumpYamlDataFormats(camelContext, dfs, resource == dummy ? null : resource, dumper, "dataFormats",
                            sbLocal, sbLog);
                    // dump each resource into its own file
                    doDumpToDirectory(resource, sbLocal, "dataFormats", "yaml", files);
                }
                if (!sbLog.isEmpty() && log) {
                    LOG.info("Dumping {} data formats as YAML", size);
                    LOG.info("{}", sbLog);
                }
            }
        }

        if (shouldInclude("rests")) {
            dumpRestConfigurations(model, dummy, "yaml", files, (def, resource, sbLocal, sbLog) -> doDumpYaml(
                    camelContext, def, resource, dumper, "rest-configurations", sbLocal, sbLog));
            int size = model.getRestDefinitions().size();
            if (size > 0) {
                Map<Resource, RestsDefinition> groups = new LinkedHashMap<>();
                for (RestDefinition rest : model.getRestDefinitions()) {
                    Resource res = rest.getResource();
                    if (res == null) {
                        res = dummy;
                    }
                    RestsDefinition rests = groups.computeIfAbsent(res, resource -> new RestsDefinition());
                    rests.getRests().add(rest);
                }
                StringBuilder sbLog = new StringBuilder();
                for (Map.Entry<Resource, RestsDefinition> entry : groups.entrySet()) {
                    RestsDefinition def = entry.getValue();
                    Resource resource = entry.getKey();

                    StringBuilder sbLocal = new StringBuilder();
                    doDumpYaml(camelContext, def, resource == dummy ? null : resource, dumper, "rests", sbLocal, sbLog);
                    // dump each resource into its own file
                    doDumpToDirectory(resource, sbLocal, "rests", "yaml", files);
                }
                if (!sbLog.isEmpty() && log) {
                    LOG.info("Dumping {} rests as YAML", size);
                    LOG.info("{}", sbLog);
                }
            }
        }

        if (shouldInclude("routeConfigurations") || shouldInclude("route-configurations")) {
            int size = model.getRouteConfigurationDefinitions().size();
            if (size > 0) {
                Map<Resource, RouteConfigurationsDefinition> groups = new LinkedHashMap<>();
                for (RouteConfigurationDefinition config : model.getRouteConfigurationDefinitions()) {
                    Resource res = config.getResource();
                    if (res == null) {
                        res = dummy;
                    }
                    RouteConfigurationsDefinition routes
                            = groups.computeIfAbsent(res, resource -> new RouteConfigurationsDefinition());
                    routes.getRouteConfigurations().add(config);
                }
                StringBuilder sbLog = new StringBuilder();
                for (Map.Entry<Resource, RouteConfigurationsDefinition> entry : groups.entrySet()) {
                    RouteConfigurationsDefinition def = entry.getValue();
                    Resource resource = entry.getKey();

                    StringBuilder sbLocal = new StringBuilder();
                    doDumpYaml(camelContext, def, resource == dummy ? null : resource, dumper, "route-configurations", sbLocal,
                            sbLog);
                    // dump each resource into its own file
                    doDumpToDirectory(resource, sbLocal, "route-configurations", "yaml", files);
                }
                if (!sbLog.isEmpty() && log) {
                    LOG.info("Dumping {} route-configurations as YAML", size);
                    LOG.info("{}", sbLog);
                }
            }
        }

        if (shouldInclude("routeTemplates") || shouldInclude("route-templates")) {
            int size = model.getRouteTemplateDefinitions().size();
            if (size > 0) {
                Map<Resource, RouteTemplatesDefinition> groups = new LinkedHashMap<>();
                for (RouteTemplateDefinition rt : model.getRouteTemplateDefinitions()) {
                    Resource res = rt.getResource();
                    if (res == null) {
                        res = dummy;
                    }
                    RouteTemplatesDefinition rests = groups.computeIfAbsent(res, resource -> new RouteTemplatesDefinition());
                    rests.getRouteTemplates().add(rt);
                }
                StringBuilder sbLog = new StringBuilder();
                for (Map.Entry<Resource, RouteTemplatesDefinition> entry : groups.entrySet()) {
                    RouteTemplatesDefinition def = entry.getValue();
                    Resource resource = entry.getKey();

                    StringBuilder sbLocal = new StringBuilder();
                    doDumpYaml(camelContext, def, resource == dummy ? null : resource, dumper, "route-templates", sbLocal,
                            sbLog);
                    // dump each resource into its own file
                    doDumpToDirectory(resource, sbLocal, "route-templates", "yaml", files);
                }
                if (!sbLog.isEmpty() && log) {
                    LOG.info("Dumping {} route-templates as YAML", size);
                    LOG.info("{}", sbLog);
                }
            }
        }

        if (shouldInclude("routes")) {
            int size = model.getRouteDefinitions().size();
            if (size > 0) {
                List<RouteDefinition> eligible = new ArrayList<>();
                for (RouteDefinition route : model.getRouteDefinitions()) {
                    if ((route.isRest() != null && route.isRest()) || (route.isTemplate() != null && route.isTemplate())) {
                        // skip routes that are rest/templates
                        continue;
                    }
                    eligible.add(route);
                }
                // the routes of several resources dumped into the same file are dumped together, so the top-level
                // elements of the resources (such as onException) come before the first route
                boolean merge = outputFileName != null && countResources(eligible) > 1;
                if (merge) {
                    warnIfOnExceptionScopeWidens(model, eligible);
                }
                Map<Resource, RoutesDefinition> groups = new LinkedHashMap<>();
                for (RouteDefinition route : eligible) {
                    Resource res = route.getResource();
                    if (res == null || merge) {
                        res = dummy;
                    }
                    RoutesDefinition routes = groups.computeIfAbsent(res, resource -> new RoutesDefinition());
                    routes.getRoutes().add(route);
                }
                StringBuilder sbLog = new StringBuilder();
                for (Map.Entry<Resource, RoutesDefinition> entry : groups.entrySet()) {
                    RoutesDefinition def = entry.getValue();
                    Resource resource = entry.getKey();

                    StringBuilder sbLocal = new StringBuilder();
                    doDumpYaml(camelContext, def, resource == dummy ? null : resource, dumper, "routes", sbLocal, sbLog);
                    // dump each resource into its own file
                    doDumpToDirectory(resource, sbLocal, "routes", "yaml", files);
                }
                if (!sbLog.isEmpty() && log) {
                    LOG.info("Dumping {} routes as YAML", size);
                    LOG.info("{}", sbLog);
                }
            }
        }

    }

    /**
     * The rest configurations, before the rests, with those of a resource in its own file.
     */
    private void dumpRestConfigurations(
            Model model, Resource dummy, String ext, Set<String> files, RestConfigurationDumper dumper) {
        List<RestConfigurationDefinition> configurations = model.getRestConfigurationDefinitions();
        if ("xml".equals(ext) && outputFileName != null && configurations.size() > 1) {
            LOG.warn("The dumped file {} has {} restConfiguration, but XML can only have one: merge them into one",
                    outputFileName, configurations.size());
        }
        StringBuilder sbLog = new StringBuilder();
        for (RestConfigurationDefinition def : configurations) {
            Resource resource = def.getResource();
            StringBuilder sbLocal = new StringBuilder();
            dumper.dump(def, resource, sbLocal, sbLog);
            doDumpToDirectory(resource != null ? resource : dummy, sbLocal, "rest-configurations", ext, files);
        }
        if (!sbLog.isEmpty() && log) {
            LOG.info("Dumping {} rest-configurations as {}", configurations.size(),
                    "java".equals(ext) ? "Java" : ext.toUpperCase(Locale.ROOT));
            LOG.info("{}", sbLog);
        }
    }

    @FunctionalInterface
    private interface RestConfigurationDumper {
        void dump(RestConfigurationDefinition def, Resource resource, StringBuilder sbLocal, StringBuilder sbLog);
    }

    /**
     * Puts the error handler that is declared for all the routes (a top-level errorHandler) on each route that has none
     * of its own, as XML and Java have it there when dumped. The YAML dumper writes it itself.
     *
     * @return to be run after the dump, to remove it from the routes
     */
    private static List<Runnable> inheritedErrorHandlers(CamelContext camelContext, NamedNode def) {
        List<RouteDefinition> routes = List.of();
        if (def instanceof RoutesDefinition rd) {
            routes = rd.getRoutes();
        } else if (def instanceof RouteTemplatesDefinition rtd) {
            routes = rtd.getRouteTemplates().stream().map(RouteTemplateDefinition::getRoute).toList();
        }
        List<Runnable> restorers = new ArrayList<>();
        for (RouteDefinition route : routes) {
            ErrorHandlerDefinition inherited = ErrorHandlerHelper.inheritedErrorHandler(camelContext, route);
            if (inherited != null) {
                ErrorHandlerFactory factory = route.isErrorHandlerFactorySet() ? route.getErrorHandlerFactory() : null;
                route.setErrorHandler(inherited);
                restorers.add(() -> {
                    route.setErrorHandler(null);
                    route.setErrorHandlerFactory(factory);
                });
            }
        }
        return restorers;
    }

    private static int countResources(List<RouteDefinition> routes) {
        Set<Resource> resources = new HashSet<>();
        for (RouteDefinition route : routes) {
            resources.add(route.getResource());
        }
        return resources.size();
    }

    /**
     * A top-level onException applies only to the routes of its own resource, but once the routes of several resources
     * are dumped into the same file, it applies to all the routes of the file when the file is loaded.
     */
    private void warnIfOnExceptionScopeWidens(Model model, List<RouteDefinition> routes) {
        Set<String> locations = new LinkedHashSet<>();
        for (RouteDefinition route : routes) {
            for (ProcessorDefinition<?> output : route.getOutputs()) {
                if (output instanceof OnExceptionDefinition oe && !oe.isRouteScoped()
                        && !isInRouteConfiguration(model, oe)) {
                    Resource res = route.getResource();
                    locations.add(res != null && res.getLocation() != null ? res.getLocation() : "routes without a source");
                }
            }
        }
        if (!locations.isEmpty()) {
            LOG.warn("The routes of several resources are dumped together into {}: the top-level onException of {}"
                     + " applies to all the routes of the dump when it is loaded",
                    outputFileName, String.join(", ", locations));
        }
    }

    private static boolean isInRouteConfiguration(Model model, OnExceptionDefinition oe) {
        // linked to its route configuration when the route was prepared, also when that route configuration has
        // since been updated (removed and added again), so it is no longer one of the current ones (CAMEL-28098)
        if (oe.getRouteConfiguration() != null) {
            return true;
        }
        for (RouteConfigurationDefinition config : model.getRouteConfigurationDefinitions()) {
            if (config.getOnExceptions() != null) {
                for (OnExceptionDefinition o : config.getOnExceptions()) {
                    if (o == oe) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    protected void doDumpRoutesAsJava(CamelContext camelContext) {
        final ModelToJavaDumper dumper = PluginHelper.getModelToJavaDumper(camelContext);
        final Model model = camelContext.getCamelContextExtension().getContextPlugin(Model.class);
        final DummyResource dummy = new DummyResource(null, null);
        final Set<String> files = new HashSet<>();

        if (shouldInclude("rests")) {
            dumpRestConfigurations(model, dummy, "java", files, (def, resource, sbLocal, sbLog) -> doDumpJava(
                    camelContext, def, resource, dumper, "rest-configurations", sbLocal, sbLog));
            int size = model.getRestDefinitions().size();
            if (size > 0) {
                Map<Resource, RestsDefinition> groups = new LinkedHashMap<>();
                for (RestDefinition rest : model.getRestDefinitions()) {
                    Resource res = rest.getResource();
                    if (res == null) {
                        res = dummy;
                    }
                    RestsDefinition rests = groups.computeIfAbsent(res, resource -> new RestsDefinition());
                    rests.getRests().add(rest);
                }
                StringBuilder sbLog = new StringBuilder();
                for (Map.Entry<Resource, RestsDefinition> entry : groups.entrySet()) {
                    RestsDefinition def = entry.getValue();
                    Resource resource = entry.getKey();

                    StringBuilder sbLocal = new StringBuilder();
                    doDumpJava(camelContext, def, resource == dummy ? null : resource, dumper, "rests", sbLocal, sbLog);
                    doDumpToDirectory(resource, sbLocal, "rests", "java", files);
                }
                if (!sbLog.isEmpty() && log) {
                    LOG.info("Dumping {} rests as Java", size);
                    LOG.info("{}", sbLog);
                }
            }
        }

        if (shouldInclude("routeConfigurations") || shouldInclude("route-configurations")) {
            int size = model.getRouteConfigurationDefinitions().size();
            if (size > 0) {
                Map<Resource, RouteConfigurationsDefinition> groups = new LinkedHashMap<>();
                for (RouteConfigurationDefinition config : model.getRouteConfigurationDefinitions()) {
                    Resource res = config.getResource();
                    if (res == null) {
                        res = dummy;
                    }
                    RouteConfigurationsDefinition routes
                            = groups.computeIfAbsent(res, resource -> new RouteConfigurationsDefinition());
                    routes.getRouteConfigurations().add(config);
                }
                StringBuilder sbLog = new StringBuilder();
                for (Map.Entry<Resource, RouteConfigurationsDefinition> entry : groups.entrySet()) {
                    RouteConfigurationsDefinition def = entry.getValue();
                    Resource resource = entry.getKey();

                    StringBuilder sbLocal = new StringBuilder();
                    doDumpJava(camelContext, def, resource == dummy ? null : resource, dumper, "route-configurations", sbLocal,
                            sbLog);
                    doDumpToDirectory(resource, sbLocal, "route-configurations", "java", files);
                }
                if (!sbLog.isEmpty() && log) {
                    LOG.info("Dumping {} route-configurations as Java", size);
                    LOG.info("{}", sbLog);
                }
            }
        }

        if (shouldInclude("routeTemplates") || shouldInclude("route-templates")) {
            int size = model.getRouteTemplateDefinitions().size();
            if (size > 0) {
                Map<Resource, RouteTemplatesDefinition> groups = new LinkedHashMap<>();
                for (RouteTemplateDefinition rt : model.getRouteTemplateDefinitions()) {
                    Resource res = rt.getResource();
                    if (res == null) {
                        res = dummy;
                    }
                    RouteTemplatesDefinition rests = groups.computeIfAbsent(res, resource -> new RouteTemplatesDefinition());
                    rests.getRouteTemplates().add(rt);
                }
                StringBuilder sbLog = new StringBuilder();
                for (Map.Entry<Resource, RouteTemplatesDefinition> entry : groups.entrySet()) {
                    RouteTemplatesDefinition def = entry.getValue();
                    Resource resource = entry.getKey();

                    StringBuilder sbLocal = new StringBuilder();
                    doDumpJava(camelContext, def, resource == dummy ? null : resource, dumper, "route-templates", sbLocal,
                            sbLog);
                    doDumpToDirectory(resource, sbLocal, "route-templates", "java", files);
                }
                if (!sbLog.isEmpty() && log) {
                    LOG.info("Dumping {} route-templates as Java", size);
                    LOG.info("{}", sbLog);
                }
            }
        }

        if (shouldInclude("routes")) {
            int size = model.getRouteDefinitions().size();
            if (size > 0) {
                Map<Resource, RoutesDefinition> groups = new LinkedHashMap<>();
                for (RouteDefinition route : model.getRouteDefinitions()) {
                    if ((route.isRest() != null && route.isRest()) || (route.isTemplate() != null && route.isTemplate())) {
                        continue;
                    }
                    Resource res = route.getResource();
                    if (res == null) {
                        res = dummy;
                    }
                    RoutesDefinition routes = groups.computeIfAbsent(res, resource -> new RoutesDefinition());
                    routes.getRoutes().add(route);
                }
                StringBuilder sbLog = new StringBuilder();
                for (Map.Entry<Resource, RoutesDefinition> entry : groups.entrySet()) {
                    RoutesDefinition def = entry.getValue();
                    Resource resource = entry.getKey();

                    StringBuilder sbLocal = new StringBuilder();
                    doDumpJava(camelContext, def, resource == dummy ? null : resource, dumper, "routes", sbLocal, sbLog);
                    doDumpToDirectory(resource, sbLocal, "routes", "java", files);
                }
                if (!sbLog.isEmpty() && log) {
                    LOG.info("Dumping {} routes as Java", size);
                    LOG.info("{}", sbLog);
                }
            }
        }

    }

    protected void doDumpJava(
            CamelContext camelContext, NamedNode def, Resource resource,
            ModelToJavaDumper dumper, String kind, StringBuilder sbLocal, StringBuilder sbLog) {
        List<Runnable> restorers = inheritedErrorHandlers(camelContext, def);
        try {
            String dump = dumper.dumpModelAsJava(camelContext, def, resolvePlaceholders, generatedIds);
            sbLocal.append(dump);
            appendLogDump(resource, dump, sbLog);
        } catch (Exception e) {
            LOG.warn("Error dumping {}} to Java due to {}. This exception is ignored.", kind, e.getMessage(), e);
        } finally {
            restorers.forEach(Runnable::run);
        }
    }

    protected void doDumpYaml(
            CamelContext camelContext, NamedNode def, Resource resource,
            ModelToYAMLDumper dumper, String kind, StringBuilder sbLocal, StringBuilder sbLog) {
        try {
            String dump = dumper.dumpModelAsYaml(camelContext, def, resolvePlaceholders, uriAsParameters, generatedIds, false);
            sbLocal.append(dump);
            appendLogDump(resource, dump, sbLog);
        } catch (Exception e) {
            LOG.warn("Error dumping {}} to YAML due to {}. This exception is ignored.", kind, e.getMessage(), e);
        }
    }

    protected void doDumpStructureJSon(
            CamelContext camelContext, RoutesDefinition routes, Resource resource,
            ModelToStructureDumper dumper, String kind, StringBuilder sbLocal, StringBuilder sbLog) {

        try {
            final JsonObject root = new JsonObject();
            final List<JsonObject> list = new ArrayList<>();
            for (RouteDefinition def : routes.getRoutes()) {
                JsonObject jo = new JsonObject();
                List<ModelDumpLine> lines = dumper.dumpStructure(camelContext, def.getRouteId(), false);
                jo.put("routeId", def.getRouteId());
                jo.put("from", def.getInput().getEndpointUri());
                String loc = LoggerHelper.getSourceLocation(def);
                if (loc != null) {
                    jo.put("source", loc);
                }
                // the checksum of the route as written: a tool that read the routes from their source compares it with
                // the running routes to tell which changed
                if (def.getChecksum() != null) {
                    jo.put("checksum", def.getChecksum());
                }
                // the error handler of the route: where its failures go and how often they are retried (CAMEL-28482)
                Map<String, String> errorHandler
                        = ErrorHandlerHelper.describe(ErrorHandlerHelper.errorHandlerOf(camelContext, def));
                if (errorHandler != null) {
                    JsonObject eh = new JsonObject();
                    eh.putAll(errorHandler);
                    jo.put("errorHandler", eh);
                }
                List<JsonObject> code = dumpAsJSon(lines);
                jo.put("code", code);
                list.add(jo);
                String dump = Jsoner.prettyPrint(jo.toJson(), 2);
                appendLogDump(resource, dump, sbLog);
            }
            root.put(kind, list);
            sbLocal.append(root.toJson());
        } catch (Exception e) {
            LOG.warn("Error dumping {}} to JSon due to {}. This exception is ignored.", kind, e.getMessage(), e);
        }
    }

    private static List<JsonObject> dumpAsJSon(List<ModelDumpLine> lines) {
        List<JsonObject> code = new ArrayList<>();
        int counter = 0;
        for (var line : lines) {
            counter++;
            JsonObject c = new JsonObject();
            Integer idx = extractSourceLocationLineNumber(line.location());
            if (idx == null) {
                idx = counter;
            }
            c.put("line", idx);
            c.put("type", line.type());
            c.put("id", line.id());
            c.put("level", line.level());
            if (line.description() != null) {
                c.put("description", line.description());
            }
            c.put("code", Jsoner.escape(line.code()));
            code.add(c);
        }
        return code;
    }

    protected void doDumpYamlBeans(
            CamelContext camelContext, List beans, Resource resource,
            ModelToYAMLDumper dumper, String kind, StringBuilder sbLocal, StringBuilder sbLog) {
        try {
            String dump = dumper.dumpBeansAsYaml(camelContext, beans);
            sbLocal.append(dump);
            appendLogDump(resource, dump, sbLog);
        } catch (Exception e) {
            LOG.warn("Error dumping {}} to YAML due to {}. This exception is ignored.", kind, e.getMessage(), e);
        }
    }

    protected void doDumpYamlDataFormats(
            CamelContext camelContext, Map dataFormats, Resource resource,
            ModelToYAMLDumper dumper, String kind, StringBuilder sbLocal, StringBuilder sbLog) {
        try {
            String dump = dumper.dumpDataFormatsAsYaml(camelContext, dataFormats);
            sbLocal.append(dump);
            appendLogDump(resource, dump, sbLog);
        } catch (Exception e) {
            LOG.warn("Error dumping {}} to YAML due to {}. This exception is ignored.", kind, e.getMessage(), e);
        }
    }

    protected void doDumpXmlDataFormats(
            CamelContext camelContext, Map dataFormats, Resource resource,
            ModelToXMLDumper dumper, String kind, StringBuilder sbLocal, StringBuilder sbLog) {
        try {
            String dump = dumper.dumpDataFormatsAsXml(camelContext, dataFormats);
            sbLocal.append(dump);
            appendLogDump(resource, dump, sbLog);
        } catch (Exception e) {
            LOG.warn("Error dumping {}} to XML due to {}. This exception is ignored.", kind, e.getMessage(), e);
        }
    }

    protected void doDumpRoutesAsXml(CamelContext camelContext) {
        final ModelToXMLDumper dumper = PluginHelper.getModelToXMLDumper(camelContext);
        final Model model = camelContext.getCamelContextExtension().getContextPlugin(Model.class);
        final DummyResource dummy = new DummyResource(null, null);
        final Set<String> files = new HashSet<>();

        if (shouldInclude("beans")) {
            int size = model.getCustomBeans().size();
            if (size > 0) {
                Map<Resource, List<BeanFactoryDefinition>> groups = new LinkedHashMap<>();
                for (BeanFactoryDefinition bean : model.getCustomBeans()) {
                    Resource res = bean.getResource();
                    if (res == null) {
                        res = dummy;
                    }
                    List<BeanFactoryDefinition> beans = groups.computeIfAbsent(res, resource -> new ArrayList<>());
                    beans.add(bean);
                }
                StringBuilder sbLog = new StringBuilder();
                for (Map.Entry<Resource, List<BeanFactoryDefinition>> entry : groups.entrySet()) {
                    List<BeanFactoryDefinition> beans = entry.getValue();
                    Resource resource = entry.getKey();

                    StringBuilder sbLocal = new StringBuilder();
                    doDumpXmlBeans(camelContext, beans, resource == dummy ? null : resource, dumper, "beans", sbLocal, sbLog);
                    // dump each resource into its own file
                    doDumpToDirectory(resource, sbLocal, "beans", "xml", files);
                }
                if (!sbLog.isEmpty() && log) {
                    LOG.info("Dumping {} beans as XML", size);
                    LOG.info("{}", sbLog);
                }
            }
        }

        if (shouldInclude("dataFormats")) {
            int size = model.getDataFormats().size();
            if (size > 0) {
                Map<Resource, Map<String, DataFormatDefinition>> groups = new LinkedHashMap<>();
                for (Map.Entry<String, DataFormatDefinition> entry : model.getDataFormats().entrySet()) {
                    Resource res = entry.getValue().getResource();
                    if (res == null) {
                        res = dummy;
                    }
                    Map<String, DataFormatDefinition> dfs = groups.computeIfAbsent(res, resource -> new LinkedHashMap<>());
                    dfs.put(entry.getKey(), entry.getValue());
                }
                StringBuilder sbLog = new StringBuilder();
                for (Map.Entry<Resource, Map<String, DataFormatDefinition>> entry : groups.entrySet()) {
                    Map<String, DataFormatDefinition> dfs = entry.getValue();
                    Resource resource = entry.getKey();

                    StringBuilder sbLocal = new StringBuilder();
                    doDumpXmlDataFormats(camelContext, dfs, resource == dummy ? null : resource, dumper, "dataFormats", sbLocal,
                            sbLog);
                    // dump each resource into its own file
                    doDumpToDirectory(resource, sbLocal, "dataFormats", "xml", files);
                }
                if (!sbLog.isEmpty() && log) {
                    LOG.info("Dumping {} data formats as XML", size);
                    LOG.info("{}", sbLog);
                }
            }
        }

        if (shouldInclude("rests")) {
            dumpRestConfigurations(model, dummy, "xml", files, (def, resource, sbLocal, sbLog) -> doDumpXml(
                    camelContext, def, resource, dumper, "restConfiguration", "rest-configurations", sbLocal, sbLog));
            int size = model.getRestDefinitions().size();
            if (size > 0) {
                Map<Resource, RestsDefinition> groups = new LinkedHashMap<>();
                for (RestDefinition rest : model.getRestDefinitions()) {
                    Resource res = rest.getResource();
                    if (res == null) {
                        res = dummy;
                    }
                    RestsDefinition routes = groups.computeIfAbsent(res, resource -> new RestsDefinition());
                    routes.getRests().add(rest);
                }
                StringBuilder sbLog = new StringBuilder();
                for (Map.Entry<Resource, RestsDefinition> entry : groups.entrySet()) {
                    RestsDefinition def = entry.getValue();
                    Resource resource = entry.getKey();

                    StringBuilder sbLocal = new StringBuilder();
                    doDumpXml(camelContext, def, resource == dummy ? null : resource, dumper, "rest", "rests", sbLocal, sbLog);
                    // dump each resource into its own file
                    doDumpToDirectory(resource, sbLocal, "rests", "xml", files);
                }
                if (!sbLog.isEmpty() && log) {
                    LOG.info("Dumping {} rests as XML", size);
                    LOG.info("{}", sbLog);
                }
            }
        }

        if (shouldInclude("routeConfigurations") || shouldInclude("route-configurations")) {
            int size = model.getRouteConfigurationDefinitions().size();
            if (size > 0) {
                Map<Resource, RouteConfigurationsDefinition> groups = new LinkedHashMap<>();
                for (RouteConfigurationDefinition config : model.getRouteConfigurationDefinitions()) {
                    Resource res = config.getResource();
                    if (res == null) {
                        res = dummy;
                    }
                    RouteConfigurationsDefinition routes
                            = groups.computeIfAbsent(res, resource -> new RouteConfigurationsDefinition());
                    routes.getRouteConfigurations().add(config);
                }
                StringBuilder sbLog = new StringBuilder();
                for (Map.Entry<Resource, RouteConfigurationsDefinition> entry : groups.entrySet()) {
                    RouteConfigurationsDefinition def = entry.getValue();
                    Resource resource = entry.getKey();

                    StringBuilder sbLocal = new StringBuilder();
                    doDumpXml(camelContext, def, resource == dummy ? null : resource, dumper, "routeConfiguration",
                            "route-configurations",
                            sbLocal, sbLog);
                    // dump each resource into its own file
                    doDumpToDirectory(resource, sbLocal, "route-configurations", "xml", files);
                }
                if (!sbLog.isEmpty() && log) {
                    LOG.info("Dumping {} route-configurations as XML", size);
                    LOG.info("{}", sbLog);
                }
            }
        }

        if (shouldInclude("routeTemplates") || shouldInclude("route-templates")) {
            int size = model.getRouteTemplateDefinitions().size();
            if (size > 0) {
                Map<Resource, RouteTemplatesDefinition> groups = new LinkedHashMap<>();
                for (RouteTemplateDefinition rt : model.getRouteTemplateDefinitions()) {
                    Resource res = rt.getResource();
                    if (res == null) {
                        res = dummy;
                    }
                    RouteTemplatesDefinition routes = groups.computeIfAbsent(res, resource -> new RouteTemplatesDefinition());
                    routes.getRouteTemplates().add(rt);
                }
                StringBuilder sbLog = new StringBuilder();
                for (Map.Entry<Resource, RouteTemplatesDefinition> entry : groups.entrySet()) {
                    RouteTemplatesDefinition def = entry.getValue();
                    Resource resource = entry.getKey();

                    StringBuilder sbLocal = new StringBuilder();
                    doDumpXml(camelContext, def, resource == dummy ? null : resource, dumper, "routeTemplate",
                            "route-templates", sbLocal, sbLog);
                    // dump each resource into its own file
                    doDumpToDirectory(resource, sbLocal, "route-templates", "xml", files);
                }
                if (!sbLog.isEmpty() && log) {
                    LOG.info("Dumping {} route-templates as XML", size);
                    LOG.info("{}", sbLog);
                }
            }
        }

        if (shouldInclude("routes")) {
            int size = model.getRouteDefinitions().size();
            if (size > 0) {
                Map<Resource, RoutesDefinition> groups = new LinkedHashMap<>();
                for (RouteDefinition route : model.getRouteDefinitions()) {
                    if ((route.isRest() != null && route.isRest()) || (route.isTemplate() != null && route.isTemplate())) {
                        // skip routes that are rest/templates
                        continue;
                    }
                    Resource res = route.getResource();
                    if (res == null) {
                        res = dummy;
                    }
                    RoutesDefinition routes = groups.computeIfAbsent(res, resource -> new RoutesDefinition());
                    routes.getRoutes().add(route);
                }
                StringBuilder sbLog = new StringBuilder();
                for (Map.Entry<Resource, RoutesDefinition> entry : groups.entrySet()) {
                    RoutesDefinition def = entry.getValue();
                    Resource resource = entry.getKey();

                    StringBuilder sbLocal = new StringBuilder();
                    doDumpXml(camelContext, def, resource == dummy ? null : resource, dumper, "route", "routes", sbLocal,
                            sbLog);
                    // dump each resource into its own file
                    doDumpToDirectory(resource, sbLocal, "routes", "xml", files);
                }
                if (!sbLog.isEmpty() && log) {
                    LOG.info("Dumping {} routes as XML", size);
                    LOG.info("{}", sbLog);
                }
            }
        }

        if (output != null && !files.isEmpty()) {
            // all XML files need to have <camel> as root tag
            doAdjustXmlFiles(files);
        }
    }

    protected void doDumpXmlBeans(
            CamelContext camelContext, List beans, Resource resource,
            ModelToXMLDumper dumper, String kind, StringBuilder sbLocal, StringBuilder sbLog) {
        try {
            String dump = dumper.dumpBeansAsXml(camelContext, beans);
            sbLocal.append(dump);
            appendLogDump(resource, dump, sbLog);
        } catch (Exception e) {
            LOG.warn("Error dumping {}} to XML due to {}. This exception is ignored.", kind, e.getMessage(), e);
        }
    }

    protected void doDumpXml(
            CamelContext camelContext, NamedNode def, Resource resource,
            ModelToXMLDumper dumper, String replace, String kind, StringBuilder sbLocal, StringBuilder sbLog) {
        List<Runnable> restorers = inheritedErrorHandlers(camelContext, def);
        try {
            String xml = dumper.dumpModelAsXml(camelContext, def, resolvePlaceholders, generatedIds, false);
            if (def instanceof RestConfigurationDefinition) {
                // the root element is part of the dump, and the namespace is not needed below <camel>
                xml = xml.replaceFirst("\\s+xmlns=\"[^\"]*\"", "") + "\n";
                // indented as the rests, without changing the text of a client error
                xml = xml.replaceAll("(?m)^( *<(?!/clientError))", "    $1");
            }
            xml = xml.replace("</" + replace + ">", "</" + replace + ">\n");
            // remove outer tag (routes, rests, etc) including any xmlns attributes
            replace = replace + "s";
            xml = xml.replaceFirst("<" + replace + "(?:\\s[^>]*)?>", "");
            xml = StringHelper.replaceFirst(xml, "</" + replace + ">", "");

            sbLocal.append(xml);
            appendLogDump(resource, xml, sbLog);
        } catch (Exception e) {
            LOG.warn("Error dumping {}} to XML due to {}. This exception is ignored.", kind, e.getMessage(), e);
        } finally {
            restorers.forEach(Runnable::run);
        }
    }

    @SuppressWarnings("ResultOfMethodCallIgnored")
    protected void doDumpToDirectory(Resource resource, StringBuilder sbLocal, String kind, String ext, Set<String> files) {
        if (output != null && !sbLocal.isEmpty()) {
            // make sure directory exists
            File dir = new File(output);
            dir.mkdirs();

            String name = resolveFileName(ext, resource);
            boolean newFile = files.isEmpty() || !files.contains(name);
            File target = new File(output, name);
            try {
                if (newFile) {
                    // write as new file (override old file if exists)
                    IOHelper.writeText(sbLocal.toString(), target);
                } else {
                    // append to existing file
                    String text = sbLocal.toString();
                    if ("java".equals(ext)) {
                        // each statement is dumped without a line break after it
                        text = "\n\n" + text;
                    }
                    IOHelper.appendText(text, target);
                }
                files.add(name);
                LOG.info("Dumped {} to file: {}", kind, target);
            } catch (IOException e) {
                throw new RuntimeException("Error dumping " + kind + " to file: " + target, e);
            }
        }
    }

    protected void doAdjustXmlFiles(Set<String> files) {
        for (String name : files) {
            if (name.endsWith(".xml")) {
                try {
                    File file = new File(output, name);
                    // wrap xml files with <camel> root tag
                    StringBuilder sb = new StringBuilder();
                    sb.append("<camel>\n\n");
                    String xml = IOHelper.loadText(new FileInputStream(file));
                    sb.append(xml);
                    sb.append("\n</camel>\n");
                    IOHelper.writeText(sb.toString(), file);
                } catch (Exception e) {
                    LOG.warn("Error adjusting dumped XML file: {} due to {}. This exception is ignored.", name, e.getMessage(),
                            e);
                }
            }
        }
    }

    protected void appendLogDump(Resource resource, String dump, StringBuilder sbLog) {
        String loc = null;
        if (resource != null) {
            loc = extractLocationName(resource.getLocation());
        }
        if (loc != null) {
            sbLog.append(String.format("%nSource: %s%n%s%n%s%n", loc, DIVIDER, dump));
        } else {
            sbLog.append(String.format("%n%n%s%n", dump));
        }
    }

    private static final class DummyResource extends ResourceSupport {

        private DummyResource(String scheme, String location) {
            super(scheme, location);
        }

        @Override
        public boolean exists() {
            return true;
        }

        @Override
        public InputStream getInputStream() throws IOException {
            return null; // not in use
        }
    }

    private static String extractLocationName(String loc) {
        if (loc == null) {
            return null;
        }
        loc = stripSourceLocationLineNumber(loc);
        if (loc != null) {
            if (loc.contains(":")) {
                // strip prefix
                loc = StringHelper.after(loc, ":", loc);

                // file based such as xml and yaml
                loc = FileUtil.stripPath(loc);
            }
        }
        return loc;
    }

    protected String resolveFileName(String ext, Resource resource) {
        if (outputFileName != null) {
            return outputFileName;
        }

        // compute name from resource or auto-generated
        String name = resource != null ? resource.getLocation() : null;
        if (name == null) {
            name = "dump" + counter.incrementAndGet();
        }
        // strip scheme
        if (name.contains(":")) {
            name = StringHelper.after(name, ":");
        }
        return FileUtil.onlyName(name, true) + "." + ext;
    }

}
