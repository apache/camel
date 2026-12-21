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
package org.apache.camel.spi;

import java.util.List;
import java.util.function.Predicate;

import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.jspecify.annotations.Nullable;

/**
 * Tracks the lifecycle of a single {@link org.apache.camel.Exchange} as it flows through the routing engine, and
 * provides hooks for {@link Synchronization} callbacks and async continuation coordination.
 * <p>
 * A {@code UnitOfWork} instance is created per exchange by {@link UnitOfWorkFactory} and attached to it for the
 * exchange's entire lifetime. It accumulates {@link Synchronization} objects (via
 * {@link #addSynchronization(Synchronization)}); these callbacks fire {@code onComplete} or {@code onFailure} when the
 * exchange finishes, regardless of whether it was processed synchronously or across multiple async threads. The unit
 * also holds the current {@link org.apache.camel.Route} context, breadcrumb ID, and — in conjunction with
 * {@link CamelMDCService} — carries MDC values across continuation threads so that log entries on async threads retain
 * the same correlation keys. The relationship to a JPA or Spring transaction is intentionally loose: the unit of work
 * may span multiple transactions, or a single transaction may span multiple units of work.
 * <p>
 * Most production code should extend {@code DefaultUnitOfWork} from {@code camel-base-engine} rather than implement
 * this interface directly. See {@link UnitOfWorkFactory} for details on plugging in a custom impl.
 * <p>
 * See <a href="https://camel.apache.org/manual/exchange.html">Exchange</a> in the Camel user manual.
 *
 * @see UnitOfWorkFactory
 * @see Synchronization
 */
public interface UnitOfWork {

    @Deprecated(since = "4.19.0")
    String MDC_BREADCRUMB_ID = "camel.breadcrumbId";
    @Deprecated(since = "4.19.0")
    String MDC_EXCHANGE_ID = "camel.exchangeId";
    @Deprecated(since = "4.19.0")
    String MDC_MESSAGE_ID = "camel.messageId";
    @Deprecated(since = "4.19.0")
    String MDC_CORRELATION_ID = "camel.correlationId";
    @Deprecated(since = "4.19.0")
    String MDC_ROUTE_ID = "camel.routeId";
    @Deprecated(since = "4.19.0")
    String MDC_STEP_ID = "camel.stepId";
    @Deprecated(since = "4.19.0")
    String MDC_CAMEL_CONTEXT_ID = "camel.contextId";
    @Deprecated(since = "4.19.0")
    String MDC_TRANSACTION_KEY = "camel.transactionKey";

    /**
     * Clears the unit of work from user data, so it may be reused.
     * <p>
     * <b>Important:</b> This API is NOT intended for Camel end users, but used internally by Camel itself.
     */
    void reset();

    /**
     * Prepares this unit of work with the given input {@link Exchange}
     *
     * @param  exchange the exchange
     * @return          true if the unit of work was created and prepared, false if already prepared
     */
    boolean onPrepare(Exchange exchange);

    /**
     * Adds a synchronization hook
     *
     * @param synchronization the hook
     */
    void addSynchronization(Synchronization synchronization);

    /**
     * Removes a synchronization hook
     *
     * @param synchronization the hook
     */
    void removeSynchronization(Synchronization synchronization);

    /**
     * Checks if the passed synchronization hook is already part of this unit of work.
     *
     * @param  synchronization the hook
     * @return                 <code>true</code>, if the passed synchronization is part of this unit of work, else
     *                         <code>false</code>
     */
    boolean containsSynchronization(Synchronization synchronization);

    /**
     * Handover all the registered synchronizations to the target {@link org.apache.camel.Exchange}.
     * <p>
     * This is used when a route turns into asynchronous and the {@link org.apache.camel.Exchange} that is continued and
     * routed in the async thread should do the on completion callbacks instead of the original synchronous thread.
     *
     * @param target the target exchange
     */
    void handoverSynchronization(Exchange target);

    /**
     * Handover all the registered synchronizations to the target {@link org.apache.camel.Exchange}.
     * <p>
     * This is used when a route turns into asynchronous and the {@link org.apache.camel.Exchange} that is continued and
     * routed in the async thread should do the on completion callbacks instead of the original synchronous thread.
     *
     * @param target the target exchange
     * @param filter optional filter to only handover if filter returns <code>true</code>
     */
    void handoverSynchronization(Exchange target, @Nullable Predicate<Synchronization> filter);

    /**
     * Handover the registered synchronizations to the target {@link org.apache.camel.Exchange}, as
     * {@link #handoverSynchronization(Exchange, Predicate)} does, and tells which ones were handed over (a
     * {@link SynchronizationVetoable} can refuse to be handed over). Camel calls it instead of
     * {@link #handoverSynchronization(Exchange, Predicate)} when an {@link OnCompletionListener} is installed.
     * <p>
     * The default hands over with {@link #handoverSynchronization(Exchange)} or
     * {@link #handoverSynchronization(Exchange, Predicate)}, as Camel does without a listener, and returns
     * {@code null}, as it does not know what was handed over; so a custom {@link UnitOfWork} hands over as before.
     *
     * @param  target the target exchange
     * @param  filter optional filter to only handover if filter returns <code>true</code>
     * @return        the synchronizations that were handed over (empty if none), or {@code null} if not known
     * @since         4.24
     */
    default @Nullable List<Synchronization> handoverSynchronizationWithResult(
            Exchange target, @Nullable Predicate<Synchronization> filter) {
        if (filter == null) {
            handoverSynchronization(target);
        } else {
            handoverSynchronization(target, filter);
        }
        return null;
    }

    /**
     * Invoked when this unit of work has been completed, whether it has failed or completed
     *
     * @param exchange the current exchange
     */
    void done(Exchange exchange);

    /**
     * Invoked when this unit of work is about to be routed by the given route.
     *
     * @param exchange the current exchange
     * @param route    the route
     */
    void beforeRoute(Exchange exchange, Route route);

    /**
     * Invoked when this unit of work is done being routed by the given route.
     *
     * @param exchange the current exchange
     * @param route    the route
     */
    void afterRoute(Exchange exchange, Route route);

    /**
     * Gets the original IN {@link Message} this Unit of Work was started with.
     * <p>
     * The original message is only returned if the option
     * {@link org.apache.camel.RuntimeConfiguration#isAllowUseOriginalMessage()} is enabled. If it's disabled an
     * <code>IllegalStateException</code> is thrown.
     * <p>
     * When stream caching is in use, the body of the original message may be the same
     * {@link org.apache.camel.StreamCache} as the current message body (until the body is replaced). The stream may
     * therefore have been read already, so reset it before reading it.
     *
     * @return the original IN {@link Message}, or {@code null} if the original message is not available
     */
    @Nullable
    Message getOriginalInMessage();

    /**
     * Are we transacted?
     *
     * @return <code>true</code> if transacted, <code>false</code> otherwise
     */
    boolean isTransacted();

    /**
     * Are we already transacted by the given transaction key?
     *
     * @param  key the transaction key
     * @return     <code>true</code> if already, <code>false</code> otherwise
     */
    boolean isTransactedBy(Object key);

    /**
     * Mark this UnitOfWork as being transacted by the given transaction key.
     * <p>
     * When the transaction is completed then invoke the {@link #endTransactedBy(Object)} method using the same key.
     *
     * @param key the transaction key
     */
    void beginTransactedBy(Object key);

    /**
     * Mark this UnitOfWork as not transacted anymore by the given transaction definition.
     *
     * @param key the transaction key
     */
    void endTransactedBy(Object key);

    /**
     * Gets the {@link Route} that this {@link UnitOfWork} currently is being routed through.
     * <p>
     * Notice that an {@link Exchange} can be routed through multiple routes and thus the {@link org.apache.camel.Route}
     * can change over time.
     *
     * @return the route, may be <code>null</code> if not routed through a route currently.
     */
    @Nullable
    Route getRoute();

    /**
     * Pushes the {@link Route} that this {@link UnitOfWork} currently is being routed through.
     * <p>
     * Notice that an {@link Exchange} can be routed through multiple routes and thus the {@link org.apache.camel.Route}
     * can change over time.
     *
     * @param route the route
     */
    void pushRoute(Route route);

    /**
     * When finished being routed under the current {@link org.apache.camel.Route} it should be removed.
     *
     * @return the route or <code>null</code> if none existed
     */
    @Nullable
    Route popRoute();

    /**
     * Gets the {@link Route} level-of-depth that this {@link UnitOfWork} currently is being routed through.
     * <p>
     * Notice that an {@link Exchange} can be routed through multiple routes and thus the level of depth can change over
     * time.
     *
     * If level is 1 then the current route is at the first route (original route). May be <code>0</code> if not routed
     * through a route currently.
     *
     * @return the route level-of-depth
     */
    int routeStackLevel();

    /**
     * Gets the {@link Route} level-of-depth that this {@link UnitOfWork} currently is being routed through.
     * <p>
     * Notice that an {@link Exchange} can be routed through multiple routes and thus the level of depth can change over
     * time.
     * <p>
     * If level is 1 then the current route is at the first route (original route). May be <code>0</code> if not routed
     * through a route currently.
     *
     * @param  includeRouteTemplate whether to include routes created by route templates
     * @param  includeKamelet       whether to include routes created by kamelets
     * @return                      the route level-of-depth
     */
    int routeStackLevel(boolean includeRouteTemplate, boolean includeKamelet);

    /**
     * Gets the number of routes on the route stack that this {@link UnitOfWork} currently is being routed through,
     * which match the given filter.
     * <p>
     * For example to know whether the current route is the outermost route of a route group on the stack.
     * <p>
     * The default returns {@code 0}, which means a custom {@link UnitOfWork} that does not override this method will
     * not benefit from the route-group deduplication in {@code ManagedRouteGroup}. Implementations that maintain their
     * own route stack should override this method.
     *
     * @param  filter the filter
     * @return        the number of matching routes on the route stack
     * @since         4.23
     */
    default int routeStackLevel(Predicate<Route> filter) {
        return 0;
    }

    /**
     * Whether the unit of work should call the before/after process methods or not.
     */
    boolean isBeforeAfterProcess();

    /**
     * Strategy for work to be executed before processing.
     * <p>
     * For example the MDCUnitOfWork leverages this to ensure MDC is handled correctly during routing exchanges using
     * the asynchronous routing engine.
     * <p>
     * This requires {@link #isBeforeAfterProcess()} returns <code>true</code> to be enabled.
     *
     * @param  processor the processor to be executed
     * @param  exchange  the current exchange
     * @param  callback  the callback
     * @return           the callback to be used (can return a wrapped callback)
     */
    AsyncCallback beforeProcess(Processor processor, Exchange exchange, AsyncCallback callback);

    /**
     * Strategy for work to be executed after the processing
     * <p>
     * This requires {@link #isBeforeAfterProcess()} returns <code>true</code> to be enabled.
     *
     * @param processor the processor executed
     * @param exchange  the current exchange
     * @param callback  the callback used
     * @param doneSync  whether the process was done synchronously or asynchronously
     */
    void afterProcess(Processor processor, Exchange exchange, AsyncCallback callback, boolean doneSync);

    /**
     * Create a child unit of work, which is associated to this unit of work as its parent.
     * <p>
     * This is often used when EIPs need to support child unit of works. For example a splitter, where the sub messages
     * of the splitter all participate in the same sub unit of work. That sub unit of work then decides whether the
     * Splitter (in general) is failed or processed successfully.
     *
     * @param  childExchange the child exchange
     * @return               the created child unit of work
     */
    UnitOfWork createChildUnitOfWork(Exchange childExchange);

    /**
     * Sets the parent unit of work.
     *
     * @param parentUnitOfWork the parent
     */
    void setParentUnitOfWork(UnitOfWork parentUnitOfWork);

}
