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
package org.apache.camel.component.exec;

import java.io.InputStream;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

/**
 * Represents the binding of input and output types of a {@link ExecCommandExecutor} to an {@link Exchange}. The input
 * of the executor is an {@link ExecCommand} and the output is an {@link ExecResult}.
 */
public interface ExecBinding {

    /**
     * The executable to run, instead of the executable in the endpoint URI. Requires allowControlHeaders=true on the
     * endpoint or component (the default is false since Camel 4.20); otherwise the header is ignored.
     */
    @Metadata(label = "in", description = """
            The executable to run, instead of the executable in the endpoint URI. Requires
            allowControlHeaders=true on the endpoint or component (the default is false since Camel 4.20);
            otherwise the header is ignored.""",
              javaType = "String")
    String EXEC_COMMAND_EXECUTABLE = "CamelExecCommandExecutable";

    /**
     * The arguments to pass to the executable, instead of the args option. A java.util.List of String is used as is,
     * one element per argument. Any other value is converted to a String and split at spaces like the args option.
     * Requires allowControlHeaders=true on the endpoint or component (the default is false since Camel 4.20); otherwise
     * the header is ignored.
     *
     * @see #EXEC_COMMAND_EXECUTABLE
     */
    @Metadata(label = "in", description = """
            The arguments to pass to the executable, instead of the args option. A java.util.List of String is
            used as is, one element per argument. Any other value is converted to a String and split at spaces
            like the args option. Requires allowControlHeaders=true on the endpoint or component (the default is
            false since Camel 4.20); otherwise the header is ignored.""",
              javaType = "java.util.List<String> or String")
    String EXEC_COMMAND_ARGS = "CamelExecCommandArgs";

    /**
     * The path of a file, written by the command, whose content is the output of the command, instead of the outFile
     * option. Requires allowControlHeaders=true on the endpoint or component (the default is false since Camel 4.20);
     * otherwise the header is ignored.
     *
     * @see ExecResultConverter#toInputStream(ExecResult)
     */
    @Metadata(label = "in", description = """
            The path of a file, written by the command, whose content is the output of the command, instead of
            the outFile option. Requires allowControlHeaders=true on the endpoint or component (the default is
            false since Camel 4.20); otherwise the header is ignored.""",
              javaType = "String")
    String EXEC_COMMAND_OUT_FILE = "CamelExecCommandOutFile";

    /**
     * The working directory of the command, instead of the workingDir option. Requires allowControlHeaders=true on the
     * endpoint or component (the default is false since Camel 4.20); otherwise the header is ignored.
     */
    @Metadata(label = "in", description = """
            The working directory of the command, instead of the workingDir option. Requires
            allowControlHeaders=true on the endpoint or component (the default is false since Camel 4.20);
            otherwise the header is ignored.""",
              javaType = "String")
    String EXEC_COMMAND_WORKING_DIR = "CamelExecCommandWorkingDir";

    /**
     * The timeout, in milliseconds, for the command to finish, instead of the timeout option. Requires
     * allowControlHeaders=true on the endpoint or component (the default is false since Camel 4.20); otherwise the
     * header is ignored.
     */
    @Metadata(label = "in", description = """
            The timeout, in milliseconds, for the command to finish, instead of the timeout option. Requires
            allowControlHeaders=true on the endpoint or component (the default is false since Camel 4.20);
            otherwise the header is ignored.""",
              javaType = "long")
    String EXEC_COMMAND_TIMEOUT = "CamelExecCommandTimeout";

    /**
     * Comma-separated list of the exit values that count as success, instead of the exitValues option. Requires
     * allowControlHeaders=true on the endpoint or component (the default is false since Camel 4.20); otherwise the
     * header is ignored.
     */
    @Metadata(label = "in", description = """
            Comma-separated list of the exit values that count as success, instead of the exitValues option.
            Requires allowControlHeaders=true on the endpoint or component (the default is false since Camel
            4.20); otherwise the header is ignored.""",
              javaType = "String")
    String EXEC_COMMAND_EXIT_VALUES = "CamelExecExitValues";

    /**
     * The standard error (stderr) of the command, as an InputStream, or null when the command wrote nothing to it.
     */
    @Metadata(label = "out", description = """
            The standard error (stderr) of the command, as an InputStream, or null when the command wrote
            nothing to it.""",
              javaType = "java.io.InputStream")
    String EXEC_STDERR = "CamelExecStderr";

    /**
     * The value of this header is the _exit value_ of the executable. Non-zero exit values typically indicate abnormal
     * termination. Note that the exit value is OS-dependent.
     */
    @Metadata(label = "out", description = """
            The value of this header is the _exit value_ of the executable. Non-zero
            exit values typically indicate abnormal termination. Note that the exit
            value is OS-dependent.""",
              javaType = "int", important = true)
    String EXEC_EXIT_VALUE = "CamelExecExitValue";

    /**
     * Whether the command did not finish within the timeout and was destroyed. The CamelExecExitValue header then holds
     * the exit value of the destroyed process (for example 143 on Linux), not a value that the command returned.
     */
    @Metadata(label = "out", description = """
            Whether the command did not finish within the timeout and was destroyed. The CamelExecExitValue
            header then holds the exit value of the destroyed process (for example 143 on Linux), not a value
            that the command returned.""",
              javaType = "boolean")
    String EXEC_TIMED_OUT = "CamelExecTimedOut";

    /**
     * Whether the ExecResult in the message body converts to the standard error (stderr) when the command wrote nothing
     * to the standard output (stdout), instead of the useStderrOnEmptyStdout option. Requires allowControlHeaders=true
     * on the endpoint or component (the default is false since Camel 4.20); otherwise the header is ignored.
     */
    @Metadata(label = "in", description = """
            Whether the ExecResult in the message body converts to the standard error (stderr) when the command
            wrote nothing to the standard output (stdout), instead of the useStderrOnEmptyStdout option.
            Requires allowControlHeaders=true on the endpoint or component (the default is false since Camel
            4.20); otherwise the header is ignored.""",
              javaType = "boolean")
    String EXEC_USE_STDERR_ON_EMPTY_STDOUT = "CamelExecUseStderrOnEmptyStdout";

    /**
     * The logging level of the log lines that show the command and its exit value (TRACE, DEBUG, INFO, WARN, ERROR or
     * OFF), instead of the commandLogLevel option. Requires allowControlHeaders=true on the endpoint or component (the
     * default is false since Camel 4.20); otherwise the header is ignored.
     */
    @Metadata(label = "in",
              description = """
                      The logging level of the log lines that show the command and its exit value (TRACE, DEBUG, INFO,
                      WARN, ERROR or OFF), instead of the commandLogLevel option. Requires allowControlHeaders=true on the
                      endpoint or component (the default is false since Camel 4.20); otherwise the header is ignored.""",
              javaType = "String")
    String EXEC_COMMAND_LOG_LEVEL = "CamelExecCommandLogLevel";

    /**
     * Creates a {@link ExecCommand} from the headers in the <code>exchange</code> and the settings of the
     * <code>endpoint</code>.
     *
     * @param  exchange a Camel {@link Exchange}
     * @param  endpoint an {@link ExecEndpoint} instance
     * @return          an {@link ExecCommand} object
     * @see             ExecCommandExecutor
     */
    ExecCommand readInput(Exchange exchange, ExecEndpoint endpoint);

    /**
     * Populates the exchange form the {@link ExecResult}.
     *
     * @param exchange a Camel {@link Exchange}, in which to write the <code>result</code>
     * @param result   the result of a command execution
     * @see            ExecCommandExecutor
     */
    void writeOutput(Exchange exchange, ExecResult result);
}
