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
package org.apache.camel.component.hashicorp.vault;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.springframework.vault.authentication.ClientAuthentication;
import org.springframework.vault.authentication.TokenAuthentication;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The client without the Google Cloud IAM Credentials library, an optional dependency of the gcp-iam login, such as in
 * a native image built without it: only the gcp-iam login may refer to the library.
 */
class HashicorpVaultWithoutGoogleTest {

    private static final String PACKAGE = HashicorpVaultClient.class.getPackageName();
    private static final String GCP_IAM_LOGIN = HashicorpVaultGcpIam.class.getName();

    /**
     * A native image resolves what the classes refer to at build time, even in the cases of a switch that are never
     * taken: so no class of the component but the gcp-iam login may refer to it or to the Google library.
     */
    @Test
    void onlyTheGcpIamLoginRefersToTheGoogleLibrary() throws Exception {
        Path classes = Path.of(HashicorpVaultClient.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<Path> files;
        try (Stream<Path> walk = Files.walk(classes)) {
            files = walk.filter(file -> file.toString().endsWith(".class")).toList();
        }
        assertTrue(files.contains(classes.resolve(HashicorpVaultClient.class.getName().replace('.', '/') + ".class")));
        String login = GCP_IAM_LOGIN.replace('.', '/');
        for (Path file : files) {
            String name = classes.relativize(file).toString().replace('\\', '/');
            if (name.startsWith(login)) {
                continue;
            }
            // the names in the constant pool of a class file, in their internal form
            String content = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
            assertTrue(!content.contains("com/google/") && !content.contains(login),
                    name + " refers to the gcp-iam login or the Google library");
        }
    }

    @Test
    void logsInWithoutTheGoogleLibrary() throws Exception {
        ClassLoader loader = new WithoutGoogle(HashicorpVaultWithoutGoogleTest.class.getClassLoader());
        assertThrows(ClassNotFoundException.class, () -> loader.loadClass("com.google.auth.oauth2.GoogleCredentials"));

        Constructor<?> constructor = loader.loadClass(Logins.class.getName()).getDeclaredConstructor();
        constructor.setAccessible(true);
        assertEquals("ok", ((Callable<?>) constructor.newInstance()).call());
    }

    /**
     * Runs in the class loader without the Google library
     */
    static class Logins implements Callable<String> {

        @Override
        public String call() {
            assertEquals(WithoutGoogle.class.getName(), getClass().getClassLoader().getClass().getName());

            HashicorpVaultClientSettings settings = new HashicorpVaultClientSettings();
            settings.setHost("localhost");
            settings.setPort("8200");
            settings.setScheme("http");
            settings.setToken("my-token");
            ClientAuthentication token = HashicorpVaultClient.createAuthentication(settings, null, resource -> {
            });
            assertInstanceOf(TokenAuthentication.class, token);
            // the login happens at the first request
            HashicorpVaultClient.create(settings).close();

            settings.setAuthentication("gcp-iam");
            settings.setRole("camel");
            String missing = "The gcp-iam login needs the Google Cloud IAM Credentials library: add the"
                             + " com.google.cloud:google-cloud-iamcredentials dependency";
            assertEquals(missing, assertThrows(IllegalArgumentException.class,
                    () -> HashicorpVaultClient.createAuthentication(settings, null, resource -> {
                    })).getMessage());
            return "ok";
        }
    }

    /**
     * Loads the classes of the component itself, and hides the Google library from them
     */
    static final class WithoutGoogle extends ClassLoader {

        WithoutGoogle(ClassLoader parent) {
            super(parent);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("com.google.")) {
                throw new ClassNotFoundException(name);
            }
            if (!name.startsWith(PACKAGE + ".")) {
                return super.loadClass(name, resolve);
            }
            synchronized (getClassLoadingLock(name)) {
                Class<?> type = findLoadedClass(name);
                if (type == null) {
                    type = define(name);
                }
                if (resolve) {
                    resolveClass(type);
                }
                return type;
            }
        }

        private Class<?> define(String name) throws ClassNotFoundException {
            URL url = getParent().getResource(name.replace('.', '/') + ".class");
            if (url == null) {
                throw new ClassNotFoundException(name);
            }
            try (InputStream in = url.openStream()) {
                byte[] bytes = in.readAllBytes();
                return defineClass(name, bytes, 0, bytes.length);
            } catch (IOException e) {
                throw new ClassNotFoundException(name, e);
            }
        }

        @Override
        public URL getResource(String name) {
            return name.startsWith("com/google/") ? null : super.getResource(name);
        }
    }
}
