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

package org.apache.camel.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SensitiveUtilsTest {

    @Test
    void testContainsSensitive() {
        assertThat(SensitiveUtils.containsSensitive("accessKey")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("accesstoken")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("authorizationtoken")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("clientsecret")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("passphrase")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("DB_PASSWORD")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("app.apiSecret")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("password")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("sasljaasconfig")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("sasl-jaas-config")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("saslJaasConfig")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("sastoken")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("sasToken")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("sas-token")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("secret")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("secretkey")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("secret-key")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("secretKey")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("secret-Key")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("access-key")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("accessKey")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("access-Key")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("client-secret")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("authorization-token")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("foo.bar.accessKey")).isTrue();
        // the login secrets of camel.vault.hashicorp
        assertThat(SensitiveUtils.containsSensitive("camel.vault.hashicorp.token")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("camel.vault.hashicorp.roleId")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("camel.vault.hashicorp.secretId")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("camel.vault.hashicorp.jwt")).isTrue();
        // the password of the private key that the pgp data format signs with
        assertThat(SensitiveUtils.containsSensitive("signaturePassword")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("camel.dataformat.pgp.signaturePassword")).isTrue();

        assertThat(SensitiveUtils.containsSensitive("foo.bar.accessKey.")).isFalse();
        assertThat(SensitiveUtils.containsSensitive("foo")).isFalse();
        assertThat(SensitiveUtils.containsSensitive("bar")).isFalse();
    }

    @Test
    void testIsSensitiveHeader() {
        // matches a sensitive configuration key as a whole
        assertThat(SensitiveUtils.isSensitiveHeader("Authorization")).isTrue();

        // vendor headers whose name ends in a word that marks a credential
        // AWS
        assertThat(SensitiveUtils.isSensitiveHeader("X-Api-Key")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("X-Auth-Token")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("X-Amz-Security-Token")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("X-Amz-Server-Side-Encryption-Customer-Key")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("X-Amz-Copy-Source-Server-Side-Encryption-Customer-Key")).isTrue();
        // Azure
        assertThat(SensitiveUtils.isSensitiveHeader("Ocp-Apim-Subscription-Key")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("X-Functions-Key")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("X-Ms-Encryption-Key")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("X-Ms-Copy-Source-Authorization")).isTrue();
        // Google
        assertThat(SensitiveUtils.isSensitiveHeader("X-Goog-Api-Key")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("X-Goog-Encryption-Key")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("X-Serverless-Authorization")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("X-Forwarded-Authorization")).isTrue();
        // HashiCorp
        assertThat(SensitiveUtils.isSensitiveHeader("X-Vault-Token")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("X-Consul-Token")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("X-Nomad-Token")).isTrue();
        // others
        assertThat(SensitiveUtils.isSensitiveHeader("Private-Token")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("Job-Token")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("X-Shopify-Access-Token")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("X-RapidAPI-Key")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("DD-API-KEY")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("DD-APPLICATION-KEY")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("X-Sentry-Auth")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("X-Registry-Auth")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("Proxy-Authorization")).isTrue();
        // case does not matter
        assertThat(SensitiveUtils.isSensitiveHeader("x-amz-security-token")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("X-AMZ-SECURITY-TOKEN")).isTrue();

        // credential headers that the rule misses are listed explicitly
        assertThat(SensitiveUtils.isSensitiveHeader("Cookie")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("Set-Cookie")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("X-Goog-Iap-Jwt-Assertion")).isTrue();
        assertThat(SensitiveUtils.isSensitiveHeader("X-Honeycomb-Team")).isTrue();

        // a well-known header that ends in such a word but carries no secret
        assertThat(SensitiveUtils.isSensitiveHeader("Idempotency-Key")).isFalse();
        assertThat(SensitiveUtils.isSensitiveHeader("Access-Control-Allow-Credentials")).isFalse();
        assertThat(SensitiveUtils.isSensitiveHeader("Sec-WebSocket-Key")).isFalse();

        // ordinary headers
        assertThat(SensitiveUtils.isSensitiveHeader("Content-Type")).isFalse();
        assertThat(SensitiveUtils.isSensitiveHeader("X-Trace")).isFalse();
        assertThat(SensitiveUtils.isSensitiveHeader("Accept")).isFalse();
        assertThat(SensitiveUtils.isSensitiveHeader("User-Agent")).isFalse();
        assertThat(SensitiveUtils.isSensitiveHeader("WWW-Authenticate")).isFalse();
        assertThat(SensitiveUtils.isSensitiveHeader(null)).isFalse();
        assertThat(SensitiveUtils.isSensitiveHeader("")).isFalse();
    }

    @Test
    void maskUserInfoCredentialsKeepsAUserWithoutPassword() {
        assertThat(SensitiveUtils.maskUserInfoCredentials("see https://joe@host/x", "xxxxx"))
                .isEqualTo("see https://joe@host/x");
    }

    @Test
    void uriKeysAreOnlySensitiveInAUri() {
        assertThat(SensitiveUtils.isSensitiveUriKey("pass", false)).isTrue();
        assertThat(SensitiveUtils.isSensitiveUriKey("bypass", false)).isFalse();
        assertThat(SensitiveUtils.containsSensitive("camel.beans.foo.pass")).isFalse();
        assertThat(SensitiveUtils.getSensitiveKeys()).doesNotContain("pass", "sig");
    }

    @Test
    void serverAndVaultSecretOptionsAreSensitive() {
        assertThat(SensitiveUtils.containsSensitive("camel.server.jwtKeystorePassword")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("camel.management.jwtKeystorePassword")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("camel.vault.azure.eventhubConnectionString")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("camel.vault.azure.tenantId")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("camel.vault.gcp.serviceAccountKey")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("camel.vault.ibm.eventStreamUsername")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("camel.vault.ibm.eventStreamPassword")).isTrue();
        // dash case
        assertThat(SensitiveUtils.containsSensitive("camel.vault.azure.tenant-id")).isTrue();
        assertThat(SensitiveUtils.containsSensitive("camel.server.jwt-keystore-password")).isTrue();
        // as loaded from the environment variable CAMEL_VAULT_GCP_SERVICEACCOUNTKEY
        assertThat(SensitiveUtils.containsSensitive("camel.vault.gcp.serviceaccountkey")).isTrue();
    }

    @Test
    void componentOptionsWithTheNameOfASecretMainOptionAreNotSensitive() {
        // serviceAccountKey and tenantId are secret as camel.vault options only, and not as component options
        assertThat(SensitiveUtils.containsSensitive("camel.component.google-pubsub.serviceAccountKey")).isFalse();
        assertThat(SensitiveUtils.containsSensitive("camel.component.azure-storage-datalake.tenantId")).isFalse();
        assertThat(SensitiveUtils.containsSensitive("serviceAccountKey")).isFalse();
        assertThat(SensitiveUtils.containsSensitive("tenantId")).isFalse();
        assertThat(SensitiveUtils.containsSensitive("jwtKeystorePassword")).isFalse();
        assertThat(SensitiveUtils.containsSensitive("camel.vault.azure.tenantId.foo")).isFalse();
        // and an endpoint uri parameter with such a name is not masked
        assertThat(URISupport.sanitizeUri("azure-storage-datalake:myaccount?tenantId=mytenant&accountKey=mykey"))
                .isEqualTo("azure-storage-datalake:myaccount?tenantId=mytenant&accountKey=xxxxxx");
    }

    @Test
    void maskUserInfoCredentialsMasksPasswordInCommonSchemes() {
        assertThat(SensitiveUtils.maskUserInfoCredentials("mongodb://user:pass@host:27017/db", "xxxxx"))
                .isEqualTo("mongodb://user:xxxxx@host:27017/db");
        assertThat(SensitiveUtils.maskUserInfoCredentials("mongodb+srv://user:p%40ss@cluster/db", "xxxxx"))
                .isEqualTo("mongodb+srv://user:xxxxx@cluster/db");
        assertThat(SensitiveUtils.maskUserInfoCredentials("amqp://admin:secret@broker:5672/vhost", "xxxxx"))
                .isEqualTo("amqp://admin:xxxxx@broker:5672/vhost");
        assertThat(SensitiveUtils.maskUserInfoCredentials("redis://default:s3cret@redis:6379/0", "xxxxx"))
                .isEqualTo("redis://default:xxxxx@redis:6379/0");
        assertThat(SensitiveUtils.maskUserInfoCredentials("jdbc:mysql://dbuser:dbpass@localhost:3306/app", "xxxxx"))
                .isEqualTo("jdbc:mysql://dbuser:xxxxx@localhost:3306/app");
        assertThat(SensitiveUtils.maskUserInfoCredentials("sftp://USERNAME:PASSWORD@sftp.server.test", "xxxxx"))
                .isEqualTo("sftp://USERNAME:xxxxx@sftp.server.test");
        // Redis / some brokers allow empty username with password-only userinfo
        assertThat(SensitiveUtils.maskUserInfoCredentials("redis://:s3cret@redis:6379/0", "xxxxx"))
                .isEqualTo("redis://:xxxxx@redis:6379/0");
        assertThat(SensitiveUtils.maskUserInfoCredentials("http://user:pass:word@host/path", "xxxxx"))
                .isEqualTo("http://user:xxxxx@host/path");
    }

    @Test
    void maskValueShapeHelpersSkipRegexWhenMarkersAbsent() {
        assertThat(SensitiveUtils.maskUserInfoCredentials("Hello World", "xxxxx")).isEqualTo("Hello World");
        assertThat(SensitiveUtils.maskPemPrivateKeyBlocks("plain log line", "xxxxx")).isEqualTo("plain log line");
        assertThat(SensitiveUtils.maskSensitiveValueShapes("Hello World", "xxxxx")).isEqualTo("Hello World");
    }

    @Test
    void maskUserInfoCredentialsPreservesNonCredentialUris() {
        assertThat(SensitiveUtils.maskUserInfoCredentials("https://example.com/path", "xxxxx"))
                .isEqualTo("https://example.com/path");
        assertThat(SensitiveUtils.maskUserInfoCredentials("mongodb://user@host:27017/db", "xxxxx"))
                .isEqualTo("mongodb://user@host:27017/db");
        assertThat(SensitiveUtils.maskUserInfoCredentials("mailto:user@example.com", "xxxxx"))
                .isEqualTo("mailto:user@example.com");
        assertThat(SensitiveUtils.maskUserInfoCredentials("see http://example.com/path:foo for details", "xxxxx"))
                .isEqualTo("see http://example.com/path:foo for details");
    }

    @Test
    void maskUserInfoCredentialsMasksMultipleAndEmbedded() {
        String source = "primary=mongodb://u1:p1@h1/db secondary=amqp://u2:p2@h2/v";
        assertThat(SensitiveUtils.maskUserInfoCredentials(source, "xxxxx"))
                .isEqualTo("primary=mongodb://u1:xxxxx@h1/db secondary=amqp://u2:xxxxx@h2/v");

        assertThat(SensitiveUtils.maskUserInfoCredentials(
                "{\"url\":\"mongodb://user:secret@host/db\"}", "xxxxx"))
                .isEqualTo("{\"url\":\"mongodb://user:xxxxx@host/db\"}");
    }

    @Test
    void maskUserInfoCredentialsUsesTheSameRuleAsSanitizeUri() {
        // the userinfo ends at the last @ before the path
        assertThat(SensitiveUtils.maskUserInfoCredentials("ftp://joe:p@ss@host/in", "xxxxx"))
                .isEqualTo("ftp://joe:xxxxx@host/in");
        assertThat(SensitiveUtils.maskUserInfoCredentials("ftp://joe:pa/ss@host/dir", "xxxxx"))
                .isEqualTo("ftp://joe:xxxxx@host/dir");
        // the user may contain an @, such as an email address
        assertThat(SensitiveUtils.maskUserInfoCredentials("ftp://user@corp.com:pw@host/in", "xxxxx"))
                .isEqualTo("ftp://user@corp.com:xxxxx@host/in");
        // an @ in the query is not the end of a password
        assertThat(SensitiveUtils.maskUserInfoCredentials("smtp://host:25?to=ops@example.com", "xxxxx"))
                .isEqualTo("smtp://host:25?to=ops@example.com");
        assertThat(SensitiveUtils.maskUserInfoCredentials(
                "ftp://joe:s3cr3t@ftp.example.com/in?callbackUrl=http://cb.example.com:8080/x&notify=ops@example.com", "xxxxx"))
                .isEqualTo(
                        "ftp://joe:xxxxx@ftp.example.com/in?callbackUrl=http://cb.example.com:8080/x&notify=ops@example.com");
        // in free text a whitespace ends the uri
        assertThat(SensitiveUtils.maskUserInfoCredentials("Connecting to ftp://joe:pw@host as bob@example.com", "xxxxx"))
                .isEqualTo("Connecting to ftp://joe:xxxxx@host as bob@example.com");
        assertThat(SensitiveUtils.maskUserInfoCredentials("see http://host:8080/x for bob@example.com", "xxxxx"))
                .isEqualTo("see http://host:8080/x for bob@example.com");
    }

    @Test
    void maskUserInfoCredentialsHandlesNullEmptyAndSpecialMask() {
        assertThat(SensitiveUtils.maskUserInfoCredentials(null, "xxxxx")).isNull();
        assertThat(SensitiveUtils.maskUserInfoCredentials("", "xxxxx")).isEmpty();
        assertThat(SensitiveUtils.maskUserInfoCredentials("mongodb://u:p@h/db", null))
                .isEqualTo("mongodb://u:p@h/db");
        assertThat(SensitiveUtils.maskUserInfoCredentials("mongodb://u:p@h/db", "hide$me"))
                .isEqualTo("mongodb://u:hide$me@h/db");
    }

    @Test
    void maskPemPrivateKeyBlocksMasksBodiesAndKeepsMarkers() {
        String rsa = """
                -----BEGIN RSA PRIVATE KEY-----
                MIIEowIBAAKCAQEA0Z3VS5JJcds3xfn/ygWyF6PZFEw4N8AQ
                -----END RSA PRIVATE KEY-----
                """;
        assertThat(SensitiveUtils.maskPemPrivateKeyBlocks(rsa, "xxxxx"))
                .isEqualTo("""
                        -----BEGIN RSA PRIVATE KEY-----
                        xxxxx
                        -----END RSA PRIVATE KEY-----
                        """);

        String pkcs8 = """
                -----BEGIN PRIVATE KEY-----
                MGACAQAwBQYDK2VwBCIEIJ+keyMaterialHere
                -----END PRIVATE KEY-----
                """;
        assertThat(SensitiveUtils.maskPemPrivateKeyBlocks(pkcs8, "xxxxx"))
                .contains("-----BEGIN PRIVATE KEY-----")
                .contains("xxxxx")
                .contains("-----END PRIVATE KEY-----")
                .doesNotContain("keyMaterialHere");

        String ec = """
                -----BEGIN EC PRIVATE KEY-----
                MHQCAQEEISecretEcMaterial
                -----END EC PRIVATE KEY-----
                """;
        assertThat(SensitiveUtils.maskPemPrivateKeyBlocks(ec, "xxxxx")).doesNotContain("SecretEcMaterial");

        String encrypted = """
                -----BEGIN ENCRYPTED PRIVATE KEY-----
                encrypted-key-material
                -----END ENCRYPTED PRIVATE KEY-----
                """;
        assertThat(SensitiveUtils.maskPemPrivateKeyBlocks(encrypted, "xxxxx"))
                .doesNotContain("encrypted-key-material")
                .contains("-----BEGIN ENCRYPTED PRIVATE KEY-----")
                .contains("xxxxx");
    }

    @Test
    void maskPemPrivateKeyBlocksLeavesPublicMaterialAlone() {
        String certificate = """
                -----BEGIN CERTIFICATE-----
                MIIDXTCCAkWgAwIBAgIJAKHBj
                -----END CERTIFICATE-----
                """;
        assertThat(SensitiveUtils.maskPemPrivateKeyBlocks(certificate, "xxxxx")).isEqualTo(certificate);

        String publicKey = """
                -----BEGIN PUBLIC KEY-----
                MFwwDQYJKoZIhvcNAQEBBQADSwAwSAJBA
                -----END PUBLIC KEY-----
                """;
        assertThat(SensitiveUtils.maskPemPrivateKeyBlocks(publicKey, "xxxxx")).isEqualTo(publicKey);

        String lowerCaseHeader = """
                -----begin rsa private key-----
                secretEcMaterial
                -----end rsa private key-----
                """;
        assertThat(SensitiveUtils.maskPemPrivateKeyBlocks(lowerCaseHeader, "xxxxx")).doesNotContain("secretEcMaterial");
    }

    @Test
    void maskSensitiveValueShapesCombinesUserInfoAndPem() {
        String source = """
                uri=mongodb://user:pass@host/db
                -----BEGIN PRIVATE KEY-----
                secret-key-bytes
                -----END PRIVATE KEY-----
                """;
        String masked = SensitiveUtils.maskSensitiveValueShapes(source, "xxxxx");
        assertThat(masked)
                .contains("mongodb://user:xxxxx@host/db")
                .contains("xxxxx")
                .doesNotContain("pass@")
                .doesNotContain("secret-key-bytes");
    }
}
