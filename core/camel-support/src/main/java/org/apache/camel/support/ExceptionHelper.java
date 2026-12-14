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

import java.io.PrintWriter;
import java.io.StringWriter;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.HttpResponseAware;
import org.apache.camel.util.ObjectHelper;

/**
 * Utilities for handling with Exception objects
 */
public class ExceptionHelper {

    private ExceptionHelper() {

    }

    /**
     * Dumps the stack trace from the given exception to a String
     *
     * @param  e the exception to print the stack trace
     * @return   A string instance with the stack trace for the given exception, or null if the exception is null
     */
    public static String stackTraceToString(Throwable e) {
        if (e == null) {
            return null;
        }
        final StringWriter writer = new StringWriter();
        final PrintWriter printWriter = new PrintWriter(writer, true);
        e.printStackTrace(printWriter);
        return writer.toString();
    }

    /**
     * The message of the exception, with the message of its root cause when the exception wraps another one whose
     * message it does not include (such as <tt>Error pre-parsing resource: file:x.yaml</tt> that wraps the parser error
     * with the line and column).
     *
     * @param  e the exception
     * @return   the message, with <tt>Caused by: </tt> and the message of the root cause when it adds something
     */
    public static String messageWithRootCause(Throwable e) {
        if (e == null) {
            return null;
        }
        String msg = e.getMessage();
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String rootMsg = root.getMessage();
        if (root == e || rootMsg == null || rootMsg.isBlank() || msg != null && msg.contains(rootMsg)) {
            return msg;
        }
        return msg == null ? rootMsg : msg + " Caused by: " + rootMsg;
    }

    /**
     * Gets the HTTP status code of the response that caused the exception.
     * <p/>
     * The exception and its causes are walked from the bottom up (the same order as <tt>onException</tt> uses, see
     * {@link ObjectHelper#createExceptionIterable(Throwable)}), and the first one that implements
     * {@link HttpResponseAware} with a status code above 0 is used. Such an exception is the
     * <tt>HttpOperationFailedException</tt> that camel-http, camel-undertow and camel-vertx-http throw when the server
     * returns an error status code.
     *
     * @param  e the exception
     * @return   the HTTP status code (above 0), or <tt>null</tt> if the exception is <tt>null</tt> or no exception in
     *           the chain has an HTTP status code
     */
    public static Integer getHttpResponseCode(Throwable e) {
        if (e == null) {
            return null;
        }
        for (Throwable t : ObjectHelper.createExceptionIterable(e)) {
            if (t instanceof HttpResponseAware hra && hra.getHttpResponseCode() > 0) {
                return hra.getHttpResponseCode();
            }
        }
        return null;
    }

    /**
     * Removes the Camel wrapper exceptions from the top of the exception chain.
     * <p/>
     * Camel wraps a checked exception in a {@link RuntimeCamelException} or a {@link CamelExecutionException}. These
     * wrappers say nothing about the error, so this method returns the first cause that is not such a wrapper. Only
     * these two exact classes are removed: their subclasses, and all other exceptions, are kept. For example, a
     * <tt>RuntimeCamelException</tt> caused by a <tt>SocketTimeoutException</tt> gives the
     * <tt>SocketTimeoutException</tt>, and a <tt>ValidationException</tt> caused by a <tt>NumberFormatException</tt>
     * gives the <tt>ValidationException</tt>.
     *
     * @param  e the exception
     * @return   the first exception in the chain that is not a Camel wrapper, or the last wrapper if it has no cause,
     *           or <tt>null</tt> if the exception is <tt>null</tt>
     */
    public static Throwable unwrapCamelWrapperException(Throwable e) {
        Throwable answer = e;
        // the depth limit guards against a cause that refers back to an exception in the chain
        for (int depth = 0; answer != null && answer.getCause() != null && depth < 100; depth++) {
            Class<?> type = answer.getClass();
            if (type != RuntimeCamelException.class && type != CamelExecutionException.class) {
                break;
            }
            answer = answer.getCause();
        }
        return answer;
    }
}
