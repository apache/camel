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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.LanguageTestSupport;
import org.apache.camel.Predicate;
import org.apache.camel.impl.engine.DefaultClassResolver;
import org.apache.camel.language.simple.types.SimpleIllegalSyntaxException;
import org.apache.camel.spi.Registry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class SimpleOperatorTest extends LanguageTestSupport {

    @Override
    protected Registry createCamelRegistry() throws Exception {
        Registry jndi = super.createCamelRegistry();
        jndi.bind("generator", new MyFileNameGenerator());
        return jndi;
    }

    @Test
    public void testValueWithSpace() {
        exchange.getIn().setBody("Hello Big World");
        assertPredicate("${in.body} == 'Hello Big World'", true);
        assertPredicate("${in.body} == ${body}", true);
    }

    @Test
    public void testNullValue() {
        exchange.getIn().setBody("Value");
        assertPredicate("${in.body} != null", true);
        assertPredicate("${body} == null", false);

        exchange.getIn().setBody(null);
        assertPredicate("${in.body} == null", true);
        assertPredicate("${body} != null", false);
    }

    @Test
    public void testEmptyValue() {
        exchange.getIn().setBody("");
        assertPredicate("${in.body} == null", false);
        assertPredicate("${body} == null", false);

        exchange.getIn().setBody("");
        assertPredicate("${in.body} == ''", true);
        assertPredicate("${body} == \"\"", true);

        exchange.getIn().setBody(" ");
        assertPredicate("${in.body} == ''", false);
        assertPredicate("${body} == \"\"", false);

        exchange.getIn().setBody("Value");
        assertPredicate("${in.body} == ''", false);
        assertPredicate("${body} == \"\"", false);
    }

    @Test
    public void testAnd() {
        assertPredicate("${in.header.foo} == 'abc' && ${in.header.bar} == 123", true);
        assertPredicate("${in.header.foo} == 'abc' && ${in.header.bar} == 444", false);
        assertPredicate("${in.header.foo} == 'def' && ${in.header.bar} == 123", false);
        assertPredicate("${in.header.foo} == 'def' && ${in.header.bar} == 444", false);

        assertPredicate("${in.header.foo} == 'abc' && ${in.header.bar} > 100", true);
        assertPredicate("${in.header.foo} == 'abc' && ${in.header.bar} < 200", true);
    }

    @Test
    public void testTwoAnd() {
        exchange.getIn().setBody("Hello World");
        assertPredicate("${in.header.foo} == 'abc' && ${in.header.bar} == 123 && ${body} == 'Hello World'", true);
        assertPredicate("${in.header.foo} == 'abc' && ${in.header.bar} == 123 && ${body} == 'Bye World'", false);
    }

    @Test
    public void testThreeAnd() {
        exchange.getIn().setBody("Hello World");
        assertPredicate(
                "${in.header.foo} == 'abc' && ${in.header.bar} == 123 && ${body} == 'Hello World' && ${in.header.xx} == null",
                true);
    }

    @Test
    public void testTwoOr() {
        exchange.getIn().setBody("Hello World");
        assertPredicate("${in.header.foo} == 'abc' || ${in.header.bar} == 44 || ${body} == 'Bye World'", true);
        assertPredicate("${in.header.foo} == 'xxx' || ${in.header.bar} == 44 || ${body} == 'Bye World'", false);
        assertPredicate("${in.header.foo} == 'xxx' || ${in.header.bar} == 44 || ${body} == 'Hello World'", true);
        assertPredicate("${in.header.foo} == 'xxx' || ${in.header.bar} == 123 || ${body} == 'Bye World'", true);
    }

    @Test
    public void testThreeOr() {
        exchange.getIn().setBody("Hello World");
        assertPredicate(
                "${in.header.foo} == 'xxx' || ${in.header.bar} == 44 || ${body} == 'Bye Moon' || ${body} contains 'World'",
                true);
        assertPredicate(
                "${in.header.foo} == 'xxx' || ${in.header.bar} == 44 || ${body} == 'Bye Moon' || ${body} contains 'Moon'",
                false);
        assertPredicate(
                "${in.header.foo} == 'abc' || ${in.header.bar} == 44 || ${body} == 'Bye Moon' || ${body} contains 'Moon'",
                true);
        assertPredicate(
                "${in.header.foo} == 'xxx' || ${in.header.bar} == 123 || ${body} == 'Bye Moon' || ${body} contains 'Moon'",
                true);
        assertPredicate(
                "${in.header.foo} == 'xxx' || ${in.header.bar} == 44 || ${body} == 'Hello World' || ${body} contains 'Moon'",
                true);
    }

    @Test
    public void testAndWithQuotation() {
        assertPredicate("${in.header.foo} == 'abc' && ${in.header.bar} == '123'", true);
        assertPredicate("${in.header.foo} == 'abc' && ${in.header.bar} == '444'", false);
        assertPredicate("${in.header.foo} == 'def' && ${in.header.bar} == '123'", false);
        assertPredicate("${in.header.foo} == 'def' && ${in.header.bar} == '444'", false);

        assertPredicate("${in.header.foo} == 'abc' && ${in.header.bar} > '100'", true);
        assertPredicate("${in.header.foo} == 'abc' && ${in.header.bar} < '200'", true);
    }

    @Test
    public void testOr() {
        assertPredicate("${in.header.foo} == 'abc' || ${in.header.bar} == 123", true);
        assertPredicate("${in.header.foo} == 'abc' || ${in.header.bar} == 444", true);
        assertPredicate("${in.header.foo} == 'def' || ${in.header.bar} == 123", true);
        assertPredicate("${in.header.foo} == 'def' || ${in.header.bar} == 444", false);

        assertPredicate("${in.header.foo} == 'abc' || ${in.header.bar} < 100", true);
        assertPredicate("${in.header.foo} == 'abc' || ${in.header.bar} < 200", true);
        assertPredicate("${in.header.foo} == 'def' || ${in.header.bar} < 200", true);
        assertPredicate("${in.header.foo} == 'def' || ${in.header.bar} < 100", false);
    }

    @Test
    public void testOrWithQuotation() {
        assertPredicate("${in.header.foo} == 'abc' || ${in.header.bar} == '123'", true);
        assertPredicate("${in.header.foo} == 'abc' || ${in.header.bar} == '444'", true);
        assertPredicate("${in.header.foo} == 'def' || ${in.header.bar} == '123'", true);
        assertPredicate("${in.header.foo} == 'def' || ${in.header.bar} == '444'", false);

        assertPredicate("${in.header.foo} == 'abc' || ${in.header.bar} < '100'", true);
        assertPredicate("${in.header.foo} == 'abc' || ${in.header.bar} < '200'", true);
        assertPredicate("${in.header.foo} == 'def' || ${in.header.bar} < '200'", true);
        assertPredicate("${in.header.foo} == 'def' || ${in.header.bar} < '100'", false);
    }

    @Test
    public void testEqualOperator() {
        // string to string comparison
        assertPredicate("${in.header.foo} == 'abc'", true);
        assertPredicate("${in.header.foo} == 'def'", false);
        assertPredicate("${in.header.foo} == '1'", false);

        // special with just minus sign
        assertPredicate("${in.header.foo} == '-'", false);
        assertPredicate("${in.header.bar} == '-'", false);

        // boolean to boolean comparison
        exchange.getIn().setHeader("bool", true);
        exchange.getIn().setHeader("booley", false);
        assertPredicate("${in.header.bool} == true", true);
        assertPredicate("${in.header.bool} == 'true'", true);
        assertPredicate("${in.header.booley} == false", true);
        assertPredicate("${in.header.booley} == 'false'", true);

        // integer to string comparison
        assertPredicate("${in.header.bar} == '123'", true);
        assertPredicate("${in.header.bar} == 123", true);
        assertPredicate("${in.header.bar} == '444'", false);
        assertPredicate("${in.header.bar} == 444", false);
        assertPredicate("${in.header.bar} == '1'", false);

        // should not need type conversion
        assertEquals(0, context.getTypeConverterRegistry().getStatistics().getAttemptCounter());
    }

    @Test
    public void testEqualIgnoreOperator() {
        // string to string comparison
        assertPredicate("${in.header.foo} equalsIgnoreCase 'abc'", true);
        assertPredicate("${in.header.foo} equalsIgnoreCase 'ABC'", true);
        assertPredicate("${in.header.foo} equalsIgnoreCase 'Abc'", true);
        assertPredicate("${in.header.foo} equalsIgnoreCase 'Def'", false);
        assertPredicate("${in.header.foo} equalsIgnoreCase '1'", false);

        // integer to string comparison
        assertPredicate("${in.header.bar} equalsIgnoreCase '123'", true);
        assertPredicate("${in.header.bar} equalsIgnoreCase 123", true);
        assertPredicate("${in.header.bar} equalsIgnoreCase '444'", false);
        assertPredicate("${in.header.bar} equalsIgnoreCase 444", false);
        assertPredicate("${in.header.bar} equalsIgnoreCase '1'", false);

        // special with just minus sign
        assertPredicate("${in.header.foo} equalsIgnoreCase '-'", false);
        assertPredicate("${in.header.bar} equalsIgnoreCase '-'", false);
    }

    @Test
    public void testNotEqualOperator() {
        // string to string comparison
        assertPredicate("${in.header.foo} != 'abc'", false);
        assertPredicate("${in.header.foo} != 'def'", true);
        assertPredicate("${in.header.foo} != '1'", true);

        // integer to string comparison
        assertPredicate("${in.header.bar} != '123'", false);
        assertPredicate("${in.header.bar} != 123", false);
        assertPredicate("${in.header.bar} != '444'", true);
        assertPredicate("${in.header.bar} != 444", true);
        assertPredicate("${in.header.bar} != '1'", true);

        // special with just minus sign
        assertPredicate("${in.header.foo} != '-'", true);
        assertPredicate("${in.header.bar} != '-'", true);
    }

    @Test
    public void testNotEqualIgnoreOperator() {
        // string to string comparison
        assertPredicate("${in.header.foo} !equalsIgnoreCase 'abc'", false);
        assertPredicate("${in.header.foo} !equalsIgnoreCase 'ABC'", false);
        assertPredicate("${in.header.foo} !equalsIgnoreCase 'Abc'", false);
        assertPredicate("${in.header.foo} !equalsIgnoreCase 'Def'", true);
        assertPredicate("${in.header.foo} !equalsIgnoreCase '1'", true);

        // integer to string comparison
        assertPredicate("${in.header.bar} !equalsIgnoreCase '123'", false);
        assertPredicate("${in.header.bar} !equalsIgnoreCase 123", false);
        assertPredicate("${in.header.bar} !equalsIgnoreCase '444'", true);
        assertPredicate("${in.header.bar} !equalsIgnoreCase 444", true);
        assertPredicate("${in.header.bar} !equalsIgnoreCase '1'", true);
    }

    @Test
    public void testFloatingNumber() {
        // set a String value
        exchange.getIn().setBody("0.02");

        assertPredicate("${body} > 0", true);
        assertPredicate("${body} < 0", false);

        assertPredicate("${body} > 0.00", true);
        assertPredicate("${body} < 0.00", false);

        assertPredicate("${body} > 0.01", true);
        assertPredicate("${body} < 0.01", false);

        assertPredicate("${body} > 0.02", false);
        assertPredicate("${body} < 0.02", false);

        assertPredicate("${body} == 0.02", true);
    }

    @Test
    public void testGreaterThanOperator() {
        // string to string comparison
        assertPredicate("${in.header.foo} > 'aaa'", true);
        assertPredicate("${in.header.foo} > 'def'", false);

        // integer to string comparison
        assertPredicate("${in.header.bar} > '100'", true);
        assertPredicate("${in.header.bar} > 100", true);
        assertPredicate("${in.header.bar} > '123'", false);
        assertPredicate("${in.header.bar} > 123", false);
        assertPredicate("${in.header.bar} > '200'", false);
    }

    @Test
    public void testGreaterThanStringToInt() {
        // set a String value
        exchange.getIn().setHeader("num", "70");

        // string to int comparison
        assertPredicate("${in.header.num} > 100", false);
        assertPredicate("${in.header.num} > 100", false);
        assertPredicate("${in.header.num} > 80", false);
        assertPredicate("${in.header.num} > 800", false);
        assertPredicate("${in.header.num} > 1", true);
        assertPredicate("${in.header.num} > 8", true);
        assertPredicate("${in.header.num} > 48", true);
        assertPredicate("${in.header.num} > 69", true);
        assertPredicate("${in.header.num} > 71", false);
        assertPredicate("${in.header.num} > 88", false);
        assertPredicate("${in.header.num} > 777", false);
    }

    @Test
    public void testLessThanStringToInt() {
        // set a String value
        exchange.getIn().setHeader("num", "70");

        // string to int comparison
        assertPredicate("${in.header.num} < 100", true);
        assertPredicate("${in.header.num} < 100", true);
        assertPredicate("${in.header.num} < 80", true);
        assertPredicate("${in.header.num} < 800", true);
        assertPredicate("${in.header.num} < 1", false);
        assertPredicate("${in.header.num} < 8", false);
        assertPredicate("${in.header.num} < 48", false);
        assertPredicate("${in.header.num} < 69", false);
        assertPredicate("${in.header.num} < 71", true);
        assertPredicate("${in.header.num} < 88", true);
        assertPredicate("${in.header.num} < 777", true);
    }

    @Test
    public void testGreaterThanOrEqualOperator() {
        // string to string comparison
        assertPredicate("${in.header.foo} >= 'aaa'", true);
        assertPredicate("${in.header.foo} >= 'abc'", true);
        assertPredicate("${in.header.foo} >= 'def'", false);

        // integer to string comparison
        assertPredicate("${in.header.bar} >= '100'", true);
        assertPredicate("${in.header.bar} >= 100", true);
        assertPredicate("${in.header.bar} >= '123'", true);
        assertPredicate("${in.header.bar} >= 123", true);
        assertPredicate("${in.header.bar} >= '200'", false);

        // special with just minus sign
        assertPredicate("${in.header.foo} >= '-'", true);
        assertPredicate("${in.header.bar} >= '-'", true);
    }

    @Test
    public void testLessThanOperator() {
        // string to string comparison
        assertPredicate("${in.header.foo} < 'aaa'", false);
        assertPredicate("${in.header.foo} < 'def'", true);

        // integer to string comparison
        assertPredicate("${in.header.bar} < '100'", false);
        assertPredicate("${in.header.bar} < 100", false);
        assertPredicate("${in.header.bar} < '123'", false);
        assertPredicate("${in.header.bar} < 123", false);
        assertPredicate("${in.header.bar} < '200'", true);
    }

    @Test
    public void testAgainstNegativeValue() {
        assertPredicate("${in.header.bar} == 123", true);
        assertPredicate("${in.header.bar} == -123", false);
        assertPredicate("${in.header.bar} equalsIgnoreCase 123", true);
        assertPredicate("${in.header.bar} equalsIgnoreCase -123", false);
        assertPredicate("${in.header.bar} > -123", true);
        assertPredicate("${in.header.bar} >= -123", true);
        assertPredicate("${in.header.bar} > 123", false);
        assertPredicate("${in.header.bar} >= 123", true);
        assertPredicate("${in.header.bar} < -123", false);
        assertPredicate("${in.header.bar} <= -123", false);
        assertPredicate("${in.header.bar} < 123", false);
        assertPredicate("${in.header.bar} <= 123", true);

        exchange.getIn().setHeader("strNum", "123");
        assertPredicate("${in.header.strNum} contains '123'", true);
        assertPredicate("${in.header.strNum} !contains '123'", false);
        assertPredicate("${in.header.strNum} contains '-123'", false);
        assertPredicate("${in.header.strNum} !contains '-123'", true);
        assertPredicate("${in.header.strNum} containsIgnoreCase '123'", true);
        assertPredicate("${in.header.strNum} containsIgnoreCase '-123'", false);

        exchange.getIn().setHeader("num", -123);
        assertPredicate("${in.header.num} == -123", true);
        assertPredicate("${in.header.num} == 123", false);
        assertPredicate("${in.header.num} equalsIgnoreCase -123", true);
        assertPredicate("${in.header.num} equalsIgnoreCase 123", false);
        assertPredicate("${in.header.num} > -123", false);
        assertPredicate("${in.header.num} >= -123", true);
        assertPredicate("${in.header.num} > 123", false);
        assertPredicate("${in.header.num} >= 123", false);
        assertPredicate("${in.header.num} < -123", false);
        assertPredicate("${in.header.num} <= -123", true);
        assertPredicate("${in.header.num} < 123", true);
        assertPredicate("${in.header.num} <= 123", true);

        exchange.getIn().setHeader("strNumNegative", "-123");
        assertPredicate("${in.header.strNumNegative} contains '123'", true);
        assertPredicate("${in.header.strNumNegative} !contains '123'", false);
        assertPredicate("${in.header.strNumNegative} contains '-123'", true);
        assertPredicate("${in.header.strNumNegative} !contains '-123'", false);
        assertPredicate("${in.header.strNumNegative} containsIgnoreCase '123'", true);
        assertPredicate("${in.header.strNumNegative} containsIgnoreCase '-123'", true);
    }

    @Test
    public void testLessThanOrEqualOperator() {
        // string to string comparison
        assertPredicate("${in.header.foo} <= 'aaa'", false);
        assertPredicate("${in.header.foo} <= 'abc'", true);
        assertPredicate("${in.header.foo} <= 'def'", true);

        // string to string
        exchange.getIn().setHeader("dude", "555");
        exchange.getIn().setHeader("dude2", "0099");
        assertPredicate("${in.header.dude} <= ${in.header.dude}", true);
        assertPredicate("${in.header.dude2} <= ${in.header.dude}", true);

        // integer to string comparison
        assertPredicate("${in.header.bar} <= '100'", false);
        assertPredicate("${in.header.bar} <= 100", false);
        assertPredicate("${in.header.bar} <= '123'", true);
        assertPredicate("${in.header.bar} <= 123", true);
        assertPredicate("${in.header.bar} <= '200'", true);

        // should not need type conversion
        assertEquals(0, context.getTypeConverterRegistry().getStatistics().getAttemptCounter());
    }

    @Test
    public void testTypeCoerceNoConversionNeeded() {
        // int to int comparison
        exchange.getIn().setHeader("num", 70);
        assertPredicate("${in.header.num} > 100", false);
        assertPredicate("${in.header.num} < 100", true);
        assertPredicate("${in.header.num} == 70", true);
        assertPredicate("${in.header.num} != 70", false);
        assertPredicate("${in.header.num} > 100", false);
        assertPredicate("${in.header.num} > 80", false);
        assertPredicate("${in.header.num} > 800", false);
        assertPredicate("${in.header.num} < 800", true);
        assertPredicate("${in.header.num} > 1", true);
        assertPredicate("${in.header.num} > 8", true);
        assertPredicate("${in.header.num} > 48", true);
        assertPredicate("${in.header.num} > 69", true);
        assertPredicate("${in.header.num} > 71", false);
        assertPredicate("${in.header.num} < 71", true);
        assertPredicate("${in.header.num} > 88", false);
        assertPredicate("${in.header.num} > 777", false);

        // String to int comparison
        exchange.getIn().setHeader("num", "70");
        assertPredicate("${in.header.num} > 100", false);
        assertPredicate("${in.header.num} < 100", true);
        assertPredicate("${in.header.num} == 70", true);
        assertPredicate("${in.header.num} != 70", false);
        assertPredicate("${in.header.num} > 100", false);
        assertPredicate("${in.header.num} > 80", false);
        assertPredicate("${in.header.num} > 800", false);
        assertPredicate("${in.header.num} < 800", true);
        assertPredicate("${in.header.num} > 1", true);
        assertPredicate("${in.header.num} > 8", true);
        assertPredicate("${in.header.num} > 48", true);
        assertPredicate("${in.header.num} > 69", true);
        assertPredicate("${in.header.num} > 71", false);
        assertPredicate("${in.header.num} < 71", true);
        assertPredicate("${in.header.num} > 88", false);
        assertPredicate("${in.header.num} > 777", false);

        // should not need type conversion
        assertEquals(0, context.getTypeConverterRegistry().getStatistics().getAttemptCounter());
    }

    @Test
    public void testIsNull() {
        assertPredicate("${in.header.foo} == null", false);
        assertPredicate("${in.header.none} == null", true);
    }

    @Test
    public void testIsNotNull() {
        assertPredicate("${in.header.foo} != null", true);
        assertPredicate("${in.header.none} != null", false);
    }

    @Test
    public void testRightOperatorIsSimpleLanguage() {
        // operator on right side is also using ${ } placeholders
        assertPredicate("${in.header.foo} == ${in.header.foo}", true);
        assertPredicate("${in.header.foo} == ${in.header.bar}", false);
    }

    @Test
    public void testRightOperatorIsBeanLanguage() {
        // operator on right side is also using ${ } placeholders
        assertPredicate("${in.header.foo} == ${bean:generator.generateFilename}", true);

        assertPredicate("${in.header.bar} == ${bean:generator.generateId}", true);
        assertPredicate("${in.header.bar} >= ${bean:generator.generateId}", true);
    }

    @Test
    public void testContains() {
        assertPredicate("${in.header.foo} contains 'a'", true);
        assertPredicate("${in.header.foo} contains 'ab'", true);
        assertPredicate("${in.header.foo} contains 'abc'", true);
        assertPredicate("${in.header.foo} contains 'def'", false);
    }

    @Test
    public void testContainsBracesInQuotedLiteral() {
        // a } inside a quoted literal is text, not the end of a function
        exchange.getMessage().setBody("{name:XOrder,items:[]}");
        assertPredicate("${body} contains '{name:XOrder}'", false);
        assertPredicate("${body} contains '{name:XOrder,'", true);
        assertPredicate("${body} contains '}'", true);
        assertPredicate("${body} contains \"[]}\"", true);
        assertPredicate("${body} contains '{'", true);
        assertPredicate("${body} == '{name:XOrder,items:[]}'", true);
        assertPredicate("${body} == '{name:XOrder,items:[]}' && ${body} contains '}'", true);
    }

    @Test
    public void testContainsNumberInString() {
        exchange.getMessage().setBody("The answer is 42 and is the answer to life the universe and everything");
        assertPredicate("${body} contains '42'", true);
        assertPredicate("${body} contains 42", true);
        assertPredicate("${body} contains '77'", false);
        assertPredicate("${body} contains 77", false);
    }

    @Test
    public void testNotContains() {
        assertPredicate("${in.header.foo} not contains 'a'", false);
        assertPredicate("${in.header.foo} not contains 'ab'", false);
        assertPredicate("${in.header.foo} not contains 'abc'", false);
        assertPredicate("${in.header.foo} not contains 'def'", true);
        assertPredicate("${in.header.foo} !contains 'a'", false);
        assertPredicate("${in.header.foo} !contains 'ab'", false);
        assertPredicate("${in.header.foo} !contains 'abc'", false);
        assertPredicate("${in.header.foo} !contains 'def'", true);
    }

    @Test
    public void testContainsIgnoreCase() {
        assertPredicate("${in.header.foo} ~~ 'A'", true);
        assertPredicate("${in.header.foo} ~~ 'Ab'", true);
        assertPredicate("${in.header.foo} ~~ 'Abc'", true);
        assertPredicate("${in.header.foo} ~~ 'defG'", false);
    }

    @Test
    public void testNotContainsIgnoreCase() {
        assertPredicate("${in.header.foo} !~~ 'A'", false);
        assertPredicate("${in.header.foo} !~~ 'Ab'", false);
        assertPredicate("${in.header.foo} !~~ 'Abc'", false);
        assertPredicate("${in.header.foo} !~~ 'defG'", true);
    }

    @Test
    public void testContainsIgnoreCaseWord() {
        // CAMEL-28474: containsIgnoreCase is the name of ~~, which stays as a deprecated alias
        assertPredicate("${in.header.foo} containsIgnoreCase 'Ab'", true);
        assertPredicate("${in.header.foo} containsIgnoreCase 'defG'", false);
        assertPredicate("${in.header.foo} !containsIgnoreCase 'Ab'", false);
        assertPredicate("${in.header.foo} !containsIgnoreCase 'defG'", true);
    }

    @Test
    public void testRegexFind() {
        // CAMEL-28474: =~ is a regex that matches a part of the value, as in Groovy, Perl, Ruby and Bash
        exchange.getIn().setHeader("country", "DK");
        assertPredicate("${in.header.country} =~ 'DK|SE'", true);
        assertPredicate("${in.header.country} =~ 'NO|DE'", false);
        assertPredicate("${in.header.foo} =~ 'b'", true);
        assertPredicate("${in.header.foo} =~ '^b'", false);
        assertPredicate("${in.header.foo} =~ '(?i)ABC'", true);
        assertPredicate("${in.header.bar} =~ '\\d{3}'", true);
        // its negation, also written as !~ as in Perl and Ruby
        assertPredicate("${in.header.country} !=~ 'DK|SE'", false);
        assertPredicate("${in.header.country} !=~ 'NO|DE'", true);
        assertPredicate("${in.header.country} !~ 'DK|SE'", false);
        assertPredicate("${in.header.country} !~ 'NO|DE'", true);
        // no value matches nothing
        assertPredicate("${in.header.missing} =~ '.*'", false);
        assertPredicate("${in.header.missing} !~ '.*'", true);
    }

    @Test
    public void testRegexMatchWholeValue() {
        // CAMEL-28474: ==~ is the same as regex, the whole value must match, as in Groovy
        assertPredicate("${in.header.foo} ==~ 'abc'", true);
        assertPredicate("${in.header.foo} ==~ 'b'", false);
        assertPredicate("${in.header.foo} ==~ 'a.*'", true);
        assertPredicate("${in.header.foo} regex 'b'", false);
    }

    @Test
    public void testEqualsIgnoreCaseWord() {
        // CAMEL-28474: equalsIgnoreCase is what =~ was
        assertPredicate("${in.header.foo} equalsIgnoreCase 'ABC'", true);
        assertPredicate("${in.header.foo} equalsIgnoreCase 'ABCD'", false);
        assertPredicate("${in.header.foo} !equalsIgnoreCase 'ABC'", false);
        assertPredicate("${in.header.foo} !equalsIgnoreCase 'ABCD'", true);
    }

    @Test
    public void testInList() {
        // CAMEL-28474: a list in parentheses, as Python and SQL write it
        exchange.getIn().setHeader("country", "SE");
        assertPredicate("${in.header.country} in ('DK', 'SE', 'NO', 'DE')", true);
        assertPredicate("${in.header.country} in ('DK','NO')", false);
        assertPredicate("${in.header.country} in (\"DK\", \"SE\")", true);
        assertPredicate("${in.header.country} !in ('DK', 'SE')", false);
        assertPredicate("${in.header.country} not in ('DK', 'NO')", true);
        assertPredicate("${in.header.bar} in (100, 123, 200)", true);
        assertPredicate("${in.header.bar} in (1,2,3)", false);
        assertPredicate("${in.header.bar} in (123)", true);
        assertPredicate("${in.header.country} in ('DK', ${in.header.country})", true);
        assertPredicate("${in.header.country} in ()", false);
        // a list, then more of the predicate
        assertPredicate("${in.header.country} in ('DK', 'SE') && ${in.header.foo} == 'abc'", true);
        assertPredicate("(${in.header.country} not in ('DK', 'SE') || ${in.header.foo} == 'abc')", true);
        // and inside ${ }, also in a group (CAMEL-28468)
        assertExpression("${header.country in ('DK', 'SE')}", "true");
        assertExpression("${(header.country in ['DK', 'SE'] or header.foo == 'x') and header.foo == 'abc'}", "true");
        assertExpression("${!(header.country in ('DK', 'NO'))}", "true");
    }

    @Test
    public void testInBracketList() {
        // CAMEL-28474: a list in brackets, as Groovy and Python write it
        exchange.getIn().setHeader("country", "SE");
        assertPredicate("${in.header.country} in ['DK', 'SE', 'NO', 'DE']", true);
        assertPredicate("${in.header.country} in ['DK','NO']", false);
        assertPredicate("${in.header.country} not in ['DK', 'NO']", true);
        assertPredicate("${in.header.country} !in ['DK', 'SE']", false);
        assertPredicate("${in.header.bar} in [100, 123, 200]", true);
        assertPredicate("${in.header.country} in ['DK', 'SE'] && ${in.header.foo} == 'abc'", true);
        assertPredicate("(${in.header.country} in ['DK', 'SE'] || ${in.header.foo} == 'x')", true);
        // brackets in text, and in a function, are not a list
        exchange.getIn().setHeader("text", "[a] b");
        assertPredicate("${in.header.text} == '[a] b'", true);
        assertPredicate("${in.header.text} contains '[a]'", true);
        exchange.getIn().setBody(java.util.Map.of("country", "SE"));
        assertPredicate("${body[country]} in ['DK', 'SE']", true);
        assertPredicate("${body[country]} in ('DK', 'SE')", true);
    }

    @Test
    public void testListMustQuoteText() {
        // CAMEL-28474: text in a list is quoted, as in Python, SQL and Groovy; the message shows the list quoted
        exchange.getIn().setHeader("country", "SE");
        SimpleIllegalSyntaxException e = assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.country} in (DK, SE, NO)", true));
        assertTrue(e.getMessage().contains("write ('DK', 'SE', 'NO')"), e.getMessage());
        e = assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.country} in [DK, 'SE', 3]", true));
        assertTrue(e.getMessage().contains("write ['DK', 'SE', 3]"), e.getMessage());
        // the brackets do not close a list in parentheses, and are not a group
        assertThrows(SimpleIllegalSyntaxException.class, () -> assertPredicate("${in.header.country} in ('DK', 'SE']", true));
        assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("[${in.header.country} == 'SE']", true));
    }

    @Test
    public void testInTextTrimsTheValues() {
        // CAMEL-28474: 'DK, SE' is DK and SE, so the space after a comma is not part of a value
        exchange.getIn().setHeader("country", "SE");
        assertPredicate("${in.header.country} in 'DK, SE'", true);
        assertPredicate("${in.header.country} !in 'DK, SE, NO, DE'", false);
        assertPredicate("${in.header.country} in 'DK,SE'", true);
    }

    @Test
    public void testIsNullAsInPythonAndSql() {
        // CAMEL-28474: is null, as Python and SQL write it
        assertPredicate("${in.header.missing} is null", true);
        assertPredicate("${in.header.foo} is null", false);
        assertPredicate("${in.header.missing} !is null", false);
        assertPredicate("${in.header.foo} !is null", true);
        assertPredicate("${in.header.foo} is 'String'", true);
    }

    @Test
    public void testLogicalWords() {
        // CAMEL-28474: and, or, not are the words for &&, || and !, as Python and SQL write them
        assertPredicate("${in.header.foo} == 'abc' and ${in.header.bar} == 123", true);
        assertPredicate("${in.header.foo} == 'abc' and ${in.header.bar} == 124", false);
        assertPredicate("${in.header.foo} == 'xyz' or ${in.header.bar} == 123", true);
        assertPredicate("not ${in.header.missing}", true);
        assertPredicate("not (${in.header.foo} == 'abc' or ${in.header.bar} == 1)", false);
        assertPredicate("${in.header.foo} == 'abc' and not (${in.header.bar} == 1)", true);
        // and binds tighter than or, as && does than ||
        assertPredicate("${in.header.foo} == 'abc' or ${in.header.bar} == 1 and ${in.header.bar} == 2", true);
        // the words are text in an expression, and in a quoted literal
        assertExpression("${in.header.foo} and or not", "abc and or not");
        exchange.getIn().setBody("this and that");
        assertPredicate("${body} == 'this and that'", true);
    }

    @Test
    public void testLogicalWordsInFunctionName() {
        // CAMEL-28474: and, or in the name of a function are text: they do not make the function a predicate
        exchange.getIn().setHeader("foo and bar", "abc");
        exchange.getIn().setHeader("rock or roll", "music");
        assertExpression("${header.foo and bar}", "abc");
        assertExpression("${header.rock or roll}", "music");
        // in a predicate inside the function they are operators
        assertExpression("${header.foo == 'abc' and header.bar == 123}", "true");
        assertExpression("${header.foo == 'xyz' or header.bar == 123}", "true");
        assertExpression("${header.foo == 'xyz' or header.bar == 124}", "false");
    }

    @Test
    public void testNotInInsideFunction() {
        // CAMEL-28474: not in inside ${ } negates the membership (before, header.foo not was the name of the header)
        assertExpression("${header.foo not in 'DK'}", "true");
        assertExpression("${header.foo not in 'abc,DK'}", "false");
    }

    @Test
    public void testListNeedsCommas() {
        // CAMEL-28474: a missing comma is a syntax error, not another list
        exchange.getIn().setBody("12");
        assertThrows(SimpleIllegalSyntaxException.class, () -> assertPredicate("${body} in (1 2)", false));
        exchange.getIn().setBody("abc");
        assertThrows(SimpleIllegalSyntaxException.class, () -> assertPredicate("${body} in ('abc' 'xyz')", false));
        assertThrows(SimpleIllegalSyntaxException.class, () -> assertPredicate("${body} in ['abc' 'xyz']", false));
        assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${body} in (${body} 'xyz')", false));
        assertThrows(SimpleIllegalSyntaxException.class, () -> assertPredicate("${body} in ('abc',, 'xyz')", false));
        assertThrows(SimpleIllegalSyntaxException.class, () -> assertPredicate("${body} in (1,,2)", false));
        assertThrows(SimpleIllegalSyntaxException.class, () -> assertPredicate("${body} in ('abc', )", false));
        assertThrows(SimpleIllegalSyntaxException.class, () -> assertPredicate("${body} in (, 'abc')", false));
        SimpleIllegalSyntaxException e = assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${body} in ('abc' 'xyz')", false));
        assertTrue(e.getMessage().contains("comma"), e.getMessage());
        // with commas, and spaces around them
        assertPredicate("${body} in ('abc' , 'xyz')", true);
        assertPredicate("${body} in ( 'xyz','abc' )", true);
        assertPredicate("${body} in (true, null, 'abc')", true);
        exchange.getIn().setBody("12");
        assertPredicate("${body} in (1, 2)", false);
        assertPredicate("${body} in (1,2,12)", true);
    }

    @Test
    public void testListNegativeNumbers() {
        // CAMEL-28474: a list takes negative numbers, as == does
        exchange.getIn().setBody(-1);
        assertPredicate("${body} in (-1, 0)", true);
        assertPredicate("${body} in [0, -1]", true);
        assertPredicate("${body} in (-1)", true);
        assertPredicate("${body} in (1, 0)", false);
        assertPredicate("${body} !in (-2, 0)", true);
        assertThrows(SimpleIllegalSyntaxException.class, () -> assertPredicate("${body} in (- 1, 0)", false));
    }

    @Test
    public void testListNumbersCompareTheSame() {
        // CAMEL-28474: one number in a list compares as the numbers of a longer list do
        exchange.getIn().setBody(2);
        boolean one = evaluate("${body} in (2.0000000000000001)");
        boolean two = evaluate("${body} in (2.0000000000000001, 9.0)");
        assertEquals(one, two);
        assertEquals(evaluate("${body} in (2.0)"), evaluate("${body} in (2.0, 9.0)"));
        assertPredicate("${body} in (2)", true);
        assertPredicate("${body} in (2, 9)", true);
        assertPredicate("${body} in (3)", false);
    }

    private boolean evaluate(String predicate) {
        return context.resolveLanguage("simple").createPredicate(predicate).matches(exchange);
    }

    @Test
    public void testInTextStripsOnlyTheSpaceAfterAComma() {
        // CAMEL-28474: the space after a comma is not part of a value; other spaces are, as before
        exchange.getIn().setBody("SE");
        assertPredicate("${body} in ' SE '", false);
        assertPredicate("${body} in 'DK, SE'", true);
        assertPredicate("${body} in 'DK,   SE'", true);
        assertPredicate("${body} in 'DK, SE '", false);
        exchange.getIn().setBody("SE ");
        assertPredicate("${body} in 'SE ,DK'", true);
        assertPredicate("${body} in 'DK, SE '", true);
    }

    @Test
    public void testBracketsOnlyHoldAList() {
        // CAMEL-28474: [ ] are the list of in and !in; a group is ( ), closed by )
        exchange.getIn().setHeader("a", true);
        exchange.getIn().setHeader("b", false);
        assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.a} && [${in.header.b} == false)", true));
        assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.a} && [${in.header.b} == false]", true));
        assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.a} and [${in.header.b} == false]", true));
        assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.a} && ![${in.header.b} == false]", true));
        assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("(${in.header.foo} == 'abc']", true));
        assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.a} && (${in.header.b} == false]", true));
        assertPredicate("${in.header.a} && (${in.header.b} == false)", true);
        assertPredicate("(${in.header.foo} in ['abc', 'x'])", true);
    }

    @Test
    public void testRegexLiteralCheckedWhenCreated() {
        // CAMEL-28474: a regex literal is compiled once, when the predicate is created, so a bad one fails there
        for (String op : new String[] { "=~", "!=~", "!~", "==~", "regex", "!regex" }) {
            SimpleIllegalSyntaxException e = assertThrows(SimpleIllegalSyntaxException.class,
                    () -> context.resolveLanguage("simple").createPredicate("${body} " + op + " '['"), op);
            assertTrue(e.getMessage().contains("regular expression"), e.getMessage());
        }
        // a ${ } in a quoted literal is text: the regex is the text as written, so this is not a valid regex
        SimpleIllegalSyntaxException e = assertThrows(SimpleIllegalSyntaxException.class,
                () -> context.resolveLanguage("simple").createPredicate("${body} =~ 'a${header.x}c'"));
        assertTrue(e.getMessage().contains("${...}"), e.getMessage());
        // a function on the right is evaluated for each message
        exchange.getIn().setHeader("pattern", "b+");
        assertPredicate("${in.header.foo} =~ ${in.header.pattern}", true);
        assertPredicate("${in.header.foo} !~ ${in.header.pattern}", false);
        assertPredicate("${in.header.foo} regex ${in.header.pattern}", false);
        assertPredicate("${in.header.foo} ==~ 'ab+c'", true);
        assertPredicate("${in.header.foo} !regex 'ab+c'", false);
        assertPredicate("${in.header.foo} =~ ''", true);
    }

    @Test
    public void testRegexFindRefusesNumbersAndNull() {
        // CAMEL-28474: =~ takes a quoted literal or a function, and the message says only these
        exchange.getIn().setBody("123");
        for (String text : new String[] { "${body} =~ 123", "${body} =~ null", "${body} !=~ 123" }) {
            SimpleIllegalSyntaxException e = assertThrows(SimpleIllegalSyntaxException.class,
                    () -> assertPredicate(text, true), text);
            assertFalse(e.getMessage().contains("a number"), e.getMessage());
            assertFalse(e.getMessage().contains("null,"), e.getMessage());
            assertTrue(e.getMessage().contains("a quoted literal"), e.getMessage());
        }
        assertPredicate("${body} =~ '123'", true);
    }

    @Test
    public void testRegex() {
        assertPredicate("${in.header.foo} regex '^a..$'", true);
        assertPredicate("${in.header.foo} regex '^ab.$'", true);
        assertPredicate("${in.header.foo} regex '^ab.$'", true);
        assertPredicate("${in.header.foo} regex '^d.*$'", false);

        assertPredicate("${in.header.bar} regex '^\\d{3}'", true);
        assertPredicate("${in.header.bar} regex '^\\d{2}'", false);
    }

    @Test
    public void testNotRegex() {
        assertPredicate("${in.header.foo} not regex '^a..$'", false);
        assertPredicate("${in.header.foo} not regex '^ab.$'", false);
        assertPredicate("${in.header.foo} not regex '^ab.$'", false);
        assertPredicate("${in.header.foo} not regex '^d.*$'", true);

        assertPredicate("${in.header.bar} not regex '^\\d{3}'", false);
        assertPredicate("${in.header.bar} not regex '^\\d{2}'", true);
    }

    @Test
    public void testIn() {
        // string to string
        assertPredicate("${in.header.foo} in 'foo,abc,def'", true);
        assertPredicate("${in.header.foo} in ${bean:generator.generateFilename}", true);
        assertPredicate("${in.header.foo} in 'foo,abc,def'", true);
        assertPredicate("${in.header.foo} in 'foo,def'", false);

        // integer to string
        assertPredicate("${in.header.bar} in '100,123,200'", true);
        assertPredicate("${in.header.bar} in ${bean:generator.generateId}", true);
        assertPredicate("${in.header.bar} in '100,200'", false);
    }

    @Test
    public void testNotIn() {
        // string to string
        assertPredicate("${in.header.foo} not in 'foo,abc,def'", false);
        assertPredicate("${in.header.foo} not in ${bean:generator.generateFilename}", false);
        assertPredicate("${in.header.foo} not in 'foo,abc,def'", false);
        assertPredicate("${in.header.foo} not in 'foo,def'", true);
        assertPredicate("${in.header.foo} !in 'foo,abc,def'", false);
        assertPredicate("${in.header.foo} !in ${bean:generator.generateFilename}", false);
        assertPredicate("${in.header.foo} !in 'foo,abc,def'", false);
        assertPredicate("${in.header.foo} !in 'foo,def'", true);

        // integer to string
        assertPredicate("${in.header.bar} not in '100,123,200'", false);
        assertPredicate("${in.header.bar} not in ${bean:generator.generateId}", false);
        assertPredicate("${in.header.bar} not in '100,200'", true);
        assertPredicate("${in.header.bar} !in '100,123,200'", false);
        assertPredicate("${in.header.bar} !in ${bean:generator.generateId}", false);
        assertPredicate("${in.header.bar} !in '100,200'", true);
    }

    @Test
    public void testIs() {
        assertPredicate("${in.header.foo} is 'java.lang.String'", true);
        assertPredicate("${in.header.foo} is 'java.lang.Integer'", false);

        assertPredicate("${in.header.foo} is 'String'", true);
        assertPredicate("${in.header.foo} is 'Integer'", false);

        SimpleIllegalSyntaxException e = assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.foo} is com.mycompany.DoesNotExist", false),
                "Should have thrown an exception");

        assertEquals(20, e.getIndex());
    }

    @Test
    public void testIsJavaUtilShortName() {
        // CAMEL-28713: the short name of a java.util type works as its fully qualified name
        exchange.getIn().setBody(List.of("a"));
        assertPredicate("${body} is 'java.util.List'", true);
        assertPredicate("${body} is 'List'", true);
        assertPredicate("${body} is 'Collection'", true);
        assertPredicate("${body} is 'Map'", false);
        assertPredicate("${body} is 'Set'", false);
        assertPredicate("${body} !is 'List'", false);
        assertPredicate("${body} !is 'Map'", true);
        assertPredicate("${body} not is 'Map'", true);

        exchange.getIn().setBody(Map.of("a", 1));
        assertPredicate("${body} is 'Map'", true);
        assertPredicate("${body} is 'Collection'", false);

        exchange.getIn().setBody(Set.of("a"));
        assertPredicate("${body} is 'Set'", true);
        assertPredicate("${body} is 'List'", false);

        // arrays
        exchange.getIn().setBody(new String[] { "a" });
        assertPredicate("${body} is 'String[]'", true);
        assertPredicate("${body} is 'List[]'", false);
        exchange.getIn().setBody(new List[] { List.of("a") });
        assertPredicate("${body} is 'List[]'", true);

        // a JSON text is a String until it is unmarshalled
        exchange.getIn().setBody("[1, 2]");
        assertPredicate("${body} is 'List'", false);
        assertPredicate("${body} is 'String'", true);
    }

    @Test
    public void testIsJavaUtilShortNameLookedUpOnce() {
        // the lookup of the short name itself always fails, which is too expensive to repeat for each message
        List<String> lookups = new ArrayList<>();
        context.setClassResolver(new DefaultClassResolver(context) {
            @Override
            public Class<?> resolveClass(String name) {
                lookups.add(name);
                return super.resolveClass(name);
            }
        });

        Predicate predicate = context.resolveLanguage("simple").createPredicate("${body} is ${header.type}");
        exchange.getIn().setBody(List.of("a"));
        exchange.getIn().setHeader("type", "List");
        assertTrue(predicate.matches(exchange));
        assertTrue(predicate.matches(exchange));
        assertEquals(List.of("List", "java.util.List"), lookups);

        // the right side can change from message to message
        exchange.getIn().setHeader("type", "Map");
        assertFalse(predicate.matches(exchange));
        exchange.getIn().setHeader("type", "List");
        assertTrue(predicate.matches(exchange));
        assertEquals(List.of("List", "java.util.List", "Map", "java.util.Map"), lookups);

        // a name that is not found is not kept, so it fails each time
        exchange.getIn().setHeader("type", "DoesNotExist");
        assertThrows(SimpleIllegalSyntaxException.class, () -> predicate.matches(exchange));
        assertThrows(SimpleIllegalSyntaxException.class, () -> predicate.matches(exchange));
        assertEquals(8, lookups.size());

        // the class resolver ignores the !, but only the exact name is kept, as the message could hold any number of these
        lookups.clear();
        exchange.getIn().setHeader("type", "List!");
        assertTrue(predicate.matches(exchange));
        assertTrue(predicate.matches(exchange));
        assertEquals(List.of("List!", "java.util.List!", "List!", "java.util.List!"), lookups);

        // the exact name of an array is kept
        lookups.clear();
        exchange.getIn().setHeader("type", "List[]");
        assertFalse(predicate.matches(exchange));
        assertFalse(predicate.matches(exchange));
        assertEquals(List.of("List[]", "java.util.List[]"), lookups);
    }

    @Test
    public void testIsClassNotFound() {
        // the name as written, not the java.util name that was tried
        SimpleIllegalSyntaxException e = assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.foo} is 'DoesNotExist'", false));
        assertEquals(20, e.getIndex());
        assertTrue(e.getMessage().startsWith("is operator cannot find class with name: DoesNotExist"
                                             + " (use the fully qualified class name, e.g. java.lang.Number) at location 20"),
                e.getMessage());

        // a name that is qualified already gets no hint to qualify it
        e = assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.foo} is 'com.mycompany.DoesNotExist'", false));
        assertEquals(20, e.getIndex());
        assertTrue(e.getMessage().startsWith(
                "is operator cannot find class with name: com.mycompany.DoesNotExist at location 20"),
                e.getMessage());
    }

    @Test
    public void testIsNot() {
        assertPredicate("${in.header.foo} not is 'java.lang.String'", false);
        assertPredicate("${in.header.foo} not is 'java.lang.Integer'", true);
        assertPredicate("${in.header.foo} !is 'java.lang.String'", false);
        assertPredicate("${in.header.foo} !is 'java.lang.Integer'", true);

        assertPredicate("${in.header.foo} not is 'String'", false);
        assertPredicate("${in.header.foo} not is 'Integer'", true);
        assertPredicate("${in.header.foo} !is 'String'", false);
        assertPredicate("${in.header.foo} !is 'Integer'", true);

        SimpleIllegalSyntaxException e1 = assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.foo} not is com.mycompany.DoesNotExist", false),
                "Should have thrown an exception");

        assertEquals(24, e1.getIndex());

        SimpleIllegalSyntaxException e2 = assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.foo} !is com.mycompany.DoesNotExist", false),
                "Should have thrown an exception");

        assertEquals(21, e2.getIndex());
    }

    @Test
    void testCompareDecimalWithInteger() {
        exchange.getIn().setHeader("amount", new BigDecimal("100.50"));
        exchange.getIn().setHeader("price", 2.5d);
        assertPredicate("${header.amount} > 100", true);
        assertPredicate("${header.amount} == 100", false);
        assertPredicate("${header.amount} != 100", true);
        assertPredicate("${header.amount} <= 100", false);
        assertPredicate("${header.price} > 2", true);
        assertPredicate("${header.price} == 2", false);
        assertPredicate("${header.price} range '1..2'", false);
        assertPredicate("${header.price} range '2..3'", true);
    }

    @Test
    void testEqualsNumberWithNumericTextWrittenDifferently() {
        exchange.getIn().setHeader("amount", new BigDecimal("10.00"));
        exchange.getIn().setHeader("ten", "10");
        exchange.getIn().setHeader("count", 3);
        exchange.getIn().setHeader("text", "10.00");
        // == agrees with <= and >=, which compare the values
        assertPredicate("${header.amount} <= '10'", true);
        assertPredicate("${header.amount} >= '10'", true);
        assertPredicate("${header.amount} == '10'", true);
        assertPredicate("${header.amount} != '10'", false);
        assertPredicate("${header.amount} == ${header.ten}", true);
        assertPredicate("${header.amount} == '10.01'", false);
        assertPredicate("${header.count} == '3.0'", true);
        assertPredicate("${header.count} in '3.0'", true);
        assertPredicate("${header.count} == '3.5'", false);
        assertPredicate("${header.text} == 10", true);
        assertPredicate("${header.text} != 10", false);
        assertPredicate("${header.text} == 11", false);
    }

    @Test
    void testInWithDecimals() {
        exchange.getIn().setHeader("n", 2);
        exchange.getIn().setHeader("big", 99L);
        exchange.getIn().setHeader("amount", new BigDecimal("2.50"));
        // the elements are compared with an integer header by their numeric values, without dropping the decimals
        assertPredicate("${header.n} in '2.5,3.5'", false);
        assertPredicate("${header.n} in '2.9'", false);
        assertPredicate("${header.n} !in '2.5'", true);
        assertPredicate("${header.n} in '2,3'", true);
        assertPredicate("${header.n} in '1, 2'", true);
        assertPredicate("${header.n} in '4294967298'", false);
        // 2.0 is the same number as 2, as with ${header.n} == 2.0
        assertPredicate("${header.n} in '2.0'", true);
        assertPredicate("${header.n} == 2.0", true);
        assertPredicate("${header.big} in '99.99,100.01'", false);
        assertPredicate("${header.big} in '98,99'", true);
        assertPredicate("${header.amount} in '2.5'", true);
        assertPredicate("${header.amount} in '2'", false);
    }

    @Test
    public void testRange() {
        assertPredicate("${in.header.bar} range '100..200'", true);
        assertPredicate("${in.header.bar} range '200..300'", false);

        assertPredicate("${in.header.foo} range '200..300'", false);
        assertPredicate("${bean:generator.generateId} range '123..130'", true);
        assertPredicate("${bean:generator.generateId} range '120..123'", true);
        assertPredicate("${bean:generator.generateId} range '120..122'", false);
        assertPredicate("${bean:generator.generateId} range '124..130'", false);

        SimpleIllegalSyntaxException e1 = assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.foo} range abc..200", false),
                "Should have thrown an exception");

        assertEquals(23, e1.getIndex());

        SimpleIllegalSyntaxException e2 = assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.foo} range abc..", false),
                "Should have thrown an exception");

        assertEquals(23, e2.getIndex());

        SimpleIllegalSyntaxException e3 = assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.foo} range 100.200", false),
                "Should have thrown an exception");

        assertEquals(30, e3.getIndex());

        assertPredicate("${in.header.bar} range '100..200' && ${in.header.foo} == 'abc'", true);
        assertPredicate("${in.header.bar} range '200..300' && ${in.header.foo} == 'abc'", false);
        assertPredicate("${in.header.bar} range '200..300' || ${in.header.foo} == 'abc'", true);
        assertPredicate("${in.header.bar} range '200..300' || ${in.header.foo} == 'def'", false);
    }

    @Test
    public void testNotRange() {
        assertPredicate("${in.header.bar} not range '100..200'", false);
        assertPredicate("${in.header.bar} not range '200..300'", true);
        assertPredicate("${in.header.bar} !range '100..200'", false);
        assertPredicate("${in.header.bar} !range '200..300'", true);

        assertPredicate("${in.header.foo} not range '200..300'", true);
        assertPredicate("${bean:generator.generateId} not range '123..130'", false);
        assertPredicate("${bean:generator.generateId} not range '120..123'", false);
        assertPredicate("${bean:generator.generateId} not range '120..122'", true);
        assertPredicate("${bean:generator.generateId} not range '124..130'", true);
        assertPredicate("${in.header.foo} !range '200..300'", true);
        assertPredicate("${bean:generator.generateId} !range '123..130'", false);
        assertPredicate("${bean:generator.generateId} !range '120..123'", false);
        assertPredicate("${bean:generator.generateId} !range '120..122'", true);
        assertPredicate("${bean:generator.generateId} !range '124..130'", true);

        SimpleIllegalSyntaxException e1 = assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.foo} not range abc..200", false),
                "Should have thrown an exception");

        assertEquals(27, e1.getIndex());

        SimpleIllegalSyntaxException e2 = assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.foo} !range abc..200", false),
                "Should have thrown an exception");

        assertEquals(24, e2.getIndex());

        SimpleIllegalSyntaxException e3 = assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.foo} not range abc..", false),
                "Should have thrown an exception");

        assertEquals(27, e3.getIndex());

        SimpleIllegalSyntaxException e4 = assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.foo} !range abc..", false),
                "Should have thrown an exception");

        assertEquals(24, e4.getIndex());

        SimpleIllegalSyntaxException e5 = assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.foo} not range 100.200", false),
                "Should have thrown an exception");

        assertEquals(34, e5.getIndex());

        SimpleIllegalSyntaxException e6 = assertThrows(SimpleIllegalSyntaxException.class,
                () -> assertPredicate("${in.header.foo} !range 100.200", false),
                "Should have thrown an exception");

        assertEquals(31, e6.getIndex());
    }

    @Test
    public void testUnaryInc() {
        assertExpression("${in.header.bar}++", 124);
        assertExpression("+++++++++++++", "+++++++++++++");
        assertExpression("Logging ++ start ++", "Logging ++ start ++");
        assertExpression("Logging +++ start +++", "Logging +++ start +++");
        assertExpression("++ start ++", "++ start ++");
        assertExpression("+++ start +++", "+++ start +++");

        assertPredicate("${in.header.bar}++ == 122", false);
        assertPredicate("${in.header.bar}++ == 123", false);
        assertPredicate("${in.header.bar}++ == 124", true);
    }

    @Test
    public void testUnaryDec() {
        assertExpression("${in.header.bar}--", 122);
        assertExpression("-------------", "-------------");
        assertExpression("Logging -- start --", "Logging -- start --");
        assertExpression("Logging --- start ---", "Logging --- start ---");
        assertExpression("-- start --", "-- start --");
        assertExpression("--- start ---", "--- start ---");

        assertPredicate("${in.header.bar}-- == 122", true);
        assertPredicate("${in.header.bar}-- == 123", false);
        assertPredicate("${in.header.bar}-- == 124", false);
    }

    @Test
    public void testStartsWith() {
        exchange.getIn().setBody("Hello there");
        assertPredicate("${in.body} starts with 'Hello'", true);
        assertPredicate("${in.body} starts with 'H'", true);
        assertPredicate("${in.body} starts with 'Hello there'", true);
        assertPredicate("${in.body} starts with 'Hello ther'", true);
        assertPredicate("${in.body} starts with 'ello there'", false);
        assertPredicate("${in.body} starts with 'Hi'", false);
        assertPredicate("${in.body} startsWith 'Hello'", true);
        assertPredicate("${in.body} startsWith 'H'", true);
        assertPredicate("${in.body} startsWith 'Hello there'", true);
        assertPredicate("${in.body} startsWith 'Hello ther'", true);
        assertPredicate("${in.body} startsWith 'ello there'", false);
        assertPredicate("${in.body} startsWith 'Hi'", false);
    }

    @Test
    public void testStartsWithTextAsNumeric() {
        exchange.getIn().setBody("01234");
        assertPredicate("${in.body} starts with '1234'", false);
        assertPredicate("${in.body} starts with 1234", false);
        assertPredicate("${in.body} starts with '01234'", true);
        assertPredicate("${in.body} starts with \"01234\"", true);
        assertPredicate("${in.body} starts with 01234", false);
    }

    @Test
    public void testNotStartsWith() {
        exchange.getIn().setBody("Hello there");
        assertPredicate("${in.body} !startsWith 'Bye'", true);
        assertPredicate("${in.body} !startsWith 'Hello'", false);
        assertPredicate("${in.body} !startsWith 'B'", true);
        assertPredicate("${in.body} !startsWith 'H'", false);
        assertPredicate("${in.body} !startsWith 'Bye there'", true);
        assertPredicate("${in.body} !startsWith 'Hello there'", false);
        assertPredicate("${in.body} !startsWith 'Hello ther'", false);
        assertPredicate("${in.body} !startsWith 'ello there'", true);
        assertPredicate("${in.body} !startsWith 'Hi'", true);
    }

    @Test
    public void testEndsWith() {
        exchange.getIn().setBody("Hello there");
        assertPredicate("${in.body} ends with 'there'", true);
        assertPredicate("${in.body} ends with 're'", true);
        assertPredicate("${in.body} ends with ' there'", true);
        assertPredicate("${in.body} ends with 'Hello there'", true);
        assertPredicate("${in.body} ends with 'Hello ther'", false);
        assertPredicate("${in.body} ends with 'Hi'", false);
        assertPredicate("${in.body} endsWith 'there'", true);
        assertPredicate("${in.body} endsWith 're'", true);
        assertPredicate("${in.body} endsWith ' there'", true);
        assertPredicate("${in.body} endsWith 'Hello there'", true);
        assertPredicate("${in.body} endsWith 'Hello ther'", false);
        assertPredicate("${in.body} endsWith 'Hi'", false);
    }

    @Test
    public void testNotEndsWith() {
        exchange.getIn().setBody("Hello there");
        assertPredicate("${in.body} !endsWith 'B'", true);
        assertPredicate("${in.body} !endsWith 'world'", true);
        assertPredicate("${in.body} !endsWith 'there'", false);
        assertPredicate("${in.body} !endsWith 're'", false);
        assertPredicate("${in.body} !endsWith ' there'", false);
        assertPredicate("${in.body} !endsWith 'Hello there'", false);
        assertPredicate("${in.body} !endsWith 'Hello ther'", true);
        assertPredicate("${in.body} !endsWith 'Hi'", true);
    }

    @Test
    public void testEquals() {
        exchange.getIn().setHeader("Account1", "0001");
        exchange.getIn().setHeader("Account2", "001");
        // == favours numeric comparison when both sides are all digits
        assertPredicate("${in.header.Account1} == ${in.header.Account2}", true);
        // equals compares as text, so the leading zeros are significant
        assertPredicate("${in.header.Account1} equals ${in.header.Account2}", false);
        assertPredicate("${in.header.Account1} equals ${in.header.Account1}", true);
        assertPredicate("${in.header.Account1} equals '0001'", true);
        assertPredicate("${in.header.Account1} equals '001'", false);
        assertPredicate("${in.header.Account1} equals 1", false);

        exchange.getIn().setBody("Hello there");
        assertPredicate("${in.body} equals 'Hello there'", true);
        assertPredicate("${in.body} equals 'hello there'", false);
        assertPredicate("${in.body} equals 'Hello'", false);
    }

    @Test
    public void testNotEquals() {
        exchange.getIn().setHeader("Account1", "0001");
        exchange.getIn().setHeader("Account2", "001");
        assertPredicate("${in.header.Account1} !equals ${in.header.Account2}", true);
        assertPredicate("${in.header.Account1} !equals ${in.header.Account1}", false);
        assertPredicate("${in.header.Account1} !equals '0001'", false);

        exchange.getIn().setBody("Hello there");
        assertPredicate("${in.body} !equals 'Hello there'", false);
        assertPredicate("${in.body} !equals 'hello there'", true);
    }

    @Test
    public void testEqualsAsLiteralText() {
        // only parsed as an operator in a predicate, elsewhere it is ordinary text
        assertExpression("the value equals something", "the value equals something");
        assertExpression("Logging equals start", "Logging equals start");
    }

    @Test
    public void testElvis() {
        exchange.getIn().setBody(false);
        assertPredicate("${body} ?: 'true'", true);
        assertPredicate("${body} ?: 'false'", false);
        exchange.getIn().setBody("Hello");
        assertPredicate("${body} ?: 'false'", true);
        exchange.getIn().setBody(0);
        assertPredicate("${body} ?: 'true'", true);
        assertPredicate("${body} ?: 'false'", false);
        exchange.getIn().setBody(1);
        assertPredicate("${body} ?: 'true'", true);
        assertPredicate("${body} ?: 'false'", true);

        exchange.getIn().setBody(null);
        assertExpression("${body} ?: 'World'", "World");
        exchange.getIn().setBody("");
        assertExpression("${body} ?: 'World'", "World");
        exchange.getIn().setBody("Hello");
        assertExpression("${body} ?: 'World'", "Hello");
        exchange.getIn().setBody(false);
        assertExpression("${body} ?: 'World'", "World");
        exchange.getIn().setBody(true);
        assertExpression("${body} ?: 'World'", true);
        exchange.getIn().setHeader("myHeader", "Camel");
        assertExpression("${header.myHeader} ?: 'World'", "Camel");
        exchange.getIn().setBody(0);
        assertExpression("${body} ?: 'World'", "World");
        exchange.getIn().setBody(1);
        assertExpression("${body} ?: 'World'", 1);
    }

    @Test
    public void testTernary() {
        exchange.getIn().setBody(false);
        assertPredicate("${body == true ? 'true' : 'false'}", false);
        assertPredicate("${body == true ? 'false' : 'true'}", true);
        exchange.getIn().setBody("Hello");
        assertPredicate("${body != null ? 'true' : 'false'}", true);
        assertPredicate("${body != null ? 'false' : 'true'}", false);
        exchange.getIn().setBody(0);
        assertPredicate("${body == 0 ? 'true' : 'false'}", true);
        assertPredicate("${body == 0 ? 'false' : 'true'}", false);
        exchange.getIn().setBody(1);
        assertPredicate("${body > 0 ? 'true' : 'false'}", true);
        assertPredicate("${body > 0 ? 'false' : 'true'}", false);

        exchange.getIn().setBody(null);
        assertExpression("${body != null ? 'A' : 'B'}", "B");
        exchange.getIn().setBody("");
        assertExpression("${body == '' ? 'A' : 'B'}", "A");
        exchange.getIn().setBody("Hello");
        assertExpression("${body != 'Hello' ? 'A' : 'B'}", "B");
        exchange.getIn().setBody(false);
        assertExpression("${body == true ? 'A' : 'B'}", "B");
        exchange.getIn().setBody(false);
        assertExpression("${body != true ? 'A' : 'B'}", "A");
    }

    @Test
    public void testTernaryWithCompoundCondition() {
        // CAMEL-24920: the condition of a ternary may be more than one comparison
        exchange.getIn().setBody(5);
        assertExpression("${body > 0 && body < 10 ? 'in' : 'out'}", "in");
        assertExpression("${body > 0 || body > 100 ? 'in' : 'out'}", "in");
        assertExpression("${body > 0 && body < 10 && body != 7 ? 'in' : 'out'}", "in");

        exchange.getIn().setBody(50);
        assertExpression("${body > 0 && body < 10 ? 'in' : 'out'}", "out");
        assertExpression("${body > 0 || body > 100 ? 'in' : 'out'}", "in");

        exchange.getIn().setBody("Hello");
        assertExpression("${body != null && body contains 'ell' ? 'yes' : 'no'}", "yes");
        assertExpression("${body != null && body contains 'xxx' ? 'yes' : 'no'}", "no");
    }

    @Test
    public void testTernaryWithCompoundConditionCornerCases() {
        exchange.getIn().setBody(5);
        // a quoted value that holds the operator text is not a logical operator
        assertExpression("${body > 0 && body < 10 ? 'in && out' : 'no'}", "in && out");
        exchange.getIn().setBody("a && b");
        assertExpression("${body contains 'a && b' ? 'yes' : 'no'}", "yes");
        // and, or are the words for && and || (CAMEL-28474)
        exchange.getIn().setBody(5);
        assertExpression("${body > 0 and body < 10 ? 'in' : 'out'}", "in");
        assertExpression("${body < 0 or body > 10 ? 'out' : 'in'}", "in");
    }

    @Test
    public void testTernaryValueForms() {
        // a value form the ternary accepts must be used as that value and not looked up as a function,
        // which is what an unquoted number or boolean used to be (CAMEL-24826)
        exchange.getIn().setBody(5);
        assertExpression("${body > 0 ? 1 : 0}", 1);
        assertExpression("${body > 0 ? true : false}", true);
        assertExpression("${body > 0 ? 1.5 : 2.5}", 1.5);
        assertExpression("${body > 0 ? -7 : 7}", -7);
        assertExpression("${body > 0 ? ${body} : 0}", 5);

        // and the other branch is reached just as well
        exchange.getIn().setBody(-1);
        assertExpression("${body > 0 ? 1 : 0}", 0);
        assertExpression("${body > 0 ? true : false}", false);
        assertExpression("${body > 0 ? 1.5 : 2.5}", 2.5);
        assertExpression("${body > 0 ? ${body} : 0}", 0);
    }

    @Test
    public void testTernaryLog() {
        exchange.getIn().setBody("Hello World");
        assertExpression(">>> Message received from WebSocket Client : ${body}",
                ">>> Message received from WebSocket Client : Hello World");

        exchange.getMessage().setHeader(Exchange.FILE_NAME, "foo.txt");
        assertExpression("This is a test bug ${header.CamelFileName}",
                "This is a test bug foo.txt");

        assertExpression("This is a test bug : ${header.CamelFileName}",
                "This is a test bug : foo.txt");

        assertExpression("This is a test bug ? ${header.CamelFileName}",
                "This is a test bug ? foo.txt");

    }

    @Test
    public void testChain() {
        exchange.getIn().setBody(null);
        assertExpression("${substringAfter('Hello')} ~> ${trim()} ~> ${uppercase()}", null);
        exchange.getIn().setBody("   Hello    World   ");
        assertExpression("${substringAfter('Hello')} ~> ${trim()} ~> ${uppercase()}", "WORLD");
        // run 2nd time give same result
        assertExpression("${substringAfter('Hello')} ~> ${trim()} ~> ${uppercase()}", "WORLD");

        exchange.getIn().setBody("  Hello    World   ");
        Predicate predicate = context.resolveLanguage("simple")
                .createPredicate("${substringAfter('Hello')} ~> ${trim()} ~> ${uppercase()} == 'WORLD'");
        boolean matches = predicate.matches(exchange);
        assertTrue(matches);
        // run 2nd time give same result
        matches = predicate.matches(exchange);
        assertTrue(matches);

        exchange.getIn().setBody("  Hello    Camel   ");
        predicate = context.resolveLanguage("simple")
                .createPredicate("${substringAfter('Hello')} ~> ${trim()} ~> ${uppercase()} == 'WORLD'");
        matches = predicate.matches(exchange);
        assertFalse(matches);
    }

    @Test
    public void testChainNullSafe() {
        exchange.getIn().setBody(null);
        assertExpression("${substringAfter('Hello')} ?~> ${collate(2)} ~> ${uppercase()}", null);
        // run 2nd time give same result
        assertExpression("${substringAfter('Hello')} ?~> ${collate(2)} ~> ${uppercase()}", null);

        Predicate predicate = context.resolveLanguage("simple")
                .createPredicate("${substringAfter('Hello')} ?~> ${collate(2)} ~> ${uppercase()}");
        boolean matches = predicate.matches(exchange);
        assertFalse(matches);
        // run 2nd time give same result
        matches = predicate.matches(exchange);
        assertFalse(matches);

        exchange.getIn().setBody("Hello World,Hello Camel");
        assertExpression("${substringAfter('Hello')} ?~> ${collate(2)} ~> ${kindOfType()}", "object");
        // run 2nd time give same result
        assertExpression("${substringAfter('Hello')} ?~> ${collate(2)} ~> ${kindOfType()}", "object");

        predicate = context.resolveLanguage("simple")
                .createPredicate("${substringAfter('Hello')} ?~> ${collate(2)} ~> ${kindOfType()} == 'object'");
        matches = predicate.matches(exchange);
        assertTrue(matches);
        // run 2nd time give same result
        matches = predicate.matches(exchange);
        assertTrue(matches);
    }

    @Test
    public void testChainParam() {
        exchange.getIn().setBody("   Hello World from the Camel   ");
        // no param
        assertExpression("${trim()} ~> ${replace('Hello','Hi')}", "Hi World from the Camel");
        assertExpression("${trim()} ~> ${replace('Hello','Hi')} ~> ${split(' ')} ~> ${size()}", 5);
        // with $param
        assertExpression("${trim()} ~> ${replace('Hello','Hi',$param)}", "Hi World from the Camel");
        assertExpression("${trim()} ~> ${replace('Hello','Hi',$param)} ~> ${split($param,' ')} ~> ${size($param)}", 5);
    }

    @Test
    public void testDigitalStringTooBigForLong() {
        // CAMEL-24407: numbers such as bank account numbers have more digits than a long can hold
        exchange.getIn().setHeader("Account1", "12345678901234567890");
        exchange.getIn().setHeader("Account2", "12345678901234567890");
        exchange.getIn().setHeader("Account3", "12345678901234567891");

        assertPredicate("${header.Account1} == ${header.Account2}", true);
        assertPredicate("${header.Account1} == ${header.Account3}", false);
        assertPredicate("${header.Account1} != ${header.Account3}", true);
        assertPredicate("${header.Account1} < ${header.Account3}", true);
        assertPredicate("${header.Account3} > ${header.Account1}", true);
        assertPredicate("${header.Account1} == 12345678901234567890", true);
        assertPredicate("${header.Account1} == '12345678901234567890'", true);
        assertPredicate("${header.Account1} > 7", true);
    }

    @Test
    public void testNumericLiteralAsOtherNumberType() {
        // CAMEL-24966: a numeric literal evaluated as another number type is converted, not cast
        exchange.getIn().setBody(5);
        Expression exp = context.resolveLanguage("simple").createExpression("${body > 0 ? 1 : 0}");
        assertEquals(1L, exp.evaluate(exchange, Long.class));
        assertEquals(1, exp.evaluate(exchange, int.class));
        assertEquals(1.0d, exp.evaluate(exchange, Double.class));
        assertEquals("1", exp.evaluate(exchange, String.class));
    }

    @Test
    public void testNegativeLongLiteral() {
        exchange.getIn().setHeader("x", 5);
        assertPredicate("${header.x} > -3000000000", true);
        assertPredicate("${header.x} < -3000000000", false);
        assertPredicate("${header.x} > -2147483648", true);
    }

    @Test
    public void testElvisAnyZero() {
        exchange.getIn().setHeader("count", 0L);
        assertExpression("${header.count} ?: 'none'", "none");
        exchange.getIn().setHeader("count", 0.0d);
        assertExpression("${header.count} ?: 'none'", "none");
        exchange.getIn().setHeader("count", BigDecimal.ZERO);
        assertExpression("${header.count} ?: 'none'", "none");
        exchange.getIn().setHeader("count", -0.0d);
        assertExpression("${header.count} ?: 'none'", "none");
        // NaN is not zero
        exchange.getIn().setHeader("count", Double.NaN);
        assertExpression("${header.count} ?: 'none'", Double.NaN);
        exchange.getIn().setHeader("count", 3L);
        assertExpression("${header.count} ?: 'none'", 3L);
    }

    @Test
    public void testLogicalExpressionToString() {
        Expression exp = context.resolveLanguage("simple").createExpression("${body != null && body.size() > 0}");
        assertEquals("${body} != null && ${body.size()} > 0", exp.toString());
    }

    @Test
    public void testElvisEvaluatesLeftOnce() {
        MyCounter counter = new MyCounter();
        context.getRegistry().bind("counter", counter);
        assertExpression("${bean:counter?method=next} ?: 'none'", 1);
        assertEquals(1, counter.count);
    }

    @Test
    public void testUnaryIncDecKeepsDecimals() {
        exchange.getIn().setHeader("price", 1.5d);
        assertExpression("${header.price}++", 2.5d);
        assertExpression("${header.price}--", 0.5d);
        exchange.getIn().setHeader("price", new BigDecimal("1.25"));
        assertExpression("${header.price}++", new BigDecimal("2.25"));
        exchange.getIn().setHeader("price", "1.5");
        assertExpression("${header.price}++", "2.5");
        exchange.getIn().setHeader("price", 7);
        assertExpression("${header.price}--", 6);
    }

    @Test
    public void testRegexAndRangeWithNullRightHandSide() {
        exchange.getIn().setBody(5);
        assertPredicate("${body} range ${header.none}", false);
        assertPredicate("${body} !range ${header.none}", true);
        assertPredicate("${body} regex ${header.none}", false);
        assertPredicate("${body} !regex ${header.none}", true);
    }

    @Override
    protected String getLanguageName() {
        return "simple";
    }

    public static class MyCounter {
        private int count;

        public int next() {
            return ++count;
        }
    }

    public static class MyFileNameGenerator {
        public String generateFilename(Exchange exchange) {
            return "abc";
        }

        public int generateId(Exchange exchange) {
            return 123;
        }
    }

}
