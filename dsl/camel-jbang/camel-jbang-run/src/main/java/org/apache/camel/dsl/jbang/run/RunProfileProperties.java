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
package org.apache.camel.dsl.jbang.run;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;
import java.util.Set;
import java.util.StringJoiner;
import java.util.function.Consumer;

import org.apache.camel.dsl.jbang.run.common.MavenResolver;
import org.apache.camel.dsl.jbang.run.common.QuarkusPlatform;
import org.apache.camel.dsl.jbang.run.common.RuntimeUtil;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
import org.apache.camel.util.CamelCaseOrderedProperties;

import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.CAMEL_VERSION;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.DATA_DIR;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.EXCLUDES;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.GAV;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.IGNORE_LOADING_ERROR;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.JAVA_VERSION;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.JFR;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.JFR_PROFILE;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.KAMELETS_VERSION;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.LAZY_BEAN;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.LOCAL_KAMELET_DIR;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.MAVEN_APACHE_SNAPSHOTS;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.MAVEN_CENTRAL_ENABLED;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.MAVEN_SETTINGS;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.MAVEN_SETTINGS_SECURITY;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.OPEN_API;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.PACKAGE_SCAN_JARS;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.PROMPT;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.SPRING_BOOT_VERSION;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.STUB;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.STUB_ANSWERS;
import static org.apache.camel.dsl.jbang.run.common.CamelJBangConstants.STUB_DELAY;

/**
 * The application properties of a run: application.properties of the files (or of the source directory), and the one of
 * the profile, which overrides it. They configure the run as its options do.
 *
 * @since 4.24
 */
public final class RunProfileProperties {

    private RunProfileProperties() {
    }

    /**
     * Loads application.properties and application-profile.properties.
     *
     * @param  baseDir     the directory of the files
     * @param  sourceDir   the source directory, which has the properties when given
     * @param  profile     the profile, null for none
     * @param  loadedFiles where to add the files that exist
     * @param  eachFile    takes the properties of each file that exists, in order (the profile last)
     * @return             the properties, the profile overriding application.properties; null when none of the files
     *                     exists
     */
    public static Properties load(
            Path baseDir, String sourceDir, String profile, Set<Path> loadedFiles, Consumer<Properties> eachFile)
            throws Exception {
        // application.properties
        Path profilePropertiesPath;
        if (sourceDir != null) {
            profilePropertiesPath = Paths.get(sourceDir).resolve("application.properties");
        } else {
            profilePropertiesPath = baseDir.resolve("application.properties");
        }
        // based application-profile.properties
        Properties answer = loadExisting(profilePropertiesPath, loadedFiles, eachFile);

        if (profile != null) {
            if (sourceDir != null) {
                profilePropertiesPath = Paths.get(sourceDir).resolve("application-" + profile + ".properties");
            } else {
                // next to application.properties: the current directory was read, so a run of the files of another
                // folder took application.properties from there and the profile from here (CAMEL-26930)
                profilePropertiesPath = baseDir.resolve("application-" + profile + ".properties");
            }
            // application-profile.properties should override standard application.properties
            Properties override = loadExisting(profilePropertiesPath, loadedFiles, eachFile);
            if (override != null) {
                if (answer == null) {
                    answer = override;
                } else {
                    answer.putAll(override);
                }
            }
        }
        return answer;
    }

    /**
     * Loads the application properties of a run (application.properties of the base directory or of the source
     * directory, and the one of the profile), and configures the request with them, as camel run does with its options.
     * The Kamelets are the ones of this Camel when they configure no version.
     *
     * @param  request  the request, which is configured
     * @param  eachFile takes the properties of each file that exists as well, in order (the profile last), such as for
     *                  what only the caller configures (the logging)
     * @return          the properties, the profile overriding application.properties; null when none of the files
     *                  exists
     */
    public static Properties load(RunRequest request, Consumer<Properties> eachFile) throws Exception {
        Properties answer = load(request.baseDir, request.sourceDir, request.profile, request.profilePropertiesFiles,
                properties -> {
                    applyTo(request, properties);
                    eachFile.accept(properties);
                });
        if (request.kameletsVersion == null) {
            request.kameletsVersion = VersionHelper.extractKameletsVersion();
        }
        return answer;
    }

    private static Properties loadExisting(Path file, Set<Path> loadedFiles, Consumer<Properties> eachFile)
            throws Exception {
        Properties answer = null;
        if (Files.exists(file)) {
            loadedFiles.add(file.toAbsolutePath().normalize());
            answer = loadFile(file);
            eachFile.accept(answer);
        }
        return answer;
    }

    /**
     * Loads a properties file of a run; a route of camel.main.routesIncludePattern without a scheme is a file.
     */
    public static Properties loadFile(Path file) throws Exception {
        Properties prop = new CamelCaseOrderedProperties();
        if (Files.exists(file)) {
            try (InputStream is = Files.newInputStream(file)) {
                prop.load(is);
            }
        }

        // special for routes include pattern that we need to "fix" after reading from properties
        // to make this work in run command
        String value = prop.getProperty("camel.main.routesIncludePattern");
        if (value != null) {
            // if not scheme then must use file: as this is what run command expects
            StringJoiner sj = new StringJoiner(",");
            for (String part : value.split(",")) {
                if (!part.contains(":")) {
                    part = "file:" + part;
                }
                sj.add(part);
            }
            value = sj.toString();
            prop.setProperty("camel.main.routesIncludePattern", value);
        }

        return prop;
    }

    /**
     * Configures the request with what the properties of a file set, as camel run does with its options. An option
     * given on the command line wins over the file (CAMEL-26930).
     */
    public static void applyTo(RunRequest request, Properties properties) {
        request.mavenResolver = MavenResolver.of(properties, request.mavenResolver);
        request.mavenSettings = value(request, "maven-settings", properties, MAVEN_SETTINGS, request.mavenSettings);
        request.mavenSettingsSecurity = value(request, "maven-settings-security", properties, MAVEN_SETTINGS_SECURITY,
                request.mavenSettingsSecurity);
        request.mavenCentralEnabled = "true".equals(value(request, "maven-central-enabled", properties,
                MAVEN_CENTRAL_ENABLED, request.mavenCentralEnabled ? "true" : "false"));
        request.mavenApacheSnapshotEnabled = "true".equals(value(request, "maven-apache-snapshot-enabled", properties,
                MAVEN_APACHE_SNAPSHOTS, request.mavenApacheSnapshotEnabled ? "true" : "false"));
        request.openapi = value(request, "open-api", properties, OPEN_API, request.openapi);
        request.packageScanJars = "true".equals(value(request, "package-scan-jars", properties, PACKAGE_SCAN_JARS,
                request.packageScanJars ? "true" : "false"));
        request.camelVersion = value(request, "camel-version", properties, CAMEL_VERSION, request.camelVersion);
        request.kameletsVersion = value(request, "kamelets-version", properties, KAMELETS_VERSION, request.kameletsVersion);
        request.springBootVersion = properties.getProperty(SPRING_BOOT_VERSION, request.springBootVersion);
        request.javaVersion = value(request, "java-version", properties, JAVA_VERSION, request.javaVersion);
        request.quarkusPlatform = QuarkusPlatform.of(properties,
                request.quarkusPlatform != null ? request.quarkusPlatform : new QuarkusPlatform());
        request.gav = value(request, "gav", properties, GAV, request.gav);
        request.stub = value(request, "stub", properties, STUB, request.stub);
        request.stubAnswers = value(request, "stub-answers", properties, STUB_ANSWERS, request.stubAnswers);
        request.stubDelay = value(request, "stub-delay", properties, STUB_DELAY, request.stubDelay);
        request.dataDir = value(request, "data-dir", properties, DATA_DIR, request.dataDir);
        if (!request.given("exclude")) {
            request.excludes = RuntimeUtil.getCommaSeparatedPropertyAsList(properties, EXCLUDES, request.excludes);
        }
        if (!request.given("ignore-loading-error")) {
            request.ignoreLoadingError = "true".equals(properties.getProperty(IGNORE_LOADING_ERROR,
                    request.ignoreLoadingError ? "true" : "false"));
        }
        if (!request.given("lazy-bean")) {
            request.lazyBean = "true".equals(properties.getProperty(LAZY_BEAN, request.lazyBean ? "true" : "false"));
        }
        if (!request.exportRun && !request.given("prompt")) {
            request.prompt = "true".equals(properties.getProperty(PROMPT, request.prompt ? "true" : "false"));
        }
        request.localKameletDir = value(request, "local-kamelet-dir", properties, LOCAL_KAMELET_DIR,
                request.localKameletDir);
        if (!request.exportRun && !request.given("jfr")) {
            String jfrVal = properties.getProperty(JFR, request.jfr ? "true" : "false");
            request.jfr = "true".equals(jfrVal) || "jfr".equals(jfrVal);
        }
        if (!request.exportRun && !request.given("jfr-profile")) {
            request.jfrProfile = properties.getProperty(JFR_PROFILE, request.jfrProfile);
        }
    }

    /**
     * The value of the option when it is given on the command line, else the value of the file, else the default.
     */
    private static String value(RunRequest request, String option, Properties properties, String key, String value) {
        return request.given(option) ? value : properties.getProperty(key, value);
    }
}
