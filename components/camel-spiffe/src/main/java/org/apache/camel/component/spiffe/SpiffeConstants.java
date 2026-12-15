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

import org.apache.camel.spi.Metadata;

public final class SpiffeConstants {
    private static final String HEADER_PREFIX = "CamelSpiffe";

    /**
     * Overrides the operation to be used by the producer. Ignored unless the endpoint sets allowOperationHeader=true,
     * because the operation decides whether the endpoint validates a token or mints one.
     */
    @Metadata(label = "producer",
              description = "Overrides the operation to be used by the producer. Ignored unless the endpoint sets"
                            + " allowOperationHeader=true, because the operation decides whether the endpoint"
                            + " validates a token or mints one.",
              javaType = "org.apache.camel.component.spiffe.SpiffeOperation or String")
    public static final String OPERATION = HEADER_PREFIX + "Operation";

    /**
     * The comma-separated audience(s) for the fetchJwtSvid operation. Ignored by validateJwtSvid, which always
     * validates against the configured audience: there the audience is the check that binds the token to this workload,
     * not a parameter.
     */
    @Metadata(label = "producer",
              description = "The comma-separated audience(s) for the fetchJwtSvid operation. Ignored by"
                            + " validateJwtSvid, which always validates against the configured audience: there the"
                            + " audience is the check that binds the token to this workload, not a parameter.",
              javaType = "String")
    public static final String AUDIENCE = HEADER_PREFIX + "Audience";

    /**
     * The JWT-SVID to validate with the validateJwtSvid operation. It takes precedence over an Authorization: Bearer
     * header and over the message body.
     */
    @Metadata(label = "producer", description = "The JWT-SVID to validate with the validateJwtSvid operation. It takes"
                                                + " precedence over an Authorization: Bearer header and over the message"
                                                + " body.",
              javaType = "String")
    public static final String TOKEN = HEADER_PREFIX + "Token";

    /**
     * The HTTP Authorization header. With validateJwtSvid, when CamelSpiffeToken is not set, the token after Bearer in
     * its value is the JWT-SVID to validate; it is tried before the message body.
     */
    @Metadata(label = "producer",
              description = "The HTTP Authorization header. With validateJwtSvid, when CamelSpiffeToken is not set, the"
                            + " token after Bearer in its value is the JWT-SVID to validate; it is"
                            + " tried before the message body.",
              javaType = "String")
    public static final String AUTHORIZATION = "Authorization";

    /**
     * The SPIFFE ID of the SVID that the operation fetched or validated.
     */
    @Metadata(label = "producer", description = "The SPIFFE ID of the SVID that the operation fetched or validated.",
              javaType = "String")
    public static final String SPIFFE_ID = HEADER_PREFIX + "SpiffeId";

    /**
     * The expiry of the returned SVID: the token expiry for fetchJwtSvid or validateJwtSvid, or the leaf certificate's
     * notAfter for fetchX509Svid.
     */
    @Metadata(label = "producer",
              description = "The expiry of the returned SVID: the token expiry for fetchJwtSvid or validateJwtSvid, or the leaf"
                            + " certificate's notAfter for fetchX509Svid.",
              javaType = "java.util.Date")
    public static final String EXPIRY = HEADER_PREFIX + "Expiry";

    /**
     * Exchange property carrying the verified peer SPIFFE ID, set by {@link SpiffeSecurityPolicy} once a caller has
     * been authorized. It is an exchange property rather than a message header so it cannot be supplied by an inbound
     * message, and so a downstream policy can forward it - for example the OPA policy's {@code includeProperties}.
     */
    public static final String PEER_SPIFFE_ID = HEADER_PREFIX + "PeerId";

    /**
     * Exchange property carrying the token-free verified JWT identity and claims as a {@link SpiffeJwtIdentity}.
     * Cleared before each validation and populated only after successful validation and, for a policy, authorization.
     */
    public static final String JWT_IDENTITY = HEADER_PREFIX + "JwtIdentity";

    private SpiffeConstants() {
    }
}
