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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import com.google.api.gax.grpc.GrpcTransportChannel;
import com.google.api.gax.rpc.FixedTransportChannelProvider;
import com.google.auth.oauth2.AccessToken;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.auth.oauth2.ServiceAccountCredentials;
import com.google.cloud.iam.credentials.v1.SignJwtRequest;
import com.google.cloud.iam.credentials.v1.SignJwtResponse;
import io.grpc.ManagedChannel;
import io.grpc.MethodDescriptor;
import io.grpc.Server;
import io.grpc.ServerServiceDefinition;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.protobuf.ProtoUtils;
import io.grpc.stub.ServerCalls;
import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.vault.authentication.GcpIamCredentialsAuthentication;
import org.springframework.vault.authentication.GcpIamCredentialsAuthenticationOptions;
import org.springframework.vault.client.VaultClient;
import org.springframework.vault.client.VaultEndpoint;
import org.springframework.vault.support.VaultToken;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The gcp-iam login, which signs its JWT through a fake of the IAM Credentials API in process, and logs in against a
 * fake Vault. The credentials are fake too: the tests never read the Google default chain (Application Default
 * Credentials), which could find real credentials on the machine that runs them.
 */
class HashicorpVaultGcpIamTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SERVICE_ACCOUNT = "camel@my-project.iam.gserviceaccount.com";

    @TempDir
    Path dir;

    private FakeVault vault;
    private CamelContext context;

    @BeforeEach
    void startVault() throws Exception {
        vault = new FakeVault();
        vault.on("auth/token/revoke-self", request -> FakeVault.noContent());
        context = new DefaultCamelContext();
        context.start();
    }

    @AfterEach
    void stopVault() {
        context.stop();
        vault.close();
    }

    @Test
    void logsInWithAJwtSignedForTheServiceAccountThroughTheIamCredentialsApi() throws Exception {
        vault.on("auth/gcp/login", request -> FakeVault.login("gcp-token", 3600));
        HashicorpVaultClientSettings settings = settings();
        settings.setGcpServiceAccountId(SERVICE_ACCOUNT);
        List<SignJwtRequest> signed = new CopyOnWriteArrayList<>();
        String name = InProcessServerBuilder.generateName();
        Server iam = InProcessServerBuilder.forName(name).directExecutor().addService(iamCredentials(signed)).build().start();
        ManagedChannel channel = InProcessChannelBuilder.forName(name).directExecutor().build();
        try {
            GcpIamCredentialsAuthentication login = new GcpIamCredentialsAuthentication(
                    HashicorpVaultGcpIam.options(settings, fakeCredentials()), loginClient(),
                    FixedTransportChannelProvider.create(GrpcTransportChannel.create(channel)));

            VaultToken token = login.login();

            assertEquals("gcp-token", token.getToken());
            assertEquals(Map.of("role", "camel", "jwt", "signed.jwt"), vault.requests("auth/gcp/login").get(0).json());
            assertEquals("projects/-/serviceAccounts/" + SERVICE_ACCOUNT, signed.get(0).getName());
            Map<?, ?> payload = JSON.readValue(signed.get(0).getPayload(), Map.class);
            assertEquals(SERVICE_ACCOUNT, payload.get("sub"));
            assertEquals("vault/camel", payload.get("aud"));
        } finally {
            channel.shutdownNow();
            iam.shutdownNow();
        }
    }

    @Test
    void takesTheRoleAndTheMountPath() {
        HashicorpVaultClientSettings settings = settings();
        settings.setGcpServiceAccountId(SERVICE_ACCOUNT);

        GcpIamCredentialsAuthenticationOptions options = HashicorpVaultGcpIam.options(settings, fakeCredentials());
        assertEquals("camel", options.getRole());
        assertEquals("gcp", options.getPath());

        settings.setAuthMountPath("my-gcp");
        assertEquals("my-gcp", HashicorpVaultGcpIam.options(settings, fakeCredentials()).getPath());
    }

    @Test
    void signsAsTheServiceAccountOfAServiceAccountKey() throws Exception {
        HashicorpVaultClientSettings settings = settings();
        settings.setGcpCredentialsFile(serviceAccountKey().toString());

        GoogleCredentials credentials = HashicorpVaultGcpIam.credentials(settings);
        assertInstanceOf(ServiceAccountCredentials.class, credentials);
        assertEquals(List.of(HashicorpVaultGcpIam.CLOUD_PLATFORM_SCOPE),
                List.copyOf(((ServiceAccountCredentials) credentials).getScopes()));

        GcpIamCredentialsAuthenticationOptions options = HashicorpVaultGcpIam.options(settings, credentials);
        assertEquals(SERVICE_ACCOUNT, options.getServiceAccountIdAccessor().getServiceAccountId(credentials));
    }

    @Test
    void needsTheServiceAccountUnlessTheCredentialsAreAServiceAccountKey() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> HashicorpVaultGcpIam.options(settings(), fakeCredentials()));
        assertEquals("The gcp-iam login needs gcpServiceAccountId, the service account to sign the JWT as, unless its"
                     + " credentials are a service account key",
                e.getMessage());
    }

    @Test
    void refusesCredentialsOfAnotherType() throws Exception {
        Path file = dir.resolve("user.json");
        Files.writeString(file,
                "{\"type\":\"authorized_user\",\"client_id\":\"id\",\"client_secret\":\"s\",\"refresh_token\":\"t\"}");
        HashicorpVaultClientSettings settings = settings();
        settings.setGcpCredentialsFile(file.toString());

        IllegalArgumentException e
                = assertThrows(IllegalArgumentException.class, () -> HashicorpVaultGcpIam.credentials(settings));
        assertTrue(e.getMessage().startsWith("Cannot read the Google credentials of the gcp-iam login: "), e.getMessage());
        assertTrue(e.getMessage().endsWith("is not a service account key (service_account) or an external account"
                                           + " (external_account): authorized_user"),
                e.getMessage());
    }

    @Test
    void needsARole() {
        HashicorpVaultClientSettings settings = settings();
        settings.setRole(null);

        IllegalArgumentException e
                = assertThrows(IllegalArgumentException.class, () -> HashicorpVaultClient.validate(settings));
        assertEquals("The gcp-iam login needs a role", e.getMessage());
    }

    @Test
    void createsAndClosesAClientWithoutReachingGoogle() throws Exception {
        HashicorpVaultClientSettings settings = settings();
        settings.setGcpCredentialsFile(serviceAccountKey().toString());

        // the login happens at the first request
        HashicorpVaultClient.create(context, this, settings).close();
    }

    @Test
    void createsTheLoginWithTheGoogleLibrary() throws Exception {
        HashicorpVaultClientSettings settings = settings();
        settings.setGcpCredentialsFile(serviceAccountKey().toString());

        assertInstanceOf(GcpIamCredentialsAuthentication.class,
                HashicorpVaultClient.createAuthentication(settings, loginClient(), resource -> {
                }));
    }

    private HashicorpVaultClientSettings settings() {
        HashicorpVaultClientSettings settings = new HashicorpVaultClientSettings();
        settings.setHost("localhost");
        settings.setPort(String.valueOf(vault.port()));
        settings.setScheme("http");
        settings.setAuthentication("gcp-iam");
        settings.setRole("camel");
        return settings;
    }

    private VaultClient loginClient() {
        VaultEndpoint endpoint = VaultEndpoint.create("localhost", vault.port());
        endpoint.setScheme("http");
        return VaultClient.builder().endpoint(endpoint).build();
    }

    /**
     * Credentials that are not a service account key, such as those of the workload identity of GKE
     */
    private static GoogleCredentials fakeCredentials() {
        return GoogleCredentials.create(new AccessToken("google-token", Date.from(Instant.now().plusSeconds(3600))));
    }

    /**
     * A service account key with a key made for the test
     */
    private Path serviceAccountKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        String key = "-----BEGIN PRIVATE KEY-----\n"
                     + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                             .encodeToString(generator.generateKeyPair().getPrivate().getEncoded())
                     + "\n-----END PRIVATE KEY-----\n";
        Path file = dir.resolve("key.json");
        Files.writeString(file, JSON.writeValueAsString(Map.of(
                "type", "service_account", "project_id", "my-project", "private_key_id", "key-id", "private_key", key,
                "client_email", SERVICE_ACCOUNT, "client_id", "1234567890", "token_uri",
                "https://oauth2.googleapis.com/token")));
        return file;
    }

    /**
     * A fake of the SignJwt method of the IAM Credentials API, which records the requests and signs nothing
     */
    private static ServerServiceDefinition iamCredentials(List<SignJwtRequest> requests) {
        MethodDescriptor<SignJwtRequest, SignJwtResponse> signJwt
                = MethodDescriptor.<SignJwtRequest, SignJwtResponse> newBuilder()
                        .setType(MethodDescriptor.MethodType.UNARY)
                        .setFullMethodName(
                                MethodDescriptor.generateFullMethodName("google.iam.credentials.v1.IAMCredentials", "SignJwt"))
                        .setRequestMarshaller(ProtoUtils.marshaller(SignJwtRequest.getDefaultInstance()))
                        .setResponseMarshaller(ProtoUtils.marshaller(SignJwtResponse.getDefaultInstance()))
                        .build();
        return ServerServiceDefinition.builder("google.iam.credentials.v1.IAMCredentials")
                .addMethod(signJwt, ServerCalls.asyncUnaryCall((request, response) -> {
                    requests.add(request);
                    response.onNext(SignJwtResponse.newBuilder().setKeyId("key-id").setSignedJwt("signed.jwt").build());
                    response.onCompleted();
                }))
                .build();
    }
}
