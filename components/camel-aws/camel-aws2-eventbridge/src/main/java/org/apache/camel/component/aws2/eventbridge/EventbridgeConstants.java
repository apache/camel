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
package org.apache.camel.component.aws2.eventbridge;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS2 Eventbridge module
 */
public interface EventbridgeConstants {
    /**
     * The operation to perform, which replaces the operation option.
     */
    @Metadata(description = "The operation to perform, which replaces the operation option.",
              javaType = "org.apache.camel.component.aws2.eventbridge.EventbridgeOperations")
    String OPERATION = "CamelAwsEventbridgeOperation";
    /**
     * The name of the rule, for the putRule, putTargets, removeTargets, deleteRule, enableRule, disableRule,
     * describeRule and listTargetsByRule operations, which AWS rejects without it. putRule creates the rule, or updates
     * the rule with this name.
     */
    @Metadata(description = "The name of the rule, for the putRule, putTargets, removeTargets, deleteRule, enableRule,"
                            + " disableRule, describeRule and listTargetsByRule operations, which AWS rejects without it."
                            + " putRule creates the rule, or updates the rule with this name.",
              javaType = "String")
    String RULE_NAME = "CamelAwsEventbridgeRuleName";
    /**
     * For listRules: list only the rules whose name starts with this prefix. If not set, all the rules of the event bus
     * are listed.
     */
    @Metadata(description = "For listRules: list only the rules whose name starts with this prefix. If not set, all the"
                            + " rules of the event bus are listed.",
              javaType = "String")
    String RULE_NAME_PREFIX = "CamelAwsEventbridgeRuleNamePrefix";
    /**
     * For putRule: the event pattern of the rule, as JSON text. It replaces the eventPatternFile option, and putRule
     * fails when neither is set.
     */
    @Metadata(description = "For putRule: the event pattern of the rule, as JSON text. It replaces the eventPatternFile"
                            + " option, and putRule fails when neither is set.",
              javaType = "String")
    String EVENT_PATTERN = "CamelAwsEventbridgeEventPattern";
    /**
     * For putTargets: the targets to add to the rule, as a collection of the Target of the AWS SDK. A target with the
     * ID of a target of the rule replaces it. Required.
     */
    @Metadata(description = "For putTargets: the targets to add to the rule, as a collection of the Target of the AWS SDK."
                            + " A target with the ID of a target of the rule replaces it. Required.",
              javaType = "Collection<software.amazon.awssdk.services.eventbridge.model.Target>")
    String TARGETS = "CamelAwsEventbridgeTargets";
    /**
     * For removeTargets: the IDs of the targets to remove from the rule. Required.
     */
    @Metadata(description = "For removeTargets: the IDs of the targets to remove from the rule. Required.",
              javaType = "Collection<String>")
    String TARGETS_IDS = "CamelAwsEventbridgeTargetsIds";
    /**
     * For listRuleNamesByTarget: the ARN of the target, such as an SQS queue, whose rules to list. AWS rejects the
     * request without it.
     */
    @Metadata(description = "For listRuleNamesByTarget: the ARN of the target, such as an SQS queue, whose rules to list."
                            + " AWS rejects the request without it.",
              javaType = "String")
    String TARGET_ARN = "CamelAwsEventbridgeTargetArn";
    /**
     * For putEvent: the ARNs of the AWS resources that the event concerns, as a comma-separated list. Optional: without
     * it the event has no resources.
     */
    @Metadata(description = "For putEvent: the ARNs of the AWS resources that the event concerns, as a comma-separated"
                            + " list. Optional: without it the event has no resources.",
              javaType = "String")
    String EVENT_RESOURCES_ARN = "CamelAwsEventbridgeResourcesArn";
    /**
     * For putEvent: the source of the event, which names the application that sends it, such as com.mycompany.myapp.
     * Required.
     */
    @Metadata(description = "For putEvent: the source of the event, which names the application that sends it, such as"
                            + " com.mycompany.myapp. Required.",
              javaType = "String")
    String EVENT_SOURCE = "CamelAwsEventbridgeSource";
    /**
     * For putEvent: the detail type of the event, free-form text that tells, together with the source, what kind of
     * event it is. Required.
     */
    @Metadata(description = "For putEvent: the detail type of the event, free-form text that tells, together with the"
                            + " source, what kind of event it is. Required.",
              javaType = "String")
    String EVENT_DETAIL_TYPE = "CamelAwsEventbridgeDetailType";

    // Pagination constants
    /**
     * The token of the page of results to get, from this header of the previous response. The producer sets it to the
     * token of the next page, or to null on the last page.
     */
    @Metadata(label = "listRules listTargetsByRule listRuleNamesByTarget",
              description = "The token of the page of results to get, from this header of the previous response. The"
                            + " producer sets it to the token of the next page, or to null on the last page.",
              javaType = "String")
    String NEXT_TOKEN = "CamelAwsEventbridgeNextToken";
    /**
     * The maximum number of results on one page, from 1 to 100.
     */
    @Metadata(label = "listRules listTargetsByRule listRuleNamesByTarget",
              description = "The maximum number of results on one page, from 1 to 100.", javaType = "Integer")
    String LIMIT = "CamelAwsEventbridgeLimit";
    /**
     * Set by the producer: true when there are more results, which the CamelAwsEventbridgeNextToken header gets.
     */
    @Metadata(label = "listRules listTargetsByRule listRuleNamesByTarget",
              description = "Set by the producer: true when there are more results, which the CamelAwsEventbridgeNextToken"
                            + " header gets.",
              javaType = "Boolean")
    String IS_TRUNCATED = "CamelAwsEventbridgeIsTruncated";

    // Response metadata
    /**
     * The Amazon Resource Name (ARN) of the rule.
     */
    @Metadata(label = "putRule describeRule",
              description = "The Amazon Resource Name (ARN) of the rule.", javaType = "String")
    String RULE_ARN = "CamelAwsEventbridgeRuleArn";
    /**
     * The number of failed entries in the response. The putEvent operation fails the exchange when an entry failed.
     */
    @Metadata(label = "putEvent putTargets removeTargets",
              description = "The number of failed entries in the response. The putEvent operation fails the exchange when an entry failed.",
              javaType = "Integer")
    String FAILED_ENTRY_COUNT = "CamelAwsEventbridgeFailedEntryCount";

    // Consumer constants
    /**
     * The ID of the SQS message that carried the event.
     */
    @Metadata(label = "consumer", description = "The ID of the SQS message that carried the event.", javaType = "String")
    String MESSAGE_ID = "CamelAwsEventbridgeMessageId";
    /**
     * The receipt handle of the SQS message, with which the consumer deletes the message from the queue when the
     * exchange completes.
     */
    @Metadata(label = "consumer",
              description = "The receipt handle of the SQS message, with which the consumer deletes the message from the"
                            + " queue when the exchange completes.",
              javaType = "String")
    String RECEIPT_HANDLE = "CamelAwsEventbridgeReceiptHandle";
}
