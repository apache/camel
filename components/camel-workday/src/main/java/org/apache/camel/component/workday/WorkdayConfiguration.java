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
package org.apache.camel.component.workday;

import java.net.MalformedURLException;
import java.net.URI;
import java.util.Map;

import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.camel.util.ObjectHelper;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;

@UriParams
public class WorkdayConfiguration {

    // Implemented entities
    public enum Entity {
        report,
        commonAPI
    }

    @UriPath(description = "What the producer reads: report reads a custom report through Workday Report-as-a-Service (RaaS),"
                           + " and commonAPI reads a resource of the Workday REST API (Common API v1).",
             enums = "report,commonAPI")
    @Metadata(required = true)
    private Entity entity;

    @UriPath(description = "The path of what to read. For report, the path of the custom report as /{report owner}/{report name},"
                           + " which is added to https://{host}/ccx/service/customreport2/{tenant}; the endpoint parameters that are"
                           + " not options of this component are added to the report URL as query parameters. For commonAPI, the path of a REST API"
                           + " resource, such as /workers or /workers/{ID} with a 32-character Workday ID, which is added to"
                           + " https://{host}/ccx/api/v1/{tenant}; only the resources the component knows are accepted.")
    @Metadata(required = true)
    private String path;

    @UriParam(label = "security", security = "secret",
              description = "The client ID of the API client that is registered in Workday for the integration. It is sent with the"
                            + " client secret (HTTP Basic authentication) to the OAuth 2.0 token endpoint of the tenant.")
    @Deprecated(since = "4.25")
    @Metadata(deprecationNote = "Use oauthProfile instead")
    private String clientId;

    @UriParam(label = "security", security = "secret",
              description = "The client secret of the API client that is registered in Workday for the integration. It is sent with"
                            + " the client ID (HTTP Basic authentication) to the OAuth 2.0 token endpoint of the tenant.")
    @Deprecated(since = "4.25")
    @Metadata(deprecationNote = "Use oauthProfile instead")
    private String clientSecret;

    @UriParam(label = "security", security = "secret",
              description = "The OAuth 2.0 refresh token that Workday generated for the integration system user. Before each call the"
                            + " component exchanges it for an access token at https://{host}/ccx/oauth2/{tenant}/token.")
    @Deprecated(since = "4.25")
    @Metadata(deprecationNote = "Use oauthProfile instead")
    private String tokenRefresh;

    @UriParam(label = "security",
              description = "The name of a camel-oauth profile that gives the access token of the Workday calls. Its properties"
                            + " are camel.oauth.NAME.*, with grant-type=refresh-token and the token endpoint of the tenant,"
                            + " https://{host}/ccx/oauth2/{tenant}/token. The access token is cached until it expires, and"
                            + " requested again when Workday refuses it (HTTP 401). Requires camel-oauth on the classpath."
                            + " When set, clientId, clientSecret and tokenRefresh are not used.")
    private String oauthProfile;

    @UriParam(label = "common",
              description = "The host name of the Workday API service of the tenant, such as wd2-impl-services1.workday.com, without"
                            + " scheme or path. The component always calls it over HTTPS.")
    @Metadata(required = true)
    private String host;

    @UriParam(label = "common",
              description = "The name of the Workday tenant, which is part of the token, report and REST API URLs.")
    @Metadata(required = true)
    private String tenant;

    @UriParam(label = "common",
              description = "The output format that Report-as-a-Service is asked for, sent as the format query parameter of the"
                            + " report URL. Only used by the report entity.",
              enums = "json",
              defaultValue = "json")
    private String reportFormat = "json";

    @UriParam(label = "advanced",
              description = "The Apache HttpClient connection pool (PoolingHttpClientConnectionManager) that is used for the token"
                            + " requests and the Workday calls. By default each endpoint has its own pool, with the HttpClient"
                            + " defaults of 25 connections in total and 5 per route.")
    private PoolingHttpClientConnectionManager httpConnectionManager;

    private Map<String, Object> parameters;

    public Entity getEntity() {
        return entity;
    }

    /**
     * What the producer reads: report reads a custom report through Workday Report-as-a-Service (RaaS), and commonAPI
     * reads a resource of the Workday REST API (Common API v1).
     */
    public void setEntity(Entity entity) {
        this.entity = entity;
    }

    public String getPath() {
        return path;
    }

    /**
     * The path of what to read. For report, the path of the custom report as /{report owner}/{report name}, which is
     * added to https://{host}/ccx/service/customreport2/{tenant}; the endpoint parameters that are not options of this
     * component are added to the report URL as query parameters. For commonAPI, the path of a REST API resource, such
     * as /workers or /workers/{ID} with a 32-character Workday ID, which is added to
     * https://{host}/ccx/api/v1/{tenant}; only the resources the component knows are accepted.
     */
    public void setPath(String path) {
        this.path = path;
    }

    public String getClientId() {
        return clientId;
    }

    /**
     * The client ID of the API client that is registered in Workday for the integration. It is sent with the client
     * secret (HTTP Basic authentication) to the OAuth 2.0 token endpoint of the tenant.
     */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public String getClientSecret() {
        return clientSecret;
    }

    /**
     * The client secret of the API client that is registered in Workday for the integration. It is sent with the client
     * ID (HTTP Basic authentication) to the OAuth 2.0 token endpoint of the tenant.
     */
    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    public String getTokenRefresh() {
        return tokenRefresh;
    }

    /**
     * The OAuth 2.0 refresh token that Workday generated for the integration system user. Before each call the
     * component exchanges it for an access token at https://{host}/ccx/oauth2/{tenant}/token.
     */
    public void setTokenRefresh(String tokenRefresh) {
        this.tokenRefresh = tokenRefresh;
    }

    public String getOauthProfile() {
        return oauthProfile;
    }

    /**
     * The name of a camel-oauth profile that gives the access token of the Workday calls. Its properties are
     * camel.oauth.NAME.*, with grant-type=refresh-token and the token endpoint of the tenant,
     * https://{host}/ccx/oauth2/{tenant}/token. The access token is cached until it expires, and requested again when
     * Workday refuses it (HTTP 401). Requires camel-oauth on the classpath. When set, clientId, clientSecret and
     * tokenRefresh are not used.
     */
    public void setOauthProfile(String oauthProfile) {
        this.oauthProfile = oauthProfile;
    }

    public String getHost() {
        return host;
    }

    /**
     * The host name of the Workday API service of the tenant, such as wd2-impl-services1.workday.com, without scheme or
     * path. The component always calls it over HTTPS.
     */
    public void setHost(String host) {
        this.host = host;
    }

    public String getTenant() {
        return tenant;
    }

    /**
     * The name of the Workday tenant, which is part of the token, report and REST API URLs.
     */
    public void setTenant(String tenant) {
        this.tenant = tenant;
    }

    public String getReportFormat() {
        return reportFormat;
    }

    /**
     * The output format that Report-as-a-Service is asked for, sent as the format query parameter of the report URL.
     * Only used by the report entity.
     */
    public void setReportFormat(String reportFormat) {
        this.reportFormat = reportFormat;
    }

    public PoolingHttpClientConnectionManager getHttpConnectionManager() {
        return httpConnectionManager;
    }

    /**
     * The Apache HttpClient connection pool (PoolingHttpClientConnectionManager) that is used for the token requests
     * and the Workday calls. By default each endpoint has its own pool, with the HttpClient defaults of 25 connections
     * in total and 5 per route.
     */
    public void setHttpConnectionManager(PoolingHttpClientConnectionManager httpConnectionManager) {
        this.httpConnectionManager = httpConnectionManager;
    }

    public Map<String, Object> getParameters() {
        return parameters;
    }

    public void setParameters(Map<String, Object> parameters) {
        this.parameters = parameters;
    }

    public void parseURI(String remaining, Map<String, Object> parameters) throws Exception {
        String entity;
        String path;
        try {
            URI u = new URI(remaining);
            entity = u.getScheme();
            path = u.getPath();
        } catch (Exception e) {
            throw new MalformedURLException(
                    String.format("An invalid workday remaining uri: '%s' was provided. Error: '%s'", remaining,
                            e.getMessage()));
        }
        ObjectHelper.notNull(entity, "Entity");

        setPath(path);
        setEntity(Entity.valueOf(entity));
        setParameters(parameters);
    }
}
