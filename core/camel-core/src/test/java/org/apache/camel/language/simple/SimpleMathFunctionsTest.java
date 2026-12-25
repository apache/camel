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

import java.math.BigDecimal;
import java.util.List;

import org.apache.camel.LanguageTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-28826: the math functions read decimal numbers, and a value that is not a number fails with an error that names
 * the function and the argument, and says that Simple has no arithmetic operators when the argument has one.
 */
public class SimpleMathFunctionsTest extends LanguageTestSupport {

    @Override
    protected String getLanguageName() {
        return "simple";
    }

    private Object evaluate(String simple) {
        return context.resolveLanguage("simple").createExpression(simple).evaluate(exchange, Object.class);
    }

    private String error(String simple) {
        Exception e = assertThrows(Exception.class, () -> evaluate(simple));
        Throwable t = e;
        while (t.getCause() != null) {
            t = t.getCause();
        }
        assertTrue(t instanceof IllegalArgumentException, t.toString());
        return t.getMessage();
    }

    @Test
    public void testDecimals() {
        // before, sum, max and min left out 12.5 without a word, and gave null
        assertEquals(new BigDecimal("32.5"), evaluate("${sum(12.5, 20.0)}"));
        assertEquals(new BigDecimal("0.3"), evaluate("${sum(0.1, 0.2)}"));
        assertEquals(new BigDecimal("2.5"), evaluate("${max(1.5, 2.5)}"));
        assertEquals(new BigDecimal("1.5"), evaluate("${min(1.5, 2.5)}"));
        assertEquals(new BigDecimal("1.5"), evaluate("${abs(1.5)}"));
        assertEquals(new BigDecimal("1.5"), evaluate("${abs(-1.5)}"));

        // a whole number result is a Long, as before
        assertEquals(3L, evaluate("${sum(1.5, 1.5)}"));
        assertEquals(7L, evaluate("${sum(3, 4)}"));
        assertEquals(2L, evaluate("${average(1.5, 2.5)}"));
        assertEquals(5L, evaluate("${abs(-5)}"));
        assertEquals(6L, evaluate("${floor(6.8)}"));
        assertEquals(7L, evaluate("${ceil(6.1)}"));

        exchange.getMessage().setBody(List.of(new BigDecimal("12.5"), 20, "7.25"));
        assertEquals(new BigDecimal("39.75"), evaluate("${sum()}"));
        assertEquals(20L, evaluate("${max()}"));
        assertEquals(new BigDecimal("7.25"), evaluate("${min()}"));
        assertEquals(new BigDecimal("13.25"), evaluate("${average()}"));
    }

    @Test
    public void testAverageIsNotTruncated() {
        // the division of whole numbers gave 1 before
        assertEquals(new BigDecimal("1.5"), evaluate("${average(1, 2)}"));
        assertEquals(2L, evaluate("${average(1, 2, 3)}"));
        assertEquals(new BigDecimal("0.6666666666666667"), evaluate("${average(0, 1, 1)}"));
    }

    @Test
    public void testNoValues() {
        exchange.getMessage().setBody(null);
        assertNull(evaluate("${sum()}"));
        assertNull(evaluate("${abs()}"));
        exchange.getMessage().setBody("");
        assertNull(evaluate("${average()}"));
        assertNull(evaluate("${floor()}"));
    }

    @Test
    public void testArithmeticIsAClearError() {
        assertEquals("Function round: the argument 3 * 12.5 is not a number. Simple has no arithmetic operators"
                     + " (+ - * /): calculate in another language, such as groovy",
                error("${round(3 * 12.5, 2)}"));
        assertTrue(error("${round(3*12.5)}").contains("Simple has no arithmetic operators"));
        assertEquals("Function sum: the argument 3*12.5 is not a number. Simple has no arithmetic operators"
                     + " (+ - * /): calculate in another language, such as groovy",
                error("${sum(3*12.5, 1*20.0)}"));
        assertTrue(error("${abs(-3 * 2)}").startsWith("Function abs: the argument -3 * 2 is not a number. Simple has"));
        assertTrue(error("${floor(3 / 2)}").startsWith("Function floor: the argument 3 / 2 is not a number. Simple"));
        assertTrue(error("${ceil(1 + 2)}").startsWith("Function ceil: the argument 1 + 2 is not a number. Simple"));
        assertTrue(error("${max(1, 2 - 1)}").startsWith("Function max: the argument 2 - 1 is not a number. Simple"));
        assertTrue(error("${min(2 * 3)}").startsWith("Function min: the argument 2 * 3 is not a number. Simple"));
        assertTrue(error("${average(2 * 3, 1)}").startsWith("Function average: the argument 2 * 3 is not a number"));

        // the operator is between functions: the error shows what the argument gives
        exchange.getMessage().setHeader("qty", "3");
        exchange.getMessage().setHeader("price", "12.5");
        assertEquals("Function round: the argument ${header.qty} * ${header.price} gives 3 * 12.5, which is not a"
                     + " number. Simple has no arithmetic operators (+ - * /): calculate in another language, such as"
                     + " groovy",
                error("${round(${header.qty} * ${header.price}, 2)}"));
    }

    @Test
    public void testNotANumberIsAClearError() {
        // a value with a dash, such as a date, is not called a calculation: the argument has no operator
        exchange.getMessage().setHeader("date", "2026-12-23");
        String message = error("${abs(${header.date})}");
        assertEquals("Function abs: the argument ${header.date} gives 2026-12-23, which is not a number", message);

        exchange.getMessage().setBody("abc");
        assertEquals("Function round: the message body abc is not a number", error("${round()}"));
        // before, sum, min, max and average left out a value that is not a number
        exchange.getMessage().setBody(List.of("4", "seven"));
        assertEquals("Function sum: the argument ${body} gives seven, which is not a number",
                error("${sum(${body})}"));
        assertFalse(error("${max()}").contains("arithmetic"));
    }

    @Test
    public void testFunctionInsideRoundNeedsDollarBraces() {
        assertTrue(error("${round(sum(1,2), 2)}")
                .endsWith("a function inside an argument needs ${...}, such as ${round(${sum(1,2)},2)}"));
        assertEquals("3.00", evaluate("${round(${sum(1,2)}, 2)}"));
    }
}
