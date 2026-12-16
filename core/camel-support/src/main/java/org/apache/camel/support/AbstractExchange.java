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

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

import org.apache.camel.AsyncCallback;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangeExtension;
import org.apache.camel.ExchangePattern;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Message;
import org.apache.camel.MessageHistory;
import org.apache.camel.Route;
import org.apache.camel.SafeCopyProperty;
import org.apache.camel.spi.OnCompletionListener;
import org.apache.camel.spi.Synchronization;
import org.apache.camel.spi.UnitOfWork;
import org.apache.camel.spi.VariableRepository;
import org.apache.camel.trait.message.MessageTrait;
import org.apache.camel.trait.message.RedeliveryTraitPayload;
import org.apache.camel.util.ObjectHelper;

/**
 * Base class for the two official and only implementations of {@link Exchange}, the {@link DefaultExchange} and
 * {@link DefaultPooledExchange}.
 *
 * Camel end users should use {@link DefaultExchange} if creating an {@link Exchange} manually. However, this is seldom
 * used, because exchanges are created via {@link Endpoint}s.
 *
 * @see DefaultExchange
 */
abstract class AbstractExchange implements Exchange, ExchangeExtension {

    private static final ExchangePropertyKey[] INTERNAL_PROPERTY_KEYS = ExchangePropertyKey.values();

    private final CamelContext context;

    // created when needed, as the map is sized for all the keys. TO_ENDPOINT is set on every send, so it has its own field
    protected EnumMap<ExchangePropertyKey, Object> internalProperties;
    private Object toEndpoint;
    protected Map<String, Object> properties;
    protected Map<String, SafeCopyProperty> safeCopyProperties;
    protected ExchangeVariableRepository variableRepository;
    protected Message in;
    protected Message out;
    protected Exception exception;
    protected String exchangeId;
    protected ExchangePattern pattern;

    // fields inlined from ExtendedExchangeExtension
    private Boolean errorHandlerHandled;
    private boolean failureHandled;
    private Endpoint fromEndpoint;
    private String fromRouteId;
    private boolean streamCacheDisabled;
    private boolean redeliveryExhausted;
    private int redeliveryCounter = -1;
    private int redeliveryMaxCounter = -1;
    private String sagaLongRunningAction;
    private String historyNodeId;
    private String historyNodeSource;
    private String historyNodeLabel;
    private boolean transacted;
    private boolean notifyEvent;
    private boolean interruptable = true;
    private boolean interrupted;
    // calls of the await manager for this exchange (not reset, not copied)
    private long awaitOrder;
    private boolean routeStop;
    private boolean rollbackOnly;
    private boolean rollbackOnlyLast;
    private AsyncCallback defaultConsumerCallback;
    private UnitOfWork unitOfWork;
    private List<Synchronization> onCompletions;
    // set only on an exchange that shares the unit of work of a parent exchange (shareUnitOfWork)
    private SharedUnitOfWork sharedUnitOfWork;
    private RedeliveryTraitPayload externalRedelivered = RedeliveryTraitPayload.UNDEFINED_REDELIVERY;

    protected AbstractExchange(CamelContext context, EnumMap<ExchangePropertyKey, Object> internalProperties,
                               Map<String, Object> properties) {
        this.context = context;
        this.internalProperties = internalProperties != null ? new EnumMap<>(internalProperties) : null;
        this.properties = safeCopyProperties(properties);
    }

    protected AbstractExchange(CamelContext context) {
        this(context, ExchangePattern.InOnly);
    }

    protected AbstractExchange(CamelContext context, ExchangePattern pattern) {
        this.context = context;
        this.pattern = pattern;
    }

    protected AbstractExchange(Exchange parent) {
        this.context = parent.getContext();
        this.pattern = parent.getPattern();
        this.fromEndpoint = parent.getFromEndpoint();
        this.fromRouteId = parent.getFromRouteId();
        this.unitOfWork = parent.getUnitOfWork();
        if (parent instanceof AbstractExchange ae && ae.sharedUnitOfWork != null) {
            // a copy that keeps the shared unit of work does not own the on completions of the parent exchange either
            this.sharedUnitOfWork = new SharedUnitOfWork(ae.sharedUnitOfWork.unitOfWork);
        }
    }

    @SuppressWarnings("CopyConstructorMissesField")
    protected AbstractExchange(AbstractExchange parent) {
        this.context = parent.getContext();
        this.pattern = parent.getPattern();
        this.internalProperties = parent.internalProperties != null ? new EnumMap<>(parent.internalProperties) : null;
        this.toEndpoint = parent.toEndpoint;
        this.fromEndpoint = parent.getFromEndpoint();
        this.fromRouteId = parent.getFromRouteId();
        this.unitOfWork = parent.getUnitOfWork();
        // a copy that keeps the shared unit of work does not own the on completions of the parent exchange either
        // (nor those of the exchange it copies: it hands over only the on completions it adds itself)
        if (parent.sharedUnitOfWork != null) {
            this.sharedUnitOfWork = new SharedUnitOfWork(parent.sharedUnitOfWork.unitOfWork);
        }

        setIn(parent.getIn().copy());

        if (parent.hasOut()) {
            setOut(parent.getOut().copy());
        }

        setException(parent.exception);

        this.notifyEvent = parent.notifyEvent;
        this.redeliveryExhausted = parent.redeliveryExhausted;
        this.errorHandlerHandled = parent.errorHandlerHandled;
        this.streamCacheDisabled = parent.streamCacheDisabled;
        this.rollbackOnly = parent.rollbackOnly;
        this.rollbackOnlyLast = parent.rollbackOnlyLast;
        this.routeStop = parent.routeStop;
        // a copy (such as a split, multicast or wire tap exchange) belongs to the same saga
        this.sagaLongRunningAction = parent.sagaLongRunningAction;

        if (parent.hasVariables()) {
            if (this.variableRepository == null) {
                this.variableRepository = new ExchangeVariableRepository(getContext());
            }
            this.variableRepository.copyFrom(parent.variableRepository);
        }
        if (parent.hasProperties()) {
            this.properties = safeCopyProperties(parent.properties);
        }
        if (parent.hasSafeCopyProperties()) {
            this.safeCopyProperties = parent.copySafeCopyProperties();
        }
    }

    @Override
    public long getCreated() {
        return getClock().getCreated();
    }

    abstract AbstractExchange newCopy();

    @Override
    public Exchange copy() {
        AbstractExchange exchange = newCopy();

        if (exchange.internalProperties != null) {
            if (getContext().isMessageHistory()) {
                exchange.internalProperties.computeIfPresent(ExchangePropertyKey.MESSAGE_HISTORY,
                        (k, v) -> new CopyOnWriteArrayList<>((List<MessageHistory>) v));
            }
            // the claim check repository is scoped per exchange, so the copy must not share it
            exchange.internalProperties.computeIfPresent(ExchangePropertyKey.CLAIM_CHECK_REPOSITORY,
                    (k, v) -> v instanceof SafeCopyProperty scp ? scp.safeCopy() : v);
        }

        return exchange;
    }

    @Override
    public CamelContext getContext() {
        return context;
    }

    @Override
    public Object getProperty(ExchangePropertyKey key) {
        if (key == ExchangePropertyKey.TO_ENDPOINT) {
            return toEndpoint;
        }
        return internalProperties != null ? internalProperties.get(key) : null;
    }

    @Override
    public <T> T getProperty(ExchangePropertyKey key, Class<T> type) {
        Object value = getProperty(key);
        return evalPropertyValue(type, value);
    }

    // Suppressed S5144: exchange properties are set by trusted route authors — type conversion of
    // exchange-internal values is intentional framework behavior, not user-controlled URL construction.
    // See the Camel security model (docs/user-manual/modules/ROOT/pages/security-model.adoc).
    @SuppressWarnings({ "unchecked", "java:S5144" })
    private <T> T evalPropertyValue(final Class<T> type, final Object value) {
        if (value == null) {
            // let's avoid NullPointerException when converting to boolean for null values
            if (boolean.class == type) {
                return (T) Boolean.FALSE;
            }
            return null;
        }

        // eager same instance type test to avoid the overhead of invoking the type converter
        // if already is the same type
        if (type.isInstance(value)) {
            return (T) value;
        }

        return ExchangeHelper.convertToType(this, type, value);
    }

    @SuppressWarnings("unchecked")
    private <T> T evalPropertyValue(final Object defaultValue, final Class<T> type, final Object value) {
        Object val = value;
        if (val == null) {
            val = defaultValue;
        }
        if (val == null) {
            // let's avoid NullPointerException when converting to boolean for null values
            if (boolean.class == type) {
                return (T) Boolean.FALSE;
            }
            return null;
        }

        // eager same instance type test to avoid the overhead of invoking the type converter
        // if already is the same type
        if (type.isInstance(val)) {
            return (T) val;
        }

        return ExchangeHelper.convertToType(this, type, val);
    }

    @Override
    public <T> T getProperty(ExchangePropertyKey key, Object defaultValue, Class<T> type) {
        Object value = getProperty(key);
        return evalPropertyValue(defaultValue, type, value);
    }

    @Override
    public void setProperty(ExchangePropertyKey key, Object value) {
        if (key == ExchangePropertyKey.TO_ENDPOINT) {
            toEndpoint = value;
            return;
        }
        if (internalProperties == null) {
            internalProperties = new EnumMap<>(ExchangePropertyKey.class);
        }
        internalProperties.put(key, value);
    }

    @Override
    public Object removeProperty(ExchangePropertyKey key) {
        if (key == ExchangePropertyKey.TO_ENDPOINT) {
            Object answer = toEndpoint;
            toEndpoint = null;
            return answer;
        }
        return internalProperties != null ? internalProperties.remove(key) : null;
    }

    @Override
    public Object getProperty(String name) {
        Object answer = null;
        ExchangePropertyKey key = ExchangePropertyKey.asExchangePropertyKey(name);
        if (key != null) {
            answer = getProperty(key);
            // if the property is not an internal then fallback to lookup in the properties map
        }
        if (answer == null && properties != null) {
            answer = properties.get(name);
        }
        return answer;
    }

    @Override
    public <T> T getProperty(String name, Class<T> type) {
        Object value = getProperty(name);
        return evalPropertyValue(type, value);
    }

    @Override
    public <T> T getProperty(String name, Object defaultValue, Class<T> type) {
        Object value = getProperty(name);
        return evalPropertyValue(defaultValue, type, value);
    }

    @Override
    public void setProperty(String name, Object value) {
        ExchangePropertyKey key = ExchangePropertyKey.asExchangePropertyKey(name);
        if (key != null) {
            setProperty(key, value);
        } else if (value != null) {
            // avoid the NullPointException
            if (properties == null) {
                this.properties = new FlatMap<>(4);
            }
            properties.put(name, value);
        } else if (properties != null) {
            // if the value is null, we just remove the key from the map
            properties.remove(name);
        }
    }

    @Override
    public Object removeProperty(String name) {
        ExchangePropertyKey key = ExchangePropertyKey.asExchangePropertyKey(name);
        if (key != null) {
            return removeProperty(key);
        }
        if (!hasProperties()) {
            return null;
        }
        return properties.remove(name);
    }

    @Override
    public boolean removeProperties(String pattern) {
        return removeProperties(pattern, (String[]) null);
    }

    @Override
    public boolean removeProperties(String pattern, String... excludePatterns) {
        // special optimized
        if (excludePatterns == null && "*".equals(pattern)) {
            if (properties != null) {
                properties.clear();
            }
            clearInternalProperties();
            return true;
        }

        boolean matches = false;
        for (ExchangePropertyKey epk : INTERNAL_PROPERTY_KEYS) {
            String key = epk.getName();
            if (PatternHelper.matchPattern(key, pattern)) {
                if (excludePatterns != null && PatternHelper.isExcludePatternMatch(key, excludePatterns)) {
                    continue;
                }
                matches = true;
                removeProperty(epk);
            }
        }

        // store keys to be removed as we cannot loop and remove at the same time in implementations such as HashMap
        if (properties != null) {
            Set<String> toBeRemoved = PatternHelper.matchingSet(properties, pattern, excludePatterns);

            if (toBeRemoved != null) {
                matches = true;
                if (toBeRemoved.size() == properties.size()) {
                    // special optimization when all should be removed
                    properties.clear();
                } else {
                    for (String key : toBeRemoved) {
                        properties.remove(key);
                    }
                }
            }
        }

        return matches;
    }

    @Override
    public Map<String, Object> getProperties() {
        if (properties == null) {
            this.properties = new FlatMap<>(4);
        }
        return properties;
    }

    private Map<String, SafeCopyProperty> copySafeCopyProperties() {
        Map<String, SafeCopyProperty> copy = new FlatMap<>(this.safeCopyProperties.size());
        for (Map.Entry<String, SafeCopyProperty> entry : this.safeCopyProperties.entrySet()) {
            copy.put(entry.getKey(), entry.getValue().safeCopy());
        }

        return copy;
    }

    @Override
    public Map<String, Object> getAllProperties() {
        // include also internal properties (creates a new map)
        Map<String, Object> map = getInternalProperties();
        if (properties != null && !properties.isEmpty()) {
            map.putAll(properties);
        }
        return map;
    }

    @Override
    public boolean hasProperties() {
        return properties != null && !properties.isEmpty();
    }

    private boolean hasSafeCopyProperties() {
        return safeCopyProperties != null && !safeCopyProperties.isEmpty();
    }

    @Override
    public Object getVariable(String name) {
        VariableRepository repo = null;
        final String id = ExchangeHelper.getVariableRepositoryId(name);
        if (id != null) {
            repo = ExchangeHelper.getVariableRepository(this, id);
            name = ExchangeHelper.resolveVariableRepositoryName(this, name, id);
        }
        if (repo != null && name != null) {
            return repo.getVariable(name);
        } else if (variableRepository != null) {
            return variableRepository.getVariable(name);
        }
        return null;
    }

    @Override
    public <T> T getVariable(String name, Class<T> type) {
        Object value = getVariable(name);
        return evalPropertyValue(type, value);
    }

    @Override
    public <T> T getVariable(String name, Object defaultValue, Class<T> type) {
        Object value = getVariable(name);
        return evalPropertyValue(defaultValue, type, value);
    }

    @Override
    public void setVariable(String name, Object value) {
        VariableRepository repo = null;
        final String id = ExchangeHelper.getVariableRepositoryId(name);
        if (id != null) {
            repo = ExchangeHelper.getVariableRepository(this, id);
            name = ExchangeHelper.resolveVariableRepositoryName(this, name, id);
        }
        if (repo != null) {
            repo.setVariable(name, value);
        } else {
            if (variableRepository == null) {
                variableRepository = new ExchangeVariableRepository(getContext());
            }
            variableRepository.setVariable(name, value);
        }
    }

    @Override
    public Object removeVariable(String name) {
        VariableRepository repo = null;
        final String id = ExchangeHelper.getVariableRepositoryId(name);
        if (id != null) {
            repo = ExchangeHelper.getVariableRepository(this, id);
            name = ExchangeHelper.resolveVariableRepositoryName(this, name, id);
        }
        if (repo != null) {
            return repo.removeVariable(name);
        } else if (variableRepository != null) {
            if ("*".equals(name)) {
                variableRepository.clear();
                return null;
            }
            return variableRepository.removeVariable(name);
        }
        return null;
    }

    @Override
    public Map<String, Object> getVariables() {
        if (variableRepository == null) {
            // force creating variables
            variableRepository = new ExchangeVariableRepository(getContext());
        }
        return variableRepository.getVariables();
    }

    @Override
    public boolean hasVariables() {
        if (variableRepository != null) {
            return variableRepository.hasVariables();
        }
        return false;
    }

    @Override
    public Message getIn() {
        if (in == null) {
            in = new DefaultMessage(getContext());
            configureMessage(in);
        }
        return in;
    }

    @Override
    public <T> T getIn(Class<T> type) {
        Message in = getIn();

        // eager same instance type test to avoid the overhead of invoking the type converter
        // if already same type
        if (type.isInstance(in)) {
            return type.cast(in);
        }

        // fallback to use type converter
        return context.getTypeConverter().convertTo(type, this, in);
    }

    @Override
    public void setIn(Message in) {
        this.in = in;
        configureMessage(in);
    }

    @Override
    public Message getOut() {
        // lazy create
        if (out == null) {
            out = newOutMessage();
            configureMessage(out);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Message newOutMessage() {
        if (in != null) {
            Message answer = in.newInstance();
            CamelContextAware.trySetCamelContext(answer, getContext());
            // copy attachments from IN so they survive when a producer swaps in a fresh OUT
            if (in.hasTrait(MessageTrait.ATTACHMENTS)) {
                Map<String, Object> attachments
                        = (Map<String, Object>) in.getPayloadForTrait(MessageTrait.ATTACHMENTS);
                if (attachments != null) {
                    answer.setPayloadForTrait(MessageTrait.ATTACHMENTS, new LinkedHashMap<>(attachments));
                }
            }
            return answer;
        } else {
            return new DefaultMessage(getContext());
        }
    }

    @SuppressWarnings("deprecated")
    @Override
    public <T> T getOut(Class<T> type) {
        if (!hasOut()) {
            return null;
        }

        Message out = getOut();

        // eager same instance type test to avoid the overhead of invoking the type converter
        // if already same type
        if (type.isInstance(out)) {
            return type.cast(out);
        }

        // fallback to use type converter
        return context.getTypeConverter().convertTo(type, this, out);
    }

    @SuppressWarnings("deprecated")
    @Override
    public boolean hasOut() {
        return out != null;
    }

    @SuppressWarnings("deprecated")
    @Override
    public void setOut(Message out) {
        this.out = out;
        configureMessage(out);
    }

    @Override
    public Message getMessage() {
        return hasOut() ? getOut() : getIn();
    }

    @Override
    public <T> T getMessage(Class<T> type) {
        return hasOut() ? getOut(type) : getIn(type);
    }

    @Override
    public void setMessage(Message message) {
        if (hasOut()) {
            setOut(message);
        } else {
            setIn(message);
        }
    }

    @Override
    public Exception getException() {
        return exception;
    }

    @Override
    public <T> T getException(Class<T> type) {
        return ObjectHelper.getException(type, exception);
    }

    @Override
    public void setException(Throwable t) {
        if (t == null) {
            this.exception = null;
        } else if (t instanceof Exception exception) {
            this.exception = exception;
        } else {
            // wrap throwable into an exception
            this.exception = CamelExecutionException.wrapCamelExecutionException(this, t);
        }
        if (t instanceof InterruptedException) {
            setInterrupted(true);
        }
    }

    @Override
    public ExchangePattern getPattern() {
        return pattern;
    }

    @Override
    public void setPattern(ExchangePattern pattern) {
        this.pattern = pattern;
    }

    @Override
    public Endpoint getFromEndpoint() {
        return fromEndpoint;
    }

    @Override
    public String getFromRouteId() {
        return fromRouteId;
    }

    @Override
    public String getFromRouteGroup() {
        String routeId = getFromRouteId();
        if (routeId != null) {
            Route route = getContext().getRoute(routeId);
            if (route != null) {
                return route.getGroup();
            }
        }
        return null;
    }

    @Override
    public String getExchangeId() {
        if (exchangeId == null) {
            exchangeId = createExchangeId();
        }
        return exchangeId;
    }

    @Override
    public void setExchangeId(String id) {
        this.exchangeId = id;
    }

    @Override
    public boolean isFailed() {
        return exception != null;
    }

    @Override
    public boolean isTransacted() {
        return transacted;
    }

    @Override
    public boolean isRouteStop() {
        return routeStop;
    }

    @Override
    public void setRouteStop(boolean routeStop) {
        this.routeStop = routeStop;
    }

    @Override
    public boolean isExternalRedelivered() {
        return isExternalRedelivered(getIn());
    }

    @Override
    public boolean isRollbackOnly() {
        return rollbackOnly;
    }

    @Override
    public void setRollbackOnly(boolean rollbackOnly) {
        this.rollbackOnly = rollbackOnly;
    }

    @Override
    public boolean isRollbackOnlyLast() {
        return rollbackOnlyLast;
    }

    @Override
    public void setRollbackOnlyLast(boolean rollbackOnlyLast) {
        this.rollbackOnlyLast = rollbackOnlyLast;
    }

    @Override
    public UnitOfWork getUnitOfWork() {
        return unitOfWork;
    }

    /**
     * Configures the message after it has been set on the exchange
     */
    protected void configureMessage(Message message) {
        if (message instanceof MessageSupport messageSupport) {
            messageSupport.setExchange(this);
            messageSupport.setCamelContext(getContext());
        }
    }

    protected String createExchangeId() {
        return context.getUuidGenerator().generateExchangeUuid();
    }

    @Override
    public final String toString() {
        // do not output information about the message as it may contain sensitive information
        if (exchangeId != null) {
            return "Exchange[" + exchangeId + "]";
        } else {
            return "Exchange[]";
        }
    }

    @Override
    public ExchangeExtension getExchangeExtension() {
        return this;
    }

    // --- ExchangeExtension implementation (inlined from ExtendedExchangeExtension) ---

    @Override
    public void setFromEndpoint(Endpoint fromEndpoint) {
        this.fromEndpoint = fromEndpoint;
    }

    @Override
    public void setFromRouteId(String fromRouteId) {
        this.fromRouteId = fromRouteId;
    }

    @Override
    public boolean isStreamCacheDisabled() {
        return streamCacheDisabled;
    }

    @Override
    public void setStreamCacheDisabled(boolean streamCacheDisabled) {
        this.streamCacheDisabled = streamCacheDisabled;
    }

    @Override
    public void addOnCompletion(Synchronization onCompletion) {
        if (unitOfWork == null) {
            if (onCompletions == null) {
                onCompletions = new ArrayList<>();
            }
            onCompletions.add(onCompletion);
        } else {
            unitOfWork.addSynchronization(onCompletion);
            if (sharedUnitOfWork != null && unitOfWork == sharedUnitOfWork.unitOfWork) {
                sharedUnitOfWork.add(onCompletion);
            }
        }
    }

    @Override
    public boolean isErrorHandlerHandledSet() {
        return errorHandlerHandled != null;
    }

    @Override
    public Boolean getErrorHandlerHandled() {
        return errorHandlerHandled;
    }

    @Override
    public void setErrorHandlerHandled(Boolean errorHandlerHandled) {
        this.errorHandlerHandled = errorHandlerHandled;
    }

    @Override
    public boolean isErrorHandlerHandled() {
        return errorHandlerHandled;
    }

    @Override
    public boolean isRedeliveryExhausted() {
        return redeliveryExhausted;
    }

    @Override
    public void setRedeliveryExhausted(boolean redeliveryExhausted) {
        this.redeliveryExhausted = redeliveryExhausted;
    }

    @Override
    public int getRedeliveryCounter() {
        return redeliveryCounter;
    }

    @Override
    public void setRedeliveryCounter(int redeliveryCounter) {
        this.redeliveryCounter = redeliveryCounter;
    }

    @Override
    public int getRedeliveryMaxCounter() {
        return redeliveryMaxCounter;
    }

    @Override
    public void setRedeliveryMaxCounter(int redeliveryMaxCounter) {
        this.redeliveryMaxCounter = redeliveryMaxCounter;
    }

    @Override
    public String getSagaLongRunningAction() {
        return sagaLongRunningAction;
    }

    @Override
    public void setSagaLongRunningAction(String sagaLongRunningAction) {
        this.sagaLongRunningAction = sagaLongRunningAction;
    }

    @Override
    public void handoverCompletions(Exchange target) {
        final List<OnCompletionListener> listeners = OnCompletionListenerHelper.getListeners(context);
        final boolean listen = !listeners.isEmpty();
        if (onCompletions != null) {
            final List<Synchronization> moved = listen ? new ArrayList<>(onCompletions) : null;
            for (Synchronization onCompletion : onCompletions) {
                target.getExchangeExtension().addOnCompletion(onCompletion);
            }
            onCompletions.clear();
            onCompletions = null;
            if (listen && !moved.isEmpty()) {
                OnCompletionListenerHelper.onCompletionHandover(listeners, this, null, target, moved);
            }
        } else if (unitOfWork != null) {
            final UnitOfWork from = unitOfWork;
            if (sharedUnitOfWork == null || from != sharedUnitOfWork.unitOfWork) {
                if (listen) {
                    handedOver(listeners, from, target, from.handoverSynchronizationWithResult(target, null));
                } else {
                    from.handoverSynchronization(target);
                }
            } else if (sharedUnitOfWork.completions != null) {
                // the unit of work is shared with the parent exchange (shareUnitOfWork), so hand over only the on
                // completions this exchange added, and not those of the parent exchange (such as its consumer's commit)
                final List<Synchronization> own = sharedUnitOfWork.completions;
                sharedUnitOfWork.completions = null;
                final Predicate<Synchronization> filter = s -> containsInstance(own, s);
                if (listen) {
                    handedOver(listeners, from, target, from.handoverSynchronizationWithResult(target, filter));
                } else {
                    from.handoverSynchronization(target, filter);
                }
            }
        }
    }

    private void handedOver(
            List<OnCompletionListener> listeners, UnitOfWork from, Exchange target, List<Synchronization> moved) {
        // moved is null when the unit of work does not tell what moved
        if (moved == null || !moved.isEmpty()) {
            OnCompletionListenerHelper.onCompletionHandover(listeners, this, from, target, moved);
        }
    }

    private static boolean containsInstance(List<Synchronization> list, Synchronization synchronization) {
        for (Synchronization s : list) {
            if (s == synchronization) {
                return true;
            }
        }
        return false;
    }

    @Override
    public List<Synchronization> handoverCompletions() {
        List<Synchronization> answer = null;
        if (onCompletions != null) {
            answer = new ArrayList<>(onCompletions);
            onCompletions.clear();
            onCompletions = null;
            final List<OnCompletionListener> listeners = OnCompletionListenerHelper.getListeners(context);
            if (!listeners.isEmpty() && !answer.isEmpty()) {
                OnCompletionListenerHelper.onCompletionTaken(listeners, this, answer);
            }
        }
        return answer;
    }

    @Override
    public void setUnitOfWork(UnitOfWork unitOfWork) {
        this.unitOfWork = unitOfWork;
        if (sharedUnitOfWork != null && unitOfWork != sharedUnitOfWork.unitOfWork) {
            // no longer uses the shared unit of work (such as a copy routed on its own)
            sharedUnitOfWork = null;
        }
        if (unitOfWork != null) {
            final List<OnCompletionListener> listeners = OnCompletionListenerHelper.getListeners(context);
            if (!listeners.isEmpty()) {
                // before the on completions move, so the adds of the move come after it
                OnCompletionListenerHelper.onUnitOfWork(listeners, this, unitOfWork,
                        onCompletions != null ? new ArrayList<>(onCompletions) : Collections.emptyList());
            }
        }
        if (unitOfWork != null && onCompletions != null) {
            for (Synchronization onCompletion : onCompletions) {
                unitOfWork.addSynchronization(onCompletion);
                if (sharedUnitOfWork != null) {
                    sharedUnitOfWork.add(onCompletion);
                }
            }
            onCompletions.clear();
            onCompletions = null;
        }
    }

    @Override
    public void setSharedUnitOfWork(UnitOfWork unitOfWork) {
        this.sharedUnitOfWork = unitOfWork != null ? new SharedUnitOfWork(unitOfWork) : null;
        setUnitOfWork(unitOfWork);
    }

    /**
     * The unit of work of a parent exchange that this exchange shares (shareUnitOfWork), and the on completions this
     * exchange added to it, which are the only ones it hands over. Created only for such an exchange, so other
     * exchanges keep a single (null) field.
     */
    private static final class SharedUnitOfWork {
        private final UnitOfWork unitOfWork;
        private List<Synchronization> completions;

        private SharedUnitOfWork(UnitOfWork unitOfWork) {
            this.unitOfWork = unitOfWork;
        }

        private void add(Synchronization onCompletion) {
            if (completions == null) {
                completions = new ArrayList<>(2);
            }
            completions.add(onCompletion);
        }
    }

    @Override
    public void setHistoryNodeId(String historyNodeId) {
        this.historyNodeId = historyNodeId;
    }

    @Override
    public String getHistoryNodeId() {
        return historyNodeId;
    }

    @Override
    public String getHistoryNodeSource() {
        return historyNodeSource;
    }

    @Override
    public void setHistoryNodeSource(String historyNodeSource) {
        this.historyNodeSource = historyNodeSource;
    }

    @Override
    public String getHistoryNodeLabel() {
        return historyNodeLabel;
    }

    @Override
    public void setHistoryNodeLabel(String historyNodeLabel) {
        this.historyNodeLabel = historyNodeLabel;
    }

    @Override
    public boolean isNotifyEvent() {
        return notifyEvent;
    }

    @Override
    public void setNotifyEvent(boolean notifyEvent) {
        this.notifyEvent = notifyEvent;
    }

    @Override
    public boolean containsOnCompletion(Synchronization onCompletion) {
        if (unitOfWork != null) {
            return unitOfWork.containsSynchronization(onCompletion);
        } else {
            return onCompletions != null && onCompletions.contains(onCompletion);
        }
    }

    @Override
    public void setTransacted(boolean transacted) {
        this.transacted = transacted;
    }

    @Override
    public void setInterruptable(boolean interruptable) {
        this.interruptable = interruptable;
    }

    @Override
    public boolean isInterrupted() {
        return interrupted;
    }

    @Override
    public void setInterrupted(boolean interrupted) {
        if (interruptable) {
            this.interrupted = interrupted;
        }
    }

    @Override
    public long nextAwaitOrder() {
        return ++awaitOrder;
    }

    @Override
    public <T> T getInOrNull(Class<T> type) {
        if (in == null) {
            return null;
        }
        if (type.isInstance(in)) {
            return type.cast(in);
        }
        return null;
    }

    @Override
    public AsyncCallback getDefaultConsumerCallback() {
        return defaultConsumerCallback;
    }

    @Override
    public void setDefaultConsumerCallback(AsyncCallback callback) {
        this.defaultConsumerCallback = callback;
    }

    @Override
    public void setSafeCopyProperty(String key, SafeCopyProperty value) {
        if (value != null) {
            if (safeCopyProperties == null) {
                this.safeCopyProperties = new FlatMap<>(2);
            }
            safeCopyProperties.put(key, value);
        } else if (safeCopyProperties != null) {
            safeCopyProperties.remove(key);
        }
    }

    @Override
    public <T> T getSafeCopyProperty(String key, Class<T> type) {
        if (!hasSafeCopyProperties()) {
            return null;
        }
        Object value = safeCopyProperties.get(key);
        if (type.isInstance(value)) {
            return (T) value;
        }
        return ExchangeHelper.convertToType(this, type, value);
    }

    @Override
    public void copySafeCopyPropertiesTo(ExchangeExtension target) {
        if (safeCopyProperties != null && !safeCopyProperties.isEmpty()) {
            safeCopyProperties.forEach((k, v) -> target.setSafeCopyProperty(k, v.safeCopy()));
        }
    }

    @Override
    public boolean isFailureHandled() {
        return failureHandled;
    }

    @Override
    public void setFailureHandled(boolean failureHandled) {
        this.failureHandled = failureHandled;
    }

    @Override
    public boolean isExternalRedelivered(Message message) {
        if (externalRedelivered == RedeliveryTraitPayload.UNDEFINED_REDELIVERY) {
            externalRedelivered = (RedeliveryTraitPayload) message.getPayloadForTrait(MessageTrait.REDELIVERY);
        }
        return externalRedelivered == RedeliveryTraitPayload.IS_REDELIVERY;
    }

    @Override
    public void copyInternalProperties(Exchange target) {
        AbstractExchange exchange = (AbstractExchange) target;
        // null means the source has no value, so the target keeps its own, as for a key that is not in the map
        if (toEndpoint != null) {
            exchange.toEndpoint = toEndpoint;
        }
        if (internalProperties != null) {
            if (exchange.internalProperties == null) {
                exchange.internalProperties = new EnumMap<>(internalProperties);
            } else {
                exchange.internalProperties.putAll(internalProperties);
            }
        }
    }

    @Override
    public void setProperties(Map<String, Object> properties) {
        if (this.properties == null) {
            this.properties = new FlatMap<>(4);
        } else {
            this.properties.clear();
        }
        this.properties.putAll(properties);
    }

    @Override
    public Map<String, Object> getInternalProperties() {
        Map<String, Object> map = new HashMap<>();
        for (ExchangePropertyKey key : INTERNAL_PROPERTY_KEYS) {
            Object value = getProperty(key);
            if (value != null) {
                map.put(key.getName(), value);
            }
        }
        return map;
    }

    @Override
    public Exchange createCopyWithProperties(CamelContext context) {
        DefaultExchange answer = new DefaultExchange(context, internalProperties, properties);
        answer.setProperty(ExchangePropertyKey.TO_ENDPOINT, toEndpoint);
        answer.setPattern(pattern);
        return answer;
    }

    void clearInternalProperties() {
        toEndpoint = null;
        if (internalProperties != null) {
            internalProperties.clear();
        }
    }

    public void resetExtension() {
        if (unitOfWork != null) {
            unitOfWork.reset();
        }
        if (onCompletions != null) {
            onCompletions.clear();
        }
        sharedUnitOfWork = null;
        if (variableRepository != null) {
            variableRepository.clear();
        }
        externalRedelivered = RedeliveryTraitPayload.UNDEFINED_REDELIVERY;
        historyNodeId = null;
        historyNodeLabel = null;
        transacted = false;
        notifyEvent = false;
        interrupted = false;
        interruptable = true;
        redeliveryExhausted = false;
        redeliveryCounter = -1;
        redeliveryMaxCounter = -1;
        sagaLongRunningAction = null;
        errorHandlerHandled = null;
        streamCacheDisabled = false;
        rollbackOnly = false;
        rollbackOnlyLast = false;
        routeStop = false;
    }

    private static Map<String, Object> safeCopyProperties(Map<String, Object> properties) {
        if (properties == null) {
            return null;
        }
        return new FlatMap<>(properties);
    }
}
