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

import java.util.ArrayList;
import java.util.List;

import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncProcessor;
import org.apache.camel.AsyncProducer;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Predicate;
import org.apache.camel.Route;
import org.apache.camel.spi.InterceptSendToEndpoint;
import org.apache.camel.support.AsyncProcessorConverterHelper;
import org.apache.camel.support.DefaultAsyncProducer;
import org.apache.camel.support.DefaultInterceptSendToEndpoint;
import org.apache.camel.support.DefaultInterceptSendToEndpoint.Interceptor;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.service.ServiceHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.processor.PipelineHelper.continueProcessing;

/**
 * {@link org.apache.camel.Processor} used to interceptor and detour the routing when using the
 * {@link DefaultInterceptSendToEndpoint} functionality.
 */
public class InterceptSendToEndpointProcessor extends DefaultAsyncProducer {

    private static final Logger LOG = LoggerFactory.getLogger(InterceptSendToEndpointProcessor.class);

    // the interceptors whose own steps (before or after) are running on the exchange: a send from those steps does not
    // go through them again, or interceptSendToEndpoint("*").to("mock:x") would intercept its own send to mock:x forever
    private static final String ACTIVE_INTERCEPTORS = "CamelInterceptSendToEndpointActive";

    private final InterceptSendToEndpoint endpoint;
    private final Endpoint delegate;
    private final AsyncProducer producer;
    private final boolean skip;
    private final Predicate onWhen;
    private AsyncProcessor pipeline;
    private AsyncProcessor after;
    private Interceptor interceptor;

    public InterceptSendToEndpointProcessor(InterceptSendToEndpoint endpoint, Endpoint delegate, AsyncProducer producer,
                                            boolean skip, Predicate onWhen) {
        super(delegate);
        this.endpoint = endpoint;
        this.delegate = delegate;
        this.producer = producer;
        this.skip = skip;
        this.onWhen = onWhen != null ? onWhen : p -> true;
    }

    @Override
    public Endpoint getEndpoint() {
        return producer.getEndpoint();
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        // process the detour so we do the detour routing
        if (LOG.isDebugEnabled()) {
            LOG.debug("Sending to endpoint: {} is intercepted and detoured to: {} for exchange: {}", getEndpoint(),
                    endpoint.getBefore(), exchange);
        }
        List<Interceptor> all = chain(exchange);
        List<Interceptor> chain = withoutActive(exchange, all);
        if (chain.isEmpty() && !all.isEmpty()) {
            // a send from the steps of the interceptors themselves: it keeps the endpoint they intercepted
            return producer.process(exchange, callback);
        }
        exchange.setProperty(ExchangePropertyKey.INTERCEPTED_ENDPOINT, delegate.getEndpointUri());
        if (chain.isEmpty()) {
            // no interceptor (anymore) so send to the endpoint
            return producer.process(exchange, callback);
        }
        return process(exchange, chain, 0, callback);
    }

    /**
     * The interceptors to use in their fixed order: the interceptors of the route that is sending (or when the route
     * has none, the interceptors of the first route that registered one), and then the interceptor of the endpoint
     * itself (such as a mock).
     */
    private List<Interceptor> chain(Exchange exchange) {
        List<Interceptor> routes = routeInterceptors(exchange);
        if (routes.isEmpty()) {
            return this.interceptor != null ? List.of(this.interceptor) : List.of();
        }
        if (this.interceptor == null) {
            return routes;
        }
        List<Interceptor> answer = new ArrayList<>(routes.size() + 1);
        answer.addAll(routes);
        answer.add(this.interceptor);
        return answer;
    }

    /**
     * The chain without the interceptors whose own steps are making this send.
     */
    @SuppressWarnings("unchecked")
    private static List<Interceptor> withoutActive(Exchange exchange, List<Interceptor> chain) {
        List<Interceptor> active = exchange.getProperty(ACTIVE_INTERCEPTORS, List.class);
        if (active == null || active.isEmpty() || chain.isEmpty()) {
            return chain;
        }
        List<Interceptor> answer = new ArrayList<>(chain.size());
        for (Interceptor i : chain) {
            if (!containsSame(active, i)) {
                answer.add(i);
            }
        }
        return answer;
    }

    private static boolean containsSame(List<Interceptor> list, Interceptor interceptor) {
        for (Interceptor i : list) {
            if (i == interceptor) {
                return true;
            }
        }
        return false;
    }

    /**
     * Marks the interceptor as running its own steps on the exchange, and returns the marks before, to restore when the
     * steps are done. The list is never changed in place: a copy of the exchange made by the steps (a multicast, a wire
     * tap) keeps the marks it was made with.
     */
    @SuppressWarnings("unchecked")
    private static List<Interceptor> markActive(Exchange exchange, Interceptor interceptor) {
        List<Interceptor> before = exchange.getProperty(ACTIVE_INTERCEPTORS, List.class);
        List<Interceptor> answer = new ArrayList<>(before != null ? before.size() + 1 : 1);
        if (before != null) {
            answer.addAll(before);
        }
        answer.add(interceptor);
        exchange.setProperty(ACTIVE_INTERCEPTORS, List.copyOf(answer));
        return before;
    }

    private static void restoreActive(Exchange exchange, List<Interceptor> before) {
        if (before == null) {
            exchange.removeProperty(ACTIVE_INTERCEPTORS);
        } else {
            exchange.setProperty(ACTIVE_INTERCEPTORS, before);
        }
    }

    private List<Interceptor> routeInterceptors(Exchange exchange) {
        if (!(endpoint instanceof DefaultInterceptSendToEndpoint dise)) {
            return List.of();
        }
        List<Interceptor> all = dise.getInterceptors();
        if (all.isEmpty()) {
            return List.of();
        }
        Route route = ExchangeHelper.getRoute(exchange);
        String routeId = route != null ? route.getRouteId() : null;
        List<Interceptor> answer = interceptorsOfRoute(all, routeId);
        if (answer.isEmpty()) {
            // the route that is sending has no interceptor (or it is not sent from a route)
            // so use the interceptors of the first route that registered one
            answer = interceptorsOfRoute(all, all.get(0).routeId());
        }
        return answer;
    }

    private static List<Interceptor> interceptorsOfRoute(List<Interceptor> all, String routeId) {
        if (routeId == null) {
            return List.of();
        }
        List<Interceptor> answer = null;
        for (Interceptor i : all) {
            if (routeId.equals(i.routeId())) {
                if (answer == null) {
                    answer = new ArrayList<>(1);
                }
                answer.add(i);
            }
        }
        return answer != null ? answer : List.of();
    }

    private boolean process(Exchange exchange, List<Interceptor> chain, int index, AsyncCallback callback) {
        if (index == chain.size()) {
            // route to original destination
            return producer.process(exchange, callback);
        }
        Interceptor current = chain.get(index);
        if (index > 0) {
            // each interceptor only sees whether its own onWhen predicate matched
            exchange.removeProperty(ExchangePropertyKey.INTERCEPT_SEND_TO_ENDPOINT_WHEN_MATCHED);
        }
        AsyncProcessor before = AsyncProcessorConverterHelper.convert(current.before());
        // what the rest of the chain returned: read only when the before was done on this thread, before it returned
        boolean[] rest = { true };
        List<Interceptor> marks = markActive(exchange, current);
        boolean sync = before.process(exchange, doneSync -> {
            restoreActive(exchange, marks);
            rest[0] = afterBefore(exchange, chain, index, current, callback, doneSync);
        });
        // the value the callback is called with: false when the before or the rest of the chain went asynchronous
        return sync && rest[0];
    }

    /**
     * Goes on after the before processor of the interceptor, and returns whether the rest was done synchronously. The
     * callback is called with false when the before or anything after it was asynchronous, so it gets the value that
     * {@link #process(Exchange, AsyncCallback)} returns (the contract of {@link AsyncProcessor}).
     */
    private boolean afterBefore(
            Exchange exchange, List<Interceptor> chain, int index, Interceptor current, AsyncCallback callback,
            boolean doneSync) {
        // Decide whether to continue or not; similar logic to the Pipeline
        // check for error if so we should break out
        if (!continueProcessing(exchange, "skip sending to original intended destination: " + getEndpoint(), LOG)) {
            callback.done(doneSync);
            return doneSync;
        }

        // if the interceptor has predicate, then we should only skip if matched
        Boolean whenMatches = (Boolean) exchange.getProperty(ExchangePropertyKey.INTERCEPT_SEND_TO_ENDPOINT_WHEN_MATCHED);
        boolean matched = whenMatches == null || whenMatches;
        if (current.skip() && matched) {
            if (LOG.isDebugEnabled()) {
                LOG.debug("Skip sending exchange to original intended destination: {} for exchange: {}",
                        getEndpoint(), exchange);
            }
            callback.done(doneSync);
            return doneSync;
        }

        ExchangeHelper.prepareOutToIn(exchange);

        AsyncCallback ac1 = doneSync1 -> {
            exchange.removeProperty(ExchangePropertyKey.INTERCEPT_SEND_TO_ENDPOINT_WHEN_MATCHED);
            callback.done(doneSync && doneSync1);
        };
        AsyncCallback next = ac1;
        // what the after processor returned: read only when the rest of the chain was done on this thread
        boolean[] afterSync = { true };
        if (current.after() != null && matched) {
            AsyncProcessor after = AsyncProcessorConverterHelper.convert(current.after());
            next = doneSync2 -> {
                List<Interceptor> marks = markActive(exchange, current);
                afterSync[0] = after.process(exchange, doneSync3 -> {
                    restoreActive(exchange, marks);
                    ac1.done(doneSync2 && doneSync3);
                });
            };
        }

        // route to the next interceptor (or the original destination) and when done, then
        // optional route to the after processor
        boolean sync = process(exchange, chain, index + 1, next);
        return doneSync && sync && afterSync[0];
    }

    @Override
    public boolean isSingleton() {
        return producer.isSingleton();
    }

    @Override
    protected void doBuild() throws Exception {
        CamelContextAware.trySetCamelContext(producer, endpoint.getCamelContext());

        // the interceptor of the endpoint itself (such as a mock)
        if (endpoint.getBefore() != null || endpoint.getAfter() != null) {
            pipeline = new FilterProcessor(getEndpoint().getCamelContext(), onWhen, endpoint.getBefore());
            if (endpoint.getAfter() != null) {
                after = AsyncProcessorConverterHelper.convert(endpoint.getAfter());
            }
            interceptor = new Interceptor(null, pipeline, after, skip);
        }
        ServiceHelper.buildService(producer, pipeline, after);
    }

    @Override
    protected void doInit() throws Exception {
        ServiceHelper.initService(producer, pipeline, after);
    }

    @Override
    protected void doStart() throws Exception {
        ServiceHelper.startService(producer, pipeline, after);
    }

    @Override
    public void doStop() {
        // do not stop before/after as it should only be stopped when the interceptor stops
        // we should stop the producer here
        ServiceHelper.stopService(producer);
    }

    @Override
    protected void doShutdown() throws Exception {
        ServiceHelper.stopAndShutdownServices(producer, pipeline);
    }
}
