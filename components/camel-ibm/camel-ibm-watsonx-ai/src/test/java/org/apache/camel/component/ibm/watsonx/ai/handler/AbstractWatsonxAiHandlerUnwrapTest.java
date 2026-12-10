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
package org.apache.camel.component.ibm.watsonx.ai.handler;

import java.io.IOException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

import com.ibm.watsonx.ai.core.exception.InvalidInputArgumentException;
import com.ibm.watsonx.ai.core.exception.WatsonxException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Tests that {@link AbstractWatsonxAiHandler#unwrap(Throwable)} correctly extracts underlying {@link WatsonxException}
 * instances wrapped by {@link ExecutionException}, {@link CompletionException}, or JDK HttpClient's
 * {@link IOException}, while preserving other consumer or network exceptions.
 */
class AbstractWatsonxAiHandlerUnwrapTest {

    @Test
    void unwrapNull() {
        assertNull(AbstractWatsonxAiHandler.unwrap(null));
    }

    @Test
    void unwrapDirectWatsonxException() {
        WatsonxException we = new InvalidInputArgumentException("Invalid argument", 400, null);
        assertSame(we, AbstractWatsonxAiHandler.unwrap(we));
    }

    @Test
    void unwrapIOExceptionWrappingWatsonxException() {
        WatsonxException we = new InvalidInputArgumentException("Invalid argument", 400, null);
        IOException ioe = new IOException(we);
        assertSame(we, AbstractWatsonxAiHandler.unwrap(ioe));
    }

    @Test
    void unwrapExecutionExceptionWrappingIOExceptionWrappingWatsonxException() {
        WatsonxException we = new InvalidInputArgumentException("Invalid argument", 400, null);
        IOException ioe = new IOException(we);
        ExecutionException ee = new ExecutionException(ioe);
        assertSame(we, AbstractWatsonxAiHandler.unwrap(ee));
    }

    @Test
    void unwrapExecutionExceptionWrappingCompletionExceptionWrappingIOExceptionWrappingWatsonxException() {
        WatsonxException we = new InvalidInputArgumentException("Invalid argument", 400, null);
        IOException ioe = new IOException(we);
        CompletionException ce = new CompletionException(ioe);
        ExecutionException ee = new ExecutionException(ce);
        assertSame(we, AbstractWatsonxAiHandler.unwrap(ee));
    }

    @Test
    void unwrapCompletionExceptionWrappingWatsonxException() {
        WatsonxException we = new InvalidInputArgumentException("Invalid argument", 400, null);
        CompletionException ce = new CompletionException(we);
        assertSame(we, AbstractWatsonxAiHandler.unwrap(ce));
    }

    @Test
    void unwrapPlainIOExceptionPreserved() {
        IOException ioe = new IOException("Connection refused");
        assertSame(ioe, AbstractWatsonxAiHandler.unwrap(ioe));
    }

    @Test
    void unwrapConsumerCompletionExceptionPreserved() {
        CompletionException ce = new CompletionException("chunk refused", new IllegalStateException("refused"));
        assertSame(ce, AbstractWatsonxAiHandler.unwrap(ce));
    }

    @Test
    void unwrapOtherExceptionPreserved() {
        IllegalStateException ise = new IllegalStateException("error");
        assertSame(ise, AbstractWatsonxAiHandler.unwrap(ise));
    }
}
