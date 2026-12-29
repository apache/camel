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
package org.apache.camel.dsl.jbang.core.commands.kubernetes;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import io.fabric8.kubernetes.api.model.apps.Deployment;
import org.apache.camel.dsl.jbang.run.common.RuntimeType;
import org.apache.camel.dsl.jbang.run.export.ExportContext;
import org.apache.maven.model.Model;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

/**
 * The Kubernetes export with the Java API, without the command.
 */
@DisabledIfSystemProperty(named = "ci.env.name", matches = ".*",
                          disabledReason = "Requires too much network resources")
class KubernetesExporterTest extends KubernetesExportBaseTestSupport {

    private KubernetesExportRequest request() {
        KubernetesExportRequest request = new KubernetesExportRequest();
        request.files.add("classpath:route.yaml");
        request.runtime = RuntimeType.main;
        request.exportDir = workingDir.toString();
        return request;
    }

    private KubernetesExporter exporter() {
        return new KubernetesExporter(new ExportContext().withPrinter(printer));
    }

    @Test
    void shouldExportWithJavaApi() throws Exception {
        KubernetesExportRequest request = request();
        request.gav = "examples:route:1.0.0";
        request.clusterType = "minikube";

        Assertions.assertEquals(0, exporter().export(request), printer.getOutput());

        Model model = readMavenModel();
        Assertions.assertEquals("examples", model.getGroupId());
        Assertions.assertEquals("route", model.getArtifactId());
        Assertions.assertEquals("1.0.0", model.getVersion());

        Properties props = model.getProperties();
        Assertions.assertEquals("localhost:5000", props.get("jkube.container-image.registry"));
        Assertions.assertEquals("jib", props.get("jkube.build.strategy"));
        Assertions.assertEquals("kubernetes-maven-plugin", props.get("jkube.maven.plugin"));

        Deployment deployment = getDeployment(RuntimeType.main);
        Assertions.assertEquals("route", deployment.getMetadata().getName());
        Assertions.assertTrue(printer.getOutput().contains("Project export successful!"), printer.getOutput());
    }

    @Test
    void shouldExportTheFilesOfTheDirectoryWithoutFiles(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("application.properties"), "my.key=1\n");
        Files.writeString(dir.resolve("hello.camel.yaml"), """
                - route:
                    from:
                      uri: timer:hello
                      steps:
                        - log:
                            message: Hello
                """);
        KubernetesExportRequest request = request();
        request.files.clear();
        request.baseDir = dir;
        request.gav = "examples:route:1.0.0";

        Assertions.assertEquals(0, exporter().export(request), printer.getOutput());

        Path resources = Path.of(request.exportDir).resolve("src/main/resources");
        Assertions.assertTrue(Files.exists(resources.resolve("camel/hello.camel.yaml")));
        Assertions.assertTrue(Files.readString(resources.resolve("application.properties")).contains("my.key=1"));
    }

    @Test
    void shouldNameProjectFromImage() throws Exception {
        KubernetesExportRequest request = request();
        request.image = "quay.io/acme/my-app:2.0";

        Assertions.assertEquals(0, exporter().export(request), printer.getOutput());

        Model model = readMavenModel();
        Assertions.assertEquals("org.example.project", model.getGroupId());
        Assertions.assertEquals("my-app", model.getArtifactId());
        Assertions.assertEquals("2.0", model.getVersion());
        Assertions.assertEquals("quay.io", model.getProperties().get("jkube.container-image.registry"));
    }

    @Test
    void shouldKeepTheListsOfTheCaller() throws Exception {
        List<String> buildProperties = new ArrayList<>(List.of("foo=bar"));
        List<String> dependencies = new ArrayList<>();
        List<String> files = new ArrayList<>(List.of("classpath:route.yaml"));
        KubernetesExportRequest request = request();
        request.gav = "examples:route:1.0.0";
        request.buildProperties = buildProperties;
        request.dependencies = dependencies;
        request.files = files;

        Assertions.assertEquals(0, exporter().export(request), printer.getOutput());

        // the export adds the jkube build properties and the dependencies of camel-main to copies
        Assertions.assertEquals(List.of("foo=bar"), buildProperties);
        Assertions.assertTrue(dependencies.isEmpty());
        Assertions.assertEquals(List.of("classpath:route.yaml"), files);
        Assertions.assertNotSame(files, request.files);
        Assertions.assertTrue(request.buildProperties.contains("foo=bar"));
        Assertions.assertTrue(request.dependencies.contains("org.apache.camel:camel-health"));
        Assertions.assertEquals("bar", readMavenModel().getProperties().get("foo"));
    }

    @Test
    void shouldNotPrepareWarWithCamelMain() throws Exception {
        KubernetesExportRequest request = request();
        request.packaging = "war";

        KubernetesExporter.Prepared prepared = exporter().prepare(request);

        Assertions.assertEquals(1, prepared.getExitCode());
        Assertions.assertTrue(printer.getOutput().contains("war"), printer.getOutput());
        Assertions.assertThrows(IllegalStateException.class, prepared::export);
    }
}
