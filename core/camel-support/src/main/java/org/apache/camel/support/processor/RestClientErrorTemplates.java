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

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.Message;
import org.apache.camel.spi.RestConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The answers to the requests that Rest DSL refuses itself, as configured with
 * {@link RestConfiguration#getClientError()}: a Simple template per HTTP status code.
 */
public final class RestClientErrorTemplates {

    /**
     * Variable with the HTTP status code of the answer, while the template is evaluated.
     */
    public static final String ERROR_STATUS = "CamelRestErrorStatus";
    /**
     * Variable with the list of reasons why the request is refused, while the template is evaluated.
     */
    public static final String ERROR_REASONS = "CamelRestErrorReasons";

    private static final Logger LOG = LoggerFactory.getLogger(RestClientErrorTemplates.class);
    private static final String DEFAULT = "default";

    private final Map<String, Expression> templates;
    private final String contentType;

    private RestClientErrorTemplates(Map<String, Expression> templates, String contentType) {
        this.templates = templates;
        this.contentType = contentType;
    }

    /**
     * Creates the templates of the rest configuration of the CamelContext.
     *
     * @throws IllegalArgumentException if a status code or a template is not valid
     */
    public static RestClientErrorTemplates create(CamelContext camelContext) {
        RestConfiguration config = camelContext.getRestConfiguration();
        Map<String, Expression> templates = new HashMap<>();
        if (config.getClientError() != null) {
            for (Map.Entry<String, String> entry : config.getClientError().entrySet()) {
                String status = entry.getKey().trim();
                if (!DEFAULT.equals(status) && !status.matches("4\\d\\d")) {
                    throw new IllegalArgumentException(
                            "Rest configuration clientError has the status " + entry.getKey()
                                                       + ", which must be a HTTP status code from 400 to 499, or default");
                }
                try {
                    Expression template = camelContext.resolveLanguage("simple").createExpression(entry.getValue());
                    template.init(camelContext);
                    templates.put(status, template);
                } catch (Exception e) {
                    // a file that cannot be read is reported as illegal syntax, with the reason as the cause
                    String reason = e.getCause() instanceof IOException io ? io.getMessage() : e.getMessage();
                    throw new IllegalArgumentException(
                            "Rest configuration clientError has a template for the status " + status
                                                       + " that is not valid: " + reason,
                            e);
                }
            }
        }
        return new RestClientErrorTemplates(templates, config.getClientErrorContentType());
    }

    /**
     * Whether there is a template for this status code itself (and not only the default).
     */
    public boolean hasTemplate(int statusCode) {
        return templates.containsKey(String.valueOf(statusCode));
    }

    /**
     * Answers the refused request with the template for the status code, or the default template.
     *
     * @param  exchange   the exchange of the refused request
     * @param  statusCode the HTTP status code of the answer
     * @param  reasons    why the request is refused
     * @return            false if there is no template, or if it failed (which is logged): the message is then not
     *                    changed, and the caller gives the default answer
     */
    public boolean answer(Exchange exchange, int statusCode, List<String> reasons) {
        Expression template = templates.get(String.valueOf(statusCode));
        if (template == null) {
            template = templates.get(DEFAULT);
        }
        if (template == null) {
            return false;
        }

        String body;
        Object oldStatus = exchange.getVariable(ERROR_STATUS);
        Object oldReasons = exchange.getVariable(ERROR_REASONS);
        try {
            exchange.setVariable(ERROR_STATUS, statusCode);
            exchange.setVariable(ERROR_REASONS, reasons);
            body = template.evaluate(exchange, String.class);
        } catch (Exception e) {
            LOG.warn("Rest configuration clientError: the template for a request refused with HTTP status {} failed due to:"
                     + " {}. The default answer is sent instead.",
                    statusCode, e.getMessage(), e);
            return false;
        } finally {
            restoreVariable(exchange, ERROR_STATUS, oldStatus);
            restoreVariable(exchange, ERROR_REASONS, oldReasons);
        }
        if (body == null) {
            return false;
        }

        Message message = exchange.getMessage();
        message.setHeader(Exchange.HTTP_RESPONSE_CODE, statusCode);
        message.setHeader(Exchange.CONTENT_TYPE, contentType != null ? contentType : RestBindingAdvice.detectContentType(body));
        message.setBody(body);
        return true;
    }

    private static void restoreVariable(Exchange exchange, String name, Object value) {
        if (value != null) {
            exchange.setVariable(name, value);
        } else {
            exchange.removeVariable(name);
        }
    }
}
