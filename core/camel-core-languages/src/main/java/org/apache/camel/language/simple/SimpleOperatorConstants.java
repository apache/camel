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
package org.apache.camel.language.simple;

import org.apache.camel.spi.Metadata;

@Metadata(label = "operator")
public final class SimpleOperatorConstants {

    // --- Binary comparison operators (precedence 10) ---

    /**
     * Tests equality between left and right operand values. Camel will coerce the right operand type to match the left.
     */
    @Metadata(description = "Tests equality between left and right operand values. Camel will coerce the right operand type to match the left.",
              label = "binary",
              examples = { "${header.foo} == 'bar'", "${header.count} == 5" },
              annotations = { "kind=binary", "syntax=LHS == RHS", "precedence=10" })
    public static final String EQ = "==";

    /**
     * Tests equality between left and right operand values, ignoring case for string comparison.
     */
    @Metadata(description = "Tests equality between left and right operand values, ignoring case for string comparison.",
              label = "binary",
              examples = { "${header.foo} equalsIgnoreCase 'BAR'" },
              annotations = { "kind=binary", "syntax=LHS equalsIgnoreCase RHS", "precedence=10" })
    public static final String EQ_IGNORE = "equalsIgnoreCase";

    /**
     * Tests whether the right operand, a regular expression, matches a part of the left operand, as =~ does in Groovy,
     * Perl, Ruby and Bash.
     */
    @Metadata(description = "Tests whether the right operand, a regular expression, matches a part of the left operand,"
                            + " as =~ does in Groovy, Perl, Ruby and Bash.",
              label = "binary",
              examples = { "${header.country} =~ 'DK|SE'", "${body} =~ 'error \\d+'" },
              annotations = { "kind=binary", "syntax=LHS =~ 'pattern'", "precedence=10" })
    public static final String REGEX_FIND = "=~";

    /**
     * Tests whether the right operand, a regular expression, matches no part of the left operand. Also written as !~,
     * as in Perl and Ruby.
     */
    @Metadata(description = "Tests whether the right operand, a regular expression, matches no part of the left operand."
                            + " Also written as !~, as in Perl and Ruby.",
              label = "binary",
              examples = { "${header.country} !=~ 'DK|SE'", "${header.country} !~ 'DK|SE'" },
              annotations = { "kind=binary", "syntax=LHS !=~ 'pattern'", "precedence=10" })
    public static final String NOT_REGEX_FIND = "!=~";

    /**
     * The same as !=~: the right operand, a regular expression, matches no part of the left operand, written as in Perl
     * and Ruby.
     */
    @Metadata(description = "The same as !=~: the right operand, a regular expression, matches no part of the left"
                            + " operand, written as in Perl and Ruby.",
              label = "binary",
              examples = { "${header.country} !~ 'DK|SE'" },
              annotations = { "kind=binary", "syntax=LHS !~ 'pattern'", "precedence=10" })
    public static final String NOT_REGEX_FIND_PERL = "!~";

    /**
     * Tests whether the right operand, a regular expression, matches the whole left operand, as ==~ does in Groovy. The
     * same as regex.
     */
    @Metadata(description = "Tests whether the right operand, a regular expression, matches the whole left operand, as"
                            + " ==~ does in Groovy. The same as regex.",
              label = "binary",
              examples = { "${header.number} ==~ '\\d{4}'" },
              annotations = { "kind=binary", "syntax=LHS ==~ 'pattern'", "precedence=10" })
    public static final String REGEX_MATCH = "==~";

    /**
     * Tests whether the left operand is greater than the right operand.
     */
    @Metadata(description = "Tests whether the left operand is greater than the right operand.",
              label = "binary",
              examples = { "${header.count} > 100" },
              annotations = { "kind=binary", "syntax=LHS > RHS", "precedence=10" })
    public static final String GT = ">";

    /**
     * Tests whether the left operand is greater than or equal to the right operand.
     */
    @Metadata(description = "Tests whether the left operand is greater than or equal to the right operand.",
              label = "binary",
              examples = { "${header.count} >= 100" },
              annotations = { "kind=binary", "syntax=LHS >= RHS", "precedence=10" })
    public static final String GTE = ">=";

    /**
     * Tests whether the left operand is less than the right operand.
     */
    @Metadata(description = "Tests whether the left operand is less than the right operand.",
              label = "binary",
              examples = { "${header.count} < 100" },
              annotations = { "kind=binary", "syntax=LHS < RHS", "precedence=10" })
    public static final String LT = "<";

    /**
     * Tests whether the left operand is less than or equal to the right operand.
     */
    @Metadata(description = "Tests whether the left operand is less than or equal to the right operand.",
              label = "binary",
              examples = { "${header.count} <= 100" },
              annotations = { "kind=binary", "syntax=LHS <= RHS", "precedence=10" })
    public static final String LTE = "<=";

    /**
     * Tests inequality between left and right operand values.
     */
    @Metadata(description = "Tests inequality between left and right operand values.",
              label = "binary",
              examples = { "${header.foo} != 'bar'" },
              annotations = { "kind=binary", "syntax=LHS != RHS", "precedence=10" })
    public static final String NOT_EQ = "!=";

    /**
     * Tests inequality between left and right operand values, ignoring case for string comparison.
     */
    @Metadata(description = "Tests inequality between left and right operand values, ignoring case for string comparison.",
              label = "binary",
              examples = { "${header.foo} !equalsIgnoreCase 'BAR'" },
              annotations = { "kind=binary", "syntax=LHS !equalsIgnoreCase RHS", "precedence=10" })
    public static final String NOT_EQ_IGNORE = "!equalsIgnoreCase";

    /**
     * Tests whether the left operand string contains the right operand string.
     */
    @Metadata(description = "Tests whether the left operand string contains the right operand string.",
              label = "binary",
              examples = { "${header.title} contains 'Camel'" },
              annotations = { "kind=binary", "syntax=LHS contains RHS", "precedence=10" })
    public static final String CONTAINS = "contains";

    /**
     * Tests whether the left operand string does not contain the right operand string.
     */
    @Metadata(description = "Tests whether the left operand string does not contain the right operand string.",
              label = "binary",
              examples = { "${header.title} !contains 'Camel'" },
              annotations = { "kind=binary", "syntax=LHS !contains RHS", "precedence=10" })
    public static final String NOT_CONTAINS = "!contains";

    /**
     * Tests whether the left operand string contains the right operand string, ignoring case.
     */
    @Metadata(description = "Tests whether the left operand string contains the right operand string, ignoring case.",
              label = "binary",
              examples = { "${header.title} containsIgnoreCase 'camel'" },
              annotations = { "kind=binary", "syntax=LHS containsIgnoreCase RHS", "precedence=10" })
    public static final String CONTAINS_IGNORECASE = "containsIgnoreCase";

    /**
     * Tests whether the left operand string does not contain the right operand string, ignoring case.
     */
    @Metadata(description = "Tests whether the left operand string does not contain the right operand string, ignoring case.",
              label = "binary",
              examples = { "${header.title} !containsIgnoreCase 'camel'" },
              annotations = { "kind=binary", "syntax=LHS !containsIgnoreCase RHS", "precedence=10" })
    public static final String NOT_CONTAINS_IGNORECASE = "!containsIgnoreCase";

    /**
     * Tests whether the left operand matches the right operand as a regular expression. The whole value must match, as
     * with Java's String.matches; =~ matches a part of it.
     */
    @Metadata(description = "Tests whether the left operand matches the right operand as a regular expression. The whole"
                            + " value must match, as with Java's String.matches; =~ matches a part of it.",
              label = "binary",
              examples = { "${header.number} regex '\\d{4}'" },
              annotations = { "kind=binary", "syntax=LHS regex 'pattern'", "precedence=10" })
    public static final String REGEX = "regex";

    /**
     * Tests whether the left operand does not match the right operand as a regular expression.
     */
    @Metadata(description = "Tests whether the left operand does not match the right operand as a regular expression.",
              label = "binary",
              examples = { "${header.number} !regex '\\d{4}'" },
              annotations = { "kind=binary", "syntax=LHS !regex 'pattern'", "precedence=10" })
    public static final String NOT_REGEX = "!regex";

    /**
     * Tests whether the left operand is in a set of values: a comma-separated text, or a list in parentheses as in
     * Python and SQL, or in brackets as in Groovy and Python. Text values in a list are quoted.
     */
    @Metadata(description = "Tests whether the left operand is in a set of values: a comma-separated text, or a list in"
                            + " parentheses as in Python and SQL, or in brackets as in Groovy and Python. Text values in"
                            + " a list are quoted.",
              label = "binary",
              examples = {
                      "${header.type} in 'gold,silver'", "${header.type} in ('gold', 'silver')",
                      "${header.type} in ['gold', 'silver']" },
              annotations = { "kind=binary", "syntax=LHS in ('val1', 'val2', ...)", "precedence=10" })
    public static final String IN = "in";

    /**
     * Tests whether the left operand is not in a set of values: a comma-separated text, or a list in parentheses as in
     * Python and SQL, or in brackets as in Groovy and Python. Also written as not in.
     */
    @Metadata(description = "Tests whether the left operand is not in a set of values: a comma-separated text, or a"
                            + " list in parentheses as in Python and SQL, or in brackets as in Groovy and Python."
                            + " Also written as not in.",
              label = "binary",
              examples = { "${header.type} !in 'gold,silver'", "${header.type} not in ('gold', 'silver')" },
              annotations = { "kind=binary", "syntax=LHS !in ('val1', 'val2', ...)", "precedence=10" })
    public static final String NOT_IN = "!in";

    /**
     * The same as !in, written as in Python and SQL.
     */
    @Metadata(description = "The same as !in, written as in Python and SQL.",
              label = "binary",
              examples = { "${header.type} not in ('gold', 'silver')" },
              annotations = { "kind=binary", "syntax=LHS not in ('val1', 'val2', ...)", "precedence=10" })
    public static final String NOT_IN_WORD = "not in";

    /**
     * Tests whether the left operand is an instance of the right operand type (Java classname or short name).
     */
    @Metadata(description = "Tests whether the left operand is an instance of the right operand type (Java classname or short name).",
              label = "binary",
              examples = { "${header.type} is 'String'", "${body} is 'java.util.List'", "${header.type} is null" },
              annotations = { "kind=binary", "syntax=LHS is 'typeName'", "precedence=10" })
    public static final String IS = "is";

    /**
     * Tests whether the left operand is not an instance of the right operand type.
     */
    @Metadata(description = "Tests whether the left operand is not an instance of the right operand type.",
              label = "binary",
              examples = { "${header.type} !is 'String'" },
              annotations = { "kind=binary", "syntax=LHS !is 'typeName'", "precedence=10" })
    public static final String NOT_IS = "!is";

    /**
     * Tests whether the left operand is within the numeric range specified by 'from..to'.
     */
    @Metadata(description = "Tests whether the left operand is within the numeric range specified by 'from..to'.",
              label = "binary",
              examples = { "${header.number} range '100..199'" },
              annotations = { "kind=binary", "syntax=LHS range 'from..to'", "precedence=10" })
    public static final String RANGE = "range";

    /**
     * Tests whether the left operand is not within the numeric range specified by 'from..to'.
     */
    @Metadata(description = "Tests whether the left operand is not within the numeric range specified by 'from..to'.",
              label = "binary",
              examples = { "${header.number} !range '100..199'" },
              annotations = { "kind=binary", "syntax=LHS !range 'from..to'", "precedence=10" })
    public static final String NOT_RANGE = "!range";

    /**
     * Tests whether the left operand string starts with the right operand string.
     */
    @Metadata(description = "Tests whether the left operand string starts with the right operand string.",
              label = "binary",
              examples = { "${header.name} startsWith 'Camel'" },
              annotations = { "kind=binary", "syntax=LHS startsWith RHS", "precedence=10" })
    public static final String STARTS_WITH = "startsWith";

    /**
     * Tests whether the left operand string does not start with the right operand string.
     */
    @Metadata(description = "Tests whether the left operand string does not start with the right operand string.",
              label = "binary",
              examples = { "${header.name} !startsWith 'Camel'" },
              annotations = { "kind=binary", "syntax=LHS !startsWith RHS", "precedence=10" })
    public static final String NOT_STARTS_WITH = "!startsWith";

    /**
     * Tests whether the left operand string ends with the right operand string.
     */
    @Metadata(description = "Tests whether the left operand string ends with the right operand string.",
              label = "binary",
              examples = { "${header.name} endsWith '.xml'" },
              annotations = { "kind=binary", "syntax=LHS endsWith RHS", "precedence=10" })
    public static final String ENDS_WITH = "endsWith";

    /**
     * Tests whether the left operand string does not end with the right operand string.
     */
    @Metadata(description = "Tests whether the left operand string does not end with the right operand string.",
              label = "binary",
              examples = { "${header.name} !endsWith '.xml'" },
              annotations = { "kind=binary", "syntax=LHS !endsWith RHS", "precedence=10" })
    public static final String NOT_ENDS_WITH = "!endsWith";

    /**
     * Tests whether the left operand string equals the right operand string, compared as text without numeric coercion.
     */
    @Metadata(description = "Tests whether the left operand string equals the right operand string, compared as text without numeric coercion.",
              label = "binary",
              examples = { "${header.Account1} equals ${header.Account2}" },
              annotations = { "kind=binary", "syntax=LHS equals RHS", "precedence=10" })
    public static final String EQUALS = "equals";

    /**
     * Tests whether the left operand string does not equal the right operand string, compared as text without numeric
     * coercion.
     */
    @Metadata(description = "Tests whether the left operand string does not equal the right operand string, compared as text without numeric coercion.",
              label = "binary",
              examples = { "${header.Account1} !equals ${header.Account2}" },
              annotations = { "kind=binary", "syntax=LHS !equals RHS", "precedence=10" })
    public static final String NOT_EQUALS = "!equals";

    // --- Unary operators (precedence 1) ---

    /**
     * Increments the numeric value by one. Must immediately follow a function closing brace.
     */
    @Metadata(description = "Increments the numeric value by one. Must immediately follow a function closing brace.",
              label = "unary",
              examples = { "${header.count}++" },
              annotations = { "kind=unary", "syntax=${fn}++", "precedence=1" })
    public static final String INC = "++";

    /**
     * Decrements the numeric value by one. Must immediately follow a function closing brace.
     */
    @Metadata(description = "Decrements the numeric value by one. Must immediately follow a function closing brace.",
              label = "unary",
              examples = { "${header.count}--" },
              annotations = { "kind=unary", "syntax=${fn}--", "precedence=1" })
    public static final String DEC = "--";

    // --- Logical operators (precedence 30) ---

    /**
     * Logical NOT. Negates the function, or the group in parentheses, that follows it, answering the opposite of what
     * that function answers as a predicate: a value that is not null and not false is true. Written directly in front
     * of the function, in a predicate only: in an expression a ! is text, as in Hello ${body}! Also written as not,
     * with a space.
     */
    @Metadata(description = "Logical NOT. Negates the function, or the group in parentheses, that follows it, answering"
                            + " the opposite of what that function answers as a predicate: a value that is not null"
                            + " and not false is true. Written directly in front of the function, in a predicate only:"
                            + " in an expression a ! is text, as in Hello ${body}! Also written as not, with a space.",
              label = "logical",
              examples = {
                      "!${body.isEmpty()}", "${!body.isEmpty()}",
                      "!${body.isEmpty()} && ${header.foo} == 'bar'",
                      "not ${body.isEmpty()}", "!(${header.a} == 'x' || ${header.b} == 'x')" },
              annotations = { "kind=logical", "syntax=!${fn}", "precedence=10" })
    public static final String NOT = "!";

    /**
     * The word for !, as Python and SQL write it, with a space after it.
     */
    @Metadata(description = "The word for !, as Python and SQL write it, with a space after it.",
              label = "logical",
              examples = { "not ${body.isEmpty()}", "not (${header.a} == 'x' or ${header.b} == 'x')" },
              annotations = { "kind=logical", "syntax=not ${fn}", "precedence=10" })
    public static final String NOT_WORD = "not";

    /**
     * Logical AND. Both left and right predicates must evaluate to true. Also written as and. &amp;&amp; binds tighter
     * than ||, and parentheses group: a || b &amp;&amp; c is a || (b &amp;&amp; c).
     */
    @Metadata(description = "Logical AND. Both left and right predicates must evaluate to true. Also written as and."
                            + " && binds tighter than ||, and parentheses group: a || b && c is a || (b && c).",
              label = "logical",
              examples = {
                      "${header.title} contains 'Camel' && ${header.type} == 'gold'",
                      "${header.title} contains 'Camel' and ${header.type} == 'gold'",
                      "(${header.type} == 'gold' || ${header.type} == 'silver') && ${header.country} == 'DK'" },
              annotations = { "kind=logical", "syntax=predicate && predicate", "precedence=20" })
    public static final String AND = "&&";

    /**
     * The word for &amp;&amp;, as Python and SQL write it.
     */
    @Metadata(description = "The word for &&, as Python and SQL write it.",
              label = "logical",
              examples = { "${header.title} contains 'Camel' and ${header.type} == 'gold'" },
              annotations = { "kind=logical", "syntax=predicate and predicate", "precedence=20" })
    public static final String AND_WORD = "and";

    /**
     * Logical OR. At least one of the left or right predicates must evaluate to true. Also written as or.
     */
    @Metadata(description = "Logical OR. At least one of the left or right predicates must evaluate to true. Also"
                            + " written as or.",
              label = "logical",
              examples = {
                      "${header.title} contains 'Camel' || ${header.type} == 'gold'",
                      "${header.title} contains 'Camel' or ${header.type} == 'gold'" },
              annotations = { "kind=logical", "syntax=predicate || predicate", "precedence=30" })
    public static final String OR = "||";

    /**
     * The word for ||, as Python and SQL write it.
     */
    @Metadata(description = "The word for ||, as Python and SQL write it.",
              label = "logical",
              examples = { "${header.title} contains 'Camel' or ${header.type} == 'gold'" },
              annotations = { "kind=logical", "syntax=predicate or predicate", "precedence=30" })
    public static final String OR_WORD = "or";

    // --- Ternary operator (precedence 25) ---

    /**
     * Ternary conditional operator. Evaluates the predicate and returns trueValue if true, falseValue if false.
     * Requires spaces around both ? and : tokens.
     */
    @Metadata(description = "Ternary conditional operator. Evaluates the predicate and returns trueValue if true, falseValue if false. Requires spaces around both ? and : tokens.",
              label = "ternary",
              examples = {
                      "${header.foo} > 0 ? 'positive' : 'negative'",
                      "${header.score} >= 90 ? 'A' : ${header.score} >= 80 ? 'B' : 'C'" },
              annotations = { "kind=ternary", "syntax=predicate ? trueValue : falseValue", "precedence=25" })
    public static final String TERNARY = "? :";

    // --- Chain operators (precedence 5) ---

    /**
     * Pipes the result of the left expression as input body to the right expression. Use $param in the right expression
     * to reference the piped value explicitly.
     */
    @Metadata(description = "Pipes the result of the left expression as input body to the right expression. Use $param in the right expression to reference the piped value explicitly.",
              label = "chain",
              examples = { "${trim()} ~> ${uppercase()}", "${substringAfter('Hello')} ~> ${trim()} ~> ${uppercase()}" },
              annotations = { "kind=chain", "syntax=expr ~> expr", "precedence=5" })
    public static final String CHAIN = "~>";

    /**
     * Null-safe chain operator. Same as ~&gt; but stops chaining and returns null if the left expression evaluates to
     * null.
     */
    @Metadata(description = "Null-safe chain operator. Same as ~> but stops chaining and returns null if the left expression evaluates to null.",
              label = "chain",
              examples = { "${header.name} ?~> ${trim()} ?~> ${uppercase()}" },
              annotations = { "kind=chain", "syntax=expr ?~> expr", "precedence=5" })
    public static final String CHAIN_NULL_SAFE = "?~>";

    // --- Other operators (precedence 20) ---

    /**
     * Elvis operator (null-coalescing). Returns the left operand if it is not null/empty, otherwise returns the right
     * operand as a fallback value.
     */
    @Metadata(description = "Elvis operator (null-coalescing). Returns the left operand if it is not null/empty, otherwise returns the right operand as a fallback value.",
              label = "other",
              examples = { "${header.username} ?: 'Guest'", "${body} ?: ${header.default}" },
              annotations = { "kind=other", "syntax=expr ?: defaultValue", "precedence=20" })
    public static final String ELVIS = "?:";

    // --- Init block operators (only inside $init{ ... }init$ at the start of an expression) ---

    /**
     * Assigns a local variable in the init block at the top of an expression ($init{ ... }init$), computed once and
     * used in the expression as ${name}. Each statement ends with a semicolon and a new line.
     */
    @Metadata(description = "Assigns a local variable in the init block at the top of an expression ($init{ ... }init$),"
                            + " computed once and used in the expression as ${name}. Each statement ends with a semicolon and a new line.",
              label = "init",
              examples = { "$init{\n  $minAge := 18;\n  $greeting := 'Hello ${body}';\n}init$\n${greeting} (${minAge})" },
              annotations = { "kind=init", "syntax=$name := expr;", "precedence=1" })
    public static final String INIT_VARIABLE = ":=";

    /**
     * Declares a local custom function in the init block at the top of an expression ($init{ ... }init$), usually as a
     * chain of functions on the input, called as ${name()} (the message body as input), ${name(exp)} (an explicit
     * input) or from another function as ${function(name)}. Each statement ends with a semicolon and a new line.
     */
    @Metadata(description = "Declares a local custom function in the init block at the top of an expression ($init{ ... }init$),"
                            + " usually as a chain of functions on the input, called as ${name()} (the message body as input),"
                            + " ${name(exp)} (an explicit input) or from another function as ${function(name)}."
                            + " Each statement ends with a semicolon and a new line.",
              label = "init",
              examples = {
                      "$init{\n  $cleanName ~:= ${trim()} ~> ${normalizeWhitespace()} ~> ${uppercase()};\n}init$\nCustomer: ${cleanName(${header.customerName})}",
                      "$init{\n  $clean ~:= ${trim()} ~> ${normalizeWhitespace()};\n  $count ~:= ${clean()} ~> ${split(' ')} ~> ${size()};\n}init$\nYou said: ${clean()} in ${count()} words" },
              annotations = { "kind=init", "syntax=$name ~:= expr ~> expr;", "precedence=1" })
    public static final String INIT_FUNCTION = "~:=";

    private SimpleOperatorConstants() {
    }
}
