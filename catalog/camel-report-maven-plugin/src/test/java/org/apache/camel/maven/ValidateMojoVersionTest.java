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
package org.apache.camel.maven;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.catalog.VersionManager;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.Model;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Camel version that camel-report:validate validates with (CAMEL-28907).
 */
public class ValidateMojoVersionTest {

    private String bundledVersion;

    @BeforeEach
    public void setUp() {
        bundledVersion = new DefaultCamelCatalog().getCatalogVersion();
        assertFalse(bundledVersion == null || bundledVersion.isBlank(), "The bundled catalog has no version");
    }

    @Test
    public void testNoDownloadWhenTheProjectUsesTheBundledVersion() throws Exception {
        TestValidateMojo mojo = new TestValidateMojo(bundledVersion, true);

        mojo.execute();

        assertTrue(mojo.versionManager.loadedVersions.isEmpty(), "Downloaded " + mojo.versionManager.loadedVersions);
        assertTrue(mojo.log.infos.contains("Validating using Camel version: " + bundledVersion), mojo.log.infos.toString());
    }

    @Test
    public void testTheBundledVersionIsReportedWithoutDownload() throws Exception {
        TestValidateMojo mojo = new TestValidateMojo("4.10.0", false);

        mojo.execute();

        assertTrue(mojo.versionManager.loadedVersions.isEmpty(), "Downloaded " + mojo.versionManager.loadedVersions);
        assertTrue(mojo.log.infos.contains("Validating using Camel version: " + bundledVersion), mojo.log.infos.toString());
        assertFalse(mojo.log.infos.contains("Validating using Camel version: null"), mojo.log.infos.toString());
    }

    @Test
    public void testDownloadWhenTheProjectUsesAnotherVersion() throws Exception {
        TestValidateMojo mojo = new TestValidateMojo("4.10.0", true);

        mojo.execute();

        assertEquals(List.of("4.10.0"), mojo.versionManager.loadedVersions);
        assertTrue(mojo.log.infos.contains("Validating using downloaded Camel version: 4.10.0"),
                mojo.log.infos.toString());
    }

    /**
     * The mojo with a version manager that does not download, and without validating any files.
     */
    private static class TestValidateMojo extends ValidateMojo {

        private final RecordingVersionManager versionManager = new RecordingVersionManager();
        private final RecordingLog log = new RecordingLog();

        TestValidateMojo(String projectCamelVersion, boolean downloadVersion) throws Exception {
            super(null);
            Dependency dependency = new Dependency();
            dependency.setGroupId("org.apache.camel");
            dependency.setArtifactId("camel-core");
            dependency.setVersion(projectCamelVersion);
            Model model = new Model();
            model.addDependency(dependency);
            project = new MavenProject(model);
            setLog(log);
            Field field = ValidateMojo.class.getDeclaredField("downloadVersion");
            field.setAccessible(true);
            field.set(this, downloadVersion);
        }

        @Override
        protected VersionManager createVersionManager() {
            return versionManager;
        }

        @Override
        protected void doExecuteRoutes(CamelCatalog catalog) {
            // no routes to validate
        }

        @Override
        protected void doExecuteConfigurationFiles(CamelCatalog catalog) {
            // no configuration files to validate
        }
    }

    /**
     * Like the MavenVersionManager, it knows a version only once it has loaded one.
     */
    private static class RecordingVersionManager implements VersionManager {

        private final List<String> loadedVersions = new ArrayList<>();
        private String version;
        private ClassLoader classLoader;

        @Override
        public void setClassLoader(ClassLoader classLoader) {
            this.classLoader = classLoader;
        }

        @Override
        public ClassLoader getClassLoader() {
            return classLoader;
        }

        @Override
        public String getLoadedVersion() {
            return version;
        }

        @Override
        public boolean loadVersion(String version) {
            loadedVersions.add(version);
            this.version = version;
            return true;
        }

        @Override
        public String getRuntimeProviderLoadedVersion() {
            return null;
        }

        @Override
        public boolean loadRuntimeProviderVersion(String groupId, String artifactId, String version) {
            return false;
        }

        @Override
        public InputStream getResourceAsStream(String name) {
            return ValidateMojoVersionTest.class.getClassLoader().getResourceAsStream(name);
        }
    }

    private static class RecordingLog extends SystemStreamLog {

        private final List<String> infos = new ArrayList<>();

        @Override
        public void info(CharSequence content) {
            infos.add(content.toString());
            super.info(content);
        }
    }
}
