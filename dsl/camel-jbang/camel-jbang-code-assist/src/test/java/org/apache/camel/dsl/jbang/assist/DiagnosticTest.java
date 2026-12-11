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

import java.util.List;

import org.apache.camel.dsl.jbang.assist.Diagnostic.Severity;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DiagnosticTest {

    private static final String SOURCE = """
            - route:
                from:
                  uri: "kafka:orders?brokerz=localhost:9092"
                  steps:
                    - log: "${body}"
            """;

    @Test
    void aMessageOfTheChecksAndBack() {
        Diagnostic d = Diagnostic.parse("Line 3: kafka: Unknown option 'brokerz'", Severity.ERROR, "source");
        assertThat(d.line()).isEqualTo(3);
        assertThat(d.message()).isEqualTo("kafka: Unknown option 'brokerz'");
        assertThat(d.hasColumns()).isFalse();
        assertThat(d.format()).isEqualTo("Line 3: kafka: Unknown option 'brokerz'");

        Diagnostic whole = Diagnostic.parse("The file is empty", Severity.ERROR, null);
        assertThat(whole.line()).isZero();
        assertThat(whole.format()).isEqualTo("The file is empty");

        // a message over several lines, and none at all
        assertThat(Diagnostic.parse("Line 2: first\nsecond", Severity.ERROR, null).message()).isEqualTo("first\nsecond");
        assertThat(Diagnostic.parse(null, Severity.ERROR, null).format()).isEmpty();
    }

    @Test
    void theRangeIsTheLongestWordOfTheMessageInTheLine() {
        List<Diagnostic> located = Diagnostic.locate(List.of(
                Diagnostic.parse("Line 3: kafka: Unknown option 'brokerz'. Did you mean brokers?", Severity.ERROR, null),
                Diagnostic.parse("Line 5: something is wrong here", Severity.WARNING, null),
                Diagnostic.parse("Line 9: past the end", Severity.ERROR, null),
                Diagnostic.parse("about the whole source", Severity.ERROR, null)), SOURCE);
        String[] lines = SOURCE.split("\n");

        Diagnostic option = located.get(0);
        assertThat(lines[2].substring(option.column() - 1, option.endColumn() - 1)).isEqualTo("brokerz");
        // no word of the message is in the line: the line without its indentation
        Diagnostic line = located.get(1);
        assertThat(lines[4].substring(line.column() - 1, line.endColumn() - 1)).isEqualTo("- log: \"${body}\"");
        assertThat(located.get(2).hasColumns()).isFalse();
        assertThat(located.get(3).hasColumns()).isFalse();
    }

    @Test
    void aDiagnosticAboutAGivenText() {
        Diagnostic d = new Diagnostic(3, Severity.INFO, "deprecated", "the option brokerz is deprecated")
                .at("      uri: \"kafka:orders?brokerz=x\"", "brokerz");
        assertThat(d.column()).isEqualTo(26);
        assertThat(d.endColumn()).isEqualTo(33);
        assertThat(d.hasColumns()).isTrue();
    }
}
