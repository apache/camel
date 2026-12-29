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
package org.apache.camel.opentelemetry2;

import java.lang.management.ManagementFactory;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.trace.SpanBuilder;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.api.trace.TracerProvider;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.context.propagation.TextMapGetter;
import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.InterceptStrategy;
import org.apache.camel.spi.annotations.JdkService;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.telemetry.Span;
import org.apache.camel.telemetry.SpanContextPropagationExtractor;
import org.apache.camel.telemetry.SpanContextPropagationInjector;
import org.apache.camel.telemetry.SpanLifecycleManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@JdkService("opentelemetry-tracer-2")
@Configurer
@ManagedResource(description = "OpenTelemetry2")
public class OpenTelemetryTracer extends org.apache.camel.telemetry.Tracer {

    private static final Logger LOG = LoggerFactory.getLogger(OpenTelemetryTracer.class);

    private static final String TRACER_NAME = "camel";
    // the Java agent (and the agents based on it) puts its classes on the boot class path
    private static final String AGENT_CLASS = "io.opentelemetry.javaagent.OpenTelemetryAgent";
    private static final String AGENT_PACKAGE = "io.opentelemetry.javaagent.";
    private static final String JAVA_AGENT = "-javaagent:";
    private static final String GLOBAL_AUTOCONFIGURE_ENABLED = "otel.java.global.autoconfigure.enabled";

    private Tracer tracer;
    private ContextPropagators contextPropagators;
    private OpenTelemetrySdk devSdk;
    private String exportTarget;

    /**
     * The tracer and the context propagators are looked up each on its own: their own bean, the single OpenTelemetry
     * bean, and the global OpenTelemetry. A no-op of an OpenTelemetry is skipped, so it does not hide the next one: an
     * SDK (1.67 or later) without a span processor, such as one that is only used for metrics, has the no-op tracer.
     */
    @Override
    protected void initTracer() {
        if (tracer == null) {
            tracer = CamelContextHelper.findSingleByType(getCamelContext(), Tracer.class);
        }
        if (contextPropagators == null) {
            contextPropagators = CamelContextHelper.findSingleByType(getCamelContext(), ContextPropagators.class);
        }
        boolean tracerBean = tracer != null;
        OpenTelemetry bean = null;
        if (tracer == null || contextPropagators == null) {
            bean = CamelContextHelper.findSingleByType(getCamelContext(), OpenTelemetry.class);
            if (bean != null) {
                if (isJavaAgentActive()) {
                    // the agent cannot use the spans of another SDK as a parent, so its own tracer goes before the bean
                    useIfMissing(GlobalOpenTelemetry.get());
                }
                useIfMissing(bean);
            }
        }
        if (!tracerBean) {
            String profile = getCamelContext().getCamelContextExtension().getProfile();
            if ("dev".equals(profile)) {
                initDevSpanExporter();
            }
        }
        if (tracer == null || contextPropagators == null) {
            OpenTelemetry global = globalOpenTelemetry();
            useIfMissing(global);
            useNoopIfMissing(bean, global);
        }

        this.setSpanLifecycleManager(new OpentelemetrySpanLifecycleManager(tracer, contextPropagators));
    }

    private void useIfMissing(OpenTelemetry openTelemetry) {
        if (tracer == null) {
            Tracer candidate = openTelemetry.getTracer(TRACER_NAME);
            if (candidate != noopTracer()) {
                tracer = candidate;
            }
        }
        if (contextPropagators == null) {
            ContextPropagators candidate = openTelemetry.getPropagators();
            if (candidate.getTextMapPropagator() != TextMapPropagator.noop()) {
                contextPropagators = candidate;
            }
        }
    }

    private void useNoopIfMissing(OpenTelemetry bean, OpenTelemetry global) {
        boolean noPropagators = contextPropagators == null;
        if (noPropagators) {
            contextPropagators = ContextPropagators.noop();
        }
        if (tracer == null) {
            tracer = noopTracer();
            if (bean != null && isNoop(bean)) {
                LOG.info("The OpenTelemetry bean in the registry is a no-op (such as with otel.sdk.disabled=true),"
                         + " so no spans are exported");
            } else {
                LOG.warn("The no-op tracer is used, so no spans are exported. Camel found no Tracer bean, and no OpenTelemetry"
                         + " bean, OpenTelemetry Java agent or global OpenTelemetry with a span processor (of several beans of"
                         + " a type, only a primary one is used). Add one before Camel starts, or disable"
                         + " camel-opentelemetry2 if you do not need tracing");
            }
        } else if (noPropagators && bean == null && isNoop(global)) {
            // an OpenTelemetry without propagators is a choice (such as otel.propagators=none), none at all is not
            LOG.warn("The no-op context propagators are used, so the trace context is not read from or written to the"
                     + " message headers. Camel found a Tracer bean, but no ContextPropagators or OpenTelemetry bean,"
                     + " OpenTelemetry Java agent or global OpenTelemetry (of several beans of a type, only a primary one"
                     + " is used)");
        }
    }

    private static Tracer noopTracer() {
        return TracerProvider.noop().get(TRACER_NAME);
    }

    private static boolean isNoop(OpenTelemetry openTelemetry) {
        return openTelemetry.getTracerProvider() == TracerProvider.noop();
    }

    /**
     * The global OpenTelemetry, or the no-op when there is none.
     * <p>
     * {@link GlobalOpenTelemetry#get()} is not called to find that out: when none is set, it sets the no-op, and then a
     * later {@link GlobalOpenTelemetry#set(OpenTelemetry)} of the application fails.
     * {@link GlobalOpenTelemetry#isSet()} is not enough to know when to call it: the Java agent before 2.23.0 only
     * instruments {@code get()}, and the autoconfiguration of the SDK, when it is enabled for the global OpenTelemetry,
     * is started by {@code get()}.
     */
    private OpenTelemetry globalOpenTelemetry() {
        if (GlobalOpenTelemetry.isSet() || isJavaAgentActive() || isGlobalAutoconfigureEnabled()) {
            return GlobalOpenTelemetry.get();
        }
        return OpenTelemetry.noop();
    }

    /**
     * Whether the Java agent handles the OpenTelemetry API of the application. Its class is also there when it is
     * disabled or does not instrument the API, but only an active one replaces the context of the application.
     */
    // package-private for the tests, which run without the agent
    boolean isJavaAgentActive() {
        try {
            Class.forName(AGENT_CLASS, false, null);
            return Context.root().getClass().getName().startsWith(AGENT_PACKAGE);
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    /**
     * OpenTelemetry accepts any case, and dashes or dots (underscores in the environment), in the name of its settings.
     */
    private static boolean isGlobalAutoconfigureEnabled() {
        Properties properties = System.getProperties();
        return properties.stringPropertyNames().stream()
                .filter(key -> GLOBAL_AUTOCONFIGURE_ENABLED.equals(key.toLowerCase(Locale.ROOT).replace('-', '.')))
                .map(properties::getProperty)
                .findFirst()
                .or(() -> System.getenv().entrySet().stream()
                        .filter(e -> GLOBAL_AUTOCONFIGURE_ENABLED.equals(e.getKey().toLowerCase(Locale.ROOT).replace('_', '.')))
                        .map(Map.Entry::getValue)
                        .findFirst())
                .map(Boolean::parseBoolean)
                .orElse(false);
    }

    @Override
    protected InterceptStrategy createTraceProcessorsInterceptStrategy() {
        return new TraceProcessorsOtelInterceptStrategy(this);
    }

    private void initDevSpanExporter() {
        if (isOpenTelemetryAgentPresent()) {
            if (exportTarget != null && !exportTarget.isEmpty()) {
                LOG.info("OpenTelemetry Java Agent detected, exporting traces externally (target: {})", exportTarget);
                return;
            }
            LOG.info("OpenTelemetry Java Agent detected, using embedded OTLP receiver");
            initOtlpReceiver();
            return;
        }
        if (tracer != null) {
            // the spans go to the OpenTelemetry bean, or to the agent
            return;
        }
        DevSpanExporter exporter = new DevSpanExporter();
        SdkTracerProvider tracerProvider = SdkTracerProvider.builder()
                .addSpanProcessor(SimpleSpanProcessor.create(exporter))
                .build();
        devSdk = OpenTelemetrySdk.builder()
                .setPropagators(ContextPropagators.create(W3CTraceContextPropagator.getInstance()))
                .setTracerProvider(tracerProvider)
                .build();
        GlobalOpenTelemetry.set(devSdk);
        useIfMissing(devSdk);
        getCamelContext().getRegistry().bind("DevSpanExporter", exporter);
        LOG.info("OpenTelemetry in-memory span exporter enabled (dev profile)");
    }

    private void initOtlpReceiver() {
        DevSpanExporter exporter = new DevSpanExporter();
        getCamelContext().getRegistry().bind("DevSpanExporter", exporter);

        // exclude the receiver route from tracing to avoid self-tracing loop
        String ep = getExcludePatterns();
        setExcludePatterns(ep != null ? ep + ",platform-http:/v1/traces*" : "platform-http:/v1/traces*");

        try {
            getCamelContext().addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("platform-http:/v1/traces?httpMethodRestrict=POST")
                            .routeId("otlp-receiver")
                            .process(new OtlpReceiverProcessor(exporter));
                }
            });
            LOG.info("Embedded OTLP receiver enabled on /v1/traces for Java Agent span collection");
        } catch (Exception e) {
            LOG.warn("Failed to start embedded OTLP receiver: {}", e.getMessage());
        }
    }

    private boolean isOpenTelemetryAgentPresent() {
        return isAgentClassPresent() || ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
                .anyMatch(OpenTelemetryTracer::isOpenTelemetryAgentArgument);
    }

    /**
     * Whether the classes of the Java agent are on the boot class path, also when its jar has another name, as the
     * javaagent.jar that the OpenTelemetry Operator of Kubernetes attaches.
     */
    private static boolean isAgentClassPresent() {
        try {
            Class.forName(AGENT_CLASS, false, null);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    /**
     * Whether a JVM argument attaches the OpenTelemetry Java agent: a -javaagent whose jar has opentelemetry in its
     * file name, as opentelemetry-javaagent.jar. The directory and the options of the agent are not looked at, as
     * another agent can have opentelemetry there, such as JaCoCo writing to the target directory of
     * camel-opentelemetry2.
     */
    static boolean isOpenTelemetryAgentArgument(String arg) {
        if (!arg.startsWith(JAVA_AGENT)) {
            return false;
        }
        String jar = arg.substring(JAVA_AGENT.length());
        int options = jar.indexOf('=');
        if (options != -1) {
            jar = jar.substring(0, options);
        }
        String name = jar.substring(Math.max(jar.lastIndexOf('/'), jar.lastIndexOf('\\')) + 1);
        return name.toLowerCase(Locale.ROOT).contains("opentelemetry");
    }

    void setTracer(Tracer tracer) {
        this.tracer = tracer;
    }

    void setContextPropagators(ContextPropagators cp) {
        this.contextPropagators = cp;
    }

    public String getExportTarget() {
        return exportTarget;
    }

    public void setExportTarget(String exportTarget) {
        this.exportTarget = exportTarget;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        LOG.info("Opentelemetry2 enabled");
    }

    @Override
    protected void doShutdown() {
        super.doShutdown();
        if (devSdk != null) {
            devSdk.close();
            devSdk = null;
        }
    }

    private class OpentelemetrySpanLifecycleManager implements SpanLifecycleManager {

        private final Tracer tracer;
        private final ContextPropagators contextPropagators;

        private OpentelemetrySpanLifecycleManager(Tracer tracer, ContextPropagators contextPropagators) {
            this.tracer = tracer;
            this.contextPropagators = contextPropagators;
        }

        @Override
        public Span create(String spanName, String spanKind, Span parent, SpanContextPropagationExtractor extractor) {
            SpanBuilder builder = tracer.spanBuilder(spanName);
            Baggage baggage = Baggage.current();

            if (parent != null) {
                OpenTelemetrySpanAdapter otelParentSpan = (OpenTelemetrySpanAdapter) parent;
                builder = builder.setParent(Context.current().with(otelParentSpan.getSpan()));
                if (baggage.isEmpty()) {
                    baggage = otelParentSpan.getBaggage();
                }
            } else {
                Context current = Context.current();
                // Try to get parent from context propagation (upstream traces)
                Context ctx = contextPropagators.getTextMapPropagator().extract(current, extractor,
                        new TextMapGetter<SpanContextPropagationExtractor>() {
                            @Override
                            public Iterable<String> keys(SpanContextPropagationExtractor carrier) {
                                return carrier.keys();
                            }

                            @Override
                            public String get(SpanContextPropagationExtractor carrier, String key) {
                                if (carrier.get(key) == null) {
                                    return null;
                                }
                                return carrier.get(key).toString();
                            }
                        });

                builder = builder.setParent(ctx);
                baggage = Baggage.fromContext(ctx);
            }
            if (spanKind != null) {
                builder.setSpanKind(SpanKind.valueOf(spanKind));
            }

            return new OpenTelemetrySpanAdapter(builder.startSpan(), baggage);
        }

        @Override
        public void activate(Span span) {
            OpenTelemetrySpanAdapter otelSpan = (OpenTelemetrySpanAdapter) span;
            otelSpan.makeCurrent();
        }

        @Override
        public void deactivate(Span span) {
            OpenTelemetrySpanAdapter otelSpan = (OpenTelemetrySpanAdapter) span;
            otelSpan.end();
        }

        @Override
        public void close(Span span) {
            OpenTelemetrySpanAdapter otelSpan = (OpenTelemetrySpanAdapter) span;
            otelSpan.close();
        }

        @Override
        public void inject(Span span, SpanContextPropagationInjector injector, boolean includeTracing) {
            OpenTelemetrySpanAdapter otelSpan = (OpenTelemetrySpanAdapter) span;
            Context ctx = Context.current().with(otelSpan.getSpan());
            if (otelSpan.getBaggage() != null) {
                ctx = ctx.with(otelSpan.getBaggage());
            }
            contextPropagators.getTextMapPropagator().inject(ctx, injector,
                    (carrier, key, value) -> carrier.put(key, value));
            if (includeTracing) {
                injector.put(org.apache.camel.telemetry.Tracer.TRACE_HEADER, otelSpan.getSpan().getSpanContext().getTraceId());
                injector.put(org.apache.camel.telemetry.Tracer.SPAN_HEADER, otelSpan.getSpan().getSpanContext().getSpanId());
            }
        }

    }

}
