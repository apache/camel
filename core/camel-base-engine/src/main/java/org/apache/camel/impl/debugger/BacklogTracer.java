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
package org.apache.camel.impl.debugger;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Queue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.NamedNode;
import org.apache.camel.NamedRoute;
import org.apache.camel.NoSuchLanguageException;
import org.apache.camel.Predicate;
import org.apache.camel.Route;
import org.apache.camel.spi.BacklogTracerEventMessage;
import org.apache.camel.spi.Language;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.LoggerHelper;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.PatternHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A tracer used for message tracing, storing a copy of the message details in a backlog.
 * <p>
 * This tracer allows to store message tracers per node in the Camel routes. The tracers are stored in a backlog queue
 * (FIFO based) which allows to pull the traced messages on demand.
 */
public class BacklogTracer extends ServiceSupport implements org.apache.camel.spi.SyntheticBacklogTracer {

    // limit the tracer to a thousand messages in total
    public static final int MAX_BACKLOG_SIZE = 1000;
    private final CamelContext camelContext;
    private final Language simple;
    private final BacklogTracerSendHook sendHook = new BacklogTracerSendHook(this);
    // Fields below marked volatile are writable at runtime via JMX/management APIs
    // while routing threads read them in shouldTrace() and traceEvent().
    private volatile boolean enabled;
    private volatile boolean standby;
    private final AtomicLong traceCounter = new AtomicLong();
    // use a queue with an upper limit to avoid storing too many messages
    private final Queue<BacklogTracerEventMessage> queue = new LinkedBlockingQueue<>(MAX_BACKLOG_SIZE);
    // how many of the last messages to keep in the backlog at total
    private volatile int backlogSize = 100;
    // use tracer to capture additional information for capturing latest completed exchange message-history
    private final Queue<BacklogTracerEventMessage> provisionalHistoryQueue = new LinkedBlockingQueue<>(MAX_BACKLOG_SIZE);
    private final Queue<BacklogTracerEventMessage> completeHistoryQueue = new LinkedBlockingQueue<>(MAX_BACKLOG_SIZE + 1);
    private static final Logger LOG = LoggerFactory.getLogger(BacklogTracer.class);
    private static final Pattern LANGUAGE_NAME = Pattern.compile("[a-zA-Z][a-zA-Z0-9-]*");
    private final Object historyLock = new Object();
    private volatile String lastCompletedBreadcrumbId;
    private volatile boolean removeOnDump = true;
    private volatile int bodyMaxChars = 32 * 1024;
    private volatile boolean bodyIncludeStreams;
    private volatile boolean bodyIncludeFiles = true;
    private volatile boolean includeExchangeProperties = true;
    private volatile boolean includeExchangeVariables = true;
    private volatile boolean includeAttachments = true;
    private volatile boolean includeException = true;
    private volatile boolean traceRests;
    private volatile boolean traceTemplates;

    // immutable holders for compound fields that must be visible atomically on routing threads
    private record TracePatternHolder(String tracePattern, String[] patterns) {
    }

    private record TraceFilterHolder(String traceFilter, Predicate predicate) {
    }

    // a pattern to filter tracing nodes
    private volatile TracePatternHolder tracePatternHolder;
    private volatile TraceFilterHolder traceFilterHolder;

    BacklogTracer(CamelContext camelContext) {
        this.camelContext = camelContext;
        this.simple = camelContext.resolveLanguage("simple");
    }

    /**
     * Creates a new backlog tracer.
     *
     * @param  context Camel context
     * @return         a new backlog tracer
     */
    public static BacklogTracer createTracer(CamelContext context) {
        return new BacklogTracer(context);
    }

    /**
     * Whether or not to trace the given processor definition.
     *
     * @param  definition the processor definition
     * @param  exchange   the exchange
     * @return            <code>true</code> to trace, <code>false</code> to skip tracing
     */
    @Override
    public boolean shouldTrace(NamedNode definition, Exchange exchange) {
        // special in standby mode we allow using tracer to capture latest tracing data for
        // enriched message history
        boolean history = (enabled || standby) && camelContext.isMessageHistory();
        if (!history && !enabled) {
            return false;
        }

        boolean pattern = true;
        boolean filter = true;

        // snapshot the volatile holders once for consistent reads
        TracePatternHolder ph = tracePatternHolder;
        if (ph != null) {
            pattern = shouldTracePattern(definition, ph.patterns());
        }
        TraceFilterHolder fh = traceFilterHolder;
        if (fh != null) {
            filter = shouldTraceFilter(exchange, fh.predicate());
        }

        return pattern && filter;
    }

    private boolean shouldTracePattern(NamedNode definition, String[] patterns) {
        for (String pattern : patterns) {
            // match either route id, or node id
            String id = definition.getId();
            // use matchPattern method from endpoint helper that has a good matcher we use in Camel
            if (PatternHelper.matchPattern(id, pattern)) {
                return true;
            }
            String routeId = CamelContextHelper.getRouteId(definition);
            if (routeId != null && !Objects.equals(routeId, id)) {
                if (PatternHelper.matchPattern(routeId, pattern)) {
                    return true;
                }
            }
        }
        // not matched the pattern
        return false;
    }

    @Override
    public void traceFirstNode(NamedNode node, Exchange exchange) {
        traceNode(node, exchange, true, false);
    }

    @Override
    public void traceLastNode(NamedNode node, Exchange exchange) {
        traceNode(node, exchange, false, true);
    }

    private void traceNode(NamedNode node, Exchange exchange, boolean first, boolean last) {
        if (!shouldTrace(node, exchange)) {
            return;
        }
        long timestamp = System.currentTimeMillis();
        String toNode = node.getId();
        String toNodeParentId = node.getParentId();
        String toNodeShortName = node.getShortName();
        // a cut label ends with an ellipsis, so a tool showing it does not take it for the whole label
        String toNodeLabel = StringHelper.limitLength(node.getLabel(), 50, "...");
        String exchangeId = exchange.getExchangeId();
        String correlationExchangeId = exchange.getProperty(ExchangePropertyKey.CORRELATION_ID, String.class);
        String breadcrumbId = ExchangeHelper.getBreadcrumbId(exchange);
        int level = node.getLevel();
        String fromRouteId = exchange.getFromRouteId();
        String source = LoggerHelper.getLineNumberLoggerName(node);
        JsonObject data = MessageHelper.dumpAsJSonObject(exchange.getIn(), isIncludeExchangeProperties(),
                isIncludeExchangeVariables(), isIncludeAttachments(), true, true, isBodyIncludeStreams(), isBodyIncludeFiles(),
                getBodyMaxChars());
        DefaultBacklogTracerEventMessage event = new DefaultBacklogTracerEventMessage(
                camelContext, first, last, incrementTraceCounter(), timestamp, source, fromRouteId, fromRouteId, toNode,
                toNodeParentId, null, null, toNodeShortName, toNodeLabel, level,
                exchangeId, correlationExchangeId, breadcrumbId, false, false, data);
        if ((first || last) && fromRouteId != null) {
            Route route = camelContext.getRoute(fromRouteId);
            if (route != null && route.getConsumer() != null) {
                Endpoint ep = route.getConsumer().getEndpoint();
                String endpointUri = ep.getEndpointUri();
                event.setEndpointUri(endpointUri);
                event.setRemoteEndpoint(ep.isRemote());
                if ((endpointUri != null && endpointUri.startsWith("stub:"))
                        || "StubEndpoint".equals(ep.getClass().getSimpleName())) {
                    event.setStubEndpoint(true);
                }
            }
        }
        // synthetic events are snapshots, mark done immediately so elapsed doesn't keep growing
        event.doneProcessing();
        traceEvent(event);
    }

    @Override
    public void traceEvent(BacklogTracerEventMessage event) {
        // special in standby mode we allow using tracer to capture latest tracing data for
        // enriched message history
        boolean history = (enabled || standby) && camelContext.isMessageHistory();
        if (!history && !enabled) {
            return;
        }

        // handle capturing events for last full completed exchange (aka replay)
        if (camelContext.isMessageHistory()) {
            // synchronized to prevent race conditions when multiple threads (e.g. timer thread
            // and Kafka consumer threads) call traceEvent concurrently — the peek/offer/addAll/clear
            // sequence must be atomic to avoid dropping events or corrupting the queue state
            synchronized (historyLock) {
                var head = provisionalHistoryQueue.peek();
                String bid = null;
                String tid = null;
                if (head != null) {
                    bid = head.getBreadcrumbId();
                    tid = head.getExchangeId();
                }
                // correlate by breadcrumb ID when available (links exchanges across broker boundaries)
                // fallback to exchange ID / correlation ID matching when breadcrumb is not set
                boolean match;
                if (bid != null && event.getBreadcrumbId() != null) {
                    // also the same exchange with another breadcrumb, as a route can set its own breadcrumb
                    match = bid.equals(event.getBreadcrumbId()) || (tid != null && tid.equals(event.getExchangeId()));
                } else {
                    match = tid == null || tid.equals(event.getExchangeId())
                            || tid.equals(event.getCorrelationExchangeId());
                }
                // check if this event continues a previously completed breadcrumb flow
                // (e.g. a downstream route connected via Kafka/SEDA that starts after the originating route finished)
                boolean appendMode = false;
                if (head == null && event.getBreadcrumbId() != null
                        && event.getBreadcrumbId().equals(lastCompletedBreadcrumbId)) {
                    appendMode = true;
                } else if (head != null && event.getBreadcrumbId() != null
                        && event.getBreadcrumbId().equals(lastCompletedBreadcrumbId)
                        && head.getBreadcrumbId() != null
                        && head.getBreadcrumbId().equals(lastCompletedBreadcrumbId)) {
                    appendMode = true;
                }
                // only the start of an exchange (not the input of a sub-route) may begin a new history: an exchange
                // already in flight cannot be captured from its start, and if its last event claimed the queue then
                // nothing would ever complete it, so the history would stop updating
                if (head == null && !appendMode && !isExchangeStart(event)) {
                    match = false;
                }
                if (match || appendMode) {
                    boolean added = provisionalHistoryQueue.offer(event);
                    boolean original
                            = head != null && event.getRouteId() != null && event.getRouteId().equals(head.getRouteId());
                    // in append mode the earlier events of a downstream route may already have been merged when the
                    // originating route finished, so its last event can arrive on an empty provisional queue (or behind
                    // the events of another branch): always merge when a downstream route is finished
                    if (event.isLast() && (original || appendMode)) {
                        if (appendMode) {
                            // downstream route finished: merge into existing complete history
                            completeHistoryQueue.addAll(provisionalHistoryQueue);
                            if (!added) {
                                completeHistoryQueue.add(event);
                            }
                        } else {
                            // originating route finished: replace complete history
                            completeHistoryQueue.clear();
                            completeHistoryQueue.addAll(provisionalHistoryQueue);
                            if (!added) {
                                completeHistoryQueue.add(event);
                            }
                            lastCompletedBreadcrumbId = event.getBreadcrumbId();
                        }
                        provisionalHistoryQueue.clear();
                    }
                } else if (lastCompletedBreadcrumbId != null && event.getBreadcrumbId() != null
                        && event.getBreadcrumbId().equals(lastCompletedBreadcrumbId)) {
                    // late-arriving event from a downstream route (e.g. second branch of a multicast via Kafka/SEDA)
                    // that arrived after the provisional queue was claimed by a new exchange
                    completeHistoryQueue.add(event);
                }
            }
        }

        if (!enabled) {
            return;
        }

        // pre-drain to make space
        drain(false);

        boolean added = false;
        while (!added) {
            try {
                added = queue.add(event);
            } catch (IllegalStateException e) {
                drain(true);
            }
        }
    }

    /**
     * Whether the event is the start of an exchange: the first event of the route the exchange came from, and not the
     * input of a sub-route it was sent to, unless the tracer does not trace the route the exchange came from.
     */
    private static boolean isExchangeStart(BacklogTracerEventMessage event) {
        if (!event.isFirst()) {
            return false;
        }
        return event.getFromRouteId() == null || event.getFromRouteId().equals(event.getRouteId())
                || (event instanceof DefaultBacklogTracerEventMessage dem && dem.isFromUntracedRoute());
    }

    /**
     * Whether the tracer traces the route with the given id: not a rest or template route it skips, and matching the
     * trace pattern. The trace filter is not checked: it only looks at the exchange, which already passed it to be
     * traced in the current route. A route that cannot be found is considered not traced.
     */
    public boolean isRouteTraced(String routeId) {
        Route route = camelContext.getRoute(routeId);
        if (route == null || !(route.getRoute() instanceof NamedRoute definition)) {
            return false;
        }
        if ((definition.isCreatedFromRest() && !traceRests) || (definition.isCreatedFromTemplate() && !traceTemplates)) {
            return false;
        }
        if (definition.getInput() == null) {
            return false;
        }
        TracePatternHolder ph = tracePatternHolder;
        return ph == null || shouldTracePattern(definition.getInput(), ph.patterns());
    }

    private void drain(boolean force) {
        if (force) {
            queue.poll();
        } else {
            int drain = queue.size() - backlogSize + 1;
            if (drain > 0) {
                for (int i = 0; i < drain; i++) {
                    queue.poll();
                }
            }
        }
    }

    private boolean shouldTraceFilter(Exchange exchange, Predicate predicate) {
        try {
            return predicate.matches(exchange);
        } catch (Exception e) {
            // a trace filter that cannot be evaluated must not fail the exchange
            LOG.debug("Error evaluating trace filter on exchange: {} due to: {}. The exchange is not traced.",
                    exchange.getExchangeId(), e.getMessage(), e);
            return false;
        }
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        try {
            if (enabled) {
                camelContext.getCamelContextExtension().addSendHook(sendHook);
            } else {
                camelContext.getCamelContextExtension().removeSendHook(sendHook);
            }
        } catch (UnsupportedOperationException e) {
            // a CamelContext without send hooks: the calls to external systems are not in the traces
        }
    }

    @Override
    public boolean isStandby() {
        return standby;
    }

    @Override
    public void setStandby(boolean standby) {
        this.standby = standby;
    }

    @Override
    public int getBacklogSize() {
        return backlogSize;
    }

    @Override
    public void setBacklogSize(int backlogSize) {
        if (backlogSize <= 0) {
            throw new IllegalArgumentException("The backlog size must be a positive number, was: " + backlogSize);
        }
        if (backlogSize > MAX_BACKLOG_SIZE) {
            throw new IllegalArgumentException(
                    "The backlog size cannot be greater than the max size of " + MAX_BACKLOG_SIZE + ", was: " + backlogSize);
        }
        this.backlogSize = backlogSize;
    }

    @Override
    public boolean isRemoveOnDump() {
        return removeOnDump;
    }

    @Override
    public void setRemoveOnDump(boolean removeOnDump) {
        this.removeOnDump = removeOnDump;
    }

    @Override
    public int getBodyMaxChars() {
        return bodyMaxChars;
    }

    @Override
    public void setBodyMaxChars(int bodyMaxChars) {
        this.bodyMaxChars = bodyMaxChars;
    }

    @Override
    public boolean isBodyIncludeStreams() {
        return bodyIncludeStreams;
    }

    @Override
    public void setBodyIncludeStreams(boolean bodyIncludeStreams) {
        this.bodyIncludeStreams = bodyIncludeStreams;
    }

    @Override
    public boolean isBodyIncludeFiles() {
        return bodyIncludeFiles;
    }

    @Override
    public void setBodyIncludeFiles(boolean bodyIncludeFiles) {
        this.bodyIncludeFiles = bodyIncludeFiles;
    }

    @Override
    public boolean isIncludeExchangeProperties() {
        return includeExchangeProperties;
    }

    @Override
    public void setIncludeExchangeProperties(boolean includeExchangeProperties) {
        this.includeExchangeProperties = includeExchangeProperties;
    }

    @Override
    public boolean isIncludeExchangeVariables() {
        return includeExchangeVariables;
    }

    @Override
    public void setIncludeExchangeVariables(boolean includeExchangeVariables) {
        this.includeExchangeVariables = includeExchangeVariables;
    }

    @Override
    public boolean isIncludeAttachments() {
        return includeAttachments;
    }

    @Override
    public void setIncludeAttachments(boolean includeAttachments) {
        this.includeAttachments = includeAttachments;
    }

    @Override
    public boolean isIncludeException() {
        return includeException;
    }

    @Override
    public void setIncludeException(boolean includeException) {
        this.includeException = includeException;
    }

    @Override
    public boolean isTraceRests() {
        return traceRests;
    }

    public void setTraceRests(boolean traceRests) {
        this.traceRests = traceRests;
    }

    public boolean isTraceTemplates() {
        return traceTemplates;
    }

    public void setTraceTemplates(boolean traceTemplates) {
        this.traceTemplates = traceTemplates;
    }

    @Override
    public String getTracePattern() {
        TracePatternHolder ph = tracePatternHolder;
        return ph != null ? ph.tracePattern() : null;
    }

    @Override
    public void setTracePattern(String tracePattern) {
        if (tracePattern != null) {
            // the pattern can have multiple nodes separated by comma
            this.tracePatternHolder = new TracePatternHolder(tracePattern, tracePattern.split(","));
        } else {
            this.tracePatternHolder = null;
        }
    }

    @Override
    public String getTraceFilter() {
        TraceFilterHolder fh = traceFilterHolder;
        return fh != null ? fh.traceFilter() : null;
    }

    @Override
    public void setTraceFilter(String filter) {
        if (filter != null) {
            // a language name as prefix (such as jq:.foo), otherwise simple language (which may also contain a colon
            // such as ${header.foo} == 'a:b' or ${date:now})
            Predicate p = null;
            String name = StringHelper.before(filter, ":");
            if (name != null && LANGUAGE_NAME.matcher(name).matches()) {
                Language language = null;
                try {
                    language = camelContext.resolveLanguage(name);
                } catch (NoSuchLanguageException e) {
                    // not a language, so its a simple predicate
                }
                if (language != null) {
                    p = language.createPredicate(StringHelper.after(filter, ":"));
                }
            }
            if (p == null) {
                // use simple language by default
                p = simple.createPredicate(filter);
            }
            this.traceFilterHolder = new TraceFilterHolder(filter, p);
        } else {
            this.traceFilterHolder = null;
        }
    }

    @Override
    public long getTraceCounter() {
        return traceCounter.get();
    }

    @Override
    public long getQueueSize() {
        return queue.size();
    }

    @Override
    public void resetTraceCounter() {
        traceCounter.set(0);
    }

    @Override
    public Collection<BacklogTracerEventMessage> getAllTracedMessages() {
        return Collections.unmodifiableCollection(queue);
    }

    public Collection<BacklogTracerEventMessage> getLatestMessageHistory() {
        return Collections.unmodifiableCollection(completeHistoryQueue);
    }

    public List<BacklogTracerEventMessage> dumpTracedMessages(String nodeId) {
        List<BacklogTracerEventMessage> answer = new ArrayList<>();
        if (nodeId != null) {
            for (BacklogTracerEventMessage message : queue) {
                if (nodeId.equals(message.getToNode()) || nodeId.equals(message.getRouteId())) {
                    answer.add(message);
                }
            }
        }

        if (isRemoveOnDump()) {
            queue.removeAll(answer);
        }

        return answer;
    }

    @Override
    public String dumpTracedMessagesAsXml(String nodeId) {
        List<BacklogTracerEventMessage> events = dumpTracedMessages(nodeId);
        return wrapAroundRootTag(events);
    }

    @Override
    public String dumpLatestMessageHistoryAsXml() {
        List<BacklogTracerEventMessage> events = dumpLatestMessageHistory();
        return wrapAroundRootTag(events);
    }

    @Override
    public String dumpTracedMessagesAsJSon(String nodeId) {
        List<BacklogTracerEventMessage> events = dumpTracedMessages(nodeId);

        JsonObject root = new JsonObject();
        JsonArray arr = new JsonArray();
        root.put("traces", arr);
        for (BacklogTracerEventMessage event : events) {
            arr.add(event.asJSon());
        }
        return Jsoner.prettyPrint(root.toJson());
    }

    @Override
    public String dumpLatestMessageHistoryAsJSon() {
        List<BacklogTracerEventMessage> events = dumpLatestMessageHistory();

        JsonObject root = new JsonObject();
        JsonArray arr = new JsonArray();
        root.put("traces", arr);
        for (BacklogTracerEventMessage event : events) {
            arr.add(event.asJSon());
        }
        return Jsoner.prettyPrint(root.toJson());
    }

    @Override
    public List<BacklogTracerEventMessage> dumpAllTracedMessages() {
        List<BacklogTracerEventMessage> answer = new ArrayList<>(queue);
        if (isRemoveOnDump()) {
            queue.clear();
        }
        return answer;
    }

    @Override
    public List<BacklogTracerEventMessage> dumpLatestMessageHistory() {
        List<BacklogTracerEventMessage> answer = new ArrayList<>(completeHistoryQueue);
        if (isRemoveOnDump()) {
            completeHistoryQueue.clear();
        }
        return answer;
    }

    @Override
    public String dumpAllTracedMessagesAsXml() {
        List<BacklogTracerEventMessage> events = dumpAllTracedMessages();
        return wrapAroundRootTag(events);
    }

    private static String wrapAroundRootTag(List<BacklogTracerEventMessage> events) {
        StringBuilder sb = new StringBuilder(512);
        sb.append("<").append(BacklogTracerEventMessage.ROOT_TAG).append("s>");
        for (BacklogTracerEventMessage event : events) {
            sb.append("\n").append(event.toXml(2));
        }
        sb.append("\n</").append(BacklogTracerEventMessage.ROOT_TAG).append("s>");
        return sb.toString();
    }

    @Override
    public String dumpAllTracedMessagesAsJSon() {
        List<BacklogTracerEventMessage> events = dumpAllTracedMessages();

        JsonObject root = new JsonObject();
        JsonArray arr = new JsonArray();
        root.put("traces", arr);
        for (BacklogTracerEventMessage event : events) {
            arr.add(event.asJSon());
        }
        return Jsoner.prettyPrint(root.toJson());
    }

    @Override
    public void clear() {
        queue.clear();
        completeHistoryQueue.clear();
        provisionalHistoryQueue.clear();
    }

    @Override
    public long incrementTraceCounter() {
        return traceCounter.incrementAndGet();
    }

    @Override
    protected void doStop() throws Exception {
        clear();
    }
}
