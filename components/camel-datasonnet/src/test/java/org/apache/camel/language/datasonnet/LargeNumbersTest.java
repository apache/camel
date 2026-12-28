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
package org.apache.camel.language.datasonnet;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import com.datasonnet.document.MediaTypes;
import org.apache.camel.Exchange;
import org.apache.camel.RuntimeExpressionException;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Numbers of more than 15 digits in a JSON document or a Java object.
 */
class LargeNumbersTest extends CamelTestSupport {

    private static final String JSON = MediaTypes.APPLICATION_JSON_VALUE;
    private static final String JAVA = MediaTypes.APPLICATION_JAVA_VALUE;

    @ParameterizedTest
    @ValueSource(strings = {
            "1", "-1.5", "999999999999999", "1000000000000000", "9007199254740991", "9007199254740992", "9007199254740993",
            "12345678901234567", "-12345678901234567", "9223372036854775807", "123456789012345678901234567890",
            "12345678901234567.89", "51.50735091234567", "0.1234567890123456", "0.30000000000000004" })
    void testNumberIsKept(String number) {
        assertEquals("{\"n\":" + number + "}", eval("{ n: body.n }", "{\"n\":" + number + "}", JSON, String.class));
        assertEquals("[" + number + ",[" + number + "]]",
                eval("body", "[" + number + ", [" + number + "]]", JSON, String.class));
        assertEquals(number, eval("body.n", "{\"n\":" + number + "}", JSON, String.class));
    }

    @Test
    void testDecimalIsRoundedToDouble() {
        assertEquals("0.12345678901234568", eval("body", "0.123456789012345678901", JSON, String.class));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "'id-' + body.big            | \"id-12345678901234567\"",
            "body.big + '-x'             | \"12345678901234567-x\"",
            "{ [body.big + '']: 1 }      | {\"12345678901234567\":1}",
            "std.join(',', [body.big, body.big]) | \"12345678901234567,12345678901234567\"",
            "cml.toString(body.big)      | \"12345678901234567\"",
            "cml.toString(body.small)    | \"1000000000000000\"",
            "cml.toString('a')           | \"a\"",
            "cml.toString(true)          | \"true\"",
            "cml.toString(1.5)           | \"1.5\"",
            "cml.toString(null)          | null",
            "cml.typeOf(body.big)        | \"number\"",
            "cml.toDecimal(body.big)     | 12345678901234567",
            "cml.formatNumberLocale(body.big, '#,##0', 'en') | \"12,345,678,901,234,567\"",
            "body.small + 1              | 1000000000000001",
            "body.lat * 2                | 103.01470182469134",
            "body.lat > 51               | true",
            "ds.write({ n: body.big }, 'application/json') | \"{\\\"n\\\":12345678901234567}\"",
            "ds.read('{\"n\": 12345678901234567}', 'application/json') | {\"n\":12345678901234567}",
            "{ a: 'quote \" and \\\\', b: body.big } | {\"a\":\"quote \\\" and \\\\\",\"b\":12345678901234567}" })
    void testExpression(String expression, String expected) {
        assertEquals(expected, eval(expression, """
                {"big": 12345678901234567, "small": 1000000000000000, "lat": 51.50735091234567}""", JSON, String.class));
    }

    @Test
    void testCompareLargeNumbers() {
        String sorted = "[-123456789012345678,-12345678901234568,-12345678901234567,9007199254740993,12345678901234567,"
                        + "12345678901234567.4,12345678901234567.45,12345678901234568,123456789012345678]";
        String shuffled = "[12345678901234568,-12345678901234567,123456789012345678,12345678901234567.45,-123456789012345678,"
                          + "12345678901234567.4,9007199254740993,-12345678901234568,12345678901234567]";
        assertEquals(sorted, eval("std.sort(body)", shuffled, JSON, String.class));
        assertEquals("[false,true,true]", eval("[body[0] > body[1], body[0] < body[1], body[0] == body[2]]",
                "[9007199254740993, 12345678901234567, 9007199254740993.0]", JSON, String.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "body + 1", "1 + body", "body + body", "{ n: body + 1 }", "body * 2", "body - 1", "body % 10", "std.mod(body, 10)",
            "-body", "body > 1",
            "std.substr(body, 0, 5)", "std.substr(body, 5, 5) + body", "std.substr(body, 5, 50)", "cml.toInteger(body)" })
    void testCalculationFails(String expression) {
        assertThrows(RuntimeExpressionException.class, () -> eval(expression, "12345678901234567", JSON, String.class));
    }

    @Test
    void testCalculationFailsWithReason() {
        Exception e = assertThrows(RuntimeExpressionException.class,
                () -> eval("body + 1", "12345678901234567", JSON, String.class));
        assertTrue(e.getCause().getMessage().contains("DataSonnet cannot calculate with a number of 2^53 or more"),
                e.getCause().getMessage());
    }

    @Test
    void testJavaOutput() {
        String json = """
                {"id": 12345678901234567, "big": 123456789012345678901234567890, "lat": 51.50735091234567,
                 "small": 1000000000000000, "text": "a"}""";
        assertEquals(
                Map.of("id", 12345678901234567L, "big", new BigInteger("123456789012345678901234567890"), "lat",
                        51.50735091234567,
                        "small", 1000000000000000L, "text", "a"),
                eval("body", json, JAVA, Map.class));
        assertThrows(RuntimeExpressionException.class, () -> eval("body", "12345678901234567.89", JAVA, Object.class));
    }

    @Test
    void testOtherOutputs() {
        String json = "{\"r\": {\"id\": 12345678901234567}}";
        assertTrue(eval("body", json, "application/xml", String.class).contains("<id>12345678901234567</id>"));
        assertEquals("id: 12345678901234567",
                eval("body.r", json, "application/x-yaml", String.class).replace("---", "").trim());
        assertEquals("12345678901234567", eval("body.r.id", json, "text/plain", String.class));
        assertEquals("id\n12345678901234567", eval("[body.r]", json, "application/csv", String.class).trim());
        assertEquals("{\"id\":12345678901234567}",
                new String(eval("body.r", json, JSON, byte[].class), StandardCharsets.UTF_8));
    }

    @Test
    void testVariable() {
        Exchange exchange = new DefaultExchange(context);
        exchange.setVariable("order", "{\"id\": 12345678901234567}");
        assertEquals("{\"id\":12345678901234567}",
                eval("{ id: cml.variable('order', 'application/json').id }", exchange, JSON, String.class));
    }

    static Stream<Number> javaNumbers() {
        return Stream.of(1, 1.5, 0.5f, 9007199254740991L, 9007199254740992L, 9007199254740993L, 12345678901234567L,
                -12345678901234567L, Long.MAX_VALUE, Long.MIN_VALUE, new BigInteger("123456789012345678901234567890"),
                new BigInteger("-123456789012345678901234567890"), new BigDecimal("12345678901234567.89"),
                new BigDecimal("51.50735091234567"));
    }

    @ParameterizedTest
    @MethodSource("javaNumbers")
    void testJavaNumberIsKept(Number number) {
        // as the rows of the SQL component
        List<Map<String, Object>> rows = List.of(Map.of("ID", number), Map.of("ID", number));
        assertEquals("[{\"ID\":" + number + "},{\"ID\":" + number + "}]", evalJava("body", rows, JSON, String.class));
        assertEquals(number.toString(), evalJava("body.a.b[0]", Map.of("a", Map.of("b", List.of(number))), JSON, String.class));
        assertEquals(number.toString(), evalJava("body", number, JSON, String.class));
        assertEquals("\"id-" + number + "\"", evalJava("'id-' + body.n", Map.of("n", number), JSON, String.class));

        Exchange exchange = new DefaultExchange(context);
        exchange.setVariable("n", number);
        exchange.setVariable("map", Map.of("n", number));
        exchange.setProperty("n", number);
        exchange.getMessage().setHeader("n", number);
        assertEquals("[" + number + "," + number + "," + number + "," + number + "]",
                eval("[cml.variable('n'), cml.header('n'), cml.exchangeProperty('n'), cml.variable('map').n]", exchange,
                        JSON, String.class));
    }

    @ParameterizedTest
    @ValueSource(longs = { 9007199254740993L, 12345678901234567L, -12345678901234567L, Long.MAX_VALUE, Long.MIN_VALUE })
    void testJavaLongToJava(long number) {
        assertEquals(List.of(Map.of("ID", number)), evalJava("body", List.of(Map.of("ID", number)), JAVA, List.class));
        assertEquals(number, evalJava("body.id", new Order(number), JAVA, Long.class));
        assertEquals(new Order(number), evalJava("body", new Order(number), JAVA, Order.class));
        assertEquals("{\"id\":" + number + "}", evalJava("body", new Order(number), JSON, String.class));
    }

    @Test
    void testJavaDouble() {
        // a double is a number for a script, however large
        assertEquals(2e17, evalJava("body.n * 2", Map.of("n", 1e17), JAVA, Double.class));
        assertThrows(RuntimeExpressionException.class,
                () -> evalJava("body.n + 1", Map.of("n", 12345678901234567L), JSON, String.class));
    }

    @Test
    void testLongText() {
        String text = "a\\\"\\\\".repeat(20_000);
        String json = "{\"text\":\"" + text + "\",\"id\":12345678901234567}";
        assertEquals(json, eval("body", json, JSON, String.class));
    }

    public record Order(long id) {
    }

    private <T> T evalJava(String expression, Object body, String outputMediaType, Class<T> type) {
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody(body);
        return context.resolveLanguage("datasonnet")
                .createExpression(expression, new Object[] { type, null, JAVA, outputMediaType })
                .evaluate(exchange, type);
    }

    private <T> T eval(String expression, String body, String outputMediaType, Class<T> type) {
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody(body);
        return eval(expression, exchange, outputMediaType, type);
    }

    private <T> T eval(String expression, Exchange exchange, String outputMediaType, Class<T> type) {
        return context.resolveLanguage("datasonnet")
                .createExpression(expression, new Object[] { type, null, JSON, outputMediaType })
                .evaluate(exchange, type);
    }
}
