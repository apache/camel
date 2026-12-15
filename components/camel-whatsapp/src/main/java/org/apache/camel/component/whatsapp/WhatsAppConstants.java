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
package org.apache.camel.component.whatsapp;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class WhatsAppConstants {

    /**
     * Phone Number ID taken from WhatsApp Meta for Developers Dashboard
     */
    @Metadata(label = "producer", description = "Phone Number ID taken from WhatsApp Meta for Developers Dashboard",
              javaType = "Object",
              deprecationNote = "Never read by the component: the phone number ID comes from the endpoint URI, as the"
                                + " phoneNumberId path parameter")
    @Deprecated
    public static final String WHATSAPP_PHONE_NUMBER_ID = "CamelWhatsAppPhoneNumberId";

    /**
     * Recipient phone number associated with Phone Number ID
     */
    @Metadata(label = "producer", description = "Recipient phone number associated with Phone Number ID", javaType = "Object",
              deprecationNote = "Never read by the component: the recipient comes from the to field of the BaseMessage the body"
                                + " is converted to")
    @Deprecated
    public static final String WHATSAPP_RECIPIENT_PHONE_NUMBER_ID = "CamelWhatsAppRecipientPhoneNumberId";

    /**
     * In webhook mode, the HTTP method of the request, set by the HTTP server. A GET is a webhook verification request;
     * any other method is an event.
     */
    @Metadata(label = "consumer",
              description = "In webhook mode, the HTTP method of the request, set by the HTTP server. A GET is a webhook"
                            + " verification request; any other method is an event.",
              javaType = "String")
    public static final String HTTP_METHOD = Exchange.HTTP_METHOD;

    /**
     * In webhook mode, the raw (not decoded) query of a verification request, set by the HTTP server. The hub.mode,
     * hub.verify_token and hub.challenge parameters are read from it.
     */
    @Metadata(label = "consumer",
              description = "In webhook mode, the raw (not decoded) query of a verification request, set by the HTTP"
                            + " server. The hub.mode, hub.verify_token and hub.challenge parameters are read from it.",
              javaType = "String")
    public static final String HTTP_RAW_QUERY = Exchange.HTTP_RAW_QUERY;

    /**
     * In webhook mode, the query of a verification request, set by the HTTP server. Read only when CamelHttpRawQuery is
     * not set.
     */
    @Metadata(label = "consumer",
              description = "In webhook mode, the query of a verification request, set by the HTTP server. Read only when"
                            + " CamelHttpRawQuery is not set.",
              javaType = "String")
    public static final String HTTP_QUERY = Exchange.HTTP_QUERY;

    /**
     * In webhook mode, the HMAC-SHA256 signature of the event body that WhatsApp sends in the X-Hub-Signature-256 HTTP
     * header (sha256= followed by the hex digest). It is checked against webhookSecret unless webhookVerification is
     * false.
     */
    @Metadata(label = "consumer",
              description = "In webhook mode, the HMAC-SHA256 signature of the event body that WhatsApp sends in the"
                            + " X-Hub-Signature-256 HTTP header (sha256= followed by the hex digest). It is checked against"
                            + " webhookSecret unless webhookVerification is false.",
              javaType = "String")
    public static final String HUB_SIGNATURE = "X-Hub-Signature-256";

    /**
     * In webhook mode, the HTTP status code of the response to WhatsApp: 400 or 403 when a verification request or an
     * event is rejected, else 200 for an event, unless the route set another code.
     */
    @Metadata(label = "consumer",
              description = "In webhook mode, the HTTP status code of the response to WhatsApp: 400 or 403 when a"
                            + " verification request or an event is rejected, else 200 for an event, unless the route set"
                            + " another code.",
              javaType = "Integer")
    public static final String HTTP_RESPONSE_CODE = Exchange.HTTP_RESPONSE_CODE;

    private WhatsAppConstants() {
    }
}
