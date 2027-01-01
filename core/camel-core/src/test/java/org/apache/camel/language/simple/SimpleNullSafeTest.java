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

import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.apache.camel.LanguageTestSupport;
import org.apache.camel.language.bean.RuntimeBeanExpressionException;
import org.apache.camel.support.builder.ExpressionBuilder;
import org.apache.camel.support.builder.ValueBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-29130: the null safe operator covers a null on its left, whether a key or a method gave the null. An index
 * outside a List is not a null: it fails, unless the operator is before the index. Each form is tested with a key that
 * is there too, as null is also what a key that is not read at all gives.
 */
public class SimpleNullSafeTest extends LanguageTestSupport {

    private final Map<String, Object> data = Map.of("a", Map.of("n", 5));

    @Override
    protected String getLanguageName() {
        return "simple";
    }

    @BeforeEach
    public void prepareMessage() {
        exchange.getIn().setBody(data);
        exchange.getIn().setHeader("H", data);
        exchange.setVariable("V", data);
        exchange.setProperty("P", data);
    }

    @Test
    public void testNullSafeAfterKey() {
        assertExpression("${body[a]?.n}", 5);
        assertExpression("${body[a]?.size}", 1);
        assertExpression("${body[x]?.n}", null);
        assertExpression("${body[x]?.size}", null);
        // the rest of the path is not evaluated
        assertExpression("${body[x]?.n.foo[0].bar}", null);
    }

    @Test
    public void testNullSafeAfterMethod() {
        assertExpression("${body.get('a')?.size}", 1);
        assertExpression("${body.get('x')?.size}", null);
    }

    @Test
    public void testNullSafeBeforeKey() {
        assertExpression("${body?[a].size}", 1);
        assertExpression("${body?[x].size}", null);
        assertExpression("${body?.get('a').size}", 1);
        assertExpression("${body?.get('x').size}", null);
        assertExpression("${body[a]?[n]}", 5);
        assertExpression("${body[x]?[n]}", null);
        assertExpression("${body.a?[n]}", 5);
        assertExpression("${body.get('a')?[n]}", 5);
        assertExpression("${body.get('x')?[n]}", null);
    }

    @Test
    public void testNullSafeAfterFieldThatIsNull() {
        exchange.getIn().setBody(Collections.singletonMap("address", null));
        assertExpression("${body.address?[city]}", null);
        assertExpression("${body.address?.city}", null);

        // a name that is not a key is a mistake, and is not hidden by the operator after it
        assertThrows(RuntimeBeanExpressionException.class, () -> assertExpression("${body.adress?[city]}", null));
        assertThrows(RuntimeBeanExpressionException.class, () -> assertExpression("${body.adress?.city}", null));
    }

    @Test
    public void testNullSafeIndex() {
        exchange.getIn().setBody(Map.of("list", List.of("x", "yy")));
        assertExpression("${body.list?[0]}", "x");
        assertExpression("${body.list?[last].length()}", 2);
        assertExpression("${body.list?[5]}", null);
        assertExpression("${body.list?[5].length()}", null);

        // the index is before the operator, so it must be there
        RuntimeBeanExpressionException e = assertThrows(RuntimeBeanExpressionException.class,
                () -> assertExpression("${body.list[5]?.length()}", null));
        assertInstanceOf(IndexOutOfBoundsException.class, e.getCause());
    }

    @Test
    public void testNullSafeKeyFromFunction() {
        exchange.getIn().setHeader("key", "a");
        assertExpression("${header.H?[${header.key}]}", Map.of("n", 5));
        assertExpression("${body?[${header.key}].size}", 1);
        // no key is null, and not the object the key is for
        assertExpression("${header.H?[${header.unknown}]}", null);
        assertExpression("${body?[${header.unknown}]}", null);
        assertExpression("${body?[${header.unknown}].size}", null);
        // also when the operator is after the key, or not used: size must not be read from the body itself
        assertExpression("${body[${header.key}]?.n}", 5);
        assertExpression("${body[${header.unknown}]?.size}", null);
        assertExpression("${body[${header.unknown}]}", null);
        assertExpression("${header.H[${header.unknown}]}", null);
        assertThrows(RuntimeBeanExpressionException.class,
                () -> assertExpression("${body[${header.unknown}].size}", null));
    }

    @Test
    public void testNullSafeOnHeaderVariableAndExchangeProperty() {
        for (String name : new String[] { "header.H", "variable.V", "exchangeProperty.P" }) {
            assertExpression("${" + name + "?[a]}", Map.of("n", 5));
            assertExpression("${" + name + "?[a].size}", 1);
            assertExpression("${" + name + "?[x]}", null);
            assertExpression("${" + name + "?[x].size}", null);
            assertExpression("${" + name + "[a]?.n}", 5);
            assertExpression("${" + name + "[x]?.n}", null);
        }
        assertExpression("${header?.H?[a]}", Map.of("n", 5));
        exchange.getIn().setHeader("x", "H");
        assertExpression("${header.${header.x}?[a]}", Map.of("n", 5));
        assertExpression("${header.unknown?[a].size}", null);
        assertExpression("${variable.unknown?[a].size}", null);
        assertExpression("${exchangeProperty.unknown?[a].size}", null);
    }

    @Test
    public void testNullSafeInBeanLanguageAndMethodOfValueBuilder() {
        assertEquals(5, beanExpression("get('a')?.n"));
        assertNull(beanExpression("get('x')?.n"));

        assertEquals(1, methodOnBody("get('a')?.size"));
        assertNull(methodOnBody("get('x')?.size"));
    }

    @Test
    public void testWithoutNullSafeFails() {
        for (String text : new String[] { "${body[x].size}", "${header.H[x].size}" }) {
            RuntimeBeanExpressionException e = assertThrows(RuntimeBeanExpressionException.class,
                    () -> assertExpression(text, null));
            assertTrue(e.getMessage().endsWith("due last method returned null and therefore cannot continue to invoke"
                                               + " method .size on a null instance"),
                    e.getMessage());
        }
    }

    private Object beanExpression(String method) {
        var exp = ExpressionBuilder.beanExpression(data, method);
        exp.init(context);
        return exp.evaluate(exchange, Object.class);
    }

    private Object methodOnBody(String method) {
        var exp = new ValueBuilder(ExpressionBuilder.bodyExpression()).method(method);
        exp.init(context);
        return exp.evaluate(exchange, Object.class);
    }
}
