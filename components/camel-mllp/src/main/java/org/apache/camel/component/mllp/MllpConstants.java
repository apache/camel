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
package org.apache.camel.component.mllp;

import org.apache.camel.spi.Metadata;

/**
 * Constants for the MLLP Protocol and the Camel MLLP component.
 */
public final class MllpConstants {
    /**
     * The local address of the TCP connection, as the text of its socket address (such as /127.0.0.1:2575).
     */
    @Metadata(description = "The local address of the TCP connection, as the text of its socket address (such as "
                            + "/127.0.0.1:2575).",
              javaType = "String")
    public static final String MLLP_LOCAL_ADDRESS = "CamelMllpLocalAddress";
    /**
     * The remote address of the TCP connection, as the text of its socket address (such as /127.0.0.1:52344).
     */
    @Metadata(description = "The remote address of the TCP connection, as the text of its socket address (such as "
                            + "/127.0.0.1:52344).",
              javaType = "String")
    public static final String MLLP_REMOTE_ADDRESS = "CamelMllpRemoteAddress";
    /**
     * The subject name of the certificate of the client, when the client sends one over SSL/TLS.
     */
    @Metadata(description = "The subject name of the certificate of the client, when the client sends one over "
                            + "SSL/TLS.",
              label = "consumer", javaType = "String")
    public static final String MLLP_SSL_CLIENT_CERT_SUBJECT_NAME = "CamelMllpSslClientCertSubjectName";
    /**
     * The issuer name of the certificate of the client, when the client sends one over SSL/TLS.
     */
    @Metadata(description = "The issuer name of the certificate of the client, when the client sends one over "
                            + "SSL/TLS.",
              label = "consumer", javaType = "String")
    public static final String MLLP_SSL_CLIENT_CERT_ISSUER_NAME = "CamelMllpSslClientCertIssuerName";
    /**
     * The serial number of the certificate of the client, when the client sends one over SSL/TLS.
     */
    @Metadata(description = "The serial number of the certificate of the client, when the client sends one over "
                            + "SSL/TLS.",
              label = "consumer", javaType = "String")
    public static final String MLLP_SSL_CLIENT_CERT_SERIAL_NO = "CamelMllpSslClientCertSerialNo";
    /**
     * The start of the validity period (not before) of the certificate of the client, when the client sends one over
     * SSL/TLS.
     */
    @Metadata(description = "The start of the validity period (not before) of the certificate of the client, when "
                            + "the client sends one over SSL/TLS.",
              label = "consumer", javaType = "java.util.Date")
    public static final String MLLP_SSL_CLIENT_CERT_NOT_BEFORE = "CamelMllpSslClientCertNotBefore";
    /**
     * The end of the validity period (not after) of the certificate of the client, when the client sends one over
     * SSL/TLS.
     */
    @Metadata(description = "The end of the validity period (not after) of the certificate of the client, when the "
                            + "client sends one over SSL/TLS.",
              label = "consumer", javaType = "java.util.Date")
    public static final String MLLP_SSL_CLIENT_CERT_NOT_AFTER = "CamelMllpSslClientCertNotAfter";

    /**
     * The HL7 acknowledgement as a byte array, without the MLLP framing: for the producer, the acknowledgement received
     * (with the InOut pattern); for the consumer, the acknowledgement sent back.
     */
    @Metadata(description = "The HL7 acknowledgement as a byte array, without the MLLP framing: for the producer, "
                            + "the acknowledgement received (with the InOut pattern); for the consumer, the "
                            + "acknowledgement sent back.",
              javaType = "byte[]")
    public static final String MLLP_ACKNOWLEDGEMENT = "CamelMllpAcknowledgement";
    /**
     * The HL7 acknowledgement as a String: for the producer, the acknowledgement received, decoded in the charset named
     * in its MSH-18, or charsetName; for the consumer, the acknowledgement sent back.
     */
    @Metadata(description = "The HL7 acknowledgement as a String: for the producer, the acknowledgement received, "
                            + "decoded in the charset named in its MSH-18, or charsetName; for the consumer, the "
                            + "acknowledgement sent back.",
              javaType = "String")
    public static final String MLLP_ACKNOWLEDGEMENT_STRING = "CamelMllpAcknowledgementString";
    /**
     * The type of the HL7 acknowledgement, from MSA-1, such as AA, AE, AR or CA: for the producer, of the
     * acknowledgement received; for the consumer, of the acknowledgement it generated with autoAck.
     */
    @Metadata(description = "The type of the HL7 acknowledgement, from MSA-1, such as AA, AE, AR or CA: for the "
                            + "producer, of the acknowledgement received; for the consumer, of the acknowledgement "
                            + "it generated with autoAck.",
              javaType = "String")
    public static final String MLLP_ACKNOWLEDGEMENT_TYPE = "CamelMllpAcknowledgementType";
    public static final String MLLP_ACKNOWLEDGEMENT_MSA_TEXT = "CamelMllpAcknowledgementMsaText";

    public static final String MLLP_ACKNOWLEDGEMENT_EXCEPTION = "CamelMllpAcknowledgementException";
    public static final String MLLP_AUTO_ACKNOWLEDGE = "CamelMllpAutoAcknowledge";
    /*
     Connection Control Exchange Properties
      - For Consumers, "SEND" => ACKNOWLEDGEMENT
      - For Producers, "SEND" => MESSAGE
      */
    public static final String MLLP_CLOSE_CONNECTION_BEFORE_SEND = "CamelMllpCloseConnectionBeforeSend";
    public static final String MLLP_RESET_CONNECTION_BEFORE_SEND = "CamelMllpResetConnectionBeforeSend";
    public static final String MLLP_CLOSE_CONNECTION_AFTER_SEND = "CamelMllpCloseConnectionAfterSend";
    public static final String MLLP_RESET_CONNECTION_AFTER_SEND = "CamelMllpResetConnectionAfterSend";

    /**
     * The value of MSH-3 (Sending Application) of the received message.
     */
    @Metadata(description = "The value of MSH-3 (Sending Application) of the received message.", label = "consumer",
              javaType = "String")
    public static final String MLLP_SENDING_APPLICATION = "CamelMllpSendingApplication";
    /**
     * The value of MSH-4 (Sending Facility) of the received message.
     */
    @Metadata(description = "The value of MSH-4 (Sending Facility) of the received message.", label = "consumer",
              javaType = "String")
    public static final String MLLP_SENDING_FACILITY = "CamelMllpSendingFacility";
    /**
     * The value of MSH-5 (Receiving Application) of the received message.
     */
    @Metadata(description = "The value of MSH-5 (Receiving Application) of the received message.", label = "consumer",
              javaType = "String")
    public static final String MLLP_RECEIVING_APPLICATION = "CamelMllpReceivingApplication";
    /**
     * The value of MSH-6 (Receiving Facility) of the received message.
     */
    @Metadata(description = "The value of MSH-6 (Receiving Facility) of the received message.", label = "consumer",
              javaType = "String")
    public static final String MLLP_RECEIVING_FACILITY = "CamelMllpReceivingFacility";
    /**
     * The value of MSH-7 (Date/Time of Message) of the received message.
     */
    @Metadata(description = "The value of MSH-7 (Date/Time of Message) of the received message.", label = "consumer",
              javaType = "String")
    public static final String MLLP_TIMESTAMP = "CamelMllpTimestamp";
    /**
     * The value of MSH-8 (Security) of the received message.
     */
    @Metadata(description = "The value of MSH-8 (Security) of the received message.", label = "consumer", javaType = "String")
    public static final String MLLP_SECURITY = "CamelMllpSecurity";
    /**
     * The value of MSH-9 (Message Type) of the received message, such as ADT^A01.
     */
    @Metadata(description = "The value of MSH-9 (Message Type) of the received message, such as ADT^A01.", label = "consumer",
              javaType = "String")
    public static final String MLLP_MESSAGE_TYPE = "CamelMllpMessageType";
    /**
     * The first component of MSH-9 (the message code, such as ADT) of the received message.
     */
    @Metadata(description = "The first component of MSH-9 (the message code, such as ADT) of the received message.",
              label = "consumer", javaType = "String")
    public static final String MLLP_EVENT_TYPE = "CamelMllpEventType";
    /**
     * The second component of MSH-9 (the trigger event, such as A01) of the received message.
     */
    @Metadata(description = "The second component of MSH-9 (the trigger event, such as A01) of the received "
                            + "message.",
              label = "consumer", javaType = "String")
    public static final String MLLP_TRIGGER_EVENT = "CamelMllpTriggerEvent";
    /**
     * The value of MSH-10 (Message Control ID) of the received message.
     */
    @Metadata(description = "The value of MSH-10 (Message Control ID) of the received message.", label = "consumer",
              javaType = "String")
    public static final String MLLP_MESSAGE_CONTROL = "CamelMllpMessageControlId";
    /**
     * The value of MSH-11 (Processing ID) of the received message.
     */
    @Metadata(description = "The value of MSH-11 (Processing ID) of the received message.", label = "consumer",
              javaType = "String")
    public static final String MLLP_PROCESSING_ID = "CamelMllpProcessingId";
    /**
     * The value of MSH-12 (Version ID) of the received message.
     */
    @Metadata(description = "The value of MSH-12 (Version ID) of the received message.", label = "consumer",
              javaType = "String")
    public static final String MLLP_VERSION_ID = "CamelMllpVersionId";
    /**
     * The value of MSH-18 (Character Set) of the received message.
     */
    @Metadata(description = "The value of MSH-18 (Character Set) of the received message.", label = "consumer",
              javaType = "String")
    public static final String MLLP_CHARSET = "CamelMllpCharset";

    private MllpConstants() {
        //utility class, never constructed
    }
}
