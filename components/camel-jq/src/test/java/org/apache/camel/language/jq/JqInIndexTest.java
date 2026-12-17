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
package org.apache.camel.language.jq;

import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.Predicate;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The jq builtins IN and INDEX, as jq 1.7 defines them (CAMEL-28469).
 */
public class JqInIndexTest extends JqTestSupport {

    private boolean matches(String jq, JsonNode body) {
        Predicate predicate = context.resolveLanguage("jq").createPredicate(jq);
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody(body);
        return predicate.matches(exchange);
    }

    private String evaluate(String jq, JsonNode body) {
        Expression expression = context.resolveLanguage("jq").createExpression(jq);
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody(body);
        return expression.evaluate(exchange, String.class);
    }

    @Test
    public void testIn() throws Exception {
        JsonNode order = MAPPER.readTree("{\"id\": 1001, \"country\": \"SE\"}");
        assertTrue(matches(".country | IN(\"DK\", \"SE\", \"NO\", \"DE\")", order));
        assertFalse(matches(".country | IN(\"DK\", \"NO\")", order));
        // as an AI model writes a country check: the orders not from the four countries
        assertFalse(matches(".country | IN(\"DK\", \"SE\", \"NO\", \"DE\") | not", order));
        // IN(source; s): whether any value of the source is one of s
        assertTrue(matches("IN(.country, \"US\"; \"SE\", \"DK\")", order));
        assertFalse(matches("IN(\"US\"; \"SE\", \"DK\")", order));
    }

    @Test
    public void testIndex() throws Exception {
        JsonNode orders = MAPPER.readTree("[{\"id\": 1001, \"country\": \"SE\"}, {\"id\": 1002, \"country\": \"DK\"}]");
        assertEquals(
                MAPPER.readTree(
                        "{\"1001\": {\"id\": 1001, \"country\": \"SE\"}, \"1002\": {\"id\": 1002, \"country\": \"DK\"}}"),
                MAPPER.readTree(evaluate("INDEX(.id)", orders)));
        assertEquals(
                MAPPER.readTree("{\"SE\": {\"id\": 1001, \"country\": \"SE\"}, \"DK\": {\"id\": 1002, \"country\": \"DK\"}}"),
                MAPPER.readTree(evaluate("INDEX(.[]; .country)", orders)));
    }
}
