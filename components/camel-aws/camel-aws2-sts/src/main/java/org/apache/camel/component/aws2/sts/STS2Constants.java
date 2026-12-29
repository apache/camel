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
package org.apache.camel.component.aws2.sts;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS2 STS module
 */
public interface STS2Constants {
    /**
     * The operation to perform, which replaces the operation option: assumeRole, getSessionToken or getFederationToken.
     */
    @Metadata(description = "The operation to perform, which replaces the operation option: assumeRole, getSessionToken or"
                            + " getFederationToken.",
              javaType = "org.apache.camel.component.aws2.sts.STS2Operations")
    String OPERATION = "CamelAwsStsOperation";
    /**
     * The Amazon Resource Name (ARN) of the role to assume, such as arn:aws:iam::123456789012:role/demo. The assumeRole
     * operation requires it when pojoRequest is false.
     */
    @Metadata(description = "The Amazon Resource Name (ARN) of the role to assume, such as"
                            + " arn:aws:iam::123456789012:role/demo. The assumeRole operation requires it when pojoRequest is"
                            + " false.",
              javaType = "String")
    String ROLE_ARN = "CamelAwsStsRoleArn";
    /**
     * The role session name, an identifier of 2 to 64 characters for the assumed role session. It is part of the ARN of
     * the assumed role user and appears in the AWS CloudTrail logs. The assumeRole operation requires it when
     * pojoRequest is false.
     */
    @Metadata(description = "The role session name, an identifier of 2 to 64 characters for the assumed role session. It is"
                            + " part of the ARN of the assumed role user and appears in the AWS CloudTrail logs. The assumeRole"
                            + " operation requires it when pojoRequest is false.",
              javaType = "String")
    String ROLE_SESSION_NAME = "CamelAwsStsRoleSessionName";
    /**
     * The name of the federated user, 2 to 32 characters, such as Bob. The getFederationToken operation requires it
     * when pojoRequest is false. The producer passes no session policy, and without one the federated user session has
     * no permissions except those that resource-based policies grant to the federated user: to pass a policy, set
     * pojoRequest and send a GetFederationTokenRequest.
     */
    @Metadata(description = "The name of the federated user, 2 to 32 characters, such as Bob. The getFederationToken"
                            + " operation requires it when pojoRequest is false. The producer passes no session policy, and"
                            + " without one the federated user session has no permissions except those that resource-based"
                            + " policies grant to the federated user: to pass a policy, set pojoRequest and send a"
                            + " GetFederationTokenRequest.",
              javaType = "String")
    String FEDERATED_NAME = "CamelAwsStsFederatedName";
    /**
     * The duration, in seconds, of the role session of the assumeRole operation, from 900 up to the maximum session
     * duration of the role (1 to 12 hours), and at most 3600 for role chaining. A higher value fails the operation. If
     * not set, STS uses 3600 seconds. It is used only when pojoRequest is false.
     */
    @Metadata(description = "The duration, in seconds, of the role session of the assumeRole operation, from 900 up to the"
                            + " maximum session duration of the role (1 to 12 hours), and at most 3600 for role chaining. A"
                            + " higher value fails the operation. If not set, STS uses 3600 seconds. It is used only when"
                            + " pojoRequest is false.",
              javaType = "Integer")
    String ASSUME_ROLE_DURATION_SECONDS = "CamelAwsStsAssumeRoleDurationSeconds";
    /**
     * The duration, in seconds, of the temporary credentials of the getSessionToken and getFederationToken operations:
     * 900 to 129600 seconds for both, 43200 (12 hours) by default, and at most 3600 for the credentials of the account
     * root user. The assumeRole operation uses CamelAwsStsAssumeRoleDurationSeconds instead. It is used only when
     * pojoRequest is false.
     */
    @Metadata(label = "getSessionToken getFederationToken",
              description = "The duration, in seconds, of the temporary credentials of the getSessionToken and"
                            + " getFederationToken operations: 900 to 129600 seconds for both, 43200 (12 hours) by default,"
                            + " and at most 3600 for the credentials of the account root user. The assumeRole operation uses"
                            + " CamelAwsStsAssumeRoleDurationSeconds instead. It is used only when pojoRequest is false.",
              javaType = "Integer")
    String DURATION_SECONDS = "CamelAwsStsDurationSeconds";
    /**
     * The identification number of the MFA device of the user, an ARN for a virtual device such as
     * arn:aws:iam::123456789012:mfa/user, or the serial number of a hardware device. The getSessionToken operation
     * requires it, together with CamelAwsStsTokenCode, when the policy of the user enforces MFA. It is used only when
     * pojoRequest is false.
     */
    @Metadata(label = "getSessionToken",
              description = "The identification number of the MFA device of the user, an ARN for a virtual device such as"
                            + " arn:aws:iam::123456789012:mfa/user, or the serial number of a hardware device. The"
                            + " getSessionToken operation requires it, together with CamelAwsStsTokenCode, when the policy"
                            + " of the user enforces MFA. It is used only when pojoRequest is false.",
              javaType = "String")
    String SERIAL_NUMBER = "CamelAwsStsSerialNumber";
    /**
     * The one-time code of the MFA device named by CamelAwsStsSerialNumber, six digits. The getSessionToken operation
     * requires it when the policy of the user enforces MFA. It is used only when pojoRequest is false.
     */
    @Metadata(label = "getSessionToken",
              description = "The one-time code of the MFA device named by CamelAwsStsSerialNumber, six digits. The"
                            + " getSessionToken operation requires it when the policy of the user enforces MFA. It is used"
                            + " only when pojoRequest is false.",
              javaType = "String")
    String TOKEN_CODE = "CamelAwsStsTokenCode";

    /**
     * The access key ID of the temporary credentials in the body. The producer sets it when pojoRequest is false.
     */
    @Metadata(label = "assumeRole getSessionToken getFederationToken",
              description = "The access key ID of the temporary credentials in the body. The producer sets it when"
                            + " pojoRequest is false.",
              javaType = "String")
    String ACCESS_KEY_ID = "CamelAwsStsAccessKeyId";
    /**
     * The temporary secret access key.
     *
     * @deprecated the producer no longer sets this header. Take the secret access key from the body, such as
     *             {@code ${body.credentials().secretAccessKey()}}.
     */
    @Metadata(label = "assumeRole getSessionToken getFederationToken",
              description = "The temporary secret access key.", javaType = "String",
              deprecationNote = "The producer no longer sets this header. Take the secret access key from the body,"
                                + " such as ${body.credentials().secretAccessKey()}.")
    @Deprecated
    String SECRET_KEY_ID = "CamelAwsStsSecretKey";
    /**
     * The temporary session token.
     *
     * @deprecated the producer no longer sets this header. Take the session token from the body, such as
     *             {@code ${body.credentials().sessionToken()}}.
     */
    @Metadata(label = "assumeRole getSessionToken getFederationToken",
              description = "The temporary session token.", javaType = "String",
              deprecationNote = "The producer no longer sets this header. Take the session token from the body, such"
                                + " as ${body.credentials().sessionToken()}.")
    @Deprecated
    String SESSION_TOKEN = "CamelAwsStsSessionToken";
    /**
     * The date and time at which the temporary credentials in the body expire. The producer sets it when pojoRequest is
     * false.
     */
    @Metadata(label = "assumeRole getSessionToken getFederationToken",
              description = "The date and time at which the temporary credentials in the body expire. The producer sets it"
                            + " when pojoRequest is false.",
              javaType = "java.time.Instant")
    String EXPIRATION = "CamelAwsStsExpiration";
    /**
     * The ARN of the assumed role user of the session, such as arn:aws:sts::123456789012:assumed-role/demo/my-session,
     * made of the role name and the role session name. The producer sets it when pojoRequest is false.
     */
    @Metadata(label = "assumeRole",
              description = "The ARN of the assumed role user of the session, such as"
                            + " arn:aws:sts::123456789012:assumed-role/demo/my-session, made of the role name and the role"
                            + " session name. The producer sets it when pojoRequest is false.",
              javaType = "String")
    String ASSUMED_ROLE_ARN = "CamelAwsStsAssumedRoleArn";
}
