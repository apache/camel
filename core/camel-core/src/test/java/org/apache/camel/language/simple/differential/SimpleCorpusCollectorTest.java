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
package org.apache.camel.language.simple.differential;

import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SimpleCorpusCollectorTest {

    @Test
    void javaLiteralsAndTextBlocks() {
        String source = """
                // "${inComment}"
                /* "${inBlockComment}" */
                char quote = '"';
                String a = "say \\"${body}\\"\\n\\u0041";
                String b = "no function";
                String c = \"""
                        ${header.foo}
                          indented \\\\n
                        \""";
                String d = "$simple{body}" + "$init{ x";
                """;

        assertThat(SimpleCorpusCollector.extract("java", source)).containsExactly(
                "say \"${body}\"\nA",
                "${header.foo}\n  indented \\n\n",
                "$simple{body}",
                "$init{ x");
    }

    @Test
    void xmlElementsAndAttributes() {
        String source = """
                <routes>
                  <!-- <simple>${commented}</simple> -->
                  <simple resultType="x">${body} &gt; 1 &amp;&amp; true</simple>
                  <simple><![CDATA[${body} < 2 &amp;]]></simple>
                  <when simple="${header.a} == &quot;b&quot; > 0"/>
                  <simple/>
                </routes>
                """;

        assertThat(SimpleCorpusCollector.extract("xml", source)).containsExactly(
                "${body} > 1 && true",
                "${body} < 2 &amp;",
                "${header.a} == \"b\" > 0");
    }

    @Test
    void yamlScalars() {
        String source = """
                - filter:
                    simple: "${body} == \\"a\\""
                - setBody:
                    simple: 'it''s ${body}'
                - log:
                    simple: ${header.foo} # comment
                - when:
                    simple:
                      resultType: boolean
                      expression: |-
                        ${body}
                        != null
                - transform:
                    expression:
                      constant: x
                - setHeader:
                    simple: >
                      a ${body}
                      b
                - to: { simple: "${id}" }
                """;

        assertThat(SimpleCorpusCollector.extract("yaml", source)).containsExactly(
                "${body} == \"a\"",
                "it's ${body}",
                "${header.foo}",
                "${body}\n!= null",
                "a ${body} b\n",
                "${id}");
    }

    @Test
    void adocSpansAndSourceBlocks() {
        String source = """
                Use `$\\{body}` or `+${header.a}+`, not `plain`.

                [source,java]
                ----
                from("x")
                    .filter(simple("true"))
                    .log("$\\{body}");
                ----
                """;

        assertThat(SimpleCorpusCollector.extract("adoc", source)).containsExactly(
                "${body}",
                "${header.a}",
                ".log(\"${body}\");",
                "true");
    }

    @Test
    void jsonLinesReadBack() throws Exception {
        String text = "a\n\t\r\"\\ / ${body} \u00e6 \u2028 \u0001 \ud83d\udc2a";

        assertThat(Jsoner.deserialize(SimpleCorpusCollector.toJson(text))).isEqualTo(text);
    }
}
