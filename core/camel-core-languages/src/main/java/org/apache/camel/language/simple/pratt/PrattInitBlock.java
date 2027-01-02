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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.CamelContext;
import org.apache.camel.Expression;
import org.apache.camel.language.simple.SimpleInitBlockTokenizer;
import org.apache.camel.language.simple.ast.CompositeNodes;
import org.apache.camel.language.simple.ast.InitBlockExpression;
import org.apache.camel.language.simple.ast.LiteralExpression;
import org.apache.camel.language.simple.ast.LiteralNode;
import org.apache.camel.language.simple.ast.SimpleNode;
import org.apache.camel.language.simple.types.InitOperatorType;
import org.apache.camel.language.simple.types.SimpleParserException;
import org.apache.camel.support.builder.ExpressionBuilder;
import org.apache.camel.util.StringHelper;

/**
 * The init block (<code>$init{ }init$</code>) at the start of an expression or predicate, for the experimental parser:
 * the statements that assign variables ({@code $name := value;}) and define custom functions
 * ({@code $name ~:= chain;}), and the rewriting of the text after the block, which refers to them. The
 * {@link PrattLexer} reads the block and the {@link PrattFolder} folds the value of each statement. An instance parses
 * one init block.
 */
final class PrattInitBlock {

    private final CamelContext camelContext;
    private final boolean allowEscape;
    private final boolean skipFileFunctions;
    private final Map<String, Expression> cacheExpression;

    // the names that the block defines, which the text after it may write as $name
    private final Set<String> variables = new LinkedHashSet<>();
    private final Set<String> functions = new LinkedHashSet<>();

    PrattInitBlock(CamelContext camelContext, boolean allowEscape, boolean skipFileFunctions,
                   Map<String, Expression> cacheExpression) {
        this.camelContext = camelContext;
        this.allowEscape = allowEscape;
        this.skipFileFunctions = skipFileFunctions;
        this.cacheExpression = cacheExpression;
    }

    /** Whether the text starts with an init block. */
    static boolean isPresent(String expression) {
        return expression != null && expression.startsWith(SimpleInitBlockTokenizer.INIT_START)
                && expression.contains(SimpleInitBlockTokenizer.INIT_END);
    }

    /**
     * Parses the statements of the block. The custom functions are registered in the CamelContext by this.
     *
     * @param  expression the whole text, which starts with an init block
     * @return            the expression that sets the variables, or null when the block sets none
     */
    Expression parse(String expression) {
        String text = normalize(StringHelper.between(expression, SimpleInitBlockTokenizer.INIT_START,
                SimpleInitBlockTokenizer.INIT_END));
        try {
            List<SimpleNode> statements = statements(
                    PrattLexer.lexInitBlock(text, allowEscape, skipFileFunctions, cacheExpression));

            List<Expression> answer = new ArrayList<>();
            for (SimpleNode statement : statements) {
                Expression exp = statement.createExpression(camelContext, text);
                if (exp != null) {
                    answer.add(exp);
                }
            }
            if (answer.isEmpty()) {
                return null;
            } else if (answer.size() == 1) {
                return answer.get(0);
            }
            return ExpressionBuilder.eval(answer);
        } catch (SimpleParserException e) {
            // the index is within the init block, so make it point into the whole expression
            throw new SimpleParserException(e.getMessage(), e.getIndex() + SimpleInitBlockTokenizer.INIT_START.length());
        }
    }

    /**
     * Prepares the text of the block for the lexer, keeping every character at its index so errors point at the right
     * place: a // comment outside quotes and functions is blanked out, Windows line endings become unix line endings,
     * and a ; followed by a space or tab ends the statement as a ; at the end of a line does.
     */
    private static String normalize(String text) {
        char[] chars = text.toCharArray();
        boolean single = false;
        boolean dubble = false;
        int depth = 0;
        for (int i = 0; i < chars.length; i++) {
            char c = chars[i];
            char next = i + 1 < chars.length ? chars[i + 1] : 0;
            if (c == '\r' && next == '\n') {
                // keep the new line right after the statement end (;)
                chars[i] = '\n';
                chars[i + 1] = ' ';
            } else if (c == '\'' && !dubble) {
                single = !single;
            } else if (c == '"' && !single) {
                dubble = !dubble;
            } else if (single || dubble) {
                continue;
            } else if (c == '$' && next == '{') {
                depth++;
            } else if (c == '}' && depth > 0) {
                depth--;
            } else if (depth == 0 && c == '/' && next == '/') {
                // blank out the comment until the end of the line
                while (i < chars.length && chars[i] != '\n') {
                    chars[i++] = ' ';
                }
            } else if (depth == 0 && c == ';' && (next == ' ' || next == '\t')) {
                chars[i + 1] = '\n';
            }
        }
        String answer = new String(chars);
        if (answer.stripTrailing().endsWith(";")) {
            // the last statement ends without a new line
            answer = answer.stripTrailing() + "\n";
        }
        return answer;
    }

    /**
     * Links each := and ~:= with the name in front of it and the value after it, which ends at the next name. The first
     * node is never an operator, and what is not part of a statement is dropped.
     */
    private List<SimpleNode> statements(List<SimpleNode> nodes) {
        List<SimpleNode> answer = new ArrayList<>();
        for (int i = 1; i < nodes.size() - 1; i++) {
            if (nodes.get(i) instanceof InitBlockExpression statement) {
                answer.add(statement);

                SimpleNode name = nodes.get(i - 1);
                statement.acceptLeftNode(name);
                remember(name, statement.getOperator());

                CompositeNodes value = new CompositeNodes(statement.getToken());
                statement.acceptRightNode(value);
                int j = i + 1;
                while (j < nodes.size()) {
                    SimpleNode next = nodes.get(j);
                    if (next instanceof InitBlockExpression || next.getToken().getType().isInitVariable()) {
                        break;
                    } else if (!next.getToken().getType().isInitFunctionEnd()) {
                        if (next instanceof LiteralExpression literal) {
                            literal.replaceText(unquote(literal.getText()));
                        }
                        value.addChild(next);
                    }
                    j++;
                }

                PrattFolder.foldStatementValue(value.getChildren());
                // a single node is the value itself
                if (value.getChildren().size() == 1) {
                    statement.acceptRightNode(value.getChildren().get(0));
                }
                i = j;
            }
        }
        return answer;
    }

    private void remember(SimpleNode name, InitOperatorType operator) {
        if (name instanceof LiteralNode literal) {
            String key = StringHelper.after(literal.getText(), "$");
            if (key != null) {
                Set<String> names = operator == InitOperatorType.CHAIN_ASSIGNMENT ? functions : variables;
                names.add(key.trim());
            }
        }
    }

    /** Removes one quote from each end of the text. */
    private static String unquote(String text) {
        if (text.startsWith("\"") || text.startsWith("'")) {
            text = text.substring(1);
        }
        if (text.endsWith("\"") || text.endsWith("'")) {
            text = text.substring(0, text.length() - 1);
        }
        return text;
    }

    /**
     * The text after the block, where the variables ($name) and functions ($name() and ${name(...)}) that the block
     * defines are written as ${variable.name} and ${function(name)}. To be called after {@link #parse}.
     */
    String rewriteRest(String expression) {
        String answer = StringHelper.after(expression, SimpleInitBlockTokenizer.INIT_END);
        if (answer.startsWith("\r\n")) {
            // skip newline after ending init block
            answer = answer.substring(2);
        } else if (answer.startsWith("\n")) {
            answer = answer.substring(1);
        }
        for (String key : longestFirst(variables)) {
            answer = answer.replace("$" + key, "${variable." + key + "}");
        }
        for (String key : longestFirst(functions)) {
            // no-arg functions
            answer = answer.replace("$" + key + "()", "${function(" + key + ")}");
            // arg functions
            answer = answer.replace("${" + key + "(", "${function(" + key + ",");
        }
        return answer;
    }

    /** So that a longer name such as $ab is replaced before a shorter one it starts with, such as $a. */
    private static List<String> longestFirst(Set<String> names) {
        List<String> answer = new ArrayList<>(names);
        answer.sort(Comparator.comparingInt(String::length).reversed());
        return answer;
    }
}
