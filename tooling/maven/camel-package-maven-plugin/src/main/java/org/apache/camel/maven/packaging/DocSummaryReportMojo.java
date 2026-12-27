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
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.apache.camel.tooling.model.DocSectionParser;
import org.apache.camel.tooling.model.DocSectionParser.Section;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

/**
 * Reports how far the doc pages have a summary for each section (CAMEL-25714): per page and in total, how many sections
 * have no summary and how many summaries are stale, as the text of the section changed since the summary was written.
 * <p>
 * The goal is not bound to the build and never fails it, so a doc fix does not break the build. Run it by hand, for
 * example in {@code components}:
 *
 * <pre>
 * mvn camel-package:doc-summary-report -N
 * </pre>
 *
 * {@code -Dcamel.docSummary.output=sections.json} writes the sections to summarize next, with their file, line, title,
 * parent and hash, for the AI pass that writes the summaries.
 */
@Mojo(name = "doc-summary-report", threadSafe = true, requiresProject = false, aggregator = true)
public class DocSummaryReportMojo extends AbstractMojo {

    /** The directory whose doc pages ({@code src/main/docs}, at any depth) are reported. */
    @Parameter(property = "camel.docSummary.dir", defaultValue = "${basedir}")
    protected File dir;

    /** Lists every page that has a section to summarize, not only the totals. */
    @Parameter(property = "camel.docSummary.details", defaultValue = "false")
    protected boolean details;

    /** A JSON file to write the sections to summarize to: missing and stale, with file, line, title and hash. */
    @Parameter(property = "camel.docSummary.output")
    protected File output;

    @Override
    public void execute() throws MojoExecutionException {
        try {
            Path base = dir.toPath();
            List<PageReport> pages = report(base);
            int sections = 0;
            int summarized = 0;
            int missing = 0;
            int stale = 0;
            JsonArray todo = new JsonArray();
            for (PageReport page : pages) {
                sections += page.sections().size();
                summarized += page.summarized();
                missing += page.missing();
                stale += page.stale();
                if (details && page.missing() + page.stale() > 0) {
                    getLog().info(String.format("%-90s %4d sections %4d missing %4d stale", base.relativize(page.page()),
                            page.sections().size(), page.missing(), page.stale()));
                }
                for (Section s : page.sections()) {
                    if (s.summary() == null || s.stale()) {
                        JsonObject entry = new JsonObject();
                        entry.put("file", base.relativize(page.page()).toString());
                        entry.put("line", s.line());
                        entry.put("title", s.title());
                        if (s.parent() != null) {
                            entry.put("parent", s.parent());
                        }
                        entry.put("state", s.summary() == null ? "missing" : "stale");
                        entry.put("hash", s.hash());
                        entry.put("size", s.own().length());
                        todo.add(entry);
                    }
                }
            }
            getLog().info(String.format(
                    "Doc section summaries: %d pages, %d sections, %d with a summary, %d missing, %d stale",
                    pages.size(), sections, summarized, missing, stale));
            if (output != null) {
                Files.writeString(output.toPath(), Jsoner.prettyPrint(todo.toJson()), StandardCharsets.UTF_8);
                getLog().info("Wrote " + todo.size() + " sections to summarize to " + output);
            }
        } catch (IOException e) {
            throw new MojoExecutionException("Cannot report the doc section summaries of " + dir, e);
        }
    }

    /**
     * The sections of a doc page, and how many have a summary, none, or a stale one.
     */
    public record PageReport(Path page, List<Section> sections) {

        public int summarized() {
            return (int) sections.stream().filter(s -> s.summary() != null && !s.stale()).count();
        }

        public int missing() {
            return (int) sections.stream().filter(s -> s.summary() == null).count();
        }

        public int stale() {
            return (int) sections.stream().filter(Section::stale).count();
        }
    }

    /** The doc pages below the directory, in {@code src/main/docs} at any depth, in the order of their path. */
    public static List<PageReport> report(Path base) throws IOException {
        List<Path> pages = new ArrayList<>();
        Set<String> skipped = Set.of("target", "node_modules", ".git", ".camel-jbang");
        Files.walkFileTree(base, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes attrs) {
                Path name = d.getFileName();
                return name != null && skipped.contains(name.toString())
                        ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path f, BasicFileAttributes attrs) {
                if (f.toString().endsWith(".adoc") && f.toString().replace('\\', '/').contains("/src/main/docs/")) {
                    pages.add(f);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        pages.sort(null);
        List<PageReport> answer = new ArrayList<>();
        for (Path page : pages) {
            answer.add(new PageReport(page, DocSectionParser.parse(Files.readString(page, StandardCharsets.UTF_8))));
        }
        return answer;
    }
}
