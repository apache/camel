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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.ErrorHandlerFactory;
import org.apache.camel.NamedNode;
import org.apache.camel.model.EndpointRequiredDefinition;
import org.apache.camel.model.Model;
import org.apache.camel.model.OnExceptionDefinition;
import org.apache.camel.model.OptionalIdentifiedDefinition;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.SwitchCaseDefinition;
import org.apache.camel.model.SwitchDefinition;
import org.apache.camel.model.errorhandler.ErrorHandlerHelper;
import org.apache.camel.model.errorhandler.NoErrorHandlerDefinition;
import org.apache.camel.spi.ModelDumpLine;
import org.apache.camel.spi.ModelToStructureDumper;
import org.apache.camel.spi.annotations.JdkService;
import org.apache.camel.support.LoggerHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.URISupport;

@JdkService(ModelToStructureDumper.FACTORY)
public class DefaultModelToStructureDumper implements ModelToStructureDumper {

    @Override
    public Map<String, String> dumpErrorHandler(CamelContext context, String routeId) {
        final Model model = context.getCamelContextExtension().getContextPlugin(Model.class);
        final RouteDefinition def = model != null ? model.getRouteDefinition(routeId) : null;
        return def != null ? ErrorHandlerHelper.describe(ErrorHandlerHelper.errorHandlerOf(context, def)) : null;
    }

    @Override
    public List<ModelDumpLine> dumpStructure(CamelContext context, String routeId, boolean brief) throws Exception {
        // dump in text format padded by level
        List<ModelDumpLine> answer = new ArrayList<>();

        Map<String, Boolean> schemeRemoteMap = buildSchemeRemoteMap(context);

        // lookup model and runtime route
        final Model model = context.getCamelContextExtension().getContextPlugin(Model.class);
        final RouteDefinition def = model.getRouteDefinition(routeId);
        String scheme = def.getResource() != null ? def.getResource().getScheme() : "file";

        String loc = scheme + ":" + LoggerHelper.getLineNumberLoggerName(def);
        answer.add(
                new ModelDumpLine(
                        loc, "route", def.getRouteId(), 0, "route[" + def.getRouteId() + "]", def.getDescription(),
                        null, false));
        String uri = def.getInput().getLabel();
        if (brief) {
            uri = StringHelper.before(uri, "?", uri);
        }
        String fromUri = def.getInput().getEndpointUri();
        boolean fromRemote = isRemoteUri(fromUri, schemeRemoteMap);
        answer.add(new ModelDumpLine(loc, "from", routeId, 1, "from[" + uri + "]", def.getDescription(), fromUri, fromRemote));

        // with no error handler the onException clauses of the route (a global one is copied into every route) never run
        ErrorHandlerFactory eh = def.isErrorHandlerFactorySet()
                ? def.getErrorHandlerFactory() : context.getCamelContextExtension().getErrorHandlerFactory();
        boolean onException = !(eh instanceof NoErrorHandlerDefinition);
        dumpChildren(def, scheme, brief, 2, answer, schemeRemoteMap, onException);

        return answer;
    }

    private static void dumpChildren(
            NamedNode parent, String scheme, boolean brief, int level,
            List<ModelDumpLine> answer, Map<String, Boolean> schemeRemoteMap, boolean onException) {
        for (NamedNode child : parent.getChildren()) {
            if (!onException && child instanceof OnExceptionDefinition) {
                continue;
            }
            if (child instanceof OptionalIdentifiedDefinition<?> output) {
                String loc = scheme + ":" + output.getLocation();
                if (output.getLineNumber() > 0) {
                    loc += ":" + output.getLineNumber();
                }
                String kind = output.getShortName();
                String id = output.getId();
                // the label of these has the steps in it, which have lines of their own
                boolean kindOnly = "choice".equals(kind) || "onFallback".equals(kind);
                String code = kindOnly || brief ? output.getShortName() : output.getLabel();
                String endpointUri = null;
                boolean remote = false;
                if (output instanceof EndpointRequiredDefinition erd) {
                    endpointUri = erd.getEndpointUri();
                    remote = isRemoteUri(endpointUri, schemeRemoteMap);
                    if (brief) {
                        String uri = StringHelper.before(endpointUri, "?", endpointUri);
                        if (output instanceof SwitchCaseDefinition c) {
                            code = "case[" + c.getValue() + " -> " + URISupport.sanitizeUri(uri) + "]";
                        } else {
                            code = output.getShortName() + "[" + uri + "]";
                        }
                    }
                }
                if (parent instanceof SwitchDefinition sw && output == sw.getOtherwiseDefinition()) {
                    String uri = URISupport.sanitizeUri(endpointUri);
                    code = "otherwise[" + (brief ? StringHelper.before(uri, "?", uri) : uri) + "]";
                }
                answer.add(new ModelDumpLine(loc, kind, id, level, code, output.getDescription(), endpointUri, remote));
            }
            dumpChildren(child, scheme, brief, level + 1, answer, schemeRemoteMap, true);
        }
    }

    private static Map<String, Boolean> buildSchemeRemoteMap(CamelContext context) {
        Map<String, Boolean> map = new HashMap<>();
        for (Endpoint ep : context.getEndpoints()) {
            if ("StubEndpoint".equals(ep.getClass().getSimpleName())) {
                continue;
            }
            String uri = ep.getEndpointUri();
            int colonIdx = uri.indexOf(':');
            if (colonIdx > 0) {
                String s = uri.substring(0, colonIdx);
                map.putIfAbsent(s, ep.isRemote());
            }
        }
        return map;
    }

    private static boolean isRemoteUri(String uri, Map<String, Boolean> schemeRemoteMap) {
        if (uri == null) {
            return false;
        }
        int colonIdx = uri.indexOf(':');
        if (colonIdx <= 0) {
            return false;
        }
        String scheme = uri.substring(0, colonIdx);
        Boolean remote = schemeRemoteMap.get(scheme);
        return remote != null && remote;
    }

}
