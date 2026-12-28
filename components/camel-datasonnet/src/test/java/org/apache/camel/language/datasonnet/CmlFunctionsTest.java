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

import com.datasonnet.document.MediaTypes;
import org.apache.camel.Exchange;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.RuntimeExpressionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class CmlFunctionsTest extends CamelTestSupport {

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // Null handling routes
                from("direct:defaultVal-null")
                        .transform(datasonnet("cml.defaultVal(null, 'fallback')", String.class))
                        .to("mock:result");
                from("direct:defaultVal-present")
                        .transform(datasonnet("cml.defaultVal('hello', 'fallback')", String.class))
                        .to("mock:result");
                from("direct:isEmpty-null")
                        .transform(datasonnet("cml.isEmpty(null)", Boolean.class))
                        .to("mock:result");
                from("direct:isEmpty-emptyString")
                        .transform(datasonnet("cml.isEmpty('')", Boolean.class))
                        .to("mock:result");
                from("direct:isEmpty-nonEmpty")
                        .transform(datasonnet("cml.isEmpty('hello')", Boolean.class))
                        .to("mock:result");
                from("direct:isEmpty-emptyArray")
                        .transform(datasonnet("cml.isEmpty([])", Boolean.class))
                        .to("mock:result");

                // Type coercion routes
                from("direct:toInteger-string")
                        .transform(datasonnet("cml.toInteger('42')", Integer.class))
                        .to("mock:result");
                from("direct:toInteger-num")
                        .transform(datasonnet("cml.toInteger(3.7)", Integer.class))
                        .to("mock:result");
                from("direct:toInteger-null")
                        .transform(datasonnet("cml.toInteger(null)", String.class))
                        .to("mock:result");
                from("direct:toDecimal-string")
                        .transform(datasonnet("cml.toDecimal('3.14')", Double.class))
                        .to("mock:result");
                from("direct:toBoolean-true")
                        .transform(datasonnet("cml.toBoolean('true')", Boolean.class))
                        .to("mock:result");
                from("direct:toBoolean-yes")
                        .transform(datasonnet("cml.toBoolean('yes')", Boolean.class))
                        .to("mock:result");
                from("direct:toBoolean-false")
                        .transform(datasonnet("cml.toBoolean('false')", Boolean.class))
                        .to("mock:result");
                from("direct:toBoolean-zero")
                        .transform(datasonnet("cml.toBoolean('0')", Boolean.class))
                        .to("mock:result");
                from("direct:toBoolean-num")
                        .transform(datasonnet("cml.toBoolean(1)", Boolean.class))
                        .to("mock:result");

                // Date/time routes
                from("direct:now")
                        .transform(datasonnet("cml.now()", String.class))
                        .to("mock:result");
                from("direct:nowFmt")
                        .transform(datasonnet("cml.nowFmt('yyyy-MM-dd')", String.class))
                        .to("mock:result");
                from("direct:formatDate")
                        .transform(datasonnet("cml.formatDate('2026-03-20T10:30:00Z', 'dd/MM/yyyy')", String.class))
                        .to("mock:result");
                from("direct:parseDate")
                        .transform(datasonnet("cml.parseDate('20/03/2026', 'dd/MM/yyyy')", Double.class))
                        .to("mock:result");
                from("direct:formatDate-null")
                        .transform(datasonnet("cml.formatDate(null, 'dd/MM/yyyy')", String.class))
                        .to("mock:result");

                // Utility routes
                from("direct:uuid")
                        .transform(datasonnet("cml.uuid()", String.class))
                        .to("mock:result");
                from("direct:typeOf-string")
                        .transform(datasonnet("cml.typeOf('hello')", String.class))
                        .to("mock:result");
                from("direct:typeOf-number")
                        .transform(datasonnet("cml.typeOf(42)", String.class))
                        .to("mock:result");
                from("direct:typeOf-boolean")
                        .transform(datasonnet("cml.typeOf(true)", String.class))
                        .to("mock:result");
                from("direct:typeOf-null")
                        .transform(datasonnet("cml.typeOf(null)", String.class))
                        .to("mock:result");
                from("direct:typeOf-array")
                        .transform(datasonnet("cml.typeOf([1,2,3])", String.class))
                        .to("mock:result");
                from("direct:typeOf-object")
                        .transform(datasonnet("cml.typeOf({a: 1})", String.class))
                        .to("mock:result");

                // Combined test: use body data with cml functions
                from("direct:combined")
                        .transform(datasonnet(
                                "{ name: cml.defaultVal(body.name, 'unknown'), active: cml.toBoolean(body.active) }",
                                String.class,
                                MediaTypes.APPLICATION_JSON_VALUE, MediaTypes.APPLICATION_JSON_VALUE))
                        .to("mock:result");
            }
        };
    }

    // ---- Null handling tests ----

    @Test
    public void testDefaultValNull() {
        Object result = sendAndGetResult("direct:defaultVal-null", "");
        assertEquals("fallback", result);
    }

    @Test
    public void testDefaultValPresent() {
        Object result = sendAndGetResult("direct:defaultVal-present", "");
        assertEquals("hello", result);
    }

    @Test
    public void testIsEmptyNull() {
        Object result = sendAndGetResult("direct:isEmpty-null", "");
        assertEquals(true, result);
    }

    @Test
    public void testIsEmptyEmptyString() {
        Object result = sendAndGetResult("direct:isEmpty-emptyString", "");
        assertEquals(true, result);
    }

    @Test
    public void testIsEmptyNonEmpty() {
        Object result = sendAndGetResult("direct:isEmpty-nonEmpty", "");
        assertEquals(false, result);
    }

    @Test
    public void testIsEmptyEmptyArray() {
        Object result = sendAndGetResult("direct:isEmpty-emptyArray", "");
        assertEquals(true, result);
    }

    // ---- Type coercion tests ----

    @Test
    public void testToIntegerString() {
        Object result = sendAndGetResult("direct:toInteger-string", "");
        assertEquals(42, result);
    }

    @Test
    public void testToIntegerNum() {
        Object result = sendAndGetResult("direct:toInteger-num", "");
        assertEquals(3, result);
    }

    @Test
    public void testToIntegerNull() {
        Object result = sendAndGetResult("direct:toInteger-null", "");
        assertNull(result);
    }

    @Test
    public void testToDecimalString() {
        Object result = sendAndGetResult("direct:toDecimal-string", "");
        assertEquals(3.14, result);
    }

    @Test
    public void testToBooleanTrue() {
        Object result = sendAndGetResult("direct:toBoolean-true", "");
        assertEquals(true, result);
    }

    @Test
    public void testToBooleanYes() {
        Object result = sendAndGetResult("direct:toBoolean-yes", "");
        assertEquals(true, result);
    }

    @Test
    public void testToBooleanFalse() {
        Object result = sendAndGetResult("direct:toBoolean-false", "");
        assertEquals(false, result);
    }

    @Test
    public void testToBooleanZero() {
        Object result = sendAndGetResult("direct:toBoolean-zero", "");
        assertEquals(false, result);
    }

    @Test
    public void testToBooleanNum() {
        Object result = sendAndGetResult("direct:toBoolean-num", "");
        assertEquals(true, result);
    }

    // ---- Date/time tests ----

    @Test
    public void testNow() {
        Object result = sendAndGetResult("direct:now", "");
        assertNotNull(result);
        String str = result.toString();
        // Should be ISO-8601 format
        assertTrue(str.contains("T"), "Expected ISO-8601 format but got: " + str);
    }

    @Test
    public void testNowFmt() {
        Object result = sendAndGetResult("direct:nowFmt", "");
        assertNotNull(result);
        String str = result.toString();
        // Should match yyyy-MM-dd format
        assertTrue(str.matches("\\d{4}-\\d{2}-\\d{2}"), "Expected date format but got: " + str);
    }

    @Test
    public void testFormatDate() {
        Object result = sendAndGetResult("direct:formatDate", "");
        assertEquals("20/03/2026", result);
    }

    @Test
    public void testParseDate() {
        Object result = sendAndGetResult("direct:parseDate", "");
        assertNotNull(result);
        // 2026-03-20 00:00:00 UTC in epoch millis
        assertTrue(((Number) result).longValue() > 0);
    }

    @Test
    public void testFormatDateNull() {
        Object result = sendAndGetResult("direct:formatDate-null", "");
        assertNull(result);
    }

    // ---- Utility tests ----

    @Test
    public void testUuid() {
        Object result = sendAndGetResult("direct:uuid", "");
        assertNotNull(result);
        String str = result.toString();
        // UUID format: 8-4-4-4-12 hex digits
        assertTrue(str.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"),
                "Expected UUID format but got: " + str);
    }

    @Test
    public void testTypeOfString() {
        assertEquals("string", sendAndGetResult("direct:typeOf-string", ""));
    }

    @Test
    public void testTypeOfNumber() {
        assertEquals("number", sendAndGetResult("direct:typeOf-number", ""));
    }

    @Test
    public void testTypeOfBoolean() {
        assertEquals("boolean", sendAndGetResult("direct:typeOf-boolean", ""));
    }

    @Test
    public void testTypeOfNull() {
        assertEquals("null", sendAndGetResult("direct:typeOf-null", ""));
    }

    @Test
    public void testTypeOfArray() {
        assertEquals("array", sendAndGetResult("direct:typeOf-array", ""));
    }

    @Test
    public void testTypeOfObject() {
        assertEquals("object", sendAndGetResult("direct:typeOf-object", ""));
    }

    // ---- Combined tests ----

    @Test
    public void testCombined() throws Exception {
        template.sendBody("direct:combined", "{\"name\": \"John\", \"active\": \"true\"}");
        MockEndpoint mock = getMockEndpoint("mock:result");
        Exchange exchange = mock.assertExchangeReceived(mock.getReceivedCounter() - 1);
        String body = exchange.getMessage().getBody(String.class);
        assertTrue(body.contains("\"name\":\"John\"") || body.contains("\"name\": \"John\""));
        assertTrue(body.contains("\"active\":true") || body.contains("\"active\": true"));
    }

    // -- Number and date formatting, parsing and arithmetic (dates and times as ISO-8601 strings)

    @Test
    public void testFormatNumber() {
        assertEquals("1,234.50", evaluate("cml.formatNumberLocale(1234.5, '#,##0.00', 'en')"));
        assertEquals("1.234,50", evaluate("cml.formatNumberLocale(1234.5, '#,##0.00', 'de')"));
        // any other value than a number is returned as is
        assertEquals("abc", evaluate("cml.formatNumber('abc', '#.00')"));
        assertNull(evaluate("cml.formatNumber(null, '#.00')"));
        // half up
        assertEquals("0.13", evaluate("cml.formatNumberLocale(0.125, '0.00', 'en')"));
        assertEquals("-3", evaluate("cml.formatNumberLocale(-2.5, '0', 'en')"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "cml.add(0.1, 0.2)                    | 0.3",
            "cml.add('0.1', 1)                    | 1.1",
            "cml.subtract(1.1, 1)                 | 0.1",
            "cml.multiply(19.99, 100)             | 1999",
            "cml.multiply(1000000007, 1000000009) | 1000000016000000063",
            "cml.divide(1, 8)                     | 0.125",
            "cml.divide(cml.toDecimal('12345678901234567'), 1) | 12345678901234567",
            "cml.mod(5.5, 0.1)                    | 0",
            "cml.mod(-5, 3)                       | -2",
            "cml.pow(1.1, 2)                      | 1.21",
            "cml.pow(2, 100)                      | 1267650600228229401496703205376",
            "cml.pow(4, 0.5)                      | 2",
            "cml.pow(2, -1)                       | 0.5",
            "cml.round(100.5)                     | 101",
            "cml.round(-2.5)                      | -3",
            "cml.floor(-1.5)                      | -2",
            "cml.ceil(1.1)                        | 2",
            "cml.add(null, 1)                     | null",
            "cml.round(null)                      | null",
            "cml.compare(1, 2)                    | -1",
            "cml.compare('10', 9)                 | 1",
            "cml.compare('10', '9')               | -1",
            "cml.compare(cml.toDecimal('12345678901234567'), 5) | 1",
            "cml.compare(0.3, cml.add(0.1, 0.2))  | 0",
            "cml.compare(true, false)             | 1",
            "cml.numberKey(cml.toDecimal('12345678901234567890')) > cml.numberKey(99) | true",
            "cml.numberKey(0.5) > cml.numberKey(0.0625) | true",
            "cml.numberKey(0.0625) > cml.numberKey(0)   | true",
            "cml.numberKey(0) > cml.numberKey(-0.0625)  | true",
            "cml.numberKey(-1.2) > cml.numberKey(-1.23) | true",
            "cml.numberKey(-9) > cml.numberKey(-10)     | true",
            "cml.numberKey(10) == cml.numberKey('10.0') | true",
            "cml.toString(0.00001)                | \"0.00001\"" })
    public void testDecimalArithmetic(String expression, String expected) {
        assertEquals(expected, evaluateJson(expression));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "cml.add('a', 1)", "cml.add([1], 1)", "cml.add(true, 1)", "cml.divide(1, 0)", "cml.mod(1, 0)", "cml.pow(0, -1)",
            "cml.compare(null, 1)", "cml.compare('a', 1)", "cml.compare([1], [2])" })
    public void testDecimalArithmeticFails(String expression) {
        assertThrows(RuntimeExpressionException.class, () -> evaluateJson(expression));
    }

    /**
     * The reason comes first, then the place in the script and the exception of the function.
     */
    @Test
    public void testErrorMessage() {
        String message = assertThrows(RuntimeExpressionException.class, () -> evaluateJson("{ a: cml.divide(1, 0) }"))
                .getCause().getMessage();
        assertTrue(message.startsWith("Problem executing script: com.datasonnet.jsonnet.Error: Division by zero\n"), message);
        assertTrue(message.contains("at line 1 column "), message);
        assertTrue(message.contains("Caused by: java.lang.IllegalArgumentException: Division by zero"), message);
    }

    @Test
    public void testDateKey() {
        assertEquals("[true,true,true,true,false,true]", evaluateJson(
                "[cml.dateKey('2026-12-28T08:00:00-03:00') > cml.dateKey('2026-12-28T10:00:00Z'),"
                                                                      + " cml.dateKey('2026-12-28T08:00:00-03:00') == cml.dateKey('2026-12-28T11:00:00Z'),"
                                                                      + " cml.dateKey('2026-12-28T10:00:00Z') < cml.dateKey('2026-12-28T10:00:00.5Z'),"
                                                                      + " cml.dateKey('2026-12-28') < cml.dateKey('2026-12-28T00:00:01'),"
                                                                      + " cml.dateKey('10:00:00-03:00') == cml.dateKey('13:00:00Z'),"
                                                                      + " cml.dateKey('09:59:59') < cml.dateKey('10:00:00')]"));
        assertNull(evaluate("cml.dateKey(null)"));
        assertThrows(RuntimeExpressionException.class, () -> evaluate("cml.dateKey('abc')"));
    }

    @Test
    public void testFormatDateOfDatesAndTimes() {
        assertEquals("31/01/2020", evaluate("cml.formatDate('2020-01-31', 'dd/MM/yyyy')"));
        assertEquals("10:30", evaluate("cml.formatDate('2020-01-31T10:30:00', 'HH:mm')"));
        assertEquals("2026-03-20", evaluate("cml.formatDate(cml.parseDate('20/03/2026', 'dd/MM/yyyy'), 'yyyy-MM-dd')"));
        assertEquals("31 Jan 2020", evaluate("cml.formatDateLocale('2020-01-31', 'dd MMM yyyy', 'en')"));
    }

    @Test
    public void testParseDateTime() {
        assertEquals("2020-01-31", evaluate("cml.parseDateTime('01/31/2020', 'MM/dd/yyyy', 'Date')"));
        assertEquals("2026-10-08", evaluate("cml.parseDateTime('2026-10-08T10:00:00Z', null, 'Date')"));
        assertEquals("2026-10-08T10:00:00Z", evaluate("cml.parseDateTime('2026-10-08T10:00:00Z', null, 'DateTime')"));
        assertEquals("2020-01-31T10:30:00",
                evaluate("cml.parseDateTime('2020-01-31 10:30', 'yyyy-MM-dd HH:mm', 'LocalDateTime')"));
        assertEquals("1970-01-01T00:01:00Z", evaluate("cml.parseDateTime(60, null, 'DateTime')"));
        assertNull(evaluate("cml.parseDateTime(null, null, 'Date')"));
    }

    @Test
    public void testDateAdd() {
        assertEquals("2020-02-01", evaluate("cml.dateAdd('2020-01-31', 'P1D')"));
        assertEquals("2020-02-29", evaluate("cml.dateAdd('2020-01-31', 'P1M')"));
        assertEquals("2020-01-30", evaluate("cml.dateAdd('2020-01-31', '-P1D')"));
        assertEquals("2020-01-30", evaluate("cml.dateAdd('2020-01-31', 'P-1D')"));
        assertEquals("2020-02-01", evaluate("cml.dateAdd('2020-01-31', '-P-1D')"));
        assertEquals("2026-10-08T08:00:00Z", evaluate("cml.dateAdd('2026-10-08T10:00:00Z', '-PT2H')"));
    }

    @Test
    public void testDateShift() {
        assertEquals("2020-07-15T14:00:00+02:00", evaluate("cml.dateShift('2020-07-15T12:00:00Z', 'Europe/Paris')"));
        assertEquals("2020-07-15T09:00:00-03:00", evaluate("cml.dateShift('2020-07-15T12:00:00', '-03:00')"));
        assertNull(evaluate("cml.dateShift(null, 'Europe/Paris')"));
        assertThrows(RuntimeExpressionException.class, () -> evaluate("cml.dateShift('2020-07-15', 'Europe/Paris')"));
        assertThrows(RuntimeExpressionException.class, () -> evaluate("cml.dateShift('2020-07-15T12:00:00Z', 'x')"));
    }

    @Test
    public void testDateAddInZone() {
        // to summer time on 2020-03-29
        assertEquals("2020-03-29T13:00:00+02:00",
                evaluate("cml.dateAddInZone('2020-03-28T13:00:00+01:00', 'P1D', 'Europe/Paris')"));
        assertEquals("2020-03-29T13:00:00+01:00", evaluate("cml.dateAdd('2020-03-28T13:00:00+01:00', 'P1D')"));
        assertNull(evaluate("cml.dateAddInZone(null, 'P1D', 'Europe/Paris')"));
    }

    @Test
    public void testDatePart() {
        assertEquals(2020, ((Number) evaluate("cml.datePart('2020-05-31', 'year')")).intValue());
        assertEquals(2, ((Number) evaluate("cml.datePart('2020-05-31', 'quarter')")).intValue());
        assertEquals(12, ((Number) evaluate("cml.datePart('12:30:00', 'hour')")).intValue());
        // a part a date or time does not have is null
        assertNull(evaluate("cml.datePart('12:30:00', 'quarter')"));
        assertNull(evaluate("cml.datePart('2020-05-31', 'hour')"));
    }

    private String evaluateJson(String expression) {
        return context.resolveLanguage("datasonnet")
                .createExpression(expression, new Object[] {
                        String.class, null, MediaTypes.APPLICATION_JSON_VALUE, MediaTypes.APPLICATION_JSON_VALUE })
                .evaluate(new DefaultExchange(context), String.class);
    }

    private Object evaluate(String expression) {
        Exchange exchange = new DefaultExchange(context);
        return context.resolveLanguage("datasonnet")
                .createExpression(expression, new Object[] {
                        Object.class, null, MediaTypes.APPLICATION_JSON_VALUE, MediaTypes.APPLICATION_JAVA_VALUE })
                .evaluate(exchange, Object.class);
    }

    private Object sendAndGetResult(String uri, Object body) {
        template.sendBody(uri, body);
        MockEndpoint mock = getMockEndpoint("mock:result");
        Exchange exchange = mock.assertExchangeReceived(mock.getReceivedCounter() - 1);
        return exchange.getMessage().getBody();
    }
}
