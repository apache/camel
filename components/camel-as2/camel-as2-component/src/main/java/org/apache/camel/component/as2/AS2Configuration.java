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

import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.time.Duration;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLContext;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.as2.api.AS2CompressionAlgorithm;
import org.apache.camel.component.as2.api.AS2EncryptionAlgorithm;
import org.apache.camel.component.as2.api.AS2MessageStructure;
import org.apache.camel.component.as2.api.AS2SignatureAlgorithm;
import org.apache.camel.component.as2.internal.AS2ApiName;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.jsse.SSLContextParameters;

/**
 * Component configuration for AS2 component.
 */
@UriParams
@Configurer(extended = true)
public class AS2Configuration {

    @UriPath(description = "The API to use: client sends EDI messages, server receives them, and receipt receives the "
                           + "asynchronous receipts (MDNs) that a client asked for.")
    @Metadata(required = true, enums = "client,server,receipt")
    private AS2ApiName apiName;
    @UriPath(description = "The method of the API: send for client, listen for server and receive for receipt.")
    @Metadata(required = true)
    private String methodName;
    @UriParam(defaultValue = "1.1", enums = "1.0,1.1",
              description = "The AS2 version that the endpoint sends in the AS2-Version header of its messages and receipts "
                            + "(MDNs).")
    private String as2Version = "1.1";
    @UriParam(defaultValue = "Camel AS2 Client Endpoint",
              description = "The value of the User-Agent header of the messages that the client sends.")
    private String userAgent = "Camel AS2 Client Endpoint";
    @UriParam(defaultValue = "Camel AS2 Server Endpoint",
              description = "The value of the Server header of the responses of the server/listen consumer. It is also the "
                            + "From header of the receipts (MDNs) returned in the response when from is not set.")
    private String server = "Camel AS2 Server Endpoint";
    @UriParam(defaultValue = "camel.apache.org",
              description = "The fully qualified domain name (FQDN) of the server, used as the domain part of the Message-ID "
                            + "of the receipts (MDNs) that the server/listen consumer sends.")
    private String serverFqdn = "camel.apache.org";
    @UriParam(description = "The host name or IP address of the AS2 partner that the client sends to.")
    private String targetHostname;
    @UriParam(defaultValue = "80",
              description = "The port of the AS2 partner that the client sends to. The default 80 also applies when "
                            + "an sslContext makes the connection https. Set -1 to use the default port of the scheme: "
                            + "80 for http, 443 for https.")
    private Integer targetPortNumber = 80;
    @UriParam(defaultValue = "camel.apache.org",
              description = "The fully qualified domain name (FQDN) of the client, used as the domain part of the Message-ID "
                            + "of the messages that the client sends.")
    private String clientFqdn = "camel.apache.org";
    @UriParam(description = "The port that the server/listen consumer listens on. The consumers with the same port share one "
                            + "listener.")
    private Integer serverPortNumber;
    @UriParam(defaultValue = "/",
              description = "The request URI (path) on the AS2 partner that the client posts the message to.")
    private String requestUri = "/";
    @Deprecated
    @UriParam(enums = "application/edifact,application/edi-x12,application/edi-consent,application/xml",
              description = "The content type of EDI message. One of application/edifact, application/edi-x12, "
                            + "application/edi-consent, application/xml. client/send uses this value only when "
                            + "ediMessageContentType is not set.")
    @Metadata(deprecationNote = "Use ediMessageContentType instead")
    private String ediMessageType;
    @UriParam(defaultValue = "us-ascii",
              description = "The charset of the EDI message, added as the charset parameter of its content type and used to "
                            + "encode a text body. When not set, text is encoded as US-ASCII and the content type has no "
                            + "charset parameter.")
    private String ediMessageCharset;
    @UriParam(description = "The Content-Transfer-Encoding of the EDI message: 7bit, 8bit, binary, base64 or "
                            + "quoted-printable. When not set, the EDI message is not encoded.")
    private String ediMessageTransferEncoding;
    @UriParam(description = "The structure of the AS2 message that client/send sends: whether, and in which order, the EDI "
                            + "message is signed, compressed and encrypted. One of PLAIN, SIGNED, ENCRYPTED, SIGNED_ENCRYPTED "
                            + "(signed, then encrypted), PLAIN_COMPRESSED, COMPRESSED_SIGNED (compressed, then signed), "
                            + "SIGNED_COMPRESSED (signed, then compressed), ENCRYPTED_COMPRESSED (compressed, then encrypted), "
                            + "ENCRYPTED_COMPRESSED_SIGNED (compressed, signed, then encrypted) or ENCRYPTED_SIGNED_COMPRESSED "
                            + "(signed, compressed, then encrypted).")
    private AS2MessageStructure as2MessageStructure;
    @UriParam(description = "For client/send, the value of the Subject header of the message. For server/listen, a prefix "
                            + "put before the subject of the received message in the Subject header of the receipt (MDN) "
                            + "returned in the response, in place of the default prefix MDN Response To:")
    private String subject;
    @UriParam(description = "For client/send, the value of the From header of the message: the RFC 2822 address of the "
                            + "sender. For server/listen, the value of the From header of the receipt (MDN) returned in the "
                            + "response; when not set, the value of the server option is used.")
    private String from;
    @UriParam(description = "The value of the AS2-From header of the message that client/send sends: the AS2 name of the "
                            + "sender.")
    private String as2From;
    @UriParam(description = "The value of the AS2-To header of the message that client/send sends: the AS2 name of the "
                            + "recipient.")
    private String as2To;
    @UriParam(label = "security",
              description = "The signature algorithm. client/send signs the EDI message with it in a signed "
                            + "as2MessageStructure, and server/listen signs the receipt (MDN) with it when the sender asks for "
                            + "a signed receipt.")
    private AS2SignatureAlgorithm signingAlgorithm;
    @UriParam(label = "security",
              description = "The certificate chain of the signer, whose first certificate belongs to signingPrivateKey. "
                            + "client/send uses it to sign the EDI message in a signed as2MessageStructure, and server/listen "
                            + "to sign the receipt (MDN) when the sender asks for a signed receipt.")
    private Certificate[] signingCertificateChain;
    @UriParam(label = "security",
              description = "The private key used to sign. client/send signs the EDI message with it in a signed "
                            + "as2MessageStructure, and server/listen signs the receipt (MDN) with it when the sender asks for "
                            + "a signed receipt.")
    private PrivateKey signingPrivateKey;
    @UriParam(description = "The algorithm that client/send uses to compress the EDI message in a compressed "
                            + "as2MessageStructure.")
    private AS2CompressionAlgorithm compressionAlgorithm;
    @UriParam(description = "The value of the Disposition-Notification-To header. Assigning a value to this "
                            + "parameter requests a message disposition notification (MDN) for the AS2 message.")
    private String dispositionNotificationTo;
    @UriParam(label = "security",
              description = "The message integrity check (MIC) algorithms, in order of preference and separated by commas "
                            + "(for example sha1,md5), that client/send asks the partner to use for a signed receipt (MDN). "
                            + "Used only together with dispositionNotificationTo; when not set, an unsigned receipt is "
                            + "requested.")
    private String signedReceiptMicAlgorithms;
    @UriParam(label = "security",
              description = "The algorithm that client/send uses to encrypt the EDI message in an encrypted "
                            + "as2MessageStructure.")
    private AS2EncryptionAlgorithm encryptingAlgorithm;
    @UriParam(label = "security",
              description = "The certificate chain of the recipient, whose first certificate client/send uses to encrypt the "
                            + "EDI message in an encrypted as2MessageStructure.")
    private Certificate[] encryptingCertificateChain;
    @UriParam(label = "security",
              description = "The private key that server/listen uses to decrypt the encrypted messages it receives.")
    private PrivateKey decryptingPrivateKey;
    @UriParam(description = "The Velocity template of the human-readable text of the receipts (MDNs) that server/listen "
                            + "sends. The template can use $requestHeaders and $responseHeaders (maps of the headers), "
                            + "$dispositionType and $dispositionModifier. When not set, a default template is used that lists "
                            + "the Message-ID, Subject, Date, AS2-From and AS2-To of the received message and the disposition.")
    private String mdnMessageTemplate;
    @UriParam(description = "The file name that client/send puts in the Content-Disposition header (attachment; "
                            + "filename=...) of the EDI message. When not set, no Content-Disposition header is sent.")
    private String attachedFileName;
    @UriParam(defaultValue = "5s",
              description = "The socket timeout (SO_TIMEOUT) of the client connections: how long the client waits for data "
                            + "from the partner, such as the response.")
    private Duration httpSocketTimeout = Duration.ofSeconds(5);
    @UriParam(defaultValue = "5s",
              description = "How long the client waits to open a connection to the partner, or to the HTTP proxy when one is "
                            + "set.")
    private Duration httpConnectionTimeout = Duration.ofSeconds(5);
    @UriParam(defaultValue = "5", description = "The maximum number of connections in the connection pool of the client.")
    private Integer httpConnectionPoolSize = 5;
    @UriParam(defaultValue = "15m",
              description = "How long the client keeps an idle connection in its pool for reuse. A Keep-Alive header with a "
                            + "timeout in the response of the partner takes precedence.")
    private Duration httpConnectionPoolTtl = Duration.ofMinutes(15);
    @UriParam(label = "security",
              description = "The certificates of the partner that server/listen validates the signature of the received "
                            + "messages with. When not set, the signature is not validated, and signatureVerificationRequired "
                            + "decides whether a signed message is delivered.")
    private Certificate[] validateSigningCertificateChain;
    @UriParam(label = "security",
              description = "Whether to reject an inbound signed AS2 message that cannot be verified because no "
                            + "validateSigningCertificateChain is configured (server only). When false (default), such a "
                            + "message is delivered after logging a warning. When true, the message is rejected instead of "
                            + "being delivered without verifying its signature. Has no effect when "
                            + "validateSigningCertificateChain is set (signatures are always validated then) or for unsigned "
                            + "messages.")
    private boolean signatureVerificationRequired;
    @UriParam(label = "security",
              description = "The SSL context for TLS. With it, the client connects to the partner with https, and the "
                            + "server/listen and receipt/receive consumers accept TLS connections. server/listen also uses it "
                            + "to deliver asynchronous MDNs over https.")
    private SSLContext sslContext;
    @UriParam(label = "security",
              description = "Comma separated list of hosts an asynchronous MDN may be delivered to. The delivery "
                            + "address is chosen by the sender of the AS2 message, so this is the list of "
                            + "destinations the operator vouches for. Each entry is a host with an optional port in "
                            + "host:port form; an IPv6 literal is written in square brackets, as in a URL, optionally "
                            + "followed by :port. A bare-host entry (for example partner.example) matches only the "
                            + "default port for the scheme (80 or 443), so a non-default port is listed explicitly "
                            + "(for example partner.example:8443). When set, an asynchronous MDN whose delivery "
                            + "address is not on the list is refused, and the configured "
                            + "mdnUserName/mdnPassword/mdnAccessToken are attached only to an address on the list. "
                            + "When not set, the MDN is still delivered to the sender-supplied address but no "
                            + "credentials are attached. The option applies to the consumer endpoint it is set on: "
                            + "consumers sharing a serverPortNumber each apply their own list.")
    private String asyncMdnAllowedHosts;
    @UriParam(label = "security",
              description = "Whether an asynchronous MDN may only be delivered over https. The delivery address, "
                            + "including its scheme, is chosen by the sender of the AS2 message; by default both http "
                            + "and https are accepted. When set to true, an asynchronous MDN whose delivery address "
                            + "does not use https is refused, before the connection is opened and before the "
                            + "configured mdnUserName/mdnPassword/mdnAccessToken are attached, so the credentials are "
                            + "never sent in cleartext to a sender-chosen address. The option applies to the consumer "
                            + "endpoint it is set on: consumers sharing a serverPortNumber each apply their own "
                            + "value.")
    private boolean asyncMdnRequireHttps;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "If enabled and an Exchange failed processing on the consumer side (server listen or "
                            + "receipt receive), the HTTP response only says that the message or the receipt could "
                            + "not be processed, and not the message of the exception.")
    private boolean muteException = true;
    // If you use localhost-based AS2 server, you don't need to specify a hostnameVerifier
    @UriParam(label = "security",
              description = "The hostname verifier that the client uses for the TLS connection to the partner, in place of "
                            + "the default hostname verification. Used only with sslContext.")
    private HostnameVerifier hostnameVerifier;
    @UriParam(label = "security",
              description = "The SSL context parameters that create the sslContext when sslContext is not set. They take "
                            + "precedence over the sslContextParameters of the component.")
    private SSLContextParameters sslContextParameters;
    @UriParam(label = "security",
              description = "The keystore with the own keys of the endpoint, from which signingKeyAlias and "
                            + "decryptingKeyAlias take the entries that sign and decrypt. A resource loaded from the classpath "
                            + "by default; use the file: prefix for a file. signingPrivateKey, signingCertificateChain and "
                            + "decryptingPrivateKey take precedence when they are set.")
    private String keyStore;
    @UriParam(label = "security", defaultValue = "PKCS12", description = "The type of the keyStore, such as PKCS12 or JKS.")
    private String keyStoreType = "PKCS12";
    @UriParam(label = "security", security = "secret", description = "The password of the keyStore.")
    private String keyStorePassword;
    @UriParam(label = "security", security = "secret",
              description = "The password of the private key entries in the keyStore. When not set, keyStorePassword is "
                            + "used.")
    private String keyPassword;
    @UriParam(label = "security",
              description = "The alias of the private key entry in the keyStore that signs: it sets signingPrivateKey and "
                            + "signingCertificateChain. client/send signs the EDI message with it in a signed "
                            + "as2MessageStructure, and server/listen signs the receipt (MDN) with it when the sender asks for "
                            + "a signed receipt.")
    private String signingKeyAlias;
    @UriParam(label = "security",
              description = "The alias of the private key entry in the keyStore that server/listen decrypts the received "
                            + "messages with: it sets decryptingPrivateKey. When not set, the entry of signingKeyAlias is "
                            + "used.")
    private String decryptingKeyAlias;
    @UriParam(label = "security",
              description = "The keystore with the certificates of the AS2 partner, from which encryptingCertificateAlias and "
                            + "validateSigningCertificateAlias take the certificates. A resource loaded from the classpath by "
                            + "default; use the file: prefix for a file.")
    private String trustStore;
    @UriParam(label = "security", defaultValue = "PKCS12",
              description = "The type of the trustStore, such as PKCS12 or JKS.")
    private String trustStoreType = "PKCS12";
    @UriParam(label = "security", security = "secret", description = "The password of the trustStore.")
    private String trustStorePassword;
    @UriParam(label = "security",
              description = "The alias of the certificate of the partner in the trustStore that client/send encrypts the EDI "
                            + "message with: it sets encryptingCertificateChain.")
    private String encryptingCertificateAlias;
    @UriParam(label = "security",
              description = "The certificate of the partner that client/send encrypts the EDI message with: a resource with "
                            + "one or more X.509 certificates in PEM or DER format, the partner's certificate first. It sets "
                            + "encryptingCertificateChain. Loaded from the classpath by default; use the file: prefix for a "
                            + "file.")
    private String encryptingCertificateResource;
    @UriParam(label = "security",
              description = "The alias of the certificate of the partner in the trustStore that server/listen validates the "
                            + "signature of the received messages with: it sets validateSigningCertificateChain.")
    private String validateSigningCertificateAlias;
    @UriParam(label = "security",
              description = "The certificate of the partner that server/listen validates the signature of the received "
                            + "messages with: a resource with one or more X.509 certificates in PEM or DER format. It sets "
                            + "validateSigningCertificateChain. Loaded from the classpath by default; use the file: prefix for "
                            + "a file.")
    private String validateSigningCertificateResource;
    @UriParam(description = "The port that the receipt/receive consumer listens on for asynchronous receipts (MDNs).")
    private Integer asyncMdnPortNumber;
    @UriParam(description = "The URL that client/send asks the partner to send the receipt (MDN) to asynchronously, sent in "
                            + "the Receipt-Delivery-Option header; a receipt/receive consumer can receive it there. When not "
                            + "set, the receipt comes back in the response. A receipt is requested only with "
                            + "dispositionNotificationTo.")
    private String receiptDeliveryOption;
    @UriParam(label = "security", security = "secret",
              description = "The user name for basic authentication of the client. When userName and password are both set, "
                            + "basic authentication is used instead of accessToken.")
    private String userName;
    @UriParam(label = "security", security = "secret", description = "The password for basic authentication of the client.")
    private String password;
    @UriParam(label = "security", security = "secret",
              description = "The access token for bearer authentication of the client. Used only when userName and password "
                            + "are not both set.")
    private String accessToken;
    @UriParam(defaultValue = "false", label = "producer",
              description = "Whether the client sends the Expect: 100-continue header, so that it sends the headers first "
                            + "and waits for a 100 Continue response from the partner before it sends the body. A partner that "
                            + "does not answer with 100 Continue delays each message by up to 3 seconds.")
    private boolean expectContinue;
    @UriParam(label = "producer,proxy",
              description = "The host name of an HTTP proxy the client sends its AS2 messages through. The "
                            + "connection to the proxy is plain http; when an SSL context is configured, the AS2 "
                            + "message goes through a CONNECT tunnel to the target.")
    private String proxyHost;
    @UriParam(label = "producer,proxy",
              description = "The port number of the HTTP proxy.")
    private Integer proxyPort;
    @UriParam(label = "producer,proxy", security = "secret",
              description = "The user name for basic authentication with the HTTP proxy. The credentials are sent "
                            + "to the proxy only.")
    private String proxyAuthUsername;
    @UriParam(label = "producer,proxy", security = "secret",
              description = "The password for basic authentication with the HTTP proxy.")
    private String proxyAuthPassword;
    @UriParam(label = "security", security = "secret",
              description = "The user name that is used by the server for basic authentication when it sends an async MDN. "
                            + "If options for basic authentication and bearer authentication are both set then basic "
                            + "authentication takes precedence. The option applies to the consumer endpoint it is set on: "
                            + "consumers sharing a serverPortNumber each send their async MDNs with their own values.")
    private String mdnUserName;
    @UriParam(label = "security", security = "secret",
              description = "The password that is used by the server for basic authentication when it sends an "
                            + "async MDN. The option applies to the consumer endpoint it is set on, like mdnUserName.")
    private String mdnPassword;
    @UriParam(label = "security", security = "secret",
              description = "The access token that is used by the server when it sends an async MDN. The option "
                            + "applies to the consumer endpoint it is set on, like mdnUserName.")
    private String mdnAccessToken;

    public AS2ApiName getApiName() {
        return apiName;
    }

    /**
     * The API to use: client sends EDI messages, server receives them, and receipt receives the asynchronous receipts
     * (MDNs) that a client asked for.
     */
    public void setApiName(AS2ApiName apiName) {
        this.apiName = apiName;
    }

    public String getMethodName() {
        return methodName;
    }

    /**
     * The method of the API: send for client, listen for server and receive for receipt.
     */
    public void setMethodName(String methodName) {
        this.methodName = methodName;
    }

    public String getAs2Version() {
        return as2Version;
    }

    /**
     * The AS2 version that the endpoint sends in the AS2-Version header of its messages and receipts (MDNs).
     */
    public void setAs2Version(String as2Version) {
        if (!as2Version.equals("1.0") && !as2Version.equals("1.1")) {
            throw new IllegalArgumentException(
                    String.format(
                            "Value '%s' of configuration parameter 'as2Version' must be either '1.0' or '1.1'", as2Version));
        }
        this.as2Version = as2Version;
    }

    public String getUserAgent() {
        return userAgent;
    }

    /**
     * The value of the User-Agent header of the messages that the client sends.
     */
    public void setUserAgent(String userAgent) {
        this.userAgent = userAgent;
    }

    public String getServer() {
        return server;
    }

    /**
     * The value of the Server header of the responses of the server/listen consumer. It is also the From header of the
     * receipts (MDNs) returned in the response when from is not set.
     */
    public void setServer(String server) {
        this.server = server;
    }

    public String getServerFqdn() {
        return serverFqdn;
    }

    /**
     * The fully qualified domain name (FQDN) of the server, used as the domain part of the Message-ID of the receipts
     * (MDNs) that the server/listen consumer sends.
     */
    public void setServerFqdn(String serverFqdn) {
        if (serverFqdn == null) {
            throw new RuntimeCamelException("Parameter 'serverFqdn' can not be null");
        }
        this.serverFqdn = serverFqdn;
    }

    public String getTargetHostname() {
        return targetHostname;
    }

    /**
     * The host name or IP address of the AS2 partner that the client sends to.
     */
    public void setTargetHostname(String targetHostname) {
        if (targetHostname == null) {
            throw new RuntimeCamelException("Parameter 'targetHostname' can not be null");
        }
        this.targetHostname = targetHostname;
    }

    public int getTargetPortNumber() {
        return targetPortNumber;
    }

    /**
     * The port of the AS2 partner that the client sends to. The default 80 also applies when an sslContext makes the
     * connection https. Set -1 to use the default port of the scheme: 80 for http, 443 for https.
     */
    public void setTargetPortNumber(Integer targetPortNumber) {
        this.targetPortNumber = targetPortNumber;
    }

    public String getClientFqdn() {
        return clientFqdn;
    }

    /**
     * The fully qualified domain name (FQDN) of the client, used as the domain part of the Message-ID of the messages
     * that the client sends.
     */
    public void setClientFqdn(String clientFqdn) {
        if (clientFqdn == null) {
            throw new RuntimeCamelException("Parameter 'clientFqdn' can not be null");
        }
        this.clientFqdn = clientFqdn;
    }

    public Integer getServerPortNumber() {
        return serverPortNumber;
    }

    /**
     * The port that the server/listen consumer listens on. The consumers with the same port share one listener.
     */
    public void setServerPortNumber(Integer serverPortNumber) {
        this.serverPortNumber = serverPortNumber;
    }

    public String getRequestUri() {
        return requestUri;
    }

    /**
     * The request URI (path) on the AS2 partner that the client posts the message to.
     */
    public void setRequestUri(String requestUri) {
        this.requestUri = requestUri;
    }

    @Deprecated
    public String getEdiMessageType() {
        return ediMessageType;
    }

    /**
     * The content type of EDI message. One of application/edifact, application/edi-x12, application/edi-consent,
     * application/xml. client/send uses this value only when ediMessageContentType is not set.
     */
    @Deprecated
    public void setEdiMessageType(String ediMessageType) {
        this.ediMessageType = ediMessageType;
    }

    public String getEdiMessageCharset() {
        return ediMessageCharset;
    }

    /**
     * The charset of the EDI message, added as the charset parameter of its content type and used to encode a text
     * body. When not set, text is encoded as US-ASCII and the content type has no charset parameter.
     */
    public void setEdiMessageCharset(String ediMessageCharset) {
        this.ediMessageCharset = ediMessageCharset;
    }

    public String getEdiMessageTransferEncoding() {
        return ediMessageTransferEncoding;
    }

    /**
     * The Content-Transfer-Encoding of the EDI message: 7bit, 8bit, binary, base64 or quoted-printable. When not set,
     * the EDI message is not encoded.
     */
    public void setEdiMessageTransferEncoding(String ediMessageTransferEncoding) {
        this.ediMessageTransferEncoding = ediMessageTransferEncoding;
    }

    public AS2MessageStructure getAs2MessageStructure() {
        return as2MessageStructure;
    }

    /**
     * The structure of the AS2 message that client/send sends: whether, and in which order, the EDI message is signed,
     * compressed and encrypted. One of PLAIN, SIGNED, ENCRYPTED, SIGNED_ENCRYPTED (signed, then encrypted),
     * PLAIN_COMPRESSED, COMPRESSED_SIGNED (compressed, then signed), SIGNED_COMPRESSED (signed, then compressed),
     * ENCRYPTED_COMPRESSED (compressed, then encrypted), ENCRYPTED_COMPRESSED_SIGNED (compressed, signed, then
     * encrypted) or ENCRYPTED_SIGNED_COMPRESSED (signed, compressed, then encrypted).
     */
    public void setAs2MessageStructure(AS2MessageStructure as2MessageStructure) {
        this.as2MessageStructure = as2MessageStructure;
    }

    public String getSubject() {
        return subject;
    }

    /**
     * For client/send, the value of the Subject header of the message. For server/listen, a prefix put before the
     * subject of the received message in the Subject header of the receipt (MDN) returned in the response, in place of
     * the default prefix MDN Response To:
     */
    public void setSubject(String subject) {
        this.subject = subject;
    }

    public String getFrom() {
        return from;
    }

    /**
     * For client/send, the value of the From header of the message: the RFC 2822 address of the sender. For
     * server/listen, the value of the From header of the receipt (MDN) returned in the response; when not set, the
     * value of the server option is used.
     */
    public void setFrom(String from) {
        this.from = from;
    }

    public String getAs2From() {
        return as2From;
    }

    /**
     * The value of the AS2-From header of the message that client/send sends: the AS2 name of the sender.
     */
    public void setAs2From(String as2From) {
        this.as2From = as2From;
    }

    public String getAs2To() {
        return as2To;
    }

    /**
     * The value of the AS2-To header of the message that client/send sends: the AS2 name of the recipient.
     */
    public void setAs2To(String as2To) {
        this.as2To = as2To;
    }

    public AS2SignatureAlgorithm getSigningAlgorithm() {
        return signingAlgorithm;
    }

    /**
     * The signature algorithm. client/send signs the EDI message with it in a signed as2MessageStructure, and
     * server/listen signs the receipt (MDN) with it when the sender asks for a signed receipt.
     */
    public void setSigningAlgorithm(AS2SignatureAlgorithm signingAlgorithm) {
        this.signingAlgorithm = signingAlgorithm;
    }

    public Certificate[] getSigningCertificateChain() {
        return signingCertificateChain;
    }

    /**
     * The certificate chain of the signer, whose first certificate belongs to signingPrivateKey. client/send uses it to
     * sign the EDI message in a signed as2MessageStructure, and server/listen to sign the receipt (MDN) when the sender
     * asks for a signed receipt.
     */
    public void setSigningCertificateChain(Certificate[] signingCertificateChain) {
        this.signingCertificateChain = signingCertificateChain;
    }

    public PrivateKey getSigningPrivateKey() {
        return signingPrivateKey;
    }

    /**
     * The private key used to sign. client/send signs the EDI message with it in a signed as2MessageStructure, and
     * server/listen signs the receipt (MDN) with it when the sender asks for a signed receipt.
     */
    public void setSigningPrivateKey(PrivateKey signingPrivateKey) {
        this.signingPrivateKey = signingPrivateKey;
    }

    public AS2CompressionAlgorithm getCompressionAlgorithm() {
        return compressionAlgorithm;
    }

    /**
     * The algorithm that client/send uses to compress the EDI message in a compressed as2MessageStructure.
     */
    public void setCompressionAlgorithm(AS2CompressionAlgorithm compressionAlgorithm) {
        this.compressionAlgorithm = compressionAlgorithm;
    }

    public String getDispositionNotificationTo() {
        return dispositionNotificationTo;
    }

    /**
     * The value of the Disposition-Notification-To header. Assigning a value to this parameter requests a message
     * disposition notification (MDN) for the AS2 message.
     */
    public void setDispositionNotificationTo(String dispositionNotificationTo) {
        this.dispositionNotificationTo = dispositionNotificationTo;
    }

    public String getSignedReceiptMicAlgorithms() {
        return signedReceiptMicAlgorithms;
    }

    /**
     * The message integrity check (MIC) algorithms, in order of preference and separated by commas (for example
     * sha1,md5), that client/send asks the partner to use for a signed receipt (MDN). Used only together with
     * dispositionNotificationTo; when not set, an unsigned receipt is requested.
     */
    public void setSignedReceiptMicAlgorithms(String signedReceiptMicAlgorithms) {
        this.signedReceiptMicAlgorithms = signedReceiptMicAlgorithms;
    }

    public AS2EncryptionAlgorithm getEncryptingAlgorithm() {
        return encryptingAlgorithm;
    }

    /**
     * The algorithm that client/send uses to encrypt the EDI message in an encrypted as2MessageStructure.
     */
    public void setEncryptingAlgorithm(AS2EncryptionAlgorithm encryptingAlgorithm) {
        this.encryptingAlgorithm = encryptingAlgorithm;
    }

    public Certificate[] getEncryptingCertificateChain() {
        return encryptingCertificateChain;
    }

    /**
     * The certificate chain of the recipient, whose first certificate client/send uses to encrypt the EDI message in an
     * encrypted as2MessageStructure.
     */
    public void setEncryptingCertificateChain(Certificate[] signingCertificateChain) {
        this.encryptingCertificateChain = signingCertificateChain;
    }

    public PrivateKey getDecryptingPrivateKey() {
        return decryptingPrivateKey;
    }

    /**
     * The private key that server/listen uses to decrypt the encrypted messages it receives.
     */
    public void setDecryptingPrivateKey(PrivateKey signingPrivateKey) {
        this.decryptingPrivateKey = signingPrivateKey;
    }

    public String getMdnMessageTemplate() {
        return mdnMessageTemplate;
    }

    /**
     * The Velocity template of the human-readable text of the receipts (MDNs) that server/listen sends. The template
     * can use $requestHeaders and $responseHeaders (maps of the headers), $dispositionType and $dispositionModifier.
     * When not set, a default template is used that lists the Message-ID, Subject, Date, AS2-From and AS2-To of the
     * received message and the disposition.
     */
    public void setMdnMessageTemplate(String mdnMessageTemplate) {
        this.mdnMessageTemplate = mdnMessageTemplate;
    }

    public String getAttachedFileName() {
        return attachedFileName;
    }

    /**
     * The file name that client/send puts in the Content-Disposition header (attachment; filename=...) of the EDI
     * message. When not set, no Content-Disposition header is sent.
     */
    public void setAttachedFileName(String attachedFileName) {
        this.attachedFileName = attachedFileName;
    }

    public Duration getHttpSocketTimeout() {
        return httpSocketTimeout;
    }

    /**
     * The socket timeout (SO_TIMEOUT) of the client connections: how long the client waits for data from the partner,
     * such as the response.
     */
    public void setHttpSocketTimeout(Duration httpSocketTimeout) {
        this.httpSocketTimeout = httpSocketTimeout;
    }

    public Duration getHttpConnectionTimeout() {
        return httpConnectionTimeout;
    }

    /**
     * How long the client waits to open a connection to the partner, or to the HTTP proxy when one is set.
     */
    public void setHttpConnectionTimeout(Duration httpConnectionTimeout) {
        this.httpConnectionTimeout = httpConnectionTimeout;
    }

    public Integer getHttpConnectionPoolSize() {
        return httpConnectionPoolSize;
    }

    /**
     * The maximum number of connections in the connection pool of the client.
     */
    public void setHttpConnectionPoolSize(Integer httpConnectionPoolSize) {
        this.httpConnectionPoolSize = httpConnectionPoolSize;
    }

    public Duration getHttpConnectionPoolTtl() {
        return httpConnectionPoolTtl;
    }

    /**
     * How long the client keeps an idle connection in its pool for reuse. A Keep-Alive header with a timeout in the
     * response of the partner takes precedence.
     */
    public void setHttpConnectionPoolTtl(Duration httpConnectionPoolTtl) {
        this.httpConnectionPoolTtl = httpConnectionPoolTtl;
    }

    public Certificate[] getValidateSigningCertificateChain() {
        return validateSigningCertificateChain;
    }

    /**
     * The certificates of the partner that server/listen validates the signature of the received messages with. When
     * not set, the signature is not validated, and signatureVerificationRequired decides whether a signed message is
     * delivered.
     */
    public void setValidateSigningCertificateChain(Certificate[] validateSigningCertificateChain) {
        this.validateSigningCertificateChain = validateSigningCertificateChain;
    }

    public boolean isSignatureVerificationRequired() {
        return signatureVerificationRequired;
    }

    /**
     * Whether to reject an inbound signed AS2 message that cannot be verified because no
     * validateSigningCertificateChain is configured (server only). When false (default), such a message is delivered
     * after logging a warning. When true, the message is rejected instead of being delivered without verifying its
     * signature. Has no effect when validateSigningCertificateChain is set (signatures are always validated then) or
     * for unsigned messages.
     */
    public void setSignatureVerificationRequired(boolean signatureVerificationRequired) {
        this.signatureVerificationRequired = signatureVerificationRequired;
    }

    public SSLContext getSslContext() {
        return sslContext;
    }

    /**
     * The SSL context for TLS. With it, the client connects to the partner with https, and the server/listen and
     * receipt/receive consumers accept TLS connections. server/listen also uses it to deliver asynchronous MDNs over
     * https.
     */
    public void setSslContext(SSLContext sslContext) {
        this.sslContext = sslContext;
    }

    public HostnameVerifier getHostnameVerifier() {
        return hostnameVerifier;
    }

    /**
     * The hostname verifier that the client uses for the TLS connection to the partner, in place of the default
     * hostname verification. Used only with sslContext.
     */
    public void setHostnameVerifier(HostnameVerifier hostnameVerifier) {
        this.hostnameVerifier = hostnameVerifier;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * The SSL context parameters that create the sslContext when sslContext is not set. They take precedence over the
     * sslContextParameters of the component.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public String getKeyStore() {
        return keyStore;
    }

    /**
     * The keystore with the own keys of the endpoint, from which signingKeyAlias and decryptingKeyAlias take the
     * entries that sign and decrypt. A resource loaded from the classpath by default; use the file: prefix for a file.
     * signingPrivateKey, signingCertificateChain and decryptingPrivateKey take precedence when they are set.
     */
    public void setKeyStore(String keyStore) {
        this.keyStore = keyStore;
    }

    public String getKeyStoreType() {
        return keyStoreType;
    }

    /**
     * The type of the keyStore, such as PKCS12 or JKS.
     */
    public void setKeyStoreType(String keyStoreType) {
        this.keyStoreType = keyStoreType;
    }

    public String getKeyStorePassword() {
        return keyStorePassword;
    }

    /**
     * The password of the keyStore.
     */
    public void setKeyStorePassword(String keyStorePassword) {
        this.keyStorePassword = keyStorePassword;
    }

    public String getKeyPassword() {
        return keyPassword;
    }

    /**
     * The password of the private key entries in the keyStore. When not set, keyStorePassword is used.
     */
    public void setKeyPassword(String keyPassword) {
        this.keyPassword = keyPassword;
    }

    public String getSigningKeyAlias() {
        return signingKeyAlias;
    }

    /**
     * The alias of the private key entry in the keyStore that signs: it sets signingPrivateKey and
     * signingCertificateChain. client/send signs the EDI message with it in a signed as2MessageStructure, and
     * server/listen signs the receipt (MDN) with it when the sender asks for a signed receipt.
     */
    public void setSigningKeyAlias(String signingKeyAlias) {
        this.signingKeyAlias = signingKeyAlias;
    }

    public String getDecryptingKeyAlias() {
        return decryptingKeyAlias;
    }

    /**
     * The alias of the private key entry in the keyStore that server/listen decrypts the received messages with: it
     * sets decryptingPrivateKey. When not set, the entry of signingKeyAlias is used.
     */
    public void setDecryptingKeyAlias(String decryptingKeyAlias) {
        this.decryptingKeyAlias = decryptingKeyAlias;
    }

    public String getTrustStore() {
        return trustStore;
    }

    /**
     * The keystore with the certificates of the AS2 partner, from which encryptingCertificateAlias and
     * validateSigningCertificateAlias take the certificates. A resource loaded from the classpath by default; use the
     * file: prefix for a file.
     */
    public void setTrustStore(String trustStore) {
        this.trustStore = trustStore;
    }

    public String getTrustStoreType() {
        return trustStoreType;
    }

    /**
     * The type of the trustStore, such as PKCS12 or JKS.
     */
    public void setTrustStoreType(String trustStoreType) {
        this.trustStoreType = trustStoreType;
    }

    public String getTrustStorePassword() {
        return trustStorePassword;
    }

    /**
     * The password of the trustStore.
     */
    public void setTrustStorePassword(String trustStorePassword) {
        this.trustStorePassword = trustStorePassword;
    }

    public String getEncryptingCertificateAlias() {
        return encryptingCertificateAlias;
    }

    /**
     * The alias of the certificate of the partner in the trustStore that client/send encrypts the EDI message with: it
     * sets encryptingCertificateChain.
     */
    public void setEncryptingCertificateAlias(String encryptingCertificateAlias) {
        this.encryptingCertificateAlias = encryptingCertificateAlias;
    }

    public String getEncryptingCertificateResource() {
        return encryptingCertificateResource;
    }

    /**
     * The certificate of the partner that client/send encrypts the EDI message with: a resource with one or more X.509
     * certificates in PEM or DER format, the partner's certificate first. It sets encryptingCertificateChain. Loaded
     * from the classpath by default; use the file: prefix for a file.
     */
    public void setEncryptingCertificateResource(String encryptingCertificateResource) {
        this.encryptingCertificateResource = encryptingCertificateResource;
    }

    public String getValidateSigningCertificateAlias() {
        return validateSigningCertificateAlias;
    }

    /**
     * The alias of the certificate of the partner in the trustStore that server/listen validates the signature of the
     * received messages with: it sets validateSigningCertificateChain.
     */
    public void setValidateSigningCertificateAlias(String validateSigningCertificateAlias) {
        this.validateSigningCertificateAlias = validateSigningCertificateAlias;
    }

    public String getValidateSigningCertificateResource() {
        return validateSigningCertificateResource;
    }

    /**
     * The certificate of the partner that server/listen validates the signature of the received messages with: a
     * resource with one or more X.509 certificates in PEM or DER format. It sets validateSigningCertificateChain.
     * Loaded from the classpath by default; use the file: prefix for a file.
     */
    public void setValidateSigningCertificateResource(String validateSigningCertificateResource) {
        this.validateSigningCertificateResource = validateSigningCertificateResource;
    }

    public Integer getAsyncMdnPortNumber() {
        return asyncMdnPortNumber;
    }

    /**
     * The port that the receipt/receive consumer listens on for asynchronous receipts (MDNs).
     */
    public void setAsyncMdnPortNumber(Integer asyncMdnPortNumber) {
        this.asyncMdnPortNumber = asyncMdnPortNumber;
    }

    public String getReceiptDeliveryOption() {
        return receiptDeliveryOption;
    }

    /**
     * The URL that client/send asks the partner to send the receipt (MDN) to asynchronously, sent in the
     * Receipt-Delivery-Option header; a receipt/receive consumer can receive it there. When not set, the receipt comes
     * back in the response. A receipt is requested only with dispositionNotificationTo.
     */
    public void setReceiptDeliveryOption(String receiptDeliveryOption) {
        this.receiptDeliveryOption = receiptDeliveryOption;
    }

    public String getUserName() {
        return userName;
    }

    /**
     * The user name for basic authentication of the client. When userName and password are both set, basic
     * authentication is used instead of accessToken.
     */
    public void setUserName(String userName) {
        this.userName = userName;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password for basic authentication of the client.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getAccessToken() {
        return accessToken;
    }

    /**
     * The access token for bearer authentication of the client. Used only when userName and password are not both set.
     */
    public void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    public boolean isExpectContinue() {
        return expectContinue;
    }

    /**
     * Whether the client sends the Expect: 100-continue header, so that it sends the headers first and waits for a 100
     * Continue response from the partner before it sends the body. A partner that does not answer with 100 Continue
     * delays each message by up to 3 seconds.
     */
    public void setExpectContinue(boolean expectContinue) {
        this.expectContinue = expectContinue;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name of an HTTP proxy the client sends its AS2 messages through. The connection to the proxy is plain
     * http; when an SSL context is configured, the AS2 message goes through a CONNECT tunnel to the target.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port number of the HTTP proxy.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public String getProxyAuthUsername() {
        return proxyAuthUsername;
    }

    /**
     * The user name for basic authentication with the HTTP proxy. The credentials are sent to the proxy only.
     */
    public void setProxyAuthUsername(String proxyAuthUsername) {
        this.proxyAuthUsername = proxyAuthUsername;
    }

    public String getProxyAuthPassword() {
        return proxyAuthPassword;
    }

    /**
     * The password for basic authentication with the HTTP proxy.
     */
    public void setProxyAuthPassword(String proxyAuthPassword) {
        this.proxyAuthPassword = proxyAuthPassword;
    }

    public String getMdnUserName() {
        return mdnUserName;
    }

    /**
     * The user name that is used by the server for basic authentication when it sends an async MDN. If options for
     * basic authentication and bearer authentication are both set then basic authentication takes precedence. The
     * option applies to the consumer endpoint it is set on: consumers sharing a serverPortNumber each send their async
     * MDNs with their own values.
     */
    public void setMdnUserName(String mdnUserName) {
        this.mdnUserName = mdnUserName;
    }

    public String getMdnPassword() {
        return mdnPassword;
    }

    /**
     * The password that is used by the server for basic authentication when it sends an async MDN. The option applies
     * to the consumer endpoint it is set on, like mdnUserName.
     */
    public void setMdnPassword(String mdnPassword) {
        this.mdnPassword = mdnPassword;
    }

    public String getMdnAccessToken() {
        return mdnAccessToken;
    }

    /**
     * The access token that is used by the server when it sends an async MDN. The option applies to the consumer
     * endpoint it is set on, like mdnUserName.
     */
    public void setMdnAccessToken(String accessToken) {
        this.mdnAccessToken = accessToken;
    }

    public String getAsyncMdnAllowedHosts() {
        return asyncMdnAllowedHosts;
    }

    /**
     * Comma separated list of hosts an asynchronous MDN may be delivered to. The delivery address is chosen by the
     * sender of the AS2 message, so this is the list of destinations the operator vouches for. Each entry is a host
     * with an optional port in host:port form; an IPv6 literal is written in square brackets, as in a URL, optionally
     * followed by :port. A bare-host entry (for example partner.example) matches only the default port for the scheme
     * (80 or 443), so a non-default port is listed explicitly (for example partner.example:8443). When set, an
     * asynchronous MDN whose delivery address is not on the list is refused, and the configured
     * mdnUserName/mdnPassword/mdnAccessToken are attached only to an address on the list. When not set, the MDN is
     * still delivered to the sender-supplied address but no credentials are attached. The option applies to the
     * consumer endpoint it is set on: consumers sharing a serverPortNumber each apply their own list.
     */
    public void setAsyncMdnAllowedHosts(String asyncMdnAllowedHosts) {
        this.asyncMdnAllowedHosts = asyncMdnAllowedHosts;
    }

    public boolean isAsyncMdnRequireHttps() {
        return asyncMdnRequireHttps;
    }

    /**
     * Whether an asynchronous MDN may only be delivered over https. The delivery address, including its scheme, is
     * chosen by the sender of the AS2 message; by default both http and https are accepted. When set to true, an
     * asynchronous MDN whose delivery address does not use https is refused, before the connection is opened and before
     * the configured mdnUserName/mdnPassword/mdnAccessToken are attached, so the credentials are never sent in
     * cleartext to a sender-chosen address. The option applies to the consumer endpoint it is set on: consumers sharing
     * a serverPortNumber each apply their own value.
     */
    public void setAsyncMdnRequireHttps(boolean asyncMdnRequireHttps) {
        this.asyncMdnRequireHttps = asyncMdnRequireHttps;
    }

    public boolean isMuteException() {
        return muteException;
    }

    /**
     * If enabled and an Exchange failed processing on the consumer side (server listen or receipt receive), the HTTP
     * response only says that the message or the receipt could not be processed, and not the message of the exception.
     */
    public void setMuteException(boolean muteException) {
        this.muteException = muteException;
    }
}
