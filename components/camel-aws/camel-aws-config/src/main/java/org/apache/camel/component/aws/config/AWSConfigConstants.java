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
package org.apache.camel.component.aws.config;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS Config module
 */
public interface AWSConfigConstants {
    /**
     * The operation that the producer performs. It replaces the operation option.
     */
    @Metadata(description = "The operation that the producer performs. It replaces the operation option.",
              javaType = "org.apache.camel.component.aws.config.AWSConfigOperations")
    String OPERATION = "CamelAwsConfigOperation";
    /**
     * The source identifier of the config rule that putConfigRule creates or updates. For an AWS managed rule it is the
     * identifier of the managed rule, such as S3_BUCKET_VERSIONING_ENABLED; for a CUSTOM_LAMBDA rule it is the ARN of
     * the Lambda function that evaluates the rule. AWS Config ignores it for a CUSTOM_POLICY rule.
     */
    @Metadata(description = "The source identifier of the config rule that putConfigRule creates or updates. For an AWS"
                            + " managed rule it is the identifier of the managed rule, such as S3_BUCKET_VERSIONING_ENABLED;"
                            + " for a CUSTOM_LAMBDA rule it is the ARN of the Lambda function that evaluates the rule. AWS"
                            + " Config ignores it for a CUSTOM_POLICY rule.",
              javaType = "String")
    String RULE_SOURCE_IDENTIFIER = "CamelAwsConfigRuleSourceIdentifier";
    /**
     * The owner of the source of the config rule that putConfigRule creates or updates: AWS for an AWS managed rule,
     * CUSTOM_LAMBDA for a rule that a Lambda function evaluates, or CUSTOM_POLICY for a rule with a Guard policy.
     * putConfigRule requires it. The headers do not set the policy details that a CUSTOM_POLICY rule needs: use
     * pojoRequest for such a rule.
     */
    @Metadata(description = "The owner of the source of the config rule that putConfigRule creates or updates: AWS for an"
                            + " AWS managed rule, CUSTOM_LAMBDA for a rule that a Lambda function evaluates, or CUSTOM_POLICY"
                            + " for a rule with a Guard policy. putConfigRule requires it. The headers do not set the policy"
                            + " details that a CUSTOM_POLICY rule needs: use pojoRequest for such a rule.",
              javaType = "String")
    String SOURCE = "CamelAwsConfigRuleSource";
    /**
     * The name of the config rule. putConfigRule creates or updates the rule of this name; removeConfigRule deletes it
     * and requires this header; describeRuleCompliance describes the compliance of this rule only, and of all the rules
     * when the header is not set.
     */
    @Metadata(description = "The name of the config rule. putConfigRule creates or updates the rule of this name;"
                            + " removeConfigRule deletes it and requires this header; describeRuleCompliance describes the"
                            + " compliance of this rule only, and of all the rules when the header is not set.",
              javaType = "String")
    String RULE_NAME = "CamelAwsConfigRuleName";

    /**
     * The name of the conformance pack that putConformancePack creates or updates, or that removeConformancePack
     * deletes. Both operations require it.
     */
    @Metadata(description = "The name of the conformance pack that putConformancePack creates or updates, or that"
                            + " removeConformancePack deletes. Both operations require it.",
              javaType = "String")
    String CONFORMACE_PACK_NAME = "CamelAwsConformancePackName";

    /**
     * The S3 URI of the conformance pack template that putConformancePack deploys, such as
     * s3://bucket/prefix/template.yaml. The bucket must be in the same region as the conformance pack.
     * putConformancePack requires this header or the CamelAwsConfigConformacePackTemplateBody header: set only one of
     * them.
     */
    @Metadata(description = "The S3 URI of the conformance pack template that putConformancePack deploys, such as"
                            + " s3://bucket/prefix/template.yaml. The bucket must be in the same region as the conformance"
                            + " pack. putConformancePack requires this header or the"
                            + " CamelAwsConfigConformacePackTemplateBody header: set only one of them.",
              javaType = "String")
    String CONFORMACE_PACK_S3_TEMPLATE_URI = "CamelAwsConfigConformacePackS3TemplateURI";

    /**
     * The full body of the conformance pack template that putConformancePack deploys, as YAML text. putConformancePack
     * requires this header or the CamelAwsConfigConformacePackS3TemplateURI header: set only one of them.
     */
    @Metadata(description = "The full body of the conformance pack template that putConformancePack deploys, as YAML"
                            + " text. putConformancePack requires this header or the"
                            + " CamelAwsConfigConformacePackS3TemplateURI header: set only one of them.",
              javaType = "String")
    String CONFORMACE_PACK_TEMPLATE_BODY = "CamelAwsConfigConformacePackTemplateBody";
}
