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
package org.apache.camel.vault;

import org.apache.camel.spi.Metadata;
import org.jspecify.annotations.Nullable;

/**
 * Configuration for Spring Cloud Config
 *
 * @since 4.12
 */
public class SpringCloudConfigConfiguration extends VaultConfiguration {

    @Metadata(security = "secret",
              description = "The password for the HTTP basic authentication to the Spring Cloud Config Server.")
    private @Nullable String password;

    @Metadata(security = "secret", defaultValue = "user",
              description = "The user name for the HTTP basic authentication to the Spring Cloud Config Server, used when"
                            + " password is set.")
    private String username = "user";

    @Metadata(security = "secret",
              description = "The token that Camel sends to the Spring Cloud Config Server in the X-Config-Token header,"
                            + " which the server passes on to its backend, such as HashiCorp Vault.")
    private @Nullable String token;

    @Metadata(defaultValue = "http://localhost:8888", description = "Comma separated list of Spring Config Server URIs")
    private String uris = "http://localhost:8888";

    @Metadata(description = "The label of the configuration to read, such as a git branch. When not set, the default label"
                            + " of the Config Server.")
    private @Nullable String label;

    @Metadata(description = "The profile of the configuration to read. When not set: default. Camel reads the configuration"
                            + " of the application named as the CamelContext.")
    private @Nullable String profile;

    @Metadata(description = "Whether to reload the CamelContext when a property that the spring-config: property"
                            + " placeholders have read changes on the Spring Cloud Config Server, which Camel checks every"
                            + " refreshPeriod.")
    private boolean refreshEnabled;

    @Metadata(defaultValue = "30000",
              description = "The period (millis) between the checks of the Spring Cloud Config Server for changed"
                            + " properties.")
    private long refreshPeriod = 30000;

    public @Nullable String getPassword() {
        return password;
    }

    /**
     * The password for the HTTP basic authentication to the Spring Cloud Config Server.
     */
    public void setPassword(@Nullable String password) {
        this.password = password;
    }

    public String getUsername() {
        return username;
    }

    /**
     * The user name for the HTTP basic authentication to the Spring Cloud Config Server, used when password is set.
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getUris() {
        return uris;
    }

    /**
     * Comma separated list of Spring Config Server URIs
     */
    public void setUris(String uris) {
        this.uris = uris;
    }

    public boolean isRefreshEnabled() {
        return refreshEnabled;
    }

    /**
     * Whether to reload the CamelContext when a property that the spring-config: property placeholders have read
     * changes on the Spring Cloud Config Server, which Camel checks every refreshPeriod.
     */
    public void setRefreshEnabled(boolean refreshEnabled) {
        this.refreshEnabled = refreshEnabled;
    }

    public long getRefreshPeriod() {
        return refreshPeriod;
    }

    /**
     * The period (millis) between the checks of the Spring Cloud Config Server for changed properties.
     */
    public void setRefreshPeriod(long refreshPeriod) {
        this.refreshPeriod = refreshPeriod;
    }

    public @Nullable String getToken() {
        return token;
    }

    /**
     * The token that Camel sends to the Spring Cloud Config Server in the X-Config-Token header, which the server
     * passes on to its backend, such as HashiCorp Vault.
     */
    public void setToken(@Nullable String token) {
        this.token = token;
    }

    public @Nullable String getLabel() {
        return label;
    }

    /**
     * The label of the configuration to read, such as a git branch. When not set, the default label of the Config
     * Server.
     */
    public void setLabel(@Nullable String label) {
        this.label = label;
    }

    public @Nullable String getProfile() {
        return profile;
    }

    /**
     * The profile of the configuration to read. When not set: default. Camel reads the configuration of the application
     * named as the CamelContext.
     */
    public void setProfile(@Nullable String profile) {
        this.profile = profile;
    }
}
