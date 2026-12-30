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

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.ExchangeTestSupport;
import org.apache.camel.Expression;
import org.apache.camel.component.file.GenericFile;
import org.apache.camel.converter.stream.ByteArrayInputStreamCache;
import org.apache.camel.language.simple.types.SimpleIllegalSyntaxException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * CAMEL-24703: the parser messages say what to write, for the mistakes people and AI agents make most.
 */
public class SimpleSyntaxHintsTest extends ExchangeTestSupport {

    private String predicateError(String text) {
        SimplePredicateParser parser = new SimplePredicateParser(context, text, true, null);
        return assertThrows(SimpleIllegalSyntaxException.class, parser::parsePredicate).getMessage();
    }

    private String expressionError(String text) {
        SimpleExpressionParser parser = new SimpleExpressionParser(context, text, true, null);
        return assertThrows(SimpleIllegalSyntaxException.class, parser::parseExpression).getMessage();
    }

    @Test
    public void testSemanticFunctionHints() {
        assertThat(expressionError("${sematic('q')}")).contains("${semantic('q')}");
        assertThat(expressionError("${semantic:q}")).contains("${semantic('q')}");
        assertThat(expressionError("${semantic}")).contains("${semantic('evaluationName')}");
        assertThat(expressionError("${semantic('q')}")).contains("requires camel-semantic");
    }

    @Test
    public void testFunctionWithoutDollarBraces() {
        assertThat(predicateError("body == 'Hello World'"))
                .contains("text outside ${...} is a literal")
                .contains("did you mean ${body} == 'Hello World'?");
        assertThat(predicateError("header.foo == 'bar'")).contains("did you mean ${header.foo} == 'bar'?");
    }

    @Test
    public void testOperatorInsideFunction() {
        // CAMEL-24921: the braces may hold a predicate, which is then what they answer
        exchange.getIn().setBody("x");
        assertEquals(true, context.resolveLanguage("simple").createPredicate("${body == 'x'}").matches(exchange));
        exchange.getIn().setBody("y");
        assertEquals(false, context.resolveLanguage("simple").createPredicate("${body == 'x'}").matches(exchange));
        // and what is inside must still be a predicate the parser understands, reported against the wrapped text
        assertThat(predicateError("${body == }"))
                .contains("Unexpected token ==")
                .contains("${body} ==");
    }

    @Test
    public void testUnquotedValue() {
        assertThat(predicateError("${body} == x"))
                .contains("does not accept x on the right hand side")
                .contains("a quoted literal 'x'")
                .doesNotContain("token null");
        assertThat(predicateError("${body} contains x")).contains("does not accept x on the right hand side");
    }

    @Test
    public void testUnknownOperators() {
        assertThat(predicateError("${body} = 'x'")).contains("Unknown operator =: did you mean ==?");
        // and is the word for && (CAMEL-28474), in lower case only
        assertThat(predicateError("${body} == 'x' AND ${header.y} == 1")).contains("use && or and (in lower case)");
        assertThat(predicateError("${body} == 'x' || ")).contains("needs a predicate on the right hand side");
    }

    @Test
    public void testUnknownOperatorListsEveryOperator() {
        // the hint lists every binary operator of the tokenizer, including the negated and the text-only ones
        String message = predicateError("${body} = 'x'");
        String operators = message.substring(message.indexOf("Operators are ") + 14, message.indexOf(" at location"));
        List<String> listed = List.of(operators.split(", | and "));
        assertThat(listed).containsExactlyInAnyOrder("==", "!=", "<", "<=", ">", ">=", "=~", "!=~", "==~", "equals",
                "!equals", "equalsIgnoreCase", "!equalsIgnoreCase", "contains", "!contains", "containsIgnoreCase",
                "!containsIgnoreCase", "regex", "!regex", "in", "!in", "is", "!is", "range", "!range", "startsWith",
                "!startsWith", "endsWith", "!endsWith", "&& (and)", "|| (or)");
    }

    @Test
    public void testQuotes() {
        assertThat(predicateError("${body} == 'it''s'")).contains("double quotes");
    }

    @Test
    public void testMissingClosingBrace() {
        assertThat(expressionError("${header.foo")).contains("missing } to close");
        assertThat(expressionError("${bodyAs(String)")).contains("missing } to close");
    }

    @Test
    public void testUnknownFunctionSuggestions() {
        assertThat(expressionError("${padding(3)}")).contains("Unknown function: padding(3)")
                .contains("did you mean ${pad(3)}?");
        assertThat(expressionError("${property.foo}")).contains("did you mean ${exchangeProperty.foo}?");
        assertThat(expressionError("${Body}")).contains("case sensitive: ${body}");
        assertThat(expressionError("${ body }")).contains("remove the spaces: ${body}");
        assertThat(expressionError("${bodyy}")).contains("did you mean ${body}?");
        // CAMEL-24970: the suggestions name the simple functions
        assertThat(expressionError("${upper}")).contains("did you mean ${uppercase()}?");
        assertThat(expressionError("${avg(1,2)}")).contains("did you mean ${average(1,2)}?");
        assertThat(expressionError("${uppercse()}")).contains("did you mean ${uppercase()}?");
        assertThat(expressionError("${count}")).contains("did you mean ${size()}?");
    }

    @Test
    public void testColonArgumentOnAParenthesisFunction() {
        // CAMEL-24845: jsonpath, jq, xpath and simpleJsonpath take their argument in parentheses. The suggestion
        // must say so, not echo back the text that was just rejected, or the reader writes it again
        assertThat(expressionError("${jsonpath:$.status}"))
                .contains("Unknown function: jsonpath:$.status")
                .contains("the argument goes in parentheses: did you mean ${jsonpath($.status)}?");
        assertThat(expressionError("${jq:.name}"))
                .contains("the argument goes in parentheses: did you mean ${jq(.name)}?");
        assertThat(expressionError("${xpath:/order/@id}"))
                .contains("the argument goes in parentheses: did you mean ${xpath(/order/@id)}?");
        assertThat(expressionError("${simpleJsonpath:$.status}"))
                .contains("the argument goes in parentheses: did you mean ${simpleJsonpath($.status)}?");
        // the json alias resolves to jsonpath, so its argument has to move into parentheses as well
        assertThat(expressionError("${json:$.status}"))
                .contains("the argument goes in parentheses: did you mean ${jsonpath($.status)}?");
    }

    @Test
    public void testBareQueryFunctionIsNotCalledANestedLanguage() {
        // CAMEL-24845: QueryLanguageFunctionFactory made these real simple functions, so the message must point at
        // the parenthesis form instead of claiming another language cannot be nested inside ${...}
        assertThat(expressionError("${jsonpath}"))
                .contains("the argument goes in parentheses: did you mean ${jsonpath(exp)}?")
                .doesNotContain("is a language");
        assertThat(expressionError("${jq}"))
                .contains("the argument goes in parentheses: did you mean ${jq(exp)}?");
    }

    @Test
    public void testASuggestionNeverRepeatsTheRejectedText() {
        // CAMEL-24845: bean and date do take a colon, so there is no parenthesis form to suggest for them, and the
        // did-you-mean must not degenerate into the input
        assertThat(SimpleSyntaxHints.unknownFunction("bean:myBean")).doesNotContain("${bean:myBean}");
        assertThat(SimpleSyntaxHints.unknownFunction("date:now:HH:mm")).doesNotContain("${date:now:HH:mm}");
        assertThat(SimpleSyntaxHints.unknownFunction("jsonpath:$.status")).doesNotContain("${jsonpath:$.status}");
    }

    /**
     * r27 of the local-model benchmark, contracts-rest-code-first steps 1 and 2: ${body.lines}.size() > 0 was told that
     * operators and values must be separated by a space, and a model sent it to the expression tool 18 times. The
     * method is text after the function; it goes inside the braces.
     */
    @Test
    public void testAMethodAfterTheFunctionGoesInsideIt() {
        assertThat(predicateError("${body.lines} != null && ${body.lines}.size() > 0"))
                .contains("expected symbol whiteSpace but was character: the method .size() is outside the function, as"
                          + " text after its closing brace: write it inside the braces, ${body.lines.size()}")
                .doesNotContain("separated by a space");
        assertThat(predicateError("${header.foundOrder}.size() > 0"))
                .contains("Unexpected token ${header.foundOrder}.size(): the method .size() is outside the function, as"
                          + " text after its closing brace: write it inside the braces, ${header.foundOrder.size()}");
        assertThat(predicateError("${body}[0] == 'a'"))
                .contains("the index [0] is outside the function, as text after its closing brace: write it inside the"
                          + " braces, ${body[0]}");
        assertThat(predicateError("${variable.order}.lines.size() > 0"))
                .contains("the method .lines.size() is outside the function").contains("${variable.order.lines.size()}");
        // a filter is not Simple at all, and a function that cannot be read further keeps the message it had
        assertThat(predicateError("${body}?.?[orderId == 'A'] != null")).doesNotContain("outside the function");
        assertThat(predicateError("${date:now:yyyy}.x > 0")).doesNotContain("outside the function");
        // the rewrite is what works
        exchange.getIn().setBody(Map.of("lines", List.of("a", "b")));
        assertEquals(true, context.resolveLanguage("simple").createPredicate("${body.lines.size()} > 0").matches(exchange));
    }

    @Test
    public void testOperatorAfterOgnlMethod() {
        // CAMEL-24921: an OGNL call on the left of the operator is wrapped as the function it is
        exchange.getIn().setBody("hello");
        assertEquals(true, context.resolveLanguage("simple").createPredicate("${body.length() > 3}").matches(exchange));
        exchange.getIn().setBody("hi");
        assertEquals(false, context.resolveLanguage("simple").createPredicate("${body.length() > 3}").matches(exchange));
    }

    /**
     * An operator inside brackets or parentheses belongs to an index or an argument: a predicate inside ${ } is split
     * at an operator outside them only, so the error quotes the text as written (a local model wrote ${body.?[qty <
     * 1].size() > 0 ? ...} and was told about ${body.?[qty} < 1], text it never wrote).
     */
    @Test
    public void testAnOperatorInsideBracketsOrParenthesesIsNotSplit() {
        assertEquals("${body.?[qty < 1].size()} > 0", SimpleSyntaxHints.wrapFunctions("body.?[qty < 1].size() > 0"));
        assertEquals("iif(header.a > 0 && header.b > 0, 'x', 'y')",
                SimpleSyntaxHints.wrapFunctions("iif(header.a > 0 && header.b > 0, 'x', 'y')"));
        assertEquals("${header.x} > 0 && ${body.size()} > 1",
                SimpleSyntaxHints.wrapFunctions("header.x > 0 && body.size() > 1"));
        assertEquals("${header.list[0]} == 'a'", SimpleSyntaxHints.wrapFunctions("header.list[0] == 'a'"));

        // the expression parses as written now; what the index means is the runtime's to say, about the text as written
        Expression expression = context.resolveLanguage("simple")
                .createExpression("${body.?[qty < 1].size() > 0 ? 'not enough' : 'reserved'}");
        exchange.getIn().setBody(List.of(Map.of("qty", 0)));
        try {
            expression.evaluate(exchange, String.class);
        } catch (Exception e) {
            assertThat(e.getMessage()).doesNotContain("[qty}");
        }
    }

    @Test
    public void testOgnlRuntimeMessages() {
        exchange.getIn().setBody("hello");
        Exception e = assertThrows(Exception.class,
                () -> context.resolveLanguage("simple").createExpression("${body.lenght()}").evaluate(exchange, String.class));
        assertThat(e.getMessage())
                .contains("on the message body of type java.lang.String")
                .contains("did you mean length()?")
                .doesNotContain("on null");
    }

    @Test
    public void testOgnlDotOnAMapReadsTheKey() {
        // CAMEL-24916: a map has no method type, so the key is what the dot can mean
        exchange.getIn().setBody(new java.util.LinkedHashMap<>(java.util.Map.of("type", "order")));
        assertEquals("order", context.resolveLanguage("simple").createExpression("${body.type}").evaluate(exchange,
                String.class));
        assertEquals("order", context.resolveLanguage("simple").createExpression("${body[type]}").evaluate(exchange,
                String.class));
    }

    @Test
    public void testOgnlDotOnAMapWithoutThatKeySaysToUseAKey() {
        exchange.getIn().setBody(new java.util.LinkedHashMap<>(java.util.Map.of("type", "order")));
        Exception e = assertThrows(Exception.class,
                () -> context.resolveLanguage("simple").createExpression("${body.typo}").evaluate(exchange,
                        String.class));
        // CAMEL-25322: the dot reads a key, so the hint says the key is missing and which keys there are
        // CAMEL-25749: and what the body is, with the step that set it when the message history is on
        assertThat(e.getMessage()).contains("(the Map has no key typo; the body is a Map (LinkedHashMap): its keys are: type)");
    }

    @Test
    public void testOgnlOnAStreamSaysToUnmarshal() {
        // CAMEL-25749: ${body.qty} on the body of an HTTP request, still the text as a cached stream
        exchange.getIn().setBody(new ByteArrayInputStreamCache(
                new ByteArrayInputStream("{\"qty\": 2}".getBytes(StandardCharsets.UTF_8))));
        exchange.getIn().setHeader(Exchange.CONTENT_TYPE, "application/json");
        Exception e = assertThrows(Exception.class,
                () -> context.resolveLanguage("simple").createExpression("${body.qty}").evaluate(exchange, String.class));
        assertThat(e.getMessage()).contains("the body is a cached stream (ByteArrayInputStreamCache): unmarshal it first"
                                            + " (unmarshal: json, for the Content-Type application/json) to read its fields");
    }

    @Test
    public void testOgnlSizeOnAnIteratorSaysItHasNone() {
        // CAMEL-25749: ${body.size()} on what sql gives with outputType=StreamList
        exchange.getIn().setBody(List.of("A1", "A2").iterator());
        Exception e = assertThrows(Exception.class,
                () -> context.resolveLanguage("simple").createExpression("${body.size()}").evaluate(exchange, String.class));
        assertThat(e.getMessage()).contains("the body is an iterator")
                .contains("it has no size and can be read once: split it, or have the producer give a List");
    }

    @Test
    public void testEqualsOnTheBodySaysHowToCompare() {
        // CAMEL-26041: Camel does not call equals on a bean, so the text of the body is not why it fails
        exchange.getIn().setBody("test-value-2");
        Exception e = assertThrows(Exception.class,
                () -> context.resolveLanguage("simple").createExpression("${body.equals('test-value-2')}")
                        .evaluate(exchange, String.class));
        assertThat(e.getMessage()).contains("equals('test-value-2') (Camel does not call equals on a bean: compare with an"
                                            + " operator instead, such as ${body} == 'value' in simple)")
                .doesNotContain("unmarshal");
    }

    @Test
    public void testHashCodeOnAListIsNotAMissingElement() {
        // CAMEL-26041: nor is the body a List without such a method or key
        exchange.getIn().setBody(List.of("A1", "A2"));
        Exception e = assertThrows(Exception.class,
                () -> context.resolveLanguage("simple").createExpression("${body.hashCode()}").evaluate(exchange,
                        String.class));
        assertThat(e.getMessage()).contains("hashCode() (Camel does not call hashCode on a bean)")
                .doesNotContain("a List has no method");
    }

    @Test
    public void testKeyOnTheFileAsReadSaysToUnmarshal() {
        // CAMEL-25749: ${body[status]} on the file consumer's body, before any unmarshal
        GenericFile<File> file = new GenericFile<>();
        file.setFile(new File("orders/order-1003.json"));
        file.setFileName("order-1003.json");
        exchange.getIn().setBody(file);
        exchange.getIn().setHeader(Exchange.FILE_NAME, "order-1003.json");
        Exception e = assertThrows(Exception.class,
                () -> context.resolveLanguage("simple").createExpression("${body[status]}").evaluate(exchange, String.class));
        assertThat(e.getMessage()).contains("Key: status not found in bean")
                .contains("(the body is the file as read (a GenericFile): unmarshal it first (unmarshal: json, for the file"
                          + " name order-1003.json) to read its fields)");
    }

    @Test
    public void testOgnlDotOnAListSaysHowToGetToAnElement() {
        // ${body.orderId} on the List of an unmarshalled JSON array: pick an element, by index or by a field
        exchange.getIn().setBody(List.of(java.util.Map.of("orderId", "ORD-1001"), java.util.Map.of("orderId", "ORD-1002")));
        Exception e = assertThrows(Exception.class,
                () -> context.resolveLanguage("simple").createExpression("${body.orderId}").evaluate(exchange,
                        String.class));
        // the lookup by a field first: given [0] first, models took the first element
        assertThat(e.getMessage()).contains("(a List has no method or key orderId: to pick the element whose orderId"
                                            + " has a given value, use jsonpath: \"$[?(@.orderId == '${header.orderId}')]\""
                                            + " with resultType java.util.Map (the element, or null when none or several"
                                            + " match); [0].orderId reads the first element; or split it)");
    }

    @Test
    public void testAMadeUpMethodOnAListSaysHowToGetToAnElement() {
        exchange.getIn().setBody(List.of(java.util.Map.of("orderId", "ORD-1001")));
        Exception e = assertThrows(Exception.class,
                () -> context.resolveLanguage("simple").createExpression("${body.find(o -> o.orderId == 1)}")
                        .evaluate(exchange, String.class));
        assertThat(e.getMessage()).contains("(a List has no such method: to pick the element whose field has a given"
                                            + " value, use jsonpath");
    }

    @Test
    public void testKeyOfAVariableThatHoldsAFileSaysToUnmarshalIt() {
        // pollEnrich with variableReceive: the variable holds the polled file, not its data
        GenericFile<File> file = new GenericFile<>();
        file.setFile(new File("customers/C-482.json"));
        file.setFileName("C-482.json");
        exchange.setVariable("customer", file);
        Exception e = assertThrows(Exception.class,
                () -> context.resolveLanguage("simple").createExpression("${variable.customer[name]}").evaluate(exchange,
                        String.class));
        assertThat(e.getMessage()).contains("Key: name not found in bean")
                .contains("(the value is the file as read (a GenericFile), not its data: unmarshal it first")
                .contains("unmarshal: {json: {}, variableSend: customer, variableReceive: customer}");
    }

    @Test
    public void testMethodOfAVariableThatHoldsAFileSaysToUnmarshalIt() {
        // what the benchmark wrote (r22): ${variable.customer.name} reads the polled file, not the customer
        GenericFile<File> file = new GenericFile<>();
        file.setFile(new File("customers/C-482.json"));
        file.setFileName("C-482.json");
        exchange.setVariable("customer", file);
        Exception e = assertThrows(Exception.class,
                () -> context.resolveLanguage("simple").createExpression("${variable.customer.name}").evaluate(exchange,
                        String.class));
        assertThat(e.getMessage()).contains("(the value is the file as read (a GenericFile), not its data: unmarshal it"
                                            + " first")
                .contains("unmarshal: {json: {}, variableSend: customer, variableReceive: customer}");
        // what the file has is read as it is
        assertEquals("C-482.json", context.resolveLanguage("simple").createExpression("${variable.customer.fileName}")
                .evaluate(exchange, String.class));
    }

    @Test
    public void testOgnlOnAnObjectSaysNothingAboutTheBody() {
        // a name an object does not have is a wrong name, not a body of the wrong type
        exchange.getIn().setBody(new StringBuilder("x"));
        Exception e = assertThrows(Exception.class,
                () -> context.resolveLanguage("simple").createExpression("${body.qty}").evaluate(exchange, String.class));
        assertThat(e.getMessage()).doesNotContain("the body is");
    }

    @Test
    public void testOgnlDotOnAnEmptyMapSaysItIsEmpty() {
        exchange.getIn().setBody(new java.util.LinkedHashMap<>());
        Exception e = assertThrows(Exception.class,
                () -> context.resolveLanguage("simple").createExpression("${body.orderId}").evaluate(exchange,
                        String.class));
        assertThat(e.getMessage()).contains("(the Map has no key orderId; the body is a Map (LinkedHashMap): it is empty)");
    }

    @Test
    public void testOgnlDotOnAMapWithANullValueAnswersNull() {
        // a key that is there and holds null is a value, not a missing key
        java.util.Map<String, Object> body = new java.util.HashMap<>();
        body.put("sku", null);
        exchange.getIn().setBody(body);
        assertNull(context.resolveLanguage("simple").createExpression("${body.sku}").evaluate(exchange, Object.class),
                "a null value is a map entry: the expression answers null rather than throwing");
    }

    @Test
    public void testAMethodOfAMapStillWins() {
        exchange.getIn().setBody(new java.util.LinkedHashMap<>(java.util.Map.of("size", "not the size")));
        assertEquals("1", context.resolveLanguage("simple").createExpression("${body.size}").evaluate(exchange,
                String.class), "size() is a method of Map, so it still answers before the key");
    }

    @Test
    public void testOgnlDotOnANestedMapReadsTheKey() {
        java.util.Map<String, Object> item = new java.util.LinkedHashMap<>();
        item.put("sku", "CAMEL-MUG");
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("item", item);
        exchange.getIn().setBody(body);
        assertEquals("CAMEL-MUG", context.resolveLanguage("simple").createExpression("${body.item.sku}")
                .evaluate(exchange, String.class));
    }

    @Test
    public void testArithmeticInAFunctionSaysThereIsNone() {
        Exception e = assertThrows(Exception.class,
                () -> context.resolveLanguage("simple").createExpression("${exchangeCounter % 3}"));
        assertThat(e.getMessage()).contains("Unknown function: exchangeCounter % 3")
                .contains("simple has no arithmetic operators")
                .contains("${sum(${header.x},1)}").contains("${header.x}++").contains("groovy");
    }

    private Object evaluate(String text) {
        return context.resolveLanguage("simple").createExpression(text).evaluate(exchange, Object.class);
    }

    private boolean matches(String text) {
        return context.resolveLanguage("simple").createPredicate(text).matches(exchange);
    }

    private void setNumbers() {
        exchange.getIn().setHeader("x", 5);
        exchange.getIn().setHeader("total", 7);
        exchange.setVariable("x", 5);
        exchange.setProperty("x", 5);
        exchange.getIn().setBody(List.of(1, 2, 3));
    }

    /** The hint without a rewrite. It has examples with sum, so the tests of a rewrite must not match it. */
    private static final String GENERAL_HINT = ",1)} adds, ";

    /**
     * CAMEL-28680: these read a header of that name, or dropped the text after the closing parenthesis, and gave a
     * wrong value without an error.
     */
    @Test
    public void testArithmeticInsideTheBracesFails() {
        for (String text : List.of("${header.x * 2}", "${header.x*2}", "${header.x / 2}", "${header.x % 2}", "${header.x ** 2}",
                "${header.x + header.total}", "${header.x+header.total}", "${header.x*${header.total}}",
                "${header.x - ${header.total}}", "${header.x + body}", "${header.x * (1)}", "${header.x + 1L}",
                "${header.x + 'a'}", "${header.x* 2}", "${header.x + 1 + 2}", "${header.x*2+1}", "${header.x * -2}",
                "${header:x * 2}", "${body.size() * 2}", "${sum(1,2) * 2}", "${sum(1,2)/2}", "${sum(1,2)%2}",
                "${sum(1,2) + x}", "${sum(1,2)-header.x}", "${concat('a','b') + 'c'}", "${(header.x + 1) * 2}")) {
            assertThat(expressionError(text)).as(text).contains("simple has no arithmetic operators (+ - * / %)")
                    .contains(GENERAL_HINT).contains("groovy");
        }
        assertThat(predicateError("${header.x * 2} > 5")).contains(GENERAL_HINT);
        // the examples have the function that was written
        assertThat(expressionError("${header.total * 2}")).contains("${sum(${header.total},1)} adds, ")
                .contains("${header.total}++").doesNotContain("header.x");
        assertThat(predicateError("${header.total} * 2 > 5")).contains("${sum(${header.total},1)} adds, ")
                .doesNotContain("header.x");
        // returned 3, so this was true
        assertThat(predicateError("${sum(1,2)-1} > 2")).contains("${sum(${sum(1,2)},-1)}");
    }

    @Test
    public void testArithmeticInsideTheBracesIsRewritten() {
        setNumbers();
        assertInsideRewritten("${header.x + 1}", "${sum(${header.x},1)}", 6);
        assertInsideRewritten("${header.x+1}", "${sum(${header.x},1)}", 6);
        assertInsideRewritten("${header.x+ 1}", "${sum(${header.x},1)}", 6);
        assertInsideRewritten("${header.x - 1}", "${sum(${header.x},-1)}", 4);
        assertInsideRewritten("${header.x -2}", "${sum(${header.x},-2)}", 3);
        assertInsideRewritten("${header.x + -1}", "${sum(${header.x},-1)}", 4);
        assertInsideRewritten("${header.x - -1}", "${sum(${header.x},1)}", 6);
        assertInsideRewritten("${header.x++}", "${header.x}++", 6);
        assertInsideRewritten("${header.x--}", "${header.x}--", 4);
        assertInsideRewritten("${header:x + 1}", "${sum(${header:x},1)}", 6);
        assertInsideRewritten("${in.header.x + 1}", "${sum(${in.header.x},1)}", 6);
        assertInsideRewritten("${variable.x + 1}", "${sum(${variable.x},1)}", 6);
        assertInsideRewritten("${exchangeProperty.x + 1}", "${sum(${exchangeProperty.x},1)}", 6);
        assertInsideRewritten("${header[x] + 1}", "${sum(${header[x]},1)}", 6);
        assertInsideRewritten("${header[x]-1}", "${sum(${header[x]},-1)}", 4);
        assertInsideRewritten("${${header.x} + 1}", "${sum(${header.x},1)}", 6);
        assertInsideRewritten("${sum(1,2) + 1}", "${sum(${sum(1,2)},1)}", 4);
        assertInsideRewritten("${sum(1,2)-1}", "${sum(${sum(1,2)},-1)}", 2);
        assertInsideRewritten("${body.size() - 1}", "${sum(${body.size()},-1)}", 2);
        assertInsideRewritten("${body.size()-1}", "${sum(${body.size()},-1)}", 2);
        exchange.getIn().setBody(5);
        assertInsideRewritten("${body+1}", "${sum(${body},1)}", 6);
        assertInsideRewritten("${body++}", "${body}++", 6);
        assertInsideRewritten("${bodyAs(Integer) + 1}", "${sum(${bodyAs(Integer)},1)}", 6);
    }

    private void assertInsideRewritten(String text, String rewrite, int value) {
        assertThat(expressionError(text)).as(text).contains(rewrite).doesNotContain(GENERAL_HINT);
        assertThat(((Number) evaluate(rewrite)).intValue()).as(rewrite).isEqualTo(value);
    }

    /** The error is given when the expression is created, not by the first message. */
    @Test
    public void testArithmeticInAPartOfAFunctionFails() {
        for (String text : List.of(
                // with other operators
                "${header.total + 1 > 5}", "${header.total + 1 > 5 ? 'a' : 'b'}", "${header.x > 0 ? header.total + 1 : 0}",
                "${header.total == null ? 1 : header.total + 1}",
                "${header.total + 1 ?: 0}", "${int:header.total + 1}", "${header.x > 1 && header.total + 1 > 5}",
                // with a nested function
                "${${header.total} + 1 > 5}", "${header.x > ${header.total} + 1}", "${${header.total} + 1 > 5 ? 'a' : 'b'}",
                "${(${header.total} + 1 > 5 || ${header.x} > 5)}", "${!${header.total} + 1}",
                // in a nested function
                "${uppercase(${header.total + 1})}", "${uppercase('${header.total + 1}')}",
                "${uppercase(\"${header.total + 1}\")}", "${sum(${header.total + 1},2)}",
                "${uppercase(${lowercase(${header.total + 1})})}",
                "${iif(${header.x} > 5,${header.total + 1},0)}", "${${header.x} > 5 ? ${header.total + 1} : 0}",
                "${uppercase(${header.x > 0 ? header.total + 1 : 0})}",
                "${uppercase(${header.x > 0 ? 0 : header.total + 1})}")) {
            assertThat(expressionError(text)).as(text).contains("${sum(${header.total},1)}").doesNotContain(GENERAL_HINT);
        }
    }

    @Test
    public void testArithmeticErrorHasTheLocationOfTheFunction() {
        for (String text : List.of("${header.x + 1}", "${header.x + 1 > 5}", "${header.x > 5 ? header.x + 1 : 0}",
                "${${header.x} + 1 > 5}")) {
            SimpleIllegalSyntaxException e = assertThrows(SimpleIllegalSyntaxException.class,
                    () -> new SimpleExpressionParser(context, "abc def ghi " + text, true, null).parseExpression());
            assertThat(e.getIndex()).as(text).isEqualTo(12);
        }
    }

    @Test
    public void testArithmeticInsideTheBracesNamesTheBrackets() {
        exchange.getIn().setHeader("x + 1", "named");
        assertThat(expressionError("${header.x + 1}")).contains("in brackets: ${header[x + 1]}");
        assertThat(evaluate("${header[x + 1]}")).isEqualTo("named");
        exchange.setVariable("x + 1", "variable");
        assertThat(expressionError("${variable.x + 1}")).contains("in brackets: ${variable[x + 1]}");
        assertThat(evaluate("${variable[x + 1]}")).isEqualTo("variable");
        // headers and variables read a single value too
        assertThat(expressionError("${headers.x + 1}")).contains("in brackets: ${headers[x + 1]}");
        assertThat(evaluate("${headers[x + 1]}")).isEqualTo("named");
        assertThat(expressionError("${variables.x + 1}")).contains("in brackets: ${variables[x + 1]}");
        assertThat(evaluate("${variables[x + 1]}")).isEqualTo("variable");
        assertThat(expressionError("${sum(1,2) + 1}")).doesNotContain("in brackets");
    }

    @Test
    public void testWhatIsNoArithmeticIsKept() {
        setNumbers();
        for (String name : List.of("item-1", "my - name", "a/2", "a - foo.bar", "x + y")) {
            exchange.getIn().setHeader(name, "value of " + name);
            assertThat(evaluate("${header." + name + "}")).isEqualTo("value of " + name);
        }
        exchange.getIn().setHeader("suffix", "1");
        assertThat(evaluate("${header.item-${header.suffix}}")).isEqualTo("value of item-1");
        exchange.getIn().setHeader("Content-Length", 10);
        assertThat(evaluate("${header.Content-Length}")).isEqualTo(10);
        // text, also as a value of a ternary
        assertThat(evaluate("${header.x} + 1")).isEqualTo("5 + 1");
        assertThat(evaluate("${header.x > 0 ? ${header.x} + 1 : 0}")).isEqualTo("5 + 1");
        assertThat(evaluate("${replace('5','a + 1','5')}")).isEqualTo("a + 1");
        // the text after a prefix, also on one side of an operator
        assertThat(evaluate("${header.x > 1 && properties:foo:a + 1 == 'a + 1'}")).isEqualTo(true);
        assertThat(evaluate("${properties:foo:a + 1}")).isEqualTo("a + 1");
        assertThat(evaluate("${date:now - 24h:yyyy}")).isEqualTo(evaluate("${date:now-24h:yyyy}"));
        assertThat(matches("${header.x} == -1")).isFalse();
        assertThat(matches("${header.x} > -1")).isTrue();
        assertThat(evaluate("${${header.x} > -1}")).isEqualTo(true);
        assertThat(evaluate("${header.x > 0 ? -7 : 7}")).isEqualTo(-7);
        assertThat(matches("${header.x}++ > 5")).isTrue();
    }

    /** The check is on what is written, so a value of the message cannot make the expression fail. */
    @Test
    public void testArithmeticInAValueIsKept() {
        exchange.getIn().setHeader("key", "x + 1");
        exchange.getIn().setHeader("x + 1", "named");
        assertEquals("named", evaluate("${header.${header.key}}"));
        exchange.getIn().setHeader("key", "c++");
        exchange.getIn().setHeader("c++", "language");
        assertEquals("language", evaluate("${header.${header.key}}"));
        // also when the value would close the quote and the parenthesis around it
        exchange.getIn().setHeader("key", "a') - b ('c");
        assertEquals("A') - B ('C", evaluate("${uppercase('${header.key}')}"));
        // and text in quotes as a value of a ternary in a nested function
        exchange.getIn().setHeader("x", 5);
        assertEquals("A + 1", evaluate("${uppercase(${header.x > 0 ? 'a + 1' : 'b'})}"));
    }

    @Test
    public void testArithmeticInAPredicateIsRewritten() {
        setNumbers();
        assertPredicateRewritten("${header.total} + 1 > 7", "${sum(${header.total},1)}", "${sum(${header.total},1)} > 7");
        assertPredicateRewritten("${header.total} + 1 > 7", "${header.total}++", "${header.total}++ > 7");
        assertPredicateRewritten("${header.total}+2 > 8", "${sum(${header.total},2)}", "${sum(${header.total},2)} > 8");
        assertPredicateRewritten("${header.total}+ 2 > 8", "${sum(${header.total},2)}", "${sum(${header.total},2)} > 8");
        assertPredicateRewritten("${header.total} +2 > 8", "${sum(${header.total},2)}", "${sum(${header.total},2)} > 8");
        assertPredicateRewritten("${header.total} - 2 < 6", "${sum(${header.total},-2)}", "${sum(${header.total},-2)} < 6");
        assertPredicateRewritten("${header.total} + -2 < 6", "${sum(${header.total},-2)}", "${sum(${header.total},-2)} < 6");
        assertPredicateRewritten("${header.total} -1 < 7", "${header.total}--", "${header.total}-- < 7");
        assertPredicateRewritten("${header.x} + 1.5 > 6", "${sum(${header.x},1.5)}", "${sum(${header.x},1.5)} > 6");
        assertPredicateRewritten("${header.x} + .5 > 5", "${sum(${header.x},.5)}", "${sum(${header.x},.5)} > 5");
        assertPredicateRewritten("(${header.total} + 2) > 8", "${sum(${header.total},2)}", "${sum(${header.total},2)} > 8");
        assertPredicateRewritten("(${header.total}+2) > 8", "${sum(${header.total},2)}", "${sum(${header.total},2)} > 8");
        assertPredicateRewritten("${header.x} < ${header.total} - 1", "${sum(${header.total},-1)}",
                "${header.x} < ${sum(${header.total},-1)}");
        assertPredicateRewritten("${header.x} < ${header.total}-1", "${sum(${header.total},-1)}",
                "${header.x} < ${sum(${header.total},-1)}");
        assertPredicateRewritten("${header.x} < ${header.total}+ 1", "${sum(${header.total},1)}",
                "${header.x} < ${sum(${header.total},1)}");
        assertPredicateRewritten("${header.total} ++ > 7", "${header.total}++", "${header.total}++ > 7");
    }

    private void assertPredicateRewritten(String text, String hint, String rewrite) {
        assertThat(predicateError(text)).as(text).contains(hint).doesNotContain(GENERAL_HINT);
        assertThat(matches(rewrite)).as(rewrite).isTrue();
    }

    @Test
    public void testOtherArithmeticInAPredicate() {
        for (String text : List.of("${header.x} * 2 > 5", "${header.x}*2 > 5", "${header.x} / 2 > 5", "${header.x} % 2 == 0",
                "${header.x} ** 2 > 5", "${header.x} += 1", "${header.x} + ${header.total} > 5",
                "${header.x} +${header.total} > 5", "${header.x} == 5 + 1", "${header.x} > ${header.total}*2",
                "${header.x} < ${header.total}+${header.x}",
                // a rewrite of the first step alone would leave the rest
                "${header.x} + 1 * 2 > 10", "(${header.x} + 1) * 2 > 5")) {
            assertThat(predicateError(text)).as(text).contains(GENERAL_HINT).contains("groovy");
        }
    }

    @Test
    public void testLanguageNameAsAFunctionIsNamed() {
        Exception e = assertThrows(Exception.class,
                () -> context.resolveLanguage("simple").createExpression("${simple}[${date:now:HH:mm}] size ${body.length}"));
        assertThat(e.getMessage()).contains("Unknown function: simple")
                .contains("simple is the language, not a function");
        Exception g = assertThrows(Exception.class,
                () -> context.resolveLanguage("simple").createExpression("${groovy(body.size())}"));
        assertThat(g.getMessage()).contains("groovy is a language, not a simple function").contains("groovy: \"...\"");
    }

    @Test
    public void testOgnlMethodWithoutParentheses() {
        exchange.getIn().setBody("hello");
        Exception e = assertThrows(Exception.class,
                () -> context.resolveLanguage("simple").createExpression("${body.toUpperCase}").evaluate(exchange,
                        String.class));
        assertThat(e.getMessage()).contains("a method call needs parentheses: toUpperCase()");
    }

    @Test
    public void testMissingLanguageNamesTheDependency() {
        // xquery is a built-in language whose jar (camel-saxon, not camel-xquery) is not on the classpath
        Exception e = assertThrows(Exception.class, () -> context.resolveLanguage("xquery"));
        assertThat(e.getMessage()).contains("No language could be found for: xquery")
                .contains("the xquery language is in camel-saxon; add camel-saxon to the classpath)");
    }

    @Test
    public void testUnknownLanguageSaysDidYouMean() {
        Exception e = assertThrows(Exception.class, () -> context.resolveLanguage("simpel"));
        assertThat(e.getMessage()).contains("No language could be found for: simpel")
                .contains("not a built-in Camel language; did you mean 'simple'?");

        e = assertThrows(Exception.class, () -> context.resolveLanguage("cheese"));
        assertThat(e.getMessage()).contains("No language could be found for: cheese")
                .contains("(not a built-in Camel language)").doesNotContain("did you mean");
    }

    @Test
    public void testFileFunctionDoesNotReadAFile() {
        assertThat(expressionError("${file:src/main/resources/input.xml}"))
                .contains("Unknown file language syntax")
                .contains("they do not read a file")
                .contains("poll EIP");
    }

    @Test
    public void testFileFunctionWrittenAnotherWaySaysDidYouMean() {
        // r26 of the local-model benchmark (connect-sftp-transfer step 3): the receipt named like the batch, but .txt
        assertThat(expressionError("${file:noext}.txt"))
                .contains("Unknown file language syntax: noext (did you mean ${file:name.noext}, the file name without"
                          + " its extension? ${file:onlyname.noext} also leaves out its folders. The file: functions"
                          + " describe the file being consumed: ${file:name}, ${file:name.noext}, ${file:onlyname},")
                .doesNotContain("they do not read a file");
        assertThat(expressionError("${file:name:noext}.txt"))
                .contains("Unknown file language syntax: name:noext (did you mean ${file:name.noext}? The file:"
                          + " functions describe");
        // the case, the separators and a letter off
        assertThat(expressionError("${file:onlyName}")).contains("(did you mean ${file:onlyname}?");
        assertThat(expressionError("${file:nameNoExt}")).contains("(did you mean ${file:name.noext}?");
        assertThat(expressionError("${file:absolute_path}")).contains("(did you mean ${file:absolute.path}?");
        assertThat(expressionError("${file:nmae}")).contains("(did you mean ${file:name}?");
        // a name that is no function: the functions there are
        assertThat(expressionError("${file:cheese}"))
                .contains("Unknown file language syntax: cheese (the file: functions describe the file being consumed:")
                .doesNotContain("did you mean").doesNotContain("they do not read a file");
    }

    @Test
    public void testHelpers() {
        assertThat(SimpleSyntaxHints.wordAt("${body} == x", 12)).isEqualTo("x");
        assertThat(SimpleSyntaxHints.wordAt("${body} == 'x' and ${header.y} == 1", 15)).isEqualTo("and");
        assertThat(SimpleSyntaxHints.functionName("header.foo")).isEqualTo("header");
        assertThat(SimpleSyntaxHints.functionName("bodyAs(String)")).isEqualTo("bodyAs");
        assertThat(SimpleSyntaxHints.functionName("in.body")).isEqualTo("in.body");
        assertThat(SimpleSyntaxHints.operatorsOutside("iif(${body} == 'x', 'a', 'b')")).isNull();
        assertThat(SimpleSyntaxHints.operatorsOutside("body == 'x'")).isEqualTo("${body} == 'x'");
    }

    @Test
    public void testOperatorsOfOtherLanguagesSayWhatToWrite() {
        // CAMEL-28481: the operators AI models bring from Groovy, Perl, Python and SQL
        assertThat(predicateError("${header.c} matches 'DK|SE'")).contains("write ${...} regex 'DK|SE'");
        assertThat(predicateError("${header.c} !matches 'DK'")).contains("write ${...} !regex 'DK|SE'");
        assertThat(predicateError("${header.c} not matches 'DK|SE'"))
                .contains("Unknown operator not matches").contains("!regex").contains("!~");
        assertThat(predicateError("${header.c} like 'DK%'")).contains("no like").contains("startsWith 'DK'");
        assertThat(predicateError("${header.c} not like 'DK%'")).contains("!startsWith 'DK'");
        assertThat(predicateError("${header.c} eq 'DK'")).contains("write ==");
        assertThat(predicateError("${header.c} ne 'DK'")).contains("write !=");
        assertThat(predicateError("${header.n} gt 5")).contains("write >");
        assertThat(predicateError("${header.n} le 5")).contains("write <=");
        assertThat(predicateError("${header.n} between 1 and 5")).contains("range '1..5'");
        assertThat(predicateError("${header.c} isNull")).contains("write is null");
    }

    @Test
    public void testOperatorInTheWrongCase() {
        // CAMEL-28481: Python writes startswith; Simple's operators are case sensitive
        assertThat(predicateError("${header.c} startswith 'D'")).contains("case sensitive: write startsWith");
        assertThat(predicateError("${header.c} endswith 'K'")).contains("write endsWith");
        assertThat(predicateError("${header.c} equalsignorecase 'dk'")).contains("write equalsIgnoreCase");
        assertThat(predicateError("${header.c} contains_ignore_case 'dk'")).contains("write containsIgnoreCase");
        assertThat(predicateError("${header.c} IN ('DK')")).contains("write in");
    }

    @Test
    public void testNotBeforeAnOperator() {
        // CAMEL-28481: not before an operator, as Python writes not in, is ! in front of the operator
        assertThat(predicateError("${header.c} not startsWith 'D'")).contains("write !startsWith");
        assertThat(predicateError("${header.c} not equals 'DK'")).contains("write !equals");
        assertThat(predicateError("${header.c} not between 1 and 5")).contains("!range");
        // not before a function is still the negation of a function
        assertThat(predicateError("${header.c} == 'x' not")).contains("negates a function");
    }

    @Test
    public void testValuesOfOtherLanguages() {
        // CAMEL-28481: None, nil, undefined, True, /regex/, {set} and is not null
        assertThat(predicateError("${header.c} == None")).contains("write null").doesNotContain("'None'");
        assertThat(predicateError("${header.c} is None")).contains("write null");
        assertThat(predicateError("${header.c} == nil")).contains("write null");
        assertThat(predicateError("${header.c} != undefined")).contains("write null");
        assertThat(predicateError("${header.c} == True")).contains("write true");
        assertThat(predicateError("${header.c} is not null")).contains("write !is null");
        assertThat(predicateError("${header.c} =~ /DK|SE/")).contains("a regular expression is quoted: write 'DK|SE'");
        assertThat(predicateError("${header.c} in {'DK', 'SE'}")).contains("write ('DK', 'SE') or ['DK', 'SE']");
    }
}
