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
package org.apache.camel.component.ibm.secrets.manager;

import org.apache.camel.spi.Metadata;

public final class IBMSecretsManagerConstants {
    private static final String HEADER_PREFIX = "CamelIbmSecretsManager";

    // headers set by the producer only
    /**
     * The operation to perform, which overrides the operation option for this message.
     */
    @Metadata(label = "producer",
              description = "The operation to perform, which overrides the operation option for this message.",
              javaType = "org.apache.camel.component.ibm.secrets.manager.IBMSecretsManagerOperation")
    public static final String OPERATION = HEADER_PREFIX + "ProducerOperation";

    // headers set by the producer only
    /**
     * The name of the secret to create, required by createArbitrarySecret and createKVSecret. The secret is created in
     * the default secret group.
     */
    @Metadata(label = "producer",
              description = "The name of the secret to create, required by createArbitrarySecret and createKVSecret. The"
                            + " secret is created in the default secret group.",
              javaType = "String")
    public static final String SECRET_NAME = HEADER_PREFIX + "SecretName";

    // headers set by the producer only
    /**
     * The ID of the version of the secret for getSecret, or the alias current or previous. When it is not set,
     * getSecret returns the current version of the secret.
     */
    @Metadata(label = "producer",
              description = "The ID of the version of the secret for getSecret, or the alias current or previous. When"
                            + " it is not set, getSecret returns the current version of the secret.",
              javaType = "String")
    public static final String SECRET_VERSION = HEADER_PREFIX + "SecretVersion";

    // headers set by the producer only
    /**
     * The ID of the secret, required by getSecret, updateSecret, deleteSecret and listSecretVersions.
     */
    @Metadata(label = "producer", description = "The ID of the secret, required by getSecret, updateSecret, deleteSecret and"
                                                + " listSecretVersions.",
              javaType = "String")
    public static final String SECRET_ID = HEADER_PREFIX + "SecretId";

    // headers set by the producer only
    /**
     * The new payload of an arbitrary secret for updateSecret. When it is not set, the message body is the payload.
     */
    @Metadata(label = "producer",
              description = "The new payload of an arbitrary secret for updateSecret. When it is not set, the"
                            + " message body is the payload.",
              javaType = "String")
    public static final String SECRET_PAYLOAD = HEADER_PREFIX + "SecretPayload";

    // headers set by the producer only
    /**
     * The new keys and values of a kv secret for updateSecret, as a Map. When it is not set, the keys and values are
     * taken from the message body.
     */
    @Metadata(label = "producer",
              description = "The new keys and values of a kv secret for updateSecret, as a Map. When it is not"
                            + " set, the keys and values are taken from the message body.",
              javaType = "java.util.Map")
    public static final String SECRET_DATA = HEADER_PREFIX + "SecretData";

    // headers set by the producer only
    /**
     * The number of secrets to skip for listSecrets, to read a page after the first. To read the next page, add the
     * limit to the offset; the total_count of the response (getTotalCount() of the SecretMetadataPaginatedCollection)
     * tells when there are no more secrets.
     */
    @Metadata(label = "producer",
              description = "The number of secrets to skip for listSecrets, to read a page after the first. To read the"
                            + " next page, add the limit to the offset; the total_count of the response (getTotalCount()"
                            + " of the SecretMetadataPaginatedCollection) tells when there are no more secrets.",
              javaType = "Long")
    public static final String OFFSET = HEADER_PREFIX + "Offset";

    // headers set by the producer only
    /**
     * The number of secrets in the page listSecrets returns. When it is not set, the IBM Cloud Secrets Manager API
     * returns 200 secrets. Use it with the offset header to read the next pages.
     */
    @Metadata(label = "producer",
              description = "The number of secrets in the page listSecrets returns. When it is not set, the IBM Cloud"
                            + " Secrets Manager API returns 200 secrets. Use it with the offset header to read the"
                            + " next pages.",
              javaType = "Long")
    public static final String LIMIT = HEADER_PREFIX + "Limit";

    private IBMSecretsManagerConstants() {
    }
}
