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
package org.apache.camel.cli.connector;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ClassLoadingMXBean;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.RuntimeMXBean;
import java.lang.management.ThreadMXBean;
import java.math.BigDecimal;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.ConsumerTemplate;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.Expression;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.Route;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.api.management.ManagedCamelContext;
import org.apache.camel.api.management.mbean.ManagedProcessorMBean;
import org.apache.camel.api.management.mbean.ManagedRouteMBean;
import org.apache.camel.builder.ModelRoutesBuilder;
import org.apache.camel.builder.ThreadPoolBuilder;
import org.apache.camel.console.DevConsole;
import org.apache.camel.console.DevConsoleRegistry;
import org.apache.camel.impl.console.SendDevConsole;
import org.apache.camel.model.HasExpressionType;
import org.apache.camel.model.ProcessorDefinition;
import org.apache.camel.model.ProcessorDefinitionHelper;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.language.ExpressionDefinition;
import org.apache.camel.spi.BacklogDebugger;
import org.apache.camel.spi.BacklogTracer;
import org.apache.camel.spi.BrowsableEndpoint;
import org.apache.camel.spi.CliConnector;
import org.apache.camel.spi.CliConnectorFactory;
import org.apache.camel.spi.ContextReloadStrategy;
import org.apache.camel.spi.EndpointUriFactory;
import org.apache.camel.spi.Language;
import org.apache.camel.spi.PeriodTaskScheduler;
import org.apache.camel.spi.PropertiesComponent;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.ResourceLoader;
import org.apache.camel.spi.ResourceReloadStrategy;
import org.apache.camel.spi.RoutesLoader;
import org.apache.camel.spi.RuntimeEndpointRegistry;
import org.apache.camel.spi.ShutdownPrepared;
import org.apache.camel.spi.annotations.PeriodicTask;
import org.apache.camel.support.BodyFacts;
import org.apache.camel.support.FileWatcherResourceReloadStrategy;
import org.apache.camel.support.LoadOnDemandReloadStrategy;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.PatternHelper;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.PropertyBindingSupport;
import org.apache.camel.support.component.PropertyConfigurerSupport;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.StopWatch;
import org.apache.camel.util.URISupport;
import org.apache.camel.util.concurrent.ThreadHelper;
import org.apache.camel.util.concurrent.ThreadPoolRejectedPolicy;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * CLI Connector for local management of Camel integrations from Camel CLI.
 * <p>
 * Executes the actions and collects the snapshots; the {@link CliConnectorTransport} (files in <code>~/.camel</code> by
 * default) moves them between the tool and this connector.
 */
public class LocalCliConnector extends ServiceSupport
        implements CliConnector, CamelContextAware, CliActionDispatcher, CliSnapshotProducer {

    private static final Logger LOG = LoggerFactory.getLogger(LocalCliConnector.class);

    private static final int BODY_MAX_CHARS = 128 * 1024;
    private static final long SEMANTIC_CONSOLE_RETRY_NANOS = TimeUnit.SECONDS.toNanos(5);

    private final CliConnectorFactory cliConnectorFactory;
    private CamelContext camelContext;
    private CliConnectorTransport transport;
    private String platform;
    private String platformVersion;
    private String mainClass;
    private volatile ExecutorService terminateExecutor;
    private ExecutorService semanticExecutor;
    private ExecutorService auditExecutor;
    private ExecutorService sendExecutor;
    private ExecutorService singleSendExecutor;
    private ReplayedCalls.Start replayStart;
    private StubAnswers stubAnswers;
    private final AtomicLong semanticConsoleLookup = new AtomicLong(System.nanoTime() - SEMANTIC_CONSOLE_RETRY_NANOS);
    private ProducerTemplate producer;
    private ConsumerTemplate consumer;
    // where the running action writes its result (actions run on one thread at a time)
    private CliActionOutput actionOutput;
    private byte[] lastSource;
    private ExpressionDefinition lastSourceExpression;

    public LocalCliConnector(CliConnectorFactory cliConnectorFactory) {
        this.cliConnectorFactory = cliConnectorFactory;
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
    protected void doStart() throws Exception {
        // what platform are we running
        mainClass = cliConnectorFactory.getRuntimeStartClass();
        if (mainClass == null) {
            mainClass = camelContext.getGlobalOption("CamelMainClass");
        }
        platform = cliConnectorFactory.getRuntime();
        if (platform == null) {
            // use camel context name to guess platform if not specified
            String sn = camelContext.getClass().getSimpleName().toLowerCase(Locale.ROOT);
            if (sn.contains("boot")) {
                platform = "Spring Boot";
            } else if (sn.contains("spring")) {
                platform = "Spring";
            } else if (sn.contains("quarkus")) {
                platform = "Quarkus";
            } else if (sn.contains("osgi")) {
                platform = "Karaf";
            } else if (sn.contains("cdi")) {
                platform = "CDI";
            } else if (camelContext.getName().equals("CamelJBang")) {
                platform = "JBang";
            } else {
                platform = "Camel";
            }
        }
        platformVersion = cliConnectorFactory.getRuntimeVersion();
        producer = camelContext.createProducerTemplate();
        consumer = camelContext.createConsumerTemplate();
        startStubAnswers();

        if (transport == null) {
            transport = createTransport(
                    camelContext.getPropertiesComponent().resolveProperty("camel.cli.transport").orElse("file"));
            transport.configure(camelContext, this, this, this::sigterm);
        }
        ServiceHelper.startService(transport);
    }

    /** camel run --stub-answers: before the routes start to send. */
    private void startStubAnswers() {
        String folder = camelContext.getPropertiesComponent().resolveProperty(StubAnswers.FOLDER).orElse(null);
        // a tool such as camel export resolves a property to a placeholder
        if (folder == null || folder.isBlank() || PropertyConfigurerSupport.MAGIC_VALUE.equals(folder)) {
            return;
        }
        try {
            double delay = StubAnswers.delay(
                    camelContext.getPropertiesComponent().resolveProperty(StubAnswers.DELAY).orElse(null));
            stubAnswers = StubAnswers.read(Path.of(folder), delay);
            camelContext.getCamelContextExtension().addSendHook(stubAnswers);
            LOG.info("The stubs give the answers of {} recorded calls in {}", stubAnswers.size(), folder);
        } catch (IOException | IllegalArgumentException e) {
            // the integration runs, with stubs that give no answers
            LOG.warn("Cannot use the recorded answers in {} due to: {}", folder, e.getMessage());
        }
    }

    /**
     * Creates the transport for the <code>camel.cli.transport</code> property.
     */
    protected CliConnectorTransport createTransport(String name) {
        if ("websocket".equalsIgnoreCase(name)) {
            return new WebSocketCliConnectorTransport();
        }
        // never fail: tooling (camel export, transform, kubernetes) runs Camel with properties resolved to placeholders
        boolean placeholder = PropertyConfigurerSupport.MAGIC_VALUE.equals(name)
                || name.startsWith(PropertiesComponent.PREFIX_TOKEN) || "camel.cli.transport".equals(name);
        if (!"file".equalsIgnoreCase(name) && !placeholder) {
            LOG.warn("Unknown camel.cli.transport: {} (supported: file, websocket). Using file.", name);
        }
        return new FileCliConnectorTransport();
    }

    @Override
    public void updateDelay(int delay) {
        if (transport != null) {
            transport.updateDelay(delay);
        }
    }

    @Override
    public void sigterm() {
        // spawn a thread that terminates, so we can keep this thread to update status
        terminateExecutor = Executors.newSingleThreadExecutor(r -> {
            String threadName = ThreadHelper.resolveThreadName(null, "Terminate JVM task");
            return new Thread(r, threadName);
        });
        terminateExecutor.submit(new Runnable() {
            @Override
            public void run() {
                LOG.info("Camel CLI connector terminating JVM");
                try {
                    // if we are debugging then detach before stopping camel
                    BacklogDebugger debugger = camelContext.hasService(BacklogDebugger.class);
                    if (debugger instanceof ShutdownPrepared sp) {
                        sp.prepareShutdown(false, true);
                    }
                    ServiceHelper.stopAndShutdownServices(debugger);
                    camelContext.stop();
                } finally {
                    ServiceHelper.stopAndShutdownService(this);
                }
            }
        });
        // the thread ends once the task is done: a non-daemon thread left waiting for more tasks keeps the JVM
        // running (Spring Boot)
        terminateExecutor.shutdown();
    }

    @Override
    public CompletableFuture<Boolean> dispatchAsync(JsonObject root, CliActionOutput output) {
        if ("send".equals(root.getString("action"))) {
            return RepeatedSend.isRepeated(root) ? repeatedSend(root, output) : singleSend(root, output);
        }
        boolean auditQuery = "semantic-audit".equals(root.getString("action"));
        if (!auditQuery && !"semantic-evaluate".equals(root.getString("action"))) {
            return CliActionDispatcher.super.dispatchAsync(root, output);
        }
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        FutureTask<Void> task = new FutureTask<>(() -> {
            try {
                // Capture this request's output; never use the dispatcher's mutable actionOutput from a worker.
                output.write(semanticResult(root));
                result.complete(true);
            } catch (Exception e) {
                result.completeExceptionally(e);
            }
            return null;
        });
        result.orTimeout(auditQuery ? 8 : 55, TimeUnit.SECONDS).whenComplete((value, failure) -> {
            if (failure != null) {
                task.cancel(true);
            }
        });
        try {
            synchronized (this) {
                if (isStoppingOrStopped()) {
                    throw new IllegalStateException("CLI connector is stopping or stopped");
                }
                if (auditQuery) {
                    if (auditExecutor == null) {
                        auditExecutor = newSemanticExecutor("cli-semantic-audit", "CliSemanticAudit");
                    }
                    auditExecutor.execute(task);
                } else {
                    if (semanticExecutor == null) {
                        semanticExecutor = newSemanticExecutor("cli-semantic-evaluation", "CliSemanticEvaluation");
                    }
                    semanticExecutor.execute(task);
                }
            }
        } catch (RejectedExecutionException busy) {
            result.completeExceptionally(new IllegalStateException(
                    auditQuery
                            ? "Busy: semantic audit queries are already running"
                            : "Busy: semantic evaluations are already running"));
        } catch (Exception e) {
            result.completeExceptionally(e);
        }
        return result;
    }

    /**
     * The send action with a repeat or a folder of messages, on a thread of its own: it may take a while, and the
     * status and the other actions go on meanwhile. The transport cancels it when the client gives up the request.
     */
    private CompletableFuture<Boolean> repeatedSend(JsonObject root, CliActionOutput output) {
        return send(output, () -> repeatedSendResult(root), () -> {
            if (sendExecutor == null) {
                sendExecutor = new ThreadPoolBuilder(camelContext).poolSize(2).maxPoolSize(2).maxQueueSize(0)
                        .rejectedPolicy(ThreadPoolRejectedPolicy.Abort).build("cli-repeated-send", "CliRepeatedSend");
            }
            return sendExecutor;
        }, "Busy: two repeated sends are already running");
    }

    /**
     * The send action of one message, on a thread of its own, as an InOut send or a poll waits for the reply or the
     * message (up to the timeout of the client), and the connector thread must go on writing the status and looking for
     * the lock file, which camel stop deletes (CAMEL-26911). One at a time and in order, as they were on the connector
     * thread.
     */
    private CompletableFuture<Boolean> singleSend(JsonObject root, CliActionOutput output) {
        return send(output, () -> sendResult(root), () -> {
            if (singleSendExecutor == null) {
                singleSendExecutor = new ThreadPoolBuilder(camelContext).poolSize(1).maxPoolSize(1).maxQueueSize(100)
                        .rejectedPolicy(ThreadPoolRejectedPolicy.Abort).build("cli-single-send", "CliSend");
            }
            return singleSendExecutor;
        }, "Busy: 100 sends are already waiting");
    }

    private CompletableFuture<Boolean> send(
            CliActionOutput output, Callable<JsonObject> send, Callable<ExecutorService> executor, String busy) {
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        FutureTask<Void> task = new FutureTask<>(() -> {
            try {
                // capture this request's output; never use the dispatcher's mutable actionOutput from a worker
                output.write(send.call());
                result.complete(true);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                result.cancel(true);
            } catch (Exception e) {
                result.completeExceptionally(e);
            }
            return null;
        });
        result.whenComplete((value, failure) -> {
            if (failure != null) {
                task.cancel(true);
            }
        });
        try {
            synchronized (this) {
                if (isStoppingOrStopped()) {
                    throw new IllegalStateException("CLI connector is stopping or stopped");
                }
                executor.call().execute(task);
            }
        } catch (RejectedExecutionException e) {
            result.completeExceptionally(new IllegalStateException(busy));
        } catch (Exception e) {
            result.completeExceptionally(e);
        }
        return result;
    }

    private JsonObject repeatedSendResult(JsonObject root) throws Exception {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("send");
        if (dc == null) {
            return new JsonObject();
        }
        if (root.getBooleanOrDefault("poll", false)) {
            throw new IllegalArgumentException("A poll does not repeat: send with repeat, or poll once");
        }
        waitUntilStarted();
        return RepeatedSend.send(dc, sendOptions(root), sendHeaders(root), root.getString("body"),
                root.getLongOrDefault("repeat", 0), root.getLongOrDefault("interval", 0),
                root.getLongOrDefault("intervalMax", 0));
    }

    private ExecutorService newSemanticExecutor(String source, String name) throws Exception {
        return new ThreadPoolBuilder(camelContext).poolSize(2).maxPoolSize(2).maxQueueSize(0)
                .rejectedPolicy(ThreadPoolRejectedPolicy.Abort).build(source, name);
    }

    @Override
    public boolean dispatch(JsonObject root, CliActionOutput output) throws Exception {
        CliActionOutput prevOutput = this.actionOutput;
        try {
            this.actionOutput = output;

            if (LOG.isDebugEnabled()) {
                LOG.debug("Action: {}", root);
            }

            String action = root.getString("action");
            if ("route".equals(action)) {
                doActionRouteTask(root);
            } else if ("processor".equals(action)) {
                doActionProcessorTask(root);
            } else if ("logger".equals(action)) {
                doActionLoggerTask(root);
            } else if ("gc".equals(action)) {
                System.gc();
            } else if ("eval".equals(action)) {
                doActionEvalTask(root);
            } else if ("load".equals(action)) {
                doActionLoadTask(root);
            } else if ("reload".equals(action)) {
                doActionReloadTask(root);
            } else if ("debug".equals(action)) {
                doActionDebugTask(root);
            } else if ("reset-stats".equals(action)) {
                doActionResetStatsTask();
            } else if ("jvm".equals(action)) {
                doActionJvmTask();
            } else if ("thread-dump".equals(action)) {
                doActionThreadDumpTask();
            } else if ("heap-histogram".equals(action)) {
                doActionHeapHistogramTask();
            } else if ("top-processors".equals(action)) {
                doActionTopProcessorsTask();
            } else if ("source".equals(action)) {
                doActionSourceTask(root);
            } else if ("rest-spec".equals(action)) {
                doActionRestSpecTask(root);
            } else if ("route-dump".equals(action)) {
                doActionRouteDumpTask(root);
            } else if ("timeline".equals(action)) {
                doActionTimelineTask(root);
            } else if ("sanitizer".equals(action)) {
                doActionSanitizerTask(root);
            } else if ("route-structure".equals(action)) {
                doActionRouteStructureTask(root);
            } else if ("route-topology".equals(action)) {
                doActionRouteTopologyTask(root);
            } else if ("processor-detail".equals(action)) {
                doActionProcessorDetailTask(root);
            } else if ("route-controller".equals(action)) {
                doActionRouteControllerTask(root);
            } else if ("startup-recorder".equals(action)) {
                doActionStartupRecorder();
            } else if ("stub".equals(action)) {
                doActionStubTask(root);
            } else if ("send".equals(action)) {
                doActionSendTask(root);
            } else if ("replay-calls".equals(action)) {
                doActionReplayCallsTask(root);
            } else if ("transform".equals(action)) {
                doActionTransformTask(root);
            } else if ("bean".equals(action)) {
                doActionBeanTask(root);
            } else if ("kafka".equals(action)) {
                doActionKafkaTask();
            } else if ("trace".equals(action)) {
                doActionTraceTask(root);
            } else if ("browse".equals(action)) {
                doActionBrowseTask(root);
            } else if ("span".equals(action)) {
                doActionSpanTask(root);
            } else if ("genai".equals(action)) {
                doActionGenAiTask(root);
            } else if ("receive".equals(action)) {
                doActionReceiveTask(root);
            } else if ("readme".equals(action)) {
                doActionReadmeTask(root);
            } else if ("sql-query".equals(action)) {
                doActionSqlQueryTask(root);
            } else if ("sql-update-row".equals(action)) {
                doActionSqlUpdateRowTask(root);
            } else if ("heap-dump".equals(action)) {
                doActionHeapDumpTask(root);
            } else if ("jfr-memory-leak".equals(action)) {
                doActionJfrMemoryLeakTask(root);
            } else if ("jfr".equals(action)) {
                doActionJfrTask(root);
            } else if ("cli-debug".equals(action)) {
                doActionCliDebug(root);
            } else if ("semantic-metadata".equals(action) || "semantic-evaluate".equals(action)
                    || "semantic-audit".equals(action) || "semantic-monitoring".equals(action)) {
                doActionSemanticTask(root);
            } else if ("spring-boot-configuration".equals(action)) {
                doActionSpringBootConfigurationTask(root);
            } else if ("type-converters".equals(action)) {
                doActionTypeConvertersTask();
            } else if ("transformers".equals(action)) {
                doActionTransformersTask();
            } else if ("vault-refresh".equals(action)) {
                doActionVaultRefreshTask();
            } else if ("chaos".equals(action)) {
                ChaosAction.dispatch(camelContext, root, actionOutput);
            } else {
                return false;
            }
            return true;
        } finally {
            this.actionOutput = prevOutput;
        }
    }

    private void writeOutput(JsonObject result) throws IOException {
        actionOutput.write(result);
    }

    private void reportError(String message) {
        actionOutput.error(message);
    }

    private void reportNotFound(String message) {
        actionOutput.notFound(message);
    }

    private void doActionReadmeTask(JsonObject root) throws Exception {
        String readmeFiles = camelContext.getPropertiesComponent()
                .resolveProperty("camel.jbang.readmeFiles").orElse(null);
        JsonObject json = new JsonObject();
        if (readmeFiles != null) {
            String filter = root.getString("filter");
            for (String f : readmeFiles.split(",")) {
                if (filter == null || f.contains(filter)) {
                    File file = new File(f);
                    if (file.isFile() && file.exists()) {
                        json.put("file", f);
                        json.put("content", Files.readString(file.toPath()));
                        break;
                    }
                }
            }
        }
        writeOutput(json);
    }

    private void doActionCliDebug(JsonObject root) {
        String command = root.getString("command");
        String breakpoint = root.getString("breakpoint");
        BacklogDebugger debugger = camelContext.hasService(BacklogDebugger.class);
        if (debugger != null) {
            if ("attach".equals(command)) {
                if (breakpoint != null) {
                    debugger.setInitialBreakpoints(breakpoint);
                }
                debugger.enableDebugger();
                debugger.attach();
            } else if ("detach".equals(command)) {
                debugger.detach();
            }
        }
    }

    private void doActionTransformTask(JsonObject root) throws Exception {
        StopWatch watch = new StopWatch();
        long timestamp = System.currentTimeMillis();
        String source = root.getString("source");
        String language = root.getString("language");
        String component = root.getString("component");
        String dataformat = root.getString("dataformat");
        String template = Jsoner.unescape(root.getStringOrDefault("template", ""));
        if (component == null && template.startsWith("file:")) {
            template = "resource:" + template;
        }
        String body = Jsoner.unescape(root.getString("body"));
        InputStream is = null;
        Object b = body;
        // the AI tool sends a sample body as text, which is never a file to read (CAMEL-24908)
        if (body.startsWith("file:") && !root.getBooleanOrDefault("bodyIsText", false)) {
            File file = new File(body.substring(5));
            is = new FileInputStream(file);
            b = IOHelper.loadText(is);
        }
        // the body as data, a Map or a List, to marshal as a route has it after unmarshal: json (CAMEL-24908)
        Object bodyData = root.get("data");
        if (bodyData instanceof Map || bodyData instanceof Collection) {
            b = asUnmarshalled(bodyData);
        }
        final Object inputBody = b;
        Map<String, Object> map = null;
        Collection<JsonObject> headers = root.getCollection("headers");
        if (headers != null) {
            map = new LinkedHashMap<>();
            for (JsonObject jo : headers) {
                map.put(jo.getString("key"), jo.getString("value"));
            }
        }
        final Map<String, Object> inputHeaders = map;
        Map<String, Object> map2 = null;
        Collection<JsonObject> options = root.getCollection("options");
        if (options != null) {
            map2 = new LinkedHashMap<>();
            for (JsonObject jo : options) {
                map2.put(jo.getString("key"), jo.getString("value"));
            }
        }
        final Map<String, Object> inputOptions = map2;
        Exchange out = camelContext.getCamelContextExtension().getExchangeFactory().create(false);
        // a probe of the CLI (camel_eval_dataformat, camel transform message), not a message of the integration: it
        // emits no events, so a failed transform is no error in the error registry of the integration (CAMEL-28611)
        out.getExchangeExtension().setNotifyEvent(true);
        try {
            if (source != null) {
                Integer sourceLine = LoggerHelper.extractSourceLocationLineNumber(source);
                String sourceId = LoggerHelper.extractSourceLocationId(source);
                source = LoggerHelper.stripSourceLocationLineNumber(source);
                LOG.debug("Source: {} line: {} id: {}", source, sourceLine, sourceId);

                boolean update = true;
                File f = new File(source);
                if (f.isFile() && f.exists()) {
                    byte[] data = Files.readAllBytes(f.toPath());
                    if (Arrays.equals(lastSource, data)) {
                        LOG.debug("Source file: {} is not updated since last", source);
                        update = false;
                    }
                    lastSource = data;
                }
                if (update) {
                    if (sourceLine != null) {
                        LOG.info("Transforming from source: {}:{}", source, sourceLine);
                    } else if (sourceId != null) {
                        LOG.info("Transforming from source: {}:{}", source, sourceId);
                    } else {
                        LOG.info("Transforming from source: {}", source);
                    }

                    // load route definition
                    if (!source.startsWith("file:")) {
                        source = "file:" + source;
                    }
                    // load the source via routes loader, and find the builders, which we can use to get to the model
                    Resource res = camelContext.getCamelContextExtension().getContextPlugin(ResourceLoader.class)
                            .resolveResource(source);
                    RoutesLoader loader = camelContext.getCamelContextExtension().getContextPlugin(RoutesLoader.class);
                    Collection<RoutesBuilder> builders = loader.findRoutesBuilders(res);
                    for (RoutesBuilder builder : builders) {
                        // use the model as we just want to find the EIP with the inlined expression
                        ModelRoutesBuilder mrb = (ModelRoutesBuilder) builder;
                        // must prepare model before we can access them
                        mrb.prepareModel(camelContext);
                        // find the EIP with the inlined expression to use
                        ExpressionDefinition found = null;
                        for (RouteDefinition rd : mrb.getRoutes().getRoutes()) {
                            Collection<ProcessorDefinition> defs
                                    = ProcessorDefinitionHelper.filterTypeInOutputs(rd.getOutputs(),
                                            ProcessorDefinition.class);
                            for (ProcessorDefinition p : defs) {
                                if (p instanceof HasExpressionType et) {
                                    ExpressionDefinition def = et.getExpressionType();
                                    if (def != null) {
                                        if (sourceLine != null) {
                                            if (p.getLineNumber() == -1 || p.getLineNumber() <= sourceLine) {
                                                found = def;
                                            }
                                        } else if (sourceId != null) {
                                            if (sourceId.equals(p.getId()) || sourceId.equals(def.getId())) {
                                                found = def;
                                            }
                                        } else {
                                            found = def;
                                        }
                                    }
                                }
                            }
                            if (found != null) {
                                lastSourceExpression = found;
                            }
                        }
                    }
                }
                if (lastSourceExpression != null) {
                    // create dummy exchange with
                    out.setPattern(ExchangePattern.InOut);
                    out.getMessage().setBody(inputBody);
                    if (inputHeaders != null) {
                        out.getMessage().setHeaders(inputHeaders);
                    }
                    String result = lastSourceExpression.evaluate(out, String.class);
                    out.getMessage().setBody(result);
                }
            } else if (component != null) {
                // transform via component
                out.setPattern(ExchangePattern.InOut);
                out.getMessage().setBody(inputBody);
                if (inputHeaders != null) {
                    out.getMessage().setHeaders(inputHeaders);
                }
                String uri = component + ":" + template;
                // must disable any kind of content cache on the component, so template is always reloaded
                EndpointUriFactory euf = camelContext.getCamelContextExtension().getEndpointUriFactory(component);
                if (euf.propertyNames().contains("contentCache")) {
                    uri = uri + "?contentCache=false";
                }
                if (inputOptions != null) {
                    uri = URISupport.appendParametersToURI(uri, inputOptions);
                }
                out = producer.send(uri, out);
            } else if (dataformat != null) {
                // transform via dataformat
                out.setPattern(ExchangePattern.InOut);
                out.getMessage().setBody(inputBody);
                if (inputHeaders != null) {
                    out.getMessage().setHeaders(inputHeaders);
                }
                // unmarshal, or marshal (CAMEL-24908)
                String direction = "marshal".equals(root.getString("direction")) ? "marshal" : "unmarshal";
                String uri = "dataformat:" + dataformat + ":" + direction;
                if (inputOptions != null) {
                    uri = URISupport.appendParametersToURI(uri, inputOptions);
                }
                out = producer.send(uri, out);
            } else {
                // transform via language
                Language lan = camelContext.resolveLanguage(language);
                Expression exp = lan.createExpression(template);
                // configure expression if options provided
                if (inputOptions != null) {
                    PropertyBindingSupport.build()
                            .withCamelContext(camelContext).withTarget(exp).withProperties(inputOptions).bind();
                }
                exp.init(camelContext);
                // create dummy exchange with
                out.setPattern(ExchangePattern.InOut);
                out.getMessage().setBody(inputBody);
                if (inputHeaders != null) {
                    out.getMessage().setHeaders(inputHeaders);
                }
                String result = exp.evaluate(out, String.class);
                out.getMessage().setBody(result);
            }
            IOHelper.close(is);
        } catch (Exception e) {
            out.setException(e);
        }
        if (out.getException() != null) {
            JsonObject jo = new JsonObject();
            if (language != null) {
                jo.put("language", language);
            }
            if (source != null) {
                jo.put("source", source);
            }
            jo.put("exchangeId", out.getExchangeId());
            jo.put("timestamp", timestamp);
            jo.put("elapsed", watch.taken());
            jo.put("status", "failed");
            // avoid double wrap
            jo.put("exception",
                    MessageHelper.dumpExceptionAsJSonObject(out.getException()).getMap("exception"));
            writeOutput(jo);
        } else {
            JsonObject jo = new JsonObject();
            if (language != null) {
                jo.put("language", language);
            }
            if (source != null) {
                jo.put("source", source);
            }
            jo.put("exchangeId", out.getExchangeId());
            jo.put("timestamp", timestamp);
            jo.put("elapsed", watch.taken());
            jo.put("status", "success");
            // avoid double wrap
            jo.put("message", MessageHelper.dumpAsJSonObject(out.getMessage(), true, true, true, true, true, true,
                    BODY_MAX_CHARS).getMap("message"));
            // the shape of a body that is data, a Map or a List (CAMEL-24908)
            Object outBody = out.getMessage().getBody();
            String shape = BodyFacts.shape(outBody);
            if (shape != null) {
                jo.put("bodyShape", shape);
                // and as JSON, which reads better than its toString
                try {
                    jo.put("bodyJson", Jsoner.serialize(outBody));
                } catch (RuntimeException e) {
                    // a value JSON does not have: the message has its text
                }
            }
            writeOutput(jo);
        }
        camelContext.getCamelContextExtension().getExchangeFactory().release(out);
    }

    private void doActionSendTask(JsonObject root) throws Exception {
        // a transport that dispatches on its own thread, rather than with dispatchAsync
        writeOutput(RepeatedSend.isRepeated(root) ? repeatedSendResult(root) : sendResult(root));
    }

    private JsonObject sendResult(JsonObject root) throws Exception {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("send");
        if (dc == null) {
            return new JsonObject();
        }
        waitUntilStarted();

        final Map<String, Object> args = sendOptions(root);
        String body = root.getString("body");
        if (root.get("types") instanceof JsonObject types) {
            // a recorded message (camel cmd replay), with the types its body and headers had
            RecordedTypes recorded = new RecordedTypes(types);
            // and the answers of the external systems it calls
            ReplayedCalls calls = replayedCalls(root);
            args.put("body", new SendDevConsole.Input(
                    recorded.body(body), recorded.headers(root.getCollection("headers")),
                    calls != null ? calls::start : null));
            JsonObject answer = (JsonObject) dc.call(DevConsole.MediaType.JSON, args);
            if (calls != null) {
                answer.put("calls", calls.report(root.getCollection("callsGone")));
            }
            return answer;
        } else {
            if (body != null) {
                args.put("body", body);
            }
            args.putAll(sendHeaders(root));
        }
        return (JsonObject) dc.call(DevConsole.MediaType.JSON, args);
    }

    private static ReplayedCalls replayedCalls(JsonObject root) {
        return root.get("calls") instanceof JsonArray calls
                ? new ReplayedCalls(calls, root.getDoubleOrDefault("callsDelay", 1)) : null;
    }

    /**
     * The recorded calls for a message that is not sent with the send action, as it is an HTTP request: with a route,
     * for the next exchange of that route, and without, to end it and answer what went differently.
     */
    private void doActionReplayCallsTask(JsonObject root) throws Exception {
        JsonObject answer = new JsonObject();
        if (replayStart != null) {
            answer.put("calls", replayStart.stop(camelContext, root.getCollection("callsGone")));
            replayStart = null;
        }
        String route = root.getString("route");
        ReplayedCalls calls = replayedCalls(root);
        if (route != null && calls != null) {
            replayStart = calls.startNext(camelContext, route);
        }
        writeOutput(answer);
    }

    private void waitUntilStarted() throws InterruptedException {
        // wait for camel to be ready
        StopWatch watch = new StopWatch();
        while (!camelContext.isStarted() && watch.taken() < 5000) {
            Thread.sleep(100);
        }
    }

    /** The options of the send console from the send action, without the body and the headers. */
    private static Map<String, Object> sendOptions(JsonObject root) {
        final Map<String, Object> args = new LinkedHashMap<>();
        for (String key : List.of("endpoint", "bodyEncoding", "exchangePattern", "poll", "pollTimeout",
                "bodyMaxChars")) {
            String value = root.getString(key);
            if (value != null) {
                args.put(key, value);
            }
        }
        return args;
    }

    /** The headers of the send action, as the send console takes them. */
    private static Map<String, Object> sendHeaders(JsonObject root) {
        final Map<String, Object> args = new LinkedHashMap<>();
        Collection<JsonObject> headers = root.getCollection("headers");
        if (headers != null) {
            for (JsonObject jo : headers) {
                args.put(jo.getString("key"), jo.getString("value"));
            }
        }
        return args;
    }

    private void doActionStubTask(JsonObject root) throws Exception {
        String filter = root.getString("filter");
        String limit = root.getString("limit");
        String browse = root.getString("browse");

        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("stub");
        if (dc != null) {
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON,
                    Map.of("filter", filter, "limit", limit, "browse", browse));
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionStartupRecorder() throws Exception {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("startup-recorder");
        if (dc != null) {
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON);
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionRouteControllerTask(JsonObject root) throws Exception {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("route-controller");
        if (dc != null) {
            String stacktrace = root.getString("stacktrace");
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON, Map.of("stacktrace", stacktrace));
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionRouteDumpTask(JsonObject root) throws Exception {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("route-dump");
        if (dc != null) {
            String filter = root.getString("filter");
            String format = root.getString("format");
            String uriAsParameters = root.getString("uriAsParameters");
            Map<String, Object> params = new HashMap<>();
            if (filter != null) {
                params.put("filter", filter);
            }
            if (format != null) {
                params.put("format", format);
            }
            if (uriAsParameters != null) {
                params.put("uriAsParameters", uriAsParameters);
            }
            putLimit(root, params);
            JsonObject json
                    = (JsonObject) dc.call(DevConsole.MediaType.JSON, params);
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionTimelineTask(JsonObject root) throws Exception {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("timeline");
        if (dc != null) {
            Map<String, Object> params = new HashMap<>();
            for (String key : new String[] { "seconds", "routeId", "exchanges" }) {
                String value = root.getString(key);
                if (value != null) {
                    params.put(key, value);
                }
            }
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON, params);
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    /**
     * The report of camel-sanitizer (camel get sanitizer): asked for when needed, not in the status, as it can list up
     * to 1000 violations with their stacks. An empty answer when camel-sanitizer is not on the classpath. The option
     * report=false of the console is forwarded (the table of camel get sanitizer does not show the reports).
     */
    private void doActionSanitizerTask(JsonObject root) throws Exception {
        Map<String, Object> params = new HashMap<>();
        String report = root.getString("report");
        if (report != null) {
            params.put("report", report);
        }
        JsonObject json = callConsole("sanitizer", params);
        writeOutput(json != null ? json : new JsonObject());
    }

    private void doActionRouteStructureTask(JsonObject root) throws Exception {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("route-structure");
        if (dc != null) {
            String filter = root.getStringOrDefault("filter", "*");
            String brief = root.getStringOrDefault("brief", "false");
            String metric = root.getStringOrDefault("metric", "false");
            Map<String, Object> params = new HashMap<>();
            params.put("filter", filter);
            params.put("brief", brief);
            params.put("metric", metric);
            putLimit(root, params);
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON, params);
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionRouteTopologyTask(JsonObject root) throws Exception {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("route-topology");
        if (dc != null) {
            String metric = root.getStringOrDefault("metric", "false");
            String external = root.getStringOrDefault("external", "false");
            String routes = root.getStringOrDefault("routes", "false");
            String kamelets = root.getStringOrDefault("kamelets", "false");
            JsonObject json
                    = (JsonObject) dc.call(DevConsole.MediaType.JSON,
                            Map.of("metric", metric, "external", external, "routes", routes, "kamelets", kamelets));
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionProcessorDetailTask(JsonObject root) throws Exception {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("processor-detail");
        if (dc != null) {
            String routeId = root.getString("routeId");
            if (routeId == null || routeId.isBlank()) {
                routeId = root.getString("id");
            }
            JsonObject json
                    = (JsonObject) dc.call(DevConsole.MediaType.JSON,
                            Map.of("routeId", routeId != null ? routeId : "*"));
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionSourceTask(JsonObject root) throws Exception {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("source");
        if (dc != null) {
            Map<String, Object> params = new HashMap<>();
            String filter = root.getString("filter");
            if (filter != null) {
                params.put("filter", filter);
            }
            putLimit(root, params);
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON, params);
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    /**
     * The most routes the source, route-dump and route-structure consoles return, as the MCP tools and the AI tools of
     * the Camel CLI send it. Without it the consoles return all the routes.
     */
    private static void putLimit(JsonObject root, Map<String, Object> params) {
        String limit = root.getString("limit");
        if (limit != null) {
            params.put("limit", limit);
        }
    }

    private void doActionRestSpecTask(JsonObject root) throws Exception {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("rest-spec");
        if (dc != null) {
            String filter = root.getString("filter");
            Map<String, Object> options = filter != null ? Map.of("filter", filter) : Map.of();
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON, options);
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionTopProcessorsTask() throws IOException {
        DevConsole dc
                = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class).resolveById("top");
        if (dc != null) {
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON, Map.of(Exchange.HTTP_PATH, "/*"));
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionTypeConvertersTask() throws IOException {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("type-converters");
        if (dc != null) {
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON);
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionTransformersTask() throws IOException {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("transformers");
        if (dc != null) {
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON);
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionJvmTask() throws IOException {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("jvm");
        JsonObject json = dc != null ? (JsonObject) dc.call(DevConsole.MediaType.JSON) : new JsonObject();
        List<String> application = applicationClasspath(camelContext.getApplicationContextClassLoader());
        if (!application.isEmpty()) {
            json.put("applicationClasspath", application);
        }
        writeOutput(json);
    }

    /**
     * The JARs of the application class loader that the JVM classpath does not list: camel run adds the dependencies it
     * downloads (camel.jbang.dependencies, //DEPS, --dep and the components the routes use) to a class loader of its
     * own, so a CVE audit of the classpath (CAMEL-27340) must see them too. Empty for another class loader.
     */
    static List<String> applicationClasspath(ClassLoader cl) {
        List<String> answer = new ArrayList<>();
        if (cl instanceof URLClassLoader ucl) {
            for (URL url : ucl.getURLs()) {
                if ("file".equals(url.getProtocol())) {
                    try {
                        answer.add(new File(url.toURI()).getPath());
                    } catch (Exception e) {
                        answer.add(url.getPath());
                    }
                }
            }
        }
        return answer;
    }

    private void doActionThreadDumpTask() throws IOException {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("thread");
        if (dc != null) {
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON, Map.of("stackTrace", "true"));
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionHeapHistogramTask() throws IOException {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("heap-histogram");
        if (dc != null) {
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON);
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionSemanticTask(JsonObject root) throws IOException {
        writeOutput(semanticResult(root));
    }

    private JsonObject semanticResult(JsonObject root) {
        String action = root.getString("action");
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById(action);
        if ("semantic-audit".equals(action)
                && (root.containsKey("auditAction") || root.containsKey("namespace") || root.containsKey("correlationId"))) {
            return new JsonObject(Map.of("error", "audit_filter_removed"));
        }
        if ("semantic-monitoring".equals(action) && (root.containsKey("history") || root.containsKey("since"))) {
            return new JsonObject(Map.of("error", "monitoring_query_invalid"));
        }
        Map<String, Object> options = new HashMap<>();
        List<String> keys = "semantic-monitoring".equals(action) ? List.of("source")
                : "semantic-metadata".equals(action)
                        ? List.of("expert", "overview")
                : "semantic-audit".equals(action)
                        ? List.of("eventId", "eventIds", "caseEventId", "maxRecords", "includeInput", "cursor", "limit",
                                "since", "category", "expert", "routeId",
                                "executingRouteId", "exchangeId", "breadcrumbId", "until", "definition", "operation",
                                "resultType", "resultValue", "resultLabel", "scoreMin", "scoreMax")
                : List.of("evaluation", "body", "headers", "variables", "expert", "operation", "input", "parameters",
                        "timeout");
        for (String key : keys) {
            if (root.containsKey(key)) {
                options.put(key, root.get(key));
            }
        }
        return dc == null ? new JsonObject() : (JsonObject) dc.call(DevConsole.MediaType.JSON, options);
    }

    private void doActionSpringBootConfigurationTask(JsonObject root) throws IOException {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("spring-boot-configuration");
        if (dc != null) {
            Map<String, Object> params = new HashMap<>();
            String filter = root.getString("filter");
            if (filter != null) {
                params.put("filter", filter);
            }
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON, params);
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionHeapDumpTask(JsonObject root) throws IOException {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("heap-dump");
        if (dc != null) {
            Map<String, Object> params = new HashMap<>();
            String name = root.getString("name");
            if (name != null) {
                params.put("name", name);
            }
            String live = root.getString("live");
            if (live != null) {
                params.put("live", live);
            }
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON, params);
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionJfrMemoryLeakTask(JsonObject root) throws IOException {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("jfr-memory-leak");
        if (dc != null) {
            Map<String, Object> params = new HashMap<>();
            String command = root.getString("command");
            if (command != null) {
                params.put("command", command);
            }
            String duration = root.getString("duration");
            if (duration != null) {
                params.put("duration", duration);
            }
            String limit = root.getString("limit");
            if (limit != null) {
                params.put("limit", limit);
            }
            String stacktrace = root.getString("stacktrace");
            if (stacktrace != null) {
                params.put("stacktrace", stacktrace);
            }
            String minSize = root.getString("minSize");
            if (minSize != null) {
                params.put("minSize", minSize);
            }
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON, params);
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionJfrTask(JsonObject root) throws IOException {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("jfr");
        if (dc != null) {
            Map<String, Object> params = new HashMap<>();
            String command = root.getString("command");
            if (command != null) {
                params.put("command", command);
            }
            String event = root.getString("event");
            if (event != null) {
                params.put("event", event);
            }
            String disable = root.getString("disable");
            if (disable != null) {
                params.put("disable", disable);
            }
            String routeId = root.getString("routeId");
            if (routeId != null) {
                params.put("routeId", routeId);
            }
            String limit = root.getString("limit");
            if (limit != null) {
                params.put("limit", limit);
            }
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON, params);
            writeOutput(json);
        } else {
            // tell the caller why there is nothing to report, as an empty result is indistinguishable from an error
            JsonObject json = new JsonObject();
            json.put("error", "JFR runtime instrumentation is not available (camel-jfr is not on the classpath)");
            writeOutput(json);
        }
    }

    private void doActionKafkaTask() throws IOException {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("kafka");
        if (dc != null) {
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON, Map.of("committed", "true"));
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionTraceTask(JsonObject root) throws IOException {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("trace");
        if (dc != null) {
            Map<String, Object> params = new HashMap<>();
            String enabled = root.getString("enabled");
            if (enabled != null) {
                params.put("enabled", enabled);
            }
            String dump = root.getString("dump");
            if (dump != null) {
                params.put("dump", dump);
            }
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON, params);
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionBrowseTask(JsonObject root) throws IOException {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("browse");
        if (dc != null) {
            Map<String, Object> map = new HashMap<>();
            map.put("filter", root.getString("filter"));
            map.put("limit", root.getString("limit"));
            map.put("tail", root.getString("tail"));
            map.put("freshSize", root.getString("freshSize"));
            map.put("dump", root.getString("dump"));
            map.put("includeBody", root.getString("includeBody"));
            String bodyMaxChars = root.getString("bodyMaxChars");
            if (bodyMaxChars != null) {
                map.put("bodyMaxChars", bodyMaxChars);
            }
            JsonObject json
                    = (JsonObject) dc.call(DevConsole.MediaType.JSON, map);
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionSpanTask(JsonObject root) throws IOException {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("opentelemetry");
        if (dc != null) {
            Map<String, Object> params = new HashMap<>();
            params.put("dump", "true");
            String limit = root.getString("limit");
            if (limit != null) {
                params.put("limit", limit);
            }
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON, params);
            writeOutput(json);
        } else {
            JsonObject json = new JsonObject();
            json.put("enabled", false);
            writeOutput(json);
        }
    }

    private void doActionGenAiTask(JsonObject root) throws IOException {
        // the genai console of camel-ai-observability: the GenAI calls, recorded without a tracer
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("genai");
        if (dc != null) {
            Map<String, Object> params = new HashMap<>();
            for (String key : new String[] { "limit", "id", "content" }) {
                String value = root.getString(key);
                if (value != null) {
                    params.put(key, value);
                }
            }
            writeOutput((JsonObject) dc.call(DevConsole.MediaType.JSON, params));
        } else {
            JsonObject json = new JsonObject();
            json.put("enabled", false);
            writeOutput(json);
        }
    }

    private void doActionReceiveTask(JsonObject root) throws Exception {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("receive");
        if (dc != null) {

            // wait for camel to be ready
            StopWatch watch = new StopWatch();
            while (!camelContext.isStarted() && watch.taken() < 5000) {
                Thread.sleep(100);
            }

            JsonObject json;
            String endpoint = root.getString("endpoint");
            if (endpoint != null) {
                json = (JsonObject) dc.call(DevConsole.MediaType.JSON, Map.of("enabled", "true", "endpoint", endpoint));
            } else {
                json = (JsonObject) dc.call(DevConsole.MediaType.JSON, Map.of("enabled", "false"));
            }
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionBeanTask(JsonObject root) throws IOException {
        String filter = root.getStringOrDefault("filter", "");
        String properties = root.getStringOrDefault("properties", "true");
        String nulls = root.getStringOrDefault("nulls", "true");
        String internal = root.getStringOrDefault("internal", "false");

        Map<String, Object> options = Map.of("filter", filter, "properties", properties, "nulls", nulls, "internal", internal);

        JsonObject answer = new JsonObject();
        DevConsole dc1 = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("bean");
        DevConsole dc2 = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("bean-model");
        if (dc1 != null) {
            JsonObject json = (JsonObject) dc1.call(DevConsole.MediaType.JSON, options);
            answer.put("beans", json.getMap("beans"));
        }
        if (dc2 != null) {
            JsonObject json = (JsonObject) dc2.call(DevConsole.MediaType.JSON, options);
            answer.put("bean-models", json.getMap("beans"));
        }
        writeOutput(answer);
    }

    private void doActionResetStatsTask() throws Exception {
        ManagedCamelContext mcc = camelContext.getCamelContextExtension().getContextPlugin(ManagedCamelContext.class);
        if (mcc != null) {
            mcc.getManagedCamelContext().reset(true);
        }
        RuntimeEndpointRegistry reg = camelContext.getRuntimeEndpointRegistry();
        if (reg != null) {
            reg.reset();
        }
        BacklogTracer tracer = camelContext.getCamelContextExtension().getContextPlugin(BacklogTracer.class);
        if (tracer != null) {
            tracer.clear();
        }
        if (camelContext.getErrorRegistry() != null) {
            camelContext.getErrorRegistry().clear();
        }
    }

    private void doActionDebugTask(JsonObject root) throws Exception {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("debug");
        if (dc != null) {
            String cmd = root.getStringOrDefault("command", "");
            String bp = root.getStringOrDefault("breakpoint", "");
            String history = root.getStringOrDefault("history", "false");
            String position = root.getStringOrDefault("position", "");
            // the commands that change the suspended message (CAMEL-22358)
            String name = root.getStringOrDefault("name", "");
            String value = root.getStringOrDefault("value", "");
            String type = root.getStringOrDefault("type", "");
            JsonObject json;
            try {
                json = (JsonObject) dc.call(DevConsole.MediaType.JSON,
                        Map.of("command", cmd, "breakpoint", bp, "history", history, "position", position,
                                "name", name, "value", value, "type", type));
            } catch (IllegalArgumentException e) {
                // such as a value that cannot be converted to the type of the header
                reportError(e.getMessage());
                return;
            }
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionEvalTask(JsonObject root) throws Exception {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("eval-language");
        if (dc != null) {
            String lan = root.getStringOrDefault("language", "simple");
            boolean predicate = root.getBooleanOrDefault("predicate", false);
            String template = root.getStringOrDefault("template", "");
            String body = root.getStringOrDefault("body", "");
            // a value as it is in the JSON: text, or a number, a list or an object (the rows of a header for groovy)
            Map<String, Object> headerMap = new LinkedHashMap<>();
            Collection<JsonObject> headers = root.getCollection("headers");
            if (headers != null) {
                for (JsonObject jo : headers) {
                    headerMap.put(jo.getString("key"), jo.get("value"));
                }
            }
            Map<String, Object> variableMap = new LinkedHashMap<>();
            Collection<JsonObject> variables = root.getCollection("variables");
            if (variables != null) {
                for (JsonObject jo : variables) {
                    variableMap.put(jo.getString("key"), jo.get("value"));
                }
            }
            Map<String, Object> params = new HashMap<>();
            params.put("language", lan);
            params.put("predicate", predicate);
            params.put("template", template);
            params.put("body", body);
            params.put("headers", headerMap);
            params.put("variables", variableMap);
            String resultType = root.getString("resultType");
            if (resultType != null && !resultType.isBlank()) {
                params.put("resultType", resultType);
            }
            // the options of the language as a route sets them, such as the namespace of an xpath (CAMEL-28604)
            JsonObject options = root.getMap("options");
            if (options != null && !options.isEmpty()) {
                params.put("options", options);
            }
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON, params);
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionSqlQueryTask(JsonObject root) throws Exception {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("sql-query");
        if (dc != null) {
            String sql = root.getStringOrDefault("sql", "");
            if (sql.startsWith("file:")) {
                File f = new File(sql.substring(5));
                if (f.exists() && f.isFile()) {
                    sql = Files.readString(f.toPath()).trim();
                }
            }
            String datasource = root.getString("datasource");
            int maxRows = root.getIntegerOrDefault("maxRows", 100);
            int queryTimeout = root.getIntegerOrDefault("queryTimeout", 30);
            Map<String, Object> args = new HashMap<>();
            args.put("sql", sql);
            if (datasource != null) {
                args.put("datasource", datasource);
            }
            args.put("maxRows", String.valueOf(maxRows));
            args.put("queryTimeout", String.valueOf(queryTimeout));
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON, args);
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionSqlUpdateRowTask(JsonObject root) throws Exception {
        DevConsole dc = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class)
                .resolveById("sql-query");
        if (dc != null) {
            Map<String, Object> args = new HashMap<>();
            args.put("actionType", "update-row");
            args.put("table", root.getString("table"));
            String datasource = root.getString("datasource");
            if (datasource != null) {
                args.put("datasource", datasource);
            }
            args.put("primaryKeyValues", root.getString("primaryKeyValues"));
            args.put("columnValues", root.getString("columnValues"));
            JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON, args);
            writeOutput(json);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionLoadTask(JsonObject root) throws Exception {
        List<String> files = root.getCollection("source");
        boolean restart = root.getBooleanOrDefault("restart", false);
        if (files != null) {
            LoadOnDemandReloadStrategy cr = camelContext.hasService(LoadOnDemandReloadStrategy.class);
            if (cr == null) {
                cr = new LoadOnDemandReloadStrategy();
                cr.setCamelContext(camelContext);
                camelContext.addService(cr);
            }
            cr.load("Camel CLI", files, restart);
            JsonObject jo = new JsonObject();
            Exception error = cr.getLastError();
            if (error != null) {
                jo.put("status", "failed");
                jo.put("exception",
                        MessageHelper.dumpExceptionAsJSonObject(error).getMap("exception"));
            } else {
                jo.put("status", "success");
            }
            writeOutput(jo);
        } else {
            writeOutput(new JsonObject());
        }
    }

    private void doActionReloadTask(JsonObject root) throws IOException {
        if (root.getBooleanOrDefault("changed", false)) {
            doActionReloadChangedTask();
            return;
        }
        ContextReloadStrategy cr = camelContext.hasService(ContextReloadStrategy.class);
        if (cr != null) {
            cr.onReload("Camel CLI");
        } else {
            ResourceReloadStrategy rr = camelContext.hasService(ResourceReloadStrategy.class);
            if (rr != null) {
                rr.onReload("Camel CLI");
            }
        }
    }

    /**
     * Reloads the files changed since the last scan of dev mode now, and answers with them and the error when the
     * reload failed (camel cmd reload --wait, CAMEL-26939). A context reload rebuilds the routes from what was loaded,
     * so it does not load an edit.
     */
    private void doActionReloadChangedTask() throws IOException {
        FileWatcherResourceReloadStrategy watcher = fileWatcher();
        if (watcher == null) {
            reportError("The integration does not watch its files, as it does not run in dev mode: restart it to load"
                        + " what changed");
            return;
        }
        int failed = watcher.getFailedCounter();
        List<String> files = watcher.reloadChanged();
        JsonObject result = new JsonObject();
        result.put("files", new JsonArray(files));
        writeOutput(result);
        if (watcher.getFailedCounter() > failed) {
            Exception cause = watcher.getLastError();
            reportError(cause != null && cause.getMessage() != null ? cause.getMessage() : "Reloading failed");
        }
    }

    /**
     * The strategy that watches the files: the one that scans them, rather than the one that camel run --source-dir
     * also has, which only reloads on demand.
     */
    private FileWatcherResourceReloadStrategy fileWatcher() {
        FileWatcherResourceReloadStrategy answer = null;
        for (ResourceReloadStrategy rr : camelContext.hasServices(ResourceReloadStrategy.class)) {
            if (rr instanceof FileWatcherResourceReloadStrategy watcher && (answer == null || watcher.isRunning())) {
                answer = watcher;
            }
        }
        return answer;
    }

    private void doActionLoggerTask(JsonObject root) {
        try {
            String command = root.getString("command");
            if ("set-logging-level".equals(command)) {
                String logger = root.getString("logger-name");
                String level = root.getString("logging-level");
                LoggerHelper.changeLoggingLevel(logger, level);
            }
        } catch (Exception e) {
            LOG.warn("Error changing logging level due to {}. This exception is ignored.", e.getMessage(), e);
        }
    }

    private void doActionRouteTask(JsonObject root) {
        // id is a pattern
        String[] patterns = root.getString("id").split(",");
        boolean all = patterns.length == 1 && "*".equals(patterns[0]);
        boolean group = root.getBooleanOrDefault("group", false);
        List<String> ids;
        if (all) {
            ids = List.of("*");
        } else {
            // find matching IDs
            ids = camelContext.getRoutes()
                    .stream().map(r -> group ? r.getGroup() : r.getRouteId())
                    .filter(Objects::nonNull)
                    .filter(name -> {
                        for (String p : patterns) {
                            if (PatternHelper.matchPattern(name, p)) {
                                return true;
                            }
                        }
                        return false;
                    })
                    .distinct()
                    .toList();
        }
        for (String id : ids) {
            String command = root.getString("command");
            try {
                if ("start".equals(command)) {
                    if ("*".equals(id)) {
                        camelContext.getRouteController().startAllRoutes();
                    } else if (group) {
                        camelContext.getRouteController().startRouteGroup(id);
                    } else {
                        camelContext.getRouteController().startRoute(id);
                    }
                } else if ("stop".equals(command)) {
                    if ("*".equals(id)) {
                        camelContext.getRouteController().stopAllRoutes();
                    } else if (group) {
                        camelContext.getRouteController().stopRouteGroup(id);
                    } else {
                        camelContext.getRouteController().stopRoute(id);
                    }
                } else if ("suspend".equals(command)) {
                    if ("*".equals(id)) {
                        for (Route r : camelContext.getRoutes()) {
                            camelContext.getRouteController().suspendRoute(r.getRouteId());
                        }
                    } else if (group) {
                        // we do not have suspend for a group
                        camelContext.getRouteController().stopRouteGroup(id);
                    } else {
                        camelContext.getRouteController().suspendRoute(id);
                    }
                } else if ("resume".equals(command)) {
                    if ("*".equals(id)) {
                        for (Route r : camelContext.getRoutes()) {
                            camelContext.getRouteController().resumeRoute(r.getRouteId());
                        }
                    } else if (group) {
                        // we do not have resume for a group
                        camelContext.getRouteController().startRouteGroup(id);
                    } else {
                        camelContext.getRouteController().resumeRoute(id);
                    }
                }
            } catch (Exception e) {
                LOG.warn("Error {} route: {} due to: {}. This exception is ignored.", command, id, e.getMessage(), e);
                reportError("Error " + command + " route: " + id + " due to: " + e.getMessage());
            }
        }
        if (ids.isEmpty()) {
            reportNotFound("No route matching: " + root.getString("id"));
        }
    }

    private void doActionProcessorTask(JsonObject root) {
        String command = root.getString("command");

        // id is a pattern
        String[] patterns = root.getString("id").split(",");
        boolean all = patterns.length == 1 && "*".equals(patterns[0]);

        List<ManagedProcessorMBean> mps = new ArrayList<>();
        ManagedCamelContext mcc = getCamelContext().getCamelContextExtension().getContextPlugin(ManagedCamelContext.class);
        for (Route r : getCamelContext().getRoutes()) {
            ManagedRouteMBean mrb = mcc.getManagedRoute(r.getRouteId());
            try {
                for (String id : mrb.processorIds()) {
                    mps.add(mcc.getManagedProcessor(id));
                }
            } catch (Exception e) {
                // ignore
            }
        }

        // find matching IDs
        if (!all) {
            mps = mps.stream()
                    .filter(mp -> {
                        for (String p : patterns) {
                            if (PatternHelper.matchPattern(mp.getProcessorId(), p)
                                    || PatternHelper.matchPattern(mp.getRouteId(), p)) {
                                return true;
                            }
                        }
                        return false;
                    })
                    .toList();
        }

        for (ManagedProcessorMBean mp : mps) {
            try {
                if ("start".equals(command)) {
                    mp.start();
                } else if ("stop".equals(command)) {
                    mp.stop();
                } else if ("disable".equals(command)) {
                    mp.disable();
                } else if ("enable".equals(command)) {
                    mp.enable();
                }
            } catch (Exception e) {
                LOG.warn("Error {} processor: {} due to: {}. This exception is ignored.", command, mp.getProcessorId(),
                        e.getMessage(), e);
                reportError("Error " + command + " processor: " + mp.getProcessorId() + " due to: " + e.getMessage());
            }
        }
        if (mps.isEmpty()) {
            reportNotFound("No processor matching: " + root.getString("id"));
        }
    }

    @Override
    public JsonObject status() throws Exception {
        JsonObject root = new JsonObject();
        root.put("runtime", runtime());

        DevConsoleRegistry dcr = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class);
        if (dcr != null) {
            // collect details via console
            DevConsole dc = dcr.resolveById("context");
            DevConsole dc2 = dcr.resolveById("route");
            if (dc != null && dc2 != null) {
                JsonObject json = (JsonObject) dc.call(DevConsole.MediaType.JSON);
                JsonObject json2 = (JsonObject) dc2.call(DevConsole.MediaType.JSON, Map.of("processors", "true"));
                if (json != null && json2 != null) {
                    root.put("context", json);
                    root.put("routes", json2.get("routes"));
                }
            }
            DevConsole dc2b = dcr.resolveById("route-group");
            if (dc2b != null) {
                JsonObject json = (JsonObject) dc2b.call(DevConsole.MediaType.JSON);
                if (json != null) {
                    root.put("routeGroups", json.get("routeGroups"));
                }
            }
            DevConsole dc3 = dcr.resolveById("endpoint");
            if (dc3 != null) {
                JsonObject json = (JsonObject) dc3.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("endpoints", json);
                }
            }
            DevConsole dc4 = dcr.resolveById("health");
            if (dc4 != null) {
                // include full details in health checks
                JsonObject json = (JsonObject) dc4.call(DevConsole.MediaType.JSON, Map.of("exposureLevel", "full"));
                if (json != null && !json.isEmpty()) {
                    root.put("healthChecks", json);
                }
            }
            DevConsole dc5 = dcr.resolveById("event");
            if (dc5 != null) {
                JsonObject json = (JsonObject) dc5.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("events", json);
                }
            }
            DevConsole dc6 = dcr.resolveById("log");
            if (dc6 != null) {
                JsonObject json = (JsonObject) dc6.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("logger", json);
                }
            }
            DevConsole dc7 = dcr.resolveById("inflight");
            if (dc7 != null) {
                JsonObject json = (JsonObject) dc7.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("inflight", json);
                }
            }
            DevConsole dc8 = dcr.resolveById("blocked");
            if (dc8 != null) {
                JsonObject json = (JsonObject) dc8.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("blocked", json);
                }
            }
            DevConsole dc9 = dcr.resolveById("micrometer");
            if (dc9 != null) {
                JsonObject json = (JsonObject) dc9.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("micrometer", json);
                }
            }
            DevConsole dc10 = dcr.resolveById("resilience4j");
            if (dc10 != null) {
                JsonObject json = (JsonObject) dc10.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("resilience4j", json);
                }
            }
            DevConsole dc11 = dcr.resolveById("fault-tolerance");
            if (dc11 != null) {
                JsonObject json = (JsonObject) dc11.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("fault-tolerance", json);
                }
            }
            DevConsole dc12 = dcr.resolveById("circuit-breaker");
            if (dc12 != null) {
                JsonObject json = (JsonObject) dc12.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("circuit-breaker", json);
                }
            }
            // camel-chaos (development only): its rules and report, or why chaos is off
            DevConsole dcChaos = dcr.resolveById("chaos");
            if (dcChaos != null) {
                JsonObject json = (JsonObject) dcChaos.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("chaos", json);
                }
            }
            DevConsole dc13 = dcr.resolveById("trace");
            if (dc13 != null) {
                JsonObject json = (JsonObject) dc13.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("trace", json);
                }
            }
            DevConsole dc14 = dcr.resolveById("consumer");
            if (dc14 != null) {
                JsonObject json = (JsonObject) dc14.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("consumers", json);
                }
            }
            DevConsole dc14b = dcr.resolveById("producer");
            if (dc14b != null) {
                JsonObject json = (JsonObject) dc14b.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("producers", json);
                }
            }
            DevConsole dc14c = dcr.resolveById("route-controller");
            if (dc14c != null) {
                JsonObject json
                        = (JsonObject) dc14c.call(DevConsole.MediaType.JSON, Map.of("stacktrace", "false"));
                if (json != null && !json.isEmpty()) {
                    root.put("routeController", json);
                }
            }
            DevConsole dc15 = dcr.resolveById("variables");
            if (dc15 != null) {
                JsonObject json = (JsonObject) dc15.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("variables", json);
                }
            }
            DevConsole dc16 = dcr.resolveById("transformers");
            if (dc16 != null) {
                JsonObject json = (JsonObject) dc16.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("transformers", json);
                }
            }
            DevConsole dc17 = dcr.resolveById("service");
            if (dc17 != null) {
                JsonObject json = (JsonObject) dc17.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("services", json);
                }
            }
            DevConsole dc18 = dcr.resolveById("platform-http");
            if (dc18 != null) {
                JsonObject json = (JsonObject) dc18.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("platform-http", json);
                }
            }
            DevConsole dc19 = dcr.resolveById("rest");
            if (dc19 != null) {
                JsonObject json = (JsonObject) dc19.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("rests", json);
                }
            }
            DevConsole dc20 = dcr.resolveById("kafka");
            if (dc20 != null) {
                JsonObject json = (JsonObject) dc20.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("kafka", json);
                }
            }
            DevConsole dc21 = dcr.resolveById("properties");
            if (dc21 != null) {
                JsonObject json = (JsonObject) dc21.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("properties", json);
                }
            }
            DevConsole dc22 = dcr.resolveById("main-configuration");
            if (dc22 != null) {
                JsonObject json = (JsonObject) dc22.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("main-configuration", json);
                }
            }
            DevConsole dc23 = dcr.resolveById("receive");
            if (dc23 != null) {
                JsonObject json = (JsonObject) dc23.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("receive", json);
                }
            }
            DevConsole dc24 = dcr.resolveById("internal-tasks");
            if (dc24 != null) {
                JsonObject json = (JsonObject) dc24.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("internal-tasks", json);
                }
            }
            DevConsole dc25 = dcr.resolveById("groovy");
            if (dc25 != null) {
                JsonObject json = (JsonObject) dc25.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("groovy", json);
                }
            }
            DevConsole dc26 = dcr.resolveById("errors");
            if (dc26 != null) {
                JsonObject json = (JsonObject) dc26.call(DevConsole.MediaType.JSON,
                        Map.of("stackTrace", "true"));
                if (json != null && !json.isEmpty()) {
                    // only include metadata in status file (full error data is in the error file)
                    JsonObject summary = new JsonObject();
                    summary.put("enabled", json.get("enabled"));
                    summary.put("size", json.get("size"));
                    summary.put("maximumEntries", json.get("maximumEntries"));
                    summary.put("timeToLive", json.get("timeToLive"));
                    // size is the entries kept (a few of each kind); total is the errors that happened
                    ErrorCounts.summarize(json, summary);
                    root.put("errors", summary);
                }
            }
            DevConsole dc27 = dcr.resolveById("datasource");
            if (dc27 != null) {
                JsonObject json = (JsonObject) dc27.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("dataSources", json);
                }
            }
            DevConsole dc28 = dcr.resolveById("sql-trace");
            if (dc28 != null) {
                JsonObject json = (JsonObject) dc28.call(DevConsole.MediaType.JSON);
                if (json != null && !json.isEmpty()) {
                    root.put("sqlTrace", json);
                }
            }
            // Discover the optional console immediately, then retry misses without scanning on every status poll.
            // Keep retrying so consoles registered after startup are still advertised.
            List<String> semanticConsoles = List.of("semantic-metadata", "semantic-audit", "semantic-monitoring");
            if (semanticConsoles.stream().anyMatch(id -> dcr.getConsole(id).isEmpty())) {
                long previous = semanticConsoleLookup.get();
                long now = System.nanoTime();
                if (now - previous >= SEMANTIC_CONSOLE_RETRY_NANOS
                        && semanticConsoleLookup.compareAndSet(previous, now)) {
                    for (String id : semanticConsoles) {
                        if (dcr.getConsole(id).isEmpty()) {
                            dcr.resolveById(id);
                        }
                    }
                }
            }
            JsonArray consoleIds = new JsonArray();
            consoleIds.addAll(dcr.getConsoleIDs());
            root.put("devConsoles", consoleIds);
        }
        boolean hasBrowseable = false;
        for (Endpoint ep : getCamelContext().getEndpoints()) {
            if (ep instanceof BrowsableEndpoint) {
                hasBrowseable = true;
                break;
            }
        }
        root.put("hasBrowseableEndpoints", hasBrowseable);
        // various details
        JsonObject mem = collectMemory();
        if (mem != null) {
            root.put("memory", mem);
        }
        JsonObject cl = collectClassLoading();
        if (cl != null) {
            root.put("classLoading", cl);
        }
        JsonObject threads = collectThreads();
        if (threads != null) {
            root.put("threads", threads);
        }
        JsonObject gc = collectGC();
        if (gc != null) {
            root.put("gc", gc);
        }
        JsonObject vaults = collectVaults();
        if (!vaults.isEmpty()) {
            root.put("vaults", vaults);
        }
        return root;
    }

    @Override
    public JsonObject runtime() throws Exception {
        JsonObject rc = new JsonObject();
        String dir = new File(".").getAbsolutePath();
        dir = FileUtil.onlyPath(dir);
        rc.put("pid", ProcessHandle.current().pid());
        rc.put("directory", dir);
        ProcessHandle.current().info().user().ifPresent(u -> rc.put("user", u));
        rc.put("platform", platform);
        if (platformVersion != null) {
            rc.put("platformVersion", platformVersion);
        }
        if (mainClass != null) {
            rc.put("mainClass", mainClass);
        }
        RuntimeMXBean mb = ManagementFactory.getRuntimeMXBean();
        if (mb != null) {
            rc.put("javaVersion", mb.getVmVersion());
            rc.put("javaVendor", mb.getVmVendor());
            rc.put("javaVmName", mb.getVmName());
        }
        String readmeFiles = camelContext.getPropertiesComponent()
                .resolveProperty("camel.jbang.readmeFiles").orElse(null);
        if (readmeFiles != null) {
            rc.put("readmeFiles", readmeFiles);
        }
        return rc;
    }

    @Override
    public JsonObject trace() throws Exception {
        return callConsole("trace", Map.of("dump", "true"));
    }

    @Override
    public JsonObject debug() throws Exception {
        return callConsole("debug", Map.of());
    }

    @Override
    public JsonObject messageHistory() throws Exception {
        return callConsole("message-history", Map.of());
    }

    @Override
    public JsonObject errors() throws Exception {
        return callConsole("errors", Map.of("stackTrace", "true"));
    }

    @Override
    public JsonObject receive() throws Exception {
        return callConsole("receive", Map.of("dump", "true"));
    }

    @Override
    public JsonObject timeline() throws Exception {
        // the last seconds only: a tool keeps the history, and asks for all of it with the timeline action
        return callConsole("timeline", Map.of("seconds", "10"));
    }

    private JsonObject callConsole(String id, Map<String, Object> options) {
        DevConsoleRegistry dcr = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class);
        DevConsole dc = dcr != null ? dcr.resolveById(id) : null;
        if (dc == null) {
            return null;
        }
        return options.isEmpty()
                ? (JsonObject) dc.call(DevConsole.MediaType.JSON) : (JsonObject) dc.call(DevConsole.MediaType.JSON, options);
    }

    private JsonObject collectMemory() {
        MemoryMXBean mb = ManagementFactory.getMemoryMXBean();
        if (mb != null) {
            JsonObject root = new JsonObject();
            root.put("heapMemoryUsed", mb.getHeapMemoryUsage().getUsed());
            root.put("heapMemoryCommitted", mb.getHeapMemoryUsage().getCommitted());
            root.put("heapMemoryMax", mb.getHeapMemoryUsage().getMax());
            root.put("nonHeapMemoryUsed", mb.getNonHeapMemoryUsage().getUsed());
            root.put("nonHeapMemoryCommitted", mb.getNonHeapMemoryUsage().getCommitted());
            collectMemoryPools(root);
            return root;
        }
        return null;
    }

    private void collectMemoryPools(JsonObject root) {
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            String name = pool.getName().toLowerCase(Locale.ROOT);
            if (pool.getType() == MemoryType.HEAP && (name.contains("old") || name.contains("tenured"))) {
                root.put("oldGenUsed", pool.getUsage().getUsed());
                root.put("oldGenCommitted", pool.getUsage().getCommitted());
                root.put("oldGenMax", pool.getUsage().getMax());
            } else if (name.contains("metaspace")) {
                root.put("metaspaceUsed", pool.getUsage().getUsed());
                root.put("metaspaceCommitted", pool.getUsage().getCommitted());
                root.put("metaspaceMax", pool.getUsage().getMax());
            }
        }
    }

    private JsonObject collectClassLoading() {
        ClassLoadingMXBean cb = ManagementFactory.getClassLoadingMXBean();
        if (cb != null) {
            JsonObject root = new JsonObject();
            root.put("loadedClassCount", cb.getLoadedClassCount());
            root.put("unloadedClassCount", cb.getUnloadedClassCount());
            root.put("totalLoadedClassCount", cb.getTotalLoadedClassCount());
            return root;
        }
        return null;
    }

    private JsonObject collectThreads() {
        ThreadMXBean tb = ManagementFactory.getThreadMXBean();
        if (tb != null) {
            JsonObject root = new JsonObject();
            root.put("threadCount", tb.getThreadCount());
            root.put("peakThreadCount", tb.getPeakThreadCount());
            return root;
        }
        return null;
    }

    private JsonObject collectGC() {
        List<GarbageCollectorMXBean> gcs = ManagementFactory.getGarbageCollectorMXBeans();
        if (gcs != null && !gcs.isEmpty()) {
            JsonObject root = new JsonObject();
            long count = 0;
            long time = 0;
            for (GarbageCollectorMXBean gc : gcs) {
                count += gc.getCollectionCount();
                time += gc.getCollectionTime();
            }
            root.put("collectionCount", count);
            root.put("collectionTime", time);
            return root;
        }
        return null;
    }

    private void doActionVaultRefreshTask() {
        PeriodTaskScheduler scheduler = PluginHelper.getPeriodTaskScheduler(camelContext);
        if (scheduler == null) {
            return;
        }
        for (Runnable task : scheduler.getTasks()) {
            PeriodicTask pt = task.getClass().getAnnotation(PeriodicTask.class);
            if (pt != null && pt.value().endsWith("-refresh")) {
                task.run();
            }
        }
    }

    private JsonObject collectVaults() {
        JsonObject root = new JsonObject();
        // aws-secrets is optional
        Optional<DevConsole> dcAws = PluginHelper.getDevConsoleResolver(camelContext).lookupDevConsole("aws-secrets");
        if (dcAws.isPresent()) {
            JsonObject json = (JsonObject) dcAws.get().call(DevConsole.MediaType.JSON);
            if (json != null) {
                root.put("aws-secrets", json);
            }
        }
        // gcp-secrets is optional
        Optional<DevConsole> dcGcp = PluginHelper.getDevConsoleResolver(camelContext).lookupDevConsole("gcp-secrets");
        if (dcGcp.isPresent()) {
            JsonObject json = (JsonObject) dcGcp.get().call(DevConsole.MediaType.JSON);
            if (json != null) {
                root.put("gcp-secrets", json);
            }
        }
        // azure-secrets is optional
        Optional<DevConsole> dcAzure = PluginHelper.getDevConsoleResolver(camelContext).lookupDevConsole("azure-secrets");
        if (dcAzure.isPresent()) {
            JsonObject json = (JsonObject) dcAzure.get().call(DevConsole.MediaType.JSON);
            if (json != null) {
                root.put("azure-secrets", json);
            }
        }
        // kubernetes-secrets is optional
        Optional<DevConsole> dcKubernetes
                = PluginHelper.getDevConsoleResolver(camelContext).lookupDevConsole("kubernetes-secrets");
        if (dcKubernetes.isPresent()) {
            JsonObject json = (JsonObject) dcKubernetes.get().call(DevConsole.MediaType.JSON);
            if (json != null) {
                root.put("kubernetes-secrets", json);
            }
        }

        // hashicorp-secrets is optional
        Optional<DevConsole> dcHashicorp
                = PluginHelper.getDevConsoleResolver(camelContext).lookupDevConsole("hashicorp-secrets");
        if (dcHashicorp.isPresent()) {
            JsonObject json = (JsonObject) dcHashicorp.get().call(DevConsole.MediaType.JSON);
            if (json != null) {
                root.put("hashicorp-secrets", json);
            }
        }

        // kubernetes-configmaps is optional
        Optional<DevConsole> cmcKubernetes
                = PluginHelper.getDevConsoleResolver(camelContext).lookupDevConsole("kubernetes-configmaps");
        if (cmcKubernetes.isPresent()) {
            JsonObject json = (JsonObject) cmcKubernetes.get().call(DevConsole.MediaType.JSON);
            if (json != null) {
                root.put("kubernetes-configmaps", json);
            }
        }
        return root;
    }

    @Override
    protected void doStop() throws Exception {
        ServiceHelper.stopService(transport);
        if (stubAnswers != null) {
            camelContext.getCamelContextExtension().removeSendHook(stubAnswers);
            stubAnswers = null;
        }
        // Stop the transport before taking this monitor: file dispatch may hold it while the transport stops.
        synchronized (this) {
            if (auditExecutor != null) {
                camelContext.getExecutorServiceManager().shutdownNow(auditExecutor);
                auditExecutor = null;
            }
            if (semanticExecutor != null) {
                camelContext.getExecutorServiceManager().shutdownNow(semanticExecutor);
                semanticExecutor = null;
            }
            if (sendExecutor != null) {
                camelContext.getExecutorServiceManager().shutdownNow(sendExecutor);
                sendExecutor = null;
            }
            if (singleSendExecutor != null) {
                camelContext.getExecutorServiceManager().shutdownNow(singleSendExecutor);
                singleSendExecutor = null;
            }
        }
        ServiceHelper.stopService(producer, consumer);
    }

    /**
     * The data of the action as unmarshal: json gives it to a route: a LinkedHashMap, an ArrayList, and whole numbers
     * as Integer or Long, the others as Double. The action file is read with Jsoner, whose JsonObject and JsonArray a
     * data format names otherwise: jacksonXml wrote the root element as <JsonArray> where the route writes <ArrayList>
     * (CAMEL-28618).
     */
    static Object asUnmarshalled(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> answer = new LinkedHashMap<>();
            map.forEach((k, v) -> answer.put(String.valueOf(k), asUnmarshalled(v)));
            return answer;
        }
        if (value instanceof Collection<?> list) {
            List<Object> answer = new ArrayList<>(list.size());
            list.forEach(v -> answer.add(asUnmarshalled(v)));
            return answer;
        }
        if (value instanceof BigDecimal n) {
            if (n.scale() > 0) {
                return n.doubleValue();
            }
            try {
                return n.intValueExact();
            } catch (ArithmeticException e) {
                return n.toBigInteger().bitLength() < 64 ? n.longValue() : n.toBigInteger();
            }
        }
        return value;
    }
}
