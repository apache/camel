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
package org.apache.camel.processor;

import java.util.Iterator;
import java.util.Set;

import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncProcessor;
import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Expression;
import org.apache.camel.FailedToCreateProducerException;
import org.apache.camel.NoTypeConversionAvailableException;
import org.apache.camel.Route;
import org.apache.camel.Traceable;
import org.apache.camel.spi.EndpointUtilizationStatistics;
import org.apache.camel.spi.IdAware;
import org.apache.camel.spi.ProducerCache;
import org.apache.camel.spi.RouteIdAware;
import org.apache.camel.spi.StepIdAware;
import org.apache.camel.support.AsyncProcessorSupport;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.ObjectHelper;
import org.apache.camel.support.builder.ExpressionBuilder;
import org.apache.camel.support.cache.DefaultProducerCache;
import org.apache.camel.support.cache.EmptyProducerCache;
import org.apache.camel.support.service.ServiceHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.processor.PipelineHelper.continueProcessing;
import static org.apache.camel.util.ObjectHelper.notNull;

/**
 * Implements a <a href="http://camel.apache.org/routing-slip.html">Routing Slip</a> pattern where the list of actual
 * endpoints to send a message exchange to is dependent on the value of a message header.
 * <p>
 * This implementation mirrors the logic from the {@link org.apache.camel.processor.Pipeline} in the async variation as
 * the failover load balancer is a specialized pipeline. So the trick is to keep doing the same as the pipeline to
 * ensure it works the same and the async routing engine is flawless.
 */
public class RoutingSlip extends BaseProcessorSupport implements Traceable, IdAware, RouteIdAware, StepIdAware {

    private static final Logger LOG = LoggerFactory.getLogger(RoutingSlip.class);

    protected String id;
    protected String routeId;
    protected String stepId;
    protected ProducerCache producerCache;
    protected int cacheSize;
    protected boolean ignoreInvalidEndpoints;
    protected String header;
    protected Expression expression;
    protected String uriDelimiter;
    protected final CamelContext camelContext;
    protected AsyncProcessor errorHandler;
    protected Set<String> allowedSchemes;
    // the normalized uris of the recent steps (none when caching is disabled), created on start and detached on stop, so
    // a stopped processor keeps no uri. Each step reads it once and adds its uri to the cache it read. The cache only
    // saves the normalization: the allowed schemes and the endpoint are still checked on every exchange
    private volatile RecipientUriCache uriCache;

    /**
     * The iterator to be used for retrieving the next routing slip(s) to be used.
     */
    protected interface RoutingSlipIterator {

        /**
         * Are there more routing slip(s)?
         *
         * @param  exchange the current exchange
         * @return          <code>true</code> if more slips, <code>false</code> otherwise.
         */
        boolean hasNext(Exchange exchange);

        /**
         * Returns the next routing slip(s).
         *
         * @param  exchange the current exchange
         * @return          the slip(s).
         */
        Object next(Exchange exchange);

    }

    public RoutingSlip(CamelContext camelContext) {
        notNull(camelContext, "camelContext");
        this.camelContext = camelContext;
    }

    public RoutingSlip(CamelContext camelContext, Expression expression, String uriDelimiter) {
        notNull(camelContext, "camelContext");
        notNull(expression, "expression");

        this.camelContext = camelContext;
        this.expression = expression;
        this.uriDelimiter = uriDelimiter;
        this.header = null;
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public void setId(String id) {
        this.id = id;
    }

    @Override
    public String getRouteId() {
        return routeId;
    }

    @Override
    public void setRouteId(String routeId) {
        this.routeId = routeId;
    }

    @Override
    public String getStepId() {
        return stepId;
    }

    @Override
    public void setStepId(String stepId) {
        this.stepId = stepId;
    }

    public Expression getExpression() {
        return expression;
    }

    public String getUriDelimiter() {
        return uriDelimiter;
    }

    public void setDelimiter(String delimiter) {
        this.uriDelimiter = delimiter;
    }

    public boolean isIgnoreInvalidEndpoints() {
        return ignoreInvalidEndpoints;
    }

    public void setIgnoreInvalidEndpoints(boolean ignoreInvalidEndpoints) {
        this.ignoreInvalidEndpoints = ignoreInvalidEndpoints;
    }

    public int getCacheSize() {
        return cacheSize;
    }

    public void setCacheSize(int cacheSize) {
        this.cacheSize = cacheSize;
    }

    public AsyncProcessor getErrorHandler() {
        return errorHandler;
    }

    public void setErrorHandler(AsyncProcessor errorHandler) {
        this.errorHandler = errorHandler;
    }

    public void setAllowedSchemes(String allowedSchemes) {
        this.allowedSchemes = ProcessorHelper.parseAllowedSchemes(allowedSchemes);
    }

    @Override
    public String toString() {
        return id;
    }

    @Override
    public String getTraceLabel() {
        return "routingSlip[" + expression + "]";
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        if (!isStarted()) {
            exchange.setException(new IllegalStateException("RoutingSlip has not been started: " + this));
            callback.done(true);
            return true;
        }

        Expression exp = expression;
        Object slip = exchange.removeProperty(ExchangePropertyKey.EVALUATE_EXPRESSION_RESULT);
        if (slip != null) {
            if (slip instanceof Expression expression) {
                exp = expression;
            } else {
                exp = ExpressionBuilder.constantExpression(slip);
            }
        }

        return doRoutingSlipWithExpression(exchange, exp, callback);
    }

    /**
     * Creates the route slip iterator to be used.
     *
     * @param  exchange   the exchange
     * @param  expression the expression
     * @return            the iterator, should never be <code>null</code>
     */
    protected RoutingSlipIterator createRoutingSlipIterator(final Exchange exchange, final Expression expression)
            throws Exception {
        Object slip = expression.evaluate(exchange, Object.class);
        if (exchange.getException() != null) {
            // force any exceptions occurred during evaluation to be thrown
            throw exchange.getException();
        }

        final Iterator<?> delegate = ObjectHelper.createIterator(slip, uriDelimiter);

        return new RoutingSlipIterator() {
            public boolean hasNext(Exchange exchange) {
                return delegate.hasNext();
            }

            public Object next(Exchange exchange) {
                return delegate.next();
            }
        };
    }

    private boolean doRoutingSlipWithExpression(
            final Exchange exchange, final Expression expression, final AsyncCallback originalCallback) {
        Exchange current = exchange;
        RoutingSlipIterator iter;
        try {
            iter = createRoutingSlipIterator(exchange, expression);
        } catch (Exception e) {
            exchange.setException(e);
            originalCallback.done(true);
            return true;
        }

        // ensure the slip is empty when we start
        current.removeProperty(ExchangePropertyKey.SLIP_ENDPOINT);

        while (iter.hasNext(current)) {

            boolean prototype = cacheSize < 0;
            Endpoint endpoint;
            try {
                final RecipientUriCache cache = uriCache;
                Object recipient = iter.next(exchange);
                recipient = ProcessorHelper.prepareRecipient(exchange, recipient, cache);
                // enforce the optional allowed-schemes allow-list on the resolved dynamic recipient (CAMEL-24298)
                ProcessorHelper.checkAllowedSchemes(allowedSchemes, recipient);
                Endpoint existing = getExistingEndpoint(exchange, recipient);
                if (existing == null) {
                    endpoint = resolveEndpoint(exchange, recipient, prototype);
                } else {
                    endpoint = existing;
                    // we have an existing endpoint then its not a prototype scope
                    prototype = false;
                }
                // if no endpoint was resolved then try the next
                if (endpoint == null) {
                    continue;
                }
                if (cache != null) {
                    // keep only a uri that passed the allowed schemes and resolved to an endpoint
                    cache.put(recipient);
                }
            } catch (Exception e) {
                // error resolving endpoint so we should break out
                current.setException(e);
                break;
            }

            //process and prepare the routing slip
            boolean sync = processExchange(endpoint, current, exchange, originalCallback, iter, prototype);

            if (!sync) {
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Processing exchangeId: {} is continued being processed asynchronously",
                            exchange.getExchangeId());
                }
                // the remainder of the routing slip will be completed async
                // so we break out now, then the callback will be invoked which then continue routing from where we left here
                // (do not copy the exchange, as another thread may be processing it)
                return false;
            }

            current = prepareExchangeForRoutingSlip(current, endpoint);

            if (LOG.isTraceEnabled()) {
                LOG.trace("Processing exchangeId: {} is continued being processed synchronously", exchange.getExchangeId());
            }

            // we ignore some kind of exceptions and allow us to continue
            ignoreInvalidEndpoint(current, endpoint);

            // Decide whether to continue with the recipients or not; similar logic to the Pipeline
            // check for error if so we should break out
            if (!continueProcessing(current, "so breaking out of the routing slip", LOG)) {
                break;
            }
        }

        // logging nextExchange as it contains the exchange that might have altered the payload and since
        // we are logging the completion if will be confusing if we log the original instead
        // we could also consider logging the original and the nextExchange then we have *before* and *after* snapshots
        if (LOG.isTraceEnabled()) {
            LOG.trace("Processing complete for exchangeId: {} >>> {}", exchange.getExchangeId(), current);
        }

        // copy results back to the original exchange
        ExchangeHelper.copyResults(exchange, current);

        // okay we are completely done with the routing slip
        // so we need to signal done on the original callback so it can continue
        originalCallback.done(true);
        return true;
    }

    protected static Object prepareRecipient(Exchange exchange, Object recipient) throws NoTypeConversionAvailableException {
        return ProcessorHelper.prepareRecipient(exchange, recipient);
    }

    protected static Endpoint getExistingEndpoint(Exchange exchange, Object recipient) {
        return ProcessorHelper.getExistingEndpoint(exchange, recipient);
    }

    protected Endpoint resolveEndpoint(Exchange exchange, Object recipient, boolean prototype) throws Exception {
        Endpoint endpoint = null;
        try {
            endpoint = prototype
                    ? ExchangeHelper.resolvePrototypeEndpoint(exchange, recipient)
                    : ExchangeHelper.resolveEndpoint(exchange, recipient);
        } catch (Exception e) {
            if (isIgnoreInvalidEndpoints()) {
                LOG.debug("Endpoint uri is invalid: {}. This exception will be ignored.", recipient, e);
            } else {
                throw e;
            }
        }
        return endpoint;
    }

    protected Exchange prepareExchangeForRoutingSlip(Exchange current, Endpoint endpoint) {
        // we must use the same id as this is a snapshot strategy where Camel copies a snapshot
        // before processing the next step in the pipeline, so we have a snapshot of the exchange
        // just before. This snapshot is used if Camel should do redeliveries (re try) using
        // DeadLetterChannel. That is why it's important the id is the same, as it is the *same*
        // exchange being routed.
        Exchange copy = ExchangeHelper.createCopy(current, true);

        // prepare for next run
        ExchangeHelper.prepareOutToIn(copy);

        // ensure stream caching is reset
        MessageHelper.resetStreamCache(copy.getIn());

        return copy;
    }

    protected AsyncProcessor createErrorHandler(Route route, Exchange exchange, AsyncProcessor processor, Endpoint endpoint) {
        AsyncProcessor answer = processor;

        boolean tryBlock = exchange.getProperty(ExchangePropertyKey.TRY_ROUTE_BLOCK, boolean.class);

        // do not wrap in error handler if we are inside a try block
        if (!tryBlock && route != null && errorHandler != null) {
            // wrap the producer in error handler so we have fine grained error handling on
            // the output side instead of the input side
            // this is needed to support redelivery on that output alone and not doing redelivery
            // for the entire routingslip/dynamic-router block again which will start from scratch again
            answer = errorHandler;
        }

        return answer;
    }

    protected boolean processExchange(
            final Endpoint endpoint, final Exchange exchange, final Exchange original,
            final AsyncCallback originalCallback, final RoutingSlipIterator iter, final boolean prototype) {

        // this does the actual processing so log at trace level
        if (LOG.isTraceEnabled()) {
            LOG.trace("Processing exchangeId: {} >>> {}", exchange.getExchangeId(), exchange);
        }

        // routing slip callback which is used when the step was routed asynchronously: the step has then been sent (its
        // ExchangeSentEvent fired) and its producer released, so continue with the remaining steps of the routing slip
        AsyncCallback callback = doneSync -> {
            if (!doneSync) {
                continueRoutingSlip(exchange, endpoint, original, originalCallback, iter);
            }
        };
        return producerCache.doInAsyncProducer(endpoint, exchange, callback, (p, ex, cb) -> {

            // rework error handling to support fine grained error handling
            Route route = ExchangeHelper.getRoute(ex);
            AsyncProcessor target = createErrorHandler(route, ex, p, endpoint);

            // set property which endpoint we send to and the producer that can do it
            ex.setProperty(ExchangePropertyKey.TO_ENDPOINT, endpoint.getEndpointUri());
            ex.setProperty(ExchangePropertyKey.SLIP_ENDPOINT, endpoint.getEndpointUri());
            // routing slip needs to have access to the producer
            // (the exchange can already have one, when this routing slip runs in a route that was called from a step of
            // another routing slip or dynamic router, whose error handler still needs it to redeliver that step)
            final Object previousProducer = ex.getProperty(ExchangePropertyKey.SLIP_PRODUCER);
            ex.setProperty(ExchangePropertyKey.SLIP_PRODUCER, p);

            return target.process(ex, new AsyncCallback() {
                public void done(boolean doneSync) {
                    // cleanup producer after usage, and restore the producer of the calling step if there was one
                    if (previousProducer != null) {
                        ex.setProperty(ExchangePropertyKey.SLIP_PRODUCER, previousProducer);
                    } else {
                        ex.removeProperty(ExchangePropertyKey.SLIP_PRODUCER);
                    }
                    // a routing slip or dynamic router in the route this step called changes the slip endpoint as well,
                    // so set it back to this step's endpoint, which a dynamic router expression sees after the step
                    ex.setProperty(ExchangePropertyKey.SLIP_ENDPOINT, endpoint.getEndpointUri());

                    // and stop prototype endpoints (also when this step completed asynchronously)
                    if (prototype) {
                        ServiceHelper.stopAndShutdownService(endpoint);
                    }

                    // the step is done: this fires its ExchangeSentEvent and releases the producer before the next step
                    // (when the step completed asynchronously, the callback above then continues the routing slip)
                    cb.done(doneSync);
                }
            });
        });
    }

    /**
     * Continues the routing slip with its remaining steps after a step (on stepExchange) that completed asynchronously
     * and has been sent (its ExchangeSentEvent fired and its producer released), and signals the original callback when
     * the routing slip is completely done (unless a remaining step completes asynchronously as well, which then
     * continues in the same way).
     */
    private void continueRoutingSlip(
            final Exchange stepExchange, final Endpoint endpoint, final Exchange original, final AsyncCallback originalCallback,
            final RoutingSlipIterator iter) {
        try {
            // continue processing the routing slip asynchronously
            Exchange current = prepareExchangeForRoutingSlip(stepExchange, endpoint);

            // as when the step completed synchronously: ignore an invalid endpoint of the step, and check for an error
            // before the next step is asked for (so a dynamic router is not called again after a failed step)
            ignoreInvalidEndpoint(current, endpoint);
            boolean more = continueProcessing(current, "so breaking out of the routing slip", LOG);

            while (more && iter.hasNext(current)) {

                Endpoint nextEndpoint;
                boolean prototype = cacheSize < 0;
                try {
                    final RecipientUriCache cache = uriCache;
                    Object recipient = iter.next(stepExchange);
                    recipient = ProcessorHelper.prepareRecipient(stepExchange, recipient, cache);
                    // enforce the optional allowed-schemes allow-list on the resolved dynamic recipient (CAMEL-24298)
                    ProcessorHelper.checkAllowedSchemes(allowedSchemes, recipient);
                    Endpoint existing = getExistingEndpoint(stepExchange, recipient);
                    if (existing == null) {
                        nextEndpoint = resolveEndpoint(stepExchange, recipient, prototype);
                    } else {
                        nextEndpoint = existing;
                        // we have an existing endpoint then its not a prototype scope
                        prototype = false;
                    }
                    // if no endpoint was resolved then try the next
                    if (nextEndpoint == null) {
                        continue;
                    }
                    if (cache != null) {
                        // keep only a uri that passed the allowed schemes and resolved to an endpoint
                        cache.put(recipient);
                    }
                } catch (Exception e) {
                    // error resolving endpoint so we should break out
                    current.setException(e);
                    break;
                }

                // prepare and process the routing slip
                final AsyncCallback cbNext = getNextCallback(prototype, nextEndpoint, originalCallback);
                boolean sync = processExchange(nextEndpoint, current, original, cbNext, iter, prototype);

                if (!sync) {
                    if (LOG.isTraceEnabled()) {
                        LOG.trace("Processing exchangeId: {} is continued being processed asynchronously",
                                original.getExchangeId());
                    }
                    // do not copy the exchange, as another thread may be processing it
                    return;
                }

                current = prepareExchangeForRoutingSlip(current, nextEndpoint);
                ignoreInvalidEndpoint(current, nextEndpoint);
                more = continueProcessing(current, "so breaking out of the routing slip", LOG);
            }

            // logging current as it contains the exchange that might have altered the payload and since
            // we are logging the completion if will be confusing if we log the original instead
            if (LOG.isTraceEnabled()) {
                LOG.trace("Processing complete for exchangeId: {} >>> {}", original.getExchangeId(), current);
            }

            // copy results back to the original exchange
            ExchangeHelper.copyResults(original, current);
        } catch (Exception e) {
            // fail the original exchange: the step exchange is a copy of it, unless the step was the first one, and the
            // original callback is called next (for example a dynamic router whose expression threw)
            original.setException(e);
        }

        // okay we are completely done with the routing slip
        // so we need to signal done on the original callback so it can continue
        originalCallback.done(false);
    }

    private void ignoreInvalidEndpoint(Exchange current, Endpoint endpoint) {
        if (isIgnoreInvalidEndpoints()) {
            FailedToCreateProducerException e = current.getException(FailedToCreateProducerException.class);
            if (e != null) {
                if (LOG.isDebugEnabled()) {
                    LOG.debug("Endpoint uri is invalid: {}. This exception will be ignored.", endpoint, e);
                }
                current.setException(null);
            }
        }
    }

    private static AsyncCallback getNextCallback(boolean prototype, Endpoint nextEndpoint, AsyncCallback cb) {
        final boolean prototypeEndpoint = prototype;
        AsyncCallback cbNext = doneNext -> {
            // and stop prototype endpoints
            if (prototypeEndpoint) {
                ServiceHelper.stopAndShutdownService(nextEndpoint);
            }
            cb.done(doneNext);
        };
        return cbNext;
    }

    @Override
    protected void doStart() throws Exception {
        if (producerCache == null) {
            if (cacheSize < 0) {
                producerCache = new EmptyProducerCache(this, camelContext);
                LOG.debug("RoutingSlip {} is not using ProducerCache", this);
            } else {
                producerCache = new DefaultProducerCache(this, camelContext, cacheSize);
                LOG.debug("RoutingSlip {} using ProducerCache with cacheSize={}", this, cacheSize);
            }
        }

        ServiceHelper.startService(producerCache, errorHandler);
        uriCache = cacheSize < 0 ? null : new RecipientUriCache();
    }

    @Override
    protected void doStop() throws Exception {
        uriCache = null;
        ServiceHelper.stopService(producerCache, errorHandler);
    }

    @Override
    protected void doShutdown() throws Exception {
        ServiceHelper.stopAndShutdownServices(producerCache, errorHandler);
    }

    public EndpointUtilizationStatistics getEndpointUtilizationStatistics() {
        return producerCache.getEndpointUtilizationStatistics();
    }

    /**
     * Creates the embedded processor to use when wrapping this routing slip in an error handler.
     */
    public AsyncProcessor newRoutingSlipProcessorForErrorHandler() {
        return new RoutingSlipProcessor();
    }

    /**
     * Embedded processor that routes to the routing slip that has been set via the exchange property
     * {@link Exchange#SLIP_PRODUCER}.
     */
    private static final class RoutingSlipProcessor extends AsyncProcessorSupport {

        @Override
        public boolean process(Exchange exchange, AsyncCallback callback) {
            AsyncProcessor producer = exchange.getProperty(ExchangePropertyKey.SLIP_PRODUCER, AsyncProcessor.class);
            if (producer == null) {
                // fail the exchange instead of throwing, as the callback must always be called
                exchange.setException(new IllegalStateException(
                        "No producer for the routing slip step in the exchange property " + Exchange.SLIP_PRODUCER));
                callback.done(true);
                return true;
            }
            return producer.process(exchange, callback);
        }

        @Override
        public String toString() {
            return "RoutingSlipProcessor";
        }
    }
}
