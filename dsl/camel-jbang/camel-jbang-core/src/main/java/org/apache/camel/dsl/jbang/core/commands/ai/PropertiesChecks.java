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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.ConfigurationPropertiesValidationResult;
import org.apache.camel.tooling.model.MainModel;

/**
 * The application.properties checks of {@link SourceValidator}: unknown camel.* options with the option meant, an
 * endpoint option set on the component, invented switches, the log level, prose lines.
 */
final class PropertiesChecks {

    private PropertiesChecks() {
    }

    /**
     * Validates a properties file line by line: {@code camel.*} keys against the catalog, the rest with the extra
     * check.
     */
    public static List<String> validateProperties(
            String content, CamelCatalog catalog, Function<String, String> extraPropertyLine) {
        return validateProperties(content, catalog, extraPropertyLine, false);
    }

    static List<String> validateProperties(
            String content, CamelCatalog catalog, Function<String, String> extraPropertyLine, boolean springBoot) {
        return validatePropertiesLines(content,
                line -> validatePropertyLine(line, catalog, extraPropertyLine, springBoot));
    }

    /** camel.<group>.<rest>=: the option groups of the main model (resilience4j, faulttolerance, threadpool...). */
    static final Pattern GROUP_KEY_PATTERN = Pattern.compile("^\\s*camel\\.([a-zA-Z0-9-]+)\\.([^=\\s]+)\\s*=");

    /** The camel.* prefixes whose keys legitimately nest, or that other checks own. */
    private static final Set<String> NESTING_GROUPS = Set.of("component", "dataformat", "language", "beans", "variable",
            "kamelet", "jbang", "route-template", "routeTemplate", "main", "rest", "server", "management");

    /**
     * camel.resilience4j.circuitbreaker.supplierCircuitBreaker.slidingWindowSize=4, an invented per-id form: the
     * catalog accepts it and the run dies at startup ("Cannot find getter method: supplierCircuitBreaker on bean: class
     * java.lang.String"). The options of a group are global, one segment after the group; resilience4j is also set per
     * circuit breaker in the route (CAMEL-24856).
     */
    static String nestedGroupKeyHint(String line, CamelCatalog catalog) {
        Matcher m = GROUP_KEY_PATTERN.matcher(line);
        if (!m.find()) {
            return null;
        }
        String group = m.group(1);
        String rest = m.group(2);
        if (!rest.contains(".") || rest.contains("[") || NESTING_GROUPS.contains(group)) {
            return null;
        }
        MainModel mm = catalog.mainModel();
        if (mm == null) {
            return null; // a catalog without the main model: the key goes to the catalog as is
        }
        String prefix = "camel." + group + ".";
        MainModel.MainGroupModel nested = mm.findGroup(prefix + rest);
        if (nested != null && nested.getName().length() > prefix.length()) {
            return null; // a group nested in the group, such as camel.security.jasypt: the catalog checks the key
        }
        List<String> options = new ArrayList<>();
        for (var o : mm.getOptions()) {
            if (o.getName().startsWith(prefix) && !o.getName().substring(prefix.length()).contains(".")) {
                options.add(o.getName().substring(prefix.length()));
            }
        }
        if (options.isEmpty()) {
            return null; // not a known group: the catalog reports the key
        }
        String first = rest.substring(0, rest.indexOf('.'));
        String last = rest.substring(rest.lastIndexOf('.') + 1);
        String option = options.contains(last) ? last : closestName(last, options);
        String example = "camel." + group + "." + (option != null ? option : options.get(0)) + "=...";
        String more = "resilience4j".equals(group)
                ? ", or per circuit breaker in the route: circuitBreaker: {resilience4jConfiguration: {"
                  + (option != null ? option : "...") + ": ...}}"
                : "; the options are " + String.join(", ", options.size() > 8 ? options.subList(0, 8) : options)
                  + (options.size() > 8 ? ", ..." : "");
        return first + "    Unknown option (camel." + group + " has no nested settings such as " + first
               + ": its options are global, " + example + more + ")";
    }

    /** Validates one properties line: a {@code camel.*} key against the catalog, any other with the extra check. */
    static final Pattern COMPONENT_KEY_PATTERN
            = Pattern.compile("^\\s*camel\\.(component|dataformat|language)\\.([A-Za-z0-9-]+)\\.");

    static final Pattern ROOT_LEVEL_PATTERN
            = Pattern.compile("^\\s*logging\\.level\\.root\\s*=\\s*(WARN|WARNING|ERROR|FATAL|OFF)\\s*$",
                    Pattern.CASE_INSENSITIVE);

    public static String validatePropertyLine(String line, CamelCatalog catalog, Function<String, String> extra) {
        return validatePropertyLine(line, catalog, extra, false);
    }

    static String validatePropertyLine(
            String line, CamelCatalog catalog, Function<String, String> extra, boolean springBoot) {
        return checkLine(line, catalog, extra, springBoot).error();
    }

    /** The problem of a line, or null, with what the catalog said of it when it was asked (or null). */
    private record LineCheck(String error, ConfigurationPropertiesValidationResult result) {
    }

    private static LineCheck checkLine(
            String line, CamelCatalog catalog, Function<String, String> extra, boolean springBoot) {
        Matcher rl = ROOT_LEVEL_PATTERN.matcher(line);
        if (rl.find()) {
            // the log EIP logs under the route file's name, so a root level above INFO hides the route's own output
            return new LineCheck(
                    "logging.level.root=" + rl.group(1) + " also hides the route's own log steps (they log at"
                                 + " INFO under the route file's name): keep root at INFO, or add"
                                 + " logging.level.<route-file-name>=INFO",
                    null);
        }
        // camel.component.logger.level: the catalog skips a component it does not know, camel run does not
        Matcher km = COMPONENT_KEY_PATTERN.matcher(line);
        if (km.find()) {
            String kind = km.group(1);
            String name = km.group(2);
            List<String> known = switch (kind) {
                case "component" -> catalog.findComponentNames();
                case "dataformat" -> catalog.findDataFormatNames();
                default -> catalog.findLanguageNames();
            };
            if (!known.contains(name)) {
                String closest = closestName(name, known);
                return new LineCheck(
                        name + "    Unknown " + kind + (closest != null ? " (did you mean " + closest + "?)" : ""), null);
            }
        }
        // camel.resilience4j.circuitbreaker.<id>.<option>: a nested segment under a known option group (CAMEL-24856)
        String nested = nestedGroupKeyHint(line, catalog);
        if (nested != null) {
            return new LineCheck(nested, null);
        }
        ConfigurationPropertiesValidationResult result = null;
        try {
            result = catalog.validateConfigurationProperty(line);
            if (result.isAccepted()) {
                if (!result.isSuccess() && !(springBoot && springBootStarterOption(line, result))) {
                    String msg = result.summaryErrorMessage(false);
                    if (msg != null) {
                        msg = msg.trim();
                        String hint = mainOptionHint(line, catalog);
                        if (hint != null) {
                            // the hint says what to write; the catalog's edit-distance suggestion over the full keys
                            // can point elsewhere (camel.main.loggingLevel -> camel.debug.loggingLevel)
                            msg = msg.replaceFirst("\\. Did you mean: \\[[^]]*]", "");
                        }
                        if (hint == null && km.reset().find() && "component".equals(km.group(1))) {
                            hint = endpointOptionHint(km.group(2), line, catalog);
                        }
                        return new LineCheck(hint != null ? msg + " " + hint : msg, result);
                    }
                }
                return new LineCheck(null, result);
            }
            // camel.tracing.enabled: a group Camel does not have, which the catalog leaves to the caller
            String unknown = unknownGroupHint(line, catalog);
            if (unknown != null) {
                return new LineCheck(unknown, result);
            }
        } catch (Exception e) {
            // ignore validation errors
        }
        return new LineCheck(extra != null ? extra.apply(line) : null, result);
    }

    /**
     * The camel.* prefixes Camel reads besides the groups of the main model: in camel-main, the keys the user names
     * (beans, variables, Kamelets, route templates), the options of the CamelContext and the dev consoles as they are,
     * and the global options; the prefixes of components (camel.kubernetes-config, camel.oauth, camel.knative,
     * camel.wolf-defender), the virtual threads (camel.threads.virtual.enabled), the resource loader and the
     * customizers; and the keys of the Camel CLI, its TUI, MCP server, launcher and test infra, and the defaults of its
     * commands (camel.run.dev). Without dashes and in lower case, as a group is compared.
     */
    private static final Set<String> OTHER_GROUPS = Set.of("component", "dataformat", "language", "beans", "variable",
            "kamelet", "routetemplate", "context", "devconsole", "globaloptions", "kubernetesconfig", "oauth", "knative",
            "wolfdefender", "threads", "resource", "customizer", "jbang", "tui", "cli", "mcp", "catalog", "launcher",
            "infra", "run", "export");

    /** Where the log level is set, for a camel.* key that tries to set it. */
    private static final String LOG_LEVEL
            = "the log level is set with logging.level.root=INFO, or logging.level.<package>=DEBUG for one package";

    /** The camel.* groups of other runtimes: the Camel Spring Boot starters and Camel K. */
    private static final Set<String> OTHER_RUNTIME_GROUPS = Set.of("springboot", "servlet", "cloud", "openapi",
            "springdoc", "observation", "micrometer", "clustered", "mcpserver", "k");

    /**
     * camel.tracing.enabled=true: a key of a group Camel does not have. camel-main puts each camel.* key in its group
     * and drops one of a group it does not know without a word, so the tracing the line was meant to turn on stays off.
     * The catalog leaves such a key to the caller, as it judges only its own groups (CAMEL-26960).
     * <p>
     * Said only when the key that was meant is near: the option in a group of a near name (camel.trace.enabled), a dash
     * for the dot of a group (camel.metrics-enabled: camel.metrics.enabled), an option of camel.main (camel.profile:
     * camel.main.profile), an option of a component without component. (camel.kafka.brokers), or a group of a near
     * name; and a log level (camel.logging.level), which is set with logging.level.root. A key that is near none of
     * them is left alone: camel. is also a prefix of keys of the user's own, such as camel.kafka.topic.logs used as
     * {{camel.kafka.topic.logs}} in a route. Null as well when the group is one Camel reads.
     */
    static String unknownGroupHint(String line, CamelCatalog catalog) {
        String key = line.contains("=") ? line.substring(0, line.indexOf('=')).trim() : line.trim();
        MainModel mm = catalog.mainModel();
        if (!key.startsWith("camel.") || mm == null) {
            return null;
        }
        String rest = key.substring("camel.".length());
        int dot = rest.indexOf('.');
        String group = dot > 0 ? rest.substring(0, dot) : rest;
        String after = dot > 0 ? rest.substring(dot) : "";
        Set<String> options = new HashSet<>();
        Map<String, String> groups = new LinkedHashMap<>();
        for (var o : mm.getOptions()) {
            options.add(normalized(o.getName()));
            String name = o.getName().substring(o.getName().indexOf('.') + 1);
            String first = name.contains(".") ? name.substring(0, name.indexOf('.')) : name;
            groups.putIfAbsent(normalized(first), first);
        }
        // camel.route-template[0].name: the index of an item of the group is not part of its name
        String unknown = normalized(group.replaceFirst("\\[.*", ""));
        if (unknown.isEmpty() || groups.containsKey(unknown) || OTHER_GROUPS.contains(unknown)
                || OTHER_RUNTIME_GROUPS.contains(unknown)) {
            return null;
        }
        if (unknown.matches("log(ging)?(level)?") && (after.isEmpty() || normalized(after).contains("level"))) {
            // camel.logging.level=INFO: the log level is a logging.level.* key, near no Camel key
            return group + "    Unknown option (camel." + group + " is not a group of Camel options; " + LOG_LEVEL + ")";
        }
        String meant = null;
        String dotted = "camel." + group.replaceFirst("-", ".") + after;
        if (group.contains("-") && options.contains(normalized(dotted))) {
            meant = dotted;
        }
        List<String> near = groups.values().stream().filter(g -> isNear(unknown, normalized(g)))
                .sorted(Comparator.comparingInt(g -> editDistance(unknown, normalized(g)))).toList();
        for (String g : near) {
            if (meant == null && dot > 0 && options.contains(normalized("camel." + g + after))) {
                meant = "camel." + g + after;
            }
        }
        if (meant == null && dot < 0 && options.contains(normalized("camel.main." + group))) {
            meant = "camel.main." + group;
        }
        if (meant == null && dot > 0 && isComponentOption(catalog, group, rest.substring(dot + 1))) {
            meant = "camel.component." + group + after;
        }
        if (meant == null && !near.isEmpty()) {
            meant = "camel." + near.get(0) + ".*";
        }
        return meant == null
                ? null
                : group + "    Unknown option (camel." + group + " is not a group of Camel options; did you mean " + meant
                  + "?)";
    }

    /** Whether the option is one of the component, as a camel.component.name.option key sets it. */
    private static boolean isComponentOption(CamelCatalog catalog, String component, String option) {
        var model = catalog.findComponentNames().contains(component) ? catalog.componentModel(component) : null;
        return model != null && model.getComponentOptions().stream()
                .anyMatch(o -> normalized(o.getName()).equals(normalized(option)));
    }

    /** A group name as it is compared: camel-main reads the keys without regard to case, and dashes as camel case. */
    private static String normalized(String name) {
        return name.replace("-", "").toLowerCase(Locale.ROOT);
    }

    /** Whether a group name is near another: one starts the other, they start with the same four letters, or a typo. */
    private static boolean isNear(String unknown, String group) {
        int same = 0;
        while (same < unknown.length() && same < group.length() && unknown.charAt(same) == group.charAt(same)) {
            same++;
        }
        return unknown.startsWith(group) || group.startsWith(unknown) || same >= 4 || editDistance(unknown, group) <= 2;
    }

    /**
     * For an unknown camel.main.* key, the closest real option name (camel.main.duration -> durationMaxSeconds). For an
     * option that exists in another group of the main configuration, that group (camel.component.netty-http
     * .binding-mode -> camel.rest.bindingMode; camel.main.binding-mode -> camel.rest.bindingMode).
     */
    static String mainOptionHint(String line, CamelCatalog catalog) {
        String key = line.contains("=") ? line.substring(0, line.indexOf('=')).trim() : line.trim();
        if (!key.startsWith("camel.")) {
            return null;
        }
        String option = key.substring(key.lastIndexOf('.') + 1);
        String camel = dashToCamelCase(option);
        boolean main = key.startsWith("camel.main.");
        if (main && camel.toLowerCase(Locale.ROOT).matches("duration(strict|check|strictcheck|logging|logger)[a-z]*")) {
            // camel.main.durationStrictCheck=false, durationLoggingEnabled=true: nothing to switch off or on
            return "(there is no such switch: camel.main.duration=15s (or durationMaxSeconds=15) is all that limits a"
                   + " run, and without it the application runs until stopped; remove the line)";
        }
        if (main && camel.toLowerCase(Locale.ROOT).matches("log(ging)?level|log(ging)?")) {
            // camel.main.loggingLevel=INFO: the log level is a logging.level.* key, not a camel.* option
            return "(" + LOG_LEVEL + ")";
        }
        try {
            List<String> known = new ArrayList<>();
            List<String> elsewhere = new ArrayList<>();
            for (var o : catalog.mainModel().getOptions()) {
                String n = o.getName();
                if (n.startsWith("camel.main.")) {
                    known.add(n.substring("camel.main.".length()));
                }
                String group = n.substring(0, n.lastIndexOf('.'));
                String name = n.substring(n.lastIndexOf('.') + 1);
                if (!key.startsWith(group + ".") && name.equalsIgnoreCase(camel)) {
                    elsewhere.add(n);
                }
                // camel.main.restComponent: the group's own name folded into the option (camel.rest.component)
                String groupWord = group.substring(group.lastIndexOf('.') + 1);
                if (main && camel.length() > groupWord.length() && camel.toLowerCase(Locale.ROOT).startsWith(groupWord)
                        && Character.isUpperCase(camel.charAt(groupWord.length()))
                        && name.equalsIgnoreCase(camel.substring(groupWord.length()))) {
                    return "(did you mean " + n + "? the " + groupWord + " options are the camel." + groupWord + ".* keys)";
                }
            }
            if (main) {
                if (known.contains(camel)) {
                    return !camel.equals(option) ? "(did you mean camel.main." + camel + "?)" : null;
                }
                List<String> closest = new ArrayList<>(closestNames(camel, known));
                if (!closest.isEmpty()) {
                    String note = "";
                    if (closest.remove("durationMaxSeconds")) {
                        // camel.main.duration=60s: the option a run limit means, and its value has no unit
                        closest.add(0, "durationMaxSeconds");
                        note = "; durationMaxSeconds is a number of seconds without a unit, such as 60";
                    }
                    return "(did you mean " + String.join(", ", closest.stream().map(c -> "camel.main." + c).toList())
                           + "?" + note + ")";
                }
            }
            if ((camel.equals("enabled") || camel.equals("enable")) && !main) {
                // camel.resilience4j.enabled=true: the group has no switch, it applies when the route uses the feature
                String group = key.substring(0, key.lastIndexOf('.'));
                List<String> options = new ArrayList<>();
                for (var o : catalog.mainModel().getOptions()) {
                    if (o.getName().startsWith(group + ".")) {
                        options.add(o.getName().substring(group.length() + 1));
                    }
                }
                if (!options.isEmpty()) {
                    return "(" + group + " has no enabled switch: its settings apply when a route uses the feature; the options"
                           + " are " + String.join(", ", options.size() > 8 ? options.subList(0, 8) : options)
                           + (options.size() > 8 ? ", ..." : "") + ")";
                }
            }
            if (!elsewhere.isEmpty()) {
                // the groups a route author means most often first: camel.rest before camel.management
                elsewhere.sort(java.util.Comparator.comparingInt(n -> groupRank(n.substring(0, n.lastIndexOf('.')))));
                List<String> groups = elsewhere.stream().map(n -> n.substring(0, n.lastIndexOf('.'))).limit(3).toList();
                String where = groups.size() == 1
                        ? groups.get(0)
                        : String.join(", ", groups.subList(0, groups.size() - 1)) + " or " + groups.get(groups.size() - 1);
                return "(did you mean " + elsewhere.get(0) + "? " + option + " is an option of " + where
                       + (main ? "" : ", not of the " + key.substring(0, key.lastIndexOf('.')) + " key") + ")";
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * camel.component.timer.period=1000: period is an endpoint option (it goes in the uri), the camel.component.* keys
     * are the component's own options; say so and name a few of those.
     */
    static String endpointOptionHint(String scheme, String line, CamelCatalog catalog) {
        try {
            String key = line.contains("=") ? line.substring(0, line.indexOf('=')).trim() : line.trim();
            String option = dashToCamelCase(key.substring(key.lastIndexOf('.') + 1));
            var model = catalog.componentModel(scheme);
            if (model == null) {
                return null;
            }
            boolean endpointOption = model.getEndpointOptions().stream().anyMatch(o -> o.getName().equals(option));
            if (!endpointOption) {
                return null;
            }
            List<String> componentOptions = model.getComponentOptions().stream().map(o -> o.getName()).limit(6).toList();
            return "(" + option + " is an endpoint option of " + scheme + ": set it in the uri, " + scheme + ":name?" + option
                   + "=...; the camel.component." + scheme + ".* keys are the component's own options"
                   + (componentOptions.isEmpty() ? "" : ": " + String.join(", ", componentOptions)) + ")";
        } catch (Exception e) {
            return null;
        }
    }

    static final List<String> GROUP_ORDER
            = List.of("camel.main", "camel.rest", "camel.server", "camel.management", "camel.health", "camel.metrics");

    static int groupRank(String group) {
        int i = GROUP_ORDER.indexOf(group);
        return i < 0 ? GROUP_ORDER.size() : i;
    }

    static String dashToCamelCase(String text) {
        if (!text.contains("-")) {
            return text;
        }
        StringBuilder sb = new StringBuilder();
        boolean upper = false;
        for (char ch : text.toCharArray()) {
            if (ch == '-') {
                upper = true;
            } else {
                sb.append(upper ? Character.toUpperCase(ch) : ch);
                upper = false;
            }
        }
        return sb.toString();
    }

    static String closestName(String name, List<String> known) {
        List<String> all = closestNames(name, known);
        return all.isEmpty() ? null : String.join(", ", all);
    }

    /** Up to three names within edit distance, the closest first; a prefix match counts as distance 1. */
    static List<String> closestNames(String name, List<String> known) {
        int threshold = Math.max(2, name.length() / 3);
        String lower = name.toLowerCase(Locale.ROOT);
        Map<String, Integer> distances = new LinkedHashMap<>();
        for (String k : known) {
            String kl = k.toLowerCase(Locale.ROOT);
            int d = lower.startsWith(kl) || kl.startsWith(lower) ? 1 : editDistance(lower, kl);
            if (d <= threshold) {
                distances.put(k, d);
            }
        }
        if (distances.isEmpty()) {
            // durationStyle: nothing within edit distance, so the options that start with the same word (duration)
            String word = leadingWord(name).toLowerCase(Locale.ROOT);
            if (word.length() >= 5) {
                for (String k : known) {
                    if (k.toLowerCase(Locale.ROOT).startsWith(word)) {
                        distances.put(k, 1);
                    }
                }
            }
        }
        return distances.entrySet().stream()
                .sorted(Map.Entry.<String, Integer> comparingByValue().thenComparing(e -> e.getKey().length())
                        .thenComparing(Map.Entry::getKey))
                .limit(3)
                .map(Map.Entry::getKey)
                .toList();
    }

    /** The first camelCase or dash-separated word of a name (durationStyle, duration-style -> duration). */
    static String leadingWord(String name) {
        int i = 0;
        while (i < name.length() && Character.isLowerCase(name.charAt(i))) {
            i++;
        }
        return name.substring(0, i);
    }

    static int editDistance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }

    /** The index of the first unescaped '=' or ':' in a properties line, or -1. */
    static int firstSeparator(String line) {
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '\\') {
                i++;
            } else if (ch == '=' || ch == ':') {
                return i;
            }
        }
        return -1;
    }

    /** Runs a line validator over the key=value lines of a properties file, prefixing each message with its line. */
    public static List<String> validatePropertiesLines(String content, Function<String, String> lineValidator) {
        List<String> msgs = new ArrayList<>();
        int[] prose = new int[1];
        forEachLine(content, (number, line) -> {
            String error = lineValidator.apply(line);
            if (error != null) {
                msgs.add("Line " + number + ": " + error);
            }
        }, (number, line) -> addProseMessage(msgs, ++prose[0], number, line));
        return msgs;
    }

    /**
     * The message of the n-th line of text that is not a property: an explanation appended after the properties.
     * java.util.Properties reads it as keys with no value, so camel run does not fail on it, but it is not what the
     * author meant.
     */
    private static void addProseMessage(List<String> msgs, int nth, int number, String line) {
        if (nth <= 3) {
            msgs.add("Line " + number + " is not a property (\""
                     + (line.length() > 40 ? line.substring(0, 40) + "..." : line)
                     + "\"): a properties file holds key=value lines; put explanations in a # comment or leave"
                     + " them out");
        } else if (nth == 4) {
            msgs.add("Line " + number + " and the lines after it: more text that is not a property; the"
                     + " file must end with its last key=value line");
        }
    }

    /**
     * The problems of a properties file, as {@link #validateProperties} finds them, with what the check covered: how
     * many lines are valid, wrong or not checked, and a note for each deprecated option. One pass, each line checked
     * once. No value of a line is in the report, as a value can be a secret.
     */
    static SourceValidator.PropertiesReport report(
            String content, CamelCatalog catalog, Function<String, String> extra, boolean springBoot) {
        List<String> problems = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        List<String> notChecked = new ArrayList<>();
        // valid, errors, prose lines
        int[] count = new int[3];
        forEachLine(content, (number, line) -> {
            LineCheck check = checkLine(line, catalog, extra, springBoot);
            if (check.error() != null) {
                problems.add("Line " + number + ": " + check.error());
                count[1]++;
                return;
            }
            int sep = firstSeparator(line);
            if (sep < 0) {
                // an escaped separator only (my\=key): no key to check
                notChecked.add("Line " + number + ": not a key=value line");
                return;
            }
            String key = line.substring(0, sep).trim();
            ConfigurationPropertiesValidationResult result = check.result();
            String reason = null;
            if (result == null || !result.isAccepted()) {
                reason = key.startsWith("camel.") ? "not checked by the catalog" : "not a Camel property";
            } else if (springBoot && springBootStarterOption(line, result)) {
                reason = "Spring Boot starter option";
            }
            if (reason != null) {
                notChecked.add("Line " + number + ": " + key + " (" + reason + ")");
                return;
            }
            count[0]++;
            if (result.getDeprecated() != null && !result.getDeprecated().isEmpty()) {
                notes.add("Line " + number + ": " + key + " is deprecated");
            }
            if (result.getUnknownComponent() != null) {
                notes.add("Line " + number + ": " + key + " names an unknown component");
            }
        }, (number, line) -> {
            count[1]++;
            addProseMessage(problems, ++count[2], number, line);
        });
        return new SourceValidator.PropertiesReport(
                problems, notes, notChecked, count[0] + count[1] + notChecked.size(), count[0], count[1], notes.size(),
                notChecked.size());
    }

    /**
     * Whether the only problem of the line is an option unknown to camel-main in a group a Spring Boot starter can add
     * options to, such as camel.metrics.uriTagEnabled of camel-micrometer-starter. The groups camel-main has in full
     * keep the check.
     */
    private static boolean springBootStarterOption(String line, ConfigurationPropertiesValidationResult result) {
        if (!result.isAccepted() || result.isSuccess()) {
            return false;
        }
        String key = line.contains("=") ? line.substring(0, line.indexOf('=')).trim() : line;
        // without dashes and in lower case, as the relaxed binding of Spring Boot (camel.thread-pool)
        String normalized = key.replace("-", "").toLowerCase(Locale.ENGLISH);
        if (FULLY_CHECKED_PREFIXES.stream().anyMatch(normalized::startsWith)) {
            return false;
        }
        Set<String> unknown = result.getUnknown();
        return unknown != null && !unknown.isEmpty()
                && result.getNumberOfErrors() == unknown.size()
                && result.getSyntaxError() == null
                && result.getIncapable() == null
                && result.getInvalidBoolean() == null
                && result.getInvalidEnum() == null
                && result.getInvalidInteger() == null
                && result.getInvalidNumber() == null
                && result.getInvalidDuration() == null;
    }

    private static final List<String> FULLY_CHECKED_PREFIXES = List.of("camel.component.", "camel.dataformat.",
            "camel.language.", "camel.main.", "camel.resilience4j.", "camel.faulttolerance.", "camel.threadpool.",
            "camel.health.", "camel.lra.", "camel.rest.");

    /**
     * Hands each key=value line of a properties file to one consumer, and each line of text that is not a property to
     * the other, with the line number. Comments, blank lines and continuation lines are skipped.
     */
    private static void forEachLine(
            String content, BiConsumer<Integer, String> property, BiConsumer<Integer, String> prose) {
        if (content == null) {
            return;
        }
        String[] lines = content.split("\n", -1);
        boolean continued = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            boolean wasContinued = continued;
            continued = line.endsWith("\\");
            if (wasContinued || line.isEmpty() || line.startsWith("#") || line.startsWith("!")) {
                continue;
            }
            int sep = firstSeparator(line);
            String key = sep < 0 ? line : line.substring(0, sep).trim();
            if (key.isEmpty() || key.contains(" ") || key.contains("\t") || sep < 0 && key.startsWith("`")) {
                prose.accept(i + 1, line);
            } else if (line.contains("=")) {
                property.accept(i + 1, lines[i]);
            }
        }
    }

}
