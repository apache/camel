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
import java.util.List;
import java.util.Locale;

import org.apache.camel.tooling.model.DocSectionParser.Section;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * The sections of a doc page as the component answer of camel_catalog_doc lists them (CAMEL-25714): each with the
 * section it is part of, its size, and for those that rank first what it holds, so that a model can tell which section
 * to ask for from more than a title such as Usage or Examples.
 */
final class DocSectionList {

    /**
     * How many sections the list gives with their parent, size and summary; the others go by title in moreSections. The
     * answer has room for the options too: kafka has 35 sections.
     */
    static final int MAX_DETAILED = 15;

    /**
     * How many characters of summaries the list has at most: 15 sections with a summary of 100 characters take 1500 of
     * the answer.
     */
    static final int SUMMARY_BUDGET = 1800;

    private DocSectionList() {
    }

    /**
     * Puts the sections in a component answer, those that match the filter first (best first: in the title, then in
     * what it holds, then in its text), else in the order of the page: the first {@link #MAX_DETAILED} in sections,
     * each with the section it is part of, its size, and its summary, or the first sentence of its text when it has
     * none, while {@link #SUMMARY_BUDGET} lasts; the others by title in moreSections.
     *
     * @param  filter the filter in lower case, its terms separated by commas, or null
     * @return        how many sections match the filter
     */
    static int put(JsonObject result, List<Section> sections, String filter) {
        List<Section> ranked = rank(sections, filter);
        JsonArray detailed = new JsonArray();
        JsonArray more = new JsonArray();
        int budget = SUMMARY_BUDGET;
        for (Section s : ranked) {
            if (detailed.size() >= MAX_DETAILED) {
                more.add(s.title());
                continue;
            }
            JsonObject entry = new JsonObject();
            entry.put("title", s.title());
            if (s.parent() != null) {
                entry.put("parent", s.parent());
            }
            entry.put("size", s.size());
            String summary = s.summaryOrFirstSentence();
            if (summary != null && summary.length() <= budget) {
                entry.put("summary", summary);
                budget -= summary.length();
            }
            detailed.add(entry);
        }
        result.put("sections", detailed);
        if (!more.isEmpty()) {
            result.put("moreSections", more);
        }
        return matching(sections, filter);
    }

    /**
     * Shrinks the sections of an answer over its size until the excess characters are freed: first the summaries, from
     * the last, then the sections in full, from the last, which go by title to moreSections. The options of an answer
     * go before what the sections hold.
     */
    static void shrink(JsonObject answer, int excess) {
        if (excess <= 0 || !(answer.get("sections") instanceof JsonArray sections)) {
            return;
        }
        // measured, not estimated: a few characters too many would cut an option
        int target = answer.toJson().length() - excess;
        for (int i = sections.size() - 1; i >= 0 && answer.toJson().length() > target; i--) {
            if (sections.get(i) instanceof JsonObject entry && entry.remove("summary") != null
                    && answer.get("sectionsHint") instanceof String hint && !hint.endsWith(SUMMARIES_LEFT_OUT)) {
                answer.put("sectionsHint", hint + SUMMARIES_LEFT_OUT);
            }
        }
        // then the sections go by title alone, from the last: they cost no more than the list of titles before
        // CAMEL-25714, and the options keep their room
        JsonArray more = answer.get("moreSections") instanceof JsonArray m ? m : new JsonArray();
        while (answer.toJson().length() > target && sections.size() > 1) {
            JsonObject entry = (JsonObject) sections.remove(sections.size() - 1);
            more.add(0, entry.getString("title"));
            answer.put("moreSections", more);
        }
    }

    /** What the hint says when the summaries of some sections did not fit next to the options. */
    static final String SUMMARIES_LEFT_OUT
            = "; summaries cut to fit the options (includeOptions=false has them)";

    /** How many sections match the filter, in their title, summary or text; 0 without a filter. */
    static int matching(List<Section> sections, String filter) {
        return filter == null ? 0 : (int) sections.stream().filter(s -> score(s, filter) > 0).count();
    }

    /** The sections best match first, by {@link #score(Section, String)}; in the order of the page without a filter. */
    static List<Section> rank(List<Section> sections, String filter) {
        List<Section> answer = new ArrayList<>(sections);
        if (filter != null && !filter.isEmpty()) {
            // a stable sort: sections that match as well keep the order of the page
            answer.sort(Comparator.comparingInt((Section s) -> score(s, filter)).reversed());
        }
        return answer;
    }

    /**
     * How well a section matches the filter, for each of its terms: 4 when the title has it, 2 when the summary (or
     * else the first sentence) has it, 1 when its own text has it.
     */
    static int score(Section s, String filter) {
        String title = s.title().toLowerCase(Locale.ROOT);
        String summary = s.summaryOrFirstSentence();
        summary = summary != null ? summary.toLowerCase(Locale.ROOT) : "";
        String own = s.own().toLowerCase(Locale.ROOT);
        int score = 0;
        for (String term : filter.split(",")) {
            String t = term.strip();
            if (t.isEmpty()) {
                continue;
            }
            score += (title.contains(t) ? 4 : 0) + (summary.contains(t) ? 2 : 0) + (own.contains(t) ? 1 : 0);
        }
        return score;
    }
}
