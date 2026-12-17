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

import org.apache.camel.http.base.cookie.CookieHandler;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.support.jsse.SSLContextParameters;

@UriParams
public class ODataConfiguration {

    @UriParam(label = "producer", defaultValue = "READ_SET",
              description = "The OData operation to perform: READ_SET reads a collection of entities (GET), READ_ENTRY reads one"
                            + " entity (GET), CREATE creates an entity from the message body (POST), UPDATE changes the properties"
                            + " of an entity that are in the message body (PATCH) and DELETE deletes an entity (DELETE)."
                            + " READ_ENTRY, UPDATE and DELETE take the key of the entity from the CamelODataKey header."
                            + " The CamelODataOperation header overrides this option.")
    private ODataOperation operation = ODataOperation.READ_SET;

    @UriParam(label = "producer",
              description = "The $filter query option: an expression that selects the entities to return, such as"
                            + " Name eq 'Laptop'. The CamelODataFilter header overrides this option.")
    private String filter;

    @UriParam(label = "producer",
              description = "The $select query option: a comma-separated list of the properties to return, such as ID,Name."
                            + " The CamelODataSelect header overrides this option.")
    private String select;

    @UriParam(label = "producer",
              description = "The $expand query option: a comma-separated list of the navigation properties whose related"
                            + " entities to include in the response, such as Category. The CamelODataExpand header overrides"
                            + " this option.")
    private String expand;

    @UriParam(label = "producer",
              description = "The $orderby query option: a comma-separated list of the properties to sort by, each optionally"
                            + " followed by asc or desc, such as Name desc. The CamelODataOrderBy header overrides this option.")
    private String orderBy;

    @UriParam(label = "producer",
              description = "The $top query option: the maximum number of entities to return. The CamelODataTop header"
                            + " overrides this option.")
    private Integer top;

    @UriParam(label = "producer",
              description = "The $skip query option: the number of entities to skip before the first one returned."
                            + " The CamelODataSkip header overrides this option.")
    private Integer skip;

    @UriParam(label = "producer",
              description = "Whether to send the $count query option, which asks the service to return the total number of"
                            + " matching entities (true) or not (false). The component sets the returned count in the"
                            + " CamelODataCount header. When not set, $count is not sent. The CamelODataIncludeCount header"
                            + " overrides this option.")
    private Boolean count;

    @UriParam(label = "security", description = "Authentication method to use (e.g., Basic, Bearer)")
    private String authMethod;

    @UriParam(label = "security", description = "Username for Basic authentication")
    private String authUsername;

    @UriParam(label = "security", security = "secret", description = "Password for Basic authentication")
    private String authPassword;

    @UriParam(label = "security", security = "secret", description = "Bearer token for Bearer authentication")
    private String authBearerToken;

    @UriParam(label = "security",
              description = "The SSL/TLS configuration (SSLContextParameters) of the connections to the OData"
                            + " service, passed to the Camel HTTP endpoint that sends the requests.")
    private SSLContextParameters sslContextParameters;

    @UriParam(label = "producer,advanced",
              description = "To use a custom CookieHandler for the HTTP session cookies of the OData service. By default each"
                            + " producer keeps the cookies of every exchange it sends. With"
                            + " org.apache.camel.http.base.cookie.ExchangeCookieHandler the cookies belong to the exchange,"
                            + " so a CSRF token fetched through one OData endpoint can be sent with a write through another.")
    private CookieHandler cookieHandler;

    public ODataOperation getOperation() {
        return operation;
    }

    /**
     * The OData operation to perform: READ_SET reads a collection of entities (GET), READ_ENTRY reads one entity (GET),
     * CREATE creates an entity from the message body (POST), UPDATE changes the properties of an entity that are in the
     * message body (PATCH) and DELETE deletes an entity (DELETE). READ_ENTRY, UPDATE and DELETE take the key of the
     * entity from the CamelODataKey header. The CamelODataOperation header overrides this option.
     */
    public void setOperation(ODataOperation operation) {
        this.operation = operation;
    }

    public String getFilter() {
        return filter;
    }

    /**
     * The $filter query option: an expression that selects the entities to return, such as Name eq 'Laptop'. The
     * CamelODataFilter header overrides this option.
     */
    public void setFilter(String filter) {
        this.filter = filter;
    }

    public String getSelect() {
        return select;
    }

    /**
     * The $select query option: a comma-separated list of the properties to return, such as ID,Name. The
     * CamelODataSelect header overrides this option.
     */
    public void setSelect(String select) {
        this.select = select;
    }

    public String getExpand() {
        return expand;
    }

    /**
     * The $expand query option: a comma-separated list of the navigation properties whose related entities to include
     * in the response, such as Category. The CamelODataExpand header overrides this option.
     */
    public void setExpand(String expand) {
        this.expand = expand;
    }

    public String getOrderBy() {
        return orderBy;
    }

    /**
     * The $orderby query option: a comma-separated list of the properties to sort by, each optionally followed by asc
     * or desc, such as Name desc. The CamelODataOrderBy header overrides this option.
     */
    public void setOrderBy(String orderBy) {
        this.orderBy = orderBy;
    }

    public Integer getTop() {
        return top;
    }

    /**
     * The $top query option: the maximum number of entities to return. The CamelODataTop header overrides this option.
     */
    public void setTop(Integer top) {
        this.top = top;
    }

    public Integer getSkip() {
        return skip;
    }

    /**
     * The $skip query option: the number of entities to skip before the first one returned. The CamelODataSkip header
     * overrides this option.
     */
    public void setSkip(Integer skip) {
        this.skip = skip;
    }

    public Boolean getCount() {
        return count;
    }

    /**
     * Whether to send the $count query option, which asks the service to return the total number of matching entities
     * (true) or not (false). The component sets the returned count in the CamelODataCount header. When not set, $count
     * is not sent. The CamelODataIncludeCount header overrides this option.
     */
    public void setCount(Boolean count) {
        this.count = count;
    }

    public String getAuthMethod() {
        return authMethod;
    }

    /**
     * Authentication method to use (e.g., Basic, Bearer)
     */
    public void setAuthMethod(String authMethod) {
        this.authMethod = authMethod;
    }

    public String getAuthUsername() {
        return authUsername;
    }

    /**
     * Username for Basic authentication
     */
    public void setAuthUsername(String authUsername) {
        this.authUsername = authUsername;
    }

    public String getAuthPassword() {
        return authPassword;
    }

    /**
     * Password for Basic authentication
     */
    public void setAuthPassword(String authPassword) {
        this.authPassword = authPassword;
    }

    public String getAuthBearerToken() {
        return authBearerToken;
    }

    /**
     * Bearer token for Bearer authentication
     */
    public void setAuthBearerToken(String authBearerToken) {
        this.authBearerToken = authBearerToken;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * The SSL/TLS configuration (SSLContextParameters) of the connections to the OData service, passed to the Camel
     * HTTP endpoint that sends the requests.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public CookieHandler getCookieHandler() {
        return cookieHandler;
    }

    /**
     * To use a custom CookieHandler for the HTTP session cookies of the OData service. By default each producer keeps
     * the cookies of every exchange it sends. With org.apache.camel.http.base.cookie.ExchangeCookieHandler the cookies
     * belong to the exchange, so a CSRF token fetched through one OData endpoint can be sent with a write through
     * another.
     */
    public void setCookieHandler(CookieHandler cookieHandler) {
        this.cookieHandler = cookieHandler;
    }
}
