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
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.tooling.util.JavadocHelper;
import org.apache.camel.tooling.util.Strings;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugin.logging.Log;

/**
 * Collects the options and headers whose description in the catalog does not come from the {@code description} of their
 * annotation (CAMEL-28308).
 * <p>
 * The annotation is the single source of the description. Until all modules are migrated, the build falls back to the
 * Javadoc of the field, setter, getter, header constant or fluent builder method. This report lists those options, so
 * that a module can be migrated, and kept migrated: with {@code camel.option.docs.strict=true} the build fails when an
 * option takes its description from Javadoc.
 * <p>
 * With {@code camel.option.docs.report=true} the report also lists the options that have both a description in the
 * annotation and Javadoc whose text is different, so that the more accurate text can be kept in the annotation.
 */
public final class OptionDocsReport {

    public static final String STRICT_PROPERTY = "camel.option.docs.strict";
    public static final String REPORT_PROPERTY = "camel.option.docs.report";
    public static final String JAVADOC_PROPERTY = "camel.option.docs.javadoc";
    public static final String JAVADOC_ADD_PROPERTY = "camel.option.docs.javadoc.add";

    // the block tags of Javadoc, which end its description
    private static final Pattern BLOCK_TAG
            = Pattern.compile("(^|\\s)@(param|return|throws|exception|see|deprecated|since|author|version)\\b.*",
                    Pattern.DOTALL);
    // inline tags such as {@link Foo#bar label} and {@code text}
    private static final Pattern INLINE_TAG = Pattern.compile("\\{@(link|linkplain|code|literal|value)\\s+([^}]*)}");

    private final Map<String, String> javadocOnly = new TreeMap<>();
    private final Map<String, String[]> different = new TreeMap<>();

    /**
     * The description of the option comes from Javadoc, as its annotation has no description.
     *
     * @param owner  the component, header class or model the option belongs to
     * @param option the name of the option
     * @param source where the Javadoc is, such as {@code org.foo.MyEndpoint#setName}
     */
    public void javadocOnly(String owner, String option, String source) {
        javadocOnly.putIfAbsent(key(owner, option), source);
    }

    /**
     * The option has a description in the annotation and also Javadoc. Records the option when the two texts are
     * different.
     *
     * @param owner      the component, header class or model the option belongs to
     * @param option     the name of the option
     * @param annotation the description from the annotation
     * @param javadoc    the Javadoc, or {@code null} if none
     */
    public void both(String owner, String option, String annotation, String javadoc) {
        if (Strings.isNullOrEmpty(javadoc) || Strings.isNullOrEmpty(annotation)) {
            return;
        }
        if (!normalize(annotation).equals(normalize(javadoc))) {
            different.putIfAbsent(key(owner, option), new String[] { annotation, javadoc });
        }
    }

    public boolean isEmpty() {
        return javadocOnly.isEmpty() && different.isEmpty();
    }

    public int javadocOnlyCount() {
        return javadocOnly.size();
    }

    public int differentCount() {
        return different.size();
    }

    /**
     * Logs the report, and fails if strict is enabled and an option takes its description from Javadoc.
     *
     * @param log    the Maven log
     * @param strict whether an option that takes its description from Javadoc fails the build
     * @param report whether to list each option, and the options whose annotation and Javadoc have different texts
     */
    public void complete(Log log, boolean strict, boolean report) throws MojoFailureException {
        if (report) {
            javadocOnly.forEach((option, source) -> log.warn("Option description only in Javadoc: " + option
                                                             + " (" + source + ")"));
            different.forEach((option, texts) -> log.warn("Option description differs between annotation and Javadoc: "
                                                          + option + "\n    annotation: " + normalize(texts[0])
                                                          + "\n    javadoc:    " + normalize(texts[1])));
        }
        if (javadocOnly.isEmpty()) {
            return;
        }
        if (strict) {
            List<String> lines = new ArrayList<>();
            javadocOnly.forEach((option, source) -> lines.add("    " + option + " (" + source + ")"));
            throw new MojoFailureException(
                    takeTheirDescription(javadocOnly.size()) + " from Javadoc instead of the description of "
                                           + "the annotation (" + STRICT_PROPERTY + "=true, CAMEL-28308):\n"
                                           + String.join("\n", lines));
        }
        if (!report) {
            log.info(takeTheirDescription(javadocOnly.size()) + " from Javadoc instead of the annotation"
                     + " (CAMEL-28308). Build with -D" + REPORT_PROPERTY + "=true to list them.");
        }
    }

    private static String takeTheirDescription(int count) {
        return count == 1 ? "1 option takes its description" : count + " options take their description";
    }

    private static String inlineTagText(MatchResult m) {
        String text = m.group(2).trim();
        if (m.group(1).startsWith("link")) {
            int space = text.indexOf(' ');
            if (space > 0) {
                // the label
                text = text.substring(space + 1).trim();
            } else {
                // the simple name of the class, or the member
                text = text.substring(text.lastIndexOf('.') + 1);
                if (text.startsWith("#")) {
                    text = text.substring(1);
                }
            }
        }
        return Matcher.quoteReplacement(text);
    }

    private static String key(String owner, String option) {
        return owner + ": " + option;
    }

    private static String flatten(String text) {
        return text.trim().replaceAll("\\s+", " ");
    }

    /**
     * The text without markup, block tags and the final period, so that only differences in wording count.
     */
    static String normalize(String text) {
        String s = BLOCK_TAG.matcher(text).replaceFirst("");
        s = INLINE_TAG.matcher(s).replaceAll(OptionDocsReport::inlineTagText);
        s = JavadocHelper.sanitizeDescription(s, false);
        if (s == null) {
            return "";
        }
        s = flatten(s);
        while (s.endsWith(".")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }
}
