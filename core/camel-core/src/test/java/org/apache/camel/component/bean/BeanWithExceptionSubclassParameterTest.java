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
package org.apache.camel.component.bean;

import org.apache.camel.Body;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.ExchangeException;
import org.apache.camel.Header;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.Registry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * CAMEL-29080: a parameter whose type is a subclass of Exception gets the exception also without an annotation, as a
 * parameter of the type Exception does.
 */
public class BeanWithExceptionSubclassParameterTest extends ContextTestSupport {

    private final InvalidOrderException invalid = new InvalidOrderException("no customer");

    @Override
    protected Registry createCamelRegistry() throws Exception {
        Registry answer = super.createCamelRegistry();
        answer.bind("orders", new OrderBean());
        answer.bind("overloaded", new OverloadedBean());
        return answer;
    }

    @Test
    public void testExceptionAfterTheBody() {
        assertEquals("book: no customer", fail("bodyAndException", "book"));
        assertEquals("book: no customer", fail("bodyAndHeaderAndException", "book"));
        assertEquals("book: no customer", fail("annotatedBodyAndException", "book"));
    }

    @Test
    public void testExceptionBeforeTheBody() {
        assertEquals("no customer", fail("onlyException", "book"));
        assertEquals("no customer", fail("onlyException", null));
        assertEquals("book: no customer", fail("exceptionAndBody", "book"));
        assertEquals("null: no customer", fail("exceptionAndBody", null));
        assertEquals("book: no customer", fail("exceptionAndAnnotatedBody", "book"));
    }

    @Test
    public void testSupertypeAndOtherType() {
        assertEquals("book: no customer", fail("bodyAndSupertype", "book"));
        // the exchange has an exception, but of another type
        assertEquals("book: null", fail("bodyAndOtherException", "book"));
    }

    @Test
    public void testTheExceptionThatIsWrapped() {
        RuntimeException wrapped = new IllegalStateException("wrapper", invalid);
        assertEquals("book: no customer", template.requestBodyAndHeader("direct:bodyAndException", "book", "fail", wrapped));
        // these two are as before: the exception that was thrown, and the root cause
        assertEquals("book: wrapper", template.requestBodyAndHeader("direct:bodyAndAnyException", "book", "fail", wrapped));
        assertEquals("book: no customer",
                template.requestBodyAndHeader("direct:bodyAndAnnotatedException", "book", "fail", wrapped));
    }

    @Test
    public void testNoException() {
        assertEquals("book: null", template.requestBody("direct:noException", "book"));
        // the first parameter is the body, which cannot be converted
        assertThrows(Exception.class, () -> template.requestBody("direct:noExceptionOnlyException", "book"));
    }

    @Test
    public void testTheBodyIsAnException() {
        InvalidOrderException body = new InvalidOrderException("the body");

        // without an exception on the exchange, and also with one
        assertEquals("the body", template.requestBody("direct:noExceptionOnlyException", body));
        assertEquals("the body", fail("onlyException", body));
        assertEquals("null: the body", fail("exceptionAndBody", body));
        assertEquals("the body, no customer", fail("twoExceptions", body));
    }

    @Test
    public void testOverloadedMethodIsSelectedByTheBody() {
        assertEquals("text book", template.requestBody("direct:overloaded", "book"));
        assertEquals("exception the body",
                template.requestBody("direct:overloaded", new InvalidOrderException("the body")));
    }

    private Object fail(String method, Object body) {
        return template.requestBodyAndHeader("direct:" + method, body, "fail", invalid);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                for (String method : new String[] {
                        "bodyAndException", "bodyAndHeaderAndException", "annotatedBodyAndException", "onlyException",
                        "exceptionAndBody", "exceptionAndAnnotatedBody", "bodyAndSupertype", "bodyAndOtherException",
                        "bodyAndAnyException", "bodyAndAnnotatedException", "twoExceptions" }) {
                    from("direct:" + method)
                            .doTry()
                            .process(e -> {
                                throw e.getMessage().getHeader("fail", Exception.class);
                            })
                            .doCatch(Exception.class)
                            .bean("orders", method)
                            .end();
                }

                from("direct:noException").bean("orders", "bodyAndException");
                from("direct:noExceptionOnlyException").bean("orders", "onlyException");
                from("direct:overloaded").bean("overloaded");
            }
        };
    }

    public static class OrderBean {

        public String bodyAndException(String body, InvalidOrderException invalid) {
            return body + ": " + message(invalid);
        }

        public String bodyAndHeaderAndException(
                String body, @Header("fail") Object header, InvalidOrderException invalid) {
            return body + ": " + message(invalid);
        }

        public String annotatedBodyAndException(@Body String body, InvalidOrderException invalid) {
            return body + ": " + message(invalid);
        }

        public String onlyException(InvalidOrderException invalid) {
            return message(invalid);
        }

        public String exceptionAndBody(InvalidOrderException invalid, String body) {
            return body + ": " + message(invalid);
        }

        public String exceptionAndAnnotatedBody(InvalidOrderException invalid, @Body String body) {
            return body + ": " + message(invalid);
        }

        public String bodyAndSupertype(String body, RuntimeException invalid) {
            return body + ": " + message(invalid);
        }

        public String bodyAndOtherException(String body, IllegalStateException other) {
            return body + ": " + message(other);
        }

        public String bodyAndAnyException(String body, Exception any) {
            return body + ": " + message(any);
        }

        public String bodyAndAnnotatedException(String body, @ExchangeException Exception any) {
            return body + ": " + message(any);
        }

        public String twoExceptions(InvalidOrderException body, RuntimeException invalid) {
            return message(body) + ", " + message(invalid);
        }

        private static String message(Exception e) {
            return e != null ? e.getMessage() : null;
        }
    }

    public static class OverloadedBean {

        public String text(String body) {
            return "text " + body;
        }

        public String exception(InvalidOrderException body) {
            return "exception " + body.getMessage();
        }
    }

    public static class InvalidOrderException extends RuntimeException {

        public InvalidOrderException(String message) {
            super(message);
        }
    }
}
