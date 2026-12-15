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
import java.util.List;

import org.apache.camel.tooling.model.BaseOptionModel;

/**
 * The short doc of an option: the first sentence of its description, with its type, whether it is required, and its
 * default value.
 */
public final class OptionDocs {

    private OptionDocs() {
    }

    /**
     * The short doc of an option.
     *
     * @param  doc the option, with its description, type, whether it is required and its default value
     * @return     the first sentence of the description (at most 80 characters), then the type, required and the
     *             default value in parentheses; null when the option has none of them
     */
    public static String formatOptionDoc(BaseOptionModel doc) {
        StringBuilder sb = new StringBuilder();
        if (doc.getDescription() != null && !doc.getDescription().isEmpty()) {
            sb.append(truncateText(doc.getDescription(), 80));
        }
        List<String> meta = new ArrayList<>();
        if (doc.getType() != null) {
            meta.add(doc.getType());
        }
        if (doc.isRequired()) {
            meta.add("required");
        }
        if (doc.getDefaultValue() != null) {
            meta.add("default: " + doc.getDefaultValue());
        }
        if (!meta.isEmpty()) {
            if (!sb.isEmpty()) {
                sb.append(" ");
            }
            sb.append("(").append(String.join(", ", meta)).append(")");
        }
        return !sb.isEmpty() ? sb.toString() : null;
    }

    /**
     * The period that ends the first sentence: one followed by a space or the end of the text, and not the period of an
     * abbreviation (e.g., i.e.) - not the dot of (i.e., a number such as 0.5, or a name such as file.txt.
     */
    public static int sentenceEnd(String text) {
        for (int i = text.indexOf('.'); i >= 0; i = text.indexOf('.', i + 1)) {
            boolean end = i + 1 == text.length() || Character.isWhitespace(text.charAt(i + 1));
            if (end && !text.regionMatches(true, Math.max(0, i - 3), "e.g", 0, 3)
                    && !text.regionMatches(true, Math.max(0, i - 3), "i.e", 0, 3)) {
                return i;
            }
        }
        return -1;
    }

    public static String truncateText(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        int dot = sentenceEnd(text);
        if (dot > 0 && dot < maxLen) {
            return text.substring(0, dot + 1);
        }
        if (text.length() <= maxLen) {
            return text;
        }
        return text.substring(0, maxLen - 3) + "...";
    }
}
