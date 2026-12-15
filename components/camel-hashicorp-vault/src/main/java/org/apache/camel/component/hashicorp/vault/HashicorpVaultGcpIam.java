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
package org.apache.camel.component.hashicorp.vault;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.auth.oauth2.ExternalAccountCredentials;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.auth.oauth2.ServiceAccountCredentials;
import org.apache.camel.util.ObjectHelper;
import org.springframework.vault.authentication.ClientAuthentication;
import org.springframework.vault.authentication.GcpIamCredentialsAuthentication;
import org.springframework.vault.authentication.GcpIamCredentialsAuthenticationOptions;
import org.springframework.vault.client.VaultClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * The gcp-iam login, in a class of its own: it needs the Google Cloud IAM Credentials library, an optional dependency,
 * which is then loaded only for this login. {@link HashicorpVaultClient} creates it by name.
 */
final class HashicorpVaultGcpIam implements HashicorpVaultLogin {

    // the scope of the IAM Credentials API, for credentials that have no scope of their own
    static final String CLOUD_PLATFORM_SCOPE = "https://www.googleapis.com/auth/cloud-platform";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    HashicorpVaultGcpIam() {
    }

    /**
     * The gcp-iam login, which signs a JWT for the service account through the IAM Credentials API, with the Google
     * credentials of gcpCredentialsFile, else of the Google default chain (such as the workload identity of GKE).
     *
     * @throws IllegalArgumentException when the credentials cannot be read, or the service account is not known
     */
    @Override
    public ClientAuthentication authentication(HashicorpVaultClientSettings settings, VaultClient loginClient) {
        return new GcpIamCredentialsAuthentication(options(settings, credentials(settings)), loginClient);
    }

    /**
     * The options of the gcp-iam login with the given credentials
     *
     * @throws IllegalArgumentException when there is no gcpServiceAccountId and the credentials are not a service
     *                                  account key, which names its service account
     */
    static GcpIamCredentialsAuthenticationOptions options(
            HashicorpVaultClientSettings settings, GoogleCredentials credentials) {
        GcpIamCredentialsAuthenticationOptions.GcpIamCredentialsAuthenticationOptionsBuilder builder
                = GcpIamCredentialsAuthenticationOptions.builder().role(settings.getRole()).credentials(credentials);
        if (ObjectHelper.isNotEmpty(settings.getAuthMountPath())) {
            builder.path(settings.getAuthMountPath());
        }
        if (ObjectHelper.isNotEmpty(settings.getGcpServiceAccountId())) {
            builder.serviceAccountId(settings.getGcpServiceAccountId());
        } else if (!(credentials instanceof ServiceAccountCredentials)) {
            throw new IllegalArgumentException(
                    "The gcp-iam login needs gcpServiceAccountId, the service account to sign the JWT as, unless its"
                                               + " credentials are a service account key");
        }
        return builder.build();
    }

    /**
     * The Google credentials of gcpCredentialsFile, else of the Google default chain, with the scope of the IAM
     * Credentials API when they have no scope of their own
     *
     * @throws IllegalArgumentException when the credentials cannot be read
     */
    static GoogleCredentials credentials(HashicorpVaultClientSettings settings) {
        GoogleCredentials credentials;
        try {
            credentials = ObjectHelper.isNotEmpty(settings.getGcpCredentialsFile())
                    ? credentialsFile(settings.getGcpCredentialsFile())
                    : GoogleCredentials.getApplicationDefault();
        } catch (IOException e) {
            throw new IllegalArgumentException(
                    "Cannot read the Google credentials of the gcp-iam login: " + e.getMessage(), e);
        }
        return credentials.createScopedRequired() ? credentials.createScoped(CLOUD_PLATFORM_SCOPE) : credentials;
    }

    /**
     * The credentials of the file, read by the loader of their type, as Google recommends: a service account key, or an
     * external account (workload identity federation)
     */
    private static GoogleCredentials credentialsFile(String file) throws IOException {
        byte[] json = Files.readAllBytes(Path.of(file));
        String type = JSON.readTree(json).path("type").asString("");
        try (InputStream in = new ByteArrayInputStream(json)) {
            return switch (type) {
                case "service_account" -> ServiceAccountCredentials.fromStream(in);
                case "external_account" -> ExternalAccountCredentials.fromStream(in);
                default -> throw new IOException(
                        file + " is not a service account key (service_account) or an external account"
                                                 + " (external_account): " + type);
            };
        }
    }
}
