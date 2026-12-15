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
package org.apache.camel.component.snmp;

import java.net.URI;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultPollingEndpoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.snmp4j.PDU;
import org.snmp4j.mp.SnmpConstants;
import org.snmp4j.security.SecurityLevel;

/**
 * Poll and walk SNMP (Simple Network Management Protocol) devices, and send and receive SNMP traps.
 */
@UriEndpoint(firstVersion = "2.1.0", scheme = "snmp", title = "SNMP", syntax = "snmp:host:port",
             category = { Category.MONITORING }, headersClass = SnmpHeaderConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String", format = "xml",
                                   description = "The variable bindings of the response of a poll or of a trap as XML text: an"
                                                 + " snmp element with an entry of an oid and a value for each, and the"
                                                 + " community of a trap in the securityName header"),
           producerIn = @BodyType(value = Carrier.ANY,
                                  byOption = @BodyType.When(option = "type", value = "TRAP", carriers = Carrier.POJO,
                                                            javaType = "org.snmp4j.PDU"),
                                  description = "Not used by a POLL or GET_NEXT, which requests the oids. A TRAP sends the"
                                                + " body, which must be a PDU of SNMP4J for the snmpVersion: a PDUv1 for 0, the"
                                                + " default, a PDU for 1 and a ScopedPDU for 3. Another body fails"),
           producerOut = @BodyType(value = Carrier.POJO, javaType = "org.apache.camel.component.snmp.SnmpMessage",
                                   byOption = {
                                           @BodyType.When(option = "type", value = "GET_NEXT", carriers = Carrier.LIST,
                                                          javaType = "java.util.List<"
                                                                     + "org.apache.camel.component.snmp.SnmpMessage>"),
                                           @BodyType.When(option = "type", value = "TRAP", carriers = Carrier.UNCHANGED) },
                                   description = "The response of a POLL, or of a producer without type, as an SnmpMessage, a"
                                                 + " Camel message as the body, whose own body is the XML text of the consumer;"
                                                 + " it converts to that text. A List of them, one per step of the walk, for"
                                                 + " GET_NEXT. A TRAP leaves the body unchanged"))
public class SnmpEndpoint extends DefaultPollingEndpoint implements EndpointServiceLocation {

    public static final String DEFAULT_COMMUNITY = "public";
    public static final int DEFAULT_SNMP_VERSION = SnmpConstants.version1;
    public static final int DEFAULT_SNMP_RETRIES = 2;
    public static final int DEFAULT_SNMP_TIMEOUT = 1500;

    private static final Logger LOG = LoggerFactory.getLogger(SnmpEndpoint.class);

    private transient String serverAddress;

    @UriPath(description = "Hostname or IP address of the SNMP agent that the producer and the POLL consumer send to,"
                           + " or the local address that the TRAP consumer listens on.")
    @Metadata(required = true)
    private String host;
    @UriPath(description = "Port of the SNMP agent, or the local port that the TRAP consumer listens on. Without a port,"
                           + " the endpoint uses 162 for the type TRAP and 161 otherwise.")
    @Metadata(required = true)
    private Integer port;
    @UriParam(defaultValue = "udp", enums = "tcp,udp",
              description = "The transport of SNMP4J that the endpoint uses: udp or tcp.")
    private String protocol = "udp";
    @UriParam(defaultValue = "" + DEFAULT_SNMP_RETRIES,
              description = "How many times SNMP4J sends a request again when no response arrives within the timeout, so a"
                            + " request is sent at most retries + 1 times. Must be 0 or more. Used by the requests of the"
                            + " producer and the POLL consumer, not by traps.")
    private int retries = DEFAULT_SNMP_RETRIES;
    @UriParam(defaultValue = "" + DEFAULT_SNMP_TIMEOUT,
              description = "Milliseconds that SNMP4J waits for the response of a request before it sends the request"
                            + " again (see retries) or gives up, so a request without response takes up to timeout x"
                            + " (retries + 1). Without a response, the producer fails with a TimeoutException and the"
                            + " POLL consumer sends no message. Not used by traps.")
    private int timeout = DEFAULT_SNMP_TIMEOUT;
    @UriParam(defaultValue = "" + DEFAULT_SNMP_VERSION, enums = "0,1,3",
              description = "The SNMP version: 0 means SNMPv1, 1 means SNMPv2c and 3 means SNMPv3 (the version values of"
                            + " SnmpConstants in SNMP4J). The TRAP consumer receives only the traps of this version (with 0"
                            + " or 1 the SNMPv1 and SNMPv2c traps).")
    private int snmpVersion = DEFAULT_SNMP_VERSION;
    @UriParam(defaultValue = DEFAULT_COMMUNITY,
              description = "The community of the SNMPv1 and SNMPv2c requests and traps that the producer and the POLL"
                            + " consumer send. Not used with snmpVersion 3, and not by the TRAP consumer, which sets the"
                            + " community of a received trap in the securityName header.")
    private String snmpCommunity = DEFAULT_COMMUNITY;
    @UriParam(description = "Which operation to perform such as poll, trap, etc. The consumer supports TRAP "
                            + "(receive traps) and POLL (poll the oids). The producer supports TRAP (send the PDU of "
                            + "the body as a trap), POLL (a GET of the oids, also done when no type is set) and "
                            + "GET_NEXT (a walk of the oids, for the producer only).")
    private SnmpActionType type;
    @UriParam(label = "consumer", defaultValue = "60000", javaType = "java.time.Duration",
              description = "Milliseconds before the next poll.")
    private long delay = 60000;
    @UriParam(defaultValue = "" + SecurityLevel.AUTH_PRIV, enums = "1,2,3", label = "security",
              description = "The SNMPv3 security level: 1 (noAuthNoPriv) means no authentication and no privacy, 2"
                            + " (authNoPriv) authentication without privacy, and 3 (authPriv) authentication and privacy."
                            + " The producer and the POLL consumer send their requests with this level, and the TRAP"
                            + " consumer receives only the traps with at least this level. Used only with snmpVersion 3.")
    private int securityLevel = SecurityLevel.AUTH_PRIV;
    @UriParam(label = "security", security = "secret",
              description = "The SNMPv3 security name (the user of the USM) of the requests and traps. Required with"
                            + " snmpVersion 3, where the TRAP consumer receives only the traps of this user.")
    private String securityName;
    @UriParam(enums = "MD5,SHA1,HMAC128SHA224,HMAC192SHA256,HMAC256SHA384,HMAC384SHA512", label = "security",
              description = "The SNMPv3 authentication protocol of the user: MD5 (HMAC-MD5-96), SHA1 (HMAC-SHA-96),"
                            + " HMAC128SHA224 (HMAC-SHA-224), HMAC192SHA256 (HMAC-SHA-256), HMAC256SHA384 (HMAC-SHA-384)"
                            + " or HMAC384SHA512 (HMAC-SHA-512), see RFC 7860. Without it, the user has no authentication."
                            + " SNMP4J registers only the SHA-2 protocols by default: to use MD5 or SHA1, add them to the"
                            + " SecurityProtocols of SNMP4J, for example with"
                            + " SecurityProtocols.getInstance().addAuthenticationProtocol(new AuthSHA()).")
    private String authenticationProtocol;
    @UriParam(label = "security", security = "secret",
              description = "The SNMPv3 authentication passphrase of the user, used with the authenticationProtocol. SNMP4J"
                            + " requires at least 8 bytes (RFC 3414 section 11.2) when an authenticationProtocol is set,"
                            + " and otherwise fails with an IllegalArgumentException when the endpoint starts.")
    private String authenticationPassphrase;
    @UriParam(label = "security", security = "secret",
              description = "The SNMPv3 privacy (encryption) protocol of the user: DES, TRIDES (Triple DES), AES128,"
                            + " AES192 or AES256. Without it, the user supports only unencrypted messages.")
    private String privacyProtocol;
    @UriParam(label = "security", security = "secret",
              description = "The SNMPv3 privacy passphrase of the user, used with the privacyProtocol. SNMP4J requires at"
                            + " least 8 bytes (RFC 3414 section 11.2) when a privacyProtocol is set, and otherwise fails"
                            + " with an IllegalArgumentException when the endpoint starts.")
    private String privacyPassphrase;
    @UriParam(description = "The context name of the scoped PDU of the SNMPv3 requests of the producer and the POLL"
                            + " consumer. Used only with snmpVersion 3; not set by default (the default context).")
    private String snmpContextName;
    @UriParam(description = "The context engine ID of the scoped PDU of the SNMPv3 requests of the producer and the POLL"
                            + " consumer, as text whose characters are used as the octets of the ID (not hexadecimal)."
                            + " Used only with snmpVersion 3. When not set, SNMP4J uses the engine ID of the agent.")
    private String snmpContextEngineId;
    @UriParam(description = "The OIDs to request, as one OID or a comma-separated list in dotted notation, for example"
                            + " 1.3.6.1.2.1.1.3.0,1.3.6.1.2.1.1.5.0. The type POLL requests their values with a GET"
                            + " request and the type GET_NEXT walks the subtree of each. Not used by traps.")
    private OIDList oids = new OIDList();
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether the POLL consumer first walks the subtree of each OID (with the TreeUtils of SNMP4J)"
                            + " and then requests all the OIDs found in one GET request, instead of requesting the OIDs"
                            + " themselves.")
    private boolean treeList;

    /**
     * creates a snmp endpoint
     *
     * @param uri       the endpoint uri
     * @param component the component
     */
    public SnmpEndpoint(String uri, SnmpComponent component) {
        super(uri, component);
        super.setDelay(60000);
    }

    @Override
    public String getServiceUrl() {
        if (port != null) {
            return host + ":" + port;
        } else {
            return host;
        }
    }

    @Override
    public String getServiceProtocol() {
        return "snmp";
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        if (this.type == SnmpActionType.TRAP) {
            // As the SnmpTrapConsumer is not a polling consumer we don't need to call the configureConsumer here.
            return new SnmpTrapConsumer(this, processor);
        } else if (this.type == SnmpActionType.POLL) {
            SnmpOIDPoller answer = new SnmpOIDPoller(this, processor);
            configureConsumer(answer);
            return answer;
        } else {
            throw new IllegalArgumentException(
                    "The snmp consumer needs the type option set to TRAP or POLL, not " + this.type
                                               + " (GET_NEXT is for the producer)");
        }
    }

    @Override
    public Producer createProducer() throws Exception {
        if (this.type == SnmpActionType.TRAP) {
            return new SnmpTrapProducer(this);
        } else {
            // add the support: snmp walk (use snmp4j GET_NEXT)
            return new SnmpProducer(this, this.type);
        }
    }

    /**
     * creates an exchange for the given message
     *
     * @param  pdu the pdu
     * @return     an exchange
     */
    public Exchange createExchange(PDU pdu) {
        Exchange exchange = super.createExchange();
        exchange.setIn(new SnmpMessage(getCamelContext(), pdu));
        return exchange;
    }

    /**
     * creates and configures the endpoint
     *
     * @throws     Exception if unable to setup connection
     * @deprecated           use {@link #start()} instead
     */
    @Deprecated
    public void initiate() throws Exception {
        // noop
    }

    public SnmpActionType getType() {
        return this.type;
    }

    /**
     * Which operation to perform such as poll, trap, etc. The consumer supports TRAP (receive traps) and POLL (poll the
     * oids). The producer supports TRAP (send the PDU of the body as a trap), POLL (a GET of the oids, also done when
     * no type is set) and GET_NEXT (a walk of the oids, for the producer only).
     */
    public void setType(SnmpActionType type) {
        this.type = type;
    }

    public OIDList getOids() {
        return this.oids;
    }

    /**
     * The OIDs to request, as one OID or a comma-separated list in dotted notation, for example
     * 1.3.6.1.2.1.1.3.0,1.3.6.1.2.1.1.5.0. The type POLL requests their values with a GET request and the type GET_NEXT
     * walks the subtree of each. Not used by traps.
     */
    public void setOids(OIDList oids) {
        this.oids = oids;
    }

    public String getServerAddress() {
        return this.serverAddress;
    }

    public void setServerAddress(String serverAddress) {
        this.serverAddress = serverAddress;
    }

    public int getRetries() {
        return this.retries;
    }

    /**
     * How many times SNMP4J sends a request again when no response arrives within the timeout, so a request is sent at
     * most retries + 1 times. Must be 0 or more. Used by the requests of the producer and the POLL consumer, not by
     * traps.
     */
    public void setRetries(int retries) {
        this.retries = retries;
    }

    public int getTimeout() {
        return this.timeout;
    }

    /**
     * Milliseconds that SNMP4J waits for the response of a request before it sends the request again (see retries) or
     * gives up, so a request without response takes up to timeout x (retries + 1). Without a response, the producer
     * fails with a TimeoutException and the POLL consumer sends no message. Not used by traps.
     */
    public void setTimeout(int timeout) {
        this.timeout = timeout;
    }

    public int getSnmpVersion() {
        return this.snmpVersion;
    }

    /**
     * The SNMP version: 0 means SNMPv1, 1 means SNMPv2c and 3 means SNMPv3 (the version values of SnmpConstants in
     * SNMP4J). The TRAP consumer receives only the traps of this version (with 0 or 1 the SNMPv1 and SNMPv2c traps).
     */
    public void setSnmpVersion(int snmpVersion) {
        this.snmpVersion = snmpVersion;
    }

    public String getSnmpCommunity() {
        return this.snmpCommunity;
    }

    /**
     * The community of the SNMPv1 and SNMPv2c requests and traps that the producer and the POLL consumer send. Not used
     * with snmpVersion 3, and not by the TRAP consumer, which sets the community of a received trap in the securityName
     * header.
     */
    public void setSnmpCommunity(String snmpCommunity) {
        this.snmpCommunity = snmpCommunity;
    }

    public String getProtocol() {
        return this.protocol;
    }

    /**
     * The transport of SNMP4J that the endpoint uses: udp or tcp.
     */
    public void setProtocol(String protocol) {
        this.protocol = protocol;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        URI uri = URI.create(getEndpointUri());
        String host = uri.getHost();
        int port = uri.getPort();
        if (host == null || host.isBlank()) {
            host = "127.0.0.1";
        }
        if (port == -1) {
            if (getType() == SnmpActionType.TRAP) {
                port = 162; // default trap port
            } else {
                port = 161; // default snmp port of GET and GET_NEXT requests
            }
        }

        // set the address
        String address = String.format("%s:%s/%d", getProtocol(), host, port);
        LOG.debug("Using snmp address {}", address);
        setServerAddress(address);
    }

    public int getSecurityLevel() {
        return securityLevel;
    }

    /**
     * The SNMPv3 security level: 1 (noAuthNoPriv) means no authentication and no privacy, 2 (authNoPriv) authentication
     * without privacy, and 3 (authPriv) authentication and privacy. The producer and the POLL consumer send their
     * requests with this level, and the TRAP consumer receives only the traps with at least this level. Used only with
     * snmpVersion 3.
     */
    public void setSecurityLevel(int securityLevel) {
        this.securityLevel = securityLevel;
    }

    public String getSecurityName() {
        return securityName;
    }

    /**
     * The SNMPv3 security name (the user of the USM) of the requests and traps. Required with snmpVersion 3, where the
     * TRAP consumer receives only the traps of this user.
     */
    public void setSecurityName(String securityName) {
        this.securityName = securityName;
    }

    public String getAuthenticationProtocol() {
        return authenticationProtocol;
    }

    /**
     * The SNMPv3 authentication protocol of the user: MD5 (HMAC-MD5-96), SHA1 (HMAC-SHA-96), HMAC128SHA224
     * (HMAC-SHA-224), HMAC192SHA256 (HMAC-SHA-256), HMAC256SHA384 (HMAC-SHA-384) or HMAC384SHA512 (HMAC-SHA-512), see
     * RFC 7860. Without it, the user has no authentication. SNMP4J registers only the SHA-2 protocols by default: to
     * use MD5 or SHA1, add them to the SecurityProtocols of SNMP4J, for example with
     * SecurityProtocols.getInstance().addAuthenticationProtocol(new AuthSHA()).
     */
    public void setAuthenticationProtocol(String authenticationProtocol) {
        this.authenticationProtocol = authenticationProtocol;
    }

    public String getAuthenticationPassphrase() {
        return authenticationPassphrase;
    }

    /**
     * The SNMPv3 authentication passphrase of the user, used with the authenticationProtocol. SNMP4J requires at least
     * 8 bytes (RFC 3414 section 11.2) when an authenticationProtocol is set, and otherwise fails with an
     * IllegalArgumentException when the endpoint starts.
     */
    public void setAuthenticationPassphrase(String authenticationPassphrase) {
        this.authenticationPassphrase = authenticationPassphrase;
    }

    public String getPrivacyProtocol() {
        return privacyProtocol;
    }

    /**
     * The SNMPv3 privacy (encryption) protocol of the user: DES, TRIDES (Triple DES), AES128, AES192 or AES256. Without
     * it, the user supports only unencrypted messages.
     */
    public void setPrivacyProtocol(String privacyProtocol) {
        this.privacyProtocol = privacyProtocol;
    }

    public String getPrivacyPassphrase() {
        return privacyPassphrase;
    }

    /**
     * The SNMPv3 privacy passphrase of the user, used with the privacyProtocol. SNMP4J requires at least 8 bytes (RFC
     * 3414 section 11.2) when a privacyProtocol is set, and otherwise fails with an IllegalArgumentException when the
     * endpoint starts.
     */
    public void setPrivacyPassphrase(String privacyPassphrase) {
        this.privacyPassphrase = privacyPassphrase;
    }

    public String getSnmpContextName() {
        return snmpContextName;
    }

    /**
     * The context name of the scoped PDU of the SNMPv3 requests of the producer and the POLL consumer. Used only with
     * snmpVersion 3; not set by default (the default context).
     */
    public void setSnmpContextName(String snmpContextName) {
        this.snmpContextName = snmpContextName;
    }

    public String getSnmpContextEngineId() {
        return snmpContextEngineId;
    }

    /**
     * The context engine ID of the scoped PDU of the SNMPv3 requests of the producer and the POLL consumer, as text
     * whose characters are used as the octets of the ID (not hexadecimal). Used only with snmpVersion 3. When not set,
     * SNMP4J uses the engine ID of the agent.
     */
    public void setSnmpContextEngineId(String snmpContextEngineId) {
        this.snmpContextEngineId = snmpContextEngineId;
    }

    public boolean isTreeList() {
        return treeList;
    }

    /**
     * Whether the POLL consumer first walks the subtree of each OID (with the TreeUtils of SNMP4J) and then requests
     * all the OIDs found in one GET request, instead of requesting the OIDs themselves.
     */
    public void setTreeList(boolean treeList) {
        this.treeList = treeList;
    }

    @Override
    public String toString() {
        // only show address to avoid user and password details to be shown
        return "snmp://" + serverAddress;
    }
}
