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

import java.time.Duration;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.datasonnet.document.MediaTypes;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.RuntimeExpressionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.dataweave.DataWeaveConversionException;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.Language;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DataWeaveAutoDetectTest extends CamelTestSupport {

    @Test
    void testDataWeaveResourceAutoDetect() throws Exception {
        template.sendBody("direct:dwlResource", "{\"name\": \"Camel\"}");
        MockEndpoint mock = getMockEndpoint("mock:result");
        Exchange exchange = mock.assertExchangeReceived(0);
        String response = exchange.getMessage().getBody(String.class);
        JSONAssert.assertEquals("{\"name\": \"Camel\", \"greeting\": \"Hello, Camel\"}", response, true);
    }

    @Test
    void testDataWeaveInlineAutoDetect() throws Exception {
        template.sendBody("direct:dwlInline", "{\"name\": \"Camel\"}");
        MockEndpoint mock = getMockEndpoint("mock:result");
        Exchange exchange = mock.assertExchangeReceived(0);
        String response = exchange.getMessage().getBody(String.class);
        JSONAssert.assertEquals("{\"greeting\": \"Hello, Camel\"}", response, true);
    }

    /**
     * The error names the constructs that cannot be converted.
     */
    @Test
    void testUnsupportedConstructsAreNamed() {
        Language language = context.resolveLanguage("datasonnet");
        String message = assertThrows(DataWeaveConversionException.class, () -> language.createExpression("""
                %dw 2.0
                import cut from modules::Missing
                ---
                cut(payload.name)
                """)).getMessage();
        assertTrue(message.contains("2 construct(s)"), message);
        assertTrue(message.contains(": import of module: modules::Missing, unknown function: cut."), message);
    }

    /**
     * The time of orderBy must not grow with the square of the number of items: with that this takes minutes.
     */
    @Test
    void testOrderByOfManyItems() {
        int size = 10_000;
        String body = IntStream.range(0, size).mapToObj(i -> "{\"k\": \"k" + (size * 2 - i) + "\"}")
                .collect(Collectors.joining(",", "[", "]"));
        Expression expression = context.resolveLanguage("datasonnet").createExpression("""
                %dw 2.0
                output application/json
                ---
                (payload orderBy $.k)[0].k
                """, new Object[] { String.class, null, "application/json", "application/json" });
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody(body);
        String first = assertTimeoutPreemptively(Duration.ofSeconds(60), () -> expression.evaluate(exchange, String.class));
        assertEquals("\"k10001\"", first);
    }

    /**
     * The error mapping of a Mule error handler, with the exception that Camel caught.
     */
    @Test
    void testMuleErrorAndCorrelationId() throws Exception {
        Exchange answer = template.request("direct:muleError",
                e -> e.getMessage().setHeader("X-Correlation-ID", "my-id"));
        JSONAssert.assertEquals("{\"id\": \"my-id\", \"type\": \"ORDER:NOT_FOUND\", \"text\": \"No order 5\"}",
                answer.getMessage().getBody(String.class), true);

        // without the header it is the exchange id
        answer = template.request("direct:muleError", e -> {
        });
        JSONAssert.assertEquals(
                "{\"id\": \"" + answer.getExchangeId() + "\", \"type\": \"ORDER:NOT_FOUND\", \"text\": \"No order 5\"}",
                answer.getMessage().getBody(String.class), true);
    }

    @Test
    void testMuleErrorType() {
        Object[] json = { String.class, null, "application/json", "application/json" };
        Language language = context.resolveLanguage("datasonnet");
        Exchange exchange = new DefaultExchange(context);
        // no error
        assertEquals("null", language.createExpression("%dw 2.0\n---\nerror.description", json)
                .evaluate(exchange, String.class));

        // the error type is not guessed, also not when there is a default
        Expression type = language.createExpression("%dw 2.0\n---\nerror.errorType.identifier default \"X\"", json);
        Exception e = assertThrows(RuntimeExpressionException.class, () -> type.evaluate(exchange, String.class));
        assertTrue(e.getCause().getMessage().startsWith("Problem executing script: com.datasonnet.jsonnet.Error: "
                                                        + "The variable errorType with the Mule error type, such as "
                                                        + "HTTP:NOT_FOUND, is not set\n"),
                e.getCause().getMessage());
        for (String invalid : new String[] { "NOT_FOUND", ":NOT_FOUND", "HTTP:", "A:B:C", "" }) {
            exchange.setVariable("errorType", invalid);
            assertThrows(RuntimeExpressionException.class, () -> type.evaluate(exchange, String.class), invalid);
        }
        exchange.setVariable("errorType", "HTTP:NOT_FOUND");
        assertEquals("\"NOT_FOUND\"", type.evaluate(exchange, String.class));
    }

    /**
     * A script that an older version of Camel converted imports the library without the cml functions.
     */
    @Test
    void testScriptConvertedByOlderVersion() throws Exception {
        String script = """
                local dw = import 'camel-dataweave.libsonnet';
                {
                  sum: dw.sum(body.n), avg: dw.avg(body.n), round: dw.round(2.5), abs: dw.abs(-1), even: dw.isEven(2),
                  max: dw.max(body.n), sorted: dw.orderBy(body.n, function(x, i) -x), minus: dw.minus(5, 2),
                  text: "a" + dw.str(1) + dw.toString(1.5), join: dw.joinBy(body.n, "-"), missing: dw.toString(null),
                  integer: dw.isInteger(1.5), none: dw.default(dw.sum(null), 0)
                }""";
        String result = context.resolveLanguage("datasonnet")
                .createExpression(script, new Object[] {
                        String.class, null, MediaTypes.APPLICATION_JSON_VALUE, MediaTypes.APPLICATION_JSON_VALUE })
                .evaluate(createExchangeWithBody("{\"n\": [1, 5, 3]}"), String.class);
        JSONAssert.assertEquals("""
                {
                  "sum": 9, "avg": 3, "round": 3, "abs": 1, "even": true, "max": 5, "sorted": [5, 3, 1], "minus": 3,
                  "text": "a11.5", "join": "1-5-3", "missing": null, "integer": false, "none": 0
                }""", result, true);
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:dwlResource")
                        .transform(datasonnet("resource:classpath:simpleMapping.dwl", String.class,
                                MediaTypes.APPLICATION_JSON_VALUE, MediaTypes.APPLICATION_JSON_VALUE))
                        .to("mock:result");

                from("direct:muleError")
                        .onException(IllegalArgumentException.class)
                            .handled(true)
                            .setVariable("errorType", constant("ORDER:NOT_FOUND"))
                            .transform(datasonnet("""
                                    %dw 2.0
                                    output application/json
                                    ---
                                    {
                                      id: correlationId,
                                      "type": error.errorType.namespace ++ ":" ++ error.errorType.identifier,
                                      text: error.description
                                    }
                                    """, String.class,
                                    MediaTypes.APPLICATION_JSON_VALUE, MediaTypes.APPLICATION_JSON_VALUE))
                        .end()
                        .throwException(new IllegalArgumentException("No order 5"));

                from("direct:dwlInline")
                        .transform(datasonnet(
                                "%dw 2.0\noutput application/json\n---\n{ greeting: \"Hello, \" ++ payload.name }",
                                String.class,
                                MediaTypes.APPLICATION_JSON_VALUE, MediaTypes.APPLICATION_JSON_VALUE))
                        .to("mock:result");
            }
        };
    }
}
