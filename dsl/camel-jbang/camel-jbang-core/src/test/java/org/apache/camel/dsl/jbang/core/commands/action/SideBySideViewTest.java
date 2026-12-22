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
package org.apache.camel.dsl.jbang.core.commands.action;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The input and the output of camel transform message next to each other (CAMEL-28599).
 */
class SideBySideViewTest {

    @Test
    void twoColumnsInAWideTerminal() {
        String view = SideBySideView.render("Input", "a,b\n1,2", "Output", "[[a, b], [1, 2]]", 100, false);

        List<String> lines = view.lines().toList();
        // the columns are (100 - 3) / 2 = 48 wide
        assertThat(lines.get(0)).isEqualTo("Input" + " ".repeat(43) + " │ Output");
        assertThat(lines.get(1)).isEqualTo("─────" + " ".repeat(43) + " │ ──────");
        assertThat(lines.get(2)).isEqualTo("a,b" + " ".repeat(45) + " │ [[a, b], [1, 2]]");
        assertThat(lines.get(3)).isEqualTo("1,2" + " ".repeat(45) + " │");
        assertThat(lines).hasSize(4);
    }

    @Test
    void oneUnderTheOtherInANarrowTerminal() {
        String view = SideBySideView.render("Input", "a,b", "Output", "[[a, b]]", 70, false);

        assertThat(view.lines().toList()).containsExactly("Input", "─────", "a,b", "", "Output", "──────", "[[a, b]]");
    }

    @Test
    void aLongLineWrapsWithinItsColumn() {
        String view = SideBySideView.render("In", "x".repeat(50), "Out", "y", 100, false);

        List<String> lines = view.lines().toList();
        assertThat(lines.get(2)).isEqualTo("x".repeat(48) + " │ y");
        assertThat(lines.get(3)).isEqualTo("xx" + " ".repeat(46) + " │");
    }

    @Test
    void theTitlesAreBoldWithColor() {
        String view = SideBySideView.render("In", "a", "Out", "b", 100, true);

        assertThat(view.lines().findFirst().orElseThrow()).contains("\u001B[1m").contains("Out");
        assertThat(view.replaceAll("\u001B\\[[;\\d]*m", "").lines().toList().get(2)).isEqualTo("a" + " ".repeat(47) + " │ b");
    }

    /** A title of two lines (the class, then the shape) is wrapped at a space, and the documents start together. */
    @Test
    void titlesOfTwoLinesKeepTheDocumentsInLine() {
        String view = SideBySideView.render("Input: java.lang.String", "a,b",
                "Output: java.util.ArrayList\na List of 1 element, a Map of 2 keys: alpha, beta, gamma", "[{}]", 100,
                false);

        List<String> lines = view.lines().toList();
        assertThat(lines.get(0)).endsWith(" │ Output: java.util.ArrayList");
        assertThat(lines.get(1)).isEqualTo(" ".repeat(48) + " │ a List of 1 element, a Map of 2 keys: alpha,");
        assertThat(lines.get(2)).isEqualTo(" ".repeat(48) + " │ beta, gamma");
        assertThat(lines.get(3)).startsWith("───────────────────────").endsWith(" │ " + "─".repeat(44));
        assertThat(lines.get(4)).isEqualTo("a,b" + " ".repeat(45) + " │ [{}]");
    }

    @Test
    void aNullDocumentIsShownAsNull() {
        String view = SideBySideView.render("In", null, "Out", "b", 100, false);

        assertThat(view.lines().toList().get(2)).startsWith("null ");
    }
}
