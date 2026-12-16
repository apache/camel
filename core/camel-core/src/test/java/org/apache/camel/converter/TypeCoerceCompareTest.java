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
package org.apache.camel.converter;

import java.math.BigDecimal;
import java.math.BigInteger;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.TypeConverter;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.ObjectHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class TypeCoerceCompareTest extends ContextTestSupport {

    @Test
    public void testCompareStringString() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "40", "7") > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "40", "7.5") > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, "40", "40"));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "7", "40") < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "7.5", "40") < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, "7.5", "7.5"));
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, "7.5", "7.5"));
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, "7.0", "7"));
    }

    @Test
    void testCompareNumbersOfDifferentTypesWithDecimals() {
        TypeConverter tc = context.getTypeConverter();
        // the decimals must not be dropped when the two numbers have different types
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 2.5d, 2) > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 2, 2.5d) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, -0.9d, 0) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 0.01d, 0L) > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 2.5f, 2L) > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, new BigDecimal("100.50"), 100) > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, new BigDecimal("2.5"), 2.0d) > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, new BigDecimal("2.5"), "2") > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "2", new BigDecimal("2.5")) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, new BigInteger("12345678901234567890"), Long.MAX_VALUE) > 0);
        // equal values of different types are still equal
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 2.0d, 2));
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, new BigDecimal("2.50"), 2.5d));
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 0.1f, 0.1d));
        // there is no fast path for two BigDecimal or two BigInteger values either
        assertTrue(ObjectHelper.typeCoerceCompare(tc, new BigDecimal("2.5"), new BigDecimal("2.4")) > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, new BigInteger("18446744073709551617"), BigInteger.TWO) > 0);
        // infinity against a finite value that is too large for a double
        assertTrue(ObjectHelper.typeCoerceCompare(tc, Double.POSITIVE_INFINITY, new BigDecimal("1e400")) > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, new BigDecimal("-1e400"), Double.NEGATIVE_INFINITY) > 0);
    }

    @Test
    void testCompareFloatingPointAndBigDecimal() {
        TypeConverter tc = context.getTypeConverter();
        BigDecimal tenth = new BigDecimal("0.1");
        BigDecimal justAbove = new BigDecimal("0.100000000000000001");
        assertTrue(ObjectHelper.typeCoerceEquals(tc, 0.1d, tenth));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, tenth, 0.1f));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 0.1d, justAbove) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, justAbove, 0.1d) > 0);
        assertFalse(ObjectHelper.typeCoerceEquals(tc, Double.NaN, tenth));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, Float.NEGATIVE_INFINITY, tenth) < 0);
    }

    @Test
    void testEqualsNumbersOfDifferentTypesWithDecimals() {
        TypeConverter tc = context.getTypeConverter();
        assertFalse(ObjectHelper.typeCoerceEquals(tc, 2.5d, 2));
        assertFalse(ObjectHelper.typeCoerceEquals(tc, 2, 2.5d));
        assertFalse(ObjectHelper.typeCoerceEquals(tc, new BigDecimal("99.99"), 99L));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, 2.0d, 2));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, 2, 2.0f));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, new BigDecimal("2.50"), 2.5d));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, new BigDecimal("2.50"), new BigDecimal("2.5")));
        assertFalse(ObjectHelper.typeCoerceEquals(tc, new BigDecimal("2.51"), new BigDecimal("2.5")));
    }

    @Test
    void testEqualsNumberAndNumericStringWrittenDifferently() {
        TypeConverter tc = context.getTypeConverter();
        // a number and a numeric String with the same value are equal, as <= and >= say, also when they are not
        // written the same way
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, new BigDecimal("10.00"), "10"));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, new BigDecimal("10.00"), "10"));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, "10", new BigDecimal("10.00")));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, new BigDecimal("10"), "10.0"));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, "10.00", 10));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, 10, "10.0"));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, 10L, "1e1"));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, "1e1", 10L));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, 10, " 10"));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, (short) 3, "3.0"));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, BigInteger.TEN, "10.0"));
        // a double was already compared with a numeric String by its value
        assertTrue(ObjectHelper.typeCoerceEquals(tc, 10d, "10.0"));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, 10d, "1e1"));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, 10d, " 10"));
        // other values, text that is not a number, and null are not equal
        assertFalse(ObjectHelper.typeCoerceEquals(tc, new BigDecimal("10.00"), "10.01"));
        assertFalse(ObjectHelper.typeCoerceEquals(tc, 10, "10.5"));
        assertFalse(ObjectHelper.typeCoerceEquals(tc, "10.5", 10));
        assertFalse(ObjectHelper.typeCoerceEquals(tc, 10, "ten"));
        assertFalse(ObjectHelper.typeCoerceEquals(tc, new BigDecimal("10"), ""));
        assertFalse(ObjectHelper.typeCoerceEquals(tc, 10, null));
        assertFalse(ObjectHelper.typeCoerceEquals(tc, null, "10"));
    }

    @Test
    void testCompareNumberAndNumericStringWithSpaceOrExponent() {
        TypeConverter tc = context.getTypeConverter();
        // compared by their exact values, as == compares them, and not as doubles
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 9007199254740993L, " 9007199254740992") > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, " 9007199254740992", 9007199254740993L) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, new BigDecimal("1.00000000000000001"), "1e0") > 0);
        assertFalse(ObjectHelper.typeCoerceEquals(tc, new BigDecimal("1.00000000000000001"), "1e0"));
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 10, " 1e1 "));
    }

    @Test
    void testEqualsNumberAndTextThatIsNotANumber() {
        TypeConverter tc = context.getTypeConverter();
        // text made of the characters of a number is not always a number
        for (String text : new String[] {
                "-", "+", ".", "e", "1e", "1e+", "e1", "--1", "+-1", "1.2.3", "1e1.5", "2026-10-26" }) {
            assertFalse(ObjectHelper.typeCoerceEquals(tc, 1, text), text);
            assertFalse(ObjectHelper.typeCoerceEquals(tc, text, BigDecimal.ONE), text);
        }
        // a sign, a decimal point at either end, and an exponent with a sign are numbers, as BigDecimal parses them
        assertTrue(ObjectHelper.typeCoerceEquals(tc, 10, "+10"));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, 10, "10."));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, new BigDecimal("0.5"), ".5"));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, -10, "-1e+1"));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, new BigDecimal("0.01"), "1E-2"));
    }

    @Test
    void testEqualsNumberAndTooLongNumericString() {
        TypeConverter tc = context.getTypeConverter();
        // text of up to 1000 characters is compared as a number; longer text is not parsed, as parsing a BigDecimal
        // takes time that grows with the square of the number of digits
        String longest = "0".repeat(996) + "10.0";
        assertTrue(ObjectHelper.typeCoerceEquals(tc, 10, longest));
        assertTrue(ObjectHelper.typeCoerceEquals(tc, longest, 10L));
        assertFalse(ObjectHelper.typeCoerceEquals(tc, 10, "0" + longest));
    }

    @Test
    public void testCompareStringStringTooBigForLong() {
        TypeConverter tc = context.getTypeConverter();
        // numbers such as bank account numbers have more digits than a long can hold
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, "12345678901234567890", "12345678901234567890"));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "12345678901234567891", "12345678901234567890") > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "12345678901234567890", "12345678901234567891") < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "12345678901234567890", "7") > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "7", "12345678901234567890") < 0);
    }

    @Test
    public void testCompareStringNumberTooBigForLong() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "12345678901234567890", 7L) > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7L, "12345678901234567890") < 0);
        // does not fit in an int, but still fits in a long
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "99999999999", 7) > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7, "99999999999") < 0);
    }

    @Test
    public void testCompareStringInteger() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "40", 7) > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, "40", 40));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "7", 40) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "7.5", 40) < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, "7.0", 7));
    }

    @Test
    public void testCompareStringLong() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "40", 7L) > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, "40", 40L));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "7", 40L) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "7.5", 40L) < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, "7.0", 7L));
    }

    @Test
    public void testCompareStringDouble() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "40", 7d) > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "40", 7.5d) > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, "40", 40d));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "7", 40d) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "7.5", 40d) < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, "7.5", 7.5d));
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, "7.5", 7.5d));
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, "7.0", 7d));
    }

    @Test
    public void testCompareStringFloat() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "40", 7f) > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "40", 7.5f) > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, "40", 40f));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "7", 40f) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, "7.5", 40f) < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, "7.5", 7.5f));
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, "7.5", 7.5f));
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, "7.0", 7f));
    }

    @Test
    public void testCompareIntegerString() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40, "7") > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40, "7.5") > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 40, "40"));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7, "40") < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7, "7.5") < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7, "7"));
    }

    @Test
    public void testCompareLongString() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40L, "7") > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40L, "7.5") > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 40L, "40"));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7L, "40") < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7L, "7.5") < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7L, "7"));
    }

    @Test
    public void testCompareDoubleString() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40d, "7") > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40.5d, "7.5") > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 40d, "40"));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7d, "40.5") < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7.5d, "40") < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7.5d, "7.5"));
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7.5d, "7.5"));
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7.0d, "7"));
    }

    @Test
    public void testCompareFloatString() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40f, "7") > 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40.5f, "7.5") > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 40f, "40"));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7f, "40.5") < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7.5f, "40") < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7.5f, "7.5"));
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7.5f, "7.5"));
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7.0f, "7"));
    }

    @Test
    public void testCompareIntegerInteger() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40, 7) > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 40, 40));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7, 40) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 8, 40) < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7, 7));
    }

    @Test
    public void testCompareLongLong() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40L, 7L) > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 40L, 40L));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7L, 40L) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 8L, 40L) < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7L, 7L));
    }

    @Test
    public void testCompareIntegerLong() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40, 7L) > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 40, 40L));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7, 40L) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 8, 40L) < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7, 7L));
    }

    @Test
    public void testCompareLongInteger() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40L, 7) > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 40L, 40));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7L, 40) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 8L, 40) < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7L, 7));
    }

    @Test
    public void testCompareDoubleInteger() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40.5d, 7) > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 40d, 40));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7.5d, 40) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 8d, 40) < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7d, 7));
    }

    @Test
    public void testCompareIntegerDouble() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40, 7.5d) > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 40, 40.0d));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7, 40d) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 8, 40d) < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7, 7d));
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7, 7.0d));
    }

    @Test
    public void testCompareDoubleLong() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40.5d, 7L) > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 40d, 40L));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7.5d, 40L) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 8d, 40L) < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7d, 7L));
    }

    @Test
    public void testCompareLongDouble() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40L, 7.5d) > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 40L, 40d));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7L, 40.5d) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 8L, 40d) < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7L, 7d));
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7L, 7.0d));
    }

    @Test
    public void testCompareFloatInteger() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40.5f, 7) > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 40f, 40));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7.5f, 40) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 8f, 40) < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7f, 7));
    }

    @Test
    public void testCompareIntegerFloat() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40, 7.5f) > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 40, 40f));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7, 40.0f) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 8, 40f) < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7, 7.0f));
    }

    @Test
    public void testCompareFloatLong() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40.5f, 7L) > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 40f, 40L));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7.5f, 40L) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 8f, 40L) < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7f, 7L));
    }

    @Test
    public void testCompareLongFloat() {
        TypeConverter tc = context.getTypeConverter();
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 40L, 7.5f) > 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 40L, 40.0f));
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 7L, 40f) < 0);
        assertTrue(ObjectHelper.typeCoerceCompare(tc, 8L, 40f) < 0);
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7L, 7f));
        assertEquals(0, ObjectHelper.typeCoerceCompare(tc, 7L, 7.0f));
    }

    @Test
    public void testPredicate() throws Exception {
        getMockEndpoint("mock:match").expectedBodiesReceived("40", "8", "7.5", 41f, 8f, 7.5f);
        getMockEndpoint("mock:other").expectedBodiesReceived("6", "1", 5f, 2f);

        // string
        template.sendBody("direct:start", "40");
        template.sendBody("direct:start", "8");
        template.sendBody("direct:start", "7.5");
        template.sendBody("direct:start", "6");
        template.sendBody("direct:start", "1");

        // float
        template.sendBody("direct:start", 41f);
        template.sendBody("direct:start", 8f);
        template.sendBody("direct:start", 7.5f);
        template.sendBody("direct:start", 5f);
        template.sendBody("direct:start", 2f);

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testPredicate2() throws Exception {
        getMockEndpoint("mock:match2").expectedBodiesReceived("40", "8", "7.0", 41f, 8f, 7.0f);
        getMockEndpoint("mock:other2").expectedBodiesReceived("6", "1", 5f, 2f);

        // string
        template.sendBody("direct:start2", "40");
        template.sendBody("direct:start2", "8");
        template.sendBody("direct:start2", "7.0");
        template.sendBody("direct:start2", "6");
        template.sendBody("direct:start2", "1");

        // float
        template.sendBody("direct:start2", 41f);
        template.sendBody("direct:start2", 8f);
        template.sendBody("direct:start2", 7.0f);
        template.sendBody("direct:start2", 5f);
        template.sendBody("direct:start2", 2f);

        assertMockEndpointsSatisfied();
    }

    @Override
    protected RoutesBuilder createRouteBuilder() throws Exception {
        return new RouteBuilder() {
            @Override
            public void configure() throws Exception {
                from("direct:start")
                    .setProperty("left", simple("${body}"))
                    .setProperty("right", simple("7.5"))
                    .choice()
                        .when(simple("${exchangeProperty.left} >= ${exchangeProperty.right}"))
                            .to("mock:match")
                        .otherwise()
                            .to("mock:other")
                        .end();

                from("direct:start2")
                    .setProperty("left", simple("${body}"))
                    .setProperty("right", simple("7"))
                    .choice()
                        .when(simple("${exchangeProperty.left} >= ${exchangeProperty.right}"))
                            .to("mock:match2")
                        .otherwise()
                            .to("mock:other2")
                        .end();
            }
        };
    }
}
