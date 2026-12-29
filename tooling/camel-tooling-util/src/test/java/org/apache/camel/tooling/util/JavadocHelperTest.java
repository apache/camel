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
package org.apache.camel.tooling.util;

import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

public class JavadocHelperTest {

    private static final String JAVADOC = ""
                                          + "     * When in streaming mode, then the splitter splits the original message on-demand, and each splitted\n"
                                          + "     * message is processed one by one. This reduces memory usage as the splitter do not split all the messages first,\n"
                                          + "     * but then we do not know the total size, and therefore the {@link org.apache.camel.Exchange#SPLIT_SIZE} is empty.\n"
                                          + "     * <p/>\n"
                                          + "     * In non-streaming mode (default) the splitter will split each message first, to know the total size, and then\n"
                                          + "     * process each message one by one. This requires to keep all the splitted messages in memory and therefore requires\n"
                                          + "     * more memory. The total size is provided in the {@link org.apache.camel.Exchange#SPLIT_SIZE} header.\n"
                                          + "     * <p/>\n"
                                          + "     * The streaming mode also affects the aggregation behavior.\n"
                                          + "     * If enabled then Camel will process replies out-of-order, eg in the order they come back.\n"
                                          + "     * If disabled, Camel will process replies in the same order as the messages was splitted.\n"
                                          + "     *\n"
                                          + "     * @return the builder\n"
                                          + "     */\n";

    private static final String EXPECTED_OUT
            = "When in streaming mode, then the splitter splits the original message on-demand, and each splitted message is processed one by one."
              + " This reduces memory usage as the splitter do not split all the messages first, but then we do not know the total size, and therefore"
              + " the org.apache.camel.Exchange#SPLIT_SIZE is empty. In non-streaming mode (default) the splitter will split each message first, to know"
              + " the total size, and then process each message one by one. This requires to keep all the splitted messages in memory and therefore requires"
              + " more memory. The total size is provided in the org.apache.camel.Exchange#SPLIT_SIZE header. The streaming mode also affects the aggregation"
              + " behavior. If enabled then Camel will process replies out-of-order, eg in the order they come back. If disabled, Camel will process replies"
              + " in the same order as the messages was splitted.";

    private static final String JAVADOC2 = ""
                                           + "     **\n"
                                           + "     * Sets a grace period after which the mock endpoint will re-assert\n"
                                           + "     * to ensure the preliminary assertion is still valid.\n"
                                           + "     * <p/>\n"
                                           + "     * This is used for example to assert that <b>exactly</b> a number of messages \n"
                                           + "     * arrives. For example if {@link #expectedMessageCount(int)} was set to 5, then\n"
                                           + "     * the assertion is satisfied when 5 or more message arrives. To ensure that\n"
                                           + "     * exactly 5 messages arrives, then you would need to wait a little period\n"
                                           + "     * to ensure no further message arrives. This is what you can use this\n"
                                           + "     * {@link #setAssertPeriod(long)} method for.\n"
                                           + "     * <p/>\n"
                                           + "     * By default this period is disabled.\n"
                                           + "     *\n"
                                           + "     * @param period grace period in millis\n"
                                           + "     *\n";

    private static final String EXPECTED_OUT2
            = "Sets a grace period after which the mock endpoint will re-assert to ensure the preliminary assertion "
              + "is still valid. This is used for example to assert that exactly a number of messages arrives. For example if expectedMessageCount(int)"
              + " was set to 5, then the assertion is satisfied when 5 or more message arrives. To ensure that exactly 5 messages arrives, then you would need"
              + " to wait a little period to ensure no further message arrives. This is what you can use this setAssertPeriod(long) method for. By default"
              + " this period is disabled.";

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Use {@code allowManualCommit=true}.|Use allowManualCommit=true.",
            "Use {@literal transacted=true}.|Use transacted=true.",
            "Matches ({@code foo*}), and {@code *} to match all tags.|Matches (foo*), and * to match all tags.",
            "Use {@literal foo bar} or {@code foo bar}.|Use foo bar or foo bar.",
            "Use {@code #name} and {@literal #name}.|Use #name and #name.",
            "Use {@code $1} and {@literal $2}.|Use $1 and $2.",
            "Use {@code } then {@literal }.|Use then ."
    })
    void testSanitizeInlineCodeAndLiteral(String javadoc, String expected) {
        Assertions.assertEquals(expected, JavadocHelper.sanitizeDescription(javadoc, false));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void testPreserveOptionSyntax(boolean summary) {
        String javadoc = "Use :?name, foo*, [a-z]+ and foo|bar.";
        Assertions.assertEquals(javadoc, JavadocHelper.sanitizeDescription(javadoc, summary));
        Assertions.assertEquals(javadoc, JavadocHelper.sanitizeDescription(
                "Use {@literal :?name}, {@literal foo*}, {@code [a-z]+} and {@code foo|bar}.", summary));
    }

    @Test
    void testPreserveDoubleQuoteAndAtSign() {
        Assertions.assertEquals("Use \"*\" to match all, and user@host as address.",
                JavadocHelper.sanitizeDescription("Use \"*\" to match all, and user@host as address.", false));
        // the inline tags are still removed
        Assertions.assertEquals("Use Foo and bar.",
                JavadocHelper.sanitizeDescription("Use {@link Foo} and {@code bar}.", false));
    }

    @Test
    void testXmlEncode() {
        Assertions.assertEquals("a &lt; b &amp;&amp; c &gt; &quot;d&quot; &#64;Consume user&#64;host",
                JavadocHelper.xmlEncode("a < b && c > \"d\" @Consume user@host"));
    }

    @Test
    void testSanitizeMultilineCode() {
        String javadoc = " * Use {@code foo\n * bar*} and {@literal :?name}.\n * More details.";
        Assertions.assertEquals("Use foo bar* and :?name. More details.",
                JavadocHelper.sanitizeDescription(javadoc, false));
        Assertions.assertEquals("Use foo bar* and :?name.", JavadocHelper.sanitizeDescription(javadoc, true));
    }

    @Test
    void testFindRemovedAngleBracketText() {
        Assertions.assertEquals(List.of("<name>", "<value>"),
                JavadocHelper.findRemovedAngleBracketText("Use mcpServer.<name>.url=<value>.", false));
        Assertions.assertEquals(List.of("<String>"),
                JavadocHelper.findRemovedAngleBracketText("A <code>List<String></code> of names.", false));
        Assertions.assertEquals(List.of("< >", "<=>"),
                JavadocHelper.findRemovedAngleBracketText("The operator: ==, < >, <=> or !=.", false));
        // the sanitizer removes from the first opening to the first closing angle bracket
        Assertions.assertEquals(List.of("< 5 and <b>"),
                JavadocHelper.findRemovedAngleBracketText("When x < 5 and <b>y</b> is set.", false));
        Assertions.assertEquals(List.of("<, >", "<=, >"),
                JavadocHelper.findRemovedAngleBracketText("==, <, >, <=, >= or !=.", false));
        // what a summary does not use is not removed
        Assertions.assertEquals(List.of(),
                JavadocHelper.findRemovedAngleBracketText("The summary.\nUse <name> here.", true));
        Assertions.assertEquals(List.of("<name>"),
                JavadocHelper.findRemovedAngleBracketText("The summary.\nUse <name> here.", false));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "0 = disabled, > 0 = num of retries.|0 = disabled, > 0 = num of retries.",
            "Use x >= 10 or x <= 5.|Use x >= 10 or x <= 5.",
            "Use a -> b.|Use a -> b.",
            "Use <b>x</b> > 0.|Use x > 0." })
    void testSanitizeKeepsALoneAngleBracket(String javadoc, String expected) {
        Assertions.assertEquals(expected, JavadocHelper.sanitizeDescription(javadoc, false));
        Assertions.assertEquals(List.of(), JavadocHelper.findRemovedAngleBracketText(javadoc, false));
    }

    @Test
    void testSanitizeRemovesTheTextBetweenAngleBrackets() {
        Assertions.assertEquals("Use mcpServer...", JavadocHelper.sanitizeDescription("Use mcpServer.<name>.<value>.", false));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Plain text without tags.", "The <b>query</b> to run.<p/> See <a href=\"https://example.com\">the docs</a>.",
            "<ul><li>one</li><LI>two</LI></ul><br /><!-- comment --><pre>code</pre><tt>tt</tt>",
            "<table><tr><th>a</th></tr><tr><td>b</td></tr></table>", "Use {@code a=b} and {@link Map}." })
    void testFindRemovedAngleBracketTextAcceptsHtml(String javadoc) {
        Assertions.assertEquals(List.of(), JavadocHelper.findRemovedAngleBracketText(javadoc, false));
    }

    @Test
    void testSanitizePreservesTilde() {
        // Tilde is a valid character in descriptions (Azure runtime versions use ~4, ~3, etc.)
        String javadoc = "The runtime version, such as '~4' or '~3'. Defaults to '~4'.";
        Assertions.assertEquals(javadoc, JavadocHelper.sanitizeDescription(javadoc, false));
    }

    @Test
    public void testSanitizeJavaDoc() {
        String s = "* more memory. The total size is provided in the {@link org.apache.camel.Exchange#SPLIT_SIZE} header.";
        String s2 = JavadocHelper.sanitizeDescription(s, false);
        Assertions.assertEquals("more memory. The total size is provided in the org.apache.camel.Exchange#SPLIT_SIZE header.",
                s2);

        String out = JavadocHelper.sanitizeDescription(JAVADOC, false);
        Assertions.assertEquals(EXPECTED_OUT, out);

        String out2 = JavadocHelper.sanitizeDescription(JAVADOC2, false);
        Assertions.assertEquals(EXPECTED_OUT2, out2);
    }

    @Test
    public void testSanitizeJavaDocLink() {
        String s = " * Provides methods to create, delete, find, and update {@link Customer}\n"
                   + " * objects. This class does not need to be instantiated directly. Instead, use";
        String s2 = JavadocHelper.sanitizeDescription(s, false);
        Assertions.assertEquals(
                "Provides methods to create, delete, find, and update Customer objects. This class does not need to be instantiated directly. Instead, use",
                s2);

        s = " * Provides methods to interact with {@link Transaction Transactions}.\n"
            + " * E.g. sales, credits, refunds, searches, etc.\n";
        String s3 = JavadocHelper.sanitizeDescription(s, false);
        Assertions.assertEquals("Provides methods to interact with Transactions. E.g. sales, credits, refunds, searches, etc.",
                s3);
    }

    @Test
    void preservesSpecialCharactersAndWrappedPunctuation() {
        Assertions.assertEquals("Use `~/files/*`, email \"user@host\".",
                JavadocHelper.sanitizeDescription("Use {@code `~/files/*`}\n * , email \"user@host\".", false));
        Assertions.assertEquals("Files such as .xml or :name.",
                JavadocHelper.sanitizeDescription("Files such as\n * .xml or\n * :name\n * .", false));
        // an operator is no punctuation of the previous line
        Assertions.assertEquals("A pattern that starts with ! excludes the file",
                JavadocHelper.sanitizeDescription("A pattern that starts with\n * ! excludes the file", false));
        Assertions.assertEquals("Match files*", JavadocHelper.sanitizeDescription("Match files*", false));
    }
}
