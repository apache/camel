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
package org.apache.camel.component.kubernetes;

import io.fabric8.kubernetes.client.KubernetesClient;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

@UriParams
public class KubernetesConfiguration implements Cloneable {

    @UriPath(description = "The URL of the Kubernetes API server, such as https://kubernetes.default.svc. Use local or "
                           + "client to create the Kubernetes client from the auto-detected configuration (kubeconfig file, "
                           + "in-cluster service account, system properties and environment variables) without applying the "
                           + "options that configure the client (credentials, certificates, trustCerts, apiVersion, "
                           + "connectionTimeout). With a URL, the client also starts from the auto-detected configuration, "
                           + "and these options override it. Not used when the kubernetesClient option is set.")
    @Metadata(required = true)
    private String masterUrl;

    @Deprecated
    private String category;

    @UriParam(description = "An existing Kubernetes client to use. The options that configure the client (masterUrl, "
                            + "credentials, certificates, trustCerts, apiVersion, connectionTimeout) are then not used, and "
                            + "Camel does not close the client when the endpoint stops.")
    private KubernetesClient kubernetesClient;

    @UriParam(label = "security", security = "secret",
              description = "The username for HTTP basic authentication to the API server. Used only together with password, "
                            + "and not when oauthToken is set.")
    private String username;

    @UriParam(label = "security", security = "secret",
              description = "The password for HTTP basic authentication to the API server. Used only together with username, "
                            + "and not when oauthToken is set.")
    private String password;

    @UriParam(label = "producer",
              description = "The producer operation to perform, such as listPods or createConfigMap; the page of each "
                            + "component lists its operations. When it is not set, the CamelKubernetesOperation header gives "
                            + "the operation; the option takes precedence over the header.")
    private String operation;

    @UriParam(description = "The default API version of the Kubernetes client (the client default is v1). The client uses it "
                            + "only for a resource type that does not give its own version, and the resource types of these "
                            + "components all give theirs.")
    private String apiVersion;

    @UriParam(label = "security", security = "secret",
              description = "The certificate of the certificate authority (CA) to trust for the API server, as "
                            + "Base64-encoded PEM data. Takes precedence over caCertFile.")
    private String caCertData;

    @UriParam(label = "security", security = "secret",
              description = "The path of a PEM file with the certificate of the certificate authority (CA) to trust for the "
                            + "API server. caCertData takes precedence over it.")
    private String caCertFile;

    @UriParam(label = "security", security = "secret",
              description = "The client certificate for TLS client authentication, as Base64-encoded PEM data. Takes "
                            + "precedence over clientCertFile, and is used only together with clientKeyData or clientKeyFile.")
    private String clientCertData;

    @UriParam(label = "security", security = "secret",
              description = "The path of a PEM file with the client certificate for TLS client authentication. Used only "
                            + "together with clientKeyData or clientKeyFile; clientCertData takes precedence over it.")
    private String clientCertFile;

    @UriParam(label = "security", security = "secret",
              description = "The algorithm of the client private key: RSA (the default of the Kubernetes client) or EC.")
    private String clientKeyAlgo;

    @UriParam(label = "security", security = "secret",
              description = "The private key for TLS client authentication, as Base64-encoded unencrypted PEM data. Takes "
                            + "precedence over clientKeyFile.")
    private String clientKeyData;

    @UriParam(label = "security", security = "secret",
              description = "The path of a file with the private key for TLS client authentication, as unencrypted PEM. "
                            + "clientKeyData takes precedence over it.")
    private String clientKeyFile;

    @UriParam(label = "security", security = "secret",
              description = "The password with which the Kubernetes client protects the client private key in the key store "
                            + "that it builds in memory (the client default is changeit). It does not decrypt the key, which "
                            + "must be unencrypted.")
    private String clientKeyPassphrase;

    @UriParam(label = "security", security = "secret",
              description = "The bearer token to authenticate to the API server, such as a service account token or an OAuth "
                            + "access token. When it is set, username and password are not used.")
    private String oauthToken;

    @UriParam(label = "security", security = "insecure:ssl", insecureValue = "true",
              description = "Whether to trust any certificate of the API server without checking it. This is insecure: set "
                            + "caCertData or caCertFile instead. Setting it to false does not override true from the "
                            + "auto-detected configuration.")
    private Boolean trustCerts;

    @UriParam(description = "The namespace of the resources. For the producer, the CamelKubernetesNamespaceName header takes "
                            + "precedence. When neither is set, the list operations and the consumer cover all namespaces, and "
                            + "the operations on a single resource fail; openshift-deploymentconfigs then uses the namespace "
                            + "of the Kubernetes client, and kubernetes-custom-resources fails. Not used by "
                            + "kubernetes-namespaces, kubernetes-nodes and kubernetes-persistent-volumes, whose resources are "
                            + "cluster-scoped. When Camel creates the client from a URL, it is also the default namespace of "
                            + "the client.")
    private String namespace;

    @UriParam(label = "consumer",
              description = "The label key that the consumer filters the watched resources on. Used only together with "
                            + "labelValue, and it takes precedence over resourceName. Not used by kubernetes-custom-resources.")
    private String labelKey;

    @UriParam(label = "consumer",
              description = "The label value that the consumer filters the watched resources on. Used only together with "
                            + "labelKey. Not used by kubernetes-custom-resources.")
    private String labelValue;

    @UriParam(label = "consumer",
              description = "The name of the single resource that the consumer watches. Not used when labelKey and "
                            + "labelValue are set, nor when namespace is not set, except by kubernetes-namespaces and "
                            + "kubernetes-nodes, whose resources are cluster-scoped. Not used by kubernetes-custom-resources.")
    private String resourceName;

    @UriParam(description = "Not used. It was the port name for the ServiceCall EIP, which was removed in Camel 4.19.")
    private String portName;

    @UriParam(defaultValue = "tcp",
              description = "Not used. It was the port protocol for the ServiceCall EIP, which was removed in Camel 4.19.")
    private String portProtocol = "tcp";

    @UriParam(description = "Not used. It was the DNS domain for the ServiceCall EIP, which was removed in Camel 4.19.")
    private String dnsDomain;

    @UriParam(label = "consumer", defaultValue = "1",
              description = "The number of threads of the consumer that create the watch, and watch again when the "
                            + "Kubernetes client closed it with an error. The client delivers the events one at a time on its "
                            + "own threads, so one thread is enough.")
    private int poolSize = 1;

    @UriParam(label = "advanced",
              description = "The timeout in milliseconds to establish a connection to the API server. When it is not set, "
                            + "the Kubernetes client default of 10000 applies; 0 or less leaves the timeout to the HTTP client "
                            + "implementation.")
    private Integer connectionTimeout;

    @UriParam(description = "The name of the custom resource definition (CRD), such as githubsources.sources.knative.dev. "
                            + "Used only by kubernetes-custom-resources: the consumer requires it, and the producer uses the "
                            + "CamelKubernetesCRDName header when it is not set.")
    private String crdName;

    @UriParam(description = "The API group of the custom resource, such as sources.knative.dev. Used only by "
                            + "kubernetes-custom-resources: the consumer requires it, and the producer uses the "
                            + "CamelKubernetesCRDGroup header when it is not set.")
    private String crdGroup;

    @UriParam(description = "The scope of the custom resource: Namespaced or Cluster (the client takes any value other than "
                            + "Namespaced as cluster-scoped). Used only by kubernetes-custom-resources: the consumer requires "
                            + "it, and the producer uses the CamelKubernetesCRDScope header when it is not set.")
    private String crdScope;

    @UriParam(description = "The version of the custom resource API, such as v1alpha1. Used only by "
                            + "kubernetes-custom-resources: the consumer requires it, and the producer uses the "
                            + "CamelKubernetesCRDVersion header when it is not set.")
    private String crdVersion;

    @UriParam(description = "The plural name of the custom resource, as used in its API path, such as githubsources. Used "
                            + "only by kubernetes-custom-resources: the consumer requires it, and the producer uses the "
                            + "CamelKubernetesCRDPlural header when it is not set.")
    private String crdPlural;

    public String getMasterUrl() {
        return masterUrl;
    }

    /**
     * The URL of the Kubernetes API server, such as https://kubernetes.default.svc. Use local or client to create the
     * Kubernetes client from the auto-detected configuration (kubeconfig file, in-cluster service account, system
     * properties and environment variables) without applying the options that configure the client (credentials,
     * certificates, trustCerts, apiVersion, connectionTimeout). With a URL, the client also starts from the
     * auto-detected configuration, and these options override it. Not used when the kubernetesClient option is set.
     */
    public void setMasterUrl(String masterUrl) {
        this.masterUrl = masterUrl;
    }

    /**
     * Kubernetes Producer and Consumer category
     */
    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public KubernetesClient getKubernetesClient() {
        return kubernetesClient;
    }

    /**
     * An existing Kubernetes client to use. The options that configure the client (masterUrl, credentials,
     * certificates, trustCerts, apiVersion, connectionTimeout) are then not used, and Camel does not close the client
     * when the endpoint stops.
     */
    public void setKubernetesClient(KubernetesClient kubernetesClient) {
        this.kubernetesClient = kubernetesClient;
    }

    public String getUsername() {
        return username;
    }

    /**
     * The username for HTTP basic authentication to the API server. Used only together with password, and not when
     * oauthToken is set.
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password for HTTP basic authentication to the API server. Used only together with username, and not when
     * oauthToken is set.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getOperation() {
        return operation;
    }

    /**
     * The producer operation to perform, such as listPods or createConfigMap; the page of each component lists its
     * operations. When it is not set, the CamelKubernetesOperation header gives the operation; the option takes
     * precedence over the header.
     */
    public void setOperation(String operation) {
        this.operation = operation;
    }

    public String getApiVersion() {
        return apiVersion;
    }

    /**
     * The default API version of the Kubernetes client (the client default is v1). The client uses it only for a
     * resource type that does not give its own version, and the resource types of these components all give theirs.
     */
    public void setApiVersion(String apiVersion) {
        this.apiVersion = apiVersion;
    }

    public String getCaCertData() {
        return caCertData;
    }

    /**
     * The certificate of the certificate authority (CA) to trust for the API server, as Base64-encoded PEM data. Takes
     * precedence over caCertFile.
     */
    public void setCaCertData(String caCertData) {
        this.caCertData = caCertData;
    }

    public String getCaCertFile() {
        return caCertFile;
    }

    /**
     * The path of a PEM file with the certificate of the certificate authority (CA) to trust for the API server.
     * caCertData takes precedence over it.
     */
    public void setCaCertFile(String caCertFile) {
        this.caCertFile = caCertFile;
    }

    public String getClientCertData() {
        return clientCertData;
    }

    /**
     * The client certificate for TLS client authentication, as Base64-encoded PEM data. Takes precedence over
     * clientCertFile, and is used only together with clientKeyData or clientKeyFile.
     */
    public void setClientCertData(String clientCertData) {
        this.clientCertData = clientCertData;
    }

    public String getClientCertFile() {
        return clientCertFile;
    }

    /**
     * The path of a PEM file with the client certificate for TLS client authentication. Used only together with
     * clientKeyData or clientKeyFile; clientCertData takes precedence over it.
     */
    public void setClientCertFile(String clientCertFile) {
        this.clientCertFile = clientCertFile;
    }

    public String getClientKeyAlgo() {
        return clientKeyAlgo;
    }

    /**
     * The algorithm of the client private key: RSA (the default of the Kubernetes client) or EC.
     */
    public void setClientKeyAlgo(String clientKeyAlgo) {
        this.clientKeyAlgo = clientKeyAlgo;
    }

    public String getClientKeyData() {
        return clientKeyData;
    }

    /**
     * The private key for TLS client authentication, as Base64-encoded unencrypted PEM data. Takes precedence over
     * clientKeyFile.
     */
    public void setClientKeyData(String clientKeyData) {
        this.clientKeyData = clientKeyData;
    }

    public String getClientKeyFile() {
        return clientKeyFile;
    }

    /**
     * The path of a file with the private key for TLS client authentication, as unencrypted PEM. clientKeyData takes
     * precedence over it.
     */
    public void setClientKeyFile(String clientKeyFile) {
        this.clientKeyFile = clientKeyFile;
    }

    public String getClientKeyPassphrase() {
        return clientKeyPassphrase;
    }

    /**
     * The password with which the Kubernetes client protects the client private key in the key store that it builds in
     * memory (the client default is changeit). It does not decrypt the key, which must be unencrypted.
     */
    public void setClientKeyPassphrase(String clientKeyPassphrase) {
        this.clientKeyPassphrase = clientKeyPassphrase;
    }

    public String getOauthToken() {
        return oauthToken;
    }

    /**
     * The bearer token to authenticate to the API server, such as a service account token or an OAuth access token.
     * When it is set, username and password are not used.
     */
    public void setOauthToken(String oauthToken) {
        this.oauthToken = oauthToken;
    }

    public Boolean getTrustCerts() {
        return trustCerts;
    }

    /**
     * Whether to trust any certificate of the API server without checking it. This is insecure: set caCertData or
     * caCertFile instead. Setting it to false does not override true from the auto-detected configuration.
     */
    public void setTrustCerts(Boolean trustCerts) {
        this.trustCerts = trustCerts;
    }

    public String getNamespace() {
        return namespace;
    }

    /**
     * The namespace of the resources. For the producer, the CamelKubernetesNamespaceName header takes precedence. When
     * neither is set, the list operations and the consumer cover all namespaces, and the operations on a single
     * resource fail; openshift-deploymentconfigs then uses the namespace of the Kubernetes client, and
     * kubernetes-custom-resources fails. Not used by kubernetes-namespaces, kubernetes-nodes and
     * kubernetes-persistent-volumes, whose resources are cluster-scoped. When Camel creates the client from a URL, it
     * is also the default namespace of the client.
     */
    public void setNamespace(String namespace) {
        this.namespace = namespace;
    }

    public String getPortName() {
        return portName;
    }

    /**
     * Not used. It was the port name for the ServiceCall EIP, which was removed in Camel 4.19.
     */
    public void setPortName(String portName) {
        this.portName = portName;
    }

    public String getPortProtocol() {
        return portProtocol;
    }

    /**
     * Not used. It was the port protocol for the ServiceCall EIP, which was removed in Camel 4.19.
     */
    public void setPortProtocol(String portProtocol) {
        this.portProtocol = portProtocol;
    }

    public String getDnsDomain() {
        return dnsDomain;
    }

    /**
     * Not used. It was the DNS domain for the ServiceCall EIP, which was removed in Camel 4.19.
     */
    public void setDnsDomain(String dnsDomain) {
        this.dnsDomain = dnsDomain;
    }

    /**
     * @deprecated use {@link #getNamespace()}
     */
    @Deprecated
    public String getNamespaceName() {
        return getNamespace();
    }

    /**
     * @deprecated use {@link #setNamespace(String)}
     */
    @Deprecated
    public void setNamespaceName(String namespace) {
        setNamespace(namespace);
    }

    public int getPoolSize() {
        return poolSize;
    }

    /**
     * The number of threads of the consumer that create the watch, and watch again when the Kubernetes client closed it
     * with an error. The client delivers the events one at a time on its own threads, so one thread is enough.
     */
    public void setPoolSize(int poolSize) {
        this.poolSize = poolSize;
    }

    public String getLabelKey() {
        return labelKey;
    }

    /**
     * The label key that the consumer filters the watched resources on. Used only together with labelValue, and it
     * takes precedence over resourceName. Not used by kubernetes-custom-resources.
     */
    public void setLabelKey(String labelKey) {
        this.labelKey = labelKey;
    }

    public String getLabelValue() {
        return labelValue;
    }

    /**
     * The label value that the consumer filters the watched resources on. Used only together with labelKey. Not used by
     * kubernetes-custom-resources.
     */
    public void setLabelValue(String labelValue) {
        this.labelValue = labelValue;
    }

    public String getResourceName() {
        return resourceName;
    }

    /**
     * The name of the single resource that the consumer watches. Not used when labelKey and labelValue are set, nor
     * when namespace is not set, except by kubernetes-namespaces and kubernetes-nodes, whose resources are
     * cluster-scoped. Not used by kubernetes-custom-resources.
     */
    public void setResourceName(String resourceName) {
        this.resourceName = resourceName;
    }

    public Integer getConnectionTimeout() {
        return connectionTimeout;
    }

    /**
     * The timeout in milliseconds to establish a connection to the API server. When it is not set, the Kubernetes
     * client default of 10000 applies; 0 or less leaves the timeout to the HTTP client implementation.
     */
    public void setConnectionTimeout(Integer connectionTimeout) {
        this.connectionTimeout = connectionTimeout;
    }

    public String getCrdName() {
        return crdName;
    }

    /**
     * The name of the custom resource definition (CRD), such as githubsources.sources.knative.dev. Used only by
     * kubernetes-custom-resources: the consumer requires it, and the producer uses the CamelKubernetesCRDName header
     * when it is not set.
     */
    public void setCrdName(String crdName) {
        this.crdName = crdName;
    }

    public String getCrdGroup() {
        return crdGroup;
    }

    /**
     * The API group of the custom resource, such as sources.knative.dev. Used only by kubernetes-custom-resources: the
     * consumer requires it, and the producer uses the CamelKubernetesCRDGroup header when it is not set.
     */
    public void setCrdGroup(String crdGroup) {
        this.crdGroup = crdGroup;
    }

    public String getCrdScope() {
        return crdScope;
    }

    /**
     * The scope of the custom resource: Namespaced or Cluster (the client takes any value other than Namespaced as
     * cluster-scoped). Used only by kubernetes-custom-resources: the consumer requires it, and the producer uses the
     * CamelKubernetesCRDScope header when it is not set.
     */
    public void setCrdScope(String crdScope) {
        this.crdScope = crdScope;
    }

    public String getCrdVersion() {
        return crdVersion;
    }

    /**
     * The version of the custom resource API, such as v1alpha1. Used only by kubernetes-custom-resources: the consumer
     * requires it, and the producer uses the CamelKubernetesCRDVersion header when it is not set.
     */
    public void setCrdVersion(String crdVersion) {
        this.crdVersion = crdVersion;
    }

    public String getCrdPlural() {
        return crdPlural;
    }

    /**
     * The plural name of the custom resource, as used in its API path, such as githubsources. Used only by
     * kubernetes-custom-resources: the consumer requires it, and the producer uses the CamelKubernetesCRDPlural header
     * when it is not set.
     */
    public void setCrdPlural(String crdPlural) {
        this.crdPlural = crdPlural;
    }

    // ****************************************
    // Copy
    // ****************************************

    public KubernetesConfiguration copy() {
        try {
            return (KubernetesConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

    @Override
    public String toString() {
        return "KubernetesConfiguration [masterUrl=" + masterUrl + ", category=" + category + ", kubernetesClient="
               + kubernetesClient + ", username=" + username + ", password="
               + mask(password) + ", operation=" + operation + ", apiVersion=" + apiVersion + ", caCertData="
               + mask(caCertData)
               + ", caCertFile=" + caCertFile + ", clientCertData="
               + mask(clientCertData) + ", clientCertFile=" + clientCertFile + ", clientKeyAlgo=" + clientKeyAlgo
               + ", clientKeyData="
               + mask(clientKeyData) + ", clientKeyFile="
               + clientKeyFile + ", clientKeyPassphrase=" + mask(clientKeyPassphrase) + ", oauthToken="
               + mask(oauthToken) + ", trustCerts="
               + trustCerts + ", namespace=" + namespace
               + ", labelKey=" + labelKey + ", labelValue=" + labelValue + ", resourceName=" + resourceName + ", portName="
               + portName + ", dnsDomain=" + dnsDomain + ", poolSize="
               + poolSize + ", connectionTimeout=" + connectionTimeout + "]";
    }

    /**
     * Masks a credential so that logging or a JMX attribute of this configuration cannot leak it. {@code xxxxxx} is the
     * mask Camel uses when it sanitizes a URI, and whether the value was set at all is still visible.
     */
    private static String mask(Object secret) {
        return secret != null ? "xxxxxx" : "null";
    }

}
