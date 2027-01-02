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

package org.apache.camel.processor;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.apache.camel.CamelContext;
import org.apache.camel.Component;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ExtendedCamelContext;
import org.apache.camel.Message;
import org.apache.camel.NoTypeConversionAvailableException;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.spi.NormalizedEndpointUri;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.NormalizedUri;
import org.apache.camel.support.PatternHelper;
import org.slf4j.MDC;

final class ProcessorHelper {

    private ProcessorHelper() {
    }

    /**
     * Stores the reply body and headers as variables when the result is eligible for a receive variable. After a
     * successful write, restores the saved body and headers on {@code result} so the caller can copy it back to
     * {@code original}. If the write throws, restores them on {@code original} before propagating the failure to the
     * caller.
     *
     * @param original        the incoming route exchange that continues routing or enters error handling
     * @param result          the exchange carrying the reply. A send uses {@code original} for both parameters. An
     *                        enricher uses the exchange returned by its aggregation strategy, which may be
     *                        {@code original} or a separate exchange.
     * @param variableReceive the name of the receive variable, or {@code null} to skip storage
     * @param originalBody    the message body saved before the send or enrichment
     * @param originalHeaders the message headers saved before the send or enrichment
     */
    static void storeVariableResult(
            Exchange original, Exchange result, String variableReceive, Object originalBody,
            Map<String, Object> originalHeaders) {
        if (!ExchangeHelper.shouldSetVariableResult(result, variableReceive)) {
            return;
        }

        Exchange toRestore = original;
        try {
            ExchangeHelper.setVariableFromMessageBodyAndHeaders(result, variableReceive, result.getMessage());
            toRestore = result;
        } finally {
            Message message = toRestore.getMessage();
            message.setBody(originalBody);
            message.setHeaders(originalHeaders);
        }
    }

    /**
     * Parses a comma-separated list of component schemes into a set, or {@code null} when unset. Used by the
     * dynamic-uri EIPs to hold an optional {@code allowedSchemes} allow-list (see CAMEL-24298).
     */
    static Set<String> parseAllowedSchemes(String allowedSchemes) {
        if (allowedSchemes == null) {
            return null;
        }
        Set<String> answer = new HashSet<>();
        for (String scheme : allowedSchemes.split(",")) {
            answer.add(scheme.trim());
        }
        return answer;
    }

    /**
     * Enforces the optional {@code allowedSchemes} allow-list on a resolved dynamic recipient: when the set is non-null
     * and the recipient's scheme is not in it, a {@link ResolveEndpointFailedException} is thrown. A null set (the
     * default) allows any scheme.
     */
    static void checkAllowedSchemes(Set<String> allowedSchemes, Object recipient) {
        if (allowedSchemes != null && recipient != null) {
            String uri = recipient.toString();
            String scheme = ExchangeHelper.resolveScheme(uri);
            if (scheme != null && !allowedSchemes.contains(scheme)) {
                throw new ResolveEndpointFailedException(
                        uri, "Scheme " + scheme + " is not in the allowed schemes: " + allowedSchemes);
            }
        }
    }

    /**
     * Finds a class or factory of a component by the name in the uri, and then by the default name of the component.
     * These names differ for a component that is registered under another name, such as a FileComponent as myfile.
     *
     * @return what the lookup finds, or {@code null}. There is no second lookup when Camel has not created the
     *         component yet, or when the component has no default name, such as a subclass without its own
     *         {@code @Component}
     */
    static <T> T findByComponentName(CamelContext context, String name, Function<String, T> lookup) {
        T answer = lookup.apply(name);
        if (answer == null) {
            Component component = context.hasComponent(name);
            String defaultName = component != null ? component.getDefaultName() : null;
            if (defaultName != null && !defaultName.equals(name)) {
                answer = lookup.apply(defaultName);
            }
        }
        return answer;
    }

    static Object prepareRecipient(Exchange exchange, Object recipient) throws NoTypeConversionAvailableException {
        return prepareRecipient(exchange, recipient, null);
    }

    /**
     * Prepares a recipient of a recipient list, routing slip or dynamic router: a uri is trimmed, its property
     * placeholders are resolved and it is normalized.
     *
     * @param  exchange  the current exchange
     * @param  recipient the recipient: an endpoint, a normalized uri, or a value that is converted to a uri
     * @param  cache     the normalized uris of the recent recipients of the processor, or {@code null}. The
     *                   placeholders are resolved on every exchange before the lookup, as their values can change (such
     *                   as local properties), so the cache is keyed on the resolved uri. The caller adds a recipient to
     *                   the cache once it passed the allowed schemes and resolved to an endpoint.
     * @return           the prepared recipient, or {@code null} for a {@code null} recipient
     */
    static Object prepareRecipient(Exchange exchange, Object recipient, RecipientUriCache cache)
            throws NoTypeConversionAvailableException {
        if (recipient instanceof Endpoint || recipient instanceof NormalizedEndpointUri) {
            return recipient;
        } else if (recipient instanceof String string) {
            // trim strings as end users might have added spaces between separators
            recipient = string.trim();
        }
        if (recipient != null) {
            CamelContext ecc = exchange.getContext();
            String uri;
            if (recipient instanceof String string) {
                uri = string;
            } else {
                // convert to a string type we can work with
                uri = ecc.getTypeConverter().mandatoryConvertTo(String.class, exchange, recipient);
            }
            // optimize and normalize endpoint. Property placeholders in the computed uri string are still resolved
            // here (documented recipientList/routingSlip/dynamicRouter behaviour), but the uri was computed from the
            // message, so its option values are bound as literal text: no #class: or #property: resolution on the
            // option values; registry references (#bean:, #type:) are still resolved (CAMEL-27160).
            try {
                String resolved = EndpointHelper.resolveEndpointUriPropertyPlaceholders(ecc, uri);
                NormalizedUri cached = cache != null && resolved != null ? cache.get(resolved) : null;
                return cached != null ? cached : NormalizedUri.newNormalizedUri(resolved, false, true);
            } catch (ResolveEndpointFailedException e) {
                throw e;
            } catch (Exception e) {
                throw new ResolveEndpointFailedException(uri, e);
            }
        }
        return null;
    }

    static Endpoint getExistingEndpoint(Exchange exchange, Object recipient) {
        return getExistingEndpoint(exchange.getContext(), recipient);
    }

    static Endpoint getExistingEndpoint(CamelContext context, Object recipient) {
        if (recipient instanceof Endpoint endpoint) {
            return endpoint;
        }
        if (recipient != null) {
            if (recipient instanceof NormalizedEndpointUri nu) {
                ExtendedCamelContext ecc = context.getCamelContextExtension();
                return ecc.hasEndpoint(nu);
            } else {
                String uri = recipient.toString();
                return context.hasEndpoint(uri);
            }
        }
        return null;
    }

    @Deprecated(since = "4.19.0")
    static Runnable prepareMDCParallelTask(CamelContext camelContext, Runnable runnable) {
        Runnable answer = runnable;

        // if MDC is enabled we need to propagate the information
        // to the sub task which is executed on another thread from the thread pool
        if (camelContext.isUseMDCLogging()) {
            String pattern = camelContext.getMDCLoggingKeysPattern();
            Map<String, String> mdc = MDC.getCopyOfContextMap();
            if (mdc != null && !mdc.isEmpty()) {
                answer = () -> {
                    try {
                        if (pattern == null || "*".equals(pattern)) {
                            mdc.forEach(MDC::put);
                        } else {
                            final String[] patterns = pattern.split(",");
                            mdc.forEach((k, v) -> {
                                if (PatternHelper.matchPatterns(k, patterns)) {
                                    MDC.put(k, v);
                                }
                            });
                        }
                    } finally {
                        runnable.run();
                    }
                };
            }
        }

        return answer;
    }
}
