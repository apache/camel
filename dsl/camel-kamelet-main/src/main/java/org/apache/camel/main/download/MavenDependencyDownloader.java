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

import java.io.File;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.main.util.VersionHelper;
import org.apache.camel.main.util.XmlHelper;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.tooling.maven.MavenArtifact;
import org.apache.camel.tooling.maven.MavenArtifactDescriptor;
import org.apache.camel.tooling.maven.MavenDownloader;
import org.apache.camel.tooling.maven.MavenDownloaderImpl;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.camel.tooling.maven.MavenResolutionException;
import org.apache.camel.tooling.maven.RemoteArtifactDownloadListener;
import org.apache.camel.tooling.maven.RepositoryResolver;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MavenDependencyDownloader extends ServiceSupport implements DependencyDownloader {

    private static final String MINIMUM_QUARKUS_VERSION = "2.0.0";

    private static final Logger LOG = LoggerFactory.getLogger(MavenDependencyDownloader.class);

    private BootClasspath bootClasspath;
    private DownloadThreadPool threadPool;
    private boolean verbose;
    private ClassLoader classLoader;
    private CamelContext camelContext;
    private final Set<DownloadListener> downloadListeners = new LinkedHashSet<>();
    private final Set<ArtifactDownloadListener> artifactDownloadListeners = new LinkedHashSet<>();
    private final Map<String, DownloadRecord> downloadRecords = new HashMap<>();
    // the artifacts already resolved for the class loader (groupId:artifactId:classifier:extension -> artifact): their
    // version is managed in the next resolutions, so a library is not loaded again in another version
    private final Map<String, MavenGav> loaded = new ConcurrentHashMap<>();
    // the artifacts (groupId:artifactId) that a dependency with a scope other than compile (such as
    // camel-observability-services#runtime) brings: they are not reported as required dependencies, as that dependency
    // already provides them. They are still downloaded and added to the classpath
    private final Set<String> providedByScoped = ConcurrentHashMap.newKeySet();
    private KnownReposResolver knownReposResolver;
    private VersionResolver versionResolver;
    private boolean download = true;
    private boolean preferLocal;

    // all maven-resolver work is delegated to camel-tooling-maven
    private MavenDownloader mavenDownloader;

    // repository URLs set from "camel.jbang.repos" property or --repos option.
    private String repositories;
    // the extra default repositories, or null for the ones of the camel.extra.repos system property
    private String extraRepositories;
    private boolean fresh;

    // settings.xml and settings-security.xml locations to be passed to MavenDownloader from camel-tooling-maven
    private String mavenSettings;
    private String mavenSettingsSecurity;
    // to make it easy to turn off maven central/snapshot
    boolean mavenCentralEnabled = true;
    boolean mavenApacheSnapshotEnabled = true;

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    public ClassLoader getClassLoader() {
        return classLoader;
    }

    public void setClassLoader(ClassLoader classLoader) {
        this.classLoader = classLoader;
    }

    public boolean isVerbose() {
        return verbose;
    }

    public void setVerbose(boolean verbose) {
        this.verbose = verbose;
    }

    public KnownReposResolver getKnownReposResolver() {
        return knownReposResolver;
    }

    public void setKnownReposResolver(KnownReposResolver knownReposResolver) {
        this.knownReposResolver = knownReposResolver;
    }

    @Override
    public RepositoryResolver getRepositoryResolver() {
        if (mavenDownloader != null) {
            return mavenDownloader.getRepositoryResolver();
        } else {
            return null;
        }
    }

    @Override
    public VersionResolver getVersionResolver() {
        return versionResolver;
    }

    @Override
    public void setVersionResolver(VersionResolver versionResolver) {
        this.versionResolver = versionResolver;
    }

    @Override
    public void addDownloadListener(DownloadListener downloadListener) {
        CamelContextAware.trySetCamelContext(downloadListener, getCamelContext());
        downloadListeners.add(downloadListener);
    }

    @Override
    public void addArtifactDownloadListener(ArtifactDownloadListener downloadListener) {
        CamelContextAware.trySetCamelContext(downloadListener, getCamelContext());
        artifactDownloadListeners.add(downloadListener);
    }

    @Override
    public String getRepositories() {
        return repositories;
    }

    public String getExtraRepositories() {
        return extraRepositories;
    }

    /**
     * The extra default repositories (comma-separated URLs or id=url pairs, empty for none), used in addition to Maven
     * Central, the Maven settings and the repositories. When not set, they are the ones of the camel.extra.repos system
     * property, else the camel.default.extra.repos.default.value system property.
     */
    public void setExtraRepositories(String extraRepositories) {
        this.extraRepositories = extraRepositories;
    }

    @Override
    public void setRepositories(String repositories) {
        this.repositories = repositories;
    }

    @Override
    public boolean isFresh() {
        return fresh;
    }

    @Override
    public void setFresh(boolean fresh) {
        this.fresh = fresh;
    }

    public boolean isDownload() {
        return download;
    }

    public void setDownload(boolean download) {
        this.download = download;
    }

    @Override
    public boolean isPreferLocal() {
        return preferLocal;
    }

    @Override
    public void setPreferLocal(boolean preferLocal) {
        this.preferLocal = preferLocal;
    }

    @Override
    public String getMavenSettings() {
        return mavenSettings;
    }

    @Override
    public void setMavenSettings(String mavenSettings) {
        this.mavenSettings = mavenSettings;
    }

    @Override
    public String getMavenSettingsSecurity() {
        return mavenSettingsSecurity;
    }

    @Override
    public void setMavenSettingsSecurity(String mavenSettingsSecurity) {
        this.mavenSettingsSecurity = mavenSettingsSecurity;
    }

    @Override
    public boolean isMavenCentralEnabled() {
        return mavenCentralEnabled;
    }

    @Override
    public void setMavenCentralEnabled(boolean mavenCentralEnabled) {
        this.mavenCentralEnabled = mavenCentralEnabled;
    }

    @Override
    public boolean isMavenApacheSnapshotEnabled() {
        return mavenApacheSnapshotEnabled;
    }

    @Override
    public void setMavenApacheSnapshotEnabled(boolean mavenApacheSnapshotEnabled) {
        this.mavenApacheSnapshotEnabled = mavenApacheSnapshotEnabled;
    }

    @Override
    public void downloadDependencyWithParent(String parentGav, String groupId, String artifactId, String version) {
        doDownloadDependencyWithParent(parentGav, groupId, artifactId, version, true, false, null);
    }

    @Override
    public void downloadDependency(String groupId, String artifactId, String version) {
        downloadDependency(groupId, artifactId, version, true);
    }

    @Override
    public void downloadDependency(String groupId, String artifactId, String version, String extraRepos) {
        doDownloadDependency(groupId, artifactId, version, true, false, extraRepos);
    }

    @Override
    public void downloadHiddenDependency(String groupId, String artifactId, String version) {
        doDownloadDependency(groupId, artifactId, version, true, true, null);
    }

    @Override
    public void downloadDependency(String groupId, String artifactId, String version, boolean transitively) {
        doDownloadDependency(groupId, artifactId, version, transitively, false, null);
    }

    @Override
    public void downloadRequiredDependency(String groupId, String artifactId, String version) {
        doDownloadDependencyWithParent(null, groupId, artifactId, version, true, false, null, true);
    }

    protected void doDownloadDependency(
            String groupId, String artifactId, String version, boolean transitively,
            boolean hidden, String extraRepos) {
        doDownloadDependencyWithParent(null, groupId, artifactId, version, transitively, hidden, extraRepos);
    }

    protected void doDownloadDependencyWithParent(
            String parentGav,
            String groupId, String artifactId, String version, boolean transitively,
            boolean hidden, String extraRepos) {
        doDownloadDependencyWithParent(parentGav, groupId, artifactId, version, transitively, hidden, extraRepos, false);
    }

    /**
     * @param required whether to throw a {@link DownloadException} when the dependency cannot be downloaded, instead of
     *                 logging the error
     */
    protected void doDownloadDependencyWithParent(
            String parentGav,
            String groupId, String artifactId, String version, boolean transitively,
            boolean hidden, String extraRepos, boolean required) {
        MavenGav gav = prepare(groupId, artifactId, version, hidden);
        if (gav != null) {
            doDownload(parentGav, List.of(gav), transitively, extraRepos, required);
        }
    }

    @Override
    public void downloadDependencies(List<MavenGav> gavs, boolean required) {
        List<MavenGav> todo = new ArrayList<>();
        // a dependency with a scope other than compile is downloaded on its own, to know what it brings
        List<MavenGav> scoped = new ArrayList<>();
        for (MavenGav gav : gavs) {
            MavenGav prepared = prepare(gav.getGroupId(), gav.getArtifactId(), gav.getVersion(), false, gav.getScope());
            if (prepared != null) {
                if (isNonCompile(prepared.getScope())) {
                    scoped.add(prepared);
                } else {
                    todo.add(prepared);
                }
            }
        }
        boolean together = false;
        if (todo.size() > 1) {
            try {
                // together: one dependency graph, and the JARs are downloaded in parallel
                doDownload(null, todo, true, null, true);
                together = true;
            } catch (DownloadException e) {
                // one at a time, so only the one that cannot be downloaded fails (or is logged)
                LOG.debug("Cannot download the dependencies together, downloading them one at a time: {}",
                        e.getMessage());
            }
        }
        if (!together) {
            for (MavenGav gav : todo) {
                doDownload(null, List.of(gav), true, null, required);
            }
        }
        for (MavenGav gav : scoped) {
            doDownload(null, List.of(gav), true, null, required);
        }
    }

    /**
     * Whether the scope is one other than compile (a missing scope is compile).
     */
    private static boolean isNonCompile(String scope) {
        return scope != null && !scope.isBlank() && !"compile".equals(scope);
    }

    private static String providedKey(String groupId, String artifactId) {
        return groupId + ":" + artifactId;
    }

    /**
     * Triggers the listeners that a dependency is required, unless a dependency with a scope other than compile already
     * provides it.
     */
    private void fireDownloadDependency(String groupId, String artifactId, String version) {
        if (providedByScoped.contains(providedKey(groupId, artifactId))) {
            LOG.debug("Dependency: {}:{} is provided by a dependency with a scope other than compile", groupId,
                    artifactId);
            return;
        }
        for (DownloadListener listener : downloadListeners) {
            listener.onDownloadDependency(groupId, artifactId, version);
        }
    }

    /**
     * Prepares a dependency to download: resolves its version and triggers the listeners.
     *
     * @return the dependency to download, or null when there is nothing to download (it is on the classpath, or has no
     *         version)
     */
    private MavenGav prepare(String groupId, String artifactId, String version, boolean hidden) {
        return prepare(groupId, artifactId, version, hidden, null);
    }

    private MavenGav prepare(String groupId, String artifactId, String version, boolean hidden, String scope) {
        if (versionResolver != null && version != null) {
            version = versionResolver.resolve(version);
        }

        if (!hidden) {
            // trigger listener
            fireDownloadDependency(groupId, artifactId, version);
        }

        // when running jbang directly then the CP has some existing camel components
        // that essentially is not needed to be downloaded, but we need the listener to trigger
        // to capture that the GAV is required for running the application
        // (a dependency with a scope other than compile is resolved, to know what it brings)
        if (bootClasspath != null && sharesBootClasspath() && !isNonCompile(scope)) {
            // is it already on classpath
            String target = artifactId;
            if (version != null) {
                target = target + "-" + version;
            }
            if (bootClasspath.contains(target)) {
                // already on classpath
                return null;
            }
        }

        // we need version to be able to download from maven
        if (ObjectHelper.isEmpty(version)) {
            return null;
        }
        MavenGav answer = MavenGav.fromCoordinates(groupId, artifactId, version, null, null);
        answer.setScope(scope);
        return answer;
    }

    private void doDownload(
            String parentGav, List<MavenGav> gavs, boolean transitively, String extraRepos, boolean required) {
        List<String> deps = gavs.stream().map(MavenGav::toString).toList();
        threadPool.download(LOG, () -> {
            // include Apache snapshot to make it easy to use upcoming releases
            boolean useApacheSnapshots = gavs.stream()
                    .anyMatch(g -> "org.apache.camel".equals(g.getGroupId()) && g.getVersion().contains("SNAPSHOT"));

            // include extra repositories (if any) - these will be used in addition
            // to the ones detected from ~/.m2/settings.xml and configured in
            // org.apache.camel.main.download.MavenDependencyDownloader#repos
            Set<String> extraRepositories = new LinkedHashSet<>(resolveExtraRepositories(extraRepos));
            if (knownReposResolver != null) {
                // and from known extra repositories (if any)
                for (MavenGav g : gavs) {
                    String known = knownReposResolver.getRepo(g.getArtifactId());
                    extraRepositories.addAll(resolveExtraRepositories(known));
                }
            }

            // what a dependency with a scope other than compile brings is not reported as required, so everything is
            // resolved, also what is on the classpath already (it is not added to the class loader again)
            boolean scoped = !gavs.isEmpty() && gavs.stream().allMatch(g -> isNonCompile(g.getScope()));

            // what is already on the classpath is left out (with its dependencies), so it is not downloaded
            Predicate<MavenGav> available = sharesBootClasspath() && !scoped
                    ? a -> bootClasspath != null && bootClasspath.containsJar(a.getArtifactId(), a.getVersion(),
                            a.getClassifier())
                    : null;
            List<MavenArtifact> artifacts = resolveDependenciesViaAether(parentGav, deps, extraRepositories,
                    transitively, useApacheSnapshots, available, List.copyOf(loaded.values()));
            for (MavenArtifact a : artifacts) {
                loaded.putIfAbsent(managementKey(a.getGav()), a.getGav());
            }
            if (scoped) {
                Set<String> requested = new LinkedHashSet<>();
                for (MavenGav g : gavs) {
                    requested.add(providedKey(g.getGroupId(), g.getArtifactId()));
                }
                for (MavenArtifact a : artifacts) {
                    String key = providedKey(a.getGav().getGroupId(), a.getGav().getArtifactId());
                    if (!requested.contains(key)) {
                        providedByScoped.add(key);
                    }
                }
            }
            List<File> files = new ArrayList<>();
            if (verbose) {
                LOG.info("Dependencies: {} -> [{}]", String.join(", ", deps), artifacts);
            } else {
                LOG.debug("Dependencies: {} -> [{}]", String.join(", ", deps), artifacts);
            }

            for (MavenArtifact a : artifacts) {
                File file = a.getFile();
                // only add to classpath if not already present (do not trigger listener)
                if (!alreadyOnClasspath(a.getGav().getGroupId(), a.getGav().getArtifactId(),
                        a.getGav().getVersion(), false)) {
                    if (classLoader instanceof DependencyDownloaderClassLoader) {
                        DependencyDownloaderClassLoader ddc = (DependencyDownloaderClassLoader) classLoader;
                        ddc.addFile(file);
                    }
                    files.add(file);
                    if (verbose) {
                        LOG.info("Added classpath: {}", a.getGav());
                    } else {
                        LOG.debug("Added classpath: {}", a.getGav());
                    }
                }
            }

            // trigger listeners after downloaded and added to classloader
            for (File file : files) {
                for (ArtifactDownloadListener listener : artifactDownloadListeners) {
                    listener.onDownloadedFile(file);
                }
            }
            if (!artifacts.isEmpty()) {
                for (MavenGav g : gavs) {
                    for (DownloadListener listener : downloadListeners) {
                        listener.onDownloadedDependency(g.getGroupId(), g.getArtifactId(), g.getVersion());
                    }
                }
            }
            if (!extraRepositories.isEmpty()) {
                for (String repo : extraRepositories) {
                    for (DownloadListener listener : downloadListeners) {
                        listener.onExtraRepository(repo);
                    }
                }
            }

        }, deps, required);
    }

    @Override
    public MavenArtifact downloadArtifact(String groupId, String artifactId, String version) {
        List<MavenArtifact> artifacts = downloadArtifacts(groupId, artifactId, version, false);
        if (artifacts != null && artifacts.size() == 1) {
            return artifacts.get(0);
        }
        return null;
    }

    @Override
    public List<MavenArtifact> downloadArtifacts(String groupId, String artifactId, String version, boolean transitively) {
        String gav = groupId + ":" + artifactId + ":" + version;
        List<String> deps = List.of(gav);

        // include Apache snapshot to make it easy to use upcoming releases
        boolean useApacheSnapshots = "org.apache.camel".equals(groupId) && version.contains("SNAPSHOT");

        List<MavenArtifact> artifacts = resolveDependenciesViaAether(deps, null, transitively, useApacheSnapshots);
        if (verbose) {
            LOG.info("Dependencies: {} -> [{}]", gav, artifacts);
        } else {
            LOG.debug("Dependencies: {} -> [{}]", gav, artifacts);
        }

        return artifacts;
    }

    @Override
    public List<String[]> resolveAvailableVersions(
            String groupId, String artifactId,
            String minimumVersion, String repo) {
        String gav = groupId + ":" + artifactId;
        if (verbose) {
            LOG.info("Downloading available versions: {}", gav);
        } else {
            LOG.debug("Downloading available versions: {}", gav);
        }

        List<String[]> answer = new ArrayList<>();
        try {
            List<MavenGav> gavs = mavenDownloader.resolveAvailableVersions(groupId, artifactId, repo);

            Set<String> extraRepos = repo == null ? null : Collections.singleton(repo);

            for (MavenGav mavenGav : gavs) {
                String v = mavenGav.getVersion();
                if ("camel-spring-boot".equals(artifactId)) {
                    resolveSpringBoot(minimumVersion, v, extraRepos, answer);
                } else if ("camel-quarkus-catalog".equals(artifactId)) {
                    resolveQuarkus(minimumVersion, v, extraRepos, answer);
                } else {
                    answer.add(new String[] { v, null });
                }
            }
        } catch (Exception e) {
            throw new DownloadException(e.getMessage(), e);
        }

        return answer;
    }

    @Override
    public List<String> resolveAvailableVersions(String groupId, String artifactId, boolean fresh) {
        if (verbose) {
            LOG.info("Downloading available versions: {}:{}", groupId, artifactId);
        } else {
            LOG.debug("Downloading available versions: {}:{}", groupId, artifactId);
        }
        try {
            List<String> answer = new ArrayList<>();
            for (MavenGav gav : mavenDownloader.resolveAvailableVersions(groupId, artifactId, null, fresh)) {
                answer.add(gav.getVersion());
            }
            return answer;
        } catch (MavenResolutionException e) {
            throw new DownloadException(e.getMessage(), e);
        }
    }

    @Override
    public MavenArtifactDescriptor resolveArtifactDescriptor(
            String groupId, String artifactId, String version, String repos) {
        String gav = groupId + ":" + artifactId + ":" + version;
        if (verbose) {
            LOG.info("Reading artifact descriptor: {}", gav);
        } else {
            LOG.debug("Reading artifact descriptor: {}", gav);
        }
        try {
            return mavenDownloader.resolveArtifactDescriptor(gav, resolveExtraRepositories(repos));
        } catch (MavenResolutionException e) {
            throw new DownloadException(e.getMessage(), e);
        }
    }

    private void resolveQuarkus(String minimumVersion, String camelVersion, Set<String> extraRepos, List<String[]> answer)
            throws Exception {
        if (VersionHelper.isGE(camelVersion, MINIMUM_QUARKUS_VERSION)) {
            String cv = resolveCamelVersionByQuarkusVersion(camelVersion, extraRepos);
            if (cv != null && VersionHelper.isGE(cv, minimumVersion)) {
                answer.add(new String[] { cv, camelVersion });
            }
        }
    }

    private void resolveSpringBoot(String minimumVersion, String v, Set<String> extraRepos, List<String[]> answer)
            throws Exception {
        String sbv = null;
        if (VersionHelper.isGE(v, minimumVersion)) {
            sbv = resolveSpringBootVersionByCamelVersion(v, extraRepos);
        }
        answer.add(new String[] { v, sbv });
    }

    public boolean alreadyOnClasspath(String groupId, String artifactId, String version) {
        return alreadyOnClasspath(groupId, artifactId, version, true);
    }

    private boolean alreadyOnClasspath(String groupId, String artifactId, String version, boolean listener) {
        // if no artifact then regard this as okay
        if (artifactId == null) {
            return true;
        }

        if (versionResolver != null && version != null) {
            version = versionResolver.resolve(version);
        }

        String target = artifactId;
        if (version != null) {
            target = target + "-" + version;
        }

        if (bootClasspath != null && sharesBootClasspath() && bootClasspath.contains(target)) {
            if (listener) {
                fireDownloadDependency(groupId, artifactId, version);
            }
            // already on classpath
            return true;
        }

        if (classLoader instanceof URLClassLoader) {
            // create path like target to match against the file url (the dots of the artifact id are kept)
            String urlTarget = groupId.replace('.', '/') + "/" + artifactId;
            urlTarget += "/" + version + "/" + target + ".jar";
            urlTarget = FileUtil.normalizePath(urlTarget); // windows vs linux
            URLClassLoader ucl = (URLClassLoader) classLoader;
            for (URL u : ucl.getURLs()) {
                String s = u.toString();
                s = FileUtil.normalizePath(s);
                if (s.contains(urlTarget)) {
                    // trigger listener
                    if (listener) {
                        fireDownloadDependency(groupId, artifactId, version);
                    }
                    // already on classpath
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public void onLoadingKamelet(String name) {
        // trigger listener
        for (DownloadListener listener : downloadListeners) {
            listener.onLoadingKamelet(name);
        }
    }

    @Override
    public DownloadRecord getDownloadState(String groupId, String artifactId, String version) {
        return downloadRecords.get(groupId + ":" + artifactId + ":" + version);
    }

    @Override
    public Collection<DownloadRecord> downloadRecords() {
        return downloadRecords.values();
    }

    private Set<String> resolveExtraRepositories(String repositoryList) {
        Set<String> repositories = new LinkedHashSet<>();
        if (repositoryList != null) {
            for (String repo : repositoryList.split("\\s*,\\s*")) {
                try {
                    URL url = URI.create(repo).toURL();
                    if (url.getHost().equals("repo1.maven.org")) {
                        continue;
                    }
                    repositories.add(url.toExternalForm());
                } catch (MalformedURLException e) {
                    LOG.warn("Cannot use {} URL: {}. Skipping.", repo, e.getMessage(), e);
                }
            }
        }
        return repositories;
    }

    @Override
    protected void doBuild() {
        if (classLoader == null && camelContext != null) {
            classLoader = camelContext.getApplicationContextClassLoader();
        }
        threadPool = new DownloadThreadPool(this);
        threadPool.setVerbose(verbose);
        threadPool.setCamelContext(camelContext);
        ServiceHelper.buildService(threadPool);

        MavenDownloaderImpl mavenDownloaderImpl = new MavenDownloaderImpl();
        mavenDownloaderImpl.setMavenSettingsLocation(mavenSettings);
        mavenDownloaderImpl.setMavenSettingsSecurityLocation(mavenSettingsSecurity);
        mavenDownloaderImpl.setMavenCentralEnabled(mavenCentralEnabled);
        mavenDownloaderImpl.setMavenApacheSnapshotEnabled(mavenApacheSnapshotEnabled);
        mavenDownloaderImpl.setRepos(repositories);
        mavenDownloaderImpl.setExtraRepos(extraRepositories);
        mavenDownloaderImpl.setFresh(fresh);
        mavenDownloaderImpl.setOffline(!download);
        mavenDownloaderImpl.setPreferLocal(preferLocal);
        // use listener to keep track of which JARs was downloaded from a remote Maven repo (and how long time it took)
        mavenDownloaderImpl.setRemoteArtifactDownloadListener(new RemoteArtifactDownloadListener() {
            @Override
            public void artifactDownloading(String groupId, String artifactId, String version, String repoId, String repoUrl) {
                String gav = groupId + ":" + artifactId + ":" + version;
                if (verbose) {
                    LOG.info("Downloading: {} from: {}@{}", gav, repoId, repoUrl);
                } else {
                    LOG.debug("Downloading: {} from: {}@{}", gav, repoId, repoUrl);
                }
            }

            @Override
            public void artifactDownloaded(
                    String groupId, String artifactId, String version, String repoId, String repoUrl, long elapsed) {
                String gav = groupId + ":" + artifactId + ":" + version;
                downloadRecords.put(gav, new DownloadRecord(groupId, artifactId, version, repoId, repoUrl, elapsed));
                if (verbose) {
                    LOG.info("Downloaded: {} (took: {}ms) from: {}@{}", gav, elapsed, repoId, repoUrl);
                } else {
                    LOG.debug("Downloaded: {} (took: {}ms) from: {}@{}", gav, elapsed, repoId, repoUrl);
                }
            }
        });
        ServiceHelper.buildService(mavenDownloaderImpl);

        mavenDownloader = mavenDownloaderImpl;
    }

    private static String managementKey(MavenGav gav) {
        return gav.getGroupId() + ":" + gav.getArtifactId() + ":" + Objects.toString(gav.getClassifier(), "") + ":"
               + Objects.toString(gav.getPackaging(), "");
    }

    /**
     * Whether the class loader the JARs are added to sees the classpath the JVM was started with, so what is on it is
     * not added (nor downloaded) again. A class loader without the application class loader as parent, such as for
     * Hawtio, gets all the JARs.
     */
    private boolean sharesBootClasspath() {
        if (classLoader == null) {
            return true;
        }
        ClassLoader app = ClassLoader.getSystemClassLoader();
        for (ClassLoader cl = classLoader; cl != null; cl = cl.getParent()) {
            if (cl == app) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected void doInit() {
        bootClasspath = BootClasspath.of(System.getProperty("java.class.path"));
        ServiceHelper.initService(versionResolver, threadPool, mavenDownloader);
    }

    @Override
    protected void doStart() throws Exception {
        ServiceHelper.startService(threadPool, mavenDownloader, versionResolver);
    }

    @Override
    protected void doStop() {
        ServiceHelper.stopAndShutdownServices(versionResolver, mavenDownloader, threadPool);
    }

    public List<MavenArtifact> resolveDependenciesViaAether(
            List<String> depIds,
            Set<String> extraRepositories, boolean transitively, boolean useApacheSnapshots) {
        return resolveDependenciesViaAether(null, depIds, extraRepositories, transitively,
                useApacheSnapshots);
    }

    public List<MavenArtifact> resolveDependenciesViaAether(
            String parentGav,
            List<String> depIds, Set<String> extraRepositories,
            boolean transitively, boolean useApacheSnapshots) {
        return resolveDependenciesViaAether(parentGav, depIds, extraRepositories, transitively, useApacheSnapshots, null);
    }

    /**
     * @param available the artifacts that are already available (such as on the classpath), which are left out together
     *                  with their dependencies, or null to resolve them all
     */
    public List<MavenArtifact> resolveDependenciesViaAether(
            String parentGav,
            List<String> depIds, Set<String> extraRepositories,
            boolean transitively, boolean useApacheSnapshots, Predicate<MavenGav> available) {
        return resolveDependenciesViaAether(parentGav, depIds, extraRepositories, transitively, useApacheSnapshots,
                available, null);
    }

    /**
     * @param available the artifacts that are already available (such as on the classpath), which are left out together
     *                  with their dependencies, or null to resolve them all
     * @param managed   the artifacts whose version is used for the transitive dependencies on them (such as the ones
     *                  already loaded), or null
     */
    public List<MavenArtifact> resolveDependenciesViaAether(
            String parentGav,
            List<String> depIds, Set<String> extraRepositories,
            boolean transitively, boolean useApacheSnapshots, Predicate<MavenGav> available,
            Collection<MavenGav> managed) {
        try {
            return mavenDownloader.resolveArtifacts(parentGav, depIds, extraRepositories, transitively, useApacheSnapshots,
                    available, managed);
        } catch (MavenResolutionException e) {
            String repos = (e.getRepositories() == null || e.getRepositories().isEmpty())
                    ? "(empty URL list)"
                    : String.join(", ", e.getRepositories());
            String msg = "Cannot resolve dependencies in " + repos;
            throw new DownloadException(msg, e);
        } catch (RuntimeException e) {
            throw new DownloadException("Unknown error occurred while trying to resolve dependencies", e);
        }
    }

    private String resolveCamelVersionByQuarkusVersion(String quarkusVersion, Set<String> extraRepos)
            throws Exception {
        String gav = "org.apache.camel.quarkus" + ":" + "camel-quarkus" + ":pom:" + quarkusVersion;

        try {
            List<MavenArtifact> artifacts = resolveDependenciesViaAether(List.of(gav), extraRepos, false, false);
            if (!artifacts.isEmpty()) {
                MavenArtifact ma = artifacts.get(0);
                if (ma != null && ma.getFile() != null) {
                    String name = ma.getFile().getAbsolutePath();
                    File file = new File(name);
                    if (file.exists()) {
                        DocumentBuilderFactory dbf = XmlHelper.createDocumentBuilderFactory();
                        DocumentBuilder db = dbf.newDocumentBuilder();
                        Document dom = db.parse(file);
                        // the camel version is in <parent>
                        NodeList nl = dom.getElementsByTagName("parent");
                        if (nl.getLength() == 1) {
                            Element node = (Element) nl.item(0);
                            return node.getElementsByTagName("version").item(0).getTextContent();
                        }
                    }
                }
            }
        } catch (DownloadException ex) {
            // Artifact may not exist on repository, just skip it
            LOG.debug(ex.getMessage(), ex);
        }

        return null;
    }

    private String resolveSpringBootVersionByCamelVersion(String camelVersion, Set<String> extraRepos)
            throws Exception {
        String gav;
        if (VersionHelper.isGE(camelVersion, "4.15.0")) {
            gav = "org.apache.camel:camel-parent:pom:" + camelVersion;
        } else {
            gav = "org.apache.camel.springboot:spring-boot:pom:" + camelVersion;
        }

        List<MavenArtifact> artifacts = resolveDependenciesViaAether(List.of(gav), extraRepos, false, false);
        if (!artifacts.isEmpty()) {
            MavenArtifact ma = artifacts.get(0);
            if (ma != null && ma.getFile() != null) {
                String name = ma.getFile().getAbsolutePath();
                File file = new File(name);
                if (file.exists()) {
                    DocumentBuilderFactory dbf = XmlHelper.createDocumentBuilderFactory();
                    DocumentBuilder db = dbf.newDocumentBuilder();
                    Document dom = db.parse(file);
                    // the camel version is in <properties>
                    NodeList nl = dom.getElementsByTagName("properties");
                    if (nl.getLength() > 0) {
                        Element node = (Element) nl.item(0);
                        NodeList springBootVersionNodeList = node.getElementsByTagName("spring-boot-version");
                        if (springBootVersionNodeList.getLength() > 0) {
                            return springBootVersionNodeList.item(0).getTextContent();
                        }
                    }
                }
            }
        }

        return null;
    }

}
