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
package org.apache.camel.component.smpp;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Date;

import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.jsmpp.bean.Alphabet;
import org.jsmpp.bean.ReplaceIfPresentFlag;
import org.jsmpp.extra.NegativeResponseException;
import org.jsmpp.session.SMPPSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public abstract class SmppSmCommand extends AbstractSmppCommand {

    // FIXME: these constants should be defined somewhere in jSMPP:
    public static final int SMPP_NEG_RESPONSE_MSG_TOO_LONG = 1;

    protected Charset ascii = StandardCharsets.US_ASCII;
    protected Charset latin1 = StandardCharsets.ISO_8859_1;
    protected Charset defaultCharset;

    private final Logger logger = LoggerFactory.getLogger(SmppSmCommand.class);

    protected SmppSmCommand(SMPPSession session, SmppConfiguration config) {
        super(session, config);
        defaultCharset = Charset.forName(config.getEncoding());
    }

    protected byte[][] splitBody(Message message) throws SmppException {
        byte[] shortMessage = getShortMessage(message);
        SmppSplitter splitter = createSplitter(message);
        byte[][] segments = splitter.split(shortMessage);
        if (segments.length > 1) {
            // Message body is split into multiple parts,
            // check if this is permitted
            SmppSplittingPolicy policy = getSplittingPolicy(message);
            switch (policy) {
                case ALLOW:
                    return segments;
                case TRUNCATE:
                    return new byte[][] { Arrays.copyOfRange(shortMessage, 0, segments[0].length) };
                case REJECT:
                    // FIXME - JSMPP needs to have an enum of the negative response
                    // codes instead of just using them like this
                    NegativeResponseException nre = new NegativeResponseException(SMPP_NEG_RESPONSE_MSG_TOO_LONG);
                    throw new SmppException(nre);
                default:
                    throw new SmppException("Unknown splitting policy: " + policy);
            }
        } else {
            return segments;
        }
    }

    private SmppSplittingPolicy getSplittingPolicy(Message message) throws SmppException {
        if (message.getHeaders().containsKey(SmppConstants.SPLITTING_POLICY)) {
            String policyName = message.getHeader(SmppConstants.SPLITTING_POLICY, String.class);
            return SmppSplittingPolicy.fromString(policyName);
        }
        return config.getSplittingPolicy();
    }

    protected SmppSplitter createSplitter(Message message) throws SmppException {

        SmppSplitter splitter;
        // use the splitter if provided via header
        if (message.getHeaders().containsKey(SmppConstants.DATA_SPLITTER)) {
            splitter = message.getHeader(SmppConstants.DATA_SPLITTER, SmppSplitter.class);
            if (null != splitter) {
                return splitter;
            }
            throw new SmppException("Invalid splitter given. Must be instance of SmppSplitter");
        }
        Alphabet alphabet = determineAlphabet(message);
        String body = message.getBody(String.class);

        if (SmppUtils.is8Bit(alphabet) || has8bitDataCoding(message)) {
            // an 8-bit message is split by its length in bytes (the signature of this method is kept, so subclasses
            // that override it keep working, at the cost of encoding the body again)
            splitter = new Smpp8BitSplitter(getShortMessage(message).length);
        } else if (alphabet == Alphabet.ALPHA_UCS2) {
            splitter = new SmppUcs2Splitter(body.length());
        } else {
            splitter = new SmppDefaultSplitter(body.length());
        }
        return splitter;
    }

    protected final byte[] getShortMessage(Message message) throws SmppException {
        if (has8bitDataCoding(message)) {
            return readBody(message, byte[].class);
        } else {
            String body = readBody(message, String.class);
            byte providedAlphabet = getProvidedAlphabet(message);
            Alphabet determinedAlphabet = determineAlphabet(message);
            Charset charset = determineCharset(message, providedAlphabet, determinedAlphabet.value());
            return body.getBytes(charset);
        }
    }

    /**
     * Reads the body as the given type. A body that is not a String or a byte array, such as a stream that can be read
     * only once, is replaced by the value it is converted to, so the alphabet, the splitter and the short message are
     * all built from the same content.
     */
    private static <T> T readBody(Message message, Class<T> type) throws SmppException {
        Object body = message.getBody();
        T answer;
        try {
            answer = message.getMandatoryBody(type);
        } catch (InvalidPayloadException e) {
            throw new SmppException(e);
        }
        if (!(body instanceof String) && !(body instanceof byte[])) {
            message.setBody(answer);
        }
        return answer;
    }

    private boolean has8bitDataCoding(Message message) {
        Byte dcs = message.getHeader(SmppConstants.DATA_CODING, Byte.class);
        if (dcs != null) {
            return SmppUtils.is8Bit(Alphabet.parseDataCoding(dcs.byteValue()));
        }
        Byte alphabet = message.getHeader(SmppConstants.ALPHABET, Byte.class);
        if (alphabet != null) {
            return SmppUtils.is8Bit(Alphabet.valueOf(alphabet));
        }
        // the endpoint options send only a byte array as it is: text is encoded with the encoding option
        return message.getBody() instanceof byte[]
                && (SmppUtils.is8Bit(Alphabet.parseDataCoding(config.getDataCoding()))
                        || is8BitAlphabet(config.getAlphabet()));
    }

    private static boolean is8BitAlphabet(byte alphabet) {
        return alphabet == Alphabet.ALPHA_8_BIT.value() || alphabet == Alphabet.ALPHA_UNSPECIFIED_2.value();
    }

    private byte getProvidedAlphabet(Message message) {
        byte alphabet = config.getAlphabet();
        if (message.getHeaders().containsKey(SmppConstants.ALPHABET)) {
            alphabet = message.getHeader(SmppConstants.ALPHABET, Byte.class);
        }

        return alphabet;
    }

    private Charset getCharsetForMessage(Message message) {
        if (message.getHeaders().containsKey(SmppConstants.ENCODING)) {
            String encoding = message.getHeader(SmppConstants.ENCODING, String.class);
            if (Charset.isSupported(encoding)) {
                return Charset.forName(encoding);
            } else {
                logger.warn("Unsupported encoding \"{}\" requested in header.", encoding);
            }
        }
        return null;
    }

    private Charset determineCharset(Message message, byte providedAlphabet, byte determinedAlphabet) {
        Charset result = getCharsetForMessage(message);
        if (result != null) {
            return result;
        }

        if (providedAlphabet == Alphabet.ALPHA_UCS2.value()
                || providedAlphabet == SmppConstants.UNKNOWN_ALPHABET && determinedAlphabet == Alphabet.ALPHA_UCS2.value()) {
            // change charset to use multilang messages
            return StandardCharsets.UTF_16BE;
        }

        return defaultCharset;
    }

    private Alphabet determineAlphabet(Message message) {
        String body = message.getBody(String.class);
        byte alphabet = getProvidedAlphabet(message);
        Charset charset = getCharsetForMessage(message);
        if (charset == null) {
            charset = defaultCharset;
        }

        Alphabet alphabetObj;
        if (alphabet == SmppConstants.UNKNOWN_ALPHABET) {
            alphabetObj = Alphabet.ALPHA_UCS2;
            if (isLatin1Compatible(charset)) {
                byte[] messageBytes = body.getBytes(charset);
                if (SmppUtils.isGsm0338Encodeable(messageBytes)) {
                    alphabetObj = Alphabet.ALPHA_DEFAULT;
                }
            }
        } else {
            alphabetObj = Alphabet.valueOf(alphabet);
        }

        return alphabetObj;
    }

    private boolean isLatin1Compatible(Charset c) {
        if (c.equals(ascii) || c.equals(latin1)) {
            return true;
        }
        return false;
    }

    protected byte getRegisterDeliveryFlag(Message message) {
        if (message.getHeaders().containsKey(SmppConstants.REGISTERED_DELIVERY)) {
            return message.getHeader(SmppConstants.REGISTERED_DELIVERY, Byte.class);
        }
        return config.getRegisteredDelivery();
    }

    /**
     * The schedule_delivery_time to send: a java.util.Date (or a value that converts to it) in the absolute time
     * format, a String as it is (so it can hold a relative time), or null when the header is missing.
     */
    protected String getScheduleDeliveryTime(Message message) {
        Object value = message.getHeader(SmppConstants.SCHEDULE_DELIVERY_TIME);
        if (value instanceof String text) {
            return text;
        }
        // a Date, or a value that converts to a Date, such as a Long with the epoch millis
        Date date = message.getHeader(SmppConstants.SCHEDULE_DELIVERY_TIME, Date.class);
        return date != null ? SmppUtils.formatTime(date) : null;
    }

    /**
     * The replace_if_present_flag to send: the header as a byte, or a Boolean as 1 (true) or 0 (false), or the
     * replaceIfPresentFlag option when the header is missing.
     */
    protected byte getReplaceIfPresentFlag(Message message) {
        if (message.getHeaders().containsKey(SmppConstants.REPLACE_IF_PRESENT_FLAG)) {
            Object value = message.getHeader(SmppConstants.REPLACE_IF_PRESENT_FLAG);
            if (value instanceof Boolean flag) {
                return flag ? ReplaceIfPresentFlag.REPLACE.value() : ReplaceIfPresentFlag.DEFAULT.value();
            }
            return message.getHeader(SmppConstants.REPLACE_IF_PRESENT_FLAG, Byte.class);
        }
        return config.getReplaceIfPresentFlag();
    }

    protected boolean getRequestsSingleDLR(Message message) {
        if (message.getHeaders().containsKey(SmppConstants.SINGLE_DLR)) {
            return message.getHeader(SmppConstants.SINGLE_DLR, Boolean.class);
        }
        return config.isSingleDLR();
    }
}
