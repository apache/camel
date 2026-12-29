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
 * Global configuration for OpenTelemetry 2 (based on camel-telemetry)
 */
@Configurer(extended = true)
public class Otel2ConfigurationProperties implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    @Metadata(description = "Whether to enable tracing with OpenTelemetry, using camel-opentelemetry2. Setting any other"
                            + " camel.opentelemetry2 option also enables it, unless this option is false. Not used when"
                            + " camel.opentelemetry is enabled, as only one tracer is installed.")
    private boolean enabled;

    @Deprecated(since = "4.25.0")
    @Metadata(defaultValue = "camel", required = true,
              description = "Not used: camel-opentelemetry2 always names the instrumentation scope camel, and has no such"
                            + " option to set.",
              deprecationNote = "Not used: camel-opentelemetry2 always names the instrumentation scope camel, and has no"
                                + " such option to set. Setting it is ignored, and the option will be removed in a future"
                                + " release.")
    private String instrumentationName = "camel";

    @Deprecated(since = "4.25.0")
    @Metadata(description = "Not used: camel-opentelemetry2 always encodes the dashes in the names of the trace context"
                            + " headers of JMS messages, and has no such option to set.",
              deprecationNote = "Not used: camel-opentelemetry2 always encodes the dashes in the names of the trace"
                                + " context headers of JMS messages, and has no such option to set. Setting it is ignored,"
                                + " and the option will be removed in a future release.")
    private boolean encoding;

    @Metadata(description = "Endpoint URIs and processors to leave out of tracing, separated by commas. A processor is"
                            + " matched by its id and type, such as log1-log. A pattern is an exact value, a wildcard such as"
                            + " direct:* or a regular expression.")
    private String excludePatterns;

    @Metadata(description = "Endpoint URIs and processors to trace, separated by commas; when set, only the matching ones"
                            + " are traced, and excludePatterns still applies. A processor is matched by its id and type, such"
                            + " as log1-log. All are traced when not set.")
    private String includePatterns;

    @Metadata(description = "Whether to also create spans for the custom processors (the process steps) of the routes. The"
                            + " other processors get spans unless disableCoreProcessors is true.")
    private boolean traceProcessors;

    @Metadata(description = "Whether to leave the core processors of the routes (the EIPs such as log, bean or choice) out"
                            + " of tracing, so only the routes, the endpoints and, with traceProcessors, the custom processors"
                            + " get spans.")
    private boolean disableCoreProcessors;

    @Metadata(description = "Whether to trace only the routes and processors that are given an id explicitly. A route"
                            + " without a custom route id gets no spans at all (no route, processor or endpoint spans). In a"
                            + " traced route, only the processors with a custom id get spans (the custom processors also"
                            + " need traceProcessors).")
    private boolean traceCustomIdOnly;

    @Metadata(description = "Whether to add the trace and span id of the current span to the message, as the headers"
                            + " CAMEL_TRACE_ID and CAMEL_SPAN_ID, when the span of a route or an endpoint begins. The ids are"
                            + " also kept on the exchange, so camel-mdc still has them when the message has lost the headers"
                            + " (log them with camel.mdc.customExchangeHeaders=CAMEL_TRACE_ID,CAMEL_SPAN_ID).")
    private boolean traceHeadersInclusion;

    @Metadata(description = "The areas of the OpenTelemetry semantic conventions for which the spans get the stable attribute"
                            + " names, separated by commas. Supported: http, where the spans of the HTTP components get names"
                            + " such as http.request.method and url.full instead of http.method and http.url, and database,"
                            + " where the spans of the database components get names such as db.system.name instead of"
                            + " db.system. The names are not changed when not set.")
    private String stableSemanticConventions;

    public Otel2ConfigurationProperties(MainConfigurationProperties parent) {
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
     * Whether to enable tracing with OpenTelemetry, using camel-opentelemetry2. Setting any other camel.opentelemetry2
     * option also enables it, unless this option is false. Not used when camel.opentelemetry is enabled, as only one
     * tracer is installed.
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    @Deprecated(since = "4.25.0")
    public String getInstrumentationName() {
        return instrumentationName;
    }

    /**
     * Not used: camel-opentelemetry2 always names the instrumentation scope camel, and has no such option to set.
     *
     * @deprecated Not used: camel-opentelemetry2 always names the instrumentation scope camel, and has no such option
     *             to set. Setting it is ignored, and the option will be removed in a future release.
     */
    @Deprecated(since = "4.25.0")
    public void setInstrumentationName(String instrumentationName) {
        this.instrumentationName = instrumentationName;
    }

    @Deprecated(since = "4.25.0")
    public boolean isEncoding() {
        return encoding;
    }

    /**
     * Not used: camel-opentelemetry2 always encodes the dashes in the names of the trace context headers of JMS
     * messages, and has no such option to set.
     *
     * @deprecated Not used: camel-opentelemetry2 always encodes the dashes in the names of the trace context headers of
     *             JMS messages, and has no such option to set. Setting it is ignored, and the option will be removed in
     *             a future release.
     */
    @Deprecated(since = "4.25.0")
    public void setEncoding(boolean encoding) {
        this.encoding = encoding;
    }

    public String getExcludePatterns() {
        return excludePatterns;
    }

    /**
     * Endpoint URIs and processors to leave out of tracing, separated by commas. A processor is matched by its id and
     * type, such as log1-log. A pattern is an exact value, a wildcard such as direct:* or a regular expression.
     */
    public void setExcludePatterns(String excludePatterns) {
        this.excludePatterns = excludePatterns;
    }

    public String getIncludePatterns() {
        return includePatterns;
    }

    /**
     * Endpoint URIs and processors to trace, separated by commas; when set, only the matching ones are traced, and
     * excludePatterns still applies. A processor is matched by its id and type, such as log1-log. All are traced when
     * not set.
     */
    public void setIncludePatterns(String includePatterns) {
        this.includePatterns = includePatterns;
    }

    public boolean isTraceProcessors() {
        return traceProcessors;
    }

    /**
     * Whether to also create spans for the custom processors (the process steps) of the routes. The other processors
     * get spans unless disableCoreProcessors is true.
     */
    public void setTraceProcessors(boolean traceProcessors) {
        this.traceProcessors = traceProcessors;
    }

    public boolean isDisableCoreProcessors() {
        return disableCoreProcessors;
    }

    /**
     * Whether to leave the core processors of the routes (the EIPs such as log, bean or choice) out of tracing, so only
     * the routes, the endpoints and, with traceProcessors, the custom processors get spans.
     */
    public void setDisableCoreProcessors(boolean disableCoreProcessors) {
        this.disableCoreProcessors = disableCoreProcessors;
    }

    public boolean isTraceCustomIdOnly() {
        return traceCustomIdOnly;
    }

    /**
     * Whether to trace only the routes and processors that are given an id explicitly. A route without a custom route
     * id gets no spans at all (no route, processor or endpoint spans). In a traced route, only the processors with a
     * custom id get spans (the custom processors also need traceProcessors).
     */
    public void setTraceCustomIdOnly(boolean traceCustomIdOnly) {
        this.traceCustomIdOnly = traceCustomIdOnly;
    }

    public boolean isTraceHeadersInclusion() {
        return traceHeadersInclusion;
    }

    /**
     * Whether to add the trace and span id of the current span to the message, as the headers CAMEL_TRACE_ID and
     * CAMEL_SPAN_ID, when the span of a route or an endpoint begins. The ids are also kept on the exchange, so
     * camel-mdc still has them when the message has lost the headers (log them with
     * camel.mdc.customExchangeHeaders=CAMEL_TRACE_ID,CAMEL_SPAN_ID).
     */
    public void setTraceHeadersInclusion(boolean traceHeadersInclusion) {
        this.traceHeadersInclusion = traceHeadersInclusion;
    }

    public String getStableSemanticConventions() {
        return stableSemanticConventions;
    }

    /**
     * The areas of the OpenTelemetry semantic conventions for which the spans get the stable attribute names, separated
     * by commas. Supported: http, where the spans of the HTTP components get names such as http.request.method and
     * url.full instead of http.method and http.url, and database, where the spans of the database components get names
     * such as db.system.name instead of db.system. The names are not changed when not set.
     */
    public void setStableSemanticConventions(String stableSemanticConventions) {
        this.stableSemanticConventions = stableSemanticConventions;
    }

    /**
     * Not used: camel-opentelemetry2 always names the instrumentation scope camel, and has no such option to set.
     *
     * @deprecated Not used: camel-opentelemetry2 always names the instrumentation scope camel, and has no such option
     *             to set. Setting it is ignored, and the option will be removed in a future release.
     */
    @Deprecated(since = "4.25.0")
    public Otel2ConfigurationProperties withInstrumentationName(String instrumentationName) {
        this.instrumentationName = instrumentationName;
        return this;
    }

    /**
     * Whether to enable tracing with OpenTelemetry, using camel-opentelemetry2. Setting any other camel.opentelemetry2
     * option also enables it, unless this option is false. Not used when camel.opentelemetry is enabled, as only one
     * tracer is installed.
     */
    public Otel2ConfigurationProperties withEnabled(boolean enabled) {
        this.enabled = enabled;
        return this;
    }

    /**
     * Not used: camel-opentelemetry2 always encodes the dashes in the names of the trace context headers of JMS
     * messages, and has no such option to set.
     *
     * @deprecated Not used: camel-opentelemetry2 always encodes the dashes in the names of the trace context headers of
     *             JMS messages, and has no such option to set. Setting it is ignored, and the option will be removed in
     *             a future release.
     */
    @Deprecated(since = "4.25.0")
    public Otel2ConfigurationProperties withEncoding(boolean encoding) {
        this.encoding = encoding;
        return this;
    }

    /**
     * Endpoint URIs and processors to leave out of tracing, separated by commas. A processor is matched by its id and
     * type, such as log1-log. A pattern is an exact value, a wildcard such as direct:* or a regular expression.
     */
    public Otel2ConfigurationProperties withExcludePatterns(String excludePatterns) {
        this.excludePatterns = excludePatterns;
        return this;
    }

    /**
     * Whether to also create spans for the custom processors (the process steps) of the routes. The other processors
     * get spans unless disableCoreProcessors is true.
     */
    public Otel2ConfigurationProperties withTraceProcessors(boolean traceProcessors) {
        this.traceProcessors = traceProcessors;
        return this;
    }

    public Otel2ConfigurationProperties withIncludePatterns(String includePatterns) {
        this.includePatterns = includePatterns;
        return this;
    }

    public Otel2ConfigurationProperties withDisableCoreProcessors(boolean disableCoreProcessors) {
        this.disableCoreProcessors = disableCoreProcessors;
        return this;
    }

    public Otel2ConfigurationProperties withTraceCustomIdOnly(boolean traceCustomIdOnly) {
        this.traceCustomIdOnly = traceCustomIdOnly;
        return this;
    }

    public Otel2ConfigurationProperties withTraceHeadersInclusion(boolean traceHeadersInclusion) {
        this.traceHeadersInclusion = traceHeadersInclusion;
        return this;
    }

    public Otel2ConfigurationProperties withStableSemanticConventions(String stableSemanticConventions) {
        this.stableSemanticConventions = stableSemanticConventions;
        return this;
    }

}
