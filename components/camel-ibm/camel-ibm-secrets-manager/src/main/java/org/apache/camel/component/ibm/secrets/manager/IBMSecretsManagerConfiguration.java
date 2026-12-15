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
package org.apache.camel.component.ibm.secrets.manager;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

@UriParams
public class IBMSecretsManagerConfiguration implements Cloneable {

    @UriPath(description = "A free-form name of the endpoint, which only identifies it in the endpoint URI. The producer"
                           + " does not use it: it is neither the name nor a label of a secret.")
    @Metadata(required = true)
    private String label;
    @UriParam(description = "The URL of the IBM Cloud Secrets Manager instance, such as"
                            + " https://{instance-id}.{region}.secrets-manager.appdomain.cloud. Creating the endpoint fails"
                            + " without it.")
    private String serviceUrl;
    @UriParam(label = "security", security = "secret",
              description = "The IBM Cloud API key to authenticate with. The IamAuthenticator of the IBM Cloud SDK exchanges"
                            + " it for an IAM access token. Creating the endpoint fails without it.")
    private String token;
    @UriParam(label = "producer",
              description = "The operation to perform, createArbitrarySecret by default. createArbitrarySecret and"
                            + " createKVSecret create a secret with the name of the CamelIbmSecretsManagerSecretName header;"
                            + " getSecret, updateSecret (which creates a new version of an arbitrary or kv secret),"
                            + " deleteSecret and listSecretVersions act on the secret of the CamelIbmSecretsManagerSecretId"
                            + " header; listSecrets lists the secrets of the instance. The CamelIbmSecretsManagerProducerOperation"
                            + " header overrides it.")
    private IBMSecretsManagerOperation operation = IBMSecretsManagerOperation.createArbitrarySecret;

    public String getServiceUrl() {
        return serviceUrl;
    }

    /**
     * The URL of the IBM Cloud Secrets Manager instance, such as
     * https://{instance-id}.{region}.secrets-manager.appdomain.cloud. Creating the endpoint fails without it.
     */
    public void setServiceUrl(String serviceUrl) {
        this.serviceUrl = serviceUrl;
    }

    public String getToken() {
        return token;
    }

    /**
     * The IBM Cloud API key to authenticate with. The IamAuthenticator of the IBM Cloud SDK exchanges it for an IAM
     * access token. Creating the endpoint fails without it.
     */
    public void setToken(String token) {
        this.token = token;
    }

    public IBMSecretsManagerOperation getOperation() {
        return operation;
    }

    /**
     * The operation to perform, createArbitrarySecret by default. createArbitrarySecret and createKVSecret create a
     * secret with the name of the CamelIbmSecretsManagerSecretName header; getSecret, updateSecret (which creates a new
     * version of an arbitrary or kv secret), deleteSecret and listSecretVersions act on the secret of the
     * CamelIbmSecretsManagerSecretId header; listSecrets lists the secrets of the instance. The
     * CamelIbmSecretsManagerProducerOperation header overrides it.
     */
    public void setOperation(IBMSecretsManagerOperation operation) {
        this.operation = operation;
    }

    // *************************************************
    //
    // *************************************************

    public IBMSecretsManagerConfiguration copy() {
        try {
            return (IBMSecretsManagerConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
