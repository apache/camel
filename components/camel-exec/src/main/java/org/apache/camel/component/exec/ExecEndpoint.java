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

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.LoggingLevel;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.exec.impl.ExecParseUtils;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.StringHelper;

/**
 * Execute commands on the underlying operating system.
 */
@UriEndpoint(firstVersion = "2.3.0", scheme = "exec", title = "Exec", syntax = "exec:executable", producerOnly = true,
             remote = false, category = { Category.CORE }, headersClass = ExecBinding.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "The standard input of the command, when the body converts to a stream: text,"
                                                + " bytes, a stream or a file. Another body, or no body, runs the command"
                                                + " without input"),
           producerOut = @BodyType(value = Carrier.POJO, javaType = "org.apache.camel.component.exec.ExecResult",
                                   dependsOn = "binding",
                                   description = "The ExecResult, with the exit value and the standard error in headers. It"
                                                 + " converts to the text, bytes or stream of the standard output, of the"
                                                 + " outFile when set, or of the standard error with useStderrOnEmptyStdout"))
public class ExecEndpoint extends DefaultEndpoint {

    /**
     * Indicates that no {@link #timeout} is used.
     */
    public static final long NO_TIMEOUT = Long.MAX_VALUE;

    @UriPath(description = "The executable to run: a command name, which the operating system looks up in the system path, "
                           + "or the file path of the executable. The command does not run in a shell, so a shell built-in "
                           + "command such as echo needs the shell as the executable, for example cmd with args=/C echo hello "
                           + "on Windows.")
    @Metadata(required = true)
    private String executable;
    @UriParam(description = "The arguments to pass to the executable, separated by spaces. An argument enclosed in single or "
                            + "double quotes is kept as one argument, even if it contains spaces, and the quotes are removed. "
                            + "The arguments are passed to the process as they are: there is no shell, so wildcards, variables "
                            + "and redirections are not expanded.")
    private String args;
    @UriParam(description = "The working directory of the command. A relative path is resolved against the working directory "
                            + "of the JVM. When not set, the command runs in the working directory of the JVM. The execution "
                            + "fails with an ExecException when the directory does not exist.")
    private String workingDir;
    @UriParam(description = "The timeout, in milliseconds, for the command to finish. When the timeout is reached, the "
                            + "process is destroyed (Process.destroy()) and the message continues with the exit value of the "
                            + "destroyed process and the CamelExecTimedOut header set to true: no exception is raised unless "
                            + "exitValues is set and does not contain that value. The value must be positive. When not set, "
                            + "there is no timeout.")
    private long timeout;
    @UriParam(description = "Comma-separated list of the exit values that count as success, for example 0,1. When the "
                            + "process exits with another value, the exchange fails with an ExecException that holds the "
                            + "standard output, the standard error and the exit value. When not set, the exit value is not "
                            + "checked: the message continues with any exit value, which is in the CamelExecExitValue header.")
    private String exitValues;
    @UriParam(description = "The path of a file, written by the command, whose content is the output of the command: the "
                            + "ExecResult in the message body then converts to the content of this file instead of the "
                            + "standard output (stdout). A relative path is resolved against the working directory of the JVM, "
                            + "not against workingDir. The file is read when the body is converted, and the conversion fails "
                            + "if the file does not exist.")
    private String outFile;
    @UriParam(label = "advanced",
              description = "A custom org.apache.camel.component.exec.ExecCommandExecutor that runs the command. When not "
                            + "set, a new default executor is created for each message: it runs the command with the Apache "
                            + "Commons Exec DefaultExecutor, reads the standard output and the standard error into memory, and "
                            + "registers a JVM shutdown hook while the command runs, so that the process is destroyed when the "
                            + "JVM exits.")
    private ExecCommandExecutor commandExecutor;
    @UriParam(label = "advanced",
              description = "A custom org.apache.camel.component.exec.ExecBinding that creates the command from the message "
                            + "and the endpoint options, and writes the ExecResult to the message. The default is "
                            + "DefaultExecBinding.")
    private ExecBinding binding;
    @UriParam(description = "Whether the ExecResult in the message body converts to the standard error (stderr) of the "
                            + "command when the command wrote nothing to the standard output (stdout). Has no effect when "
                            + "outFile is set.")
    private boolean useStderrOnEmptyStdout;
    @UriParam(defaultValue = "DEBUG",
              description = "The logging level of the log lines that show the command before it runs and its exit value "
                            + "after it ran. A non-zero exit value that exitValues does not list, and a timeout, are also "
                            + "logged at ERROR level, whatever this level is.")
    private LoggingLevel commandLogLevel = LoggingLevel.DEBUG;
    @UriParam(label = "advanced", security = "insecure:dev",
              description = "Whether the CamelExecCommandExecutable, CamelExecCommandArgs, CamelExecCommandOutFile, "
                            + "CamelExecCommandWorkingDir, CamelExecCommandTimeout, CamelExecExitValues, "
                            + "CamelExecUseStderrOnEmptyStdout and CamelExecCommandLogLevel headers override the matching "
                            + "endpoint options. When false (the default since Camel 4.20), these headers are ignored and left "
                            + "on the message, and a WARN is logged once per endpoint. When true, these headers are used and "
                            + "removed from the message. Enable only when the route sets these headers itself, not when they "
                            + "can come from an untrusted sender.")
    private boolean allowControlHeaders;

    public ExecEndpoint(String uri, ExecComponent component) {
        super(uri, component);
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        if (exitValues != null && !exitValues.isEmpty()) {
            // fail at startup instead of on every message
            ExecParseUtils.splitCommaSeparatedToListOfInts(exitValues);
        }
    }

    @Override
    public Producer createProducer() throws Exception {
        return new ExecProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Consumer not supported for ExecEndpoint!");
    }

    public String getExecutable() {
        return executable;
    }

    /**
     * The executable to run: a command name, which the operating system looks up in the system path, or the file path
     * of the executable. The command does not run in a shell, so a shell built-in command such as echo needs the shell
     * as the executable, for example cmd with args=/C echo hello on Windows.
     */
    public void setExecutable(String executable) {
        StringHelper.notEmpty(executable, "executable");
        this.executable = executable;
    }

    public String getArgs() {
        return args;
    }

    /**
     * The arguments to pass to the executable, separated by spaces. An argument enclosed in single or double quotes is
     * kept as one argument, even if it contains spaces, and the quotes are removed. The arguments are passed to the
     * process as they are: there is no shell, so wildcards, variables and redirections are not expanded.
     */
    public void setArgs(String args) {
        this.args = args;
    }

    public String getWorkingDir() {
        return workingDir;
    }

    /**
     * The working directory of the command. A relative path is resolved against the working directory of the JVM. When
     * not set, the command runs in the working directory of the JVM. The execution fails with an ExecException when the
     * directory does not exist.
     */
    public void setWorkingDir(String dir) {
        this.workingDir = dir;
    }

    public long getTimeout() {
        return timeout;
    }

    /**
     * The timeout, in milliseconds, for the command to finish. When the timeout is reached, the process is destroyed
     * (Process.destroy()) and the message continues with the exit value of the destroyed process and the
     * CamelExecTimedOut header set to true: no exception is raised unless exitValues is set and does not contain that
     * value. The value must be positive. When not set, there is no timeout.
     */
    public void setTimeout(long timeout) {
        if (timeout <= 0) {
            throw new IllegalArgumentException("The timeout must be a positive long!");
        }
        this.timeout = timeout;
    }

    public String getExitValues() {
        return exitValues;
    }

    /**
     * Comma-separated list of the exit values that count as success, for example 0,1. When the process exits with
     * another value, the exchange fails with an ExecException that holds the standard output, the standard error and
     * the exit value. When not set, the exit value is not checked: the message continues with any exit value, which is
     * in the CamelExecExitValue header.
     */
    public void setExitValues(String exitValues) {
        this.exitValues = exitValues;
    }

    public String getOutFile() {
        return outFile;
    }

    /**
     * The path of a file, written by the command, whose content is the output of the command: the ExecResult in the
     * message body then converts to the content of this file instead of the standard output (stdout). A relative path
     * is resolved against the working directory of the JVM, not against workingDir. The file is read when the body is
     * converted, and the conversion fails if the file does not exist.
     */
    public void setOutFile(String outFile) {
        StringHelper.notEmpty(outFile, "outFile");
        this.outFile = outFile;
    }

    public ExecCommandExecutor getCommandExecutor() {
        return commandExecutor;
    }

    /**
     * A custom org.apache.camel.component.exec.ExecCommandExecutor that runs the command. When not set, a new default
     * executor is created for each message: it runs the command with the Apache Commons Exec DefaultExecutor, reads the
     * standard output and the standard error into memory, and registers a JVM shutdown hook while the command runs, so
     * that the process is destroyed when the JVM exits.
     */
    public void setCommandExecutor(ExecCommandExecutor commandExecutor) {
        this.commandExecutor = commandExecutor;
    }

    public ExecBinding getBinding() {
        return binding;
    }

    /**
     * A custom org.apache.camel.component.exec.ExecBinding that creates the command from the message and the endpoint
     * options, and writes the ExecResult to the message. The default is DefaultExecBinding.
     */
    public void setBinding(ExecBinding binding) {
        this.binding = binding;
    }

    public boolean isUseStderrOnEmptyStdout() {
        return useStderrOnEmptyStdout;
    }

    /**
     * Whether the ExecResult in the message body converts to the standard error (stderr) of the command when the
     * command wrote nothing to the standard output (stdout). Has no effect when outFile is set.
     */
    public void setUseStderrOnEmptyStdout(boolean useStderrOnEmptyStdout) {
        this.useStderrOnEmptyStdout = useStderrOnEmptyStdout;
    }

    public LoggingLevel getCommandLogLevel() {
        return commandLogLevel;
    }

    /**
     * The logging level of the log lines that show the command before it runs and its exit value after it ran. A
     * non-zero exit value that exitValues does not list, and a timeout, are also logged at ERROR level, whatever this
     * level is.
     */
    public void setCommandLogLevel(LoggingLevel commandLogLevel) {
        this.commandLogLevel = commandLogLevel;
    }

    public boolean isAllowControlHeaders() {
        return allowControlHeaders;
    }

    /**
     * Whether the CamelExecCommandExecutable, CamelExecCommandArgs, CamelExecCommandOutFile,
     * CamelExecCommandWorkingDir, CamelExecCommandTimeout, CamelExecExitValues, CamelExecUseStderrOnEmptyStdout and
     * CamelExecCommandLogLevel headers override the matching endpoint options. When false (the default since Camel
     * 4.20), these headers are ignored and left on the message, and a WARN is logged once per endpoint. When true,
     * these headers are used and removed from the message. Enable only when the route sets these headers itself, not
     * when they can come from an untrusted sender.
     */
    public void setAllowControlHeaders(boolean allowControlHeaders) {
        this.allowControlHeaders = allowControlHeaders;
    }
}
