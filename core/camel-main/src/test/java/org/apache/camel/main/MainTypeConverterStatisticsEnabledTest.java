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

import org.apache.camel.CamelContext;
import org.apache.camel.spi.TypeConverterRegistry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Camel Main builds the CamelContext, which creates the type converter registry, before it applies the configuration,
 * so camel.main.typeConverterStatisticsEnabled must be applied before the context is built (CAMEL-27103).
 */
public class MainTypeConverterStatisticsEnabledTest {

    @Test
    public void testTypeConverterStatisticsEnabledFromProperties() throws Exception {
        Main main = new Main();
        main.addInitialProperty("camel.main.typeConverterStatisticsEnabled", "true");
        assertStatisticsEnabled(main);
    }

    @Test
    public void testTypeConverterStatisticsEnabledFromConfigure() throws Exception {
        Main main = new Main();
        main.configure().withTypeConverterStatisticsEnabled(true);
        assertStatisticsEnabled(main);
    }

    @Test
    public void testTypeConverterStatisticsEnabledFromSystemProperty() throws Exception {
        // lower case, as the auto configuration ignores case
        System.setProperty("camel.main.typeconverterstatisticsenabled", "true");
        try {
            assertStatisticsEnabled(new Main());
        } finally {
            System.clearProperty("camel.main.typeconverterstatisticsenabled");
        }
    }

    @Test
    public void testTypeConverterStatisticsEnabledOnContextBeforeBuild() throws Exception {
        // enabled in code before the context is built: the default (false) of camel.main must not turn it off
        Main main = new Main() {
            @Override
            protected CamelContext createCamelContext() {
                CamelContext context = super.createCamelContext();
                context.setTypeConverterStatisticsEnabled(true);
                return context;
            }
        };
        main.start();
        try {
            CamelContext context = main.getCamelContext();
            // the option tells what the registry does, it is not turned off by the default of camel.main
            assertTrue(context.isTypeConverterStatisticsEnabled());
            assertTrue(main.configure().isTypeConverterStatisticsEnabled());

            TypeConverterRegistry.Statistics statistics = context.getTypeConverterRegistry().getStatistics();
            long before = statistics.getAttemptCounter();

            assertEquals(123, context.getTypeConverter().convertTo(int.class, "123"));

            assertEquals(before + 1, statistics.getAttemptCounter());
        } finally {
            main.stop();
        }
    }

    @Test
    public void testTypeConverterStatisticsEnabledWithPlaceholderStaysDisabled() throws Exception {
        // a placeholder is resolved after the context is built, too late: the option must not say true
        Main main = new Main();
        main.addInitialProperty("camel.main.typeConverterStatisticsEnabled", "{{statsEnabled}}");
        main.addInitialProperty("statsEnabled", "true");
        assertStatisticsDisabled(main);
    }

    @Test
    public void testTypeConverterStatisticsEnabledAfterBuildStaysDisabled() throws Exception {
        // set in Java code after the context is built
        Main main = new Main();
        main.addMainListener(new MainListenerSupport() {
            @Override
            public void beforeConfigure(BaseMainSupport main) {
                main.configure().withTypeConverterStatisticsEnabled(true);
            }
        });
        assertStatisticsDisabled(main);
    }

    @Test
    public void testTypeConverterStatisticsDisabledAfterBuildStaysEnabled() throws Exception {
        // enabled in code, then disabled by a placeholder resolved after the context is built: too late
        Main main = new Main();
        main.configure().withTypeConverterStatisticsEnabled(true);
        main.addInitialProperty("camel.main.typeConverterStatisticsEnabled", "{{statsEnabled}}");
        main.addInitialProperty("statsEnabled", "false");
        assertStatisticsEnabled(main);
    }

    @Test
    public void testCamelContextOptionStaysDisabled() throws Exception {
        // camel.context.* is set on the context after it is built: too late
        Main main = new Main();
        main.addInitialProperty("camel.context.typeConverterStatisticsEnabled", "true");
        assertStatisticsDisabled(main);
    }

    @Test
    public void testSystemPropertyFalseOverridesInitialPropertyTrue() throws Exception {
        // same priority as the auto configuration: a JVM system property wins over an initial property
        System.setProperty("camel.main.typeConverterStatisticsEnabled", "false");
        try {
            Main main = new Main();
            main.addInitialProperty("camel.main.typeConverterStatisticsEnabled", "true");
            main.start();
            try {
                CamelContext context = main.getCamelContext();
                TypeConverterRegistry.Statistics statistics = context.getTypeConverterRegistry().getStatistics();
                long before = statistics.getAttemptCounter();

                assertEquals(123, context.getTypeConverter().convertTo(int.class, "123"));

                assertFalse(context.isTypeConverterStatisticsEnabled());
                assertEquals(before, statistics.getAttemptCounter());
            } finally {
                main.stop();
            }
        } finally {
            System.clearProperty("camel.main.typeConverterStatisticsEnabled");
        }
    }

    @Test
    public void testSystemPropertyFalseOverridesContextEnabledInCode() throws Exception {
        // a configured false is known before the context is built, so it wins over the value set in code, as for the
        // other options of camel.main
        System.setProperty("camel.main.typeConverterStatisticsEnabled", "false");
        try {
            Main main = new Main() {
                @Override
                protected CamelContext createCamelContext() {
                    CamelContext context = super.createCamelContext();
                    context.setTypeConverterStatisticsEnabled(true);
                    return context;
                }
            };
            assertStatisticsDisabled(main);
        } finally {
            System.clearProperty("camel.main.typeConverterStatisticsEnabled");
        }
    }

    @Test
    public void testAlreadyBuiltContextKeepsDisabledWhenPropertyEnables() throws Exception {
        // when the context is already built before Camel Main receives it (e.g. camel-spring-main),
        // the type converter registry is already created without statistics
        Main main = new Main() {
            @Override
            protected CamelContext createCamelContext() {
                CamelContext context = super.createCamelContext();
                context.build();
                return context;
            }
        };
        main.addInitialProperty("camel.main.typeConverterStatisticsEnabled", "true");
        assertStatisticsDisabled(main);
    }

    @Test
    public void testAlreadyBuiltContextKeepsEnabledWhenPropertyDisables() throws Exception {
        // when the context is already built with statistics enabled, a property set afterwards cannot disable them
        Main main = new Main() {
            @Override
            protected CamelContext createCamelContext() {
                CamelContext context = super.createCamelContext();
                context.setTypeConverterStatisticsEnabled(true);
                context.build();
                return context;
            }
        };
        main.addInitialProperty("camel.main.typeConverterStatisticsEnabled", "false");
        assertStatisticsEnabled(main);
    }

    @Test
    public void testSystemPropertyIgnoredWhenSystemPropertiesDisabled() throws Exception {
        // the JVM system properties are disabled in the properties, so the early lookup must not use them either
        System.setProperty("camel.main.typeConverterStatisticsEnabled", "true");
        try {
            Main main = new Main();
            main.addInitialProperty("camel.main.autoConfigurationSystemPropertiesEnabled", "false");
            main.start();
            try {
                CamelContext context = main.getCamelContext();
                TypeConverterRegistry.Statistics statistics = context.getTypeConverterRegistry().getStatistics();
                long before = statistics.getAttemptCounter();

                assertEquals(123, context.getTypeConverter().convertTo(int.class, "123"));

                assertFalse(context.isTypeConverterStatisticsEnabled());
                assertEquals(before, statistics.getAttemptCounter());
            } finally {
                main.stop();
            }
        } finally {
            System.clearProperty("camel.main.typeConverterStatisticsEnabled");
        }
    }

    private static void assertStatisticsEnabled(Main main) throws Exception {
        main.start();
        try {
            CamelContext context = main.getCamelContext();
            assertTrue(context.isTypeConverterStatisticsEnabled());
            assertTrue(main.configure().isTypeConverterStatisticsEnabled());

            TypeConverterRegistry.Statistics statistics = context.getTypeConverterRegistry().getStatistics();
            long before = statistics.getAttemptCounter();

            assertEquals(123, context.getTypeConverter().convertTo(int.class, "123"));

            assertEquals(before + 1, statistics.getAttemptCounter());
        } finally {
            main.stop();
        }
    }

    private static void assertStatisticsDisabled(Main main) throws Exception {
        main.start();
        try {
            CamelContext context = main.getCamelContext();
            assertFalse(context.isTypeConverterStatisticsEnabled());
            assertFalse(main.configure().isTypeConverterStatisticsEnabled());

            TypeConverterRegistry.Statistics statistics = context.getTypeConverterRegistry().getStatistics();
            long before = statistics.getAttemptCounter();

            assertEquals(123, context.getTypeConverter().convertTo(int.class, "123"));

            assertEquals(before, statistics.getAttemptCounter());
        } finally {
            main.stop();
        }
    }
}
