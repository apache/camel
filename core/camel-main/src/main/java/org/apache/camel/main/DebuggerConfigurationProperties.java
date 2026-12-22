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
package org.apache.camel.main;

import org.apache.camel.LoggingLevel;
import org.apache.camel.spi.BootstrapCloseable;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;

/**
 * Debugger configuration.
 */
@Configurer(extended = true)
public class DebuggerConfigurationProperties implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    @Metadata(description = "Whether to enable the debugger, which suspends exchanges at breakpoints so that tooling can"
                            + " inspect them and step through the routes.")
    private boolean enabled;

    @Metadata(description = "Whether to install the debugger in standby mode: it is installed but not enabled, and can be"
                            + " enabled later from Java, JMX or tooling.")
    private boolean standby;

    @Metadata(label = "advanced",
              description = "Whether the debugger holds back the processing of messages at startup until a debugger client"
                            + " attaches, as the IDEA and VSCode tooling does.")
    private boolean waitForAttach;

    @Metadata(defaultValue = "INFO", description = "The debugger logging level to use when logging activity.")
    private LoggingLevel loggingLevel = LoggingLevel.INFO;

    @Metadata(description = "Allows to pre-configure breakpoints (node ids) to use with debugger on startup. Multiple ids"
                            + " can be separated by comma. Use special value _all_routes_ to add a breakpoint for the first"
                            + " node for every route, in other words this makes it easy to debug from the beginning of every"
                            + " route without knowing the exact node ids.")
    private String breakpoints;

    @Metadata(label = "advanced",
              description = "Whether single step mode also suspends the exchange when it is created and when it is"
                            + " completed, as breakpoints at the start and the end of the route, so the incoming message and"
                            + " the result (the response body or the exception) can be inspected.")
    private boolean singleStepIncludeStartEnd;

    @Metadata(defaultValue = "none", enums = "none,custom,all",
              description = "Which routes created from route templates or Kamelets the debugger can stop in: none, custom (the"
                            + " templates and Kamelets that are not from the Kamelet catalog, such as the Kamelets of the"
                            + " project) or all (also the Kamelets of the catalog). With none, stepping runs a Kamelet as"
                            + " one step. The _all_routes_ breakpoints are not added to these routes: the debugger steps"
                            + " into them.")
    private String debugTemplates = "none";

    @Metadata(defaultValue = "32768",
              description = "The maximum number of characters of the message body that the debugger shows; a longer body is"
                            + " clipped. 0 means no limit, and a negative value leaves the body out.")
    private int bodyMaxChars = 32 * 1024;

    @Metadata(description = "Whether to include the message body of stream based messages. If enabled then beware the stream"
                            + " may not be re-readable later. See more about Stream Caching.")
    private boolean bodyIncludeStreams;

    @Metadata(defaultValue = "true",
              description = "Whether to include the message body of file based messages. The overhead is that the file"
                            + " content has to be read from the file.")
    private boolean bodyIncludeFiles = true;

    @Metadata(defaultValue = "true",
              description = "Whether to include the exchange properties in the message that the debugger shows at a"
                            + " breakpoint.")
    private boolean includeExchangeProperties = true;

    @Metadata(defaultValue = "true",
              description = "Whether to include the exchange variables in the message that the debugger shows at a"
                            + " breakpoint.")
    private boolean includeExchangeVariables = true;

    @Metadata(defaultValue = "true",
              description = "Whether to include the metadata of the attachments (name, content type, file name and headers,"
                            + " but not their data) in the message that the debugger shows at a breakpoint.")
    private boolean includeAttachments = true;

    @Metadata(defaultValue = "true",
              description = "Whether to include the exception of a failed exchange in the message that the debugger shows.")
    private boolean includeException = true;

    @Metadata(label = "advanced", defaultValue = "300",
              description = "How long, in seconds, an exchange stays suspended at a breakpoint before it continues on its"
                            + " own, when the debugger does not resume it.")
    private long fallbackTimeout = 300;

    @Metadata(label = "advanced", defaultValue = "true",
              description = "Whether to create JMX connector that allows tooling to control the Camel debugger. This is what"
                            + " the IDEA and VSCode tooling is using.")
    private boolean jmxConnectorEnabled = true;

    @Metadata(label = "advanced", defaultValue = "1099",
              description = "Port number to expose a JMX RMI connector for tooling that needs to control the debugger.")
    private int jmxConnectorPort = 1099;

    public DebuggerConfigurationProperties(MainConfigurationProperties parent) {
        this.parent = parent;
    }

    public MainConfigurationProperties end() {
        return parent;
    }

    @Override
    public void close() {
        parent = null;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Whether to enable the debugger, which suspends exchanges at breakpoints so that tooling can inspect them and step
     * through the routes.
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isStandby() {
        return standby;
    }

    /**
     * Whether to install the debugger in standby mode: it is installed but not enabled, and can be enabled later from
     * Java, JMX or tooling.
     */
    public void setStandby(boolean standby) {
        this.standby = standby;
    }

    public boolean isWaitForAttach() {
        return waitForAttach;
    }

    /**
     * Whether the debugger holds back the processing of messages at startup until a debugger client attaches, as the
     * IDEA and VSCode tooling does.
     */
    public void setWaitForAttach(boolean waitForAttach) {
        this.waitForAttach = waitForAttach;
    }

    public LoggingLevel getLoggingLevel() {
        return loggingLevel;
    }

    /**
     * The debugger logging level to use when logging activity.
     */
    public void setLoggingLevel(LoggingLevel loggingLevel) {
        this.loggingLevel = loggingLevel;
    }

    public String getBreakpoints() {
        return breakpoints;
    }

    /**
     * Allows to pre-configure breakpoints (node ids) to use with debugger on startup. Multiple ids can be separated by
     * comma. Use special value _all_routes_ to add a breakpoint for the first node for every route, in other words this
     * makes it easy to debug from the beginning of every route without knowing the exact node ids.
     */
    public void setBreakpoints(String breakpoints) {
        this.breakpoints = breakpoints;
    }

    public boolean isSingleStepIncludeStartEnd() {
        return singleStepIncludeStartEnd;
    }

    /**
     * Whether single step mode also suspends the exchange when it is created and when it is completed, as breakpoints
     * at the start and the end of the route, so the incoming message and the result (the response body or the
     * exception) can be inspected.
     */
    public void setSingleStepIncludeStartEnd(boolean singleStepIncludeStartEnd) {
        this.singleStepIncludeStartEnd = singleStepIncludeStartEnd;
    }

    public String getDebugTemplates() {
        return debugTemplates;
    }

    /**
     * Which routes created from route templates or Kamelets the debugger can stop in: none, custom (the templates and
     * Kamelets that are not from the Kamelet catalog, such as the Kamelets of the project) or all (also the Kamelets of
     * the catalog). With none, stepping runs a Kamelet as one step. The _all_routes_ breakpoints are not added to these
     * routes: the debugger steps into them.
     */
    public void setDebugTemplates(String debugTemplates) {
        this.debugTemplates = debugTemplates;
    }

    public int getBodyMaxChars() {
        return bodyMaxChars;
    }

    /**
     * The maximum number of characters of the message body that the debugger shows; a longer body is clipped. 0 means
     * no limit, and a negative value leaves the body out.
     */
    public void setBodyMaxChars(int bodyMaxChars) {
        this.bodyMaxChars = bodyMaxChars;
    }

    public boolean isBodyIncludeStreams() {
        return bodyIncludeStreams;
    }

    /**
     * Whether to include the message body of stream based messages. If enabled then beware the stream may not be
     * re-readable later. See more about Stream Caching.
     */
    public void setBodyIncludeStreams(boolean bodyIncludeStreams) {
        this.bodyIncludeStreams = bodyIncludeStreams;
    }

    public boolean isBodyIncludeFiles() {
        return bodyIncludeFiles;
    }

    /**
     * Whether to include the message body of file based messages. The overhead is that the file content has to be read
     * from the file.
     */
    public void setBodyIncludeFiles(boolean bodyIncludeFiles) {
        this.bodyIncludeFiles = bodyIncludeFiles;
    }

    public boolean isIncludeExchangeProperties() {
        return includeExchangeProperties;
    }

    /**
     * Whether to include the exchange properties in the message that the debugger shows at a breakpoint.
     */
    public void setIncludeExchangeProperties(boolean includeExchangeProperties) {
        this.includeExchangeProperties = includeExchangeProperties;
    }

    public boolean isIncludeExchangeVariables() {
        return includeExchangeVariables;
    }

    /**
     * Whether to include the exchange variables in the message that the debugger shows at a breakpoint.
     */
    public void setIncludeExchangeVariables(boolean includeExchangeVariables) {
        this.includeExchangeVariables = includeExchangeVariables;
    }

    public boolean isIncludeAttachments() {
        return includeAttachments;
    }

    /**
     * Whether to include the metadata of the attachments (name, content type, file name and headers, but not their
     * data) in the message that the debugger shows at a breakpoint.
     */
    public void setIncludeAttachments(boolean includeAttachments) {
        this.includeAttachments = includeAttachments;
    }

    public boolean isIncludeException() {
        return includeException;
    }

    /**
     * Whether to include the exception of a failed exchange in the message that the debugger shows.
     */
    public void setIncludeException(boolean includeException) {
        this.includeException = includeException;
    }

    public long getFallbackTimeout() {
        return fallbackTimeout;
    }

    /**
     * How long, in seconds, an exchange stays suspended at a breakpoint before it continues on its own, when the
     * debugger does not resume it.
     */
    public void setFallbackTimeout(long fallbackTimeout) {
        this.fallbackTimeout = fallbackTimeout;
    }

    public boolean isJmxConnectorEnabled() {
        return jmxConnectorEnabled;
    }

    /**
     * Whether to create JMX connector that allows tooling to control the Camel debugger. This is what the IDEA and
     * VSCode tooling is using.
     */
    public void setJmxConnectorEnabled(boolean jmxConnectorEnabled) {
        this.jmxConnectorEnabled = jmxConnectorEnabled;
    }

    public int getJmxConnectorPort() {
        return jmxConnectorPort;
    }

    /**
     * Port number to expose a JMX RMI connector for tooling that needs to control the debugger.
     */
    public void setJmxConnectorPort(int jmxConnectorPort) {
        this.jmxConnectorPort = jmxConnectorPort;
    }

    /**
     * Whether to enable the debugger, which suspends exchanges at breakpoints so that tooling can inspect them and step
     * through the routes.
     */
    public DebuggerConfigurationProperties withEnabled(boolean enabled) {
        this.enabled = enabled;
        return this;
    }

    /**
     * Whether to install the debugger in standby mode: it is installed but not enabled, and can be enabled later from
     * Java, JMX or tooling.
     */
    public DebuggerConfigurationProperties withStandby(boolean standby) {
        this.standby = standby;
        return this;
    }

    /**
     * Whether the debugger holds back the processing of messages at startup until a debugger client attaches, as the
     * IDEA and VSCode tooling does.
     */
    public DebuggerConfigurationProperties withWaitForAttach(boolean waitForAttach) {
        this.waitForAttach = waitForAttach;
        return this;
    }

    /**
     * The debugger logging level to use when logging activity.
     */
    public DebuggerConfigurationProperties withLoggingLevel(LoggingLevel loggingLevel) {
        this.loggingLevel = loggingLevel;
        return this;
    }

    /**
     * Allows to pre-configure breakpoints (node ids) to use with debugger on startup. Multiple ids can be separated by
     * comma. Use special value _all_routes_ to add a breakpoint for the first node for every route, in other words this
     * makes it easy to debug from the beginning of every route without knowing the exact node ids.
     */
    public DebuggerConfigurationProperties withBreakpoints(String breakpoints) {
        this.breakpoints = breakpoints;
        return this;
    }

    /**
     * Whether single step mode also suspends the exchange when it is created and when it is completed, as breakpoints
     * at the start and the end of the route, so the incoming message and the result (the response body or the
     * exception) can be inspected.
     */
    public DebuggerConfigurationProperties withSingleStepIncludeStartEnd(boolean singleStepIncludeStartEnd) {
        this.singleStepIncludeStartEnd = singleStepIncludeStartEnd;
        return this;
    }

    /**
     * Which routes created from route templates or Kamelets the debugger can stop in: none, custom (the templates and
     * Kamelets that are not from the Kamelet catalog, such as the Kamelets of the project) or all (also the Kamelets of
     * the catalog). With none, stepping runs a Kamelet as one step. The _all_routes_ breakpoints are not added to these
     * routes: the debugger steps into them.
     */
    public DebuggerConfigurationProperties withDebugTemplates(String debugTemplates) {
        this.debugTemplates = debugTemplates;
        return this;
    }

    /**
     * The maximum number of characters of the message body that the debugger shows; a longer body is clipped. 0 means
     * no limit, and a negative value leaves the body out.
     */
    public DebuggerConfigurationProperties withBodyMaxChars(int bodyMaxChars) {
        this.bodyMaxChars = bodyMaxChars;
        return this;
    }

    /**
     * Whether to include the message body of stream based messages. If enabled then beware the stream may not be
     * re-readable later. See more about Stream Caching.
     */
    public DebuggerConfigurationProperties withBodyIncludeStreams(boolean bodyIncludeStreams) {
        this.bodyIncludeStreams = bodyIncludeStreams;
        return this;
    }

    /**
     * Whether to include the message body of file based messages. The overhead is that the file content has to be read
     * from the file.
     */
    public DebuggerConfigurationProperties withBodyIncludeFiles(boolean bodyIncludeFiles) {
        this.bodyIncludeFiles = bodyIncludeFiles;
        return this;
    }

    /**
     * Whether to include the exchange properties in the message that the debugger shows at a breakpoint.
     */
    public DebuggerConfigurationProperties withIncludeExchangeProperties(boolean includeExchangeProperties) {
        this.includeExchangeProperties = includeExchangeProperties;
        return this;
    }

    /**
     * Whether to include the exchange variables in the message that the debugger shows at a breakpoint.
     */
    public DebuggerConfigurationProperties withIncludeExchangeVariables(boolean includeExchangeVariables) {
        this.includeExchangeVariables = includeExchangeVariables;
        return this;
    }

    /**
     * Whether to include the metadata of the attachments (name, content type, file name and headers, but not their
     * data) in the message that the debugger shows at a breakpoint.
     */
    public DebuggerConfigurationProperties withIncludeAttachments(boolean includeAttachments) {
        this.includeAttachments = includeAttachments;
        return this;
    }

    /**
     * Whether to include the exception of a failed exchange in the message that the debugger shows.
     */
    public DebuggerConfigurationProperties withIncludeException(boolean includeException) {
        this.includeException = includeException;
        return this;
    }

    /**
     * How long, in seconds, an exchange stays suspended at a breakpoint before it continues on its own, when the
     * debugger does not resume it.
     */
    public DebuggerConfigurationProperties withFallbackTimeout(long fallbackTimeout) {
        this.fallbackTimeout = fallbackTimeout;
        return this;
    }

    /**
     * Whether to create JMX connector that allows tooling to control the Camel debugger. This is what the IDEA and
     * VSCode tooling is using.
     */
    public DebuggerConfigurationProperties withJmxConnectorEnabled(boolean jmxConnectorEnabled) {
        this.jmxConnectorEnabled = jmxConnectorEnabled;
        return this;
    }

    /**
     * Port number to expose a JMX RMI connector for tooling that needs to control the debugger.
     */
    public DebuggerConfigurationProperties withJmxConnectorPort(int jmxConnectorPort) {
        this.jmxConnectorPort = jmxConnectorPort;
        return this;
    }

}
