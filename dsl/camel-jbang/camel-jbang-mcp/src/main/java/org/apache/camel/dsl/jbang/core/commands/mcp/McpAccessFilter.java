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
package org.apache.camel.dsl.jbang.core.commands.mcp;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import io.quarkiverse.mcp.server.FilterContext;
import io.quarkiverse.mcp.server.ToolFilter;
import io.quarkiverse.mcp.server.ToolManager;

/**
 * Filters tool visibility in {@code tools/list} responses based on the configured access level.
 * <p>
 * When security is enabled, tools whose access tier exceeds the configured level are hidden from discovery. This
 * prevents LLM clients from attempting to call tools they cannot execute. A tool without annotations gets the defaults
 * of the MCP specification (readOnlyHint false, destructiveHint true), so it needs the admin level.
 */
@ApplicationScoped
public class McpAccessFilter implements ToolFilter {

    @Inject
    McpSecurityConfig config;

    @Inject
    McpAuditLogger auditLogger;

    @Override
    public boolean test(ToolManager.ToolInfo tool, FilterContext context) {
        if (!config.isEnabled()) {
            return true;
        }

        // a tool without annotations has the defaults of the MCP specification: it may write and destroy, so only the
        // admin level shows it
        boolean readOnlyHint = tool.annotations().map(ToolManager.ToolAnnotations::readOnlyHint).orElse(false);
        boolean destructiveHint = tool.annotations().map(ToolManager.ToolAnnotations::destructiveHint).orElse(true);
        boolean permitted = config.getAccessLevel().permits(readOnlyHint, destructiveHint);

        if (!permitted && config.isAuditEnabled()) {
            String requiredLevel = destructiveHint ? "admin" : (!readOnlyHint ? "read-write" : "read-only");
            String connectionId = "";
            String clientName = "";
            try {
                connectionId = context.connection().id();
                clientName = context.connection().initialRequest().implementation().name();
            } catch (Exception e) {
                // connection context may not be fully available during filtering
            }
            auditLogger.logAccessDenied(
                    tool.name(), connectionId, clientName,
                    requiredLevel, config.getAccessLevel().name().toLowerCase().replace("_", "-"));
        }

        return permitted;
    }
}
