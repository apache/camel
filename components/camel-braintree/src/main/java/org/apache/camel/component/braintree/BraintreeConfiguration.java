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
package org.apache.camel.component.braintree;

import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.braintreegateway.BraintreeGateway;
import com.braintreegateway.Environment;
import org.apache.camel.component.braintree.internal.BraintreeApiName;
import org.apache.camel.component.braintree.internal.BraintreeLogHandler;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.camel.util.ObjectHelper;

/**
 * Component configuration for Braintree component.
 */
@UriParams
@Configurer(extended = true)
public class BraintreeConfiguration {
    @UriPath(description = "The Braintree API to use, such as transaction, customer or paymentMethod. Each API is a gateway"
                           + " of the Braintree Java SDK, for example transaction is the TransactionGateway.")
    @Metadata(required = true)
    private BraintreeApiName apiName;
    @UriPath(enums = "accept,addFileEvidence,addTextEvidence,adjustAuthorization,all,cancel,cancelRelease,cloneTransaction"
                     + ",connectUrl,create,createForCurrency,createTokenFromCode,createTokenFromRefreshToken,credit,delete"
                     + ",fetchMerchantAccounts,finalize,find,generate,grant,packageTracking,parse,parseWithoutSignatureVerification"
                     + ",refund,releaseFromEscrow,removeEvidence,retryCharge,reverse,revoke,revokeAccessToken,sale,search"
                     + ",submitForPartialSettlement,submitForSettlement,transactionLevelFees,update,updateCustomFields"
                     + ",updateDetails,verify,voidTransaction",
             description = "The method of the selected API to call, such as sale or find for the transaction API.")
    @Metadata(required = true)
    private String methodName;
    @UriParam(description = "The Braintree environment to connect to: sandbox for testing or production (development is"
                            + " for Braintree internal development). Not case-sensitive. Required unless accessToken is"
                            + " set; with an access token the environment is taken from the token.")
    private String environment;
    @UriParam(description = "The merchant ID of the Braintree account, used together with publicKey and privateKey."
                            + " Required unless accessToken is set.")
    private String merchantId;
    @UriParam(label = "security", security = "secret",
              description = "The public key of the Braintree API key, used together with merchantId and privateKey."
                            + " Required unless accessToken is set.")
    private String publicKey;
    @UriParam(label = "security", security = "secret",
              description = "The private key of the Braintree API key, used together with merchantId and publicKey."
                            + " Required unless accessToken is set.")
    private String privateKey;
    @UriParam(label = "security", security = "secret",
              description = "The OAuth access token that a merchant granted to process transactions on its behalf. When"
                            + " set, it is used instead of merchantId, publicKey and privateKey, and the environment and"
                            + " merchant ID are taken from the token.")
    private String accessToken;
    @UriParam(label = "proxy", description = "The host name of the HTTP proxy to use for the calls to Braintree. Used only"
                                             + " when proxyPort is set too.")
    private String proxyHost;
    @UriParam(label = "proxy", description = "The port of the HTTP proxy to use for the calls to Braintree. Used only when"
                                             + " proxyHost is set too.")
    private Integer proxyPort;
    @UriParam(label = "logging", enums = "OFF,SEVERE,WARNING,INFO,CONFIG,FINE,FINER,FINEST,ALL",
              description = "The java.util.logging level of the logger of the HTTP calls to Braintree. At INFO the"
                            + " Braintree SDK logs the method and URL of each call, at FINE also the status code and the"
                            + " request and response bodies, with the CVV and the middle digits of card numbers masked."
                            + " When not set, the level is not changed (the SDK sets its Braintree logger to INFO).")
    private String httpLogLevel;
    @UriParam(label = "logging", defaultValue = "Braintree",
              description = "The name of the java.util.logging logger for the HTTP calls to Braintree. Braintree is the"
                            + " logger of the Braintree SDK. The SDK keeps one logger for all gateways in the JVM, so the"
                            + " gateway created last decides which logger is used.")
    private String httpLogName;
    @UriParam(label = "logging", defaultValue = "true",
              description = "Whether to add a handler to the logger of the HTTP calls that forwards its records to SLF4J."
                            + " Set it to false when a java.util.logging to SLF4J bridge is already installed, otherwise"
                            + " each record is logged twice. The handlers that were on the logger are always removed.")
    private boolean logHandlerEnabled = true;
    @UriParam(label = "advanced",
              description = "The read timeout of the HTTP calls to Braintree, in milliseconds. When not set or 0, the"
                            + " Braintree SDK uses 60000 (60 seconds).")
    private Integer httpReadTimeout;
    private final Lock lock = new ReentrantLock();

    public BraintreeApiName getApiName() {
        return apiName;
    }

    /**
     * The Braintree API to use, such as transaction, customer or paymentMethod. Each API is a gateway of the Braintree
     * Java SDK, for example transaction is the TransactionGateway.
     */
    public void setApiName(BraintreeApiName apiName) {
        this.apiName = apiName;
    }

    public String getMethodName() {
        return methodName;
    }

    /**
     * The method of the selected API to call, such as sale or find for the transaction API.
     */
    public void setMethodName(String methodName) {
        this.methodName = methodName;
    }

    public String getEnvironment() {
        return environment;
    }

    /**
     * The Braintree environment to connect to: sandbox for testing or production (development is for Braintree internal
     * development). Not case-sensitive. Required unless accessToken is set; with an access token the environment is
     * taken from the token.
     */
    public void setEnvironment(String environment) {
        this.environment = environment;
    }

    public String getMerchantId() {
        return merchantId;
    }

    /**
     * The merchant ID of the Braintree account, used together with publicKey and privateKey. Required unless
     * accessToken is set.
     */
    public void setMerchantId(String merchantId) {
        this.merchantId = merchantId;
    }

    public String getPublicKey() {
        return publicKey;
    }

    /**
     * The public key of the Braintree API key, used together with merchantId and privateKey. Required unless
     * accessToken is set.
     */
    public void setPublicKey(String publicKey) {
        this.publicKey = publicKey;
    }

    public String getPrivateKey() {
        return privateKey;
    }

    /**
     * The private key of the Braintree API key, used together with merchantId and publicKey. Required unless
     * accessToken is set.
     */
    public void setPrivateKey(String privateKey) {
        this.privateKey = privateKey;
    }

    public String getAccessToken() {
        return accessToken;
    }

    /**
     * The OAuth access token that a merchant granted to process transactions on its behalf. When set, it is used
     * instead of merchantId, publicKey and privateKey, and the environment and merchant ID are taken from the token.
     */
    public void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name of the HTTP proxy to use for the calls to Braintree. Used only when proxyPort is set too.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the HTTP proxy to use for the calls to Braintree. Used only when proxyHost is set too.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public String getHttpLogLevel() {
        return httpLogLevel;
    }

    /**
     * The java.util.logging level of the logger of the HTTP calls to Braintree. At INFO the Braintree SDK logs the
     * method and URL of each call, at FINE also the status code and the request and response bodies, with the CVV and
     * the middle digits of card numbers masked. When not set, the level is not changed (the SDK sets its Braintree
     * logger to INFO).
     */
    public void setHttpLogLevel(String httpLogLevel) {
        this.httpLogLevel = httpLogLevel;
    }

    public String getHttpLogName() {
        return httpLogName;
    }

    /**
     * The name of the java.util.logging logger for the HTTP calls to Braintree. Braintree is the logger of the
     * Braintree SDK. The SDK keeps one logger for all gateways in the JVM, so the gateway created last decides which
     * logger is used.
     */
    public void setHttpLogName(String httpLogName) {
        this.httpLogName = httpLogName;
    }

    public Integer getHttpReadTimeout() {
        return httpReadTimeout;
    }

    /**
     * Whether to add a handler to the logger of the HTTP calls that forwards its records to SLF4J. Set it to false when
     * a java.util.logging to SLF4J bridge is already installed, otherwise each record is logged twice. The handlers
     * that were on the logger are always removed.
     */
    public void setLogHandlerEnabled(boolean logHandlerEnabled) {
        this.logHandlerEnabled = logHandlerEnabled;
    }

    public boolean isLogHandlerEnabled() {
        return logHandlerEnabled;
    }

    /**
     * The read timeout of the HTTP calls to Braintree, in milliseconds. When not set or 0, the Braintree SDK uses 60000
     * (60 seconds).
     */
    public void setHttpReadTimeout(Integer httpReadTimeout) {
        this.httpReadTimeout = httpReadTimeout;
    }

    /**
     * Helper method to get and Environment object from its name
     */
    private Environment getBraintreeEnvironment() {
        String name = getEnvironment();
        if (ObjectHelper.equal(Environment.DEVELOPMENT.getEnvironmentName(), name, true)) {
            return Environment.DEVELOPMENT;
        }
        if (ObjectHelper.equal(Environment.SANDBOX.getEnvironmentName(), name, true)) {
            return Environment.SANDBOX;
        }
        if (ObjectHelper.equal(Environment.PRODUCTION.getEnvironmentName(), name, true)) {
            return Environment.PRODUCTION;
        }

        throw new IllegalArgumentException(
                String.format(
                        "Environment should be development, sandbox or production, got %s", name));
    }

    /**
     * Construct a BraintreeGateway from configuration
     */
    BraintreeGateway newBraintreeGateway() {
        lock.lock();
        try {
            final BraintreeGateway gateway;

            if (accessToken != null) {
                gateway = new BraintreeGateway(accessToken);
                setEnvironment(gateway.getConfiguration().getEnvironment().getEnvironmentName());
            } else {
                gateway = new BraintreeGateway(getBraintreeEnvironment(), getMerchantId(), getPublicKey(), getPrivateKey());
            }

            if (ObjectHelper.isNotEmpty(proxyHost) && ObjectHelper.isNotEmpty(proxyPort)) {
                gateway.setProxy(proxyHost, proxyPort);
            }

            if (httpReadTimeout != null) {
                gateway.getConfiguration().setTimeout(httpReadTimeout);
            }

            // If custom log name is defined, a new logger wil be requested otherwise
            // the one supplied by Braintree' SDK will be used
            final Logger logger = ObjectHelper.isNotEmpty(httpLogName)
                    ? Logger.getLogger(httpLogName) : gateway.getConfiguration().getLogger();

            // Cleanup handlers as by default braintree install a ConsoleHandler
            for (Handler handler : logger.getHandlers()) {
                logger.removeHandler(handler);
            }

            if (isLogHandlerEnabled()) {
                logger.addHandler(new BraintreeLogHandler());
            }

            if (httpLogLevel != null) {
                logger.setLevel(Level.parse(httpLogLevel));
            }

            gateway.getConfiguration().setLogger(logger);

            return gateway;
        } finally {
            lock.unlock();
        }
    }
}
