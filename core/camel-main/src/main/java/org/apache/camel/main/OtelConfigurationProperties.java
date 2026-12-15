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

import org.apache.camel.spi.BootstrapCloseable;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;

/**
 * Global configuration for OpenTelemetry
 */
@Configurer(extended = true)
public class OtelConfigurationProperties implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    @Metadata(description = "Whether to enable tracing with OpenTelemetry, using the deprecated camel-opentelemetry. Setting"
                            + " any other camel.opentelemetry option also enables it, unless this option is false.")
    private boolean enabled;

    @Metadata(defaultValue = "camel", required = true,
              description = "The name of the instrumentation scope of the OpenTelemetry tracer, used when no"
                            + " io.opentelemetry.api.trace.Tracer is in the registry.")
    private String instrumentationName = "camel";

    @Metadata(description = "Whether to encode the dashes in the names of the trace context headers when they are sent with"
                            + " messaging components such as JMS, whose property names cannot contain dashes.")
    private boolean encoding;

    @Metadata(description = "Endpoint URIs to leave out of tracing, separated by commas; with traceProcessors also the ids"
                            + " of the processors. A pattern is an exact value, a wildcard such as direct:* or a regular"
                            + " expression.")
    private String excludePatterns;

    @Metadata(description = "Whether to create a span for each processor (step) of the routes, in addition to the spans of"
                            + " the endpoints. Use excludePatterns to leave processors out by id.")
    private boolean traceProcessors;

    public OtelConfigurationProperties(MainConfigurationProperties parent) {
        this.parent = parent;
    }

    public MainConfigurationProperties end() {
        return parent;
    }

    @Override
    public void close() {
        parent = null;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Whether to enable tracing with OpenTelemetry, using the deprecated camel-opentelemetry. Setting any other
     * camel.opentelemetry option also enables it, unless this option is false.
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getInstrumentationName() {
        return instrumentationName;
    }

    /**
     * The name of the instrumentation scope of the OpenTelemetry tracer, used when no io.opentelemetry.api.trace.Tracer
     * is in the registry.
     */
    public void setInstrumentationName(String instrumentationName) {
        this.instrumentationName = instrumentationName;
    }

    public boolean isEncoding() {
        return encoding;
    }

    /**
     * Whether to encode the dashes in the names of the trace context headers when they are sent with messaging
     * components such as JMS, whose property names cannot contain dashes.
     */
    public void setEncoding(boolean encoding) {
        this.encoding = encoding;
    }

    public String getExcludePatterns() {
        return excludePatterns;
    }

    /**
     * Endpoint URIs to leave out of tracing, separated by commas; with traceProcessors also the ids of the processors.
     * A pattern is an exact value, a wildcard such as direct:* or a regular expression.
     */
    public void setExcludePatterns(String excludePatterns) {
        this.excludePatterns = excludePatterns;
    }

    public boolean isTraceProcessors() {
        return traceProcessors;
    }

    /**
     * Whether to create a span for each processor (step) of the routes, in addition to the spans of the endpoints. Use
     * excludePatterns to leave processors out by id.
     */
    public void setTraceProcessors(boolean traceProcessors) {
        this.traceProcessors = traceProcessors;
    }

    /**
     * The name of the instrumentation scope of the OpenTelemetry tracer, used when no io.opentelemetry.api.trace.Tracer
     * is in the registry.
     */
    public OtelConfigurationProperties withInstrumentationName(String instrumentationName) {
        this.instrumentationName = instrumentationName;
        return this;
    }

    /**
     * Whether to enable tracing with OpenTelemetry, using the deprecated camel-opentelemetry. Setting any other
     * camel.opentelemetry option also enables it, unless this option is false.
     */
    public OtelConfigurationProperties withEnabled(boolean enabled) {
        this.enabled = enabled;
        return this;
    }

    /**
     * Whether to encode the dashes in the names of the trace context headers when they are sent with messaging
     * components such as JMS, whose property names cannot contain dashes.
     */
    public OtelConfigurationProperties withEncoding(boolean encoding) {
        this.encoding = encoding;
        return this;
    }

    /**
     * Endpoint URIs to leave out of tracing, separated by commas; with traceProcessors also the ids of the processors.
     * A pattern is an exact value, a wildcard such as direct:* or a regular expression.
     */
    public OtelConfigurationProperties withExcludePatterns(String excludePatterns) {
        this.excludePatterns = excludePatterns;
        return this;
    }

    /**
     * Whether to create a span for each processor (step) of the routes, in addition to the spans of the endpoints. Use
     * excludePatterns to leave processors out by id.
     */
    public OtelConfigurationProperties withTraceProcessors(boolean traceProcessors) {
        this.traceProcessors = traceProcessors;
        return this;
    }

}
