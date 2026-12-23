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
package org.apache.camel.dataformat.tarfile;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.TypeConversionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.DefaultMessage;
import org.apache.camel.support.SimpleTypeConverter;
import org.apache.camel.support.TypeConverterSupport;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TarSplitterRouteIssueTest extends CamelTestSupport {

    @Test
    void testSplitter() throws Exception {
        getMockEndpoint("mock:entry").expectedMessageCount(3);

        template.sendBody("direct:decompressFiles", new File("src/test/resources/data/tarfile3.tar"));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void testSplitterWithWrongFile() throws Exception {
        getMockEndpoint("mock:entry").expectedMessageCount(0);
        getMockEndpoint("mock:errors").expectedMessageCount(1);

        // send a file which does not exit
        template.sendBody("direct:decompressFiles", new File("src/test/resources/data"));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void testSplitterWithBodyThatCannotBeConverted() throws Exception {
        InvalidPayloadException cause = sendInvalidBody(new NotConvertible());

        // the error must tell what the body was
        assertTrue(cause.getMessage().contains(NotConvertible.class.getCanonicalName()), cause.getMessage());
    }

    @Test
    void testSplitterWithNullBody() throws Exception {
        sendInvalidBody(null);
    }

    @Test
    void testSplitterWithBodyConvertedToNull() throws Exception {
        // a converter that allows null (as the one of camel-mail for a multipart without text) signals it with Void
        context.getTypeConverterRegistry().addTypeConverter(InputStream.class, ConvertedToNull.class,
                new SimpleTypeConverter(true, (type, exchange, value) -> Void.class));

        InvalidPayloadException cause = sendInvalidBody(new ConvertedToNull());

        assertTrue(cause.getMessage().contains(ConvertedToNull.class.getCanonicalName()), cause.getMessage());
    }

    @Test
    void testSplitterFallsBackToTheMessage() throws Exception {
        context.getTypeConverterRegistry().addTypeConverter(InputStream.class, ConvertibleMessage.class,
                new TypeConverterSupport() {
                    @Override
                    public <T> T convertTo(Class<T> type, Exchange exchange, Object value) {
                        try {
                            return type.cast(new FileInputStream("src/test/resources/data/tarfile3.tar"));
                        } catch (IOException e) {
                            throw new TypeConversionException(value, type, e);
                        }
                    }
                });
        Exchange exchange = new DefaultExchange(context);
        exchange.setIn(new ConvertibleMessage(context));

        // the body is null, but the message itself can be converted (as the one of camel-http-common, which gives the
        // stream of the request), so the archive must still be split
        int entries = 0;
        try (TarIterator iterator = (TarIterator) new TarSplitter().evaluate(exchange)) {
            while (iterator.hasNext()) {
                assertNotNull(iterator.next());
                entries++;
            }
        }
        assertEquals(3, entries);
    }

    @Test
    void testIteratorWithNullStream() {
        Exchange exchange = new DefaultExchange(context);

        NullPointerException e = assertThrows(NullPointerException.class, () -> new TarIterator(exchange, null));
        assertEquals("inputStream", e.getMessage());
    }

    private InvalidPayloadException sendInvalidBody(Object body) throws Exception {
        getMockEndpoint("mock:entry").expectedMessageCount(0);
        MockEndpoint errors = getMockEndpoint("mock:errors");
        errors.expectedMessageCount(1);

        template.sendBody("direct:decompressFiles", body);

        MockEndpoint.assertIsSatisfied(context);
        Exception caught = errors.getExchanges().get(0).getProperty(Exchange.EXCEPTION_CAUGHT, Exception.class);
        InvalidPayloadException cause = assertInstanceOf(InvalidPayloadException.class, caught.getCause());
        assertEquals(InputStream.class, cause.getType());
        return cause;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                errorHandler(deadLetterChannel("mock:errors"));

                from("direct:decompressFiles")
                        .split(new TarSplitter()).streaming().shareUnitOfWork()
                        .to("log:entry")
                        .to("mock:entry");
            }
        };
    }

    private static class NotConvertible {
    }

    private static class ConvertedToNull {
    }

    private static class ConvertibleMessage extends DefaultMessage {

        ConvertibleMessage(CamelContext context) {
            super(context);
        }
    }

}
