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
package org.apache.camel.component.git.consumer;

import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.git.GitTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The gitConfigFile option with a classpath: resource inside a JAR, and with a classpath: resource that does not exist.
 */
public class GitConsumerConfigFileTest extends GitTestSupport {

    @TempDir
    Path tempDir;

    @Test
    public void classpathConfigFileInsideJar() throws Exception {
        Path jar = tempDir.resolve("gitconfig.jar");
        try (OutputStream os = Files.newOutputStream(jar); JarOutputStream jos = new JarOutputStream(os)) {
            jos.putNextEntry(new JarEntry("camel-git-test/jar.gitconfig"));
            jos.write("[init]\n\tdefaultBranch = fromJar\n".getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
        }

        ClassLoader old = context.getApplicationContextClassLoader();
        try (URLClassLoader cl = new URLClassLoader(new URL[] { jar.toUri().toURL() }, getClass().getClassLoader())) {
            context.setApplicationContextClassLoader(cl);
            addRoute("git://" + getGitDir().getPath() + "?type=branch&gitConfigFile=classpath:camel-git-test/jar.gitconfig",
                    "configInJar");

            GitBranchConsumer consumer = (GitBranchConsumer) context.getRoute("configInJar").getConsumer();
            assertEquals("fromJar", consumer.getRepository().getConfig().getString("init", null, "defaultBranch"));
        } finally {
            context.getRouteController().stopRoute("configInJar");
            context.setApplicationContextClassLoader(old);
        }
    }

    @Test
    public void classpathConfigFileNotFound() {
        Exception e = assertThrows(Exception.class,
                () -> addRoute("git://" + getGitDir().getPath()
                               + "?type=branch&gitConfigFile=classpath:camel-git-test/missing.gitconfig",
                        "configMissing"));

        Throwable cause = e;
        while (cause != null && !(cause instanceof IllegalArgumentException)) {
            cause = cause.getCause();
        }
        assertTrue(cause instanceof IllegalArgumentException, "Expected an IllegalArgumentException in " + e);
        assertEquals("The git config file classpath:camel-git-test/missing.gitconfig is not found", cause.getMessage());
    }

    private void addRoute(String uri, String routeId) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(uri).routeId(routeId).to("mock:result");
            }
        });
    }

    @Override
    protected RoutesBuilder createRouteBuilder() throws Exception {
        // force create git repo before routes
        getTestRepository();
        return super.createRouteBuilder();
    }

}
