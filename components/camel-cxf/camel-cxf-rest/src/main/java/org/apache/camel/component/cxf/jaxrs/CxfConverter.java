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
package org.apache.camel.component.cxf.jaxrs;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;
import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPMessage;

import javax.xml.namespace.QName;

import org.apache.camel.Converter;
import org.apache.camel.Exchange;
import org.apache.camel.StreamCache;
import org.apache.camel.TypeConverter;
import org.apache.camel.component.cxf.common.DataFormat;
import org.apache.camel.converter.stream.CachedOutputStream;
import org.apache.camel.spi.TypeConverterRegistry;
import org.apache.camel.support.ExchangeHelper;
import org.apache.cxf.message.Message;
import org.apache.cxf.message.MessageContentsList;

import static org.apache.camel.TypeConverter.MISS_VALUE;
import static org.apache.camel.component.cxf.converter.CxfConverter.tryCoerceFirstArrayElement;

/**
 * The <a href="http://camel.apache.org/type-converter.html">Type Converters</a> for CXF related types' converting .
 */
@Converter(generateLoader = true)
public final class CxfConverter {

    private CxfConverter() {
        // Helper class
    }

    @Converter
    public static MessageContentsList toMessageContentsList(final Object[] array) {
        if (array != null) {
            return new MessageContentsList(array);
        } else {
            return new MessageContentsList();
        }
    }

    @Converter
    public static QName toQName(String qname) {
        return QName.valueOf(qname);
    }

    @Converter
    public static Object[] toArray(Object object) {
        if (object instanceof Collection) {
            return ((Collection<?>) object).toArray();
        } else {
            Object[] answer;
            if (object == null) {
                answer = new Object[0];
            } else {
                answer = new Object[1];
                answer[0] = object;
            }
            return answer;
        }
    }

    @Converter
    public static String soapMessageToString(final SOAPMessage soapMessage, Exchange exchange)
            throws SOAPException, IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        soapMessage.writeTo(baos);
        return baos.toString(ExchangeHelper.getCharsetName(exchange));
    }

    @Converter
    public static InputStream soapMessageToInputStream(final SOAPMessage soapMessage, Exchange exchange)
            throws SOAPException, IOException {
        CachedOutputStream cos = new CachedOutputStream(exchange);
        // close it once written, so that a spooled message does not hold a file open until the exchange completes
        try (cos) {
            soapMessage.writeTo(cos);
        }
        return cos.getInputStream();
    }

    @Converter
    public static DataFormat toDataFormat(final String name) {
        return DataFormat.valueOf(name.toUpperCase(Locale.ROOT));
    }

    @Converter(allowNull = true)
    public static InputStream toInputStream(Response response, Exchange exchange) {
        Object obj = response.getEntity();

        if (obj == null) {
            return null;
        }

        if (obj instanceof InputStream inputStream) {
            // short circuit the lookup
            return inputStream;
        }

        TypeConverterRegistry registry = exchange.getContext().getTypeConverterRegistry();
        TypeConverter tc = registry.lookup(InputStream.class, obj.getClass());

        if (tc != null) {
            return tc.convertTo(InputStream.class, exchange, obj);
        }

        return null;
    }

    @Converter(allowNull = true)
    public static StreamCache toStreamCache(Response response, Exchange exchange) {
        if (response == null) {
            return null;
        }

        // retrieve the HTTP status from the Response object
        // and set it explicitly on the Exchange's IN message headers.
        // This ensures the status code is saved before the conversion loses the Response object context.
        int status = response.getStatus();
        if (status > 0) {
            exchange.getMessage().setHeader(Exchange.HTTP_RESPONSE_CODE, status);
        }

        // Preserve response metadata headers (e.g. Content-Type) before the Response object
        // is consumed by the conversion. Without this, headers set via Response.type() or
        // Response.header() are lost when the body becomes a StreamCache (CAMEL-23249).
        MediaType mediaType = response.getMediaType();
        if (mediaType != null) {
            exchange.getMessage().setHeader(Exchange.CONTENT_TYPE, mediaType.toString());
        }
        // Save other response headers (e.g. custom headers) into the PROTOCOL_HEADERS map
        // so they are propagated to the CXF outMessage by populateViaResponse.
        MultivaluedMap<String, Object> metadata = response.getMetadata();
        if (metadata != null && !metadata.isEmpty()) {
            Map<String, Object> protocolHeaders = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (String headerName : metadata.keySet()) {
                if ("Content-Type".equalsIgnoreCase(headerName)) {
                    continue;
                }
                String headerValue = response.getHeaderString(headerName);
                if (headerValue != null) {
                    protocolHeaders.put(headerName, Arrays.asList(headerValue));
                }
            }
            if (!protocolHeaders.isEmpty()) {
                exchange.getMessage().setHeader(Message.PROTOCOL_HEADERS, protocolHeaders);
            }
        }

        // Convert the body (entity) to an InputStream
        InputStream is = toInputStream(response, exchange);
        //If there is no entity body, provide an empty stream
        // to ensure we return a valid StreamCache instead of null (which would be wrapped as Void.class).
        if (is == null) {
            is = new ByteArrayInputStream(new byte[0]);
        }

        // Find the appropriate TypeConverter for StreamCache
        TypeConverterRegistry registry = exchange.getContext().getTypeConverterRegistry();
        TypeConverter tc = registry.lookup(StreamCache.class, is.getClass());

        if (tc != null) {
            // Convert the InputStream payload into a StreamCache
            return tc.convertTo(StreamCache.class, exchange, is);
        }

        return null;

    }

    /**
     * Use a fallback type converter so we can convert the embedded list element if the value is MessageContentsList.
     * The algorithm of this converter finds the first non-null list element from the list and applies conversion to the
     * list element.
     *
     * @param  type     the desired type to be converted to
     * @param  exchange optional exchange which can be null
     * @param  value    the object to be converted
     * @param  registry type converter registry
     * @return          the converted value of the desired type or null if no suitable converter found
     */
    @SuppressWarnings("unchecked")
    @Converter(fallback = true)
    public static <T> T convertTo(
            Class<T> type, Exchange exchange, Object value,
            TypeConverterRegistry registry) {

        // CXF-WS MessageContentsList class
        if (MessageContentsList.class.isAssignableFrom(value.getClass())) {
            MessageContentsList list = (MessageContentsList) value;

            // try to turn the first array element into the object that we want
            return tryCoerceFirstArrayElement(type, exchange, registry, list);
        }

        // CXF-RS Response class
        if (Response.class.isAssignableFrom(value.getClass())) {
            Response response = (Response) value;
            Object entity = response.getEntity();

            if (entity == null) {
                return (T) MISS_VALUE;
            }

            TypeConverter tc = registry.lookup(type, entity.getClass());
            if (tc != null) {
                return tc.convertTo(type, exchange, entity);
            }

            // return void to indicate its not possible to convert at this time
            return (T) MISS_VALUE;
        }

        return null;
    }
}
