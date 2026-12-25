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

import org.apache.camel.spi.BootstrapCloseable;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;

/**
 * Tracer configuration.
 */
@Configurer(extended = true)
public class TracerConfigurationProperties implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    @Metadata(description = "Whether to enable the backlog tracer, which keeps the last traced messages of the steps of the"
                            + " routes in memory for tooling to read.")
    private boolean enabled;

    @Metadata(description = "Whether to install the tracer in standby mode: it is installed but not enabled, and can be"
                            + " enabled later from Java, JMX or tooling.")
    private boolean standby;

    @Metadata(label = "advanced", defaultValue = "100",
              description = "How many of the last traced messages the tracer keeps, from 1 to 1000; older messages are"
                            + " dropped.")
    private int backlogSize = 100;

    @Metadata(label = "advanced", defaultValue = "true",
              description = "Whether all traced messages should be removed when the tracer is dumping. By default, the"
                            + " messages are removed, which means that dumping will not contain previous dumped messages.")
    private boolean removeOnDump = true;

    @Metadata(label = "advanced", defaultValue = "32768",
              description = "The maximum number of characters of the message body in a traced message; a longer body is"
                            + " clipped. 0 means no limit, and a negative value leaves the body out.")
    private int bodyMaxChars = 32 * 1024;

    @Metadata(description = "Whether to include the message body of stream based messages. If enabled then beware the stream"
                            + " may not be re-readable later. See more about Stream Caching.")
    private boolean bodyIncludeStreams;

    @Metadata(defaultValue = "true",
              description = "Whether to include the message body of file based messages. The overhead is that the file"
                            + " content has to be read from the file.")
    private boolean bodyIncludeFiles = true;

    @Metadata(defaultValue = "true", description = "Whether to include the exchange properties in the traced message")
    private boolean includeExchangeProperties = true;

    @Metadata(defaultValue = "true", description = "Whether to include the exchange variables in the traced message")
    private boolean includeExchangeVariables = true;

    @Metadata(defaultValue = "true",
              description = "Whether to include the metadata of the attachments (name, content type, file name and headers,"
                            + " but not their data) in the traced message")
    private boolean includeAttachments = true;

    @Metadata(defaultValue = "true",
              description = "Whether to include the exception in the traced message, if the exchange failed.")
    private boolean includeException = true;

    @Metadata(label = "advanced", defaultValue = "true", description = "Whether to trace the routes created from the Rest DSL.")
    private boolean traceRests = true;

    @Metadata(label = "advanced", description = "Whether to trace the routes created from route templates or Kamelets.")
    private boolean traceTemplates;

    @Metadata(description = "Traces only the routes and nodes whose id matches one of the patterns, separated by commas. A"
                            + " pattern is an exact id, a wildcard such as foo* or a regular expression.")
    private String tracePattern;

    @Metadata(description = "A predicate that an exchange must match to be traced, in the simple language, or in another"
                            + " language with its name as prefix, such as jq:.foo. An exchange for which the predicate fails"
                            + " with an error is not traced.")
    private String traceFilter;

    public TracerConfigurationProperties(MainConfigurationProperties parent) {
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
     * Whether to enable the backlog tracer, which keeps the last traced messages of the steps of the routes in memory
     * for tooling to read.
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isStandby() {
        return standby;
    }

    /**
     * Whether to install the tracer in standby mode: it is installed but not enabled, and can be enabled later from
     * Java, JMX or tooling.
     */
    public void setStandby(boolean standby) {
        this.standby = standby;
    }

    public int getBacklogSize() {
        return backlogSize;
    }

    /**
     * How many of the last traced messages the tracer keeps, from 1 to 1000; older messages are dropped.
     */
    public void setBacklogSize(int backlogSize) {
        this.backlogSize = backlogSize;
    }

    public boolean isRemoveOnDump() {
        return removeOnDump;
    }

    /**
     * Whether all traced messages should be removed when the tracer is dumping. By default, the messages are removed,
     * which means that dumping will not contain previous dumped messages.
     */
    public void setRemoveOnDump(boolean removeOnDump) {
        this.removeOnDump = removeOnDump;
    }

    public int getBodyMaxChars() {
        return bodyMaxChars;
    }

    /**
     * The maximum number of characters of the message body in a traced message; a longer body is clipped. 0 means no
     * limit, and a negative value leaves the body out.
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
     * Whether to include the exchange properties in the traced message
     */
    public void setIncludeExchangeProperties(boolean includeExchangeProperties) {
        this.includeExchangeProperties = includeExchangeProperties;
    }

    public boolean isIncludeExchangeVariables() {
        return includeExchangeVariables;
    }

    /**
     * Whether to include the exchange variables in the traced message
     */
    public void setIncludeExchangeVariables(boolean includeExchangeVariables) {
        this.includeExchangeVariables = includeExchangeVariables;
    }

    public boolean isIncludeAttachments() {
        return includeAttachments;
    }

    /**
     * Whether to include the metadata of the attachments (name, content type, file name and headers, but not their
     * data) in the traced message
     */
    public void setIncludeAttachments(boolean includeAttachments) {
        this.includeAttachments = includeAttachments;
    }

    public boolean isIncludeException() {
        return includeException;
    }

    /**
     * Whether to include the exception in the traced message, if the exchange failed.
     */
    public void setIncludeException(boolean includeException) {
        this.includeException = includeException;
    }

    public boolean isTraceRests() {
        return traceRests;
    }

    /**
     * Whether to trace the routes created from the Rest DSL.
     */
    public void setTraceRests(boolean traceRests) {
        this.traceRests = traceRests;
    }

    public boolean isTraceTemplates() {
        return traceTemplates;
    }

    /**
     * Whether to trace the routes created from route templates or Kamelets.
     */
    public void setTraceTemplates(boolean traceTemplates) {
        this.traceTemplates = traceTemplates;
    }

    public String getTracePattern() {
        return tracePattern;
    }

    /**
     * Traces only the routes and nodes whose id matches one of the patterns, separated by commas. A pattern is an exact
     * id, a wildcard such as foo* or a regular expression.
     */
    public void setTracePattern(String tracePattern) {
        this.tracePattern = tracePattern;
    }

    public String getTraceFilter() {
        return traceFilter;
    }

    /**
     * A predicate that an exchange must match to be traced, in the simple language, or in another language with its
     * name as prefix, such as jq:.foo. An exchange for which the predicate fails with an error is not traced.
     */
    public void setTraceFilter(String traceFilter) {
        this.traceFilter = traceFilter;
    }

    /**
     * Whether to enable the backlog tracer, which keeps the last traced messages of the steps of the routes in memory
     * for tooling to read.
     */
    public TracerConfigurationProperties withEnabled(boolean enabled) {
        this.enabled = enabled;
        return this;
    }

    /**
     * Whether to install the tracer in standby mode: it is installed but not enabled, and can be enabled later from
     * Java, JMX or tooling.
     */
    public TracerConfigurationProperties withStandby(boolean standby) {
        this.standby = standby;
        return this;
    }

    /**
     * How many of the last traced messages the tracer keeps, from 1 to 1000; older messages are dropped.
     */
    public TracerConfigurationProperties withBacklogSize(int backlogSize) {
        this.backlogSize = backlogSize;
        return this;
    }

    /**
     * Whether all traced messages should be removed when the tracer is dumping. By default, the messages are removed,
     * which means that dumping will not contain previous dumped messages.
     */
    public TracerConfigurationProperties withRemoveOnDump(boolean removeOnDump) {
        this.removeOnDump = removeOnDump;
        return this;
    }

    /**
     * Whether to trace the routes created from the Rest DSL.
     */
    public TracerConfigurationProperties withTraceRests(boolean traceRests) {
        this.traceRests = traceRests;
        return this;
    }

    /**
     * Whether to trace the routes created from route templates or Kamelets.
     */
    public TracerConfigurationProperties withTraceTemplates(boolean traceTemplates) {
        this.traceTemplates = traceTemplates;
        return this;
    }

    /**
     * The maximum number of characters of the message body in a traced message; a longer body is clipped. 0 means no
     * limit, and a negative value leaves the body out.
     */
    public TracerConfigurationProperties withBodyMaxChars(int bodyMaxChars) {
        this.bodyMaxChars = bodyMaxChars;
        return this;
    }

    /**
     * Whether to include the message body of stream based messages. If enabled then beware the stream may not be
     * re-readable later. See more about Stream Caching.
     */
    public TracerConfigurationProperties withBodyIncludeStreams(boolean bodyIncludeStreams) {
        this.bodyIncludeStreams = bodyIncludeStreams;
        return this;
    }

    /**
     * Whether to include the message body of file based messages. The overhead is that the file content has to be read
     * from the file.
     */
    public TracerConfigurationProperties withBodyIncludeFiles(boolean bodyIncludeFiles) {
        this.bodyIncludeFiles = bodyIncludeFiles;
        return this;
    }

    /**
     * Whether to include the exchange properties in the traced message
     */
    public TracerConfigurationProperties withIncludeExchangeProperties(boolean includeExchangeProperties) {
        this.includeExchangeProperties = includeExchangeProperties;
        return this;
    }

    /**
     * Whether to include the exchange variables in the traced message
     */
    public TracerConfigurationProperties withIncludeExchangeVariables(boolean includeExchangeVariables) {
        this.includeExchangeVariables = includeExchangeVariables;
        return this;
    }

    /**
     * Whether to include the metadata of the attachments (name, content type, file name and headers, but not their
     * data) in the traced message
     */
    public TracerConfigurationProperties withIncludeAttachments(boolean includeAttachments) {
        this.includeAttachments = includeAttachments;
        return this;
    }

    /**
     * Whether to include the exception in the traced message, if the exchange failed.
     */
    public TracerConfigurationProperties withIncludeException(boolean includeException) {
        this.includeException = includeException;
        return this;
    }

    /**
     * Traces only the routes and nodes whose id matches one of the patterns, separated by commas. A pattern is an exact
     * id, a wildcard such as foo* or a regular expression.
     */
    public TracerConfigurationProperties withTracePattern(String tracePattern) {
        this.tracePattern = tracePattern;
        return this;
    }

    /**
     * A predicate that an exchange must match to be traced, in the simple language, or in another language with its
     * name as prefix, such as jq:.foo. An exchange for which the predicate fails with an error is not traced.
     */
    public TracerConfigurationProperties withTraceFilter(String traceFilter) {
        this.traceFilter = traceFilter;
        return this;
    }

}
