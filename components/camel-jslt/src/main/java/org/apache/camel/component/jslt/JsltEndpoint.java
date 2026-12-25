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
package org.apache.camel.component.jslt;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.SerializationConfig;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.ser.BeanSerializerModifier;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.schibsted.spt.data.jslt.Expression;
import com.schibsted.spt.data.jslt.Function;
import com.schibsted.spt.data.jslt.JsltException;
import com.schibsted.spt.data.jslt.Parser;
import com.schibsted.spt.data.jslt.filters.DefaultJsonFilter;
import com.schibsted.spt.data.jslt.filters.JsonFilter;
import org.apache.camel.Category;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.Message;
import org.apache.camel.ValidationException;
import org.apache.camel.WrappedFile;
import org.apache.camel.component.ResourceEndpoint;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;

/**
 * Query or transform JSON payloads using JSLT.
 */
@UriEndpoint(firstVersion = "3.1.0", scheme = "jslt", title = "JSLT", syntax = "jslt:resourceUri", producerOnly = true,
             remote = false, category = { Category.TRANSFORMATION }, headersClass = JsltConstants.class)
@BodyTypes(producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE }, format = "json",
                                  description = "JSON as text, bytes, a stream, a Reader or a java.io.File, such as the file of"
                                                + " the file consumer. A Map, a List, a JsonNode or no body fails: marshal"
                                                + " parsed JSON first"),
           producerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String", format = "json",
                                   description = "The result as JSON text, pretty printed with prettyPrint=true"))
public class JsltEndpoint extends ResourceEndpoint {

    private static final ObjectMapper OBJECT_MAPPER;
    private static final JsonFilter DEFAULT_JSON_FILTER = new DefaultJsonFilter();

    static {
        OBJECT_MAPPER = new ObjectMapper();
        OBJECT_MAPPER.setSerializerFactory(OBJECT_MAPPER.getSerializerFactory().withSerializerModifier(
                new SafeTypesOnlySerializerModifier()));
    }

    private static final ObjectMapper DEFAULT_INPUT_MAPPER = new ObjectMapper();

    private volatile Expression transform;

    @UriParam(defaultValue = "false",
              description = "Whether the producer reads the CamelJsltString and CamelJsltResourceUri headers. If false, the"
                            + " producer ignores both headers. A JSLT expression from a header can do all that JSLT allows,"
                            + " such as calling the configured functions and importing modules from the classpath, and the"
                            + " CamelJsltResourceUri header can name any resource, such as a file or an http URL. Enable it"
                            + " only when the route sets these headers, not a message sender.")
    private boolean allowTemplateFromHeader;
    @UriParam(defaultValue = "false", label = "common",
              description = "If true, JSON in output message is pretty printed.")
    private boolean prettyPrint;
    @UriParam(defaultValue = "false",
              description = "Whether to read the floating-point numbers of the input JSON as BigDecimal instead of Double"
                            + " (the Jackson DeserializationFeature USE_BIG_DECIMAL_FOR_FLOATS), so that the numbers the JSLT"
                            + " expression copies unchanged keep their exact decimal value. The arithmetic operators of JSLT"
                            + " still compute with double. The feature applies only to reading the message body; a configured"
                            + " objectMapper is not changed.")
    private boolean mapBigDecimalAsFloats;
    @UriParam(description = "The Jackson ObjectMapper that parses the message body into the input JSON of the JSLT"
                            + " expression. It is not used for the headers, variables or the result. If not set, an"
                            + " ObjectMapper with the default settings is used.")
    private ObjectMapper objectMapper;

    public JsltEndpoint() {
    }

    public JsltEndpoint(String uri, JsltComponent component, String resourceUri) {
        super(uri, component, resourceUri);
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @Override
    public void clearContentCache() {
        super.clearContentCache();
        this.transform = null;
    }

    @Override
    public ExchangePattern getExchangePattern() {
        return ExchangePattern.InOut;
    }

    @Override
    protected String createEndpointUri() {
        return "jslt:" + getResourceUri();
    }

    private Expression getTransform(Message msg) throws Exception {
        if (allowTemplateFromHeader) {
            final String jsltStringFromHeader = msg.getHeader(JsltConstants.HEADER_JSLT_STRING, String.class);
            if (jsltStringFromHeader != null) {
                msg.removeHeader(JsltConstants.HEADER_JSLT_STRING);
                return compile(new ByteArrayInputStream(jsltStringFromHeader.getBytes(StandardCharsets.UTF_8)), "<inline>");
            }
        }

        if (!isContentCache()) {
            return compileResource();
        }

        Expression answer = transform;
        if (answer == null) {
            getInternalLock().lock();
            try {
                answer = transform;
                if (answer == null) {
                    answer = compileResource();
                    transform = answer;
                }
            } finally {
                getInternalLock().unlock();
            }
        }
        return answer;
    }

    private Expression compileResource() throws Exception {
        final String transformSource = getResourceUri();
        if (log.isDebugEnabled()) {
            log.debug("Jslt content read from resource {} for endpoint {}", transformSource, getEndpointUri());
        }
        final InputStream stream = getResourceAsInputStream();
        if (stream == null) {
            throw new JsltException("Cannot load resource '" + transformSource + "': not found");
        }
        return compile(stream, transformSource);
    }

    private Expression compile(InputStream stream, String transformSource) {
        final Collection<Function> functions = Objects.requireNonNullElse(
                ((JsltComponent) getComponent()).getFunctions(),
                Collections.emptyList());

        final JsonFilter objectFilter = Objects.requireNonNullElse(
                ((JsltComponent) getComponent()).getObjectFilter(),
                DEFAULT_JSON_FILTER);

        try {
            return new Parser(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .withFunctions(functions)
                    .withObjectFilter(objectFilter)
                    .withSource(transformSource)
                    .compile();
        } finally {
            // the stream is consumed only on .compile(), cannot be closed before
            IOHelper.close(stream);
        }
    }

    public JsltEndpoint findOrCreateEndpoint(String uri, String newResourceUri) {
        String newUri = uri.replace(getResourceUri(), newResourceUri);
        log.debug("Getting endpoint with URI: {}", newUri);
        return getCamelContext().getEndpoint(newUri, JsltEndpoint.class);
    }

    @Override
    protected void onExchange(Exchange exchange) throws Exception {
        String path = getResourceUri();
        ObjectHelper.notNull(path, "resourceUri");

        String newResourceUri = null;
        if (allowTemplateFromHeader) {
            newResourceUri = exchange.getIn().getHeader(JsltConstants.HEADER_JSLT_RESOURCE_URI, String.class);
        }
        if (newResourceUri != null) {
            exchange.getIn().removeHeader(JsltConstants.HEADER_JSLT_RESOURCE_URI);

            log.debug("{} set to {} creating new endpoint to handle exchange", JsltConstants.HEADER_JSLT_RESOURCE_URI,
                    newResourceUri);
            JsltEndpoint newEndpoint = findOrCreateEndpoint(getEndpointUri(), newResourceUri);
            newEndpoint.onExchange(exchange);
            return;
        }

        JsonNode input;

        // a reader with the feature enabled, so the configured (possibly shared) ObjectMapper is not changed
        ObjectMapper objectMapper = Objects.requireNonNullElse(getObjectMapper(), DEFAULT_INPUT_MAPPER);
        ObjectReader reader = objectMapper.reader();
        if (isMapBigDecimalAsFloats()) {
            reader = reader.with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
        }

        Object body = exchange.getIn().getBody();
        if (body instanceof WrappedFile) {
            body = ((WrappedFile<?>) body).getFile();
        }
        if (body instanceof String string) {
            input = reader.readTree(string);
        } else if (body instanceof Reader bodyReader) {
            input = reader.readTree(bodyReader);
        } else if (body instanceof File file) {
            try (InputStream is = Files.newInputStream(file.toPath())) {
                input = reader.readTree(is);
            }
        } else if (body instanceof byte[] byteArray) {
            input = reader.readTree(byteArray);
        } else if (body instanceof InputStream inputstream) {
            input = reader.readTree(inputstream);
        } else {
            throw new ValidationException(exchange, "Allowed body types are String, Reader, File, byte[] or InputStream.");
        }

        Map<String, JsonNode> variables = extractVariables(exchange);
        JsonNode output = getTransform(exchange.getMessage()).apply(variables, input);

        String result = isPrettyPrint() ? output.toPrettyString() : output.toString();
        ExchangeHelper.setInOutBodyPatternAware(exchange, result);
    }

    /**
     * Extract the variables from the headers in the message.
     */
    private Map<String, JsonNode> extractVariables(Exchange exchange) {
        Map<String, Object> variableMap = ExchangeHelper.createVariableMap(exchange, isAllowContextMapAll());
        Map<String, JsonNode> serializedVariableMap = new HashMap<>();
        if (variableMap.containsKey("headers")) {
            serializedVariableMap.put("headers", serializeMapToJsonNode((Map<String, Object>) variableMap.get("headers")));
        }
        if (variableMap.containsKey("variables")) {
            serializedVariableMap.put("variables", serializeMapToJsonNode((Map<String, Object>) variableMap.get("variables")));
        }
        if (variableMap.containsKey("exchange")) {
            Exchange ex = (Exchange) variableMap.get("exchange");
            ObjectNode exchangeNode = OBJECT_MAPPER.createObjectNode();
            if (ex.getProperties() != null) {
                exchangeNode.set("properties", serializeMapToJsonNode(ex.getProperties()));
            }
            serializedVariableMap.put("exchange", exchangeNode);
        }
        return serializedVariableMap;
    }

    private ObjectNode serializeMapToJsonNode(Map<String, Object> map) {
        ObjectNode mapNode = OBJECT_MAPPER.createObjectNode();
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            if (entry.getValue() != null) {
                try {
                    // Use Jackson to convert value to JsonNode
                    mapNode.set(entry.getKey(), OBJECT_MAPPER.valueToTree(entry.getValue()));
                } catch (IllegalArgumentException e) {
                    //If Jackson cannot convert the value to json (e.g. infinite recursion in the value to serialize)
                    log.debug("Value could not be converted to JsonNode", e);
                }
            }
        }
        return mapNode;
    }

    public boolean isPrettyPrint() {
        return prettyPrint;
    }

    /**
     * If true, JSON in output message is pretty printed.
     */
    public void setPrettyPrint(boolean prettyPrint) {
        this.prettyPrint = prettyPrint;
    }

    public boolean isAllowTemplateFromHeader() {
        return allowTemplateFromHeader;
    }

    /**
     * Whether the producer reads the CamelJsltString and CamelJsltResourceUri headers. If false, the producer ignores
     * both headers. A JSLT expression from a header can do all that JSLT allows, such as calling the configured
     * functions and importing modules from the classpath, and the CamelJsltResourceUri header can name any resource,
     * such as a file or an http URL. Enable it only when the route sets these headers, not a message sender.
     */
    public void setAllowTemplateFromHeader(boolean allowTemplateFromHeader) {
        this.allowTemplateFromHeader = allowTemplateFromHeader;
    }

    public boolean isMapBigDecimalAsFloats() {
        return mapBigDecimalAsFloats;
    }

    /**
     * Whether to read the floating-point numbers of the input JSON as BigDecimal instead of Double (the Jackson
     * DeserializationFeature USE_BIG_DECIMAL_FOR_FLOATS), so that the numbers the JSLT expression copies unchanged keep
     * their exact decimal value. The arithmetic operators of JSLT still compute with double. The feature applies only
     * to reading the message body; a configured objectMapper is not changed.
     */
    public void setMapBigDecimalAsFloats(boolean mapBigDecimalAsFloats) {
        this.mapBigDecimalAsFloats = mapBigDecimalAsFloats;
    }

    public ObjectMapper getObjectMapper() {
        return objectMapper;
    }

    /**
     * The Jackson ObjectMapper that parses the message body into the input JSON of the JSLT expression. It is not used
     * for the headers, variables or the result. If not set, an ObjectMapper with the default settings is used.
     */
    public void setObjectMapper(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    private static class SafeTypesOnlySerializerModifier extends BeanSerializerModifier {
        // Serialize only safe types: primitives, records, serializable objects and
        // collections/maps/arrays of them. To avoid serializing something like Response object.
        // Types that are not safe are serialized as their toString() value.
        @Override
        public JsonSerializer<?> modifySerializer(
                SerializationConfig config, BeanDescription beanDesc,
                JsonSerializer<?> serializer) {
            final Class<?> beanClass = beanDesc.getBeanClass();

            if (Collection.class.isAssignableFrom(beanClass)
                    || Map.class.isAssignableFrom(beanClass)
                    || beanClass.isArray()
                    || beanClass.isPrimitive()
                    || isRecord(beanClass)
                    || Serializable.class.isAssignableFrom(beanClass)) {
                return serializer;
            }

            return ToStringSerializer.instance;
        }

        private static boolean isRecord(Class<?> clazz) {
            // This is available since Java 16.
            return clazz.isRecord();
        }
    }
}
