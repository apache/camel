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

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Collectors;

import io.fabric8.kubernetes.api.model.Probe;
import io.fabric8.kubernetes.api.model.ProbeBuilder;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.kubernetes.traits.ContainerTrait;
import org.apache.camel.dsl.jbang.core.commands.kubernetes.traits.PrometheusTrait;
import org.apache.camel.dsl.jbang.core.commands.kubernetes.traits.TraitCatalog;
import org.apache.camel.dsl.jbang.core.commands.kubernetes.traits.TraitContext;
import org.apache.camel.dsl.jbang.core.commands.kubernetes.traits.TraitHelper;
import org.apache.camel.dsl.jbang.core.commands.kubernetes.traits.model.Container;
import org.apache.camel.dsl.jbang.core.commands.kubernetes.traits.model.Prometheus;
import org.apache.camel.dsl.jbang.core.commands.kubernetes.traits.model.Traits;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.run.RunPipeline;
import org.apache.camel.dsl.jbang.run.common.CatalogLoader;
import org.apache.camel.dsl.jbang.run.common.ExportHelper;
import org.apache.camel.dsl.jbang.run.common.MavenResolver;
import org.apache.camel.dsl.jbang.run.common.Printer;
import org.apache.camel.dsl.jbang.run.common.RuntimeType;
import org.apache.camel.dsl.jbang.run.common.RuntimeUtil;
import org.apache.camel.dsl.jbang.run.common.Source;
import org.apache.camel.dsl.jbang.run.common.SourceHelper;
import org.apache.camel.dsl.jbang.run.common.TomcatVersionHelper;
import org.apache.camel.dsl.jbang.run.export.ExportContext;
import org.apache.camel.dsl.jbang.run.export.ProjectExporter;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.util.CamelCaseOrderedProperties;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.StringHelper;

/**
 * Exports a project as a Maven project that contains a Kubernetes deployment manifest, as
 * {@code camel kubernetes export} does: the project of the runtime is exported by {@link ProjectExporter}, with the
 * Kubernetes configuration of the request (the image, the traits, the health and metrics ports), and the manifests of
 * the traits are written to {@code src/main/jkube} of the project.
 *
 * <pre>
 * KubernetesExportRequest request = new KubernetesExportRequest();
 * request.files.add("hello.camel.yaml");
 * request.runtime = RuntimeType.quarkus;
 * request.exportDir = "target/hello";
 * request.clusterType = "minikube";
 * int exit = new KubernetesExporter().export(request);
 * </pre>
 *
 * @since 4.25
 */
public class KubernetesExporter {

    // jkube uses the liveness and readiness groups of Spring Boot for the probes, and these know nothing about Camel
    // by default: a pod with a route that is down would be ready
    private static final String SPRING_BOOT_LIVENESS_GROUP
            = "management.endpoint.health.group.liveness.include=livenessState,camelLivenessState";
    private static final String SPRING_BOOT_READINESS_GROUP
            = "management.endpoint.health.group.readiness.include=readinessState,camelReadinessState";

    private static final String SRC_MAIN_RESOURCES = "/src/main/resources/";
    private static final List<String> IMAGE_BUILDERS = List.of("docker", "jib");
    private static final String ANNOTATION_TRAIT_PREFIX = "trait.camel.apache.org/";
    private static final String PROPERTIES_TRAIT_PREFIX = "camel.jbang.trait.";

    private final ExportContext context;

    public KubernetesExporter() {
        this(new ExportContext());
    }

    public KubernetesExporter(ExportContext context) {
        this.context = context;
    }

    public ExportContext getContext() {
        return context;
    }

    /**
     * Exports the project: {@link #prepare(KubernetesExportRequest) prepares} the request, and {@link Prepared#export()
     * exports} it.
     *
     * @param  request the request, which is completed by the preparation
     * @return         0 when the project was exported, or the exit code of the failure
     */
    public int export(KubernetesExportRequest request) throws Exception {
        Prepared prepared = prepare(request);
        if (prepared.getExitCode() != 0) {
            return prepared.getExitCode();
        }
        return prepared.export();
    }

    /**
     * Prepares the export: the Kubernetes configuration of the request (the image, the traits, the build properties for
     * JKube, the health and metrics ports) is set on the request, and the request is
     * {@link ProjectExporter#prepare(org.apache.camel.dsl.jbang.run.export.ExportRequest) prepared} with the options of
     * application.properties and the profile. The caller can complete the request before it {@link Prepared#export()
     * exports} it: {@code camel kubernetes export} sets what its system properties configure.
     *
     * @param  request the request, which is completed
     * @return         the prepared export, with an exit code that is not 0 when the request cannot be exported
     */
    public Prepared prepare(KubernetesExportRequest request) throws Exception {
        Printer printer = printer(request);
        // the lists of the request are completed below: copies, so a request that is exported again (such as by
        // camel kubernetes run in dev mode) does not have the additions of the previous export
        request.files = new ArrayList<>(request.files);
        request.dependencies = new ArrayList<>(request.dependencies);
        request.buildProperties = new ArrayList<>(request.buildProperties);

        if (request.runtime == null) {
            request.runtime = RuntimeType.quarkus;
        }

        String packagingError = request.packagingError();
        if (packagingError != null) {
            printer.printErr(packagingError);
            return new Prepared(1);
        }

        String usageError = Optional.ofNullable(imageBuilderError(request.imageBuilder))
                .orElseGet(() -> traitsError(request.traits, request.annotations));
        if (usageError != null) {
            printer.printErr(usageError);
            return new Prepared(CliExitCode.USAGE);
        }

        if (request.isWarPackaging() && !TomcatVersionHelper.supportsSpringBootVersion(request.springBootVersion)) {
            printer.printErr(
                    "Spring Boot WAR export supports Spring Boot 3.x with Tomcat 10.1 "
                             + "and Spring Boot 4.x with Tomcat 11. Unsupported Spring Boot version: "
                             + request.springBootVersion);
            return new Prepared(1);
        }

        // special if user type: camel run . or camel run dirName
        if (request.files.size() == 1) {
            String name = FileUtil.stripTrailingSeparator(request.files.get(0));
            if (getScheme(name) == null) {
                Path first = Path.of(name);
                if (Files.isDirectory(first)) {
                    request.baseDir = first;
                    ExportHelper.dirToFiles(name, request.files);
                }
            }
        }
        if (request.baseDir == null) {
            request.baseDir = Paths.get(".");
        }
        // Kubernetes export reads profile properties for traits before ProjectExporter prepares the project.
        ProjectExporter.configureProfile(request, request.baseDir);
        if (request.files.isEmpty()
                && !ProjectExporter.hasRoutesIncludePattern(request.baseDir, request.profile)) {
            // without files, the files of the directory are exported, unless application.properties names the routes
            ExportHelper.dirToFiles(request.baseDir.toString(), request.files);
        }

        printer.println("Exporting application ...");

        // Resolve image group and registry
        String resolvedImageGroup = resolveImageGroup(request);
        String resolvedImageRegistry = resolveImageRegistry(request);

        if (resolvedImageRegistry != null) {
            request.buildProperties.add("jkube.container-image.registry=%s".formatted(resolvedImageRegistry));
            if (request.imagePush) {
                request.buildProperties.add("jkube.docker.push.registry=%s".formatted(resolvedImageRegistry));
            }

            // [TODO] jkube config for insecure registries?
            var allowInsecure = resolvedImageRegistry.startsWith("localhost");
            if (allowInsecure && "jib".equals(request.imageBuilder)) {
                request.buildProperties.add("jib.allowInsecureRegistries=true");
            }
        }

        MavenResolver mavenResolver = request.mavenResolver;
        final CamelCatalog catalog;
        if (request.runtime == RuntimeType.quarkus) {
            MavenGav camelQuarkusBom = request.quarkusPlatform
                    .resolve(
                            request.camelVersion,
                            mavenResolver.downloader()::resolveArtifact,
                            mavenResolver.download(),
                            mavenResolver.fresh())
                    .quarkusCamelBom();
            catalog = CatalogLoader.loadQuarkusCatalog(camelQuarkusBom, mavenResolver.downloader()::resolveArtifact);
        } else if (request.runtime == RuntimeType.springBoot) {
            catalog = CatalogLoader.loadSpringBootCatalog(mavenResolver.repos(), request.camelSpringBootVersion,
                    mavenResolver.download());
        } else if (request.runtime == RuntimeType.main) {
            catalog = CatalogLoader.loadCatalog(mavenResolver.repos(), request.camelVersion, mavenResolver.download());
        } else {
            throw new IllegalArgumentException("Unsupported runtime: " + request.runtime);
        }

        List<Source> sources;
        try {
            if (!request.isWarPackaging() && !request.files.contains(RunPipeline.RUN_JAVA_SH)) {
                request.files.add(RunPipeline.RUN_JAVA_SH);
            }
            sources = SourceHelper.resolveSources(request.files);
        } catch (Exception e) {
            printer.printf("Project export failed: %s - %s%n", e.getMessage(),
                    Optional.ofNullable(e.getCause()).map(Throwable::getMessage).orElse("unknown reason"));
            return new Prepared(1);
        }

        String projectName = projectName(request);
        TraitContext traitContext = new TraitContext(projectName, projectVersion(request), printer, catalog, sources);

        // Add annotations to TraitContext
        //
        String[] annotations = Optional.ofNullable(request.annotations).orElse(new String[0]);
        traitContext.addAnnotations(Arrays.stream(annotations)
                .map(item -> item.split("=", 2))
                .filter(parts -> parts.length == 2)
                .collect(Collectors.toMap(parts -> parts[0], parts -> parts[1])));

        // Add labels to TraitContext
        //
        // Generated by jkube
        // app.kubernetes.io/name
        // app.kubernetes.io/version
        //
        traitContext.addLabel("app.kubernetes.io/runtime", "camel");
        if (request.observe) {
            // Add the default label for camel dashboard to pick up the camel application
            traitContext.addLabel("camel.apache.org/app", traitContext.getName());
        }
        if (request.labels != null) {
            traitContext.addLabels(Arrays.stream(request.labels)
                    .map(item -> item.split("=", 2))
                    .filter(parts -> parts.length == 2)
                    .collect(Collectors.toMap(parts -> parts[0], parts -> parts[1])));
        }

        if (request.clusterType != null) {
            traitContext.setClusterType(ClusterType.valueOf(request.clusterType.toUpperCase()));
        }

        if (request.serviceAccount != null) {
            traitContext.setServiceAccount(request.serviceAccount);
        }

        // the traits of application.properties, with those of application-{profile}.properties over them: with a
        // profile, the traits of application.properties were left out (CAMEL-26934)
        String[] defaultTraits = null;
        for (String f : request.files) {
            String name = FileUtil.stripPath(f);
            if ("application.properties".equals(name)) {
                defaultTraits = extractPropertiesTraits(request.baseDir.resolve(f));
            }
        }
        String[] profileTraits = request.profile != null
                ? extractPropertiesTraits(request.baseDir.resolve("application-" + request.profile + ".properties")) : null;
        String propertiesTraitsError = TraitHelper.traitsError(PROPERTIES_TRAIT_PREFIX, profileTraits);
        if (propertiesTraitsError == null) {
            propertiesTraitsError = TraitHelper.traitsError(PROPERTIES_TRAIT_PREFIX, defaultTraits);
        }
        if (propertiesTraitsError != null) {
            printer.printErr(propertiesTraitsError);
            return new Prepared(CliExitCode.USAGE);
        }
        var applicationProfileProperties = TraitHelper.mergeTraits(profileTraits, defaultTraits);

        Traits traitsSpec = traitsSpec(request, applicationProfileProperties);

        // Map properties to env variables (where needed)
        var propsMap = ExportHelper.propertiesMap(printer, applicationProfileProperties, request.applicationProperties);
        if (propsMap.containsKey("ssl.truststore.certificates")) {
            addEnvVar(request, "SSL_TRUSTSTORE_CERTIFICATES", propsMap.get("ssl.truststore.certificates"));
        }

        TraitHelper.configureMountTrait(traitsSpec, request.configs, request.resources, request.volumes);
        if (request.openapi != null && request.openapi.startsWith("configmap:")) {
            TraitHelper.configureOpenApiSpec(traitsSpec, request.openapi);
            // Remove OpenAPI spec option to avoid duplicate handling by the export of the project
            request.openapi = null;
        }
        TraitHelper.configureContainerImage(traitsSpec, request.image,
                resolvedImageRegistry, resolvedImageGroup, projectName, projectVersion(request), request.buildProperties);
        TraitHelper.configureEnvVars(traitsSpec, request.envVars);

        request.buildProperties.add("jkube.skip.push=%b".formatted(!request.imagePush));

        if (ClusterType.OPENSHIFT.isEqualTo(request.clusterType)) {
            // Displays the Camel logo as part the deployment
            traitContext.addLabel("app.openshift.io/runtime", "camel");

            if (!"docker".equals(request.imageBuilder)) {
                printer.printf("OpenShift forcing --image-builder=docker%n");
                request.imageBuilder = "docker";
            }
            // the deployment trait already generates the src/main/jkube/deployment.yml
            // but we also have to set in the jkube to generate Deployment instead of DeploymentConfig
            request.buildProperties.add("jkube.build.switchToDeployment=true");
            request.buildProperties.add("jkube.maven.plugin=%s".formatted("openshift-maven-plugin"));
        } else {
            request.buildProperties.add("jkube.maven.plugin=%s".formatted("kubernetes-maven-plugin"));
        }

        if (request.baseImage == null) {
            if (request.isWarPackaging()) {
                request.baseImage = TomcatVersionHelper.defaultBaseImage(request.springBootVersion, request.javaVersion);
            } else {
                // use default base image with java version
                request.baseImage = "mirror.gcr.io/library/eclipse-temurin:%s".formatted(request.javaVersion);
            }
        }

        if (request.registryMirror != null) {
            request.baseImage = "%s/%s".formatted(request.registryMirror, request.baseImage);
        }

        request.buildProperties.add("jkube.container-image.from=%s".formatted(request.baseImage));
        request.buildProperties.add("jkube.build.strategy=%s".formatted(request.imageBuilder));

        if ("jib".equals(request.imageBuilder)) {
            request.buildProperties.add("jkube.container-image.nocache=true");
            request.buildProperties.add("jib.disableUpdateChecks=true");
        }

        if (request.imagePlatforms != null) {
            request.buildProperties.add("jkube.container-image.platforms=%s".formatted(
                    Arrays.stream(request.imagePlatforms).distinct().collect(Collectors.joining(","))));
        }

        // Runtime specific for Main
        if (request.runtime == RuntimeType.main) {
            request.dependencies.addAll(List.of("org.apache.camel:camel-health", "org.apache.camel:camel-platform-http-main"));
        }

        Path settingsPath = request.workDir.resolve(ExportHelper.RUN_SETTINGS_FILE);
        var jkubeVersion = ExportHelper.jkubeMavenPluginVersion(settingsPath,
                ExportHelper.mapBuildProperties(request.buildProperties));
        // the options of the management server that the user has set (runtime=main)
        Properties managementOptions
                = request.runtime == RuntimeType.main ? managementOptions(request) : new CamelCaseOrderedProperties();
        var managementPort = request.runtime == RuntimeType.main
                ? portNumber(managementOptions.getProperty("camel.management.port",
                        String.valueOf(request.managementPort)))
                : ExportHelper.httpManagementPort(settingsPath);
        request.buildProperties.add("jkube.version=%s".formatted(jkubeVersion));

        boolean cronJobEnabled = traitsSpec.getCronjob() != null
                && Boolean.TRUE.equals(traitsSpec.getCronjob().getEnabled());
        if (cronJobEnabled) {
            // set this property to allow the JVM to finish quickly once there are no more exchange messages
            // important for cronjobs so that the jvm can end quickly
            addToApplicationProperties(request,
                    "camel.main.duration-max-idle-seconds=" + traitsSpec.getCronjob().getDurationMaxIdleSeconds());
        } else {
            setContainerHealthPaths(request, managementPort, managementOptions);
        }
        setMetricsPort(request, traitsSpec, managementPort);

        // the options of application.properties and the profile
        Path baseDir;
        try {
            baseDir = new ProjectExporter(context).prepare(request);
        } catch (FileNotFoundException ex) {
            // as ProjectExporter.export: the plain message on stderr, and exit 66
            context.getPrinter().printErr(ex.getMessage());
            printer.println("Project export failed");
            return new Prepared(RunPipeline.FILE_NOT_FOUND);
        }

        return new Prepared(request, baseDir, traitsSpec, traitContext);
    }

    /**
     * The name of the project, as a Kubernetes name: the given name, else the image without its tag, else the name of
     * {@link ProjectExporter#projectName(String, String, List)}.
     */
    public static String projectName(KubernetesExportRequest request) {
        if (request.name != null) {
            return KubernetesHelper.sanitize(request.name);
        }
        if (request.image != null) {
            return KubernetesHelper.sanitize(KubernetesHelper.imageWithoutTag(request.image));
        }
        // no name and no image here
        return KubernetesHelper.sanitize(ProjectExporter.projectName(null, request.gav, request.files));
    }

    /**
     * The version of the project: the tag of the image, else the version of
     * {@link ProjectExporter#projectVersion(String)}.
     */
    public static String projectVersion(KubernetesExportRequest request) {
        if (request.image != null) {
            String tag = KubernetesHelper.imageTag(request.image);
            if (tag != null) {
                return tag;
            }
        }
        return ProjectExporter.projectVersion(request.gav);
    }

    /**
     * A prepared Kubernetes export, which can be {@link #export() exported}.
     */
    public final class Prepared {

        private final int exitCode;
        private final KubernetesExportRequest request;
        private final Path baseDir;
        private final Traits traitsSpec;
        private final TraitContext traitContext;

        private Prepared(int exitCode) {
            this.exitCode = exitCode;
            this.request = null;
            this.baseDir = null;
            this.traitsSpec = null;
            this.traitContext = null;
        }

        private Prepared(KubernetesExportRequest request, Path baseDir, Traits traitsSpec, TraitContext traitContext) {
            this.exitCode = 0;
            this.request = request;
            this.baseDir = baseDir;
            this.traitsSpec = traitsSpec;
            this.traitContext = traitContext;
        }

        /**
         * 0 when the request can be exported, else the exit code of the failure, which has been printed.
         */
        public int getExitCode() {
            return exitCode;
        }

        /**
         * The base directory of the files to export.
         */
        public Path getBaseDir() {
            return baseDir;
        }

        /**
         * The prepared request.
         */
        public KubernetesExportRequest getRequest() {
            return request;
        }

        /**
         * Exports the project of the runtime, and writes the manifests of the traits to {@code src/main/jkube} of the
         * project.
         *
         * @return 0 when the project was exported, or the exit code of the failure
         */
        public int export() throws Exception {
            if (exitCode != 0) {
                throw new IllegalStateException("The export was not prepared: exit code " + exitCode);
            }
            Printer printer = printer(request);
            int exit = exportProject(request, baseDir);
            if (exit != 0) {
                printer.println("Project export failed");
                return exit;
            }

            // Post export processing
            if (request.profileDefaulted && !request.quiet) {
                printer.println("The exported project uses the prod profile. To develop with it, set "
                                + "CAMEL_MAIN_PROFILE=dev or -Dcamel.main.profile=dev.");
            }
            printer.println("Building Kubernetes manifest ...");

            new TraitCatalog().apply(traitsSpec, traitContext, request.clusterType, request.runtime);
            if (RuntimeType.main == request.runtime) {
                addMainHealthProbes(traitContext,
                        Paths.get(request.exportDir, "src/main/resources", "application.properties"));
            }

            // Dump each fragment to its respective kind
            var kubeFragments = traitContext.buildItems().stream().map(KubernetesHelper::toJsonMap).toList();
            for (var map : kubeFragments) {
                var ymlFragment = KubernetesHelper.dumpYaml(map);
                var kind = map.get("kind").toString().toLowerCase();
                ExportHelper.safeCopy(new ByteArrayInputStream(ymlFragment.getBytes(StandardCharsets.UTF_8)),
                        Paths.get(request.exportDir, "src/main/jkube", kind + ".yml"));
            }

            traitContext.doWithConfigurationResources((fileName, content) -> {
                try {
                    Path targetPath = Paths.get(request.exportDir, "src/main/resources", fileName);
                    if (Files.exists(targetPath)) {
                        Files.writeString(targetPath, "%n%s".formatted(content), StandardOpenOption.APPEND);
                    } else {
                        ExportHelper.safeCopy(new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)),
                                targetPath);
                    }
                } catch (Exception e) {
                    printer.printf("Failed to create configuration resource %s - %s%n",
                            request.exportDir + SRC_MAIN_RESOURCES + fileName, e.getMessage());
                }
            });

            printer.println("Project export successful!");

            return 0;
        }
    }

    /**
     * Exports the project of the runtime with the pom template of a Kubernetes export.
     */
    private int exportProject(KubernetesExportRequest request, Path baseDir) throws Exception {
        if (request.runtime == null) {
            context.getPrinter().printErr("The runtime option must be specified");
            return 1;
        }

        if (request.gav == null) {
            String pn = projectName(request);
            if (pn == null) {
                context.getPrinter().printErr("Failed to resolve project name: Please provide --name, --gav or source file");
                return 1;
            }
            request.gav = "org.example.project:%s:%s".formatted(pn, projectVersion(request));
        }

        if (request.runtime == RuntimeType.quarkus) {
            request.pomTemplateName = "quarkus-kubernetes-pom.ftl";
        }
        if (request.runtime == RuntimeType.springBoot) {
            request.pomTemplateName = "spring-boot-kubernetes-pom.ftl";
        }
        if (request.runtime == RuntimeType.main) {
            request.pomTemplateName = "main-kubernetes-pom.ftl";
        }
        return new ProjectExporter(context).export(baseDir, request);
    }

    private Printer printer(KubernetesExportRequest request) {
        Printer printer = context.getPrinter();
        return request.quiet ? new Printer.QuietPrinter(printer) : printer;
    }

    /**
     * The error of an image builder that is not supported, or null: the image is built with docker or jib (on OpenShift
     * always with docker).
     */
    static String imageBuilderError(String imageBuilder) {
        if (imageBuilder == null || IMAGE_BUILDERS.contains(imageBuilder)) {
            return null;
        }
        return "Unsupported image builder: %s (supported: %s). On OpenShift the image is always built with docker."
                .formatted(imageBuilder, String.join(", ", IMAGE_BUILDERS));
    }

    /**
     * The error of a trait of --trait or of a trait annotation that is not an option of a trait, or null.
     */
    static String traitsError(String[] traits, String[] annotations) {
        return Optional.ofNullable(TraitHelper.traitsError("--trait ", traits))
                .orElseGet(() -> TraitHelper.traitsError("--annotation " + ANNOTATION_TRAIT_PREFIX,
                        TraitHelper.extractTraitsFromAnnotations(annotations)));
    }

    private static Traits traitsSpec(KubernetesExportRequest request, String[] applicationProfileProperties) {
        var annotationsTraits = TraitHelper.extractTraitsFromAnnotations(request.annotations);
        // not the application properties of --property: a property such as container.name=foo is no trait (CAMEL-28928)
        var allTraits = TraitHelper.mergeTraits(request.traits, annotationsTraits, applicationProfileProperties);

        if (allTraits.length > 0) {
            return TraitHelper.parseTraits(allTraits);
        }
        return new Traits();
    }

    private static String getScheme(String name) {
        int pos = name.indexOf(":");
        if (pos > 1) {
            return name.substring(0, pos);
        }
        return null;
    }

    private static void addEnvVar(KubernetesExportRequest request, String key, String value) {
        var envList = new ArrayList<>(Arrays.asList(Optional.ofNullable(request.envVars).orElse(new String[0])));
        var envEntry = "%s=%s".formatted(key, value);
        if (!envList.contains(envEntry)) {
            envList.add(envEntry);
            request.envVars = envList.toArray(new String[0]);
        }
    }

    private static String resolveImageGroup(KubernetesExportRequest request) {
        if (request.image != null) {
            String[] parts = request.image.split("/");
            if (parts.length == 3) {
                return parts[1];
            } else if (parts.length > 1) {
                return parts[0];
            }
            return request.imageGroup;
        }
        return request.imageGroup;
    }

    private static String resolveImageRegistry(KubernetesExportRequest request) {
        if (request.image != null) {
            String[] parts = request.image.split("/");
            String extracted = parts.length == 3 ? parts[0] : request.imageRegistry;
            if (extracted != null) {
                return extracted;
            }
        }

        String imageRegistry = request.imageRegistry;
        if (imageRegistry != null) {
            if (imageRegistry.equals("kind") || imageRegistry.equals("kind-registry")) {
                return "localhost:5001";
            } else if (imageRegistry.equals("minikube") || imageRegistry.equals("minikube-registry")) {
                return "localhost:5000";
            } else {
                return imageRegistry;
            }
        }

        if (ClusterType.KIND.isEqualTo(request.clusterType)) {
            return "localhost:5001";
        } else if (ClusterType.MINIKUBE.isEqualTo(request.clusterType)) {
            return "localhost:5000";
        } else if (ClusterType.OPENSHIFT.isEqualTo(request.clusterType)) {
            return "image-registry.openshift-image-registry.svc:5000";
        }

        return null;
    }

    /**
     * The port the prometheus trait scrapes, when not given: the management port of camel-observability-services, or
     * the port of the application for a WAR, which serves the management endpoints on it.
     */
    private static void setMetricsPort(KubernetesExportRequest request, Traits traitsSpec, int managementPort) {
        Prometheus prometheus = traitsSpec.getPrometheus();
        if (prometheus == null || prometheus.getContainerPort() != null) {
            return;
        }
        long port = managementPort > 0 ? managementPort : PrometheusTrait.DEFAULT_METRICS_PORT;
        if (RuntimeType.springBoot == request.runtime && request.isWarPackaging()) {
            port = Optional.ofNullable(traitsSpec.getContainer())
                    .map(Container::getPort)
                    .orElse((long) ContainerTrait.DEFAULT_CONTAINER_PORT);
        }
        prometheus.setContainerPort(port);
    }

    private static void setContainerHealthPaths(
            KubernetesExportRequest request, int port, Properties managementOptions) {
        // the camel-observability-services artifact is added as dependency if observe=true in run command
        // it renames the container health base path to /observe, so this has to be in the container health probes http path
        // jkube adds the probes for the quarkus and sb runtimes, and addMainHealthProbes for runtime=main
        String probePort = port > 0 ? "" + port : "9876";
        if (RuntimeType.quarkus == request.runtime) {
            // jkube reads quarkus properties to set the container health probes path
            request.buildProperties.add("jkube.enricher.jkube-healthcheck-quarkus.port=" + probePort);
            request.buildProperties.add("quarkus.smallrye-health.root-path=/observe/health");
            addToApplicationProperties(request, "quarkus.management.port=" + probePort);
        } else if (RuntimeType.springBoot == request.runtime && request.isWarPackaging()) {
            // The WAR runs inside the external Tomcat image. Keep the management endpoints
            // on the same port as the application; a separate Boot management server would
            // require another embedded servlet container.
            addToApplicationProperties(request, "management.endpoints.web.base-path=/observe",
                    "management.endpoint.health.probes.enabled=true",
                    SPRING_BOOT_LIVENESS_GROUP,
                    SPRING_BOOT_READINESS_GROUP);
        } else if (RuntimeType.springBoot == request.runtime) {
            // jkube reads spring-boot properties to set the kubernetes container health probes path
            // in this case, jkube reads from the application.properties and not from the build properties in pom.xml
            addToApplicationProperties(request, "management.endpoints.web.base-path=/observe",
                    "management.server.port=" + probePort,
                    // jkube inspects this property to enable the readiness/liveness probes
                    "management.endpoint.health.probes.enabled=true",
                    SPRING_BOOT_LIVENESS_GROUP,
                    SPRING_BOOT_READINESS_GROUP);
        } else if (RuntimeType.main == request.runtime) {
            // the management server serves the health checks, unless the user has turned them off
            Map<String, String> defaults = new LinkedHashMap<>();
            defaults.put("camel.management.enabled", "true");
            defaults.put("camel.management.healthCheckEnabled", "true");
            defaults.put("camel.management.port", probePort);
            addToApplicationProperties(request, defaults.entrySet().stream()
                    .filter(e -> !managementOptions.containsKey(e.getKey()))
                    .map(e -> e.getKey() + "=" + e.getValue())
                    .toArray(String[]::new));
        }
    }

    /**
     * The camel.management options that the user has set, with their names in camelCase: with --property, or in the
     * application.properties and the one of the profile.
     */
    private static Properties managementOptions(KubernetesExportRequest request) throws IOException {
        Properties all = new CamelCaseOrderedProperties();
        String file = request.files.stream().filter(f -> "application.properties".equals(FileUtil.stripPath(f)))
                .findFirst().orElse("application.properties");
        for (String name : Arrays.asList(file,
                request.profile != null ? "application-" + request.profile + ".properties" : null)) {
            if (name != null && Files.isRegularFile(request.baseDir.resolve(name))) {
                putManagementOptions(all, request.baseDir.resolve(name));
            }
        }
        if (request.applicationProperties != null) {
            for (String option : request.applicationProperties) {
                putManagementOption(all, StringHelper.before(option, "="), StringHelper.after(option, "="));
            }
        }
        return all;
    }

    /**
     * The port, or -1 when there is none or it is not a number, such as a property placeholder.
     */
    private static int portNumber(String port) {
        try {
            return port != null ? Integer.parseInt(port.trim()) : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static void putManagementOptions(Properties all, Path file) throws IOException {
        Properties prop = new CamelCaseOrderedProperties();
        RuntimeUtil.loadProperties(prop, file);
        for (String key : prop.stringPropertyNames()) {
            putManagementOption(all, key, prop.getProperty(key));
        }
    }

    private static void putManagementOption(Properties all, String key, String value) {
        if (key != null && value != null && key.trim().startsWith("camel.management.")) {
            all.put(StringHelper.dashToCamelCase(key.trim()), value.trim());
        }
    }

    /**
     * Adds the startup, liveness and readiness probes to the container of the Deployment with runtime=main, which jkube
     * has no health check enricher for. The port and the path are those of the exported application.properties, and
     * there are no probes when the application does not serve the health checks on the management port, such as when
     * they are turned off. A CronJob and a Knative service get no probes.
     */
    private static void addMainHealthProbes(TraitContext traitContext, Path applicationProperties) throws IOException {
        Properties prop = new CamelCaseOrderedProperties();
        if (Files.exists(applicationProperties)) {
            RuntimeUtil.loadProperties(prop, applicationProperties);
        }
        if (!Boolean.parseBoolean(prop.getProperty("camel.management.enabled"))
                || !Boolean.parseBoolean(prop.getProperty("camel.management.healthCheckEnabled"))) {
            return;
        }
        int port = portNumber(prop.getProperty("camel.management.port"));
        if (port <= 0) {
            // a property placeholder has its value only when the application runs
            return;
        }
        String path = prop.getProperty("camel.management.healthPath", "/observe/health");

        // liveness is down until Camel has started: the startup probe gives it up to 2 minutes
        Probe startup = healthProbe(path + "/live", port).withPeriodSeconds(2).withFailureThreshold(60).build();
        Probe liveness = healthProbe(path + "/live", port).build();
        Probe readiness = healthProbe(path + "/ready", port).withPeriodSeconds(5).build();
        traitContext.doWithDeployments(d -> {
            if (!d.buildSpec().getTemplate().getSpec().getContainers().isEmpty()) {
                d.editSpec().editTemplate().editSpec().editFirstContainer()
                        .withStartupProbe(startup)
                        .withLivenessProbe(liveness)
                        .withReadinessProbe(readiness)
                        .endContainer().endSpec().endTemplate().endSpec();
            }
        });
    }

    private static ProbeBuilder healthProbe(String path, int port) {
        return new ProbeBuilder().withNewHttpGet().withPath(path).withNewPort(port).endHttpGet();
    }

    /**
     * Adds the lines before the application properties of the request.
     */
    private static void addToApplicationProperties(KubernetesExportRequest request, String... lines) {
        List<String> newProps = new ArrayList<>(Arrays.asList(lines));
        if (request.applicationProperties != null) {
            newProps.addAll(Arrays.asList(request.applicationProperties));
        }
        request.applicationProperties = newProps.toArray(new String[0]);
    }

    private static String[] extractPropertiesTraits(Path path) throws Exception {
        if (Files.exists(path)) {
            Properties prop = new CamelCaseOrderedProperties();
            RuntimeUtil.loadProperties(prop, path);
            return TraitHelper.extractTraitsFromProperties(prop);
        }
        return null;
    }
}
