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

import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DependencyDownloaderPropertiesComponentTest {

    @Test
    void theKnownDependenciesOfThePropertiesAreDownloadedWhenTheCamelContextIsInitialized() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext(false)) {
            RecordingDownloader downloader = new RecordingDownloader();
            context.addService(downloader);
            Properties initial = new Properties();
            initial.setProperty("my.dataSource", "org.example.MyDataSource");
            context.getPropertiesComponent().setInitialProperties(initial);
            KnownDependenciesResolver knownDependencies = new KnownDependenciesResolver(context, null, null);
            knownDependencies.addMappings(Map.of("org.example.MyDataSource", "org.example:my-datasource:1.0.0"));

            // KameletMain adds this service before Camel Main has configured the CamelContext, which is not built yet
            context.addService(new DependencyDownloaderPropertiesComponent(context, knownDependencies, true));
            assertFalse(context.isBuild());
            assertTrue(downloader.downloaded.isEmpty(), downloader.downloaded.toString());

            // the properties are scanned when the CamelContext is initialized
            context.init();
            assertEquals(List.of("org.example:my-datasource:1.0.0"), downloader.downloaded);
        }
    }

    /** Records the downloads, with nothing on the classpath, and downloads nothing. */
    private static class RecordingDownloader extends MavenDependencyDownloader {

        private final List<String> downloaded = new CopyOnWriteArrayList<>();

        @Override
        protected void doBuild() {
            // noop
        }

        @Override
        protected void doInit() {
            // noop
        }

        @Override
        protected void doStart() {
            // noop
        }

        @Override
        protected void doStop() {
            // noop
        }

        @Override
        public void downloadDependency(String groupId, String artifactId, String version) {
            downloaded.add(groupId + ":" + artifactId + ":" + version);
        }

        @Override
        public boolean alreadyOnClasspath(String groupId, String artifactId, String version) {
            return false;
        }
    }
}
