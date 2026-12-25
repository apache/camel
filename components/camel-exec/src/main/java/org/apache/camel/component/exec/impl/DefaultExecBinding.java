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
package org.apache.camel.component.exec.impl;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.camel.Exchange;
import org.apache.camel.LoggingLevel;
import org.apache.camel.Message;
import org.apache.camel.component.exec.ExecBinding;
import org.apache.camel.component.exec.ExecCommand;
import org.apache.camel.component.exec.ExecEndpoint;
import org.apache.camel.component.exec.ExecResult;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.component.exec.impl.ExecParseUtils.splitCommaSeparatedToListOfInts;
import static org.apache.camel.component.exec.impl.ExecParseUtils.splitToWhiteSpaceSeparatedTokens;

/**
 * Default implementation of {@link ExecBinding}.
 *
 * @see DefaultExecBinding#writeOutputInMessage(Message, ExecResult)
 */
public class DefaultExecBinding implements ExecBinding {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultExecBinding.class);

    private static final String[] CONTROL_HEADERS = {
            EXEC_COMMAND_EXECUTABLE,
            EXEC_COMMAND_ARGS,
            EXEC_COMMAND_OUT_FILE,
            EXEC_COMMAND_WORKING_DIR,
            EXEC_COMMAND_TIMEOUT,
            EXEC_COMMAND_EXIT_VALUES,
            EXEC_USE_STDERR_ON_EMPTY_STDOUT,
            EXEC_COMMAND_LOG_LEVEL
    };

    private final Set<String> ignoredControlHeadersWarnedEndpoints = ConcurrentHashMap.newKeySet();

    @Override
    @SuppressWarnings("unchecked")
    public ExecCommand readInput(Exchange exchange, ExecEndpoint endpoint) {
        ObjectHelper.notNull(exchange, "exchange");
        ObjectHelper.notNull(endpoint, "endpoint");

        warnIgnoredControlHeaders(exchange, endpoint);
        // do not convert args as we do that manually later
        Object args = endpoint.isAllowControlHeaders() ? exchange.getIn().removeHeader(EXEC_COMMAND_ARGS) : null;
        String cmd = getAndRemoveHeader(endpoint, exchange.getIn(), EXEC_COMMAND_EXECUTABLE, endpoint.getExecutable(),
                String.class);
        String dir = getAndRemoveHeader(endpoint, exchange.getIn(), EXEC_COMMAND_WORKING_DIR, endpoint.getWorkingDir(),
                String.class);
        long timeout = readTimeout(endpoint, exchange.getIn());
        String exitValuesString
                = getAndRemoveHeader(endpoint, exchange.getIn(), EXEC_COMMAND_EXIT_VALUES, endpoint.getExitValues(),
                        String.class);
        String outFilePath
                = getAndRemoveHeader(endpoint, exchange.getIn(), EXEC_COMMAND_OUT_FILE, endpoint.getOutFile(), String.class);
        boolean useStderrOnEmptyStdout = getAndRemoveHeader(endpoint, exchange.getIn(), EXEC_USE_STDERR_ON_EMPTY_STDOUT,
                endpoint.isUseStderrOnEmptyStdout(), Boolean.class);
        LoggingLevel commandLogLevel = getAndRemoveHeader(endpoint, exchange.getIn(), EXEC_COMMAND_LOG_LEVEL,
                endpoint.getCommandLogLevel(), LoggingLevel.class);
        InputStream input = exchange.getIn().getBody(InputStream.class);

        // If the args is a list of strings already..
        List<String> argsList = null;
        if (isListOfStrings(args)) {
            argsList = (List<String>) args;
        }

        if (argsList == null) {
            // no we could not do that, then parse it as a string to a list
            String s = endpoint.getArgs();
            if (args != null) {
                // use args from header instead from endpoint
                s = exchange.getContext().getTypeConverter().convertTo(String.class, exchange, args);
            }
            LOG.debug("Parsing argument String to a List: {}", s);
            argsList = splitToWhiteSpaceSeparatedTokens(s);
        }

        Set<Integer> exitValues = new HashSet<>();
        if (exitValuesString != null && !exitValuesString.isEmpty()) {
            exitValues = new HashSet<>(splitCommaSeparatedToListOfInts(exitValuesString));
        }

        File outFile = outFilePath == null ? null : new File(outFilePath);
        return new ExecCommand(
                cmd, argsList, dir, timeout, exitValues, input, outFile, useStderrOnEmptyStdout, commandLogLevel);
    }

    private long readTimeout(ExecEndpoint endpoint, Message message) {
        long timeout = getAndRemoveHeader(endpoint, message, EXEC_COMMAND_TIMEOUT, endpoint.getTimeout(), Long.class);
        if (timeout == -1) {
            // -1 is the infinite timeout of Commons Exec, which the header has always accepted
            return ExecEndpoint.NO_TIMEOUT;
        }
        if (timeout <= 0) {
            throw new IllegalArgumentException(
                    "The timeout must be a positive number of milliseconds, but the " + EXEC_COMMAND_TIMEOUT
                                               + " header (or the timeout option) is " + timeout);
        }
        return timeout;
    }

    private boolean isListOfStrings(Object o) {
        if (o == null) {
            return false;
        }
        if (!(o instanceof List)) {
            return false;
        }
        @SuppressWarnings("rawtypes")
        List argsList = (List) o;
        for (Object s : argsList) {
            if (s.getClass() != String.class) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void writeOutput(Exchange exchange, ExecResult result) {
        ObjectHelper.notNull(exchange, "exchange");
        ObjectHelper.notNull(result, "result");

        if (exchange.getPattern().isOutCapable()) {
            writeOutputInMessage(exchange.getOut(), result);
            exchange.getOut().getHeaders().putAll(exchange.getIn().getHeaders());
        } else {
            writeOutputInMessage(exchange.getIn(), result);
        }
    }

    /**
     * Write the {@link ExecResult} in the message body. Write the stderr and the exit value for convenience in the
     * message headers. <br>
     * The stdout and/or resultFile should be accessible using a converter or using the result object directly.
     *
     * @param message a Camel message
     * @param result  an {@link ExecResult} instance
     */
    protected void writeOutputInMessage(Message message, ExecResult result) {
        message.setHeader(EXEC_STDERR, result.getStderr());
        message.setHeader(EXEC_EXIT_VALUE, result.getExitValue());
        message.setHeader(EXEC_TIMED_OUT, result.isTimedOut());
        message.setBody(result);
    }

    /**
     * Gets and removes the <code> <code>headerName</code> header form the input <code>message</code> (the header will
     * not be propagated)
     */
    protected <T> T getAndRemoveHeader(
            ExecEndpoint endpoint, Message message, String headerName, T defaultValue, Class<T> headerType) {
        T h = defaultValue;
        if (endpoint.isAllowControlHeaders()) {
            h = message.getHeader(headerName, defaultValue, headerType);
            message.removeHeader(headerName);
        }
        return h;
    }

    private void warnIgnoredControlHeaders(Exchange exchange, ExecEndpoint endpoint) {
        if (endpoint.isAllowControlHeaders()) {
            return;
        }
        Message in = exchange.getIn();
        List<String> ignored = new ArrayList<>();
        for (String headerName : CONTROL_HEADERS) {
            if (in.getHeader(headerName) != null) {
                ignored.add(headerName);
            }
        }
        if (!ignored.isEmpty() && ignoredControlHeadersWarnedEndpoints.add(endpoint.getEndpointUri())) {
            LOG.warn(
                    "Control header(s) {} are set but ignored because allowControlHeaders=false on {}. "
                     + "Set allowControlHeaders=true on the exec endpoint or component to enable dynamic command configuration. "
                     + "This warning is logged only once per exec endpoint.",
                    ignored, endpoint);
        }
    }
}
