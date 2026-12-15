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
package org.apache.camel.component.splunkhec;

import java.net.UnknownHostException;

import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.util.HostUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@UriParams
public class SplunkHECConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(SplunkHECConfiguration.class);

    @UriParam(defaultValue = "camel",
              description = "The Splunk index to store the events in, written as the index field of each event. The HEC"
                            + " token must be allowed to write to this index, otherwise Splunk rejects the event.")
    private String index = "camel";
    @UriParam(defaultValue = "camel",
              description = "The sourcetype of the events, written as the sourcetype field of each event. Splunk uses the"
                            + " sourcetype to decide how to parse the event data.")
    private String sourceType = "camel";
    @UriParam(defaultValue = "camel",
              description = "The source of the events, written as the source field of each event.")
    private String source = "camel";
    @UriParam(description = "The host of the events, written as the host field of each event. Defaults to the host name"
                            + " of the machine that runs Camel (or unknown when it cannot be resolved). This is not the"
                            + " Splunk server to connect to, which is set in the splunkURL path.")
    private String host;
    @UriParam(defaultValue = "/services/collector/event",
              description = "The path of the HTTP Event Collector REST endpoint, appended to the splunkURL. It can hold"
                            + " query parameters, such as /services/collector/event?auto_extract_timestamp=true (Splunk"
                            + " 8.0 or later); wrap such a value in RAW() in the endpoint URI. The producer always sends a"
                            + " JSON event (with the event, time, index, source, sourcetype and host fields), so an"
                            + " endpoint such as /services/collector/raw indexes this JSON as raw text.")
    private String splunkEndpoint = "/services/collector/event";
    @UriParam(label = "security", security = "secret",
              description = "The HEC token that authenticates the requests, sent in the Authorization header after the"
                            + " word Splunk. It is the token of an HTTP Event Collector input in Splunk, a GUID such as"
                            + " 4b35e71f-6a0f-4bab-94ce-f591ff45eecd, and not the authentication token of a Splunk user.")
    @Metadata(required = true)
    private String token;
    @UriParam(label = "security", security = "insecure:ssl",
              description = "Whether to skip the verification of the TLS certificate of the Splunk server: any server"
                            + " certificate is trusted, the host name is not verified, and the sslContextParameters are"
                            + " ignored. Use it only for testing, for example with a self-signed certificate.")
    private boolean skipTlsVerify;
    @UriParam(label = "security", defaultValue = "true",
              description = "Whether to connect to the HTTP Event Collector over HTTPS (true) or plain HTTP (false). Over"
                            + " plain HTTP the HEC token and the events are sent unencrypted.")
    private boolean https = true;
    @UriParam(description = "Whether to send only the message body as the event, instead of an event with a body and a"
                            + " headers field. Takes precedence over headersOnly.")
    private boolean bodyOnly;
    @UriParam(description = "Whether to send only the message headers, as a JSON object, as the event, without the"
                            + " message body. Ignored when bodyOnly is true.")
    private boolean headersOnly;
    @UriParam(description = "The event time, in seconds since the epoch (UNIX time), written as the time field of each"
                            + " event. The CamelSplunkHECIndexTime header overrides it. Without either, Splunk uses the"
                            + " time it receives the event.")
    private Long time;

    public String getSourceType() {
        return sourceType;
    }

    /**
     * The sourcetype of the events, written as the sourcetype field of each event. Splunk uses the sourcetype to decide
     * how to parse the event data.
     */
    public void setSourceType(String sourceType) {
        this.sourceType = sourceType;
    }

    public String getSource() {
        return source;
    }

    /**
     * The source of the events, written as the source field of each event.
     */
    public void setSource(String source) {
        this.source = source;
    }

    /**
     * The Splunk index to store the events in, written as the index field of each event. The HEC token must be allowed
     * to write to this index, otherwise Splunk rejects the event.
     */
    public void setIndex(String index) {
        this.index = index;
    }

    public String getIndex() {
        return index;
    }

    public String getHost() {
        if (host == null) {
            try {
                host = HostUtils.getLocalHostName();
            } catch (UnknownHostException e) {
                LOG.warn(e.getMessage(), e);
                host = "unknown";
            }
        }
        return host;
    }

    /**
     * The host of the events, written as the host field of each event. Defaults to the host name of the machine that
     * runs Camel (or unknown when it cannot be resolved). This is not the Splunk server to connect to, which is set in
     * the splunkURL path.
     */
    public void setHost(String host) {
        this.host = host;
    }

    /**
     * The path of the HTTP Event Collector REST endpoint, appended to the splunkURL. It can hold query parameters, such
     * as /services/collector/event?auto_extract_timestamp=true (Splunk 8.0 or later); wrap such a value in RAW() in the
     * endpoint URI. The producer always sends a JSON event (with the event, time, index, source, sourcetype and host
     * fields), so an endpoint such as /services/collector/raw indexes this JSON as raw text.
     */
    public void setSplunkEndpoint(String splunkEndpoint) {
        this.splunkEndpoint = splunkEndpoint;
    }

    public String getSplunkEndpoint() {
        return this.splunkEndpoint;
    }

    public String getToken() {
        return token;
    }

    /**
     * The HEC token that authenticates the requests, sent in the Authorization header after the word Splunk. It is the
     * token of an HTTP Event Collector input in Splunk, a GUID such as 4b35e71f-6a0f-4bab-94ce-f591ff45eecd, and not
     * the authentication token of a Splunk user.
     */
    public void setToken(String token) {
        this.token = token;
    }

    public boolean isSkipTlsVerify() {
        return skipTlsVerify;
    }

    /**
     * Whether to skip the verification of the TLS certificate of the Splunk server: any server certificate is trusted,
     * the host name is not verified, and the sslContextParameters are ignored. Use it only for testing, for example
     * with a self-signed certificate.
     */
    public void setSkipTlsVerify(boolean skipTlsVerify) {
        this.skipTlsVerify = skipTlsVerify;
    }

    public boolean isHttps() {
        return https;
    }

    /**
     * Whether to connect to the HTTP Event Collector over HTTPS (true) or plain HTTP (false). Over plain HTTP the HEC
     * token and the events are sent unencrypted.
     */
    public void setHttps(boolean https) {
        this.https = https;
    }

    public boolean isBodyOnly() {
        return bodyOnly;
    }

    /**
     * Whether to send only the message body as the event, instead of an event with a body and a headers field. Takes
     * precedence over headersOnly.
     */
    public void setBodyOnly(boolean bodyOnly) {
        this.bodyOnly = bodyOnly;
    }

    public boolean isHeadersOnly() {
        return headersOnly;
    }

    /**
     * Whether to send only the message headers, as a JSON object, as the event, without the message body. Ignored when
     * bodyOnly is true.
     */
    public void setHeadersOnly(boolean headersOnly) {
        this.headersOnly = headersOnly;
    }

    public Long getTime() {
        return time;
    }

    /**
     * The event time, in seconds since the epoch (UNIX time), written as the time field of each event. The
     * CamelSplunkHECIndexTime header overrides it. Without either, Splunk uses the time it receives the event.
     */
    public void setTime(Long time) {
        this.time = time;
    }

}
