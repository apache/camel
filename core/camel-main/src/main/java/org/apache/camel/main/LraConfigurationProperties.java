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
 * Global configuration for Saga LRA
 */
@Configurer(extended = true)
public class LraConfigurationProperties implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    @Metadata(defaultValue = "false",
              description = "Whether to enable the LRA saga service of camel-lra, with which the Saga EIP coordinates long"
                            + " running actions through an LRA coordinator. Setting any other camel.lra option also enables"
                            + " it, unless this option is false.")
    private boolean enabled;

    @Metadata(description = "The base URL (scheme, host and port) of the LRA coordinator, such as http://localhost:8080, to"
                            + " which coordinatorContextPath is added. Required.")
    private String coordinatorUrl;

    @Metadata(defaultValue = "/lra-coordinator",
              description = "The context path of the LRA coordinator API, added to coordinatorUrl.")
    private String coordinatorContextPath = "/lra-coordinator";

    @Metadata(description = "The base URL (scheme, host and port) at which the LRA coordinator calls back this application"
                            + " to complete or compensate, to which localParticipantContextPath is added. Required.")
    private String localParticipantUrl;

    @Metadata(defaultValue = "/lra-participant",
              description = "The context path under which this application serves the participant callbacks for the LRA"
                            + " coordinator (with the Rest DSL), added to localParticipantUrl.")
    private String localParticipantContextPath = "/lra-participant";

    @Metadata(label = "security",
              description = "Comma-separated URLs, including the context path, of further LRA coordinators whose LRAs may be"
                            + " joined, completed or compensated. By default, only an LRA hosted by the configured coordinator"
                            + " is accepted. Use it when participants reach the same coordinator under different URLs, for"
                            + " example with different host names.")
    private String allowedCoordinatorUrls;

    @Metadata(label = "security", security = "secret",
              description = "Secret used to sign the participant callback URLs that are enlisted with the LRA coordinator,"
                            + " and to verify them when the coordinator calls back. When set, a compensation or completion"
                            + " callback with a missing or invalid signature is rejected with HTTP 403. All the instances of a"
                            + " participant must use the same secret.")
    private String callbackSecret;

    public LraConfigurationProperties(MainConfigurationProperties parent) {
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
     * Whether to enable the LRA saga service of camel-lra, with which the Saga EIP coordinates long running actions
     * through an LRA coordinator. Setting any other camel.lra option also enables it, unless this option is false.
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getCoordinatorUrl() {
        return coordinatorUrl;
    }

    /**
     * The base URL (scheme, host and port) of the LRA coordinator, such as http://localhost:8080, to which
     * coordinatorContextPath is added. Required.
     */
    public void setCoordinatorUrl(String coordinatorUrl) {
        this.coordinatorUrl = coordinatorUrl;
    }

    public String getCoordinatorContextPath() {
        return coordinatorContextPath;
    }

    /**
     * The context path of the LRA coordinator API, added to coordinatorUrl.
     */
    public void setCoordinatorContextPath(String coordinatorContextPath) {
        this.coordinatorContextPath = coordinatorContextPath;
    }

    public String getLocalParticipantUrl() {
        return localParticipantUrl;
    }

    /**
     * The base URL (scheme, host and port) at which the LRA coordinator calls back this application to complete or
     * compensate, to which localParticipantContextPath is added. Required.
     */
    public void setLocalParticipantUrl(String localParticipantUrl) {
        this.localParticipantUrl = localParticipantUrl;
    }

    public String getLocalParticipantContextPath() {
        return localParticipantContextPath;
    }

    /**
     * The context path under which this application serves the participant callbacks for the LRA coordinator (with the
     * Rest DSL), added to localParticipantUrl.
     */
    public void setLocalParticipantContextPath(String localParticipantContextPath) {
        this.localParticipantContextPath = localParticipantContextPath;
    }

    public String getAllowedCoordinatorUrls() {
        return allowedCoordinatorUrls;
    }

    /**
     * Comma-separated URLs, including the context path, of further LRA coordinators whose LRAs may be joined, completed
     * or compensated. By default, only an LRA hosted by the configured coordinator is accepted. Use it when
     * participants reach the same coordinator under different URLs, for example with different host names.
     */
    public void setAllowedCoordinatorUrls(String allowedCoordinatorUrls) {
        this.allowedCoordinatorUrls = allowedCoordinatorUrls;
    }

    public String getCallbackSecret() {
        return callbackSecret;
    }

    /**
     * Secret used to sign the participant callback URLs that are enlisted with the LRA coordinator, and to verify them
     * when the coordinator calls back. When set, a compensation or completion callback with a missing or invalid
     * signature is rejected with HTTP 403. All the instances of a participant must use the same secret.
     */
    public void setCallbackSecret(String callbackSecret) {
        this.callbackSecret = callbackSecret;
    }

    /**
     * The base URL (scheme, host and port) of the LRA coordinator, such as http://localhost:8080, to which
     * coordinatorContextPath is added. Required.
     */
    public LraConfigurationProperties withCoordinatorUrl(String coordinatorUrl) {
        this.coordinatorUrl = coordinatorUrl;
        return this;
    }

    /**
     * Whether to enable the LRA saga service of camel-lra, with which the Saga EIP coordinates long running actions
     * through an LRA coordinator. Setting any other camel.lra option also enables it, unless this option is false.
     */
    public LraConfigurationProperties withEnabled(boolean enabled) {
        this.enabled = enabled;
        return this;
    }

    /**
     * The context path of the LRA coordinator API, added to coordinatorUrl.
     */
    public LraConfigurationProperties withCoordinatorContextPath(String coordinatorContextPath) {
        this.coordinatorContextPath = coordinatorContextPath;
        return this;
    }

    /**
     * The base URL (scheme, host and port) at which the LRA coordinator calls back this application to complete or
     * compensate, to which localParticipantContextPath is added. Required.
     */
    public LraConfigurationProperties withLocalParticipantUrl(String localParticipantUrl) {
        this.localParticipantUrl = localParticipantUrl;
        return this;
    }

    /**
     * The context path under which this application serves the participant callbacks for the LRA coordinator (with the
     * Rest DSL), added to localParticipantUrl.
     */
    public LraConfigurationProperties withLocalParticipantContextPath(String localParticipantContextPath) {
        this.localParticipantContextPath = localParticipantContextPath;
        return this;
    }

    /**
     * Comma-separated URLs, including the context path, of further LRA coordinators whose LRAs may be joined, completed
     * or compensated. By default, only an LRA hosted by the configured coordinator is accepted. Use it when
     * participants reach the same coordinator under different URLs, for example with different host names.
     */
    public LraConfigurationProperties withAllowedCoordinatorUrls(String allowedCoordinatorUrls) {
        this.allowedCoordinatorUrls = allowedCoordinatorUrls;
        return this;
    }

    /**
     * Secret used to sign the participant callback URLs that are enlisted with the LRA coordinator, and to verify them
     * when the coordinator calls back. When set, a compensation or completion callback with a missing or invalid
     * signature is rejected with HTTP 403. All the instances of a participant must use the same secret.
     */
    public LraConfigurationProperties withCallbackSecret(String callbackSecret) {
        this.callbackSecret = callbackSecret;
        return this;
    }

}
