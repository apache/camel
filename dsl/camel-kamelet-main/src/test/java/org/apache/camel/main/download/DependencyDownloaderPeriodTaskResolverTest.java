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
package org.apache.camel.main.download;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

import org.apache.camel.impl.engine.SimpleCamelContext;
import org.apache.camel.spi.FactoryFinder;
import org.apache.camel.spi.PeriodTaskResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * With refreshEnabled=true, the JAR of the vault must be there when Camel configures the refresh. Otherwise, the
 * refresh is not started, without an error.
 */
public class DependencyDownloaderPeriodTaskResolverTest {

    @Test
    void runDownloadsTheJarOfEachVault() {
        DependencyDownloaderPeriodTaskResolver.VAULT_REFRESH_ARTIFACTS.forEach((task, artifactId) -> assertEquals(
                List.of("org.apache.camel:" + artifactId), resolveAndRecordDownloads(task), task));
    }

    @Test
    void anotherTaskDownloadsNothing() {
        assertEquals(List.of(), resolveAndRecordDownloads("my-task"));
    }

    @Test
    void theRefreshOfEveryVaultIsKnown() throws IOException {
        // the generated file has the tasks of all components
        Properties known = new Properties();
        try (InputStream is = getClass().getResourceAsStream("/camel-factoryfinder-known-dependencies.properties")) {
            known.load(is);
        }
        Map<String, String> tasks = new TreeMap<>();
        String prefix = PeriodTaskResolver.RESOURCE_PATH;
        for (String key : known.stringPropertyNames()) {
            if (key.startsWith(prefix) && key.endsWith("-refresh")) {
                tasks.put(key.substring(prefix.length()), known.getProperty(key).replace("camel:", "camel-"));
            }
        }
        assertTrue(tasks.containsKey("hashicorp-secret-refresh"), tasks.toString());
        assertEquals(tasks, new TreeMap<>(DependencyDownloaderPeriodTaskResolver.VAULT_REFRESH_ARTIFACTS));
    }

    private static List<String> resolveAndRecordDownloads(String task) {
        List<String> downloaded = new ArrayList<>();
        try (SimpleCamelContext context = new SimpleCamelContext()) {
            context.addService(
                    DependencyDownloaderPropertiesFunctionResolverTest.recordingDownloader(context, downloaded));
            FactoryFinder finder
                    = context.getCamelContextExtension().getBootstrapFactoryFinder(PeriodTaskResolver.RESOURCE_PATH);
            new DependencyDownloaderPeriodTaskResolver(finder, context, context.getVersion(), false)
                    .newInstance(task, Runnable.class);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return downloaded;
    }
}
