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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Where the path of an expression finds nothing in a sample document, said in terms of the document (CAMEL-28598): the
 * fields of the object where the path stopped, where else a field of that name is, and the form that reads a field of
 * each element of an array. A model that reads a field the document does not have gets null, an empty list or the error
 * of the library ({@code PathNotFoundException: No results for path: $['customer']}), and guesses again.
 * <p>
 * Only for the paths that can be read from the text of the expression: a jsonpath of fields, indexes and wildcards
 * ({@code $.order.items[0].sku}, {@code $['order']['items'][*]}), and a jq path ({@code .order.items[].sku}). A filter,
 * a deep scan, a function or a pipe is no such path, and gives no note.
 */
final class DocumentPaths {

    /** The keys of an object that a note lists. */
    private static final int MAX_KEYS = 20;

    /** The places elsewhere in the document that a note names. */
    private static final int MAX_PLACES = 3;

    /** The values the search for a field elsewhere looks at, so a large document does not take long. */
    private static final int MAX_VISITS = 10_000;

    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][\\w$-]*");
    private static final Pattern JQ_IDENTIFIER = Pattern.compile("[A-Za-z_][\\w]*");

    private enum Kind {
        FIELD,
        INDEX,
        ALL
    }

    private record Step(Kind kind, String name, int index) {

        static Step field(String name) {
            return new Step(Kind.FIELD, name, 0);
        }

        static Step index(int index) {
            return new Step(Kind.INDEX, null, index);
        }

        static final Step ALL = new Step(Kind.ALL, null, 0);
    }

    /** How a language writes a path. */
    private enum Syntax {
        JSONPATH,
        JQ;

        String render(List<Step> steps) {
            StringBuilder sb = new StringBuilder(this == JSONPATH ? "$" : "");
            for (Step s : steps) {
                switch (s.kind()) {
                    case FIELD -> {
                        if (this == JSONPATH) {
                            sb.append(IDENTIFIER.matcher(s.name()).matches()
                                    ? "." + s.name() : "['" + s.name().replace("'", "\\'") + "']");
                        } else if (JQ_IDENTIFIER.matcher(s.name()).matches()) {
                            sb.append('.').append(s.name());
                        } else {
                            sb.append(sb.isEmpty() ? "." : "").append("[\"").append(s.name().replace("\"", "\\\""))
                                    .append("\"]");
                        }
                    }
                    case INDEX -> sb.append(this == JQ && sb.isEmpty() ? "." : "").append('[').append(s.index())
                            .append(']');
                    default -> sb.append(this == JQ && sb.isEmpty() ? "." : "").append(this == JSONPATH ? "[*]" : "[]");
                }
            }
            return sb.isEmpty() ? "." : sb.toString();
        }
    }

    private DocumentPaths() {
    }

    /**
     * What the document has where the path of the expression finds nothing, or null when the path finds something, or
     * is no path this can follow.
     *
     * @param  language   the language of the expression: jsonpath or jq
     * @param  expression the expression
     * @param  document   the document as data: a Map, a List and their values, as unmarshal: json gives it
     * @return            the note, or null
     */
    static String missing(String language, String expression, Object document) {
        if (expression == null || !(document instanceof Map || document instanceof List)) {
            return null;
        }
        Syntax syntax;
        List<Step> steps;
        if ("jsonpath".equals(language)) {
            syntax = Syntax.JSONPATH;
            steps = jsonPath(expression.strip());
        } else if ("jq".equals(language)) {
            syntax = Syntax.JQ;
            steps = jqPath(expression.strip());
        } else {
            return null;
        }
        if (steps == null || steps.isEmpty()) {
            return null;
        }
        return walk(new Walk(syntax, document), document, new ArrayList<>(), steps);
    }

    /** The steps of a jsonpath of fields, indexes and wildcards, else null. */
    private static List<Step> jsonPath(String text) {
        if (text.contains("${") || text.startsWith("@")) {
            return null;
        }
        int i = text.startsWith("$") ? 1 : 0;
        List<Step> steps = new ArrayList<>();
        if (i == 0) {
            // as jsonpath takes it: a path that does not start with $ starts at the root
            int end = nameEnd(text, 0);
            if (end == 0) {
                return null;
            }
            steps.add(nameStep(text.substring(0, end)));
            i = end;
        }
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '.') {
                if (i + 1 >= text.length() || text.charAt(i + 1) == '.') {
                    // a deep scan finds a field at any level
                    return null;
                }
                int end = nameEnd(text, i + 1);
                if (end == i + 1 || end < text.length() && text.charAt(end) == '(') {
                    // a function, such as length()
                    return null;
                }
                steps.add(nameStep(text.substring(i + 1, end)));
                i = end;
            } else if (c == '[') {
                int close = text.indexOf(']', i);
                if (close < 0) {
                    return null;
                }
                String inside = text.substring(i + 1, close).strip();
                Step step = bracket(inside, '\'');
                if (step == null) {
                    step = bracket(inside, '"');
                }
                if (step == null && "*".equals(inside)) {
                    step = Step.ALL;
                }
                if (step == null) {
                    // a filter, a slice or a union
                    return null;
                }
                steps.add(step);
                i = close + 1;
            } else {
                return null;
            }
        }
        return steps;
    }

    private static int nameEnd(String text, int from) {
        int i = from;
        while (i < text.length() && ".[( ".indexOf(text.charAt(i)) < 0) {
            i++;
        }
        return i;
    }

    private static Step nameStep(String name) {
        return "*".equals(name) ? Step.ALL : Step.field(name);
    }

    /** A step of a jsonpath in brackets: a quoted name or an index, else null. */
    private static Step bracket(String inside, char quote) {
        if (inside.length() >= 2 && inside.charAt(0) == quote && inside.charAt(inside.length() - 1) == quote) {
            String name = inside.substring(1, inside.length() - 1);
            return name.indexOf(quote) < 0 ? Step.field(name) : null;
        }
        if (quote == '\'' && inside.matches("-?\\d{1,9}")) {
            return Step.index(Integer.parseInt(inside));
        }
        return null;
    }

    /** The steps of a jq path ({@code .a.b[0][]."c d"}), else null. */
    private static List<Step> jqPath(String text) {
        if (!text.startsWith(".")) {
            return null;
        }
        List<Step> steps = new ArrayList<>();
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '?') {
                i++;
                continue;
            }
            if (c == '.') {
                i++;
                if (i >= text.length()) {
                    // the identity: the whole document
                    return steps;
                }
                c = text.charAt(i);
                if (c == '"') {
                    int close = text.indexOf('"', i + 1);
                    if (close < 0) {
                        return null;
                    }
                    steps.add(Step.field(text.substring(i + 1, close)));
                    i = close + 1;
                    continue;
                }
                if (c == '[') {
                    continue;
                }
                int end = i;
                while (end < text.length() && (Character.isLetterOrDigit(text.charAt(end)) || text.charAt(end) == '_')) {
                    end++;
                }
                if (end == i) {
                    return null;
                }
                steps.add(Step.field(text.substring(i, end)));
                i = end;
            } else if (c == '[') {
                int close = text.indexOf(']', i);
                if (close < 0) {
                    return null;
                }
                String inside = text.substring(i + 1, close).strip();
                if (inside.isEmpty()) {
                    steps.add(Step.ALL);
                } else if (inside.matches("-?\\d{1,9}")) {
                    steps.add(Step.index(Integer.parseInt(inside)));
                } else if (inside.length() >= 2 && inside.startsWith("\"") && inside.endsWith("\"")
                        && inside.indexOf('"', 1) == inside.length() - 1) {
                    steps.add(Step.field(inside.substring(1, inside.length() - 1)));
                } else {
                    // a slice, or an expression in brackets
                    return null;
                }
                i = close + 1;
            } else {
                // a pipe, a function, an operator
                return null;
            }
        }
        return steps;
    }

    /** The document, and how its language writes a path. */
    private record Walk(Syntax syntax, Object document) {
    }

    /**
     * Follows the steps from a value of the document, and answers what is missing where they find nothing, or null when
     * they find something.
     */
    private static String walk(Walk w, Object value, List<Step> at, List<Step> steps) {
        if (steps.isEmpty()) {
            return null;
        }
        Step step = steps.get(0);
        List<Step> rest = steps.subList(1, steps.size());
        switch (step.kind()) {
            case FIELD -> {
                if (value instanceof Map<?, ?> map) {
                    if (map.containsKey(step.name())) {
                        return walk(w, map.get(step.name()), with(at, step), rest);
                    }
                    return noField(w, map, at, step.name());
                }
                if (value instanceof List<?> list) {
                    List<Step> each = with(at, Step.ALL);
                    String inner = walk(w, list, at, concat(List.of(Step.ALL), steps));
                    if (inner != null) {
                        return inner;
                    }
                    return w.syntax().render(at) + " is " + arrayOf(list) + ", not an object, so it has no field "
                           + step.name() + "; " + w.syntax().render(concat(each, steps)) + " reads it of each element"
                           + (list.isEmpty()
                                   ? "" : ", " + w.syntax().render(concat(with(at, Step.index(0)), steps))
                                          + " of the first");
                }
                return notA(w, value, at, "an object, so it has no field " + step.name());
            }
            case INDEX -> {
                if (value instanceof List<?> list) {
                    int i = step.index() < 0 ? list.size() + step.index() : step.index();
                    if (i < 0 || i >= list.size()) {
                        return w.syntax().render(at) + " is " + arrayOf(list) + ", so it has no element ["
                               + step.index() + "]";
                    }
                    return walk(w, list.get(i), with(at, step), rest);
                }
                if (value instanceof Map<?, ?> map) {
                    return w.syntax().render(at) + " is an object, not an array, so it has no element [" + step.index()
                           + "]; it has " + keys(map);
                }
                return notA(w, value, at, "an array, so it has no element [" + step.index() + "]");
            }
            default -> {
                List<?> values = value instanceof Map<?, ?> map
                        ? new ArrayList<>(map.values()) : value instanceof List<?> list ? list : null;
                if (values == null) {
                    return notA(w, value, at, "an array or an object");
                }
                if (values.isEmpty()) {
                    // nothing to read a field of: an empty result is the answer of the document
                    return rest.isEmpty() ? null : w.syntax().render(at) + " is empty";
                }
                String first = null;
                for (Object element : values) {
                    String inner = walk(w, element, with(at, step), rest);
                    if (inner == null) {
                        // found in one element at least: the path gives something
                        return null;
                    }
                    if (first == null) {
                        first = inner;
                    }
                }
                return first;
            }
        }
    }

    /** What to say when an object has no field of the name. */
    private static String noField(Walk w, Map<?, ?> map, List<Step> at, String name) {
        StringBuilder sb = new StringBuilder("the document has no field ").append(name)
                .append(at.isEmpty() ? " at the top level" : " in " + w.syntax().render(at))
                .append("; ").append(map.isEmpty() ? "it is an empty object" : "it has " + keys(map));
        Set<String> places = new LinkedHashSet<>();
        search(w, w.document(), new ArrayList<>(), name, places, new int[] { 0 });
        if (!places.isEmpty()) {
            sb.append("; a field ").append(name).append(places.size() == 1 ? " is at " : " is at each of ")
                    .append(String.join(", ", places));
            return sb.toString();
        }
        // only when the name is nowhere: customer is not customerId when the document has a customer elsewhere
        String close = closeName(map, name);
        if (close != null) {
            sb.append("; did you mean ").append(w.syntax().render(with(at, Step.field(close)))).append('?');
        }
        sb.append("; no field ").append(name).append(" is anywhere in the document");
        return sb.toString();
    }

    /** Collects where the document has a field of the name, as paths of its language. */
    private static void search(Walk w, Object value, List<Step> at, String name, Set<String> places, int[] visits) {
        if (places.size() >= MAX_PLACES || ++visits[0] > MAX_VISITS) {
            return;
        }
        if (value instanceof Map<?, ?> map) {
            if (map.containsKey(name)) {
                places.add(w.syntax().render(with(at, Step.field(name))));
            }
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (e.getValue() instanceof Map || e.getValue() instanceof List) {
                    search(w, e.getValue(), with(at, Step.field(String.valueOf(e.getKey()))), name, places, visits);
                }
            }
        } else if (value instanceof List<?> list) {
            for (Object element : list) {
                search(w, element, with(at, Step.ALL), name, places, visits);
            }
        }
    }

    /** A key of the object that is the name written another way (case, _ or -, a typo of a letter or two), or null. */
    private static String closeName(Map<?, ?> map, String name) {
        String plain = plain(name);
        String best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (Object k : map.keySet()) {
            String key = String.valueOf(k);
            int d = plain.equals(plain(key)) ? 0 : distance(name.toLowerCase(Locale.ROOT), key.toLowerCase(Locale.ROOT));
            int allowed = Math.min(name.length(), key.length()) <= 4 ? 1 : 2;
            if (d <= allowed && d < bestDistance) {
                best = key;
                bestDistance = d;
            }
        }
        return best;
    }

    private static String plain(String name) {
        return name.replace("_", "").replace("-", "").toLowerCase(Locale.ROOT);
    }

    /** The Levenshtein distance of two words. */
    private static int distance(String a, String b) {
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
            int[] swap = prev;
            prev = cur;
            cur = swap;
        }
        return prev[b.length()];
    }

    /** What to say when a step needs an object or an array and the document has another value there. */
    private static String notA(Walk w, Object value, List<Step> at, String needed) {
        String what;
        if (value == null) {
            what = "null";
        } else if (value instanceof String s) {
            what = "text (\"" + (s.length() > 40 ? s.substring(0, 40) + "..." : s) + "\")";
        } else if (value instanceof Boolean) {
            what = "a boolean (" + value + ")";
        } else if (value instanceof Number) {
            what = "a number (" + value + ")";
        } else {
            what = "a " + value.getClass().getSimpleName();
        }
        return w.syntax().render(at) + " is " + what + " in the document, not " + needed;
    }

    private static String arrayOf(List<?> list) {
        return list.isEmpty() ? "an empty array" : "an array of " + list.size() + (list.size() == 1 ? " element" : " elements");
    }

    private static String keys(Map<?, ?> map) {
        String keys = map.keySet().stream().limit(MAX_KEYS).map(String::valueOf).collect(Collectors.joining(", "));
        return map.size() > MAX_KEYS ? keys + " and " + (map.size() - MAX_KEYS) + " more" : keys;
    }

    private static List<Step> with(List<Step> at, Step step) {
        List<Step> answer = new ArrayList<>(at.size() + 1);
        answer.addAll(at);
        answer.add(step);
        return answer;
    }

    private static List<Step> concat(List<Step> a, List<Step> b) {
        List<Step> answer = new ArrayList<>(a);
        answer.addAll(b);
        return answer;
    }
}
