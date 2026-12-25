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
package org.apache.camel.processor.interceptor;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.debugger.DefaultBacklogDebugger;
import org.apache.camel.impl.engine.DefaultChannel;
import org.apache.camel.spi.BacklogDebugger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The debugger steps into the routes of route templates and Kamelets as its debugTemplates option says: none (they run
 * as one step), custom (not the Kamelets of the Kamelet catalog) or all (CAMEL-21610).
 */
class BacklogDebuggerTemplatesTest {

    @TempDir
    Path dir;

    private CamelContext context;
    private BacklogDebugger debugger;
    private URLClassLoader jarClassLoader;

    @AfterEach
    void stop() throws IOException {
        try {
            if (debugger != null) {
                debugger.resumeAll();
            }
            if (context != null) {
                context.stop();
            }
        } finally {
            if (jarClassLoader != null) {
                // close the class loader, as JUnit cannot delete its jar on Windows while it is open
                jarClassLoader.close();
            }
        }
    }

    @Test
    void noneRunsTheTemplateAsOneStep() throws Exception {
        start("none", null, null);

        stepFromCall();

        // the template ran as one step: the next node is the one after the call
        awaitSuspendedAt("result");
        resumeAndAssertDone();
    }

    @Test
    void customStepsIntoTheTemplate() throws Exception {
        start("custom", null, null);

        stepFromCall();

        awaitSuspendedAt("inside");
        debugger.step();
        awaitSuspendedAt("change");
        // out of the template, back in the route that called it
        debugger.step();
        awaitSuspendedAt("result");
        resumeAndAssertDone();
    }

    @Test
    void stepOverRunsTheTemplateAsOneStep() throws Exception {
        start("custom", null, null);

        debugger.addBreakpoint("foo");
        sendBody();
        awaitSuspendedAt("foo");
        // single-stepping from call, stepping over it runs the template as one step
        debugger.stepBreakpoint("foo");
        awaitSuspendedAt("call");
        debugger.stepOver();

        awaitSuspendedAt("result");
        resumeAndAssertDone();
    }

    @Test
    void customDoesNotStepIntoAKameletOfTheCatalog() throws Exception {
        start("custom", "classpath:kamelets/my.kamelet.yaml", kameletJar("camel-kamelets-9.9.9.jar"));

        stepFromCall();

        awaitSuspendedAt("result");
        resumeAndAssertDone();
    }

    @Test
    void customStepsIntoAKameletOfAnotherJar() throws Exception {
        // such as the Kamelets of the project in a Spring Boot JAR, or a Kamelet library of one's own
        start("custom", "classpath:kamelets/my.kamelet.yaml", kameletJar("my-kamelets-1.0.jar"));

        stepFromCall();

        awaitSuspendedAt("inside");
        resumeAndAssertDone();
    }

    @Test
    void allStepsIntoAKameletOfTheCatalog() throws Exception {
        start("all", "classpath:kamelets/my.kamelet.yaml", kameletJar("camel-kamelets-9.9.9.jar"));

        stepFromCall();

        awaitSuspendedAt("inside");
        resumeAndAssertDone();
    }

    @Test
    void allRoutesBreakpointsAreNotAddedToTemplates() throws Exception {
        start("all", null, null, BacklogDebugger.BREAKPOINT_ALL_ROUTES);

        sendBody();
        awaitSuspendedAt("foo");
        // only the route that is not from a template has a breakpoint
        assertEquals(Set.of("foo"), debugger.getBreakpoints());
        debugger.resumeBreakpoint("foo");
        MockEndpoint.assertIsSatisfied(context, 10, TimeUnit.SECONDS);
    }

    @Test
    void isKameletCatalogUrl() {
        assertTrue(DefaultChannel.isKameletCatalogUrl(
                "jar:file:/m2/org/apache/camel/kamelets/camel-kamelets/4.24.0/camel-kamelets-4.24.0.jar!/kamelets/log-sink.kamelet.yaml"));
        // Spring Boot
        assertTrue(DefaultChannel.isKameletCatalogUrl(
                "jar:nested:/app/demo.jar/!BOOT-INF/lib/camel-kamelets-4.24.0.jar!/kamelets/log-sink.kamelet.yaml"));
        // Quarkus
        assertTrue(DefaultChannel.isKameletCatalogUrl(
                "jar:file:/app/lib/main/org.apache.camel.kamelets.camel-kamelets-4.24.0.jar!/kamelets/log-sink.kamelet.yaml"));
        // the Kamelets of the project
        assertFalse(DefaultChannel.isKameletCatalogUrl(
                "jar:nested:/app/demo.jar/!BOOT-INF/classes/!/kamelets/my.kamelet.yaml"));
        assertFalse(DefaultChannel.isKameletCatalogUrl("file:/work/demo/kamelets/my.kamelet.yaml"));
        assertFalse(DefaultChannel.isKameletCatalogUrl(
                "jar:file:/m2/com/acme/my-kamelets/1.0/my-kamelets-1.0.jar!/kamelets/my.kamelet.yaml"));
        // other JARs whose name starts like the catalog
        assertFalse(DefaultChannel.isKameletCatalogUrl(
                "jar:file:/m2/org/apache/camel/kamelets/camel-kamelets-utils/4.24.0/camel-kamelets-utils-4.24.0.jar!/kamelets/my.kamelet.yaml"));
        assertFalse(DefaultChannel.isKameletCatalogUrl(
                "jar:file:/app/lib/main/com.acme.camel-kamelets-foo-1.0.jar!/kamelets/my.kamelet.yaml"));
    }

    private void start(String debugTemplates, String templateLocation, URL jar) throws Exception {
        start(debugTemplates, templateLocation, jar, null);
    }

    private void start(String debugTemplates, String templateLocation, URL jar, String initialBreakpoints)
            throws Exception {
        context = new DefaultCamelContext();
        if (jar != null) {
            jarClassLoader = new URLClassLoader(new URL[] { jar }, getClass().getClassLoader());
            context.setApplicationContextClassLoader(jarClassLoader);
        }
        context.setDebugging(true);
        debugger = DefaultBacklogDebugger.createDebugger(context);
        debugger.setDebugTemplates(debugTemplates);
        debugger.setInitialBreakpoints(initialBreakpoints);
        // the exchanges of a failed test continue after this, not after the default 300 seconds
        debugger.setFallbackTimeout(20);
        context.addService(debugger);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                routeTemplate("myTemplate").templateParameter("name")
                        .from("direct:{{name}}")
                        .setHeader("inside", constant("yes")).id("inside")
                        .setBody(simple("${body} from template")).id("change");
                if (templateLocation != null) {
                    getRouteTemplateCollection().getRouteTemplates().get(0).route().getInput()
                            .setLocation(templateLocation);
                }

                from("seda:start")
                        .setProperty("num", constant(1)).id("foo")
                        .to("direct:custom").id("call")
                        .to("mock:result").id("result");
            }
        });
        context.addRouteFromTemplate("custom", "myTemplate", Map.of("name", "custom"));
        context.start();
        debugger.enableDebugger();
        context.getEndpoint("mock:result", MockEndpoint.class).expectedBodiesReceived("Hello from template");
    }

    private URL kameletJar(String name) throws Exception {
        Path jar = dir.resolve(name);
        try (OutputStream os = Files.newOutputStream(jar); JarOutputStream jos = new JarOutputStream(os)) {
            jos.putNextEntry(new JarEntry("kamelets/my.kamelet.yaml"));
            jos.write("kind: Kamelet\n".getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
        }
        return jar.toUri().toURL();
    }

    private void sendBody() {
        try (ProducerTemplate template = context.createProducerTemplate()) {
            template.sendBody("seda:start", "Hello");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Suspends the exchange at foo, and single-steps it to the call of the template.
     */
    private void stepFromCall() {
        debugger.addBreakpoint("foo");
        sendBody();
        awaitSuspendedAt("foo");
        // in single step mode from foo to the next node
        debugger.stepBreakpoint("foo");
        awaitSuspendedAt("call");
        debugger.step();
    }

    private void awaitSuspendedAt(String id) {
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            Set<String> ids = debugger.getSuspendedBreakpointNodeIds();
            assertEquals(1, ids.size(), ids.toString());
            // a node of a route created from a template has a node prefix
            assertTrue(ids.iterator().next().endsWith(id), ids.toString());
        });
    }

    private void resumeAndAssertDone() throws InterruptedException {
        debugger.resumeAll();
        MockEndpoint.assertIsSatisfied(context, 10, TimeUnit.SECONDS);
    }
}
