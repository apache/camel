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

import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;

import javax.tools.ToolProvider;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.Resource;
import org.apache.camel.support.PluginHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * CAMEL-27476: the launcher bundles a camel-kamelets jar; the one downloaded for --kamelets-version must win.
 */
class DependencyDownloaderClassLoaderTest {

    @TempDir
    Path dir;

    @Test
    void kameletFromDownloadedJarWins() throws Exception {
        try (URLClassLoader launcher = launcher();
             DependencyDownloaderClassLoader cl = new DependencyDownloaderClassLoader(launcher)) {
            cl.addFile(jar("camel-kamelets-4.24.0.jar", Map.of(
                    "kamelets/postgresql-sink.kamelet.yaml", "4.24",
                    "other.properties", "4.24")).toFile());

            assertEquals("4.24", read(cl.getResource("kamelets/postgresql-sink.kamelet.yaml")));
            // a Kamelet only the launcher has is still found
            assertEquals("4.22", read(cl.getResource("kamelets/old-sink.kamelet.yaml")));
            // any other resource is parent first, as before
            assertEquals("4.22", read(cl.getResource("other.properties")));
        }
    }

    @Test
    void kameletResourceOfCamelContext() throws Exception {
        try (URLClassLoader launcher = launcher();
             DependencyDownloaderClassLoader cl = new DependencyDownloaderClassLoader(launcher);
             CamelContext context = new DefaultCamelContext()) {
            cl.addFile(jar("camel-kamelets-4.24.0.jar", Map.of(
                    "kamelets/postgresql-sink.kamelet.yaml", "4.24")).toFile());
            context.setApplicationContextClassLoader(cl);

            Resource resource = PluginHelper.getResourceLoader(context)
                    .resolveResource("classpath:kamelets/postgresql-sink.kamelet.yaml");
            try (InputStream is = resource.getInputStream()) {
                assertEquals("4.24", new String(is.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }

    @Test
    void launcherKameletWhenNothingDownloaded() throws Exception {
        try (URLClassLoader launcher = launcher();
             DependencyDownloaderClassLoader cl = new DependencyDownloaderClassLoader(launcher)) {
            assertEquals("4.22", read(cl.getResource("kamelets/postgresql-sink.kamelet.yaml")));
        }
    }

    @Test
    void springClassFromDownloadedJarWins() throws Exception {
        Path bundled = springCore("spring-core-7.1.0.jar", "7.1.0");
        try (URLClassLoader launcher = new URLClassLoader(new URL[] { bundled.toUri().toURL() }, null);
             DependencyDownloaderClassLoader cl = new DependencyDownloaderClassLoader(launcher)) {
            cl.addFile(springCore("spring-core-7.1.1.jar", "7.1.1").toFile());
            cl.addFile(library().toFile());

            Class<?> encoder = cl.loadClass("org.springframework.core.Encoder");
            assertSame(cl, encoder.getClassLoader());
            assertSame(encoder, cl.loadClass("org.springframework.core.Encoder"));
            // links to the library, which only the downloaded jars have
            assertEquals("org.example.Publisher", encoder.getMethod("publisher").getReturnType().getName());
            assertEquals("7.1.1", read(cl.getResource("org/springframework/core/version.txt")));
            assertEquals(List.of("spring-core-7.1.1.jar", "library.jar"), cl.getDownloaded());
        }
    }

    @Test
    void springJarOfLauncherSeesDownloadedJars() throws Exception {
        // the launcher has spring-core in the version asked for, so it is not downloaded
        Path bundled = springCore("spring-core-7.1.0.jar", "7.1.0");
        try (URLClassLoader launcher = new URLClassLoader(new URL[] { bundled.toUri().toURL() }, null);
             DependencyDownloaderClassLoader cl = new DependencyDownloaderClassLoader(launcher)) {
            cl.addFile(jar("spring-web-7.1.0.jar", Map.of("org/springframework/web/web.txt", "7.1.0")).toFile());
            cl.addFile(library().toFile());

            Class<?> encoder = cl.loadClass("org.springframework.core.Encoder");
            assertSame(cl, encoder.getClassLoader());
            assertEquals("org.example.Publisher", encoder.getMethod("publisher").getReturnType().getName());
            // not a downloaded jar
            assertEquals(List.of("spring-web-7.1.0.jar", "library.jar"), cl.getDownloaded());
            assertThrows(ClassNotFoundException.class, () -> cl.loadClass("org.springframework.core.Unknown"));
        }
    }

    @Test
    void springClassOfLauncherWhenNoSpringDownloaded() throws Exception {
        Path bundled = springCore("spring-core-7.1.0.jar", "7.1.0");
        try (URLClassLoader launcher = new URLClassLoader(new URL[] { bundled.toUri().toURL() }, null);
             DependencyDownloaderClassLoader cl = new DependencyDownloaderClassLoader(launcher)) {
            cl.addFile(library().toFile());

            assertSame(launcher, cl.loadClass("org.springframework.core.Encoder").getClassLoader());
            assertEquals("7.1.0", read(cl.getResource("org/springframework/core/version.txt")));
        }
    }

    @Test
    void micrometerServiceOfLauncherSeesDownloadedJars() throws Exception {
        // the launcher has the provider of a service, and the interface of the service is only downloaded
        Path bundled = classesJar("micrometer-observation-1.18.1.jar", "io/micrometer/observation/", Map.of(
                "META-INF/services/io.micrometer.context.Accessor", "io.micrometer.observation.ObservationAccessor"));
        try (URLClassLoader launcher = new URLClassLoader(new URL[] { bundled.toUri().toURL() }, null);
             DependencyDownloaderClassLoader cl = new DependencyDownloaderClassLoader(launcher)) {
            Path folder = Files.createDirectories(dir.resolve("io/micrometer/context-propagation/1.2.0"));
            cl.addFile(Files.move(classesJar("context-propagation-1.2.0.jar", "io/micrometer/context/", Map.of()),
                    folder.resolve("context-propagation-1.2.0.jar")).toFile());

            List<?> providers = ServiceLoader.load(cl.loadClass("io.micrometer.context.Accessor"), cl).stream()
                    .map(ServiceLoader.Provider::type).toList();
            assertEquals(List.of(cl.loadClass("io.micrometer.observation.ObservationAccessor")), providers);
        }
    }

    /** A jar with a Spring class that uses a class of the library, and a file with the version. */
    private Path springCore(String name, String version) throws Exception {
        return classesJar(name, "org/springframework/core/", Map.of("org/springframework/core/version.txt", version));
    }

    private Path library() throws Exception {
        return classesJar("library.jar", "org/example/", Map.of());
    }

    private Path classesJar(String name, String folder, Map<String, String> files) throws Exception {
        Path src = Files.createDirectories(dir.resolve("src"));
        Path classes = Files.createDirectories(dir.resolve("classes"));
        Path encoder = Files.writeString(src.resolve("Encoder.java"),
                "package org.springframework.core; public interface Encoder { org.example.Publisher publisher(); }");
        Path publisher = Files.writeString(src.resolve("Publisher.java"),
                "package org.example; public interface Publisher { }");
        Path accessor = Files.writeString(src.resolve("Accessor.java"),
                "package io.micrometer.context; public interface Accessor { }");
        Path provider = Files.writeString(src.resolve("ObservationAccessor.java"),
                "package io.micrometer.observation;"
                                                                                   + " public class ObservationAccessor implements io.micrometer.context.Accessor { }");
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", classes.toString(),
                encoder.toString(), publisher.toString(), accessor.toString(), provider.toString()));

        Path jar = dir.resolve(name);
        try (OutputStream os = Files.newOutputStream(jar);
             JarOutputStream jos = new JarOutputStream(os);
             Stream<Path> found = Files.list(classes.resolve(folder))) {
            for (Path file : found.toList()) {
                jos.putNextEntry(new JarEntry(folder + file.getFileName()));
                jos.write(Files.readAllBytes(file));
                jos.closeEntry();
            }
            for (Map.Entry<String, String> e : files.entrySet()) {
                jos.putNextEntry(new JarEntry(e.getKey()));
                jos.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                jos.closeEntry();
            }
        }
        return jar;
    }

    private URLClassLoader launcher() throws Exception {
        Path jar = jar("camel-kamelets-4.22.0.jar", Map.of(
                "kamelets/postgresql-sink.kamelet.yaml", "4.22",
                "kamelets/old-sink.kamelet.yaml", "4.22",
                "other.properties", "4.22"));
        // no parent: only the launcher jar, so the test classpath does not interfere
        return new URLClassLoader(new URL[] { jar.toUri().toURL() }, null);
    }

    private Path jar(String name, Map<String, String> entries) throws Exception {
        Path jar = dir.resolve(name);
        try (OutputStream os = Files.newOutputStream(jar);
             JarOutputStream jos = new JarOutputStream(os)) {
            for (Map.Entry<String, String> e : entries.entrySet()) {
                jos.putNextEntry(new JarEntry(e.getKey()));
                jos.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                jos.closeEntry();
            }
        }
        return jar;
    }

    private static String read(URL url) throws Exception {
        try (InputStream is = url.openStream()) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
