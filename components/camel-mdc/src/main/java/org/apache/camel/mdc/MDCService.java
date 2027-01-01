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
package org.apache.camel.mdc;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.CamelLogger;
import org.apache.camel.spi.CamelMDCService;
import org.apache.camel.spi.InterceptStrategy;
import org.apache.camel.spi.LogListener;
import org.apache.camel.spi.annotations.JdkService;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

@JdkService("mdc-service")
public class MDCService extends ServiceSupport implements CamelMDCService {

    static String MDC_BREADCRUMB_ID = "camel.breadcrumbId";
    static String MDC_EXCHANGE_ID = "camel.exchangeId";
    static String MDC_MESSAGE_ID = "camel.messageId";
    static String MDC_CORRELATION_ID = "camel.correlationId";
    static String MDC_ROUTE_ID = "camel.routeId";
    static String MDC_CAMEL_THREAD_ID = "camel.threadId";
    static String MDC_CAMEL_CONTEXT_ID = "camel.contextId";

    // the headers of the trace ids that camel-telemetry writes with traceHeadersInclusion=true: they mirror
    // Tracer.TRACE_HEADER and Tracer.SPAN_HEADER of camel-telemetry (camel-mdc does not depend on it), keep them in sync
    static final String TRACE_ID_HEADER = "CAMEL_TRACE_ID";
    static final String SPAN_ID_HEADER = "CAMEL_SPAN_ID";

    private static final Logger LOG = LoggerFactory.getLogger(MDCService.class);

    private CamelContext camelContext;

    private String customHeaders;
    private String customProperties;
    // whether the custom headers select the trace id and span id headers, worked out when they are set
    private boolean traceIdHeaderSelected;
    private boolean spanIdHeaderSelected;

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    public String getCustomHeaders() {
        return customHeaders;
    }

    public void setCustomHeaders(String customHeaders) {
        this.customHeaders = customHeaders;
        this.traceIdHeaderSelected = isSelectedHeader(TRACE_ID_HEADER);
        this.spanIdHeaderSelected = isSelectedHeader(SPAN_ID_HEADER);
    }

    public String getCustomProperties() {
        return customProperties;
    }

    public void setCustomProperties(String customProperties) {
        this.customProperties = customProperties;
    }

    public String getCustomExchangeHeaders() {
        return customHeaders;
    }

    /**
     * The exchange headers to include in the MDC (the same as {@link #setCustomHeaders(String)}). This is the
     * {@code camel.mdc.customExchangeHeaders} option.
     */
    public void setCustomExchangeHeaders(String customExchangeHeaders) {
        setCustomHeaders(customExchangeHeaders);
    }

    public String getCustomExchangeProperties() {
        return customProperties;
    }

    /**
     * The exchange properties to include in the MDC (the same as {@link #setCustomProperties(String)}). This is the
     * {@code camel.mdc.customExchangeProperties} option.
     */
    public void setCustomExchangeProperties(String customExchangeProperties) {
        this.customProperties = customExchangeProperties;
    }

    /**
     * Registers this {@link MDCService} on the {@link CamelContext} if not already registered.
     */
    public void init(CamelContext camelContext) {
        if (!camelContext.hasService(this)) {
            try {
                // start this service eager so we init before Camel is starting up
                camelContext.addService(this, true, true);
            } catch (Exception e) {
                throw RuntimeCamelException.wrapRuntimeCamelException(e);
            }
        }
    }

    @Override
    public void doInit() {
        ObjectHelper.notNull(camelContext, "CamelContext", this);
        camelContext.getCamelContextExtension().addLogListener(new MDCLogListener());
        InterceptStrategy interceptStrategy = new MDCProcessorsInterceptStrategy(this);
        camelContext.getCamelContextExtension().addInterceptStrategy(interceptStrategy);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        LOG.info("Mapped Diagnostic Context (MDC) enabled");
    }

    private void setOrUnsetMDC(Exchange exchange, boolean push) {
        try {
            // Default values
            prepareMDC(exchange, push);
            if (getCustomHeaders() != null) {
                if (getCustomHeaders().equals("*")) {
                    allHeadersMDC(exchange, push);
                } else {
                    userSelectedHeadersMDC(exchange, push);
                }
                traceIdsMDC(exchange, push);
            }
            if (getCustomProperties() != null) {
                if (getCustomProperties().equals("*")) {
                    allPropertiesMDC(exchange, push);
                } else {
                    userSelectedPropertiesMDC(exchange, push);
                }
            }
        } catch (Exception t) {
            // This exception is ignored
            LOG.warn("MDC: failed to set/unset MDC data. This exception is ignored.", t);
        }
    }

    protected void setMDC(Exchange exchange) {
        setOrUnsetMDC(exchange, true);
    }

    protected void unsetMDC(Exchange exchange) {
        setOrUnsetMDC(exchange, false);
    }

    private final class MDCLogListener implements LogListener {

        // NOTE: the onLog and afterLog are executed on the same thread, so we can
        // reliably store the context here.
        Map<String, String> previousContext;

        @Override
        public String onLog(Exchange exchange, CamelLogger camelLogger, String message) {
            previousContext = MDC.getCopyOfContextMap();
            setMDC(exchange);
            return message;
        }

        @Override
        public void afterLog(Exchange exchange, CamelLogger camelLogger, String message) {
            unsetMDC(exchange);
            MDC.setContextMap(previousContext);
        }
    }

    // Default basic MDC properties to set/unset MDC context.
    private void prepareMDC(Exchange exchange, boolean push) {
        if (push) {
            MDC.put(MDC_EXCHANGE_ID, exchange.getExchangeId());
            MDC.put(MDC_MESSAGE_ID, exchange.getMessage().getMessageId());
            MDC.put(MDC_CAMEL_CONTEXT_ID, exchange.getContext().getName());
            // Useful to make sure aync execution is properly propagating context
            MDC.put(MDC_CAMEL_THREAD_ID, Thread.currentThread().getName());
            // Backward compatibility: this info may not be longer widely used
            String corrId = exchange.getProperty(ExchangePropertyKey.CORRELATION_ID, String.class);
            if (corrId != null) {
                MDC.put(MDC_CORRELATION_ID, corrId);
            }
            // Backward compatibility: this info may not be longer widely used
            String breadcrumbId = ExchangeHelper.getBreadcrumbId(exchange);
            if (breadcrumbId != null) {
                MDC.put(MDC_BREADCRUMB_ID, breadcrumbId);
            }
            // the route being run (falls back to the route that created the exchange)
            String routeId = ExchangeHelper.getRouteId(exchange);
            if (routeId != null) {
                MDC.put(MDC_ROUTE_ID, routeId);
            }
        } else {
            MDC.remove(MDC_EXCHANGE_ID);
            MDC.remove(MDC_MESSAGE_ID);
            MDC.remove(MDC_CAMEL_CONTEXT_ID);
            MDC.remove(MDC_CAMEL_THREAD_ID);
            String corrId = exchange.getProperty(ExchangePropertyKey.CORRELATION_ID, String.class);
            if (corrId != null) {
                MDC.remove(MDC_CORRELATION_ID);
            }
            // Backward compatibility: this info may not be longer widely used
            String breadcrumbId = ExchangeHelper.getBreadcrumbId(exchange);
            if (breadcrumbId != null) {
                MDC.remove(MDC_BREADCRUMB_ID);
            }
            String routeId = ExchangeHelper.getRouteId(exchange);
            if (routeId != null) {
                MDC.remove(MDC_ROUTE_ID);
            }
        }
    }

    // Set/unset those headers selected by the user.
    private void userSelectedHeadersMDC(Exchange exchange, boolean push) {
        for (String name : getCustomHeaders().split(",")) {
            String customHeader = name.trim();
            if (customHeader.contains("*")) {
                for (String filteredHeader : filter(exchange.getIn().getHeaders().keySet(), customHeader)) {
                    String value = exchange.getIn().getHeader(filteredHeader, String.class);
                    mdcAction(exchange, filteredHeader, value, push);
                }
            } else {
                String value = exchange.getIn().getHeader(customHeader, String.class);
                mdcAction(exchange, customHeader, value, push);
            }
        }
    }

    // The tracer keeps the ids of its current span on the exchange. They are used for the selected CAMEL_TRACE_ID and
    // CAMEL_SPAN_ID headers when the message has no CAMEL_TRACE_ID header (for example after removeHeaders or
    // useOriginalMessage). A CAMEL_TRACE_ID header that is present wins, and then no kept id is used, not even for
    // CAMEL_SPAN_ID, so the two ids in the MDC always come from the same place: a CAMEL_SPAN_ID key that an enclosing
    // step took from the kept ids is removed when the message has a CAMEL_TRACE_ID header but no CAMEL_SPAN_ID header.
    private void traceIdsMDC(Exchange exchange, boolean push) {
        if (!push) {
            // the step may have changed the header or the kept ids since they were set: remove the keys regardless
            if (traceIdHeaderSelected) {
                MDC.remove(TRACE_ID_HEADER);
            }
            if (spanIdHeaderSelected) {
                MDC.remove(SPAN_ID_HEADER);
            }
            return;
        }
        if (exchange.getIn().getHeader(TRACE_ID_HEADER) != null) {
            if (spanIdHeaderSelected && exchange.getIn().getHeader(SPAN_ID_HEADER) == null) {
                MDC.remove(SPAN_ID_HEADER);
            }
            return;
        }
        String traceId = exchange.getProperty(ExchangePropertyKey.TELEMETRY_TRACE_ID, String.class);
        if (traceId == null) {
            return;
        }
        if (traceIdHeaderSelected) {
            MDC.put(TRACE_ID_HEADER, traceId);
        }
        if (spanIdHeaderSelected) {
            String spanId = exchange.getProperty(ExchangePropertyKey.TELEMETRY_SPAN_ID, String.class);
            if (spanId != null) {
                MDC.put(SPAN_ID_HEADER, spanId);
            }
        }
    }

    // whether the header is selected by the custom headers, by name, by a pattern or with "*"
    private boolean isSelectedHeader(String header) {
        if (customHeaders == null) {
            return false;
        }
        if (customHeaders.equals("*")) {
            return true;
        }
        for (String name : customHeaders.split(",")) {
            String customHeader = name.trim();
            if (customHeader.contains("*") ? matches(customHeader, header) : customHeader.equals(header)) {
                return true;
            }
        }
        return false;
    }

    // filter returns a list of values matching the condition expressed in the filter.
    private List<String> filter(Set<String> all, String filter) {
        List<String> filteredHeaders = new ArrayList<>();
        for (String f : all) {
            if (matches(filter, f)) {
                filteredHeaders.add(f);
            }
        }

        return filteredHeaders;
    }

    // Whether the value matches the filter as a whole, where * stands for any characters (also none): foo* matches the
    // names that start with foo, *foo the names that end with foo, and a*b the names that start with a and end with b.
    // NOTE: we avoid using regex on purpose in order to avoid potential vulnerabilities and better performances.
    private static boolean matches(String filter, String value) {
        String[] parts = filter.split("\\*", -1);
        if (parts.length == 1) {
            // no wildcard
            return filter.equals(value);
        }

        String first = parts[0];
        String last = parts[parts.length - 1];
        if (value.length() < first.length() + last.length() || !value.startsWith(first) || !value.endsWith(last)) {
            return false;
        }

        // the parts between the wildcards must be in order between the first and the last part
        int pos = first.length();
        int end = value.length() - last.length();
        for (int i = 1; i < parts.length - 1; i++) {
            String part = parts[i];
            int idx = value.indexOf(part, pos);
            if (idx == -1 || idx + part.length() > end) {
                return false;
            }
            pos = idx + part.length();
        }

        return true;
    }

    private void mdcAction(Exchange exchange, String key, String value, boolean push) {
        if (value != null) {
            if (push) {
                MDC.put(key, value);
            } else {
                MDC.remove(key);
            }
        }
    }

    // Set/unset all available headers.
    private void allHeadersMDC(Exchange exchange, boolean push) {
        for (String header : exchange.getIn().getHeaders().keySet()) {
            if (exchange.getIn().getHeader(header) != null) {
                if (push) {
                    MDC.put(header, exchange.getIn().getHeader(header, String.class));
                } else {
                    MDC.remove(header);
                }
            }
        }
    }

    // Set/unset those properties selected by the user.
    private void userSelectedPropertiesMDC(Exchange exchange, boolean push) {
        for (String name : getCustomProperties().split(",")) {
            String customProperty = name.trim();
            if (customProperty.contains("*")) {
                for (String filteredProperty : filter(exchange.getProperties().keySet(), customProperty)) {
                    String value = exchange.getProperty(filteredProperty, String.class);
                    mdcAction(exchange, filteredProperty, value, push);
                }
            } else {
                String value = exchange.getProperty(customProperty, String.class);
                mdcAction(exchange, customProperty, value, push);
            }
        }
    }

    // Set/unset all available properties.
    private void allPropertiesMDC(Exchange exchange, boolean push) {
        for (String property : exchange.getAllProperties().keySet()) {
            if (exchange.getProperty(property) != null) {
                if (push) {
                    MDC.put(property, exchange.getProperty(property, String.class));
                } else {
                    MDC.remove(property);
                }
            }
        }
    }

}
