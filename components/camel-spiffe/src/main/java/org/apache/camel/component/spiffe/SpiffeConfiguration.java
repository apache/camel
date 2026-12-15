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
package org.apache.camel.component.spiffe;

import io.spiffe.workloadapi.WorkloadApiClient;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

@UriParams
public class SpiffeConfiguration implements Cloneable {

    @UriParam(defaultValue = "fetchX509Svid",
              description = "What the producer does on the SPIFFE Workload API: fetchX509Svid fetches the X.509-SVID of"
                            + " this workload, fetchJwtSvid fetches a JWT-SVID for the audience, and validateJwtSvid"
                            + " validates the JWT-SVID of the message against the audience.")
    private SpiffeOperation operation = SpiffeOperation.fetchX509Svid;

    @UriParam(label = "producer,security", defaultValue = "chain",
              description = "What the fetchX509Svid operation returns in the message body. Defaults to chain: the "
                            + "X.509 certificate chain without the private key, so a route never handles key material "
                            + "unless it asks for it. Choose svid to get the whole X509Svid including the private key "
                            + "(needed for programmatic mTLS), or id to leave the body untouched. The SPIFFE ID and "
                            + "expiry are exposed through the CamelSpiffeSpiffeId and CamelSpiffeExpiry headers in "
                            + "every case.")
    private SpiffeX509Response x509Response = SpiffeX509Response.chain;

    @UriParam(label = "producer,security",
              description = "The exact local SPIFFE ID to use when the Workload API supplies several identities: "
                            + "fetchX509Svid selects that X.509-SVID instead of the SDK's default one, and "
                            + "fetchJwtSvid mints the JWT-SVID with it as the subject. A configured identity that is "
                            + "absent, or that the workload is not entitled to, fails without selecting a different "
                            + "identity. This option comes only from endpoint configuration, never from a message "
                            + "header; validateJwtSvid has no local identity to choose and ignores it.")
    private String localSpiffeId;

    @UriParam(label = "security",
              description = "The address of the SPIFFE Workload API endpoint (for example unix:///tmp/agent.sock or "
                            + "tcp://127.0.0.1:8082). When not set, the SPIFFE_ENDPOINT_SOCKET environment variable "
                            + "is used.")
    private String spiffeSocketPath;

    @UriParam(description = "The comma-separated audience(s) to request for a JWT-SVID (fetchJwtSvid) or to "
                            + "validate against (validateJwtSvid). fetchJwtSvid requests all of them and can be "
                            + "overridden per-message with the CamelSpiffeAudience header; validateJwtSvid ignores "
                            + "that header and uses this configuration only, accepting the token if it matches any of "
                            + "the configured audiences, trying each in turn.")
    private String audience;

    @UriParam(defaultValue = "false",
              description = "Whether validateJwtSvid keeps the message body. When false, the token can also come from the"
                            + " body, and the body is replaced with the validated JwtSvid. When true, the token must be in"
                            + " the CamelSpiffeToken header or an Authorization: Bearer header. In both cases the"
                            + " CamelSpiffeJwtIdentity exchange property holds the verified identity.")
    private boolean preserveBody;

    @UriParam(label = "security", defaultValue = "false", security = "insecure:dev",
              description = "Whether the CamelSpiffeOperation header may override the configured operation. "
                            + "Disabled by default: the operation decides whether this endpoint validates a token or "
                            + "mints one, so a message that can set it can turn a validator into an endpoint that "
                            + "hands out this workload's own JWT-SVID. Enable it only on routes whose input is "
                            + "trusted.")
    private boolean allowOperationHeader;

    @UriParam(label = "health", defaultValue = "60000", javaType = "java.time.Duration",
              description = "The minimum remaining validity, in milliseconds, of the X.509-SVID for the producer health"
                            + " check to report UP: at or below it, the check reports DOWN before the SVID expires. Zero only"
                            + " requires an unexpired SVID. Used only with fetchX509Svid, as for the JWT operations the"
                            + " check watches the JWT bundles, which have no expiry.")
    private long healthCheckExpiryThreshold = 60000;

    @UriParam(label = "advanced",
              description = "An existing WorkloadApiClient to use instead of a client that the endpoint creates. The"
                            + " endpoint does not close it, spiffeSocketPath is ignored, and the producer registers no"
                            + " health check.")
    @Metadata(autowired = true)
    private WorkloadApiClient workloadApiClient;

    public SpiffeOperation getOperation() {
        return operation;
    }

    /**
     * What the producer does on the SPIFFE Workload API: fetchX509Svid fetches the X.509-SVID of this workload,
     * fetchJwtSvid fetches a JWT-SVID for the audience, and validateJwtSvid validates the JWT-SVID of the message
     * against the audience.
     */
    public void setOperation(SpiffeOperation operation) {
        this.operation = operation;
    }

    public SpiffeX509Response getX509Response() {
        return x509Response;
    }

    /**
     * What the fetchX509Svid operation returns in the message body. Defaults to chain: the X.509 certificate chain
     * without the private key, so a route never handles key material unless it asks for it. Choose svid to get the
     * whole X509Svid including the private key (needed for programmatic mTLS), or id to leave the body untouched. The
     * SPIFFE ID and expiry are exposed through the CamelSpiffeSpiffeId and CamelSpiffeExpiry headers in every case.
     */
    public void setX509Response(SpiffeX509Response x509Response) {
        this.x509Response = x509Response;
    }

    public String getLocalSpiffeId() {
        return localSpiffeId;
    }

    /**
     * The exact local SPIFFE ID to use when the Workload API supplies several identities: fetchX509Svid selects that
     * X.509-SVID instead of the SDK's default one, and fetchJwtSvid mints the JWT-SVID with it as the subject. A
     * configured identity that is absent, or that the workload is not entitled to, fails without selecting a different
     * identity. This option comes only from endpoint configuration, never from a message header; validateJwtSvid has no
     * local identity to choose and ignores it.
     */
    public void setLocalSpiffeId(String localSpiffeId) {
        this.localSpiffeId = localSpiffeId;
    }

    public String getSpiffeSocketPath() {
        return spiffeSocketPath;
    }

    /**
     * The address of the SPIFFE Workload API endpoint (for example unix:///tmp/agent.sock or tcp://127.0.0.1:8082).
     * When not set, the SPIFFE_ENDPOINT_SOCKET environment variable is used.
     */
    public void setSpiffeSocketPath(String spiffeSocketPath) {
        this.spiffeSocketPath = spiffeSocketPath;
    }

    public String getAudience() {
        return audience;
    }

    /**
     * The comma-separated audience(s) to request for a JWT-SVID (fetchJwtSvid) or to validate against
     * (validateJwtSvid). fetchJwtSvid requests all of them and can be overridden per-message with the
     * CamelSpiffeAudience header; validateJwtSvid ignores that header and uses this configuration only, accepting the
     * token if it matches any of the configured audiences, trying each in turn.
     */
    public void setAudience(String audience) {
        this.audience = audience;
    }

    public boolean isPreserveBody() {
        return preserveBody;
    }

    /**
     * Whether validateJwtSvid keeps the message body. When false, the token can also come from the body, and the body
     * is replaced with the validated JwtSvid. When true, the token must be in the CamelSpiffeToken header or an
     * Authorization: Bearer header. In both cases the CamelSpiffeJwtIdentity exchange property holds the verified
     * identity.
     */
    public void setPreserveBody(boolean preserveBody) {
        this.preserveBody = preserveBody;
    }

    public boolean isAllowOperationHeader() {
        return allowOperationHeader;
    }

    /**
     * Whether the CamelSpiffeOperation header may override the configured operation. Disabled by default: the operation
     * decides whether this endpoint validates a token or mints one, so a message that can set it can turn a validator
     * into an endpoint that hands out this workload's own JWT-SVID. Enable it only on routes whose input is trusted.
     */
    public void setAllowOperationHeader(boolean allowOperationHeader) {
        this.allowOperationHeader = allowOperationHeader;
    }

    public long getHealthCheckExpiryThreshold() {
        return healthCheckExpiryThreshold;
    }

    /**
     * The minimum remaining validity, in milliseconds, of the X.509-SVID for the producer health check to report UP: at
     * or below it, the check reports DOWN before the SVID expires. Zero only requires an unexpired SVID. Used only with
     * fetchX509Svid, as for the JWT operations the check watches the JWT bundles, which have no expiry.
     */
    public void setHealthCheckExpiryThreshold(long healthCheckExpiryThreshold) {
        this.healthCheckExpiryThreshold = healthCheckExpiryThreshold;
    }

    public WorkloadApiClient getWorkloadApiClient() {
        return workloadApiClient;
    }

    /**
     * An existing WorkloadApiClient to use instead of a client that the endpoint creates. The endpoint does not close
     * it, spiffeSocketPath is ignored, and the producer registers no health check.
     */
    public void setWorkloadApiClient(WorkloadApiClient workloadApiClient) {
        this.workloadApiClient = workloadApiClient;
    }

    public SpiffeConfiguration copy() {
        try {
            return (SpiffeConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
