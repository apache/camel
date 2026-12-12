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

import java.util.concurrent.CompletableFuture;

import org.apache.camel.AsyncCallback;
import org.apache.camel.CamelContext;
import org.apache.camel.DelegateProcessor;
import org.apache.camel.EndpointSending;
import org.apache.camel.Exchange;
import org.apache.camel.NamedNode;
import org.apache.camel.Processor;
import org.apache.camel.spi.InterceptStrategy;
import org.apache.camel.support.AsyncCallbackToCompletableFutureAdapter;
import org.apache.camel.support.processor.DelegateAsyncProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * TraceProcessorsInterceptStrategy is used to wrap each processor calls and generate a Span for each process execution.
 */
public class TraceProcessorsInterceptStrategy implements InterceptStrategy {

    private static final Logger LOG = LoggerFactory.getLogger(TraceProcessorsInterceptStrategy.class);

    protected final Tracer tracer;

    public TraceProcessorsInterceptStrategy(Tracer tracer) {
        this.tracer = tracer;
    }

    @Override
    public Processor wrapProcessorInInterceptors(
            CamelContext camelContext,
            NamedNode processorDefinition, Processor target, Processor nextTarget)
            throws Exception {
        return new TraceProcessor(target, processorDefinition);
    }

    protected class TraceProcessor extends DelegateAsyncProcessor {
        protected final NamedNode processorDefinition;

        public TraceProcessor(Processor target, NamedNode processorDefinition) {
            super(target);
            this.processorDefinition = processorDefinition;
        }

        @Override
        public void process(Exchange exchange) throws Exception {
            // before this processor's own span begins, see Tracer.restoreTraceHeaders
            tracer.restoreTraceHeaders(exchange);
            String processorName = processorDefinition.getId() + "-" + processorDefinition.getShortName();
            if (shouldTrace(processorName, exchange)) {
                tracer.beginProcessorSpan(exchange, processorName);
                try {
                    processWithSpan(exchange);
                } catch (Throwable e) {
                    // do not replace the exception of the processor with a failure to end the span
                    endProcessorSpanKeepingFailure(exchange, processorName);
                    throw e;
                }
                if (exchange.getException() != null) {
                    endProcessorSpanKeepingFailure(exchange, processorName);
                } else {
                    tracer.endProcessorSpan(exchange, processorName);
                }
            } else {
                processWithSpan(exchange);
            }
        }

        protected void processWithSpan(Exchange exchange) throws Exception {
            Span activeSpan = tracer.getSpanStorageManager().peek(exchange);
            processWithActiveSpan(exchange, activeSpan);
        }

        protected void processWithActiveSpan(Exchange exchange, Span activeSpan) throws Exception {
            processor.process(exchange);
        }

        @Override
        public boolean process(Exchange exchange, AsyncCallback callback) {
            // before this processor's own span begins, see Tracer.restoreTraceHeaders
            tracer.restoreTraceHeaders(exchange);
            String processorName = processorDefinition.getId() + "-" + processorDefinition.getShortName();
            boolean started = false;
            if (shouldTrace(processorName, exchange)) {
                try {
                    tracer.beginProcessorSpan(exchange, processorName);
                    started = true;
                } catch (Exception e) {
                    exchange.setException(e);
                }
            }
            // only end the span when it was begun, as ending pulls the span on top of the exchange's span stack
            final boolean end = started;
            return processWithSpan(exchange, doneSync -> {
                try {
                    if (end) {
                        // end the span before the route continues: when the processor completed on another thread (such
                        // as an asynchronous delay), callback.done runs the next steps of the route inside this call,
                        // and they must not get this span as their parent
                        if (exchange.getException() != null) {
                            // do not replace an exception the processor has already set on the exchange
                            endProcessorSpanKeepingFailure(exchange, processorName);
                        } else {
                            try {
                                tracer.endProcessorSpan(exchange, processorName);
                            } catch (Exception e) {
                                exchange.setException(e);
                            }
                        }
                    }
                } finally {
                    callback.done(doneSync);
                }
            });
        }

        protected boolean processWithSpan(Exchange exchange, AsyncCallback callback) {
            Span activeSpan = tracer.getSpanStorageManager().peek(exchange);
            return processWithActiveSpan(exchange, callback, activeSpan);
        }

        protected boolean processWithActiveSpan(Exchange exchange, AsyncCallback callback, Span activeSpan) {
            return processor.process(exchange, callback);
        }

        @Override
        public CompletableFuture<Exchange> processAsync(Exchange exchange) {
            AsyncCallbackToCompletableFutureAdapter<Exchange> callback
                    = new AsyncCallbackToCompletableFutureAdapter<>(exchange);
            process(exchange, callback);
            return callback.getFuture();
        }

        /**
         * Ends the span of a processor that failed: a failure to end the span is logged, so that the exception of the
         * processor is kept.
         */
        private void endProcessorSpanKeepingFailure(Exchange exchange, String processorName) {
            try {
                tracer.endProcessorSpan(exchange, processorName);
            } catch (Exception e) {
                LOG.warn("Failed to end the processor span for {}. The exception of the processor is kept.",
                        processorName, e);
            }
        }

        private boolean shouldTrace(String processorName, Exchange exchange) {
            // skip processors that send to an endpoint (to, toD, wireTap, enrich)
            // unwrap through any delegate chain (e.g. otel scope wrapper) to find the real processor
            if (isEndpointSending(processor)) {
                return false;
            }
            if (tracer.isTraceCustomIdOnly()) {
                // skip all processors in routes without a custom routeId
                if (!tracer.isCustomIdRoute(exchange.getFromRouteId())) {
                    return false;
                }
                // within custom-id routes, only trace processors with an explicit .id()
                if (!processorDefinition.hasCustomIdAssigned()) {
                    return false;
                }
            }
            String shortName = processorDefinition.getShortName();
            boolean enabled = isCoreProcessEnabled(shortName) || isCustomProcessEnabled(shortName);
            return enabled && tracer.match(processorName, exchange.getContext());
        }

        private boolean isEndpointSending(Processor target) {
            Processor p = target;
            while (p != null) {
                if (p instanceof EndpointSending) {
                    return true;
                }
                if (p instanceof DelegateProcessor dp) {
                    p = dp.getProcessor();
                } else {
                    break;
                }
            }
            return false;
        }
    }

    private boolean isCoreProcessEnabled(String shortName) {
        return !tracer.isDisableCoreProcessors() && !"process".equals(shortName);
    }

    private boolean isCustomProcessEnabled(String shortName) {
        return tracer.isTraceProcessors() && "process".equals(shortName);
    }
}
