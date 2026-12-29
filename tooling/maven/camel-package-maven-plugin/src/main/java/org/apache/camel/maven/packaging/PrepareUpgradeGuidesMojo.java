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
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.inject.Inject;

import org.apache.camel.tooling.model.EipModel;
import org.apache.camel.tooling.model.JsonMapper;
import org.apache.camel.tooling.model.ReleaseModel;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProjectHelper;
import org.codehaus.plexus.build.BuildContext;

import static org.apache.camel.tooling.util.PackageHelper.findCamelDirectory;

/**
 * Generates the entries of the Camel 4.x upgrade guides as JSON for the catalog, and checks the guides. The JSON goes
 * into the JAR only and is not committed, so a pull request with an upgrade note only changes the guide.
 */
@Mojo(name = "prepare-upgrade-guides", threadSafe = true, defaultPhase = LifecyclePhase.GENERATE_RESOURCES)
public class PrepareUpgradeGuidesMojo extends AbstractGeneratorMojo {

    private static final Pattern GUIDE = Pattern.compile("camel-4x-upgrade-guide-(4)_(\\d+)\\.adoc");
    private static final Pattern ARTIFACT_ID = Pattern.compile("<artifactId>(camel-[^<]+)</artifactId>");
    private static final int SCHEMA_VERSION = 1;

    /**
     * The directory the JSON files are written to
     */
    @Parameter(defaultValue = "${project.build.outputDirectory}/org/apache/camel/catalog/upgrade-guides")
    protected File outDir;

    /**
     * The generated files of the catalog, for the names of the EIPs and the releases of Camel
     */
    @Parameter(defaultValue = "${project.basedir}/src/generated/resources/org/apache/camel/catalog")
    protected File catalogDir;

    @Parameter(defaultValue = "${project.basedir}")
    protected File baseDir;

    /**
     * Whether to list also what is no mistake to fix, such as an entry of an old guide that is not linked to the entry
     * of a newer minor release
     */
    @Parameter(defaultValue = "false", property = "camel.upgrade-guides.report")
    protected boolean report;

    /**
     * Whether a mistake found in the guides fails the build
     */
    @Parameter(defaultValue = "true", property = "camel.upgrade-guides.strict")
    protected boolean strict;

    @Inject
    public PrepareUpgradeGuidesMojo(MavenProjectHelper projectHelper, BuildContext buildContext) {
        super(projectHelper, buildContext);
    }

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        File pages = findCamelDirectory(baseDir, "docs/user-manual/modules/ROOT/pages");
        File bom = findCamelDirectory(baseDir, "bom/camel-bom");
        if (pages == null || bom == null) {
            getLog().debug("No user manual found, skipping execution");
            return;
        }
        try {
            List<ReleaseModel> releases = releases();
            UpgradeGuideParser parser = new UpgradeGuideParser(
                    artifacts(bom.toPath().resolve("pom.xml")), eips(),
                    releases.stream().map(ReleaseModel::getVersion).toList());
            List<UpgradeGuideParser.Guide> guides = new ArrayList<>();
            for (Path file : guideFiles(pages.toPath())) {
                String name = file.getFileName().toString();
                Matcher m = GUIDE.matcher(name);
                m.matches();
                // fails on a guide that is not valid UTF-8
                guides.add(parser.parse(m.group(1) + "." + m.group(2), name.replace(".adoc", ""), Files.readString(file)));
            }
            parser.link();
            write(guides, releases);
            int entries = guides.stream().mapToInt(g -> g.entries().size()).sum();
            getLog().info("Upgrade guides: " + entries + " entries in " + guides.size() + " guides, "
                          + parser.problems().size() + " problems found");
            if (report) {
                parser.warnings().forEach(getLog()::info);
            }
            parser.problems().forEach(strict ? getLog()::error : getLog()::warn);
            if (strict && !parser.problems().isEmpty()) {
                throw new MojoFailureException(
                        parser.problems().size() + " problems found in the upgrade guides, see the errors above."
                                               + " The rules are in design/upgrade-guides-as-data.adoc (Checks in the build)");
            }
        } catch (IllegalArgumentException e) {
            throw new MojoFailureException(e.getMessage(), e);
        } catch (IOException e) {
            throw new MojoExecutionException("Error reading the upgrade guides", e);
        }
    }

    private void write(List<UpgradeGuideParser.Guide> guides, List<ReleaseModel> releases) {
        Set<String> lts = releases.stream().filter(r -> "lts".equals(r.getKind()))
                .map(r -> r.getVersion().replaceFirst("\\.\\d+$", "")).collect(Collectors.toSet());
        JsonArray list = new JsonArray();
        for (UpgradeGuideParser.Guide guide : guides) {
            JsonArray entries = new JsonArray();
            guide.entries().forEach(e -> entries.add(JsonMapper.asJsonObject(e)));
            write(guide.page() + ".json", entries);

            JsonObject jo = new JsonObject();
            jo.put("guide", guide.version());
            jo.put("file", guide.page() + ".json");
            int minor = Integer.parseInt(guide.version().substring(2));
            jo.put("title", "Upgrade guide 4." + (minor - 1) + " -> " + guide.version()
                            + (lts.contains(guide.version()) ? " LTS" : ""));
            jo.put("lts", lts.contains(guide.version()));
            jo.put("url", UpgradeGuideParser.MANUAL_URL + guide.page() + ".html");
            JsonArray sections = new JsonArray();
            for (UpgradeGuideParser.Section section : guide.sections()) {
                JsonObject so = new JsonObject();
                so.put("from", section.from());
                so.put("to", section.to());
                sections.add(so);
            }
            jo.put("sections", sections);
            jo.put("entries", entries.size());
            list.add(jo);
        }
        JsonObject index = new JsonObject();
        index.put("schemaVersion", SCHEMA_VERSION);
        index.put("guides", list);
        write("index.json", index);
    }

    private void write(String file, Object json) {
        updateResource(buildContext, outDir.toPath().resolve(file), Jsoner.prettyPrint(Jsoner.serialize(json), 2) + NL);
    }

    /** The guides, from the oldest to the newest. */
    private static List<Path> guideFiles(Path pages) throws IOException {
        try (Stream<Path> files = Files.list(pages)) {
            return files.filter(f -> GUIDE.matcher(f.getFileName().toString()).matches())
                    .sorted(Comparator.comparingInt(f -> {
                        Matcher m = GUIDE.matcher(f.getFileName().toString());
                        m.matches();
                        return Integer.parseInt(m.group(2));
                    })).toList();
        }
    }

    private static List<String> artifacts(Path bom) throws IOException {
        return ARTIFACT_ID.matcher(Files.readString(bom)).results().map((MatchResult r) -> r.group(1)).distinct().toList();
    }

    /** The title of each EIP of the catalog, with its name. */
    private Map<String, String> eips() throws IOException {
        Map<String, String> answer = new TreeMap<>();
        try (Stream<Path> files = Files.list(catalogDir.toPath().resolve("models"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                EipModel model = JsonMapper.generateEipModel(Files.readString(file));
                if (model.getLabel() != null && List.of(model.getLabel().split(",")).contains("eip")) {
                    answer.put(model.getTitle(), model.getName());
                }
            }
        }
        return answer;
    }

    private List<ReleaseModel> releases() throws IOException {
        List<ReleaseModel> answer = new ArrayList<>();
        String json = Files.readString(catalogDir.toPath().resolve("releases/camel-releases.json"));
        for (Object o : (JsonArray) Jsoner.deserialize(json, new JsonArray())) {
            answer.add(JsonMapper.generateReleaseModel((JsonObject) o));
        }
        return answer;
    }
}
