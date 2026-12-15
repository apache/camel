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
package org.apache.camel.component.sjms.jms;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputFilter;
import java.io.Reader;
import java.io.Serializable;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import jakarta.jms.BytesMessage;
import jakarta.jms.Destination;
import jakarta.jms.JMSException;
import jakarta.jms.MapMessage;
import jakarta.jms.Message;
import jakarta.jms.MessageFormatException;
import jakarta.jms.ObjectMessage;
import jakarta.jms.Session;
import jakarta.jms.StreamMessage;
import jakarta.jms.TextMessage;

import org.w3c.dom.Node;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.NoTypeConversionAvailableException;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.StreamCache;
import org.apache.camel.WrappedFile;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.DefaultExchangeHolder;
import org.apache.camel.support.DeserializationFilterHelper;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.IOHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.component.sjms.jms.JmsMessageHelper.normalizeDestinationName;

/**
 * A Strategy used to convert between a Camel {@link org.apache.camel.Exchange} and {@link org.apache.camel.Message} to
 * and from a JMS {@link jakarta.jms.Message}
 */
public class JmsBinding {

    private static final Logger LOG = LoggerFactory.getLogger(JmsBinding.class);

    // the standard JMS headers (matched in any case, as Camel headers are case-insensitive)
    private static final Set<String> STANDARD_JMS_HEADERS = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);

    static {
        STANDARD_JMS_HEADERS.addAll(List.of("JMSCorrelationID", "JMSDeliveryMode", "JMSDeliveryTime", "JMSDestination",
                "JMSExpiration", "JMSMessageID", "JMSPriority", "JMSRedelivered", "JMSReplyTo", "JMSTimestamp", "JMSType"));
    }

    private final boolean mapJmsMessage;
    private final boolean allowNullBody;
    private final HeaderFilterStrategy headerFilterStrategy;
    private final JmsKeyFormatStrategy jmsJmsKeyFormatStrategy;
    private final MessageCreatedStrategy messageCreatedStrategy;
    private final JmsMessageType jmsMessageType;
    private final ObjectInputFilter deserializationFilter;
    private final boolean objectMessageEnabled;

    public JmsBinding(boolean mapJmsMessage, boolean allowNullBody,
                      HeaderFilterStrategy headerFilterStrategy, JmsKeyFormatStrategy jmsJmsKeyFormatStrategy,
                      MessageCreatedStrategy messageCreatedStrategy, JmsMessageType jmsMessageType) {
        this(mapJmsMessage, allowNullBody, headerFilterStrategy, jmsJmsKeyFormatStrategy,
             messageCreatedStrategy, jmsMessageType, null, false);
    }

    public JmsBinding(boolean mapJmsMessage, boolean allowNullBody,
                      HeaderFilterStrategy headerFilterStrategy, JmsKeyFormatStrategy jmsJmsKeyFormatStrategy,
                      MessageCreatedStrategy messageCreatedStrategy, JmsMessageType jmsMessageType,
                      String deserializationFilterPattern) {
        this(mapJmsMessage, allowNullBody, headerFilterStrategy, jmsJmsKeyFormatStrategy,
             messageCreatedStrategy, jmsMessageType, deserializationFilterPattern, false);
    }

    public JmsBinding(boolean mapJmsMessage, boolean allowNullBody,
                      HeaderFilterStrategy headerFilterStrategy, JmsKeyFormatStrategy jmsJmsKeyFormatStrategy,
                      MessageCreatedStrategy messageCreatedStrategy, JmsMessageType jmsMessageType,
                      String deserializationFilterPattern, boolean objectMessageEnabled) {
        this.mapJmsMessage = mapJmsMessage;
        this.allowNullBody = allowNullBody;
        this.headerFilterStrategy = headerFilterStrategy;
        this.jmsJmsKeyFormatStrategy = jmsJmsKeyFormatStrategy;
        this.messageCreatedStrategy = messageCreatedStrategy;
        this.jmsMessageType = jmsMessageType;
        this.deserializationFilter = DeserializationFilterHelper.resolveDeserializationFilter(
                deserializationFilterPattern, DeserializationFilterHelper.DEFAULT_CLASS_DESERIALIZATION_FILTER);
        this.objectMessageEnabled = objectMessageEnabled;
    }

    /**
     * Whether sending and receiving JMS {@link ObjectMessage} is enabled. Disabled by default for security reasons.
     * When disabled, the binding refuses to create or read JMS {@link ObjectMessage} instances, and any feature that
     * relies on {@link ObjectMessage} (such as {@code transferException}) is also disabled.
     */
    protected boolean isObjectMessageEnabled() {
        return objectMessageEnabled;
    }

    private static IllegalStateException objectMessageDisabled(String operation) {
        return new IllegalStateException(
                "JMS ObjectMessage is disabled by default for security reasons (" + operation + ")."
                                         + " Set objectMessageEnabled=true on the SJMS endpoint or component to enable it.");
    }

    /**
     * The error for a body that would be sent as an ObjectMessage. It names the class of the body, and says how to send
     * the body as text or JSON, so a body that is meant as text is not sent as a serialized Java object.
     */
    private static IllegalStateException objectMessageDisabledForBody(Object body) {
        if (body == null) {
            return objectMessageDisabled("creating ObjectMessage");
        }
        return new IllegalStateException(
                "JMS ObjectMessage is disabled by default for security reasons (creating ObjectMessage for the message body"
                                         + " of class: " + body.getClass().getName() + ")."
                                         + " To send the body as text, convert it to a String before sending (convertBodyTo"
                                         + " with type String), or marshal it (for example to JSON)."
                                         + " To send it as a serialized Java object, set objectMessageEnabled=true on the SJMS"
                                         + " endpoint or component.");
    }

    /**
     * Applies the configured (or default) deserialization filter to the class of an object returned by
     * {@link jakarta.jms.ObjectMessage#getObject()}. Throws {@link SecurityException} if the class is rejected.
     *
     * <p>
     * Note: this check runs <em>after</em> the JMS provider has already deserialized the payload. It prevents
     * unexpected classes from being propagated to the route, but it cannot, on its own, stop gadget chains whose
     * {@code readObject()} fires inside the provider's {@code ObjectInputStream}. Complete protection requires
     * configuring the JMS provider's own deserialization filter and/or the JVM-wide {@code -Djdk.serialFilter}.
     */
    protected void checkDeserializedClass(Object payload) {
        if (payload == null) {
            return;
        }
        Class<?> clazz = payload.getClass();
        ObjectInputFilter.Status status = DeserializationFilterHelper.checkClass(deserializationFilter, clazz);
        if (status == ObjectInputFilter.Status.REJECTED) {
            throw new SecurityException(
                    "JMS ObjectMessage deserialization blocked for class: " + clazz.getName()
                                        + ". Configure the 'deserializationFilter' endpoint option or -Djdk.serialFilter to allow it.");
        }
    }

    /**
     * Extracts the body from the JMS message
     *
     * @param  exchange the exchange
     * @param  message  the message to extract its body
     * @return          the body, can be <tt>null</tt>
     */
    public Object extractBodyFromJms(Exchange exchange, Message message) {
        try {
            // if we are configured to not map the jms message then return it as body
            if (!mapJmsMessage) {
                LOG.trace("Option map JMS message is false so using JMS message as body: {}", message);
                return message;
            }

            if (message instanceof ObjectMessage objectMessage) {
                if (!isObjectMessageEnabled()) {
                    throw objectMessageDisabled("receiving ObjectMessage");
                }
                LOG.trace("Extracting body as a ObjectMessage from JMS message: {}", message);
                Object payload = objectMessage.getObject();
                checkDeserializedClass(payload);
                if (payload instanceof DefaultExchangeHolder holder) {
                    DefaultExchangeHolder.unmarshal(exchange, holder); // NOSONAR
                    return exchange.getIn().getBody();
                } else {
                    return payload;
                }
            } else if (message instanceof TextMessage textMessage) {
                LOG.trace("Extracting body as a TextMessage from JMS message: {}", message);
                return textMessage.getText();
            } else if (message instanceof MapMessage mapMessage) {
                LOG.trace("Extracting body as a MapMessage from JMS message: {}", message);
                return createMapFromMapMessage(mapMessage);
            } else if (message instanceof BytesMessage bytesMessage) {
                LOG.trace("Extracting body as a BytesMessage from JMS message: {}", message);
                return createByteArrayFromBytesMessage(bytesMessage);
            } else if (message instanceof StreamMessage streamMessage) {
                LOG.trace("Extracting body as a StreamMessage from JMS message: {}", message);
                return createInputStreamFromStreamMessage(streamMessage);
            } else {
                return null;
            }
        } catch (JMSException e) {
            throw new RuntimeCamelException("Failed to extract body due to: " + e + ". Message: " + message, e);
        }
    }

    public Map<String, Object> extractHeadersFromJms(Message jmsMessage, Exchange exchange) {
        Map<String, Object> map = new HashMap<>();
        if (jmsMessage != null) {
            // lets populate the standard JMS message headers
            try {
                map.put(JmsConstants.JMS_CORRELATION_ID, jmsMessage.getJMSCorrelationID());
                map.put(JmsConstants.JMS_CORRELATION_ID_AS_BYTES, JmsMessageHelper.getJMSCorrelationIDAsBytes(jmsMessage));
                map.put(JmsConstants.JMS_DELIVERY_MODE, jmsMessage.getJMSDeliveryMode());
                map.put(JmsConstants.JMS_DESTINATION, jmsMessage.getJMSDestination());
                map.put(JmsConstants.JMS_EXPIRATION, jmsMessage.getJMSExpiration());
                map.put(JmsConstants.JMS_MESSAGE_ID, jmsMessage.getJMSMessageID());
                map.put(JmsConstants.JMS_PRIORITY, jmsMessage.getJMSPriority());
                map.put(JmsConstants.JMS_REDELIVERED, jmsMessage.getJMSRedelivered());
                map.put(JmsConstants.JMS_TIMESTAMP, jmsMessage.getJMSTimestamp());

                map.put(JmsConstants.JMS_REPLY_TO, JmsMessageHelper.getJMSReplyTo(jmsMessage));
                map.put(JmsConstants.JMS_TYPE, JmsMessageHelper.getJMSType(jmsMessage));

                // this works around a bug in the ActiveMQ property handling
                map.put(JmsConstants.JMSX_GROUP_ID, JmsMessageHelper.getStringProperty(jmsMessage, JmsConstants.JMSX_GROUP_ID));
                map.put(JmsConstants.JMSX_USER_ID, JmsMessageHelper.getStringProperty(jmsMessage, JmsConstants.JMSX_USER_ID));
            } catch (JMSException e) {
                throw new RuntimeCamelException(e);
            }

            Enumeration<?> names;
            try {
                names = jmsMessage.getPropertyNames();
            } catch (JMSException e) {
                throw new RuntimeCamelException(e);
            }
            while (names.hasMoreElements()) {
                String name = names.nextElement().toString();
                try {
                    Object value = JmsMessageHelper.getProperty(jmsMessage, name);
                    if (headerFilterStrategy != null
                            && headerFilterStrategy.applyFilterToExternalHeaders(name, value, exchange)) {
                        continue;
                    }

                    // must decode back from safe JMS header name to original header name
                    // when storing on this Camel JmsMessage object.
                    String key = jmsJmsKeyFormatStrategy.decodeKey(name);
                    map.put(key, value);
                } catch (JMSException e) {
                    throw new RuntimeCamelException(name, e);
                }
            }
        }

        return map;
    }

    public Object getObjectProperty(Message jmsMessage, String name) throws JMSException {
        // try a direct lookup first
        Object answer = jmsMessage.getObjectProperty(name);
        if (answer == null) {
            // then encode the key and do another lookup
            String key = jmsJmsKeyFormatStrategy.encodeKey(name);
            answer = jmsMessage.getObjectProperty(key);
        }
        return answer;
    }

    protected Object createInputStreamFromStreamMessage(StreamMessage message) {
        return new StreamMessageInputStream(message);
    }

    protected byte[] createByteArrayFromBytesMessage(BytesMessage message) throws JMSException {
        if (message.getBodyLength() > Integer.MAX_VALUE) {
            LOG.warn("Length of BytesMessage is too long: {}", message.getBodyLength());
            return null;
        }
        byte[] result = new byte[(int) message.getBodyLength()];
        message.readBytes(result);
        return result;
    }

    /**
     * Creates a JMS message from the Camel exchange and message
     *
     * @param  exchange     the current exchange
     * @param  camelMessage the body to make a jakarta.jms.Message as
     * @param  session      the JMS session used to create the message
     * @param  cause        optional exception occurred that should be sent as reply instead of a regular body
     * @return              a newly created JMS Message instance containing the
     * @throws JMSException if the message could not be created
     */
    public Message makeJmsMessage(Exchange exchange, org.apache.camel.Message camelMessage, Session session, Exception cause)
            throws JMSException {
        Message answer;

        if (cause != null) {
            // an exception occurred so send it as response
            LOG.debug("Will create JmsMessage with caused exception: {}", cause.getMessage(), cause);
            // create jms message containing the caused exception
            answer = createJmsMessage(cause, session);
        } else {
            // create regular jms message using the camel message body
            answer = createJmsMessage(exchange, camelMessage.getBody(), camelMessage.getHeaders(), session,
                    exchange.getContext());
            appendJmsProperties(answer, exchange, camelMessage.getHeaders());
        }

        if (answer != null && messageCreatedStrategy != null) {
            messageCreatedStrategy.onMessageCreated(answer, session, exchange, null);
        }
        return answer;
    }

    /**
     * Appends the JMS headers from the Camel {@link Message}
     */
    public void appendJmsProperties(Message jmsMessage, Exchange exchange, Map<String, Object> headers) throws JMSException {
        if (headers != null) {
            Set<Map.Entry<String, Object>> entries = headers.entrySet();
            for (Map.Entry<String, Object> entry : entries) {
                String headerName = entry.getKey();
                Object headerValue = entry.getValue();
                appendJmsProperty(jmsMessage, exchange, headerName, headerValue);
            }
        }
    }

    public void appendJmsProperty(Message jmsMessage, Exchange exchange, String headerName, Object headerValue)
            throws JMSException {
        if (isStandardJMSHeader(headerName)) {
            if (headerName.equalsIgnoreCase(JmsConstants.JMS_CORRELATION_ID)) {
                jmsMessage.setJMSCorrelationID(ExchangeHelper.convertToType(exchange, String.class, headerValue));
            } else if (headerName.equalsIgnoreCase(JmsConstants.JMS_REPLY_TO) && headerValue != null) {
                if (headerValue instanceof String s) {
                    // if the value is a String we must normalize it first, and must include the prefix
                    // as ActiveMQ requires that when converting the String to a jakarta.jms.Destination type
                    headerValue = normalizeDestinationName(s, true);
                }
                Destination replyTo = ExchangeHelper.convertToType(exchange, Destination.class, headerValue);
                JmsMessageHelper.setJMSReplyTo(jmsMessage, replyTo);
            } else if (headerName.equalsIgnoreCase(JmsConstants.JMS_TYPE)) {
                jmsMessage.setJMSType(ExchangeHelper.convertToType(exchange, String.class, headerValue));
            } else if (headerName.equalsIgnoreCase(JmsConstants.JMS_PRIORITY)) {
                jmsMessage.setJMSPriority(ExchangeHelper.convertToType(exchange, Integer.class, headerValue));
            } else if (headerName.equalsIgnoreCase(JmsConstants.JMS_DELIVERY_MODE)) {
                JmsMessageHelper.setJMSDeliveryMode(exchange, jmsMessage, headerValue);
            } else if (headerName.equalsIgnoreCase(JmsConstants.JMS_EXPIRATION)) {
                jmsMessage.setJMSExpiration(ExchangeHelper.convertToType(exchange, Long.class, headerValue));
            } else {
                // The following properties are set by the MessageProducer:
                // JMSDestination
                // The following are set on the underlying JMS provider:
                // JMSMessageID, JMSTimestamp, JMSRedelivered
                // log at trace level to not spam log
                LOG.trace("Ignoring JMS header: {} with value: {}", headerName, headerValue);
            }
        } else if (shouldOutputHeader(headerName, headerValue, exchange)) {
            // only primitive headers and strings is allowed as properties
            // see message properties: http://java.sun.com/j2ee/1.4/docs/api/javax/jms/Message.html
            Object value = getValidJMSHeaderValue(headerName, headerValue);
            if (value != null) {
                // must encode to safe JMS header name before setting property on jmsMessage
                String key = jmsJmsKeyFormatStrategy.encodeKey(headerName);
                // set the property
                JmsMessageHelper.setProperty(jmsMessage, key, value);
            } else if (LOG.isDebugEnabled()) {
                // okay the value is not a primitive or string so we cannot sent it over the wire
                LOG.debug("Ignoring non primitive header: {} of class: {} with value: {}",
                        headerName, headerValue.getClass().getName(), headerValue);
            }
        }
    }

    /**
     * Is the given header a standard JMS header
     *
     * @param  headerName the header name
     * @return            <tt>true</tt> if its a standard JMS header
     */
    protected boolean isStandardJMSHeader(String headerName) {
        if (STANDARD_JMS_HEADERS.contains(headerName)) {
            return true;
        }
        if (!headerName.startsWith("JMS")) {
            return false;
        }
        if (headerName.startsWith("JMSX")) {
            return false;
        }
        // vendors will use JMS_XXX as their special headers (where XXX is vendor name, such as JMS_IBM)
        if (headerName.startsWith("JMS_")) {
            return false;
        }

        // the 4th char must be a letter to be a standard JMS header
        if (headerName.length() > 3) {
            char fourth = headerName.charAt(3);
            if (Character.isLetter(fourth)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Strategy to test if the given header is valid according to the JMS spec to be set as a property on the JMS
     * message.
     * <p/>
     * This default implementation will allow:
     * <ul>
     * <li>any primitives and their counter Objects (Integer, Double etc.)</li>
     * <li>String and any other literals, Character, CharSequence</li>
     * <li>Boolean</li>
     * <li>Number</li>
     * <li>java.util.Date</li>
     * </ul>
     *
     * @param  headerName  the header name
     * @param  headerValue the header value
     * @return             the value to use, <tt>null</tt> to ignore this header
     */
    protected Object getValidJMSHeaderValue(String headerName, Object headerValue) {
        if (headerValue instanceof String) {
            return headerValue;
        } else if (headerValue instanceof BigInteger) {
            return headerValue.toString();
        } else if (headerValue instanceof BigDecimal) {
            return headerValue.toString();
        } else if (headerValue instanceof Number) {
            return headerValue;
        } else if (headerValue instanceof Character) {
            return headerValue;
        } else if (headerValue instanceof CharSequence) {
            return headerValue.toString();
        } else if (headerValue instanceof Boolean) {
            return headerValue;
        } else if (headerValue instanceof Date) {
            return headerValue.toString();
        }
        return null;
    }

    protected Message createJmsMessage(Exception cause, Session session) throws JMSException {
        if (!isObjectMessageEnabled()) {
            throw objectMessageDisabled("transferException reply");
        }
        LOG.trace("Using JmsMessageType: {}", JmsMessageType.Object);
        Message answer = session.createObjectMessage(cause);
        // ensure default delivery mode is used by default
        answer.setJMSDeliveryMode(Message.DEFAULT_DELIVERY_MODE);
        return answer;
    }

    protected Message createJmsMessage(
            Exchange exchange, Object body, Map<String, Object> headers, Session session, CamelContext context)
            throws JMSException {

        JmsMessageType type = jmsMessageType;
        if (type == null) {
            // no explicit type so determine via body
            type = getJMSMessageTypeForBody(exchange, body, headers, session, context);
        }

        // create the JmsMessage based on the type
        if (type != null) {
            if (body == null && !allowNullBody) {
                throw new JMSException("Cannot send message as message body is null, and option allowNullBody is false.");
            }
            LOG.trace("Using JmsMessageType: {}", type);
            Message answer = createJmsMessageForType(exchange, body, session, context, type);
            // ensure default delivery mode is used by default
            answer.setJMSDeliveryMode(Message.DEFAULT_DELIVERY_MODE);
            return answer;
        }

        // check for null body
        if (body == null && !allowNullBody) {
            throw new JMSException("Cannot send message as message body is null, and option allowNullBody is false.");
        }

        // fail if the body could not be mapped, as sending an empty message would lose the body
        if (body != null) {
            throw new MessageFormatException(
                    "Cannot determine which JMS message type to use for the message body of class: "
                                             + body.getClass().getName()
                                             + ". If you want to send a POJO then your class might need to implement java.io.Serializable"
                                             + " (and enable the objectMessageEnabled option)"
                                             + ", or you can force a specific type by setting the jmsMessageType option on the JMS endpoint"
                                             + ", or you can marshal the body (for example to JSON or XML) before sending.");
        }

        // return a default message for a null body
        Message answer = session.createMessage();
        // ensure default delivery mode is used by default
        answer.setJMSDeliveryMode(Message.DEFAULT_DELIVERY_MODE);
        return answer;
    }

    /**
     * Return the {@link JmsMessageType}
     *
     * @return type or null if no mapping was possible
     */
    protected JmsMessageType getJMSMessageTypeForBody(
            Exchange exchange, Object body, Map<String, Object> headers, Session session, CamelContext context) {
        JmsMessageType type = null;
        // let body determine the type
        if (body instanceof Node || body instanceof CharSequence) {
            // any text (such as a StringBuilder or a Groovy GString) is sent as text, not as a serialized Java object
            type = JmsMessageType.Text;
        } else if (body instanceof byte[] || body instanceof WrappedFile || body instanceof File || body instanceof Reader
                || body instanceof InputStream || body instanceof ByteBuffer || body instanceof StreamCache) {
            type = JmsMessageType.Bytes;
        } else if (body instanceof Map) {
            type = JmsMessageType.Map;
        } else if (body instanceof Serializable) {
            type = JmsMessageType.Object;
        } else if (exchange.getContext().getTypeConverter().tryConvertTo(File.class, body) != null
                || exchange.getContext().getTypeConverter().tryConvertTo(InputStream.class, body) != null) {
            type = JmsMessageType.Bytes;
        }
        return type;
    }

    /**
     *
     * Create the {@link Message}
     *
     * @return              jmsMessage
     * @throws JMSException if the message cannot be created, or the type is not supported
     */
    protected Message createJmsMessageForType(
            Exchange exchange, Object body, Session session, CamelContext context,
            JmsMessageType type)
            throws JMSException {
        switch (type) {
            case Text: {
                TextMessage message = session.createTextMessage();
                if (body != null) {
                    String payload = context.getTypeConverter().convertTo(String.class, exchange, body);
                    message.setText(payload);
                }
                return message;
            }
            case Bytes: {
                BytesMessage message = session.createBytesMessage();
                if (body != null) {
                    byte[] payload = context.getTypeConverter().convertTo(byte[].class, exchange, body);
                    message.writeBytes(payload);
                }
                return message;
            }
            case Map: {
                MapMessage message = session.createMapMessage();
                if (body != null) {
                    Map<?, ?> payload = context.getTypeConverter().convertTo(Map.class, exchange, body);
                    populateMapMessage(message, payload, context);
                }
                return message;
            }
            case Object: {
                if (!isObjectMessageEnabled()) {
                    throw objectMessageDisabledForBody(body);
                }
                ObjectMessage message = session.createObjectMessage();
                if (body != null) {
                    try {
                        Serializable payload
                                = context.getTypeConverter().mandatoryConvertTo(Serializable.class, exchange, body);
                        message.setObject(payload);
                    } catch (NoTypeConversionAvailableException e) {
                        // cannot convert to serializable then thrown an exception to avoid sending a null message
                        JMSException cause = new MessageFormatException(e.getMessage());
                        cause.initCause(e);
                        throw cause;
                    }
                }
                return message;
            }
            case Stream: {
                StreamMessage message = session.createStreamMessage();
                if (body != null) {
                    InputStream is = null;
                    try {
                        is = context.getTypeConverter().mandatoryConvertTo(InputStream.class, exchange, body);
                        byte[] buffer = new byte[FileUtil.BUFFER_SIZE];
                        int len;
                        while ((len = is.read(buffer)) >= 0) {
                            message.writeBytes(buffer, 0, len);
                        }
                    } catch (NoTypeConversionAvailableException | IOException e) {
                        // cannot convert to inputstream then thrown an exception to avoid sending a null message
                        JMSException cause = new MessageFormatException(e.getMessage());
                        cause.initCause(e);
                        throw cause;
                    } finally {
                        IOHelper.close(is);
                    }
                }
                return message;
            }
            default:
                break;
        }
        throw new JMSException(
                "Cannot create JMS message of type " + type + ". Supported types are: Bytes, Map, Object, Stream, Text.");
    }

    /**
     * Populates a {@link MapMessage} from a {@link Map} instance.
     */
    protected void populateMapMessage(MapMessage message, Map<?, ?> map, CamelContext context)
            throws JMSException {
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String keyString = CamelContextHelper.convertTo(context, String.class, entry.getKey());
            if (keyString != null) {
                Object value = entry.getValue();
                // JMS takes only primitive wrappers, String and byte[] in a MapMessage, so text such as a
                // StringBuilder or a Groovy GString goes in as a String
                message.setObject(keyString, value instanceof CharSequence cs ? cs.toString() : value);
            }
        }
    }

    /**
     * Extracts a {@link Map} from a {@link MapMessage}
     */
    public Map<String, Object> createMapFromMapMessage(MapMessage message) throws JMSException {
        Map<String, Object> answer = new HashMap<>();
        Enumeration<?> names = message.getMapNames();
        while (names.hasMoreElements()) {
            String name = names.nextElement().toString();
            Object value = message.getObject(name);
            answer.put(name, value);
        }
        return answer;
    }

    /**
     * Strategy to allow filtering of headers which are put on the JMS message
     * <p/>
     * <b>Note</b>: Currently only supports sending java identifiers as keys
     */
    protected boolean shouldOutputHeader(String headerName, Object headerValue, Exchange exchange) {
        return headerFilterStrategy == null
                || !headerFilterStrategy.applyFilterToCamelHeaders(headerName, headerValue, exchange);
    }

}
