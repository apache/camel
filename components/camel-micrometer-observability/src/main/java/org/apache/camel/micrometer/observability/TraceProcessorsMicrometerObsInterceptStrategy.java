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
package org.apache.camel.micrometer.observability;

import java.util.ArrayList;
import java.util.List;

import io.micrometer.tracing.BaggageInScope;
import io.micrometer.tracing.Tracer;
import org.apache.camel.AsyncCallback;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.NamedNode;
import org.apache.camel.Processor;
import org.apache.camel.telemetry.Span;
import org.apache.camel.telemetry.TraceProcessorsInterceptStrategy;

/**
 * TraceProcessorsMicrometerObsInterceptStrategy is used to wrap each processor calls and generate the scope required
 * for any custom Micrometer Observability activity in the processor to be available.
 */
public class TraceProcessorsMicrometerObsInterceptStrategy extends TraceProcessorsInterceptStrategy {

    private final Tracer micrometerTracer;

    public TraceProcessorsMicrometerObsInterceptStrategy(org.apache.camel.telemetry.Tracer tracer, Tracer micrometerObsTracer) {
        super(tracer);
        this.micrometerTracer = micrometerObsTracer;
    }

    @Override
    public Processor wrapProcessorInInterceptors(
            CamelContext camelContext,
            NamedNode processorDefinition, Processor target, Processor nextTarget)
            throws Exception {
        return new MicrometerTraceProcessor(target, processorDefinition);
    }

    private class MicrometerTraceProcessor extends TraceProcessor {

        public MicrometerTraceProcessor(Processor target, NamedNode processorDefinition) {
            super(target, processorDefinition);
        }

        @Override
        protected void processWithActiveSpan(Exchange exchange, Span activeSpan) throws Exception {
            if (activeSpan != null) {
                MicrometerObservabilitySpanAdapter microObsSpan = (MicrometerObservabilitySpanAdapter) activeSpan;
                try (Tracer.SpanInScope scope = micrometerTracer.withSpan(microObsSpan.getSpan());
                     ScopedBaggages scopedBaggages = new ScopedBaggages(getBaggageFromProperties(exchange))) {
                    processor.process(exchange);
                }
            } else {
                processor.process(exchange);
            }
        }

        @Override
        protected boolean processWithActiveSpan(Exchange exchange, AsyncCallback callback, Span activeSpan) {
            if (activeSpan != null) {
                MicrometerObservabilitySpanAdapter microObsSpan = (MicrometerObservabilitySpanAdapter) activeSpan;
                try (Tracer.SpanInScope scope = micrometerTracer.withSpan(microObsSpan.getSpan());
                     ScopedBaggages scopedBaggages = new ScopedBaggages(getBaggageFromProperties(exchange))) {
                    return processor.process(exchange, callback);
                }
            } else {
                return processor.process(exchange, callback);
            }
        }

        // We inspect the exchange in order to find any baggage variable
        private List<BaggageInScope> getBaggageFromProperties(Exchange exchange) {
            List<BaggageInScope> baggages = new ArrayList<>();

            for (String propertyKey : exchange.getProperties().keySet()) {
                String key = getBaggageVar(propertyKey);
                if (key != null) {
                    String value = exchange.getProperty(propertyKey) == null
                            ? null : exchange.getProperty(propertyKey).toString();
                    baggages.add(micrometerTracer.createBaggageInScope(key, value));
                }
            }

            return baggages;
        }

        private String getBaggageVar(String key) {
            if (key == null || !key.startsWith(org.apache.camel.telemetry.Tracer.BAGGAGE_PROPERTY)) {
                return null;
            }

            return key.substring(org.apache.camel.telemetry.Tracer.BAGGAGE_PROPERTY.length());
        }
    }
}

class ScopedBaggages implements AutoCloseable {

    private final List<BaggageInScope> baggages;

    public ScopedBaggages(List<BaggageInScope> baggages) {
        this.baggages = new ArrayList<>(baggages);
    }

    @Override
    public void close() {
        RuntimeException failure = null;
        for (int i = baggages.size() - 1; i >= 0; i--) {
            try {
                baggages.get(i).close();
            } catch (Exception e) {
                if (failure == null) {
                    failure = new RuntimeException(
                            "Failed to close baggage scopes", e);
                } else {
                    failure.addSuppressed(e);
                }
            }
        }

        if (failure != null) {
            throw failure;
        }
    }
}
