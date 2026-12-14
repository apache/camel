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
 * Configuration for access to Kubernetes Secrets
 *
 * @since 4.8
 */
public class KubernetesVaultConfiguration extends VaultConfiguration {

    @Metadata(description = "Whether to reload the CamelContext when a Kubernetes secret is updated: one listed in secrets,"
                            + " or one that a secret or secret-binary property placeholder looked up through the Kubernetes"
                            + " API server. Camel watches the secrets of the namespace of its Kubernetes client.")
    private boolean refreshEnabled;

    @Metadata(description = "The Kubernetes secrets to watch, separated by comma: a secret matches when its name contains"
                            + " the value, or matches it as a wildcard or regular expression pattern. These secrets trigger"
                            + " the reload in addition to the ones that secret and secret-binary property placeholders look up"
                            + " through the Kubernetes API server.")
    private @Nullable String secrets;

    public boolean isRefreshEnabled() {
        return refreshEnabled;
    }

    /**
     * Whether to reload the CamelContext when a Kubernetes secret is updated: one listed in secrets, or one that a
     * secret or secret-binary property placeholder looked up through the Kubernetes API server. Camel watches the
     * secrets of the namespace of its Kubernetes client.
     */
    public void setRefreshEnabled(boolean refreshEnabled) {
        this.refreshEnabled = refreshEnabled;
    }

    public @Nullable String getSecrets() {
        return secrets;
    }

    /**
     * The Kubernetes secrets to watch, separated by comma: a secret matches when its name contains the value, or
     * matches it as a wildcard or regular expression pattern. These secrets trigger the reload in addition to the ones
     * that secret and secret-binary property placeholders look up through the Kubernetes API server.
     */
    public void setSecrets(@Nullable String secrets) {
        this.secrets = secrets;
    }
}
