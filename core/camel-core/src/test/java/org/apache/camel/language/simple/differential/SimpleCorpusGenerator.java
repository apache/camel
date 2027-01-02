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

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Deterministic synthetic inputs for the differential test of the Simple language. There is no randomness: the same
 * corpus always gives the same list.
 */
public final class SimpleCorpusGenerator {

    /** Every binary operator of the KNOWN_TOKENS table of SimpleTokenizer. */
    static final List<String> BINARY_OPERATORS = List.of(
            "==~", "==", "=~", ">=", "<=", ">", "<", "!=~", "!=", "not is", "!is", "is", "not contains",
            "!containsIgnoreCase", "!contains", "containsIgnoreCase", "contains", "!~~", "!~", "~~", "not regex",
            "!regex", "regex", "not in", "!in", "in", "not range", "!range", "range", "startsWith", "starts with",
            "!startsWith", "endsWith", "ends with", "!endsWith", "!equalsIgnoreCase", "!equals", "equalsIgnoreCase",
            "equals");

    static final List<String> OPERANDS = List.of(
            "${header.foo}", "${body}", "${header.missing}", "'abc'", "\"abc\"", "123", "-5", "1.5", "true", "false",
            "null", "abc", "(1,2,3)", "('abc', 'def')", "[1,2]", "['abc', 'def']", "1..5", "'100..200'", "\"1..5\"");

    // operands as they are written inside a ${ }
    private static final List<String> INNER = List.of("header.foo", "header.bar", "body", "header.missing");

    private static final int PREFIX_SEED_LENGTH = 60;
    private static final int CORPUS_SEED_LENGTH = 80;
    private static final int CORPUS_SEED_STEP = 25;

    private SimpleCorpusGenerator() {
    }

    public static List<String> generate(List<String> corpus) {
        Set<String> base = new LinkedHashSet<>();
        binary(base);
        inside(base);
        logical(base);
        ternaryElvisChainUnary(base);
        templates(base);

        Set<String> all = new LinkedHashSet<>(base);
        base.stream().filter(s -> s.length() <= PREFIX_SEED_LENGTH).forEach(s -> prefixes(all, s));
        // all of the keys in brackets, and every proper prefix of each of them
        Set<String> keys = keys();
        all.addAll(keys);
        keys.forEach(s -> prefixes(all, s));
        // the init blocks, and every proper prefix of each of them, which is where the errors are
        Set<String> blocks = initBlocks();
        all.addAll(blocks);
        blocks.forEach(s -> prefixes(all, s));
        List<String> shortEntries = corpus.stream().filter(s -> s.length() <= CORPUS_SEED_LENGTH).toList();
        for (int i = 0; i < shortEntries.size(); i += CORPUS_SEED_STEP) {
            prefixes(all, shortEntries.get(i));
        }
        return new ArrayList<>(all);
    }

    /**
     * Keys in brackets and OGNL paths, alone and inside the other constructs of the language.
     */
    static Set<String> keys() {
        List<String> keys = List.of(
                "[foo]", "['foo']", "[\"foo\"]", "['.order']", "['a.b']", "[a.b]", "['foo bar']", "[foo bar]", "['a-b']",
                "[a-b]", "['a/b']", "[a/b]", "['a:b']", "[a:b]", "['a]b']", "[\"a]b\"]", "['a\"b']", "[\"a'b\"]", "['']",
                "[\"\"]", "[0]", "[id]", "[name]", "[last]", "[last-1]", "[${header.foo}]", "['${header.foo}']");
        Set<String> expressions = new LinkedHashSet<>();
        Set<String> answer = new LinkedHashSet<>();
        for (String root : List.of("header", "headers", "variable", "exchangeProperty", "body", "bodyAs(java.util.Map)")) {
            for (String key : keys) {
                expressions.add(root + key);
            }
            for (String path : List.of(
                    "['.order'][id]", "[order][id]", "['order'][lines][0]", "[order][lines][last]", "[a][b][c]",
                    "[0][name]", "[tags][last]", "[tags][last-1]",
                    ".order[id]", "['.order'].id", "[order].id.length()", "[name].substring(1)", "[order]['id']",
                    "[order].lines[0]", ".order.id",
                    "['.order']?.[id]", "[order]?.id", "?.[name]", "?.order?.id", "[missing]?.name", "[missing].name",
                    // malformed
                    "[foo", "['foo", "['foo]", "[foo']", "[]", "[[a]]", "]", "foo]", "[a]]", "[a][", "[a].", "[a]?.")) {
                expressions.add(root + path);
            }
        }
        for (String expression : expressions) {
            String function = "${" + expression + "}";
            answer.add(function);
            answer.add("id=" + function + "!");
            answer.add(function + " == 42");
            answer.add("42 == " + function);
            answer.add("${" + expression + " == 42}");
            answer.add("${42 == " + expression + "}");
            answer.add(function + " == 42 ? 'yes' : 'no'");
            answer.add("${" + expression + " ?: 'none'}");
            answer.add(function + " ?: 'none'");
            answer.add(function + " ~> ${uppercase()}");
            // a bracket after the closing brace
            answer.add(function + "[id]");
        }
        return answer;
    }

    private static void prefixes(Set<String> answer, String text) {
        for (int i = 0; i < text.length(); i++) {
            answer.add(text.substring(0, i));
        }
    }

    private static List<String> whitespace(String left, String operator, String right) {
        return List.of(
                left + " " + operator + " " + right,
                left + operator + right,
                left + "  " + operator + "  " + right,
                left + "\t" + operator + "\t" + right,
                left + "\n" + operator + "\n" + right,
                left + " " + operator + right,
                left + operator + " " + right);
    }

    private static void binary(Set<String> answer) {
        int turn = 0;
        for (String operator : BINARY_OPERATORS) {
            // every operand against every operand
            for (String left : OPERANDS) {
                for (String right : OPERANDS) {
                    answer.add(left + " " + operator + " " + right);
                }
            }
            // and the whitespace variants with every operand on both sides
            for (String operand : OPERANDS) {
                answer.addAll(whitespace("${header.foo}", operator, operand));
                answer.addAll(whitespace(operand, operator, "${header.foo}"));
                answer.addAll(whitespace(operand, operator, OPERANDS.get(turn++ % OPERANDS.size())));
            }
        }
    }

    private static void inside(Set<String> answer) {
        for (String operator : BINARY_OPERATORS) {
            for (String left : INNER) {
                for (String operand : OPERANDS) {
                    answer.add("${" + left + " " + operator + " " + operand + "}");
                }
                answer.add("${" + left + " " + operator + " header.foo}");
            }
            for (String operand : OPERANDS) {
                answer.add("${" + operand + " " + operator + " header.foo}");
            }
            answer.addAll(whitespace("${header.foo", operator, "'abc'}"));
            answer.add("Result: ${header.bar " + operator + " 100} done");
        }
    }

    private static void logical(Set<String> answer) {
        List<String> parts = List.of("${header.foo} == 'abc'", "${header.bar} > 500", "${body} != null", "${header.missing}");
        List<String> operators = List.of("&&", "||", "and", "or");
        for (String first : operators) {
            for (String second : operators) {
                for (String a : parts) {
                    for (String b : parts) {
                        String c = parts.get((parts.indexOf(a) + parts.indexOf(b)) % parts.size());
                        answer.add(a + " " + first + " " + b + " " + second + " " + c);
                        answer.add("(" + a + " " + first + " " + b + ") " + second + " " + c);
                        answer.add(a + " " + first + " (" + b + " " + second + " " + c + ")");
                        answer.add("!(" + a + " " + first + " " + b + ") " + second + " !" + "${header.foo}");
                        answer.add("not (" + a + " " + first + " " + b + ") " + second + " not ${header.foo}");
                    }
                }
                answer.add("${header.foo == 'abc' " + first + " header.bar > 500 " + second + " body != null}");
                answer.add("${(header.foo == 'abc' " + first + " header.bar > 500) " + second + " !header.missing}");
            }
        }
        for (String not : List.of("!", "not ", "!!", "! ", "not not ", "!not ", "not !")) {
            for (String operand : List.of("${header.foo}", "${header.missing}", "${body}", "(${header.bar} > 5)",
                    "(!${header.foo})", "true", "'abc'")) {
                answer.add(not + operand);
                answer.add(not + operand + " && " + not + operand);
                answer.add("${header.foo} == " + not + operand);
            }
            answer.add("${" + not + "header.foo}");
            answer.add("${" + not + "(header.bar > 5)}");
            answer.add("Hello " + not + "${header.foo}" + not);
        }
    }

    private static void ternaryElvisChainUnary(Set<String> answer) {
        String condition = "${header.foo} == 'abc'";
        for (String value : OPERANDS) {
            answer.add(condition + " ? " + value + " : 'no'");
            answer.add(condition + " ? 'yes' : " + value);
            answer.add("${header.foo == 'abc' ? " + value + " : 'no'}");
            answer.add("${header.foo == 'x' ? 'yes' : " + value + "}");
            answer.add(condition + " ? " + condition + " ? " + value + " : 'b' : 'c'");
            answer.add("${header.bar > 5 ? header.bar > 500 ? 'a' : " + value + " : 'c'}");
            answer.add(value + " ?: 'default'");
            answer.add("${header.missing} ?: " + value);
            answer.add("${header.missing ?: " + value + "}");
            answer.add("${header.missing} ?: " + value + " ?: 'last'");
            answer.add("${header.missing ?: " + value + " ?: 'last'}");
            answer.add("Hello ${header.missing ?: " + value + "}!");
        }
        answer.add("? : ?: ~> ?~>");
        answer.add(condition + " ?'yes':'no'");
        answer.add(condition + " ? 'yes'");
        List<String> starts = List.of("${header.foo}", "${body}", "${header.missing}", "' abc '");
        List<String> links = List.of("${uppercase()}", "${trim()}", "${substringAfter($param,'a')}", "${uppercase($param)}",
                "${replace('a','b')}", "${length()}", "$param", "'abc'");
        for (String arrow : List.of("~>", "?~>")) {
            for (String start : starts) {
                for (String first : links) {
                    answer.add(start + " " + arrow + " " + first);
                    answer.add(start + arrow + first);
                    for (String second : links) {
                        answer.add(start + " " + arrow + " " + first + " " + arrow + " " + second);
                    }
                }
                answer.add(start + " ~> ${trim()} ?~> ${uppercase()}");
            }
        }
        for (String operator : List.of("++", "--")) {
            for (String operand : List.of("${header.bar}", "${header.foo}", "${header.missing}", "${body}", "5", "'5'",
                    "${header.number}", "${random(5,6)}")) {
                answer.add(operand + operator);
                answer.add(operand + " " + operator);
                answer.add(operator + operand);
                answer.add("Count: " + operand + operator + " items");
                answer.add(operand + operator + " > 100");
                answer.add(operand + operator + operator);
            }
            answer.add("${header.bar" + operator + "}");
            answer.add("${header.bar}" + operator + " == 124");
        }
    }

    private static void templates(Set<String> answer) {
        List<String> functions = List.of("${header.foo}", "${body}", "$simple{header.bar}", "${header.missing}",
                "${header.${header.foo}}", "${body.length()}", "${in.header.foo}", "${exchangeProperty.foobar}",
                "${variable.cheese}", "${bodyAs(String)}", "${headerAs(bar,String)}", "${uppercase(${header.foo})}",
                "${body?.name}", "${body[name]}", "${body[0]}", "${headers}", "${date:now:yyyy}", "${nope}", "${}",
                "${ header.foo }", "${header.}", "${replace('}','{')}", "${concat(${header.foo},'-',${body})}");
        for (String f : functions) {
            answer.add(f);
            answer.add("before " + f);
            answer.add(f + " after");
            answer.add("a " + f + " b " + f + " c");
            answer.add(f + f);
            answer.add("'" + f + "'");
            answer.add("\"" + f + "\"");
            answer.add("{" + f + "}");
            answer.add("Hello World! (" + f + ")");
            answer.add("${header." + f + "}");
            for (String g : List.of("${header.foo}", "${body}")) {
                answer.add(f + " and " + g);
                answer.add("${header.${header.foo}" + g + "} " + f);
            }
        }
        for (String escape : List.of("\\n", "\\t", "\\r", "\\}", "\\{", "\\$", "\\'", "\\\"", "\\\\", "\\x", "\\")) {
            answer.add(escape);
            answer.add("a" + escape + "b");
            answer.add("a" + escape + " ${header.foo}");
            answer.add("${header.foo}" + escape);
            answer.add("${header.foo" + escape + "}");
            answer.add(escape + "${header.foo}");
            answer.add("'a" + escape + "b' == ${header.foo}");
            answer.add("${replace('a','" + escape + "')}");
        }
        for (String text : List.of("}", "{", "${", "$", "$}", "${{", "}}", "'", "\"", "''", "'\"", "it's ${body}",
                "say \"${body}", "${body} }", "${body", "$simple{body", "${header.foo}}", "${${body}", "${body} ${",
                "'${body}", "${replace(\"a\",'b')}", "${header.foo} == 'it''s'", "${header.foo} == \"a'b\"",
                "${header.foo} == 'a", "( ${body}", "${body} )", "(${body} == 1",
                "a ${body} b ${header.${header.key}} c ${x")) {
            answer.add(text);
        }
    }

    /**
     * Init blocks: the kinds of statement and of value, the layouts, custom functions and how they are called,
     * comments, the ways the text after the block uses the names, and malformed blocks.
     */
    static Set<String> initBlocks() {
        Set<String> answer = new LinkedHashSet<>();
        initValues(answer);
        initStatements(answer);
        initFunctions(answer);
        initComments(answer);
        initWhitespace(answer);
        initMalformed(answer);
        return answer;
    }

    /** One statement, with every kind of value and every kind of use after the block. */
    private static void initValues(Set<String> answer) {
        List<String> values = List.of("1", "42", "1.5", "-5", "true", "false", "null", "abc", "'abc'", "\"x y\"", "''",
                "'Hi ${body}!'", "\"Hi ${header.foo}\"", "'a;b'", "'a; b'", "'a // b'", "'}'", "\"it's\"", "${header.foo}",
                "${header.bar}", "${body}", "${header.missing}", "${uppercase(${header.foo})}",
                "${header.${header.foo}}", "${header.bar > 5 ? 'a' : 'b'}", "${header.missing ?: 'd'}",
                "${header.missing} ?: 'd'", "${header.foo} ?: 'd' ?: 'e'", "${header.foo} ~> ${uppercase()}",
                "${header.foo} ~> ${trim()} ~> ${uppercase()}", "${header.missing} ?~> ${uppercase()}",
                "${header.foo} ~> 'x'", "${header.bar}++", "${header.bar}--", "${header.bar}++ ~> ${uppercase()}",
                "${header.foo} ~> ${header.bar}++", "${header.missing} ?: ${header.bar}++");
        List<String> uses = List.of("$a", "Value: $a!", "${variable.a}", "$a == 1", "${header.foo} == $a",
                "${variable.a} == 'abc'", "$a == 1 ? 'y' : 'n'", "${header.bar > 5 ? $a : 'n'}", "$a ?: 'z'",
                "$a ~> ${uppercase()}", "$a++", "$a $a");
        for (String value : values) {
            answer.add("$init{ $a := " + value + "; }init$ $a");
            // without a ; the value runs to the end of the block, which also lets a ++ at its end count
            answer.add("$init{ $a := " + value + "}init$ $a");
            answer.add("$init{\n  $a := " + value + "\n}init$\n$a == 124");
            for (String use : uses) {
                answer.add("$init{\n  $a := " + value + ";\n}init$\n" + use);
            }
        }
    }

    /** Several statements, on one line and on several. */
    private static void initStatements(Set<String> answer) {
        List<String> values = List.of("1", "'abc'", "true", "${header.foo}", "${header.foo} ~> ${uppercase()}", "$a");
        for (String value : values) {
            answer.add("$init{ $a := " + value + "; $ab := 2; }init$\n$a-$ab");
            answer.add("$init{ $a := 5; $b := " + value + "; }init$ $a $b");
            answer.add("$init{\n  $a := " + value + ";\n  $b := $a;\n  $c := ${variable.a};\n}init$\n${a} $b ${variable.c}");
            answer.add("$init{\r\n  $a := " + value + ";\r\n  $b := 2;\r\n}init$\r\n$a$b");
            answer.add("$init{ $a := " + value + ";\t$b := 2;\n}init$$b == 2");
        }
        answer.add("$init{ $a := 1; $f ~:= ${trim()} ~> ${uppercase()}; // comment }init$ $a ${f()}");
        answer.add("$init{ $a := 1; $f ~:= ${trim()} ~> ${uppercase()}; // comment\n }init$ rest $a $f()");
        answer.add("$init{ $a := 1; $a := 2; }init$ $a");
    }

    /** Custom functions, how they are called, and one calling another. */
    private static void initFunctions(Set<String> answer) {
        List<String> bodies = List.of("${uppercase()}", "${trim()} ~> ${uppercase()}",
                "${trim()} ~> ${lowercase()} ~> ${uppercase()}", "${substringAfter($param,'a')}", "'x ${body}'", "123",
                "${header.foo}");
        List<String> calls = List.of("$f()", "${f()}", "${f('arg')}", "${f(${body})}", "${function(f)}",
                "${function(f,'arg')}", "${header.foo} ~> $f()", "${header.foo} ~> ${f()}", "$f() ${f()}",
                "$f() == 'ABC'", "${f()} == 'ABC' ? 'y' : 'n'", "Hi $f()!", "$f", "${f}", "$f ()", "' $f() '");
        int turn = 0;
        for (String body : bodies) {
            // a name of its own for each body, as the functions stay in the CamelContext
            String name = "f" + turn++;
            for (String call : calls) {
                String use = call.replace("$f", "$" + name).replace("{f", "{" + name).replace("(f", "(" + name);
                answer.add("$init{ $" + name + " ~:= " + body + "; }init$ " + use);
            }
        }
        for (String call : List.of("$outer()", "${outer()}", "${function(outer)}", "${function(inner)}",
                "${header.foo} ~> $outer()")) {
            answer.add("$init{ $inner ~:= ${uppercase()}; $outer ~:= ${trim()} ~> $inner(); }init$ " + call);
            answer.add("$init{\n  $inner ~:= ${uppercase()};\n  $outer ~:= $inner() ~> ${trim()};\n}init$\n" + call);
            answer.add("$init{ $inner ~:= ${uppercase()}; $outer ~:= ${inner()}; }init$ " + call);
        }
        answer.add("$init{ $inner ~:= ${uppercase()}; $v := ${header.foo} ~> $inner(); }init$ $v");
        answer.add("$init{ $inner ~:= ${uppercase()}; $v := ${inner()}; }init$ $v");
        answer.add("$init{ $pre ~:= 'a'; $prefix ~:= 'b'; }init$ $pre() $prefix() ${pre()}");
        answer.add("$init{ $s ~:= 'a'; $s := 1; }init$ $s $s()");
    }

    private static void initComments(Set<String> answer) {
        for (String comment : List.of("// c", "//", "// $b := 2;", "// it's \"x\"", "// ${body", "// }", "//;", "/ c")) {
            answer.add("$init{ " + comment + "\n  $a := 1;\n}init$ $a");
            answer.add("$init{\n  $a := 1;\n  " + comment + "\n  $b := 2;\n}init$ $a $b");
            answer.add("$init{\n  $a := 1;\n  " + comment + "\n}init$ $a");
            answer.add("$init{\n  $a := 1; " + comment + "\n  $b := 2;\n}init$ $a $b");
            answer.add("$init{ $a := 1;" + comment + "\n$b := 2; }init$ $a $b");
            answer.add("$init{ $a := 1 " + comment + "\n; }init$ $a");
            answer.add("$init{ $a := 1; }init$ " + comment + " $a");
        }
        answer.add("$init{ // only a comment\n}init$ x");
        answer.add("$init{ $a := 'a // not a comment'; }init$ $a");
        answer.add("$init{ $a := ${replace('//','x')}; }init$ $a");
    }

    private static void initWhitespace(Set<String> answer) {
        for (String operator : List.of(":=", "~:=")) {
            for (String before : List.of("", " ", "  ", "\t", "\n")) {
                for (String after : List.of("", " ", "  ", "\t", "\n")) {
                    answer.add("$init{ $w" + before + operator + after + "'v'; }init$ $w");
                }
            }
        }
        for (String end : List.of(";", "; ", ";\n", ";\t", ";\r\n", " ;", " ;\n", "  ; ", ";;", "; ;", ";x", "")) {
            answer.add("$init{ $a := 1" + end + "}init$ $a");
            answer.add("$init{ $a := 1" + end + "$b := 2" + end + "}init$ $a $b");
        }
        for (String start : List.of("", " ", "\n", "\t", "  \n  ")) {
            answer.add("$init{" + start + "$a := 1;" + start + "}init$" + start + "$a");
        }
        for (String rest : List.of("", "x", " x", "\nx", "\n\nx", "\r\nx", "\tx", "$a", "$ab", "\\n$a", "'$a'",
                "${body}", "}init$")) {
            answer.add("$init{ $a := 1; }init$" + rest);
        }
    }

    private static void initMalformed(Set<String> answer) {
        for (String block : List.of("", " ", "\n", ";", "; ", "x", "x y", "$", "$ ", "$a", "$a ", "$a :=", "$a := ",
                "$a :=;", "$a := ;", "$a ~:= ;", ":= 1;", " := 1;", "~> x", "a := 1;", "$a = 1;", "$a == 1;",
                "$a : = 1;", "$a := 1 := 2;", "$a := := 1;", "$a ~:= ~:= 1;", "$a:=1 := 2;", "$a := 1 $b := 2;",
                "$a := 1\n$b := 2", "$a := 1\n$b := 2;", "$a := 1;$b := 2;", "junk $a := 1;", "${body} $a := 1;",
                "'q' $a := 1;", "\"q $a := 1;", "$a := 1; junk", "$a := 1; junk; $b := 2;", "$a := 'x;", "$a := \"x;",
                "$a := ${body;", "$a := ${body; $b := 2;", "$a := ${body}};", "$a := }; ", "$a := ${nope};",
                "$a := ${};", "$a := abc def;", "$a := ++;", "$a := 1++;", "$a := (1);", "$a := \\n;", "$a := '\\n';",
                "$a := 'a\\}b';", "$a := ${replace(';\n','')};", "$a := ${header.foo} ~> ;", "$a := ${header.foo} ~>;",
                "$a := ${header.foo} ?: ;", "$a := 1 ~> 2;", "$a := 1 ?: 2;", "$a := ${body} ${body};",
                "$a := ${body} ?: ~> 'x';", "$a := ${body} ~> ?: 'x';", "$a := ${body} ?: ++;",
                "$a := 'x' 'y';", "$a := 1 2;", "$a := true && false;", "$a := 1 == 1;", "$a := 1 ? 2 : 3;",
                "$a b := 1;", "$ a := 1;", "$$a := 1;", "$a$b := 1;", "$a-b := 1;", "$a.b := 1;", "$a_b := 1;",
                "$1 := 1;", "$true := 1;", "$a} := 1;", "$a{ := 1;", "${a := 1;", "${a} := 1;", "$a\\ := 1;",
                "$'a' := 1;", "$a:=b := 1;", "$f ~:= $f();", "$f ~:= $param;", "$f := $param;")) {
            answer.add("$init{ " + block + " }init$ $a");
            answer.add("$init{" + block + "}init$x");
        }
        for (String text : List.of("$init{}init$", "$init{ }init$", "$init{ $a := 1;", "$init{ $a := 1; }init",
                "$init{ $a := 1; init$ $a", " $init{ $a := 1; }init$ $a", "x $init{ $a := 1; }init$ $a",
                "$init{ $a := 1; }init$ $init{ $b := 2; }init$ $a $b", "$init{ $a := 1; }init$$init{ }init$",
                "$init{ $init{ $a := 1; }init$ }init$ $a", "$init{ $a := '}init$'; }init$ $a",
                "$init{ $a := 1; }init$ $b", "$init{ $a := 1; }init$ ${variable.b}", "$init{ $a := 1; }init$ ${nog()}",
                "$init{ $a := 1; }init$ $nog()", "$init{ $a := $nog(); }init$ $a", "$init{ $a := 1; }init$ ${body",
                "$init{ $a := 1; }init$ $a == ", "$init{ $a := 1; }init$ $a && $a", "$init{ $a := 1; }init$ ($a == 1)",
                "$init{ $a := 1; }init$ !${variable.a}", "$init{ $a := 1; }init$ $a in '1,2'")) {
            answer.add(text);
        }
    }
}
