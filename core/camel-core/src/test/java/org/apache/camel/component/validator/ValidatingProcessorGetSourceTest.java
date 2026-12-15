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
package org.apache.camel.component.validator;

import java.util.Date;

import javax.xml.transform.Source;
import javax.xml.transform.dom.DOMSource;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.ExpectedBodyTypeException;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.processor.validation.ValidatingProcessor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Direct unit tests for {@link ValidatingProcessor#getSource(Exchange, Object)} (CAMEL-27866).
 *
 * <p>
 * When {@code headerName} is set and the header value cannot be converted to a {@code javax.xml.transform.Source},
 * {@code getSource()} must consult {@code failOnNullHeader}, not {@code failOnNullBody}. These tests call the protected
 * method directly to pin that branch, which is unreachable from the endpoint (a {@code Date} header goes via the
 * InputStream path there).
 */
class ValidatingProcessorGetSourceTest extends ContextTestSupport {

    /** Exposes the protected {@link ValidatingProcessor#getSource(Exchange, Object)} for testing. */
    private static class TestableProcessor extends ValidatingProcessor {
        Source callGetSource(Exchange exchange, Object content) {
            return getSource(exchange, content);
        }
    }

    /**
     * With {@code headerName} set and {@code failOnNullHeader=false}: an unconvertible header value (a {@link Date})
     * must yield an empty {@link DOMSource} rather than throw.
     * <p>
     * Before the fix, {@code failOnNullBody} was checked unconditionally, so this would throw
     * {@link ExpectedBodyTypeException} when {@code failOnNullBody=true} (the default).
     */
    @Test
    void testUnconvertibleHeaderYieldsEmptySourceWhenFailOnNullHeaderIsFalse() {
        TestableProcessor processor = new TestableProcessor();
        processor.setHeaderName("xml-header");
        processor.setFailOnNullHeader(false);
        processor.setFailOnNullBody(true); // default; must NOT be consulted in header mode

        Exchange exchange = new DefaultExchange(context);
        Source source = processor.callGetSource(exchange, new Date());

        assertInstanceOf(DOMSource.class, source,
                "An unconvertible header value with failOnNullHeader=false must produce an empty DOMSource");
    }

    /**
     * With {@code headerName} set and {@code failOnNullHeader=true} (default): an unconvertible header value (a
     * {@link Date}) must throw {@link ExpectedBodyTypeException}.
     */
    @Test
    void testUnconvertibleHeaderThrowsWhenFailOnNullHeaderIsTrue() {
        TestableProcessor processor = new TestableProcessor();
        processor.setHeaderName("xml-header");
        processor.setFailOnNullHeader(true);
        processor.setFailOnNullBody(false); // must NOT be consulted in header mode

        Exchange exchange = new DefaultExchange(context);

        assertThrows(ExpectedBodyTypeException.class,
                () -> processor.callGetSource(exchange, new Date()),
                "An unconvertible header value with failOnNullHeader=true must throw ExpectedBodyTypeException");
    }
}
