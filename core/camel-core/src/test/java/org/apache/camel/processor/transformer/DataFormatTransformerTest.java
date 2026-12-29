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

package org.apache.camel.processor.transformer;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Iterator;
import java.util.List;

import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.DataFormat;
import org.apache.camel.spi.DataType;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.service.ServiceSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DataFormatTransformerTest {

    private final DefaultCamelContext camelContext = new DefaultCamelContext();

    private final TrackingInputStream stream = new TrackingInputStream();

    @Test
    void shouldCloseInputStreamAfterUnmarshal() throws Exception {
        Exchange exchange = unmarshal(new StubDataFormat("result", null));

        assertEquals("result", exchange.getMessage().getBody());
        assertTrue(stream.closed, "Stream should be closed after the unmarshal");

    }

    @Test
    void shouldNotCloseInputStreamWhenResultIsIterator() throws Exception {
        Iterator<String> iterator = List.of("a", "b").iterator();

        Exchange exchange = unmarshal(new StubDataFormat(iterator, null));

        assertSame(iterator, exchange.getMessage().getBody());
        assertFalse(stream.closed, "Stream should be left open for the iterator");
    }

    @Test
    void shouldCloseInputStreamWhenUnmarshalFails() {
        Exception failure = new IllegalStateException("Forced");

        Exception thrown = assertThrows(IllegalStateException.class, () -> unmarshal(new StubDataFormat(null, failure)));

        assertSame(failure, thrown);
        assertTrue(stream.closed, "Stream should be closed when the unmarshal fails");
    }

    private Exchange unmarshal(DataFormat dataFormat) throws Exception {
        DataFormatTransformer transformer = new DataFormatTransformer(camelContext);
        transformer.setDataFormat(dataFormat);
        transformer.setFrom("test:in");

        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(stream);
        transformer.transform(exchange.getMessage(), new DataType("test:in"), DataType.ANY);
        return exchange;
    }

    private static final class TrackingInputStream extends ByteArrayInputStream {

        private boolean closed;

        private TrackingInputStream() {
            super(new byte[0]);
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    /**
     * Overrides {@link DataFormat#unmarshal(Exchange, Object)}, whose default implementation closes the stream.
     */
    private static final class StubDataFormat extends ServiceSupport implements DataFormat {

        private final Object result;
        private final Exception failure;

        private StubDataFormat(Object result, Exception failure) {
            this.result = result;
            this.failure = failure;
        }

        @Override
        public void marshal(Exchange exchange, Object graph, OutputStream stream) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object unmarshal(Exchange exchange, InputStream stream) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object unmarshal(Exchange exchange, Object body) throws Exception {
            if (failure != null) {
                throw failure;
            }
            return result;
        }
    }
}
