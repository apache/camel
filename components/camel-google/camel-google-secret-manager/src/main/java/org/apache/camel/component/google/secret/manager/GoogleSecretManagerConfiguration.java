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
package org.apache.camel.component.google.secret.manager;

import com.google.cloud.secretmanager.v1.SecretManagerServiceClient;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.google.common.GoogleCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

@UriParams
public class GoogleSecretManagerConfiguration implements Cloneable, GoogleCommonConfiguration {

    @UriPath(label = "common",
             description = "The ID or number of the Google Cloud project that holds the secrets. The producer builds the"
                           + " resource names, such as projects/{project}/secrets/{secret}, from it and the"
                           + " CamelGoogleSecretManagerSecretId header. Not used when pojoRequest=true, where the request"
                           + " object names the project.")
    @Metadata(required = true)
    private String project;

    @UriParam(label = "common",
              description = "The service account key file (JSON) used to create the SecretManagerServiceClient. It is loaded"
                            + " as a resource with the classpath:, file:, http: or https: prefix, and a value without a"
                            + " prefix is looked up on the classpath and then in the file system. When not set, the"
                            + " Application Default Credentials are used, for example from the GOOGLE_APPLICATION_CREDENTIALS"
                            + " environment variable. Not used when the client option is set.")
    private String serviceAccountKey;

    @UriParam(label = "producer",
              description = "The operation that the producer performs. createSecret creates a secret with automatic"
                            + " replication and adds the message body as its first version, getSecretVersion returns the"
                            + " value of a version of a secret as text, deleteSecret deletes a secret with all its versions,"
                            + " and listSecrets lists the secrets of the project. When not set, createSecret is used. The"
                            + " CamelGoogleSecretManagerOperation header overrides this option.")
    private GoogleSecretManagerOperations operation;

    @UriParam(defaultValue = "false",
              description = "Whether the message body is the request object of the Google Cloud SDK for the operation, which"
                            + " is sent as it is: for createSecret a CreateSecretRequest, which creates the secret without a"
                            + " version, or an AddSecretVersionRequest, which adds a version to a secret that exists; an"
                            + " AccessSecretVersionRequest for getSecretVersion, a DeleteSecretRequest for deleteSecret and a"
                            + " ListSecretsRequest for listSecrets. The project option and the"
                            + " CamelGoogleSecretManagerSecretId and CamelGoogleSecretManagerVersionId headers are then not"
                            + " used.")
    private boolean pojoRequest;

    @UriParam(label = "advanced",
              description = "The SecretManagerServiceClient to use for the calls. When not set, a single"
                            + " SecretManagerServiceClient in the registry is used, otherwise the endpoint creates one with"
                            + " the serviceAccountKey or the Application Default Credentials and closes it when it stops. A"
                            + " client that is set or autowired is not closed by the endpoint.")
    @Metadata(autowired = true)
    private SecretManagerServiceClient client;

    @Override
    public String getServiceAccountKey() {
        return serviceAccountKey;
    }

    /**
     * The service account key file (JSON) used to create the SecretManagerServiceClient. It is loaded as a resource
     * with the classpath:, file:, http: or https: prefix, and a value without a prefix is looked up on the classpath
     * and then in the file system. When not set, the Application Default Credentials are used, for example from the
     * GOOGLE_APPLICATION_CREDENTIALS environment variable. Not used when the client option is set.
     */
    public void setServiceAccountKey(String serviceAccountKey) {
        this.serviceAccountKey = serviceAccountKey;
    }

    public String getProject() {
        return project;
    }

    /**
     * The ID or number of the Google Cloud project that holds the secrets. The producer builds the resource names, such
     * as projects/{project}/secrets/{secret}, from it and the CamelGoogleSecretManagerSecretId header. Not used when
     * pojoRequest=true, where the request object names the project.
     */
    public void setProject(String project) {
        this.project = project;
    }

    public GoogleSecretManagerOperations getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs. createSecret creates a secret with automatic replication and adds the
     * message body as its first version, getSecretVersion returns the value of a version of a secret as text,
     * deleteSecret deletes a secret with all its versions, and listSecrets lists the secrets of the project. When not
     * set, createSecret is used. The CamelGoogleSecretManagerOperation header overrides this option.
     */
    public void setOperation(GoogleSecretManagerOperations operation) {
        this.operation = operation;
    }

    public SecretManagerServiceClient getClient() {
        return client;
    }

    /**
     * The SecretManagerServiceClient to use for the calls. When not set, a single SecretManagerServiceClient in the
     * registry is used, otherwise the endpoint creates one with the serviceAccountKey or the Application Default
     * Credentials and closes it when it stops. A client that is set or autowired is not closed by the endpoint.
     */
    public void setClient(SecretManagerServiceClient client) {
        this.client = client;
    }

    public boolean isPojoRequest() {
        return pojoRequest;
    }

    /**
     * Whether the message body is the request object of the Google Cloud SDK for the operation, which is sent as it is:
     * for createSecret a CreateSecretRequest, which creates the secret without a version, or an
     * AddSecretVersionRequest, which adds a version to a secret that exists; an AccessSecretVersionRequest for
     * getSecretVersion, a DeleteSecretRequest for deleteSecret and a ListSecretsRequest for listSecrets. The project
     * option and the CamelGoogleSecretManagerSecretId and CamelGoogleSecretManagerVersionId headers are then not used.
     */
    public void setPojoRequest(boolean pojoRequest) {
        this.pojoRequest = pojoRequest;
    }

    public GoogleSecretManagerConfiguration copy() {
        try {
            return (GoogleSecretManagerConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

}
