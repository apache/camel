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
package org.apache.camel.dsl.jbang.core.commands.test;

import org.junit.jupiter.api.Test;
import org.junitpioneer.jupiter.ClearSystemProperty;
import org.junitpioneer.jupiter.SetSystemProperty;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Run from the Camel launcher, Citrus runs the Camel CLI of a test with the same launcher JAR, not with JBang
 * (CAMEL-28436).
 */
@ClearSystemProperty(key = TestPlugin.CITRUS_CLI_TYPE)
@ClearSystemProperty(key = TestPlugin.CITRUS_LAUNCHER_JAR)
class TestPluginLauncherTest {

    @Test
    void citrusRunsTheCamelCliWithTheLauncher() {
        TestPlugin.useLauncher("/opt/camel/lib/camel-launcher.jar");

        assertEquals("launcher", System.getProperty(TestPlugin.CITRUS_CLI_TYPE));
        assertEquals("/opt/camel/lib/camel-launcher.jar", System.getProperty(TestPlugin.CITRUS_LAUNCHER_JAR));
    }

    @Test
    @SetSystemProperty(key = TestPlugin.CITRUS_CLI_TYPE, value = "jbang")
    void theTypeThatTheUserSetIsKept() {
        TestPlugin.useLauncher("/opt/camel/lib/camel-launcher.jar");

        assertEquals("jbang", System.getProperty(TestPlugin.CITRUS_CLI_TYPE));
        assertNull(System.getProperty(TestPlugin.CITRUS_LAUNCHER_JAR));
    }

    @Test
    @SetSystemProperty(key = TestPlugin.CITRUS_LAUNCHER_JAR, value = "/opt/other/camel-launcher.jar")
    void theLauncherJarThatTheUserSetIsKept() {
        TestPlugin.useLauncher("/opt/camel/lib/camel-launcher.jar");

        assertEquals("launcher", System.getProperty(TestPlugin.CITRUS_CLI_TYPE));
        assertEquals("/opt/other/camel-launcher.jar", System.getProperty(TestPlugin.CITRUS_LAUNCHER_JAR));
    }

    @Test
    void citrusRunsTheLauncherFromCitrus53() {
        assertFalse(TestPlugin.citrusRunsTheLauncher("5.2.1"));
        assertFalse(TestPlugin.citrusRunsTheLauncher("4.9.0"));
        assertTrue(TestPlugin.citrusRunsTheLauncher("5.3.0"));
        assertTrue(TestPlugin.citrusRunsTheLauncher("5.3.0-SNAPSHOT"));
        assertTrue(TestPlugin.citrusRunsTheLauncher("5.10.1"));
        assertTrue(TestPlugin.citrusRunsTheLauncher("6.0.0"));
        assertFalse(TestPlugin.citrusRunsTheLauncher("unknown"));
        assertFalse(TestPlugin.citrusRunsTheLauncher(null));
    }

    @Test
    void withoutTheJarNothingChanges() {
        TestPlugin.useLauncher(null);

        assertNull(System.getProperty(TestPlugin.CITRUS_CLI_TYPE));
    }
}
