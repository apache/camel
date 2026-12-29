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
package org.apache.camel.component.aws.secretsmanager;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS Secrets Manager module
 */
public interface SecretsManagerConstants {
    /**
     * The operation that the producer performs, as the name of one of the operations of the operation option, such as
     * getSecret. It replaces the operation option.
     */
    @Metadata(description = "The operation that the producer performs, as the name of one of the operations of the"
                            + " operation option, such as getSecret. It replaces the operation option.",
              javaType = "org.apache.camel.component.aws.secretsmanager.SecretsManagerOperations")
    String OPERATION = "CamelAwsSecretsManagerOperation";
    /**
     * The maximum number of secrets that listSecrets returns, from 1 to 100. The producer returns one page only: when
     * there are more secrets, the CamelAwsSecretsManagerNextToken header has the token of the next page.
     */
    @Metadata(description = "The maximum number of secrets that listSecrets returns, from 1 to 100. The producer returns"
                            + " one page only: when there are more secrets, the CamelAwsSecretsManagerNextToken header has"
                            + " the token of the next page.",
              javaType = "Integer")
    String MAX_RESULTS = "CamelAwsSecretsManagerMaxResults";
    /**
     * The token of a page of listSecrets. listSecrets reads it to return that page instead of the first one, and sets
     * it to the token of the next page, which has no value on the last page.
     */
    @Metadata(description = "The token of a page of listSecrets. listSecrets reads it to return that page instead of the"
                            + " first one, and sets it to the token of the next page, which has no value on the last page.",
              javaType = "String")
    String NEXT_TOKEN = "CamelAwsSecretsManagerNextToken";
    /**
     * Whether listSecrets has more secrets after the returned page, that is whether the CamelAwsSecretsManagerNextToken
     * header has a value. The producer sets this header and does not read it.
     */
    @Metadata(description = "Whether listSecrets has more secrets after the returned page, that is whether the"
                            + " CamelAwsSecretsManagerNextToken header has a value. The producer sets this header and does"
                            + " not read it.",
              javaType = "Boolean")
    String IS_TRUNCATED = "CamelAwsSecretsManagerIsTruncated";
    /**
     * The name of the secret to create, required by createSecret. Secrets Manager accepts up to 512 characters in a
     * name: ASCII letters, digits, the characters /_+=.- and the at sign.
     */
    @Metadata(description = "The name of the secret to create, required by createSecret. Secrets Manager accepts up to"
                            + " 512 characters in a name: ASCII letters, digits, the characters /_+=.- and the at sign.",
              javaType = "String")
    String SECRET_NAME = "CamelAwsSecretsManagerSecretName";
    /**
     * The description of the secret, for createSecret and updateSecret. updateSecret without a message body updates
     * only the description.
     */
    @Metadata(description = "The description of the secret, for createSecret and updateSecret. updateSecret without a"
                            + " message body updates only the description.",
              javaType = "String")
    String SECRET_DESCRIPTION = "CamelAwsSecretsManagerSecretDescription";
    /**
     * The name or the ARN of the secret to work on, required by every operation but listSecrets, createSecret and
     * batchGetSecret.
     */
    @Metadata(description = "The name or the ARN of the secret to work on, required by every operation but listSecrets,"
                            + " createSecret and batchGetSecret.",
              javaType = "String")
    String SECRET_ID = "CamelAwsSecretsManagerSecretId";
    /**
     * The names or ARNs of the secrets that batchGetSecret gets, as a Collection of String or as a String separated by
     * commas, up to 20 secrets. Spaces around the names are removed. Required by batchGetSecret.
     */
    @Metadata(description = "The names or ARNs of the secrets that batchGetSecret gets, as a Collection of String or as"
                            + " a String separated by commas, up to 20 secrets. Spaces around the names are removed. Required"
                            + " by batchGetSecret.",
              javaType = "Collection<String>")
    String SECRET_IDS = "CamelAwsSecretsManagerSecretIds";
    /**
     * The ARN of the Lambda function that rotates the secret, for rotateSecret. If not set, Secrets Manager rotates the
     * secret with the rotation that is already configured on it, and fails when there is none.
     */
    @Metadata(description = "The ARN of the Lambda function that rotates the secret, for rotateSecret. If not set, Secrets"
                            + " Manager rotates the secret with the rotation that is already configured on it, and fails when"
                            + " there is none.",
              javaType = "String")
    String LAMBDA_ROTATION_FUNCTION_ARN = "CamelAwsSecretsManagerLambdaRotationFunctionArn";
    /**
     * The version id of the secret value that getSecret returned. Without pojoRequest, getSecret gets the version with
     * the AWSCURRENT staging label. The producer sets this header and does not read it.
     */
    @Metadata(description = "The version id of the secret value that getSecret returned. Without pojoRequest, getSecret"
                            + " gets the version with the AWSCURRENT staging label. The producer sets this header and does"
                            + " not read it.",
              javaType = "String")
    String SECRET_VERSION_ID = "CamelAwsSecretsManagerSecretVersionId";
    /**
     * The version ids of the secret values that batchGetSecret returned, in the same order as the values in the message
     * body. The producer sets this header and does not read it.
     */
    @Metadata(description = "The version ids of the secret values that batchGetSecret returned, in the same order as the"
                            + " values in the message body. The producer sets this header and does not read it.",
              javaType = "List<String>")
    String SECRET_VERSION_IDS = "CamelAwsSecretsManagerSecretVersionIds";
    /**
     * The AWS regions to replicate the secret to, as region IDs such as eu-west-1, as a Collection of String or as a
     * String separated by commas. Spaces around the region IDs are removed. Required by replicateSecretToRegions. Each
     * replica is encrypted with the AWS managed key aws/secretsmanager of its region.
     */
    @Metadata(description = "The AWS regions to replicate the secret to, as region IDs such as eu-west-1, as a Collection"
                            + " of String or as a String separated by commas. Spaces around the region IDs are removed."
                            + " Required by replicateSecretToRegions. Each replica is encrypted with the AWS managed key"
                            + " aws/secretsmanager of its region.",
              javaType = "Collection<String>")
    String SECRET_REPLICATION_REGIONS = "CamelAwsSecretsManagerSecretReplicationRegions";
    /**
     * Whether deleteSecret deletes the secret at once, without a recovery window, so that it cannot be restored. If not
     * true, Secrets Manager schedules the deletion after a recovery window of 30 days, during which restoreSecret can
     * cancel it. A value other than true or false fails the exchange.
     */
    @Metadata(description = "Whether deleteSecret deletes the secret at once, without a recovery window, so that it cannot"
                            + " be restored. If not true, Secrets Manager schedules the deletion after a recovery window of"
                            + " 30 days, during which restoreSecret can cancel it. A value other than true or false fails"
                            + " the exchange.",
              javaType = "Boolean")
    String SECRET_FORCE_DELETION = "CamelAwsSecretsManagerSecretForceDeletion";
}
