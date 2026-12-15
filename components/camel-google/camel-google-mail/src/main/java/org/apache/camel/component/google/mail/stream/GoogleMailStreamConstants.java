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
package org.apache.camel.component.google.mail.stream;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel Google Mail Stream
 */
public final class GoogleMailStreamConstants {

    /**
     * The value of the To header of the mail
     */
    @Metadata(description = "The value of the To header of the mail", javaType = "String")
    public static final String MAIL_TO = "CamelGoogleMailStreamTo";
    /**
     * The value of the From header of the mail
     */
    @Metadata(description = "The value of the From header of the mail", javaType = "String")
    public static final String MAIL_FROM = "CamelGoogleMailStreamFrom";
    /**
     * The value of the Cc header of the mail
     */
    @Metadata(description = "The value of the Cc header of the mail", javaType = "String")
    public static final String MAIL_CC = "CamelGoogleMailStreamCc";
    /**
     * The value of the Bcc header of the mail
     */
    @Metadata(description = "The value of the Bcc header of the mail", javaType = "String")
    public static final String MAIL_BCC = "CamelGoogleMailStreamBcc";
    /**
     * The value of the Subject header of the mail
     */
    @Metadata(description = "The value of the Subject header of the mail", javaType = "String")
    public static final String MAIL_SUBJECT = "CamelGoogleMailStreamSubject";
    /**
     * The Gmail ID of the mail, which is the id parameter of the messages methods of the google-mail component
     */
    @Metadata(description = "The Gmail ID of the mail, which is the id parameter of the messages methods of the google-mail component",
              javaType = "String")
    public static final String MAIL_ID = "CamelGoogleMailId";
    /**
     * The Gmail ID of the thread of the mail
     */
    @Metadata(description = "The Gmail ID of the thread of the mail", javaType = "String")
    public static final String MAIL_THREAD_ID = "CamelGoogleMailStreamThreadId";
    /**
     * The value of the Message-ID header of the mail
     */
    @Metadata(description = "The value of the Message-ID header of the mail", javaType = "String")
    public static final String MAIL_MESSAGE_ID = "CamelGoogleMailStreamMessageId";
    /**
     * The IDs of the labels of the mail when the consumer read it, such as INBOX and UNREAD
     */
    @Metadata(description = "The IDs of the labels of the mail when the consumer read it, such as INBOX and UNREAD",
              javaType = "java.util.List<String>")
    public static final String MAIL_LABEL_IDS = "CamelGoogleMailStreamLabelIds";

    /**
     * Prevent instantiation.
     */
    private GoogleMailStreamConstants() {
    }
}
