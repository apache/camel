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
package org.apache.camel.impl.engine;

import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncProcessor;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Channel;
import org.apache.camel.Exchange;
import org.apache.camel.ExtendedCamelContext;
import org.apache.camel.NamedNode;
import org.apache.camel.NamedRoute;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.impl.debugger.BacklogTracer;
import org.apache.camel.impl.debugger.DefaultBacklogDebugger;
import org.apache.camel.spi.BacklogDebugger;
import org.apache.camel.spi.Debugger;
import org.apache.camel.spi.ErrorHandlerRedeliveryCustomizer;
import org.apache.camel.spi.InterceptStrategy;
import org.apache.camel.spi.InterceptableProcessor;
import org.apache.camel.spi.ManagementInterceptStrategy;
import org.apache.camel.spi.MessageHistoryFactory;
import org.apache.camel.spi.StepListener;
import org.apache.camel.spi.Tracer;
import org.apache.camel.spi.WrapAwareProcessor;
import org.apache.camel.support.OrderedComparator;
import org.apache.camel.support.PatternHelper;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.StepHelper;
import org.apache.camel.support.processor.DelegateAsyncProcessor;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.StringHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * DefaultChannel is the default {@link Channel}.
 * <p>
 * The current implementation is just a composite containing the interceptors and error handler that beforehand was
 * added to the route graph directly. <br>
 * With this {@link Channel} we can in the future implement better strategies for routing the {@link Exchange} in the
 * route graph, as we have a {@link Channel} between each and every node in the graph.
 */
public class DefaultChannel extends CamelInternalProcessor implements Channel {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultChannel.class);

    // the EIPs that are called when stream caching has failed, also without an error handler: they handle the failure
    // (or their blocks do), an onCompletion registers itself to run when the exchange is done, and a multicast fails
    // the exchange without calling its branches
    private static final Set<String> CALLED_WHEN_FAILED
            = Set.of("doTry", "doCatch", "doFinally", "circuitBreaker", "multicast", "onCompletion");

    private Processor errorHandler;
    // the next processor (non wrapped)
    private Processor nextProcessor;
    // the real output to invoke that has been wrapped
    private Processor output;
    private ManagementInterceptStrategy.InstrumentationProcessor<?> instrumentationProcessor;
    private Route route;
    private boolean calledWhenFailed;

    public DefaultChannel(CamelContext camelContext) {
        super(camelContext);
    }

    @Override
    public Processor getOutput() {
        // the errorHandler is already decorated with interceptors
        // so it contain the entire chain of processors, so we can safely use it directly as output
        // if no error handler provided we use the output
        // the error handlers, interceptors, etc. woven in at design time
        return errorHandler != null ? errorHandler : output;
    }

    @Override
    public boolean hasNext() {
        return nextProcessor != null;
    }

    @Override
    public List<Processor> next() {
        if (!hasNext()) {
            return null;
        }
        List<Processor> answer = new ArrayList<>(1);
        answer.add(nextProcessor);
        return answer;
    }

    public void setOutput(Processor output) {
        this.output = output;
    }

    @Override
    public Processor getNextProcessor() {
        return nextProcessor;
    }

    @Override
    public void setErrorHandler(Processor errorHandler) {
        this.errorHandler = errorHandler;
    }

    @Override
    public Processor getErrorHandler() {
        return errorHandler;
    }

    @Override
    public Route getRoute() {
        return route;
    }

    @Override
    protected void doStart() throws Exception {
        // do not call super as we want to be in control here of the lifecycle

        // the output has now been created, so assign the output as the processor
        setProcessor(getOutput());
        // a step with no error handler (such as in a doTry or an onException) is called directly, so this channel
        // catches what its processor throws instead of calling the callback
        catchProcessorThrows = errorHandler == null;
        // and there is no error handler either that stops before the step when stream caching has failed
        skipWhenStreamCachingFailed = errorHandler == null && !calledWhenFailed;
        ServiceHelper.startService(errorHandler, output);
    }

    @Override
    protected void doStop() throws Exception {
        // do not call super as we want to be in control here of the lifecycle

        // only stop services if not context scoped (as context scoped is reused by others)
        ServiceHelper.stopService(output, errorHandler);
    }

    @Override
    protected void doShutdown() throws Exception {
        // do not call super as we want to be in control here of the lifecycle

        ServiceHelper.stopAndShutdownServices(output, errorHandler);
    }

    @Override
    public void initChannel(
            Route route,
            NamedNode definition,
            NamedNode childDefinition,
            List<InterceptStrategy> interceptors,
            Processor nextProcessor,
            NamedRoute routeDefinition,
            boolean first)
            throws Exception {
        this.route = route;
        this.nextProcessor = nextProcessor;

        // init CamelContextAware as early as possible on nextProcessor
        CamelContextAware.trySetCamelContext(nextProcessor, camelContext);

        // the definition to wrap should be the fine grained,
        // so if a child is set then use it, if not then its the original output used
        NamedNode targetOutputDef = childDefinition != null ? childDefinition : definition;
        LOG.trace("Initialize channel for target: {}", targetOutputDef);
        calledWhenFailed = CALLED_WHEN_FAILED.contains(targetOutputDef.getShortName());

        // setup instrumentation processor for management (jmx)
        // this is later used in postInitChannel as we need to setup the error handler later as well
        ManagementInterceptStrategy managed = route.getManagementInterceptStrategy();
        if (managed != null) {
            instrumentationProcessor = managed.createProcessor(targetOutputDef, nextProcessor);
        }

        // then wrap the output with the tracer and debugger (debugger first,
        // as we do not want regular tracer to trace the debugger)
        if (camelContext.isDebugStandby() || route.isDebugging()) {
            final Debugger customDebugger = camelContext.getDebugger();
            final MessageHistoryFactory messageHistoryFactory = camelContext.getMessageHistoryFactory();
            if (customDebugger != null) {
                // use custom debugger
                addAdvice(new MessageHistoryAdvice(messageHistoryFactory, targetOutputDef));
                addAdvice(new DebuggerAdvice(customDebugger, nextProcessor, targetOutputDef));
            }
            BacklogDebugger debugger = getBacklogDebugger(camelContext, customDebugger == null);
            if (debugger != null) {
                // use backlog debugger
                if (!camelContext.hasService(debugger)) {
                    camelContext.addService(debugger);
                }
                // skip debugging inside rest-dsl (just a tiny facade), and inside kamelets / route-templates unless
                // the debugger is configured to debug them (CAMEL-21610)
                boolean template = routeDefinition != null && routeDefinition.isCreatedFromTemplate();
                boolean skip = routeDefinition != null
                        && (routeDefinition.isCreatedFromRest() || template && !debugTemplate(debugger, routeDefinition));
                if (!skip && routeDefinition != null) {
                    backlogDebuggerSetupInitialBreakpoints(definition, routeDefinition, first, debugger, targetOutputDef,
                            template);
                    if (first && debugger.isSingleStepIncludeStartEnd()) {
                        // debugger captures message history, and we need to capture history of incoming
                        addAdvice(
                                new MessageHistoryAdvice(camelContext.getMessageHistoryFactory(), routeDefinition.getInput()));
                        // add breakpoint on route input instead of first node
                        addAdvice(new BacklogDebuggerAdvice(debugger, nextProcessor, routeDefinition.getInput()));
                    }
                    addAdvice(new MessageHistoryAdvice(messageHistoryFactory, targetOutputDef));
                    addAdvice(new BacklogDebuggerAdvice(debugger, nextProcessor, targetOutputDef));
                }
            }
        }

        if (camelContext.isBacklogTracingStandby() || route.isBacklogTracing()) {
            // add jmx backlog tracer
            BacklogTracer backlogTracer = getOrCreateBacklogTracer(camelContext);
            addAdvice(new BacklogTracerAdvice(camelContext, backlogTracer, targetOutputDef, routeDefinition));
        }
        if (route.isTracing() || camelContext.isTracingStandby()) {
            // add logger tracer
            Tracer tracer = camelContext.getTracer();
            addAdvice(new TracingAdvice(camelContext, tracer, targetOutputDef, routeDefinition, first));
        }

        // debugger will automatically include message history
        boolean debugging = camelContext.isDebugStandby() || route.isDebugging();
        if (!debugging && route.isMessageHistory()) {
            final MessageHistoryFactory messageHistoryFactory = camelContext.getMessageHistoryFactory();
            // add message history advice (when not debugging)
            addAdvice(new MessageHistoryAdvice(messageHistoryFactory, targetOutputDef));
        }
        // add advice that keeps track of which node is processing
        addAdvice(new NodeHistoryAdvice(targetOutputDef));

        // sort interceptors according to ordered
        interceptors.sort(OrderedComparator.get());
        // reverse list so the first will be wrapped last, as it would then be first being invoked
        Collections.reverse(interceptors);
        // wrap the output with the configured interceptors
        Processor target = nextProcessor;
        boolean skip = target instanceof InterceptableProcessor ip && !ip.canIntercept();
        if (!skip) {
            for (InterceptStrategy strategy : interceptors) {
                Processor next = target == nextProcessor ? null : nextProcessor;
                // use the fine grained definition (eg the child if available). Its always possible to get back to the parent
                Processor wrapped
                        = strategy.wrapProcessorInInterceptors(route.getCamelContext(), targetOutputDef, target, next);
                if (!(wrapped instanceof AsyncProcessor)) {
                    LOG.warn("Interceptor: {} at: {} does not return an AsyncProcessor instance."
                             + " This causes the asynchronous routing engine to not work as optimal as possible."
                             + " See more details at the InterceptStrategy javadoc."
                             + " Camel will use a bridge to adapt the interceptor to the asynchronous routing engine,"
                             + " but its not the most optimal solution. Please consider changing your interceptor to comply.",
                            strategy, definition);
                }
                if (!(wrapped instanceof WrapAwareProcessor)) {
                    // wrap the target so it becomes a service and we can manage its lifecycle
                    wrapped = PluginHelper.getInternalProcessorFactory(camelContext)
                            .createWrapProcessor(wrapped, target);
                }
                target = wrapped;
            }
        }

        // the step listeners observe each call of what the strategies returned, below the error handler of the step;
        // with no listener installed there is no wrapper, so the step is built as without listeners
        List<StepListener> stepListeners = camelContext.getCamelContextExtension().getStepListeners();
        if (!stepListeners.isEmpty()) {
            target = StepListenerProcessor.create(stepListeners, route.getRouteId(), targetOutputDef.getId(),
                    nextProcessor, target);
        }

        if (route.isStreamCaching()) {
            addAdvice(new StreamCachingAdvice(camelContext.getStreamCachingStrategy()));
        }

        if (route.getDelayer() != null && route.getDelayer() > 0) {
            addAdvice(new DelayerAdvice(route.getDelayer()));
        }

        // sets the delegate to our wrapped output
        output = target;

        // the step hook is asked where the processor of this step is called: by the error handler of the step when it
        // can (see postInitChannel), so a failure from the hook is handled by it, or else by this channel
        stepHookNodeId = targetOutputDef.getId();
    }

    @Override
    public void postInitChannel() throws Exception {
        final String nodeId = stepHookNodeId;
        final boolean errorHandlerAsks
                = errorHandler instanceof ErrorHandlerRedeliveryCustomizer erh && erh.useStepHook(nodeId);
        if (errorHandlerAsks) {
            // the error handler asks the step hook, also when it redelivers, so this channel does not
            stepHookNodeId = null;
        }

        // if jmx was enabled for the processor then either add as advice or wrap and change the processor
        // on the error handler. See more details in the class javadoc of InstrumentationProcessor
        if (instrumentationProcessor != null) {
            boolean redeliveryPossible = false;
            if (errorHandler instanceof ErrorHandlerRedeliveryCustomizer erh) {
                redeliveryPossible = erh.determineIfRedeliveryIsEnabled();
                if (redeliveryPossible) {
                    // okay we can redeliver then we need to change the output in the error handler
                    // to use us which we then wrap the call so we can capture before/after for redeliveries as well
                    Processor currentOutput = erh.getOutput();
                    if (errorHandlerAsks) {
                        // the instrumentation counts each call of the processor, so the step hook is asked inside it
                        // instead of by the error handler: a failure or delay from the hook counts as for the processor
                        erh.useStepHook(null);
                        currentOutput = new StepHookProcessor(camelContext.getCamelContextExtension(), nodeId, currentOutput);
                    }
                    instrumentationProcessor.setProcessor(currentOutput);
                    erh.changeOutput(instrumentationProcessor);
                }
            }
            if (!redeliveryPossible) {
                // optimise to use advice as we cannot redeliver
                addAdvice(CamelInternalProcessor.wrap(instrumentationProcessor));
            }
        }
    }

    /**
     * Asks the step hook before it calls the processor of the step. Used only when the error handler of the step can
     * redeliver and JMX instruments each call of the processor, so the hook is asked inside the instrumentation.
     */
    private static final class StepHookProcessor extends DelegateAsyncProcessor {

        private final ExtendedCamelContext extension;
        private final String nodeId;

        StepHookProcessor(ExtendedCamelContext extension, String nodeId, Processor processor) {
            super(processor);
            this.extension = extension;
            this.nodeId = nodeId;
        }

        @Override
        public boolean process(Exchange exchange, AsyncCallback callback) {
            return StepHelper.process(extension.getStepHook(), exchange, nodeId, processor, callback);
        }

        @Override
        public String toString() {
            return processor != null ? processor.toString() : super.toString();
        }
    }

    static BacklogTracer getOrCreateBacklogTracer(CamelContext camelContext) {
        BacklogTracer tracer = null;
        if (camelContext.getRegistry() != null) {
            // lookup in registry
            Map<String, BacklogTracer> map = camelContext.getRegistry().findByTypeWithName(BacklogTracer.class);
            if (map.size() == 1) {
                tracer = map.values().iterator().next();
            }
        }
        if (tracer == null) {
            tracer = camelContext.getCamelContextExtension().getContextPlugin(BacklogTracer.class);
        }
        if (tracer == null) {
            tracer = BacklogTracer.createTracer(camelContext);
            tracer.setEnabled(camelContext.isBacklogTracing() != null && camelContext.isBacklogTracing());
            tracer.setStandby(camelContext.isBacklogTracingStandby());
            tracer.setTraceTemplates(camelContext.isBacklogTracingTemplates());
            tracer.setTraceRests(camelContext.isBacklogTracingRests());
            camelContext.getCamelContextExtension().addContextPlugin(BacklogTracer.class, tracer);
            try {
                camelContext.addService(tracer);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
        return tracer;
    }

    /**
     * @param  camelContext   the camel context from which the {@link BacklogDebugger} should be found.
     * @param  createIfAbsent indicates whether a {@link BacklogDebugger} should be created if it cannot be found
     * @return                the instance of {@link BacklogDebugger} that could be found in the context or that was
     *                        created if {@code createIfAbsent} is set to {@code true}, {@code null} otherwise.
     */
    private static BacklogDebugger getBacklogDebugger(CamelContext camelContext, boolean createIfAbsent) {
        BacklogDebugger debugger = null;
        if (camelContext.getRegistry() != null) {
            // lookup in registry
            Map<String, BacklogDebugger> map = camelContext.getRegistry().findByTypeWithName(BacklogDebugger.class);
            if (map.size() == 1) {
                debugger = map.values().iterator().next();
            }
        }
        if (debugger == null) {
            debugger = camelContext.hasService(BacklogDebugger.class);
        }
        if (debugger == null && createIfAbsent) {
            // fallback to use the default backlog debugger
            debugger = DefaultBacklogDebugger.createDebugger(camelContext);
        }
        return debugger;
    }

    private void backlogDebuggerSetupInitialBreakpoints(
            NamedNode definition, NamedRoute routeDefinition, boolean first,
            BacklogDebugger debugger, NamedNode targetOutputDef, boolean template) {
        // setup initial breakpoints
        if (debugger.getInitialBreakpoints() != null) {
            boolean match = false;
            boolean allRoutes = false;
            String id = definition.getId();
            for (String pattern : debugger.getInitialBreakpoints().split(",")) {
                pattern = pattern.trim();
                // the breakpoints of all routes are not added to the routes of route templates and Kamelets, which
                // the debugger only steps into
                if (BacklogDebugger.BREAKPOINT_ALL_ROUTES.equals(pattern) && first && !template) {
                    match = true;
                    allRoutes = true;
                }
                if (!match) {
                    match = PatternHelper.matchPattern(id, pattern);
                }
                // eip kind so you can match with (setBody*)
                if (!match) {
                    match = PatternHelper.matchPattern(definition.getShortName(), pattern);
                }
                // location and line number
                if (!match && pattern.contains(":")) {
                    // try with line number and location
                    String pnum = StringHelper.afterLast(pattern, ":");
                    if (pnum != null) {
                        String ploc = StringHelper.beforeLast(pattern, ":");
                        String loc = definition.getLocation();
                        // strip schema
                        if (loc != null && loc.contains(":")) {
                            loc = StringHelper.after(loc, ":");
                        }
                        String num = String.valueOf(definition.getLineNumber());
                        if (PatternHelper.matchPattern(loc, ploc) && pnum.equals(num)) {
                            match = true;
                        }
                    }
                }
                // line number only
                if (!match) {
                    Integer pnum = camelContext.getTypeConverter().tryConvertTo(Integer.class, pattern);
                    if (pnum != null) {
                        int num = definition.getLineNumber();
                        if (num == pnum) {
                            match = true;
                        }
                    }
                }
            }
            if (match) {
                if (allRoutes && first && debugger.isSingleStepIncludeStartEnd()) {
                    // all routes breakpoint: we want route to be breakpoint (use input)
                    id = routeDefinition.getInput().getId();
                    debugger.addBreakpoint(id);
                    LOG.debug("BacklogDebugger added breakpoint: {}", id);
                } else {
                    id = targetOutputDef.getId();
                    debugger.addBreakpoint(id);
                    LOG.debug("BacklogDebugger added breakpoint: {}", id);
                }
            }
        }
    }

    /**
     * Whether the debugger debugs inside the given route, which was created from a route template or Kamelet: as the
     * debugTemplates option of the debugger says, none, custom (not from the Kamelet catalog) or all.
     */
    private boolean debugTemplate(BacklogDebugger debugger, NamedRoute route) {
        String mode = debugger.getDebugTemplates();
        if ("all".equalsIgnoreCase(mode)) {
            return true;
        }
        if (!"custom".equalsIgnoreCase(mode)) {
            return false;
        }
        String location = route.getInput() != null ? route.getInput().getLocation() : null;
        return !isKameletCatalog(location);
    }

    /**
     * Whether the source of a route is a Kamelet of the Kamelet catalog: a classpath resource in the camel-kamelets
     * JAR, which a Spring Boot application has under BOOT-INF/lib and Quarkus as
     * org.apache.camel.kamelets.camel-kamelets-version.jar.
     */
    private boolean isKameletCatalog(String location) {
        if (location == null || !location.startsWith("classpath:")) {
            return false;
        }
        String path = StringHelper.after(location, "classpath:");
        while (path.startsWith("/")) {
            path = path.substring(1);
        }
        URL url = camelContext.getClassResolver().loadResourceAsURL(path);
        return url != null && isKameletCatalogUrl(url.toString());
    }

    /**
     * Whether the URL of a resource is in the camel-kamelets JAR, such as
     * jar:file:/repo/camel-kamelets-4.24.0.jar!/kamelets/log-sink.kamelet.yaml.
     */
    public static boolean isKameletCatalogUrl(String url) {
        int pos = url.lastIndexOf("!/");
        if (pos == -1) {
            return false;
        }
        String jar = url.substring(0, pos);
        String name = jar.substring(jar.lastIndexOf('/') + 1);
        if (!name.endsWith(".jar")) {
            return false;
        }
        // camel-kamelets-<version>.jar, also with the group id in front (Quarkus), but not camel-kamelets-utils or such
        String prefix = "camel-kamelets-";
        String version;
        if (name.startsWith(prefix)) {
            version = name.substring(prefix.length());
        } else {
            int dot = name.indexOf("." + prefix);
            if (dot == -1) {
                return false;
            }
            version = name.substring(dot + 1 + prefix.length());
        }
        return !version.isEmpty() && Character.isDigit(version.charAt(0));
    }

    @Override
    public String toString() {
        // just output the next processor as all the interceptors and error handler is just too verbose
        return "Channel[" + nextProcessor + "]";
    }

}
