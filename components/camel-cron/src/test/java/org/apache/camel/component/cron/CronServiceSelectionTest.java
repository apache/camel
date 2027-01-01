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
package org.apache.camel.component.cron;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The cron service is chosen when the component starts, or when its first endpoint is created, and not when the
 * component is initialized: Camel Main and Camel on Spring Boot initialize a component before they set its options.
 */
public class CronServiceSelectionTest {

    private final WarnAppender warnings = new WarnAppender();
    private CamelContext context;

    @BeforeEach
    void createContext() {
        context = new DefaultCamelContext();
        warnings.start();
        ((Logger) LogManager.getLogger(CronHelper.class)).addAppender(warnings);
    }

    @AfterEach
    void stopContext() {
        ((Logger) LogManager.getLogger(CronHelper.class)).removeAppender(warnings);
        context.stop();
    }

    @Test
    void optionSetAfterTheComponentIsInitialized() throws Exception {
        CronComponent cron = initializedComponent();
        assertNull(cron.getService());

        cron.setCronService("other");
        context.addRoutes(cronRoute());
        MockEndpoint mock = context.getEndpoint("mock:result", MockEndpoint.class);
        mock.expectedMinimumMessageCount(1);
        context.start();

        assertInstanceOf(OtherCamelCronService.class, cron.getService());
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void optionSetAfterTheComponentIsInitializedSelectsABean() throws Exception {
        context.getRegistry().bind("one", new DummyCamelCronService("one"));
        context.getRegistry().bind("two", new DummyCamelCronService("two"));
        CronComponent cron = initializedComponent();

        cron.setCronService("two");
        context.start();

        assertEquals("two", cron.getService().getId());
    }

    @Test
    void wrongNameFailsTheStartWithARoute() throws Exception {
        initializedComponent().setCronService("nosuch");
        context.addRoutes(cronRoute());

        assertNoSuch(assertThrows(Exception.class, () -> context.start()));
    }

    @Test
    void wrongNameFailsTheStartWithoutARoute() {
        initializedComponent().setCronService("nosuch");

        assertNoSuch(assertThrows(Exception.class, () -> context.start()));
    }

    @Test
    void endpointCreatedBeforeTheComponentIsStarted() {
        CronComponent cron = initializedComponent();
        cron.setCronService("other");

        context.getEndpoint("cron:tab?schedule=0/1 * * * * ?");

        assertInstanceOf(OtherCamelCronService.class, cron.getService());
    }

    @Test
    void wrongNameFailsEachEndpoint() {
        initializedComponent().setCronService("nosuch");

        // not a NullPointerException the second time
        for (int i = 0; i < 2; i++) {
            assertNoSuch(assertThrows(Exception.class, () -> context.getEndpoint("cron:tab?schedule=0/1 * * * * ?")));
        }
    }

    @Test
    void componentCreatedAfterTheStart() throws Exception {
        context.start();
        assertNull(context.hasComponent("cron"));

        context.addRoutes(cronRoute());

        assertEquals("dummy", context.getComponent("cron", CronComponent.class).getService().getId());
    }

    @Test
    void oneCronServiceOnTheClasspathDoesNotWarn() throws Exception {
        context.addRoutes(cronRoute());
        context.start();

        assertEquals("dummy", context.getComponent("cron", CronComponent.class).getService().getId());
        assertEquals(List.of(), warnings.messages);
    }

    @Test
    void severalCronServicesOnTheClasspathWarnOnce(@TempDir Path dir) throws Exception {
        withSecondCronService(dir, () -> {
            context.addRoutes(cronRoute());
            context.start();
            context.getEndpoint("cron:tab2?schedule=0/1 * * * * ?");
        });

        // the first one on the classpath, as without the WARN
        assertEquals("dummy", context.getComponent("cron", CronComponent.class).getService().getId());
        assertEquals(1, warnings.messages.size(), warnings.messages.toString());
        String message = warnings.messages.get(0);
        assertTrue(message.contains("2 cron services on the classpath: [dummy, other]. Using dummy"), message);
        assertTrue(message.contains("cronService"), message);
    }

    @Test
    void severalCronServicesOnTheClasspathDoNotWarnWhenOneIsChosen(@TempDir Path dir) throws Exception {
        withSecondCronService(dir, () -> {
            initializedComponent().setCronService("other");
            context.start();
        });

        assertEquals("other", context.getComponent("cron", CronComponent.class).getService().getId());
        assertEquals(List.of(), warnings.messages);
    }

    @Test
    void severalCronServicesOnTheClasspathDoNotWarnWhenABeanIsUsed(@TempDir Path dir) throws Exception {
        context.getRegistry().bind("myCron", new DummyCamelCronService("bean"));
        withSecondCronService(dir, () -> {
            initializedComponent();
            context.start();
        });

        assertEquals("bean", context.getComponent("cron", CronComponent.class).getService().getId());
        assertEquals(List.of(), warnings.messages);
    }

    /**
     * As Camel Main and Camel on Spring Boot do before they set the options of a component.
     */
    private CronComponent initializedComponent() {
        CronComponent cron = context.getComponent("cron", CronComponent.class);
        ServiceHelper.initService(cron);
        return cron;
    }

    private static RouteBuilder cronRoute() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("cron:tab?schedule=0/1 * * * * ?").to("mock:result");
            }
        };
    }

    private static void assertNoSuch(Exception e) {
        Throwable cause = e;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        assertInstanceOf(IllegalArgumentException.class, cause);
        assertTrue(cause.getMessage().contains("Cannot find the CamelCronService nosuch"), cause.getMessage());
    }

    /**
     * Runs the code with a second JAR on the classpath that has a cron service.
     */
    private static void withSecondCronService(Path dir, ThrowingRunnable code) throws Exception {
        Path file = dir.resolve("META-INF/services/org/apache/camel/cron/cron-service");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class=" + OtherCamelCronService.class.getName());

        ClassLoader old = Thread.currentThread().getContextClassLoader();
        try (URLClassLoader loader = new URLClassLoader(new URL[] { dir.toUri().toURL() }, old)) {
            Thread.currentThread().setContextClassLoader(loader);
            code.run();
        } finally {
            Thread.currentThread().setContextClassLoader(old);
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static final class WarnAppender extends AbstractAppender {

        private final List<String> messages = new CopyOnWriteArrayList<>();

        private WarnAppender() {
            super("warnings", null, null, true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLevel() == Level.WARN) {
                messages.add(event.getMessage().getFormattedMessage());
            }
        }
    }
}
