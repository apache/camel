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

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.NamedNode;
import org.apache.camel.NamedRoute;
import org.apache.camel.StaticService;
import org.jspecify.annotations.Nullable;

/**
 * SPI for intercepting {@link org.apache.camel.Exchange} flow at each EIP node in a route for tracing and debugging
 * purposes.
 * <p>
 * The tracer hooks into the routing pipeline at every {@link org.apache.camel.NamedNode} EIP and fires
 * {@link #traceBeforeNode}/{@link #traceAfterNode} around each step, plus
 * {@link #traceBeforeRoute}/{@link #traceAfterRoute} for the route entry and exit. Two built-in implementations exist:
 * {@link BacklogTracer} (buffered in-memory capture accessible via JMX or the developer console) and the OpenTelemetry
 * tracer in {@code camel-opentelemetry} (exports spans to distributed tracing backends).
 * <p>
 * Tracers support a standby mode: when {@link #isStandby()} is {@code true} the tracer is wired into the pipeline at
 * startup but does not record anything until manually enabled, which avoids restart overhead when toggling tracing via
 * JMX at runtime. The {@link #setTracePattern(String)} and {@link #setTraceTemplates(boolean)} options limit which
 * nodes are traced to reduce verbosity.
 * <p>
 * See <a href="https://camel.apache.org/manual/tracer.html">Tracer</a> in the Camel user manual.
 *
 * @see   BacklogTracer
 * @see   ManagementStrategy
 * @since 3.0
 */
public interface Tracer extends StaticService {

    /**
     * Whether or not to trace the given processor definition.
     *
     * @param  definition the processor definition
     * @return            <code>true</code> to trace, <code>false</code> to skip tracing
     */
    boolean shouldTrace(NamedNode definition);

    /**
     * Trace before the route (eg input to route)
     *
     * @param route    the route EIP
     * @param exchange the exchange
     */
    void traceBeforeRoute(NamedRoute route, Exchange exchange);

    /**
     * Trace before the given node
     *
     * @param node     the node EIP
     * @param exchange the exchange
     */
    void traceBeforeNode(NamedNode node, Exchange exchange);

    /**
     * Trace after the given node
     *
     * @param node     the node EIP
     * @param exchange the exchange
     */
    void traceAfterNode(NamedNode node, Exchange exchange);

    /**
     * Trace when an Exchange was sent to a given endpoint
     *
     * @param node     the node EIP
     * @param exchange the exchange
     * @param endpoint the endpoint the exchange was sent to
     * @param elapsed  time in millis for sending the exchange
     */
    void traceSentNode(NamedNode node, Exchange exchange, Endpoint endpoint, long elapsed);

    /**
     * Trace after the route (eg output from route)
     *
     * @param route    the route EIP
     * @param exchange the exchange
     */
    void traceAfterRoute(NamedRoute route, Exchange exchange);

    /**
     * Number of traced messages
     */
    long getTraceCounter();

    /**
     * Reset trace counter
     */
    void resetTraceCounter();

    /**
     * Whether the tracer is enabled
     */
    boolean isEnabled();

    /**
     * Whether the tracer is enabled
     */
    void setEnabled(boolean enabled);

    /**
     * Whether the tracer is standby.
     * <p>
     * If a tracer is in standby then the tracer is activated during startup and are ready to be enabled manually via
     * JMX or calling the enabled method.
     */
    boolean isStandby();

    /**
     * Whether the tracer is standby.
     * <p>
     * If a tracer is in standby then the tracer is activated during startup and are ready to be enabled manually via
     * JMX or calling the enabled method.
     */
    void setStandby(boolean standby);

    /**
     * Whether to trace routes that are created from Rest DSL.
     */
    boolean isTraceRests();

    /**
     * Whether to trace routes that are created from route templates or kamelets.
     */
    void setTraceRests(boolean traceRests);

    /**
     * Whether tracing should trace inner details from route templates (or kamelets). Turning this off can reduce the
     * verbosity of tracing when using many route templates, and allow to focus on tracing your own Camel routes only.
     */
    boolean isTraceTemplates();

    /**
     * Whether tracing should trace inner details from route templates (or kamelets). Turning this off can reduce the
     * verbosity of tracing when using many route templates, and allow to focus on tracing your own Camel routes only.
     */
    void setTraceTemplates(boolean traceTemplates);

    /**
     * Tracing pattern to match which node EIPs to trace. For example to match all To EIP nodes, use to*. The pattern
     * matches by node and route id's Multiple patterns can be separated by comma.
     */
    @Nullable
    String getTracePattern();

    /**
     * Tracing pattern to match which node EIPs to trace. For example to match all To EIP nodes, use to*. The pattern
     * matches by node and route id's Multiple patterns can be separated by comma.
     */
    void setTracePattern(@Nullable String tracePattern);

    /**
     * Whether to include tracing of before/after routes to trace the input and responses of routes.
     */
    boolean isTraceBeforeAndAfterRoute();

    /**
     * Whether to include tracing of before/after routes to trace the input and responses of routes.
     */
    void setTraceBeforeAndAfterRoute(boolean traceBeforeAndAfterRoute);

    /**
     * To use a custom exchange formatter for formatting the output of the {@link Exchange} in the trace logs.
     */
    ExchangeFormatter getExchangeFormatter();

    /**
     * To use a custom exchange formatter for formatting the output of the {@link Exchange} in the trace logs.
     */
    void setExchangeFormatter(ExchangeFormatter exchangeFormatter);
}
