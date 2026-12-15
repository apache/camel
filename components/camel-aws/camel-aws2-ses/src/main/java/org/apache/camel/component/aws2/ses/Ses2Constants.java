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
package org.apache.camel.component.aws2.ses;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS SES component
 */
public interface Ses2Constants {

    /**
     * The email address of the sender. It replaces the from of the endpoint.
     */
    @Metadata(description = "The email address of the sender. It replaces the from of the endpoint.", javaType = "String")
    String FROM = "CamelAwsSesFrom";
    /**
     * The ID of the mail that Amazon SES returns, which the producer sets after sending the mail.
     */
    @Metadata(description = "The ID of the mail that Amazon SES returns, which the producer sets after sending the mail.",
              javaType = "String")
    String MESSAGE_ID = "CamelAwsSesMessageId";
    /**
     * The reply-to email addresses of the mail, as a comma-separated list. It replaces the replyToAddresses option. It
     * is not used for a raw mail.
     */
    @Metadata(description = "The reply-to email addresses of the mail, as a comma-separated list. It replaces the"
                            + " replyToAddresses option. It is not used for a raw mail.",
              javaType = "String")
    String REPLY_TO_ADDRESSES = "CamelAwsSesReplyToAddresses";
    /**
     * The email address that Amazon SES forwards bounces and complaints to when email feedback forwarding is enabled.
     * It replaces the returnPath option. It is not used for a raw mail.
     */
    @Metadata(description = "The email address that Amazon SES forwards bounces and complaints to when email feedback"
                            + " forwarding is enabled. It replaces the returnPath option. It is not used for a raw mail.",
              javaType = "String")
    String RETURN_PATH = "CamelAwsSesReturnPath";
    /**
     * The subject of the mail. It replaces the subject option. It is not used for a raw mail.
     */
    @Metadata(description = "The subject of the mail. It replaces the subject option. It is not used for a raw mail.",
              javaType = "String")
    String SUBJECT = "CamelAwsSesSubject";
    /**
     * The email addresses of the To recipients, as a comma-separated list. It replaces the to option.
     */
    @Metadata(description = "The email addresses of the To recipients, as a comma-separated list. It replaces the to option.",
              javaType = "String")
    String TO = "CamelAwsSesTo";
    /**
     * The email addresses of the Cc (carbon copy) recipients, as a comma-separated list. It replaces the cc option.
     */
    @Metadata(description = "The email addresses of the Cc (carbon copy) recipients, as a comma-separated list. It replaces"
                            + " the cc option.",
              javaType = "String")
    String CC = "CamelAwsSesCc";
    /**
     * The email addresses of the Bcc (blind carbon copy) recipients, as a comma-separated list. It replaces the bcc
     * option.
     */
    @Metadata(description = "The email addresses of the Bcc (blind carbon copy) recipients, as a comma-separated list. It"
                            + " replaces the bcc option.",
              javaType = "String")
    String BCC = "CamelAwsSesBcc";
    /**
     * The message tags of the mail, as a Map of tag name to tag value. Amazon SES includes them in the sending events
     * that a configuration set publishes. It is used for a raw mail too.
     */
    @Metadata(description = "The message tags of the mail, as a Map of tag name to tag value. Amazon SES includes them in the"
                            + " sending events that a configuration set publishes. It is used for a raw mail too.",
              javaType = "Map<String, String>")
    String TAGS = "CamelAwsSesTags";
    /**
     * Whether the body is the HTML of the mail instead of its plain text, which it is when the header is not set. It is
     * not used for a raw mail.
     */
    @Metadata(description = "Whether the body is the HTML of the mail instead of its plain text, which it is when the header"
                            + " is not set. It is not used for a raw mail.",
              javaType = "Boolean")
    String HTML_EMAIL = "CamelAwsSesHtmlEmail";
    /**
     * The name of the configuration set of Amazon SES to send the mail with. It replaces the configurationSet option.
     */
    @Metadata(description = "The name of the configuration set of Amazon SES to send the mail with. It replaces the"
                            + " configurationSet option.",
              javaType = "String")
    String CONFIGURATION_SET = "CamelAwsSesConfigurationSet";
}
