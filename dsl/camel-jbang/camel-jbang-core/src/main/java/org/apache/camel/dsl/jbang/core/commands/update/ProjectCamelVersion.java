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
package org.apache.camel.dsl.jbang.core.commands.update;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.function.Function;

import org.apache.camel.dsl.jbang.core.common.outdated.Versions;
import org.apache.camel.tooling.maven.MavenGav;
import org.apache.maven.artifact.versioning.ArtifactVersion;
import org.apache.maven.artifact.versioning.ComparableVersion;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.InvalidVersionSpecificationException;
import org.apache.maven.artifact.versioning.Restriction;
import org.apache.maven.artifact.versioning.VersionRange;
import org.apache.maven.model.BuildBase;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.Model;
import org.apache.maven.model.ModelBase;
import org.apache.maven.model.Parent;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.Profile;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;

/**
 * The Camel version of a Maven project, read from its pom.xml, the pom.xml of its modules and of its parents in the
 * project, without Maven and without downloading anything. These are the versions that the upgrade recipes change: the
 * Camel and Camel Spring Boot dependencies, BOMs, plugins and parents, and the version properties that the LTS recipes
 * set, with the profiles that are active by default. A version that is not in these files (such as in a profile that is
 * activated otherwise) is not seen.
 * <p/>
 * With {@link #read(Path, Function)}, a project without a Camel version in its files is also looked up in the Maven
 * repositories: in its parents that are outside of the project, and in the BOMs it imports, such as the
 * {@code quarkus-camel-bom} of a Camel Quarkus project.
 */
final class ProjectCamelVersion {

    // the properties that the LTS recipes set to the Camel version
    private static final List<String> VERSION_PROPERTIES
            = List.of("camel.version", "camel-spring-boot.version", "camel-spring-boot-version", "camel.springboot.version");
    private static final Set<String> CAMEL_GROUP_IDS = Set.of("org.apache.camel", "org.apache.camel.springboot");
    private static final Set<String> CAMEL_BOMS = Set.of("camel-bom", "camel-spring-boot-bom");
    // how many poms of a chain are looked at with and without their profiles that are active by default (the profiles
    // of the other ones are active, as by default)
    private static final int MAX_PROFILE_POMS = 4;
    // how deep the modules and the parents are followed
    private static final int MAX_DEPTH = 10;
    // how deep the BOMs that a BOM imports are followed
    private static final int MAX_BOM_DEPTH = 3;

    /**
     * A Camel version of the project.
     *
     * @param version   the version; for a version range, the newest version it allows (its upper bound), as Maven takes
     *                  the newest release in the range, or its lower bound when it has no upper bound
     * @param where     where it is, such as {@code org.apache.camel:camel-bom in pom.xml}
     * @param range     the version range, such as {@code [4.18.0,4.22.2]}, or null for a version
     * @param unbounded whether the version range has no upper bound, such as {@code [4.18.0,)}: the project can use a
     *                  newer Camel release than any version
     */
    record Found(String version, String where, String range, boolean unbounded) {

        Found(String version, String where) {
            this(version, where, null, false);
        }

        /** Whether the project can use a newer Camel version than the given one, which would downgrade it. */
        boolean isNewerThan(String other) {
            return unbounded || new ComparableVersion(version).compareTo(new ComparableVersion(other)) > 0;
        }

        /** The version, such as 4.22.3, or the version range, such as [4.18.0,4.22.2]. */
        String describe() {
            return range != null ? range : version;
        }
    }

    /**
     * What the poms of a project have.
     *
     * @param version      the newest Camel version
     * @param dependencies the Camel dependencies, as {@code groupId:artifactId}
     * @param libraries    the other dependencies, also the managed ones, that the project gives a version, as
     *                     {@code groupId:artifactId}
     * @param managedBy    the BOMs and the parents outside of the project that are not of Camel, as
     *                     {@code groupId:artifactId}, which can manage the version of other libraries, with their
     *                     version, or an empty one when it is not known
     */
    record Project(
            Optional<Found> version, Set<String> dependencies, Set<String> libraries, Map<String, String> managedBy) {
    }

    // a pom.xml of the project, or a pom of a Maven repository, which has its coordinates
    private record Pom(Model model, Path path, String gav) {
        Pom(Model model, Path path) {
            this(model, path, null);
        }
    }

    private final Path root;
    private final Set<Path> visited = new HashSet<>();
    private final List<Found> found = new ArrayList<>();
    // the Camel dependencies of the project, as groupId:artifactId
    private final Set<String> artifacts = new LinkedHashSet<>();
    // the other dependencies of the project, and what can manage their version
    private final Set<String> libraries = new LinkedHashSet<>();
    private final Map<String, String> managedBy = new LinkedHashMap<>();

    // finds a pom in the Maven repositories, or null to only look at the files of the project
    private final Function<MavenGav, Path> repository;
    // the BOMs of the Maven repositories that were looked at
    private final Set<String> boms = new HashSet<>();

    private ProjectCamelVersion(Path root, Function<MavenGav, Path> repository) {
        this.root = root;
        this.repository = repository;
    }

    /**
     * The newest Camel version of the project, and its Camel dependencies. The Maven repositories are only used when
     * the files of the project have no Camel version.
     *
     * @param pom        the pom.xml of the project
     * @param repository finds a pom in the Maven repositories, or returns null when they do not have it
     */
    static Project read(Path pom, Function<MavenGav, Path> repository) {
        Path path = pom.toAbsolutePath().normalize();
        ProjectCamelVersion detector = new ProjectCamelVersion(path.getParent(), null);
        detector.scan(path, 0);
        if (detector.found.isEmpty() && repository != null) {
            detector = new ProjectCamelVersion(path.getParent(), repository);
            detector.scan(path, 0);
        }
        return new Project(detector.newest(), detector.artifacts, detector.libraries, detector.managedBy);
    }

    /**
     * The newest Camel version of the project, or empty when the pom.xml has none (or cannot be read).
     *
     * @param pom the pom.xml of the project
     */
    static Optional<Found> detect(Path pom) {
        return read(pom, null).version();
    }

    private Optional<Found> newest() {
        Found answer = null;
        for (Found f : found) {
            // a range without an upper bound is newer than any version
            if (answer == null || !answer.unbounded()
                    && (f.unbounded()
                            || new ComparableVersion(f.version()).compareTo(new ComparableVersion(answer.version())) > 0)) {
                answer = f;
            }
        }
        return Optional.ofNullable(answer);
    }

    private void scan(Path pom, int depth) {
        if (depth > MAX_DEPTH || !visited.add(pom)) {
            return;
        }
        Model model = load(pom);
        if (model == null) {
            return;
        }
        // the pom and its parents in the project, which it inherits the declarations of
        List<Pom> chain = chain(new Pom(model, pom));
        // Maven uses the profiles that are active by default of a pom unless another profile of this pom is active,
        // which depends on the build (JDK, properties, ...): the project is looked at with each combination of the
        // poms of the chain that use them
        List<Path> profilePoms = chain.stream()
                .filter(p -> bases(p.model(), true).size() > 1)
                .map(Pom::path)
                .toList();
        List<Path> withProfiles = profilePoms.subList(0, Math.min(profilePoms.size(), MAX_PROFILE_POMS));
        List<Path> alwaysActive = profilePoms.subList(withProfiles.size(), profilePoms.size());
        // the modules, also the ones of the profiles, with their names resolved (such as <module>${app.dir}</module>)
        Set<Path> modules = new LinkedHashSet<>();
        for (int mask = 0; mask < 1 << withProfiles.size(); mask++) {
            Set<Path> active = new HashSet<>(alwaysActive);
            for (int i = 0; i < withProfiles.size(); i++) {
                if ((mask & 1 << i) != 0) {
                    active.add(withProfiles.get(i));
                }
            }
            scan(chain, active);

            Properties properties = properties(chain, active);
            for (ModelBase base : bases(model, active.contains(pom))) {
                for (String module : base.getModules()) {
                    String name = resolve(properties, module);
                    if (!name.contains("${")) {
                        Path path = pom.getParent().resolve(separators(name)).normalize();
                        modules.add(Files.isDirectory(path) ? path.resolve("pom.xml") : path);
                    }
                }
            }
        }
        for (Path module : modules) {
            if (Files.isRegularFile(module)) {
                scan(module, depth + 1);
            }
        }
    }

    /**
     * Looks at the pom and its parents.
     *
     * @param chain  the pom and its parents in the project
     * @param active the poms of the chain whose profiles that are active by default are used
     */
    private void scan(List<Pom> chain, Set<Path> active) {
        Properties properties = properties(chain, active);
        for (String key : VERSION_PROPERTIES) {
            String value = properties.getProperty(key);
            if (value != null) {
                add(resolve(properties, value), "property " + key, file(definedIn(chain, key, active)));
            }
        }
        Parent outside = chain.get(chain.size() - 1).model().getParent();
        if (outside != null) {
            manages(resolve(properties, outside.getGroupId()), outside.getArtifactId(),
                    resolve(properties, outside.getVersion()));
        }
        for (Pom p : chain) {
            String file = file(p);
            Parent parent = p.model().getParent();
            if (parent != null && CAMEL_GROUP_IDS.contains(parent.getGroupId())) {
                add(resolve(properties, parent.getVersion()), "parent " + parent.getGroupId() + ":" + parent.getArtifactId(),
                        file);
            }
            // the declarations of the parents with the properties of this pom, as Maven interpolates them
            for (ModelBase base : bases(p.model(), active.contains(p.path()))) {
                if (base.getDependencyManagement() != null) {
                    dependencies(base.getDependencyManagement().getDependencies(), properties, file);
                    libraries(base.getDependencyManagement().getDependencies(), properties);
                }
                dependencies(base.getDependencies(), properties, file);
                libraries(base.getDependencies(), properties);
                for (Dependency d : base.getDependencies()) {
                    String g = resolve(properties, d.getGroupId());
                    if (g != null && g.startsWith("org.apache.camel")) {
                        artifacts.add(g + ":" + resolve(properties, d.getArtifactId()));
                    }
                }
                BuildBase build = base instanceof Model m ? m.getBuild() : ((Profile) base).getBuild();
                if (build != null) {
                    plugins(build.getPlugins(), properties, file);
                    if (build.getPluginManagement() != null) {
                        plugins(build.getPluginManagement().getPlugins(), properties, file);
                    }
                }
            }
        }
        if (repository != null && found.isEmpty()) {
            imports(chain, active, properties, 0);
        }
    }

    /**
     * Looks for the Camel version in the BOMs that the poms import, such as the quarkus-camel-bom. The ones named after
     * Camel are first, and the others are only looked at when these have none.
     */
    private void imports(List<Pom> chain, Set<Path> active, Properties properties, int depth) {
        List<MavenGav> camel = new ArrayList<>();
        List<MavenGav> others = new ArrayList<>();
        for (Pom p : chain) {
            for (ModelBase base : bases(p.model(), active.contains(p.path()))) {
                if (base.getDependencyManagement() == null) {
                    continue;
                }
                for (Dependency d : base.getDependencyManagement().getDependencies()) {
                    MavenGav gav = "import".equals(d.getScope())
                            ? pomGav(resolve(properties, d.getGroupId()), resolve(properties, d.getArtifactId()),
                                    resolve(properties, d.getVersion()))
                            : null;
                    if (gav != null) {
                        (gav.getArtifactId().contains("camel") ? camel : others).add(gav);
                    }
                }
            }
        }
        for (List<MavenGav> gavs : List.of(camel, others)) {
            for (MavenGav gav : gavs) {
                if (found.isEmpty()) {
                    bom(gav, depth);
                }
            }
        }
    }

    // the Camel version that a BOM of a Maven repository manages
    private void bom(MavenGav gav, int depth) {
        Pom bom = boms.add(name(gav)) ? outside(gav) : null;
        if (bom == null) {
            return;
        }
        List<Pom> chain = chain(bom);
        Properties properties = properties(chain, Set.of());
        for (Pom p : chain) {
            if (p.model().getDependencyManagement() != null) {
                for (Dependency d : p.model().getDependencyManagement().getDependencies()) {
                    if (CAMEL_GROUP_IDS.contains(resolve(properties, d.getGroupId()))) {
                        add(resolve(properties, d.getVersion()), "Camel", name(gav));
                    }
                }
            }
        }
        if (depth < MAX_BOM_DEPTH) {
            imports(chain, Set.of(), properties, depth + 1);
        }
    }

    /** The pom in the Maven repositories, or null when they do not have it. */
    private Pom outside(MavenGav gav) {
        Path path = repository.apply(gav);
        Model model = path != null ? load(path) : null;
        return model != null ? new Pom(model, path, name(gav)) : null;
    }

    private static String name(MavenGav gav) {
        return gav.getGroupId() + ":" + gav.getArtifactId() + ":" + gav.getVersion();
    }

    // null when a part is not known, or the version is a range
    private static MavenGav pomGav(String groupId, String artifactId, String version) {
        if (groupId == null || artifactId == null || version == null || !isVersion(version)
                || (groupId + artifactId).contains("${")) {
            return null;
        }
        return MavenGav.fromCoordinates(groupId, artifactId, version, "pom", null);
    }

    private String file(Pom pom) {
        return pom.gav() != null ? pom.gav() : root.relativize(pom.path()).toString();
    }

    private void dependencies(List<Dependency> dependencies, Properties properties, String file) {
        for (Dependency d : dependencies) {
            String g = resolve(properties, d.getGroupId());
            String a = resolve(properties, d.getArtifactId());
            // a vendor build of a Camel BOM has a group id of its own
            if (g != null && (CAMEL_GROUP_IDS.contains(g) || (CAMEL_BOMS.contains(a) && g.contains("camel")))) {
                add(resolve(properties, d.getVersion()), g + ":" + a, file);
            }
        }
    }

    // the dependencies that are not of Camel: the project decides about their version
    private void libraries(List<Dependency> dependencies, Properties properties) {
        for (Dependency d : dependencies) {
            String g = resolve(properties, d.getGroupId());
            String a = resolve(properties, d.getArtifactId());
            if ("import".equals(d.getScope())) {
                manages(g, a, resolve(properties, d.getVersion()));
            } else if (g != null && d.getVersion() != null && !Versions.isCamel(g)) {
                libraries.add(g + ":" + a);
            }
        }
    }

    private void manages(String groupId, String artifactId, String version) {
        if (groupId != null && !Versions.isCamel(groupId) && !CAMEL_BOMS.contains(artifactId)) {
            managedBy.putIfAbsent(groupId + ":" + artifactId, version != null && !version.contains("${") ? version : "");
        }
    }

    private void plugins(List<Plugin> plugins, Properties properties, String file) {
        for (Plugin p : plugins) {
            String g = resolve(properties, p.getGroupId());
            if (CAMEL_GROUP_IDS.contains(g)) {
                add(resolve(properties, p.getVersion()), g + ":" + resolve(properties, p.getArtifactId()), file);
            }
        }
    }

    private void add(String version, String what, String file) {
        if (version == null) {
            return;
        }
        String spec = version.trim();
        if (spec.startsWith("[") || spec.startsWith("(")) {
            List<Restriction> restrictions;
            try {
                restrictions = VersionRange.createFromVersionSpec(spec).getRestrictions();
            } catch (InvalidVersionSpecificationException e) {
                return;
            }
            Restriction first = restrictions.get(0);
            Restriction last = restrictions.get(restrictions.size() - 1);
            if (restrictions.size() == 1 && first.getLowerBound() != null
                    && first.getLowerBound().equals(first.getUpperBound())) {
                // an exact version constraint, such as [4.22.3], is the version
                spec = first.getLowerBound().toString();
            } else {
                // a range, such as [4.18.0,4.22.2] or [4.22.0,4.22.1],[4.22.3,4.23.0): Maven takes the newest release it
                // allows, up to the upper bound of its last restriction (they are in order), or any newer release
                // without one, such as [4.18.0,)
                ArtifactVersion bound = last.getUpperBound() != null ? last.getUpperBound() : first.getLowerBound();
                if (bound != null && isVersion(bound.toString())) {
                    found.add(new Found(bound.toString(), what + " in " + file, spec, last.getUpperBound() == null));
                }
                return;
            }
        }
        // only a version: not a property that cannot be resolved
        if (isVersion(spec)) {
            found.add(new Found(spec, what + " in " + file));
        }
    }

    private static boolean isVersion(String version) {
        return !version.isEmpty() && Character.isDigit(version.charAt(0)) && !version.contains("${");
    }

    /**
     * The pom and its parents: those in the project (by relativePath, ../pom.xml by default), as far as the pom at the
     * relative path is the parent, and then those of the Maven repositories, when they are used.
     */
    private List<Pom> chain(Pom pom) {
        List<Pom> chain = new ArrayList<>();
        chain.add(pom);
        Set<Path> seen = new HashSet<>();
        seen.add(pom.path());
        Pom current = pom;
        for (int i = 0; i < MAX_DEPTH && current.model().getParent() != null; i++) {
            current = parent(current);
            if (current == null || !seen.add(current.path())) {
                break;
            }
            chain.add(current);
        }
        return chain;
    }

    // the parent of the pom, or null when it is not found
    private Pom parent(Pom pom) {
        Parent parent = pom.model().getParent();
        String relativePath = parent.getRelativePath();
        if (pom.gav() == null && relativePath != null && !relativePath.isBlank()) {
            Path path = pom.path().getParent().resolve(separators(relativePath)).normalize();
            if (Files.isDirectory(path)) {
                path = path.resolve("pom.xml");
            }
            Model model = Files.isRegularFile(path) ? load(path) : null;
            if (model != null && isParent(parent, model)) {
                return new Pom(model, path);
            }
        }
        // Maven takes the parent from a Maven repository then
        MavenGav gav = repository != null
                ? pomGav(parent.getGroupId(), parent.getArtifactId(), parent.getVersion()) : null;
        return gav != null ? outside(gav) : null;
    }

    // whether the pom is the parent: the same group id, artifact id and version
    private static boolean isParent(Parent parent, Model model) {
        String groupId = model.getGroupId() != null || model.getParent() == null
                ? model.getGroupId() : model.getParent().getGroupId();
        String version = model.getVersion() != null || model.getParent() == null
                ? model.getVersion() : model.getParent().getVersion();
        if (!Objects.equals(parent.getGroupId(), groupId) || !Objects.equals(parent.getArtifactId(), model.getArtifactId())
                || parent.getVersion() == null || version == null) {
            return false;
        }
        if (parent.getVersion().equals(version)) {
            // also the same CI friendly version, such as ${revision}, which comes from outside the poms
            return true;
        }
        // a version with a property of the pom at the relative path, such as ${revision}
        String resolved = resolve(model.getProperties(), version);
        if (parent.getVersion().equals(resolved)) {
            return true;
        }
        // a version range of the parent, such as [1.0,2.0)
        if (!resolved.contains("${") && (parent.getVersion().startsWith("[") || parent.getVersion().startsWith("("))) {
            try {
                return VersionRange.createFromVersionSpec(parent.getVersion())
                        .containsVersion(new DefaultArtifactVersion(resolved));
            } catch (InvalidVersionSpecificationException e) {
                return false;
            }
        }
        return false;
    }

    /** The pom, and its profiles that are active by default when asked. */
    private static List<ModelBase> bases(Model model, boolean profiles) {
        List<ModelBase> answer = new ArrayList<>();
        answer.add(model);
        if (profiles) {
            for (Profile profile : model.getProfiles()) {
                if (profile.getActivation() != null && profile.getActivation().isActiveByDefault()) {
                    answer.add(profile);
                }
            }
        }
        return answer;
    }

    /**
     * The properties of the first pom of the chain: the ones of its parents under its own, the ones of the profiles
     * that are active by default over the ones of their pom, and the project ones, such as project.version.
     */
    private static Properties properties(List<Pom> chain, Set<Path> active) {
        Properties answer = new Properties();
        for (int i = chain.size() - 1; i >= 0; i--) {
            for (ModelBase base : bases(chain.get(i).model(), active.contains(chain.get(i).path()))) {
                answer.putAll(base.getProperties());
            }
        }
        Model model = chain.get(0).model();
        Parent parent = model.getParent();
        String groupId = model.getGroupId() != null || parent == null ? model.getGroupId() : parent.getGroupId();
        String version = model.getVersion() != null || parent == null ? model.getVersion() : parent.getVersion();
        setIfNotNull(answer, groupId, "project.groupId", "pom.groupId");
        setIfNotNull(answer, model.getArtifactId(), "project.artifactId", "pom.artifactId");
        setIfNotNull(answer, version, "project.version", "pom.version");
        if (version != null) {
            // the deprecated ${version}, unless a property has this name
            answer.putIfAbsent("version", version);
        }
        if (parent != null) {
            setIfNotNull(answer, parent.getGroupId(), "project.parent.groupId", "pom.parent.groupId");
            setIfNotNull(answer, parent.getArtifactId(), "project.parent.artifactId", "pom.parent.artifactId");
            setIfNotNull(answer, parent.getVersion(), "project.parent.version", "pom.parent.version");
            // the deprecated ${parent.version} and so on, unless a property has this name
            putIfNotNull(answer, parent.getGroupId(), "parent.groupId");
            putIfNotNull(answer, parent.getArtifactId(), "parent.artifactId");
            putIfNotNull(answer, parent.getVersion(), "parent.version");
        }
        return answer;
    }

    private static void putIfNotNull(Properties properties, String value, String key) {
        if (value != null) {
            properties.putIfAbsent(key, value);
        }
    }

    // a path of a pom, such as a module or the relative path of the parent, with / or \ as Maven reads it on any OS
    private static String separators(String path) {
        return path.replace('\\', '/');
    }

    private static void setIfNotNull(Properties properties, String value, String... keys) {
        if (value != null) {
            for (String key : keys) {
                properties.setProperty(key, value);
            }
        }
    }

    // the pom of the chain, or its profile, that sets the property as it is
    private static Pom definedIn(List<Pom> chain, String key, Set<Path> active) {
        for (Pom pom : chain) {
            List<ModelBase> bases = bases(pom.model(), active.contains(pom.path()));
            // a profile over its pom
            for (int i = bases.size() - 1; i >= 0; i--) {
                if (bases.get(i).getProperties().containsKey(key)) {
                    return pom;
                }
            }
        }
        return chain.get(0);
    }

    /** The value with its ${name} properties resolved, as far as the properties have them. */
    private static String resolve(Properties properties, String value) {
        // a few levels of ${a} -> ${b} -> value; a property that refers to itself (or a cycle) stops there
        for (int i = 0; i < MAX_DEPTH && value != null; i++) {
            int start = value.indexOf("${");
            int end = start < 0 ? -1 : value.indexOf('}', start);
            if (end < 0) {
                break;
            }
            String resolved = properties.getProperty(value.substring(start + 2, end));
            if (resolved == null) {
                break;
            }
            value = value.substring(0, start) + resolved + value.substring(end + 1);
        }
        return value;
    }

    private static Model load(Path pom) {
        // with the encoding of the XML declaration of the pom, as Maven reads it
        try (InputStream is = Files.newInputStream(pom)) {
            return new MavenXpp3Reader().read(is, false);
        } catch (Exception e) {
            // not a pom that can be read
            return null;
        }
    }
}
