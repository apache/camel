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
package org.apache.camel.component.mail;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class MailConstants {

    /**
     * The Subject of the mail. The consumer sets it from the mail. The producer uses it only with
     * useHeaderSubject=true.
     */
    @Metadata(description = "The Subject of the mail. The consumer sets it from the mail. The producer uses it only with"
                            + " useHeaderSubject=true.",
              javaType = "String")
    public static final String MAIL_SUBJECT = "Subject";
    /**
     * The From address of the mail. The consumer sets it from the mail. The producer uses it, and the Sender header,
     * only with useHeaderFrom=true.
     */
    @Metadata(description = "The From address of the mail. The consumer sets it from the mail. The producer uses it, and"
                            + " the Sender header, only with useHeaderFrom=true.",
              javaType = "String")
    public static final String MAIL_FROM = "From";
    /**
     * The Sender address of the mail to send, which the producer sets on the mail only with useHeaderFrom=true.
     */
    @Metadata(label = "producer",
              description = "The Sender address of the mail to send, which the producer sets on the mail only with"
                            + " useHeaderFrom=true.",
              javaType = "String")
    public static final String MAIL_SENDER = "Sender";
    /**
     * The To recipients of the mail, separated by comma or semicolon. The consumer sets it from the mail. The producer
     * uses it, with the Cc and Bcc headers, only with useHeaderRecipients=true.
     */
    @Metadata(description = "The To recipients of the mail, separated by comma or semicolon. The consumer sets it from the"
                            + " mail. The producer uses it, with the Cc and Bcc headers, only with useHeaderRecipients=true.",
              javaType = "String")
    public static final String MAIL_TO = "To";
    /**
     * The Cc recipients of the mail, separated by comma or semicolon. The consumer sets it from the mail. The producer
     * uses it only with useHeaderRecipients=true.
     */
    @Metadata(description = "The Cc recipients of the mail, separated by comma or semicolon. The consumer sets it from the"
                            + " mail. The producer uses it only with useHeaderRecipients=true.",
              javaType = "String")
    public static final String MAIL_CC = "Cc";
    /**
     * The Bcc recipients of the mail to send, separated by comma or semicolon. The producer uses it only with
     * useHeaderRecipients=true.
     */
    @Metadata(description = "The Bcc recipients of the mail to send, separated by comma or semicolon. The producer uses it"
                            + " only with useHeaderRecipients=true.",
              javaType = "String")
    public static final String MAIL_BCC = "Bcc";
    /**
     * The Reply-To addresses of the mail, separated by comma or semicolon. The consumer sets it from the mail. The
     * producer uses it only with useHeaderReplyTo=true.
     */
    @Metadata(description = "The Reply-To addresses of the mail, separated by comma or semicolon. The consumer sets it from"
                            + " the mail. The producer uses it only with useHeaderReplyTo=true.",
              javaType = "String")
    public static final String MAIL_REPLY_TO = "Reply-To";
    /**
     * The Content-Type of the mail body the producer sends, overriding the contentType option. Without this header, the
     * producer uses the Content-Type header when it is set.
     */
    @Metadata(description = "The Content-Type of the mail body the producer sends, overriding the contentType option."
                            + " Without this header, the producer uses the Content-Type header when it is set.",
              javaType = "String")
    public static final String MAIL_CONTENT_TYPE = "contentType";
    /**
     * The sent date of the mail, in milliseconds since the epoch. Only set when the mail has a sent date.
     */
    @Metadata(label = "consumer",
              description = "The sent date of the mail, in milliseconds since the epoch. Only set when the mail has a sent"
                            + " date.",
              javaType = "long")
    public static final String MESSAGE_TIMESTAMP = Exchange.MESSAGE_TIMESTAMP;
    /**
     * The prefix of the headers that carry Jakarta Mail session properties for this mail, such as mail.smtp.from. The
     * producer uses them, with this prefix, for a new mail sender only with
     * useJavaMailSessionPropertiesFromHeaders=true, and not with a custom JavaMailSender.
     */
    @Metadata(label = "producer",
              description = "The prefix of the headers that carry Jakarta Mail session properties for this mail, such as"
                            + " mail.smtp.from. The producer uses them, with this prefix, for a new mail sender only with"
                            + " useJavaMailSessionPropertiesFromHeaders=true, and not with a custom JavaMailSender.",
              javaType = "Object")
    public static final String MAIL_SMTP_PROPERTIES_PREFIX = "mail.smtp.";
    /**
     * The prefix of the headers that carry Jakarta Mail session properties for this mail, such as mail.smtps.from. Used
     * as mail.smtp. is, when the message has no header with the mail.smtp. prefix.
     */
    @Metadata(label = "producer",
              description = "The prefix of the headers that carry Jakarta Mail session properties for this mail, such as"
                            + " mail.smtps.from. Used as mail.smtp. is, when the message has no header with the mail.smtp."
                            + " prefix.",
              javaType = "Object")
    public static final String MAIL_SMTPS_PROPERTIES_PREFIX = "mail.smtps.";
    /**
     * The IMAP folder to copy this mail to once its exchange completed successfully, overriding the copyTo option.
     */
    @Metadata(label = "consumer",
              description = "The IMAP folder to copy this mail to once its exchange completed successfully, overriding the"
                            + " copyTo option.",
              javaType = "String")
    public static final String MAIL_COPY_TO = "CamelMailCopyTo";
    /**
     * The IMAP folder to move this mail to once its exchange completed successfully, overriding the moveTo option.
     */
    @Metadata(label = "consumer",
              description = "The IMAP folder to move this mail to once its exchange completed successfully, overriding the"
                            + " moveTo option.",
              javaType = "String")
    public static final String MAIL_MOVE_TO = "CamelMailMoveTo";
    /**
     * Whether to delete this mail once its exchange completed successfully, overriding the delete option.
     */
    @Metadata(label = "consumer",
              description = "Whether to delete this mail once its exchange completed successfully, overriding the delete"
                            + " option.",
              javaType = "boolean")
    public static final String MAIL_DELETE = "CamelMailDelete";
    /**
     * The alternative body of the mail, as plain text. When set, the mail is sent as multipart/alternative with this
     * text and the body (typically HTML) as its two parts, so mail clients that cannot show HTML show the text. The
     * alternativeBodyHeader option can change the name of this header.
     */
    @Metadata(label = "producer",
              description = "The alternative body of the mail, as plain text. When set, the mail is sent as"
                            + " multipart/alternative with this text and the body (typically HTML) as its two parts, so"
                            + " mail clients that cannot show HTML show the text. The alternativeBodyHeader option can"
                            + " change the name of this header.",
              javaType = "String")
    public static final String MAIL_ALTERNATIVE_BODY = "CamelMailAlternativeBody";
    public static final String MAIL_DEFAULT_FOLDER = "INBOX";
    public static final String MAIL_DEFAULT_FROM = "camel@localhost";
    /**
     * The Message-ID of the mail the producer sent.
     */
    @Metadata(description = "The Message-ID of the mail the producer sent.", javaType = "String")
    public static final String MAIL_MESSAGE_ID = "CamelMailMessageId";
    /**
     * The name of the attachment, on each message produced by SplitAttachmentsExpression.
     */
    @Metadata(label = "consumer",
              description = "The name of the attachment, on each message produced by SplitAttachmentsExpression.",
              javaType = "String")
    public static final String MAIL_SPLIT_ATTACHMENT_ID = "CamelSplitAttachmentId";
    public static final int MAIL_DEFAULT_CONNECTION_TIMEOUT = 30000;
    public static final int MAIL_DEFAULT_MAX_MULTIPART_DEPTH = 20;
    public static final String MAIL_GENERATE_MISSING_ATTACHMENT_NAMES_NEVER = "never";
    public static final String MAIL_GENERATE_MISSING_ATTACHMENT_NAMES_UUID = "uuid";
    public static final String MAIL_HANDLE_DUPLICATE_ATTACHMENT_NAMES_NEVER = "never";
    public static final String MAIL_HANDLE_DUPLICATE_ATTACHMENT_NAMES_UUID_PREFIX = "uuidPrefix";
    public static final String MAIL_HANDLE_DUPLICATE_ATTACHMENT_NAMES_UUID_SUFFIX = "uuidSuffix";

    private MailConstants() {
        // utility class
    }
}
