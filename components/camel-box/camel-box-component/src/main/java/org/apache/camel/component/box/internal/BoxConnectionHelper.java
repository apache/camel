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
package org.apache.camel.component.box.internal;

import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.SocketAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

import com.box.sdk.BoxAPIConnection;
import com.box.sdk.BoxAPIException;
import com.box.sdk.BoxDeveloperEditionAPIConnection;
import com.box.sdk.DeveloperEditionEntityType;
import com.box.sdk.IAccessTokenCache;
import com.box.sdk.InMemoryLRUAccessTokenCache;
import com.box.sdk.JWTEncryptionPreferences;
import org.apache.camel.CamelContext;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.box.BoxConfiguration;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.hc.core5.http.HttpHost;
import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.FormElement;
import org.jsoup.select.Elements;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * BoxConnectionHelper
 *
 * <p>
 * Utility class for creating Box API Connections
 */
public final class BoxConnectionHelper {

    private static final Logger LOG = LoggerFactory.getLogger(BoxConnectionHelper.class);

    private static final Pattern QUERY_PARAM_PATTERN = Pattern.compile("&?([^=]+)=([^&]+)");

    private BoxConnectionHelper() {
        // hide utility class constructor
    }

    public static BoxAPIConnection createConnection(final CamelContext camelContext, final BoxConfiguration configuration) {
        if (configuration.getAuthenticationType() == null) {
            throw new RuntimeCamelException(
                    "Box API connection failed: Authentication type not specified in configuration");
        }
        switch (configuration.getAuthenticationType()) {
            case BoxConfiguration.APP_ENTERPRISE_AUTHENTICATION:
                return createAppEnterpriseAuthenticatedConnection(camelContext, configuration);
            case BoxConfiguration.APP_USER_AUTHENTICATION:
                return createAppUserAuthenticatedConnection(camelContext, configuration);
            case BoxConfiguration.STANDARD_AUTHENTICATION:
                return createStandardAuthenticatedConnection(camelContext, configuration);
            default:
                throw new RuntimeCamelException(
                        String.format("Box API connection failed: Invalid authentication type '%s'",
                                configuration.getAuthenticationType()));
        }
    }

    public static BoxAPIConnection createStandardAuthenticatedConnection(
            CamelContext camelContext, BoxConfiguration configuration) {
        final Tls tls = createTls(camelContext, configuration);
        // authorize application on user's behalf
        try {
            final Proxy proxy = createProxy(configuration);

            // generate anti-forgery token to prevent/detect CSRF attack
            final String csrfToken = UUID.randomUUID().toString();

            final String authorizeUrl = authorizationUrl(configuration.getClientId(), csrfToken);

            //load loginPage
            final Connection.Response loginPageResponse
                    = configure(Jsoup.connect(authorizeUrl), proxy, tls).method(Connection.Method.GET).execute();
            final Document loginPage = loginPageResponse.parse();

            validatePage(loginPage);

            //fill login form
            final FormElement loginForm = (FormElement) loginPage.select("form[name=login_form]").first();

            final Element loginField = loginForm.select("input[name=login]").first();
            loginField.val(configuration.getUserName());

            final Element passwordField = loginForm.select("input[name=password]").first();
            passwordField.val(configuration.getUserPassword());

            //submit loginPage
            final Map<String, String> cookies = new HashMap<>(loginPageResponse.cookies());

            Connection.Response response = configure(loginForm.submit(), proxy, tls)
                    .cookies(cookies)
                    .execute();
            cookies.putAll(response.cookies());

            final Document consentPage = response.parse();

            //possible invalid credentials error
            validatePage(consentPage);

            final FormElement consentForm = (FormElement) consentPage.select("form[name=consent_form]").first();

            //remove reject input
            consentForm.elements().removeIf(e -> e.attr("name").equals("consent_reject"));
            //parse request_token from javascript from head, it is the first script in the header
            final String requestTokenScript = consentPage.select("script").first().html();
            final Matcher m = Pattern.compile("var\\s+request_token\\s+=\\s+'([^'].+)'.*").matcher(requestTokenScript);
            String requestToken = "";
            if (m.find()) {
                requestToken = m.group(1);
            }
            response = configure(consentForm.submit(), proxy, tls)
                    .data("request_token", requestToken)
                    .followRedirects(false)
                    .cookies(cookies)
                    .execute();

            final String location = response.header("Location");

            final Map<String, String> params = new HashMap<>();
            final Matcher matcher = QUERY_PARAM_PATTERN.matcher(URI.create(location).toURL().getQuery());
            while (matcher.find()) {
                params.put(matcher.group(1), matcher.group(2));
            }
            final String state = params.get("state");
            if (!csrfToken.equals(state)) {
                throw new SecurityException("Invalid CSRF code!");
            } else {

                // get authorization code
                final String authorizationCode = params.get("code");

                final BoxAPIConnection connection
                        = new BoxAPIConnection(configuration.getClientId(), configuration.getClientSecret());
                // configure TLS and proxy before the authorization code is exchanged for the first token
                configure(connection, tls, proxy);
                connection.authenticate(authorizationCode);
                return connection;
            }

        } catch (BoxAPIException e) {
            throw new RuntimeCamelException(
                    String.format("Box API connection failed: API returned the error code %d%n%n%s",
                            e.getResponseCode(), e.getResponse()),
                    e);
        } catch (Exception e) {
            throw new RuntimeCamelException(String.format("Box API connection failed: %s", e.getMessage()), e);
        }
    }

    /**
     * Validation of page: - detects CAPTCHA test - detects 2-step verification - detects invalid credentials error -
     * detects wrong clientId error
     */
    private static void validatePage(Document page) {
        // CAPTCHA
        Elements captchaDivs = page.select("div[class*=g-recaptcha]");
        if (!captchaDivs.isEmpty()) {
            throw new IllegalArgumentException(
                    "Authentication requires CAPTCHA test. First you need to authenticate the account manually via web to unlock CAPTCHA.");
        }

        // 2-step verification
        Elements twoStepDivs = page.select("div[data-module=two-factor-enroll-form]");
        if (!twoStepDivs.isEmpty()) {
            throw new IllegalArgumentException(
                    "2-step verification is enabled on the Box account. Turn it off for camel-box to proceed the standard authentication.");
        }

        // login failures
        Elements errorDivs = page.select("div[class*=error_message]");
        String errorMessage = null;
        if (!errorDivs.isEmpty()) {
            errorMessage = errorDivs.first().text().replaceAll("\\s+", " ")
                    .replace(" Show Error Details", ":").trim();
        } else {
            errorDivs = page.select("div[class*=message]");
            if (!errorDivs.isEmpty()) {
                errorMessage = errorDivs.first().text();
            }
        }

        if (!errorDivs.isEmpty()) {
            throw new IllegalArgumentException("Error authorizing application: " + errorMessage);
        }
    }

    /**
     * Helper method to add the proxy and the SSL context into a JSoup connection
     */
    static Connection configure(Connection connection, Proxy proxy, Tls tls) {
        if (proxy != null) {
            connection.proxy(proxy);
        }
        if (tls != null) {
            connection.sslContext(tls.sslContext());
        }
        return connection;
    }

    /**
     * Uses the trust managers of the SSL context parameters for the connections of the Box SDK. The SDK does not accept
     * a complete SSLContext, so key managers (a client certificate) are not used for them.
     */
    static void configure(BoxAPIConnection connection, Tls tls) {
        configure(connection, tls, null);
    }

    /**
     * Configures the TLS trust managers and proxy on a Box SDK connection.
     */
    static void configure(BoxAPIConnection connection, Tls tls, Proxy proxy) {
        if (proxy != null) {
            connection.setProxy(proxy);
        }
        if (tls != null && tls.trustManager() != null) {
            // a null hostname verifier keeps the default verification
            connection.configureSslCertificatesValidation(tls.trustManager(), null);
        }
    }

    /**
     * Creates a {@link Proxy} from the {@code httpParams} of the configuration, or {@code null} when not set.
     */
    static Proxy createProxy(BoxConfiguration configuration) {
        final Map<String, Object> httpParams = configuration.getHttpParams();
        if (httpParams == null) {
            return null;
        }
        final Object proxyValue = httpParams.get("http.route.default-proxy");
        if (proxyValue == null) {
            return null;
        }
        final HttpHost proxyHost;
        if (proxyValue instanceof HttpHost host) {
            proxyHost = host;
        } else if (proxyValue instanceof String hostSpec) {
            if (hostSpec.isBlank()) {
                throw new IllegalArgumentException("Invalid 'http.route.default-proxy' value: must not be blank");
            }
            try {
                proxyHost = HttpHost.create(hostSpec.trim());
            } catch (URISyntaxException e) {
                throw new IllegalArgumentException(
                        "Invalid 'http.route.default-proxy' value '" + hostSpec + "': " + e.getMessage(), e);
            }
        } else {
            throw new IllegalArgumentException(
                    "Invalid 'http.route.default-proxy' value: expected HttpHost or String, but got "
                                               + proxyValue.getClass().getName());
        }
        if (proxyHost.getHostName() == null || proxyHost.getHostName().isBlank()) {
            throw new IllegalArgumentException("Invalid 'http.route.default-proxy' host: " + proxyValue);
        }
        if (proxyHost.getPort() <= 0) {
            throw new IllegalArgumentException(
                    "Invalid 'http.route.default-proxy' port for '" + proxyHost + "': port must be specified");
        }

        final Object socksValue = httpParams.get("http.route.socks-proxy");
        final boolean socksProxy;
        if (socksValue == null) {
            socksProxy = false;
        } else if (socksValue instanceof Boolean flag) {
            socksProxy = flag;
        } else if (socksValue instanceof String flagText) {
            String trimmed = flagText.trim();
            if ("true".equalsIgnoreCase(trimmed)) {
                socksProxy = true;
            } else if ("false".equalsIgnoreCase(trimmed)) {
                socksProxy = false;
            } else {
                throw new IllegalArgumentException(
                        "Invalid 'http.route.socks-proxy' value '" + flagText + "': expected true or false");
            }
        } else {
            throw new IllegalArgumentException(
                    "Invalid 'http.route.socks-proxy' value: expected Boolean or String, but got "
                                               + socksValue.getClass().getName());
        }

        SocketAddress proxyAddr = new InetSocketAddress(proxyHost.getHostName(), proxyHost.getPort());
        if (socksProxy) {
            return new Proxy(Proxy.Type.SOCKS, proxyAddr);
        } else {
            return new Proxy(Proxy.Type.HTTP, proxyAddr);
        }
    }

    /**
     * The SSL context and trust manager created from the sslContextParameters of the configuration, or null when the
     * option is not set.
     */
    static Tls createTls(CamelContext camelContext, BoxConfiguration configuration) {
        final SSLContextParameters parameters = configuration.getSslContextParameters();
        if (parameters == null) {
            return null;
        }
        try {
            final SSLContext sslContext = parameters.createSSLContext(camelContext);
            X509TrustManager trustManager = null;
            if (parameters.getTrustManagers() != null) {
                final TrustManager[] trustManagers = parameters.getTrustManagers().createTrustManagers();
                if (trustManagers != null) {
                    for (TrustManager tm : trustManagers) {
                        if (tm instanceof X509TrustManager x509) {
                            trustManager = x509;
                            break;
                        }
                    }
                }
                if (trustManager == null) {
                    throw new IllegalArgumentException(
                            "The trustManagers of sslContextParameters have no X509TrustManager");
                }
            }
            if (parameters.getKeyManagers() != null) {
                if (BoxConfiguration.STANDARD_AUTHENTICATION.equals(configuration.getAuthenticationType())) {
                    LOG.warn("The keyManagers of sslContextParameters are used only for the login page requests:"
                             + " the Box API connection uses only the trustManagers");
                } else {
                    LOG.warn("The keyManagers of sslContextParameters are not used with {}:"
                             + " the Box API connection uses only the trustManagers",
                            configuration.getAuthenticationType());
                }
            }
            return new Tls(sslContext, trustManager);
        } catch (IllegalArgumentException e) {
            throw new RuntimeCamelException(String.format("Box API connection failed: %s", e.getMessage()), e);
        } catch (Exception e) {
            throw new RuntimeCamelException(
                    String.format("Box API connection failed: could not create the SSLContext from sslContextParameters: %s",
                            e.getMessage()),
                    e);
        }
    }

    record Tls(SSLContext sslContext, X509TrustManager trustManager) {
    }

    public static BoxAPIConnection createAppUserAuthenticatedConnection(
            CamelContext camelContext, BoxConfiguration configuration) {
        // Create Encryption Preferences
        JWTEncryptionPreferences encryptionPref = new JWTEncryptionPreferences();
        encryptionPref.setPublicKeyID(configuration.getPublicKeyId());

        try {
            encryptionPref.setPrivateKey(new String(Files.readAllBytes(Paths.get(configuration.getPrivateKeyFile()))));
        } catch (Exception e) {
            throw new RuntimeCamelException("Box API connection failed: could not read privateKeyFile", e);
        }

        encryptionPref.setPrivateKeyPassword(configuration.getPrivateKeyPassword());
        encryptionPref.setEncryptionAlgorithm(configuration.getEncryptionAlgorithm());

        IAccessTokenCache accessTokenCache = configuration.getAccessTokenCache();
        if (accessTokenCache == null) {
            accessTokenCache = new InMemoryLRUAccessTokenCache(configuration.getMaxCacheEntries());
        }

        try {
            // same as BoxDeveloperEditionAPIConnection.getUserConnection, with TLS and proxy configured before the first
            // token
            final BoxDeveloperEditionAPIConnection connection = new BoxDeveloperEditionAPIConnection(
                    configuration.getUserId(), DeveloperEditionEntityType.USER,
                    configuration.getClientId(), configuration.getClientSecret(), encryptionPref, accessTokenCache);
            configure(connection, createTls(camelContext, configuration), createProxy(configuration));
            connection.tryRestoreUsingAccessTokenCache();
            return connection;
        } catch (BoxAPIException e) {
            throw new RuntimeCamelException(
                    String.format("Box API connection failed: API returned the error code %d%n%n%s",
                            e.getResponseCode(), e.getResponse()),
                    e);
        }

    }

    public static BoxAPIConnection createAppEnterpriseAuthenticatedConnection(
            CamelContext camelContext, BoxConfiguration configuration) {
        // Create Encryption Preferences
        JWTEncryptionPreferences encryptionPref = new JWTEncryptionPreferences();
        encryptionPref.setPublicKeyID(configuration.getPublicKeyId());

        try {
            encryptionPref.setPrivateKey(new String(Files.readAllBytes(Paths.get(configuration.getPrivateKeyFile()))));
        } catch (Exception e) {
            throw new RuntimeCamelException("Box API connection failed: could not read privateKeyFile", e);
        }

        encryptionPref.setPrivateKeyPassword(configuration.getPrivateKeyPassword());
        encryptionPref.setEncryptionAlgorithm(configuration.getEncryptionAlgorithm());

        IAccessTokenCache accessTokenCache = configuration.getAccessTokenCache();
        if (accessTokenCache == null) {
            accessTokenCache = new InMemoryLRUAccessTokenCache(configuration.getMaxCacheEntries());
        }

        try {
            // same as BoxDeveloperEditionAPIConnection.getAppEnterpriseConnection, with TLS and proxy configured before
            // the first token
            final BoxDeveloperEditionAPIConnection connection = new BoxDeveloperEditionAPIConnection(
                    configuration.getEnterpriseId(), DeveloperEditionEntityType.ENTERPRISE,
                    configuration.getClientId(), configuration.getClientSecret(), encryptionPref, accessTokenCache);
            configure(connection, createTls(camelContext, configuration), createProxy(configuration));
            connection.tryRestoreUsingAccessTokenCache();
            return connection;
        } catch (BoxAPIException e) {
            throw new RuntimeCamelException(
                    String.format("Box API connection failed: API returned the error code %d%n%n%s",
                            e.getResponseCode(), e.getResponse()),
                    e);
        }

    }

    public static String authorizationUrl(String clientId, String stateToken) {
        return "https://account.box.com/api/oauth2/authorize?response_type=code&redirect_url=https%3A%2F%2Flocalhost%2F&client_id="
               + clientId + "&state=" + stateToken;
    }

}
