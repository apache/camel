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
import java.io.FileNotFoundException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;

import org.apache.camel.Exchange;
import org.apache.camel.LanguageTestSupport;
import org.apache.camel.util.InetAddressUtil;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Examples of the "Built-in Functions" page of the Simple language (simple-functions.adoc), each with the result that
 * the page gives for it. A failure here means that the page and the language no longer agree: fix the one that is
 * wrong.
 * <p/>
 * Only functions of camel-core are here. The functions that need another JAR (jq, jsonpath, xpath, attachments, base64,
 * HTML, A2A, semantic) are tested in their own modules. The functions about the route and the exchange (such as
 * routeId, stepId, messageHistory, originalBody and logExchange) are left out, as they need a running route: see
 * {@link SimpleTest} and {@link SimpleMessageHistoryTest}. Examples that do not work today are in
 * {@link SimpleKnownIssuesTest}.
 */
public class SimpleFunctionsDocTest extends LanguageTestSupport {

    private static final long HOUR = 60 * 60 * 1000L;

    @Override
    protected String getLanguageName() {
        return "simple";
    }

    // ---- Find a Function ----

    @Test
    public void testFindTheMessage() {
        exchange.getIn().setHeader("id", 42);
        exchange.setVariable("total", 7);
        exchange.setProperty("source", "web");

        assertExpression("${body}", "<hello id='m123'>world!</hello>");
        assertExpression("${header.id}", 42);
        assertExpression("${variable.total}", 7);
        assertExpression("${exchangeProperty.source}", "web");
        assertExpression("${header.nick ?: 'none'}", "none");
        assertExpression("${header.id > 40 ? 'big' : 'small'}", "big");
        assertExpression("${isEmpty(${header.x})}", true);

        exchange.getIn().setBody(Map.of("name", "Camel"));
        assertExpression("${body.name}", "Camel");

        exchange.getIn().setBody(List.of("a", "b", "c"));
        assertExpression("${body[0]}", "a");
        assertExpression("${body[last]}", "c");

        exchange.getIn().setBody("42");
        assertThat(evaluate("${bodyAs(int)}")).isEqualTo(42);
    }

    @Test
    public void testFindText() {
        exchange.getIn().setBody("  hello  ");
        assertExpression("${trim()}", "hello");
        // without an argument for the value, a function works on the message body
        assertExpression("${trim(${body})}", "hello");

        exchange.getIn().setBody("hello World");
        assertExpression("${uppercase()}", "HELLO WORLD");
        assertExpression("${lowercase()}", "hello world");
        assertExpression("${capitalize()}", "Hello World");

        exchange.getIn().setBody("2026-12-30");
        assertExpression("${replace(-,/)}", "2026/12/30");

        exchange.getIn().setBody("key:value");
        assertExpression("${substringBefore(:)}", "key");
        assertExpression("${substringAfter(:)}", "value");

        exchange.getIn().setBody("a[b]c");
        assertExpression("${substringBetween([,])}", "b");

        exchange.getIn().setBody("Hello World");
        assertExpression("${substring(3)}", "lo World");
        assertExpression("${substring(0,3)}", "Hello Wo");
        assertExpression("${contains(world)}", true);

        exchange.getIn().setHeader("id", 42);
        exchange.getIn().setBody("x");
        assertExpression("${concat(${header.id},${body},-)}", "42-x");

        exchange.getIn().setBody("42");
        assertExpression("${pad(${body},-5,0)}", "00042");

        assertExpression("${escape(xml,'a<b')}", "a&lt;b");
    }

    @Test
    public void testFindListsAndMaps() {
        exchange.getIn().setBody("a;b;c");
        assertThat(evaluate("${split(;)}", String[].class)).containsExactly("a", "b", "c");

        exchange.getIn().setBody(List.of("a", "b", "c"));
        assertExpression("${join(;)}", "a;b;c");
        assertExpression("${size()}", 3);

        exchange.getIn().setBody(List.of("b", "a", "c"));
        assertExpression("${sort()}", "[a, b, c]");
        assertExpression("${distinct(a,b,a)}", "[a, b]");

        exchange.getIn().setBody(List.of("ab", "cd", "ac"));
        assertExpression("${filter(${body},${contains(a)})}", "[ab, ac]");

        exchange.getIn().setBody(List.of("ab", "cd"));
        assertExpression("${forEach(${body},${uppercase()})}", "[AB, CD]");

        assertExpression("${list(a,b)}", "[a, b]");
        assertExpression("${map(id,42,name,Camel)}", "{id=42, name=Camel}");
    }

    @Test
    public void testFindNumbersAndDates() {
        exchange.getIn().setHeader("id", 42);
        assertExpression("${sum(${header.id},8)}", "50");
        assertExpression("${max(4,9,2)}", "9");
        assertExpression("${average(1,2,6)}", "3");
        assertExpression("${round(3.14159,2)}", "3.14");
        for (int i = 0; i < 50; i++) {
            assertThat(evaluate("${random(1,10)}", Integer.class)).isBetween(1, 9);
        }

        assertDate("${date:now:yyyy-MM-dd}", "yyyy-MM-dd", null, 0);
        assertDate("${date:now+7d:yyyy-MM-dd}", "yyyy-MM-dd", null, 7 * 24 * HOUR);
        assertDate("${date:now-1d:yyyy-MM-dd}", "yyyy-MM-dd", null, -24 * HOUR);
        assertDate("${date-with-timezone:now:UTC:HH:mm}", "HH:mm", "UTC", 0);
    }

    @Test
    public void testFindJsonAndOther() throws Exception {
        exchange.getIn().setBody("{\"name\": \"Camel\"}");
        assertExpression("${simpleJsonpath(name)}", "Camel");

        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", "Camel");
        exchange.getIn().setBody(map);
        assertExpression("${toJson(${body})}", "{\"name\":\"Camel\"}");

        assertThat(UUID.fromString(evaluate("${uuid(random)}", String.class)).version()).isEqualTo(4);

        exchange.getIn().setBody("hello");
        assertExpression("${hash(${body})}", hash("SHA-256", "hello"));

        assertThat(evaluate("${env.PATH}")).isEqualTo(System.getenv("PATH"));
        assertExpression("${properties:timeout:30}", "30");

        exchange.getIn().setBody("  abc  ");
        assertExpression("${trim()} ~> ${uppercase()}", "ABC");
    }

    // ---- Built-in Simple Functions: the arguments ----

    @Test
    public void testFunctionArguments() {
        exchange.getIn().setBody("custID=1");
        assertExpression("${replace('custID','customerId')}", "customerId=1");

        // a comma inside a nested function does not separate the arguments
        exchange.getIn().setHeader("name", "Camel");
        assertExpression("${header.name.substring(1,3)}", "am");
        assertExpression("${concat(${header.name.substring(1,3)},x)}", "amx");

        // an argument left out stays in its place, and means the default: the empty text for the to of replace
        assertExpression("${replace(a,,${header.name})}", "Cmel");
        // '' is the empty text
        assertExpression("${replace(a,'',${header.name})}", "Cmel");

        // an empty value is no value
        assertExpression("${sum(1,,2)}", "3");
        assertExpression("${list(a,,b)}", "[a, b]");
    }

    // ---- Inlined Result Type Function ----

    @Test
    public void testInlinedResultType() {
        exchange.getIn().setHeader("age", "42");
        exchange.getIn().setHeader("flag", "true");

        assertThat(evaluate("${header.age}")).isEqualTo("42");
        assertThat(evaluate("${int:header.age}")).isEqualTo(42);
        assertThat(evaluate("${integer:header.age}")).isEqualTo(42);
        assertThat(evaluate("${long:header.age}")).isEqualTo(42L);
        assertThat(evaluate("${boolean:header.flag}")).isEqualTo(Boolean.TRUE);
        // the bar header is the number 123
        assertThat(evaluate("${string:header.bar}")).isEqualTo("123");

        // any other type: chain to convertTo
        exchange.getIn().setHeader("price", "12.50");
        assertThat(evaluate("${header.price} ~> ${convertTo(java.math.BigDecimal)}")).isEqualTo(new BigDecimal("12.50"));
    }

    // ---- Core Camel Functions ----

    @Test
    public void testBodyFunctions() {
        exchange.getIn().setBody(42);
        assertThat(evaluate("${bodyAs(String)}")).isEqualTo("42");
        assertThat(evaluate("${mandatoryBodyAs(Integer)}")).isEqualTo(42);
        assertThat(evaluate("${bodyType}")).isEqualTo(Integer.class);

        exchange.getIn().setBody("Hello");
        assertThat(evaluate("${bodyType}")).isEqualTo(String.class);

        exchange.getIn().setBody("one" + LS + "two" + LS + "three");
        assertExpression("${bodyOneLine}", "onetwothree");

        exchange.getIn().setBody("42");
        assertThat(evaluate("${convertTo(int)}")).isEqualTo(42);
        assertThat(evaluate("${convertTo(byte[])}")).isEqualTo("42".getBytes(StandardCharsets.UTF_8));
        assertThat(evaluate("${convertTo(${header.bar},String)}")).isEqualTo("123");
        assertThat(evaluate("${convertTo(${body},String)}")).isEqualTo("42");

        exchange.getIn().setBody(null);
        assertThat(evaluate("${bodyAs(String)}")).isNull();
        assertThatThrownBy(() -> evaluate("${mandatoryBodyAs(Integer)}"))
                .hasStackTraceContaining("InvalidPayloadException");
    }

    @Test
    public void testTypeIsAClassNameWithoutDotClass() {
        exchange.getIn().setBody("42");
        // short names are known for String, the primitive types and their wrappers
        assertThat(evaluate("${bodyAs(Integer)}")).isEqualTo(42);
        assertThat(evaluate("${bodyAs(int)}")).isEqualTo(42);
        assertThat(evaluate("${bodyAs(java.math.BigDecimal)}")).isEqualTo(new BigDecimal("42"));

        assertThatThrownBy(() -> evaluate("${bodyAs(Payload.class)}"))
                .hasStackTraceContaining("ClassNotFoundException");
    }

    @Test
    public void testHeaderAsAndVariableAs() {
        exchange.getIn().setHeader("num", "42");
        assertThat(evaluate("${headerAs(num,Integer)}")).isEqualTo(42);

        exchange.setVariable("num", "99");
        assertThat(evaluate("${variableAs(num,Integer)}")).isEqualTo(99);
    }

    @Test
    public void testExchangePropertyNotations() {
        exchange.setProperty("color", "blue");
        assertExpression("${exchangeProperty.color}", "blue");
        assertExpression("${exchangeProperty:color}", "blue");
        assertExpression("${exchangeProperty[color]}", "blue");
        assertThat(evaluate("${exchangeProperty.missing}")).isNull();
    }

    @Test
    public void testSetHeaderAndSetVariable() {
        exchange.getIn().setBody("7");

        assertThat(evaluate("${setHeader(foo,${body})}")).isNull();
        assertThat(exchange.getIn().getHeader("foo")).isEqualTo("7");

        evaluate("${setHeader(bar,int,${body})}");
        assertThat(exchange.getIn().getHeader("bar")).isEqualTo(7);

        // setting a header to null removes it
        evaluate("${setHeader(bar,${null})}");
        assertThat(exchange.getIn().getHeaders()).doesNotContainKey("bar");
        evaluate("${setHeader(foo,${null})}");
        assertThat(exchange.getIn().getHeaders()).doesNotContainKey("foo");

        exchange.getIn().setBody("Hello");
        assertThat(evaluate("${setVariable(count,${body.length})}")).isNull();
        assertThat(evaluate("${variable.count}")).isEqualTo(5);
        evaluate("${setVariable(count,String,${body.length})}");
        assertThat(exchange.getVariable("count")).isEqualTo("5");
    }

    @Test
    public void testVal() {
        assertThat(evaluate("${val(abc)}")).isEqualTo("abc");
        assertThat(evaluate("${val('abc')}")).isEqualTo("abc");

        exchange.getIn().setBody("now");
        assertThat(evaluate("${val(${body})}")).isEqualTo("now");
    }

    @Test
    public void testKindOfType() {
        assertExpression("${kindOfType('Hello')}", "string");
        // the bar header is the number 123
        assertExpression("${kindOfType(${header.bar})}", "number");
        assertExpression("${kindOfType(${header.missing})}", "null");
        assertExpression("${kindOfType(${null})}", "null");

        exchange.getIn().setBody(true);
        assertExpression("${kindOfType()}", "boolean");

        exchange.getIn().setBody(List.of(1, 2));
        assertExpression("${kindOfType()}", "array");

        exchange.getIn().setBody(Map.of("a", 1));
        assertExpression("${kindOfType()}", "object");
    }

    @Test
    public void testLength() {
        assertExpression("${length('Hello World')}", 11);

        exchange.getIn().setBody("Hello");
        assertExpression("${length()}", 5);

        // bytes, not characters
        exchange.getIn().setBody("\u00e6\u00f8\u00e5");
        assertExpression("${length()}", 6);
    }

    @Test
    public void testThrowException() {
        assertThatThrownBy(() -> evaluate("${throwException('Invalid order')}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid order");

        assertThatThrownBy(() -> evaluate("${throwException('Not found',java.io.FileNotFoundException)}"))
                .hasCauseInstanceOf(FileNotFoundException.class)
                .hasRootCauseMessage("Not found");
    }

    @Test
    public void testException() {
        assertThat(evaluate("${exception}")).isNull();
        assertThat(evaluate("${exception.message}")).isNull();

        exchange.setException(new IllegalStateException("boom"));
        assertExpression("${exception.message}", "boom");
        assertExpression("Failed: ${exception.message}", "Failed: boom");
        assertThat(evaluate("${exception.stacktrace}", String.class))
                .startsWith("java.lang.IllegalStateException: boom")
                .contains("\tat ");
    }

    @Test
    public void testProperties() {
        context.getPropertiesComponent().addInitialProperty("myApp.greeting", "Hi");

        assertExpression("${properties:myApp.greeting}", "Hi");
        assertExpression("${properties:myApp.greeting:Hello}", "Hi");
        assertExpression("${properties:myApp.other:Hello}", "Hello");
        assertExpression("${propertiesExist:myApp.greeting}", true);
        assertExpression("${propertiesExist:myApp.other}", false);
        // negated by prefixing the key with !
        assertExpression("${propertiesExist:!myApp.other}", true);
    }

    @Test
    public void testIdsAndHeaders() {
        assertExpression("${exchangeId}", exchange.getExchangeId());
        assertExpression("${id}", exchange.getIn().getMessageId());
        assertExpression("${camelId}", context.getName());

        assertThat(evaluate("${headers}")).isEqualTo(Map.of("foo", "abc", "bar", 123));
        assertExpression("${headers.size}", 2);
        assertExpression("${variables.size}", 1);

        // the message has no timestamp
        assertExpression("${messageTimestamp}", 0L);
    }

    // ---- Array & List Functions ----

    @Test
    public void testCollate() {
        exchange.getIn().setBody(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9));

        Iterator<?> it = evaluate("${collate(2)}", Iterator.class);
        List<Object> groups = new ArrayList<>();
        it.forEachRemaining(groups::add);
        assertThat(groups).containsExactly(List.of(1, 2), List.of(3, 4), List.of(5, 6), List.of(7, 8), List.of(9));
    }

    @Test
    public void testDistinctListMapReverseShuffle() {
        assertThat(evaluate("${distinct('Z','X','Z','A','B','A','C','D','B','E')}", Set.class))
                .containsExactly("Z", "X", "A", "B", "C", "D", "E");

        exchange.getIn().setBody(List.of("b", "a", "b"));
        assertThat(evaluate("${distinct()}", Set.class)).containsExactly("b", "a");

        exchange.getIn().setBody("4");
        assertThat(evaluate("${list(1,2,3,${body})}", List.class)).hasSize(4);
        assertExpression("${list(1,2,3,${body})}", "[1, 2, 3, 4]");

        assertThat(evaluate("${map(1,a,2,b,3,c)}")).isInstanceOf(LinkedHashMap.class);
        assertExpression("${map(1,a,2,b,3,c)}", "{1=a, 2=b, 3=c}");

        assertExpression("${reverse(1,2,3,4,5)}", "[5, 4, 3, 2, 1]");

        assertThat(evaluate("${shuffle(1,2,3,4,5)}", List.class)).hasSize(5);
        assertThat(evaluate("${shuffle(1,2,3,4,5)} ~> ${sort()}", String.class)).isEqualTo("[1, 2, 3, 4, 5]");
    }

    @Test
    public void testForEachAndFilter() {
        exchange.getIn().setBody("Camel,World,Cheese");
        assertThat(evaluate("${forEach(${body},'Hello ${body}')}", List.class))
                .containsExactly("Hello Camel", "Hello World", "Hello Cheese");

        exchange.getIn().setBody("Camel,Dog,Cheese");
        assertThat(evaluate("${filter(${body},${length() > 4})}", List.class)).containsExactly("Camel", "Cheese");
        assertThat(evaluate("${filter(${body},${contains(dog)})}", List.class)).containsExactly("Dog");
    }

    @Test
    public void testListAddAndListRemove() {
        List<Object> body = new ArrayList<>(List.of("a", "b", "c"));
        exchange.getIn().setBody(body);

        evaluate("${listAdd('Hello')}");
        assertThat(body).containsExactly("a", "b", "c", "Hello");
        evaluate("${listRemove('Hello')}");
        assertThat(body).containsExactly("a", "b", "c");
        evaluate("${listRemove(0)}");
        assertThat(body).containsExactly("b", "c");
        evaluate("${listRemove(last)}");
        assertThat(body).containsExactly("b");

        List<Object> myVar = new ArrayList<>();
        exchange.setVariable("myVar", myVar);
        evaluate("${listAdd(${variable.myVar},'Hello')}");
        assertThat(myVar).containsExactly("Hello");
        assertThat(body).containsExactly("b");
    }

    @Test
    public void testMapAddAndMapRemove() {
        Map<String, Object> body = new LinkedHashMap<>();
        exchange.getIn().setBody(body);

        evaluate("${mapAdd('country','DK')}");
        assertThat(body).containsExactly(Map.entry("country", "DK"));
        evaluate("${mapRemove('country')}");
        assertThat(body).isEmpty();

        Map<String, Object> myVar = new LinkedHashMap<>();
        exchange.setVariable("myVar", myVar);
        evaluate("${mapAdd(${variable.myVar},'country','DK')}");
        assertThat(myVar).containsExactly(Map.entry("country", "DK"));
        assertThat(body).isEmpty();
    }

    @Test
    public void testSize() {
        exchange.getIn().setBody(List.of(1, 2, 3, 4, 5, 6, 7));
        assertExpression("${size()}", 7);

        exchange.getIn().setBody(new String[] { "a", "b" });
        assertExpression("${size()}", 2);

        exchange.getIn().setBody(new ByteArrayInputStream("abc".getBytes(StandardCharsets.UTF_8)));
        assertExpression("${size()}", 1);

        exchange.getIn().setBody(null);
        assertExpression("${size()}", 0);

        // for String payloads then 1 is always returned
        assertExpression("${size('Hello World')}", 1);
    }

    @Test
    public void testSkip() {
        exchange.getIn().setBody(List.of("a", "b", "c"));
        assertThat(evaluate("${skip(1)}", Iterator.class)).toIterable().containsExactly("b", "c");

        exchange.getIn().setBody(new String[] { "a", "b", "c" });
        assertThat(evaluate("${skip(2)}", Iterator.class)).toIterable().containsExactly("c");

        // a String body is split on commas, not on lines
        exchange.getIn().setBody("a,b\nc,d");
        assertThat(evaluate("${skip(1)}", Iterator.class)).toIterable().containsExactly("b\nc", "d");
    }

    @Test
    public void testSplit() {
        exchange.getIn().setBody("a:b:c");
        assertThat(evaluate("${split(:)}", String[].class)).containsExactly("a", "b", "c");

        // the separator is comma by default
        exchange.getIn().setBody("a,b,c");
        assertThat(evaluate("${split()}", String[].class)).containsExactly("a", "b", "c");

        exchange.getIn().setHeader("csv", "1-2-3");
        assertThat(evaluate("${split(${header.csv},-)}", String[].class)).containsExactly("1", "2", "3");

        // the new-line character is escaped
        exchange.getIn().setBody("id,name\n1,Camel\n2,Donkey");
        assertThat(evaluate("${split(\\n)}", String[].class)).containsExactly("id,name", "1,Camel", "2,Donkey");
    }

    @Test
    public void testSort() {
        exchange.getIn().setBody(List.of("b", "a", "c"));
        assertThat(evaluate("${sort()}", List.class)).containsExactly("a", "b", "c");
        assertThat(evaluate("${sort(true)}", List.class)).containsExactly("c", "b", "a");
    }

    @Test
    public void testNewEmpty() {
        assertThat(evaluate("${newEmpty(list)}")).isInstanceOf(ArrayList.class).isEqualTo(List.of());
        assertThat(evaluate("${newEmpty(map)}")).isInstanceOf(LinkedHashMap.class).isEqualTo(Map.of());
        assertThat(evaluate("${newEmpty(set)}")).isInstanceOf(LinkedHashSet.class).isEqualTo(Set.of());
        assertThat(evaluate("${newEmpty(string)}")).isEqualTo("");
    }

    // ---- Boolean & Condition Functions ----

    @Test
    public void testContains() {
        exchange.getIn().setBody("Hello big World");
        assertExpression("${contains(world)}", true);
        assertExpression("${contains(camel)}", false);
        assertExpression("${contains(${header.foo},B)}", true);
    }

    @Test
    public void testIif() {
        exchange.getIn().setBody("the body");
        exchange.getIn().setHeader("foo", 5);
        assertExpression("${iif(${header.foo} > 0,'positive','negative')}", "positive");
        assertExpression("${iif(${header.foo} > 0,${body},${null})}", "the body");

        exchange.getIn().setHeader("foo", -5);
        assertExpression("${iif(${header.foo} > 0,'positive','negative')}", "negative");
        assertThat(evaluate("${iif(${header.foo} > 0,${body},${null})}")).isNull();
    }

    @Test
    public void testIsEmpty() {
        for (Object empty : new Object[] { null, "", new ArrayList<>(), new LinkedHashMap<>(), new String[0] }) {
            exchange.getIn().setBody(empty);
            assertThat(evaluate("${isEmpty()}", Boolean.class)).as("body %s", empty).isTrue();
        }
        // for any other values then false is returned
        for (Object other : new Object[] { "a", 0, false, List.of(1), Map.of("a", 1), new String[] { "a" } }) {
            exchange.getIn().setBody(other);
            assertThat(evaluate("${isEmpty()}", Boolean.class)).as("body %s", other).isFalse();
        }
        assertExpression("${isEmpty(${header.missing})}", true);
        assertExpression("${isEmpty(${header.foo})}", false);
    }

    @Test
    public void testIsAlphaAndIsNumeric() {
        // false, because there is a whitespace
        assertExpression("${isAlpha('Hello World')}", false);
        assertExpression("${isAlpha('HelloWorld')}", true);
        assertExpression("${isAlpha('Hello2')}", false);

        assertExpression("${isAlphaNumeric('Hello2')}", true);
        assertExpression("${isAlphaNumeric('Hello 2')}", false);

        assertExpression("${isNumeric('123')}", true);
        assertExpression("${isNumeric('12a')}", false);

        exchange.getIn().setBody("abc");
        assertExpression("${isAlpha()}", true);
        assertExpression("${isAlphaNumeric()}", true);
        assertExpression("${isNumeric()}", false);
    }

    @Test
    public void testNot() {
        exchange.getIn().setBody("");
        assertExpression("${not()}", true);

        exchange.getIn().setBody("Hello");
        assertExpression("${not()}", false);
        assertExpression("${not(${body} == 'Hello')}", false);

        exchange.getIn().setBody("Bye");
        assertExpression("${not(${body} == 'Hello')}", true);
    }

    @Test
    public void testAssert() {
        exchange.getIn().setBody("Hello");
        assertThat(evaluate("${assert(${body} == 'Hello', 'Must be Hello')}")).isNull();

        exchange.getIn().setBody("Bye");
        assertThatThrownBy(() -> evaluate("${assert(${body} == 'Hello', 'Must be Hello')}"))
                .isInstanceOf(SimpleAssertionException.class)
                .hasMessage("Must be Hello");
    }

    // ---- Date & Time Functions ----

    @Test
    public void testDateNowAndMillis() {
        long before = System.currentTimeMillis();
        Object now = evaluate("${date:now}");
        Object millis = evaluate("${date:millis}");
        Date later = evaluate("${date:now+1h30m-100}", Date.class);
        long after = System.currentTimeMillis();

        assertThat(now).isInstanceOf(Date.class);
        assertThat(((Date) now).getTime()).isBetween(before, after);
        assertThat(millis).isInstanceOf(Long.class);
        assertThat((Long) millis).isBetween(before, after);

        long offset = HOUR + HOUR / 2 - 100;
        assertThat(later.getTime()).isBetween(before + offset, after + offset);

        assertDate("${date:now:hh:mm:ss}", "hh:mm:ss", null, 0);
        assertDate("${date:now+8h:hh:mm:ss}", "hh:mm:ss", null, 8 * HOUR);
    }

    @Test
    public void testDateFromHeaderVariableAndProperty() {
        Date birthday = new Date(1_000_000_000_000L);
        exchange.getIn().setHeader("birthday", birthday);
        exchange.setVariable("birthday", birthday);
        exchange.setProperty("birthday", birthday);
        // a long with the millis
        exchange.getIn().setHeader("millis", birthday.getTime());

        assertThat(evaluate("${date:header.birthday}")).isEqualTo(birthday);
        assertExpression("${date:header.birthday:yyyyMMdd}", format("yyyyMMdd", null, birthday.getTime()));
        assertExpression("${date:header.millis:yyyyMMdd}", format("yyyyMMdd", null, birthday.getTime()));
        assertExpression("${date:variable.birthday:yyyyMMdd}", format("yyyyMMdd", null, birthday.getTime()));
        assertExpression("${date:exchangeProperty.birthday:yyyyMMdd}", format("yyyyMMdd", null, birthday.getTime()));

        assertExpression("${date:header.birthday+24h:yyyyMMdd}",
                format("yyyyMMdd", null, birthday.getTime() + 24 * HOUR));
        assertExpression("${date:header.birthday-10s:yyyy-MM-dd'T'HH:mm:ss:SSS}",
                format("yyyy-MM-dd'T'HH:mm:ss:SSS", null, birthday.getTime() - 10_000));

        // 2001-09-09 01:46:40 in UTC
        assertExpression("${date-with-timezone:header.birthday:GMT+8:yyyy-MM-dd'T'HH:mm:ss:SSS}",
                "2001-09-09T09:46:40:000");
    }

    @Test
    public void testDateExchangeCreated() {
        assertExpression("${date:exchangeCreated:hh:mm:ss a}",
                format("hh:mm:ss a", null, exchange.getClock().getCreated()));
    }

    @Test
    public void testDateDoesNotParseText() {
        exchange.getIn().setHeader("day", "2024-05-01");
        assertThatThrownBy(() -> evaluate("${date:header.day:yyyyMMdd}"))
                .hasStackTraceContaining("Cannot find Date/long object");
    }

    // ---- Math & Numeric Functions ----

    @Test
    public void testMathResultTypes() {
        // a result with decimals is a BigDecimal, and a whole number is a Long
        assertThat(evaluate("${sum(12.5,20.0)}")).isEqualTo(new BigDecimal("32.5"));
        assertThat(evaluate("${sum(12.5,7.5)}")).isEqualTo(20L);

        // a null or empty value is left out, and a function without any value returns null
        assertThat(evaluate("${sum(${header.missing},4)}")).isEqualTo(4L);
        assertThat(evaluate("${sum(${header.missing})}")).isNull();
        assertThat(evaluate("${max(${header.missing})}")).isNull();
    }

    @Test
    public void testMathNotANumber() {
        // the error names the function and the argument
        assertThatThrownBy(() -> evaluate("${sum(1,abc)}"))
                .hasStackTraceContaining("sum")
                .hasStackTraceContaining("abc");

        // not a calculation: Simple has no arithmetic operators
        assertThatThrownBy(() -> evaluate("${round(3 * 12.5, 2)}"))
                .hasStackTraceContaining("round")
                .hasStackTraceContaining("3 * 12.5");
    }

    @Test
    public void testAbsCeilFloorRound() {
        assertExpression("${abs(-5)}", "5");
        assertExpression("${abs(5)}", "5");
        assertExpression("${abs(-1.5)}", "1.5");

        assertExpression("${ceil(5.7)}", 6L);
        assertExpression("${ceil(5.1)}", 6L);
        assertExpression("${floor(5.7)}", 5L);
        assertExpression("${floor(5.1)}", 5L);

        assertExpression("${round(5.5)}", 6L);
        assertExpression("${round(5.4)}", 5L);
        assertExpression("${round(-5.5)}", -6L);
        assertExpression("${round(0.19288491928237286,4)}", "0.1929");
        assertExpression("${round(1.4072709914313566E-8,4)}", "0.0000");

        // an empty first argument is the message body
        exchange.getIn().setBody("3.14159");
        assertExpression("${round(,2)}", "3.14");
        assertExpression("${round()}", 3L);
    }

    @Test
    public void testAverageMaxMinSum() {
        exchange.getIn().setBody(List.of(10, 20, 30));
        assertExpression("${average()}", "20");
        assertExpression("${sum()}", "60");
        assertExpression("${average(1,2)}", "1.5");

        exchange.getIn().setBody(List.of(10, 5, 30, 15));
        assertExpression("${max()}", "30");
        assertExpression("${min()}", "5");

        exchange.getIn().setBody(5);
        assertExpression("${sum(${body},2)}", "7");
        assertExpression("${sum(${body},-2)}", "3");
    }

    @Test
    public void testRandomAndRange() {
        for (int i = 0; i < 50; i++) {
            assertThat(evaluate("${random(10)}", Integer.class)).isBetween(0, 9);
            assertThat(evaluate("${random(18,50)}", Integer.class)).isBetween(18, 49);
        }

        assertThat(evaluate("${range(10)}", List.class)).containsExactly(0, 1, 2, 3, 4, 5, 6, 7, 8, 9);
        assertThat(evaluate("${range(1,10)}", List.class)).containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9);
    }

    // ---- Other Functions ----

    @Test
    public void testHash() throws Exception {
        exchange.getIn().setBody("hello");
        exchange.getIn().setHeader("apiKey", "secret");

        assertExpression("${hash()}", "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824");
        assertExpression("${hash(${body},SHA3-256)}", hash("SHA3-256", "hello"));
        assertExpression("${hash(${header.apiKey})}", hash("SHA-256", "secret"));
        // an argument left out is the default: the message body, and SHA-256
        assertExpression("${hash(,SHA3-256)}", hash("SHA3-256", "hello"));
    }

    @Test
    public void testEnvNullAndThread() {
        assertThat(evaluate("${env.PATH}")).isEqualTo(System.getenv("PATH"));
        // sysenv is an alias for env
        assertThat(evaluate("${sysenv.PATH}")).isEqualTo(System.getenv("PATH"));

        assertThat(evaluate("${null}")).isNull();

        assertExpression("${threadId}", String.valueOf(Thread.currentThread().threadId()));
        assertExpression("${threadName}", Thread.currentThread().getName());
        assertExpression("${hostname}", InetAddressUtil.getLocalHostNameSafe());
    }

    @Test
    public void testRefTypeAndLoad() {
        Object bean = new Object();
        context.getRegistry().bind("myBean", bean);
        assertThat(evaluate("${ref:myBean}")).isSameAs(bean);

        assertExpression("${type:org.apache.camel.Exchange.FILE_NAME}", Exchange.FILE_NAME);

        // the content of a file on the classpath, as it is: the function in it is not evaluated
        assertExpression("${load(mysimple.txt)}", "The name is ${body}");
    }

    @Test
    public void testUuid() {
        assertThat(evaluate("${uuid}", String.class)).matches("[0-9A-F]+-[0-9]{16}");
        assertThat(evaluate("${uuid(classic)}", String.class)).startsWith("ID-");
        assertThat(evaluate("${uuid(short)}", String.class)).matches("[0-9A-Z]+-[0-9]{10}");
        assertThat(UUID.fromString(evaluate("${uuid(random)}", String.class)).version()).isEqualTo(4);
        // every call gives another id
        assertThat(evaluate("${uuid}")).isNotEqualTo(evaluate("${uuid}"));
    }

    // ---- String Functions ----

    @Test
    public void testCapitalizeAndCase() {
        assertExpression("${capitalize('hello world')}", "Hello World");
        assertExpression("${lowercase('Hello World')}", "hello world");
        assertExpression("${uppercase('Hello World')}", "HELLO WORLD");

        exchange.getIn().setBody("HELLO");
        assertExpression("${lowercase()}", "hello");
    }

    @Test
    public void testConcat() {
        exchange.getIn().setBody("World");
        assertExpression("${concat('Hello ',${body})}", "Hello World");
        assertExpression("${concat('Hello',${body},' ')}", "Hello World");
    }

    @Test
    public void testJoin() {
        exchange.getIn().setBody(List.of("A", "B", "C"));
        assertExpression("${join()}", "A,B,C");
        assertExpression("${join(;)}", "A;B;C");
        assertExpression("${join(&,id=)}", "id=A&id=B&id=C");
        // the white space around the prefix is not part of it
        assertExpression("${join(&, id=)}", "id=A&id=B&id=C");
        // an unquoted separator is kept as written
        assertExpression("${join(; )}", "A; B; C");
        // a quoted one is the text inside its quotes
        assertExpression("${join('')}", "ABC");
        // an empty separator is the default
        assertExpression("${join(,id=)}", "id=A,id=B,id=C");

        exchange.getIn().setHeader("ids", List.of(1, 2, 3));
        assertExpression("${join('&','id=','${header.ids}')}", "id=1&id=2&id=3");
    }

    @Test
    public void testEscape() {
        assertExpression("${escape(html, 'Tom & Jerry')}", "Tom &amp; Jerry");
        assertExpression("${escape(url, 'Camel in Action')}", "Camel%20in%20Action");

        exchange.getIn().setHeader("title", "<a href=\"x\">Tom's & Jerry</a>");
        assertExpression("${escape(xml, ${header.title})}",
                "&lt;a href=&quot;x&quot;&gt;Tom&apos;s &amp; Jerry&lt;/a&gt;");

        exchange.getIn().setBody("say \"hi\"\tto C:\\camel\n");
        assertExpression("${escape(json, ${body})}", "say \\\"hi\\\"\\tto C:\\\\camel\\n");

        exchange.getIn().setHeader("name", "O'Brien");
        assertExpression("${escape(sql, ${header.name})}", "O''Brien");

        exchange.getIn().setBody("Monday & Tuesday");
        assertExpression("${escape(html)}", "Monday &amp; Tuesday");
        // the kind is case-insensitive
        assertExpression("${escape(HTML)}", "Monday &amp; Tuesday");
    }

    @Test
    public void testEscapeJavaScript() {
        // as json, and also single quotes and </
        exchange.getIn().setHeader("msg", "it's \"x\"</script>");
        String js = evaluate("${escape(js, ${header.msg})}", String.class);
        assertThat(js).startsWith("it\\'s \\\"x\\\"").doesNotContain("</");
        // javascript can be used instead of js
        assertExpression("${escape(javascript, ${header.msg})}", js);
        // and the inverse gives the value back
        exchange.getIn().setHeader("escaped", js);
        assertExpression("${unescape(js, ${header.escaped})}", "it's \"x\"</script>");
    }

    @Test
    public void testUnescape() {
        assertExpression("${unescape(xml, 'Tom &amp; Jerry')}", "Tom & Jerry");
        assertExpression("${unescape(url, 'Camel%20in%20Action')}", "Camel in Action");

        // the five predefined entities and numeric character references; other named entities are kept
        exchange.getIn().setBody("&lt;b&gt; &quot;x&quot; &apos;y&apos; &#39;z&#x27; &nbsp;");
        assertExpression("${unescape(html)}", "<b> \"x\" 'y' 'z' &nbsp;");
        assertExpression("${unescape(xml)}", "<b> \"x\" 'y' 'z' &nbsp;");

        exchange.getIn().setBody("\\\"a\\\" \\\\ \\/ \\t\\u0041");
        assertExpression("${unescape(json)}", "\"a\" \\ / \tA");

        exchange.getIn().setBody("O''Brien");
        assertExpression("${unescape(sql)}", "O'Brien");

        // a + becomes a space as in a URL query
        exchange.getIn().setBody("a+b%26c");
        assertExpression("${unescape(url)}", "a b&c");

        // a sequence that is not a valid escape of the kind is kept as it is
        exchange.getIn().setBody("&foo; 100%zz");
        assertExpression("${unescape(html)}", "&foo; 100%zz");
        assertExpression("${unescape(url)}", "&foo; 100%zz");
    }

    @Test
    public void testNormalizeWhitespaceAndTrim() {
        exchange.getIn().setBody("   Hello  big   World      ");
        assertExpression("${normalizeWhitespace()}", "Hello big World");

        assertThat(evaluate("${trim('  hello world  ')}")).isEqualTo("hello world");

        exchange.getIn().setBody("  hello  ");
        assertThat(evaluate("${trim()}")).isEqualTo("hello");
    }

    @Test
    public void testPad() {
        exchange.getIn().setBody("foo");
        assertThat(evaluate("${pad(${body},5)}")).isEqualTo("foo  ");
        assertThat(evaluate("${pad(${body},-5)}")).isEqualTo("  foo");
        assertThat(evaluate("${pad(${body},-5,'@')}")).isEqualTo("@@foo");
        // no padding when the value is as wide as the width
        assertThat(evaluate("${pad(${body},2)}")).isEqualTo("foo");
    }

    @Test
    public void testReplace() {
        exchange.getIn().setBody("Hello a how are you");
        assertExpression("${replace(a,b)}", "Hello b how bre you");
    }

    @Test
    public void testSubstring() {
        exchange.getIn().setBody("ABCDEFGHIJK");
        assertExpression("${substring(3)}", "DEFGHIJK");
        assertExpression("${substring(-3)}", "ABCDEFGH");
        assertExpression("${substring(1,-1)}", "BCDEFGHIJ");
        // the sign of the second number does not matter
        assertExpression("${substring(1,1)}", "BCDEFGHIJ");
        // how many characters to clip, not positions
        assertExpression("${substring(3,-2)}", "DEFGHI");
        assertExpression("${substring(1,0)}", "BCDEFGHIJK");

        // OGNL invokes String.substring, which does not take a negative index
        assertThatThrownBy(() -> evaluate("${body.substring(-3)}"))
                .hasRootCauseInstanceOf(StringIndexOutOfBoundsException.class);
    }

    @Test
    public void testSubstringBeforeAfterBetween() {
        exchange.getIn().setBody("Hello great big World how are you");
        assertThat(evaluate("${substringBefore('World')}")).isEqualTo("Hello great big ");
        assertThat(evaluate("${substringAfter('World')}")).isEqualTo(" how are you");
        assertThat(evaluate("${substringBetween('great','how')}")).isEqualTo(" big World ");
        assertThat(evaluate("${trim(${substringBetween('great','how')})}")).isEqualTo("big World");

        assertThat(evaluate("${substringBefore(${header.foo},c)}")).isEqualTo("ab");
        assertThat(evaluate("${substringAfter(${header.foo},a)}")).isEqualTo("bc");
        assertThat(evaluate("${substringBetween(${header.foo},a,c)}")).isEqualTo("b");

        // null if nothing comes before, after or between
        assertThat(evaluate("${substringBefore('Camel')}")).isNull();
        assertThat(evaluate("${substringAfter('Camel')}")).isNull();
        assertThat(evaluate("${substringBetween('Camel','how')}")).isNull();
    }

    @Test
    public void testQuoteUnquoteSafeQuote() {
        exchange.getIn().setBody("Hello World");
        assertExpression("${quote()}", "\"Hello World\"");
        assertExpression("${quote('Hi from me')}", "\"Hi from me\"");

        // single quotes are converted to double quotes
        exchange.getIn().setBody("'hello'");
        assertExpression("${quote()}", "\"hello\"");
        assertExpression("${unquote()}", "hello");
        exchange.getIn().setBody("\"hello\"");
        assertExpression("${unquote()}", "hello");

        // numbers and booleans are not quoted, everything else is
        exchange.getIn().setBody(123);
        assertExpression("${safeQuote()}", "123");
        exchange.getIn().setBody(true);
        assertExpression("${safeQuote()}", "true");
        exchange.getIn().setBody("Hello World");
        assertExpression("${safeQuote()}", "\"Hello World\"");
        // and the value is escaped, so the result is a valid JSON string, which quote does not do
        exchange.getIn().setBody("say \"hi\" \\ bye");
        assertExpression("${safeQuote()}", "\"say \\\"hi\\\" \\\\ bye\"");
        assertExpression("${quote()}", "\"say \"hi\" \\ bye\"");

        exchange.getIn().setBody("{\"id\": 123, \"name\": \"scott\"}");
        assertExpression("{ \"id\": ${simpleJsonpath(id)} ~> ${safeQuote()} }", "{ \"id\": 123 }");
        assertExpression("{ \"name\": ${simpleJsonpath(name)} ~> ${safeQuote()} }", "{ \"name\": \"scott\" }");
    }

    // ---- XML & JSON Functions ----

    @Test
    public void testSimpleJsonpath() {
        exchange.getIn().setBody("{\"id\": 123, \"age\": 42, \"name\": \"scott\"}");
        assertExpression("""
                {
                  "roll": ${simpleJsonpath(id)},
                  "years": ${simpleJsonpath(age)},
                  "fullname": "${simpleJsonpath(name)}"
                }""", """
                {
                  "roll": 123,
                  "years": 42,
                  "fullname": "scott"
                }""");

        exchange.getIn().setBody("""
                {
                    "library": {
                        "book": [
                            { "title": "No Title", "author": "F. Scott Fitzgerald", "year": "1925", "movie": false },
                            { "title": "1984", "author": "George Orwell", "year": "1949", "movie": true }
                        ]
                    }
                }""");
        assertExpression("${simpleJsonpath(library.book[0].title)}", "No Title");
        assertExpression("${simpleJsonpath(library.book[0].author)}", "F. Scott Fitzgerald");
        assertExpression("${simpleJsonpath(library.book[0].year)}", "1925");
        assertExpression("${simpleJsonpath(library.book[1].title)}", "1984");
        assertExpression("${simpleJsonpath(library.book[1].author)}", "George Orwell");
        assertExpression("${simpleJsonpath(library.book[1].year)}", "1949");
        assertExpression("${simpleJsonpath(library.book[last].title)}", "1984");

        // ?. declares that the path is optional
        assertThat(evaluate("${simpleJsonpath(library.book[0]?.cheese)}")).isNull();
        assertThatThrownBy(() -> evaluate("${simpleJsonpath(library.book[0].cheese)}"))
                .hasStackTraceContaining("cheese");
    }

    @Test
    public void testSimpleJsonpathOptionalSoonerInThePath() {
        // does not fail when there is no nested bar node
        exchange.getIn().setBody("{\"foo\": {\"name\": \"x\"}}");
        assertThat(evaluate("${simpleJsonpath(foo?.bar.age)}")).isNull();
        assertThatThrownBy(() -> evaluate("${simpleJsonpath(foo.bar.age)}")).hasStackTraceContaining("bar");
    }

    @Test
    public void testInputSource() {
        String order = "{\"id\": 7}";
        exchange.getIn().setHeader("order", order);
        exchange.setVariable("order", order);
        exchange.setProperty("order", order);

        assertExpression("${simpleJsonpath(header:order, 'id')}", "7");
        assertExpression("${simpleJsonpath(variable:order, 'id')}", "7");
        assertExpression("${simpleJsonpath(exchangeProperty:order, 'id')}", "7");
        assertExpression("${simpleJsonpath(property:order, 'id')}", "7");
        // the expression can be in single or double quotes, or without quotes
        assertExpression("${simpleJsonpath(header:order, \"id\")}", "7");
        assertExpression("${simpleJsonpath(header:order, id)}", "7");
    }

    @Test
    public void testToJsonPrettyAndCompact() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", "Jack");
        map.put("id", 123);
        exchange.getIn().setBody(map);

        String pretty = """
                {
                  "name": "Jack",
                  "id": 123
                }""";
        assertExpression("${toJson()}", "{\"name\":\"Jack\",\"id\":123}");
        assertExpression("${toJsonBody}", "{\"name\":\"Jack\",\"id\":123}");
        // on several lines: the indent is not compared
        assertThat(evaluate("${toPrettyJson()}", String.class)).isEqualToNormalizingWhitespace(pretty).hasLineCount(4);
        assertThat(evaluate("${toPrettyJsonBody}", String.class)).isEqualToNormalizingWhitespace(pretty).hasLineCount(4);

        // String values are returned as-is, null values return null
        exchange.getIn().setBody("not json");
        assertExpression("${toJson()}", "not json");
        assertThat(evaluate("${toJson(${header.missing})}")).isNull();

        exchange.getIn().setBody("{\"id\": 123, \"age\": 42, \"name\": \"scott\"}");
        pretty = """
                {
                  "id": 123,
                  "age": 42,
                  "name": "scott"
                }""";
        assertThat(evaluate("${pretty()}", String.class)).isEqualToNormalizingWhitespace(pretty).hasLineCount(5);
        assertThat(evaluate("${pretty(${body})}", String.class)).isEqualToNormalizingWhitespace(pretty).hasLineCount(5);
        assertThat(evaluate("${prettyBody}", String.class)).isEqualToNormalizingWhitespace(pretty).hasLineCount(5);
        assertExpression("${compact()}", "{\"id\":123,\"age\":42,\"name\":\"scott\"}");
        // the inverse of pretty
        assertExpression("${pretty()} ~> ${compact()}", "{\"id\":123,\"age\":42,\"name\":\"scott\"}");

        // a value that is not XML or JSON is returned as-is
        exchange.getIn().setBody("Hello   World");
        assertExpression("${compact()}", "Hello   World");
        assertExpression("${pretty()}", "Hello   World");
    }

    @Test
    public void testCanonicalXml() {
        exchange.getIn().setBody("<?xml version=\"1.0\"?>\n<order  b='2' a=\"1\">\n  <!-- note --><item/>\n</order>");
        exchange.setVariable("expected", "<order a=\"1\" b=\"2\">\n  <item></item>\n</order>");
        exchange.getIn().setHeader("xml", "<a xmlns:unused=\"http://x\"><b/></a>");

        // the attributes are sorted, empty elements have a start and end tag, declaration and comments are removed
        assertExpression("${canonicalXml()}", "<order a=\"1\" b=\"2\">\n  <item></item>\n</order>");
        assertPredicate("${canonicalXml()} == ${canonicalXml(${variable.expected})}", true);

        // exclusive removes the namespace declarations that are not used, inclusive keeps them
        assertExpression("${canonicalXml(${header.xml})}", "<a><b></b></a>");
        assertExpression("${canonicalXml(${header.xml},exclusive)}", "<a><b></b></a>");
        assertExpression("${canonicalXml(${header.xml},inclusive)}", "<a xmlns:unused=\"http://x\"><b></b></a>");
        assertExpression("${canonicalXml(inclusive)}", "<order a=\"1\" b=\"2\">\n  <item></item>\n</order>");

        // a value that is not well-formed XML fails the evaluation
        exchange.getIn().setBody("<order>");
        assertThatThrownBy(() -> evaluate("${canonicalXml()}")).hasMessageContaining("Cannot canonicalize the XML");
    }

    @Test
    public void testStripXml() {
        exchange.getIn().setBody("<?xml version=\"1.0\" encoding=\"UTF-8\"?><a>  <!-- note --><b/></a>");
        assertExpression("${stripXmlDeclaration()}", "<a>  <!-- note --><b/></a>");
        assertExpression("${stripXmlDeclaration()} ~> ${stripXmlComments()}", "<a>  <b/></a>");

        exchange.getIn().setBody(
                "<ns1:Order xmlns:ns1=\"http://example.com\" ns1:id=\"1\" xml:lang=\"en\" type=\"ns1:Item\"/>");
        assertExpression("${stripXmlNamespaces()}", "<Order id=\"1\" xml:lang=\"en\" type=\"ns1:Item\"/>");
    }

    @Test
    public void testIsValidXmlAndIsValidJson() {
        exchange.getIn().setBody("<order><item/></order>");
        assertExpression("${isValidXml()}", true);
        assertExpression("${isValidJson()}", false);

        exchange.getIn().setBody("{\"id\": 1}");
        assertExpression("${isValidXml()}", false);
        assertExpression("${isValidJson()}", true);

        // RFC 8259 strictly: a trailing comma or single quotes are not valid, a single value is
        assertExpression("${isValidJson(${header.json})}", false);
        for (String invalid : new String[] { "{\"id\": 1,}", "{'id': 1}", "[1,]", "{" }) {
            exchange.getIn().setHeader("json", invalid);
            assertThat(evaluate("${isValidJson(${header.json})}", Boolean.class)).as(invalid).isFalse();
        }
        for (String valid : new String[] { "123", "\"text\"", "[1, 2]", "true", "null" }) {
            exchange.getIn().setHeader("json", valid);
            assertThat(evaluate("${isValidJson(${header.json})}", Boolean.class)).as(valid).isTrue();
        }
    }

    @Test
    public void testXmlFunctionsNeverProcessADtd() {
        String xml = "<!DOCTYPE a [<!ENTITY e \"expanded\">]><ns:a xmlns:ns=\"http://x\"><!-- c -->  &e;</ns:a>";
        exchange.getIn().setBody(xml);

        assertExpression("${isValidXml()}", false);
        assertThatThrownBy(() -> evaluate("${canonicalXml()}")).hasStackTraceContaining("DOCTYPE");
        assertExpression("${compact()}", xml);
        assertExpression("${stripXmlComments()}", xml);
        assertExpression("${stripXmlNamespaces()}", xml);
    }

    // ---- Built-in Symbols ----

    @Test
    public void testSymbols() {
        exchange.getIn().setBody("x");
        assertExpression("a\\nb", "a\nb");
        assertExpression("a\\tb", "a\tb");
        assertExpression("a\\rb", "a\rb");
        // the } character as text
        assertExpression("{ \"id\": \"${body}\" \\}", "{ \"id\": \"x\" }");
    }

    private Object evaluate(String expression) {
        return evaluateExpression(expression, null);
    }

    private <T> T evaluate(String expression, Class<T> type) {
        return type.cast(evaluateExpression(expression, type));
    }

    /**
     * Asserts a date function of the current time: the expected text is computed before and after the evaluation, so a
     * clock that ticks over in between does not fail the test.
     */
    private void assertDate(String expression, String pattern, String timeZone, long offset) {
        String before = format(pattern, timeZone, System.currentTimeMillis() + offset);
        String actual = evaluate(expression, String.class);
        String after = format(pattern, timeZone, System.currentTimeMillis() + offset);
        assertThat(actual).as(expression).isIn(before, after);
    }

    private static String format(String pattern, String timeZone, long millis) {
        SimpleDateFormat df = new SimpleDateFormat(pattern);
        if (timeZone != null) {
            df.setTimeZone(TimeZone.getTimeZone(timeZone));
        }
        return df.format(new Date(millis));
    }

    private static String hash(String algorithm, String text) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(text.getBytes(StandardCharsets.UTF_8)));
    }

}
