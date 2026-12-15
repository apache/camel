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
 * Configuration for startup conditions
 */
@Configurer(extended = true)
public class StartupConditionConfigurationProperties implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    @Metadata(defaultValue = "false",
              description = "Whether to check the startup conditions before Camel starts the routes. Camel waits until all"
                            + " conditions pass, or the timeout is reached and onTimeout applies.")
    private boolean enabled;

    @Metadata(defaultValue = "500", description = "Interval in millis between checking conditions.")
    private int interval = 500;

    @Metadata(defaultValue = "20000",
              description = "The total time in millis to wait for all startup conditions to pass, before onTimeout applies.")
    private int timeout = 20000;

    @Metadata(defaultValue = "stop", enums = "fail,stop,ignore",
              description = "What to do when the startup conditions do not pass within the timeout: fail (Camel fails to"
                            + " start with an exception), stop (Camel does not start, and stops), or ignore (log a WARN and"
                            + " continue to start).")
    private String onTimeout = "stop";

    @Metadata(description = "The name of an environment variable that must exist, with a non-empty value, before Camel"
                            + " continues to start.")
    private String environmentVariableExists;

    @Metadata(description = "The name of a file that must exist before Camel continues to start.")
    private String fileExists;

    @Metadata(description = "Comma-separated fully qualified class names of custom startup conditions, which implement"
                            + " org.apache.camel.spi.StartupCondition.")
    private String customClassNames;

    public StartupConditionConfigurationProperties(MainConfigurationProperties parent) {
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
     * Whether to check the startup conditions before Camel starts the routes. Camel waits until all conditions pass, or
     * the timeout is reached and onTimeout applies.
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getInterval() {
        return interval;
    }

    /**
     * Interval in millis between checking conditions.
     */
    public void setInterval(int interval) {
        this.interval = interval;
    }

    public int getTimeout() {
        return timeout;
    }

    /**
     * The total time in millis to wait for all startup conditions to pass, before onTimeout applies.
     */
    public void setTimeout(int timeout) {
        this.timeout = timeout;
    }

    public String getOnTimeout() {
        return onTimeout;
    }

    /**
     * What to do when the startup conditions do not pass within the timeout: fail (Camel fails to start with an
     * exception), stop (Camel does not start, and stops), or ignore (log a WARN and continue to start).
     */
    public void setOnTimeout(String onTimeout) {
        this.onTimeout = onTimeout;
    }

    public String getEnvironmentVariableExists() {
        return environmentVariableExists;
    }

    /**
     * The name of an environment variable that must exist, with a non-empty value, before Camel continues to start.
     */
    public void setEnvironmentVariableExists(String environmentVariableExists) {
        this.environmentVariableExists = environmentVariableExists;
    }

    public String getFileExists() {
        return fileExists;
    }

    /**
     * The name of a file that must exist before Camel continues to start.
     */
    public void setFileExists(String fileExists) {
        this.fileExists = fileExists;
    }

    public String getCustomClassNames() {
        return customClassNames;
    }

    /**
     * Comma-separated fully qualified class names of custom startup conditions, which implement
     * org.apache.camel.spi.StartupCondition.
     */
    public void setCustomClassNames(String customClassNames) {
        this.customClassNames = customClassNames;
    }

    /**
     * Whether to check the startup conditions before Camel starts the routes. Camel waits until all conditions pass, or
     * the timeout is reached and onTimeout applies.
     */
    public StartupConditionConfigurationProperties withEnabled(boolean enabled) {
        this.enabled = enabled;
        return this;
    }

    /**
     * Interval in millis between checking conditions.
     */
    public StartupConditionConfigurationProperties withInterval(int interval) {
        this.interval = interval;
        return this;
    }

    /**
     * The total time in millis to wait for all startup conditions to pass, before onTimeout applies.
     */
    public StartupConditionConfigurationProperties withTimeout(int timeout) {
        this.timeout = timeout;
        return this;
    }

    /**
     * What to do when the startup conditions do not pass within the timeout: fail (Camel fails to start with an
     * exception), stop (Camel does not start, and stops), or ignore (log a WARN and continue to start).
     */
    public StartupConditionConfigurationProperties withOnTimeout(String onTimeout) {
        this.onTimeout = onTimeout;
        return this;
    }

    /**
     * The name of an environment variable that must exist, with a non-empty value, before Camel continues to start.
     */
    public StartupConditionConfigurationProperties withEnvironmentVariableExists(String environmentVariableExists) {
        this.environmentVariableExists = environmentVariableExists;
        return this;
    }

    /**
     * The name of a file that must exist before Camel continues to start.
     */
    public StartupConditionConfigurationProperties withFileExists(String fileExists) {
        this.fileExists = fileExists;
        return this;
    }

    /**
     * Comma-separated fully qualified class names of custom startup conditions, which implement
     * org.apache.camel.spi.StartupCondition.
     */
    public StartupConditionConfigurationProperties withCustomClassNames(String customClassNames) {
        this.customClassNames = customClassNames;
        return this;
    }

}
