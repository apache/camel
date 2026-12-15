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
import org.apache.camel.vault.SpringCloudConfigConfiguration;

@Configurer(extended = true)
public class SpringCloudConfigConfigurationProperties extends SpringCloudConfigConfiguration implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    public SpringCloudConfigConfigurationProperties(MainConfigurationProperties parent) {
        this.parent = parent;
    }

    public MainConfigurationProperties end() {
        return parent;
    }

    @Override
    public void close() {
        parent = null;
    }

    // getter and setters
    // --------------------------------------------------------------

    // these are inherited from the parent class

    // fluent builders
    // --------------------------------------------------------------

    /**
     * The user name for the HTTP basic authentication to the Spring Cloud Config Server, used when password is set.
     */
    public SpringCloudConfigConfigurationProperties withUsername(String username) {
        setUsername(username);
        return this;
    }

    /**
     * The password for the HTTP basic authentication to the Spring Cloud Config Server.
     */
    public SpringCloudConfigConfigurationProperties withPassword(String password) {
        setPassword(password);
        return this;
    }

    /**
     * Comma separated list of Spring Config Server URIs
     */
    public SpringCloudConfigConfigurationProperties withUris(String uris) {
        setUris(uris);
        return this;
    }

    /**
     * Whether to reload the CamelContext when a property that the spring-config: property placeholders have read
     * changes on the Spring Cloud Config Server, which Camel checks every refreshPeriod.
     */
    public SpringCloudConfigConfigurationProperties withRefreshEnabled(boolean refreshEnabled) {
        setRefreshEnabled(refreshEnabled);
        return this;
    }

    /**
     * The period (millis) between the checks of the Spring Cloud Config Server for changed properties.
     */
    public SpringCloudConfigConfigurationProperties withRefreshPeriod(int refreshPeriod) {
        setRefreshPeriod(refreshPeriod);
        return this;
    }

    /**
     * The token that Camel sends to the Spring Cloud Config Server in the X-Config-Token header, which the server
     * passes on to its backend, such as HashiCorp Vault.
     */
    public SpringCloudConfigConfigurationProperties withToken(String token) {
        setToken(token);
        return this;
    }

    /**
     * The label of the configuration to read, such as a git branch. When not set, the default label of the Config
     * Server.
     */
    public SpringCloudConfigConfigurationProperties withLabel(String label) {
        setLabel(label);
        return this;
    }

    /**
     * The profile of the configuration to read. When not set: default. Camel reads the configuration of the application
     * named as the CamelContext.
     */
    public SpringCloudConfigConfigurationProperties withProfile(String profile) {
        setProfile(profile);
        return this;
    }
}
