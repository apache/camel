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
package org.apache.camel.language.simple.pratt;

import java.util.List;
import java.util.stream.Collectors;

import org.apache.camel.language.simple.ast.Block;
import org.apache.camel.language.simple.ast.DoubleQuoteStart;
import org.apache.camel.language.simple.ast.GroupExpression;
import org.apache.camel.language.simple.ast.LiteralNode;
import org.apache.camel.language.simple.ast.NumericExpression;
import org.apache.camel.language.simple.ast.SimpleFunctionStart;
import org.apache.camel.language.simple.ast.SimpleNode;
import org.apache.camel.language.simple.ast.SingleQuoteStart;
import org.apache.camel.language.simple.types.SimpleParserException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * The nodes the lexer makes, before the operators are folded. A node is written as {@code Class:tokenType@index'text'},
 * followed by its children in braces, when it is a block. The text is that of a literal or number, otherwise that of
 * the token. A {@code \n}, {@code \t} in the input and in the expected nodes stands for the character.
 */
class PrattLexerTest {

    @ParameterizedTest
    @CsvSource(delimiter = ';', quoteCharacter = '~',
               textBlock = """
                       # predicate operators are text in an expression
                       a == b && c; Literal:character@0'a == b && c'
                       !${a}; Literal:character@0'!' SimpleFunction:functionStart@1'${'{Literal:character@3'a'}
                       (x) and y; Literal:character@0'(x) and y'
                       'q'; Literal:singleQuote@0''q''
                       # a number that starts a literal has the index of the position after it
                       12; Literal:numericValue@2'12'
                       ab12; Literal:character@0'ab12'
                       # a } without a function is text
                       }a; Literal:functionEnd@0'}a'
                       # elvis: a space on both sides, which are dropped, and only one of them
                       x ?: 1; Literal:character@0'x' Other:otherOperator@2'?:' Literal:numericValue@6'1'
                       x ?: 'y'; Literal:character@0'x' Other:otherOperator@2'?:' Literal:singleQuote@5''y''
                       x?: 'y'; Literal:character@0'x?: 'y''
                       x ?:'y'; Literal:character@0'x ?:'y''
                       # chain, plain and null safe
                       x ~> 'y'; Literal:character@0'x' Chain:chainOperator@2'~>' Literal:singleQuote@5''y''
                       x  ~>  'y'; Literal:character@0'x ' Chain:chainOperator@3'~>' Literal:whiteSpace@6' 'y''
                       x ?~> 'y'; Literal:character@0'x' Chain:chainOperator@2'?~>' Literal:singleQuote@6''y''
                       x\\t~> 'y'; Literal:character@0'x\\t~> 'y''
                       # postfix operators only directly after a function, and before a space or the end
                       ${a}++\\n; SimpleFunction:functionStart@0'${'{Literal:character@2'a'} Unary:unaryOperator@4'++' Literal:whiteSpace@6'\\n'
                       ${a}++; SimpleFunction:functionStart@0'${'{Literal:character@2'a'} Unary:unaryOperator@4'++'
                       ${a}-- b; SimpleFunction:functionStart@0'${'{Literal:character@2'a'} Unary:unaryOperator@4'--' Literal:whiteSpace@6' b'
                       ${a}++x; SimpleFunction:functionStart@0'${'{Literal:character@2'a'} Literal:character@4'++x'
                       ${a} ++; SimpleFunction:functionStart@0'${'{Literal:character@2'a'} Literal:whiteSpace@4' ++'
                       a++; Literal:character@0'a++'
                       ${a}--1; SimpleFunction:functionStart@0'${'{Literal:character@2'a'} Literal:minusValue@4'--1'
                       # functions nest, in both spellings
                       ${a${b}c}; SimpleFunction:functionStart@0'${'{Literal:character@2'a' SimpleFunction:functionStart@3'${'{Literal:character@5'b'} Literal:character@7'c'}
                       $simple{a}; SimpleFunction:functionStart@0'$simple{'{Literal:character@8'a'}
                       # in a function the elvis operator is text, spaces included
                       ${a ?: 'x'}; SimpleFunction:functionStart@0'${'{Literal:character@2'a ?: 'x''}
                       # escapes
                       a\\}b; Literal:character@0'a}b'
                       \\n; Literal:character@1'\\n'
                       \\x; Literal:character@1'\\x'
                       \\; Literal:escape@0'\\'
                       ${a\\}}; SimpleFunction:functionStart@0'${'{Literal:character@2'a}'}
                       """)
    void expression(String text, String expected) {
        assertThat(nodes(unescapeLayout(text), false)).isEqualTo(unescapeExpected(expected));
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', quoteCharacter = '~',
               textBlock = """
                       ${a} == 'b'; SimpleFunction:functionStart@0'${'{Literal:character@2'a'} Binary:binaryOperator@5'==' SingleQuote:singleQuote@8'''{Literal:character@9'b'}
                       # the longest operator wins
                       true ==~ 'b'; Boolean:booleanValue@0'true' Binary:binaryOperator@5'==~' SingleQuote:singleQuote@9'''{Literal:character@10'b'}
                       true =~ 'b'; Boolean:booleanValue@0'true' Binary:binaryOperator@5'=~' SingleQuote:singleQuote@8'''{Literal:character@9'b'}
                       true !=~ 'b'; Boolean:booleanValue@0'true' Binary:binaryOperator@5'!=~' SingleQuote:singleQuote@9'''{Literal:character@10'b'}
                       true !containsIgnoreCase null; Boolean:booleanValue@0'true' Binary:binaryOperator@5'!containsIgnoreCase' Null:nullValue@25'null'
                       true not contains null; Boolean:booleanValue@0'true' Binary:binaryOperator@5'not contains' Null:nullValue@18'null'
                       true >= 1; Boolean:booleanValue@0'true' Binary:binaryOperator@5'>=' Numeric:numericValue@9'1'
                       # a minus before digits, and the lenient form of it
                       true > -1; Boolean:booleanValue@0'true' Binary:binaryOperator@5'>' Numeric:minusValue@7'-1'
                       true == v2; Boolean:booleanValue@0'true' Binary:binaryOperator@5'==' Literal:character@8'v2'
                       # negation, before a function or a group
                       !${a}; Unary:unaryOperator@0'!' SimpleFunction:functionStart@1'${'{Literal:character@3'a'}
                       not ${a}; Unary:unaryOperator@0'not' SimpleFunction:functionStart@4'${'{Literal:character@6'a'}
                       !(true); Unary:unaryOperator@0'!' Group:groupStart@1'('{Boolean:booleanValue@2'true'}
                       # && needs no space in front of it; and and or need one on both sides
                       true&& false; Boolean:booleanValue@0'true' Logical:logicalOperator@4'&&' Boolean:booleanValue@7'false'
                       true and false; Boolean:booleanValue@0'true' Logical:logicalOperator@5'and' Boolean:booleanValue@9'false'
                       true or false; Boolean:booleanValue@0'true' Logical:logicalOperator@5'or' Boolean:booleanValue@8'false'
                       # parentheses that group, and parentheses in the text of a function
                       (true) || false; Group:groupStart@0'('{Boolean:booleanValue@1'true'} Logical:logicalOperator@7'||' Boolean:booleanValue@10'false'
                       ((true)); Group:groupStart@0'('{Group:groupStart@1'('{Boolean:booleanValue@2'true'}}
                       ${a.b(1)}; SimpleFunction:functionStart@0'${'{Literal:character@2'a.b(1)'}
                       ${a (1) }; SimpleFunction:functionStart@0'${'{Literal:character@2'a (1) '}
                       # quoted text with embedded functions, where whitespace is text
                       'a ${b} c' == null; SingleQuote:singleQuote@0'''{Literal:character@1'a ' SimpleFunction:functionStart@3'${'{Literal:character@5'b'} Literal:character@7' c'} Binary:binaryOperator@11'==' Null:nullValue@14'null'
                       "it's" == null; DoubleQuote:doubleQuote@0'"'{Literal:character@1'it's'} Binary:binaryOperator@7'==' Null:nullValue@10'null'
                       # a number in quotes is text
                       '1' == 1; SingleQuote:singleQuote@0'''{Literal:character@1'1'} Binary:binaryOperator@4'==' Numeric:numericValue@8'1'
                       # a regex is only a literal: no function is read in it
                       true =~ '${b}'; Boolean:booleanValue@0'true' Binary:binaryOperator@5'=~' SingleQuote:singleQuote@8'''{Literal:character@9'${b}'}
                       # ternary, elvis and chain
                       true ? 'x' : null; Boolean:booleanValue@0'true' Ternary:ternaryOperator@5'?' SingleQuote:singleQuote@7'''{Literal:character@8'x'} Ternary:ternaryOperator@11':' Null:nullValue@13'null'
                       true ?: null; Boolean:booleanValue@0'true' Other:otherOperator@5'?:' Null:nullValue@8'null'
                       true ~> null; Boolean:booleanValue@0'true' Chain:chainOperator@5'~>' Null:nullValue@8'null'
                       # lists
                       true in ('x', 'y'); Boolean:booleanValue@0'true' Binary:binaryOperator@5'in' Group:groupStart@8'('{SingleQuote:singleQuote@9'''{Literal:character@10'x'} Literal:character@12',' SingleQuote:singleQuote@14'''{Literal:character@15'y'}}
                       true !in [1,2]; Boolean:booleanValue@0'true' Binary:binaryOperator@5'!in' Group:groupStart@9'['{Literal:numericValue@13'1,2'}
                       """)
    void predicate(String text, String expected) {
        assertThat(nodes(text, true)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', quoteCharacter = '~', textBlock = """
            # an operator without the whitespace it needs is not one
            true== null; true; 4; Unexpected token
            ${a}== null; true; 4; Unexpected token
            true ==null; true; 5; Unexpected token
            ${a}and true; true; 4; Unexpected token
            x!${a}; true; 0; Unexpected token
            ${a})x == null; true; 4; Unexpected token
            # a grammar error wins over an error in the nodes, wherever the two are
            ) abc; true; 2; Unexpected token
            ) true; true; 0; ) has no ( to close
            ${a ~> 'b'}; false; 4; ${ cannot accept ~>
            ${a ~> 'b'} ${c; false; 14; missing } to close the function
            # an end that is missing is reported before a node in the wrong place
            (true; true; 0; ( has no ending )
            'abc; true; 3; expected symbol singleQuote but was eol
            """)
    void error(String text, boolean predicate, int index, String message) {
        SimpleParserException e = catchThrowableOfType(SimpleParserException.class, () -> nodes(text, predicate));

        assertThat(e).hasMessageContaining(message);
        assertThat(e.getIndex()).isEqualTo(index);
    }

    private static String unescapeLayout(String text) {
        // only in the rows about a tab; the escape rows keep their backslash
        return text.replace("\\t~>", "\t~>").replace("++\\n", "++\n");
    }

    private static String unescapeExpected(String expected) {
        return expected.replace("\\t~>", "\t~>").replace("@6'\\n'", "@6'\n'").replace("@1'\\n'", "@1'\n'");
    }

    private static String nodes(String text, boolean predicate) {
        return write(PrattLexer.lex(text, predicate, true, false, null));
    }

    private static String write(List<SimpleNode> nodes) {
        return nodes.stream().map(PrattLexerTest::write).collect(Collectors.joining(" "));
    }

    private static String write(SimpleNode node) {
        String value = node.getToken().getText();
        if (node instanceof LiteralNode literal) {
            value = literal.getText();
        } else if (node instanceof NumericExpression number) {
            value = number.getText();
        }
        String answer = node.getClass().getSimpleName().replace("Expression", "").replace("Start", "")
                        + ":" + node.getToken().getType().getType() + "@" + node.getToken().getIndex() + "'" + value + "'";
        if (node instanceof Block) {
            answer += "{" + write(children(node)) + "}";
        }
        return answer;
    }

    private static List<SimpleNode> children(SimpleNode node) {
        if (node instanceof SimpleFunctionStart function) {
            return function.getBlock().getChildren();
        } else if (node instanceof SingleQuoteStart quote) {
            return quote.getBlock().getChildren();
        } else if (node instanceof DoubleQuoteStart quote) {
            return quote.getBlock().getChildren();
        }
        return ((GroupExpression) node).getNodes();
    }
}
