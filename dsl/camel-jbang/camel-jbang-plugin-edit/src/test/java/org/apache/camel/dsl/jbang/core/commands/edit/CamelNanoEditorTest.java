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
package org.apache.camel.dsl.jbang.core.commands.edit;

import java.util.List;

import org.apache.camel.dsl.jbang.assist.AssistProject;
import org.apache.camel.dsl.jbang.assist.Diagnostic;
import org.apache.camel.dsl.jbang.assist.Diagnostic.Severity;
import org.apache.camel.dsl.jbang.assist.SourceAssist;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * camel edit completes and checks with camel-jbang-code-assist: a completion changes only the text it replaces
 * (CAMEL-26933), and the diagnostics have the range of what they are about (CAMEL-28276).
 */
class CamelNanoEditorTest {

    private static final SourceAssist ASSIST = new SourceAssist(AssistProject.of(null));

    @Test
    void aCompletionReplacesItsRangeAndKeepsTheRestOfTheLine() {
        assertThat(CamelNanoEditor.replace("    uri: tim?period=1", 9, 12, "timer:")).isEqualTo("    uri: timer:?period=1");
        assertThat(CamelNanoEditor.replace("uri: \"timer:tick\"", 5, 5, "x")).isEqualTo("uri: x\"timer:tick\"");
        // a range past the end of the line is cut to it
        assertThat(CamelNanoEditor.replace("uri", 10, 12, "x")).isEqualTo("urix");
    }

    @Test
    void theProblemsAndDeprecatedPartsOfAYamlRoute() {
        String yaml = """
                - route:
                    from:
                      uri: "timer:tick?peroid=1000"
                      steps:
                        - to: paho:mytopic
                """;
        List<Diagnostic> diagnostics = CamelNanoEditor.diagnostics(ASSIST, null, "route.camel.yaml", yaml);
        assertThat(diagnostics).extracting(Diagnostic::line).containsExactly(3, 5);
        assertThat(diagnostics.get(0).severity()).isEqualTo(Severity.ERROR);
        assertThat(diagnostics.get(1).severity()).isEqualTo(Severity.INFO);

        List<String> lines = yaml.lines().toList();
        CamelNanoEditor.EditorDiagnostic error = new CamelNanoEditor.EditorDiagnostic(diagnostics.get(0), lines);
        assertThat(error.getStartLine()).isEqualTo(2);
        assertThat(lines.get(2).substring(error.getStartColumn(), error.getEndColumn())).isEqualTo("peroid");
        CamelNanoEditor.EditorDiagnostic note = new CamelNanoEditor.EditorDiagnostic(diagnostics.get(1), lines);
        assertThat(note.getMessage()).startsWith("Note: the paho component is deprecated");
        assertThat(lines.get(4).substring(note.getStartColumn(), note.getEndColumn())).isEqualTo("paho");
    }

    @Test
    void theProblemsOfAJavaRoute() {
        String java = """
                import org.apache.camel.builder.RouteBuilder;

                public class MyRoute extends RouteBuilder {
                    @Override
                    public void configure() throws Exception {
                        from("timer:tick?peroid=1000")
                            .to("log:out");
                    }
                }
                """;
        List<Diagnostic> diagnostics = CamelNanoEditor.diagnostics(ASSIST, null, "MyRoute.java", java);
        assertThat(diagnostics).hasSize(1);
        assertThat(diagnostics.get(0).line()).isEqualTo(6);
        assertThat(diagnostics.get(0).message()).contains("Unknown option 'peroid'");
    }

    @Test
    void aDiagnosticOfAWholeLineCoversItWithoutItsIndentation() {
        List<String> lines = List.of("- route:", "    from: x  ");
        CamelNanoEditor.EditorDiagnostic d
                = new CamelNanoEditor.EditorDiagnostic(new Diagnostic(2, Severity.ERROR, null, "bad"), lines);
        assertThat(d.getStartColumn()).isEqualTo(4);
        assertThat(d.getEndColumn()).isEqualTo(11);
        assertThat(d.getMessage()).isEqualTo("bad");
    }

    @Test
    void otherFilesHaveNoDiagnostics() {
        assertThat(CamelNanoEditor.diagnostics(ASSIST, null, "README.md", "# hello\n")).isEmpty();
        assertThat(CamelNanoEditor.diagnostics(ASSIST, null, null, "x")).isEmpty();
    }
}
