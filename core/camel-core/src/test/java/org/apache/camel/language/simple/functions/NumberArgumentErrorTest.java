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
package org.apache.camel.language.simple.functions;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.ExchangeTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A missing value and a value of the wrong type are different mistakes with different fixes, so the error of a number
 * argument tells which one it is, and which argument has it.
 */
public class NumberArgumentErrorTest extends ExchangeTestSupport {

    @BeforeEach
    public void setMessage() {
        exchange.getMessage().setBody("abc");
        exchange.getMessage().setHeader("list", new ArrayList<>(List.of("a", "b")));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "${collate(ARG)}         | collate number",
            "${skip(ARG)}            | skip number",
            "${substring(ARG)}       | substring number",
            "${substring(1,ARG)}     | substring number",
            "${range(ARG,5)}         | range",
            "${range(1,ARG)}         | range",
            "${random(ARG,5)}        | random(min,max) min",
            "${random(1,ARG)}        | random(min,max) max",
            "${pad(${body},ARG)}     | pad length" })
    public void testNumberArgument(String function, String what) {
        assertEquals(what + " expression evaluated to null: ${header.none} has no value",
                error(function.replace("ARG", "${header.none}")));
        assertEquals(what + " expression is not a number: ${header.list} gives java.util.ArrayList, which cannot be"
                     + " converted to a number",
                error(function.replace("ARG", "${header.list}")));
    }

    @Test
    public void testIncrementAndDecrement() {
        String message = error("${header.none}++");
        assertTrue(message.contains("as a number: there is no value, set it to a number first"), message);

        message = error("${header.list}--");
        assertTrue(message.contains("as a number: found java.util.ArrayList with value [a, b], use a value that is a number"),
                message);
    }

    @Test
    public void testIncrementLimitsTheValue() {
        exchange.getMessage().setHeader("list", new ArrayList<>(List.of("x".repeat(500))));

        String message = error("${header.list}++");
        assertTrue(message.contains("x".repeat(99) + "..., use a value"), message);
        assertFalse(message.contains("x".repeat(100)), message);
    }

    @Test
    public void testArgumentIsEvaluatedOnce() {
        // a bean that gives a number the second time must not run again for the error
        AtomicInteger calls = new AtomicInteger();
        context.getRegistry().bind("seq", new Sequence(calls));

        assertEquals("skip number expression evaluated to null: ${bean:seq?method=next} has no value",
                error("${skip(${bean:seq?method=next})}"));
        assertEquals(1, calls.get());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "${substring(${header.none},${bean:seq?method=next})}",
            "${range(${header.none},${bean:seq?method=next})}",
            "${random(${header.none},${bean:seq?method=next})}" })
    public void testSecondArgumentIsNotEvaluatedWhenTheFirstIsNotValid(String function) {
        AtomicInteger calls = new AtomicInteger();
        context.getRegistry().bind("seq", new Sequence(calls));

        String message = error(function);
        assertTrue(message.contains("evaluated to null: ${header.none} has no value"), message);
        assertEquals(0, calls.get());
    }

    @Test
    public void testNaN() {
        exchange.getMessage().setHeader("list", Double.NaN);

        assertEquals("range expression is not a number: ${header.list} gives NaN", error("${range(1,${header.list})}"));
    }

    @Test
    public void testAnonymousClassHasAName() {
        exchange.getMessage().setHeader("list", new ArrayList<>() {
        });

        String message = error("${skip(${header.list})}");
        assertTrue(message.contains("gives " + getClass().getName() + "$"), message);
    }

    @Test
    public void testFailingToStringDoesNotHideTheError() {
        exchange.getMessage().setHeader("list", new ArrayList<>() {
            @Override
            public String toString() {
                throw new IllegalStateException("closed");
            }
        });

        String message = error("${header.list}++");
        assertTrue(message.contains("as a number: found "), message);
        assertTrue(message.contains("(not available: java.lang.IllegalStateException)"), message);
    }

    public static class Sequence {
        private final AtomicInteger calls;

        Sequence(AtomicInteger calls) {
            this.calls = calls;
        }

        public Integer next() {
            return calls.incrementAndGet() == 1 ? null : 5;
        }
    }

    private String error(String expression) {
        Throwable e = assertThrows(Exception.class,
                () -> context.resolveLanguage("simple").createExpression(expression).evaluate(exchange, Object.class));
        // ++ and -- wrap the error
        return e.getCause() != null ? e.getCause().getMessage() : e.getMessage();
    }
}
