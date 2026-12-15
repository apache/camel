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
package org.apache.camel.oaipmh.component;

import java.net.URI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.oaipmh.component.model.OAIPMHConstants;
import org.apache.camel.oaipmh.component.model.OAIPMHVerb;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.ScheduledPollEndpoint;
import org.apache.camel.util.URISupport;

/**
 * Harvest records and metadata from a repository with the OAI-PMH protocol.
 */
@UriEndpoint(firstVersion = "3.5.0", scheme = "oaipmh", title = "OAI-PMH", syntax = "oaipmh:baseUrl", lenientProperties = true,
             category = { Category.SEARCH }, headersClass = OAIPMHConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String", format = "xml",
                                   description = "The XML response of one OAI-PMH request as a String: one message per"
                                                 + " page, following the resumption tokens until the last page"),
           producerIn = @BodyType(value = Carrier.ANY,
                                  description = "The body is not read: the request comes from the options, which the"
                                                + " CamelOaiPmh headers override"),
           producerOut = @BodyType(value = Carrier.LIST, javaType = "java.util.List",
                                   description = "A List of Strings, the XML response of each page of the request until"
                                                 + " the last; with onlyFirst only the first page, and the token for the next"
                                                 + " page in the CamelOaiPmhResumptionToken header"))
public class OAIPMHEndpoint extends ScheduledPollEndpoint implements EndpointServiceLocation {

    // OAI-PMH date formats: YYYY-MM-DD or YYYY-MM-DDThh:mm:ssZ
    private static final Pattern OAI_PMH_DATE_PATTERN
            = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}(T\\d{2}:\\d{2}:\\d{2}Z)?$");
    // Use uuuu instead of yyyy for strict resolver compatibility
    private static final DateTimeFormatter OAI_PMH_DATETIME_FORMATTER
            = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss'Z'").withResolverStyle(ResolverStyle.STRICT);

    private transient URI url;

    @UriPath(description = "The base URL of the OAI-PMH repository to send the requests to, for example"
                           + " localhost:8080/oai/request.")
    @Metadata(required = true)
    private String baseUrl;

    @UriParam(description = "The lower bound (from argument) for datestamp-based selective harvesting, as a UTC date"
                            + " (YYYY-MM-DD) or date-time without milliseconds (YYYY-MM-DDThh:mm:ssZ), such as"
                            + " 2020-01-31 or 2020-01-31T00:00:00Z. Timezone offsets are not accepted.")
    private String from;

    @UriParam(description = "The upper bound (until argument) for datestamp-based selective harvesting, as a UTC date"
                            + " (YYYY-MM-DD) or date-time without milliseconds (YYYY-MM-DDThh:mm:ssZ), such as"
                            + " 2020-12-31 or 2020-12-31T23:59:59Z. Timezone offsets are not accepted.")
    private String until;

    @UriParam(description = "The setSpec of the set to harvest, for set-based selective harvesting. Not sent with the"
                            + " Identify, ListMetadataFormats and ListSets verbs.")
    private String set;

    @UriParam(description = "The OAI-PMH verb (request type): ListRecords, ListIdentifiers, GetRecord, Identify,"
                            + " ListMetadataFormats or ListSets.",
              defaultValue = "ListRecords",
              enums = "ListRecords,ListIdentifiers,GetRecord,Identify,ListMetadataFormats,ListSets")
    private String verb = "ListRecords";

    @UriParam(description = "The metadataPrefix argument: the metadata format of the returned records, such as oai_dc."
                            + " Used by the ListRecords, ListIdentifiers and GetRecord verbs; not sent with the"
                            + " Identify, ListMetadataFormats and ListSets verbs.",
              defaultValue = "oai_dc")
    private String metadataPrefix = "oai_dc";

    @UriParam(label = "security", description = "Causes the defined url to make an https request")
    private boolean ssl;

    @UriParam(label = "security", description = "Ignore SSL certificate warnings", security = "insecure:ssl")
    private boolean ignoreSSLWarnings;

    @UriParam(description = "The unique identifier of the item to request. Used by GetRecord (required) and"
                            + " ListMetadataFormats (optional). Not sent with Identify, ListRecords, ListIdentifiers or ListSets.")
    private String identifier;

    @UriParam(label = "producer",
              description = "Whether to make only one request and return its response, with the resumption token for"
                            + " the next page in the CamelOaiPmhResumptionToken header when more data is available."
                            + " Otherwise the producer follows the resumption tokens and returns the responses of all"
                            + " the pages.")
    private boolean onlyFirst;

    @UriParam(label = "advanced",
              description = "Custom HTTP headers to send with each request to the OAI-PMH repository, "
                            + "for example for Authorization or Accept-Language.",
              javaType = "java.util.Map<java.lang.String, java.lang.String>",
              prefix = "httpHeader.", multiValue = true)
    private Map<String, String> httpHeaders;

    private Map<String, Object> queryParameters;

    public OAIPMHEndpoint(String uri, String remaining, OAIPMHComponent component) {
        super(uri, component);
        this.baseUrl = remaining;
    }

    @Override
    public String getServiceUrl() {
        return baseUrl;
    }

    @Override
    public String getServiceProtocol() {
        return "oai-pmh";
    }

    @Override
    public boolean isLenientProperties() {
        return true;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        validateParameters();

        // Collect httpHeader.* lenient params into the httpHeaders map so they become HTTP headers,
        // not URL query parameters. This handles the URI-string form: ?httpHeader.Authorization=token
        if (queryParameters != null) {
            Map<String, String> fromUri = new HashMap<>();
            queryParameters.entrySet().removeIf(entry -> {
                if (entry.getKey().startsWith("httpHeader.")) {
                    fromUri.put(entry.getKey().substring("httpHeader.".length()), String.valueOf(entry.getValue()));
                    return true;
                }
                return false;
            });
            if (!fromUri.isEmpty()) {
                if (httpHeaders == null) {
                    httpHeaders = fromUri;
                } else {
                    fromUri.putAll(httpHeaders);
                    httpHeaders = fromUri;
                }
            }
        }

        // build uri from parameters
        String prefix = "";
        if (!baseUrl.startsWith("http:") && !baseUrl.startsWith("https:")) {
            prefix = isSsl() ? "https://" : "http://";
        }
        this.url = URI.create(prefix + baseUrl);
        // append extra parameters
        if (queryParameters != null && !queryParameters.isEmpty()) {
            Map<String, Object> parameters = URISupport.parseParameters(url);
            parameters.putAll(queryParameters);
            this.url = URISupport.createRemainingURI(url, parameters);
        }
    }

    @Override
    public Producer createProducer() throws Exception {
        return new OAIPMHProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        OAIPMHConsumer consumer = new OAIPMHConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    private void validateParameters() {
        // From and until parameters in OAI-PMH format: YYYY-MM-DD or YYYY-MM-DDThh:mm:ssZ
        if (!isValidOaiPmhDate(from)) {
            throw new IllegalArgumentException(
                    "Invalid 'from' date format: " + from
                                               + ". Must be YYYY-MM-DD or YYYY-MM-DDThh:mm:ssZ");
        }
        if (!isValidOaiPmhDate(until)) {
            throw new IllegalArgumentException(
                    "Invalid 'until' date format: " + until
                                               + ". Must be YYYY-MM-DD or YYYY-MM-DDThh:mm:ssZ");
        }
        // Validate verb against the OAIPMHVerb enum
        try {
            OAIPMHVerb.valueOf(verb);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "Invalid 'verb' option: " + verb
                                               + ". Must be one of: "
                                               + Arrays.stream(OAIPMHVerb.values()).map(Enum::name)
                                                       .collect(Collectors.joining(", ")));
        }
    }

    /**
     * Validates a date string for OAI-PMH compliance.
     *
     * @param  date the date string to validate
     * @return      true if the date is valid, false otherwise
     */
    public static boolean isValidOaiPmhDate(String date) {
        if (date == null) {
            return true;
        }
        if (!OAI_PMH_DATE_PATTERN.matcher(date).matches()) {
            return false;
        }
        try {
            if (date.length() == 10) {
                LocalDate.parse(date);
            } else {
                LocalDateTime.parse(date, OAI_PMH_DATETIME_FORMATTER);
            }
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    public Map<String, Object> getQueryParameters() {
        return queryParameters;
    }

    public void setQueryParameters(Map<String, Object> queryParameters) {
        this.queryParameters = queryParameters;
    }

    public boolean isIgnoreSSLWarnings() {
        return ignoreSSLWarnings;
    }

    /**
     * Ignore SSL certificate warnings
     */
    public void setIgnoreSSLWarnings(boolean ignoreSSLWarnings) {
        this.ignoreSSLWarnings = ignoreSSLWarnings;
    }

    public boolean isSsl() {
        return ssl;
    }

    /**
     * Causes the defined url to make an https request
     */
    public void setSsl(boolean ssl) {
        this.ssl = ssl;
    }

    public String getFrom() {
        return from;
    }

    /**
     * The lower bound (from argument) for datestamp-based selective harvesting, as a UTC date (YYYY-MM-DD) or date-time
     * without milliseconds (YYYY-MM-DDThh:mm:ssZ), such as 2020-01-31 or 2020-01-31T00:00:00Z. Timezone offsets are not
     * accepted.
     */
    public void setFrom(String from) {
        this.from = from;
    }

    public String getUntil() {
        return until;
    }

    /**
     * The upper bound (until argument) for datestamp-based selective harvesting, as a UTC date (YYYY-MM-DD) or
     * date-time without milliseconds (YYYY-MM-DDThh:mm:ssZ), such as 2020-12-31 or 2020-12-31T23:59:59Z. Timezone
     * offsets are not accepted.
     */
    public void setUntil(String until) {
        this.until = until;
    }

    public String getSet() {
        return set;
    }

    /**
     * The setSpec of the set to harvest, for set-based selective harvesting. Not sent with the Identify,
     * ListMetadataFormats and ListSets verbs.
     */
    public void setSet(String set) {
        this.set = set;
    }

    public String getVerb() {
        return verb;
    }

    /**
     * The OAI-PMH verb (request type): ListRecords, ListIdentifiers, GetRecord, Identify, ListMetadataFormats or
     * ListSets.
     */
    public void setVerb(String verb) {
        this.verb = verb;
    }

    public String getMetadataPrefix() {
        return metadataPrefix;
    }

    /**
     * The metadataPrefix argument: the metadata format of the returned records, such as oai_dc. Used by the
     * ListRecords, ListIdentifiers and GetRecord verbs; not sent with the Identify, ListMetadataFormats and ListSets
     * verbs.
     */
    public void setMetadataPrefix(String metadataPrefix) {
        this.metadataPrefix = metadataPrefix;
    }

    public URI getUrl() {
        return this.url;
    }

    public String getIdentifier() {
        return identifier;
    }

    /**
     * The unique identifier of the item to request. Used by GetRecord (required) and ListMetadataFormats (optional).
     * Not sent with Identify, ListRecords, ListIdentifiers or ListSets.
     */
    public void setIdentifier(String identifier) {
        this.identifier = identifier;
    }

    public boolean isOnlyFirst() {
        return onlyFirst;
    }

    /**
     * Whether to make only one request and return its response, with the resumption token for the next page in the
     * CamelOaiPmhResumptionToken header when more data is available. Otherwise the producer follows the resumption
     * tokens and returns the responses of all the pages.
     */
    public void setOnlyFirst(boolean onlyFist) {
        this.onlyFirst = onlyFist;
    }

    public Map<String, String> getHttpHeaders() {
        return httpHeaders;
    }

    /**
     * Custom HTTP headers to send with each request to the OAI-PMH repository, for example for Authorization or
     * Accept-Language.
     */
    public void setHttpHeaders(Map<String, String> httpHeaders) {
        this.httpHeaders = httpHeaders;
    }

}
