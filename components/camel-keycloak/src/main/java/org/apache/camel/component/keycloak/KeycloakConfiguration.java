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
package org.apache.camel.component.keycloak;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.keycloak.admin.client.Keycloak;

@UriParams
public class KeycloakConfiguration implements Cloneable {

    @UriPath(description = "A name of your choice that identifies the endpoint. It is not sent to Keycloak.")
    @Metadata(required = true)
    private String label;

    @UriParam(description = "An existing Keycloak admin client (org.keycloak.admin.client.Keycloak) to use. When set, the"
                            + " endpoint does not build its own admin client from serverUrl, authRealm and the credentials,"
                            + " and does not close it when it stops. revokeAccessToken, revokeRefreshToken, introspectToken"
                            + " and evaluatePermission still call serverUrl with clientId and clientSecret.")
    @Metadata(autowired = true)
    private Keycloak keycloakClient;

    @UriParam(description = "The base URL of the Keycloak server, for example http://localhost:8080. Required unless"
                            + " keycloakClient is set.")
    private String serverUrl;

    @UriParam(description = "The realm the consumer reads events from, and the realm the admin client signs in to unless"
                            + " authRealm is set. Most producer operations take the realm from the CamelKeycloakRealmName"
                            + " header instead: revokeAccessToken, revokeRefreshToken and introspectToken use this option"
                            + " when the header is not set, and evaluatePermission always uses it.",
              defaultValue = "master")
    private String realm = "master";

    @UriParam(description = "The realm the admin client signs in to. If not set, the realm option is used. Set it to sign in"
                            + " to one realm, such as master, and manage another.",
              defaultValue = "master")
    private String authRealm;

    @UriParam(description = "The client ID to authenticate with. With clientSecret, the admin client signs in with the client"
                            + " credentials grant, when neither accessToken nor username and password are set."
                            + " revokeAccessToken, revokeRefreshToken, introspectToken and evaluatePermission always"
                            + " authenticate with clientId and clientSecret.")
    private String clientId;

    @UriParam(description = "The secret of the client set in clientId.", security = "secret")
    private String clientSecret;

    @UriParam(description = "The username the admin client signs in with, together with password, through the admin-cli client"
                            + " (password grant), when accessToken is not set. evaluatePermission also uses username and"
                            + " password when the CamelKeycloakAccessToken header is not set.",
              security = "secret")
    private String username;

    @UriParam(description = "The password of the user set in username.", security = "secret")
    private String password;

    @UriParam(description = "An access token the admin client sends as the Bearer token of its requests, instead of signing in"
                            + " with username and password or with the client credentials. It is used as is and not"
                            + " refreshed, so the calls fail once it expires.",
              security = "secret")
    private String accessToken;

    @UriParam(description = "The operation to perform. You can configure a default operation on the component level, or the"
                            + " operation as part of the endpoint. With allowOperationHeader enabled, a message header with"
                            + " the key CamelKeycloakOperation overrides it.")
    private KeycloakOperations operation;

    @UriParam(label = "producer,security", defaultValue = "false", security = "insecure:dev", insecureValue = "true",
              description = "Whether the CamelKeycloakOperation header may override the configured operation."
                            + " Disabled by default: the operation decides what the endpoint does with its admin client,"
                            + " from reading a user to deleting a realm, so a message that can set the header can run any"
                            + " operation that the credentials of the endpoint allow. Enable it only on routes whose input"
                            + " is trusted.")
    private boolean allowOperationHeader;

    @UriParam(description = "Whether the create and update operations take the Keycloak representation to send, such as a"
                            + " UserRepresentation for createUser, from the message body; a Map or JSON text of it is"
                            + " converted. Otherwise they build it from headers, and the operations that need a full"
                            + " representation, such as updateRealm and createResource, fail.")
    private boolean pojoRequest;

    @UriParam(description = "The type of events the consumer reads: events, for user events such as LOGIN, or admin-events,"
                            + " for the changes made through the Admin API or the Admin Console.",
              defaultValue = "events")
    private String eventType = "events";

    @UriParam(description = "The number of events the first poll retrieves, and the page size of the later polls,"
                            + " which read every event since the previous poll",
              defaultValue = "100")
    private int maxResults = 100;

    @UriParam(description = "The index of the first event each poll reads. Keycloak returns the newest events first, so a"
                            + " value above 0 leaves out that many of the newest events.",
              defaultValue = "0")
    private int first = 0;

    // Consumer filter options - common to both events and admin events
    @UriParam(description = "Only the user events of the client with this client ID. Used with eventType=events.")
    private String client;

    @UriParam(description = "Only the user events of the user with this user ID. Used with eventType=events.")
    private String user;

    @UriParam(description = "Only the events from this date on: a date in the yyyy-MM-dd format, or, with a Keycloak server"
                            + " version that supports it, a time in milliseconds since the epoch. Used with both event"
                            + " types.")
    private String dateFrom;

    @UriParam(description = "Only the events up to this date, inclusive, in the same formats as dateFrom. Used with both"
                            + " event types.")
    private String dateTo;

    @UriParam(description = "Only the user events from this IP address. Used with eventType=events.")
    private String ipAddress;

    // Consumer filter options - specific to regular events
    @UriParam(description = "Only the user events of these types, as a comma-separated list such as LOGIN,LOGOUT. Used with"
                            + " eventType=events.")
    private String types;

    // Consumer filter options - specific to admin events
    @UriParam(description = "Only the admin events of these operation types, as a comma-separated list of CREATE, UPDATE,"
                            + " DELETE and ACTION. Used with eventType=admin-events.")
    private String operationTypes;

    @UriParam(description = "Only the admin events made by a caller signed in to the realm with this ID (the realm ID, which"
                            + " can differ from the realm name). Used with eventType=admin-events.")
    private String authRealmFilter;

    @UriParam(description = "Only the admin events made through the client with this ID (the internal ID of the client, not"
                            + " its client ID). Used with eventType=admin-events.")
    private String authClient;

    @UriParam(description = "Only the admin events made by the user with this user ID. Used with eventType=admin-events.")
    private String authUser;

    @UriParam(description = "Only the admin events made from this IP address. Used with eventType=admin-events.")
    private String authIpAddress;

    @UriParam(description = "Only the admin events on this resource path, such as users/*, where * matches any characters."
                            + " Used with eventType=admin-events.")
    private String resourcePath;

    // Token introspection configuration options
    @UriParam(description = "Deprecated: not used by this endpoint. No operation of the endpoint validates tokens,"
                            + " and introspectToken always calls the token introspection endpoint of Keycloak."
                            + " Token introspection for routes is set on KeycloakSecurityPolicy.",
              defaultValue = "false")
    @Metadata(deprecationNote = "Not used by this endpoint; use KeycloakSecurityPolicy instead.")
    @Deprecated(since = "4.25")
    private boolean useTokenIntrospection = false;

    @UriParam(description = "Deprecated: not used; introspectToken does not cache its results."
                            + " Caching of introspection results is set on KeycloakSecurityPolicy.",
              defaultValue = "true")
    @Metadata(deprecationNote = "Not used: introspectToken does not cache. Configure caching on KeycloakSecurityPolicy.")
    @Deprecated(since = "4.25")
    private boolean introspectionCacheEnabled = true;

    @UriParam(description = "Deprecated: not used; introspectToken does not cache its results."
                            + " The TTL in seconds for the introspection cache is set on KeycloakSecurityPolicy.",
              defaultValue = "60")
    @Metadata(deprecationNote = "Not used: introspectToken does not cache. Configure caching on KeycloakSecurityPolicy.")
    @Deprecated(since = "4.25")
    private long introspectionCacheTtl = 60;

    public String getLabel() {
        return label;
    }

    /**
     * A name of your choice that identifies the endpoint. It is not sent to Keycloak.
     */
    public void setLabel(String label) {
        this.label = label;
    }

    public Keycloak getKeycloakClient() {
        return keycloakClient;
    }

    /**
     * An existing Keycloak admin client (org.keycloak.admin.client.Keycloak) to use. When set, the endpoint does not
     * build its own admin client from serverUrl, authRealm and the credentials, and does not close it when it stops.
     * revokeAccessToken, revokeRefreshToken, introspectToken and evaluatePermission still call serverUrl with clientId
     * and clientSecret.
     */
    public void setKeycloakClient(Keycloak keycloakClient) {
        this.keycloakClient = keycloakClient;
    }

    public String getServerUrl() {
        return serverUrl;
    }

    /**
     * The base URL of the Keycloak server, for example http://localhost:8080. Required unless keycloakClient is set.
     */
    public void setServerUrl(String serverUrl) {
        this.serverUrl = serverUrl;
    }

    public String getRealm() {
        return realm;
    }

    /**
     * The realm the consumer reads events from, and the realm the admin client signs in to unless authRealm is set.
     * Most producer operations take the realm from the CamelKeycloakRealmName header instead: revokeAccessToken,
     * revokeRefreshToken and introspectToken use this option when the header is not set, and evaluatePermission always
     * uses it.
     */
    public void setRealm(String realm) {
        this.realm = realm;
    }

    public String getAuthRealm() {
        return authRealm;
    }

    /**
     * The realm the admin client signs in to. If not set, the realm option is used. Set it to sign in to one realm,
     * such as master, and manage another.
     */
    public void setAuthRealm(String authRealm) {
        this.authRealm = authRealm;
    }

    public String getClientId() {
        return clientId;
    }

    /**
     * The client ID to authenticate with. With clientSecret, the admin client signs in with the client credentials
     * grant, when neither accessToken nor username and password are set. revokeAccessToken, revokeRefreshToken,
     * introspectToken and evaluatePermission always authenticate with clientId and clientSecret.
     */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public String getClientSecret() {
        return clientSecret;
    }

    /**
     * The secret of the client set in clientId.
     */
    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    public String getUsername() {
        return username;
    }

    /**
     * The username the admin client signs in with, together with password, through the admin-cli client (password
     * grant), when accessToken is not set. evaluatePermission also uses username and password when the
     * CamelKeycloakAccessToken header is not set.
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password of the user set in username.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getAccessToken() {
        return accessToken;
    }

    /**
     * An access token the admin client sends as the Bearer token of its requests, instead of signing in with username
     * and password or with the client credentials. It is used as is and not refreshed, so the calls fail once it
     * expires.
     */
    public void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    public KeycloakOperations getOperation() {
        return operation;
    }

    /**
     * The operation to perform. You can configure a default operation on the component level, or the operation as part
     * of the endpoint. With allowOperationHeader enabled, a message header with the key CamelKeycloakOperation
     * overrides it.
     */
    public void setOperation(KeycloakOperations operation) {
        this.operation = operation;
    }

    public boolean isAllowOperationHeader() {
        return allowOperationHeader;
    }

    /**
     * Whether the CamelKeycloakOperation header may override the configured operation. Disabled by default: the
     * operation decides what the endpoint does with its admin client, from reading a user to deleting a realm, so a
     * message that can set the header can run any operation that the credentials of the endpoint allow. Enable it only
     * on routes whose input is trusted.
     */
    public void setAllowOperationHeader(boolean allowOperationHeader) {
        this.allowOperationHeader = allowOperationHeader;
    }

    public boolean isPojoRequest() {
        return pojoRequest;
    }

    /**
     * Whether the create and update operations take the Keycloak representation to send, such as a UserRepresentation
     * for createUser, from the message body; a Map or JSON text of it is converted. Otherwise they build it from
     * headers, and the operations that need a full representation, such as updateRealm and createResource, fail.
     */
    public void setPojoRequest(boolean pojoRequest) {
        this.pojoRequest = pojoRequest;
    }

    public String getEventType() {
        return eventType;
    }

    /**
     * The type of events the consumer reads: events, for user events such as LOGIN, or admin-events, for the changes
     * made through the Admin API or the Admin Console.
     */
    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public int getMaxResults() {
        return maxResults;
    }

    /**
     * The number of events the first poll retrieves, and the page size of the later polls, which read every event since
     * the previous poll
     */
    public void setMaxResults(int maxResults) {
        this.maxResults = maxResults;
    }

    public int getFirst() {
        return first;
    }

    /**
     * The index of the first event each poll reads. Keycloak returns the newest events first, so a value above 0 leaves
     * out that many of the newest events.
     */
    public void setFirst(int first) {
        this.first = first;
    }

    public String getClient() {
        return client;
    }

    /**
     * Only the user events of the client with this client ID. Used with eventType=events.
     */
    public void setClient(String client) {
        this.client = client;
    }

    public String getUser() {
        return user;
    }

    /**
     * Only the user events of the user with this user ID. Used with eventType=events.
     */
    public void setUser(String user) {
        this.user = user;
    }

    public String getDateFrom() {
        return dateFrom;
    }

    /**
     * Only the events from this date on: a date in the yyyy-MM-dd format, or, with a Keycloak server version that
     * supports it, a time in milliseconds since the epoch. Used with both event types.
     */
    public void setDateFrom(String dateFrom) {
        this.dateFrom = dateFrom;
    }

    public String getDateTo() {
        return dateTo;
    }

    /**
     * Only the events up to this date, inclusive, in the same formats as dateFrom. Used with both event types.
     */
    public void setDateTo(String dateTo) {
        this.dateTo = dateTo;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    /**
     * Only the user events from this IP address. Used with eventType=events.
     */
    public void setIpAddress(String ipAddress) {
        this.ipAddress = ipAddress;
    }

    public String getTypes() {
        return types;
    }

    /**
     * Only the user events of these types, as a comma-separated list such as LOGIN,LOGOUT. Used with eventType=events.
     */
    public void setTypes(String types) {
        this.types = types;
    }

    public String getOperationTypes() {
        return operationTypes;
    }

    /**
     * Only the admin events of these operation types, as a comma-separated list of CREATE, UPDATE, DELETE and ACTION.
     * Used with eventType=admin-events.
     */
    public void setOperationTypes(String operationTypes) {
        this.operationTypes = operationTypes;
    }

    public String getAuthRealmFilter() {
        return authRealmFilter;
    }

    /**
     * Only the admin events made by a caller signed in to the realm with this ID (the realm ID, which can differ from
     * the realm name). Used with eventType=admin-events.
     */
    public void setAuthRealmFilter(String authRealmFilter) {
        this.authRealmFilter = authRealmFilter;
    }

    public String getAuthClient() {
        return authClient;
    }

    /**
     * Only the admin events made through the client with this ID (the internal ID of the client, not its client ID).
     * Used with eventType=admin-events.
     */
    public void setAuthClient(String authClient) {
        this.authClient = authClient;
    }

    public String getAuthUser() {
        return authUser;
    }

    /**
     * Only the admin events made by the user with this user ID. Used with eventType=admin-events.
     */
    public void setAuthUser(String authUser) {
        this.authUser = authUser;
    }

    public String getAuthIpAddress() {
        return authIpAddress;
    }

    /**
     * Only the admin events made from this IP address. Used with eventType=admin-events.
     */
    public void setAuthIpAddress(String authIpAddress) {
        this.authIpAddress = authIpAddress;
    }

    public String getResourcePath() {
        return resourcePath;
    }

    /**
     * Only the admin events on this resource path, such as users/*, where * matches any characters. Used with
     * eventType=admin-events.
     */
    public void setResourcePath(String resourcePath) {
        this.resourcePath = resourcePath;
    }

    @Deprecated(since = "4.25")
    public boolean isUseTokenIntrospection() {
        return useTokenIntrospection;
    }

    /**
     * Deprecated: not used by this endpoint. No operation of the endpoint validates tokens, and introspectToken always
     * calls the token introspection endpoint of Keycloak. Token introspection for routes is set on
     * KeycloakSecurityPolicy.
     */
    @Deprecated(since = "4.25")
    public void setUseTokenIntrospection(boolean useTokenIntrospection) {
        this.useTokenIntrospection = useTokenIntrospection;
    }

    @Deprecated(since = "4.25")
    public boolean isIntrospectionCacheEnabled() {
        return introspectionCacheEnabled;
    }

    /**
     * Deprecated: not used; introspectToken does not cache its results. Caching of introspection results is set on
     * KeycloakSecurityPolicy.
     */
    @Deprecated(since = "4.25")
    public void setIntrospectionCacheEnabled(boolean introspectionCacheEnabled) {
        this.introspectionCacheEnabled = introspectionCacheEnabled;
    }

    @Deprecated(since = "4.25")
    public long getIntrospectionCacheTtl() {
        return introspectionCacheTtl;
    }

    /**
     * Deprecated: not used; introspectToken does not cache its results. The TTL in seconds for the introspection cache
     * is set on KeycloakSecurityPolicy.
     */
    @Deprecated(since = "4.25")
    public void setIntrospectionCacheTtl(long introspectionCacheTtl) {
        this.introspectionCacheTtl = introspectionCacheTtl;
    }

    public KeycloakConfiguration copy() {
        try {
            return (KeycloakConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
