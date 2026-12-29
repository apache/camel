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
package org.apache.camel.support.processor;

import java.io.InputStream;
import java.io.Reader;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.regex.Pattern;

import org.apache.camel.AsyncProcessor;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelExchangeException;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.StreamCache;
import org.apache.camel.spi.CamelInternalProcessorAdvice;
import org.apache.camel.spi.DataFormat;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeAware;
import org.apache.camel.spi.RestClientRequestValidator;
import org.apache.camel.spi.RestClientResponseValidator;
import org.apache.camel.spi.RestConfiguration;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Used for Rest DSL with binding to json/xml for incoming requests and outgoing responses.
 * <p>
 * The binding uses {@link org.apache.camel.spi.DataFormat} for the actual work to transform from xml/json to Java
 * Objects and reverse again.
 * <p>
 * The rest producer side is implemented in {@code org.apache.camel.component.rest.RestProducerBindingProcessor}
 *
 * @see RestBindingAdviceFactory
 */
public class RestBindingAdvice extends ServiceSupport implements CamelInternalProcessorAdvice<Map<String, Object>> {

    private static final Logger LOG = LoggerFactory.getLogger(RestBindingAdvice.class);

    // the CamelContexts that have logged the WARN of credentials with the origin *, so it is logged once per context
    // and not once per rest operation
    private static final Set<CamelContext> CORS_CREDENTIALS_WARNED = Collections.newSetFromMap(
            Collections.synchronizedMap(new WeakHashMap<>()));

    private static final String STATE_KEY_DO_MARSHAL = "doMarshal";
    private static final String STATE_KEY_ACCEPT = "accept";
    private static final String STATE_KEY_REQUEST_CONTENT_TYPE = "requestContentType";
    // an array of objects, texts or arrays, and not a text such as [ERROR] name is missing [a, b]
    private static final Pattern JSON_ARRAY = Pattern.compile("\\[\\s*[{\"\\[].*]", Pattern.DOTALL);
    private static final String STATE_JSON = "json";
    private static final String STATE_XML = "xml";

    private final RestClientRequestValidator clientRequestValidator;
    private final RestClientResponseValidator clientResponseValidator;
    private final AsyncProcessor jsonUnmarshal;
    private final AsyncProcessor xmlUnmarshal;
    private final AsyncProcessor jsonMarshal;
    private final AsyncProcessor xmlMarshal;
    private final String consumes;
    private final String produces;
    private final String bindingMode;
    private final boolean skipBindingOnErrorCode;
    private final boolean clientRequestValidation;
    private final boolean clientResponseValidation;
    private final boolean enableCORS;
    private final boolean enableNoContentResponse;
    private final Map<String, String> corsHeaders;
    private final Map<String, String> queryDefaultValues;
    private final Map<String, String> queryAllowedValues;
    private final boolean requiredBody;
    private final Set<String> requiredQueryParameters;
    private final Set<String> requiredHeaders;
    private final Map<String, String> responseCodes;
    private final Set<String> responseHeaders;
    private Map<String, Set<String>> responseCodeHeaders;
    private RestClientErrorTemplates clientErrorTemplates;
    private boolean customRequestValidator;

    /**
     * Use {@link RestBindingAdviceFactory} to create.
     */
    public RestBindingAdvice(CamelContext camelContext, DataFormat jsonDataFormat, DataFormat xmlDataFormat,
                             DataFormat outJsonDataFormat, DataFormat outXmlDataFormat,
                             String consumes, String produces, String bindingMode,
                             boolean skipBindingOnErrorCode, boolean clientRequestValidation, boolean clientResponseValidation,
                             boolean enableCORS, boolean enableNoContentResponse,
                             Map<String, String> corsHeaders,
                             Map<String, String> queryDefaultValues,
                             Map<String, String> queryAllowedValues,
                             boolean requiredBody, Set<String> requiredQueryParameters,
                             Set<String> requiredHeaders,
                             Map<String, String> responseCodes, Set<String> responseHeaders,
                             RestClientRequestValidator clientRequestValidator,
                             RestClientResponseValidator clientResponseValidator) throws Exception {

        if (jsonDataFormat != null) {
            this.jsonUnmarshal = new UnmarshalProcessor(jsonDataFormat);
        } else {
            this.jsonUnmarshal = null;
        }
        if (outJsonDataFormat != null) {
            this.jsonMarshal = new MarshalProcessor(outJsonDataFormat);
        } else if (jsonDataFormat != null) {
            this.jsonMarshal = new MarshalProcessor(jsonDataFormat);
        } else {
            this.jsonMarshal = null;
        }

        if (xmlDataFormat != null) {
            this.xmlUnmarshal = new UnmarshalProcessor(xmlDataFormat);
        } else {
            this.xmlUnmarshal = null;
        }
        if (outXmlDataFormat != null) {
            this.xmlMarshal = new MarshalProcessor(outXmlDataFormat);
        } else if (xmlDataFormat != null) {
            this.xmlMarshal = new MarshalProcessor(xmlDataFormat);
        } else {
            this.xmlMarshal = null;
        }

        if (jsonMarshal != null) {
            camelContext.addService(jsonMarshal, true);
        }
        if (jsonUnmarshal != null) {
            camelContext.addService(jsonUnmarshal, true);
        }
        if (xmlMarshal != null) {
            camelContext.addService(xmlMarshal, true);
        }
        if (xmlUnmarshal != null) {
            camelContext.addService(xmlUnmarshal, true);
        }

        this.consumes = consumes;
        this.produces = produces;
        this.bindingMode = bindingMode;
        this.skipBindingOnErrorCode = skipBindingOnErrorCode;
        this.clientRequestValidation = clientRequestValidation;
        this.clientResponseValidation = clientResponseValidation;
        this.enableCORS = enableCORS;
        this.corsHeaders = corsHeaders;
        if (enableCORS && isCredentialsWithAnyOrigin(corsHeaders) && CORS_CREDENTIALS_WARNED.add(camelContext)) {
            LOG.warn("CORS Access-Control-Allow-Credentials=true is ignored because Access-Control-Allow-Origin is *."
                     + " Configure the allowed origin in the rest configuration to allow credentials.");
        }
        this.queryDefaultValues = queryDefaultValues;
        this.queryAllowedValues = queryAllowedValues;
        this.requiredBody = requiredBody;
        this.requiredQueryParameters = requiredQueryParameters;
        this.requiredHeaders = requiredHeaders;
        this.responseCodes = responseCodes;
        this.responseHeaders = responseHeaders;
        this.enableNoContentResponse = enableNoContentResponse;
        this.clientRequestValidator = clientRequestValidator;
        this.clientResponseValidator = clientResponseValidator;
    }

    @Override
    public Map<String, Object> before(Exchange exchange) throws Exception {
        Map<String, Object> state = new HashMap<>();
        if (isOptionsMethod(exchange, state)) {
            return state;
        }
        unmarshal(exchange, state);
        return state;
    }

    @Override
    public void after(Exchange exchange, Map<String, Object> state) throws Exception {
        if (enableCORS) {
            setCORSHeaders(exchange);
        }
        if (state.get(STATE_KEY_DO_MARSHAL) != null) {
            marshal(exchange, state);
        }
    }

    private boolean isOptionsMethod(Exchange exchange, Map<String, Object> state) {
        String method = exchange.getIn().getHeader(Exchange.HTTP_METHOD, String.class);
        if ("OPTIONS".equalsIgnoreCase(method)) {
            // for OPTIONS methods then we should not route at all as its part of CORS
            exchange.setRouteStop(true);
            return true;
        }
        return false;
    }

    private void unmarshal(Exchange exchange, Map<String, Object> state) {
        boolean isXml = false;
        boolean isJson = false;

        String contentType = ExchangeHelper.getContentType(exchange);
        // the answer is bound with the Content-Type of the binding when the route leaves this one (CAMEL-25769)
        state.put(STATE_KEY_REQUEST_CONTENT_TYPE, contentType);
        if (contentType != null) {
            isXml = contentType.toLowerCase(Locale.ENGLISH).contains("xml");
            isJson = contentType.toLowerCase(Locale.ENGLISH).contains("json");
        }
        boolean form = isForm(contentType);
        if (form) {
            isXml = false;
            isJson = false;
        }
        // if content type could not tell us if it was json or xml, then fallback to if the binding was configured with
        // that information in the consumes
        if (!form && !isXml && !isJson) {
            isXml = consumes != null && consumes.toLowerCase(Locale.ENGLISH).contains("xml");
            isJson = consumes != null && consumes.toLowerCase(Locale.ENGLISH).contains("json");
        }

        // set data type if in use
        if (exchange.getContext().isUseDataType()) {
            if (exchange.getIn() instanceof DataTypeAware dataTypeAware && (isJson || isXml)) {
                dataTypeAware.setDataType(new DataType(isJson ? "json" : "xml"));
            }
        }

        // only allow xml/json if the binding mode allows that
        isXml &= bindingMode.equals("auto") || bindingMode.contains("xml");
        isJson &= bindingMode.equals("auto") || bindingMode.contains("json");

        // if we do not yet know if its xml or json, then use the binding mode to know the mode
        if (!isJson && !isXml) {
            isXml = bindingMode.equals("auto") || bindingMode.contains("xml");
            isJson = bindingMode.equals("auto") || bindingMode.contains("json");
        }

        String accept = exchange.getMessage().getHeader("Accept", String.class);
        state.put(STATE_KEY_ACCEPT, accept);

        // add missing default values which are mapped as headers
        if (queryDefaultValues != null) {
            for (Map.Entry<String, String> entry : queryDefaultValues.entrySet()) {
                if (exchange.getIn().getHeader(entry.getKey()) == null) {
                    exchange.getIn().setHeader(entry.getKey(), entry.getValue());
                }
            }
        }

        // perform client request validation
        RestClientRequestValidator.ValidationError error = doClientRequestValidation(exchange);
        if (error != null) {
            // a custom validator gives its own answer
            if (customRequestValidator || !answerWithTemplate(exchange, error.statusCode(), error.reasons())) {
                setValidationError(exchange, error.statusCode(), error.body(), contentType);
            }
            exchange.setRouteStop(true);
            return;
        }

        if (form) {
            // a form is not json or xml, so keep the body as the consumer set it, and only bind the answer
            state.put(STATE_KEY_DO_MARSHAL, jsonUnmarshal == null && xmlUnmarshal != null ? STATE_XML : STATE_JSON);
            return;
        }

        String body = null;
        if (ObjectHelper.isNotEmpty(exchange.getIn().getBody())) {
            // okay we have a binding mode, so need to check for empty body as that can cause the marshaller to fail
            // as they assume a non-empty body
            if (isXml || isJson) {
                // we have binding enabled, so we need to know if there body is empty or not
                // so force reading the body as a String which we can work with
                body = MessageHelper.extractBodyAsString(exchange.getIn());
                if (ObjectHelper.isNotEmpty(body)) {
                    if (exchange.getIn() instanceof DataTypeAware dataTypeAware) {
                        dataTypeAware.setBody(body, new DataType(isJson ? "json" : "xml"));
                    } else {
                        exchange.getIn().setBody(body);
                    }
                    if (isXml && isJson) {
                        // we have still not determined between xml or json, so check the body if its xml based or not
                        isXml = body.startsWith("<");
                        isJson = !isXml;
                    }
                }
            }
        }

        // favor json over xml
        if (isJson && jsonUnmarshal != null) {
            // add reverse operation
            state.put(STATE_KEY_DO_MARSHAL, STATE_JSON);
            if (ObjectHelper.isNotEmpty(body)) {
                try {
                    jsonUnmarshal.process(exchange);
                    ExchangeHelper.prepareOutToIn(exchange);
                } catch (Exception e) {
                    exchange.setException(e);
                }
                if (exchange.isFailed()) {
                    // we want to indicate that this is a bad request instead of 500 due to parsing error
                    exchange.getMessage().setHeader(Exchange.HTTP_RESPONSE_CODE, 400);
                }
            }
            if (clientRequestValidation && exchange.isFailed()) {
                // this is a bad request, the client included message body that cannot be parsed to json
                String reason = "Invalid JSon payload.";
                if (!answerWithTemplate(exchange, 400, List.of(reason))) {
                    setValidationError(exchange, 400, reason, contentType);
                }
                // the answer is not of the service, so do not bind or validate it
                state.remove(STATE_KEY_DO_MARSHAL);
                // clear exception
                exchange.setException(null);
                // stop routing and return
                exchange.setRouteStop(true);
                return;
            }
            return;
        } else if (isXml && xmlUnmarshal != null) {
            // add reverse operation
            state.put(STATE_KEY_DO_MARSHAL, STATE_XML);
            if (ObjectHelper.isNotEmpty(body)) {
                try {
                    xmlUnmarshal.process(exchange);
                    ExchangeHelper.prepareOutToIn(exchange);
                } catch (Exception e) {
                    exchange.setException(e);
                }
                if (exchange.isFailed()) {
                    // we want to indicate that this is a bad request instead of 500 due to parsing error
                    exchange.getMessage().setHeader(Exchange.HTTP_RESPONSE_CODE, 400);
                }
            }
            if (clientRequestValidation && exchange.isFailed()) {
                // this is a bad request, the client included message body that cannot be parsed to XML
                String reason = "Invalid XML payload.";
                if (!answerWithTemplate(exchange, 400, List.of(reason))) {
                    setValidationError(exchange, 400, reason, contentType);
                }
                // the answer is not of the service, so do not bind or validate it
                state.remove(STATE_KEY_DO_MARSHAL);
                // clear exception
                exchange.setException(null);
                // stop routing and return
                exchange.setRouteStop(true);
                return;
            }
            return;
        }

        // we could not bind
        if ("off".equals(bindingMode) || bindingMode.equals("auto")) {
            // okay for auto we do not mind if we could not bind
            state.put(STATE_KEY_DO_MARSHAL, STATE_JSON);
        } else {
            if (bindingMode.contains("xml")) {
                exchange.setException(
                        new CamelExchangeException("Cannot bind to xml as message body is not xml compatible", exchange));
            } else {
                exchange.setException(
                        new CamelExchangeException("Cannot bind to json as message body is not json compatible", exchange));
            }
        }

    }

    private static boolean isForm(String contentType) {
        if (contentType == null) {
            return false;
        }
        String type = contentType.trim().toLowerCase(Locale.ENGLISH);
        return type.startsWith("multipart/") || type.startsWith("application/x-www-form-urlencoded");
    }

    private void marshal(Exchange exchange, Map<String, Object> state) {
        doMarshal(exchange, state);

        // perform client response validation (also when the response body was not marshalled, such as when binding
        // is off, the body is empty or binding was skipped for an error code)
        String contentType = ExchangeHelper.getContentType(exchange);
        RestClientResponseValidator.ValidationError error = doClientResponseValidation(exchange);
        if (error != null) {
            setValidationError(exchange, error.statusCode(), error.body(), contentType);
        }
    }

    private boolean answerWithTemplate(Exchange exchange, int statusCode, List<String> reasons) {
        return clientErrorTemplates != null && clientErrorTemplates.answer(exchange, statusCode, reasons);
    }

    /**
     * Answers with a validation error, and the Content-Type of its body: the Content-Type on the message is the one of
     * the request (or of the response) that was refused (CAMEL-28984). A Content-Type that the validator has set is
     * kept.
     *
     * @param contentType the Content-Type of what was refused
     */
    private static void setValidationError(Exchange exchange, int statusCode, String body, String contentType) {
        Message message = exchange.getMessage();
        message.setHeader(Exchange.HTTP_RESPONSE_CODE, statusCode);
        message.setBody(body);
        if (!Objects.equals(contentType, ExchangeHelper.getContentType(exchange))) {
            return;
        }
        if (ObjectHelper.isEmpty(body)) {
            message.removeHeader(Exchange.CONTENT_TYPE);
        } else {
            message.setHeader(Exchange.CONTENT_TYPE, detectContentType(body));
        }
    }

    /** JSON and XML by how the body starts and ends, as a validator gives only the text of the error. */
    static String detectContentType(String body) {
        String text = body.strip();
        if (text.startsWith("{") && text.endsWith("}") || JSON_ARRAY.matcher(text).matches()) {
            return "application/json";
        } else if (text.startsWith("<") && text.endsWith(">")) {
            return "application/xml";
        }
        return "text/plain";
    }

    private void doMarshal(Exchange exchange, Map<String, Object> state) {
        // only marshal if there was no exception
        if (exchange.getException() != null) {
            return;
        }

        if (skipBindingOnErrorCode) {
            Integer code = exchange.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE, Integer.class);
            // if there is a custom http error code then skip binding
            if (code != null && code >= 300) {
                return;
            }
        }

        boolean isXml = false;
        boolean isJson = false;

        // accept takes precedence
        String accept = (String) state.get(STATE_KEY_ACCEPT);
        if (accept != null) {
            isXml = accept.toLowerCase(Locale.ENGLISH).contains("xml");
            isJson = accept.toLowerCase(Locale.ENGLISH).contains("json");
        }
        // fallback to content type if still undecided
        if (!isXml && !isJson) {
            String contentType = ExchangeHelper.getContentType(exchange);
            if (contentType != null) {
                isXml = contentType.toLowerCase(Locale.ENGLISH).contains("xml");
                isJson = contentType.toLowerCase(Locale.ENGLISH).contains("json");
            }
        }
        // if content type could not tell us if it was json or xml, then fallback to if the binding was configured with
        // that information in the consumes
        if (!isXml && !isJson) {
            isXml = produces != null && produces.toLowerCase(Locale.ENGLISH).contains("xml");
            isJson = produces != null && produces.toLowerCase(Locale.ENGLISH).contains("json");
        }

        // only allow xml/json if the binding mode allows that (when off we still want to know if its xml or json)
        if (bindingMode != null) {
            isXml &= bindingMode.equals("off") || bindingMode.equals("auto") || bindingMode.contains("xml");
            isJson &= bindingMode.equals("off") || bindingMode.equals("auto") || bindingMode.contains("json");

            // if we do not yet know if its xml or json, then use the binding mode to know the mode
            if (!isJson && !isXml) {
                isXml = bindingMode.equals("auto") || bindingMode.contains("xml");
                isJson = bindingMode.equals("auto") || bindingMode.contains("json");
            }
        }

        // in case we have not yet been able to determine if xml or json, then use the same as in the unmarshaller
        if (isXml && isJson) {
            isXml = state.get(STATE_KEY_DO_MARSHAL).equals(STATE_XML);
            isJson = !isXml;
        }

        // the format the client named may be one this service does not answer with
        if (isXml && useOtherFormat(exchange, state, accept, STATE_XML, xmlMarshal, STATE_JSON, jsonMarshal)) {
            isXml = false;
            isJson = true;
        } else if (isJson && useOtherFormat(exchange, state, accept, STATE_JSON, jsonMarshal, STATE_XML, xmlMarshal)) {
            isJson = false;
            isXml = true;
        }

        // need to prepare exchange first
        ExchangeHelper.prepareOutToIn(exchange);

        // is the body empty (no Content-Type should be set for body-less responses such as 204 No Content)
        if (exchange.getMessage().getBody() == null) {
            return;
        }

        // the Content-Type of the request describes its body, not the answer (a GET has no body)
        dropRequestContentType(exchange, state, isXml, isJson);

        // ensure there is a content type header (even if binding is off)
        ensureHeaderContentType(produces, isXml, isJson, exchange);

        if (bindingMode == null || "off".equals(bindingMode)) {
            // binding is off, so no message body binding
            return;
        }

        // is there any marshaller at all
        if (jsonMarshal == null && xmlMarshal == null) {
            return;
        }

        String contentType = exchange.getIn().getHeader(Exchange.CONTENT_TYPE, String.class);
        // need to lower-case so the contains check below can match if using upper case
        contentType = contentType.toLowerCase(Locale.US);
        try {
            // favor json over xml
            if (isJson && jsonMarshal != null) {
                // only marshal if its json content type
                if (contentType.contains("json")) {
                    jsonMarshal.process(exchange);
                    setOutputDataType(exchange, new DataType("json"));

                    if (enableNoContentResponse) {
                        String body = MessageHelper.extractBodyAsString(exchange.getMessage());
                        if (ObjectHelper.isNotEmpty(body) && (body.equals("[]") || body.equals("{}"))) {
                            exchange.getMessage().setHeader(Exchange.HTTP_RESPONSE_CODE, 204);
                            exchange.getMessage().setBody("");
                        }
                    }
                }
            } else if (isXml && xmlMarshal != null) {
                // only marshal if its xml content type
                if (contentType.contains("xml")) {
                    xmlMarshal.process(exchange);
                    setOutputDataType(exchange, new DataType("xml"));

                    if (enableNoContentResponse) {
                        String body = MessageHelper.extractBodyAsString(exchange.getMessage());
                        if (isEmptyXmlRootElement(body)) {
                            exchange.getMessage().setHeader(Exchange.HTTP_RESPONSE_CODE, 204);
                            exchange.getMessage().setBody("");
                        }
                    }
                }
            } else {
                // we could not bind
                if (bindingMode.contains("xml")) {
                    exchange.setException(new CamelExchangeException(
                            "Cannot bind to xml as message body is not xml compatible", exchange));
                } else if (!bindingMode.equals("auto")) {
                    // okay for auto we do not mind if we could not bind
                    exchange.setException(new CamelExchangeException(
                            "Cannot bind to json as message body is not json compatible", exchange));
                }
            }
        } catch (Exception e) {
            // the response marshalling happens after routing has completed, so this failure is not routed through
            // the error handler and would otherwise be invisible. Log it so operators can diagnose why the response
            // could not be bound (see CAMEL-24594).
            LOG.warn("Error marshalling REST DSL response body for exchange: {} due to: {}."
                     + " This exception is set on the exchange to fail the response.",
                    exchange, e.getMessage(), e);
            exchange.setException(e);
        }
    }

    /**
     * Whether the xml is only an empty root element, such as <code>&lt;el/&gt;</code> or
     * <code>&lt;el&gt;&lt;/el&gt;</code> (after an optional xml declaration).
     */
    static boolean isEmptyXmlRootElement(String xml) {
        if (ObjectHelper.isEmpty(xml)) {
            return false;
        }
        String body = xml.replace("\n", "");
        int start = 0;
        int close = body.indexOf('>');
        // xml declaration
        if (body.startsWith("<?xml")) {
            start = close + 1;
            close = body.indexOf('>', start);
        }
        if (close < 0) {
            return false;
        }
        // <el/> or <el></el> where the end tag is one char longer than the start tag
        int len = close - start + 1;
        return body.length() == close + 1 || body.length() == start + 2 * len + 1;
    }

    private void setOutputDataType(Exchange exchange, DataType type) {
        Message target = exchange.getMessage();
        if (target instanceof DataTypeAware dataTypeAware) {
            dataTypeAware.setDataType(type);
        }
    }

    /**
     * Removes the Content-Type of the request when the route did not set another, the binding does not write that type,
     * and the answer is an object (a Map, a List, a POJO): the binding then sets the Content-Type of its mode and
     * marshals the answer, as for a request without a Content-Type. Before, a GET sent with Content-Type text/plain got
     * a 500, as the object could not be written as text/plain (CAMEL-25769). A request type the binding writes (json
     * for a json binding) is kept as before, and so is a body that is already text, bytes or a stream, which the route
     * may answer as such.
     */
    private static void dropRequestContentType(
            Exchange exchange, Map<String, Object> state, boolean isXml, boolean isJson) {
        Object requestContentType = state.get(STATE_KEY_REQUEST_CONTENT_TYPE);
        if (requestContentType == null || !requestContentType.equals(ExchangeHelper.getContentType(exchange))) {
            return;
        }
        String type = requestContentType.toString().toLowerCase(Locale.ENGLISH);
        if (isJson && type.contains("json") || isXml && type.contains("xml")) {
            return;
        }
        if (isTextOrBinary(exchange.getMessage().getBody())) {
            return;
        }
        exchange.getMessage().removeHeader(Exchange.CONTENT_TYPE);
    }

    private static boolean isTextOrBinary(Object body) {
        return body instanceof CharSequence || body instanceof byte[] || body instanceof InputStream
                || body instanceof Reader || body instanceof StreamCache || body instanceof ByteBuffer;
    }

    /**
     * Whether to answer an object (a Map, a List, a POJO) in the other format than the selected one, because the
     * selected format cannot be used: there is no data format for it and the client accepts any type, or the rest
     * operation produces only the other format. A browser accepts xml and any type (<code>*&#47;*</code>), so without
     * this it gets no JSON from a service that only has JSON. A Content-Type of the selected format that the route set
     * is kept, and so is a body that is already text, bytes or a stream.
     */
    private boolean useOtherFormat(
            Exchange exchange, Map<String, Object> state, String accept, String format, AsyncProcessor marshal,
            String otherFormat, AsyncProcessor otherMarshal) {
        // only when the binding mode allows both formats
        boolean both = bindingMode != null
                && (bindingMode.equals("auto") || bindingMode.contains(format) && bindingMode.contains(otherFormat));
        if (!both || otherMarshal == null || isTextOrBinary(exchange.getMessage().getBody())) {
            return false;
        }
        String contentType = ExchangeHelper.getContentType(exchange);
        // the Content-Type of the request describes its body, not the answer
        if (contentType != null && !contentType.equals(state.get(STATE_KEY_REQUEST_CONTENT_TYPE))
                && contentType.toLowerCase(Locale.ENGLISH).contains(format)) {
            return false;
        }
        String types = produces != null ? produces.toLowerCase(Locale.ENGLISH) : "";
        if (types.contains(otherFormat) && !types.contains(format) && !types.contains("*")) {
            return true;
        }
        return marshal == null && acceptsAnyType(accept) && (types.contains(otherFormat) || !types.contains(format));
    }

    private static boolean acceptsAnyType(String accept) {
        if (accept != null) {
            for (String type : accept.split(",")) {
                type = StringHelper.before(type, ";", type).trim();
                if (type.equals("*/*") || type.equalsIgnoreCase("application/*")) {
                    return true;
                }
            }
        }
        return false;
    }

    private void ensureHeaderContentType(String contentType, boolean isXml, boolean isJson, Exchange exchange) {
        String type = ExchangeHelper.getContentType(exchange);
        if (type != null) {
            return;
        }

        // the verb declares what it produces, so use one of those media types, favoring json over xml
        String produced = contentType != null ? selectProducedMediaType(contentType, isXml, isJson) : null;
        if (produced != null) {
            exchange.getIn().setHeader(Exchange.CONTENT_TYPE, produced);
        } else if (isJson) {
            exchange.getIn().setHeader(Exchange.CONTENT_TYPE, "application/json");
        } else if (isXml) {
            exchange.getIn().setHeader(Exchange.CONTENT_TYPE, "application/xml");
        }
    }

    private static String selectProducedMediaType(String produces, boolean isXml, boolean isJson) {
        String kind = isJson ? "json" : isXml ? "xml" : null;
        String first = null;
        for (String type : produces.split(",")) {
            type = type.trim();
            // a wildcard cannot be the Content-Type of a response
            if (type.contains("*")) {
                continue;
            }
            if (kind != null && type.toLowerCase(Locale.ENGLISH).contains(kind)) {
                return type;
            }
            if (first == null) {
                first = type;
            }
        }
        return first;
    }

    /**
     * Whether the CORS headers allow credentials with the origin * (the default origin when none is configured).
     */
    static boolean isCredentialsWithAnyOrigin(Map<String, String> corsHeaders) {
        if (corsHeaders == null || !"true".equalsIgnoreCase(corsHeaders.get("Access-Control-Allow-Credentials"))) {
            return false;
        }
        String allowOrigin = corsHeaders.get("Access-Control-Allow-Origin");
        return allowOrigin == null || "*".equals(allowOrigin);
    }

    private void setCORSHeaders(Exchange exchange) {
        // add the CORS headers after routing, but before the consumer writes the response
        Message msg = exchange.getMessage();

        // use default value if none has been configured
        String allowOrigin = corsHeaders != null ? corsHeaders.get("Access-Control-Allow-Origin") : null;
        if (allowOrigin == null) {
            allowOrigin = RestConfiguration.CORS_ACCESS_CONTROL_ALLOW_ORIGIN;
        }
        String allowMethods = corsHeaders != null ? corsHeaders.get("Access-Control-Allow-Methods") : null;
        if (allowMethods == null) {
            allowMethods = RestConfiguration.CORS_ACCESS_CONTROL_ALLOW_METHODS;
        }
        String allowHeaders = corsHeaders != null ? corsHeaders.get("Access-Control-Allow-Headers") : null;
        if (allowHeaders == null) {
            allowHeaders = RestConfiguration.CORS_ACCESS_CONTROL_ALLOW_HEADERS;
        }
        String maxAge = corsHeaders != null ? corsHeaders.get("Access-Control-Max-Age") : null;
        if (maxAge == null) {
            maxAge = RestConfiguration.CORS_ACCESS_CONTROL_MAX_AGE;
        }
        String allowCredentials = corsHeaders != null ? corsHeaders.get("Access-Control-Allow-Credentials") : null;

        // credentials are only allowed for the origins that are configured: the fetch spec does not allow them with
        // the origin *, and the origin of the request is not sent back in its place (as platform-http-vertx and
        // camel-a2a do), so with * the Access-Control-Allow-Credentials header is left out
        if ("true".equalsIgnoreCase(allowCredentials) && "*".equals(allowOrigin)) {
            allowCredentials = null;
        }

        msg.setHeader("Access-Control-Allow-Origin", allowOrigin);
        msg.setHeader("Access-Control-Allow-Methods", allowMethods);
        msg.setHeader("Access-Control-Allow-Headers", allowHeaders);
        msg.setHeader("Access-Control-Max-Age", maxAge);
        if (allowCredentials != null) {
            msg.setHeader("Access-Control-Allow-Credentials", allowCredentials);
        }
    }

    /**
     * Performs the client request validation (if enabled)
     *
     * @param  exchange the exchange
     * @return          null if success otherwise an error is returned
     */
    public RestClientRequestValidator.ValidationError doClientRequestValidation(Exchange exchange) {
        if (clientRequestValidation && clientRequestValidator != null) {
            RestClientRequestValidator.ValidationContext vc = new RestClientRequestValidator.ValidationContext(
                    consumes, produces, requiredBody, queryDefaultValues, queryAllowedValues, requiredQueryParameters,
                    requiredHeaders);
            return clientRequestValidator.validate(exchange, vc);
        }
        return null;
    }

    /**
     * Performs the client response validation (if enabled)
     *
     * @param  exchange the exchange
     * @return          null if success otherwise an error is returned
     */
    public RestClientResponseValidator.ValidationError doClientResponseValidation(Exchange exchange) {
        if (clientResponseValidation && clientResponseValidator != null && !exchange.isFailed()) {
            RestClientResponseValidator.ValidationContext vc = new RestClientResponseValidator.ValidationContext(
                    consumes, produces, responseCodes, resolveResponseHeaders(exchange));
            return clientResponseValidator.validate(exchange, vc);
        }
        return null;
    }

    /**
     * The response headers that are required on the response, which are the headers of the response message of the
     * response code (or the default response message when the code has none)
     */
    private Set<String> resolveResponseHeaders(Exchange exchange) {
        if (responseCodeHeaders == null) {
            return responseHeaders;
        }
        String code = exchange.getMessage().getHeader(Exchange.HTTP_RESPONSE_CODE, "200", String.class);
        Set<String> headers = responseCodeHeaders.get(code);
        if (headers == null && (responseCodes == null || !responseCodes.containsKey(code))) {
            headers = responseCodeHeaders.get("default");
        }
        if (responseHeaders == null || responseHeaders.isEmpty()) {
            return headers;
        }
        if (headers == null) {
            return responseHeaders;
        }
        Set<String> answer = new HashSet<>(responseHeaders);
        answer.addAll(headers);
        return answer;
    }

    /**
     * The response headers that are required, per response code
     */
    public Map<String, Set<String>> getResponseCodeHeaders() {
        return responseCodeHeaders;
    }

    /**
     * Sets the response headers that are required, per response code
     */
    public void setResponseCodeHeaders(Map<String, Set<String>> responseCodeHeaders) {
        this.responseCodeHeaders = responseCodeHeaders;
    }

    /**
     * The answers to the requests that are refused, instead of the default answers
     *
     * @param customRequestValidator whether the client request validator is one that the user has added to the
     *                               registry, which gives its own answer
     */
    void setClientErrorTemplates(RestClientErrorTemplates clientErrorTemplates, boolean customRequestValidator) {
        this.clientErrorTemplates = clientErrorTemplates;
        this.customRequestValidator = customRequestValidator;
    }

    @Override
    protected void doStart() throws Exception {
        ServiceHelper.startService(jsonUnmarshal, xmlUnmarshal, jsonMarshal, xmlMarshal);
    }

    @Override
    protected void doStop() throws Exception {
        ServiceHelper.stopService(jsonUnmarshal, xmlUnmarshal, jsonMarshal, xmlMarshal);
    }
}
