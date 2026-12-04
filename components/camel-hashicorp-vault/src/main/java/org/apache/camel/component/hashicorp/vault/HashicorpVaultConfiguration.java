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

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.springframework.vault.core.VaultTemplate;

@UriParams
public class HashicorpVaultConfiguration implements Cloneable {

    @UriPath(description = "The path the KV secrets engine version 2 is mounted at in HashiCorp Vault, such as secret."
                           + " The operations use the KV version 2 API of the engine (its data/ and metadata/ paths), so"
                           + " a KV version 1 engine is not supported.")
    private String secretsEngine;
    @UriParam(description = "The Spring Vault VaultTemplate to access HashiCorp Vault with, instead of a template that the"
                            + " endpoint creates and logs in with itself. The host, port, scheme, TLS and login options are"
                            + " then not used, and the endpoint does not close the template. When the registry has a single"
                            + " VaultTemplate, it is used.")
    @Metadata(autowired = true)
    private VaultTemplate vaultTemplate;
    @UriParam(description = "The host name or IP address of the HashiCorp Vault server. Required, unless vaultTemplate is"
                            + " set.")
    private String host;
    @UriParam(defaultValue = "8200", description = "The port of the HashiCorp Vault server, from 1 to 65535.")
    private String port = "8200";
    @UriParam(defaultValue = "https",
              description = "The scheme to connect to HashiCorp Vault with: https, or http for a Vault without TLS, such"
                            + " as a dev server. The value must be lowercase. The cert login needs https.")
    private String scheme = "https";
    @UriParam(description = "The path of the secret in the secrets engine, such as myapp/database, for the createSecret,"
                            + " getSecret and deleteSecret operations. The CamelHashicorpVaultSecretPath header overrides it."
                            + " listSecrets does not use it.")
    private String secretPath;
    @UriParam(label = "security", defaultValue = "token",
              enums = "token,approle,kubernetes,jwt,cert,aws-iam,azure-msi,gcp-gce,gcp-iam")
    private String authentication = "token";
    @UriParam(label = "security", security = "secret",
              description = "The HashiCorp Vault token, for the token login, sent with every request to Vault. A renewable"
                            + " token is renewed before it expires, but never revoked by the endpoint.")
    private String token;
    @UriParam(label = "security", security = "secret")
    private String roleId;
    @UriParam(label = "security", security = "secret")
    private String secretId;
    @UriParam(label = "security")
    private String role;
    @UriParam(label = "security", security = "secret")
    private String jwt;
    @UriParam(label = "security")
    private String jwtFile;
    @UriParam(label = "security")
    private String authMountPath;
    @UriParam(label = "security")
    private String trustStore;
    @UriParam(label = "security", security = "secret")
    private String trustStorePassword;
    @UriParam(label = "security")
    private String keyStore;
    @UriParam(label = "security", security = "secret")
    private String keyStorePassword;
    @UriParam(label = "security")
    private SSLContextParameters sslContextParameters;
    @UriParam(label = "security")
    private String awsIamServerId;
    @UriParam(label = "security")
    private String awsRegion;
    @UriParam(label = "security")
    private String awsStsEndpoint;
    @UriParam(label = "security", defaultValue = "https://management.azure.com/")
    private String azureResource = "https://management.azure.com/";
    @UriParam(label = "security")
    private String azureClientId;
    @UriParam(label = "security")
    private String gcpServiceAccountId;
    @UriParam(label = "security")
    private String gcpCredentialsFile;
    @UriParam(description = "Whether HashiCorp Vault runs on the HashiCorp Cloud Platform (HCP Vault Dedicated), where"
                            + " the secrets engines and login methods are in a namespace. Only then is the namespace option"
                            + " used.")
    private boolean cloud;
    @UriParam(description = "The HashiCorp Vault namespace of the secrets engine and of the login method, such as admin,"
                            + " when cloud is true (ignored otherwise). The operations then work on"
                            + " the path namespace/secretsEngine, and the login, and the renewal and revocation of its token, are"
                            + " sent to the namespace (the X-Vault-Namespace header).")
    private String namespace;

    @UriParam(label = "producer",
              description = "The operation to perform, createSecret when not set. createSecret writes the fields of the body"
                            + " as a new version of the secret, creating the secret when it does not exist; the new version"
                            + " replaces all fields. getSecret reads the latest version of the secret, or the version of the"
                            + " CamelHashicorpVaultSecretVersion header. deleteSecret deletes the latest version of the"
                            + " secret (a soft delete, which Vault can undo; the older versions and the metadata stay)."
                            + " listSecrets lists the names of the secrets at the top level of the secrets engine, where a"
                            + " name that ends with / is a folder. The CamelHashicorpVaultProducerOperation header overrides"
                            + " it.")
    private HashicorpVaultOperation operation = HashicorpVaultOperation.createSecret;

    public VaultTemplate getVaultTemplate() {
        return vaultTemplate;
    }

    public void setVaultTemplate(VaultTemplate vaultTemplate) {
        this.vaultTemplate = vaultTemplate;
    }

    public String getSecretsEngine() {
        return secretsEngine;
    }

    public void setSecretsEngine(String secretsEngine) {
        this.secretsEngine = secretsEngine;
    }

    /**
     * How to log in to HashiCorp Vault: token (a fixed token), approle (a role ID and a secret ID), kubernetes (the
     * service account token of the pod), jwt (a JWT, such as a workload identity token), cert (the TLS client
     * certificate of the keyStore), aws-iam (the AWS credentials of the application), azure-msi (the Azure managed
     * identity), gcp-gce (the service account of the Google Compute Engine instance) or gcp-iam (a JWT signed for a
     * Google service account, with the Google credentials of the application). The token is renewed before it expires,
     * and the endpoint logs in again when the token can no longer be renewed.
     */
    public String getAuthentication() {
        return authentication;
    }

    public void setAuthentication(String authentication) {
        this.authentication = authentication;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    /**
     * The role ID of the AppRole, for the approle login
     */
    public String getRoleId() {
        return roleId;
    }

    public void setRoleId(String roleId) {
        this.roleId = roleId;
    }

    /**
     * The secret ID of the AppRole, for the approle login
     */
    public String getSecretId() {
        return secretId;
    }

    public void setSecretId(String secretId) {
        this.secretId = secretId;
    }

    /**
     * The HashiCorp Vault role to log in as, for the kubernetes, jwt, cert, aws-iam, azure-msi, gcp-gce and gcp-iam
     * logins. The jwt login can leave it out when the login method has a default role, the aws-iam login to log in as
     * the role named as the IAM principal, and the cert login to let Vault pick the certificate role that trusts the
     * certificate.
     */
    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    /**
     * The JWT to log in with, for the jwt and kubernetes logins. For a JWT that is replaced over time, such as a
     * projected service account token, use jwtFile instead.
     */
    public String getJwt() {
        return jwt;
    }

    public void setJwt(String jwt) {
        this.jwt = jwt;
    }

    /**
     * The file to read the JWT from at every login, for the jwt and kubernetes logins. The kubernetes login reads
     * /var/run/secrets/kubernetes.io/serviceaccount/token when neither jwt nor jwtFile is set.
     */
    public String getJwtFile() {
        return jwtFile;
    }

    public void setJwtFile(String jwtFile) {
        this.jwtFile = jwtFile;
    }

    /**
     * The path the login method is mounted at in HashiCorp Vault (without auth/), when it is not the default path of
     * the login method: approle, kubernetes, jwt, cert, aws (for aws-iam), azure (for azure-msi) or gcp (for gcp-gce
     * and gcp-iam)
     */
    public String getAuthMountPath() {
        return authMountPath;
    }

    public void setAuthMountPath(String authMountPath) {
        this.authMountPath = authMountPath;
    }

    /**
     * The file with the certificates to trust for the TLS connection to HashiCorp Vault, such as the CA certificate of
     * a private CA: a PKCS12 or JKS trust store, or PEM certificates. When not set, the JVM trusts the certificate as
     * for any other TLS connection.
     */
    public String getTrustStore() {
        return trustStore;
    }

    public void setTrustStore(String trustStore) {
        this.trustStore = trustStore;
    }

    /**
     * The password of the trust store, when it is a PKCS12 or JKS trust store
     */
    public String getTrustStorePassword() {
        return trustStorePassword;
    }

    public void setTrustStorePassword(String trustStorePassword) {
        this.trustStorePassword = trustStorePassword;
    }

    /**
     * The file with the TLS client certificate and its private key, which the endpoint presents to HashiCorp Vault: for
     * the cert login, or for a Vault that requires client certificates. A PKCS12 or JKS key store, or PEM with the
     * certificate and its unencrypted private key, in PKCS#8 or, for an RSA key, in PKCS#1.
     */
    public String getKeyStore() {
        return keyStore;
    }

    public void setKeyStore(String keyStore) {
        this.keyStore = keyStore;
    }

    /**
     * The password of the key store and of its private key, when it is a PKCS12 or JKS key store
     */
    public String getKeyStorePassword() {
        return keyStorePassword;
    }

    public void setKeyStorePassword(String keyStorePassword) {
        this.keyStorePassword = keyStorePassword;
    }

    /**
     * The TLS configuration of the connection to HashiCorp Vault, as a JSSE SSLContextParameters, instead of trustStore
     * and keyStore: its trust managers verify the certificate of Vault, and its key managers give the client
     * certificate, for the cert login or for a Vault that requires client certificates. It cannot be set together with
     * trustStore or keyStore.
     */
    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    /**
     * The value of the X-Vault-AWS-IAM-Server-ID header of the aws-iam login, when the AWS login of HashiCorp Vault
     * requires one (iam_server_id_header_value)
     */
    public String getAwsIamServerId() {
        return awsIamServerId;
    }

    public void setAwsIamServerId(String awsIamServerId) {
        this.awsIamServerId = awsIamServerId;
    }

    /**
     * The AWS region the aws-iam login signs its request for, which must be the region of awsStsEndpoint. When not set:
     * us-east-1 with the global endpoint, else the region of the AWS SDK default region chain (such as the AWS_REGION
     * environment variable).
     */
    public String getAwsRegion() {
        return awsRegion;
    }

    public void setAwsRegion(String awsRegion) {
        this.awsRegion = awsRegion;
    }

    /**
     * The AWS STS endpoint of the aws-iam login, which the AWS login of HashiCorp Vault must accept (its sts_endpoint).
     * When not set, the global endpoint https://sts.amazonaws.com/.
     */
    public String getAwsStsEndpoint() {
        return awsStsEndpoint;
    }

    public void setAwsStsEndpoint(String awsStsEndpoint) {
        this.awsStsEndpoint = awsStsEndpoint;
    }

    /**
     * The resource (audience) of the managed identity token of the azure-msi login, which must be the resource of the
     * Azure login of HashiCorp Vault
     */
    public String getAzureResource() {
        return azureResource;
    }

    public void setAzureResource(String azureResource) {
        this.azureResource = azureResource;
    }

    /**
     * The client ID of a user-assigned managed identity, for the azure-msi login. When not set, the system-assigned
     * managed identity.
     */
    public String getAzureClientId() {
        return azureClientId;
    }

    public void setAzureClientId(String azureClientId) {
        this.azureClientId = azureClientId;
    }

    /**
     * The service account to sign the JWT of the gcp-iam login as: its email address or its unique ID. It can be left
     * out when the credentials are a service account key, which names its service account.
     */
    public String getGcpServiceAccountId() {
        return gcpServiceAccountId;
    }

    public void setGcpServiceAccountId(String gcpServiceAccountId) {
        this.gcpServiceAccountId = gcpServiceAccountId;
    }

    /**
     * The file with the Google credentials of the gcp-iam login: a service account key, or an external account
     * configuration (workload identity federation). When not set, the credentials of the Google default chain
     * (Application Default Credentials), such as the workload identity of GKE.
     */
    public String getGcpCredentialsFile() {
        return gcpCredentialsFile;
    }

    public void setGcpCredentialsFile(String gcpCredentialsFile) {
        this.gcpCredentialsFile = gcpCredentialsFile;
    }

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public String getPort() {
        return port;
    }

    public void setPort(String port) {
        this.port = port;
    }

    public String getScheme() {
        return scheme;
    }

    public void setScheme(String scheme) {
        this.scheme = scheme;
    }

    public boolean isCloud() {
        return cloud;
    }

    public void setCloud(boolean cloud) {
        this.cloud = cloud;
    }

    public String getNamespace() {
        return namespace;
    }

    public void setNamespace(String namespace) {
        this.namespace = namespace;
    }

    public String getSecretPath() {
        return secretPath;
    }

    public void setSecretPath(String secretPath) {
        this.secretPath = secretPath;
    }

    public HashicorpVaultOperation getOperation() {
        return operation;
    }

    public void setOperation(HashicorpVaultOperation operation) {
        this.operation = operation;
    }

    // *************************************************
    //
    // *************************************************

    public HashicorpVaultConfiguration copy() {
        try {
            return (HashicorpVaultConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
