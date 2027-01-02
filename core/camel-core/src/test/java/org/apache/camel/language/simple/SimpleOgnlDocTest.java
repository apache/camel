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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.LanguageTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Examples of the "OGNL Expressions" page of the Simple language (simple-ognl.adoc), each with the result that the page
 * gives for it. A failure here means that the page and the language no longer agree: fix the one that is wrong.
 * <p/>
 * More about keys in brackets is in {@link SimpleKeyInBracketsTest}. The null-safe operator after a key that is not
 * there, as in <code>${body[foo]?.name}</code>, is left out: it does not work yet (CAMEL-29130).
 */
public class SimpleOgnlDocTest extends LanguageTestSupport {

    @Override
    protected String getLanguageName() {
        return "simple";
    }

    @Test
    public void testGetterShorthandAndRealMethodName() {
        exchange.getIn().setBody(new Customer("Jackson", null));

        assertExpression("${body.familyName}", "Jackson");
        assertExpression("${body.getFamilyName()}", "Jackson");
    }

    @Test
    public void testOgnlInvokesTheJavaMethodNotTheFunction() {
        exchange.getIn().setBody("Hello");

        // String.substring(int), and the Simple function that clips
        assertExpression("${body.substring(2)}", "llo");
        assertExpression("${substring(2)}", "llo");
        // the function takes a negative number, and the JDK method does not
        assertExpression("${substring(-2)}", "Hel");
        assertThatThrownBy(() -> evaluate("${body.substring(-2)}"))
                .hasRootCauseInstanceOf(StringIndexOutOfBoundsException.class);

        // the function with the source as an argument: the foo header is abc
        assertExpression("${substring(0,-2,${header.foo})}", "a");
    }

    @Test
    public void testBasicExamples() {
        Address address = new Address("Main Street", 2200, List.of("line 1", "line 2", "line 3"));
        exchange.getIn().setBody(new Customer("Jackson", address));

        assertThat(evaluate("${body.address}")).isSameAs(address);
        assertExpression("${body.address.street}", "Main Street");
        assertExpression("${body.address.zip}", 2200);

        assertExpression("${body.getAddress.getStreet}", "Main Street");
        assertExpression("${body.getAddress().getStreet()}", "Main Street");
        assertExpression("${body.address.getZip}", 2200);
        // any method, not only a getter
        assertExpression("${body.doSomething}", "did something");
    }

    @Test
    public void testNullSafeOperator() {
        exchange.getIn().setBody(new Customer("Jackson", null));
        assertThat(evaluate("${body?.address?.street}")).isNull();

        exchange.getIn().setBody(new Customer("Jackson", new Address("Main Street", 2200, List.of())));
        assertExpression("${body?.address?.street}", "Main Street");
    }

    @Test
    public void testVoidMethodEvaluatesToNull() {
        Customer customer = new Customer("Jackson", null);
        exchange.getIn().setBody(customer);

        assertThat(evaluate("${body.setStatus('done')}")).isNull();
        // called for its side effect
        assertThat(customer.getStatus()).isEqualTo("done");
    }

    @Test
    public void testMapKeys() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("foo", new Customer("Jackson", null));
        map.put("foo bar", new Customer("Smith", null));
        map.put("this.is.foo", "dotted");
        map.put("sku", "A-1");
        map.put("size", "XL");
        exchange.getIn().setBody(map);

        assertExpression("${body[foo].familyName}", "Jackson");
        // a key with a space must be in quotes
        assertExpression("${body['foo bar'].familyName}", "Smith");
        assertThat(evaluate("${body[foo]}")).isSameAs(map.get("foo"));
        assertExpression("${body[this.is.foo]}", "dotted");

        // a Map is read with a dot when it has no method of that name
        assertExpression("${body.sku}", "A-1");
        assertExpression("${body[sku]}", "A-1");
        // a method still wins: size() and not the key size
        assertExpression("${body.size}", 5);
        assertExpression("${body[size]}", "XL");
        // a name that is neither a method nor a key still fails
        assertThatThrownBy(() -> evaluate("${body.skuu}")).hasStackTraceContaining("skuu");
    }

    @Test
    public void testNestedFunctionAsKeyOrIndex() {
        exchange.getIn().setHeader("items", List.of("apple", "banana", "cherry"));
        exchange.setProperty(Exchange.LOOP_INDEX, 1);
        assertExpression("${header.items[${exchangeProperty.CamelLoopIndex}]}", "banana");

        exchange.getIn().setBody(List.of(new Customer("Jackson", null), new Customer("Smith", null)));
        exchange.getIn().setHeader("index", 1);
        assertExpression("${body[${header.index}].familyName}", "Smith");
    }

    @Test
    public void testKeyAfterANameInBrackets() {
        exchange.setVariable("my.order", Map.of("id", 123));
        assertExpression("${variable['my.order'][id]}", 123);

        exchange.getIn().setHeader("order", Map.of("id", 456));
        assertExpression("${header[order][id]}", 456);
        assertExpression("${header.order[id]}", 456);
    }

    @Test
    public void testListIndexAndLast() {
        Address address = new Address("Main Street", 2200, List.of("line 1", "line 2", "line 3"));
        exchange.getIn().setBody(new Customer("Jackson", address));

        assertExpression("${body.address.lines[0]}", "line 1");
        assertExpression("${body.address.lines[1]}", "line 2");
        assertExpression("${body.address.lines[2]}", "line 3");
        assertExpression("${body.address.lines[last]}", "line 3");
        assertExpression("${body.address.lines[last-1]}", "line 2");
        assertExpression("${body.address.lines[last-2]}", "line 1");
        assertExpression("${body.address.lines.size}", 3);
    }

    @Test
    public void testArrayLength() {
        exchange.getIn().setBody(new String[] { "foo", "bar", "cat" });

        assertExpression("There are ${body.length} lines", "There are 3 lines");
        assertExpression("There are ${length()} lines", "There are 3 lines");
    }

    @Test
    public void testCombinedWithOperators() {
        exchange.getIn().setBody(new Customer("Jackson", new Address("Main Street", 2200, List.of())));
        assertPredicate("${body.address.zip} > 1000", true);

        exchange.getIn().setBody(new Customer("Jackson", new Address("Main Street", 900, List.of())));
        assertPredicate("${body.address.zip} > 1000", false);
    }

    private Object evaluate(String expression) {
        return evaluateExpression(expression, null);
    }

    public static final class Customer {

        private final String familyName;
        private final Address address;
        private String status;

        public Customer(String familyName, Address address) {
            this.familyName = familyName;
            this.address = address;
        }

        public String getFamilyName() {
            return familyName;
        }

        public Address getAddress() {
            return address;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }

        public String doSomething() {
            return "did something";
        }
    }

    public static final class Address {

        private final String street;
        private final int zip;
        private final List<String> lines;

        public Address(String street, int zip, List<String> lines) {
            this.street = street;
            this.zip = zip;
            this.lines = lines;
        }

        public String getStreet() {
            return street;
        }

        public int getZip() {
            return zip;
        }

        public List<String> getLines() {
            return lines;
        }
    }

}
