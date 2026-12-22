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

import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.LoggingLevel;
import org.apache.camel.MessageHistory;
import org.apache.camel.NamedNode;
import org.apache.camel.NamedRoute;
import org.apache.camel.NoTypeConversionAvailableException;
import org.apache.camel.Predicate;
import org.apache.camel.Processor;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.BacklogDebugger;
import org.apache.camel.spi.BacklogTracerEventMessage;
import org.apache.camel.spi.CamelEvent;
import org.apache.camel.spi.CamelEvent.ExchangeCompletedEvent;
import org.apache.camel.spi.CamelEvent.ExchangeEvent;
import org.apache.camel.spi.CamelLogger;
import org.apache.camel.spi.Condition;
import org.apache.camel.spi.Debugger;
import org.apache.camel.spi.ShutdownPrepared;
import org.apache.camel.support.BreakpointSupport;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.LoggerHelper;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.StopWatch;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.json.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class DefaultBacklogDebugger extends ServiceSupport implements BacklogDebugger, ShutdownPrepared {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultBacklogDebugger.class);

    private volatile long fallbackTimeout = 300;
    private final CamelContext camelContext;
    private LoggingLevel loggingLevel = LoggingLevel.INFO;
    private final CamelLogger logger = new CamelLogger(LOG, loggingLevel);
    private final AtomicBoolean enabled = new AtomicBoolean();
    private final AtomicBoolean standby = new AtomicBoolean();
    private final AtomicLong debugCounter = new AtomicLong();
    private final Debugger debugger;
    private final ConcurrentMap<String, NodeBreakpoint> breakpoints = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, SuspendedExchange> suspendedBreakpoints = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, BacklogTracerEventMessage> suspendedBreakpointMessages = new ConcurrentHashMap<>();

    private final AtomicReference<CountDownLatch> suspend = new AtomicReference<>();
    // changed by the threads of the debugger client and of the exchanges
    private final Deque<String> singleStepExchangeId = new ConcurrentLinkedDeque<>();
    private final AtomicBoolean stepOverMode = new AtomicBoolean();
    private final AtomicBoolean skipOverMode = new AtomicBoolean();

    private boolean suspendMode;
    private String initialBreakpoints;
    private volatile boolean singleStepIncludeStartEnd;
    private volatile String debugTemplates = "none";
    private volatile int bodyMaxChars = 32 * 1024;
    private volatile boolean bodyIncludeStreams;
    private volatile boolean bodyIncludeFiles = true;
    private volatile boolean includeExchangeProperties = true;
    private volatile boolean includeExchangeVariables = true;
    private volatile boolean includeAttachments = true;
    private volatile boolean includeException = true;

    /**
     * An {@link Exchange} suspended at a breakpoint.
     */
    private static final class SuspendedExchange {

        private final Exchange exchange;
        private final CountDownLatch latch;
        private final StopWatch watch;

        private SuspendedExchange(Exchange exchange) {
            this.exchange = exchange;
            this.latch = new CountDownLatch(1);
            this.watch = new StopWatch();
        }

        public Exchange getExchange() {
            return exchange;
        }

        public void continueExchange() {
            exchange.setProperty(ExchangePropertyKey.DEBUGGER_SELF_TIME, watch.taken());
            latch.countDown();
        }

        public boolean awaitExchange(long timeout) throws InterruptedException {
            return latch.await(timeout, TimeUnit.SECONDS);
        }

        /**
         * Waits (for another exchange) until this exchange continues, or the given time in nanoseconds elapsed.
         */
        public void awaitContinue(long nanos) throws InterruptedException {
            latch.await(nanos, TimeUnit.NANOSECONDS);
        }
    }

    /**
     * Constructs a {@code BacklogDebugger} with the given parameters.
     *
     * @param camelContext the camel context
     * @param suspendMode  Indicates whether the <i>suspend mode</i> is enabled or not. If {@code true} the message
     *                     processing is immediately suspended until the {@link #attach()} is called.
     */
    private DefaultBacklogDebugger(CamelContext camelContext, boolean suspendMode) {
        this.camelContext = camelContext;
        this.debugger = new DefaultDebugger(camelContext);
        this.suspendMode = suspendMode;
        detach();
    }

    /**
     * Creates a new backlog debugger.
     * <p>
     * In case the environment variable {@link #SUSPEND_MODE_ENV_VAR_NAME} or the system property
     * {@link #SUSPEND_MODE_SYSTEM_PROP_NAME} has been set to {@code true}, the message processing is directly
     * suspended.
     *
     * @param  context Camel context
     * @return         a new backlog debugger
     */
    public static BacklogDebugger createDebugger(CamelContext context) {
        // must enable source location so debugger tooling knows to map breakpoints to source code
        context.setSourceLocationEnabled(true);
        // must enable message history for debugger to capture more details
        context.setMessageHistory(true);

        DefaultBacklogDebugger answer = new DefaultBacklogDebugger(context, resolveSuspendMode());
        answer.setStandby(context.isDebugStandby());
        return answer;
    }

    /**
     * A helper method to return the BacklogDebugger instance if one is enabled
     *
     * @return the backlog debugger or null if none can be found
     */
    public static BacklogDebugger getBacklogDebugger(CamelContext context) {
        return context.hasService(DefaultBacklogDebugger.class);
    }

    @Override
    public String getInitialBreakpoints() {
        return initialBreakpoints;
    }

    @Override
    public void setInitialBreakpoints(String initialBreakpoints) {
        this.initialBreakpoints = initialBreakpoints;
    }

    @Override
    public String getLoggingLevel() {
        return loggingLevel.name();
    }

    @Override
    public void setLoggingLevel(String level) {
        loggingLevel = LoggingLevel.valueOf(level);
        logger.setLevel(loggingLevel);
    }

    @Override
    public void enableDebugger() {
        logger.log("Enabling Camel debugger");
        try {
            ServiceHelper.startService(debugger);
            enabled.set(true);
        } catch (Exception e) {
            throw RuntimeCamelException.wrapRuntimeCamelException(e);
        }
    }

    @Override
    public void disableDebugger() {
        logger.log("Disabling Camel debugger");
        try {
            enabled.set(false);
            ServiceHelper.stopService(debugger);
        } catch (Exception e) {
            // ignore
        }
        clearBreakpoints();
    }

    @Override
    public void setEnabled(boolean enabled) {
        this.enabled.set(enabled);
    }

    @Override
    public boolean isEnabled() {
        return enabled.get();
    }

    @Override
    public boolean isStandby() {
        return standby.get();
    }

    @Override
    public void setStandby(boolean standby) {
        this.standby.set(standby);
    }

    @Override
    public boolean hasBreakpoint(String nodeId) {
        return breakpoints.containsKey(nodeId);
    }

    @Override
    public void setSuspendMode(boolean suspendMode) {
        boolean changed = this.suspendMode != suspendMode;
        this.suspendMode = suspendMode;
        if (changed) {
            if (suspendMode) {
                // wait for a debugger to attach (as when suspend mode is set from the environment)
                detach();
            } else {
                // do not keep messages waiting for a debugger that is no longer expected
                resumeMessageProcessing();
            }
        }
    }

    @Override
    public boolean isSuspendMode() {
        return suspendMode;
    }

    @Override
    public boolean isSingleStepMode() {
        return !singleStepExchangeId.isEmpty();
    }

    @Override
    public void attach() {
        if (suspendMode) {
            logger.log("A debugger has been attached");
            resumeMessageProcessing();
        }
    }

    @Override
    public void detach() {
        if (suspendMode) {
            logger.log("Waiting for a debugger to attach");
            suspendMessageProcessing();
        }
    }

    @Override
    public void prepareShutdown(boolean suspendOnly, boolean forced) {
        logger.log("Preparing debugger for shutdown");
        // camel is being shutdown so if we are suspended during debugging
        // then turn this off so messages can finish processing
        suspendMode = false;
        resumeMessageProcessing();
    }

    /**
     * Resolves the value of the flag indicating whether the {@code BacklogDebugger} should suspend processing the
     * messages and wait for a debugger to attach or not.
     *
     * @return the value of the environment variable {@link #SUSPEND_MODE_ENV_VAR_NAME} if it has been set, otherwise
     *         the value of the system property {@link #SUSPEND_MODE_SYSTEM_PROP_NAME}, {@code false} by default.
     */
    private static boolean resolveSuspendMode() {
        final String value = IOHelper.lookupEnvironmentVariable(SUSPEND_MODE_ENV_VAR_NAME);
        return value == null ? Boolean.getBoolean(SUSPEND_MODE_SYSTEM_PROP_NAME) : Boolean.parseBoolean(value);
    }

    /**
     * Suspend the current thread if the <i>suspend mode</i> is enabled as long as the method {@link #attach()} is not
     * called. Do nothing otherwise.
     */
    private void suspendIfNeeded() {
        final CountDownLatch countDownLatch = suspend.get();
        if (countDownLatch != null) {
            try {
                countDownLatch.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Make Camel suspend processing incoming messages.
     */
    private void suspendMessageProcessing() {
        suspend.compareAndSet(null, new CountDownLatch(1));
    }

    /**
     * Resume the processing of the incoming messages.
     */
    private void resumeMessageProcessing() {
        for (;;) {
            final CountDownLatch countDownLatch = suspend.get();
            if (countDownLatch == null) {
                break;
            } else if (suspend.compareAndSet(countDownLatch, null)) {
                countDownLatch.countDown();
            }
        }
    }

    @Override
    public void addBreakpoint(String nodeId) {
        NodeBreakpoint breakpoint = breakpoints.get(nodeId);
        if (breakpoint == null) {
            logger.log("Adding breakpoint " + nodeId);
            breakpoint = new NodeBreakpoint(nodeId, null);
            breakpoints.put(nodeId, breakpoint);
            debugger.addBreakpoint(breakpoint, breakpoint);
        } else {
            breakpoint.setCondition(null);
        }
    }

    @Override
    public void addConditionalBreakpoint(String nodeId, String language, String predicate) {
        Predicate condition = camelContext.resolveLanguage(language).createPredicate(predicate);
        NodeBreakpoint breakpoint = breakpoints.get(nodeId);
        if (breakpoint == null) {
            logger.log("Adding conditional breakpoint " + nodeId + " [" + predicate + "]");
            breakpoint = new NodeBreakpoint(nodeId, condition);
            breakpoints.put(nodeId, breakpoint);
            debugger.addBreakpoint(breakpoint, breakpoint);
        } else if (breakpoint.getCondition() == null) {
            logger.log("Updating to conditional breakpoint " + nodeId + " [" + predicate + "]");
            debugger.removeBreakpoint(breakpoint);
            breakpoint.setCondition(condition);
            breakpoints.put(nodeId, breakpoint);
            debugger.addBreakpoint(breakpoint, breakpoint);
        } else {
            logger.log("Updating conditional breakpoint " + nodeId + " [" + predicate + "]");
            breakpoint.setCondition(condition);
        }
    }

    @Override
    public void removeBreakpoint(String nodeId) {
        logger.log("Removing breakpoint " + nodeId);
        // when removing a break point then ensure latches is cleared and counted down so we wont have hanging threads
        suspendedBreakpointMessages.remove(nodeId);
        SuspendedExchange se = suspendedBreakpoints.remove(nodeId);
        NodeBreakpoint breakpoint = breakpoints.remove(nodeId);
        if (breakpoint != null) {
            debugger.removeBreakpoint(breakpoint);
        }
        if (se != null) {
            se.continueExchange();
        }
    }

    @Override
    public void removeAllBreakpoints() {
        // stop single stepping
        singleStepExchangeId.clear();

        // all breakpoints (not only those that have a suspended exchange), and the suspended exchanges
        Set<String> nodeIds = new LinkedHashSet<>(breakpoints.keySet());
        nodeIds.addAll(getSuspendedBreakpointNodeIds());
        for (String nodeId : nodeIds) {
            removeBreakpoint(nodeId);
        }
    }

    @Override
    public Set<String> getBreakpoints() {
        return new LinkedHashSet<>(breakpoints.keySet());
    }

    @Override
    public void resumeBreakpoint(String nodeId) {
        resumeBreakpoint(nodeId, false);
    }

    @Override
    public void resumeBreakpoint(String nodeId, boolean stepMode) {
        logger.log("Resume breakpoint " + nodeId);

        if (!stepMode && !singleStepExchangeId.isEmpty()) {
            singleStepExchangeId.forEach(debugger::stopSingleStepExchange);
            singleStepExchangeId.clear();
        }

        // remember to remove the dumped message as its no longer in need
        suspendedBreakpointMessages.remove(nodeId);
        SuspendedExchange se = suspendedBreakpoints.remove(nodeId);
        if (se != null) {
            se.continueExchange();
        }
    }

    @Override
    public void setMessageBodyOnBreakpoint(String nodeId, Object body) {
        SuspendedExchange se = suspendedBreakpoints.get(nodeId);
        if (se != null) {
            boolean remove = body == null;
            if (remove) {
                removeMessageBodyOnBreakpoint(nodeId);
            } else {
                Class<?> oldType = se.getExchange().getMessage().getBody() == null
                        ? null : se.getExchange().getMessage().getBody().getClass();
                setMessageBodyOnBreakpoint(nodeId, body, oldType);
            }
        }
    }

    @Override
    public void setMessageBodyOnBreakpoint(String nodeId, Object body, Class<?> type) {
        SuspendedExchange se = suspendedBreakpoints.get(nodeId);
        if (se != null) {
            boolean remove = body == null;
            if (remove) {
                removeMessageBodyOnBreakpoint(nodeId);
            } else {
                logger.log(String.format("Breakpoint at node %s is updating message body on exchangeId: %s with new body: %s",
                        nodeId, se.getExchange().getExchangeId(), body));
                // preserve type
                if (type == null) {
                    se.getExchange().getMessage().setBody(body);
                } else {
                    se.getExchange().getMessage().setBody(body, type);
                }
                refreshBacklogTracerEventMessage(nodeId, se);
            }
        }
    }

    @Override
    public void removeMessageBodyOnBreakpoint(String nodeId) {
        SuspendedExchange se = suspendedBreakpoints.get(nodeId);
        if (se != null) {
            logger.log(String.format("Breakpoint at node %s is removing message body on exchangeId: %s", nodeId,
                    se.getExchange().getExchangeId()));
            se.getExchange().getMessage().setBody(null);
            refreshBacklogTracerEventMessage(nodeId, se);
        }
    }

    @Override
    public void setMessageHeaderOnBreakpoint(String nodeId, String headerName, Object value)
            throws NoTypeConversionAvailableException {
        SuspendedExchange se = suspendedBreakpoints.get(nodeId);
        if (se != null) {
            Class<?> oldType = se.getExchange().getMessage().getHeader(headerName) == null
                    ? null : se.getExchange().getMessage().getHeader(headerName).getClass();
            setMessageHeaderOnBreakpoint(nodeId, headerName, value, oldType);
        }
    }

    @Override
    public void setMessageHeaderOnBreakpoint(String nodeId, String headerName, Object value, Class<?> type)
            throws NoTypeConversionAvailableException {
        SuspendedExchange se = suspendedBreakpoints.get(nodeId);
        if (se != null) {
            logger.log("Breakpoint at node " + nodeId + " is updating message header on exchangeId: "
                       + se.getExchange().getExchangeId() + " with key: " + headerName + " and value: " + value);
            if (type == null) {
                se.getExchange().getMessage().setHeader(headerName, value);
            } else {
                Object convertedValue
                        = se.getExchange().getContext().getTypeConverter().mandatoryConvertTo(type, se.getExchange(), value);
                se.getExchange().getMessage().setHeader(headerName, convertedValue);
            }
            refreshBacklogTracerEventMessage(nodeId, se);
        }
    }

    @Override
    public void setExchangePropertyOnBreakpoint(String nodeId, String exchangePropertyName, Object value)
            throws NoTypeConversionAvailableException {
        SuspendedExchange se = suspendedBreakpoints.get(nodeId);
        if (se != null) {
            Object oldValue = se.getExchange().getProperty(exchangePropertyName);
            Class<?> oldType = oldValue == null ? null : oldValue.getClass();
            setExchangePropertyOnBreakpoint(nodeId, exchangePropertyName, value, oldType);
        }
    }

    @Override
    public void setExchangePropertyOnBreakpoint(String nodeId, String exchangePropertyName, Object value, Class<?> type)
            throws NoTypeConversionAvailableException {
        SuspendedExchange se = suspendedBreakpoints.get(nodeId);
        if (se != null) {
            logger.log("Breakpoint at node " + nodeId + " is updating exchange property on exchangeId: "
                       + se.getExchange().getExchangeId() + " with key: " + exchangePropertyName + " and value: " + value);
            if (type == null) {
                se.getExchange().setProperty(exchangePropertyName, value);
            } else {
                Object convertedValue
                        = se.getExchange().getContext().getTypeConverter().mandatoryConvertTo(type, se.getExchange(), value);
                se.getExchange().setProperty(exchangePropertyName, convertedValue);
            }
            refreshBacklogTracerEventMessage(nodeId, se);
        }
    }

    @Override
    public void removeExchangePropertyOnBreakpoint(String nodeId, String exchangePropertyName) {
        SuspendedExchange se = suspendedBreakpoints.get(nodeId);
        if (se != null) {
            logger.log("Breakpoint at node " + nodeId + " is removing exchange property on exchangeId: "
                       + se.getExchange().getExchangeId() + " with key: " + exchangePropertyName);
            se.getExchange().removeProperty(exchangePropertyName);
            refreshBacklogTracerEventMessage(nodeId, se);
        }
    }

    @Override
    public void setExchangeVariableOnBreakpoint(String nodeId, String variableName, Object value)
            throws NoTypeConversionAvailableException {
        SuspendedExchange se = suspendedBreakpoints.get(nodeId);
        if (se != null) {
            Object oldValue = se.getExchange().getVariable(variableName);
            Class<?> oldType = oldValue == null ? null : oldValue.getClass();
            setExchangeVariableOnBreakpoint(nodeId, variableName, value, oldType);
        }
    }

    @Override
    public void setExchangeVariableOnBreakpoint(String nodeId, String variableName, Object value, Class<?> type)
            throws NoTypeConversionAvailableException {
        SuspendedExchange se = suspendedBreakpoints.get(nodeId);
        if (se != null) {
            logger.log("Breakpoint at node " + nodeId + " is updating exchange variable on exchangeId: "
                       + se.getExchange().getExchangeId() + " with key: " + variableName + " and value: " + value);
            if (type == null) {
                se.getExchange().setVariable(variableName, value);
            } else {
                Object convertedValue
                        = se.getExchange().getContext().getTypeConverter().mandatoryConvertTo(type, se.getExchange(), value);
                se.getExchange().setVariable(variableName, convertedValue);
            }
            refreshBacklogTracerEventMessage(nodeId, se);
        }
    }

    @Override
    public void removeExchangeVariableOnBreakpoint(String nodeId, String variableName) {
        SuspendedExchange se = suspendedBreakpoints.get(nodeId);
        if (se != null) {
            logger.log("Breakpoint at node " + nodeId + " is removing variable on exchangeId: "
                       + se.getExchange().getExchangeId() + " with key: " + variableName);
            se.getExchange().removeVariable(variableName);
            refreshBacklogTracerEventMessage(nodeId, se);
        }
    }

    @Override
    public long getFallbackTimeout() {
        return fallbackTimeout;
    }

    @Override
    public void setFallbackTimeout(long fallbackTimeout) {
        this.fallbackTimeout = fallbackTimeout;
    }

    @Override
    public void removeMessageHeaderOnBreakpoint(String nodeId, String headerName) {
        SuspendedExchange se = suspendedBreakpoints.get(nodeId);
        if (se != null) {
            logger.log("Breakpoint at node " + nodeId + " is removing message header on exchangeId: "
                       + se.getExchange().getExchangeId() + " with header: " + headerName);
            se.getExchange().getMessage().removeHeader(headerName);
            refreshBacklogTracerEventMessage(nodeId, se);
        }
    }

    @Override
    public void resumeAll() {
        logger.log("Resume all");
        // stop single stepping
        singleStepExchangeId.clear();

        for (String node : getSuspendedBreakpointNodeIds()) {
            // remember to remove the dumped message as its no longer in need
            suspendedBreakpointMessages.remove(node);
            SuspendedExchange se = suspendedBreakpoints.remove(node);
            if (se != null) {
                se.continueExchange();
            }
        }
    }

    @Override
    public void stepBreakpoint() {
        // if we are already in single step mode, then infer stepping
        if (isSingleStepMode()) {
            logger.log("Step breakpoint is already in single step mode, so stepping instead.");
            step();
            // the step may let an exchange that waited for a node suspend there: it must not be stepped on as well
            return;
        }

        if (suspendedBreakpointMessages.size() != 1) {
            return;
        }

        BacklogTracerEventMessage msg = suspendedBreakpointMessages.values().iterator().next();
        if (msg != null) {
            String nodeId = msg.getToNode();
            NodeBreakpoint breakpoint = breakpoints.get(nodeId);
            if (breakpoint != null) {
                String tid = !singleStepExchangeId.isEmpty() ? singleStepExchangeId.peek() : null;
                if (tid == null || !tid.equals(msg.getExchangeId())) {
                    singleStepExchangeId.push(msg.getExchangeId());
                }
                if (debugger.startSingleStepExchange(msg.getExchangeId(), new StepBreakpoint())) {
                    // now resume
                    resumeBreakpoint(nodeId, true);
                }
            }
        }
    }

    @Override
    public void stepBreakpoint(String nodeId) {
        // if we are already in single step mode, then infer stepping
        if (isSingleStepMode()) {
            logger.log("Step breakpoint " + nodeId + " is already in single step mode, so stepping instead.");
            step();
            // the step may let an exchange that waited for a node suspend there: it must not be stepped on as well
            return;
        }

        logger.log("Step breakpoint " + nodeId);
        // we want to step current exchange to next
        BacklogTracerEventMessage msg = suspendedBreakpointMessages.get(nodeId);
        NodeBreakpoint breakpoint = breakpoints.get(nodeId);
        if (msg != null && breakpoint != null) {
            String tid = !singleStepExchangeId.isEmpty() ? singleStepExchangeId.peek() : null;
            if (tid == null || !tid.equals(msg.getExchangeId())) {
                singleStepExchangeId.push(msg.getExchangeId());
            }
            if (debugger.startSingleStepExchange(msg.getExchangeId(), new StepBreakpoint())) {
                // now resume
                resumeBreakpoint(nodeId, true);
            }
        }
    }

    @Override
    public void step() {
        for (String node : getSuspendedBreakpointNodeIds()) {
            // remember to remove the dumped message as its no longer in need
            suspendedBreakpointMessages.remove(node);
            SuspendedExchange se = suspendedBreakpoints.remove(node);
            if (se != null) {
                if (skipOverMode.get()) {
                    se.getExchange().setProperty(ExchangePropertyKey.SKIP_OVER, Boolean.TRUE);
                }
                se.continueExchange();
            }
        }
        skipOverMode.set(false);
    }

    @Override
    public void stepOver() {
        // step over is only in use when single stepping (it is reset by the next step), otherwise the debugger would
        // skip every breakpoint from now on
        if (isSingleStepMode()) {
            stepOverMode.set(true);
        }
        step();
    }

    @Override
    public void skipOver() {
        skipOverMode.set(true);
        step();
    }

    @Override
    public Set<String> getSuspendedBreakpointNodeIds() {
        return new LinkedHashSet<>(suspendedBreakpoints.keySet());
    }

    @Override
    public Set<String> getSuspendedExchangeIds() {
        if (suspendedBreakpoints.isEmpty()) {
            return Collections.EMPTY_SET;
        } else {
            return suspendedBreakpoints.values().stream()
                    .map(e -> e.getExchange().getExchangeId())
                    .collect(Collectors.toSet());
        }
    }

    @Override
    public Exchange getSuspendedExchange(String id) {
        SuspendedExchange suspendedExchange = suspendedBreakpoints.get(id);
        return suspendedExchange == null ? null : suspendedExchange.getExchange();
    }

    @Override
    public BacklogTracerEventMessage getSuspendedBreakpointMessage(String id) {
        return suspendedBreakpointMessages.get(id);
    }

    @Override
    public void disableBreakpoint(String nodeId) {
        logger.log("Disable breakpoint " + nodeId);
        NodeBreakpoint breakpoint = breakpoints.get(nodeId);
        if (breakpoint != null) {
            breakpoint.suspend();
        }
    }

    @Override
    public void enableBreakpoint(String nodeId) {
        logger.log("Enable breakpoint " + nodeId);
        NodeBreakpoint breakpoint = breakpoints.get(nodeId);
        if (breakpoint != null) {
            breakpoint.activate();
        }
    }

    @Override
    public boolean isSingleStepIncludeStartEnd() {
        return singleStepIncludeStartEnd;
    }

    @Override
    public void setSingleStepIncludeStartEnd(boolean singleStepIncludeStartEnd) {
        this.singleStepIncludeStartEnd = singleStepIncludeStartEnd;
    }

    @Override
    public String getDebugTemplates() {
        return debugTemplates;
    }

    @Override
    public void setDebugTemplates(String debugTemplates) {
        this.debugTemplates = debugTemplates;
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
    public String dumpTracedMessagesAsXml(String nodeId) {
        logger.log("Dump trace message from breakpoint " + nodeId);
        BacklogTracerEventMessage msg = suspendedBreakpointMessages.get(nodeId);
        if (msg == null) {
            return null;
        }
        return msg.toXml(0);
    }

    @Override
    public String dumpTracedMessagesAsJSon(String nodeId) {
        logger.log("Dump trace message from breakpoint " + nodeId);
        BacklogTracerEventMessage msg = suspendedBreakpointMessages.get(nodeId);
        if (msg == null) {
            return null;
        }
        return msg.toJSon(0);
    }

    @Override
    public long getDebugCounter() {
        return debugCounter.get();
    }

    @Override
    public void resetDebugCounter() {
        logger.log("Reset debug counter");
        debugCounter.set(0);
    }

    public StopWatch beforeProcess(Exchange exchange, Processor processor, NamedNode definition) {
        suspendIfNeeded();
        if (isEnabled() && !stepOverMode.get() && (hasBreakpoint(definition.getId()) || isSingleStepMode())) {
            StopWatch watch = new StopWatch();
            debugger.beforeProcess(exchange, processor, definition);
            return watch;
        }
        return null;
    }

    public void afterProcess(Exchange exchange, Processor processor, NamedNode definition, long timeTaken) {
        debugger.afterProcess(exchange, processor, definition, timeTaken);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (initialBreakpoints != null) {
            for (String b : initialBreakpoints.split(",")) {
                b = b.trim();
                if (!DefaultBacklogDebugger.BREAKPOINT_ALL_ROUTES.equals(b)) {
                    // BREAKPOINT_ALL_ROUTES are special and handled elsewhere
                    addBreakpoint(b);
                }
            }
        }
    }

    @Override
    protected void doStop() throws Exception {
        if (enabled.get()) {
            disableDebugger();
        }
        clearBreakpoints();
    }

    private void clearBreakpoints() {
        // make sure to clear state and latches is counted down, so we won't have hanging threads
        breakpoints.clear();
        for (SuspendedExchange se : suspendedBreakpoints.values()) {
            se.continueExchange();
        }
        suspendedBreakpoints.clear();
        suspendedBreakpointMessages.clear();
    }

    /**
     * Refresh the content of the existing backlog tracer event message corresponding to the given node id with the new
     * content of exchange.
     *
     * @param nodeId            the node id for the breakpoint
     * @param suspendedExchange the content of the new suspended exchange to use to refresh the backlog tracer event
     *                          message.
     */
    private void refreshBacklogTracerEventMessage(String nodeId, SuspendedExchange suspendedExchange) {
        suspendedBreakpointMessages.computeIfPresent(
                nodeId,
                (nId, message) -> new DefaultBacklogTracerEventMessage(
                        camelContext,
                        false, false, message.getUid(), message.getTimestamp(), message.getLocation(), message.getFromRouteId(),
                        message.getRouteId(),
                        message.getToNode(), message.getToNodeParentId(), message.getToNodeParentWhenId(),
                        message.getToNodeParentWhenLabel(),
                        message.getToNodeShortName(), message.getToNodeLabel(),
                        message.getToNodeLevel(), message.getExchangeId(), message.getCorrelationExchangeId(),
                        message.getBreadcrumbId(),
                        message.isRest(), message.isTemplate(),
                        dumpAsJSonObject(suspendedExchange.getExchange())));
    }

    /**
     * Whether the node is in a route created from a route template or Kamelet, which the debugger only stops in when
     * debugTemplates is custom or all.
     */
    private static boolean isTemplate(NamedNode definition) {
        NamedRoute route = CamelContextHelper.getRoute(definition);
        return route != null && route.isCreatedFromTemplate();
    }

    private JsonObject dumpAsJSonObject(Exchange exchange) {
        return MessageHelper.dumpAsJSonObject(exchange.getIn(), includeExchangeProperties, includeExchangeVariables,
                includeAttachments, true, true,
                isBodyIncludeStreams(), isBodyIncludeFiles(), getBodyMaxChars());
    }

    /**
     * Removes the message at the node if it is the message of the given exchange (another exchange may be suspended at
     * the node by now).
     */
    private void removeMessageOf(String nodeId, String exchangeId) {
        suspendedBreakpointMessages.computeIfPresent(nodeId, (k, m) -> exchangeId.equals(m.getExchangeId()) ? null : m);
    }

    /**
     * Represents a {@link org.apache.camel.spi.Breakpoint} that has a {@link Condition} on a specific node id.
     */
    private final class NodeBreakpoint extends BreakpointSupport implements Condition {

        private final String nodeId;
        private Predicate condition;

        private NodeBreakpoint(String nodeId, Predicate condition) {
            this.nodeId = nodeId;
            this.condition = condition;
        }

        public Predicate getCondition() {
            return condition;
        }

        public void setCondition(Predicate predicate) {
            this.condition = predicate;
        }

        @Override
        public void beforeProcess(Exchange exchange, Processor processor, NamedNode definition) {
            // store a copy of the message so we can see that from the debugger
            long timestamp = System.currentTimeMillis();
            String toNode = definition.getId();
            String toNodeParentId = definition.getParentId();
            String toNodeShortName = definition.getShortName();
            // avoid label is too large
            String toNodeLabel = StringHelper.limitLength(definition.getLabel(), 50, "...");
            String fromRouteId = exchange.getFromRouteId();
            String routeId = CamelContextHelper.getRouteId(definition);
            String exchangeId = exchange.getExchangeId();
            String correlationExchangeId = exchange.getProperty(ExchangePropertyKey.CORRELATION_ID, String.class);
            String breadcrumbId = ExchangeHelper.getBreadcrumbId(exchange);
            int level = definition.getLevel();
            long uid = debugCounter.incrementAndGet();
            String source = LoggerHelper.getLineNumberLoggerName(definition);
            boolean first = "from".equals(definition.getShortName());
            JsonObject data = dumpAsJSonObject(exchange);
            BacklogTracerEventMessage msg
                    = new DefaultBacklogTracerEventMessage(
                            camelContext,
                            first, false, uid, timestamp, source, fromRouteId, routeId, toNode, toNodeParentId, null, null,
                            toNodeShortName, toNodeLabel, level, exchangeId, correlationExchangeId, breadcrumbId,
                            false, isTemplate(definition), data);

            // suspend at this breakpoint, with the suspended exchange that matchProcess registered for this exchange:
            // the breakpoint may have been resumed before this exchange got here, and another exchange may be suspended
            // at this node by now, which this exchange must neither wait for nor replace in the debugger
            final SuspendedExchange se = suspendedBreakpoints.get(nodeId);
            if (se != null && se.getExchange() == exchange) {
                // publish the message only while this exchange is the one suspended at the node, in one step with the
                // check, as a resume and another exchange can come in between
                suspendedBreakpointMessages.compute(nodeId, (k, m) -> suspendedBreakpoints.get(k) == se ? msg : m);
                // now wait until we should continue
                logger.log(String.format("NodeBreakpoint at node %s is waiting to continue for exchangeId: %s", toNode,
                        exchangeId));
                try {
                    boolean hit = se.awaitExchange(fallbackTimeout);
                    // the message of this exchange only (a resume removes it already); by exchange id, as the debugger
                    // replaces the message when the body or a header is changed at the breakpoint
                    removeMessageOf(nodeId, exchangeId);
                    if (!hit) {
                        // remove breakpoint as it timed out (only the suspended exchange of this exchange: another
                        // exchange may be suspended at this node after a resume)
                        suspendedBreakpoints.remove(nodeId, se);
                        logger.log(
                                String.format("NodeBreakpoint at node %s timed out and is continued exchangeId: %s", toNode,
                                        exchangeId),
                                LoggingLevel.WARN);
                    } else {
                        logger.log(String.format("NodeBreakpoint at node %s is continued exchangeId: %s", toNode, exchangeId));
                    }
                } catch (InterruptedException e) {
                    // ignore
                    Thread.currentThread().interrupt();
                }
            }
        }

        @Override
        public boolean matchProcess(Exchange exchange, Processor processor, NamedNode definition, boolean before) {
            if (!before) {
                // after should not match for node breakpoints
                return false;
            }

            // must match node
            if (!nodeId.equals(definition.getId())) {
                return false;
            }

            // if condition then must match
            if (condition != null && !condition.matches(exchange)) {
                return false;
            }

            // we only want to break one exchange at a time, so if there is already a suspended breakpoint then do not match
            SuspendedExchange se = new SuspendedExchange(exchange);
            boolean existing = suspendedBreakpoints.putIfAbsent(nodeId, se) != null;
            return !existing;
        }

        @Override
        public boolean matchEvent(Exchange exchange, ExchangeEvent event) {
            return false;
        }
    }

    /**
     * Represents a {@link org.apache.camel.spi.Breakpoint} that is used during single step mode.
     */
    private final class StepBreakpoint extends BreakpointSupport implements Condition {

        @Override
        public void beforeProcess(Exchange exchange, Processor processor, NamedNode definition) {
            if (stepOverMode.get()) {
                // we are stepping over this
                return;
            }

            // store a copy of the message so we can see that from the debugger
            long timestamp = System.currentTimeMillis();
            String toNode = definition.getId();
            String toNodeParentId = definition.getParentId();
            String toNodeShortName = definition.getShortName();
            // avoid label is too large
            String toNodeLabel = StringHelper.limitLength(definition.getLabel(), 50, "...");
            String fromRouteId = exchange.getFromRouteId();
            String routeId = CamelContextHelper.getRouteId(definition);
            String exchangeId = exchange.getExchangeId();
            String correlationExchangeId = exchange.getProperty(ExchangePropertyKey.CORRELATION_ID, String.class);
            String breadcrumbId = ExchangeHelper.getBreadcrumbId(exchange);
            int level = definition.getLevel();
            long uid = debugCounter.incrementAndGet();
            String source = LoggerHelper.getLineNumberLoggerName(definition);
            JsonObject data = dumpAsJSonObject(exchange);
            BacklogTracerEventMessage msg
                    = new DefaultBacklogTracerEventMessage(
                            camelContext,
                            false, false, uid, timestamp, source, fromRouteId, routeId, toNode, toNodeParentId, null, null,
                            toNodeShortName, toNodeLabel, level,
                            exchangeId, correlationExchangeId, breadcrumbId,
                            false, isTemplate(definition), data);
            suspendStep(toNode, exchange, msg);
        }

        @Override
        public void afterProcess(Exchange exchange, Processor processor, NamedNode definition, long timeTaken) {
            stepOverMode.set(false);
            skipOverMode.set(false);
        }

        @Override
        public boolean matchProcess(Exchange exchange, Processor processor, NamedNode definition, boolean before) {
            // always match in step (both before and after)
            return true;
        }

        @Override
        public boolean matchEvent(Exchange exchange, ExchangeEvent event) {
            return event instanceof ExchangeCompletedEvent || event instanceof CamelEvent.ExchangeFailedEvent;
        }

        @Override
        public void onEvent(Exchange exchange, ExchangeEvent event, NamedNode definition) {
            if (event instanceof ExchangeCompletedEvent || event instanceof CamelEvent.ExchangeFailedEvent) {
                Throwable cause = null;
                if (event instanceof CamelEvent.ExchangeFailedEvent fe) {
                    cause = fe.getCause();
                }
                NamedRoute route = getOriginalRoute(exchange);
                String completedId = event.getExchange().getExchangeId();
                boolean completed = false;
                try {
                    String tid = !singleStepExchangeId.isEmpty() ? singleStepExchangeId.peek() : null;
                    if (!stepOverMode.get() && isSingleStepIncludeStartEnd() && completedId.equals(tid)) {
                        completed = true;
                        doCompleted(exchange, definition, route, cause);
                    }
                } finally {
                    singleStepExchangeId.remove(completedId);
                    if (singleStepExchangeId.isEmpty()) {
                        // a step over at the last step (or when the exchange failed) is done, as there is no next step
                        stepOverMode.set(false);
                    }
                    if (completed) {
                        logger.log("ExchangeId: " + completedId + " is completed, so exiting single step mode.");
                    }
                }
            }
        }

        /**
         * Suspends the single-stepped exchange at the node, and waits until it should continue. Another exchange may be
         * suspended at the node by a node breakpoint: the step then waits until that exchange is no longer suspended
         * there, as the debugger keeps one suspended exchange per node, and must not replace the other exchange. The
         * step can so wait up to twice the fallback timeout: for the node, then at the node.
         */
        private void suspendStep(String toNode, Exchange exchange, BacklogTracerEventMessage msg) {
            String exchangeId = exchange.getExchangeId();
            SuspendedExchange se = new SuspendedExchange(exchange);
            boolean registered = false;
            try {
                if (!awaitNode(toNode, se)) {
                    return;
                }
                registered = true;
                // publish the message only while this exchange is the one suspended at the node
                suspendedBreakpointMessages.compute(toNode, (k, m) -> suspendedBreakpoints.get(k) == se ? msg : m);

                // now wait until we should continue
                logger.log(
                        String.format("StepBreakpoint at node %s is waiting to continue for exchangeId: %s", toNode,
                                exchangeId));
                boolean hit = se.awaitExchange(fallbackTimeout);
                // a resume removes the message, then the suspended exchange: the message published above between
                // the two must not stay at the node (only the message of this exchange is removed)
                removeMessageOf(toNode, exchangeId);
                if (!hit) {
                    // remove breakpoint as it timed out (only the ones of this exchange)
                    suspendedBreakpoints.remove(toNode, se);
                    logger.log(
                            String.format("StepBreakpoint at node %s timed out and is continued exchangeId: %s", toNode,
                                    exchangeId),
                            LoggingLevel.WARN);
                } else {
                    logger.log(String.format("StepBreakpoint at node %s is continued exchangeId: %s", toNode,
                            exchangeId));
                }
            } catch (InterruptedException e) {
                if (registered) {
                    // the exchange continues: a later step to this node must not wait for it
                    removeMessageOf(toNode, exchangeId);
                    suspendedBreakpoints.remove(toNode, se);
                }
                Thread.currentThread().interrupt();
            }
        }

        /**
         * Registers the exchange as the one suspended at the node, after waiting (up to the fallback timeout) until no
         * other exchange is suspended there.
         *
         * @return {@code false} if the exchange should continue without suspending at the node: the wait timed out, or
         *         the exchange is no longer single-stepped (it was resumed while it waited, or the debugger was
         *         disabled)
         */
        private boolean awaitNode(String toNode, SuspendedExchange se) throws InterruptedException {
            String exchangeId = se.getExchange().getExchangeId();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(fallbackTimeout);
            boolean waited = false;
            SuspendedExchange other;
            while ((other = suspendedBreakpoints.putIfAbsent(toNode, se)) != null) {
                long left = deadline - System.nanoTime();
                if (left <= 0) {
                    logger.log(
                            String.format("StepBreakpoint at node %s timed out waiting for exchangeId: %s to continue,"
                                          + " and is continued exchangeId: %s",
                                    toNode, other.getExchange().getExchangeId(), exchangeId),
                            LoggingLevel.WARN);
                    return false;
                }
                if (!waited) {
                    waited = true;
                    logger.log(String.format("StepBreakpoint at node %s is waiting for exchangeId: %s suspended there,"
                                             + " before it suspends exchangeId: %s",
                            toNode, other.getExchange().getExchangeId(), exchangeId));
                }
                // until the other exchange continues, or checks again soon, as its breakpoint can time out and be
                // removed without a resume
                other.awaitContinue(Math.min(left, TimeUnit.MILLISECONDS.toNanos(100)));
            }
            if (waited && (!isEnabled() || !isSingleStepped(se.getExchange()))) {
                // the single step of this exchange ended while it waited (resumed, or the debugger was disabled)
                suspendedBreakpoints.remove(toNode, se);
                return false;
            }
            return true;
        }

        /**
         * Whether the exchange is still single-stepped: by its own id, or by the id of the exchange it was created from
         * (such as a split or multicast part), as the debugger also steps those.
         */
        private boolean isSingleStepped(Exchange exchange) {
            if (singleStepExchangeId.contains(exchange.getExchangeId())) {
                return true;
            }
            String id = exchange.getProperty(ExchangePropertyKey.CORRELATION_ID, String.class);
            return id != null && singleStepExchangeId.contains(id);
        }

        @SuppressWarnings("unchecked")
        private NamedRoute getOriginalRoute(Exchange exchange) {
            List<MessageHistory> list = exchange.getProperty(ExchangePropertyKey.MESSAGE_HISTORY, List.class);
            if (list != null) {
                for (MessageHistory h : list) {
                    NamedNode n = h.getNode();
                    NamedRoute nr = CamelContextHelper.getRoute(n);
                    if (nr != null) {
                        boolean skip = nr.isCreatedFromRest() || nr.isCreatedFromTemplate();
                        if (!skip) {
                            return nr;
                        }
                    }
                }
            }
            return null;
        }

        private void doCompleted(Exchange exchange, NamedNode definition, NamedRoute route, Throwable cause) {
            // create pseudo-last step in single step mode
            long timestamp = System.currentTimeMillis();
            String toNode = CamelContextHelper.getRouteId(definition);
            String toNodeParentId = definition.getParentId();
            String fromRouteId = exchange.getFromRouteId();
            String routeId = route != null ? route.getRouteId() : toNode;
            String exchangeId = exchange.getExchangeId();
            String correlationExchangeId = exchange.getProperty(ExchangePropertyKey.CORRELATION_ID, String.class);
            String breadcrumbId = ExchangeHelper.getBreadcrumbId(exchange);
            int level = definition.getLevel();
            long uid = debugCounter.incrementAndGet();
            String source = LoggerHelper.getLineNumberLoggerName(route != null ? route : definition);
            JsonObject data = dumpAsJSonObject(exchange);
            BacklogTracerEventMessage msg
                    = new DefaultBacklogTracerEventMessage(
                            camelContext,
                            false, true, uid, timestamp, source, fromRouteId, routeId, toNode, toNodeParentId,
                            null, null, null, null, level, exchangeId, correlationExchangeId, breadcrumbId,
                            false, false, data);
            // we want to capture if there was an exception
            if (cause != null && isIncludeException()) {
                msg.setException(cause);
            }

            suspendStep(toNode, exchange, msg);
        }
    }

}
