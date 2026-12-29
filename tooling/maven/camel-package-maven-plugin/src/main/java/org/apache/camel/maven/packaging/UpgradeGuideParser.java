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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.camel.tooling.model.DocSectionParser;
import org.apache.camel.tooling.model.UpgradeGuideEntryModel;

/**
 * Reads the entries of the Camel 4.x upgrade guides, which are AsciiDoc pages written for people, and finds the
 * mistakes in the guides that make an entry wrong or incomplete. The format is described in
 * design/upgrade-guides-as-data.adoc.
 */
final class UpgradeGuideParser {

    static final String MANUAL_URL = "https://camel.apache.org/manual/";
    static final String COMPONENTS_URL = "https://camel.apache.org/components/next/";

    private static final Pattern BLOCK = Pattern.compile("-{4,}|\\.{4,}|\\+{4,}|/{4,}|={4,}|\\|===|`{3}\\w*");
    private static final Pattern HEADING = Pattern.compile("(={1,6}) +(\\S.*)");
    private static final Pattern MINOR_SECTION
            = Pattern.compile("Upgrading (?:from )?(?:Camel )?(\\d+\\.\\d+) to (?:Camel )?(\\d+\\.\\d+)(?: LTS)?");
    private static final Pattern PATCH_SECTION
            = Pattern.compile("Upgrading (?:from )?(?:Camel )?(\\d+\\.\\d+\\.\\d+) to (\\d+\\.\\d+\\.\\d+)");
    private static final Pattern IMPACT = Pattern.compile("\\[\\.upgrade-impact-(\\w+)]#[^#]+#");
    private static final Set<String> IMPACTS = Set.of("breaking", "behavior", "deprecation", "info");
    private static final Pattern CHANGE_COMMENT = Pattern.compile("// *upgrade-guide-change: *(\\S+) *");
    /** In the comment instead of an id: the entry is a change of its own, no entry of a minor release has all of it. */
    private static final String OWN_CHANGE = "own";
    /** The oldest guide whose backports must have an entry of a minor release. In older guides it is a warning only. */
    private static final int BACKPORTS_CHECKED_SINCE = 14;
    private static final Pattern NAME = Pattern.compile("camel-[a-z0-9]+(?:-[a-z0-9]+)*");
    private static final Pattern REMOVED_COMPONENT = Pattern.compile("[*-] +`?(camel-[a-z0-9-]+)`?.*");
    private static final Pattern REMOVED = Pattern.compile("(?i)\\b(?:removed|removal)\\b");
    private static final Pattern DEPRECATED
            = Pattern.compile("\\((?i:deprecated|deprecation)\\)|^Deprecated\\b|(?i:deprecated)$");
    private static final Pattern BREAKING = Pattern.compile("(?i)\\bbreaking changes?\\b");

    /** Names used in headings that are not the name of an artifact. */
    private static final Map<String, List<String>> ALIASES = Map.of(
            "Camel CLI", List.of("camel-jbang"),
            "Kamelets", List.of("camel-kamelets"),
            "camel-sftp", List.of("camel-ftp"),
            "camel-ftps", List.of("camel-ftp"),
            "camel-cxf", List.of("camel-cxf-soap", "camel-cxf-rest"),
            "camel-cxfrs", List.of("camel-cxf-rest"),
            "camel-google-calendar-stream", List.of("camel-google-calendar"),
            "camel-simple", List.of("camel-core-languages"));
    /** Artifacts of other repositories, and those of this repository that are not in the BOM. */
    private static final Pattern OTHER_ARTIFACT = Pattern.compile(
            "camel-(?:jbang(?:-.*)?|launcher|kamelets|archetypes|maven-plugin|test-infra.*|bom|spring-boot.*|.*-starter)");

    /** The title of an entry about an artifact that is no longer there. */
    private static final Pattern WHOLE_MODULE = Pattern.compile(".* - (?:removed|deprecated)(?:,.*)?");
    private static final Pattern GONE = Pattern.compile(" - (?:removed|renamed to camel-|moved into camel-)");

    /** A section of a guide: an upgrade from one release to another. */
    record Section(String from, String to) {
        boolean patch() {
            return to.indexOf('.') != to.lastIndexOf('.');
        }
    }

    /** A guide with its entries. */
    record Guide(String version, String page, List<Section> sections, List<UpgradeGuideEntryModel> entries) {
    }

    private record Heading(int level, String title, int line, String anchor, Section section, List<String> body) {
    }

    private final Set<String> artifacts;
    private final Map<String, String> eips;
    private final Set<String> releases;
    private final List<Guide> guides = new ArrayList<>();
    private final Map<UpgradeGuideEntryModel, String> locations = new HashMap<>();
    private final Map<UpgradeGuideEntryModel, String> changes = new HashMap<>();
    private final List<String> problems = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();

    /**
     * @param artifacts the artifact ids of Camel, to find a name in a heading that is none
     * @param eips      the title of each EIP, with its name
     * @param releases  the versions of Camel that are released
     */
    UpgradeGuideParser(Collection<String> artifacts, Map<String, String> eips, Collection<String> releases) {
        this.artifacts = Set.copyOf(artifacts);
        // the longest title first, so Recipient List is found before List
        this.eips = new TreeMap<>(Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder()));
        this.eips.putAll(eips);
        this.releases = Set.copyOf(releases);
    }

    /** Reads a guide. The guides are read from the oldest to the newest. */
    Guide parse(String version, String page, String adoc) {
        List<Heading> headings = headings(version, page, adoc);
        Set<String> ids = new HashSet<>();
        List<UpgradeGuideEntryModel> entries = new ArrayList<>();
        Heading group = null;
        for (int i = 0; i < headings.size(); i++) {
            Heading heading = headings.get(i);
            boolean hasText = heading.body.stream().anyMatch(l -> !l.isBlank() && !l.startsWith("//"));
            boolean hasEntries = i + 1 < headings.size() && headings.get(i + 1).level > heading.level;
            if (heading.level == 2) {
                group = null;
                boolean release = section(heading.title) != null;
                if (release) {
                    if (hasText && !text(heading).matches("(?i)no changes\\.?")) {
                        problem(page, heading.line, "text in a section that is under no heading of its own: " + heading.title);
                    }
                    continue;
                }
            } else if (heading.level == 3) {
                group = hasEntries ? heading : null;
            }
            if (!hasText) {
                if (!hasEntries) {
                    problem(page, heading.line, "a heading with no text: " + heading.title);
                }
                continue;
            }
            if (heading.title.startsWith("Removed ")) {
                entries.addAll(removedComponents(version, page, heading, ids));
            } else {
                checkHeading(page, heading);
                entries.add(entry(version, page, heading, heading == group ? null : group, ids));
            }
        }
        List<Section> sections = headings.stream().filter(h -> h.level == 2 && section(h.title) != null)
                .map(Heading::section).toList();
        checkSections(version, page, sections);
        Guide guide = new Guide(version, page, sections, entries);
        guides.add(guide);
        return guide;
    }

    private List<Heading> headings(String version, String page, String adoc) {
        List<Heading> answer = new ArrayList<>();
        Map<String, Integer> anchors = new HashMap<>();
        Section section = null;
        List<String> body = new ArrayList<>();
        String block = null;
        int opened = 0;
        String[] lines = adoc.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].stripTrailing();
            if (block != null) {
                body.add(line);
                if (line.equals(block)) {
                    block = null;
                }
                continue;
            }
            if (BLOCK.matcher(line).matches()) {
                block = line.startsWith("```") ? "```" : line;
                opened = i + 1;
                body.add(line);
                continue;
            }
            Matcher m = HEADING.matcher(line);
            if (!m.matches()) {
                body.add(line);
                continue;
            }
            int level = m.group(1).length();
            if (level == 1) {
                if (i > 0) {
                    problem(page, i + 1, "a line of text that starts with = is a heading on the website: " + line);
                    body.add(line);
                }
                continue;
            }
            String title = m.group(2);
            String anchor = AsciiDocToMarkdown.anchor(title);
            int count = anchors.merge(anchor, 1, Integer::sum);
            if (count > 1) {
                anchor += "_" + count;
            }
            if (level > 4) {
                body.add(line);
                continue;
            }
            if (level == 2) {
                section = section(title);
                if (section == null) {
                    int dot = version.indexOf('.');
                    int minor = Integer.parseInt(version.substring(dot + 1));
                    section = new Section(version.substring(0, dot + 1) + (minor - 1), version);
                }
            }
            if (section == null) {
                problem(page, i + 1, "a heading before the first section: " + title);
                continue;
            }
            body = new ArrayList<>();
            answer.add(new Heading(level, title, i + 1, anchor, section, body));
        }
        if (block != null) {
            throw new IllegalArgumentException(page + ".adoc:" + opened + ": the " + block + " block is not closed");
        }
        return answer;
    }

    private static Section section(String title) {
        Matcher m = PATCH_SECTION.matcher(title);
        if (!m.matches()) {
            m = MINOR_SECTION.matcher(title);
        }
        return m.matches() ? new Section(m.group(1), m.group(2)) : null;
    }

    /** One entry for each component in the list of removed components. */
    private List<UpgradeGuideEntryModel> removedComponents(String version, String page, Heading heading, Set<String> ids) {
        List<UpgradeGuideEntryModel> answer = new ArrayList<>();
        for (String line : heading.body) {
            Matcher m = REMOVED_COMPONENT.matcher(line);
            if (m.matches()) {
                Heading component = new Heading(
                        heading.level + 1, m.group(1) + " - removed", heading.line, heading.anchor, heading.section,
                        heading.body);
                answer.add(entry(version, page, component, heading, ids));
            }
        }
        if (answer.isEmpty()) {
            problem(page, heading.line, "no list of components under: " + heading.title);
        }
        return answer;
    }

    private void checkHeading(String page, Heading heading) {
        String title = AsciiDocToMarkdown.plain(heading.title);
        // several names alone, such as camel-file / camel-ftp, are fine
        if (title.startsWith("camel-") && !title.contains(" - ") && names(title).isEmpty()) {
            problem(page, heading.line, "no ' - ' between the component and what changed: " + title);
        }
    }

    private UpgradeGuideEntryModel entry(String version, String page, Heading heading, Heading group, Set<String> ids) {
        UpgradeGuideEntryModel entry = new UpgradeGuideEntryModel();
        String title = AsciiDocToMarkdown.plain(heading.title);
        String groupTitle = group == null ? null : AsciiDocToMarkdown.plain(group.title);
        String id = heading.section.to + "/" + slug(title);
        if (!ids.add(id)) {
            problem(page, heading.line, "a second entry with the same title in the section: " + title);
            int count = 2;
            while (!ids.add(id + "-" + count)) {
                count++;
            }
            id += "-" + count;
        }
        entry.setId(id);
        entry.setChange(id);
        entry.setGuide(version);
        entry.setFrom(heading.section.from);
        entry.setTo(heading.section.to);
        entry.setTitle(title);
        entry.setGroup(groupTitle);
        entry.setUrl(MANUAL_URL + page + ".html#" + heading.anchor);
        entry.setText(new AsciiDocToMarkdown(target -> url(page, target)).convert(text(heading)));
        entry.setSummary(DocSectionParser.firstSentence(text(heading).replaceAll("`\\+{1,2}([^`]+?)\\+{1,2}`", "`$1`")));

        String impact = impact(heading);
        if (impact == null && group != null) {
            impact = impact(group);
        }
        if (impact == null) {
            problem(page, heading.line, "no impact marker: " + title);
        } else if (!IMPACTS.contains(impact)) {
            problem(page, heading.line, "an unknown impact marker: " + impact);
        }
        entry.setImpact(impact);
        boolean saysBreaking = BREAKING.matcher(title).find()
                || groupTitle != null && BREAKING.matcher(groupTitle).find();
        entry.setBreaking(saysBreaking || "breaking".equals(impact));
        if (saysBreaking && !"breaking".equals(impact)) {
            problem(page, heading.line, "the heading says it is a breaking change, the impact marker does not: " + title);
        }
        entry.setKind(kind(title, groupTitle, impact));

        List<String> names = names(title);
        if (names.isEmpty() && groupTitle != null) {
            names = names(groupTitle);
        }
        entry.setComponents(new ArrayList<>(
                names.stream()
                        .flatMap(n -> artifacts(n, WHOLE_MODULE.matcher(title).matches()).stream())
                        .collect(Collectors.toCollection(LinkedHashSet::new))));
        entry.setEips(eips(title));

        heading.body.stream().map(CHANGE_COMMENT::matcher).filter(Matcher::matches).findFirst()
                .ifPresent(m -> changes.put(entry, m.group(1)));
        locations.put(entry, page + ".adoc:" + heading.line);
        return entry;
    }

    /**
     * The artifacts of a name in a heading: those of an alias, or of a family such as camel-aws and camel-debezium. A
     * module that is removed or deprecated is no family: camel-splunk is not camel-splunk-hec, which is still there.
     */
    private List<String> artifacts(String name, boolean wholeModule) {
        if (ALIASES.containsKey(name)) {
            return ALIASES.get(name);
        }
        if (wholeModule || artifacts.contains(name)) {
            return List.of(name);
        }
        List<String> family = artifacts.stream()
                .filter(a -> a.startsWith(name + "-") || a.startsWith(name + "2-")).sorted().toList();
        return family.isEmpty() ? List.of(name) : family;
    }

    /** The text of an entry, without the impact marker. */
    private static String text(Heading heading) {
        List<String> lines = new ArrayList<>(heading.body);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (!line.isBlank() && !line.startsWith("//")) {
                if (IMPACT.matcher(line).matches()) {
                    lines.set(i, "");
                }
                break;
            }
        }
        return String.join("\n", lines).strip();
    }

    private static String impact(Heading heading) {
        return heading.body.stream().filter(l -> !l.isBlank() && !l.startsWith("//")).findFirst()
                .map(IMPACT::matcher).filter(Matcher::matches).map(m -> m.group(1)).orElse(null);
    }

    private static String kind(String title, String group, String impact) {
        if (group != null && group.startsWith("Removed")
                || (impact == null || impact.equals("breaking")) && REMOVED.matcher(title).find()) {
            return "removal";
        }
        if ("deprecation".equals(impact) || group != null && group.startsWith("Deprecated")
                || DEPRECATED.matcher(title).find()) {
            return "deprecation";
        }
        return "change";
    }

    /**
     * The names a heading is about: the part before the dash, split at commas, slashes and "and". When that part names
     * no module (Jackson 3 - camel-kafka), the names after the dash.
     */
    private static List<String> names(String title) {
        int dash = title.indexOf(" - ");
        String subject = (dash > 0 ? title.substring(0, dash) : title).replaceFirst(" \\(.*", "");
        List<String> answer = Arrays.stream(subject.split(",| / |/| and ")).map(String::strip)
                .filter(n -> NAME.matcher(n).matches() || ALIASES.containsKey(n)).toList();
        if (answer.isEmpty() && dash > 0 && !subject.startsWith("camel")) {
            // Jackson 3 - camel-kafka, or Jackson 3 - Camel CLI - camel generate schema
            answer = names(title.substring(dash + 3));
        }
        return answer;
    }

    /** The EIPs a heading names: Split and Multicast EIP, or camel-core - Idempotent Consumer: ... */
    private List<String> eips(String title) {
        List<String> answer = new ArrayList<>();
        String rest = title;
        boolean named = title.matches(".*\\bEIPs?\\b.*");
        if (!named) {
            int dash = title.indexOf(" - ");
            int colon = title.indexOf(": ", Math.max(dash, 0));
            rest = colon > 0 ? title.substring(dash > 0 ? dash + 3 : 0, colon) : "";
        }
        for (Map.Entry<String, String> eip : eips.entrySet()) {
            String name = "(?<![\\w-])" + Pattern.quote(eip.getKey()) + "(?![\\w-])";
            if (named ? Pattern.compile(name).matcher(rest).find() : rest.equals(eip.getKey())) {
                answer.add(eip.getValue());
                rest = rest.replaceAll(name, "");
            }
        }
        answer.sort(null);
        return answer;
    }

    /** The page on the website of the target of an xref. */
    static String url(String page, String target) {
        int hash = target.indexOf('#');
        String anchor = hash < 0 ? "" : target.substring(hash);
        String path = hash < 0 ? target : target.substring(0, hash);
        if (path.isEmpty()) {
            return MANUAL_URL + page + ".html" + anchor;
        }
        path = path.replaceFirst("^[\\w.]+@", "").replaceFirst("\\.adoc$", ".html");
        String[] parts = path.split(":", -1);
        String file = parts[parts.length - 1];
        if (parts.length < 3 || parts[0].equals("manual")) {
            return MANUAL_URL + file + anchor;
        }
        return COMPONENTS_URL + (parts[1].isEmpty() ? "" : parts[1] + "/") + file + anchor;
    }

    static String slug(String title) {
        return title.toLowerCase(Locale.ENGLISH).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
    }

    /**
     * Finds the entry of the minor release that each entry of a patch release is a backport of, by its title, and
     * checks the names of the modules. To call after all guides are read.
     */
    void link() {
        Map<String, List<UpgradeGuideEntryModel>> minors = new HashMap<>();
        Set<String> removed = new HashSet<>();
        for (Guide guide : guides) {
            for (UpgradeGuideEntryModel entry : guide.entries) {
                if (!patch(entry)) {
                    minors.computeIfAbsent(slug(entry.getTitle()), k -> new ArrayList<>()).add(entry);
                }
                if (GONE.matcher(entry.getTitle()).find()) {
                    removed.addAll(entry.getComponents());
                }
            }
        }
        for (Guide guide : guides) {
            for (UpgradeGuideEntryModel entry : guide.entries) {
                if (patch(entry)) {
                    link(entry, minors);
                }
                for (String name : entry.getComponents()) {
                    if (!artifacts.contains(name) && !removed.contains(name) && !OTHER_ARTIFACT.matcher(name).matches()) {
                        problem(entry, "not an artifact of Camel: " + name);
                    }
                }
            }
        }
    }

    private void link(UpgradeGuideEntryModel entry, Map<String, List<UpgradeGuideEntryModel>> minors) {
        String change = changes.get(entry);
        if (OWN_CHANGE.equals(change)) {
            return;
        }
        if (change != null) {
            if (minors.values().stream().flatMap(List::stream).anyMatch(e -> e.getId().equals(change))) {
                entry.setChange(change);
            } else {
                problem(entry, "upgrade-guide-change names no entry of a minor release: " + change);
            }
            return;
        }
        // a backport landed first on main, which is a newer minor release than the line of the patch release
        List<UpgradeGuideEntryModel> found = minors.getOrDefault(slug(entry.getTitle()), List.of()).stream()
                .filter(e -> minor(e.getGuide()) > minor(entry.getGuide())).toList();
        if (found.size() == 1) {
            entry.setChange(found.get(0).getId());
        } else if (found.isEmpty()) {
            unlinked(entry, "no entry of a newer minor release has the title: " + entry.getTitle());
        } else {
            unlinked(entry, "several entries of newer minor releases have the title: " + entry.getTitle());
        }
    }

    private void unlinked(UpgradeGuideEntryModel entry, String text) {
        (minor(entry.getGuide()) < BACKPORTS_CHECKED_SINCE ? warnings : problems).add(locations.get(entry) + ": " + text);
    }

    private void checkSections(String version, String page, List<Section> sections) {
        Set<Integer> patches = new HashSet<>();
        for (Section section : sections) {
            if (section.patch() ? !section.to.startsWith(version + ".") : !section.to.equals(version)) {
                problems.add(page + ".adoc: a section of another release: " + section.from + " to " + section.to);
            } else if (section.patch()) {
                patches.add(patchNumber(section.to));
            }
        }
        Set<Integer> released = releases.stream().filter(r -> r.matches(Pattern.quote(version) + "\\.\\d+"))
                .map(UpgradeGuideParser::patchNumber).collect(Collectors.toSet());
        int next = released.stream().max(Comparator.naturalOrder()).orElse(0) + 1;
        patches.stream().filter(p -> !released.contains(p) && p != next).sorted()
                .forEach(p -> problems.add(page + ".adoc: a section for a version that is not released: " + version + "." + p));
        released.stream().filter(p -> p > 0 && !patches.contains(p)).sorted()
                .forEach(p -> problems.add(page + ".adoc: no section for the released version " + version + "." + p));
    }

    private static int patchNumber(String version) {
        return Integer.parseInt(version.substring(version.lastIndexOf('.') + 1));
    }

    private static int minor(String version) {
        return Integer.parseInt(version.substring(version.indexOf('.') + 1));
    }

    private static boolean patch(UpgradeGuideEntryModel entry) {
        return !entry.getTo().equals(entry.getGuide());
    }

    private void problem(String page, int line, String text) {
        problems.add(page + ".adoc:" + line + ": " + text);
    }

    private void problem(UpgradeGuideEntryModel entry, String text) {
        problems.add(locations.get(entry) + ": " + text);
    }

    /** The mistakes found in the guides, each with the file and the line. */
    List<String> problems() {
        return problems;
    }

    /** What could be better in the old guides, and is not a mistake to fix. */
    List<String> warnings() {
        return warnings;
    }
}
