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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A header read after a split, multicast or recipientList whose aggregationStrategy is
 * GroupedExchangeAggregationStrategy. That strategy puts the grouped exchanges into a new exchange, and its message
 * replaces the message of the route after the EIP: the headers of before (CamelFileName and the others) are gone, so
 * ${file:name} or ${header.x} is empty there, with no error. The variables of the exchange are kept. In the local-model
 * benchmark (qwen4, Dec 2026) 3 failed runs of route-batch-file step 3 counted the lines of a file this way and logged
 * "Settlement done: 5000 lines", without the file name. The other grouped strategies (GroupedBody, GroupedMessage) keep
 * the message of the first part, so they are left alone.
 */
public final class GroupedExchangeChecks {

    private static final String STRATEGY = "GroupedExchangeAggregationStrategy";

    /** An EIP that aggregates the results of its parts, as a block: "- split:". */
    private static final Pattern AGGREGATING_EIP = Pattern.compile("^(\\s*)(-\\s+)?(split|multicast|recipientList):\\s*$");

    private static final Pattern STRATEGY_OPTION
            = Pattern.compile("^\\s*aggregationStrategy:\\s*[\"']?(?:#bean:|#class:|#type:)?([\\w.$-]+)[\"']?\\s*$");

    private static final Pattern BEAN_TYPE = Pattern.compile(
            "^\\s*(?:-\\s+)?type:\\s*[\"']?(?:#class:|#type:)?[\\w.$]*" + STRATEGY + "[\"']?\\s*$");

    private static final Pattern BEAN_NAME = Pattern.compile("^\\s*(?:-\\s+)?name:\\s*[\"']?([\\w.$-]+)[\"']?\\s*$");

    /** A function that reads a header of the message: ${file:name} (CamelFileName), ${header.x}, ${headers[x]}. */
    private static final Pattern READS_HEADER
            = Pattern.compile("\\$\\{\\s*(?:file:[\\w.-]+|(?:in\\.)?headers?(?:[.:\\[]|As\\()[^}]*)}");

    private GroupedExchangeChecks() {
    }

    /** The problems found in a YAML route source, each "Line N: message"; one for each such EIP at most. */
    public static List<String> validateYaml(String content) {
        List<String> errors = new ArrayList<>();
        if (content == null || !content.contains(STRATEGY.substring(0, 15))) {
            return errors;
        }
        String[] lines = content.split("\n", -1);
        Set<String> grouped = groupedBeans(lines);
        for (int i = 0; i < lines.length; i++) {
            Matcher eip = AGGREGATING_EIP.matcher(lines[i]);
            if (!eip.matches() || eip.group(2) == null) {
                continue;
            }
            int dash = eip.group(1).length();
            int key = dash + eip.group(2).length();
            int end = blockEnd(lines, i, key);
            if (!hasGroupedStrategy(lines, i + 1, end, grouped)) {
                continue;
            }
            // the steps after the EIP in the same list: the items at the indent of its dash, and what they hold
            for (int j = end; j < lines.length; j++) {
                String line = lines[j];
                if (line.isBlank()) {
                    continue;
                }
                int indent = indent(line);
                if (indent < dash || indent == dash && line.charAt(indent) != '-') {
                    break;
                }
                Matcher read = READS_HEADER.matcher(line);
                if (read.find()) {
                    errors.add("Line " + (j + 1) + ": " + message(read.group(), eip.group(3), i + 1));
                    break;
                }
            }
        }
        return errors;
    }

    private static String message(String function, String eip, int eipLine) {
        boolean file = function.contains("file:");
        return "`" + function + "` is empty here: the " + eip + " at line " + eipLine + " aggregates with " + STRATEGY
               + ", which puts the exchanges into a new message (its body is the list of them) with no headers, and"
               + " that message goes on after the " + eip + ", so the headers of the message before it are gone"
               + (file ? " (" + function + " reads the CamelFileName header)" : "")
               + ". Save the value in a variable before the " + eip + " (setVariable, then ${variable.<name>}: the"
               + " variables are kept), or do this inside the " + eip
               + ("split".equals(eip) ? ", on its last part (when ${exchangeProperty.CamelSplitComplete} is true)" : "");
    }

    /** The names of the beans whose type is GroupedExchangeAggregationStrategy. */
    private static Set<String> groupedBeans(String[] lines) {
        Set<String> names = new HashSet<>();
        for (int i = 0; i < lines.length; i++) {
            if (!BEAN_TYPE.matcher(lines[i]).matches()) {
                continue;
            }
            int key = keyIndent(lines[i]);
            // the name of the same bean: a key at the same indent, before or after the type, in the same list item
            for (int j = i - 1; j >= 0; j--) {
                if (lines[j].isBlank()) {
                    continue;
                }
                if (keyIndent(lines[j]) != key) {
                    break;
                }
                if (addName(names, lines[j]) || lines[j].stripLeading().startsWith("-")) {
                    break;
                }
            }
            for (int j = i + 1; j < lines.length; j++) {
                if (lines[j].isBlank()) {
                    continue;
                }
                if (keyIndent(lines[j]) != key || lines[j].stripLeading().startsWith("-")) {
                    break;
                }
                if (addName(names, lines[j])) {
                    break;
                }
            }
        }
        return names;
    }

    private static boolean addName(Set<String> names, String line) {
        Matcher name = BEAN_NAME.matcher(line);
        return name.matches() && names.add(name.group(1));
    }

    /** Whether an option of the EIP, between its line and the end of its block, names the strategy or such a bean. */
    private static boolean hasGroupedStrategy(String[] lines, int from, int to, Set<String> grouped) {
        int options = -1;
        for (int j = from; j < to; j++) {
            if (lines[j].isBlank()) {
                continue;
            }
            int key = keyIndent(lines[j]);
            if (options < 0) {
                options = key;
            }
            Matcher m = key == options ? STRATEGY_OPTION.matcher(lines[j]) : null;
            if (m != null && m.matches()) {
                return m.group(1).endsWith(STRATEGY) || grouped.contains(m.group(1));
            }
        }
        return false;
    }

    /** The first line after the block of the key at the given indent: a line indented as far as the key or less. */
    private static int blockEnd(String[] lines, int line, int key) {
        for (int j = line + 1; j < lines.length; j++) {
            if (!lines[j].isBlank() && indent(lines[j]) <= key) {
                return j;
            }
        }
        return lines.length;
    }

    private static int indent(String line) {
        int i = 0;
        while (i < line.length() && line.charAt(i) == ' ') {
            i++;
        }
        return i;
    }

    /** The indent of the key of a line, after the dash of a list item: " - name: x" has its key at 4. */
    private static int keyIndent(String line) {
        int i = indent(line);
        if (i < line.length() && line.charAt(i) == '-') {
            i++;
            while (i < line.length() && line.charAt(i) == ' ') {
                i++;
            }
        }
        return i;
    }
}
