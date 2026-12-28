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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.baggage.propagation.W3CBaggagePropagator;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.api.trace.TracerProvider;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spring.spi.ApplicationContextBeanRepository;
import org.apache.camel.support.DefaultRegistry;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.support.GenericApplicationContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Where the tracer and the context propagators come from (CAMEL-28660, CAMEL-23343): their own beans, the OpenTelemetry
 * bean, the global OpenTelemetry, and the no-op with a WARN.
 */
@Isolated("GlobalOpenTelemetry and the system properties of the SDK are shared by the whole JVM")
class OpenTelemetryLookupTest {

    private static final String CALLER_TRACE_ID = "0af7651916cd43dd8448eb211c80319c";
    private static final String CALLER_TRACEPARENT = "00-" + CALLER_TRACE_ID + "-b7ad6b7169203331-01";

    private static final ContextPropagators W3C = ContextPropagators.create(W3CTraceContextPropagator.getInstance());
    // does not read or write the traceparent header
    private static final ContextPropagators BAGGAGE_ONLY = ContextPropagators.create(W3CBaggagePropagator.getInstance());

    private final TestSdk sdk = new TestSdk(W3C);
    private final TestSdk otherSdk = new TestSdk(W3C);
    private final LogCapture log = new LogCapture();
    private CamelContext context = new DefaultCamelContext();

    @BeforeEach
    void before() {
        GlobalOpenTelemetry.resetForTest();
        log.attach();
    }

    @AfterEach
    void after() throws Exception {
        log.detach();
        context.close();
        sdk.openTelemetry.close();
        otherSdk.openTelemetry.close();
        GlobalOpenTelemetry.resetForTest();
    }

    // ---- the OpenTelemetry bean

    @Test
    void openTelemetryBeanGivesTracerAndPropagators() throws Exception {
        bind("openTelemetry", sdk.openTelemetry);

        String traceparent = sendWithTraceparent();

        sdk.assertSpansOfCaller();
        assertTrue(sdk.spans().stream().allMatch(s -> "camel".equals(s.getInstrumentationScopeInfo().getName())));
        // the header of the caller is replaced by the one of the span of Camel
        assertTrue(traceparent.contains(CALLER_TRACE_ID));
        assertNotEquals(CALLER_TRACEPARENT, traceparent);
        assertFalse(GlobalOpenTelemetry.isSet());
        assertNoWarn();
    }

    @Test
    void openTelemetryBeanBeforeGlobal() throws Exception {
        TestSdk global = new TestSdk(BAGGAGE_ONLY);
        bind("openTelemetry", sdk.openTelemetry);
        GlobalOpenTelemetry.set(global.openTelemetry);

        sendWithTraceparent();

        // in the trace of the caller, so with the propagators of the bean too
        sdk.assertSpansOfCaller();
        assertEquals(List.of(), global.spans());
        assertNoWarn();
        global.openTelemetry.close();
    }

    @Test
    void javaAgentBeforeOpenTelemetryBean() throws Exception {
        bind("openTelemetry", otherSdk.openTelemetry);
        GlobalOpenTelemetry.set(sdk.openTelemetry);

        sendWithTraceparent(new TracerWithJavaAgent());

        sdk.assertSpansOfCaller();
        assertEquals(List.of(), otherSdk.spans());
        assertNoWarn();
    }

    @Test
    void tracerBeanBeforeOpenTelemetryBeanOfAnotherSdk() throws Exception {
        bind("tracer", sdk.tracer("mine"));
        bind("openTelemetry", otherSdk.openTelemetry);

        sendWithTraceparent();

        // the propagators are still those of the OpenTelemetry bean, so the spans are in the trace of the caller
        sdk.assertSpansOfCaller();
        assertTrue(sdk.spans().stream().allMatch(s -> "mine".equals(s.getInstrumentationScopeInfo().getName())));
        assertEquals(List.of(), otherSdk.spans());
        assertNoWarn();
    }

    @Test
    void contextPropagatorsBeanBeforeOpenTelemetryBean() throws Exception {
        TestSdk baggageSdk = new TestSdk(BAGGAGE_ONLY);
        bind("propagators", W3C);
        bind("openTelemetry", baggageSdk.openTelemetry);

        sendWithTraceparent();

        baggageSdk.assertSpansOfCaller();
        assertNoWarn();
        baggageSdk.openTelemetry.close();
    }

    @Test
    void tracerAndContextPropagatorsBeansBeforeOpenTelemetryBean() throws Exception {
        // as on Spring Boot with spring-boot-starter-opentelemetry, which has the three beans
        bind("tracer", sdk.tracer("org.springframework.boot"));
        bind("propagators", W3C);
        bind("openTelemetry", new TestSdk(BAGGAGE_ONLY).openTelemetry);

        sendWithTraceparent();

        sdk.assertSpansOfCaller();
        assertNoWarn();
    }

    // ---- more than one bean, or a no-op

    @Test
    void severalOpenTelemetryBeansAreNotUsed() throws Exception {
        TestSdk global = new TestSdk(W3C);
        bind("one", sdk.openTelemetry);
        bind("two", otherSdk.openTelemetry);
        GlobalOpenTelemetry.set(global.openTelemetry);

        sendWithTraceparent();

        global.assertSpansOfCaller();
        assertEquals(List.of(), sdk.spans());
        assertEquals(List.of(), otherSdk.spans());
        assertNoWarn();
        global.openTelemetry.close();
    }

    @Test
    void severalOpenTelemetryBeansWithoutGlobalWarn() throws Exception {
        bind("one", sdk.openTelemetry);
        bind("two", otherSdk.openTelemetry);

        sendWithTraceparent();

        assertEquals(List.of(), sdk.spans());
        assertEquals(List.of(), otherSdk.spans());
        assertNoSpansWarn();
    }

    @Test
    void primaryOpenTelemetryBeanOfSpring() throws Exception {
        try (GenericApplicationContext spring = new GenericApplicationContext()) {
            spring.registerBean("one", OpenTelemetry.class, () -> otherSdk.openTelemetry);
            spring.registerBean("two", OpenTelemetry.class, () -> sdk.openTelemetry, bd -> bd.setPrimary(true));
            spring.refresh();
            context = new DefaultCamelContext(new DefaultRegistry(new ApplicationContextBeanRepository(spring)));

            sendWithTraceparent();

            sdk.assertSpansOfCaller();
            assertEquals(List.of(), otherSdk.spans());
            assertNoWarn();
        }
    }

    @Test
    void severalTracerBeansFallBackToOpenTelemetryBean() throws Exception {
        bind("one", otherSdk.tracer("one"));
        bind("two", otherSdk.tracer("two"));
        bind("openTelemetry", sdk.openTelemetry);

        sendWithTraceparent();

        sdk.assertSpansOfCaller();
        assertEquals(List.of(), otherSdk.spans());
        assertNoWarn();
    }

    @Test
    void noopOpenTelemetryBeanDoesNotHideTheGlobal() throws Exception {
        // the bean of the OpenTelemetry Spring Boot starter with otel.sdk.disabled=true
        bind("openTelemetry", OpenTelemetry.noop());
        GlobalOpenTelemetry.set(sdk.openTelemetry);

        sendWithTraceparent();

        sdk.assertSpansOfCaller();
        assertNoWarn();
    }

    @Test
    void openTelemetryBeanForMetricsOnlyDoesNotHideTheGlobal() throws Exception {
        // the bean of spring-boot-opentelemetry when only its metrics or logs are used
        bind("openTelemetry", OpenTelemetrySdk.builder().build());
        GlobalOpenTelemetry.set(sdk.openTelemetry);

        sendWithTraceparent();

        sdk.assertSpansOfCaller();
        assertNoWarn();
    }

    @Test
    void openTelemetryBeanForMetricsOnlyWithoutGlobalWarns() throws Exception {
        bind("openTelemetry", OpenTelemetrySdk.builder().build());

        assertEquals(CALLER_TRACEPARENT, sendWithTraceparent());

        assertNoSpansWarn();
    }

    @Test
    void openTelemetryBeanWithoutPropagatorsTakesThoseOfTheGlobal() throws Exception {
        // the no-op in propagators of its own, which are not ContextPropagators.noop()
        TestSdk noPropagators = new TestSdk(ContextPropagators.create(TextMapPropagator.noop()));
        bind("openTelemetry", noPropagators.openTelemetry);
        GlobalOpenTelemetry.set(sdk.openTelemetry);

        sendWithTraceparent();

        noPropagators.assertSpansOfCaller();
        assertEquals(List.of(), sdk.spans());
        assertNoWarn();
        noPropagators.openTelemetry.close();
    }

    @Test
    void openTelemetryBeanWithoutPropagatorsIsOnPurposeAndGivesNoWarn() throws Exception {
        // the bean of the OpenTelemetry Spring Boot starter with otel.propagators=none
        TestSdk noPropagators = new TestSdk(ContextPropagators.noop());
        bind("openTelemetry", noPropagators.openTelemetry);

        assertEquals(CALLER_TRACEPARENT, sendWithTraceparent());

        assertFalse(noPropagators.spans().isEmpty());
        assertNoWarn();
        noPropagators.openTelemetry.close();
    }

    @Test
    void noopOpenTelemetryBeanIsOnPurposeAndGivesNoWarn() throws Exception {
        bind("openTelemetry", OpenTelemetry.noop());

        assertEquals(CALLER_TRACEPARENT, sendWithTraceparent());

        assertNoWarn();
        assertTrue(log.messages(Level.INFO).stream().anyMatch(m -> m.contains("no-op")), log::toString);
    }

    // ---- the global OpenTelemetry

    @Test
    void globalOpenTelemetryWithoutBeans() throws Exception {
        GlobalOpenTelemetry.set(sdk.openTelemetry);

        sendWithTraceparent();

        sdk.assertSpansOfCaller();
        assertNoWarn();
    }

    @ParameterizedTest
    @ValueSource(strings = { "otel.java.global-autoconfigure.enabled", "otel.java.global.autoconfigure.enabled" })
    void globalAutoconfigureOptIn(String optIn) throws Exception {
        Map<String, String> properties = new HashMap<>();
        properties.put(optIn, "true");
        properties.put("otel.traces.exporter", "none");
        properties.put("otel.metrics.exporter", "none");
        properties.put("otel.logs.exporter", "none");
        // not those of the environment
        properties.put("otel.sdk.disabled", "false");
        properties.put("otel.traces.sampler", "always_on");
        properties.put("otel.propagators", "tracecontext");
        Map<String, String> before = new HashMap<>();
        properties.forEach((k, v) -> before.put(k, System.setProperty(k, v)));
        InMemoryAutoconfigureCustomizer.EXPORTER.reset();
        try {
            sendWithTraceparent();

            List<SpanData> spans = InMemoryAutoconfigureCustomizer.EXPORTER.getFinishedSpanItems();
            assertFalse(spans.isEmpty());
            assertTrue(spans.stream().allMatch(s -> CALLER_TRACE_ID.equals(s.getTraceId())));
            assertTrue(GlobalOpenTelemetry.isSet());
            assertNoWarn();
        } finally {
            before.forEach((k, v) -> {
                if (v == null) {
                    System.clearProperty(k);
                } else {
                    System.setProperty(k, v);
                }
            });
        }
    }

    // ---- the no-op

    @Test
    void nothingFoundWarnsAndLeavesTheGlobalUnset() throws Exception {
        assertEquals(CALLER_TRACEPARENT, sendWithTraceparent());

        assertNoSpansWarn();
        // GlobalOpenTelemetry.get() would have set the no-op, and then the application cannot set its own
        assertFalse(GlobalOpenTelemetry.isSet());
        GlobalOpenTelemetry.set(sdk.openTelemetry);
    }

    @Test
    void globalSetToNoopByAnotherLibraryWarns() throws Exception {
        // the side effect of get()
        GlobalOpenTelemetry.get();
        assertTrue(GlobalOpenTelemetry.isSet());

        sendWithTraceparent();

        assertNoSpansWarn();
    }

    @Test
    void tracerBeanWithoutPropagatorsWarns() throws Exception {
        bind("tracer", sdk.tracer("mine"));

        assertEquals(CALLER_TRACEPARENT, sendWithTraceparent());

        assertFalse(sdk.spans().isEmpty());
        assertTrue(sdk.spans().stream().noneMatch(s -> CALLER_TRACE_ID.equals(s.getTraceId())));
        List<String> warnings = log.messages(Level.WARN);
        assertEquals(1, warnings.size(), log::toString);
        assertTrue(warnings.get(0).contains("ContextPropagators"), log::toString);
    }

    @Test
    void explicitNoopBeansGiveNoWarn() throws Exception {
        bind("tracer", TracerProvider.noop().get("mine"));
        bind("propagators", ContextPropagators.noop());

        sendWithTraceparent();

        assertNoWarn();
        assertFalse(GlobalOpenTelemetry.isSet());
    }

    // ---- the dev profile

    @Test
    void devProfileKeepsTheSpansInMemory() throws Exception {
        setDevProfile();

        String traceparent = sendWithTraceparent();

        assertTrue(traceparent.contains(CALLER_TRACE_ID));
        assertDevSpansOfCaller();
        assertNoWarn();
    }

    @Test
    void devProfileKeepsContextPropagatorsBean() throws Exception {
        setDevProfile();
        bind("propagators", BAGGAGE_ONLY);

        assertEquals(CALLER_TRACEPARENT, sendWithTraceparent());

        DevSpanExporter exporter = context.getRegistry().lookupByNameAndType("DevSpanExporter", DevSpanExporter.class);
        assertNotNull(exporter);
        assertTrue(exporter.getFinishedSpans().stream().noneMatch(s -> CALLER_TRACE_ID.equals(s.getTraceId())));
        assertNoWarn();
    }

    @Test
    void devProfileUsesOpenTelemetryBean() throws Exception {
        setDevProfile();
        bind("openTelemetry", sdk.openTelemetry);

        sendWithTraceparent();

        sdk.assertSpansOfCaller();
        assertNull(context.getRegistry().lookupByName("DevSpanExporter"));
        assertNoWarn();
    }

    @Test
    void devProfileIgnoresNoopOpenTelemetryBean() throws Exception {
        setDevProfile();
        bind("openTelemetry", OpenTelemetry.noop());

        sendWithTraceparent();

        assertDevSpansOfCaller();
        assertNoWarn();
    }

    private void setDevProfile() {
        context.getCamelContextExtension().setProfile("dev");
    }

    private void bind(String name, Object bean) {
        context.getRegistry().bind(name, bean);
    }

    /**
     * Starts Camel with the tracer, sends a message with the traceparent header of a caller, and returns the header at
     * the end of the route.
     */
    private String sendWithTraceparent() throws Exception {
        return sendWithTraceparent(new OpenTelemetryTracer());
    }

    private String sendWithTraceparent(OpenTelemetryTracer tracer) throws Exception {
        CamelContextAware.trySetCamelContext(tracer, context);
        tracer.init(context);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to("mock:end");
            }
        });
        context.start();
        try (ProducerTemplate template = context.createProducerTemplate()) {
            Exchange exchange = template.request("direct:start",
                    e -> e.getMessage().setHeader("traceparent", CALLER_TRACEPARENT));
            assertNull(exchange.getException());
            return exchange.getMessage().getHeader("traceparent", String.class);
        }
    }

    private void assertDevSpansOfCaller() {
        DevSpanExporter exporter = context.getRegistry().lookupByNameAndType("DevSpanExporter", DevSpanExporter.class);
        assertNotNull(exporter);
        assertFalse(exporter.getFinishedSpans().isEmpty());
        assertTrue(exporter.getFinishedSpans().stream().allMatch(s -> CALLER_TRACE_ID.equals(s.getTraceId())));
    }

    private void assertNoWarn() {
        assertEquals(List.of(), log.messages(Level.WARN));
    }

    private void assertNoSpansWarn() {
        List<String> warnings = log.messages(Level.WARN);
        assertEquals(1, warnings.size(), log::toString);
        assertTrue(warnings.get(0).contains("no spans are exported"), log::toString);
    }

    private static final class TracerWithJavaAgent extends OpenTelemetryTracer {

        @Override
        boolean isJavaAgentActive() {
            return true;
        }
    }

    private static final class TestSdk {

        private final InMemorySpanExporter exporter = InMemorySpanExporter.create();
        private final OpenTelemetrySdk openTelemetry;

        private TestSdk(ContextPropagators propagators) {
            openTelemetry = OpenTelemetrySdk.builder()
                    .setTracerProvider(SdkTracerProvider.builder()
                            .addSpanProcessor(SimpleSpanProcessor.create(exporter))
                            .build())
                    .setPropagators(propagators)
                    .build();
        }

        private Tracer tracer(String name) {
            return openTelemetry.getTracer(name);
        }

        private List<SpanData> spans() {
            return exporter.getFinishedSpanItems();
        }

        private void assertSpansOfCaller() {
            assertFalse(spans().isEmpty());
            assertTrue(spans().stream().allMatch(s -> CALLER_TRACE_ID.equals(s.getTraceId())), () -> spans().toString());
        }
    }

    private static final class LogCapture extends AbstractAppender {

        private final Logger logger = (Logger) LogManager.getLogger(OpenTelemetryTracer.class);
        private final List<LogEvent> events = new CopyOnWriteArrayList<>();

        private LogCapture() {
            super("OpenTelemetryLookupTest", null, null, true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            events.add(event.toImmutable());
        }

        private void attach() {
            start();
            logger.addAppender(this);
        }

        private void detach() {
            logger.removeAppender(this);
            stop();
        }

        private List<String> messages(Level level) {
            return events.stream().filter(e -> e.getLevel() == level).map(e -> e.getMessage().getFormattedMessage()).toList();
        }

        @Override
        public String toString() {
            return events.stream().map(e -> e.getLevel() + " " + e.getMessage().getFormattedMessage()).toList().toString();
        }
    }
}
