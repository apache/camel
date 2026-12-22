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
package org.apache.camel.component.odata;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.camel.Component;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.Producer;
import org.apache.camel.component.http.HttpConstants;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.URISupport;

public class ODataProducer extends DefaultProducer {

    private final ODataEndpoint endpoint;
    private Endpoint httpEndpoint;
    private Producer httpProducer;

    public ODataProducer(ODataEndpoint endpoint) {
        super(endpoint);
        this.endpoint = endpoint;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        URI uri = endpoint.getHttpUri();
        String httpUri = uri.toString();

        if (httpUri.contains("?")) {
            httpUri += "&throwExceptionOnFailure=true";
        } else {
            httpUri += "?throwExceptionOnFailure=true";
        }

        ODataConfiguration config = endpoint.getConfiguration();
        Map<String, Object> httpParameters = new LinkedHashMap<>();

        if (config != null) {
            SSLContextParameters sslParams = endpoint.getSslContextParameters();
            if (sslParams == null && endpoint.isUseGlobalSslContextParameters()) {
                sslParams = endpoint.getCamelContext().getSSLContextParameters();
            }
            if (sslParams != null) {
                httpParameters.put("sslContextParameters", sslParams);
            }
            if (config.getCookieHandler() != null) {
                httpParameters.put("cookieHandler", config.getCookieHandler());
            }
        }

        Component http = endpoint.getCamelContext().getComponent(uri.getScheme());
        httpEndpoint = http.createEndpoint(httpUri, httpParameters);
        ServiceHelper.startService(httpEndpoint);

        httpProducer = httpEndpoint.createProducer();
        ServiceHelper.startService(httpProducer);
    }

    @Override
    protected void doStop() throws Exception {
        ServiceHelper.stopService(httpProducer);
        httpProducer = null;

        ServiceHelper.stopService(httpEndpoint);
        httpEndpoint = null;

        super.doStop();
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        ODataOperation operation = exchange.getMessage().getHeader(
                ODataConstants.OPERATION,
                endpoint.getConfiguration().getOperation(),
                ODataOperation.class);

        String targetUri = buildTargetUri(exchange, operation);

        Exchange httpExchange = endpoint.createExchange();

        MessageHelper.copyHeaders(exchange.getMessage(), httpExchange.getMessage(), true);

        // Remove HTTP routing headers inherited from the incoming exchange.
        // The OData producer builds the target URI itself and must not allow
        // upstream HTTP headers to override the configured OData endpoint.
        httpExchange.getMessage().removeHeader(Exchange.HTTP_URI);
        httpExchange.getMessage().removeHeader(Exchange.HTTP_PATH);
        httpExchange.getMessage().removeHeader(Exchange.HTTP_QUERY);
        httpExchange.getMessage().removeHeader(Exchange.HTTP_RAW_QUERY);
        httpExchange.getMessage().removeHeader(Exchange.REST_HTTP_URI);
        httpExchange.getMessage().removeHeader(Exchange.REST_HTTP_QUERY);

        // Sanitize internal OData control headers before delegation
        httpExchange.getMessage().removeHeader(ODataConstants.OPERATION);
        httpExchange.getMessage().removeHeader(ODataConstants.KEY);
        httpExchange.getMessage().removeHeader(ODataConstants.FILTER);
        httpExchange.getMessage().removeHeader(ODataConstants.SELECT);
        httpExchange.getMessage().removeHeader(ODataConstants.EXPAND);
        httpExchange.getMessage().removeHeader(ODataConstants.ORDER_BY);
        httpExchange.getMessage().removeHeader(ODataConstants.TOP);
        httpExchange.getMessage().removeHeader(ODataConstants.SKIP);

        // Manage Authentication Headers Precedence
        String authHeader = exchange.getMessage().getHeader(ODataConstants.AUTHORIZATION, String.class);
        ODataConfiguration config = endpoint.getConfiguration();
        boolean generatedAuthorization = false;

        if (authHeader == null && config != null) {
            if ("Basic".equalsIgnoreCase(config.getAuthMethod())
                    && config.getAuthUsername() != null
                    && config.getAuthPassword() != null) {
                String credentials = config.getAuthUsername() + ":" + config.getAuthPassword();
                String encoded = Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
                httpExchange.getMessage().setHeader(ODataConstants.AUTHORIZATION, "Basic " + encoded);
                generatedAuthorization = true;
            } else if (config.getAuthBearerToken() != null) {
                httpExchange.getMessage().setHeader(ODataConstants.AUTHORIZATION, "Bearer " + config.getAuthBearerToken());
                generatedAuthorization = true;
            }
        }

        // Standard Dynamic URI headers for HttpProducer
        httpExchange.getMessage().setHeader(Exchange.HTTP_URI, targetUri);
        if (targetUri.contains("?")) {
            String queryString = targetUri.substring(targetUri.indexOf('?') + 1);
            httpExchange.getMessage().setHeader(Exchange.HTTP_QUERY, queryString);
        }

        switch (operation) {
            case READ_SET, READ_ENTRY -> {
                httpExchange.getMessage().setHeader(HttpConstants.HTTP_METHOD, "GET");
            }
            case CREATE -> {
                httpExchange.getMessage().setHeader(HttpConstants.HTTP_METHOD, "POST");
                httpExchange.getMessage().setHeader(Exchange.CONTENT_TYPE, "application/json");
                httpExchange.getMessage().setBody(toJsonPayload(exchange, operation));
            }
            case UPDATE -> {
                httpExchange.getMessage().setHeader(HttpConstants.HTTP_METHOD, "PATCH");
                httpExchange.getMessage().setHeader(Exchange.CONTENT_TYPE, "application/json");
                httpExchange.getMessage().setBody(toJsonPayload(exchange, operation));
            }
            case DELETE -> {
                httpExchange.getMessage().setHeader(HttpConstants.HTTP_METHOD, "DELETE");
            }
        }

        httpExchange.getMessage().setHeader("Accept", "application/json");

        String etag = exchange.getMessage().getHeader(ODataConstants.ETAG, String.class);
        if (etag != null) {
            httpExchange.getMessage().setHeader("If-Match", etag);
            httpExchange.getMessage().removeHeader(ODataConstants.ETAG);
        }

        // A cookie handler that keeps the cookies on the exchange (ExchangeCookieHandler) keeps them in this property:
        // the HTTP exchange carries the caller's cookies to the request, and the caller's exchange keeps the cookies of
        // the response for its next OData request, also of an error response, for which the HTTP producer throws.
        Object cookies = exchange.getProperty(Exchange.COOKIE_HANDLER);
        if (cookies != null) {
            httpExchange.setProperty(Exchange.COOKIE_HANDLER, cookies);
        }
        try {
            httpProducer.process(httpExchange);
        } finally {
            cookies = httpExchange.getProperty(Exchange.COOKIE_HANDLER);
            if (cookies != null) {
                exchange.setProperty(Exchange.COOKIE_HANDLER, cookies);
            }
        }

        Exception cause = httpExchange.getException();
        if (cause != null) {
            exchange.setException(cause);
            return;
        }

        Message result = httpExchange.getMessage();
        // These headers were set above for the delegated request only and are not part of the OData result: copied
        // back, a later HTTP step in the route would send its request to the OData target, with the OData method.
        // Removing them from the HTTP exchange keeps any value of them the caller has on the exchange.
        result.removeHeader(Exchange.HTTP_URI);
        result.removeHeader(Exchange.HTTP_QUERY);
        result.removeHeader(HttpConstants.HTTP_METHOD);
        result.removeHeader("Accept");
        if (generatedAuthorization) {
            // Endpoint authentication belongs to the internal HTTP request, not the mapped result.
            result.removeHeader(ODataConstants.AUTHORIZATION);
        }
        MessageHelper.copyHeaders(result, exchange.getMessage(), true);

        Integer responseCode = httpExchange.getMessage().getHeader(
                Exchange.HTTP_RESPONSE_CODE, Integer.class);

        if (responseCode != null) {
            exchange.getMessage().setHeader(Exchange.HTTP_RESPONSE_CODE, responseCode);
        }

        // Remove OData response headers from the previous call, so a pagination loop sees the current page's headers,
        // not the page before.
        exchange.getMessage().removeHeader(ODataConstants.NEXT_LINK);
        exchange.getMessage().removeHeader(ODataConstants.COUNT);
        exchange.getMessage().removeHeader(ODataConstants.ETAG);

        String responseEtag = httpExchange.getMessage().getHeader("ETag", String.class);

        String body = httpExchange.getMessage().getBody(String.class);

        if ((responseCode != null && responseCode == 204) || body == null || body.isBlank()) {
            if (responseEtag != null) {
                exchange.getMessage().setHeader(ODataConstants.ETAG, responseEtag);
            }
            exchange.getMessage().setBody(null);
            return;
        }

        Object response = ODataHelper.parseJson(body);

        // a JSON array or a plain value is the body as it is: only a JSON object has the OData annotations
        if (response instanceof Map<?, ?> map) {
            Object count = map.get("@odata.count");
            if (count instanceof Number number) {
                exchange.getMessage().setHeader(ODataConstants.COUNT, number.longValue());
            }

            Object nextLink = map.get("@odata.nextLink");
            if (nextLink != null) {
                exchange.getMessage().setHeader(ODataConstants.NEXT_LINK, nextLink.toString());
            }

            if (responseEtag == null) {
                Object odataEtag = map.get("@odata.etag");
                if (odataEtag != null) {
                    responseEtag = odataEtag.toString();
                }
            }
        }

        if (responseEtag != null) {
            exchange.getMessage().setHeader(ODataConstants.ETAG, responseEtag);
        }

        exchange.getMessage().setBody(response);
    }

    /**
     * The JSON of the entity that CREATE and UPDATE send: JSON text as bytes, a stream or a file is sent as it is, as a
     * String is, and a Map or a List is serialized to JSON. These operations need an entity, so an empty body fails.
     */
    private static String toJsonPayload(Exchange exchange, ODataOperation operation) throws InvalidPayloadException {
        Object body = exchange.getMessage().getBody();
        String json;
        if (ODataHelper.isPayload(body)) {
            json = exchange.getMessage().getMandatoryBody(String.class);
        } else {
            json = ODataHelper.toJson(body);
        }
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException(
                    "The " + operation + " operation needs the JSON of the entity as the body, but the body is empty:"
                                               + " set the body to {} to send an empty JSON object");
        }
        return json;
    }

    private String buildTargetUri(Exchange exchange, ODataOperation operation) throws Exception {
        String base = endpoint.getHttpUri().toString();

        String key = exchange.getMessage().getHeader(ODataConstants.KEY, String.class);

        if ((operation == ODataOperation.READ_ENTRY
                || operation == ODataOperation.UPDATE
                || operation == ODataOperation.DELETE) && key != null && !key.isBlank()) {

            // A raw ? or # ends the path and would move the rest of the key into the query or the fragment. In a URI a
            // key carries them percent-encoded, so encode those two and keep the rest of the value as it is: the HTTP
            // producer encodes the other unsafe characters.
            String predicate = key.replace("?", "%3F").replace("#", "%23");
            base = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
            base += predicate.startsWith("(") ? predicate : "(" + predicate + ")";
        }

        Map<String, Object> params = new LinkedHashMap<>(endpoint.getOdataQueryParams());
        ODataConfiguration config = endpoint.getConfiguration();

        // 1. $filter
        String filter = exchange.getMessage().getHeader(ODataConstants.FILTER, config.getFilter(), String.class);
        if (filter != null && !filter.isBlank()) {
            params.put("$filter", filter);
        }

        // 2. $select
        String select = exchange.getMessage().getHeader(ODataConstants.SELECT, config.getSelect(), String.class);
        if (select != null && !select.isBlank()) {
            params.put("$select", select);
        }

        // 3. $expand
        String expand = exchange.getMessage().getHeader(ODataConstants.EXPAND, config.getExpand(), String.class);
        if (expand != null && !expand.isBlank()) {
            params.put("$expand", expand);
        }

        // 4. $orderby
        String orderBy = exchange.getMessage().getHeader(ODataConstants.ORDER_BY, config.getOrderBy(), String.class);
        if (orderBy != null && !orderBy.isBlank()) {
            params.put("$orderby", orderBy);
        }

        // 5. $top
        Integer top = exchange.getMessage().getHeader(ODataConstants.TOP, config.getTop(), Integer.class);
        if (top != null) {
            params.put("$top", top);
        }

        // 6. $skip
        Integer skip = exchange.getMessage().getHeader(ODataConstants.SKIP, config.getSkip(), Integer.class);
        if (skip != null) {
            params.put("$skip", skip);
        }

        // 7. $count
        Boolean count = exchange.getMessage().getHeader(ODataConstants.INCLUDE_COUNT, config.getCount(), Boolean.class);
        if (count != null) {
            params.put("$count", count);
        }

        return appendQueryParameters(base, params);
    }

    private String appendQueryParameters(String uri, Map<String, Object> params) {
        if (params.isEmpty()) {
            return uri;
        }

        // The endpoint URI holds no query (its parameters are in params), so the query is only appended. Parsing the
        // URI again would decode the percent-encoded characters of the key in the path.
        return uri + "?" + URISupport.createQueryString(params);
    }
}
