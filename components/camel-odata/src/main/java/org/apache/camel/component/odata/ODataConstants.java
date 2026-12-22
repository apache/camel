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

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class ODataConstants {

    /**
     * The OData operation to perform, overriding the operation option.
     */
    @Metadata(description = "The OData operation to perform, overriding the operation option.",
              javaType = "org.apache.camel.component.odata.ODataOperation")
    public static final String OPERATION = "CamelODataOperation";

    /**
     * The key of the entity for READ_ENTRY, UPDATE and DELETE, appended to the endpoint URI in parentheses, such as 101
     * or 'ABC-123'. The value is used as it is, so a string key needs its quotes; only a ? or # in it is
     * percent-encoded.
     */
    @Metadata(description = "The key of the entity for READ_ENTRY, UPDATE and DELETE, appended to the endpoint URI in"
                            + " parentheses, such as 101 or 'ABC-123'. The value is used as it is, so a string key needs its"
                            + " quotes; only a ? or # in it is percent-encoded.",
              javaType = "String")
    public static final String KEY = "CamelODataKey";

    /**
     * The ETag of the entity. When set, it is sent in the If-Match request header, so that the service applies the
     * request only if the entity still has this ETag. After the call, the ETag of the response, from its ETag header or
     * its odata.etag control information.
     */
    @Metadata(description = "The ETag of the entity. When set, it is sent in the If-Match request header, so that the service"
                            + " applies the request only if the entity still has this ETag. After the call, the ETag of the"
                            + " response, from its ETag header or its odata.etag control information.",
              javaType = "String")
    public static final String ETAG = "CamelODataETag";

    /**
     * The URL of the next page of results, from the odata.nextLink control information of the response.
     */
    @Metadata(description = "The URL of the next page of results, from the odata.nextLink control information of the response.",
              javaType = "String")
    public static final String NEXT_LINK = "CamelODataNextLink";

    /**
     * Whether to send the $count query option, overriding the count option.
     */
    @Metadata(description = "Whether to send the $count query option, overriding the count option.",
              javaType = "Boolean")
    public static final String INCLUDE_COUNT = "CamelODataIncludeCount";

    /**
     * The total number of matching entities, from the odata.count control information of the response.
     */
    @Metadata(description = "The total number of matching entities, from the odata.count control information of the response.",
              javaType = "Long")
    public static final String COUNT = "CamelODataCount";

    /**
     * The $filter query option, overriding the filter option.
     */
    @Metadata(description = "The $filter query option, overriding the filter option.",
              javaType = "String")
    public static final String FILTER = "CamelODataFilter";

    /**
     * The $select query option, overriding the select option.
     */
    @Metadata(description = "The $select query option, overriding the select option.",
              javaType = "String")
    public static final String SELECT = "CamelODataSelect";

    /**
     * The $expand query option, overriding the expand option.
     */
    @Metadata(description = "The $expand query option, overriding the expand option.",
              javaType = "String")
    public static final String EXPAND = "CamelODataExpand";

    /**
     * The $orderby query option, overriding the orderBy option.
     */
    @Metadata(description = "The $orderby query option, overriding the orderBy option.",
              javaType = "String")
    public static final String ORDER_BY = "CamelODataOrderBy";

    /**
     * The $top query option, overriding the top option.
     */
    @Metadata(description = "The $top query option, overriding the top option.",
              javaType = "Integer")
    public static final String TOP = "CamelODataTop";

    /**
     * The $skip query option, overriding the skip option.
     */
    @Metadata(description = "The $skip query option, overriding the skip option.",
              javaType = "Integer")
    public static final String SKIP = "CamelODataSkip";

    /**
     * The Authorization header of the HTTP request to the OData service. When it is set, it is sent as it is and takes
     * precedence over the authentication configured on the endpoint (authMethod, authBearerToken).
     */
    @Metadata(label = "producer",
              description = "The Authorization header of the HTTP request to the OData service. When it is set, it is sent"
                            + " as it is and takes precedence over the authentication configured on the endpoint"
                            + " (authMethod, authBearerToken).",
              javaType = "String")
    public static final String AUTHORIZATION = "Authorization";

    /**
     * The HTTP status code of the response of the OData service.
     */
    @Metadata(label = "producer", description = "The HTTP status code of the response of the OData service.",
              javaType = "Integer")
    public static final String HTTP_RESPONSE_CODE = Exchange.HTTP_RESPONSE_CODE;

    private ODataConstants() {
    }
}
