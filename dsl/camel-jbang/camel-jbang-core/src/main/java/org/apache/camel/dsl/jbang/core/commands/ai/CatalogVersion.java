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
package org.apache.camel.dsl.jbang.core.commands.ai;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.core.common.RuntimeHelper;
import org.apache.camel.dsl.jbang.run.RunProfileProperties;
import org.apache.camel.dsl.jbang.run.common.CamelJBangConstants;
import org.apache.camel.util.json.JsonObject;

/**
 * Whether the {@code camelVersion} argument of a catalog tool applies: the tools that read the catalog to help write
 * routes, in {@code camel ask} and the MCP servers. The argument applies only when that Camel version is in use: the
 * Camel CLI, the integration the context works on, the project, or a running integration has it. Otherwise the answer
 * is for the version the tools answer for without the argument, with a note.
 * <p>
 * A model can add a version nobody gave it: in the local-model benchmark (qwen4, Dec 2026) it asked for 4.10.0 (also
 * 4.14.0 and 4.18.x) in projects that run the CLI's Camel, and got the options of an old release. The 4.10 docs of
 * langchain4j-chat have no model-provider options, so it looked for a bean that does not exist until its tool calls ran
 * out: 10 of the 17 step runs with a camelVersion failed. A note at the end of the answer did not stop it.
 * <p>
 * Both paths decide here: the shared tools ({@link AuthoringTools}) and the MCP server, which loads the catalog of an
 * applied version before the tool runs.
 */
public final class CatalogVersion {

    /** The description of the camelVersion argument of the catalog tools. */
    public static final String ARG_DESC
            = "Leave it out. A Camel version is used only when a running integration or the project uses it";

    /** The Camel version of the CLI's own catalog: the catalog tools answer for it when no version is set. */
    public static final String OWN = new DefaultCamelCatalog().getCatalogVersion();

    // the Camel versions of the running integrations; tests replace it, as the machine may run integrations
    private static volatile Supplier<List<String>> runningVersions = CatalogVersion::readRunningVersions;

    // the Camel version of a Maven project: a property, else the version of the Camel BOM
    private static final Pattern POM_PROPERTY = Pattern.compile(
            "<(camel[.-]version|version[.]camel|camel[.-]spring[.-]boot[.-]version)>\\s*([^<\\s]+)\\s*</\\1>");
    private static final Pattern POM_BOM = Pattern.compile(
            "<artifactId>\\s*camel-(?:spring-boot-)?bom\\s*</artifactId>\\s*<version>\\s*([^<\\s]+)\\s*</version>");
    private static final Pattern POM_PROPERTY_REF = Pattern.compile("\\$\\{([^}]+)}");

    private CatalogVersion() {
    }

    /**
     * What a call does with its camelVersion argument.
     *
     * @param asked   the version the call asked for
     * @param applied whether the argument applies
     * @param version the Camel version in use that the answer is for when applied (the one in use, which can differ in
     *                the patch version from the one asked for), null for the CLI's own catalog; null when not applied
     * @param usedBy  who uses the version when applied, such as {@code the project}; null when not applied
     */
    public record Decision(String asked, boolean applied, String version, String usedBy) {

        /** The note of an answer for which the argument was not applied, naming the version it is for. */
        public String notAppliedNote(String answerVersion, String answerOf) {
            return "camelVersion " + asked + " was not applied: no running integration or project uses Camel " + asked
                   + ". This answer is for Camel " + answerVersion + ", the version of " + answerOf
                   + ". Leave camelVersion out.";
        }
    }

    /**
     * Decides whether the camelVersion argument of a call applies.
     *
     * @param  ctx       the context of the call: its project directory, and the version of the integration it works on
     * @param  asked     the camelVersion argument
     * @param  directory the directory argument of the call, which is the project when given
     * @return           the decision, or null when the call asked for no version (or not for a version number, such as
     *                   {@code latest}, which is what the tools answer for anyway)
     */
    public static Decision decide(ToolContext ctx, String asked, String directory) {
        if (asked == null || asked.isBlank() || !Character.isDigit(asked.trim().charAt(0))) {
            return null;
        }
        asked = asked.trim();
        if (OWN != null && sameRelease(asked, OWN)) {
            return new Decision(asked, true, null, "the Camel CLI");
        }
        if (ctx != null && ctx.camelVersion() != null && !ctx.isCamelVersionOfCall()
                && sameRelease(asked, ctx.camelVersion())) {
            return new Decision(asked, true, ctx.camelVersion(), "the integration");
        }
        Path project = directory != null && !directory.isBlank() ? Path.of(directory)
                : ctx != null ? ctx.projectDirectory() : null;
        for (String version : projectVersions(project)) {
            if (sameRelease(asked, version)) {
                return new Decision(asked, true, version, "the project");
            }
        }
        for (String version : runningVersions.get()) {
            if (sameRelease(asked, version)) {
                return new Decision(asked, true, version, "a running integration");
            }
        }
        return new Decision(asked, false, null, null);
    }

    /**
     * Whether two versions are the same release: equal without a -SNAPSHOT qualifier, or the same major.minor (a
     * project on 4.18.2 asking for 4.18.0 uses that release).
     */
    static boolean sameRelease(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        String x = stripSnapshot(a.trim());
        String y = stripSnapshot(b.trim());
        if (x.equals(y)) {
            return true;
        }
        String mx = majorMinor(x);
        return mx != null && mx.equals(majorMinor(y));
    }

    private static String stripSnapshot(String v) {
        return v.endsWith("-SNAPSHOT") ? v.substring(0, v.length() - "-SNAPSHOT".length()) : v;
    }

    private static String majorMinor(String v) {
        Matcher m = Pattern.compile("^(\\d+)\\.(\\d+)(?:\\D.*)?$").matcher(v);
        return m.matches() ? m.group(1) + "." + m.group(2) : null;
    }

    /**
     * The Camel versions a project directory sets: camel.jbang.camel-version of its application properties, as camel
     * run reads them, and the Camel version of its pom.xml. The Kamelets version (camel.jbang.kameletsVersion) is not a
     * Camel version, so it does not count.
     */
    static List<String> projectVersions(Path directory) {
        List<String> versions = new ArrayList<>();
        if (directory == null || !Files.isDirectory(directory)) {
            return versions;
        }
        try {
            Properties properties = RunProfileProperties.load(directory, null, "dev", new HashSet<>(), p -> {
            });
            if (properties != null) {
                addVersion(versions, properties.getProperty(CamelJBangConstants.CAMEL_VERSION));
                addVersion(versions, properties.getProperty("camel.jbang.camelVersion"));
            }
        } catch (Exception e) {
            // an unreadable file sets nothing
        }
        addVersion(versions, pomVersion(directory.resolve("pom.xml")));
        return versions;
    }

    /** The Camel version of a pom.xml: a camel.version property, else the version of the Camel BOM; null if none. */
    static String pomVersion(Path pom) {
        if (!Files.isRegularFile(pom)) {
            return null;
        }
        String text;
        try {
            text = Files.readString(pom, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
        Matcher bom = POM_BOM.matcher(text);
        String version = bom.find() ? bom.group(1) : null;
        Matcher property = POM_PROPERTY.matcher(text);
        if (version == null && property.find()) {
            version = property.group(2);
        }
        Matcher ref = version != null ? POM_PROPERTY_REF.matcher(version) : null;
        if (ref != null && ref.matches()) {
            // the BOM version from a property, such as ${camel.version}
            Matcher value = Pattern.compile("<" + Pattern.quote(ref.group(1)) + ">\\s*([^<\\s]+)\\s*</").matcher(text);
            version = value.find() ? value.group(1) : null;
        }
        return version;
    }

    private static void addVersion(List<String> versions, String version) {
        if (version != null && !version.isBlank() && !version.contains("{{") && !version.contains("${")) {
            versions.add(version.trim());
        }
    }

    /** The Camel versions of the running integrations, from their status files. */
    private static List<String> readRunningVersions() {
        List<String> versions = new ArrayList<>();
        try {
            for (RuntimeHelper.ProcessInfo p : RuntimeHelper.discoverProcesses()) {
                JsonObject status = RuntimeHelper.readStatus(p.pid());
                Object context = status != null ? status.get("context") : null;
                if (context instanceof Map<?, ?> map && map.get("version") instanceof String version) {
                    addVersion(versions, version);
                }
            }
        } catch (Exception e) {
            // no running integration can be read
        }
        return versions;
    }

    /** Sets the Camel versions of the running integrations, for tests; null reads them again. */
    public static void setRunningVersions(Supplier<List<String>> versions) {
        runningVersions = versions != null ? versions : CatalogVersion::readRunningVersions;
    }
}
