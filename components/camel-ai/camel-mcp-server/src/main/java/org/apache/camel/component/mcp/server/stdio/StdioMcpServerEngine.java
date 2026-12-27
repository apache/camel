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
package org.apache.camel.component.mcp.server.stdio;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.json.schema.JsonSchemaValidator;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpSchema;
import org.apache.camel.CamelContext;
import org.apache.camel.Ordered;
import org.apache.camel.StartupListener;
import org.apache.camel.component.ai.tool.AiToolAnnotations;
import org.apache.camel.component.mcp.server.McpPromptSdkSupport;
import org.apache.camel.component.mcp.server.McpResourceReadResult;
import org.apache.camel.component.mcp.server.McpServerEngine;
import org.apache.camel.component.mcp.server.McpServerInfo;
import org.apache.camel.component.mcp.server.McpServerPrompt;
import org.apache.camel.component.mcp.server.McpServerRefusedException;
import org.apache.camel.component.mcp.server.McpServerResource;
import org.apache.camel.component.mcp.server.McpServerResourceTemplate;
import org.apache.camel.component.mcp.server.McpServerTool;
import org.apache.camel.component.mcp.server.McpToolCallResult;
import org.apache.camel.support.service.ServiceSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link McpServerEngine} for Camel Main / JBang: serves MCP over the process stdio transport using the official MCP
 * Java SDK. Intended for IDE and local agent integration where the parent process launches {@code camel run} as a child
 * and speaks JSON-RPC on stdin/stdout. In this mode stdout must carry only MCP protocol frames — callers should route
 * logging and startup banners to stderr.
 *
 * @since 4.23
 */
public class StdioMcpServerEngine extends ServiceSupport implements McpServerEngine {

    private static final Logger LOG = LoggerFactory.getLogger(StdioMcpServerEngine.class);

    private static final String EMPTY_OBJECT_SCHEMA = """
            {
              "type": "object",
              "properties": {},
              "additionalProperties": false
            }
            """;

    private CamelContext camelContext;
    private McpServerInfo info;
    private McpJsonMapper jsonMapper;
    private JsonSchemaValidator schemaValidator;
    private StdioServerTransportProvider transport;
    private McpSyncServer server;
    private InputStream inputStream;
    private OutputStream outputStream;
    private PrintStream originalOut;
    private boolean startupListenerAdded;
    // the server is built and the queues are drained on the thread that starts the context, while a route can register
    // on the thread of the supervising route controller
    private final Object registrationLock = new Object();
    private final List<McpServerFeatures.SyncToolSpecification> pendingTools = new ArrayList<>();
    private final List<McpServerFeatures.SyncResourceSpecification> pendingResources = new ArrayList<>();
    private final List<McpServerFeatures.SyncResourceTemplateSpecification> pendingResourceTemplates = new ArrayList<>();
    private final List<McpServerFeatures.SyncPromptSpecification> pendingPrompts = new ArrayList<>();

    // Package-private to allow tests to verify pending prompt lifecycle.
    int pendingPromptCount() {
        synchronized (registrationLock) {
            return pendingPrompts.size();
        }
    }

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    @Override
    public void initialize(McpServerInfo info) {
        this.info = info;
    }

    /**
     * The JSON mapper of the MCP SDK, found with the service loader of the application class loader of Camel.
     * <p>
     * The MCP SDK finds the mapper with the thread context class loader. Camel CLI (camel run) loads the downloaded
     * jars, such as mcp-json-jackson3, in the application context class loader of CamelContext, which is the thread
     * context class loader while CamelContext starts, but not while Camel Main configures it and initializes this
     * engine.
     */
    private McpJsonMapper jsonMapper() {
        if (jsonMapper == null) {
            jsonMapper = withApplicationClassLoader(McpJsonDefaults::getMapper);
        }
        return jsonMapper;
    }

    /**
     * The JSON schema validator of the MCP SDK, the one its server checks the schema of a tool with, found as
     * {@link #jsonMapper()}.
     */
    private JsonSchemaValidator schemaValidator() {
        if (schemaValidator == null) {
            schemaValidator = withApplicationClassLoader(McpJsonDefaults::getSchemaValidator);
        }
        return schemaValidator;
    }

    private <T> T withApplicationClassLoader(Supplier<T> supplier) {
        ClassLoader cl = camelContext != null ? camelContext.getApplicationContextClassLoader() : null;
        if (cl == null) {
            cl = StdioMcpServerEngine.class.getClassLoader();
        }
        ClassLoader tccl = Thread.currentThread().getContextClassLoader();
        try {
            Thread.currentThread().setContextClassLoader(cl);
            return supplier.get();
        } finally {
            Thread.currentThread().setContextClassLoader(tccl);
        }
    }

    /**
     * Optional test hook: when both streams are set, the engine uses them instead of {@link System#in} and
     * {@link System#out}.
     */
    public void setTransportStreams(InputStream inputStream, OutputStream outputStream) {
        this.inputStream = inputStream;
        this.outputStream = outputStream;
    }

    @Override
    public boolean consumesServingConfiguration() {
        return true;
    }

    @Override
    protected void doStart() throws Exception {
        if (inputStream == null || outputStream == null) {
            // stdout carries the MCP protocol only: keep it for the transport, and send anything else written to
            // System.out (a stream:out endpoint, a println in a bean, a banner of a library) to stderr
            originalOut = System.out;
            System.setOut(System.err);
        }
        if (camelContext == null || camelContext.isStarted()) {
            startServer();
        } else if (!startupListenerAdded) {
            // the server reads stdin, and answers initialize, only once the routes are warmed up, which is when the
            // ai-tool, ai-resource and ai-prompt routes register, and before their consumers start
            startupListenerAdded = true;
            camelContext.addStartupListener(new ServerStartupListener());
        }
    }

    private final class ServerStartupListener implements StartupListener, Ordered {

        @Override
        public int getOrder() {
            // after the listener of the supervising route controller, which starts its routes in
            // onCamelContextFullyStarted, and before DeferServiceStartupListener, which has Ordered.LOWEST
            return Ordered.LOWEST - 1;
        }

        @Override
        public void onCamelContextStarted(CamelContext context, boolean alreadyStarted) {
            // the supervising route controller warms up and starts the routes one at a time once the context started,
            // and calls this after each of them
            if (!context.getRouteController().isSupervising()) {
                startServer();
            }
        }

        @Override
        public void onCamelContextFullyStarted(CamelContext context, boolean alreadyStarted) {
            // called after the supervising route controller started its routes in this callback, as it adds its
            // listener when it is set on the context, before this engine starts with the context
            startServer();
        }
    }

    private void startServer() {
        synchronized (registrationLock) {
            doStartServer();
        }
    }

    private void doStartServer() {
        if (server != null || !isStartingOrStarted()) {
            return;
        }
        McpJsonMapper mapper = jsonMapper();
        // the transport reads stdin as soon as the server is built, and the client may have sent its requests already
        OpenAfterRegistration input
                = new OpenAfterRegistration(originalOut == null ? inputStream : new StopOnEndOfInput(System.in));
        transport = new StdioServerTransportProvider(mapper, input, originalOut == null ? outputStream : originalOut);
        try {
            // the queued tools, resources and prompts are given to the builder: adding them to the built server would
            // notify the client that the lists changed, before the client initialized, which MCP does not allow (the
            // client gets the lists when it asks for them after the initialization)
            server = McpServer.sync(transport)
                    .serverInfo(info.serverName(), info.version())
                    .capabilities(
                            McpSchema.ServerCapabilities.builder().tools(true).resources(false, true).prompts(true).build())
                    .immediateExecution(true)
                    // the name of a tool is not checked when it is added to the built server either: a name that the
                    // strict check refuses must not keep the server from starting
                    .strictToolNameValidation(false)
                    .tools(pendingTools)
                    .resources(pendingResources)
                    .resourceTemplates(pendingResourceTemplates)
                    .prompts(pendingPrompts)
                    .build();
            pendingTools.clear();
            pendingResources.clear();
            pendingResourceTemplates.clear();
            pendingPrompts.clear();
        } finally {
            input.open();
        }
        LOG.info("MCP server '{}' serving ai-tool, ai-resource and ai-prompt routes over stdio", info.serverName());
    }

    @Override
    protected void doStop() throws Exception {
        synchronized (registrationLock) {
            stopServer();
        }
    }

    private void stopServer() {
        if (server != null) {
            // closeGracefully() shuts down the MCP sync server and its stdio transport provider
            // (including custom stdin/stdout streams when setTransportStreams was used).
            server.closeGracefully();
            server = null;
        }
        if (originalOut != null) {
            System.setOut(originalOut);
            originalOut = null;
        }
        pendingTools.clear();
        pendingResources.clear();
        pendingResourceTemplates.clear();
        pendingPrompts.clear();
        transport = null;
    }

    private void onEndOfInput() {
        if (camelContext == null || isStoppingOrStopped()) {
            return;
        }
        // the client closed stdin: the MCP stdio transport expects the server to exit then, so stop Camel (which
        // also ends Camel Main), from another thread as this is the thread that reads stdin
        LOG.info("MCP client closed stdin, stopping {}", camelContext.getName());
        Thread thread = new Thread(() -> {
            try {
                camelContext.stop();
            } catch (Exception e) {
                LOG.warn("Failed to stop {} after the MCP client closed stdin: {}", camelContext.getName(), e.getMessage());
            }
        }, "CamelMcpStdioShutdown");
        thread.start();
    }

    /**
     * Holds the reads until the queued tools, resources and prompts are added to the server.
     */
    private static final class OpenAfterRegistration extends FilterInputStream {

        private final CountDownLatch opened = new CountDownLatch(1);

        OpenAfterRegistration(InputStream in) {
            super(in);
        }

        void open() {
            opened.countDown();
        }

        @Override
        public int read() throws IOException {
            awaitOpened();
            return super.read();
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            awaitOpened();
            return super.read(b, off, len);
        }

        private void awaitOpened() throws IOException {
            try {
                opened.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException();
            }
        }
    }

    /**
     * Calls {@link #onEndOfInput()} when the input reaches its end.
     */
    private final class StopOnEndOfInput extends FilterInputStream {

        private final AtomicBoolean ended = new AtomicBoolean();

        StopOnEndOfInput(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            return checkEnd(super.read());
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            return checkEnd(super.read(b, off, len));
        }

        private int checkEnd(int n) {
            if (n == -1 && ended.compareAndSet(false, true)) {
                onEndOfInput();
            }
            return n;
        }
    }

    @Override
    public void toolAdded(McpServerTool tool) {
        McpServerFeatures.SyncToolSpecification spec = buildToolSpecification(tool);
        synchronized (registrationLock) {
            if (server == null) {
                // replaces a queued tool of the same name, as the server does, since its builder refuses duplicates
                removePendingTool(tool.name());
                pendingTools.add(spec);
                LOG.debug("MCP tool queued until stdio server starts: {}", tool.name());
                return;
            }
            addTool(spec);
        }
        LOG.debug("MCP tool added: {}", tool.name());
    }

    private void addTool(McpServerFeatures.SyncToolSpecification spec) {
        try {
            server.addTool(spec);
        } catch (IllegalArgumentException | IllegalStateException e) {
            // an invalid tool (such as its input schema)
            throw e;
        } catch (RuntimeException e) {
            // the tool is registered before the connected client is notified that the tool list changed, and that
            // notification fails when stdin is closed (the client went away); the tool must not fail the route
            LOG.warn("MCP tool {} added, but the client could not be notified: {}", spec.tool().name(), e.getMessage());
        }
    }

    @Override
    public void resourceAdded(McpServerResource resource) {
        McpSchema.Resource.Builder resourceBuilder = McpSchema.Resource.builder(resource.uri(), resource.name())
                .description(resource.description())
                .mimeType(resource.mimeType());
        if (resource.title() != null && !resource.title().isBlank()) {
            resourceBuilder.title(resource.title());
        }
        McpSchema.Resource mcpResource = resourceBuilder.build();
        McpServerFeatures.SyncResourceSpecification spec = new McpServerFeatures.SyncResourceSpecification(
                mcpResource,
                (exchange, request) -> {
                    McpResourceReadResult result = resource.handler().read();
                    if (result.isError()) {
                        throw McpError.builder(McpSchema.ErrorCodes.INTERNAL_ERROR)
                                .message(result.errorMessage())
                                .build();
                    }
                    McpSchema.ResourceContents contents;
                    if (result.blob() != null) {
                        contents = McpSchema.BlobResourceContents
                                .builder(resource.uri(), Base64.getEncoder().encodeToString(result.blob()))
                                .mimeType(resource.mimeType())
                                .build();
                    } else {
                        contents = McpSchema.TextResourceContents.builder(resource.uri(), result.text())
                                .mimeType(resource.mimeType())
                                .build();
                    }
                    return McpSchema.ReadResourceResult.builder(List.of(contents)).build();
                });
        synchronized (registrationLock) {
            if (server == null) {
                pendingResources.add(spec);
                LOG.debug("MCP resource queued until stdio server starts: {}", resource.uri());
                return;
            }
            addResource(spec);
        }
    }

    private void addResource(McpServerFeatures.SyncResourceSpecification spec) {
        try {
            server.addResource(spec);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (RuntimeException e) {
            LOG.warn("MCP resource {} added, but the client could not be notified: {}",
                    spec.resource().uri(), e.getMessage());
        }
    }

    @Override
    public void resourceRemoved(String resourceUri) {
        synchronized (registrationLock) {
            pendingResources.removeIf(spec -> resourceUri.equals(spec.resource().uri()));
            if (server == null) {
                return;
            }
            try {
                server.removeResource(resourceUri);
                LOG.debug("MCP resource removed: {}", resourceUri);
            } catch (Exception e) {
                LOG.debug("Failed to remove MCP resource {}: {}", resourceUri, e.getMessage());
            }
        }
    }

    @Override
    public boolean supportsResources() {
        return true;
    }

    @Override
    public void resourceTemplateAdded(McpServerResourceTemplate resourceTemplate) {
        McpSchema.ResourceTemplate.Builder builder = McpSchema.ResourceTemplate
                .builder(resourceTemplate.uriTemplate(), resourceTemplate.name())
                .description(resourceTemplate.description())
                .mimeType(resourceTemplate.mimeType());
        if (resourceTemplate.title() != null && !resourceTemplate.title().isBlank()) {
            builder.title(resourceTemplate.title());
        }
        McpServerFeatures.SyncResourceTemplateSpecification spec = new McpServerFeatures.SyncResourceTemplateSpecification(
                builder.build(),
                (exchange, request) -> {
                    McpResourceReadResult result = resourceTemplate.handler().read(request.uri());
                    if (result.isError()) {
                        throw McpError.builder(McpSchema.ErrorCodes.INTERNAL_ERROR)
                                .message(result.errorMessage())
                                .build();
                    }
                    McpSchema.ResourceContents contents;
                    if (result.blob() != null) {
                        contents = McpSchema.BlobResourceContents
                                .builder(request.uri(), Base64.getEncoder().encodeToString(result.blob()))
                                .mimeType(resourceTemplate.mimeType())
                                .build();
                    } else {
                        contents = McpSchema.TextResourceContents.builder(request.uri(), result.text())
                                .mimeType(resourceTemplate.mimeType())
                                .build();
                    }
                    return McpSchema.ReadResourceResult.builder(List.of(contents)).build();
                });
        synchronized (registrationLock) {
            if (server == null) {
                pendingResourceTemplates.add(spec);
                LOG.debug("MCP resource template queued until stdio server starts: {}", resourceTemplate.uriTemplate());
                return;
            }
            addResourceTemplate(spec);
        }
    }

    private void addResourceTemplate(McpServerFeatures.SyncResourceTemplateSpecification spec) {
        try {
            server.addResourceTemplate(spec);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (RuntimeException e) {
            LOG.warn("MCP resource template {} added, but the client could not be notified: {}",
                    spec.resourceTemplate().uriTemplate(), e.getMessage());
        }
    }

    @Override
    public void resourceTemplateRemoved(String uriTemplate) {
        synchronized (registrationLock) {
            pendingResourceTemplates.removeIf(spec -> uriTemplate.equals(spec.resourceTemplate().uriTemplate()));
            if (server == null) {
                return;
            }
            try {
                // the SDK notifies resources/list_changed itself
                server.removeResourceTemplate(uriTemplate);
                LOG.debug("MCP resource template removed: {}", uriTemplate);
            } catch (Exception e) {
                LOG.debug("Failed to remove MCP resource template {}: {}", uriTemplate, e.getMessage());
            }
        }
    }

    @Override
    public boolean supportsResourceTemplates() {
        return true;
    }

    int pendingResourceCount() {
        synchronized (registrationLock) {
            return pendingResources.size();
        }
    }

    int pendingResourceTemplateCount() {
        synchronized (registrationLock) {
            return pendingResourceTemplates.size();
        }
    }

    @Override
    public void promptAdded(McpServerPrompt prompt) {
        McpServerFeatures.SyncPromptSpecification spec = McpPromptSdkSupport.buildSpecification(prompt, jsonMapper());
        synchronized (registrationLock) {
            if (server == null) {
                pendingPrompts.add(spec);
                LOG.debug("MCP prompt queued until stdio server starts: {}", prompt.name());
                return;
            }
            addPrompt(spec);
        }
    }

    private void addPrompt(McpServerFeatures.SyncPromptSpecification spec) {
        try {
            server.addPrompt(spec);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (RuntimeException e) {
            LOG.warn("MCP prompt {} added, but the client could not be notified: {}",
                    spec.prompt().name(), e.getMessage());
        }
    }

    @Override
    public void promptRemoved(String promptName) {
        synchronized (registrationLock) {
            for (Iterator<McpServerFeatures.SyncPromptSpecification> iterator = pendingPrompts.iterator();
                 iterator.hasNext();) {
                if (promptName.equals(iterator.next().prompt().name())) {
                    iterator.remove();
                }
            }
            if (server == null) {
                return;
            }
            try {
                server.removePrompt(promptName);
                LOG.debug("MCP prompt removed: {}", promptName);
            } catch (Exception e) {
                LOG.debug("Failed to remove MCP prompt {}: {}", promptName, e.getMessage());
            }
        }
    }

    @Override
    public boolean supportsPrompts() {
        return true;
    }

    @Override
    public void toolRemoved(String toolName) {
        synchronized (registrationLock) {
            removePendingTool(toolName);
            if (server == null) {
                return;
            }
            try {
                server.removeTool(toolName);
                LOG.debug("MCP tool removed: {}", toolName);
            } catch (Exception e) {
                LOG.debug("Failed to remove MCP tool {}: {}", toolName, e.getMessage());
            }
        }
    }

    private void removePendingTool(String toolName) {
        for (Iterator<McpServerFeatures.SyncToolSpecification> iterator = pendingTools.iterator(); iterator.hasNext();) {
            if (toolName.equals(iterator.next().tool().name())) {
                iterator.remove();
            }
        }
    }

    private McpServerFeatures.SyncToolSpecification buildToolSpecification(McpServerTool tool) {
        McpSchema.Tool mcpTool = buildValidMcpTool(tool);
        return McpServerFeatures.SyncToolSpecification.builder()
                .tool(mcpTool)
                .callHandler((exchange, request) -> {
                    Map<String, Object> arguments = request.arguments() != null ? request.arguments() : Map.of();
                    McpToolCallResult result = tool.handler().call(arguments);
                    McpSchema.CallToolResult.Builder builder = McpSchema.CallToolResult.builder()
                            .addTextContent(result.text())
                            .isError(result.isError());
                    if (result.meta() != null) {
                        builder.meta(result.meta());
                    }
                    return builder.build();
                })
                .build();
    }

    /**
     * Builds the tool, refusing it when its schema is not a valid JSON Schema document, as the MCP SDK server would
     * when the tool is added to it: checked before the tool is queued or added, so it is refused alike before and after
     * the server starts. The output schema is not served over stdio, so it is not checked.
     */
    private McpSchema.Tool buildValidMcpTool(McpServerTool tool) {
        try {
            McpSchema.Tool mcpTool = buildMcpTool(tool);
            schemaValidator().assertConforms("Tool '" + tool.name() + "' inputSchema", mcpTool.inputSchema());
            return mcpTool;
        } catch (IllegalArgumentException e) {
            throw new McpServerRefusedException(
                    "MCP tool '" + tool.name() + "' has an invalid input schema: " + e.getMessage(), e);
        }
    }

    private McpSchema.Tool buildMcpTool(McpServerTool tool) {
        String schema = tool.inputSchemaJson() != null ? tool.inputSchemaJson() : EMPTY_OBJECT_SCHEMA;
        McpSchema.Tool.Builder builder = McpSchema.Tool.builder(tool.name(), jsonMapper(), schema)
                .description(tool.description());
        applyAnnotations(builder, tool.annotations());
        return builder.build();
    }

    private static void applyAnnotations(McpSchema.Tool.Builder builder, AiToolAnnotations annotations) {
        if (annotations == null) {
            return;
        }
        if (annotations.title() != null) {
            builder.title(annotations.title());
        }
        McpSchema.ToolAnnotations.Builder hintBuilder = McpSchema.ToolAnnotations.builder();
        boolean hasHints = false;
        if (annotations.readOnlyHint() != null) {
            hintBuilder.readOnlyHint(annotations.readOnlyHint());
            hasHints = true;
        }
        if (annotations.destructiveHint() != null) {
            hintBuilder.destructiveHint(annotations.destructiveHint());
            hasHints = true;
        }
        if (annotations.idempotentHint() != null) {
            hintBuilder.idempotentHint(annotations.idempotentHint());
            hasHints = true;
        }
        if (annotations.openWorldHint() != null) {
            hintBuilder.openWorldHint(annotations.openWorldHint());
            hasHints = true;
        }
        if (hasHints) {
            builder.annotations(hintBuilder.build());
        }
    }
}
