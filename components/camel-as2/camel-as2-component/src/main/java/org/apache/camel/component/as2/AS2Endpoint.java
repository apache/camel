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
package org.apache.camel.component.as2;

import java.io.IOException;
import java.net.UnknownHostException;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.util.Map;

import javax.net.ssl.SSLContext;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.as2.api.AS2AsyncMDNServerConnection;
import org.apache.camel.component.as2.api.AS2AsyncMDNServerManager;
import org.apache.camel.component.as2.api.AS2ClientConnection;
import org.apache.camel.component.as2.api.AS2ClientManager;
import org.apache.camel.component.as2.api.AS2CompressionAlgorithm;
import org.apache.camel.component.as2.api.AS2EncryptionAlgorithm;
import org.apache.camel.component.as2.api.AS2MessageStructure;
import org.apache.camel.component.as2.api.AS2ServerConnection;
import org.apache.camel.component.as2.api.AS2ServerManager;
import org.apache.camel.component.as2.api.AS2SignatureAlgorithm;
import org.apache.camel.component.as2.internal.AS2ApiCollection;
import org.apache.camel.component.as2.internal.AS2ApiName;
import org.apache.camel.component.as2.internal.AS2ConnectionHelper;
import org.apache.camel.component.as2.internal.AS2Constants;
import org.apache.camel.component.as2.internal.AS2KeyMaterialHelper;
import org.apache.camel.component.as2.internal.AS2PropertiesHelper;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.component.AbstractApiEndpoint;
import org.apache.camel.support.component.ApiMethod;
import org.apache.camel.support.component.ApiMethodPropertiesHelper;
import org.apache.camel.support.jsse.SSLContextParameters;

/**
 * Send and receive EDI messages over HTTP with the AS2 protocol (RFC 4130).
 */
@UriEndpoint(scheme = "as2", firstVersion = "2.22.0", title = "AS2", syntax = "as2:apiName/methodName",
             apiSyntax = "apiName/methodName",
             category = { Category.FILE },
             headersClass = AS2Constants.class)
@Metadata(excludeProperties = "startScheduler,initialDelay,delay,timeUnit,useFixedDelay,pollStrategy,runLoggingLevel,sendEmptyMessageWhenIdle"
                              + ",greedy,scheduler,schedulerProperties,scheduledExecutorService,backoffMultiplier,backoffIdleThreshold,backoffErrorThreshold,repeatCount,healthCheckMaxPollDuration,bridgeErrorHandler")
@BodyTypes(consumerOut = @BodyType(value = { Carrier.TEXT, Carrier.STREAM },
                                   byOption = @BodyType.When(option = "apiName", value = "RECEIPT", carriers = Carrier.POJO),
                                   description = "The EDI message that server/listen receives, decrypted, decompressed and"
                                                 + " without its signature: text in the charset of its Content-Type, or a"
                                                 + " stream when the sender used the base64 or binary transfer encoding. The"
                                                 + " component answers with its own receipt (MDN), never the body of the route."
                                                 + " receipt/receive gives the receipt: a"
                                                 + " DispositionNotificationMultipartReportEntity, or a MultipartSignedEntity"
                                                 + " when it is signed. The CamelAs2.interchange exchange property holds the"
                                                 + " HttpCoreContext"),
           producerIn = @BodyType(value = Carrier.ANY, dependsOn = "inBody",
                                  description = "The body is used only when inBody names the argument of the method it is: with"
                                                + " inBody=ediMessage it is the EDI message of client/send: text, encoded in"
                                                + " ediMessageCharset (us-ascii when not set), a stream, or bytes, a file or"
                                                + " another body that converts to bytes, sent as those bytes; a body that does"
                                                + " not convert fails. Without inBody the message comes from the ediMessage"
                                                + " option or the CamelAs2.ediMessage header"),
           producerOut = @BodyType(value = { Carrier.POJO, Carrier.NULL },
                                   description = "The receipt (MDN) in the response when dispositionNotificationTo asks for"
                                                 + " one: a DispositionNotificationMultipartReportEntity, or a"
                                                 + " MultipartSignedEntity when it is signed. null without a receipt, when"
                                                 + " receiptDeliveryOption sends it to a receipt/receive consumer, or when the"
                                                 + " response has none. An HTTP status outside 2xx fails the exchange. The"
                                                 + " CamelAs2.interchange exchange property holds the HttpCoreContext with the"
                                                 + " response"))
public class AS2Endpoint extends AbstractApiEndpoint<AS2ApiName, AS2Configuration> {

    private static final String REQUEST_URI = "requestUri";
    private static final String DEFAULT_REQUEST_URI = "/";
    private static final String EDI_MESSAGE_CONTENT_TYPE = "ediMessageContentType";
    private static final String SIGNING_PRIVATE_KEY = "signingPrivateKey";
    private static final String SIGNING_CERTIFICATE_CHAIN = "signingCertificateChain";
    private static final String ENCRYPTING_CERTIFICATE_CHAIN = "encryptingCertificateChain";

    @UriParam
    private AS2Configuration configuration;

    private Object apiProxy;

    private AS2ClientConnection as2ClientConnection;

    private AS2AsyncMDNServerConnection as2AsyncMDNServerConnection;

    private AS2ServerConnection as2ServerConnection;

    public AS2Endpoint(String uri, AS2Component component,
                       AS2ApiName apiName, String methodName, AS2Configuration endpointConfiguration) {
        super(uri, component, apiName, methodName, AS2ApiCollection.getCollection().getHelper(apiName), endpointConfiguration);
        this.configuration = endpointConfiguration;
    }

    public AS2ClientConnection getAS2ClientConnection() {
        return as2ClientConnection;
    }

    public AS2AsyncMDNServerConnection getAS2AsyncMDNServerConnection() {
        return as2AsyncMDNServerConnection;
    }

    public AS2ServerConnection getAS2ServerConnection() {
        return as2ServerConnection;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new AS2Producer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        // make sure inBody is not set for consumers
        if (inBody != null) {
            throw new IllegalArgumentException("Option inBody is not supported for consumer endpoint");
        }
        Consumer consumer;
        switch (configuration.getApiName()) {
            case SERVER:
                consumer = new AS2Consumer(this, processor);
                configureConsumer(consumer);
                break;
            case RECEIPT:
                consumer = new AS2AsyncMDNConsumer(this, processor);
                configureConsumer(consumer);
                break;
            default:
                throw new IllegalArgumentException("Invalid API name " + configuration.getApiName());
        }
        return consumer;
    }

    public String getRequestUri() {
        return configuration.getRequestUri();
    }

    public void setRequestUri(String requestUri) {
        configuration.setRequestUri(requestUri);
    }

    public String getSubject() {
        return configuration.getSubject();
    }

    public void setSubject(String subject) {
        configuration.setSubject(subject);
    }

    public String getFrom() {
        return configuration.getFrom();
    }

    public void setFrom(String from) {
        configuration.setFrom(from);
    }

    public String getAs2From() {
        return configuration.getAs2From();
    }

    public void setAs2From(String as2From) {
        configuration.setAs2From(as2From);
    }

    public String getAs2To() {
        return configuration.getAs2To();
    }

    public void setAs2To(String as2To) {
        configuration.setAs2To(as2To);
    }

    public AS2MessageStructure getAs2MessageStructure() {
        return configuration.getAs2MessageStructure();
    }

    public void setAs2MessageStructure(AS2MessageStructure as2MessageStructure) {
        configuration.setAs2MessageStructure(as2MessageStructure);
    }

    @Deprecated
    public String getEdiMessageType() {
        return configuration.getEdiMessageType();
    }

    @Deprecated
    public void setEdiMessageType(String ediMessageType) {
        configuration.setEdiMessageType(ediMessageType);
    }

    public String getEdiMessageContentType() {
        return configuration instanceof AS2ClientManagerEndpointConfiguration client
                ? client.getEdiMessageContentType() : null;
    }

    public void setEdiMessageContentType(String ediMessageContentType) {
        if (configuration instanceof AS2ClientManagerEndpointConfiguration client) {
            client.setEdiMessageContentType(ediMessageContentType);
        }
    }

    public String getEdiMessageTransferEncoding() {
        return configuration.getEdiMessageTransferEncoding();
    }

    public void setEdiMessageTransferEncoding(String ediMessageTransferEncoding) {
        configuration.setEdiMessageTransferEncoding(ediMessageTransferEncoding);
    }

    public AS2SignatureAlgorithm getSigningAlgorithm() {
        return configuration.getSigningAlgorithm();
    }

    public void setSigningAlgorithm(AS2SignatureAlgorithm signingAlgorithm) {
        configuration.setSigningAlgorithm(signingAlgorithm);
    }

    public Certificate[] getSigningCertificateChain() {
        return configuration.getSigningCertificateChain();
    }

    public void setSigningCertificateChain(Certificate[] signingCertificateChain) {
        configuration.setSigningCertificateChain(signingCertificateChain);
    }

    public Certificate[] getValidateSigningCertificateChain() {
        return configuration.getValidateSigningCertificateChain();
    }

    public void setValidateSigningCertificateChain(Certificate[] validateSigningCertificateChain) {
        configuration.setValidateSigningCertificateChain(validateSigningCertificateChain);
    }

    public boolean isSignatureVerificationRequired() {
        return configuration.isSignatureVerificationRequired();
    }

    public void setSignatureVerificationRequired(boolean signatureVerificationRequired) {
        configuration.setSignatureVerificationRequired(signatureVerificationRequired);
    }

    public PrivateKey getDecryptingPrivateKey() {
        return configuration.getDecryptingPrivateKey();
    }

    public void setDecryptingPrivateKey(PrivateKey decryptingPrivateKey) {
        configuration.setDecryptingPrivateKey(decryptingPrivateKey);
    }

    public PrivateKey getSigningPrivateKey() {
        return configuration.getSigningPrivateKey();
    }

    public void setSigningPrivateKey(PrivateKey signingPrivateKey) {
        configuration.setSigningPrivateKey(signingPrivateKey);
    }

    public AS2CompressionAlgorithm getCompressionAlgorithm() {
        return configuration.getCompressionAlgorithm();
    }

    public void setCompressionAlgorithm(AS2CompressionAlgorithm compressionAlgorithm) {
        configuration.setCompressionAlgorithm(compressionAlgorithm);
    }

    public String getDispositionNotificationTo() {
        return configuration.getDispositionNotificationTo();
    }

    public void setDispositionNotificationTo(String dispositionNotificationTo) {
        configuration.setDispositionNotificationTo(dispositionNotificationTo);
    }

    public String getSignedReceiptMicAlgorithms() {
        return configuration.getSignedReceiptMicAlgorithms();
    }

    public void setSignedReceiptMicAlgorithms(String signedReceiptMicAlgorithms) {
        configuration.setSignedReceiptMicAlgorithms(signedReceiptMicAlgorithms);
    }

    public AS2EncryptionAlgorithm getEncryptingAlgorithm() {
        return configuration.getEncryptingAlgorithm();
    }

    public void setEncryptingAlgorithm(AS2EncryptionAlgorithm encryptingAlgorithm) {
        configuration.setEncryptingAlgorithm(encryptingAlgorithm);
    }

    public Certificate[] getEncryptingCertificateChain() {
        return configuration.getEncryptingCertificateChain();
    }

    public void setEncryptingCertificateChain(Certificate[] encryptingCertificateChain) {
        configuration.setEncryptingCertificateChain(encryptingCertificateChain);
    }

    public SSLContext getSslContext() {
        return configuration.getSslContext();
    }

    public void setSslContext(SSLContext sslContext) {
        configuration.setSslContext(sslContext);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void interceptProperties(Map<String, Object> properties) {
        if (apiName == AS2ApiName.CLIENT) {
            // the arguments of client/send were taken from the configuration before the keys and certificates of the
            // keystore, truststore and certificate resource options were resolved into it
            putIfResolved(properties, SIGNING_PRIVATE_KEY, configuration.getSigningPrivateKey());
            putIfResolved(properties, SIGNING_CERTIFICATE_CHAIN, configuration.getSigningCertificateChain());
            putIfResolved(properties, ENCRYPTING_CERTIFICATE_CHAIN, configuration.getEncryptingCertificateChain());
            // the generated configuration of client/send has its own requestUri without the default
            properties.putIfAbsent(REQUEST_URI, DEFAULT_REQUEST_URI);
            // the deprecated ediMessageType is the content type when ediMessageContentType is not set
            if (configuration.getEdiMessageType() != null) {
                properties.putIfAbsent(EDI_MESSAGE_CONTENT_TYPE, configuration.getEdiMessageType());
            }
        }
    }

    @Override
    protected ApiMethodPropertiesHelper<AS2Configuration> getPropertiesHelper() {
        return AS2PropertiesHelper.getHelper(getCamelContext());
    }

    @Override
    protected String getThreadProfileName() {
        return AS2Constants.THREAD_PROFILE_NAME;
    }

    @Override
    protected void afterConfigureProperties() {
        // the keys, certificates and SSL context must be resolved before the connections are created, as the connections
        // take them from the configuration
        AS2KeyMaterialHelper.resolveKeyMaterial(getCamelContext(), configuration);
        resolveSslContext();

        // create HTTP connection eagerly, a good way to validate configuration
        switch (apiName) {
            case CLIENT:
                createAS2ClientConnection();
                break;
            case SERVER:
                createAS2ServerConnection();
                break;
            case RECEIPT:
                createAS2AsyncMDNServerConnection();
                break;
            default:
                break;
        }
    }

    @Override
    public Object getApiProxy(ApiMethod method, Map<String, Object> args) {
        if (apiProxy == null) {
            createApiProxy();
        }
        return apiProxy;
    }

    private void createApiProxy() {
        switch (apiName) {
            case CLIENT:
                apiProxy = new AS2ClientManager(getAS2ClientConnection());
                break;
            case SERVER:
                apiProxy = new AS2ServerManager(getAS2ServerConnection());
                break;
            case RECEIPT:
                apiProxy = new AS2AsyncMDNServerManager(getAS2AsyncMDNServerConnection());
                break;
            default:
                throw new IllegalArgumentException("Invalid API name " + apiName);
        }
    }

    private void createAS2ClientConnection() {
        try {
            as2ClientConnection = AS2ConnectionHelper.createAS2ClientConnection(configuration);
        } catch (UnknownHostException e) {
            throw new RuntimeCamelException(
                    String.format("Client HTTP connection failed: Unknown target host '%s'",
                            configuration.getTargetHostname()));
        } catch (IOException e) {
            throw new RuntimeCamelException("Client HTTP connection failed", e);
        }
    }

    private void createAS2ServerConnection() {
        try {
            as2ServerConnection = AS2ConnectionHelper.createAS2ServerConnection(configuration);
        } catch (IOException e) {
            throw new RuntimeCamelException("Server HTTP connection failed", e);
        }
    }

    private void createAS2AsyncMDNServerConnection() {
        try {
            as2AsyncMDNServerConnection = AS2ConnectionHelper.createAS2AsyncMDNServerConnection(configuration);
        } catch (IOException e) {
            throw new RuntimeCamelException("Async MDN Server HTTP connection failed", e);
        }
    }

    /**
     * Sets an argument that the message (a header) or the endpoint does not set already.
     */
    private static void putIfResolved(Map<String, Object> properties, String name, Object value) {
        if (value != null && properties.get(name) == null) {
            properties.put(name, value);
        }
    }

    /**
     * Creates the sslContext, when it is not set, from the sslContextParameters of the endpoint, else of the component,
     * else the global ones when the component uses them.
     */
    private void resolveSslContext() {
        if (configuration.getSslContext() != null) {
            return;
        }
        AS2Component component = getComponent(AS2Component.class);
        SSLContextParameters params = configuration.getSslContextParameters();
        if (params == null) {
            params = component.getSslContextParameters();
        }
        if (params == null && component.isUseGlobalSslContextParameters()) {
            params = component.retrieveGlobalSslContextParameters();
        }
        if (params != null) {
            try {
                configuration.setSslContext(params.createSSLContext(getCamelContext()));
            } catch (GeneralSecurityException | IOException e) {
                throw new RuntimeCamelException("Cannot create the SSL context of the sslContextParameters", e);
            }
        }
    }
}
