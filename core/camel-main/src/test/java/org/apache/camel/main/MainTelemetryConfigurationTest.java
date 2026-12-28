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
package org.apache.camel.main;

import java.util.HashMap;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.spi.CamelTracingService;
import org.apache.camel.support.PropertyBindingSupport;
import org.apache.camel.support.service.ServiceSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The camel.opentelemetry2 and camel.telemetryDev options are set on the tracer (camel-opentelemetry2 and
 * camel-telemetry-dev are not on the classpath of camel-main, so a tracer with the same options stands in for them).
 */
public class MainTelemetryConfigurationTest {

    /**
     * Has the options of org.apache.camel.telemetry.Tracer, the base class of the tracers of camel-opentelemetry2 and
     * camel-telemetry-dev.
     */
    public static class MyTracer extends ServiceSupport implements CamelTracingService {
        private CamelContext camelContext;
        private String excludePatterns;
        private String includePatterns;
        private boolean traceProcessors;
        private boolean disableCoreProcessors;
        private boolean traceCustomIdOnly;
        private boolean traceHeadersInclusion;
        private String stableSemanticConventions;
        private String traceFormat;

        @Override
        public CamelContext getCamelContext() {
            return camelContext;
        }

        @Override
        public void setCamelContext(CamelContext camelContext) {
            this.camelContext = camelContext;
        }

        public String getExcludePatterns() {
            return excludePatterns;
        }

        public void setExcludePatterns(String excludePatterns) {
            this.excludePatterns = excludePatterns;
        }

        public String getIncludePatterns() {
            return includePatterns;
        }

        public void setIncludePatterns(String includePatterns) {
            this.includePatterns = includePatterns;
        }

        public boolean isTraceProcessors() {
            return traceProcessors;
        }

        public void setTraceProcessors(boolean traceProcessors) {
            this.traceProcessors = traceProcessors;
        }

        public boolean isDisableCoreProcessors() {
            return disableCoreProcessors;
        }

        public void setDisableCoreProcessors(boolean disableCoreProcessors) {
            this.disableCoreProcessors = disableCoreProcessors;
        }

        public boolean isTraceCustomIdOnly() {
            return traceCustomIdOnly;
        }

        public void setTraceCustomIdOnly(boolean traceCustomIdOnly) {
            this.traceCustomIdOnly = traceCustomIdOnly;
        }

        public boolean isTraceHeadersInclusion() {
            return traceHeadersInclusion;
        }

        public void setTraceHeadersInclusion(boolean traceHeadersInclusion) {
            this.traceHeadersInclusion = traceHeadersInclusion;
        }

        public String getStableSemanticConventions() {
            return stableSemanticConventions;
        }

        public void setStableSemanticConventions(String stableSemanticConventions) {
            this.stableSemanticConventions = stableSemanticConventions;
        }

        public String getTraceFormat() {
            return traceFormat;
        }

        public void setTraceFormat(String traceFormat) {
            this.traceFormat = traceFormat;
        }
    }

    @Test
    public void testOtel2Options() {
        MyTracer tracer = new MyTracer();
        Main main = new Main();
        main.bind("myTracer", tracer);
        main.addProperty("camel.opentelemetry2.traceHeadersInclusion", "true");
        main.addProperty("camel.opentelemetry2.traceCustomIdOnly", "true");
        main.addProperty("camel.opentelemetry2.disableCoreProcessors", "true");
        main.addProperty("camel.opentelemetry2.stableSemanticConventions", "http");
        main.addProperty("camel.opentelemetry2.includePatterns", "direct:*");
        main.start();
        try {
            assertTrue(tracer.isStarted());
            assertTrue(tracer.isTraceHeadersInclusion());
            assertTrue(tracer.isTraceCustomIdOnly());
            assertTrue(tracer.isDisableCoreProcessors());
            assertEquals("http", tracer.getStableSemanticConventions());
            assertFalse(tracer.isTraceProcessors());
            assertEquals("direct:*", tracer.getIncludePatterns());
        } finally {
            main.stop();
        }
    }

    @Test
    public void testOtel2DeprecatedOptionsIgnored() {
        MyTracer tracer = new MyTracer();
        Main main = new Main();
        main.bind("myTracer", tracer);
        // the tracer has no such options, and they do not fail the startup
        main.addProperty("camel.opentelemetry2.instrumentationName", "foo");
        main.addProperty("camel.opentelemetry2.encoding", "true");
        main.addProperty("camel.opentelemetry2.traceProcessors", "true");
        main.start();
        try {
            assertTrue(tracer.isStarted());
            assertTrue(tracer.isTraceProcessors());
        } finally {
            main.stop();
        }
    }

    @Test
    public void testTelemetryDevOptions() {
        MyTracer tracer = new MyTracer();
        Main main = new Main();
        main.bind("myTracer", tracer);
        main.addProperty("camel.telemetryDev.traceHeadersInclusion", "true");
        main.addProperty("camel.telemetryDev.traceCustomIdOnly", "true");
        main.addProperty("camel.telemetryDev.disableCoreProcessors", "true");
        main.addProperty("camel.telemetryDev.stableSemanticConventions", "http");
        main.addProperty("camel.telemetryDev.traceFormat", "tree");
        main.start();
        try {
            assertTrue(tracer.isStarted());
            assertTrue(tracer.isTraceHeadersInclusion());
            assertTrue(tracer.isTraceCustomIdOnly());
            assertTrue(tracer.isDisableCoreProcessors());
            assertEquals("http", tracer.getStableSemanticConventions());
            assertEquals("tree", tracer.getTraceFormat());
        } finally {
            main.stop();
        }
    }

    @Test
    public void testConfigurationPropertiesBinding() {
        // the options documented in main.adoc bind to the configuration classes
        Main main = new Main();
        main.start();
        try {
            CamelContext context = main.getCamelContext();
            Otel2ConfigurationProperties otel2 = new Otel2ConfigurationProperties(null);
            PropertyBindingSupport.build().withIgnoreCase(true).bind(context, otel2, options());
            assertTrue(otel2.isTraceHeadersInclusion());
            assertTrue(otel2.isTraceCustomIdOnly());
            assertTrue(otel2.isDisableCoreProcessors());
            assertEquals("http", otel2.getStableSemanticConventions());

            TelemetryDevConfigurationProperties dev = new TelemetryDevConfigurationProperties(null);
            PropertyBindingSupport.build().withIgnoreCase(true).bind(context, dev, options());
            assertTrue(dev.isTraceHeadersInclusion());
            assertTrue(dev.isTraceCustomIdOnly());
            assertTrue(dev.isDisableCoreProcessors());
            assertEquals("http", dev.getStableSemanticConventions());
        } finally {
            main.stop();
        }
    }

    private static Map<String, Object> options() {
        Map<String, Object> options = new HashMap<>();
        options.put("traceHeadersInclusion", "true");
        options.put("traceCustomIdOnly", "true");
        options.put("disableCoreProcessors", "true");
        options.put("stableSemanticConventions", "http");
        return options;
    }
}
