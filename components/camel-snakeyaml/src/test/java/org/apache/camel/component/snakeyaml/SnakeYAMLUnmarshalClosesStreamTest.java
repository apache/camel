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
package org.apache.camel.component.snakeyaml;

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.snakeyaml.model.TestPojo;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.SimpleTypeConverter;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.error.YAMLException;

import static org.apache.camel.component.snakeyaml.SnakeYAMLTestHelper.createDataFormat;
import static org.apache.camel.component.snakeyaml.SnakeYAMLTestHelper.createTestPojo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * When the data format converts the body to an InputStream, it closes this stream, also after a failed unmarshal. A
 * body that is itself an InputStream belongs to the caller, so the data format does not close it.
 */
class SnakeYAMLUnmarshalClosesStreamTest extends CamelTestSupport {

    private static final String YAML = "name: Camel";

    // the list has no end
    private static final String NOT_WELL_FORMED = "name: [";

    private final SnakeYAMLDataFormat yaml = createDataFormat(TestPojo.class);

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        // a body type that only this converter can read. The body holds the stream that the converter returns, so that
        // the test sees the close
        context.getTypeConverterRegistry().addTypeConverter(InputStream.class, StreamBody.class,
                new SimpleTypeConverter(false, (type, exchange, body) -> ((StreamBody) body).stream()));
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:unmarshal").unmarshal(yaml);
            }
        };
    }

    @Test
    void theInputStreamConvertedFromTheBodyIsClosed() {
        StreamBody body = new StreamBody(new TrackingInputStream(YAML));

        assertEquals(createTestPojo(), template.requestBody("direct:unmarshal", body));
        assertTrue(body.stream().closed, "the stream the data format got by conversion is closed");
    }

    @Test
    void theInputStreamConvertedFromTheBodyIsClosedWhenTheUnmarshalFails() {
        StreamBody body = new StreamBody(new TrackingInputStream(NOT_WELL_FORMED));

        Exception e = assertThrows(CamelExecutionException.class, () -> template.requestBody("direct:unmarshal", body));
        assertInstanceOf(YAMLException.class, e.getCause());
        assertTrue(body.stream().closed, "the stream the data format got by conversion is closed");
    }

    @Test
    void theInputStreamConvertedFromTheBodyIsClosedWhenNoReaderCanBeCreated() {
        StreamBody body = new StreamBody(new TrackingInputStream(YAML));

        Exception e = assertThrows(CamelExecutionException.class,
                () -> template.requestBodyAndHeader("direct:unmarshal", body, Exchange.CHARSET_NAME, "no-such-charset"));
        assertInstanceOf(UnsupportedEncodingException.class, e.getCause());
        assertTrue(body.stream().closed, "the stream the data format got by conversion is closed");
    }

    @Test
    void anInputStreamBodyIsLeftOpenForTheCaller() throws Exception {
        TrackingInputStream body = new TrackingInputStream(YAML);

        // without a route, as a route would close this body
        assertEquals(createTestPojo(), yaml.unmarshal(new DefaultExchange(context), body));
        assertFalse(body.closed, "the InputStream body is still open");
    }

    record StreamBody(TrackingInputStream stream) {
    }

    static final class TrackingInputStream extends FilterInputStream {

        private boolean closed;

        TrackingInputStream(String yaml) {
            super(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }
}
