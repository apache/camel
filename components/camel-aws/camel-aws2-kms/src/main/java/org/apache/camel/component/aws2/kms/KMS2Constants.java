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
package org.apache.camel.component.aws2.kms;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS KMS module
 */
public interface KMS2Constants {
    /**
     * The operation that the producer performs. It replaces the operation option.
     */
    @Metadata(description = "The operation that the producer performs. It replaces the operation option.",
              javaType = "String")
    String OPERATION = "CamelAwsKMSOperation";
    /**
     * The maximum number of keys in one page of results of listKeys. KMS accepts 1 to 1000, returns at most 100 keys
     * when not set, and can return fewer keys than the limit.
     */
    @Metadata(description = "The maximum number of keys in one page of results of listKeys. KMS accepts 1 to 1000, returns"
                            + " at most 100 keys when not set, and can return fewer keys than the limit.",
              javaType = "Integer")
    String LIMIT = "CamelAwsKMSLimit";
    /**
     * The description of the KMS key that createKey creates. Do not put confidential data in it, as it can appear in
     * plaintext in CloudTrail logs. createKey passes no other input, so KMS creates a symmetric encryption key (key
     * spec SYMMETRIC_DEFAULT, key usage ENCRYPT_DECRYPT) with the default key policy. For other keys, use the
     * pojoRequest option with a CreateKeyRequest.
     */
    @Metadata(description = "The description of the KMS key that createKey creates. Do not put confidential data in it, as"
                            + " it can appear in plaintext in CloudTrail logs. createKey passes no other input, so KMS creates"
                            + " a symmetric encryption key (key spec SYMMETRIC_DEFAULT, key usage ENCRYPT_DECRYPT) with the"
                            + " default key policy. For other keys, use the pojoRequest option with a CreateKeyRequest.",
              javaType = "String")
    String DESCRIPTION = "CamelAwsKMSDescription";
    /**
     * The KMS key that disableKey, enableKey, scheduleKeyDeletion and describeKey act on, which they require: its key
     * ID or key ARN, and for describeKey also an alias name, such as alias/ExampleAlias, or an alias ARN. createKey and
     * describeKey set it to the key ID of the key, and scheduleKeyDeletion sets it to the key ARN, which KMS returns as
     * the key ID.
     */
    @Metadata(description = "The KMS key that disableKey, enableKey, scheduleKeyDeletion and describeKey act on, which they"
                            + " require: its key ID or key ARN, and for describeKey also an alias name, such as"
                            + " alias/ExampleAlias, or an alias ARN. createKey and describeKey set it to the key ID of the key,"
                            + " and scheduleKeyDeletion sets it to the key ARN, which KMS returns as the key ID.",
              javaType = "String")
    String KEY_ID = "CamelAwsKMSKeyId";
    /**
     * The waiting period, in days, after which KMS deletes the key that scheduleKeyDeletion schedules for deletion. KMS
     * accepts 7 to 30, and uses 30 when not set. For a multi-Region primary key with replica keys, the period begins
     * when its last replica key is deleted.
     */
    @Metadata(description = "The waiting period, in days, after which KMS deletes the key that scheduleKeyDeletion schedules"
                            + " for deletion. KMS accepts 7 to 30, and uses 30 when not set. For a multi-Region primary key"
                            + " with replica keys, the period begins when its last replica key is deleted.",
              javaType = "Integer")
    String PENDING_WINDOW_IN_DAYS = "CamelAwsKMSPendingWindowInDays";

    // Pagination constants
    /**
     * The marker of the page of keys that listKeys returns, which is the marker of the next page that a previous
     * truncated listKeys response gave. listKeys sets it to the marker of the next page, or to null when there are no
     * more keys, so a following listKeys call with the same message gets the next page.
     */
    @Metadata(label = "listKeys",
              description = "The marker of the page of keys that listKeys returns, which is the marker of the next page"
                            + " that a previous truncated listKeys response gave. listKeys sets it to the marker of the next"
                            + " page, or to null when there are no more keys, so a following listKeys call with the same"
                            + " message gets the next page.",
              javaType = "String")
    String MARKER = "CamelAwsKMSMarker";
    /**
     * Whether listKeys has more keys than it returned. When true, the CamelAwsKMSMarker header holds the marker of the
     * next page.
     */
    @Metadata(label = "listKeys",
              description = "Whether listKeys has more keys than it returned. When true, the CamelAwsKMSMarker header holds"
                            + " the marker of the next page.",
              javaType = "Boolean")
    String IS_TRUNCATED = "CamelAwsKMSTruncated";

    // Response metadata
    /**
     * The key ARN of the KMS key that createKey created or describeKey described.
     */
    @Metadata(label = "createKey describeKey",
              description = "The key ARN of the KMS key that createKey created or describeKey described.",
              javaType = "String")
    String KEY_ARN = "CamelAwsKMSKeyArn";
    /**
     * The key state of the KMS key that createKey created or describeKey described, such as Enabled, Disabled,
     * PendingDeletion or PendingImport.
     */
    @Metadata(label = "createKey describeKey",
              description = "The key state of the KMS key that createKey created or describeKey described, such as Enabled,"
                            + " Disabled, PendingDeletion or PendingImport.",
              javaType = "String")
    String KEY_STATE = "CamelAwsKMSKeyState";
    /**
     * The date and time after which KMS deletes the key that scheduleKeyDeletion scheduled for deletion. It is null for
     * a multi-Region primary key with replica keys, whose deletion date is not known until its last replica key is
     * deleted.
     */
    @Metadata(label = "scheduleKeyDeletion",
              description = "The date and time after which KMS deletes the key that scheduleKeyDeletion scheduled for"
                            + " deletion. It is null for a multi-Region primary key with replica keys, whose deletion date is"
                            + " not known until its last replica key is deleted.",
              javaType = "java.time.Instant")
    String DELETION_DATE = "CamelAwsKMSDeletionDate";
}
