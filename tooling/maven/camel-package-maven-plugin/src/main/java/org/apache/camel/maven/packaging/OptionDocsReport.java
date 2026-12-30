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
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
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
 * The annotation is the single source of the description. Strict mode ({@code camel.option.docs.strict}) is on by
 * default: the build fails when an option takes its description from the Javadoc of its field, setter, getter, header
 * constant or fluent builder method, and names the Javadoc whose text goes into the annotation. Strict mode is off only
 * when the plugin is used outside of the Camel build, such as by camel-component-maven-plugin, and there the build
 * still falls back to that Javadoc.
 * <p>
 * With {@code camel.option.docs.report=true} the report also lists the options that have both a description in the
 * annotation and Javadoc whose text is different, so that the more accurate text can be kept in the annotation.
 * <p>
 * A field annotated with {@code @UriParam} or {@code @UriPath} has no Javadoc: the Javadoc of the setter is generated
 * from the annotation, so the Javadoc of the field would be a second copy of the description that can drift. The report
 * lists such fields, and strict mode fails on them.
 */
public final class OptionDocsReport {

    public static final String STRICT_PROPERTY = "camel.option.docs.strict";
    public static final String REPORT_PROPERTY = "camel.option.docs.report";
    public static final String JAVADOC_PROPERTY = "camel.option.docs.javadoc";

    // the block tags of Javadoc, which end its description
    private static final Pattern BLOCK_TAG
            = Pattern.compile("(^|\\s)@(param|return|throws|exception|see|deprecated|since|author|version)\\b.*",
                    Pattern.DOTALL);
    // inline tags such as {@link Foo#bar label} and {@code text}
    private static final Pattern ENTITY = Pattern.compile("&(#\\d+|#[xX]\\p{XDigit}+|[a-zA-Z]+);");
    private static final Pattern INLINE_TAG = Pattern.compile("\\{@(link|linkplain|code|literal|value)\\s+([^}]*)}");

    private final Map<String, String> javadocOnly = new TreeMap<>();
    private final Map<String, String[]> different = new TreeMap<>();
    private final Set<String> fieldJavadoc = new TreeSet<>();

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

    /**
     * A field annotated with {@code @UriParam} or {@code @UriPath} has Javadoc.
     *
     * @param className the name of the class that declares the field
     * @param field     the name of the field
     */
    public void fieldJavadoc(String className, String field) {
        fieldJavadoc.add(className + "#" + field);
    }

    public boolean isEmpty() {
        return javadocOnly.isEmpty() && different.isEmpty() && fieldJavadoc.isEmpty();
    }

    public int fieldJavadocCount() {
        return fieldJavadoc.size();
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
            fieldJavadoc.forEach(field -> log.warn("Option field has Javadoc, a second copy of the description of its"
                                                   + " annotation: " + field));
        }
        if (javadocOnly.isEmpty() && fieldJavadoc.isEmpty()) {
            return;
        }
        if (strict) {
            List<String> lines = new ArrayList<>();
            if (!javadocOnly.isEmpty()) {
                lines.add(takeTheirDescription(javadocOnly.size()) + " from Javadoc instead of the description of"
                          + " the annotation:");
                javadocOnly.forEach((option, source) -> lines.add("    " + option + " (" + source + ")"));
            }
            if (!fieldJavadoc.isEmpty()) {
                lines.add(haveJavadoc(fieldJavadoc.size()) + ", which the description of the annotation replaces:");
                fieldJavadoc.forEach(field -> lines.add("    " + field));
            }
            throw new MojoFailureException(
                    "Option descriptions must come from the annotation (" + STRICT_PROPERTY + "=true, CAMEL-28308):\n"
                                           + String.join("\n", lines));
        }
        if (!report) {
            List<String> counts = new ArrayList<>();
            if (!javadocOnly.isEmpty()) {
                counts.add(takeTheirDescription(javadocOnly.size()) + " from Javadoc instead of the annotation");
            }
            if (!fieldJavadoc.isEmpty()) {
                counts.add(haveJavadoc(fieldJavadoc.size()));
            }
            log.info(String.join(", and ", counts) + " (CAMEL-28308). Build with -D" + REPORT_PROPERTY
                     + "=true to list them.");
        }
    }

    private static String haveJavadoc(int count) {
        return count == 1
                ? "1 field with @UriParam or @UriPath has Javadoc"
                : count + " fields with @UriParam or @UriPath have Javadoc";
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
     * The text with the character entities of Javadoc, such as &amp;amp; or &amp;#64;, replaced by their characters.
     */
    static String unescape(String text) {
        Matcher m = ENTITY.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String name = m.group(1);
            String c = switch (name) {
                case "amp" -> "&";
                case "lt" -> "<";
                case "gt" -> ">";
                case "quot" -> "\"";
                case "apos" -> "'";
                default -> name.startsWith("#x") || name.startsWith("#X")
                        ? Character.toString(Integer.parseInt(name.substring(2), 16))
                        : name.startsWith("#") ? Character.toString(Integer.parseInt(name.substring(1))) : m.group();
            };
            m.appendReplacement(sb, Matcher.quoteReplacement(c));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * The text without markup, block tags and the final period, so that only differences in wording count.
     */
    static String normalize(String text) {
        String s = BLOCK_TAG.matcher(text).replaceFirst("");
        s = INLINE_TAG.matcher(s).replaceAll(OptionDocsReport::inlineTagText);
        // on one line, as the sanitizer drops a line that starts with @, such as an escaped &#64;Annotation
        s = flatten(unescape(s));
        s = JavadocHelper.sanitizeDescription(s, false);
        if (s == null) {
            return "";
        }
        // the Javadoc has a code span of the annotation as {@code}, which is only its text here
        s = flatten(s.replace("`", ""));
        while (s.endsWith(".")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }
}
