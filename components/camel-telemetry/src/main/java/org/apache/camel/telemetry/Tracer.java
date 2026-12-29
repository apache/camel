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
package org.apache.camel.telemetry;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.NamedNode;
import org.apache.camel.Route;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.StaticService;
import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.spi.CamelEvent;
import org.apache.camel.spi.CamelLogger;
import org.apache.camel.spi.CamelTracingService;
import org.apache.camel.spi.InterceptStrategy;
import org.apache.camel.spi.LogListener;
import org.apache.camel.spi.RoutePolicy;
import org.apache.camel.spi.RoutePolicyFactory;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.EventNotifierSupport;
import org.apache.camel.support.RoutePolicySupport;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public abstract class Tracer extends ServiceSupport implements CamelTracingService, RoutePolicyFactory, StaticService {

    public static final String TRACE_HEADER = "CAMEL_TRACE_ID";
    public static final String SPAN_HEADER = "CAMEL_SPAN_ID";
    public static final String BAGGAGE_PROPERTY = "CamelBaggage_";

    private static final Logger LOG = LoggerFactory.getLogger(Tracer.class);

    private CamelContext camelContext;
    /*
     * Component configuration
     */
    private String excludePatterns;
    private String includePatterns;
    private boolean traceProcessors;
    private boolean disableCoreProcessors;
    private boolean traceCustomIdOnly;
    private boolean traceHeadersInclusion;
    private String stableSemanticConventions;

    private volatile Set<SemanticConvention> stableAreas = Set.of();
    private final Set<String> customIdRoutes = ConcurrentHashMap.newKeySet();
    private final TracingEventNotifier eventNotifier = new TracingEventNotifier();
    private final SpanStorageManagerExchange spanStorageManager = new SpanStorageManagerExchange();
    private final SpanDecoratorManager spanDecoratorManager = new SpanDecoratorManagerImpl();

    /*
     * It has to be provided by the specific implementation
     */
    private SpanLifecycleManager spanLifecycleManager;

    protected abstract void initTracer();

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    @ManagedAttribute
    public String getExcludePatterns() {
        return excludePatterns;
    }

    public void setExcludePatterns(String excludePatterns) {
        this.excludePatterns = excludePatterns;
    }

    @ManagedAttribute
    public String getIncludePatterns() {
        return includePatterns;
    }

    public void setIncludePatterns(String includePatterns) {
        this.includePatterns = includePatterns;
    }

    @ManagedAttribute
    public boolean isTraceHeadersInclusion() {
        return traceHeadersInclusion;
    }

    public void setTraceHeadersInclusion(boolean traceHeadersInclusion) {
        this.traceHeadersInclusion = traceHeadersInclusion;
    }

    @ManagedAttribute
    public boolean isTraceProcessors() {
        return traceProcessors;
    }

    public void setTraceProcessors(boolean traceProcessors) {
        this.traceProcessors = traceProcessors;
    }

    @ManagedAttribute
    public boolean isDisableCoreProcessors() {
        return disableCoreProcessors;
    }

    public void setDisableCoreProcessors(boolean disableCoreProcessors) {
        this.disableCoreProcessors = disableCoreProcessors;
    }

    @ManagedAttribute
    public boolean isTraceCustomIdOnly() {
        return traceCustomIdOnly;
    }

    public void setTraceCustomIdOnly(boolean traceCustomIdOnly) {
        this.traceCustomIdOnly = traceCustomIdOnly;
    }

    @ManagedAttribute
    public String getStableSemanticConventions() {
        return stableSemanticConventions;
    }

    /**
     * The areas of the OpenTelemetry semantic conventions for which the spans get the stable attribute names, as a
     * comma-separated list. The supported areas are <tt>http</tt> and <tt>database</tt>. By default, no area is used,
     * and the attributes keep the names they had before.
     *
     * @throws IllegalArgumentException if an area is not supported
     * @since                           4.25
     */
    public void setStableSemanticConventions(String stableSemanticConventions) {
        this.stableAreas = SemanticConvention.parse(stableSemanticConventions);
        this.stableSemanticConventions = stableSemanticConventions;
    }

    public SpanLifecycleManager getSpanLifecycleManager() {
        return this.spanLifecycleManager;
    }

    public void setSpanLifecycleManager(SpanLifecycleManager spanLifecycleManager) {
        this.spanLifecycleManager = spanLifecycleManager;
    }

    public SpanStorageManager getSpanStorageManager() {
        return this.spanStorageManager;
    }

    protected InterceptStrategy createTraceProcessorsInterceptStrategy() {
        return new TraceProcessorsInterceptStrategy(this);
    }

    @Override
    public RoutePolicy createRoutePolicy(CamelContext camelContext, String routeId, NamedNode route) {
        init(camelContext);
        if (traceCustomIdOnly) {
            if (route.hasCustomIdAssigned()) {
                customIdRoutes.add(routeId);
            } else {
                return null;
            }
        }
        return new TracingRoutePolicy();
    }

    boolean isCustomIdRoute(String routeId) {
        if (routeId == null) {
            return true;
        }
        return !traceCustomIdOnly || customIdRoutes.contains(routeId);
    }

    /**
     * Registers this {@link Tracer} on the {@link CamelContext} if not already registered.
     */
    public void init(CamelContext camelContext) {
        if (hasOtherTracerType(camelContext)) {
            LOG.warn("Could not add {} tracer type. Another tracer type, {}, was already registered. " +
                     "Make sure to include only one tracing dependency type.",
                    this.getClass(),
                    camelContext.hasService(Tracer.class).getClass());
            return;
        }
        if (!camelContext.hasService(this)) {
            try {
                // start this service eager so we init before Camel is starting up
                camelContext.addService(this, true, true);
            } catch (Exception e) {
                throw RuntimeCamelException.wrapRuntimeCamelException(e);
            }
        }
    }

    // Check if there is any other registered Tracer.
    private boolean hasOtherTracerType(CamelContext camelContext) {
        Tracer t = camelContext.hasService(Tracer.class);
        if (t == null) {
            return false;
        }
        return !this.getClass().equals(t.getClass());
    }

    @Override
    protected void doInit() {
        ObjectHelper.notNull(camelContext, "CamelContext", this);
        camelContext.getManagementStrategy().addEventNotifier(eventNotifier);
        if (!camelContext.getRoutePolicyFactories().contains(this)) {
            camelContext.addRoutePolicyFactory(this);
        }
        camelContext.getCamelContextExtension().addLogListener(new TracingLogListener());
        initTracer();
        InterceptStrategy interceptStrategy = createTraceProcessorsInterceptStrategy();
        if (interceptStrategy != null) {
            camelContext.getCamelContextExtension().addInterceptStrategy(interceptStrategy);
        }
        ServiceHelper.startService(eventNotifier);
    }

    @Override
    protected void doShutdown() {
        // stop event notifier
        camelContext.getManagementStrategy().removeEventNotifier(eventNotifier);
        ServiceHelper.stopService(eventNotifier);

        // remove route policy
        camelContext.getRoutePolicyFactories().remove(this);
    }

    public boolean match(String endpointUri, CamelContext context) {
        boolean included = includePatterns == null || include(endpointUri, context);
        boolean excluded = exclude(endpointUri, context);

        return included && !excluded;
    }

    public boolean exclude(String endpointUri, CamelContext context) {
        if (endpointUri != null && excludePatterns != null) {
            for (String pattern : excludePatterns.split(",")) {
                pattern = pattern.trim();
                if (EndpointHelper.matchEndpoint(context, endpointUri, pattern)) {
                    return true;
                }
            }
        }
        return false;
    }

    public boolean include(String endpointUri, CamelContext context) {
        if (endpointUri != null && includePatterns != null) {
            for (String pattern : includePatterns.split(",")) {
                pattern = pattern.trim();

                if (EndpointHelper.matchEndpoint(context, endpointUri, pattern)) {
                    return true;
                }
            }
        }

        return false;
    }

    private final class TracingEventNotifier extends EventNotifierSupport {

        public TracingEventNotifier() {
            // ignore these
            setIgnoreCamelContextEvents(true);
            setIgnoreCamelContextInitEvents(true);
            setIgnoreRouteEvents(true);
        }

        @Override
        public void notify(CamelEvent event) throws Exception {
            try {
                if (event instanceof CamelEvent.ExchangeSendingEvent ese) {
                    if (!isCustomIdRoute(ese.getExchange().getFromRouteId())) {
                        return;
                    }
                    if (match(ese.getEndpoint().getEndpointUri(), ese.getExchange().getContext())) {
                        beginEventSpan(ese.getExchange(), ese.getEndpoint(), Op.EVENT_SENT);
                    } else {
                        LOG.debug("Tracing: endpoint {} is explicitly excluded, skipping.", ese.getEndpoint());
                    }
                } else if (event instanceof CamelEvent.ExchangeSentEvent ese) {
                    if (!isCustomIdRoute(ese.getExchange().getFromRouteId())) {
                        return;
                    }
                    if (match(ese.getEndpoint().getEndpointUri(), ese.getExchange().getContext())) {
                        endEventSpan(ese.getExchange(), ese.getEndpoint());
                    } else {
                        LOG.debug("Tracing: endpoint {} is explicitly excluded, skipping.", ese.getEndpoint());
                    }
                }
            } catch (Exception t) {
                // This exception is ignored
                LOG.warn("Tracing: Failed to capture tracing data. This exception is ignored.", t);
            }
        }
    }

    private final class TracingRoutePolicy extends RoutePolicySupport {
        @Override
        public void onExchangeBegin(Route route, Exchange exchange) {
            try {
                if (match(route.getEndpoint().getEndpointUri(), exchange.getContext())) {
                    beginEventSpan(exchange, route.getEndpoint(), Op.EVENT_RECEIVED);
                } else {
                    LOG.debug("Tracing: endpoint {} is explicitly excluded, skipping.", route.getEndpoint());
                }
            } catch (Exception t) {
                LOG.warn("Tracing: Failed to capture tracing data. This exception is ignored.", t);
            }
        }

        @Override
        public void onExchangeDone(Route route, Exchange exchange) {
            try {
                if (match(route.getEndpoint().getEndpointUri(), exchange.getContext())) {
                    endEventSpan(exchange, route.getEndpoint());
                } else {
                    LOG.debug("Tracing: endpoint {} is explicitly excluded, skipping.", route.getEndpoint());
                }
            } catch (Exception t) {
                LOG.warn("Tracing: Failed to capture tracing data. This exception is ignored.", t);
            }
        }
    }

    private final class TracingLogListener implements LogListener {

        @Override
        public String onLog(Exchange exchange, CamelLogger camelLogger, String message) {
            try {
                Span span = spanStorageManager.peek(exchange);
                if (span != null) {
                    Map<String, String> fields = new HashMap<>();
                    fields.put("message", message);
                    span.log(fields);
                }
            } catch (Exception t) {
                // This exception is ignored
                LOG.warn("Tracing: Failed to capture tracing data. This exception is ignored.", t);
            }
            return message;
        }
    }

    protected void beginEventSpan(Exchange exchange, Endpoint endpoint, Op op) throws Exception {
        SpanDecorator spanDecorator = spanDecoratorManager.get(endpoint);
        Span parentSpan = spanStorageManager.peek(exchange);
        String spanName = spanDecorator.getOperationName(exchange, endpoint);
        String spanKind = spanDecorator.getSpanKind(op.toString());
        Span span = spanLifecycleManager.create(spanName, spanKind, parentSpan,
                spanDecorator.getExtractor(exchange));
        span.setTag(TagConstants.OP, op.toString());

        Span decoratorSpan = toDecoratorSpan(span, spanKind);
        spanDecorator.beforeTracingEvent(decoratorSpan, exchange, endpoint);

        spanLifecycleManager.activate(span);
        spanStorageManager.push(exchange, span);
        if (decoratorSpan != span) {
            // the same view when the span ends, also when the option has changed in the meantime
            spanStorageManager.peekWrapper(exchange).decoratorSpan(decoratorSpan);
        }
        SpanContextPropagationInjector injector = spanDecorator.getInjector(exchange);
        if (!traceHeadersInclusion) {
            spanLifecycleManager.inject(span, injector, false);
        } else {
            // the ids of the span are taken from the write of its headers, so the propagators run once for the span
            String[] ids = new String[2];
            try {
                spanLifecycleManager.inject(span, (key, value) -> {
                    if (TRACE_HEADER.equals(key)) {
                        ids[0] = value;
                    } else if (SPAN_HEADER.equals(key)) {
                        ids[1] = value;
                    }
                    injector.put(key, value);
                }, true);
            } finally {
                // after a failure the ids are incomplete: none are kept for the span, and they are not read again
                SpanStorageManagerExchange.SpanWrapper top = spanStorageManager.peekWrapper(exchange);
                if (top != null) {
                    top.traceIds(ids);
                }
                storeTraceIds(exchange);
            }
        }
        LOG.debug("Started event span: {}", span);
    }

    /**
     * The span that the decorator gets: the span itself, or a view of it that tells the decorator which areas of the
     * semantic conventions must be stable.
     */
    private Span toDecoratorSpan(Span span, String spanKind) {
        Set<SemanticConvention> areas = stableAreas;
        return areas.isEmpty() ? span : new StableConventionsSpan(withTypedTags(span), spanKind, areas);
    }

    /**
     * The span that gets the tags of the stable semantic conventions, some of which are numbers. A tracer with spans
     * that store all tags as text can return one here that keeps the numbers.
     *
     * @param  span the span that the tracer has created
     * @return      the span itself, or another one that writes to the same span
     * @since       4.25
     */
    protected Span withTypedTags(Span span) {
        return span;
    }

    /**
     * Keeps the trace and span id of the span on top of the exchange's span stack as the exchange properties
     * {@link ExchangePropertyKey#TELEMETRY_TRACE_ID} and {@link ExchangePropertyKey#TELEMETRY_SPAN_ID}, or removes them
     * when the stack is empty. Called after each push and pull, so on the exchange that runs the spans the properties
     * name its current span. Unlike the CAMEL_TRACE_ID and CAMEL_SPAN_ID headers, they are not lost when the route
     * removes the headers or the message is replaced (useOriginalMessage), and camel-mdc falls back to them. They are
     * not written into the message.
     * <p>
     * A copy of the exchange that continues without a span of its own (for example a wire tap, or a send to an excluded
     * endpoint) keeps the ids of the parent span, which may have ended by then. The trace id is still right.
     * <p>
     * The ids are computed once per span, when it is pushed, and kept with it on the stack: a pull restores those of
     * the parent span without computing them again. A route or endpoint span takes them from the write of its headers
     * ({@link #beginEventSpan}), a processor span reads them here.
     */
    private void storeTraceIds(Exchange exchange) {
        if (!traceHeadersInclusion) {
            return;
        }
        SpanStorageManagerExchange.SpanWrapper top = spanStorageManager.peekWrapper(exchange);
        String[] ids = top != null ? top.traceIds() : null;
        if (top != null && ids == null) {
            ids = computeTraceIds(top.current());
            top.traceIds(ids);
        }
        if (ids != null && ids[0] != null && ids[1] != null) {
            exchange.setProperty(ExchangePropertyKey.TELEMETRY_TRACE_ID, ids[0]);
            exchange.setProperty(ExchangePropertyKey.TELEMETRY_SPAN_ID, ids[1]);
        } else {
            exchange.removeProperty(ExchangePropertyKey.TELEMETRY_TRACE_ID);
            exchange.removeProperty(ExchangePropertyKey.TELEMETRY_SPAN_ID);
        }
    }

    // the trace and span id of the span, both null when they cannot be read: then no ids are kept for the span
    private String[] computeTraceIds(Span span) {
        String[] ids = new String[2];
        try {
            // only the two ids, the propagation headers (such as traceparent) are of no use here
            spanLifecycleManager.inject(span, (key, value) -> {
                if (TRACE_HEADER.equals(key)) {
                    ids[0] = value;
                } else if (SPAN_HEADER.equals(key)) {
                    ids[1] = value;
                }
            }, true);
        } catch (Exception t) {
            // a failure must not fail the route, nor keep a pulled span from being closed; it is not retried for
            // this span, so it is logged once per span
            LOG.warn("Tracing: Failed to read the trace ids of the span. This exception is ignored.", t);
            return new String[2];
        }
        return ids;
    }

    protected void beginProcessorSpan(Exchange exchange, String processorName) throws Exception {
        SpanDecorator spanDecorator = spanDecoratorManager.get(processorName);
        Span parentSpan = spanStorageManager.peek(exchange);
        if (parentSpan == null) {
            // there is some inconsistency
            LOG.warn("Processor tracing parent should not be null!");
        }
        String spanKind = spanDecorator.getSpanKind(Op.EVENT_PROCESS.toString());
        Span span = spanLifecycleManager.create(processorName, spanKind,
                parentSpan, spanDecorator.getExtractor(exchange));
        span.setTag(TagConstants.OP, Op.EVENT_PROCESS.toString());
        spanDecorator.beforeTracingEvent(span, exchange, null);
        spanLifecycleManager.activate(span);
        spanStorageManager.push(exchange, span);
        storeTraceIds(exchange);
        LOG.debug("Started processor span: {}", span);
    }

    protected void endEventSpan(Exchange exchange, Endpoint endpoint) throws Exception {
        SpanStorageManagerExchange.SpanWrapper top = spanStorageManager.peekWrapper(exchange);
        Span span = spanStorageManager.pull(exchange);
        storeTraceIds(exchange);
        if (span == null) {
            LOG.warn("Could not find managed span for event: {}", endpoint);
            return;
        }
        SpanDecorator spanDecorator = spanDecoratorManager.get(endpoint);
        spanDecorator.afterTracingEvent(top.decoratorSpan(), exchange);
        spanLifecycleManager.deactivate(span);
        spanLifecycleManager.close(span);
        LOG.debug("Stopped event span: {}", span);
    }

    protected void endProcessorSpan(Exchange exchange, String processorName) throws Exception {
        Span span = spanStorageManager.pull(exchange);
        storeTraceIds(exchange);
        if (span == null) {
            LOG.warn("Could not find managed span for processor: {}", processorName);
            return;
        }
        SpanDecorator spanDecorator = spanDecoratorManager.get(processorName);
        spanDecorator.afterTracingEvent(span, exchange);
        spanLifecycleManager.deactivate(span);
        spanLifecycleManager.close(span);
        LOG.debug("Stopped processor span: {}", span);
    }

}
