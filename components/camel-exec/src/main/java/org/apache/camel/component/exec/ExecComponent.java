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

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.component.exec.impl.DefaultExecBinding;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;

import static org.apache.camel.component.exec.ExecEndpoint.NO_TIMEOUT;

/**
 * Represents the component that manages {@link ExecEndpoint}. With the component it is possible to execute system
 * commands.
 */
@Component("exec")
public class ExecComponent extends DefaultComponent {

    @Metadata(description = "The working directory of the command. A relative path is resolved against the working directory "
                            + "of the JVM. When not set, the command runs in the working directory of the JVM. The execution "
                            + "fails with an ExecException when the directory does not exist.")
    private String workingDir;
    @Metadata(label = "advanced", security = "insecure:dev",
              description = "Whether the CamelExecCommandExecutable, CamelExecCommandArgs, CamelExecCommandOutFile, "
                            + "CamelExecCommandWorkingDir, CamelExecCommandTimeout, CamelExecExitValues, "
                            + "CamelExecUseStderrOnEmptyStdout and CamelExecCommandLogLevel headers override the matching "
                            + "endpoint options. When false (the default since Camel 4.20), these headers are ignored and left "
                            + "on the message, and a WARN is logged once per endpoint. When true, these headers are used and "
                            + "removed from the message. Enable only when the route sets these headers itself, not when they "
                            + "can come from an untrusted sender.")
    private boolean allowControlHeaders;
    @Metadata(label = "advanced",
              description = "A custom org.apache.camel.component.exec.ExecCommandExecutor that runs the command. When not "
                            + "set, a new default executor is created for each message: it runs the command with the Apache "
                            + "Commons Exec DefaultExecutor, reads the standard output and the standard error into memory, and "
                            + "registers a JVM shutdown hook while the command runs, so that the process is destroyed when the "
                            + "JVM exits.")
    private ExecCommandExecutor commandExecutor;
    @Metadata(label = "advanced",
              description = "A custom org.apache.camel.component.exec.ExecBinding that creates the command from the message "
                            + "and the endpoint options, and writes the ExecResult to the message. The default is "
                            + "DefaultExecBinding.")
    private ExecBinding binding = new DefaultExecBinding();
    @Metadata(description = "The timeout, in milliseconds, for the command to finish. When the timeout is reached, the "
                            + "process is destroyed (Process.destroy()) and the message continues with the exit value of the "
                            + "destroyed process and the CamelExecTimedOut header set to true: no exception is raised unless "
                            + "exitValues is set and does not contain that value. The value must be positive. When not set, "
                            + "there is no timeout.")
    private long timeout = NO_TIMEOUT;

    public ExecComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        ExecEndpoint endpoint = new ExecEndpoint(uri, this);
        endpoint.setWorkingDir(workingDir);
        endpoint.setAllowControlHeaders(allowControlHeaders);
        endpoint.setCommandExecutor(commandExecutor);
        endpoint.setBinding(binding);
        endpoint.setTimeout(timeout);
        setProperties(endpoint, parameters);
        endpoint.setExecutable(URLDecoder.decode(remaining, StandardCharsets.UTF_8));
        return endpoint;
    }

    public String getWorkingDir() {
        return workingDir;
    }

    /**
     * The working directory of the command. A relative path is resolved against the working directory of the JVM. When
     * not set, the command runs in the working directory of the JVM. The execution fails with an ExecException when the
     * directory does not exist.
     */
    public void setWorkingDir(String workingDir) {
        this.workingDir = workingDir;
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

}
