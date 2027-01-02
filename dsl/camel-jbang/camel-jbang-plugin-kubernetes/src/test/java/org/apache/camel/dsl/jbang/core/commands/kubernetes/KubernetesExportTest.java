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

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Stream;

import io.fabric8.kubernetes.api.model.Container;
import io.fabric8.kubernetes.api.model.ContainerPort;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.api.model.ServicePort;
import io.fabric8.kubernetes.api.model.Volume;
import io.fabric8.kubernetes.api.model.VolumeMount;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.fabric8.kubernetes.api.model.batch.v1.CronJob;
import io.fabric8.kubernetes.api.model.batch.v1.JobSpec;
import io.fabric8.kubernetes.api.model.networking.v1.Ingress;
import io.fabric8.openshift.api.model.Route;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.dsl.jbang.core.commands.kubernetes.traits.BaseTrait;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.run.common.RuntimeType;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.apache.camel.util.IOHelper;
import org.apache.maven.artifact.versioning.ComparableVersion;
import org.apache.maven.model.Model;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisabledIfSystemProperty(named = "ci.env.name", matches = ".*",
                          disabledReason = "Requires too much network resources")
class KubernetesExportTest extends KubernetesExportBaseTestSupport {

    private static Stream<Arguments> runtimeProvider() {
        return Stream.of(
                Arguments.of(RuntimeType.main),
                Arguments.of(RuntimeType.springBoot),
                Arguments.of(RuntimeType.quarkus));
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldGenerateProject(RuntimeType rt) throws Exception {
        // the backslash is to simulate the windows file separator, related to CAMEL-22776
        // as the Export command uses Paths.get to read the file it also sets the backslash
        KubernetesExport command = createCommand(new String[] { "classpath:myapp\\route.yaml" },
                "--gav=examples:route:1.0.0", "--runtime=" + rt.runtime());
        int exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Model model = readMavenModel();
        Assertions.assertEquals("examples", model.getGroupId());
        Assertions.assertEquals("route", model.getArtifactId());
        Assertions.assertEquals("1.0.0", model.getVersion());

        Properties props = model.getProperties();
        Assertions.assertEquals("route:1.0.0", props.get("jkube.image.name"));
        Assertions.assertEquals("route:1.0.0", props.get("jkube.container-image.name"));
        Assertions.assertEquals("mirror.gcr.io/library/eclipse-temurin:21", props.get("jkube.container-image.from"));
        Assertions.assertEquals("jib", props.get("jkube.build.strategy"));
        Assertions.assertNull(props.get("jkube.docker.push.registry"));
        Assertions.assertNull(props.get("jkube.container-image.registry"));
        Assertions.assertNull(props.get("jkube.container-image.platforms"));

        Properties applicationProperties = getApplicationProperties(workingDir);
        String scriptContent = readResource(workingDir, "src/main/scripts/run-java.sh");
        Assertions.assertNotNull(scriptContent);
        Assertions.assertTrue(scriptContent.length() > 0);

        if (RuntimeType.quarkus == RuntimeType.fromValue(rt.runtime())) {
            Assertions.assertEquals("9876", applicationProperties.get("quarkus.management.port"));
            Assertions.assertEquals("9876", props.get("jkube.enricher.jkube-healthcheck-quarkus.port"));
            Assertions.assertEquals("/observe/health", props.get("quarkus.smallrye-health.root-path"));
        } else if (RuntimeType.springBoot == RuntimeType.fromValue(rt.runtime())) {
            Assertions.assertEquals("9876", applicationProperties.get("management.server.port"));
            Assertions.assertEquals("/observe", applicationProperties.get("management.endpoints.web.base-path"));
            Assertions.assertEquals("true", applicationProperties.get("management.endpoint.health.probes.enabled"));
            // the probes include the state of Camel
            Assertions.assertEquals("livenessState,camelLivenessState",
                    applicationProperties.get("management.endpoint.health.group.liveness.include"));
            Assertions.assertEquals("readinessState,camelReadinessState",
                    applicationProperties.get("management.endpoint.health.group.readiness.include"));
        } else if (RuntimeType.main == RuntimeType.fromValue(rt.runtime())) {
            Assertions.assertEquals("9876", applicationProperties.get("camel.management.port"));
        }
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldGenerateJava21Project(RuntimeType rt) throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" },
                "--gav=examples:route:1.0.0", "--runtime=" + rt.runtime(), "--java-version=21");
        int exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Model model = readMavenModel();
        Assertions.assertEquals("examples", model.getGroupId());
        Assertions.assertEquals("route", model.getArtifactId());
        Assertions.assertEquals("1.0.0", model.getVersion());

        Properties props = model.getProperties();
        Assertions.assertEquals("route:1.0.0", props.get("jkube.image.name"));
        Assertions.assertEquals("route:1.0.0", props.get("jkube.container-image.name"));
        Assertions.assertEquals("mirror.gcr.io/library/eclipse-temurin:21", props.get("jkube.container-image.from"));
        Assertions.assertEquals("jib", props.get("jkube.build.strategy"));
        Assertions.assertNull(props.get("jkube.docker.push.registry"));
        Assertions.assertNull(props.get("jkube.container-image.registry"));
        Assertions.assertNull(props.get("jkube.container-image.platforms"));

        if (RuntimeType.quarkus == RuntimeType.fromValue(rt.runtime())) {
            Assertions.assertEquals("/observe/health", props.get("quarkus.smallrye-health.root-path"));
        }
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldGenerateNamedProject(RuntimeType rt) throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" },
                "--name=projName", "--runtime=" + rt.runtime());
        int exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Model model = readMavenModel();
        Assertions.assertEquals("org.example.project", model.getGroupId());
        Assertions.assertEquals("proj-name", model.getArtifactId());
        Assertions.assertEquals("1.0-SNAPSHOT", model.getVersion());
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldGenerateProjectFromDir(RuntimeType rt) throws Exception {
        KubernetesExport command = createCommand(new String[] { "src/test/resources/myapp" },
                "--gav=examples:route:1.0.0", "--runtime=" + rt.runtime());
        int exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Model model = readMavenModel();
        Assertions.assertEquals("examples", model.getGroupId());
        Assertions.assertEquals("route", model.getArtifactId());
        Assertions.assertEquals("1.0.0", model.getVersion());

        Properties props = model.getProperties();
        Assertions.assertEquals("route:1.0.0", props.get("jkube.image.name"));
        Assertions.assertEquals("route:1.0.0", props.get("jkube.container-image.name"));
        Assertions.assertEquals("mirror.gcr.io/library/eclipse-temurin:21", props.get("jkube.container-image.from"));
        Assertions.assertEquals("jib", props.get("jkube.build.strategy"));
        Assertions.assertNull(props.get("jkube.docker.push.registry"));
        Assertions.assertNull(props.get("jkube.container-image.registry"));
        Assertions.assertNull(props.get("jkube.container-image.platforms"));

        Properties applicationProperties = getApplicationProperties(workingDir);
        Assertions.assertEquals("MySuperApp", applicationProperties.getProperty("camel.main.name"));
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldConfigureContainerImage(RuntimeType rt) throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" },
                "--image-registry=quay.io", "--image-group=camel-riders", "--base-image=my-base-image:latest",
                "--registry-mirror=mirror.gcr.io", "--image-builder=docker",
                "--image-platform=linux/amd64", "--image-platform=linux/arm64", "--runtime=" + rt.runtime());
        int exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Model model = readMavenModel();
        Assertions.assertEquals("org.example.project", model.getGroupId());
        Assertions.assertEquals("route", model.getArtifactId());
        Assertions.assertEquals("1.0-SNAPSHOT", model.getVersion());

        Properties props = model.getProperties();
        Assertions.assertEquals("quay.io/camel-riders/route:1.0-SNAPSHOT", props.get("jkube.image.name"));
        Assertions.assertEquals("quay.io/camel-riders/route:1.0-SNAPSHOT", props.get("jkube.container-image.name"));
        Assertions.assertEquals("mirror.gcr.io/my-base-image:latest", props.get("jkube.container-image.from"));
        Assertions.assertEquals("docker", props.get("jkube.build.strategy"));
        Assertions.assertEquals("quay.io", props.get("jkube.docker.push.registry"));
        Assertions.assertEquals("quay.io", props.get("jkube.container-image.registry"));
        Assertions.assertEquals("linux/amd64,linux/arm64", props.get("jkube.container-image.platforms"));
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldGenerateKubernetesManifest(RuntimeType rt) throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" },
                "--image-registry=quay.io", "--image-group=camel-test", "--observe=true", "--runtime=" + rt.runtime());
        int exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Deployment deployment = getDeployment(rt);
        var containers = deployment.getSpec().getTemplate().getSpec().getContainers();
        var labels = deployment.getMetadata().getLabels();
        var matchLabels = deployment.getSpec().getSelector().getMatchLabels();
        Assertions.assertEquals("route", deployment.getMetadata().getName());
        Assertions.assertEquals(1, containers.size());
        Assertions.assertEquals("route", labels.get(BaseTrait.KUBERNETES_LABEL_NAME));
        Assertions.assertEquals("route", labels.get("camel.apache.org/app"));
        Assertions.assertEquals("route", containers.get(0).getName());
        Assertions.assertEquals("route", matchLabels.get(BaseTrait.KUBERNETES_LABEL_NAME));
        Assertions.assertEquals("quay.io/camel-test/route:1.0-SNAPSHOT", containers.get(0).getImage());

        Model model = readMavenModel();
        Assertions.assertEquals("org.example.project", model.getGroupId());
        Assertions.assertEquals("route", model.getArtifactId());
        Assertions.assertEquals("1.0-SNAPSHOT", model.getVersion());

        Properties props = model.getProperties();
        Assertions.assertEquals("quay.io/camel-test/route:1.0-SNAPSHOT", props.get("jkube.image.name"));
        Assertions.assertEquals("quay.io/camel-test/route:1.0-SNAPSHOT", props.get("jkube.container-image.name"));

        Assertions.assertTrue(hasService(rt));
        Assertions.assertFalse(hasKnativeService(rt));
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void theOptionsOfTheWorkloadApplyToACronjob(RuntimeType rt) throws Exception {
        // --env, --config and --annotation were not in cronjob.yml (CAMEL-26934)
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" },
                "--image-group=camel-test", "--runtime=" + rt.runtime(), "--env=MY_VAR=hello",
                "--config=configmap:my-cm", "--annotation=team=ops");
        command.traits = new String[] { "cronjob.enabled=true", "cronjob.schedule=\"0 22 * * 1-5\"" };
        Assertions.assertEquals(0, command.doCall());

        CronJob cronjob = getResource(rt, CronJob.class)
                .orElseThrow(() -> new RuntimeCamelException("Cannot find cronjob for: %s".formatted(rt.runtime())));
        var pod = cronjob.getSpec().getJobTemplate().getSpec().getTemplate().getSpec();
        var container = pod.getContainers().get(0);
        Assertions.assertTrue(container.getEnv().stream()
                .anyMatch(e -> "MY_VAR".equals(e.getName()) && "hello".equals(e.getValue())), container.getEnv().toString());
        Assertions.assertTrue(pod.getVolumes().stream()
                .anyMatch(v -> v.getConfigMap() != null && "my-cm".equals(v.getConfigMap().getName())),
                pod.getVolumes().toString());
        Assertions.assertFalse(container.getVolumeMounts().isEmpty());
        Assertions.assertEquals("ops", cronjob.getMetadata().getAnnotations().get("team"));
    }

    @Test
    public void aBackoffLimitOfZeroIsKept() throws Exception {
        // CAMEL-26934: 0 (no retry) was left out, so Kubernetes retried a failed job 6 times
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" }, "--runtime=" + RuntimeType.main);
        command.traits = new String[] { "cronjob.enabled=true", "cronjob.schedule=\"0 22 * * 1-5\"", "cronjob.backoffLimit=0" };
        Assertions.assertEquals(0, command.doCall());

        CronJob cronjob = getResource(RuntimeType.main, CronJob.class).orElseThrow();
        Assertions.assertEquals(0, cronjob.getSpec().getJobTemplate().getSpec().getBackoffLimit());
    }

    @Test
    public void aCronjobWithoutScheduleIsAUsageError() {
        // CAMEL-26934: there was no workload at all, and the export exited with 0
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" }, "--runtime=" + RuntimeType.main);
        command.traits = new String[] { "cronjob.enabled=true" };

        CliException e = Assertions.assertThrows(CliException.class, command::doCall);
        Assertions.assertEquals(CliExitCode.USAGE, e.getExitCode());
        Assertions.assertTrue(e.getMessage().contains("cronjob.schedule"), e.getMessage());
    }

    @Test
    public void aProfileKeepsTheTraitsOfApplicationProperties(@TempDir Path project) throws Exception {
        // CAMEL-26934: with --profile the traits of application.properties were left out; the profile only overrides
        Files.copy(Path.of("src/test/resources/myapp/route.yaml"), project.resolve("route.yaml"));
        Files.writeString(project.resolve("application.properties"),
                "camel.jbang.trait.container.image-pull-policy=Always\ncamel.jbang.trait.container.port=8081\n");
        Files.writeString(project.resolve("application-prod.properties"), "camel.jbang.trait.container.port=9090\n");
        KubernetesExport command = createCommand(new String[] { project.toString() }, "--runtime=" + RuntimeType.main,
                "--profile=prod");
        Assertions.assertEquals(0, command.doCall());

        Container container = getDeployment(RuntimeType.main).getSpec().getTemplate().getSpec().getContainers().get(0);
        Assertions.assertEquals("Always", container.getImagePullPolicy(), "the trait of application.properties");
        Assertions.assertEquals(9090, container.getPorts().get(0).getContainerPort(), "the profile overrides");
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void kubernetesExportUsesProdProfileByDefault(
            RuntimeType runtime, @TempDir Path project)
            throws Exception {
        Files.copy(Path.of("src/test/resources/myapp/route.yaml"), project.resolve("route.yaml"));
        Files.writeString(project.resolve("application.properties"),
                "camel.jbang.trait.container.port=8081\n");
        Files.writeString(project.resolve("application-prod.properties"),
                "camel.jbang.trait.container.port=9090\n");

        KubernetesExport command = createCommand(
                new String[] { project.toString() },
                "--runtime=" + runtime.runtime());
        Assertions.assertEquals(0, command.doCall());

        Container container = getDeployment(runtime).getSpec().getTemplate().getSpec().getContainers().get(0);
        Assertions.assertEquals(9090, container.getPorts().get(0).getContainerPort());

        Properties appProperties = getApplicationProperties(workingDir);
        if (runtime == RuntimeType.quarkus) {
            // Quarkus dev mode activates its own dev profile.
            Assertions.assertEquals("prod", appProperties.getProperty("%prod.camel.main.profile"));
            Assertions.assertNull(appProperties.getProperty("camel.main.profile"));
        } else {
            Assertions.assertEquals("prod", appProperties.getProperty("camel.main.profile"));
        }

        Path prodProfile = workingDir.toPath()
                .resolve("src/main/resources/application-prod.properties");
        Assertions.assertTrue(Files.isRegularFile(prodProfile),
                "Kubernetes export must include application-prod.properties");
    }

    @Test
    public void theApplicationPropertiesOfPropertyAreNoTraits(@TempDir Path project) throws Exception {
        // CAMEL-28928: --property was read as traits too, so an application property such as container.name renamed
        // the container
        Files.copy(Path.of("src/test/resources/myapp/route.yaml"), project.resolve("route.yaml"));
        KubernetesExport command = createCommand(new String[] { project.toString() }, "--runtime=" + RuntimeType.main,
                "--property=container.name=my-container", "--property=container.port=9999");
        Assertions.assertEquals(0, command.doCall());

        Container container = getDeployment(RuntimeType.main).getSpec().getTemplate().getSpec().getContainers().get(0);
        Assertions.assertEquals("route", container.getName());
        Assertions.assertTrue(container.getPorts().stream().noneMatch(p -> p.getContainerPort() == 9999),
                "the container port is not the property");
        Properties applicationProperties = getApplicationProperties(workingDir);
        Assertions.assertEquals("my-container", applicationProperties.getProperty("container.name"));
        Assertions.assertEquals("9999", applicationProperties.getProperty("container.port"));
    }

    @Test
    public void aRemovedTraitOptionInApplicationPropertiesIsAUsageError(@TempDir Path project) throws Exception {
        // CAMEL-28923: a trait option of Camel K that no trait applied was ignored
        Files.copy(Path.of("src/test/resources/myapp/route.yaml"), project.resolve("route.yaml"));
        Files.writeString(project.resolve("application.properties"),
                "camel.jbang.trait.container.port=8081\ncamel.jbang.trait.mount.hot-reload=true\n");
        KubernetesExport command = createCommand(new String[] { project.toString() }, "--runtime=" + RuntimeType.main);
        StringPrinter out = new StringPrinter();
        command.getMain().withPrinter(out);

        Assertions.assertEquals(CliExitCode.USAGE, command.doCall());
        Assertions.assertTrue(out.getOutput().contains("Unknown option hot-reload of the mount trait in"
                                                       + " camel.jbang.trait.mount.hot-reload=true"),
                out.getOutput());
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldGenerateCronjobKubernetesManifest(RuntimeType rt) throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" },
                "--image-registry=quay.io", "--image-group=camel-test", "--runtime=" + rt.runtime(),
                "--service-account=my-svc-account");
        command.traits = new String[] {
                "cronjob.enabled=true",
                "cronjob.schedule=\"0 22 * * 1-5\"",
                "cronjob.timezone=Europe/Lisbon",
                "cronjob.startingDeadlineSeconds=2",
                "cronjob.activeDeadlineSeconds=3",
                "cronjob.backoffLimit=4",
                "cronjob.durationMaxIdleSeconds=5",
                "container.imagePullPolicy=Never"
        };
        int exit = command.doCall();
        Assertions.assertEquals(0, exit);

        CronJob cronjob = getResource(rt, CronJob.class)
                .orElseThrow(() -> new RuntimeCamelException("Cannot find cronjob for: %s".formatted(rt.runtime())));
        JobSpec jobSpec = cronjob.getSpec().getJobTemplate().getSpec();
        Assertions.assertEquals("route", cronjob.getMetadata().getName());
        Assertions.assertEquals("0 22 * * 1-5", cronjob.getSpec().getSchedule());
        Assertions.assertEquals("Europe/Lisbon", cronjob.getSpec().getTimeZone());
        Assertions.assertEquals(2, cronjob.getSpec().getStartingDeadlineSeconds());
        Assertions.assertEquals(3, jobSpec.getActiveDeadlineSeconds());
        Assertions.assertEquals(4, jobSpec.getBackoffLimit());
        Assertions.assertEquals("Never", jobSpec.getTemplate().getSpec().getContainers().get(0).getImagePullPolicy());
        Assertions.assertEquals("my-svc-account", jobSpec.getTemplate().getSpec().getServiceAccountName());

        Properties applicationProperties = getApplicationProperties(workingDir);
        Assertions.assertEquals("5", applicationProperties.getProperty("camel.main.duration-max-idle-seconds"));

        Model model = readMavenModel();
        Assertions.assertEquals("org.example.project", model.getGroupId());
        Assertions.assertEquals("route", model.getArtifactId());
        Assertions.assertEquals("1.0-SNAPSHOT", model.getVersion());

        Properties props = model.getProperties();
        Assertions.assertEquals("quay.io/camel-test/route:1.0-SNAPSHOT", props.get("jkube.image.name"));
        Assertions.assertEquals("quay.io/camel-test/route:1.0-SNAPSHOT", props.get("jkube.container-image.name"));
        Assertions.assertTrue(hasService(rt));
        Assertions.assertFalse(hasKnativeService(rt));

        // there are no health probes for cronjobs
        if (RuntimeType.quarkus == RuntimeType.fromValue(rt.runtime())) {
            Assertions.assertNull(applicationProperties.get("quarkus.management.port"));
            Assertions.assertNull(props.get("jkube.enricher.jkube-healthcheck-quarkus.port"));
            Assertions.assertNull(props.get("quarkus.smallrye-health.root-path"));
        } else if (RuntimeType.springBoot == RuntimeType.fromValue(rt.runtime())) {
            Assertions.assertNull(applicationProperties.get("management.server.port"));
            Assertions.assertNull(applicationProperties.get("management.endpoints.web.base-path"));
            Assertions.assertNull(applicationProperties.get("management.endpoint.health.probes.enabled"));
        } else if (RuntimeType.main == RuntimeType.fromValue(rt.runtime())) {
            Assertions.assertNull(applicationProperties.get("camel.management.port"));
        }
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldAddApplicationProperties(RuntimeType rt) throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" },
                "--image-group=camel-test", "--runtime=" + rt.runtime());
        command.traits = new String[] {
                "camel.properties=[foo=bar, bar=baz]" };
        int exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Deployment deployment = getDeployment(rt);
        var labels = deployment.getMetadata().getLabels();
        var matchLabels = deployment.getSpec().getSelector().getMatchLabels();
        var containers = deployment.getSpec().getTemplate().getSpec().getContainers();
        Assertions.assertEquals("route", deployment.getMetadata().getName());
        Assertions.assertEquals(1, containers.size());
        Assertions.assertEquals("route", labels.get(BaseTrait.KUBERNETES_LABEL_NAME));
        Assertions.assertEquals("route", containers.get(0).getName());
        Assertions.assertEquals("route", matchLabels.get(BaseTrait.KUBERNETES_LABEL_NAME));
        Assertions.assertEquals("camel-test/route:1.0-SNAPSHOT", containers.get(0).getImage());

        Model model = readMavenModel();
        Assertions.assertEquals("org.example.project", model.getGroupId());
        Assertions.assertEquals("route", model.getArtifactId());
        Assertions.assertEquals("1.0-SNAPSHOT", model.getVersion());

        Properties props = model.getProperties();
        Assertions.assertEquals("camel-test/route:1.0-SNAPSHOT", props.get("jkube.image.name"));
        Assertions.assertEquals("camel-test/route:1.0-SNAPSHOT", props.get("jkube.container-image.name"));

        Assertions.assertTrue(hasService(rt));
        Assertions.assertFalse(hasKnativeService(rt));

        Properties applicationProperties = getApplicationProperties(workingDir);

        Assertions.assertEquals("bar", applicationProperties.get("foo"));
        Assertions.assertEquals("baz", applicationProperties.get("bar"));

        if (RuntimeType.springBoot == RuntimeType.fromValue(rt.runtime())) {
            Assertions.assertEquals("/observe", applicationProperties.get("management.endpoints.web.base-path"));
            Assertions.assertEquals("true", applicationProperties.get("management.endpoint.health.probes.enabled"));
        }
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldAddDefaultServiceSpec(RuntimeType rt) throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" },
                "--trait", "service.type=NodePort",
                "--runtime=" + rt.runtime());
        var exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Assertions.assertTrue(hasService(rt));
        Assertions.assertFalse(hasKnativeService(rt));

        Deployment deployment = getDeployment(rt);
        Container container = deployment.getSpec().getTemplate().getSpec().getContainers().get(0);
        Assertions.assertEquals("route", deployment.getMetadata().getName());
        Assertions.assertEquals(1, deployment.getSpec().getTemplate().getSpec().getContainers().size());
        Assertions.assertEquals("route:1.0-SNAPSHOT", container.getImage());
        Assertions.assertEquals(1, container.getPorts().size());
        Assertions.assertEquals("http", container.getPorts().get(0).getName());
        Assertions.assertEquals(8080, container.getPorts().get(0).getContainerPort());

        Model model = readMavenModel();
        Assertions.assertEquals("org.example.project", model.getGroupId());
        Assertions.assertEquals("route", model.getArtifactId());
        Assertions.assertEquals("1.0-SNAPSHOT", model.getVersion());

        Properties props = model.getProperties();
        Assertions.assertEquals("route:1.0-SNAPSHOT", props.get("jkube.image.name"));
        Assertions.assertEquals("route:1.0-SNAPSHOT", props.get("jkube.container-image.name"));

        Service service = getService(rt);
        List<ServicePort> ports = service.getSpec().getPorts();
        Assertions.assertEquals("route", service.getMetadata().getName());
        Assertions.assertEquals("NodePort", service.getSpec().getType());
        Assertions.assertEquals(1, ports.size());
        Assertions.assertEquals("http", ports.get(0).getName());
        Assertions.assertEquals(80, ports.get(0).getPort());
        Assertions.assertEquals("http", ports.get(0).getTargetPort().getStrVal());
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldAddServiceSpec(RuntimeType rt) throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route-service.yaml" },
                "--trait", "service.type=NodePort",
                "--runtime=" + rt.runtime());
        var exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Assertions.assertTrue(hasService(rt));
        Assertions.assertFalse(hasKnativeService(rt));

        Deployment deployment = getDeployment(rt);
        Container container = deployment.getSpec().getTemplate().getSpec().getContainers().get(0);
        Assertions.assertEquals("route-service", deployment.getMetadata().getName());
        Assertions.assertEquals(1, deployment.getSpec().getTemplate().getSpec().getContainers().size());
        Assertions.assertEquals("route-service:1.0-SNAPSHOT", container.getImage());
        Assertions.assertEquals(1, container.getPorts().size());
        Assertions.assertEquals("http", container.getPorts().get(0).getName());
        Assertions.assertEquals(8080, container.getPorts().get(0).getContainerPort());

        Model model = readMavenModel();
        Assertions.assertEquals("org.example.project", model.getGroupId());
        Assertions.assertEquals("route-service", model.getArtifactId());
        Assertions.assertEquals("1.0-SNAPSHOT", model.getVersion());

        Properties props = model.getProperties();
        Assertions.assertEquals("route-service:1.0-SNAPSHOT", props.get("jkube.image.name"));
        Assertions.assertEquals("route-service:1.0-SNAPSHOT", props.get("jkube.container-image.name"));

        Service service = getService(rt);
        List<ServicePort> ports = service.getSpec().getPorts();
        Assertions.assertEquals("route-service", service.getMetadata().getName());
        Assertions.assertEquals("NodePort", service.getSpec().getType());
        Assertions.assertEquals(1, ports.size());
        Assertions.assertEquals("http", ports.get(0).getName());
        Assertions.assertEquals(80, ports.get(0).getPort());
        Assertions.assertEquals("http", ports.get(0).getTargetPort().getStrVal());
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldAddServiceForJavaRoute(RuntimeType rt) throws Exception {
        // the route consumes from platform-http: read from the Java source without compiling it (CAMEL-25592)
        Path source = Files.createTempDirectory("camel-k8s-java").resolve("PlatformHttpServer.java");
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("PlatformHttpServer.java")) {
            Files.copy(is, source);
        }
        KubernetesExport command = createCommand(new String[] { source.toString() },
                "--runtime=" + rt.runtime());
        var exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Assertions.assertTrue(hasService(rt));
        Assertions.assertFalse(hasKnativeService(rt));
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldAddIngressSpec(RuntimeType rt) throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route-service.yaml" },
                "--cluster-type", "kubernetes",
                "--trait", "ingress.enabled=true",
                "--trait", "ingress.host=example.com",
                "--trait", "ingress.path=/something(/|$)(.*)",
                "--trait", "ingress.pathType=ImplementationSpecific",
                "--trait", "ingress.annotations=nginx.ingress.kubernetes.io/rewrite-target=/$2",
                "--trait", "ingress.annotations=nginx.ingress.kubernetes.io/use-regex=true",
                "--trait", "ingress.tls-hosts=acme.com,acme2.com",
                "--trait", "ingress.tls-secret-name=acme-tls-secret",
                "--runtime=" + rt.runtime());
        var exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Assertions.assertTrue(hasService(rt));
        Assertions.assertFalse(hasKnativeService(rt));
        Assertions.assertFalse(hasRoute(rt));

        Deployment deployment = getDeployment(rt);
        Container container = deployment.getSpec().getTemplate().getSpec().getContainers().get(0);
        Assertions.assertEquals("route-service", deployment.getMetadata().getName());
        Assertions.assertEquals(1, deployment.getSpec().getTemplate().getSpec().getContainers().size());
        Assertions.assertEquals("route-service:1.0-SNAPSHOT", container.getImage());
        Assertions.assertEquals(1, container.getPorts().size());
        Assertions.assertEquals("http", container.getPorts().get(0).getName());
        Assertions.assertEquals(8080, container.getPorts().get(0).getContainerPort());

        Model model = readMavenModel();
        Assertions.assertEquals("org.example.project", model.getGroupId());
        Assertions.assertEquals("route-service", model.getArtifactId());
        Assertions.assertEquals("1.0-SNAPSHOT", model.getVersion());

        Properties props = model.getProperties();
        Assertions.assertEquals("route-service:1.0-SNAPSHOT", props.get("jkube.image.name"));
        Assertions.assertEquals("route-service:1.0-SNAPSHOT", props.get("jkube.container-image.name"));

        Ingress ingress = getIngress(rt);
        Assertions.assertEquals("route-service", ingress.getMetadata().getName());
        Assertions.assertEquals("example.com", ingress.getSpec().getRules().get(0).getHost());
        Assertions.assertEquals("/something(/|$)(.*)",
                ingress.getSpec().getRules().get(0).getHttp().getPaths().get(0).getPath());
        Assertions.assertEquals("ImplementationSpecific",
                ingress.getSpec().getRules().get(0).getHttp().getPaths().get(0).getPathType());
        Assertions.assertEquals("route-service",
                ingress.getSpec().getRules().get(0).getHttp().getPaths().get(0).getBackend().getService().getName());
        Assertions.assertEquals("http",
                ingress.getSpec().getRules().get(0).getHttp().getPaths().get(0).getBackend().getService().getPort().getName());
        Assertions.assertEquals("/$2",
                ingress.getMetadata().getAnnotations().get("nginx.ingress.kubernetes.io/rewrite-target"));
        Assertions.assertEquals("true", ingress.getMetadata().getAnnotations().get("nginx.ingress.kubernetes.io/use-regex"));
        Assertions.assertTrue(ingress.getSpec().getTls().get(0).getHosts().contains("acme.com"));
        Assertions.assertTrue(ingress.getSpec().getTls().get(0).getHosts().contains("acme2.com"));
        Assertions.assertEquals("acme-tls-secret", ingress.getSpec().getTls().get(0).getSecretName());

    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldAddRouteSpec(RuntimeType rt) throws Exception {
        String certificate = IOHelper.loadText(new FileInputStream("src/test/resources/route/tls.pem"));
        String key = IOHelper.loadText(new FileInputStream("src/test/resources/route/tls.key"));
        KubernetesExport command = createCommand(new String[] { "classpath:route-service.yaml" },
                "--cluster-type", "openshift",
                "--trait", "route.enabled=true",
                "--trait", "route.host=example.com",
                "--trait", "route.tls-termination=edge",
                "--trait", "route.tls-certificate=" + certificate,
                "--trait", "route.tls-key=" + key,
                "--runtime=" + rt.runtime());
        var exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Assertions.assertTrue(hasService(rt));
        Assertions.assertFalse(hasKnativeService(rt));
        Assertions.assertFalse(hasIngress(rt));

        Deployment deployment = getDeployment(rt);
        Container container = deployment.getSpec().getTemplate().getSpec().getContainers().get(0);
        Assertions.assertEquals("route-service", deployment.getMetadata().getName());
        Assertions.assertEquals(1, deployment.getSpec().getTemplate().getSpec().getContainers().size());
        Assertions.assertEquals("image-registry.openshift-image-registry.svc:5000/route-service:1.0-SNAPSHOT",
                container.getImage());
        Assertions.assertEquals(1, container.getPorts().size());
        Assertions.assertEquals("http", container.getPorts().get(0).getName());
        Assertions.assertEquals(8080, container.getPorts().get(0).getContainerPort());

        Model model = readMavenModel();
        Assertions.assertEquals("org.example.project", model.getGroupId());
        Assertions.assertEquals("route-service", model.getArtifactId());
        Assertions.assertEquals("1.0-SNAPSHOT", model.getVersion());

        Properties props = model.getProperties();
        Assertions.assertEquals("image-registry.openshift-image-registry.svc:5000/route-service:1.0-SNAPSHOT",
                props.get("jkube.image.name"));
        Assertions.assertEquals("image-registry.openshift-image-registry.svc:5000/route-service:1.0-SNAPSHOT",
                props.get("jkube.container-image.name"));

        Route route = getRoute(rt);
        Assertions.assertEquals("route-service", route.getMetadata().getName());
        Assertions.assertEquals("example.com", route.getSpec().getHost());
        Assertions.assertEquals("edge", route.getSpec().getTls().getTermination());
        Assertions.assertEquals("route-service", route.getSpec().getTo().getName());
        Assertions.assertTrue(certificate.startsWith(route.getSpec().getTls().getCertificate()));
        Assertions.assertTrue(key.startsWith(route.getSpec().getTls().getKey()));
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldAddJkubeOpenshiftDeploymentProperty(RuntimeType rt) throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route-service.yaml" },
                "--cluster-type", "openshift",
                "--runtime=" + rt.runtime());
        var exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Model model = readMavenModel();
        Properties props = model.getProperties();
        Assertions.assertEquals("true", props.get("jkube.build.switchToDeployment"),
                "property jkube.build.switchToDeployment=true not set in pom.xml");
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldAddContainerSpec(RuntimeType rt) throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route-service.yaml" },
                "--gav=camel-test:route-service:1.0.0", "--runtime=" + rt.runtime());
        command.traits = new String[] {
                "container.port=8088",
                "container.port-name=custom",
                "container.service-port-name=custom-port",
                "container.image-pull-policy=IfNotPresent",
                "container.service-port=443",
                "container.request-cpu=5m",
                "container.request-memory=100Mi",
                "container.limit-cpu=0.5",
                "container.limit-memory=512Mi" };
        var exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Assertions.assertTrue(hasService(rt));

        Deployment deployment = getDeployment(rt);
        Assertions.assertEquals("route-service", deployment.getMetadata().getName());
        Assertions.assertEquals(1, deployment.getSpec().getTemplate().getSpec().getContainers().size());
        Assertions.assertEquals("route-service:1.0.0",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getImage());
        Assertions.assertEquals("IfNotPresent",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getImagePullPolicy());
        Assertions.assertEquals(1, deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getPorts().size());
        Assertions.assertEquals("custom",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getPorts().get(0).getName());
        Assertions.assertEquals(8088,
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getPorts().get(0).getContainerPort());
        Assertions.assertEquals("5m",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getResources().getRequests().get("cpu")
                        .toString());
        Assertions.assertEquals("100Mi",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getResources().getRequests().get("memory")
                        .toString());
        Assertions.assertEquals("0.5",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getResources().getLimits().get("cpu")
                        .toString());
        Assertions.assertEquals("512Mi",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getResources().getLimits().get("memory")
                        .toString());

        Model model = readMavenModel();
        Assertions.assertEquals("camel-test", model.getGroupId());
        Assertions.assertEquals("route-service", model.getArtifactId());
        Assertions.assertEquals("1.0.0", model.getVersion());

        Properties props = model.getProperties();
        Assertions.assertEquals("route-service:1.0.0", props.get("jkube.image.name"));
        Assertions.assertEquals("route-service:1.0.0", props.get("jkube.container-image.name"));

        Service service = getService(rt);
        Assertions.assertEquals("route-service", service.getMetadata().getName());
        Assertions.assertEquals(1, service.getSpec().getPorts().size());
        Assertions.assertEquals("custom-port", service.getSpec().getPorts().get(0).getName());
        Assertions.assertEquals(443, service.getSpec().getPorts().get(0).getPort());
        Assertions.assertEquals("custom", service.getSpec().getPorts().get(0).getTargetPort().getStrVal());
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldAddVolumes(RuntimeType rt) throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" }, "--runtime=" + rt.runtime());
        command.volumes = new String[] { "pvc-foo:/container/path/foo", "pvc-bar:/container/path/bar" };
        var exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Deployment deployment = getDeployment(rt);
        Assertions.assertEquals("route", deployment.getMetadata().getName());
        Assertions.assertEquals(1, deployment.getSpec().getTemplate().getSpec().getContainers().size());
        Assertions.assertEquals(2,
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getVolumeMounts().size());
        Assertions.assertEquals("pvc-foo",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getVolumeMounts().get(0).getName());
        Assertions.assertEquals("/container/path/foo",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getVolumeMounts().get(0).getMountPath()
                        .replace('\\', '/'));
        Assertions.assertEquals("pvc-bar",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getVolumeMounts().get(1).getName());
        Assertions.assertEquals("/container/path/bar",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getVolumeMounts().get(1).getMountPath()
                        .replace('\\', '/'));
        Assertions.assertEquals(2, deployment.getSpec().getTemplate().getSpec().getVolumes().size());
        Assertions.assertEquals("pvc-foo", deployment.getSpec().getTemplate().getSpec().getVolumes().get(0).getName());
        Assertions.assertEquals("pvc-foo",
                deployment.getSpec().getTemplate().getSpec().getVolumes().get(0).getPersistentVolumeClaim().getClaimName());
        Assertions.assertEquals("pvc-bar", deployment.getSpec().getTemplate().getSpec().getVolumes().get(1).getName());
        Assertions.assertEquals("pvc-bar",
                deployment.getSpec().getTemplate().getSpec().getVolumes().get(1).getPersistentVolumeClaim().getClaimName());
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldAddEnvVars(RuntimeType rt) throws Exception {
        KubernetesExport command
                = createCommand(new String[] { "classpath:route.yaml", "src/test/resources/application.properties", },
                        "--runtime=" + rt.runtime());
        command.envVars = new String[] { "CAMEL_FOO=bar", "MY_ENV=foo" };
        var exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Deployment deployment = getDeployment(rt);
        Assertions.assertEquals("route", deployment.getMetadata().getName());
        Assertions.assertEquals(1, deployment.getSpec().getTemplate().getSpec().getContainers().size());
        Assertions.assertEquals(4, deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getEnv().size());
        Assertions.assertEquals("MY_VAR",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getEnv().get(0).getName());
        Assertions.assertEquals("\"my value\"",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getEnv().get(0).getValue());
        Assertions.assertEquals("MY_ENV",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getEnv().get(1).getName());
        Assertions.assertEquals("fuzz",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getEnv().get(1).getValue());
        Assertions.assertEquals("CAMEL_FOO",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getEnv().get(2).getName());
        Assertions.assertEquals("bar",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getEnv().get(2).getValue());
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldAddAnnotations(RuntimeType rt) throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" }, "--runtime=" + rt.runtime());
        command.annotations = new String[] { "foo=bar" };
        var exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Deployment deployment = getDeployment(rt);
        Assertions.assertEquals("route", deployment.getMetadata().getName());
        Assertions.assertEquals(1, deployment.getMetadata().getAnnotations().size());
        Assertions.assertEquals("bar", deployment.getMetadata().getAnnotations().get("foo"));
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldAddLabels(RuntimeType rt) throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" },
                "--label=foo=bar", "--observe=true", "--runtime=" + rt.runtime());
        var exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Deployment deployment = getDeployment(rt);
        var labels = deployment.getMetadata().getLabels();
        Assertions.assertEquals("route", deployment.getMetadata().getName());
        Assertions.assertEquals(4, labels.size());
        Assertions.assertEquals("camel", labels.get("app.kubernetes.io/runtime"));
        Assertions.assertEquals("route", labels.get(BaseTrait.KUBERNETES_LABEL_NAME));
        Assertions.assertEquals("route", labels.get("camel.apache.org/app"));
        Assertions.assertEquals("bar", labels.get("foo"));
    }

    @Test
    public void shouldAddConfigs() throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" }, "--runtime=" + RuntimeType.main);
        command.configs = new String[] {
                "secret:foo", "secret:foo/key-foo", "configmap:bar", "configmap:bar/key-bar", "configmap:bar2/my.properties" };
        var exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Deployment deployment = getDeployment(RuntimeType.main);
        List<Volume> volumes = deployment.getSpec().getTemplate().getSpec().getVolumes();
        List<VolumeMount> volumeMounts = deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getVolumeMounts();

        Assertions.assertEquals("route", deployment.getMetadata().getName());
        Assertions.assertEquals(1, deployment.getSpec().getTemplate().getSpec().getContainers().size());
        Assertions.assertEquals(5, volumeMounts.size());
        // secret:foo
        Assertions.assertEquals("foo", volumeMounts.get(0).getName());
        Assertions.assertEquals("/etc/camel/conf.d/_secrets/foo", volumeMounts.get(0).getMountPath().replace('\\', '/'));
        Assertions.assertTrue(volumeMounts.get(0).getReadOnly());
        // secret:foo/key-foo: a volume of its own, so a name of its own (CAMEL-26934)
        Assertions.assertEquals("foo-2", volumeMounts.get(1).getName());
        Assertions.assertEquals("/etc/camel/conf.d/_secrets/foo/key-foo",
                volumeMounts.get(1).getMountPath().replace('\\', '/'));
        Assertions.assertTrue(volumeMounts.get(1).getReadOnly());
        Assertions.assertEquals("key-foo", volumes.get(1).getSecret().getItems().get(0).getKey());
        Assertions.assertEquals("key-foo", volumes.get(1).getSecret().getItems().get(0).getPath());
        // configmap:bar
        Assertions.assertEquals("bar", volumeMounts.get(2).getName());
        Assertions.assertEquals("/etc/camel/conf.d/_configmaps/bar", volumeMounts.get(2).getMountPath().replace('\\', '/'));
        Assertions.assertTrue(volumeMounts.get(2).getReadOnly());
        // configmap:bar/key-bar
        Assertions.assertEquals("bar-2", volumeMounts.get(3).getName());
        Assertions.assertEquals("/etc/camel/conf.d/_configmaps/bar/key-bar",
                volumeMounts.get(3).getMountPath().replace('\\', '/'));
        Assertions.assertTrue(volumeMounts.get(3).getReadOnly());
        Assertions.assertEquals("key-bar", volumes.get(3).getConfigMap().getItems().get(0).getKey());
        Assertions.assertEquals("key-bar", volumes.get(3).getConfigMap().getItems().get(0).getPath());
        // configmap:bar2/my.properties
        Assertions.assertEquals("bar2", volumeMounts.get(4).getName());
        Assertions.assertEquals("/etc/camel/conf.d/_configmaps/bar2/my.properties",
                volumeMounts.get(4).getMountPath().replace('\\', '/'));
        Assertions.assertEquals("my.properties", volumes.get(4).getConfigMap().getItems().get(0).getKey());
        Assertions.assertEquals("my.properties", volumes.get(4).getConfigMap().getItems().get(0).getPath());
        assertVolumeNames(volumes, volumeMounts, "foo", "foo-2", "bar", "bar-2", "bar2");
    }

    @Test
    public void shouldAddResources() throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" }, "--runtime=" + RuntimeType.main);
        command.resources = new String[] {
                "secret:foo", "secret:foo/key-foo", "secret:foo/key-foo@/etc/foodir/my-file.txt", "configmap:bar",
                "configmap:bar/key-bar", "configmap:bar2/my.properties@/var/dir1/bar.bin" };
        var exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Deployment deployment = getDeployment(RuntimeType.main);
        List<Volume> volumes = deployment.getSpec().getTemplate().getSpec().getVolumes();
        List<VolumeMount> volumeMounts = deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getVolumeMounts();

        Assertions.assertEquals("route", deployment.getMetadata().getName());
        Assertions.assertEquals(1, deployment.getSpec().getTemplate().getSpec().getContainers().size());
        Assertions.assertEquals(6, volumeMounts.size());
        // secret:foo
        Assertions.assertEquals("foo", volumeMounts.get(0).getName());
        Assertions.assertEquals("/etc/camel/resources.d/_secrets/foo", volumeMounts.get(0).getMountPath().replace('\\', '/'));
        Assertions.assertTrue(volumeMounts.get(0).getReadOnly());
        // secret:foo/key-foo
        Assertions.assertEquals("foo-2", volumeMounts.get(1).getName());
        Assertions.assertEquals("/etc/camel/resources.d/_secrets/foo/key-foo",
                volumeMounts.get(1).getMountPath().replace('\\', '/'));
        Assertions.assertEquals("key-foo", volumes.get(1).getSecret().getItems().get(0).getKey());
        Assertions.assertEquals("key-foo", volumes.get(1).getSecret().getItems().get(0).getPath());
        // secret:foo/key-foo@/etc/foodir/my-file.txt
        Assertions.assertEquals("foo-3", volumeMounts.get(2).getName());
        Assertions.assertEquals("/etc/foodir/my-file.txt", volumeMounts.get(2).getMountPath().replace('\\', '/'));
        Assertions.assertEquals("my-file.txt", volumeMounts.get(2).getSubPath());
        Assertions.assertEquals("key-foo", volumes.get(2).getSecret().getItems().get(0).getKey());
        Assertions.assertEquals("my-file.txt", volumes.get(2).getSecret().getItems().get(0).getPath());
        // configmap:bar
        Assertions.assertEquals("bar", volumeMounts.get(3).getName());
        Assertions.assertEquals("/etc/camel/resources.d/_configmaps/bar",
                volumeMounts.get(3).getMountPath().replace('\\', '/'));
        // configmap:bar/key-bar
        Assertions.assertEquals("bar-2", volumeMounts.get(4).getName());
        Assertions.assertEquals("/etc/camel/resources.d/_configmaps/bar/key-bar",
                volumeMounts.get(4).getMountPath().replace('\\', '/'));
        Assertions.assertEquals("key-bar", volumes.get(4).getConfigMap().getItems().get(0).getKey());
        Assertions.assertEquals("key-bar", volumes.get(4).getConfigMap().getItems().get(0).getPath());
        // configmap:bar2/my.properties@/var/dir1/bar.bin
        Assertions.assertEquals("bar2", volumeMounts.get(5).getName());
        Assertions.assertEquals("/var/dir1/bar.bin", volumeMounts.get(5).getMountPath().replace('\\', '/'));
        Assertions.assertEquals("bar.bin", volumeMounts.get(5).getSubPath());
        Assertions.assertEquals("my.properties", volumes.get(5).getConfigMap().getItems().get(0).getKey());
        Assertions.assertEquals("bar.bin", volumes.get(5).getConfigMap().getItems().get(0).getPath());
        assertVolumeNames(volumes, volumeMounts, "foo", "foo-2", "foo-3", "bar", "bar-2", "bar2");
    }

    @Test
    public void aConfigmapAndASecretOfTheSameNameAreTwoVolumes() throws Exception {
        // CAMEL-26934: both volumes were named db, which the API server refuses
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" }, "--runtime=" + RuntimeType.main);
        command.configs = new String[] { "configmap:db", "secret:db" };
        var exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Deployment deployment = getDeployment(RuntimeType.main);
        List<Volume> volumes = deployment.getSpec().getTemplate().getSpec().getVolumes();
        List<VolumeMount> volumeMounts = deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getVolumeMounts();
        assertVolumeNames(volumes, volumeMounts, "db", "db-2");
        Assertions.assertEquals("db", volumes.get(0).getConfigMap().getName());
        Assertions.assertEquals("db", volumes.get(1).getSecret().getSecretName());
        Assertions.assertEquals("/etc/camel/conf.d/_configmaps/db", volumeMounts.get(0).getMountPath().replace('\\', '/'));
        Assertions.assertEquals("/etc/camel/conf.d/_secrets/db", volumeMounts.get(1).getMountPath().replace('\\', '/'));
    }

    // the volumes have these names, and each mount names its own volume
    private static void assertVolumeNames(List<Volume> volumes, List<VolumeMount> volumeMounts, String... names) {
        Assertions.assertEquals(List.of(names), volumes.stream().map(Volume::getName).toList());
        Assertions.assertEquals(List.of(names), volumeMounts.stream().map(VolumeMount::getName).toList());
    }

    @Test
    public void shouldAddConfigAndResources() throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" }, "--runtime=" + RuntimeType.main);
        command.configs = new String[] { "configmap:bar1a/my.key1" };
        command.resources = new String[] { "configmap:bar2/key-bar2", "configmap:bar2a/my.key2@/var/dir2/bar.bin" };
        var exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Deployment deployment = getDeployment(RuntimeType.main);
        List<Volume> volumes = deployment.getSpec().getTemplate().getSpec().getVolumes();
        List<VolumeMount> volumeMounts = deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getVolumeMounts();

        // config configmap:bar1a/my.key1
        Assertions.assertEquals("bar1a", volumeMounts.get(0).getName());
        Assertions.assertEquals("/etc/camel/conf.d/_configmaps/bar1a/my.key1",
                volumeMounts.get(0).getMountPath().replace('\\', '/'));
        Assertions.assertEquals("my.key1", volumeMounts.get(0).getSubPath());
        Assertions.assertEquals("my.key1", volumes.get(0).getConfigMap().getItems().get(0).getKey());
        Assertions.assertEquals("my.key1", volumes.get(0).getConfigMap().getItems().get(0).getPath());
        // resources configmap:bar2/key-bar2
        Assertions.assertEquals("bar2", volumeMounts.get(1).getName());
        Assertions.assertEquals("/etc/camel/resources.d/_configmaps/bar2/key-bar2",
                volumeMounts.get(1).getMountPath().replace('\\', '/'));
        Assertions.assertEquals("key-bar2", volumeMounts.get(1).getSubPath());
        Assertions.assertEquals("key-bar2", volumes.get(1).getConfigMap().getItems().get(0).getKey());
        Assertions.assertEquals("key-bar2", volumes.get(1).getConfigMap().getItems().get(0).getPath());
        // resources configmap:bar2a/my.key2@/var/dir2/bar.bin
        Assertions.assertEquals("bar2a", volumeMounts.get(2).getName());
        Assertions.assertEquals("/var/dir2/bar.bin", volumeMounts.get(2).getMountPath().replace('\\', '/'));
        Assertions.assertEquals("bar.bin", volumeMounts.get(2).getSubPath());
        Assertions.assertEquals("my.key2", volumes.get(2).getConfigMap().getItems().get(0).getKey());
        Assertions.assertEquals("bar.bin", volumes.get(2).getConfigMap().getItems().get(0).getPath());
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldAddOpenApis(RuntimeType rt) throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" },
                "--runtime=" + rt.runtime(),
                "--open-api=configmap:openapi/spec.yaml");
        var exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Deployment deployment = getDeployment(rt);
        Assertions.assertEquals("route", deployment.getMetadata().getName());
        Assertions.assertEquals(1, deployment.getSpec().getTemplate().getSpec().getContainers().size());
        Assertions.assertEquals(1,
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getVolumeMounts().size());
        Assertions.assertEquals("openapi",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getVolumeMounts().get(0).getName());
        Assertions.assertEquals("/etc/camel/resources.d/_configmaps/openapi/spec.yaml",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getVolumeMounts().get(0).getMountPath()
                        .replace('\\', '/'));
        Assertions.assertEquals("spec.yaml",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getVolumeMounts().get(0).getSubPath());
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldUseImage(RuntimeType rt) throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" }, "--runtime=" + rt.runtime());
        command.image = "quay.io/camel/demo-app:1.0";
        var exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Deployment deployment = getDeployment(rt);
        Assertions.assertEquals("demo-app", deployment.getMetadata().getName());
        Assertions.assertEquals(1, deployment.getSpec().getTemplate().getSpec().getContainers().size());
        Assertions.assertEquals("quay.io/camel/demo-app:1.0",
                deployment.getSpec().getTemplate().getSpec().getContainers().get(0).getImage());

        Model model = readMavenModel();
        Assertions.assertEquals("org.example.project", model.getGroupId());
        Assertions.assertEquals("demo-app", model.getArtifactId());
        Assertions.assertEquals("1.0", model.getVersion());

        Properties props = model.getProperties();
        Assertions.assertEquals("quay.io/camel/demo-app:1.0", props.get("jkube.image.name"));
        Assertions.assertEquals("quay.io/camel/demo-app:1.0", props.get("jkube.container-image.name"));
    }

    @ParameterizedTest
    @SuppressWarnings("unchecked")
    @MethodSource("runtimeProvider")
    public void shouldAddPrometheusPodMonitor(RuntimeType rt) throws Exception {
        // CAMEL-22104
        KubernetesExport command = createCommand(new String[] { "classpath:route-service.yaml" },
                "--trait", "prometheus.enabled=true",
                "--trait", "prometheus.pod-monitor-labels=release=prometheus,team=orders",
                "--runtime=" + rt.runtime());
        Assertions.assertEquals(0, command.doCall());

        Container container = getDeployment(rt).getSpec().getTemplate().getSpec().getContainers().get(0);
        ContainerPort metrics = container.getPorts().stream()
                .filter(p -> "management".equals(p.getName())).findFirst()
                .orElseThrow(() -> new RuntimeCamelException("No management port: " + container.getPorts()));
        Assertions.assertEquals(9876, metrics.getContainerPort());

        GenericKubernetesResource podMonitor = getPodMonitor();
        Assertions.assertEquals("monitoring.coreos.com/v1", podMonitor.getApiVersion());
        Assertions.assertEquals("route-service", podMonitor.getMetadata().getName());
        Assertions.assertEquals(Map.of("release", "prometheus", "team", "orders"), podMonitor.getMetadata().getLabels());
        Map<String, Object> spec = (Map<String, Object>) podMonitor.getAdditionalProperties().get("spec");
        Assertions.assertEquals(Map.of("matchLabels", Map.of(BaseTrait.KUBERNETES_LABEL_NAME, "route-service")),
                spec.get("selector"));
        Assertions.assertEquals(List.of(Map.of("port", "management", "path", "/observe/metrics")),
                spec.get("podMetricsEndpoints"));
    }

    @Test
    public void shouldAddPrometheusPortWithoutPodMonitor() throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route-service.yaml" },
                "--trait", "prometheus.enabled=true",
                "--trait", "prometheus.pod-monitor=false",
                "--trait", "prometheus.container-port=9100",
                "--trait", "prometheus.container-port-name=metrics",
                "--runtime=" + RuntimeType.main.runtime());
        Assertions.assertEquals(0, command.doCall());

        Container container = getDeployment(RuntimeType.main).getSpec().getTemplate().getSpec().getContainers().get(0);
        Assertions.assertTrue(container.getPorts().stream()
                .anyMatch(p -> "metrics".equals(p.getName()) && p.getContainerPort() == 9100), container.getPorts().toString());
        Assertions.assertFalse(workingDir.toPath().resolve("src/main/jkube/podmonitor.yml").toFile().exists());
    }

    @SuppressWarnings("unchecked")
    @Test
    public void shouldScrapeTheHttpPortThatServesTheMetrics() throws Exception {
        // the port of the metrics is the http port of the container: its name is kept, and no port is added
        KubernetesExport command = createCommand(new String[] { "classpath:route-service.yaml" },
                "--trait", "prometheus.enabled=true",
                "--trait", "prometheus.container-port=8080",
                "--runtime=" + RuntimeType.main.runtime());
        Assertions.assertEquals(0, command.doCall());

        Container container = getDeployment(RuntimeType.main).getSpec().getTemplate().getSpec().getContainers().get(0);
        Assertions.assertEquals(1, container.getPorts().stream().filter(p -> p.getContainerPort() == 8080).count(),
                container.getPorts().toString());
        Map<String, Object> spec = (Map<String, Object>) getPodMonitor().getAdditionalProperties().get("spec");
        Assertions.assertEquals(List.of(Map.of("port", "http", "path", "/observe/metrics")),
                spec.get("podMetricsEndpoints"));
    }

    @Test
    public void shouldRejectAPodMonitorLabelWithoutValue() {
        KubernetesExport command = createCommand(new String[] { "classpath:route-service.yaml" },
                "--trait", "prometheus.enabled=true",
                "--trait", "prometheus.pod-monitor-labels=release",
                "--runtime=" + RuntimeType.main.runtime());
        CliException e = Assertions.assertThrows(CliException.class, command::doCall);
        Assertions.assertEquals(CliExitCode.USAGE, e.getExitCode());
        Assertions.assertTrue(e.getMessage().contains("pod-monitor-labels as key=value"), e.getMessage());
    }

    private GenericKubernetesResource getPodMonitor() throws IOException {
        File file = workingDir.toPath().resolve("src/main/jkube/podmonitor.yml").toFile();
        Assertions.assertTrue(file.isFile(), "No PodMonitor: " + file);
        try (FileInputStream fis = new FileInputStream(file)) {
            HasMetadata resource = kubernetesClient.load(fis).items().get(0);
            Assertions.assertEquals("PodMonitor", resource.getKind());
            return (GenericKubernetesResource) resource;
        }
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldAddJolokiaSpec(RuntimeType rt) throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route-service.yaml" },
                "--trait", "jolokia.enabled=true",
                "--trait", "jolokia.expose=true",
                "--trait", "jolokia.service-port=8779",
                "--trait", "jolokia.service-port-name=jolokia-port",
                "--runtime=" + rt.runtime());
        var exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Assertions.assertTrue(hasService(rt));
        Assertions.assertFalse(hasKnativeService(rt));

        Deployment deployment = getDeployment(rt);
        Container container = deployment.getSpec().getTemplate().getSpec().getContainers().get(0);
        Assertions.assertEquals("route-service", deployment.getMetadata().getName());
        Assertions.assertEquals(1, deployment.getSpec().getTemplate().getSpec().getContainers().size());
        Assertions.assertEquals("route-service:1.0-SNAPSHOT", container.getImage());
        Assertions.assertEquals(2, container.getPorts().size());
        Assertions.assertEquals("jolokia", container.getPorts().get(1).getName());
        Assertions.assertEquals(8778, container.getPorts().get(1).getContainerPort());

        Model model = readMavenModel();
        Assertions.assertEquals("org.example.project", model.getGroupId());
        Assertions.assertEquals("route-service", model.getArtifactId());
        Assertions.assertEquals("1.0-SNAPSHOT", model.getVersion());

        Properties props = model.getProperties();
        Assertions.assertEquals("route-service:1.0-SNAPSHOT", props.get("jkube.image.name"));
        Assertions.assertEquals("route-service:1.0-SNAPSHOT", props.get("jkube.container-image.name"));

        Service service = getService(rt);
        List<ServicePort> ports = service.getSpec().getPorts();
        Assertions.assertEquals("route-service", service.getMetadata().getName());
        Assertions.assertEquals(2, ports.size());
        Assertions.assertEquals("http", ports.get(0).getName());
        Assertions.assertEquals(80, ports.get(0).getPort());
        Assertions.assertEquals("http", ports.get(0).getTargetPort().getStrVal());
        Assertions.assertEquals("jolokia-port", ports.get(1).getName());
        Assertions.assertEquals(8779, ports.get(1).getPort());
        Assertions.assertEquals("jolokia", ports.get(1).getTargetPort().getStrVal());
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void shouldObserveByDefault(RuntimeType rt) throws Exception {
        KubernetesExport command = createCommand(new String[] { "classpath:route.yaml" },
                "--observe", "--gav=examples:route:1.0.0", "--runtime=" + rt.runtime());
        int exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Model model = readMavenModel();
        Assertions.assertEquals("examples", model.getGroupId());
        Assertions.assertEquals("route", model.getArtifactId());
        Assertions.assertEquals("1.0.0", model.getVersion());

        if (rt == RuntimeType.springBoot) {
            Assertions.assertTrue(
                    containsDependency(model.getDependencies(), "org.apache.camel.springboot",
                            "camel-observability-services-starter", null));
        } else if (rt == RuntimeType.quarkus) {
            Assertions.assertTrue(
                    containsDependency(model.getDependencies(), "org.apache.camel.quarkus",
                            "camel-quarkus-observability-services", null));
        }
    }

    @ParameterizedTest
    @MethodSource("runtimeProvider")
    public void ingressTrait(RuntimeType rt) throws Exception {
        KubernetesExport command
                = createCommand(new String[] { "classpath:route.yaml", "src/test/resources/application.properties", },
                        "--gav=examples:route:1.0.0", "--runtime=" + rt.runtime());
        int exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Assertions.assertTrue(hasIngress(rt));
    }

    @Test
    public void shouldGenerateSpringBootWarForSpringBoot4() throws Exception {
        assertSpringBootWarKubernetesProject(
                "4.2.0", "spring-boot-starter-webmvc",
                "mirror.gcr.io/library/tomcat:11.0-jdk21-temurin", null);
    }

    @Test
    public void shouldGenerateSpringBootWarForSpringBoot3() throws Exception {
        assertSpringBootWarKubernetesProject(
                "3.5.0", "spring-boot-starter-web",
                "mirror.gcr.io/library/tomcat:10.1-jdk21-temurin", "4.18.1");
    }

    @Test
    public void shouldRejectUnsupportedSpringBootVersionForWarPackaging() throws Exception {
        KubernetesExport command = createCommand(
                new String[] { "classpath:myapp\\route.yaml" },
                "--gav=examples:route:1.0.0",
                "--runtime=spring-boot",
                "--packaging=war",
                "--spring-boot-version=5.0.0");

        Assertions.assertEquals(1, command.doCall());
        Assertions.assertFalse(workingDir.toPath().resolve("pom.xml").toFile().exists());
    }

    private void assertSpringBootWarKubernetesProject(
            String springBootVersion, String expectedWebStarter, String expectedTomcatImage,
            String camelSpringBootVersion)
            throws Exception {

        String[] options = camelSpringBootVersion == null
                ? new String[] {
                        "--gav=examples:route:1.0.0",
                        "--runtime=spring-boot",
                        "--packaging=war",
                        "--spring-boot-version=" + springBootVersion,
                        "--observe=true"
                }
                : new String[] {
                        "--gav=examples:route:1.0.0",
                        "--runtime=spring-boot",
                        "--packaging=war",
                        "--spring-boot-version=" + springBootVersion,
                        "--camel-spring-boot-version=" + camelSpringBootVersion,
                        "--observe=true"
                };

        KubernetesExport command = createCommand(
                new String[] { "classpath:myapp\\route.yaml" }, options);

        int exit = command.doCall();
        Assertions.assertEquals(0, exit);

        Model model = readMavenModel();
        Assertions.assertEquals("war", model.getPackaging());

        // Verify Tomcat WAR image assembly and inherited startup command.
        String pomXml = Files.readString(workingDir.toPath().resolve("pom.xml"));

        Assertions.assertTrue(
                pomXml.contains(
                        "<targetDir>/usr/local/tomcat/webapps</targetDir>"),
                "WAR must be assembled into Tomcat webapps");

        Assertions.assertTrue(
                pomXml.contains("<destName>ROOT.war</destName>"),
                "WAR must be deployed as ROOT.war");

        Assertions.assertFalse(
                pomXml.contains("<entryPoint>"),
                "Tomcat base image entry point must not be overridden");

        Assertions.assertFalse(
                Files.exists(workingDir.toPath().resolve("src/main/scripts/run-java.sh")),
                "The Tomcat image must use its inherited startup command, not run-java.sh");

        Assertions.assertTrue(
                model.getDependencies().stream()
                        .anyMatch(d -> "org.springframework.boot".equals(d.getGroupId())
                                && expectedWebStarter.equals(d.getArtifactId())),
                "Expected dependency " + expectedWebStarter);

        var tomcatDependency = model.getDependencies().stream()
                .filter(d -> "org.springframework.boot".equals(d.getGroupId())
                        && "spring-boot-starter-tomcat".equals(d.getArtifactId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing spring-boot-starter-tomcat"));

        Assertions.assertEquals("provided", tomcatDependency.getScope());

        Assertions.assertTrue(
                model.getBuild().getPlugins().stream()
                        .anyMatch(p -> "maven-war-plugin".equals(p.getArtifactId())),
                "Missing maven-war-plugin");

        Properties props = model.getProperties();
        Assertions.assertEquals(expectedTomcatImage, props.getProperty("jkube.container-image.from"));
        Assertions.assertEquals("jib", props.getProperty("jkube.build.strategy"));
        Assertions.assertTrue(
                new ComparableVersion(props.getProperty("jkube.version"))
                        .compareTo(new ComparableVersion("1.20.0")) >= 0,
                "JKube 1.20.0 or newer is required for Spring Boot Actuator probes");

        Properties applicationProperties = getApplicationProperties(workingDir);
        Assertions.assertEquals(
                "/observe", applicationProperties.getProperty("management.endpoints.web.base-path"));
        Assertions.assertEquals(
                "true", applicationProperties.getProperty("management.endpoint.health.probes.enabled"));
        Assertions.assertNull(applicationProperties.getProperty("management.server.port"));

        Deployment deployment = getDeployment(RuntimeType.springBoot);
        var containers = deployment.getSpec().getTemplate().getSpec().getContainers();
        Assertions.assertEquals(1, containers.size());

        Container container = containers.get(0);
        Assertions.assertEquals("route", container.getName());
        Assertions.assertEquals(8080, container.getPorts().get(0).getContainerPort());

        // getDeployment() reads src/main/jkube/deployment.yml, which is the
        // base resource generated by Camel's TraitCatalog.
        // JKube adds the Spring Boot Actuator liveness and readiness probes
        // when the generated project's k8s:resource goal is executed.
    }

}
