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
package org.apache.camel.component.jolt;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;

import io.joltcommunity.jolt.Chainr;
import io.joltcommunity.jolt.ContextualTransform;
import io.joltcommunity.jolt.Defaultr;
import io.joltcommunity.jolt.JoltTransform;
import io.joltcommunity.jolt.JsonUtils;
import io.joltcommunity.jolt.Shiftr;
import io.joltcommunity.jolt.Sortr;
import io.joltcommunity.jolt.Transform;
import io.joltcommunity.jolt.removr.Removr;
import org.apache.camel.Category;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.StreamCache;
import org.apache.camel.WrappedFile;
import org.apache.camel.component.ResourceEndpoint;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.util.ObjectHelper;
import tools.jackson.databind.JsonNode;

/**
 * Transform JSON to JSON with a JOLT specification.
 */
@UriEndpoint(firstVersion = "2.16.0", scheme = "jolt", title = "JOLT", syntax = "jolt:resourceUri", producerOnly = true,
             remote = false, category = { Category.TRANSFORMATION }, headersClass = JoltConstants.class)
@Metadata(excludeProperties = "allowContextMapAll")
@BodyTypes(producerIn = @BodyType(value = {
        Carrier.MAP, Carrier.LIST, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM,
        Carrier.FILE }, format = "json",
                                  byOption = @BodyType.When(option = "inputType", value = "JsonString",
                                                            carriers = {
                                                                    Carrier.TEXT, Carrier.BYTES, Carrier.STREAM,
                                                                    Carrier.FILE }),
                                  description = "Parsed JSON (a Map or a List), or JSON as text, bytes, a stream, a file or a"
                                                + " Jackson JsonNode, which is parsed. Text that does not start with { or ["
                                                + " reaches the spec as it is. With inputType=JsonString the body is always"
                                                + " parsed as JSON"),
           producerOut = @BodyType(value = { Carrier.MAP, Carrier.LIST }, format = "json",
                                   byOption = @BodyType.When(option = "outputType", value = "JsonString",
                                                             carriers = Carrier.TEXT, javaType = "java.lang.String"),
                                   description = "The JSON the spec makes: a Map for an object, a List for an array; JSON text"
                                                 + " with outputType=JsonString"))
public class JoltEndpoint extends ResourceEndpoint {

    // the package of the Jackson 2 nodes (ObjectNode, ArrayNode, ...), checked by name as Jackson 2 is no dependency
    private static final String JACKSON2_NODE_PACKAGE = "com.fasterxml.jackson.databind.node.";

    // the transform set with setTransform (the transform option of the component), used in place of the spec
    private JoltTransform transform;
    // the transform built from the spec of resourceUri, kept only when contentCache is true
    private JoltTransform specTransform;

    @UriParam(defaultValue = "Hydrated",
              description = "Whether the producer sets the body to the result of the transform as it is or to its JSON text."
                            + " With Hydrated, the body is the result as it is, which is a Map for a JSON object and a List for"
                            + " a JSON array. With JsonString, the body is the result written as a JSON String.")
    private JoltInputOutputType outputType = JoltInputOutputType.Hydrated;

    @UriParam(defaultValue = "Hydrated",
              description = "Whether the producer parses the body as JSON or uses it as it is. With Hydrated, a body that is"
                            + " JSON text (its first non-whitespace character is { or [), bytes, a stream or a file is parsed"
                            + " as JSON, and any other body, such as a Map or a List, is used as it is. With JsonString, the"
                            + " body is always parsed as JSON. With both types, a Jackson JsonNode body is converted to a Map"
                            + " or a List.")
    private JoltInputOutputType inputType = JoltInputOutputType.Hydrated;

    @UriParam(defaultValue = "Chainr",
              description = "The JOLT transform that the producer builds from the spec of resourceUri. Chainr: the spec is a"
                            + " JSON array of operations, each with an operation name (such as shift, default, remove, sort,"
                            + " cardinality or modify-overwrite-beta) and its spec. Shiftr, Defaultr and Removr: the spec of"
                            + " that one operation. Sortr: sorts the keys of the JSON objects and reads no spec. Not used when"
                            + " the transform option of the component is set.")
    private JoltTransformType transformDsl = JoltTransformType.Chainr;

    @UriParam(defaultValue = "false",
              description = "Whether the producer reads the CamelJoltResourceUri and CamelJoltContext headers. If false, the"
                            + " producer ignores both headers. Enable it only when the headers come from a trusted source.")
    private boolean allowTemplateFromHeader;

    public JoltEndpoint() {
    }

    public JoltEndpoint(String uri, JoltComponent component, String resourceUri) {
        super(uri, component, resourceUri);
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @Override
    public void clearContentCache() {
        super.clearContentCache();
        // only the transform built from the spec, as a transform set with setTransform has no spec to read again
        specTransform = null;
    }

    @Override
    public ExchangePattern getExchangePattern() {
        return ExchangePattern.InOut;
    }

    @Override
    protected String createEndpointUri() {
        return "jolt:" + getResourceUri();
    }

    private JoltTransform getTransform() throws Exception {
        if (transform != null) {
            return transform;
        }
        getInternalLock().lock();
        try {
            if (specTransform != null) {
                return specTransform;
            }
            JoltTransform answer = createTransform();
            if (isContentCache()) {
                specTransform = answer;
            }
            return answer;
        } finally {
            getInternalLock().unlock();
        }
    }

    /**
     * Builds the transform of the transformDsl from the spec of resourceUri
     */
    private JoltTransform createTransform() throws Exception {
        if (log.isDebugEnabled()) {
            log.debug("Jolt content read from resourceUri: {} for endpoint {}", getResourceUri(), getEndpointUri());
        }

        // Sortr does not require a spec
        if (this.transformDsl == JoltTransformType.Sortr) {
            return new Sortr();
        }
        // getResourceAsInputStream also considers the content cache
        Object spec = JsonUtils.jsonToObject(getResourceAsInputStream());
        return switch (this.transformDsl) {
            case Shiftr -> new Shiftr(spec);
            case Defaultr -> new Defaultr(spec);
            case Removr -> new Removr(spec);
            default -> Chainr.fromSpec(spec);
        };
    }

    /**
     * Sets the Transform to use. If not set a Transform specified by the transformDsl will be created
     */
    public void setTransform(JoltTransform transform) {
        this.transform = transform;
    }

    public JoltInputOutputType getOutputType() {
        return outputType;
    }

    /**
     * Whether the producer sets the body to the result of the transform as it is or to its JSON text. With Hydrated,
     * the body is the result as it is, which is a Map for a JSON object and a List for a JSON array. With JsonString,
     * the body is the result written as a JSON String.
     */
    public void setOutputType(JoltInputOutputType outputType) {
        this.outputType = outputType;
    }

    public JoltInputOutputType getInputType() {
        return inputType;
    }

    /**
     * Whether the producer parses the body as JSON or uses it as it is. With Hydrated, a body that is JSON text (its
     * first non-whitespace character is { or [), bytes, a stream or a file is parsed as JSON, and any other body, such
     * as a Map or a List, is used as it is. With JsonString, the body is always parsed as JSON. With both types, a
     * Jackson JsonNode body is converted to a Map or a List.
     */
    public void setInputType(JoltInputOutputType inputType) {
        this.inputType = inputType;
    }

    public JoltTransformType getTransformDsl() {
        return transformDsl;
    }

    /**
     * The JOLT transform that the producer builds from the spec of resourceUri. Chainr: the spec is a JSON array of
     * operations, each with an operation name (such as shift, default, remove, sort, cardinality or
     * modify-overwrite-beta) and its spec. Shiftr, Defaultr and Removr: the spec of that one operation. Sortr: sorts
     * the keys of the JSON objects and reads no spec. Not used when the transform option of the component is set.
     */
    public void setTransformDsl(JoltTransformType transformType) {
        this.transformDsl = transformType;
    }

    public boolean isAllowTemplateFromHeader() {
        return allowTemplateFromHeader;
    }

    /**
     * Whether the producer reads the CamelJoltResourceUri and CamelJoltContext headers. If false, the producer ignores
     * both headers. Enable it only when the headers come from a trusted source.
     */
    public void setAllowTemplateFromHeader(boolean allowTemplateFromHeader) {
        this.allowTemplateFromHeader = allowTemplateFromHeader;
    }

    public JoltEndpoint findOrCreateEndpoint(String uri, String newResourceUri) {
        String newUri = uri.replace(getResourceUri(), newResourceUri);
        log.debug("Getting endpoint with URI: {}", newUri);
        return getCamelContext().getEndpoint(newUri, JoltEndpoint.class);
    }

    @Override
    protected void onExchange(Exchange exchange) throws Exception {
        String path = getResourceUri();
        ObjectHelper.notNull(path, "resourceUri");

        String newResourceUri = null;
        if (allowTemplateFromHeader) {
            newResourceUri = exchange.getIn().getHeader(JoltConstants.JOLT_RESOURCE_URI, String.class);
        }
        if (newResourceUri != null) {
            exchange.getIn().removeHeader(JoltConstants.JOLT_RESOURCE_URI);
            log.debug("{} set to {} creating new endpoint to handle exchange", JoltConstants.JOLT_RESOURCE_URI, newResourceUri);
            JoltEndpoint newEndpoint = findOrCreateEndpoint(getEndpointUri(), newResourceUri);
            newEndpoint.onExchange(exchange);
            return;
        }

        Object input;
        Object in = exchange.getIn().getBody();
        if (isJsonNode(in)) {
            // Jolt only works on Map and List trees, so a Jackson node is parsed from its JSON text,
            // which gives the same tree as the same JSON given as text
            input = JsonUtils.jsonToObject(in.toString());
        } else if (getInputType() == JoltInputOutputType.JsonString) {
            input = JsonUtils.jsonToObject(exchange.getIn().getBody(InputStream.class));
        } else {
            input = hydratedInput(exchange);
        }

        Map<String, Object> inputContextMap = null;
        if (allowTemplateFromHeader) {
            inputContextMap = exchange.getIn().getHeader(JoltConstants.JOLT_CONTEXT, Map.class);
        }
        JoltTransform joltTransform = getTransform();
        Object output;
        if (inputContextMap != null && joltTransform instanceof ContextualTransform contextual) {
            output = contextual.transform(input, inputContextMap);
        } else if (joltTransform instanceof Transform plain) {
            if (inputContextMap != null) {
                log.debug("The {} header is ignored as the transform {} does not take a context",
                        JoltConstants.JOLT_CONTEXT, joltTransform.getClass().getName());
            }
            output = plain.transform(input);
        } else {
            // a transform that only takes a context
            output = ((ContextualTransform) joltTransform).transform(input, Collections.emptyMap());
        }

        // now lets output the results to the exchange
        Object body = output;
        if (getOutputType() == JoltInputOutputType.JsonString) {
            body = JsonUtils.toJsonString(output);
        }
        ExchangeHelper.setInOutBodyPatternAware(exchange, body);
    }

    /**
     * The input for the Hydrated input type: JSON text, bytes, a stream or a file is parsed, any other body (such as a
     * Map or a List) is used as it is.
     */
    private static Object hydratedInput(Exchange exchange) throws Exception {
        Object body = exchange.getIn().getBody();
        if (body instanceof CharSequence text) {
            return isJsonText(text) ? JsonUtils.jsonToObject(text.toString()) : body;
        }
        if (body instanceof byte[] || body instanceof InputStream || body instanceof StreamCache
                || body instanceof File || body instanceof Path || body instanceof WrappedFile) {
            if (ExchangeHelper.getCharsetName(exchange, false) != null) {
                // decode the text in the charset of the exchange
                return JsonUtils.jsonToObject(exchange.getIn().getMandatoryBody(String.class));
            }
            // let the JSON parser detect the encoding
            return JsonUtils.jsonToObject(exchange.getIn().getMandatoryBody(InputStream.class));
        }
        return body;
    }

    /**
     * Whether the body is a Jackson 3 or Jackson 2 JsonNode, whose toString() is its JSON text
     */
    private static boolean isJsonNode(Object body) {
        return body instanceof JsonNode
                || body != null && body.getClass().getName().startsWith(JACKSON2_NODE_PACKAGE);
    }

    /**
     * Whether the text is a JSON object or array, that is whether its first non-whitespace character is { or [
     */
    private static boolean isJsonText(CharSequence text) {
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (!Character.isWhitespace(ch)) {
                return ch == '{' || ch == '[';
            }
        }
        return false;
    }

}
