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
import java.util.Locale;

import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport.Advisory;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport.Component;
import org.apache.camel.dsl.jbang.core.common.upgrade.UpgradeReport.Note;
import org.apache.camel.tooling.model.SecurityAdvisoryModel;
import org.apache.camel.tooling.model.UpgradeGuideEntryModel;

/**
 * A row of the Upgrade tab: a security advisory, a component that is removed or deprecated, or a note of the upgrade
 * guides.
 *
 * @param group   what the row is
 * @param impact  what it means for the upgrade, such as {@code breaking}; the severity for an advisory
 * @param release the release with the change, or the one that fixes the advisory
 * @param about   the components it is about
 * @param title   what it says
 * @param detail  the whole text, as Markdown
 */
record UpgradeItem(Group group, String impact, String release, String about, String title, String detail) {

    enum Group {
        SECURITY,
        COMPONENT,
        /** A note about what the integration uses. */
        NOTE,
        /** A note about Camel itself. */
        CAMEL,
        /** A change that the version in use has, and the target does not have yet. */
        MISSING
    }

    /** The rows of a report, the most important ones first. */
    static List<UpgradeItem> of(UpgradeReport report) {
        List<UpgradeItem> answer = new ArrayList<>();
        report.advisories().forEach(a -> answer.add(of(a, report.to())));
        report.components().forEach(c -> answer.add(of(c)));
        report.notes().forEach(n -> answer.add(of(n, n.camel() ? Group.CAMEL : Group.NOTE)));
        report.missing().forEach(n -> answer.add(of(n, Group.MISSING)));
        return answer;
    }

    private static UpgradeItem of(Advisory advisory, String target) {
        SecurityAdvisoryModel model = advisory.model();
        StringBuilder sb = new StringBuilder();
        sb.append(text(model.getSummary())).append("\n\n");
        line(sb, "Severity", model.getSeverity());
        if (model.getComponents() != null) {
            line(sb, "Components", String.join(", ", model.getComponents()));
        }
        line(sb, "Affected", model.getAffected());
        line(sb, "Fixed", model.getFixed());
        line(sb, "In " + target, advisory.fixed() ? "fixed" : "not fixed");
        line(sb, "Mitigation", model.getMitigation());
        line(sb, "Link", model.getUrl());
        return new UpgradeItem(
                Group.SECURITY, text(model.getSeverity()).toLowerCase(Locale.ROOT), text(advisory.upgrade()),
                text(model.getCve()), text(model.getSummary()), sb.toString());
    }

    private static UpgradeItem of(Component c) {
        String title;
        String what;
        if (c.removed()) {
            title = "The component is removed: replace it before the upgrade";
            what = "was removed in " + c.since();
        } else {
            title = "The component is deprecated: it works, and will be removed in a later release";
            what = "is deprecated" + (c.since() != null ? " since " + c.since() : "");
        }
        return new UpgradeItem(
                Group.COMPONENT, c.removed() ? "removed" : "deprecated", text(c.since()), c.artifact(), title,
                "`" + c.artifact() + "` " + what + ". See the notes about it for what to use instead.\n");
    }

    private static UpgradeItem of(Note note, Group group) {
        UpgradeGuideEntryModel entry = note.entry();
        String about = entry.getComponents().isEmpty() ? "Camel" : String.join(", ", entry.getComponents());
        String title = entry.getTitle();
        int dash = title.indexOf(" - ");
        if (dash > 0 && title.startsWith("camel-")) {
            // the components have a column of their own
            title = title.substring(dash + 3);
        }
        StringBuilder sb = new StringBuilder("## ").append(entry.getTitle()).append("\n\n");
        sb.append(text(entry.getText())).append("\n\n");
        line(sb, "Impact", note.impact());
        line(sb, "Release", entry.getTo());
        line(sb, "Link", entry.getUrl());
        return new UpgradeItem(group, note.impact(), entry.getTo(), about, title, sb.toString());
    }

    private static void line(StringBuilder sb, String name, String value) {
        if (value != null && !value.isBlank()) {
            sb.append("- **").append(name).append("**: ").append(value.strip()).append('\n');
        }
    }

    private static String text(String s) {
        return s != null ? s : "";
    }

    /** Whether the row has the text (in lower case) in one of its columns. */
    boolean matches(String term) {
        return (group == Group.SECURITY && "security".contains(term))
                || impact.contains(term) || release.contains(term) || about.toLowerCase(Locale.ROOT).contains(term)
                || title.toLowerCase(Locale.ROOT).contains(term);
    }
}
