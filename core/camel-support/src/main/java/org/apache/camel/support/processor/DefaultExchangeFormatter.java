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

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Future;

import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Message;
import org.apache.camel.Route;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.ExchangeFormatter;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.support.ExceptionHelper;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.util.ObjectHelper;

/**
 * Default {@link ExchangeFormatter} that have fine grained options to configure what to include in the output.
 */
@UriParams
@Configurer
public class DefaultExchangeFormatter implements ExchangeFormatter {

    protected static final String LS = System.lineSeparator();
    private static final String SEPARATOR = "###REPLACE_ME###";

    public enum OutputStyle {
        Default,
        Tab,
        Fixed
    }

    @UriParam(label = "formatting", description = "Show route ID.")
    private boolean showRouteId;
    @UriParam(label = "formatting", description = "Show the group of the route, if the route has one.")
    private boolean showRouteGroup;
    @UriParam(label = "formatting", description = "Show the unique exchange ID.")
    private boolean showExchangeId;
    @UriParam(label = "formatting", description = "Show the exchange pattern (InOnly or InOut).")
    private boolean showExchangePattern;
    @UriParam(label = "formatting",
              description = "Show the exchange properties (only custom). Use showAllProperties to show both internal and custom properties.")
    private boolean showProperties;
    @UriParam(label = "formatting", description = "Show all of the exchange properties (both internal and custom).")
    private boolean showAllProperties;
    @UriParam(label = "formatting", description = "Show the variables of the exchange, if it has any.")
    private boolean showVariables;
    @UriParam(label = "formatting", description = "Show the message headers.")
    private boolean showHeaders;
    @UriParam(label = "formatting", defaultValue = "true",
              description = "Whether to remove the line separators of the operating system from the body, so the body is"
                            + " logged on one line. If false, the body is logged as is.")
    private boolean skipBodyLineSeparator = true;
    @UriParam(label = "formatting", defaultValue = "true", description = "Show the message body.")
    private boolean showBody = true;
    @UriParam(label = "formatting", defaultValue = "true", description = "Show the body Java type.")
    private boolean showBodyType = true;
    @UriParam(label = "formatting",
              description = "If the exchange has an exception, show the type and message of the exception (not the stack"
                            + " trace).")
    private boolean showException;
    @UriParam(label = "formatting",
              description = "Show the type and message of the exception of the exchange or, if it has none, of the caught"
                            + " exception (not the stack trace). Camel stores a caught exception in the CamelExceptionCaught"
                            + " exchange property, for example when doCatch catches it or onException handles it.")
    private boolean showCaughtException;
    @UriParam(label = "formatting",
              description = "Show the stack trace of the exception that showException, showCaughtException or showAll"
                            + " shows. It has no effect without one of them.")
    private boolean showStackTrace;
    @UriParam(label = "formatting",
              description = "Show all parts of the exchange: the ID, the route group and route ID, the exchange pattern, all"
                            + " properties, the variables, the headers, the body type and body, the exception or caught exception,"
                            + " and its stack trace. It does not change multiline, maxChars, or the stream, file and Future"
                            + " options.")
    private boolean showAll;
    @UriParam(label = "formatting", description = "Whether to log each part of the exchange on its own line.")
    private boolean multiline;
    @UriParam(label = "formatting",
              description = "Whether to wait for a java.util.concurrent.Future body to complete and log its result. If false,"
                            + " the toString() of the Future is logged.")
    private boolean showFuture;
    @UriParam(label = "formatting", defaultValue = "true",
              description = "Whether to log a body that is an org.apache.camel.StreamCache. The stream cache is reset after"
                            + " it is read, so the body can be read again later. If false, a placeholder is logged instead,"
                            + " unless showStreams is true.")
    private boolean showCachedStreams = true;
    @UriParam(label = "formatting",
              description = "Whether to log a body that is a stream, such as a java.io.InputStream or a java.io.Reader, or a"
                            + " stream cache. If false, a placeholder is logged instead. Beware that logging reads the stream, so"
                            + " later steps may not be able to read the body; use stream caching to avoid this.")
    private boolean showStreams;
    @UriParam(label = "formatting",
              description = "Whether to log the content of a body that is a file, such as a java.io.File, a java.nio.file.Path"
                            + " or a file of the file or ftp components. If false, a placeholder with the file name is logged"
                            + " instead.")
    private boolean showFiles;
    @UriParam(label = "formatting", defaultValue = "10000",
              description = "The maximum number of characters to log. A longer body is cut at this length, and so is a longer"
                            + " log message, or each line of it with multiline. The global option CamelLogDebugBodyMaxChars, when"
                            + " set, replaces this limit for the body.")
    private int maxChars = 10000;
    @UriParam(label = "formatting", enums = "Default,Tab,Fixed", defaultValue = "Default",
              description = "The layout of the parts of the log message. Default separates them with a comma, as Label:"
                            + " value. Tab separates them with a tab, as Label: value. Fixed puts each value after a tab and the"
                            + " label padded to 20 characters.")
    private OutputStyle style = OutputStyle.Default;
    @UriParam(defaultValue = "false",
              description = "Whether to log only the body, without the Exchange[...] wrapper and the other parts. The stream,"
                            + " file and maxChars options still apply to the body.")
    private boolean plain;

    private StringBuilder style(StringBuilder sb, String label) {
        if (style == OutputStyle.Default) {
            if (multiline) {
                sb.append("  ").append(label).append(": ");
            } else {
                sb.append(", ").append(label).append(": ");
            }
        } else if (style == OutputStyle.Tab) {
            sb.append("\t").append(label).append(": ");
        } else {
            String s = String.format("\t%-20s", label);
            sb.append(s);
        }
        return sb;
    }

    @Override
    public String format(Exchange exchange) {
        Message in = exchange.getIn();

        if (plain) {
            return getBodyAsString(in);
        }

        StringBuilder sb = new StringBuilder(512);
        appendExchangeMetadata(exchange, sb);
        appendMessageParts(exchange, in, sb);
        appendException(exchange, sb);

        // only cut if we hit max-chars limit (or are using multiline), a max-chars of 0 or less means no limit
        if (multiline || maxChars > 0 && sb.length() > maxChars) {
            StringBuilder answer = new StringBuilder(sb.length());
            for (String s : sb.toString().split(SEPARATOR)) {
                if (s != null) {
                    if (maxChars > 0 && s.length() > maxChars) {
                        s = s.substring(0, maxChars);
                        answer.append(s).append("...");
                    } else {
                        answer.append(s);
                    }
                    if (multiline) {
                        answer.append(LS);
                    }
                }
            }

            // switch string buffer
            sb = answer;
        }

        if (!multiline) {
            // get rid of the leading comma space if needed
            if (sb.length() > 1 && sb.charAt(0) == ',' && sb.charAt(1) == ' ') {
                sb.replace(0, 2, "");
            }

        }
        sb.insert(0, "Exchange[");
        sb.append("]");
        return sb.toString();
    }

    private void appendExchangeMetadata(Exchange exchange, StringBuilder sb) {
        if (showAll || showExchangeId) {
            if (multiline) {
                sb.append(SEPARATOR);
            }
            style(sb, "Id").append(exchange.getExchangeId());
        }
        if (showAll || showRouteGroup) {
            if (multiline) {
                sb.append(SEPARATOR);
            }
            Route route = ExchangeHelper.getRoute(exchange);
            String group = "";
            if (route != null) {
                group = route.getGroup();
            }
            if (group != null) {
                style(sb, "RouteGroup").append(group);
            }
        }
        if (showAll || showRouteId) {
            if (multiline) {
                sb.append(SEPARATOR);
            }
            Route route = ExchangeHelper.getRoute(exchange);
            String id = "";
            if (route != null) {
                id = route.getRouteId();
            }
            style(sb, "RouteId").append(id);
        }
        if (showAll || showExchangePattern) {
            if (multiline) {
                sb.append(SEPARATOR);
            }
            style(sb, "ExchangePattern").append(exchange.getPattern());
        }
    }

    private void appendMessageParts(Exchange exchange, Message in, StringBuilder sb) {
        if (showAll || showAllProperties) {
            if (multiline) {
                sb.append(SEPARATOR);
            }
            style(sb, "Properties").append(sortMap(filterHeaderAndProperties(exchange.getAllProperties())));
        } else if (showProperties) {
            if (multiline) {
                sb.append(SEPARATOR);
            }
            style(sb, "Properties").append(sortMap(filterHeaderAndProperties(exchange.getProperties())));
        }
        if (showAll || showVariables) {
            if (multiline) {
                sb.append(SEPARATOR);
            }
            if (exchange.hasVariables()) {
                style(sb, "Variables").append(sortMap(filterHeaderAndProperties(exchange.getVariables())));
            }
        }
        if (showAll || showHeaders) {
            if (multiline) {
                sb.append(SEPARATOR);
            }
            style(sb, "Headers").append(sortMap(filterHeaderAndProperties(in.getHeaders())));
        }
        if (showAll || showBodyType) {
            if (multiline) {
                sb.append(SEPARATOR);
            }
            style(sb, "BodyType").append(getBodyTypeAsString(in));
        }
        if (showAll || showBody) {
            if (multiline) {
                sb.append(SEPARATOR);
            }
            String body = getBodyAsString(in);
            if (skipBodyLineSeparator && body != null) {
                body = body.replace(LS, "");
            }
            style(sb, "Body").append(body);
        }
    }

    private void appendException(Exchange exchange, StringBuilder sb) {
        if (showAll || showException || showCaughtException) {

            // try exception on exchange first
            Exception exception = exchange.getException();
            boolean caught = false;
            if ((showAll || showCaughtException) && exception == null) {
                // fallback to caught exception
                exception = exchange.getProperty(ExchangePropertyKey.EXCEPTION_CAUGHT, Exception.class);
                caught = true;
            }

            if (exception != null) {
                if (multiline) {
                    sb.append(SEPARATOR);
                }
                if (caught) {
                    style(sb, "CaughtExceptionType").append(exception.getClass().getCanonicalName());
                    style(sb, "CaughtExceptionMessage").append(exception.getMessage());
                } else {
                    style(sb, "ExceptionType").append(exception.getClass().getCanonicalName());
                    style(sb, "ExceptionMessage").append(exception.getMessage());
                }
                if (showAll || showStackTrace) {
                    final String stackTrace = ExceptionHelper.stackTraceToString(exception);
                    style(sb, "StackTrace").append(stackTrace);
                }
            }
        }
    }

    /**
     * Filters the headers or properties before formatting them. No default behavior, but can be overridden.
     */
    protected Map<String, Object> filterHeaderAndProperties(Map<String, Object> map) {
        return map;
    }

    public boolean isShowRouteId() {
        return showRouteId;
    }

    /**
     * Show route ID.
     */
    public void setShowRouteId(boolean showRouteId) {
        this.showRouteId = showRouteId;
    }

    public boolean isShowRouteGroup() {
        return showRouteGroup;
    }

    /**
     * Show the group of the route, if the route has one.
     */
    public void setShowRouteGroup(boolean showRouteGroup) {
        this.showRouteGroup = showRouteGroup;
    }

    public boolean isShowExchangeId() {
        return showExchangeId;
    }

    /**
     * Show the unique exchange ID.
     */
    public void setShowExchangeId(boolean showExchangeId) {
        this.showExchangeId = showExchangeId;
    }

    public boolean isShowProperties() {
        return showProperties;
    }

    /**
     * Show the exchange properties (only custom). Use showAllProperties to show both internal and custom properties.
     */
    public void setShowProperties(boolean showProperties) {
        this.showProperties = showProperties;
    }

    public boolean isShowAllProperties() {
        return showAllProperties;
    }

    /**
     * Show all of the exchange properties (both internal and custom).
     */
    public void setShowAllProperties(boolean showAllProperties) {
        this.showAllProperties = showAllProperties;
    }

    public boolean isShowVariables() {
        return showVariables;
    }

    /**
     * Show the variables of the exchange, if it has any.
     */
    public void setShowVariables(boolean showVariables) {
        this.showVariables = showVariables;
    }

    public boolean isShowHeaders() {
        return showHeaders;
    }

    /**
     * Show the message headers.
     */
    public void setShowHeaders(boolean showHeaders) {
        this.showHeaders = showHeaders;
    }

    public boolean isSkipBodyLineSeparator() {
        return skipBodyLineSeparator;
    }

    /**
     * Whether to remove the line separators of the operating system from the body, so the body is logged on one line.
     * If false, the body is logged as is.
     */
    public void setSkipBodyLineSeparator(boolean skipBodyLineSeparator) {
        this.skipBodyLineSeparator = skipBodyLineSeparator;
    }

    public boolean isShowBodyType() {
        return showBodyType;
    }

    /**
     * Show the body Java type.
     */
    public void setShowBodyType(boolean showBodyType) {
        this.showBodyType = showBodyType;
    }

    public boolean isShowBody() {
        return showBody;
    }

    /*
     * Show the message body.
     */
    /**
     * Show the message body.
     */
    public void setShowBody(boolean showBody) {
        this.showBody = showBody;
    }

    public boolean isShowAll() {
        return showAll;
    }

    /**
     * Show all parts of the exchange: the ID, the route group and route ID, the exchange pattern, all properties, the
     * variables, the headers, the body type and body, the exception or caught exception, and its stack trace. It does
     * not change multiline, maxChars, or the stream, file and Future options.
     */
    public void setShowAll(boolean showAll) {
        this.showAll = showAll;
    }

    public boolean isShowException() {
        return showException;
    }

    /**
     * If the exchange has an exception, show the type and message of the exception (not the stack trace).
     */
    public void setShowException(boolean showException) {
        this.showException = showException;
    }

    public boolean isShowStackTrace() {
        return showStackTrace;
    }

    /**
     * Show the stack trace of the exception that showException, showCaughtException or showAll shows. It has no effect
     * without one of them.
     */
    public void setShowStackTrace(boolean showStackTrace) {
        this.showStackTrace = showStackTrace;
    }

    public boolean isShowCaughtException() {
        return showCaughtException;
    }

    /**
     * Show the type and message of the exception of the exchange or, if it has none, of the caught exception (not the
     * stack trace). Camel stores a caught exception in the CamelExceptionCaught exchange property, for example when
     * doCatch catches it or onException handles it.
     */
    public void setShowCaughtException(boolean showCaughtException) {
        this.showCaughtException = showCaughtException;
    }

    public boolean isMultiline() {
        return multiline;
    }

    public int getMaxChars() {
        return maxChars;
    }

    /**
     * The maximum number of characters to log. A longer body is cut at this length, and so is a longer log message, or
     * each line of it with multiline. The global option CamelLogDebugBodyMaxChars, when set, replaces this limit for
     * the body.
     */
    public void setMaxChars(int maxChars) {
        this.maxChars = maxChars;
    }

    /**
     * Whether to log each part of the exchange on its own line.
     */
    public void setMultiline(boolean multiline) {
        this.multiline = multiline;
    }

    public boolean isShowFuture() {
        return showFuture;
    }

    /**
     * Whether to wait for a java.util.concurrent.Future body to complete and log its result. If false, the toString()
     * of the Future is logged.
     */
    public void setShowFuture(boolean showFuture) {
        this.showFuture = showFuture;
    }

    public boolean isShowExchangePattern() {
        return showExchangePattern;
    }

    /**
     * Show the exchange pattern (InOnly or InOut).
     */
    public void setShowExchangePattern(boolean showExchangePattern) {
        this.showExchangePattern = showExchangePattern;
    }

    public boolean isShowCachedStreams() {
        return showCachedStreams;
    }

    /**
     * Whether to log a body that is an org.apache.camel.StreamCache. The stream cache is reset after it is read, so the
     * body can be read again later. If false, a placeholder is logged instead, unless showStreams is true.
     */
    public void setShowCachedStreams(boolean showCachedStreams) {
        this.showCachedStreams = showCachedStreams;
    }

    public boolean isShowStreams() {
        return showStreams;
    }

    /**
     * Whether to log a body that is a stream, such as a java.io.InputStream or a java.io.Reader, or a stream cache. If
     * false, a placeholder is logged instead. Beware that logging reads the stream, so later steps may not be able to
     * read the body; use stream caching to avoid this.
     */
    public void setShowStreams(boolean showStreams) {
        this.showStreams = showStreams;
    }

    public boolean isShowFiles() {
        return showFiles;
    }

    /**
     * Whether to log the content of a body that is a file, such as a java.io.File, a java.nio.file.Path or a file of
     * the file or ftp components. If false, a placeholder with the file name is logged instead.
     */
    public void setShowFiles(boolean showFiles) {
        this.showFiles = showFiles;
    }

    public OutputStyle getStyle() {
        return style;
    }

    /**
     * The layout of the parts of the log message. Default separates them with a comma, as Label: value. Tab separates
     * them with a tab, as Label: value. Fixed puts each value after a tab and the label padded to 20 characters.
     */
    public void setStyle(OutputStyle style) {
        this.style = style;
    }

    public boolean isPlain() {
        return plain;
    }

    /**
     * Whether to log only the body, without the Exchange[...] wrapper and the other parts. The stream, file and
     * maxChars options still apply to the body.
     */
    public void setPlain(boolean plain) {
        this.plain = plain;
    }

    // Implementation methods
    //-------------------------------------------------------------------------
    protected String getBodyAsString(Message message) {
        if (message.getBody() instanceof Future) {
            if (!isShowFuture()) {
                // just use to string of the future object
                return message.getBody().toString();
            }
        }

        return MessageHelper.extractBodyForLogging(message, null, isShowCachedStreams(), isShowStreams(), isShowFiles(),
                getMaxChars(message));
    }

    private int getMaxChars(Message message) {
        int maxChars = getMaxChars();
        if (message.getExchange() != null) {
            String globalOption = message.getExchange().getContext().getGlobalOption(Exchange.LOG_DEBUG_BODY_MAX_CHARS);
            if (globalOption != null) {
                maxChars = message.getExchange().getContext().getTypeConverter().convertTo(Integer.class, globalOption);
            }
        }
        return maxChars;
    }

    protected String getBodyTypeAsString(Message message) {
        String answer = ObjectHelper.classCanonicalName(message.getBody());
        if (answer != null && answer.startsWith("java.lang.")) {
            return answer.substring(10);
        }
        return answer;
    }

    private static Map<String, Object> sortMap(Map<String, Object> map) {
        Map<String, Object> answer = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (map != null && !map.isEmpty()) {
            answer.putAll(map);
        }
        return answer;
    }

}
