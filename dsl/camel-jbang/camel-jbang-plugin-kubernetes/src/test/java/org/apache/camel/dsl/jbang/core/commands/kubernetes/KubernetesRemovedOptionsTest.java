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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.apache.camel.dsl.jbang.run.export.ExportContext;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * CAMEL-28923: the options of camel kubernetes run and export that came from Camel K, and that the plugin did not
 * apply, are removed: --connect, the s2i image builder and the trait options that no trait applies. Given anyway, they
 * fail instead of being ignored. None of these tests builds or deploys: the options fail before the export.
 */
class KubernetesRemovedOptionsTest {

    @TempDir
    Path workDir;

    private final StringPrinter printer = new StringPrinter();

    @Test
    void connectIsAnUnknownOptionOfRun() {
        CliException e = Assertions.assertThrows(CliException.class,
                () -> CommandLineTestHelper.parse(new KubernetesRun(), "--connect=serving.knative.dev/v1:Service:my-service",
                        "route.yaml"));
        Assertions.assertEquals(CliExitCode.USAGE, e.getExitCode());
        Assertions.assertTrue(e.getMessage().contains("connect"), e.getMessage());
    }

    @Test
    void connectIsAnUnknownOptionOfExport() {
        CliException e = Assertions.assertThrows(CliException.class,
                () -> CommandLineTestHelper.parse(new KubernetesExport(),
                        "--connect=serving.knative.dev/v1:Service:my-service", "route.yaml"));
        Assertions.assertEquals(CliExitCode.USAGE, e.getExitCode());
        Assertions.assertTrue(e.getMessage().contains("connect"), e.getMessage());
    }

    @Test
    void s2iIsNotAnImageBuilderOfRun() {
        KubernetesRun command = run("--image-builder=s2i");

        CliException e = Assertions.assertThrows(CliException.class, command::doCall);
        Assertions.assertEquals(CliExitCode.USAGE, e.getExitCode());
        Assertions.assertEquals(
                "Unsupported image builder: s2i (supported: docker, jib). On OpenShift the image is always built with docker.",
                e.getMessage());
    }

    @Test
    void s2iIsNotAnImageBuilderOfExport() throws Exception {
        KubernetesExport command = export("--image-builder=s2i");

        Assertions.assertEquals(CliExitCode.USAGE, command.export());
        Assertions.assertTrue(printer.getOutput().contains("Unsupported image builder: s2i (supported: docker, jib)"),
                printer.getOutput());
    }

    @Test
    void s2iIsNotAnImageBuilderOfTheExporter() throws Exception {
        KubernetesExportRequest request = new KubernetesExportRequest();
        request.files.add("route.yaml");
        request.exportDir = workDir.toString();
        request.imageBuilder = "s2i";

        Assertions.assertEquals(CliExitCode.USAGE,
                new KubernetesExporter(new ExportContext().withPrinter(printer)).export(request));
        Assertions.assertTrue(printer.getOutput().contains("Unsupported image builder: s2i"), printer.getOutput());
    }

    @Test
    void theImageBuildersAreDockerAndJib() {
        Assertions.assertNull(KubernetesExporter.imageBuilderError("docker"));
        Assertions.assertNull(KubernetesExporter.imageBuilderError("jib"));
        // run has no default: the cluster type chooses it
        Assertions.assertNull(KubernetesExporter.imageBuilderError(null));
        Assertions.assertNotNull(KubernetesExporter.imageBuilderError("s2i"));
        Assertions.assertNotNull(KubernetesExporter.imageBuilderError("buildpacks"));
    }

    @Test
    void aRemovedTraitOptionFailsInRun() {
        KubernetesRun command = run("--trait", "container.run-as-user=1000");

        CliException e = Assertions.assertThrows(CliException.class, command::doCall);
        Assertions.assertEquals(CliExitCode.USAGE, e.getExitCode());
        Assertions.assertEquals("Unknown option run-as-user of the container trait in --trait container.run-as-user=1000"
                                + " (camel kubernetes traits container lists its options)",
                e.getMessage());
    }

    @Test
    void aRemovedTraitOptionFailsInExport() throws Exception {
        KubernetesExport command = export("--trait", "route.tls-key-secret=my-secret");

        Assertions.assertEquals(CliExitCode.USAGE, command.export());
        Assertions.assertTrue(
                printer.getOutput()
                        .contains("Unknown option tls-key-secret of the route trait in --trait route.tls-key-secret"),
                printer.getOutput());
    }

    @Test
    void aRemovedTraitOptionFailsAsAnnotation() {
        KubernetesRun command = run("--annotation", "trait.camel.apache.org/mount.hot-reload=true");

        CliException e = Assertions.assertThrows(CliException.class, command::doCall);
        Assertions.assertEquals(CliExitCode.USAGE, e.getExitCode());
        Assertions.assertTrue(e.getMessage().startsWith(
                "Unknown option hot-reload of the mount trait in --annotation trait.camel.apache.org/mount.hot-reload=true"),
                e.getMessage());
    }

    @Test
    void theServiceBindingTraitIsUnknown() {
        KubernetesRun command = run("--trait", "service-binding.services=serving.knative.dev/v1:Service:my-service");

        CliException e = Assertions.assertThrows(CliException.class, command::doCall);
        Assertions.assertEquals(CliExitCode.USAGE, e.getExitCode());
        Assertions.assertTrue(e.getMessage().startsWith("Unknown trait service-binding in --trait service-binding.services="),
                e.getMessage());
    }

    private KubernetesRun run(String... args) {
        KubernetesRun command = new KubernetesRun(List.of("route.yaml"));
        command.setCamelMain(new CamelJBangMain().withPrinter(printer));
        List<String> line = new ArrayList<>(Arrays.asList(args));
        line.add("route.yaml");
        return CommandLineTestHelper.parse(command, line.toArray(new String[0]));
    }

    private KubernetesExport export(String... args) {
        KubernetesExport command = new CamelJBangMain().withPrinter(printer).command(new KubernetesExport());
        List<String> line = new ArrayList<>(Arrays.asList(args));
        line.add("--dir=" + workDir);
        line.add("route.yaml");
        return CommandLineTestHelper.parse(command, line.toArray(new String[0]));
    }
}
