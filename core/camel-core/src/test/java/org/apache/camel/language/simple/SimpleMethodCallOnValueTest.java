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

import org.apache.camel.CamelContext;
import org.apache.camel.LanguageTestSupport;
import org.apache.camel.spi.Registry;
import org.junit.jupiter.api.Test;

/**
 * A method call on a value of the message, such as <code>${body.trim()}</code>, runs on the value as it is.
 */
public class SimpleMethodCallOnValueTest extends LanguageTestSupport {

    private static final String TEXT = "a {{foo}} b";
    private static final String PADDED_TEXT = " " + TEXT + " ";

    @Override
    protected String getLanguageName() {
        return "simple";
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getPropertiesComponent().addInitialProperty("foo", "bar");
        return context;
    }

    @Override
    protected Registry createCamelRegistry() throws Exception {
        Registry registry = super.createCamelRegistry();
        registry.bind("myBean", new MyBean());
        return registry;
    }

    @Test
    public void testBodyMethodCall() {
        exchange.getIn().setBody(TEXT);

        assertExpression("${body}", TEXT);
        assertExpression("${body.toString()}", TEXT);
        assertExpression("${body.length()}", TEXT.length());
    }

    @Test
    public void testHeaderPropertyAndVariableMethodCall() {
        exchange.getIn().setHeader("text", PADDED_TEXT);
        exchange.setProperty("text", PADDED_TEXT);
        exchange.setVariable("text", PADDED_TEXT);

        assertExpression("${header.text.trim()}", TEXT);
        assertExpression("${exchangeProperty.text.trim()}", TEXT);
        assertExpression("${variable.text.trim()}", TEXT);
    }

    @Test
    public void testConvertedBodyMethodCall() {
        exchange.getIn().setBody(PADDED_TEXT);

        assertExpression("${bodyAs(String).trim()}", TEXT);
        assertExpression("${mandatoryBodyAs(String).trim()}", TEXT);
        assertExpression("${convertTo(String).trim()}", TEXT);
    }

    @Test
    public void testMethodCallOnValueWithUnknownPropertyName() {
        exchange.getIn().setBody("a {{unknown}} b");

        assertExpression("${body.toString()}", "a {{unknown}} b");
    }

    @Test
    public void testMethodCallOnValueStartingWithExchange() {
        exchange.getIn().setBody("Exchange.FILE_NAME");
        assertExpression("${body.toString()}", "Exchange.FILE_NAME");

        exchange.getIn().setBody("Exchange.UNKNOWN_NAME");
        assertExpression("${body.toString()}", "Exchange.UNKNOWN_NAME");
    }

    @Test
    public void testMethodCallOnValueStartingWithHash() {
        exchange.getIn().setBody("# Title");
        assertExpression("${body.toString()}", "# Title");

        exchange.getIn().setBody("#FF0000");
        assertExpression("${body.toLowerCase()}", "#ff0000");

        exchange.getIn().setBody("#myBean");
        assertExpression("${body.toString()}", "#myBean");
    }

    public static class MyBean {

        @Override
        public String toString() {
            return "MyBean";
        }
    }
}
