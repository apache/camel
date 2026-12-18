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
package org.apache.camel.dsl.jbang.launcher;

import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Windows equivalent of {@link CamelShDiscoveryTest}: verifies camel.bat implements the same shared Java 21+ discovery
 * contract with observably equivalent behavior.
 */
@EnabledOnOs(OS.WINDOWS)
class CamelBatDiscoveryTest {

    private static final Path SCRIPT = Paths.get("src/main/resources/bin/camel.bat");

    private static final String JAVA21 = "openjdk version \"21.0.3\" 2024-04-16";
    private static final String JAVA25 = "openjdk version \"25\" 2025-09-16";
    private static final String JAVA17 = "openjdk version \"17.0.2\" 2022-01-18";
    private static final String JAVA17_EA = "openjdk version \"17-ea\"";
    private static final String JAVA26_EA = "openjdk version \"26-ea\" 2026-03-17";
    private static final String JAVA11 = "openjdk version \"11.0.20\" 2023-07-18";
    private static final String JAVA8 = "java version \"1.8.0_202\"";
    private static final String GARBAGE = "totally not a java banner";

    private Path home(Path base) throws Exception {
        return FakeJava.newLauncherHome(base, SCRIPT);
    }

    private Map<String, String> isolatedEnvironment() {
        String systemRoot = System.getenv("SystemRoot");
        assertTrue(systemRoot != null && !systemRoot.isBlank(), "Windows test fixture requires SystemRoot");
        Path system32 = Path.of(systemRoot, "System32");
        assertTrue(Files.isDirectory(system32), "Windows test fixture requires SystemRoot\\System32: " + system32);
        Map<String, String> env = new HashMap<>();
        // Include System32 and PowerShell so camel.bat's CDS install-directory hash works.
        Path powerShell = Path.of(systemRoot, "System32", "WindowsPowerShell", "v1.0");
        env.put("PATH", system32 + ";" + powerShell);
        return env;
    }

    private Path currentJavaHome() {
        Path javaHome = Path.of(System.getProperty("java.home"));
        assertTrue(Files.isRegularFile(javaHome.resolve("bin/java.exe")),
                "Windows test fixture requires the current JDK java.exe: " + javaHome);
        return javaHome;
    }

    @Test
    void skipsSourcesAndJavadocJars(@TempDir Path base) throws Exception {
        Path h = home(Files.createDirectories(base.resolve("launcher with spaces")));
        Files.writeString(FakeJava.lib(h).resolve("camel-launcher-9.9.9-sources.jar"), "sources");
        Files.writeString(FakeJava.lib(h).resolve("camel-launcher-zzz-sources.jar"), "sources");
        Files.writeString(FakeJava.lib(h).resolve("camel-launcher-9.9.9-javadoc.jar"), "javadoc");
        Files.writeString(FakeJava.lib(h).resolve("camel-launcher-zzz-javadoc.jar"), "javadoc");
        Path java = FakeJava.writeFakeJava(base, "java", JAVA21, 0, "JAVACMD");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", java.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "hawtio");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains(FakeJava.lib(h).resolve("camel-launcher-9.9.9.jar").toString()), r.stdout());
        assertFalse(r.stdout().contains("-sources.jar"), r.stdout());
        assertFalse(r.stdout().contains("-javadoc.jar"), r.stdout());
    }

    @Test
    void usesAClassDataSharingArchivePerCommand(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path java = FakeJava.writeFakeJava(base, "java", JAVA21, 0, "ARGS");
        Path localAppData = Files.createDirectories(base.resolve("local app data"));
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", java.toString());
        env.put("LOCALAPPDATA", localAppData.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        String hash = FakeJava.batCdsHash(FakeJava.batBasedirString(h));
        Path archives = localAppData.resolve("camel-cli").resolve("cds").resolve("9.9.9").resolve(hash);
        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("-XX:+AutoCreateSharedArchive \"-XX:SharedArchiveFile="
                                       + archives.resolve("version.jsa") + "\" \"-Xlog:cds*=off\" -jar "),
                r.stdout());
        assertTrue(Files.isDirectory(archives), "the JVM does not start without the directory of the archive");
    }

    /**
     * CAMEL-26994: the short commands run with the C1 compiler only; the others, and the CLI without a command, keep
     * C2; and a JIT option of JAVA_OPTS is used as given.
     */
    @Test
    void theShortCommandsRunWithC1Only(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path java = FakeJava.writeFakeJava(base, "java", JAVA21, 0, "ARGS");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", java.toString());
        env.put("CAMEL_CDS", "false");

        for (String command : List.of("get", "version", "validate")) {
            FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, command, "x");
            assertEquals(0, r.exitCode(), r.stderr());
            assertTrue(r.stdout().contains("-Xmx512m -XX:TieredStopAtLevel=1"), command + ": " + r.stdout());
        }
        for (String command : List.of("run", "tui", "--help", "getx")) {
            FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, command, "x");
            assertEquals(0, r.exitCode(), r.stderr());
            assertFalse(r.stdout().contains("TieredStopAtLevel"), command + ": " + r.stdout());
        }

        env.put("JAVA_OPTS", "-Xmx1g -XX:TieredStopAtLevel=4");
        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "get");
        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("-Xmx1g -XX:TieredStopAtLevel=4"), r.stdout());
        assertFalse(r.stdout().contains("TieredStopAtLevel=1"), r.stdout());
    }

    @Test
    void usesTheArchiveOfCamelWithoutACommand(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path java = FakeJava.writeFakeJava(base, "java", JAVA21, 0, "ARGS");
        Path localAppData = Files.createDirectories(base.resolve("lad"));
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", java.toString());
        env.put("LOCALAPPDATA", localAppData.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "--help");

        String hash = FakeJava.batCdsHash(FakeJava.batBasedirString(h));
        assertTrue(r.stdout().contains(
                "-XX:SharedArchiveFile=" + localAppData.resolve("camel-cli\\cds\\9.9.9\\" + hash + "\\camel.jsa") + "\""),
                r.stdout());
    }

    @Test
    void removesAnEmptyArchive(@TempDir Path base) throws Exception {
        // the JVM does not replace an empty archive, which it leaves when it stops while writing one
        Path h = home(base);
        Path java = FakeJava.writeFakeJava(base, "java", JAVA21, 0, "ARGS");
        Path localAppData = Files.createDirectories(base.resolve("lad"));
        String hash = FakeJava.batCdsHash(FakeJava.batBasedirString(h));
        Path archive = Files.createDirectories(localAppData.resolve("camel-cli\\cds\\9.9.9\\" + hash)).resolve("version.jsa");
        Files.createFile(archive);
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", java.toString());
        env.put("LOCALAPPDATA", localAppData.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertTrue(r.stdout().contains("-XX:SharedArchiveFile=" + archive), r.stdout());
        assertFalse(Files.exists(archive));
    }

    @Test
    void noArchiveWhenTurnedOffOrJavaOptsHaveCdsOptions(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path java = FakeJava.writeFakeJava(base, "java", JAVA21, 0, "ARGS");
        Path localAppData = Files.createDirectories(base.resolve("lad"));
        for (Map.Entry<String, String> setting : Map.of(
                "CAMEL_CDS", "false",
                "JAVA_OPTS", "-XX:AOTCache=app.aot").entrySet()) {
            Map<String, String> env = isolatedEnvironment();
            env.put("JAVACMD", java.toString());
            env.put("LOCALAPPDATA", localAppData.toString());
            env.put(setting.getKey(), setting.getValue());

            FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

            assertEquals(0, r.exitCode(), r.stderr());
            assertFalse(r.stdout().contains("SharedArchiveFile"), setting + ": " + r.stdout());
        }
    }

    private Path aotDirectory(Path localAppData, Path launcherHome, int javaMajor) throws Exception {
        String hash = FakeJava.batCdsHash(FakeJava.batBasedirString(launcherHome));
        return localAppData.resolve("camel-cli").resolve("aot").resolve("9.9.9").resolve(hash).resolve("java-" + javaMajor);
    }

    private static List<String> aotFiles(Path dir) throws Exception {
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(f -> f.getFileName().toString()).sorted().toList();
        }
    }

    /**
     * CAMEL-26940: on Java 25, the first run of a short command records, the second creates the AOT cache in the
     * background (and runs without), and the runs after use it.
     */
    @Test
    void theShortCommandsUseAnAotCacheOnJava25(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path java = FakeJava.writeFakeAotJdk(base.resolve("jdk"), "25.0.1");
        Path localAppData = Files.createDirectories(base.resolve("local app data"));
        Path dir = aotDirectory(localAppData, h, 25);
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", java.toString());
        env.put("LOCALAPPDATA", localAppData.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "get", "route");
        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("ARGS=-Xmx512m|-XX:TieredStopAtLevel=1|-XX:AOTMode=record|-XX:AOTConfiguration="
                                       + dir.resolve("get.aotconf")
                                       + "|-Xlog:aot*=off|-XX:+DisplayVMOutputToStderr|-jar|"),
                r.stdout());
        assertTrue(Files.exists(dir.resolve("get.aotconf")));

        r = FakeJava.run(h.resolve("camel.bat"), env, "get", "route");
        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("ARGS=-Xmx512m|-XX:TieredStopAtLevel=1|-jar|"), r.stdout());
        await().atMost(30, TimeUnit.SECONDS).until(() -> aotFiles(dir).equals(List.of("get.aot")));
        assertEquals("cache of configuration", Files.readString(dir.resolve("get.aot")));

        r = FakeJava.run(h.resolve("camel.bat"), env, "get", "route");
        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("ARGS=-Xmx512m|-XX:TieredStopAtLevel=1|-XX:AOTCache=" + dir.resolve("get.aot")
                                       + "|-Xlog:aot*=off|-Xlog:aot=error:file=\"" + dir.resolve("get.aotlog")
                                       + "\"::filecount=0|-jar|"),
                r.stdout());
    }

    /** Java 25 keeps the CDS archive for the commands that are not short, and Java 21 for all. */
    @Test
    void theOtherCommandsAndJava21UseTheClassDataSharingArchive(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path java25 = FakeJava.writeFakeJava(base.resolve("j25"), "java", JAVA25, 0, "ARGS");
        Path java21 = FakeJava.writeFakeJava(base.resolve("j21"), "java", JAVA21, 0, "ARGS");
        Path localAppData = Files.createDirectories(base.resolve("lad"));
        Map<String, String> env = isolatedEnvironment();
        env.put("LOCALAPPDATA", localAppData.toString());

        env.put("JAVACMD", java25.toString());
        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "run", "x.yaml");
        assertTrue(r.stdout().contains("-XX:SharedArchiveFile="), r.stdout());
        assertFalse(r.stdout().contains("AOT"), r.stdout());

        env.put("JAVACMD", java21.toString());
        r = FakeJava.run(h.resolve("camel.bat"), env, "get");
        assertTrue(r.stdout().contains("-XX:SharedArchiveFile="), r.stdout());
        assertFalse(r.stdout().contains("AOT"), r.stdout());
    }

    /** When the JVM could not use the cache (it wrote why in the log), the next run records again. */
    @Test
    void recordsAgainWhenTheJvmCouldNotUseTheCache(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path java = FakeJava.writeFakeJava(base, "java", JAVA25, 0, "ARGS");
        Path localAppData = Files.createDirectories(base.resolve("lad"));
        Path dir = Files.createDirectories(aotDirectory(localAppData, h, 25));
        Files.writeString(dir.resolve("get.aot"), "cache");
        Files.writeString(dir.resolve("get.aotlog"), "[error][aot] shared class paths mismatch");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", java.toString());
        env.put("LOCALAPPDATA", localAppData.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "get");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("-XX:AOTMode=record \"-XX:AOTConfiguration=" + dir.resolve("get.aotconf") + "\""),
                r.stdout());
        assertFalse(Files.exists(dir.resolve("get.aot")));
        assertFalse(Files.exists(dir.resolve("get.aotlog")));
    }

    /**
     * A recording that ended without a configuration, and a creation that failed, record again the first time, and give
     * the CDS archive back the second time.
     */
    @Test
    void usesTheClassDataSharingArchiveWhenRecordingOrCreatingFailsTwice(@TempDir Path base) throws Exception {
        Path h = home(base);
        // this java records nothing
        Path java = FakeJava.writeFakeJava(base, "java", JAVA25, 0, "ARGS");
        Path localAppData = Files.createDirectories(base.resolve("lad"));
        Path dir = aotDirectory(localAppData, h, 25);
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", java.toString());
        env.put("LOCALAPPDATA", localAppData.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "get");
        assertTrue(r.stdout().contains("-XX:AOTMode=record"), r.stdout());
        r = FakeJava.run(h.resolve("camel.bat"), env, "get");
        assertTrue(r.stdout().contains("-XX:AOTMode=record"), r.stdout());
        assertTrue(Files.exists(dir.resolve("get.aotfail")));
        for (int i = 0; i < 2; i++) {
            r = FakeJava.run(h.resolve("camel.bat"), env, "get");
            assertEquals(0, r.exitCode(), r.stderr());
            assertTrue(r.stdout().contains("-XX:SharedArchiveFile="), r.stdout());
            assertFalse(r.stdout().contains("AOT"), r.stdout());
        }
        assertTrue(Files.exists(dir.resolve("get.noaot")));

        // this one records, but cannot create
        env.put("JAVACMD", FakeJava.writeFakeAotJdk(base.resolve("jdk"), "25").toString());
        env.put("FAKE_AOT_CREATE_FAILS", "true");
        FakeJava.run(h.resolve("camel.bat"), env, "doc");
        FakeJava.run(h.resolve("camel.bat"), env, "doc");
        await().atMost(30, TimeUnit.SECONDS).until(() -> Files.exists(dir.resolve("doc.aotfail")));
        await().atMost(30, TimeUnit.SECONDS).until(() -> aotFiles(dir).stream().noneMatch(f -> f.startsWith("doc.")
                && f.endsWith(".aotconf")));
        assertFalse(Files.exists(dir.resolve("doc.noaot")));
        r = FakeJava.run(h.resolve("camel.bat"), env, "doc");
        assertTrue(r.stdout().contains("-XX:AOTMode=record"), r.stdout());
        FakeJava.run(h.resolve("camel.bat"), env, "doc");
        await().atMost(30, TimeUnit.SECONDS).until(() -> Files.exists(dir.resolve("doc.noaot")));
        await().atMost(30, TimeUnit.SECONDS).until(() -> aotFiles(dir).stream().noneMatch(f -> f.endsWith(".aotconf")));
        r = FakeJava.run(h.resolve("camel.bat"), env, "doc");
        assertTrue(r.stdout().contains("-XX:SharedArchiveFile="), r.stdout());
        assertFalse(r.stdout().contains("AOT"), r.stdout());
    }

    /**
     * A run while another records (its run holds the marker open) runs without the cache, and does not take the
     * recording for a failed one; a marker that is no longer open is.
     */
    @Test
    void runsWithoutTheCacheWhileAnotherRunRecords(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path java = FakeJava.writeFakeJava(base, "java", JAVA25, 0, "ARGS");
        Path localAppData = Files.createDirectories(base.resolve("lad"));
        Path dir = Files.createDirectories(aotDirectory(localAppData, h, 25));
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", java.toString());
        env.put("LOCALAPPDATA", localAppData.toString());
        Path marker = dir.resolve("get.12345.recording");

        // java.io opens the file without sharing its deletion, as cmd does for the marker of a recording
        try (FileOutputStream recording = new FileOutputStream(marker.toFile())) {
            for (int i = 0; i < 2; i++) {
                FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "get");
                assertEquals(0, r.exitCode(), r.stderr());
                // neither the cache nor the CDS archive
                assertTrue(r.stdout().contains("RAN=ARGS"), r.stdout());
                assertFalse(r.stdout().contains("AOT"), r.stdout());
                assertFalse(r.stdout().contains("SharedArchiveFile"), r.stdout());
            }
            assertTrue(Files.exists(marker));
        }

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "get");
        assertTrue(r.stdout().contains("-XX:AOTMode=record"), r.stdout());
        assertFalse(Files.exists(marker));
        assertTrue(Files.exists(dir.resolve("get.aotfail")));
        // this java records nothing: the marker of the run stays, closed, for the next run to see the failure
        assertEquals(1, aotFiles(dir).stream().filter(f -> f.endsWith(".recording")).count(), aotFiles(dir).toString());

        r = FakeJava.run(h.resolve("camel.bat"), env, "get");
        assertTrue(r.stdout().contains("-XX:SharedArchiveFile="), r.stdout());
        assertTrue(Files.exists(dir.resolve("get.noaot")));
        assertTrue(aotFiles(dir).stream().noneMatch(f -> f.endsWith(".recording")), aotFiles(dir).toString());
    }

    /**
     * The JVM does not start with an AOT cache and CDS or class list options, wherever they come from: they turn the
     * AOT cache off, and the CDS archive stays.
     */
    @Test
    void noAotCacheWhenJavaOptionsHaveCdsOrAotOptions(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path java = FakeJava.writeFakeJava(base, "java", JAVA25, 0, "ARGS");
        Path localAppData = Files.createDirectories(base.resolve("lad"));
        for (Map.Entry<String, String> setting : List.of(
                Map.entry("JAVA_OPTS", "-XX:DumpLoadedClassList=classes.lst"),
                Map.entry("JDK_JAVA_OPTIONS", "-Xshare:off"),
                Map.entry("JAVA_TOOL_OPTIONS", "-Xshare:off"))) {
            Map<String, String> env = isolatedEnvironment();
            env.put("JAVACMD", java.toString());
            env.put("LOCALAPPDATA", localAppData.toString());
            env.put(setting.getKey(), setting.getValue());

            FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "get");

            assertEquals(0, r.exitCode(), r.stderr());
            assertFalse(r.stdout().contains("AOTMode"), setting + ": " + r.stdout());
            assertTrue(r.stdout().contains("-XX:SharedArchiveFile="), setting + ": " + r.stdout());
        }
        assertFalse(Files.exists(localAppData.resolve("camel-cli").resolve("aot")));
    }

    @Test
    void acceptsJava21ViaJavacmd(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path java = FakeJava.writeFakeJava(base, "java", JAVA21, 0, "JAVACMD");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", java.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("RAN=JAVACMD"), r.stdout());
        assertFalse(r.stdout().contains("openjdk version"), "probe banner leaked to stdout");
        assertFalse(r.stderr().contains("openjdk version"), "probe banner leaked to stderr");
    }

    @Test
    void precedenceJavacmdBeatsJavaHome(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path java = FakeJava.writeFakeJava(base, "java", JAVA21, 0, "JAVACMD-FIRST");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", java.toString());
        env.put("JAVA_HOME", currentJavaHome().toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("RAN=JAVACMD-FIRST"), r.stdout());
        assertFalse(r.stdout().contains("RAN=NATIVE-JAVA"), r.stdout());
    }

    @Test
    void candidateSourceOrderIsJavacmdJavaHomePathThenFallback(@TempDir Path base) throws Exception {
        Path h = home(base);
        String launcher = Files.readString(h.resolve("camel.bat"), StandardCharsets.UTF_8);
        List<String> expected = expectedDiscoveryLines();

        assertEquals(expected, executableDiscoveryLines(launcher),
                "active discovery order must be JAVACMD, JAVA_HOME, PATH java.exe, CAMEL_FALLBACK_JAVA");

        String commentedCandidates = String.join("\n", expected.stream().map(line -> "REM " + line).toList());
        String commentedDecoy = "set \"CAMEL_JAVACMD=\"\n" + commentedCandidates + "\n"
                                + ":haveJava\n"
                                + String.join("\n", expected);
        assertFalse(expected.equals(executableDiscoveryLines(commentedDecoy)),
                "commented or out-of-region candidate text must not satisfy the active discovery contract");
    }

    @Test
    void honorsJavaHomeWhenOnlySource(@TempDir Path base) throws Exception {
        Path h = home(base);
        writeRealJavaMarkerJar(h);
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVA_HOME", currentJavaHome().toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("RAN=NATIVE-JAVA"), r.stdout());
        assertTrue(r.stdout().contains("version"), r.stdout());
    }

    @Test
    void missingJavacmdContinuesToJavaHome(@TempDir Path base) throws Exception {
        Path h = home(base);
        writeRealJavaMarkerJar(h);
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", base.resolve("missing-java.bat").toString());
        env.put("JAVA_HOME", currentJavaHome().toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("RAN=NATIVE-JAVA"), r.stdout());
    }

    @Test
    void presentButNonRunnableJavacmdContinuesToJavaHome(@TempDir Path base) throws Exception {
        Path h = home(base);
        writeRealJavaMarkerJar(h);
        Path nonRunnable = base.resolve("not-a-program.exe");
        Files.writeString(nonRunnable, "not a Windows executable", StandardCharsets.UTF_8);
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", nonRunnable.toString());
        env.put("JAVA_HOME", currentJavaHome().toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("RAN=NATIVE-JAVA"), r.stdout());
    }

    @Test
    void acceptsNativeJavaFromPath(@TempDir Path base) throws Exception {
        Path h = home(base);
        writeRealJavaMarkerJar(h);
        Map<String, String> env = isolatedEnvironment();
        env.put("PATH", currentJavaHome().resolve("bin") + ";" + env.get("PATH"));

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("RAN=NATIVE-JAVA"), r.stdout());
    }

    @Test
    void precedenceNativePathBeatsCamelFallbackJava(@TempDir Path base) throws Exception {
        Path h = home(base);
        writeRealJavaMarkerJar(h);
        Path fallback = FakeJava.writeFakeJava(base.resolve("fallback"), "java", JAVA21, 0, "FALLBACK");
        Map<String, String> env = isolatedEnvironment();
        env.put("PATH", currentJavaHome().resolve("bin") + ";" + env.get("PATH"));
        env.put("CAMEL_FALLBACK_JAVA", fallback.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("RAN=NATIVE-JAVA"), r.stdout());
        assertFalse(r.stdout().contains("RAN=FALLBACK"), r.stdout());
    }

    @Test
    void skipsOldJavacmdFallsBackToFallback(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path old = FakeJava.writeFakeJava(base.resolve("old"), "java", JAVA11, 0, "OLD");
        Path fallback = FakeJava.writeFakeJava(base.resolve("fallback"), "java", JAVA21, 0, "FALLBACK");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", old.toString());
        env.put("JAVA_HOME", base.resolve("invalid-java-home").toString());
        env.put("CAMEL_FALLBACK_JAVA", fallback.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("RAN=FALLBACK"), r.stdout());
        assertFalse(r.stdout().contains("RAN=OLD"), r.stdout());
    }

    @Test
    void readsTheVersionFromTheReleaseFileOfTheJdk(@TempDir Path base) throws Exception {
        // the banner of -version is not a Java version: the version comes from the release file, without -version
        Path h = home(base);
        Path java = FakeJava.writeFakeJava(base.resolve("jdk").resolve("bin"), "java", GARBAGE, 0, "RELEASE");
        Files.writeString(base.resolve("jdk").resolve("release"), "IMPLEMENTOR=\"Test\"\r\nJAVA_VERSION=\"21.0.3\"\r\n");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", java.toString());
        env.put("JAVA_HOME", base.resolve("invalid-java-home").toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("RAN=RELEASE"), r.stdout());
    }

    @Test
    void runsTheFindstrOfWindowsNotOneInTheCurrentDirectory(@TempDir Path base) throws Exception {
        // cmd looks for a bare command name in the current directory before PATH: a findstr.bat in the directory
        // where camel runs (a cloned project) must not run. camel.bat runs findstr for the launcher JAR, the release
        // file of the JDK and the banner of -version.
        Path project = Files.createDirectories(base.resolve("project"));
        Files.writeString(project.resolve("findstr.bat"),
                "@echo off\r\necho planted> \"%~dp0planted.txt\"\r\nexit /b 0\r\n");
        Path h = home(base);
        Path probed = FakeJava.writeFakeJava(base.resolve("probed"), "java", JAVA21, 0, "PROBED");
        Path released = FakeJava.writeFakeJava(base.resolve("jdk").resolve("bin"), "java", GARBAGE, 0, "RELEASE");
        Files.writeString(base.resolve("jdk").resolve("release"), "JAVA_VERSION=\"21.0.3\"\r\n");

        for (Path java : List.of(probed, released)) {
            Map<String, String> env = isolatedEnvironment();
            env.put("JAVACMD", java.toString());

            FakeJava.Result r = FakeJava.runIn(project, h.resolve("camel.bat"), env, null, "version");

            assertEquals(0, r.exitCode(), r.stderr());
            assertTrue(r.stdout().contains("RAN=" + (java == probed ? "PROBED" : "RELEASE")), r.stdout());
            assertFalse(Files.exists(project.resolve("planted.txt")), "the findstr.bat of the current directory ran");
        }
    }

    @Test
    void rejectsAnOldJavaFromTheReleaseFileOfTheJdk(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path old = FakeJava.writeFakeJava(base.resolve("jdk").resolve("bin"), "java", JAVA21, 0, "OLD");
        Files.writeString(base.resolve("jdk").resolve("release"), "JAVA_VERSION=\"17.0.2\"\r\n");
        Path fallback = FakeJava.writeFakeJava(base.resolve("fallback"), "java", JAVA21, 0, "FALLBACK");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", old.toString());
        env.put("JAVA_HOME", base.resolve("invalid-java-home").toString());
        env.put("CAMEL_FALLBACK_JAVA", fallback.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("RAN=FALLBACK"), r.stdout());
        assertFalse(r.stdout().contains("RAN=OLD"), r.stdout());
    }

    @Test
    void rejectsWhenNoCandidateQualifies(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path old = FakeJava.writeFakeJava(base.resolve("old"), "java", JAVA8, 0, "OLD");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", old.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(1, r.exitCode());
        assertTrue(r.stderr().contains("21"), "diagnostic must state the Java 21 minimum: " + r.stderr());
        assertTrue(r.stderr().toLowerCase().contains("java"), r.stderr());
    }

    @Test
    void rejectsUnparseableCandidate(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path garbage = FakeJava.writeFakeJava(base.resolve("garbage"), "java", GARBAGE, 0, "GARBAGE");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", garbage.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(1, r.exitCode());
    }

    @Test
    void acceptsAnEarlyAccessJdkOfARecentVersion(@TempDir Path base) throws Exception {
        // 26-ea is Java 26, as camel.sh reads it (CAMEL-26933)
        Path h = home(base);
        Path earlyAccess = FakeJava.writeFakeJava(base.resolve("early-access"), "java", JAVA26_EA, 0, "EARLY");
        Path fallback = FakeJava.writeFakeJava(base.resolve("fallback"), "java", JAVA21, 0, "FALLBACK");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", earlyAccess.toString());
        env.put("CAMEL_FALLBACK_JAVA", fallback.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("RAN=EARLY"), r.stdout());
    }

    @Test
    void rejectsAnEarlyAccessJdkBelowTheMinimumAndContinuesToFallback(@TempDir Path base) throws Exception {
        // 17-ea is Java 17 (the version is split on the dash too), which is below the minimum
        Path h = home(base);
        Path earlyAccess = FakeJava.writeFakeJava(base.resolve("early-access"), "java", JAVA17_EA, 0, "EARLY");
        Path fallback = FakeJava.writeFakeJava(base.resolve("fallback"), "java", JAVA21, 0, "FALLBACK");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", earlyAccess.toString());
        env.put("CAMEL_FALLBACK_JAVA", fallback.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("RAN=FALLBACK"), r.stdout());
        assertFalse(r.stdout().contains("RAN=EARLY"), r.stdout());
    }

    @Test
    void handlesSpacesAndUnicodeInJavaPath(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path java = FakeJava.writeFakeJava(base.resolve("spa ce/über"), "java", JAVA21, 0, "UNICODE");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", java.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("RAN=UNICODE"), r.stdout());
    }

    @Test
    void defaultsHeapWhenJavaOptsUnset(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path java = FakeJava.writeFakeJava(base, "java", JAVA21, 0, "HEAP");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", java.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("-Xmx512m"), "default heap must be applied: " + r.stdout());
    }

    @Test
    void preservesJavaOptsWhenSet(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path java = FakeJava.writeFakeJava(base, "java", JAVA21, 0, "OPTS");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", java.toString());
        env.put("JAVA_OPTS", "-Dcamel.test=1 -Xmx256m");

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("-Dcamel.test=1"), r.stdout());
        assertTrue(r.stdout().contains("-Xmx256m"), r.stdout());
        assertFalse(r.stdout().contains("-Xmx512m"), "default heap must not be added when JAVA_OPTS is set");
    }

    @Test
    void javacmdBatchWrapperReturnsForProbeAndLaunchAndPreservesBehavior(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path wrapper = writeBatch(base.resolve("wrapper"), "java",
                "if \"%~1\"==\"-version\" (",
                "  echo " + JAVA21 + " 1>&2",
                "  exit /b 0",
                ")",
                "set ARG_COUNT=0",
                "for %%a in (%*) do set /a ARG_COUNT+=1 >NUL",
                "echo ARG_COUNT=%ARG_COUNT%",
                "echo ARG1=[%~1]",
                "echo ARG2=[%~2]",
                "echo ARG3=[%~3]",
                "echo ARG4=[%~4]",
                "echo ARG5=[%~5]",
                "echo ARG6=[%~6]",
                "echo STDERR=JAVACMD-WRAPPER 1>&2",
                "more",
                "exit /b 37");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", wrapper.toString());

        FakeJava.Result r = FakeJava.runWithInput(h.resolve("camel.bat"), env, "route input\r\n", "run",
                "my route.yaml");

        assertEquals(37, r.exitCode(), "batch child exit code must be propagated");
        assertTrue(r.stdout().contains("ARG_COUNT=5"), r.stdout());
        assertTrue(r.stdout().contains("ARG1=[-Xmx512m]"), r.stdout());
        assertTrue(r.stdout().contains("ARG2=[-jar]"), r.stdout());
        assertTrue(r.stdout().contains("ARG3=[" + FakeJava.lib(h).resolve("camel-launcher-9.9.9.jar") + "]"), r.stdout());
        assertTrue(r.stdout().contains("ARG4=[run]"), r.stdout());
        assertTrue(r.stdout().contains("ARG5=[my route.yaml]"), r.stdout());
        assertTrue(r.stdout().contains("ARG6=[]"), r.stdout());
        assertTrue(r.stdout().contains("route input"), "stdin did not reach batch child stdout: " + r.stdout());
        assertTrue(r.stderr().contains("STDERR=JAVACMD-WRAPPER"), "batch child stderr was not preserved: " + r.stderr());
    }

    @Test
    void finalBatchWrapperReturnsToLauncherStatementAfterCall(@TempDir Path base) throws Exception {
        Path sentinel = base.resolve("launcher-resumed.txt");
        Path h = instrumentBatchLaunchReturn(home(base), sentinel);
        Path wrapper = FakeJava.writeFakeJava(base.resolve("wrapper"), "java", JAVA21, 41, "RETURN");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", wrapper.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(41, r.exitCode(), "captured batch child exit code must survive sentinel instrumentation");
        assertEquals("LAUNCHER-RESUMED", Files.readString(sentinel).trim(),
                "launcher did not resume after the final batch wrapper call");
    }

    @Test
    void fallbackBatchWrapperIsReachedAfterInvalidCandidatesAndPropagatesExit(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path old = FakeJava.writeFakeJava(base.resolve("old"), "java", JAVA11, 0, "OLD");
        Path fallback = FakeJava.writeFakeJava(base.resolve("fallback"), "java", JAVA21, 29, "FALLBACK-WRAPPER");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", old.toString());
        env.put("JAVA_HOME", base.resolve("missing-home").toString());
        env.put("CAMEL_FALLBACK_JAVA", fallback.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(29, r.exitCode(), "fallback batch child exit code must be propagated");
        assertTrue(r.stdout().contains("RAN=FALLBACK-WRAPPER"), r.stdout());
    }

    @Test
    void baseDirProbeFallbackCleansArtifactWhenTempAndTmpAreAbsent(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path probePathMarker = base.resolve("probe-path.txt");
        Path java = writeBatch(base.resolve("wrapper"), "java",
                "if \"%~1\"==\"-version\" (",
                "  echo %_PROBE% >\"" + probePathMarker + "\"",
                "  echo " + JAVA21 + " 1>&2",
                "  exit /b 0",
                ")",
                "echo RAN=BASEDIR-PROBE",
                "exit /b 0");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", java.toString());
        assertFalse(env.containsKey("TEMP"));
        assertFalse(env.containsKey("TMP"));

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(0, r.exitCode(), r.stderr());
        Path actualProbe = Path.of(Files.readString(probePathMarker).trim()).toAbsolutePath().normalize();
        assertEquals(h.toAbsolutePath().normalize(), actualProbe.getParent(), "probe did not use BASEDIR fallback");
        try (var probes = Files.list(h)) {
            assertFalse(probes.anyMatch(path -> path.getFileName().toString().startsWith("camel-java-probe-")
                    && path.getFileName().toString().endsWith(".tmp")), "probe artifact remained in BASEDIR");
        }
    }

    @Test
    void skipsValidLookingBannerWhenProbeExitsNonzero(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path rejected = writeBatch(base.resolve("rejected"), "java",
                "if \"%~1\"==\"-version\" (",
                "  echo " + JAVA21 + " 1>&2",
                "  exit /b 7",
                ")",
                "echo RAN=REJECTED");
        Path fallback = FakeJava.writeFakeJava(base.resolve("fallback"), "java", JAVA21, 0, "FALLBACK");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", rejected.toString());
        env.put("CAMEL_FALLBACK_JAVA", fallback.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("RAN=FALLBACK"), r.stdout());
        assertFalse(r.stdout().contains("RAN=REJECTED"), r.stdout());
    }

    @Test
    void acceptsValidBannerAfterPreBannerLineContainingVersion(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path java = writeBatch(base.resolve("banner"), "java",
                "if \"%~1\"==\"-version\" (",
                "  echo wrapper version metadata 1>&2",
                "  echo " + JAVA21 + " 1>&2",
                "  exit /b 0",
                ")",
                "echo RAN=VALID-BANNER",
                "exit /b 0");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", java.toString());

        FakeJava.Result r = FakeJava.run(h.resolve("camel.bat"), env, "version");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("RAN=VALID-BANNER"), r.stdout());
        assertFalse(r.stdout().contains("wrapper version metadata"), "probe output leaked: " + r.stdout());
        assertFalse(r.stderr().contains("wrapper version metadata"), "probe output leaked: " + r.stderr());
    }

    @Test
    void probeCannotConsumeChildStdin(@TempDir Path base) throws Exception {
        Path h = home(base);
        Path java = writeBatch(base.resolve("stdin"), "java",
                "if \"%~1\"==\"-version\" (",
                "  set /p \"ignored=\"",
                "  echo " + JAVA21 + " 1>&2",
                "  exit /b 0",
                ")",
                "echo RAN=PROBE-STDIN",
                "more",
                "exit /b 0");
        Map<String, String> env = isolatedEnvironment();
        env.put("JAVACMD", java.toString());

        FakeJava.Result r = FakeJava.runWithInput(h.resolve("camel.bat"), env, "route input\r\n", "version");

        assertEquals(0, r.exitCode(), r.stderr());
        assertTrue(r.stdout().contains("RAN=PROBE-STDIN"), r.stdout());
        assertTrue(r.stdout().contains("route input"), "version probe consumed child stdin: " + r.stdout());
    }

    private Path writeBatch(Path dir, String name, String... lines) throws Exception {
        Files.createDirectories(dir);
        Path script = dir.resolve(name + ".bat");
        Files.writeString(script, "@echo off\r\n" + String.join("\r\n", lines) + "\r\n", StandardCharsets.UTF_8);
        return script;
    }

    private List<String> expectedDiscoveryLines() {
        return List.of(
                "call :tryJava \"%JAVACMD%\"",
                "if defined CAMEL_JAVACMD goto haveJava",
                "if defined JAVA_HOME call :tryJava \"%JAVA_HOME%\\bin\\java.exe\"",
                "if defined CAMEL_JAVACMD goto haveJava",
                "for %%p in (java.exe) do call :tryJava \"%%~$PATH:p\"",
                "if defined CAMEL_JAVACMD goto haveJava",
                "call :tryJava \"%CAMEL_FALLBACK_JAVA%\"",
                "if defined CAMEL_JAVACMD goto haveJava",
                "goto noJava");
    }

    private List<String> executableDiscoveryLines(String source) {
        List<String> lines = source.lines()
                .map(String::trim)
                .map(line -> line.replaceAll("\\s+", " "))
                .toList();
        assertEquals(1, lines.stream().filter("set \"CAMEL_JAVACMD=\""::equals).count(),
                "active discovery start must be unique");
        assertEquals(1, lines.stream().filter(":haveJava"::equals).count(),
                "active discovery end must be unique");
        int start = lines.indexOf("set \"CAMEL_JAVACMD=\"");
        int end = lines.indexOf(":haveJava");
        assertTrue(start >= 0, "active discovery start was not found");
        assertTrue(end > start, "active discovery end was not found after its start");
        return lines.subList(start + 1, end).stream()
                .filter(line -> !line.isBlank())
                .filter(line -> !isBatchComment(line))
                .toList();
    }

    private boolean isBatchComment(String line) {
        String command = line.startsWith("@") ? line.substring(1).stripLeading() : line;
        return command.equalsIgnoreCase("REM")
                || command.regionMatches(true, 0, "REM ", 0, 4)
                || command.startsWith("::");
    }

    private Path instrumentBatchLaunchReturn(Path launcherHome, Path sentinel) throws Exception {
        Path launcher = launcherHome.resolve("camel.bat");
        String source = Files.readString(launcher, StandardCharsets.UTF_8);
        String newline = source.contains("\r\n") ? "\r\n" : "\n";
        String launchBlock = "call \"%JAVACMD%\" %JAVA_OPTS% %JIT_OPTS% %CDS_OPTS% -jar \"%LAUNCHER_JAR%\" %*" + newline
                             + "set ERROR_CODE=%ERRORLEVEL%" + newline
                             + "goto javaExecuted";
        String instrumentedBlock = "call \"%JAVACMD%\" %JAVA_OPTS% %JIT_OPTS% %CDS_OPTS% -jar \"%LAUNCHER_JAR%\" %*" + newline
                                   + "set ERROR_CODE=%ERRORLEVEL%" + newline
                                   + "echo LAUNCHER-RESUMED>\"" + sentinel + "\"" + newline
                                   + "goto javaExecuted";
        String instrumented = source.replace(launchBlock, instrumentedBlock);
        assertFalse(instrumented.equals(source), "could not instrument copied batch-launch block");
        Files.writeString(launcher, instrumented, StandardCharsets.UTF_8);
        return launcherHome;
    }

    private void writeRealJavaMarkerJar(Path launcherHome) throws Exception {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, CamelBatRealJavaMarker.class.getName());
        String entryName = CamelBatRealJavaMarker.class.getName().replace('.', '/') + ".class";
        Path jar = FakeJava.lib(launcherHome).resolve("camel-launcher-9.9.9.jar");
        try (InputStream classBytes = CamelBatRealJavaMarker.class.getResourceAsStream("/" + entryName);
             JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
            assertTrue(classBytes != null, "could not load marker class bytes");
            out.putNextEntry(new JarEntry(entryName));
            classBytes.transferTo(out);
            out.closeEntry();
        }
    }

}

final class CamelBatRealJavaMarker {

    private CamelBatRealJavaMarker() {
    }

    public static void main(String[] args) {
        System.out.println("RAN=NATIVE-JAVA");
        System.out.println("ARGS=" + Arrays.toString(args));
    }
}
