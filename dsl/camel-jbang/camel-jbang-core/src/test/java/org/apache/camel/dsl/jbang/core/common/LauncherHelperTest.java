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
package org.apache.camel.dsl.jbang.core.common;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.assertj.core.api.Assertions.assertThat;

class LauncherHelperTest {

    // jar:nested: — Spring Boot 3.2+/4.x loader
    // Real URL form: jar:nested:/outer.jar/!BOOT-INF/lib/inner.jar!/
    // The outer-jar boundary is /! (slash-bang), not !/ (bang-slash).

    @Test
    void theJarOfAClassIsTheJarThatHasIt() throws Exception {
        // the launcher JAR of the distribution has the main class only, the classes of the CLI are in the other JARs
        Path jar = Path.of(Test.class.getProtectionDomain().getCodeSource().getLocation().toURI());

        assertThat(LauncherHelper.getJarPath(Test.class)).isEqualTo(jar.toString());
    }

    @Test
    void parsesNestedJarUrlOnLinux() {
        String result = LauncherHelper.parseJarPath(
                "jar:nested:/home/user/camel-launcher-4.23.0.jar/!BOOT-INF/lib/camel-jbang-core.jar!/");
        assertThat(result).isEqualTo("/home/user/camel-launcher-4.23.0.jar");
    }

    @Test
    void parsesNestedJarUrlWithPercentEncodedSpaces() {
        String result = LauncherHelper.parseJarPath(
                "jar:nested:/home/user/my%20app/camel-launcher.jar/!BOOT-INF/lib/camel-jbang-core.jar!/");
        assertThat(result).isEqualTo("/home/user/my app/camel-launcher.jar");
    }

    @Test
    void parsesNestedJarUrlWithWindowsDriveLetter() {
        // Platform-neutral: verify the outer jar filename is extracted regardless of OS path format
        String result = LauncherHelper.parseJarPath(
                "jar:nested:/C:/Users/user/camel-launcher-4.23.0.jar/!BOOT-INF/lib/camel-jbang-core.jar!/");
        assertThat(result).isNotNull().endsWith("camel-launcher-4.23.0.jar");
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void parsesNestedJarUrlWindowsDriveLetterStripsLeadingSlash() {
        // On Windows, Path.of(URI) strips the /C:/ prefix — verify java -jar can use the result
        String result = LauncherHelper.parseJarPath(
                "jar:nested:/C:/Users/user/camel-launcher-4.23.0.jar/!BOOT-INF/lib/camel-jbang-core.jar!/");
        assertThat(result).doesNotStartWith("/C:");
    }

    // jar:file: — Spring Boot 2.x / shade plugin

    @Test
    void parsesJarFileUrlOnLinux() {
        String result = LauncherHelper.parseJarPath(
                "jar:file:/home/user/camel-launcher-4.23.0.jar!/BOOT-INF/classes/");
        assertThat(result).isEqualTo("/home/user/camel-launcher-4.23.0.jar");
    }

    @Test
    void parsesJarFileUrlWithPercentEncodedSpaces() {
        String result = LauncherHelper.parseJarPath(
                "jar:file:/home/user/my%20tools/camel-launcher.jar!/BOOT-INF/classes/");
        assertThat(result).isEqualTo("/home/user/my tools/camel-launcher.jar");
    }

    // file: — direct file URL

    @Test
    void parsesFileUrl() {
        String result = LauncherHelper.parseJarPath("file:/home/user/camel-launcher-4.23.0.jar");
        assertThat(result).isEqualTo("/home/user/camel-launcher-4.23.0.jar");
    }

    @Test
    void parsesFileUrlWithPercentEncodedSpaces() {
        String result = LauncherHelper.parseJarPath("file:/home/user/my%20tools/camel-launcher.jar");
        assertThat(result).isEqualTo("/home/user/my tools/camel-launcher.jar");
    }

    // edge cases

    @Test
    void returnsNullForUnknownScheme() {
        assertThat(LauncherHelper.parseJarPath("http://example.com/camel-launcher.jar")).isNull();
    }

    @Test
    void returnsNullForNestedJarUrlWithoutBoundarySeparator() {
        // Cannot determine outer JAR boundary without /!
        assertThat(LauncherHelper.parseJarPath("jar:nested:/home/user/camel-launcher.jar")).isNull();
    }

    /**
     * CAMEL-26994: a spawned camel process inherits the -D and -X arguments of the CLI, but not the C1 compiler of a
     * short command nor the class data sharing archive of the command.
     */
    @Test
    void aSpawnedProcessDoesNotInheritTheJitAndArchiveOfTheCommand() {
        assertThat(LauncherHelper.forwardedJvmArguments(List.of(
                "-Xmx512m", "-Dhttps.proxyHost=proxy", "-XX:TieredStopAtLevel=1", "-XX:+AutoCreateSharedArchive",
                "-XX:SharedArchiveFile=/home/me/.cache/camel-cli/cds/4.25.0/123/tui.jsa", "-Xlog:cds*=off",
                "-javaagent:/agent.jar", "-agentlib:jdwp=transport=dt_socket", "-XX:+UseG1GC")))
                .containsExactly("-Xmx512m", "-Dhttps.proxyHost=proxy", "-XX:+UseG1GC");
    }

    /**
     * CAMEL-26940: nor the AOT cache of the command, and not the option of its recording that hides the output of the
     * JVM; a diagnostic option of JAVA_OPTS still has the option that unlocks it.
     */
    @Test
    void aSpawnedProcessDoesNotInheritTheAotCacheOfTheCommand() {
        assertThat(LauncherHelper.forwardedJvmArguments(List.of(
                "-Xmx512m", "-XX:TieredStopAtLevel=1", "-XX:AOTMode=record",
                "-XX:AOTConfiguration=/home/me/.cache/camel-cli/aot/4.25.0/123/java-25/get.aotconf", "-Xlog:aot*=off",
                "-XX:+UnlockDiagnosticVMOptions", "-XX:-DisplayVMOutput")))
                .containsExactly("-Xmx512m", "-XX:+UnlockDiagnosticVMOptions");
        assertThat(LauncherHelper.forwardedJvmArguments(List.of(
                "-Xmx512m", "-XX:AOTCache=/home/me/.cache/camel-cli/aot/4.25.0/123/java-25/get.aot", "-Xlog:aot*=off",
                "-Xlog:aot=error:file=\"/home/me/.cache/camel-cli/aot/4.25.0/123/java-25/get.aotlog\"::filecount=0",
                "-XX:AOTCacheOutput=app.aot")))
                .containsExactly("-Xmx512m");
    }
}
