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
package org.apache.camel.component.http;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Exchange;
import org.apache.camel.LoggingLevel;
import org.apache.camel.spi.CamelLogger;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.MaskingFormatter;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.GZIPHelper;
import org.apache.camel.support.processor.DefaultMaskingFormatter;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.SensitiveUtils;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.HttpEntityContainer;
import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.HttpRequest;
import org.apache.hc.core5.http.HttpResponse;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;

import static org.apache.camel.support.LoggerHelper.getLineNumberLoggerName;

@Metadata(label = "bean",
          description = "Logs HTTP requests and responses for the camel-http component.",
          annotations = { "interfaceName=org.apache.camel.component.http.HttpActivityListener" })
@Configurer(metadataOnly = true)
public class LoggingHttpActivityListener extends ServiceSupport implements CamelContextAware, HttpActivityListener {

    private static final String DEFAULT_MASK = "xxxxx";

    private CamelContext camelContext;
    private MaskingFormatter maskingFormatter;

    @Metadata(defaultValue = "INFO", enums = "TRACE,DEBUG,INFO,WARN,ERROR,OFF",
              description = "The logging level of the HTTP requests and responses.")
    private String loggingLevel;
    @Metadata(defaultValue = "true",
              description = "Whether to show the route ID. It is shown only when showRouteGroup is enabled too.")
    private boolean showRouteId = true;
    @Metadata(defaultValue = "true",
              description = "Whether to show the group of the route before the route ID (as group/routeId), when the route"
                            + " has a group. When disabled, the route ID is not shown either.")
    private boolean showRouteGroup = true;
    @Metadata(defaultValue = "true", description = "Whether to show the exchange ID.")
    private boolean showExchangeId = true;
    @Metadata(defaultValue = "true", description = "Whether to show the HTTP body.")
    private boolean showBody = true;
    @Metadata(defaultValue = "true", label = "formatting",
              description = "Whether to show the HTTP headers. The values of the headers that carry a credential (such as"
                            + " Authorization or Cookie) are masked.")
    private boolean showHeaders = true;
    @Metadata(defaultValue = "true",
              description = "Whether to show an HTTP body that is streaming based. To log it, the listener reads the body into"
                            + " memory and replaces the HttpEntity of the request or response with a copy, which costs memory"
                            + " and time for large bodies.")
    private boolean showStreams = true;
    @Metadata(defaultValue = "false",
              description = "Whether to show an HTTP body that is binary: one whose Content-Type is not text, XML, JSON,"
                            + " multipart or form data. A body without Content-Type is always shown.")
    private boolean showBinary;
    @Metadata(defaultValue = "50000",
              description = "The maximum number of characters of the HTTP body to show; a longer body is clipped.")
    private int maxChars = 50000;
    @Metadata(description = "If true, mask sensitive information like password or passphrase in the log."
                            + " The values of the headers that carry a credential (such as Authorization or Cookie) are always masked.")
    private Boolean logMask;
    @Metadata(defaultValue = "false",
              description = "Whether to log each line (the summary line, each header and the body) as a separate log event,"
                            + " instead of one log event.")
    private boolean multiline;
    @Metadata(defaultValue = "true",
              description = "Whether to use the source location (file and line) of the HTTP endpoint in the route as the"
                            + " logger name, instead of the class name of this listener. Used only when the source location is"
                            + " known.")
    private boolean sourceLocationLoggerName = true;

    @Override
    protected void doInit() throws Exception {
        maskingFormatter = getCamelContext().getRegistry()
                .lookupByNameAndType(MaskingFormatter.CUSTOM_LOG_MASK_REF, MaskingFormatter.class);
        if (maskingFormatter == null) {
            maskingFormatter = new DefaultMaskingFormatter();
        }
    }

    @Override
    public void onRequestSubmitted(Object source, Exchange exchange, HttpHost host, HttpRequest request, HttpEntity entity) {
        CamelLogger logger = getLogger(source, exchange);
        if (logger.shouldLog()) {
            onActivity(logger, exchange, host, request, null, entity, -1);
        }
    }

    @Override
    public void onResponseReceived(
            Object source, Exchange exchange, HttpHost host, HttpResponse response, HttpEntity entity, long elapsed) {
        CamelLogger logger = getLogger(source, exchange);
        if (logger.shouldLog()) {
            onActivity(logger, exchange, host, null, response, entity, elapsed);
        }
    }

    protected void onActivity(
            CamelLogger logger, Exchange exchange, HttpHost host, HttpRequest request, HttpResponse response, HttpEntity entity,
            long elapsed) {
        final StringJoiner top = new StringJoiner("");
        final List<String> lines = new ArrayList<>();

        String routeId = ExchangeHelper.getRouteId(exchange);
        String routeGroup = ExchangeHelper.getRouteGroup(exchange);
        String exchangeId = exchange.getExchangeId();
        String protocol = null;
        if (request != null) {
            protocol = request.getVersion() != null ? request.getVersion().toString() : "HTTP/1.1";
        }

        if (request != null) {
            top.add("Sending HTTP Request   (");
        } else {
            top.add("Received HTTP Response (");
        }
        top.add(String.format("host: %s", host.toHostString()));
        if (showRouteGroup && showRouteId) {
            if (routeGroup != null && routeId != null) {
                top.add(String.format(" route: %s/%s", routeGroup, routeId));
            } else if (routeId != null) {
                top.add(String.format(" route: %s", routeId));
            }
        }
        if (showExchangeId) {
            top.add(String.format(" exchangeId: %s", exchangeId));
        }
        if (elapsed != -1) {
            top.add(String.format(" elapsed: %sms", elapsed));
        }
        top.add(")");
        if (request != null) {
            lines.add(String.format("%s %s %s", request.getMethod(), request.getPath(), protocol));
        } else {
            lines.add(String.format("%s %s %s", response.getVersion().toString(), response.getCode(),
                    response.getReasonPhrase()));
        }
        if (showHeaders) {
            Header[] headers = request != null ? request.getHeaders() : response.getHeaders();
            for (Header h : headers) {
                String value;
                if (h.isSensitive() || isSensitiveHeader(h.getName())) {
                    // the value of a credential header, or of a header HttpClient flags as sensitive, is always masked
                    // as a whole
                    value = getMaskString();
                } else {
                    value = getValue(false, h.getValue());
                }
                lines.add(String.format("%s: %s", h.getName(), value));
            }
        }
        if (showBody) {
            lines.add(""); // empty line before body
            try {
                var e = entity;
                if (e != null) {
                    if (e.isStreaming() && !showStreams) {
                        lines.add("WARN: Cannot log HTTP body because the body is streaming");
                    } else {
                        ContentType ct = null;
                        if (e.getContentType() != null) {
                            ct = ContentType.parse(e.getContentType());
                        }
                        boolean accepted;
                        if (showBinary || ct == null) {
                            accepted = true;
                        } else {
                            // we do not want to show binary content
                            accepted = !isBinaryData(ct);
                        }
                        if (!accepted) {
                            lines.add("WARN: Cannot log HTTP body because the body is binary");
                        } else {
                            Header reqCe = request != null
                                    ? request.getHeader(HttpHeaders.CONTENT_ENCODING)
                                    : null;
                            String ce = reqCe != null ? reqCe.getValue() : e.getContentEncoding();
                            ByteArrayOutputStream bos = new ByteArrayOutputStream();
                            e.writeTo(bos);
                            String data;
                            if (ce != null && GZIPHelper.isGzip(ce)) {
                                ByteArrayInputStream bis = new ByteArrayInputStream(bos.toByteArray());
                                InputStream is = GZIPHelper.uncompressGzip(ce, bis);
                                data = new String(is.readAllBytes());
                                IOHelper.close(is);
                            } else {
                                data = bos.toString();
                            }
                            if (data.length() > maxChars) {
                                data = data.substring(0, maxChars) + " ... [Body clipped after " + maxChars
                                       + " chars, total length is " + data.length() + "]";
                            }
                            lines.add(getValue(false, data));
                            if (!e.isRepeatable()) {
                                // need to re-create body as stream is EOL
                                byte[] arr = bos.toByteArray();
                                // ByteArrayEntity close() is a NOOP. Additionally
                                // the stream must be closed by client (request/response in our case).
                                e = new ByteArrayEntity(arr, ct, ce); // NOSONAR
                                if (request instanceof HttpEntityContainer ec) {
                                    ec.setEntity(e);
                                } else if (response instanceof HttpEntityContainer ec) {
                                    ec.setEntity(e);
                                }
                            }
                        }
                    }
                }
            } catch (Exception e) {
                // ignore
            }
        }

        if (multiline) {
            logger.log(top.toString());
            lines.forEach(logger::log);
        } else {
            StringJoiner sj = new StringJoiner(System.lineSeparator());
            sj.add(top.toString());
            lines.forEach(sj::add);
            logger.log(sj.toString());
        }
    }

    /**
     * Determine whether the content type is binary or not
     */
    protected boolean isBinaryData(ContentType ct) {
        String t = ct.getMimeType();
        if (t.contains("text") || t.contains("xml") || t.contains("json") || t.contains("multipart")
                || t.contains("x-www-form-urlencoded")) {
            return false;
        }
        // assume binary
        return true;
    }

    private CamelLogger getLogger(Object source, Exchange exchange) {
        String name = null;
        if (sourceLocationLoggerName) {
            name = getLineNumberLoggerName(source);
        }
        if (name == null) {
            name = LoggingHttpActivityListener.class.getName();
        }
        LoggingLevel level = LoggingLevel.INFO;
        if (loggingLevel != null && !loggingLevel.equals("INFO")) {
            level = LoggingLevel.valueOf(loggingLevel);
        }
        return new CamelLogger(name, level);
    }

    /**
     * Whether the value of the HTTP header with the given name is a credential (such as Authorization, Cookie or an API
     * key), which is never logged
     */
    protected boolean isSensitiveHeader(String name) {
        return SensitiveUtils.isSensitiveHeader(name);
    }

    private String getMaskString() {
        if (maskingFormatter instanceof DefaultMaskingFormatter dmf && dmf.getMaskString() != null) {
            return dmf.getMaskString();
        }
        return DEFAULT_MASK;
    }

    private String getValue(boolean sensitive, Object value) {
        String v = value != null ? value.toString() : null;
        if (v != null && (sensitive || logMask != null && logMask)) {
            v = maskingFormatter.format(v);
        }
        return v;
    }

    @Override
    public CamelContext getCamelContext() {
        return camelContext;
    }

    @Override
    public void setCamelContext(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    public String getLoggingLevel() {
        return loggingLevel;
    }

    public void setLoggingLevel(String loggingLevel) {
        this.loggingLevel = loggingLevel;
    }

    public boolean isShowRouteId() {
        return showRouteId;
    }

    public void setShowRouteId(boolean showRouteId) {
        this.showRouteId = showRouteId;
    }

    public boolean isShowRouteGroup() {
        return showRouteGroup;
    }

    public void setShowRouteGroup(boolean showRouteGroup) {
        this.showRouteGroup = showRouteGroup;
    }

    public boolean isShowExchangeId() {
        return showExchangeId;
    }

    public void setShowExchangeId(boolean showExchangeId) {
        this.showExchangeId = showExchangeId;
    }

    public boolean isShowBody() {
        return showBody;
    }

    public void setShowBody(boolean showBody) {
        this.showBody = showBody;
    }

    public boolean isShowStreams() {
        return showStreams;
    }

    public void setShowStreams(boolean showStreams) {
        this.showStreams = showStreams;
    }

    public boolean isShowBinary() {
        return showBinary;
    }

    public void setShowBinary(boolean showBinary) {
        this.showBinary = showBinary;
    }

    public boolean isShowHeaders() {
        return showHeaders;
    }

    public void setShowHeaders(boolean showHeaders) {
        this.showHeaders = showHeaders;
    }

    public Boolean getLogMask() {
        return logMask;
    }

    public void setLogMask(Boolean logMask) {
        this.logMask = logMask;
    }

    public int getMaxChars() {
        return maxChars;
    }

    public void setMaxChars(int maxChars) {
        this.maxChars = maxChars;
    }

    public boolean isMultiline() {
        return multiline;
    }

    public void setMultiline(boolean multiline) {
        this.multiline = multiline;
    }

    public boolean isSourceLocationLoggerName() {
        return sourceLocationLoggerName;
    }

    public void setSourceLocationLoggerName(boolean sourceLocationLoggerName) {
        this.sourceLocationLoggerName = sourceLocationLoggerName;
    }
}
