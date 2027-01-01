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
package org.apache.camel.component.cyberark.vault;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.net.ssl.SSLContext;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.cyberark.vault.client.ConjurClient;
import org.apache.camel.component.cyberark.vault.client.ConjurClientFactory;
import org.apache.camel.spi.PropertiesFunction;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.vault.CyberArkVaultConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * A {@link PropertiesFunction} that lookup the property value from CyberArk Conjur Vault service.
 * <p/>
 * The credentials to access CyberArk Conjur can be defined using environment variables:
 * <ul>
 * <li><tt>CAMEL_VAULT_CYBERARK_URL</tt></li>
 * <li><tt>CAMEL_VAULT_CYBERARK_ACCOUNT</tt></li>
 * <li><tt>CAMEL_VAULT_CYBERARK_USERNAME</tt></li>
 * <li><tt>CAMEL_VAULT_CYBERARK_PASSWORD</tt></li>
 * <li><tt>CAMEL_VAULT_CYBERARK_API_KEY</tt></li>
 * <li><tt>CAMEL_VAULT_CYBERARK_AUTH_TOKEN</tt></li>
 * </ul>
 * <p/>
 *
 * Otherwise, it is possible to specify the credentials as properties:
 *
 * <ul>
 * <li><tt>camel.vault.cyberark.url</tt></li>
 * <li><tt>camel.vault.cyberark.account</tt></li>
 * <li><tt>camel.vault.cyberark.username</tt></li>
 * <li><tt>camel.vault.cyberark.password</tt></li>
 * <li><tt>camel.vault.cyberark.apiKey</tt></li>
 * <li><tt>camel.vault.cyberark.authToken</tt></li>
 * </ul>
 * <p/>
 *
 * This implementation is to return the secret value associated with a key. The properties related to this kind of
 * Properties Function are all prefixed with <tt>cyberark:</tt>. For example asking for <tt>cyberark:db/password</tt>,
 * will return the secret value associated with the secret named db/password on CyberArk Conjur.
 *
 * Another way of retrieving a secret value is using the following notation <tt>cyberark:database#username</tt>: in this
 * case the field username of the secret database will be returned. As a fallback, the user could provide a default
 * value, which will be returned in case the secret doesn't exist or if a particular field of the secret doesn't exist.
 * For using this feature, the user could use the following notation <tt>cyberark:database#username:admin</tt>. The
 * admin value will be returned as default value, if the conditions above were all met.
 */
@org.apache.camel.spi.annotations.PropertiesFunction("cyberark")
public class CyberArkVaultPropertiesFunction extends ServiceSupport implements PropertiesFunction, CamelContextAware {

    private static final ObjectMapper MAPPER = JsonMapper.builderWithJackson2Defaults().build();

    private static final String CAMEL_CYBERARK_VAULT_URL = "CAMEL_VAULT_CYBERARK_URL";
    private static final String CAMEL_CYBERARK_VAULT_ACCOUNT = "CAMEL_VAULT_CYBERARK_ACCOUNT";
    private static final String CAMEL_CYBERARK_VAULT_USERNAME = "CAMEL_VAULT_CYBERARK_USERNAME";
    private static final String CAMEL_CYBERARK_VAULT_PASSWORD = "CAMEL_VAULT_CYBERARK_PASSWORD";
    private static final String CAMEL_CYBERARK_VAULT_API_KEY = "CAMEL_VAULT_CYBERARK_API_KEY";
    private static final String CAMEL_CYBERARK_VAULT_AUTH_TOKEN = "CAMEL_VAULT_CYBERARK_AUTH_TOKEN";

    private CamelContext camelContext;
    private ConjurClient client;

    // this function is shared and invoked concurrently
    private final Set<String> secrets = ConcurrentHashMap.newKeySet();
    // SHA-256 fingerprints only: raw secret values are never retained for refresh comparisons.
    private final Map<String, String> loadedSecretFingerprints = new ConcurrentHashMap<>();

    private String url;
    private String account;

    public CyberArkVaultPropertiesFunction() {
        super();
    }

    public CyberArkVaultPropertiesFunction(ConjurClient client) {
        super();
        this.client = client;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        String url = System.getenv(CAMEL_CYBERARK_VAULT_URL);
        String account = System.getenv(CAMEL_CYBERARK_VAULT_ACCOUNT);
        String username = System.getenv(CAMEL_CYBERARK_VAULT_USERNAME);
        String password = System.getenv(CAMEL_CYBERARK_VAULT_PASSWORD);
        String apiKey = System.getenv(CAMEL_CYBERARK_VAULT_API_KEY);
        String authToken = System.getenv(CAMEL_CYBERARK_VAULT_AUTH_TOKEN);

        if (ObjectHelper.isEmpty(url) && ObjectHelper.isEmpty(account)) {
            CyberArkVaultConfiguration cyberArkVaultConfiguration = getCamelContext().getVaultConfiguration().cyberark();
            if (ObjectHelper.isNotEmpty(cyberArkVaultConfiguration)) {
                url = cyberArkVaultConfiguration.getUrl();
                account = cyberArkVaultConfiguration.getAccount();
                username = cyberArkVaultConfiguration.getUsername();
                password = cyberArkVaultConfiguration.getPassword();
                apiKey = cyberArkVaultConfiguration.getApiKey();
                authToken = cyberArkVaultConfiguration.getAuthToken();
            }
        }

        this.url = url;
        this.account = account;

        if (ObjectHelper.isNotEmpty(url) && ObjectHelper.isNotEmpty(account)) {
            // the SSL settings are only in the vault configuration (camel.vault.cyberark.verifySsl and certificatePath)
            CyberArkVaultConfiguration sslConfiguration = getCamelContext().getVaultConfiguration().cyberark();
            SSLContext sslContext = ConjurClientFactory.createSslContext(getCamelContext(), sslConfiguration.isVerifySsl(),
                    sslConfiguration.getCertificatePath());

            // Create Conjur client based on authentication method
            if (ObjectHelper.isNotEmpty(authToken)) {
                // Use pre-authenticated token
                client = ConjurClientFactory.createWithToken(url, account, authToken, sslContext);
            } else if (ObjectHelper.isNotEmpty(apiKey)) {
                // Use API key authentication
                client = ConjurClientFactory.createWithApiKey(url, account, username, apiKey, sslContext);
            } else if (ObjectHelper.isNotEmpty(username) && ObjectHelper.isNotEmpty(password)) {
                // Use username/password authentication
                client = ConjurClientFactory.createWithCredentials(url, account, username, password, sslContext);
            } else {
                throw new RuntimeCamelException(
                        "Using the CyberArk Conjur Vault Properties Function requires authentication credentials (authToken, apiKey, or username/password)");
            }
        } else {
            throw new RuntimeCamelException(
                    "Using the CyberArk Conjur Vault Properties Function requires setting URL and account as application properties or environment variables");
        }
    }

    @Override
    protected void doStop() throws Exception {
        if (client != null) {
            try {
                client.close();
            } catch (Exception e) {
                // ignore
            }
            client = null;
        }
        secrets.clear();
        loadedSecretFingerprints.clear();
        super.doStop();
    }

    @Override
    public String getName() {
        return "cyberark";
    }

    @Override
    public boolean isSensitive() {
        // the values are secrets
        return true;
    }

    @Override
    public String apply(String remainder) {
        String key = remainder;
        String subkey = null;
        String returnValue = null;
        String defaultValue = null;
        String version = null;

        if (remainder.contains("#")) {
            key = StringHelper.before(remainder, "#");
            subkey = StringHelper.after(remainder, "#");
            defaultValue = StringHelper.after(subkey, ":");
            if (ObjectHelper.isNotEmpty(defaultValue)) {
                if (defaultValue.contains("@")) {
                    version = StringHelper.after(defaultValue, "@");
                    defaultValue = StringHelper.before(defaultValue, "@");
                }
            }
            if (subkey.contains(":")) {
                subkey = StringHelper.before(subkey, ":");
            }
            if (subkey.contains("@")) {
                version = StringHelper.after(subkey, "@");
                subkey = StringHelper.before(subkey, "@");
            }
        } else if (remainder.contains(":")) {
            key = StringHelper.before(remainder, ":");
            defaultValue = StringHelper.after(remainder, ":");
            if (remainder.contains("@")) {
                version = StringHelper.after(remainder, "@");
                defaultValue = StringHelper.before(defaultValue, "@");
            }
        } else {
            if (remainder.contains("@")) {
                key = StringHelper.before(remainder, "@");
                version = StringHelper.after(remainder, "@");
            }
        }

        if (key != null) {
            try {
                returnValue = getSecretFromSource(key, subkey, defaultValue, version);
            } catch (Exception e) {
                throw new RuntimeCamelException(
                        "Error getting secret from CyberArk Conjur vault using key: " + key + " due to: " + e.getMessage(),
                        e);
            }
        }

        return returnValue;
    }

    private String getSecretFromSource(
            String key, String subkey, String defaultValue, String version) {

        // Only unversioned lookups follow the latest Conjur value and can participate in automatic refresh.
        if (version == null) {
            secrets.add(key);
        }

        String returnValue;
        try {
            // Retrieve secret from Conjur
            returnValue = client.retrieveSecret(key, version);
            if (version == null && returnValue != null) {
                loadedSecretFingerprints.putIfAbsent(key, fingerprint(returnValue));
            }

            if (ObjectHelper.isNotEmpty(subkey)) {
                JsonNode actualObj = MAPPER.readTree(returnValue);
                JsonNode field = actualObj.get(subkey);
                if (ObjectHelper.isNotEmpty(field)) {
                    // a number or a boolean is read as its text, such as a port, and an object or a list as its JSON
                    returnValue = field.isString() || field.isNull() ? field.stringValue(null) : field.toString();
                } else {
                    returnValue = null;
                }
            }
            if (ObjectHelper.isEmpty(returnValue)) {
                returnValue = defaultValue;
            }
        } catch (Exception ex) {
            if (ObjectHelper.isNotEmpty(defaultValue)) {
                returnValue = defaultValue;
                if (version == null) {
                    // A later-created secret must differ from this effective fallback and trigger a reload.
                    loadedSecretFingerprints.putIfAbsent(key, fingerprint(defaultValue));
                }
            } else {
                throw ex;
            }
        }
        return returnValue;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    /** Ids of the unversioned secrets in use. */
    public Set<String> getSecrets() {
        return Collections.unmodifiableSet(secrets);
    }

    Map<String, String> getLoadedSecretFingerprints() {
        return Map.copyOf(loadedSecretFingerprints);
    }

    void setSecretFingerprint(String secretId, String fingerprint) {
        loadedSecretFingerprints.put(secretId, fingerprint);
    }

    String getCurrentSecretFingerprint(String secretId) {
        if (client == null) {
            throw new IllegalStateException("CyberArk Conjur client is not started");
        }
        String value = client.retrieveSecret(secretId);
        if (value == null) {
            throw new IllegalStateException("CyberArk Conjur returned no value for a tracked secret");
        }
        return fingerprint(value);
    }

    private static String fingerprint(String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        byte[] digest = null;
        try {
            digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        } finally {
            Arrays.fill(bytes, (byte) 0);
            if (digest != null) {
                Arrays.fill(digest, (byte) 0);
            }
        }
    }

    /**
     * The Conjur URL in use
     */
    public String getUrl() {
        return url;
    }

    /**
     * The Conjur account in use
     */
    public String getAccount() {
        return account;
    }
}
