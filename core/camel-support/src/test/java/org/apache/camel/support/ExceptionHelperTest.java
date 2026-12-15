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
package org.apache.camel.support;

import java.net.SocketTimeoutException;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.HttpResponseAware;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

public class ExceptionHelperTest {

    @Test
    public void testMessageWithRootCause() {
        assertNull(ExceptionHelper.messageWithRootCause(null));
        assertEquals("bad", ExceptionHelper.messageWithRootCause(new IllegalArgumentException("bad")));

        // the wrapper does not say what is wrong: the message of the root cause is added
        Exception e = new RuntimeCamelException(
                "Error pre-parsing resource: file:x.yaml",
                new IllegalStateException("wrap", new IllegalArgumentException("line 3, column 7")));
        assertEquals("Error pre-parsing resource: file:x.yaml Caused by: line 3, column 7",
                ExceptionHelper.messageWithRootCause(e));

        // the wrapper has the message of its cause already
        Exception wrapped = new RuntimeCamelException(new IllegalArgumentException("line 3, column 7"));
        assertEquals(wrapped.getMessage(), ExceptionHelper.messageWithRootCause(wrapped));

        // a root cause without a message adds nothing
        assertEquals("Error",
                ExceptionHelper.messageWithRootCause(new RuntimeCamelException("Error", new IllegalStateException())));
    }

    @Test
    public void testGetHttpResponseCode() {
        assertEquals(503, ExceptionHelper.getHttpResponseCode(new MyHttpException(503)));

        assertNull(ExceptionHelper.getHttpResponseCode(null));
        assertNull(ExceptionHelper.getHttpResponseCode(new IllegalArgumentException("bad order")),
                "An exception without an HTTP response has no status code");
        assertNull(ExceptionHelper.getHttpResponseCode(new MyHttpException(0)), "0 is not a status code");

        // the status code is found in the causes as well
        assertEquals(503, ExceptionHelper.getHttpResponseCode(new RuntimeCamelException(new MyHttpException(503))));
    }

    @Test
    public void testUnwrapCamelWrapperException() {
        SocketTimeoutException timeout = new SocketTimeoutException("Read timed out");

        assertNull(ExceptionHelper.unwrapCamelWrapperException(null));
        assertSame(timeout, ExceptionHelper.unwrapCamelWrapperException(timeout));
        assertSame(timeout, ExceptionHelper.unwrapCamelWrapperException(new RuntimeCamelException(timeout)));
        assertSame(timeout, ExceptionHelper.unwrapCamelWrapperException(
                new CamelExecutionException("failed", null, new RuntimeCamelException(timeout))),
                "Nested wrappers are removed");

        // an exception that is not a Camel wrapper is kept, even when it has a cause
        IllegalStateException business = new IllegalStateException("bad order", new NumberFormatException("abc"));
        assertSame(business, ExceptionHelper.unwrapCamelWrapperException(new RuntimeCamelException(business)));

        // a subclass of a wrapper is kept
        RuntimeCamelException subclass = new RuntimeCamelException(timeout) {
        };
        assertSame(subclass, ExceptionHelper.unwrapCamelWrapperException(subclass));

        // a wrapper without a cause is kept
        RuntimeCamelException noCause = new RuntimeCamelException("no cause");
        assertSame(noCause, ExceptionHelper.unwrapCamelWrapperException(noCause));
    }

    private static final class MyHttpException extends Exception implements HttpResponseAware {
        private int code;

        private MyHttpException(int code) {
            this.code = code;
        }

        @Override
        public int getHttpResponseCode() {
            return code;
        }

        @Override
        public void setHttpResponseCode(int code) {
            this.code = code;
        }

        @Override
        public String getHttpResponseStatus() {
            return null;
        }

        @Override
        public void setHttpResponseStatus(String status) {
            // noop
        }
    }
}
