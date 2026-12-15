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

import java.io.Closeable;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;

import org.apache.camel.CamelContext;
import org.apache.camel.spi.ExecutorServiceManager;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.concurrent.ConcurrentTaskScheduler;
import org.springframework.vault.authentication.AppRoleAuthentication;
import org.springframework.vault.authentication.AppRoleAuthenticationOptions;
import org.springframework.vault.authentication.AppRoleAuthenticationOptions.RoleId;
import org.springframework.vault.authentication.AppRoleAuthenticationOptions.SecretId;
import org.springframework.vault.authentication.AzureMsiAuthentication;
import org.springframework.vault.authentication.AzureMsiAuthenticationOptions;
import org.springframework.vault.authentication.ClientAuthentication;
import org.springframework.vault.authentication.ClientCertificateAuthentication;
import org.springframework.vault.authentication.ClientCertificateAuthenticationOptions;
import org.springframework.vault.authentication.GcpComputeAuthentication;
import org.springframework.vault.authentication.GcpComputeAuthenticationOptions;
import org.springframework.vault.authentication.JwtAuthentication;
import org.springframework.vault.authentication.JwtAuthenticationOptions;
import org.springframework.vault.authentication.KubernetesAuthentication;
import org.springframework.vault.authentication.KubernetesAuthenticationOptions;
import org.springframework.vault.authentication.KubernetesServiceAccountTokenFile;
import org.springframework.vault.authentication.LifecycleAwareSessionManager;
import org.springframework.vault.authentication.ResourceCredentialSupplier;
import org.springframework.vault.authentication.TokenAuthentication;
import org.springframework.vault.client.VaultClient;
import org.springframework.vault.client.VaultEndpoint;
import org.springframework.vault.core.VaultTemplate;
import org.springframework.vault.support.ClientOptions;
import org.springframework.web.client.RestClient;

/**
 * A client of HashiCorp Vault that logs in as its {@link HashicorpVaultClientSettings} say, and keeps its token valid:
 * it renews the token before the token expires, and logs in again when the token can no longer be renewed. Closing the
 * client stops the renewal and revokes the token it logged in with. A token given for the token login is renewed too,
 * but never revoked.
 * <p/>
 * The endpoint, the properties function and the secret refresh task each create their client with
 * {@link #create(CamelContext, Object, HashicorpVaultClientSettings)}, and close it when they stop. Code that runs
 * before there is a CamelContext, such as the early resolution of properties of Camel on Spring Boot, creates a client
 * for a short use with {@link #create(HashicorpVaultClientSettings)}, which logs in once and does not renew a given
 * token.
 */
public final class HashicorpVaultClient implements Closeable {

    private static final Logger LOG = LoggerFactory.getLogger(HashicorpVaultClient.class);

    // a class of the AWS SDK that the aws-iam login needs
    private static final String AWS_SDK_CLASS = "software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider";
    // a class of the Google Cloud IAM Credentials library that the gcp-iam login needs
    private static final String GCP_IAM_CLASS = "com.google.cloud.iam.credentials.v1.IamCredentialsClient";
    // the gcp-iam login, created by name: this class must not refer to it, nor to anything of the Google library
    private static final String GCP_IAM_LOGIN = "org.apache.camel.component.hashicorp.vault.HashicorpVaultGcpIam";
    private static final String GCP_IAM_MISSING = "The gcp-iam login needs the Google Cloud IAM Credentials library: add"
                                                  + " the com.google.cloud:google-cloud-iamcredentials dependency";
    // the resource of the Azure login in the documentation of HashiCorp Vault
    static final String DEFAULT_AZURE_RESOURCE = "https://management.azure.com/";
    private static final String RENEWAL_THREAD = "HashicorpVaultTokenRenewal";
    private static final String AZURE_IDENTITY_TOKEN_URI
            = "http://169.254.169.254/metadata/identity/oauth2/token?api-version=2018-02-01";

    private final VaultTemplate vaultTemplate;
    private final LifecycleAwareSessionManager sessionManager;
    // stops the thread that renews the token
    private final Runnable stopRenewal;
    // what the login holds, such as the credentials provider of the AWS SDK, closed with the client
    private final List<AutoCloseable> resources;

    private HashicorpVaultClient(VaultTemplate vaultTemplate, LifecycleAwareSessionManager sessionManager,
                                 Runnable stopRenewal, List<AutoCloseable> resources) {
        this.vaultTemplate = vaultTemplate;
        this.sessionManager = sessionManager;
        this.stopRenewal = stopRenewal;
        this.resources = resources;
    }

    /**
     * Creates a client. It logs in at its first request to Vault.
     *
     * @param  camelContext             the context, whose executor service manager runs the renewal of the token
     * @param  source                   the owner of the client, which names the thread that renews the token
     * @param  settings                 where Vault is and how to log in to it
     * @return                          the client, to close when it is no longer used
     * @throws IllegalArgumentException when the settings are incomplete or not valid
     */
    public static HashicorpVaultClient create(CamelContext camelContext, Object source, HashicorpVaultClientSettings settings) {
        ExecutorServiceManager executorServiceManager = camelContext.getExecutorServiceManager();
        return create(camelContext, settings, false,
                () -> executorServiceManager.newSingleThreadScheduledExecutor(source, RENEWAL_THREAD),
                executorServiceManager::shutdownNow);
    }

    /**
     * Creates a client without a CamelContext, for a short use such as resolving properties before the context exists.
     * It logs in once, at its first request to Vault: when the login fails, the following requests fail with the same
     * error rather than log in again, since every failed login counts towards the user lockout of Vault (for AppRole).
     * A token given for the token login is used as it is, without looking it up, so it is not renewed. The token of the
     * other logins is renewed on a daemon thread of the client, which closing the client stops.
     *
     * @param  settings                 where Vault is and how to log in to it
     * @return                          the client, to close when it is no longer used
     * @throws IllegalArgumentException when the settings are incomplete or not valid
     * @since                           4.24
     */
    public static HashicorpVaultClient create(HashicorpVaultClientSettings settings) {
        return create(null, settings, true, () -> Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "Camel " + RENEWAL_THREAD);
            // the renewal does not keep the JVM running
            thread.setDaemon(true);
            return thread;
        }), ScheduledExecutorService::shutdownNow);
    }

    /**
     * @param camelContext the context that creates the TLS context of the sslContextParameters of the settings, null
     *                     for a client without a CamelContext
     * @param shortUse     whether the client is for a short use: it then logs in once, and uses a given token without
     *                     looking it up
     */
    private static HashicorpVaultClient create(
            CamelContext camelContext, HashicorpVaultClientSettings settings, boolean shortUse,
            Supplier<ScheduledExecutorService> renewals, Consumer<ScheduledExecutorService> shutdown) {
        validate(settings);
        VaultEndpoint endpoint = new VaultEndpoint();
        endpoint.setHost(settings.getHost());
        endpoint.setPort(Integer.parseInt(settings.getPort()));
        endpoint.setScheme(settings.getScheme());

        SimpleClientHttpRequestFactory requestFactory = requestFactory(socketFactories(settings, camelContext));
        VaultClient client = vaultClient(endpoint, requestFactory, null);
        // on HashiCorp Cloud the login methods are in the namespace, while Camel reads the secrets with the namespace in
        // their path: so only the login, and the renewal and revocation of its token, are sent to the namespace
        String namespace = settings.getCloudNamespace();
        VaultClient loginClient = namespace != null ? vaultClient(endpoint, requestFactory, namespace) : client;
        List<AutoCloseable> resources = new ArrayList<>();
        ClientAuthentication authentication;
        try {
            authentication = createAuthentication(settings, loginClient, resources::add);
        } catch (RuntimeException e) {
            close(resources);
            throw e;
        }
        if (shortUse) {
            authentication = loginOnce(authentication);
        }

        ScheduledExecutorService renewal = renewals.get();
        try {
            LifecycleAwareSessionManager sessionManager
                    = new LifecycleAwareSessionManager(authentication, new ConcurrentTaskScheduler(renewal), loginClient);
            if (shortUse) {
                // looking up a given token would be one more request, which also uses up one of its uses
                sessionManager.setTokenSelfLookupEnabled(false);
            }
            return new HashicorpVaultClient(
                    new VaultTemplate(client, sessionManager), sessionManager, () -> shutdown.accept(renewal), resources);
        } catch (RuntimeException e) {
            // nothing is scheduled on the executor yet, so there is nothing to wait for
            shutdown.accept(renewal);
            close(resources);
            throw e;
        }
    }

    /**
     * Checks that the settings have what their login needs.
     *
     * @throws IllegalArgumentException when the settings are incomplete or not valid
     */
    public static void validate(HashicorpVaultClientSettings settings) {
        if (ObjectHelper.isEmpty(settings.getHost()) || ObjectHelper.isEmpty(settings.getPort())
                || ObjectHelper.isEmpty(settings.getScheme())) {
            throw new IllegalArgumentException("The host, port and scheme of HashiCorp Vault must be set");
        }
        try {
            Integer.parseInt(settings.getPort());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("The port of HashiCorp Vault must be a number: " + settings.getPort(), e);
        }
        if (settings.getSslContextParameters() != null
                && (ObjectHelper.isNotEmpty(settings.getTrustStore()) || ObjectHelper.isNotEmpty(settings.getKeyStore()))) {
            throw new IllegalArgumentException(
                    "The TLS connection to HashiCorp Vault takes either sslContextParameters, or trustStore and keyStore,"
                                               + " not both");
        }
        switch (HashicorpVaultAuthentication.of(settings.getAuthentication())) {
            case TOKEN -> {
                if (ObjectHelper.isEmpty(settings.getToken())) {
                    throw new IllegalArgumentException("The token login needs a token");
                }
            }
            case APPROLE -> {
                if (ObjectHelper.isEmpty(settings.getRoleId()) || ObjectHelper.isEmpty(settings.getSecretId())) {
                    throw new IllegalArgumentException("The approle login needs a role ID and a secret ID");
                }
            }
            case KUBERNETES -> {
                validateRole(settings, "kubernetes");
                validateJwt(settings, "kubernetes");
            }
            case JWT -> {
                if (ObjectHelper.isEmpty(settings.getJwt()) && ObjectHelper.isEmpty(settings.getJwtFile())) {
                    throw new IllegalArgumentException("The jwt login needs a JWT, or a file to read it from");
                }
                validateJwt(settings, "jwt");
            }
            case CERT -> {
                if (ObjectHelper.isEmpty(settings.getKeyStore()) && (settings.getSslContextParameters() == null
                        || settings.getSslContextParameters().getKeyManagers() == null)) {
                    throw new IllegalArgumentException(
                            "The cert login needs the client certificate: a key store, or sslContextParameters with key"
                                                       + " managers");
                }
                if (!"https".equalsIgnoreCase(settings.getScheme())) {
                    // the client certificate is presented in the TLS handshake
                    throw new IllegalArgumentException("The cert login needs the https scheme");
                }
            }
            case AWS_IAM -> {
                // no role: Vault takes the role named as the IAM principal
                if (ObjectHelper.loadClass(AWS_SDK_CLASS, HashicorpVaultClient.class.getClassLoader()) == null) {
                    throw new IllegalArgumentException(
                            "The aws-iam login needs the AWS SDK: add the software.amazon.awssdk:auth dependency");
                }
                HashicorpVaultAwsIam.validate();
            }
            case AZURE_MSI -> validateRole(settings, "azure-msi");
            case GCP_GCE -> validateRole(settings, "gcp-gce");
            case GCP_IAM -> {
                validateRole(settings, "gcp-iam");
                if (ObjectHelper.loadClass(GCP_IAM_CLASS, HashicorpVaultClient.class.getClassLoader()) == null) {
                    throw new IllegalArgumentException(GCP_IAM_MISSING);
                }
            }
            default -> throw new IllegalStateException("Unexpected login: " + settings.getAuthentication());
        }
    }

    private static void validateRole(HashicorpVaultClientSettings settings, String login) {
        if (ObjectHelper.isEmpty(settings.getRole())) {
            throw new IllegalArgumentException("The " + login + " login needs a role");
        }
    }

    private static void validateJwt(HashicorpVaultClientSettings settings, String login) {
        if (ObjectHelper.isNotEmpty(settings.getJwt()) && ObjectHelper.isNotEmpty(settings.getJwtFile())) {
            throw new IllegalArgumentException(
                    "The " + login + " login takes a JWT or a file to read it from, not both");
        }
    }

    /**
     * The login, which is not tried again once it failed: the failure is thrown again for the following logins.
     */
    static ClientAuthentication loginOnce(ClientAuthentication authentication) {
        AtomicReference<RuntimeException> failure = new AtomicReference<>();
        return () -> {
            RuntimeException failed = failure.get();
            if (failed != null) {
                throw failed;
            }
            try {
                return authentication.login();
            } catch (RuntimeException e) {
                failure.compareAndSet(null, e);
                throw e;
            }
        };
    }

    /**
     * The login of the settings, which logs in with the given client.
     *
     * @param closeOnStop takes what the login holds, to close with the client
     */
    static ClientAuthentication createAuthentication(
            HashicorpVaultClientSettings settings, VaultClient loginClient, Consumer<AutoCloseable> closeOnStop) {
        return switch (HashicorpVaultAuthentication.of(settings.getAuthentication())) {
            case TOKEN -> new TokenAuthentication(settings.getToken());
            case APPROLE -> new AppRoleAuthentication(appRoleOptions(settings), loginClient);
            case KUBERNETES -> new KubernetesAuthentication(kubernetesOptions(settings), loginClient);
            case JWT -> new JwtAuthentication(jwtOptions(settings), loginClient);
            case CERT -> new ClientCertificateAuthentication(certOptions(settings), loginClient);
            // in a class of its own, as it needs the AWS SDK, an optional dependency
            case AWS_IAM -> HashicorpVaultAwsIam.authentication(settings, loginClient, closeOnStop);
            case AZURE_MSI -> new AzureMsiAuthentication(azureMsiOptions(settings), loginClient, metadataClient());
            case GCP_GCE -> new GcpComputeAuthentication(gcpComputeOptions(settings), loginClient, metadataClient());
            // created by name, as it needs the Google Cloud IAM Credentials library, an optional dependency
            case GCP_IAM -> gcpIamLogin().authentication(settings, loginClient);
        };
    }

    /**
     * The gcp-iam login, created by name
     *
     * @throws IllegalArgumentException when the Google Cloud IAM Credentials library is missing
     */
    private static HashicorpVaultLogin gcpIamLogin() {
        try {
            // from the loader of this class, as the login must implement its HashicorpVaultLogin; and not with
            // Class.forName of a constant, which a native image would resolve at build time
            Class<?> type = HashicorpVaultClient.class.getClassLoader().loadClass(GCP_IAM_LOGIN);
            return (HashicorpVaultLogin) type.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IllegalArgumentException(GCP_IAM_MISSING, e);
        }
    }

    static AppRoleAuthenticationOptions appRoleOptions(HashicorpVaultClientSettings settings) {
        AppRoleAuthenticationOptions.AppRoleAuthenticationOptionsBuilder builder = AppRoleAuthenticationOptions.builder()
                .roleId(RoleId.provided(settings.getRoleId()))
                .secretId(SecretId.provided(settings.getSecretId()));
        if (ObjectHelper.isNotEmpty(settings.getAuthMountPath())) {
            builder.path(settings.getAuthMountPath());
        }
        return builder.build();
    }

    static KubernetesAuthenticationOptions kubernetesOptions(HashicorpVaultClientSettings settings) {
        String file = ObjectHelper.isNotEmpty(settings.getJwtFile())
                ? settings.getJwtFile() : KubernetesServiceAccountTokenFile.DEFAULT_KUBERNETES_SERVICE_ACCOUNT_TOKEN_FILE;
        KubernetesAuthenticationOptions.KubernetesAuthenticationOptionsBuilder builder
                = KubernetesAuthenticationOptions.builder()
                        .role(settings.getRole())
                        .jwtSupplier(jwtSupplier(settings.getJwt(), file));
        if (ObjectHelper.isNotEmpty(settings.getAuthMountPath())) {
            builder.path(settings.getAuthMountPath());
        }
        return builder.build();
    }

    static JwtAuthenticationOptions jwtOptions(HashicorpVaultClientSettings settings) {
        JwtAuthenticationOptions.JwtAuthenticationOptionsBuilder builder = JwtAuthenticationOptions.builder()
                .jwtSupplier(jwtSupplier(settings.getJwt(), settings.getJwtFile()));
        if (ObjectHelper.isNotEmpty(settings.getRole())) {
            builder.role(settings.getRole());
        }
        if (ObjectHelper.isNotEmpty(settings.getAuthMountPath())) {
            builder.path(settings.getAuthMountPath());
        }
        return builder.build();
    }

    static ClientCertificateAuthenticationOptions certOptions(HashicorpVaultClientSettings settings) {
        ClientCertificateAuthenticationOptions.ClientCertificateAuthenticationOptionsBuilder builder
                = ClientCertificateAuthenticationOptions.builder();
        if (ObjectHelper.isNotEmpty(settings.getRole())) {
            builder.role(settings.getRole());
        }
        if (ObjectHelper.isNotEmpty(settings.getAuthMountPath())) {
            builder.path(settings.getAuthMountPath());
        }
        return builder.build();
    }

    static AzureMsiAuthenticationOptions azureMsiOptions(HashicorpVaultClientSettings settings) {
        String resource = ObjectHelper.isNotEmpty(settings.getAzureResource())
                ? settings.getAzureResource() : DEFAULT_AZURE_RESOURCE;
        // the managed identity token for the resource of the Azure login of Vault, of the user-assigned identity when set
        StringBuilder tokenUri = new StringBuilder(AZURE_IDENTITY_TOKEN_URI)
                .append("&resource=").append(URLEncoder.encode(resource, StandardCharsets.UTF_8));
        if (ObjectHelper.isNotEmpty(settings.getAzureClientId())) {
            tokenUri.append("&client_id=").append(URLEncoder.encode(settings.getAzureClientId(), StandardCharsets.UTF_8));
        }
        AzureMsiAuthenticationOptions.AzureMsiAuthenticationOptionsBuilder builder = AzureMsiAuthenticationOptions.builder()
                .role(settings.getRole())
                .identityTokenServiceUri(URI.create(tokenUri.toString()));
        if (ObjectHelper.isNotEmpty(settings.getAuthMountPath())) {
            builder.path(settings.getAuthMountPath());
        }
        return builder.build();
    }

    static GcpComputeAuthenticationOptions gcpComputeOptions(HashicorpVaultClientSettings settings) {
        GcpComputeAuthenticationOptions.GcpComputeAuthenticationOptionsBuilder builder
                = GcpComputeAuthenticationOptions.builder().role(settings.getRole());
        if (ObjectHelper.isNotEmpty(settings.getAuthMountPath())) {
            builder.path(settings.getAuthMountPath());
        }
        return builder.build();
    }

    /**
     * The HTTP client of the metadata service of the cloud (Azure instance metadata, Google Compute Engine metadata),
     * which is reached directly, never through a proxy, as the clouds require.
     */
    private static RestClient metadataClient() {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setProxy(Proxy.NO_PROXY);
        ClientOptions options = new ClientOptions();
        requestFactory.setConnectTimeout(options.getConnectionTimeout());
        requestFactory.setReadTimeout(options.getReadTimeout());
        return RestClient.builder().requestFactory(requestFactory).build();
    }

    /**
     * The JWT given, else the JWT in the file, read at every login, so that a token replaced in the file (such as a
     * projected service account token) is picked up.
     *
     * @throws IllegalArgumentException when the file does not exist
     */
    private static Supplier<String> jwtSupplier(String jwt, String file) {
        if (ObjectHelper.isNotEmpty(jwt)) {
            return () -> jwt;
        }
        ResourceCredentialSupplier content = new ResourceCredentialSupplier(file);
        // a JWT has no whitespace, while a file often ends with a line break
        return () -> content.get().trim();
    }

    /**
     * The TLS socket factories of the settings: of their sslContextParameters, created once, or of their trust store
     * and key store, read again when one of their files changes; null when none is set, for the TLS of the JVM
     */
    private static Supplier<SSLSocketFactory> socketFactories(
            HashicorpVaultClientSettings settings, CamelContext camelContext) {
        if (settings.getSslContextParameters() != null) {
            SSLSocketFactory socketFactory = HashicorpVaultTls.sslContext(settings, camelContext).getSocketFactory();
            return () -> socketFactory;
        }
        return HashicorpVaultTlsStores.of(settings);
    }

    /**
     * The HTTP client that Spring Vault uses for a VaultTemplate of an endpoint, with the timeouts it applies by
     * default, so that no request to Vault (such as the revocation of the token on stop) waits forever, and with the
     * TLS context of sslContextParameters, or of the trust store and key store, when set.
     *
     * @param socketFactories the TLS socket factories, or null for the TLS of the JVM
     */
    private static SimpleClientHttpRequestFactory requestFactory(Supplier<SSLSocketFactory> socketFactories) {
        SimpleClientHttpRequestFactory requestFactory;
        if (socketFactories == null) {
            requestFactory = new SimpleClientHttpRequestFactory();
        } else {
            requestFactory = new SimpleClientHttpRequestFactory() {
                @Override
                protected void prepareConnection(HttpURLConnection connection, String httpMethod) throws IOException {
                    super.prepareConnection(connection, httpMethod);
                    if (connection instanceof HttpsURLConnection https) {
                        // the same socket factory for all connections, which the JDK keeps alive and reuses, until the
                        // files of the stores change: the next connection is then a new one, with the new stores
                        https.setSSLSocketFactory(socketFactories.get());
                    }
                }
            };
        }
        ClientOptions options = new ClientOptions();
        requestFactory.setConnectTimeout(options.getConnectionTimeout());
        requestFactory.setReadTimeout(options.getReadTimeout());
        return requestFactory;
    }

    private static VaultClient vaultClient(
            VaultEndpoint endpoint, SimpleClientHttpRequestFactory requestFactory, String namespace) {
        VaultClient.Builder builder = VaultClient.builder().endpoint(endpoint).requestFactory(requestFactory);
        if (namespace != null) {
            builder.defaultNamespace(namespace);
        }
        return builder.build();
    }

    /**
     * The template to access Vault with, which logs in and renews its token as needed
     */
    public VaultTemplate getVaultTemplate() {
        return vaultTemplate;
    }

    /**
     * Stops renewing the token, and revokes the token of the login (but not a token given for the token login).
     */
    @Override
    public void close() {
        try {
            stopRenewal.run();
        } finally {
            try {
                sessionManager.destroy();
            } finally {
                close(resources);
            }
        }
    }

    private static void close(List<AutoCloseable> resources) {
        for (AutoCloseable resource : resources) {
            try {
                resource.close();
            } catch (Exception e) {
                LOG.debug("Error closing {} of the HashiCorp Vault login. This exception is ignored.", resource, e);
            }
        }
    }
}
