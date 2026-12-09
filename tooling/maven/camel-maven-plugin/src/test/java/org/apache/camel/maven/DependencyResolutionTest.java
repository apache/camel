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
package org.apache.camel.maven;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Build;
import org.apache.maven.model.Plugin;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.plugin.descriptor.MojoDescriptor;
import org.apache.maven.plugin.descriptor.PluginDescriptor;
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.project.MavenProject;
import org.codehaus.mojo.exec.AbstractExecMojo;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResult;
import org.eclipse.aether.resolution.DependencyRequest;
import org.eclipse.aether.resolution.DependencyResolutionException;
import org.eclipse.aether.resolution.DependencyResult;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The paths of the plugin that resolve Camel artifacts which are not in the dependency tree of the plugin, so the
 * invoker ITs cannot reach them: the artifacts that camel:dev and camel:debug add, and the extra plugin dependency
 * (such as camel-kamelet-main) whose resolution failures are tolerated.
 */
class DependencyResolutionTest {

    private static final String PLUGIN_VERSION = "1.2.3";
    private static final String PROJECT_CAMEL_VERSION = "4.0.0";

    private final RepositorySystem repositorySystem = mock(RepositorySystem.class);
    private final Log log = mock(Log.class);
    private final List<RemoteRepository> pluginRepositories
            = List.of(new RemoteRepository.Builder("plugins", "default", "https://plugins.example.org").build());
    private final List<DependencyRequest> requests = new ArrayList<>();

    @Test
    void devAddsModelineFromPluginRepositoriesInResolutionOrder() throws Exception {
        // not sorted, so a hash based set would very likely change the order
        List<String> resolved = List.of("camel-dsl-modeline", "zeta", "alpha", "mid", "beta", "omega", "gamma");
        when(repositorySystem.resolveDependencies(any(), any())).thenAnswer(invocation -> {
            DependencyRequest request = invocation.getArgument(1);
            requests.add(request);
            return result(request, resolved.toArray(new String[0]));
        });

        List<Artifact> classpath = configure(new DevMojo(repositorySystem)).getClasspath();

        assertThat(requests).hasSize(1);
        assertThat(requests.get(0).getCollectRequest().getRoot().getArtifact())
                .hasToString("org.apache.camel:camel-dsl-modeline:jar:" + PLUGIN_VERSION);
        // Maven resolves the dependencies of a plugin from the plugin repositories
        assertThat(requests.get(0).getCollectRequest().getRepositories()).isEqualTo(pluginRepositories);
        // the classpath order is the resolution order
        assertThat(classpath).extracting(Artifact::getArtifactId).containsExactlyElementsOf(resolved);
        assertThat(classpath).allSatisfy(artifact -> assertThat(artifact.getFile()).isNotNull());
    }

    @Test
    void debugAddsCamelDebugAndModeline() throws Exception {
        when(repositorySystem.resolveDependencies(any(), any())).thenAnswer(invocation -> {
            DependencyRequest request = invocation.getArgument(1);
            requests.add(request);
            return result(request, request.getCollectRequest().getRoot().getArtifact().getArtifactId());
        });

        List<Artifact> classpath = configure(new DebugMojo(repositorySystem)).getClasspath();

        assertThat(requests).extracting(request -> request.getCollectRequest().getRoot().getArtifact().toString())
                .containsExactly("org.apache.camel:camel-debug:jar:" + PLUGIN_VERSION,
                        "org.apache.camel:camel-dsl-modeline:jar:" + PLUGIN_VERSION);
        assertThat(classpath).extracting(Artifact::getArtifactId).containsExactly("camel-debug", "camel-dsl-modeline");
    }

    @Test
    void devWarnsWithCauseAndContinuesWhenModelineCannotBeResolved() throws Exception {
        DependencyResolutionException failure = new DependencyResolutionException(
                new DependencyResult(new DependencyRequest()), "Failed to collect dependencies",
                new IllegalStateException("401 Unauthorized"));
        when(repositorySystem.resolveDependencies(any(), any())).thenThrow(failure);

        // camel:dev must still start, without the artifact
        List<Artifact> classpath = configure(new DevMojo(repositorySystem)).getClasspath();

        assertThat(classpath).isEmpty();
        // the exception is logged, as the reason (here 401) is only in its cause
        verify(log).warn(contains("camel-dsl-modeline"), same(failure));
    }

    @Test
    void extraPluginDependencyKeepsResolvedDependenciesWhenSomeFail() throws Exception {
        DependencyResult partial = result(new DependencyRequest(), "camel-main", "camel-base");
        ArtifactResult missing = new ArtifactResult(new ArtifactRequest());
        missing.addException(new IllegalStateException("Could not find artifact org.apache.camel:camel-missing"));
        partial.getArtifactResults().add(missing);
        DependencyResolutionException failure = new DependencyResolutionException(partial, "Could not resolve", null);
        when(repositorySystem.resolveDependencies(any(), any())).thenThrow(failure);

        RunMojo mojo = configure(new RunMojo(repositorySystem));
        mojo.extendedPluginDependencyArtifactId = "camel-kamelet-main";
        setField(mojo, RunMojo.class, "pluginDependencies", List.of(mavenArtifact("camel-kamelet-main")));

        List<Artifact> classpath = mojo.getClasspath();

        // the run goes on with the artifact and the dependencies that could be resolved, not with the artifact alone
        assertThat(classpath).extracting(Artifact::getArtifactId)
                .containsExactly("camel-kamelet-main", "camel-main", "camel-base");
        verify(log).warn(contains("camel-kamelet-main"), same(failure));
    }

    @Test
    void debugUsesTheCamelVersionOfTheProject() throws Exception {
        when(repositorySystem.resolveDependencies(any(), any())).thenAnswer(invocation -> {
            DependencyRequest request = invocation.getArgument(1);
            requests.add(request);
            return result(request);
        });

        DebugMojo mojo = configure(new DebugMojo(repositorySystem));
        // the project uses another Camel version than the plugin
        withProjectArtifacts(mojo, mavenArtifact("camel-core-engine", PROJECT_CAMEL_VERSION));

        mojo.getClasspath();

        // camel-debug and camel-dsl-modeline must match the camel-core of the project, not the plugin
        assertThat(requests).extracting(request -> request.getCollectRequest().getRoot().getArtifact().toString())
                .containsExactly("org.apache.camel:camel-debug:jar:" + PROJECT_CAMEL_VERSION,
                        "org.apache.camel:camel-dsl-modeline:jar:" + PROJECT_CAMEL_VERSION);
    }

    @Test
    void devAddsModelineWhenTheProjectHasCamelDebug() throws Exception {
        when(repositorySystem.resolveDependencies(any(), any())).thenAnswer(invocation -> {
            DependencyRequest request = invocation.getArgument(1);
            requests.add(request);
            return result(request);
        });

        DevMojo mojo = configure(new DevMojo(repositorySystem));
        withProjectArtifacts(mojo, mavenArtifact("camel-core-engine", PROJECT_CAMEL_VERSION),
                mavenArtifact("camel-debug", PROJECT_CAMEL_VERSION));

        mojo.getClasspath();

        // camel-debug in the project must not stop camel:dev from adding camel-dsl-modeline
        assertThat(requests).extracting(request -> request.getCollectRequest().getRoot().getArtifact().toString())
                .containsExactly("org.apache.camel:camel-dsl-modeline:jar:" + PROJECT_CAMEL_VERSION);
        // camel:dev never adds camel-debug, so it must not announce it
        verify(log, never()).info(contains("camel-debug"));
    }

    @Test
    void debugDoesNotAddCamelDebugWhenTheProjectHasIt() throws Exception {
        when(repositorySystem.resolveDependencies(any(), any())).thenAnswer(invocation -> {
            DependencyRequest request = invocation.getArgument(1);
            requests.add(request);
            return result(request);
        });

        DebugMojo mojo = configure(new DebugMojo(repositorySystem));
        withProjectArtifacts(mojo, mavenArtifact("camel-core-engine", PROJECT_CAMEL_VERSION),
                mavenArtifact("camel-debug", PROJECT_CAMEL_VERSION));

        mojo.getClasspath();

        // the camel-debug of the project is kept, only camel-dsl-modeline is added
        assertThat(requests).extracting(request -> request.getCollectRequest().getRoot().getArtifact().toString())
                .containsExactly("org.apache.camel:camel-dsl-modeline:jar:" + PROJECT_CAMEL_VERSION);
    }

    @Test
    void extraPluginDependencyIsOnTheClasspathOnce() throws Exception {
        // a complete resolution result starts with the root artifact itself
        when(repositorySystem.resolveDependencies(any(), any()))
                .thenAnswer(invocation -> result(invocation.getArgument(1), "camel-kamelet-main", "camel-main"));

        RunMojo mojo = configure(new RunMojo(repositorySystem));
        mojo.extendedPluginDependencyArtifactId = "camel-kamelet-main";
        setField(mojo, RunMojo.class, "pluginDependencies", List.of(mavenArtifact("camel-kamelet-main")));

        List<Artifact> classpath = mojo.getClasspath();

        assertThat(classpath).extracting(Artifact::getArtifactId).containsExactly("camel-kamelet-main", "camel-main");
    }

    private <T extends RunMojo> T configure(T mojo) throws Exception {
        PluginDescriptor pluginDescriptor = new PluginDescriptor();
        pluginDescriptor.setVersion(PLUGIN_VERSION);
        // no dependencies declared on the plugin in the project POM
        pluginDescriptor.setPlugin(new Plugin());
        MojoDescriptor mojoDescriptor = new MojoDescriptor();
        mojoDescriptor.setPluginDescriptor(pluginDescriptor);

        MavenProject project = mock(MavenProject.class);
        when(project.getRemotePluginRepositories()).thenReturn(pluginRepositories);
        MavenSession session = mock(MavenSession.class);
        when(session.getRepositorySession()).thenReturn(mock(RepositorySystemSession.class));

        setField(mojo, AbstractExecMojo.class, "project", project);
        setField(mojo, AbstractExecMojo.class, "session", session);
        setField(mojo, RunMojo.class, "pluginDependencies", Collections.emptyList());
        setField(mojo, RunMojo.class, "loggingLevel", "OFF");
        if (mojo instanceof DevMojo) {
            setField(mojo, DevMojo.class, "mojo", new MojoExecution(mojoDescriptor));
        }
        Map<String, Object> pluginContext = new HashMap<>();
        pluginContext.put("pluginDescriptor", pluginDescriptor);
        mojo.setPluginContext(pluginContext);
        mojo.setLog(log);
        return mojo;
    }

    private static void withProjectArtifacts(RunMojo mojo, Artifact... artifacts) throws Exception {
        MavenProject project = (MavenProject) getField(mojo, AbstractExecMojo.class, "project");
        when(project.getGroupId()).thenReturn("com.example");
        when(project.getArtifactId()).thenReturn("app");
        when(project.getVersion()).thenReturn("1.0");
        Build build = new Build();
        build.setOutputDirectory(new File("target/classes").getPath());
        when(project.getBuild()).thenReturn(build);
        when(project.getArtifacts()).thenReturn(Set.of(artifacts));
        setField(mojo, RunMojo.class, "includeProjectDependencies", true);
    }

    private static DependencyResult result(DependencyRequest request, String... artifactIds) {
        DependencyResult result = new DependencyResult(request);
        result.setArtifactResults(new ArrayList<>(
                Stream.of(artifactIds)
                        .map(artifactId -> new ArtifactResult(new ArtifactRequest())
                                .setArtifact(new DefaultArtifact("org.apache.camel", artifactId, "jar", PLUGIN_VERSION)
                                        .setFile(new File(artifactId + ".jar"))))
                        .toList()));
        return result;
    }

    private static Artifact mavenArtifact(String artifactId) {
        return mavenArtifact(artifactId, PLUGIN_VERSION);
    }

    private static Artifact mavenArtifact(String artifactId, String version) {
        Artifact artifact = new org.apache.maven.artifact.DefaultArtifact(
                "org.apache.camel", artifactId, version, Artifact.SCOPE_RUNTIME, "jar", null,
                new DefaultArtifactHandler("jar"));
        artifact.setFile(new File(artifactId + ".jar"));
        return artifact;
    }

    private static Object getField(Object target, Class<?> declaringClass, String name) throws Exception {
        Field field = declaringClass.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void setField(Object target, Class<?> declaringClass, String name, Object value) throws Exception {
        Field field = declaringClass.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
