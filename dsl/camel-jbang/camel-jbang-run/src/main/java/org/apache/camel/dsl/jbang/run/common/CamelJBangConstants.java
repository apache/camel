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
package org.apache.camel.dsl.jbang.run.common;

import org.apache.camel.spi.Metadata;

/**
 * Common set of camel.jbang.xxx configuration options that can be defined in application.properties to control running
 * and exporting commands.
 */
public final class CamelJBangConstants {

    // internal options which is not intended for Camel users
    public static final String BACKGROUND = "camel.jbang.background";
    public static final String BACKGROUND_WAIT = "camel.jbang.backgroundWait";
    public static final String JVM_DEBUG = "camel.jbang.jvmDebug";
    public static final String TRANSFORM = "camel.jbang.transform";
    public static final String EXPORT = "camel.jbang.export";
    public static final String DEBUG = "camel.jbang.debug";
    // camel run --observe: a GenAI component that is downloaded when a route uses it brings camel-ai-observability
    public static final String AI_OBSERVABILITY = "camel.jbang.aiObservability";

    /**
     * Files to add to the classpath, comma separated: JAR files, .class files and resource files. camel run fills it
     * with the given files that are not Camel sources or properties files, and camel export copies the JAR files to the
     * lib directory of the project and the other files to src/main/resources.
     */
    @Metadata(description = "Files to add to the classpath, comma separated: JAR files, .class files and resource files."
                            + " camel run fills it with the given files that are not Camel sources or properties files, and"
                            + " camel export copies the JAR files to the lib directory of the project and the other files to"
                            + " src/main/resources.",
              javaType = "String")
    public static final String CLASSPATH_FILES = "camel.jbang.classpathFiles";

    /**
     * README files of the integration, comma separated, which the Camel CLI shows for the running integration. camel
     * run fills it with the given files whose name starts with readme, and puts them on the classpath too.
     */
    @Metadata(description = "README files of the integration, comma separated, which the Camel CLI shows for the running"
                            + " integration. camel run fills it with the given files whose name starts with readme, and puts"
                            + " them on the classpath too.",
              javaType = "String")
    public static final String README_FILES = "camel.jbang.readmeFiles";

    /**
     * Directories (or GitHub links) to load Kamelets from, comma separated. Their Kamelets take precedence over the
     * ones of the Kamelet catalog, and camel export copies the Kamelets that the routes use from them into the project.
     */
    @Metadata(description = "Directories (or GitHub links) to load Kamelets from, comma separated. Their Kamelets take"
                            + " precedence over the ones of the Kamelet catalog, and camel export copies the Kamelets that"
                            + " the routes use from them into the project.",
              javaType = "String")
    public static final String LOCAL_KAMELET_DIR = "camel.jbang.localKameletDir";

    /**
     * Groovy source files, comma separated, that camel-groovy pre-compiles at startup so the routes can use their
     * classes. camel run fills it with the given .groovy files, and camel export copies them to
     * src/main/resources/camel-groovy.
     */
    @Metadata(description = "Groovy source files, comma separated, that camel-groovy pre-compiles at startup so the"
                            + " routes can use their classes. camel run fills it with the given .groovy files, and camel"
                            + " export copies them to src/main/resources/camel-groovy.",
              javaType = "String")
    public static final String GROOVY_FILES = "camel.jbang.groovyFiles";

    /**
     * Shell script files, comma separated, that camel export copies to src/main/scripts of the project. camel run fills
     * it with the given .sh files.
     */
    @Metadata(description = "Shell script files, comma separated, that camel export copies to src/main/scripts of the"
                            + " project. camel run fills it with the given .sh files.",
              javaType = "String")
    public static final String SCRIPT_FILES = "camel.jbang.scriptFiles";

    /**
     * TLS certificate and key files, comma separated, that camel export copies to src/main/tls of the project. camel
     * run fills it with the given .crt, .key and .pem files.
     */
    @Metadata(description = "TLS certificate and key files, comma separated, that camel export copies to src/main/tls of"
                            + " the project. camel run fills it with the given .crt, .key and .pem files.",
              javaType = "String")
    public static final String TLS_FILES = "camel.jbang.tlsFiles";

    /**
     * Eclipse JKube resource fragments, comma separated, that camel export copies to src/main/jkube of the project
     * without .jkube in their name (deployment.jkube.yaml becomes deployment.yaml). camel run fills it with the given
     * .jkube.yaml and .jkube.yml files.
     */
    @Metadata(description = "Eclipse JKube resource fragments, comma separated, that camel export copies to"
                            + " src/main/jkube of the project without .jkube in their name (deployment.jkube.yaml becomes"
                            + " deployment.yaml). camel run fills it with the given .jkube.yaml and .jkube.yml files.",
              javaType = "String", label = "kubernetes")
    public static final String JKUBE_FILES = "camel.jbang.jkubeFiles";

    /**
     * Resource directories, comma separated: camel run adds their files to the classpath with their directory
     * structure, and camel export copies each directory with its structure into src/main/resources. Set by the
     * --resource-dir option of camel run and camel export.
     */
    @Metadata(description = "Resource directories, comma separated: camel run adds their files to the classpath with"
                            + " their directory structure, and camel export copies each directory with its structure into"
                            + " src/main/resources. Set by the --resource-dir option of camel run and camel export.",
              javaType = "String")
    public static final String RESOURCE_DIRS = "camel.jbang.resourceDirs";

    /**
     * Runtime of the project that camel export creates: camel-main, spring-boot or quarkus (main, camel, spring,
     * camel-spring-boot and camel-quarkus are accepted too). camel run does not read it, it runs with its --runtime
     * option.
     */
    @Metadata(description = "Runtime of the project that camel export creates: camel-main, spring-boot or quarkus (main,"
                            + " camel, spring, camel-spring-boot and camel-quarkus are accepted too). camel run does not"
                            + " read it, it runs with its --runtime option.",
              javaType = "String", enums = "camel-main,spring-boot,quarkus")
    public static final String RUNTIME = "camel.jbang.runtime";

    /**
     * Maven coordinates (groupId:artifactId:version) of the project that camel export creates. By default
     * org.example.project:name:1.0-SNAPSHOT, with the name of the integration or of its first file. A Java source
     * without a package gets one made from the groupId and artifactId.
     */
    @Metadata(description = "Maven coordinates (groupId:artifactId:version) of the project that camel export creates. By"
                            + " default org.example.project:name:1.0-SNAPSHOT, with the name of the integration or of its"
                            + " first file. A Java source without a package gets one made from the groupId and artifactId.",
              javaType = "String")
    public static final String GAV = "camel.jbang.gav";

    /**
     * Parent POM coordinate (groupId:artifactId:version) to use in the exported project
     */
    @Metadata(description = "Parent POM coordinate (groupId:artifactId:version) to use in the exported project",
              javaType = "String")
    public static final String PARENT_POM = "camel.jbang.parentPom";

    /**
     * Java version of the project that camel export creates: the Java release in the pom.xml, and the Java version of
     * the Dockerfile and of the container base image. camel run also passes it to JBang when it runs the integration in
     * a new JVM, such as with another Camel version.
     */
    @Metadata(description = "Java version of the project that camel export creates: the Java release in the pom.xml, and"
                            + " the Java version of the Dockerfile and of the container base image. camel run also passes it"
                            + " to JBang when it runs the integration in a new JVM, such as with another Camel version.",
              javaType = "String", enums = "21,25", defaultValue = "21")
    public static final String JAVA_VERSION = "camel.jbang.javaVersion";

    /**
     * Version of the Apache Camel Kamelets (org.apache.camel.kamelets:camel-kamelets) that camel run loads the Kamelets
     * from and camel export adds to the project. By default the version of the Kamelets that come with the Camel CLI.
     */
    @Metadata(description = "Version of the Apache Camel Kamelets (org.apache.camel.kamelets:camel-kamelets) that camel"
                            + " run loads the Kamelets from and camel export adds to the project. By default the version of"
                            + " the Kamelets that come with the Camel CLI.",
              javaType = "String")
    public static final String KAMELETS_VERSION = "camel.jbang.kameletsVersion";

    /**
     * groupId of the Quarkus Platform BOM, io.quarkus.platform by default. Used only when camel.jbang.quarkusVersion is
     * set.
     */
    @Metadata(description = "groupId of the Quarkus Platform BOM, io.quarkus.platform by default. Used only when"
                            + " camel.jbang.quarkusVersion is set.",
              javaType = "String", label = "quarkus")
    public static final String QUARKUS_GROUP_ID = "camel.jbang.quarkusGroupId";

    /**
     * Not used: the Camel CLI uses the quarkus-bom or quarkus-camel-bom artifactId as needed. Kept for compatibility,
     * and to be removed.
     */
    @Metadata(description = "Not used: the Camel CLI uses the quarkus-bom or quarkus-camel-bom artifactId as needed. Kept"
                            + " for compatibility, and to be removed.",
              javaType = "String", label = "quarkus")
    @Deprecated(forRemoval = true, since = "4.21.0")
    /* See also org.apache.camel.dsl.jbang.core.commands.QuarkusPlatformMixin.quarkusArtifactId */
    public static final String QUARKUS_ARTIFACT_ID = "camel.jbang.quarkusArtifactId";

    /**
     * Version of the Quarkus Platform BOM for the quarkus runtime of camel run and camel export. When not set, the
     * Camel CLI looks up the Quarkus Platform version that matches the Camel version in the Quarkus Extension Registry.
     */
    @Metadata(description = "Version of the Quarkus Platform BOM for the quarkus runtime of camel run and camel export."
                            + " When not set, the Camel CLI looks up the Quarkus Platform version that matches the Camel"
                            + " version in the Quarkus Extension Registry.",
              javaType = "String", label = "quarkus")
    public static final String QUARKUS_VERSION = "camel.jbang.quarkusVersion";

    /**
     * Base URI of the Quarkus Extension Registry, where the Camel CLI looks up the Quarkus Platform version that
     * matches the Camel version when camel.jbang.quarkusVersion is not set. By default https://registry.quarkus.io.
     */
    @Metadata(description = "Base URI of the Quarkus Extension Registry, where the Camel CLI looks up the Quarkus"
                            + " Platform version that matches the Camel version when camel.jbang.quarkusVersion is not set."
                            + " By default https://registry.quarkus.io.",
              javaType = "String", label = "quarkus")
    public static final String QUARKUS_EXTENSION_REGISTRY_BASE_URI = "camel.jbang.quarkusExtensionRegistryBaseUri";

    /**
     * Spring Boot version for the spring-boot runtime: the version of the Spring Boot parent POM and BOM in the project
     * that camel export creates. By default the Spring Boot version that this Camel release is built with.
     */
    @Metadata(description = "Spring Boot version for the spring-boot runtime: the version of the Spring Boot parent POM"
                            + " and BOM in the project that camel export creates. By default the Spring Boot version that"
                            + " this Camel release is built with.",
              javaType = "String", label = "spring-boot")
    public static final String SPRING_BOOT_VERSION = "camel.jbang.springBootVersion";

    /**
     * Include Maven Wrapper files in the exported project
     */
    @Metadata(description = "Include Maven Wrapper files in the exported project",
              javaType = "boolean", defaultValue = "true")
    public static final String MAVEN_WRAPPER = "camel.jbang.mavenWrapper";

    /**
     * Whether camel export adds the Camel Wrapper scripts (camel and camel.cmd) to the project, which run the Camel CLI
     * of the Camel version of the export. Only with the camel-main runtime.
     */
    @Metadata(description = "Whether camel export adds the Camel Wrapper scripts (camel and camel.cmd) to the project,"
                            + " which run the Camel CLI of the Camel version of the export. Only with the camel-main"
                            + " runtime.",
              javaType = "boolean", defaultValue = "false")
    public static final String CAMEL_WRAPPER = "camel.jbang.camelWrapper";

    /**
     * Directory where the project will be exported
     */
    @Metadata(description = "Directory where the project will be exported",
              javaType = "String", defaultValue = ".")
    public static final String EXPORT_DIR = "camel.jbang.exportDir";

    /**
     * OpenAPI specification file (JSON or YAML) for contract-first REST: camel run and camel export add a Rest DSL that
     * serves the API of the file, with client request validation turned on, and put the file on the classpath.
     */
    @Metadata(description = "OpenAPI specification file (JSON or YAML) for contract-first REST: camel run and camel"
                            + " export add a Rest DSL that serves the API of the file, with client request validation turned"
                            + " on, and put the file on the classpath.",
              javaType = "String")
    public static final String OPEN_API = "camel.jbang.openApi";

    /**
     * Additional Maven repositories (URLs, comma separated) to download dependencies from. camel export also adds them
     * to the pom.xml of the project.
     */
    @Metadata(description = "Additional Maven repositories (URLs, comma separated) to download dependencies from. camel"
                            + " export also adds them to the pom.xml of the project.",
              javaType = "String", label = "maven")
    public static final String REPOS = "camel.jbang.repos";

    /**
     * Location of the Maven settings.xml file with the servers, repositories, mirrors and proxies to use for downloads.
     * By default the settings.xml in the .m2 directory of the user home; set to false to use no settings file at all.
     */
    @Metadata(description = "Location of the Maven settings.xml file with the servers, repositories, mirrors and proxies"
                            + " to use for downloads. By default the settings.xml in the .m2 directory of the user home; set"
                            + " to false to use no settings file at all.",
              javaType = "String", label = "maven")
    public static final String MAVEN_SETTINGS = "camel.jbang.maven-settings";

    /**
     * Location of the Maven settings-security.xml file that decrypts the encrypted passwords of settings.xml. By
     * default the settings-security.xml in the .m2 directory of the user home.
     */
    @Metadata(description = "Location of the Maven settings-security.xml file that decrypts the encrypted passwords of"
                            + " settings.xml. By default the settings-security.xml in the .m2 directory of the user home.",
              javaType = "String", label = "maven")
    public static final String MAVEN_SETTINGS_SECURITY = "camel.jbang.maven-settings-security";

    /**
     * Whether downloading JARs from Maven Central repository is enabled
     */
    @Metadata(description = "Whether downloading JARs from Maven Central repository is enabled",
              javaType = "boolean", defaultValue = "true", label = "maven")
    public static final String MAVEN_CENTRAL_ENABLED = "camel.jbang.maven-central-enabled";

    /**
     * Whether downloading JARs from ASF Maven Snapshot repository is enabled
     */
    @Metadata(description = "Whether downloading JARs from ASF Maven Snapshot repository is enabled",
              javaType = "boolean", defaultValue = "true", label = "maven")
    public static final String MAVEN_APACHE_SNAPSHOTS = "camel.jbang.maven-apache-snapshot-enabled";

    /**
     * Files to leave out of camel run and camel export, comma separated: a file name or an Ant-style path pattern,
     * matched against the name and against the given path of each file.
     */
    @Metadata(description = "Files to leave out of camel run and camel export, comma separated: a file name or an"
                            + " Ant-style path pattern, matched against the name and against the given path of each file.",
              javaType = "String")
    public static final String EXCLUDES = "camel.jbang.excludes";

    /**
     * Additional dependencies, comma separated, such as camel:kafka or mvn:com.example:mylib:1.0
     * (groupId:artifactId:version). camel run downloads them, and camel export adds them to the project.
     */
    @Metadata(description = "Additional dependencies, comma separated, such as camel:kafka or mvn:com.example:mylib:1.0"
                            + " (groupId:artifactId:version). camel run downloads them, and camel export adds them to the"
                            + " project.",
              javaType = "String")
    public static final String DEPENDENCIES = "camel.jbang.dependencies";

    /**
     * Additional dependencies (comma separated, as in camel.jbang.dependencies) only for the camel-main runtime, which
     * includes the jbang runtime of camel run.
     */
    @Metadata(description = "Additional dependencies (comma separated, as in camel.jbang.dependencies) only for the"
                            + " camel-main runtime, which includes the jbang runtime of camel run.",
              javaType = "String")
    public static final String DEPENDENCIES_MAIN = "camel.jbang.dependencies.main";

    /**
     * Additional dependencies (comma separated, as in camel.jbang.dependencies) only for the spring-boot runtime.
     */
    @Metadata(description = "Additional dependencies (comma separated, as in camel.jbang.dependencies) only for the"
                            + " spring-boot runtime.",
              javaType = "String")
    public static final String DEPENDENCIES_SPRING_BOOT = "camel.jbang.dependencies.spring-boot";

    /**
     * Additional dependencies (comma separated, as in camel.jbang.dependencies) only for the quarkus runtime.
     */
    @Metadata(description = "Additional dependencies (comma separated, as in camel.jbang.dependencies) only for the"
                            + " quarkus runtime.",
              javaType = "String")
    public static final String DEPENDENCIES_QUARKUS = "camel.jbang.dependencies.quarkus";

    /**
     * Version to use for jib-maven-plugin when exporting the application
     */
    @Metadata(description = "Version to use for jib-maven-plugin when exporting the application",
              javaType = "String", defaultValue = "3.5.2", label = "maven")
    public static final String JIB_MAVEN_PLUGIN_VERSION = "camel.jbang.jib-maven-plugin-version";

    /**
     * Version of the Eclipse JKube kubernetes-maven-plugin in the project that camel export creates with the camel-main
     * runtime, when the application properties have options that start with jkube.
     */
    @Metadata(description = "Version of the Eclipse JKube kubernetes-maven-plugin in the project that camel export"
                            + " creates with the camel-main runtime, when the application properties have options that start"
                            + " with jkube.",
              javaType = "String", defaultValue = "1.20.0", label = "kubernetes")
    public static final String JKUBE_MAVEN_PLUGIN_VERSION = "camel.jbang.jkube-maven-plugin-version";

    /**
     * Components or endpoints to replace with stubs that do not connect to the real systems, comma separated: a
     * component name (such as kafka), an endpoint URI or pattern (such as kafka:orders), all for every component, or
     * remote for the components that connect to remote systems.
     */
    @Metadata(description = "Components or endpoints to replace with stubs that do not connect to the real systems, comma"
                            + " separated: a component name (such as kafka), an endpoint URI or pattern (such as"
                            + " kafka:orders), all for every component, or remote for the components that connect to remote"
                            + " systems.",
              javaType = "String")
    public static final String STUB = "camel.jbang.stub";

    /**
     * Folder of a recording (camel trace --save --with-reply), or a folder with several of them: the stubs then give
     * the answers that the external systems gave when the messages were recorded. Without camel.jbang.stub it stubs all
     * remote components.
     */
    @Metadata(description = "Folder of a recording (camel trace --save --with-reply), or a folder with several of them: the"
                            + " stubs then give the answers that the external systems gave when the messages were"
                            + " recorded. Without camel.jbang.stub it stubs all remote components.",
              javaType = "String")
    public static final String STUB_ANSWERS = "camel.jbang.stubAnswers";

    /**
     * How long the stubs with recorded answers wait before they answer: recorded is as long as the real system took,
     * none is not at all, and a number such as 0.5 or 3 is a factor of the recorded time.
     */
    @Metadata(description = "How long the stubs with recorded answers wait before they answer: recorded is as long as the"
                            + " real system took, none is not at all, and a number such as 0.5 or 3 is a factor of the"
                            + " recorded time.",
              defaultValue = "recorded", javaType = "String")
    public static final String STUB_DELAY = "camel.jbang.stubDelay";

    /**
     * Directory that camel run loads and runs all the Camel files of, subdirectories included, instead of files given
     * one by one (the two cannot be combined). Its application.properties is used, and files of other kinds in it are
     * ignored. Set by the --source-dir option of camel run.
     */
    @Metadata(description = "Directory that camel run loads and runs all the Camel files of, subdirectories included,"
                            + " instead of files given one by one (the two cannot be combined). Its application.properties"
                            + " is used, and files of other kinds in it are ignored. Set by the --source-dir option of camel"
                            + " run.",
              javaType = "String", label = "advanced")
    public static final String SOURCE_DIR = "camel.jbang.sourceDir";

    /**
     * Folders under the source directory (comma separated) that hold data the routes read or write, not sources: in dev
     * mode a change in them does not reload the routes. Use this for an inbox, outbox or archive folder under the
     * source directory.
     */
    @Metadata(description = "Folders under the source directory (comma separated) that hold data the routes read or write,"
                            + " not sources: in dev mode a change in them does not reload the routes. Use this for an"
                            + " inbox, outbox or archive folder under the source directory.",
              javaType = "String", label = "advanced")
    public static final String DATA_DIR = "camel.jbang.dataDir";

    /**
     * Whether to keep going when routes fail to load or compile, leaving those routes out, and to keep unresolved
     * property placeholders as they are and ignore missing properties files. For development and tooling only.
     */
    @Metadata(description = "Whether to keep going when routes fail to load or compile, leaving those routes out, and to"
                            + " keep unresolved property placeholders as they are and ignore missing properties files. For"
                            + " development and tooling only.",
              javaType = "boolean", label = "advanced")
    public static final String IGNORE_LOADING_ERROR = "camel.jbang.ignoreLoadingError";

    /**
     * Whether the beans of bean annotations (Camel BindToRegistry, Spring Bean and Quarkus Produces methods) are
     * created when first looked up, instead of at startup. This can help with class loading issues.
     */
    @Metadata(description = "Whether the beans of bean annotations (Camel BindToRegistry, Spring Bean and Quarkus"
                            + " Produces methods) are created when first looked up, instead of at startup. This can help"
                            + " with class loading issues.",
              javaType = "boolean", label = "advanced")
    public static final String LAZY_BEAN = "camel.jbang.lazyBean";

    /**
     * Whether camel run asks in the terminal for the value of a property placeholder that is not configured, instead of
     * failing. Needs an interactive terminal.
     */
    @Metadata(description = "Whether camel run asks in the terminal for the value of a property placeholder that is not"
                            + " configured, instead of failing. Needs an interactive terminal.",
              javaType = "boolean", label = "advanced")
    public static final String PROMPT = "camel.jbang.prompt";

    /**
     * Directory where Camel writes the classes that it compiles at runtime from Java and Groovy sources.
     */
    @Metadata(description = "Directory where Camel writes the classes that it compiles at runtime from Java and Groovy"
                            + " sources.",
              javaType = "String", defaultValue = ".camel-jbang/compile", label = "advanced")
    public static final String COMPILE_WORK_DIR = "camel.jbang.compileWorkDir";

    /**
     * Health check at /observe/health on local HTTP server (port 8080 by default)
     */
    @Deprecated
    @Metadata(description = "Health check at /observe/health on local HTTP server (port 8080 by default)",
              javaType = "boolean", defaultValue = "false", deprecationNote = "Deprecated: use observe instead")
    public static final String HEALTH = "camel.jbang.health";

    /**
     * Metrics (Micrometer and Prometheus) at /observe/metrics on local HTTP server (port 8080 by default) when running
     * standalone Camel
     */
    @Deprecated
    @Metadata(description = "Metrics (Micrometer and Prometheus) at /observe/metrics on local HTTP server (port 8080 by default) when running standalone Camel",
              javaType = "boolean", defaultValue = "false", deprecationNote = "Deprecated: use observe instead")
    public static final String METRICS = "camel.jbang.metrics";

    /**
     * Whether to turn on the developer console on the local HTTP server (port 8080 by default): at /q/dev with camel
     * run and the camel-main runtime, at /actuator/camel with Spring Boot, and at /q/camel/dev-console with Quarkus. An
     * exported project has it with the dev profile only.
     */
    @Metadata(description = "Whether to turn on the developer console on the local HTTP server (port 8080 by default): at"
                            + " /q/dev with camel run and the camel-main runtime, at /actuator/camel with Spring Boot, and"
                            + " at /q/camel/dev-console with Quarkus. An exported project has it with the dev profile only.",
              javaType = "boolean", security = "insecure:dev")
    public static final String CONSOLE = "camel.jbang.console";

    /**
     * Embed dev/diagnostics MCP tools on the local HTTP management server (/mcp by default)
     */
    @Metadata(description = "Embed dev/diagnostics MCP tools on the local HTTP management server (/mcp by default)",
              javaType = "boolean", security = "insecure:dev")
    public static final String MCP = "camel.jbang.mcp";

    /**
     * Swagger UI for REST OpenAPI at /q/openapi on local HTTP server (port 8080 by default)
     */
    @Metadata(description = "Swagger UI for REST OpenAPI at /q/openapi on local HTTP server (port 8080 by default)",
              javaType = "boolean", security = "insecure:dev")
    public static final String OPENAPI_UI = "camel.jbang.openapiUi";

    /**
     * Whether to log more about startup, such as the dependencies that are resolved and downloaded.
     */
    @Metadata(description = "Whether to log more about startup, such as the dependencies that are resolved and"
                            + " downloaded.",
              javaType = "boolean")
    public static final String VERBOSE = "camel.jbang.verbose";

    /**
     * Camel version to run or export with, when it is not the version of the Camel CLI. camel run then runs the
     * integration in a new JVM with JBang (Camel 4.0 or newer, not from the Camel launcher), and camel export uses it
     * for the Camel dependencies of the project.
     */
    @Metadata(description = "Camel version to run or export with, when it is not the version of the Camel CLI. camel run"
                            + " then runs the integration in a new JVM with JBang (Camel 4.0 or newer, not from the Camel"
                            + " launcher), and camel export uses it for the Camel dependencies of the project.",
              javaType = "String")
    public static final String CAMEL_VERSION = "camel.jbang.camel-version";

    /**
     * Whether to record with Java Flight Recorder, saving the recording on exit to a .jfr file named after the
     * integration.
     */
    @Metadata(description = "Whether to record with Java Flight Recorder, saving the recording on exit to a .jfr file"
                            + " named after the integration.",
              javaType = "boolean")
    public static final String JFR = "camel.jbang.jfr";

    /**
     * Java Flight Recorder settings to record with: default (low overhead) or profile (more detail), as the JDK
     * provides them. Setting it turns on the recording too.
     */
    @Metadata(description = "Java Flight Recorder settings to record with: default (low overhead) or profile (more"
                            + " detail), as the JDK provides them. Setting it turns on the recording too.",
              javaType = "String", defaultValue = "default")
    public static final String JFR_PROFILE = "camel.jbang.jfr-profile";

    /**
     * Whether the Camel CLI may download dependencies from remote Maven repositories. When false it works offline, with
     * the local Maven repository only.
     */
    @Metadata(description = "Whether the Camel CLI may download dependencies from remote Maven repositories. When false"
                            + " it works offline, with the local Maven repository only.",
              javaType = "boolean", defaultValue = "true")
    public static final String DOWNLOAD = "camel.jbang.download";

    /**
     * Whether to check the remote Maven repositories on every download for newer SNAPSHOT versions and metadata,
     * instead of using what is already in the local Maven repository.
     */
    @Metadata(description = "Whether to check the remote Maven repositories on every download for newer SNAPSHOT versions"
                            + " and metadata, instead of using what is already in the local Maven repository.",
              javaType = "boolean", defaultValue = "false")
    public static final String FRESH = "camel.jbang.fresh";

    /**
     * Whether to scan the JARs that camel run downloads for Camel configuration classes and Spring or Quarkus beans, so
     * the routes can use them.
     */
    @Metadata(description = "Whether to scan the JARs that camel run downloads for Camel configuration classes and Spring"
                            + " or Quarkus beans, so the routes can use them.",
              javaType = "boolean", label = "advanced")
    public static final String PACKAGE_SCAN_JARS = "camel.jbang.packageScanJars";

    /**
     * Camel Spring Boot version (of camel-spring-boot-bom) in the project that camel export creates with the
     * spring-boot runtime. By default the Camel version: camel.jbang.camel-version, else the version of the Camel CLI.
     */
    @Metadata(description = "Camel Spring Boot version (of camel-spring-boot-bom) in the project that camel export"
                            + " creates with the spring-boot runtime. By default the Camel version:"
                            + " camel.jbang.camel-version, else the version of the Camel CLI.",
              javaType = "String", label = "spring-boot")
    public static final String CAMEL_SPRING_BOOT_VERSION = "camel.jbang.camelSpringBootVersion";

    private CamelJBangConstants() {
    }

}
