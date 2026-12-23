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
package org.apache.camel.component.jetty;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;

import org.apache.camel.http.common.CamelServlet;
import org.apache.camel.http.common.HttpConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The filter of a connector that runs the servlet filters of the endpoint that serves the request.
 * <p>
 * It is mapped once to every path of the connector. For each request it finds the consumer with the
 * {@link org.apache.camel.http.common.ServletResolveConsumerStrategy} of the {@link CamelServlet}, the same way the
 * servlet does, and runs the filters of that consumer. The filters of an endpoint therefore run once for each request
 * the endpoint serves, whether the request matches a Rest DSL path template, uses another letter case or a trailing
 * slash, or is below the path with matchOnUriPrefix, and they do not run for requests of other endpoints.
 * <p>
 * The filters of a consumer are added when it connects and removed when it disconnects. A filter instance that several
 * consumers of the connector use is initialized once, by the first one, and destroyed when the last one is removed.
 */
final class CamelEndpointFilters implements Filter {

    private static final Logger LOG = LoggerFactory.getLogger(CamelEndpointFilters.class);

    private final CamelServlet servlet;
    private final ServletContext servletContext;
    // the filters of each consumer, in the order they run (each list is immutable)
    private final Map<HttpConsumer, List<SharedFilter>> filtersByConsumer = new ConcurrentHashMap<>();
    // the filter instances in use, by identity (guarded by lock)
    private final Map<Filter, SharedFilter> inUse = new IdentityHashMap<>();
    private final Lock lock = new ReentrantLock();

    CamelEndpointFilters(CamelServlet servlet, ServletContext servletContext) {
        this.servlet = servlet;
        this.servletContext = servletContext;
    }

    /**
     * Adds a filter to the filters of the consumer, after the ones it already has, and initializes the filter with the
     * given init parameters unless another consumer already uses the same instance.
     */
    void addFilter(HttpConsumer consumer, Filter filter, Map<String, ?> initParameters) throws ServletException {
        lock.lock();
        try {
            SharedFilter shared = inUse.get(filter);
            if (shared == null) {
                Filter wrapper = new CamelFilterWrapper(filter);
                wrapper.init(new Config(filter, servletContext, initParameters));
                shared = new SharedFilter(filter, wrapper);
                inUse.put(filter, shared);
            }
            shared.users++;
            List<SharedFilter> filters = new ArrayList<>(filtersByConsumer.getOrDefault(consumer, List.of()));
            filters.add(shared);
            filtersByConsumer.put(consumer, List.copyOf(filters));
        } finally {
            lock.unlock();
        }
    }

    /**
     * Removes the filters of the consumer, and destroys the filter instances that no other consumer uses.
     */
    void removeFilters(HttpConsumer consumer) {
        lock.lock();
        try {
            List<SharedFilter> filters = filtersByConsumer.remove(consumer);
            if (filters == null) {
                return;
            }
            for (SharedFilter shared : filters) {
                if (--shared.users == 0) {
                    inUse.remove(shared.filter);
                    try {
                        shared.wrapper.destroy();
                    } catch (RuntimeException e) {
                        LOG.warn("Error destroying filter {} due to: {}", shared.filter, e.getMessage(), e);
                    }
                }
            }
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        List<SharedFilter> filters = null;
        // a re-dispatched request has run the filters already
        if (!filtersByConsumer.isEmpty() && request instanceof HttpServletRequest httpRequest
                && request.getAttribute(CamelContinuationServlet.EXCHANGE_ATTRIBUTE_NAME) == null) {
            HttpConsumer consumer = servlet.getServletResolveConsumerStrategy().resolve(httpRequest, servlet.getConsumers());
            if (consumer != null) {
                filters = filtersByConsumer.get(consumer);
            }
        }
        if (filters == null) {
            chain.doFilter(request, response);
        } else {
            new Chain(filters, chain).doFilter(request, response);
        }
    }

    @Override
    public void init(FilterConfig filterConfig) {
        // the filters of the consumers are initialized when they are added
    }

    @Override
    public void destroy() {
        // the filters of the consumers are destroyed when they are removed
    }

    private static final class SharedFilter {
        private final Filter filter;
        private final Filter wrapper;
        private int users;

        private SharedFilter(Filter filter, Filter wrapper) {
            this.filter = filter;
            this.wrapper = wrapper;
        }
    }

    /**
     * Runs the filters of a consumer, then the rest of the chain of the connector.
     */
    private static final class Chain implements FilterChain {
        private final List<SharedFilter> filters;
        private final FilterChain next;
        private int position;

        private Chain(List<SharedFilter> filters, FilterChain next) {
            this.filters = filters;
            this.next = next;
        }

        @Override
        public void doFilter(ServletRequest request, ServletResponse response) throws IOException, ServletException {
            if (position < filters.size()) {
                filters.get(position++).wrapper.doFilter(request, response, this);
            } else {
                next.doFilter(request, response);
            }
        }
    }

    private static final class Config implements FilterConfig {
        private final String name;
        private final ServletContext servletContext;
        private final Map<String, ?> initParameters;

        private Config(Filter filter, ServletContext servletContext, Map<String, ?> initParameters) {
            this.name = filter.getClass().getName() + "-" + Integer.toHexString(System.identityHashCode(filter));
            this.servletContext = servletContext;
            this.initParameters = initParameters != null ? initParameters : Map.of();
        }

        @Override
        public String getFilterName() {
            return name;
        }

        @Override
        public ServletContext getServletContext() {
            return servletContext;
        }

        @Override
        public String getInitParameter(String name) {
            Object value = initParameters.get(name);
            return value != null ? value.toString() : null;
        }

        @Override
        public Enumeration<String> getInitParameterNames() {
            return Collections.enumeration(initParameters.keySet());
        }
    }
}
