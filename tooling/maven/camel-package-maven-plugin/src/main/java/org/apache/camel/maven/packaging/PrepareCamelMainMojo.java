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
package org.apache.camel.maven.packaging;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import javax.inject.Inject;

import org.apache.camel.spi.Metadata;
import org.apache.camel.tooling.model.JsonMapper;
import org.apache.camel.tooling.model.MainModel;
import org.apache.camel.tooling.model.MainModel.MainGroupModel;
import org.apache.camel.tooling.util.JavaSourceFile;
import org.apache.camel.tooling.util.JavadocHelper;
import org.apache.camel.tooling.util.PackageHelper;
import org.apache.camel.tooling.util.Strings;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.MavenProjectHelper;
import org.codehaus.plexus.build.BuildContext;

/**
 * Prepares camel-main by generating Camel Main configuration metadata for tooling support.
 */
@Mojo(name = "prepare-main-doc", defaultPhase = LifecyclePhase.PROCESS_CLASSES, threadSafe = true,
      requiresDependencyResolution = ResolutionScope.COMPILE)
public class PrepareCamelMainMojo extends AbstractGeneratorMojo {

    // the configurations in camel-api that are Camel Main options, with the prefix of their names
    private static final Map<String, String> CAMEL_API_CONFIGURATIONS = new LinkedHashMap<>();

    static {
        CAMEL_API_CONFIGURATIONS.put("src/main/java/org/apache/camel/spi/RestConfiguration.java", "camel.rest.");
        CAMEL_API_CONFIGURATIONS.put("src/main/java/org/apache/camel/vault/AwsVaultConfiguration.java", "camel.vault.aws.");
        CAMEL_API_CONFIGURATIONS.put("src/main/java/org/apache/camel/vault/GcpVaultConfiguration.java", "camel.vault.gcp.");
        CAMEL_API_CONFIGURATIONS.put("src/main/java/org/apache/camel/vault/AzureVaultConfiguration.java", "camel.vault.azure.");
        CAMEL_API_CONFIGURATIONS.put("src/main/java/org/apache/camel/vault/KubernetesVaultConfiguration.java",
                "camel.vault.kubernetes.");
        CAMEL_API_CONFIGURATIONS.put("src/main/java/org/apache/camel/vault/SpringCloudConfigConfiguration.java",
                "camel.vault.springConfig.");
        CAMEL_API_CONFIGURATIONS.put("src/main/java/org/apache/camel/vault/KubernetesConfigMapVaultConfiguration.java",
                "camel.vault.kubernetescm.");
        CAMEL_API_CONFIGURATIONS.put("src/main/java/org/apache/camel/vault/HashicorpVaultConfiguration.java",
                "camel.vault.hashicorp.");
        CAMEL_API_CONFIGURATIONS.put("src/main/java/org/apache/camel/vault/IBMSecretsManagerVaultConfiguration.java",
                "camel.vault.ibm.");
        CAMEL_API_CONFIGURATIONS.put("src/main/java/org/apache/camel/vault/CyberArkVaultConfiguration.java",
                "camel.vault.cyberark.");
        CAMEL_API_CONFIGURATIONS.put("src/main/java/org/apache/camel/vault/SqlVaultConfiguration.java", "camel.vault.sql.");
    }

    /**
     * The output directory for the generated spring boot tooling files
     */
    @Parameter(defaultValue = "${project.basedir}/src/main/doc")
    protected File outFolder;
    /**
     * Whether the build fails when an option takes its description from the Javadoc of its setter instead of the
     * description of the {@code @Metadata} of its field (CAMEL-28308). On by default. Strict mode also writes the
     * Javadoc.
     */
    @Parameter(property = OptionDocsReport.STRICT_PROPERTY, defaultValue = "true")
    protected boolean optionDocsStrict;
    /**
     * Whether to list each option that takes its description from Javadoc, and those whose annotation and Javadoc have
     * different texts (CAMEL-28308).
     */
    @Parameter(property = OptionDocsReport.REPORT_PROPERTY, defaultValue = "false")
    protected boolean optionDocsReport;
    /**
     * Whether to write the description of each option, as its {@code @Metadata} has it, into the Javadoc of its setter
     * and its {@code withXxx} method (CAMEL-28308). Strict mode turns this on too.
     */
    @Parameter(property = OptionDocsReport.JAVADOC_PROPERTY, defaultValue = "false")
    protected boolean optionDocsJavadoc;

    // where the descriptions of the options come from, and the Javadoc to write from them (CAMEL-28308)
    private final OptionDocsReport optionDocs = new OptionDocsReport();
    private final OptionJavadocWriter optionJavadoc = new OptionJavadocWriter();

    @Inject
    public PrepareCamelMainMojo(MavenProjectHelper projectHelper, BuildContext buildContext) {
        super(projectHelper, buildContext);
    }

    /**
     * Parses the Camel Main configuration java source file.
     */
    public static List<MainModel.MainOptionModel> parseConfigurationSource(String fileName) throws IOException {
        return parseConfigurationSource(new File(fileName));
    }

    /**
     * Parses the Camel Main configuration java source file.
     */
    public static List<MainModel.MainOptionModel> parseConfigurationSource(File file) throws IOException {
        return parseConfigurationSource(file, null, null, false, null);
    }

    /**
     * Parses the Camel Main configuration java source file.
     *
     * @param file    the source file
     * @param classes loads the compiled class of the source, to read the {@code @Metadata} of its fields, or
     *                {@code null} to read it from the source (where a description must be one string literal)
     * @param report  records where the descriptions come from, or {@code null}
     * @param compare whether to record the options whose annotation and Javadoc have different texts
     * @param javadoc records the Javadoc to write from the descriptions of the annotations, or {@code null}
     */
    public static List<MainModel.MainOptionModel> parseConfigurationSource(
            File file, Function<String, Class<?>> classes, OptionDocsReport report, boolean compare,
            OptionJavadocWriter javadoc)
            throws IOException {
        final List<MainModel.MainOptionModel> answer = new ArrayList<>();

        JavaSourceFile.JavaType clazz = JavaSourceFile.parse(file.toPath()).getMainType();
        List<JavaSourceFile.JavaField> fields = clazz.getFields();
        // filter out final or static fields
        fields = fields.stream().filter(f -> !f.isFinal() && !f.isStatic()).collect(Collectors.toList());
        fields.forEach(f -> {
            JavaSourceFile.JavaAnnotation as = f.getAnnotation(Metadata.class.getName());
            String name = f.getName();
            String javaType = f.getQualifiedType();
            String sourceType = clazz.getQualifiedName();
            String defaultValue = f.getInitializer();
            boolean secret = false;
            boolean required = false;
            String security = null;
            String insecureValue = null;
            if (as != null) {
                // the default of the annotation, else the initializer of the field
                String annotationDefault = as.getStringValue("defaultValue");
                if (annotationDefault != null) {
                    defaultValue = annotationDefault;
                }
                secret = "true".equals(as.getStringValue("secret"));
                required = "true".equals(as.getStringValue("required"));
                security = as.getStringValue("security");
                insecureValue = as.getStringValue("insecureValue");
                if ("secret".equals(security) && !secret) {
                    secret = true;
                }
            }
            if (defaultValue != null && defaultValue.startsWith("new ")) {
                // skip constructors
                defaultValue = null;
            }

            // the field must have a setter
            String setterName = "set" + Character.toUpperCase(name.charAt(0)) + name.substring(1);
            JavaSourceFile.JavaMethod setter = clazz.getMethod(setterName, javaType);
            if (setter != null) {
                // the description of @Metadata, else the Javadoc of the setter (CAMEL-28308)
                String setterDoc = setter.getJavadoc().getFullText();
                String annotationDoc = metadataDescription(classes, sourceType, name, as);
                String desc;
                if (!Strings.isNullOrEmpty(annotationDoc)) {
                    desc = annotationDoc.trim();
                    if (report != null && compare) {
                        report.both(sourceType, name, desc, setterDoc);
                    }
                    if (javadoc != null) {
                        javadoc.add(sourceType, OptionJavadocWriter.Kind.SETTER, setterName, desc, true);
                        javadoc.addBuilder(sourceType, "with" + setterName.substring(3), desc,
                                Set.of(f.getSimpleType()));
                    }
                } else {
                    desc = JavadocHelper.sanitizeDescription(setterDoc, false);
                    if (report != null && !Strings.isNullOrEmpty(desc)) {
                        report.javadocOnly(sourceType, name, sourceType + "#" + setterName);
                    }
                }
                boolean deprecated
                        = clazz.getAnnotation(Deprecated.class.getName()) != null
                                || setter.getAnnotation(Deprecated.class.getName()) != null;
                MainModel.MainOptionModel model = new MainModel.MainOptionModel();
                model.setName(name);
                model.setJavaType(javaType);
                model.setDescription(desc);
                model.setSourceType(sourceType);
                model.setDeprecated(deprecated);
                model.setSecret(secret);
                model.setRequired(required);
                model.setSecurity(security);
                model.setInsecureValue(insecureValue);
                List<String> enums = null;
                // add known enums
                if ("org.apache.camel.LoggingLevel".equals(javaType)) {
                    enums = Arrays.asList("ERROR,WARN,INFO,DEBUG,TRACE,OFF".split(","));
                } else if ("org.apache.camel.ManagementStatisticsLevel".equals(javaType)) {
                    enums = Arrays.asList("Extended,Default,RoutesOnly,Off".split(","));
                } else if ("org.apache.camel.spi.RestBindingMode".equals(javaType)) {
                    enums = Arrays.asList("auto,off,json,xml,json_xml".split(","));
                } else if ("org.apache.camel.spi.RestHostNameResolver".equals(javaType)) {
                    enums = Arrays.asList("allLocalIp,localIp,localHostName,none".split(","));
                } else if ("org.apache.camel.util.concurrent.ThreadPoolRejectedPolicy".equals(javaType)) {
                    enums = Arrays.asList("Abort,CallerRuns,DiscardOldest,Discard".split(","));
                } else if ("java.util.concurrent.TimeUnit".equals(javaType)) {
                    enums = Arrays.asList("NANOSECONDS,MICROSECONDS,MILLISECONDS,SECONDS,MINUTES,HOURS,DAYS".split(","));
                }
                if (enums == null && as != null) {
                    String text = as.getStringValue("enums");
                    if (text != null) {
                        enums = Arrays.asList(text.split(","));
                    }
                }
                model.setEnums(enums);
                String type = MojoHelper.getType(javaType, enums != null && !enums.isEmpty(), false);
                model.setType(type);
                model.setDefaultValue(asDefaultValue(type, defaultValue));
                answer.add(model);
            }
        });

        return answer;
    }

    private static String metadataDescription(
            Function<String, Class<?>> classes, String className, String fieldName, JavaSourceFile.JavaAnnotation as) {
        if (classes != null) {
            try {
                Metadata md = classes.apply(className).getDeclaredField(fieldName).getAnnotation(Metadata.class);
                return md != null ? md.description() : null;
            } catch (Exception | LinkageError e) {
                // not compiled yet: read the source
            }
        }
        return as != null ? as.getStringValue("description") : null;
    }

    /**
     * Loads cluster service configuration metadata from a bean JSON file.
     */
    public static List<MainModel.MainOptionModel> loadClusterServiceMetadata(
            String prefix, File beanJsonFile)
            throws Exception {

        final List<MainModel.MainOptionModel> answer = new ArrayList<>();

        String json = Files.readString(beanJsonFile.toPath());
        JsonObject root = (JsonObject) Jsoner.deserialize(json);
        JsonObject bean = root.getMap("bean");
        String sourceType = bean.getString("javaType");
        boolean classDeprecated = Boolean.TRUE.equals(bean.get("deprecated"));

        // add synthetic "enabled" property
        MainModel.MainOptionModel enabledModel = new MainModel.MainOptionModel();
        enabledModel.setName(prefix + "enabled");
        enabledModel.setJavaType("boolean");
        enabledModel.setType("boolean");
        enabledModel.setDefaultValue(true);
        enabledModel.setDescription("Whether to enable this cluster service.");
        enabledModel.setSourceType(sourceType);
        answer.add(enabledModel);

        JsonObject properties = bean.getMap("properties");
        if (properties != null) {
            for (Map.Entry<String, Object> entry : properties.entrySet()) {
                String name = entry.getKey();
                JsonObject prop = (JsonObject) entry.getValue();

                String javaType = prop.getString("javaType");

                MainModel.MainOptionModel model = new MainModel.MainOptionModel();
                model.setName(prefix + name);
                model.setJavaType(javaType);
                model.setSourceType(sourceType);
                model.setRequired(Boolean.TRUE.equals(prop.get("required")));
                model.setDeprecated(classDeprecated || Boolean.TRUE.equals(prop.get("deprecated")));
                model.setSecret(Boolean.TRUE.equals(prop.get("secret")));
                model.setDescription(prop.getString("description"));

                String security = prop.getString("security");
                if (security != null) {
                    model.setSecurity(security);
                    model.setInsecureValue(prop.getString("insecureValue"));
                    if ("secret".equals(security) && !model.isSecret()) {
                        model.setSecret(true);
                    }
                }

                // determine type and handle enums
                String type = prop.getString("type");
                List<String> enums = null;
                Object enumObj = prop.get("enum");
                if (enumObj instanceof List) {
                    enums = ((List<?>) enumObj).stream().map(Object::toString).collect(Collectors.toList());
                    type = "enum";
                }
                if (type == null) {
                    type = MojoHelper.getType(javaType, enums != null, false);
                }
                model.setType(type);
                model.setEnums(enums);

                // default value
                Object defaultValue = prop.get("defaultValue");
                if (defaultValue != null) {
                    model.setDefaultValue(defaultValue);
                } else if ("boolean".equals(type)) {
                    model.setDefaultValue("false");
                }

                answer.add(model);
            }
        }

        return answer;
    }

    /**
     * Whether this is camel-api, which has some of the configurations of Camel Main.
     */
    private boolean isCamelApi() {
        File base = project.getBasedir();
        return CAMEL_API_CONFIGURATIONS.keySet().stream().allMatch(f -> new File(base, f).isFile());
    }

    /**
     * In camel-api only the descriptions of the configurations of Camel Main are checked and written into their Javadoc
     * (CAMEL-28308): the metadata of Camel Main is generated in camel-main.
     */
    private void executeCamelApi() throws MojoExecutionException, MojoFailureException {
        for (String file : CAMEL_API_CONFIGURATIONS.keySet()) {
            File apiConfig = new File(project.getBasedir(), file);
            try {
                parse(apiConfig);
            } catch (IOException e) {
                throw new MojoFailureException("Error parsing file " + apiConfig + " due " + e.getMessage(), e);
            }
        }
        completeOptionDocs();
    }

    private void completeOptionDocs() throws MojoExecutionException, MojoFailureException {
        optionDocs.complete(getLog(), optionDocsStrict, optionDocsReport);
        if (optionDocsJavadoc || optionDocsStrict) {
            // only the sources of this module: camel-main does not write those of camel-api
            Path srcDir = project.getBasedir().toPath().resolve("src/main/java");
            writeJavadoc(optionJavadoc, c -> srcDir.resolve(c.replace('.', '/') + ".java"), optionDocsStrict);
        }
    }

    private List<MainModel.MainOptionModel> parse(File file) throws IOException {
        return parseConfigurationSource(file, this::loadClass, optionDocs, optionDocsReport, optionJavadoc);
    }

    private static Object asDefaultValue(String type, String defaultValue) {
        if (defaultValue != null) {
            if ("boolean".equals(type)) {
                return Boolean.parseBoolean(defaultValue);
            } else if ("integer".equals(type)) {
                return Integer.parseInt(defaultValue);
            }
        }
        if (defaultValue == null && "boolean".equals(type)) {
            return "false";
        }
        return defaultValue;
    }

    @Override
    public void execute(MavenProject project) throws MojoFailureException, MojoExecutionException {
        outFolder = new File(project.getBasedir(), "src/generated/resources");
        super.execute(project);
    }

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        if (isCamelApi()) {
            executeCamelApi();
            return;
        }

        // scan for configuration files
        File[] files = new File(project.getBasedir(), "src/main/java/org/apache/camel/main")
                .listFiles(f -> f.isFile() && f.getName().endsWith("Properties.java"));
        if (files == null || files.length == 0) {
            return;
        }

        final List<MainModel.MainOptionModel> data = new ArrayList<>();

        for (File file : files) {
            getLog().info("Parsing Camel Main configuration file: " + file);
            try {
                List<MainModel.MainOptionModel> model = parse(file);
                // compute prefix for name
                String prefix;
                if (file.getName().contains("Resilience")) {
                    prefix = "camel.resilience4j.";
                } else if (file.getName().contains("FaultTolerance")) {
                    prefix = "camel.faulttolerance.";
                } else if (file.getName().contains("Rest")) {
                    prefix = "camel.rest.";
                } else if (file.getName().contains("AwsVault")) {
                    prefix = "camel.vault.aws.";
                } else if (file.getName().contains("GcpVault")) {
                    prefix = "camel.vault.gcp.";
                } else if (file.getName().contains("AzureVault")) {
                    prefix = "camel.vault.azure.";
                } else if (file.getName().contains("KubernetesVault")) {
                    prefix = "camel.vault.kubernetes.";
                } else if (file.getName().contains("KubernetesConfigMapVault")) {
                    prefix = "camel.vault.kubernetescm.";
                } else if (file.getName().contains("HashicorpVault")) {
                    prefix = "camel.vault.hashicorp.";
                } else if (file.getName().contains("IBMSecretsManagerVault")) {
                    prefix = "camel.vault.ibm.";
                } else if (file.getName().contains("SpringCloudConfig")) {
                    prefix = "camel.vault.springConfig.";
                } else if (file.getName().contains("CyberArkVault")) {
                    prefix = "camel.vault.cyberark.";
                } else if (file.getName().contains("SqlVault")) {
                    prefix = "camel.vault.sql.";
                } else if (file.getName().contains("Health")) {
                    prefix = "camel.health.";
                } else if (file.getName().contains("StartupCondition")) {
                    prefix = "camel.startupcondition.";
                } else if (file.getName().contains("Lra")) {
                    prefix = "camel.lra.";
                } else if (file.getName().contains("Otel2")) {
                    prefix = "camel.opentelemetry2.";
                } else if (file.getName().contains("Otel") && !file.getName().contains("Otel2")) {
                    prefix = "camel.opentelemetry.";
                } else if (file.getName().contains("TelemetryDev")) {
                    prefix = "camel.telemetryDev.";
                } else if (file.getName().contains("MdcConfigurationProperties")) {
                    prefix = "camel.mdc.";
                } else if (file.getName().contains("Metrics")) {
                    prefix = "camel.metrics.";
                } else if (file.getName().contains("HttpServer")) {
                    prefix = "camel.server.";
                } else if (file.getName().contains("HttpManagementServer")) {
                    prefix = "camel.management.";
                } else if (file.getName().contains("ThreadPoolProfileConfigurationProperties")) {
                    // skip this file
                    continue;
                } else if (file.getName().contains("ThreadPoolConfigurationProperties")) {
                    prefix = "camel.threadpool.";
                } else if (file.getName().contains("JasyptConfigurationProperties")) {
                    prefix = "camel.security.jasypt.";
                } else if (file.getName().contains("SecurityConfigurationProperties")) {
                    prefix = "camel.security.";
                } else if (file.getName().contains("SSLConfigurationProperties")) {
                    prefix = "camel.ssl.";
                } else if (file.getName().contains("ErrorRegistryConfigurationProperties")) {
                    prefix = "camel.errorRegistry.";
                } else if (file.getName().contains("DebuggerConfigurationProperties")) {
                    prefix = "camel.debug.";
                } else if (file.getName().contains("TracerConfigurationProperties")) {
                    prefix = "camel.trace.";
                } else if (file.getName().contains("RouteControllerConfigurationProperties")) {
                    prefix = "camel.routecontroller.";
                } else if (file.getName().contains("AiObservabilityConfigurationProperties")) {
                    prefix = "camel.aiObservability.";
                } else if (file.getName().contains("ChaosConfigurationProperties")) {
                    prefix = "camel.chaos.";
                } else if (file.getName().contains("SanitizerConfigurationProperties")) {
                    prefix = "camel.sanitizer.";
                } else {
                    prefix = "camel.main.";
                }
                final String namePrefix = prefix;
                model.forEach(m -> m.setName(namePrefix + m.getName()));
                data.addAll(model);
            } catch (Exception e) {
                throw new MojoFailureException("Error parsing file " + file + " due " + e.getMessage(), e);
            }
        }

        // include the rest and vault configurations from camel-api
        File camelApiDir = PackageHelper.findCamelDirectory(project.getBasedir(), "core/camel-api");
        for (Map.Entry<String, String> e : CAMEL_API_CONFIGURATIONS.entrySet()) {
            File apiConfig = new File(camelApiDir, e.getKey());
            try {
                List<MainModel.MainOptionModel> model = parse(apiConfig);
                model.forEach(m -> m.setName(e.getValue() + m.getName()));
                data.addAll(model);
            } catch (Exception ex) {
                throw new MojoFailureException("Error parsing file " + apiConfig + " due " + ex.getMessage(), ex);
            }
        }
        // include cluster service configuration from component bean metadata
        String[][] clusterServices = {
                { "file", "components/camel-file", "FileLockClusterService" },
                { "kubernetes", "components/camel-kubernetes", "KubernetesClusterService" },
                { "zookeeper", "components/camel-zookeeper", "ZooKeeperClusterService" },
                { "consul", "components/camel-consul", "ConsulClusterService" },
                { "jgroups-raft", "components/camel-jgroups-raft", "JGroupsRaftClusterService" },
                { "infinispan", "components/camel-infinispan/camel-infinispan", "InfinispanRemoteClusterService" },
        };
        for (String[] cs : clusterServices) {
            String type = cs[0];
            String componentPath = cs[1];
            String beanName = cs[2];
            try {
                File componentDir = PackageHelper.findCamelDirectory(project.getBasedir(), componentPath);
                File beanJson = new File(
                        componentDir,
                        "src/generated/resources/META-INF/services/org/apache/camel/bean/" + beanName + ".json");
                if (beanJson.isFile()) {
                    String prefix = "camel.cluster." + type + ".";
                    List<MainModel.MainOptionModel> clusterModel = loadClusterServiceMetadata(prefix, beanJson);
                    data.addAll(clusterModel);
                    getLog().info("Loaded cluster service metadata: " + type + " (" + clusterModel.size() + " options)");
                } else {
                    getLog().warn("Cluster service bean metadata not found: " + beanJson);
                }
            } catch (Exception e) {
                throw new MojoFailureException(
                        "Error loading cluster service metadata for " + type + " due " + e.getMessage(), e);
            }
        }

        completeOptionDocs();

        // lets sort so they are always ordered (but camel.main in top)
        data.sort((o1, o2) -> {
            if (o1.getName().startsWith("camel.main.") && !o2.getName().startsWith("camel.main.")) {
                return -1;
            } else if (!o1.getName().startsWith("camel.main.") && o2.getName().startsWith("camel.main.")) {
                return 1;
            } else {
                return o1.getName().compareToIgnoreCase(o2.getName());
            }
        });

        if (!data.isEmpty()) {
            MainModel model = new MainModel();
            model.getOptions().addAll(data);
            model.getGroups().add(new MainGroupModel(
                    "camel.main", "Camel Main configurations", "org.apache.camel.main.DefaultConfigurationProperties"));
            model.getGroups().add(new MainGroupModel(
                    "camel.startupcondition", "Camel Startup Condition configurations",
                    "org.apache.camel.main.StartupConditionConfigurationProperties"));
            model.getGroups()
                    .add(new MainGroupModel(
                            "camel.routecontroller", "Camel Route Controller configurations",
                            "org.apache.camel.main.RouteControllerConfigurationProperties"));
            model.getGroups().add(new MainGroupModel(
                    "camel.server",
                    "Camel Embedded HTTP Server (only for standalone; not Spring Boot or Quarkus) configurations",
                    "org.apache.camel.main.HttpServerConfigurationProperties"));
            model.getGroups().add(new MainGroupModel(
                    "camel.management",
                    "Camel Embedded HTTP management Server (only for standalone; not Spring Boot or Quarkus) configurations",
                    "org.apache.camel.main.HttpManagementServerConfigurationProperties"));
            model.getGroups()
                    .add(new MainGroupModel(
                            "camel.debug", "Camel Debugger configurations",
                            "org.apache.camel.main.DebuggerConfigurationProperties"));
            model.getGroups()
                    .add(new MainGroupModel(
                            "camel.trace", "Camel Tracer configurations",
                            "org.apache.camel.main.TracerConfigurationProperties"));
            model.getGroups()
                    .add(new MainGroupModel(
                            "camel.security", "Camel Security Policy configurations",
                            "org.apache.camel.main.SecurityConfigurationProperties"));
            model.getGroups()
                    .add(new MainGroupModel(
                            "camel.security.jasypt", "Camel Jasypt configurations",
                            "org.apache.camel.main.JasyptConfigurationProperties"));
            model.getGroups()
                    .add(new MainGroupModel(
                            "camel.ssl", "Camel SSL configurations",
                            "org.apache.camel.main.SSLConfigurationProperties"));
            model.getGroups()
                    .add(new MainGroupModel(
                            "camel.threadpool", "Camel Thread Pool configurations",
                            "org.apache.camel.main.ThreadPoolConfigurationProperties"));
            model.getGroups().add(new MainGroupModel(
                    "camel.health", "Camel Health Check configurations",
                    "org.apache.camel.main.HealthConfigurationProperties"));
            model.getGroups().add(
                    new MainGroupModel(
                            "camel.rest", "Camel Rest-DSL configurations", "org.apache.camel.spi.RestConfiguration"));
            model.getGroups().add(
                    new MainGroupModel(
                            "camel.vault.aws", "Camel AWS Vault configurations",
                            "org.apache.camel.vault.AwsVaultConfiguration"));
            model.getGroups().add(
                    new MainGroupModel(
                            "camel.vault.gcp", "Camel GCP Vault configurations",
                            "org.apache.camel.vault.GcpVaultConfiguration"));
            model.getGroups().add(
                    new MainGroupModel(
                            "camel.vault.azure", "Camel Azure Key Vault configurations",
                            "org.apache.camel.vault.AzureVaultConfiguration"));
            model.getGroups().add(
                    new MainGroupModel(
                            "camel.vault.kubernetes", "Camel Kubernetes Vault configurations",
                            "org.apache.camel.vault.KubernetesVaultConfiguration"));
            model.getGroups().add(
                    new MainGroupModel(
                            "camel.vault.kubernetescm", "Camel Kubernetes Configmaps Vault configurations",
                            "org.apache.camel.vault.KubernetesConfigMapVaultConfiguration"));
            model.getGroups().add(
                    new MainGroupModel(
                            "camel.vault.springConfig", "Camel Spring Cloud Config Vault configurations",
                            "org.apache.camel.vault.SpringCloudConfigConfiguration"));
            model.getGroups().add(
                    new MainGroupModel(
                            "camel.vault.hashicorp", "Camel Hashicorp Vault configurations",
                            "org.apache.camel.vault.HashicorpVaultConfiguration"));
            model.getGroups().add(
                    new MainGroupModel(
                            "camel.vault.ibm", "Camel IBM Secrets Manager Vault configurations",
                            "org.apache.camel.vault.IBMSecretsManagerVaultConfiguration"));
            model.getGroups().add(
                    new MainGroupModel(
                            "camel.vault.cyberark", "Camel CyberArk Conjur Vault configurations",
                            "org.apache.camel.vault.CyberArkVaultConfiguration"));
            model.getGroups().add(
                    new MainGroupModel(
                            "camel.vault.sql", "Camel SQL database Vault configurations",
                            "org.apache.camel.vault.SqlVaultConfiguration"));
            model.getGroups().add(new MainGroupModel(
                    "camel.opentelemetry", "Camel OpenTelemetry configurations",
                    "org.apache.camel.main.OtelConfigurationProperties"));
            model.getGroups().add(new MainGroupModel(
                    "camel.opentelemetry2", "Camel OpenTelemetry 2 configurations",
                    "org.apache.camel.main.Otel2ConfigurationProperties"));
            model.getGroups().add(new MainGroupModel(
                    "camel.telemetryDev", "Camel Telemetry Dev configurations",
                    "org.apache.camel.main.TelemetryDevConfigurationProperties"));
            model.getGroups().add(new MainGroupModel(
                    "camel.mdc", "Camel MDC configurations",
                    "org.apache.camel.main.MdcConfigurationProperties"));
            model.getGroups().add(new MainGroupModel(
                    "camel.metrics", "Camel Micrometer Metrics configurations",
                    "org.apache.camel.main.MetricsConfigurationProperties"));
            model.getGroups()
                    .add(new MainGroupModel(
                            "camel.faulttolerance", "Fault Tolerance EIP Circuit Breaker configurations",
                            "org.apache.camel.main.FaultToleranceConfigurationProperties"));
            model.getGroups()
                    .add(new MainGroupModel(
                            "camel.resilience4j", "Resilience4j EIP Circuit Breaker configurations",
                            "org.apache.camel.main.Resilience4jConfigurationProperties"));
            model.getGroups().add(new MainGroupModel(
                    "camel.lra", "Camel Saga EIP (Long Running Actions) configurations",
                    "org.apache.camel.main.LraConfigurationProperties"));
            model.getGroups().add(new MainGroupModel(
                    "camel.errorRegistry", "Camel Error Registry configurations",
                    "org.apache.camel.main.ErrorRegistryConfigurationProperties"));
            model.getGroups().add(new MainGroupModel(
                    "camel.aiObservability", "Camel GenAI Observability configurations",
                    "org.apache.camel.main.AiObservabilityConfigurationProperties"));
            model.getGroups().add(new MainGroupModel(
                    "camel.chaos", "Camel Chaos configurations",
                    "org.apache.camel.main.ChaosConfigurationProperties"));
            model.getGroups().add(new MainGroupModel(
                    "camel.sanitizer", "Camel Sanitizer configurations",
                    "org.apache.camel.main.SanitizerConfigurationProperties"));
            model.getGroups().add(new MainGroupModel(
                    "camel.cluster.file", "Camel File Cluster Service configurations",
                    "org.apache.camel.component.file.cluster.FileLockClusterService"));
            model.getGroups().add(new MainGroupModel(
                    "camel.cluster.kubernetes", "Camel Kubernetes Cluster Service configurations",
                    "org.apache.camel.component.kubernetes.cluster.KubernetesClusterService"));
            model.getGroups().add(new MainGroupModel(
                    "camel.cluster.zookeeper", "Camel ZooKeeper Cluster Service configurations",
                    "org.apache.camel.component.zookeeper.cluster.ZooKeeperClusterService"));
            model.getGroups().add(new MainGroupModel(
                    "camel.cluster.consul", "Camel Consul Cluster Service configurations",
                    "org.apache.camel.component.consul.cluster.ConsulClusterService"));
            model.getGroups().add(new MainGroupModel(
                    "camel.cluster.jgroups-raft", "Camel JGroups Raft Cluster Service configurations",
                    "org.apache.camel.component.jgroups.raft.cluster.JGroupsRaftClusterService"));
            model.getGroups().add(new MainGroupModel(
                    "camel.cluster.infinispan", "Camel Infinispan Remote Cluster Service configurations",
                    "org.apache.camel.component.infinispan.remote.cluster.InfinispanRemoteClusterService"));

            String json = JsonMapper.createJsonSchema(model);

            updateResource(outFolder.toPath(), "META-INF/camel-main-configuration-metadata.json", json);

            // the option keys, one per line, which camel-main uses to map an OS environment variable with underscores
            // between the words of an option (such as CAMEL_VAULT_GCP_SERVICE_ACCOUNT_KEY) to its key
            String keys = model.getOptions().stream().map(MainModel.MainOptionModel::getName).sorted()
                    .collect(Collectors.joining("\n", "", "\n"));
            updateResource(outFolder.toPath(), "org/apache/camel/main/main-options.properties", keys);
        }
    }

}
