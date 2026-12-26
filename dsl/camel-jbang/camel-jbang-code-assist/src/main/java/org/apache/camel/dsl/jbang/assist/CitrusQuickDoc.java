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
package org.apache.camel.dsl.jbang.assist;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The quick doc of a Citrus test (CAMEL-28887): of the key of a line (an action, a key of an action, an endpoint type),
 * and of the function or validation matcher at the cursor, from a {@link CitrusAssist}.
 */
public final class CitrusQuickDoc {

    private CitrusQuickDoc() {
    }

    /** The doc of the key of a line, by the keys it is nested under; empty when there is none. */
    public static List<DocEntry> forLine(CitrusAssist citrus, List<String> lines, int row) {
        if (citrus == null || lines == null || row < 0 || row >= lines.size()) {
            return List.of();
        }
        String line = lines.get(row);
        String trimmed = line.trim();
        String content = trimmed.startsWith("- ") ? trimmed.substring(2).stripLeading() : trimmed;
        int sep = CitrusYamlContext.keySeparator(content);
        if (sep <= 0) {
            return List.of();
        }
        // the position of the key: the cursor at its start
        int col = line.indexOf(content);
        CitrusYamlContext.Position p = CitrusYamlContext.at(lines, row, col);
        if (p == null) {
            return List.of();
        }
        List<DocEntry> doc = citrus.keyDoc(p.pathText(), content.substring(0, sep).trim());
        return doc != null ? doc : List.of();
    }

    /**
     * The doc of the function or validation matcher at the cursor; of each one of the line for a column of -1 (a view
     * with no cursor). Empty when there is none.
     */
    public static List<DocEntry> at(CitrusAssist citrus, List<String> lines, int row, int col) {
        if (citrus == null || lines == null || row < 0 || row >= lines.size()) {
            return List.of();
        }
        List<DocEntry> answer = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (CitrusYamlContext.Token token : CitrusYamlContext.tokens(lines.get(row), col)) {
            if (seen.add(token.kind() + ":" + token.name())) {
                List<DocEntry> doc = token.kind() == CitrusYamlContext.TokenKind.FUNCTION
                        ? citrus.functionDoc(token.name()) : citrus.matcherDoc(token.name());
                if (doc != null) {
                    answer.addAll(doc);
                }
            }
        }
        return answer;
    }
}
