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
package org.apache.camel.oaipmh.component.model;

import org.apache.camel.spi.Metadata;

public final class OAIPMHConstants {

    /**
     * The resumption token for the next page, set on the result when onlyFirst is enabled and the repository has more
     * data. Set it on the incoming message to continue a harvest from that token.
     */
    @Metadata(label = "producer", description = "The resumption token for the next page, set on the result when onlyFirst is"
                                                + " enabled and the repository has more data. Set it on the incoming message to"
                                                + " continue a harvest from that token.",
              javaType = "String")
    public static final String RESUMPTION_TOKEN = "CamelOaiPmhResumptionToken";

    /**
     * The base URL of the OAI-PMH repository to send the request to, overriding the endpoint URL.
     */
    @Metadata(label = "producer",
              description = "The base URL of the OAI-PMH repository to send the request to, overriding the endpoint URL.",
              javaType = "String")
    public static final String URL = "CamelOaiPmhUrl";

    /**
     * The base URL of the OAI-PMH repository to send the request to, overriding the endpoint URL and CamelOaiPmhUrl
     * when both are set.
     */
    @Metadata(label = "producer",
              description = "The base URL of the OAI-PMH repository to send the request to, overriding the endpoint"
                            + " URL and CamelOaiPmhUrl when both are set.",
              javaType = "String")
    public static final String ENDPOINT_URL = "CamelOaiPmhEndpointUrl";

    /**
     * The OAI-PMH verb (request type): ListRecords, ListIdentifiers, GetRecord, Identify, ListMetadataFormats or
     * ListSets.
     */
    @Metadata(label = "producer",
              description = "The OAI-PMH verb (request type): ListRecords, ListIdentifiers, GetRecord, Identify,"
                            + " ListMetadataFormats or ListSets.",
              javaType = "String", enums = "ListRecords,ListIdentifiers,GetRecord,Identify,ListMetadataFormats,ListSets")
    public static final String VERB = "CamelOaiPmhVerb";

    /**
     * The metadataPrefix argument: the metadata format of the returned records, such as oai_dc.
     */
    @Metadata(label = "producer",
              description = "The metadataPrefix argument: the metadata format of the returned records, such as oai_dc.",
              javaType = "String")
    public static final String METADATA_PREFIX = "CamelOaiPmhMetadataPrefix";

    /**
     * Whether to make only one request and return its response, with the resumption token for the next page in the
     * CamelOaiPmhResumptionToken header when more data is available.
     */
    @Metadata(label = "producer",
              description = "Whether to make only one request and return its response, with the resumption token for"
                            + " the next page in the CamelOaiPmhResumptionToken header when more data is available.",
              javaType = "Boolean")
    public static final String ONLY_FIRST = "CamelOaiPmhOnlyFirst";

    /**
     * The upper bound (until argument) for datestamp-based selective harvesting, as a UTC date and time such as
     * 2020-12-31T23:59:59Z or a date such as 2020-12-31. Timezone offsets are not accepted.
     */
    @Metadata(label = "producer",
              description = "The upper bound (until argument) for datestamp-based selective harvesting, as a UTC date"
                            + " and time such as 2020-12-31T23:59:59Z or a date such as 2020-12-31."
                            + " Timezone offsets are not accepted.",
              javaType = "String")
    public static final String UNTIL = "CamelOaiPmhUntil";

    /**
     * The lower bound (from argument) for datestamp-based selective harvesting, as a UTC date and time such as
     * 2020-01-31T00:00:00Z or a date such as 2020-01-31. Timezone offsets are not accepted.
     */
    @Metadata(label = "producer",
              description = "The lower bound (from argument) for datestamp-based selective harvesting, as a UTC date"
                            + " and time such as 2020-01-31T00:00:00Z or a date such as 2020-01-31."
                            + " Timezone offsets are not accepted.",
              javaType = "String")
    public static final String FROM = "CamelOaiPmhFrom";

    /**
     * The setSpec of the set to harvest, for set-based selective harvesting.
     */
    @Metadata(label = "producer", description = "The setSpec of the set to harvest, for set-based selective harvesting.",
              javaType = "String")
    public static final String SET = "CamelOaiPmhSet";

    /**
     * The unique identifier of the item to request. Used by GetRecord (required) and ListMetadataFormats (optional).
     */
    @Metadata(label = "producer",
              description = "The unique identifier of the item to request. Used by GetRecord (required) and ListMetadataFormats (optional).",
              javaType = "String")
    public static final String IDENTIFIER = "CamelOaiPmhIdentifier";

    /**
     * Custom HTTP headers to send with the request, replacing the httpHeader.* headers of the endpoint.
     */
    @Metadata(label = "producer",
              description = "Custom HTTP headers to send with the request, replacing the httpHeader.* headers of the endpoint.",
              javaType = "java.util.Map<java.lang.String, java.lang.String>")
    public static final String HTTP_HEADERS = "CamelOaiPmhHttpHeaders";

    private OAIPMHConstants() {
    }

}
