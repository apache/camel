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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeCves;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeLibraries;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport.Note;

/**
 * The question of Shift+F8 on the Upgrade tab: plan the upgrade, from the facts of the report. The notes that can stop
 * the integration from working are in the question; the others are counted, and the AI reads them from the tab.
 */
final class UpgradeAiPrompt {

    // the most notes listed for each group, so the question stays small enough for a local model
    private static final int MAX_NOTES = 25;

    private static final String TAIL = "Read the routes and the configuration, and tell which of these it is affected by,"
                                       + " and which not. Then give a plan: the changes to make, each"
                                       + " with the file, and in which order. tui_get_table on the Upgrade tab has all"
                                       + " the notes with their text. Say so when you are not sure that a note applies."
                                       + " Make no changes to the files unless I agree.";

    private UpgradeAiPrompt() {
    }

    static String of(IntegrationInfo info, UpgradeReport report, UpgradeCvesView.Result cves) {
        boolean project = info != null && info.phantom;
        StringBuilder sb = new StringBuilder("Plan the upgrade of the ").append(project ? "project" : "running integration");
        if (info != null && info.name != null) {
            sb.append(' ').append(info.name);
        }
        if (project) {
            // it is not running, so the AI has only its files
            sb.append(" in ").append(info.sourceDir);
        }
        sb.append(" from Camel ").append(report.from()).append(" to ").append(report.to()).append(".\n");
        if (!report.artifacts().isEmpty()) {
            sb.append("It uses: ").append(String.join(", ", report.artifacts())).append(".\n");
        }
        if (report.needsNewerJava()) {
            sb.append("Camel ").append(report.to()).append(" needs Java ").append(report.javaTo())
                    .append(" or newer; Camel ").append(report.from()).append(" needs Java ").append(report.javaFrom())
                    .append(".\n");
        }
        long fixed = report.advisories().stream().filter(a -> a.fixed()).count();
        if (fixed > 0) {
            sb.append("Security advisories of Camel that the upgrade fixes: ").append(fixed).append(".\n");
        }
        cves(sb, cves);
        report.components().forEach(c -> sb.append(c.artifact()).append(c.removed() ? " was removed" : " is deprecated")
                .append(c.since() != null ? (c.removed() ? " in " : " since ") + c.since() : "").append(".\n"));
        notes(sb, "Breaking changes in what it uses", select(report, false, "breaking"));
        notes(sb, "Changed behavior in what it uses", select(report, false, "behavior"));
        notes(sb, "Breaking changes in Camel itself", select(report, true, "breaking"));
        sb.append(TAIL);
        return sb.toString();
    }

    /** The CVEs and the major steps of the libraries, when they were loaded. */
    private static void cves(StringBuilder sb, UpgradeCvesView.Result result) {
        if (result == null || result.error() != null) {
            return;
        }
        List<UpgradeCves.Cve> left = result.cves().left();
        sb.append("Known CVEs of Camel").append(result.isComplete() ? " and of the libraries it brings" : "")
                .append(": the upgrade fixes ").append(result.cves().fixed().size()).append(", and ").append(left.size())
                .append(" are in the target");
        if (!left.isEmpty()) {
            sb.append(": ").append(left.stream().limit(MAX_NOTES)
                    .map(c -> c.id() + " (" + c.affects().get(0) + ")").collect(Collectors.joining(", ")));
        }
        sb.append(".\n");
        List<UpgradeLibraries.Step> steps = result.libraries().steps();
        if (!steps.isEmpty()) {
            sb.append("Libraries with another major version: ").append(steps.stream().limit(MAX_NOTES)
                    .map(s -> s.label() + " " + s.from() + " to " + s.to()).collect(Collectors.joining(", ")))
                    .append(".\n");
        }
    }

    private static List<Note> select(UpgradeReport report, boolean camel, String impact) {
        return report.notes().stream().filter(n -> n.camel() == camel && impact.equals(n.impact())).toList();
    }

    private static void notes(StringBuilder sb, String what, List<Note> notes) {
        if (notes.isEmpty()) {
            return;
        }
        sb.append(what).append(" (").append(notes.size()).append("):\n");
        List<Note> listed = new ArrayList<>(notes.subList(0, Math.min(MAX_NOTES, notes.size())));
        for (Note note : listed) {
            sb.append("- ").append(note.entry().getTo()).append(": ").append(note.entry().getTitle()).append('\n');
        }
        if (listed.size() < notes.size()) {
            sb.append("- and ").append(notes.size() - listed.size()).append(" more\n");
        }
    }
}
