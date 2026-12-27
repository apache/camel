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

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.maven.plugin.MojoFailureException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for the pure-logic helpers in {@link PrepareDocSymlinksMojo}. Full-pipeline equivalence to the previous
 * gulp-based build is verified separately by a byte-for-byte diff of the symlink/nav tree produced by the mojo — these
 * tests guard against regressions in the helpers that diff alone could miss.
 *
 * <p>
 * Reproducing the equivalence diff (run once on {@code main}, once on this branch, then {@code diff} the two snapshots
 * — empty diff means no regression):
 *
 * <pre>{@code
 * find docs/components docs/main core/camel-core-engine/src/main/docs/modules/eips \
 *     \( -type l -o -name nav.adoc \) -print0 \
 *   | LC_ALL=C sort -z \
 *   | while IFS= read -r -d '' f; do
 *       printf '=== %s ===\n' "$f"
 *       if [ -L "$f" ]; then readlink "$f"; else cat "$f"; fi
 *     done > /tmp/snapshot.txt
 * }</pre>
 *
 * Use {@code -print0}/{@code sort -z}/{@code read -d ''} (NUL-delimited) so the pipeline is robust to large file counts
 * and unusual filenames, and {@code LC_ALL=C} so the ordering is deterministic across macOS/Linux.
 */
class PrepareDocSymlinksMojoTest {

    // Note: glob matching itself is delegated to the JDK's FileSystem.getPathMatcher("glob:...") since the refactor
    // to Ant-style include/exclude patterns. No custom glob tests are needed here; PathMatcher semantics are
    // covered by the JDK's own tests and verified end-to-end by the byte-equivalence diff under verification.

    // ----- replaceBlock ---------------------------------------------------------------------------------------------

    @Test
    void replaceBlock_replacesEntireBlockIncludingMarkerLines() {
        String tpl = "<!-- generated:txt -->\n<!-- endinject -->\n* xref:idx[Idx]\n";
        String out = PrepareDocSymlinksMojo.replaceBlock(tpl, "<!-- generated:txt -->", "<!-- endinject -->",
                "// generated\n\n");
        assertThat(out).isEqualTo("// generated\n\n* xref:idx[Idx]\n");
    }

    @Test
    void replaceBlock_preservesPrefixAndSuffix() {
        String tpl = "head\n<!-- inject:adoc -->\n<!-- endinject -->\ntail\n";
        String out = PrepareDocSymlinksMojo.replaceBlock(tpl, "<!-- inject:adoc -->", "<!-- endinject -->",
                "** xref:a[A]\n** xref:b[B]\n");
        assertThat(out).isEqualTo("head\n** xref:a[A]\n** xref:b[B]\ntail\n");
    }

    @Test
    void replaceBlock_returnsTemplateUnchangedWhenOpenMarkerMissing() {
        String tpl = "no markers here\n";
        assertThat(PrepareDocSymlinksMojo.replaceBlock(tpl, "<!-- foo -->", "<!-- endinject -->", "x"))
                .isEqualTo(tpl);
    }

    @Test
    void replaceBlock_returnsTemplateUnchangedWhenEndMarkerMissing() {
        String tpl = "<!-- foo -->\n(no end marker)\n";
        assertThat(PrepareDocSymlinksMojo.replaceBlock(tpl, "<!-- foo -->", "<!-- endinject -->", "x"))
                .isEqualTo(tpl);
    }

    // ----- extractTitle ---------------------------------------------------------------------------------------------

    @Test
    void extractTitle_prefersDoctitleOverHeading() {
        String content = "= H1 Heading\n:doctitle: The Real Title\nbody\n";
        assertThat(PrepareDocSymlinksMojo.extractTitle(Paths.get("x.adoc"), content)).isEqualTo("The Real Title");
    }

    @Test
    void extractTitle_fallsBackToEqualsHeading() {
        assertThat(PrepareDocSymlinksMojo.extractTitle(Paths.get("x.adoc"), "= My Title\nbody\n"))
                .isEqualTo("My Title");
    }

    @Test
    void extractTitle_fallsBackToHashHeading() {
        assertThat(PrepareDocSymlinksMojo.extractTitle(Paths.get("x.adoc"), "# My Title\nbody\n"))
                .isEqualTo("My Title");
    }

    @Test
    void extractTitle_throwsWhenNoTitlePresent() {
        assertThatThrownBy(() -> PrepareDocSymlinksMojo.extractTitle(Paths.get("x.adoc"), "just body\n"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("x.adoc");
    }

    // ----- NavComparator --------------------------------------------------------------------------------------------

    @Test
    void navComparator_sortsByTitleWhenNeitherHasGroup() {
        Path a = Paths.get("a.adoc");
        Path b = Paths.get("b.adoc");
        Map<Path, String> titles = Map.of(a, "Zebra", b, "Apple");
        PrepareDocSymlinksMojo.NavComparator cmp = new PrepareDocSymlinksMojo.NavComparator(titles, Map.of());
        List<Path> entries = new ArrayList<>(List.of(a, b));
        entries.sort(cmp);
        assertThat(entries).containsExactly(b, a);
    }

    @Test
    void navComparator_summaryFilePlacedBeforeItsGroupChildren() {
        // Mirrors the "ai-summary" / "AI" interaction in components/nav.adoc:
        // summary file has no :group: but its title equals the children's group ⇒ summary first.
        Path summary = Paths.get("ai-summary.adoc");
        Path child = Paths.get("openai-component.adoc");
        Map<Path, String> titles = Map.of(summary, "AI", child, "OpenAI");
        Map<Path, String> groups = Map.of(child, "AI");
        PrepareDocSymlinksMojo.NavComparator cmp = new PrepareDocSymlinksMojo.NavComparator(titles, groups);
        List<Path> entries = new ArrayList<>(List.of(child, summary));
        entries.sort(cmp);
        assertThat(entries).containsExactly(summary, child);
    }

    @Test
    void navComparator_groupedEntriesSortByGroupThenTitle() {
        Path a1 = Paths.get("a1.adoc");
        Path a2 = Paths.get("a2.adoc");
        Path b1 = Paths.get("b1.adoc");
        Map<Path, String> titles = Map.of(a1, "Alpha", a2, "Beta", b1, "Gamma");
        Map<Path, String> groups = Map.of(a1, "Group A", a2, "Group A", b1, "Group B");
        PrepareDocSymlinksMojo.NavComparator cmp = new PrepareDocSymlinksMojo.NavComparator(titles, groups);
        List<Path> entries = new ArrayList<>(List.of(b1, a2, a1));
        entries.sort(cmp);
        assertThat(entries).containsExactly(a1, a2, b1);
    }

    // ----- pages below a component or language (CAMEL-28889) ---------------------------------------------------------

    @Test
    void findOwner_isThePageInTheSameFolderWithTheLongestName(@TempDir Path dir) throws Exception {
        Path bedrock = Files.createFile(dir.resolve("aws-bedrock-component.adoc"));
        Path agent = Files.createFile(dir.resolve("aws-bedrock-agent-component.adoc"));
        Path simple = Files.createFile(dir.resolve("simple-language.adoc"));

        assertThat(PrepareDocSymlinksMojo.findOwner(dir.resolve("aws-bedrock-models.adoc"))).isEqualTo(bedrock);
        assertThat(PrepareDocSymlinksMojo.findOwner(dir.resolve("aws-bedrock-agent-examples.adoc"))).isEqualTo(agent);
        assertThat(PrepareDocSymlinksMojo.findOwner(dir.resolve("simple-functions.adoc"))).isEqualTo(simple);
    }

    @Test
    void findOwner_isNullForAPageOfItsOwn(@TempDir Path dir) throws Exception {
        Path bedrock = Files.createFile(dir.resolve("aws-bedrock-component.adoc"));
        Path agent = Files.createFile(dir.resolve("aws-bedrock-agent-component.adoc"));

        assertThat(PrepareDocSymlinksMojo.findOwner(bedrock)).isNull();
        assertThat(PrepareDocSymlinksMojo.findOwner(agent)).as("a component is not below another component").isNull();
        assertThat(PrepareDocSymlinksMojo.findOwner(dir.resolve("aws-bedrock-summary.adoc"))).isNull();
        assertThat(PrepareDocSymlinksMojo.findOwner(dir.resolve("aws-bedrocks.adoc"))).as("only whole words").isNull();
        assertThat(PrepareDocSymlinksMojo.findOwner(dir.resolve("jta.adoc"))).isNull();
    }

    @Test
    void subPageLines_areSortedBelowTheOwnerWithAShortTitle(@TempDir Path dir) throws Exception {
        List<PrepareDocSymlinksMojo.SubPage> pages = List.of(
                subPage(dir, "others", "kafka-transactions.adoc", "Kafka - Transactions"),
                subPage(dir, "others", "kafka-commits.adoc", "Kafka - Commits and Idempotency"),
                subPage(dir, "ROOT", "kafka-tuning.adoc", "Tuning Kafka"));

        assertThat(PrepareDocSymlinksMojo.subPageLines("ROOT", "Kafka", "** ", pages)).containsExactly(
                "*** xref:others:kafka-commits.adoc[Commits and Idempotency]",
                "*** xref:others:kafka-transactions.adoc[Transactions]",
                "*** xref:kafka-tuning.adoc[Tuning Kafka]");
        assertThat(PrepareDocSymlinksMojo.subPageLines("ROOT", "Kafka", "*** ", pages))
                .allMatch(line -> line.startsWith("**** xref:"));
    }

    @Test
    void subPageLines_shortenTheTitleOnlyAfterTheNameOfTheOwner(@TempDir Path dir) throws Exception {
        List<PrepareDocSymlinksMojo.SubPage> pages = List.of(
                subPage(dir, "ROOT", "aws2-s3-streaming.adoc", "AWS S3 - Streaming Upload"),
                subPage(dir, "ROOT", "aws2-s3-other.adoc", "AWS S - Other"));

        assertThat(PrepareDocSymlinksMojo.subPageLines("ROOT", "AWS S3 Storage Service", "** ", pages)).containsExactly(
                "*** xref:aws2-s3-other.adoc[AWS S - Other]",
                "*** xref:aws2-s3-streaming.adoc[Streaming Upload]");
    }

    private static PrepareDocSymlinksMojo.SubPage subPage(Path dir, String module, String name, String title)
            throws Exception {
        return new PrepareDocSymlinksMojo.SubPage(
                module, name, Files.writeString(dir.resolve(name), "= " + title + "\n"));
    }

    // ----- disambiguate (CAMEL-23531) -------------------------------------------------------------------------------

    @Test
    void disambiguate_jacksonFamilyAppendsMajorVersionSuffix() throws Exception {
        Path dest = Paths.get("docs/components/modules/dataformats/examples/json");
        // Simulate the canonical Jackson 2.x vs 3.x collision: both artifacts produce `jackson.json`.
        List<Path> srcs = List.of(
                Paths.get("/repo/components/camel-jackson/src/generated/resources/META-INF/jackson.json"),
                Paths.get("/repo/components/camel-jackson3/src/generated/resources/META-INF/jackson.json"));
        assertThat(PrepareDocSymlinksMojo.disambiguate(dest, srcs))
                .containsExactly("jackson2.json", "jackson3.json");
    }

    @Test
    void disambiguate_failsLoudWhenSourceIsNotInTheJacksonFamily() {
        // Two non-jackson components flattening to the same basename: no rule applies, must fail rather than
        // silently overwrite.
        Path dest = Paths.get("docs/components/modules/dataformats/examples/json");
        List<Path> srcs = List.of(
                Paths.get("/repo/components/camel-foo/src/generated/resources/META-INF/foo.json"),
                Paths.get("/repo/components/camel-bar/src/generated/resources/META-INF/foo.json"));
        assertThatThrownBy(() -> PrepareDocSymlinksMojo.disambiguate(dest, srcs))
                .isInstanceOf(MojoFailureException.class)
                .hasMessageContaining("collision")
                .hasMessageContaining("foo.json");
    }

    @Test
    void disambiguate_failsLoudWhenJacksonRuleStillProducesDuplicates() {
        // Two 3.x sources with the same basename ⇒ the jackson rule maps both to "...3.json", so the disambiguator
        // can't resolve it. Must fail rather than write one symlink twice.
        Path dest = Paths.get("docs/components/modules/dataformats/examples/json");
        List<Path> srcs = List.of(
                Paths.get("/repo/components/camel-jackson3/src/generated/resources/META-INF/jackson.json"),
                Paths.get("/repo/components/camel-jackson3-extra/src/generated/resources/META-INF/jackson.json"));
        assertThatThrownBy(() -> PrepareDocSymlinksMojo.disambiguate(dest, srcs))
                .isInstanceOf(MojoFailureException.class)
                .hasMessageContaining("collision");
    }

    @Test
    void navComparator_isReflexivelyConsistentForRandomInput() {
        // Sort-then-sort-reverse-then-sort-again must converge and not throw IllegalArgumentException;
        // protects against accidental transitivity bugs in the 4-branch compare().
        Map<Path, String> titles = new HashMap<>();
        Map<Path, String> groups = new HashMap<>();
        List<Path> entries = new ArrayList<>();
        String[] groupAssignments = { null, "G1", "G2", null, "G1" };
        String[] titleAssignments = { "G1", "Bravo", "Alpha", "Delta", "Charlie" };
        for (int i = 0; i < titleAssignments.length; i++) {
            Path p = Paths.get("file" + i + ".adoc");
            entries.add(p);
            titles.put(p, titleAssignments[i]);
            if (groupAssignments[i] != null) {
                groups.put(p, groupAssignments[i]);
            }
        }
        PrepareDocSymlinksMojo.NavComparator cmp = new PrepareDocSymlinksMojo.NavComparator(titles, groups);
        List<Path> sorted = new ArrayList<>(entries);
        sorted.sort(cmp);
        Collections.reverse(sorted);
        sorted.sort(cmp);
        // After two sorts the order must be stable, proving the comparator is transitive enough for List.sort.
        List<Path> sortedAgain = new ArrayList<>(sorted);
        sortedAgain.sort(cmp);
        assertThat(sortedAgain).containsExactlyElementsOf(sorted);
    }

    // ----- matchesJsonFilter ----------------------------------------------------------------------------------------

    @Test
    void matchesJsonFilter_matchesRootKeyAndEipLabel(@TempDir Path dir) throws Exception {
        Path component = Files.writeString(dir.resolve("component.json"), "{\"component\":{}}");
        Path eip = Files.writeString(dir.resolve("eip.json"), "{\"model\":{\"label\":\"eip,routing\"}}");
        PrepareDocSymlinksMojo mojo = new PrepareDocSymlinksMojo();

        assertThat(mojo.matchesJsonFilter(component, "component")).isTrue();
        assertThat(mojo.matchesJsonFilter(component, "language")).isFalse();
        assertThat(mojo.matchesJsonFilter(eip, "eip")).isTrue();
    }

    @Test
    void matchesJsonFilter_skipsUnparseableAndUnreadableFiles(@TempDir Path dir) throws Exception {
        Path corrupt = Files.writeString(dir.resolve("corrupt.json"), "{not json");
        PrepareDocSymlinksMojo mojo = new PrepareDocSymlinksMojo();

        assertThat(mojo.matchesJsonFilter(corrupt, "component")).isFalse();
        assertThat(mojo.matchesJsonFilter(dir.resolve("missing.json"), "component")).isFalse();
    }
}
