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

import org.apache.camel.LanguageTestSupport;
import org.junit.jupiter.api.Test;

/**
 * CAMEL-28726: a missing header, exchangeProperty, or variable whose key embeds a nested Simple function (e.g.
 * {@code ${header.name${header.x}}}) must evaluate to {@code null} instead of throwing
 * {@code SimpleIllegalSyntaxException} when splitting OGNL.
 */
public class SimpleNestedKeyMissingTest extends LanguageTestSupport {

    @Override
    protected String getLanguageName() {
        return "simple";
    }

    @Test
    public void testMissingHeaderWithNestedFunction() {
        exchange.getIn().setHeader("x", "1");
        assertExpression("${header.name${header.x}}", null);
        assertExpression("${header.name${header.x}?.length()}", null);

        exchange.getIn().setHeader("name1", "hello");
        assertExpression("${header.name${header.x}}", "hello");
        assertExpression("${header.name${header.x}.length()}", 5);
    }

    @Test
    public void testMissingExchangePropertyWithNestedFunction() {
        exchange.getIn().setHeader("x", "1");
        assertExpression("${exchangeProperty.name${header.x}}", null);
        assertExpression("${exchangeProperty.name${header.x}?.length()}", null);

        exchange.setProperty("name1", "world");
        assertExpression("${exchangeProperty.name${header.x}}", "world");
        assertExpression("${exchangeProperty.name${header.x}.length()}", 5);
    }

    @Test
    public void testMissingVariableWithNestedFunction() {
        exchange.getIn().setHeader("x", "1");
        assertExpression("${variable.name${header.x}}", null);
        assertExpression("${variable.name${header.x}?.length()}", null);

        exchange.setVariable("name1", "camel");
        assertExpression("${variable.name${header.x}}", "camel");
        assertExpression("${variable.name${header.x}.length()}", 5);
    }
}
