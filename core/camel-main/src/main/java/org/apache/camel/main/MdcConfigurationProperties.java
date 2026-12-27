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
 * Global configuration for MDC
 */
@Configurer(extended = true)
public class MdcConfigurationProperties implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    @Metadata(description = "Whether to enable the MDC service of camel-mdc, which puts the exchange id, message id, route"
                            + " id, CamelContext name, thread name, correlation id and breadcrumb id in the logging MDC"
                            + " (Mapped Diagnostic Context) while an exchange is routed. Setting any other camel.mdc option"
                            + " also enables it, unless this option is false.")
    private boolean enabled;

    @Metadata(description = "The message headers to also put in the MDC, with the header name as key, separated by commas. A"
                            + " name may contain * as a wildcard for any characters, and then matches the whole header name:"
                            + " foo* matches the names that start with foo, and *foo* the names that contain foo. * alone adds"
                            + " all headers.")
    private String customExchangeHeaders;

    @Metadata(description = "The exchange properties to also put in the MDC, with the property name as key, separated by"
                            + " commas. A name may contain * as a wildcard for any characters, and then matches the whole"
                            + " property name: foo* matches the names that start with foo, and *foo* the names that contain"
                            + " foo. * alone adds all properties.")
    private String customExchangeProperties;

    public MdcConfigurationProperties(MainConfigurationProperties parent) {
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
     * Whether to enable the MDC service of camel-mdc, which puts the exchange id, message id, route id, CamelContext
     * name, thread name, correlation id and breadcrumb id in the logging MDC (Mapped Diagnostic Context) while an
     * exchange is routed. Setting any other camel.mdc option also enables it, unless this option is false.
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getCustomExchangeHeaders() {
        return customExchangeHeaders;
    }

    /**
     * The message headers to also put in the MDC, with the header name as key, separated by commas. A name may contain
     * * as a wildcard for any characters, and then matches the whole header name: foo* matches the names that start
     * with foo, and *foo* the names that contain foo. * alone adds all headers.
     */
    public void setCustomExchangeHeaders(String customExchangeHeaders) {
        this.customExchangeHeaders = customExchangeHeaders;
    }

    public String getCustomExchangeProperties() {
        return customExchangeProperties;
    }

    /**
     * The exchange properties to also put in the MDC, with the property name as key, separated by commas. A name may
     * contain * as a wildcard for any characters, and then matches the whole property name: foo* matches the names that
     * start with foo, and *foo* the names that contain foo. * alone adds all properties.
     */
    public void setCustomExchangeProperties(String customExchangeProperties) {
        this.customExchangeProperties = customExchangeProperties;
    }

    /**
     * Whether to enable the MDC service of camel-mdc, which puts the exchange id, message id, route id, CamelContext
     * name, thread name, correlation id and breadcrumb id in the logging MDC (Mapped Diagnostic Context) while an
     * exchange is routed. Setting any other camel.mdc option also enables it, unless this option is false.
     */
    public MdcConfigurationProperties withEnabled(boolean enabled) {
        this.enabled = enabled;
        return this;
    }

    /**
     * The message headers to also put in the MDC, with the header name as key, separated by commas. A name may contain
     * * as a wildcard for any characters, and then matches the whole header name: foo* matches the names that start
     * with foo, and *foo* the names that contain foo. * alone adds all headers.
     */
    public MdcConfigurationProperties withCustomExchangeHeaders(String customExchangeHeaders) {
        this.customExchangeHeaders = customExchangeHeaders;
        return this;
    }

    /**
     * The exchange properties to also put in the MDC, with the property name as key, separated by commas. A name may
     * contain * as a wildcard for any characters, and then matches the whole property name: foo* matches the names that
     * start with foo, and *foo* the names that contain foo. * alone adds all properties.
     */
    public MdcConfigurationProperties withCustomExchangeProperties(String customExchangeProperties) {
        this.customExchangeProperties = customExchangeProperties;
        return this;
    }

}
