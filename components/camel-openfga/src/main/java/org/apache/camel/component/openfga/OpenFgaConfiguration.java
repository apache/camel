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
package org.apache.camel.component.openfga;

import java.util.Map;

import dev.openfga.sdk.api.client.OpenFgaClient;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.StateRepository;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.support.jsse.SSLContextParameters;

@UriParams
public class OpenFgaConfiguration implements Cloneable {

    static final String DEFAULT_API_URL = "http://localhost:8080";

    @UriParam(label = "producer,advanced", defaultValue = "false",
              description = "Complete OpenFGA operations from SDK futures rather than blocking a routing thread while waiting for the server. The exchange still waits for the result.")
    private boolean asyncProcessing;

    public boolean isAsyncProcessing() {
        return asyncProcessing;
    }

    /**
     * Complete OpenFGA operations from SDK futures rather than blocking a routing thread while waiting for the server.
     * The exchange still waits for the result.
     */
    public void setAsyncProcessing(boolean asyncProcessing) {
        this.asyncProcessing = asyncProcessing;
    }

    @UriParam(defaultValue = DEFAULT_API_URL,
              description = "The base URL of the OpenFGA HTTP API, without a trailing slash, for example "
                            + "http://openfga:8080. The default is OpenFGA on its standard HTTP port on the local host.")
    private String apiUrl = DEFAULT_API_URL;

    @UriParam(description = "The identifier of the OpenFGA store holding the relationship tuples and the "
                            + "authorization model, as returned by fga store create. The store is the relationship "
                            + "graph that judges the exchange, so it comes from the endpoint only and is never taken "
                            + "from a message header.")
    @Metadata(required = true)
    private String storeId;

    @UriParam(description = "The identifier of the authorization model revision to evaluate against. Leave it empty "
                            + "to use whichever model the store considers latest. Pin it in production. A store keeps "
                            + "every model it was ever given and latest moves the moment somebody writes a new one, "
                            + "so an unpinned endpoint can start answering a different question than the one it was "
                            + "reviewed with - without any change to the route. Pinning also makes a model rollout a "
                            + "deliberate, reviewable configuration change.")
    private String authorizationModelId;

    @UriParam(description = "The user (subject) as an OpenFGA identifier such as user:anne, evaluated as a Simple "
                            + "expression against each exchange. It is the subject to authorize for check, batchCheck, "
                            + "listObjects, streamedListObjects and listRelations, the user of the tuple for "
                            + "writeTuples, deleteTuples and write, and a filter for readTuples. Take it from an "
                            + "exchange property set by the step that verified the caller, for example "
                            + "user:${exchangeProperty.CamelKeycloakTokenSubject}, and not from a header the caller "
                            + "sent, which would let the caller choose who to be. When it resolves to blank or to a "
                            + "bare type prefix such as user:, the check and list operations deny the exchange (an "
                            + "empty list for the list operations), also when failOpen is enabled.")
    @Metadata(supportSimpleExpression = true)
    private String user;

    @UriParam(description = "The object as an OpenFGA identifier such as document:budget, evaluated as a Simple "
                            + "expression against each exchange, so document:${header.documentId} names the resource "
                            + "the message is about. It is the object to check for check, listRelations, listUsers and "
                            + "expand, the object of the tuple for writeTuples, deleteTuples and write, and a filter "
                            + "for readTuples, where a type alone such as document: is also accepted. Taking it from a "
                            + "header is safe: the check decides whether the caller may access it.")
    @Metadata(supportSimpleExpression = true)
    private String object;

    @UriParam(description = "The relation, such as reader or owner, evaluated as a Simple expression against each "
                            + "exchange. It is the permission demanded by check, batchCheck, listObjects, "
                            + "streamedListObjects, listUsers and expand, the relation of the tuple for writeTuples, "
                            + "deleteTuples and write, and a filter for readTuples. Keep it literal: resolving it from "
                            + "an inbound header lets the caller pick the weakest relation the authorization model "
                            + "defines.")
    @Metadata(supportSimpleExpression = true)
    private String relation;

    @UriParam(description = "The object type from the authorization model, for example document, taken literally. "
                            + "Required for listObjects and streamedListObjects, which list the objects of this type. "
                            + "Optional for readChanges, where it limits the changes to objects of this type.")
    private String type;

    @UriParam(description = "Comma-separated list of relations the listRelations operation asks about, for example "
                            + "reader,writer,owner. Only the ones the subject actually holds come back.")
    private String relations;

    @UriParam(description = "Comma-separated list of user filters for the listUsers operation, naming which kinds "
                            + "of subject to return. An entry is either a type, user, or a type and a relation, "
                            + "team#member, to return the usersets holding the relation rather than the individual "
                            + "subjects. Defaults to user.")
    private String userFilters;

    @UriParam(description = "Relationship tuples that apply to one query only and are never stored, as "
                            + "semicolon-separated user,relation,object triples, each part a Simple expression, for "
                            + "example user:${exchangeProperty.authenticatedSubject},member,team:eng. Used by check, "
                            + "batchCheck, listObjects, streamedListObjects, listRelations and listUsers. A contextual "
                            + "tuple grants access exactly like a stored tuple, so derive it from what the route "
                            + "established, never from a header the caller sent. When a part resolves to blank or to an"
                            + " invalid value, the exchange is denied with the reason invalid-contextual-tuple.")
    @Metadata(supportSimpleExpression = true)
    private String contextualTuples;

    @UriParam(description = "The context for the conditions (CEL expressions) of conditional relationship tuples, as "
                            + "a Map looked up from the registry, for example #myContext. Used by check, batchCheck, "
                            + "listObjects, streamedListObjects, listRelations and listUsers. Give each value the Java "
                            + "type of its condition parameter: OpenFGA rejects a value of the wrong type with HTTP "
                            + "400, which fails the exchange also when failOpen is enabled.")
    private Map<String, Object> conditionContext;

    @UriParam(enums = "UNSPECIFIED,MINIMIZE_LATENCY,HIGHER_CONSISTENCY",
              description = "The consistency the query is answered with. OpenFGA's default, MINIMIZE_LATENCY, may "
                            + "answer from a replica that has not caught up yet, which right after a revoke means a "
                            + "tuple that was deleted can still grant access for a moment. Set HIGHER_CONSISTENCY on "
                            + "the paths where that window matters, at the cost of latency. Left unset, OpenFGA's own "
                            + "default applies.")
    private String consistency;

    @UriParam(label = "security", security = "secret",
              description = "Pre-shared key sent to OpenFGA as a Bearer token in the Authorization header, for a "
                            + "server started with --authn-method preshared. Takes precedence over clientId.")
    private String apiToken;

    @UriParam(label = "security",
              description = "Client identifier for the OAuth 2.0 client-credentials flow, for a server that "
                            + "authenticates through an OIDC provider. Setting it (without apiToken) selects that flow,"
                            + " which then requires clientSecret and apiTokenIssuer; apiAudience and scopes are "
                            + "optional.")
    private String clientId;

    @UriParam(label = "security", security = "secret",
              description = "Client secret for the OAuth 2.0 client-credentials flow.")
    private String clientSecret;

    @UriParam(label = "security",
              description = "The token endpoint of the OAuth 2.0 client-credentials flow, for example "
                            + "https://issuer.example.com/oauth/token. The SDK adds https:// when no scheme is given, "
                            + "and the path /oauth/token when the URL has no path.")
    private String apiTokenIssuer;

    @UriParam(label = "security",
              description = "The audience to request the access token for in the client-credentials flow.")
    private String apiAudience;

    @UriParam(label = "security",
              description = "Space-separated scopes to request in the client-credentials flow.")
    private String scopes;

    @UriParam(label = "security",
              description = "TLS configuration for the connection to OpenFGA. Needed to trust a server whose "
                            + "certificate comes from a private CA, and to present a client certificate to a server "
                            + "that requires mutual TLS - a SPIFFE X.509-SVID obtained with camel-spiffe, for "
                            + "instance, so the workload authenticates to the decision point as itself.")
    private SSLContextParameters sslContextParameters;

    @UriParam(label = "security", security = "insecure:dev",
              description = "Whether to let the exchange proceed when OpenFGA could not answer: the server is "
                            + "unreachable, the request timed out, or it answered HTTP 429 or 5xx. Such an exchange "
                            + "gets CamelOpenFgaAllowed=true and CamelOpenFgaFailedOpen=true. Applies only to the check"
                            + " operation and to OpenFgaSecurityPolicy; a deny, a subject or object that could not be "
                            + "used, and any other error are never turned into an allow, and the other operations "
                            + "always fail. Do not enable this in production.")
    private boolean failOpen;

    @UriParam(label = "advanced", defaultValue = "10000", javaType = "java.time.Duration",
              description = "How long to wait for the connection to OpenFGA to be established. The component sets it "
                            + "on the Java HttpClient it builds for the SDK. Must be positive.")
    private long connectTimeout = 10000;

    @UriParam(label = "advanced", defaultValue = "10000", javaType = "java.time.Duration",
              description = "How long to wait for one HTTP request to OpenFGA to complete, set as the timeout of each"
                            + " request the SDK sends. Must be positive. A check that times out has no verdict, so the "
                            + "exchange fails, unless failOpen is enabled.")
    private long readTimeout = 10000;

    @UriParam(label = "advanced", defaultValue = "3",
              description = "How many times the SDK retries a request that failed with a network error, HTTP 429 or a"
                            + " 5xx response other than 501. From 0 (no retries) to 15. More retries also make one "
                            + "exchange wait longer.")
    private int maxRetries = 3;

    @UriParam(label = "advanced", defaultValue = "10",
              description = "How many HTTP requests a batchCheck may have in flight at once, at least 1. In client "
                            + "mode each request checks one object; in server mode each request checks up to "
                            + "maxBatchSize objects.")
    private int maxParallelRequests = 10;

    @UriParam(defaultValue = "client",
              description = "Whether batchCheck fans out individual checks (client, the compatible default) or uses "
                            + "the native server BatchCheck API (server, requires OpenFGA 1.8.0 or later). Server "
                            + "mode chunks checks by maxBatchSize and correlates responses back to the original "
                            + "objects. Failures never fall back to an unfiltered result or another mode.")
    private OpenFgaBatchCheckMode batchCheckMode = OpenFgaBatchCheckMode.client;

    @UriParam(label = "advanced", defaultValue = "50",
              description = "Maximum number of checks per native server BatchCheck request, from 1 to 50. Applies "
                            + "only when batchCheckMode=server; the SDK splits larger input lists into requests of at "
                            + "most this size. 50 is the default per-request limit of an OpenFGA server "
                            + "(max-checks-per-batch-check).")
    private int maxBatchSize = 50;

    @UriParam(defaultValue = "error",
              description = "How writeTuples and write handle an existing relationship: error (the default) fails "
                            + "the operation, while ignore leaves that relationship unchanged and continues. The "
                            + "ignore mode requires OpenFGA 1.10.0 or later.")
    private OpenFgaWriteConflictMode onDuplicate = OpenFgaWriteConflictMode.error;

    @UriParam(defaultValue = "error",
              description = "How deleteTuples and write handle an absent relationship: error (the default) fails "
                            + "the operation, while ignore skips that deletion and continues. The ignore mode "
                            + "requires OpenFGA 1.10.0 or later.")
    private OpenFgaWriteConflictMode onMissing = OpenFgaWriteConflictMode.error;

    @UriParam(description = "How many entries a readTuples or readChanges page returns. Left unset, OpenFGA's own "
                            + "default applies. A page is one request: this bounds the answer, not the number of "
                            + "requests a route makes.")
    private Integer pageSize;

    @UriParam(description = "The page to read from, for readTuples and readChanges. Evaluated as a Simple "
                            + "expression against the exchange, so a route can feed back the token the previous page "
                            + "returned - ${header.CamelOpenFgaContinuationToken} - and page through without the "
                            + "token being configured statically.")
    @Metadata(supportSimpleExpression = true)
    private String continuationToken;

    @UriParam(description = "The earliest change readChanges returns, as an ISO-8601 timestamp such as "
                            + "2026-10-01T00:00:00Z. Without it, reading starts at the beginning of the change log of "
                            + "the store. The consumer uses it only while the checkpointRepository holds no position "
                            + "yet. A malformed value fails the endpoint when it starts.")
    private String startTime;

    @UriParam(label = "advanced",
              description = "An existing OpenFgaClient to use instead of one built by the component. The client then "
                            + "sets the server, store, credentials, TLS and HTTP timeouts, so apiUrl, storeId, the "
                            + "credentials, sslContextParameters, connectTimeout, readTimeout and maxRetries do not "
                            + "configure it; the timeouts and maxRetries still bound how long the component waits for "
                            + "an answer. No producer health check is registered. streamedListObjects also needs "
                            + "streamingClient, storeId and a positive readTimeout.")
    @Metadata(autowired = true)
    private OpenFgaClient openFgaClient;

    @UriParam(label = "consumer",
              description = "The StateRepository that stores the continuation token of the change log, so the "
                            + "readChanges consumer resumes where it stopped after a restart. Required for the "
                            + "consumer. The token is saved only after the whole page was routed successfully, so a "
                            + "page that failed is read again. A repository that is not started yet is started and "
                            + "stopped with the consumer.")
    private StateRepository<String, String> checkpointRepository;

    @UriParam(label = "consumer",
              description = "The key under which the readChanges consumer stores its continuation token in the "
                            + "checkpointRepository. Required for the consumer. Use a key of its own for each consumer:"
                            + " consumers that share a key overwrite each other's position.")
    private String checkpointKey;

    @UriParam(label = "consumer,advanced", defaultValue = "30000", javaType = "java.time.Duration",
              description = "How long the readChanges consumer waits for the change log request of one poll before "
                            + "the poll fails. Must be positive.")
    private long changePollTimeout = 30000;

    @UriParam(label = "producer,advanced", defaultValue = "10000",
              description = "The maximum number of objects streamedListObjects returns. When the server streams more,"
                            + " the iteration fails instead of returning a truncated result. Must be positive.")
    private int streamMaxResults = 10000;

    @UriParam(label = "producer,advanced", defaultValue = "65536",
              description = "The maximum length, in characters, of one line (one JSON record) of the "
                            + "streamedListObjects response. A longer line fails the iteration. Must be positive.")
    private int streamMaxLineLength = 65536;

    @UriParam(label = "producer,advanced",
              description = "The OpenFgaStreamingClient that opens the HTTP request of streamedListObjects. Required "
                            + "when openFgaClient is set; otherwise the component builds one from apiUrl, the "
                            + "credentials and sslContextParameters. The application owns the lifecycle of a client set"
                            + " here.")
    @Metadata(autowired = true)
    private OpenFgaStreamingClient streamingClient;

    public StateRepository<String, String> getCheckpointRepository() {
        return checkpointRepository;
    }

    /**
     * The StateRepository that stores the continuation token of the change log, so the readChanges consumer resumes
     * where it stopped after a restart. Required for the consumer. The token is saved only after the whole page was
     * routed successfully, so a page that failed is read again. A repository that is not started yet is started and
     * stopped with the consumer.
     */
    public void setCheckpointRepository(StateRepository<String, String> checkpointRepository) {
        this.checkpointRepository = checkpointRepository;
    }

    public String getCheckpointKey() {
        return checkpointKey;
    }

    /**
     * The key under which the readChanges consumer stores its continuation token in the checkpointRepository. Required
     * for the consumer. Use a key of its own for each consumer: consumers that share a key overwrite each other's
     * position.
     */
    public void setCheckpointKey(String checkpointKey) {
        this.checkpointKey = checkpointKey;
    }

    public long getChangePollTimeout() {
        return changePollTimeout;
    }

    /**
     * How long the readChanges consumer waits for the change log request of one poll before the poll fails. Must be
     * positive.
     */
    public void setChangePollTimeout(long changePollTimeout) {
        this.changePollTimeout = changePollTimeout;
    }

    public int getStreamMaxResults() {
        return streamMaxResults;
    }

    /**
     * The maximum number of objects streamedListObjects returns. When the server streams more, the iteration fails
     * instead of returning a truncated result. Must be positive.
     */
    public void setStreamMaxResults(int streamMaxResults) {
        this.streamMaxResults = streamMaxResults;
    }

    public int getStreamMaxLineLength() {
        return streamMaxLineLength;
    }

    /**
     * The maximum length, in characters, of one line (one JSON record) of the streamedListObjects response. A longer
     * line fails the iteration. Must be positive.
     */
    public void setStreamMaxLineLength(int streamMaxLineLength) {
        this.streamMaxLineLength = streamMaxLineLength;
    }

    public OpenFgaStreamingClient getStreamingClient() {
        return streamingClient;
    }

    /**
     * The OpenFgaStreamingClient that opens the HTTP request of streamedListObjects. Required when openFgaClient is
     * set; otherwise the component builds one from apiUrl, the credentials and sslContextParameters. The application
     * owns the lifecycle of a client set here.
     */
    public void setStreamingClient(OpenFgaStreamingClient streamingClient) {
        this.streamingClient = streamingClient;
    }

    public String getApiUrl() {
        return apiUrl;
    }

    /**
     * The base URL of the OpenFGA HTTP API, without a trailing slash, for example http://openfga:8080. The default is
     * OpenFGA on its standard HTTP port on the local host.
     */
    public void setApiUrl(String apiUrl) {
        this.apiUrl = apiUrl;
    }

    /**
     * The identifier of the OpenFGA store holding the relationship tuples and the authorization model, as returned by
     * {@code fga store create}.
     * <p/>
     * The store is the relationship graph that judges the exchange, so it comes from the endpoint only and is never
     * taken from a message header.
     */
    public String getStoreId() {
        return storeId;
    }

    /**
     * The identifier of the OpenFGA store holding the relationship tuples and the authorization model, as returned by
     * fga store create. The store is the relationship graph that judges the exchange, so it comes from the endpoint
     * only and is never taken from a message header.
     */
    public void setStoreId(String storeId) {
        this.storeId = storeId;
    }

    /**
     * The identifier of the authorization model revision to evaluate against. Leave it empty to use whichever model the
     * store considers latest.
     * <p/>
     * Pin it in production. A store keeps every model it was ever given and "latest" moves the moment somebody writes a
     * new one, so an unpinned endpoint can start answering a different question than the one it was reviewed with -
     * without any change to the route. Pinning also makes a model rollout a deliberate, reviewable configuration
     * change.
     */
    public String getAuthorizationModelId() {
        return authorizationModelId;
    }

    /**
     * The identifier of the authorization model revision to evaluate against. Leave it empty to use whichever model the
     * store considers latest. Pin it in production. A store keeps every model it was ever given and latest moves the
     * moment somebody writes a new one, so an unpinned endpoint can start answering a different question than the one
     * it was reviewed with - without any change to the route. Pinning also makes a model rollout a deliberate,
     * reviewable configuration change.
     */
    public void setAuthorizationModelId(String authorizationModelId) {
        this.authorizationModelId = authorizationModelId;
    }

    public String getUser() {
        return user;
    }

    /**
     * The user (subject) as an OpenFGA identifier such as user:anne, evaluated as a Simple expression against each
     * exchange. It is the subject to authorize for check, batchCheck, listObjects, streamedListObjects and
     * listRelations, the user of the tuple for writeTuples, deleteTuples and write, and a filter for readTuples. Take
     * it from an exchange property set by the step that verified the caller, for example
     * user:${exchangeProperty.CamelKeycloakTokenSubject}, and not from a header the caller sent, which would let the
     * caller choose who to be. When it resolves to blank or to a bare type prefix such as user:, the check and list
     * operations deny the exchange (an empty list for the list operations), also when failOpen is enabled.
     */
    public void setUser(String user) {
        this.user = user;
    }

    public String getObject() {
        return object;
    }

    /**
     * The object as an OpenFGA identifier such as document:budget, evaluated as a Simple expression against each
     * exchange, so document:${header.documentId} names the resource the message is about. It is the object to check for
     * check, listRelations, listUsers and expand, the object of the tuple for writeTuples, deleteTuples and write, and
     * a filter for readTuples, where a type alone such as document: is also accepted. Taking it from a header is safe:
     * the check decides whether the caller may access it.
     */
    public void setObject(String object) {
        this.object = object;
    }

    public String getRelation() {
        return relation;
    }

    /**
     * The relation, such as reader or owner, evaluated as a Simple expression against each exchange. It is the
     * permission demanded by check, batchCheck, listObjects, streamedListObjects, listUsers and expand, the relation of
     * the tuple for writeTuples, deleteTuples and write, and a filter for readTuples. Keep it literal: resolving it
     * from an inbound header lets the caller pick the weakest relation the authorization model defines.
     */
    public void setRelation(String relation) {
        this.relation = relation;
    }

    public String getType() {
        return type;
    }

    /**
     * The object type from the authorization model, for example document, taken literally. Required for listObjects and
     * streamedListObjects, which list the objects of this type. Optional for readChanges, where it limits the changes
     * to objects of this type.
     */
    public void setType(String type) {
        this.type = type;
    }

    /**
     * Comma-separated list of relations the {@code listRelations} operation asks about, for example
     * {@code reader,writer,owner}. Only the ones the subject actually holds come back.
     */
    public String getRelations() {
        return relations;
    }

    /**
     * Comma-separated list of relations the listRelations operation asks about, for example reader,writer,owner. Only
     * the ones the subject actually holds come back.
     */
    public void setRelations(String relations) {
        this.relations = relations;
    }

    /**
     * Comma-separated list of user filters for the {@code listUsers} operation, naming which kinds of subject to
     * return. An entry is either a type, {@code user}, or a type and a relation, {@code team#member}, to return the
     * usersets holding the relation rather than the individual subjects. Defaults to {@code user}.
     */
    public String getUserFilters() {
        return userFilters;
    }

    /**
     * Comma-separated list of user filters for the listUsers operation, naming which kinds of subject to return. An
     * entry is either a type, user, or a type and a relation, team#member, to return the usersets holding the relation
     * rather than the individual subjects. Defaults to user.
     */
    public void setUserFilters(String userFilters) {
        this.userFilters = userFilters;
    }

    /**
     * The consistency the query is answered with. OpenFGA's default, {@code MINIMIZE_LATENCY}, may answer from a
     * replica that has not caught up yet, which right after a revoke means a tuple that was deleted can still grant
     * access for a moment. Set {@code HIGHER_CONSISTENCY} on the paths where that window matters, at the cost of
     * latency. Left unset, OpenFGA's own default applies.
     */
    public String getConsistency() {
        return consistency;
    }

    /**
     * The consistency the query is answered with. OpenFGA's default, MINIMIZE_LATENCY, may answer from a replica that
     * has not caught up yet, which right after a revoke means a tuple that was deleted can still grant access for a
     * moment. Set HIGHER_CONSISTENCY on the paths where that window matters, at the cost of latency. Left unset,
     * OpenFGA's own default applies.
     */
    public void setConsistency(String consistency) {
        this.consistency = consistency;
    }

    public String getContextualTuples() {
        return contextualTuples;
    }

    /**
     * Relationship tuples that apply to one query only and are never stored, as semicolon-separated
     * user,relation,object triples, each part a Simple expression, for example
     * user:${exchangeProperty.authenticatedSubject},member,team:eng. Used by check, batchCheck, listObjects,
     * streamedListObjects, listRelations and listUsers. A contextual tuple grants access exactly like a stored tuple,
     * so derive it from what the route established, never from a header the caller sent. When a part resolves to blank
     * or to an invalid value, the exchange is denied with the reason invalid-contextual-tuple.
     */
    public void setContextualTuples(String contextualTuples) {
        this.contextualTuples = contextualTuples;
    }

    public Map<String, Object> getConditionContext() {
        return conditionContext;
    }

    /**
     * The context for the conditions (CEL expressions) of conditional relationship tuples, as a Map looked up from the
     * registry, for example #myContext. Used by check, batchCheck, listObjects, streamedListObjects, listRelations and
     * listUsers. Give each value the Java type of its condition parameter: OpenFGA rejects a value of the wrong type
     * with HTTP 400, which fails the exchange also when failOpen is enabled.
     */
    public void setConditionContext(Map<String, Object> conditionContext) {
        this.conditionContext = conditionContext;
    }

    public String getApiToken() {
        return apiToken;
    }

    /**
     * Pre-shared key sent to OpenFGA as a Bearer token in the Authorization header, for a server started with
     * --authn-method preshared. Takes precedence over clientId.
     */
    public void setApiToken(String apiToken) {
        this.apiToken = apiToken;
    }

    public String getClientId() {
        return clientId;
    }

    /**
     * Client identifier for the OAuth 2.0 client-credentials flow, for a server that authenticates through an OIDC
     * provider. Setting it (without apiToken) selects that flow, which then requires clientSecret and apiTokenIssuer;
     * apiAudience and scopes are optional.
     */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    /**
     * Client secret for the OAuth 2.0 client-credentials flow.
     */
    public String getClientSecret() {
        return clientSecret;
    }

    /**
     * Client secret for the OAuth 2.0 client-credentials flow.
     */
    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    public String getApiTokenIssuer() {
        return apiTokenIssuer;
    }

    /**
     * The token endpoint of the OAuth 2.0 client-credentials flow, for example https://issuer.example.com/oauth/token.
     * The SDK adds https:// when no scheme is given, and the path /oauth/token when the URL has no path.
     */
    public void setApiTokenIssuer(String apiTokenIssuer) {
        this.apiTokenIssuer = apiTokenIssuer;
    }

    /**
     * The audience to request the access token for in the client-credentials flow.
     */
    public String getApiAudience() {
        return apiAudience;
    }

    /**
     * The audience to request the access token for in the client-credentials flow.
     */
    public void setApiAudience(String apiAudience) {
        this.apiAudience = apiAudience;
    }

    /**
     * Space-separated scopes to request in the client-credentials flow.
     */
    public String getScopes() {
        return scopes;
    }

    /**
     * Space-separated scopes to request in the client-credentials flow.
     */
    public void setScopes(String scopes) {
        this.scopes = scopes;
    }

    /**
     * TLS configuration for the connection to OpenFGA. Needed to trust a server whose certificate comes from a private
     * CA, and to present a client certificate to a server that requires mutual TLS - a SPIFFE X.509-SVID obtained with
     * {@code camel-spiffe}, for instance, so the workload authenticates to the decision point as itself.
     */
    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * TLS configuration for the connection to OpenFGA. Needed to trust a server whose certificate comes from a private
     * CA, and to present a client certificate to a server that requires mutual TLS - a SPIFFE X.509-SVID obtained with
     * camel-spiffe, for instance, so the workload authenticates to the decision point as itself.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public boolean isFailOpen() {
        return failOpen;
    }

    /**
     * Whether to let the exchange proceed when OpenFGA could not answer: the server is unreachable, the request timed
     * out, or it answered HTTP 429 or 5xx. Such an exchange gets CamelOpenFgaAllowed=true and
     * CamelOpenFgaFailedOpen=true. Applies only to the check operation and to OpenFgaSecurityPolicy; a deny, a subject
     * or object that could not be used, and any other error are never turned into an allow, and the other operations
     * always fail. Do not enable this in production.
     */
    public void setFailOpen(boolean failOpen) {
        this.failOpen = failOpen;
    }

    public long getConnectTimeout() {
        return connectTimeout;
    }

    /**
     * How long to wait for the connection to OpenFGA to be established. The component sets it on the Java HttpClient it
     * builds for the SDK. Must be positive.
     */
    public void setConnectTimeout(long connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public long getReadTimeout() {
        return readTimeout;
    }

    /**
     * How long to wait for one HTTP request to OpenFGA to complete, set as the timeout of each request the SDK sends.
     * Must be positive. A check that times out has no verdict, so the exchange fails, unless failOpen is enabled.
     */
    public void setReadTimeout(long readTimeout) {
        this.readTimeout = readTimeout;
    }

    public int getMaxRetries() {
        return maxRetries;
    }

    /**
     * How many times the SDK retries a request that failed with a network error, HTTP 429 or a 5xx response other than
     * 501. From 0 (no retries) to 15. More retries also make one exchange wait longer.
     */
    public void setMaxRetries(int maxRetries) {
        this.maxRetries = maxRetries;
    }

    public int getMaxParallelRequests() {
        return maxParallelRequests;
    }

    /**
     * How many HTTP requests a batchCheck may have in flight at once, at least 1. In client mode each request checks
     * one object; in server mode each request checks up to maxBatchSize objects.
     */
    public void setMaxParallelRequests(int maxParallelRequests) {
        this.maxParallelRequests = maxParallelRequests;
    }

    /**
     * Whether batchCheck fans out individual checks (client, the compatible default) or uses the native server
     * BatchCheck API (server, requires OpenFGA 1.8.0 or later). Server mode chunks checks by maxBatchSize and
     * correlates responses back to the original objects. Failures never fall back to an unfiltered result or another
     * mode.
     */
    public OpenFgaBatchCheckMode getBatchCheckMode() {
        return batchCheckMode;
    }

    /**
     * Whether batchCheck fans out individual checks (client, the compatible default) or uses the native server
     * BatchCheck API (server, requires OpenFGA 1.8.0 or later). Server mode chunks checks by maxBatchSize and
     * correlates responses back to the original objects. Failures never fall back to an unfiltered result or another
     * mode.
     */
    public void setBatchCheckMode(OpenFgaBatchCheckMode batchCheckMode) {
        this.batchCheckMode = batchCheckMode;
    }

    /**
     * Maximum number of checks per native server BatchCheck request, from 1 to 50. Applies only when
     * batchCheckMode=server; the SDK splits larger input lists into requests of at most this size. 50 is the default
     * per-request limit of an OpenFGA server (max-checks-per-batch-check).
     */
    public int getMaxBatchSize() {
        return maxBatchSize;
    }

    /**
     * Maximum number of checks per native server BatchCheck request, from 1 to 50. Applies only when
     * batchCheckMode=server; the SDK splits larger input lists into requests of at most this size. 50 is the default
     * per-request limit of an OpenFGA server (max-checks-per-batch-check).
     */
    public void setMaxBatchSize(int maxBatchSize) {
        this.maxBatchSize = maxBatchSize;
    }

    /**
     * How writeTuples and write handle an existing relationship: error (the default) fails the operation, while ignore
     * leaves that relationship unchanged and continues. The ignore mode requires OpenFGA 1.10.0 or later.
     */
    public OpenFgaWriteConflictMode getOnDuplicate() {
        return onDuplicate;
    }

    /**
     * How writeTuples and write handle an existing relationship: error (the default) fails the operation, while ignore
     * leaves that relationship unchanged and continues. The ignore mode requires OpenFGA 1.10.0 or later.
     */
    public void setOnDuplicate(OpenFgaWriteConflictMode onDuplicate) {
        this.onDuplicate = onDuplicate;
    }

    /**
     * How deleteTuples and write handle an absent relationship: error (the default) fails the operation, while ignore
     * skips that deletion and continues. The ignore mode requires OpenFGA 1.10.0 or later.
     */
    public OpenFgaWriteConflictMode getOnMissing() {
        return onMissing;
    }

    /**
     * How deleteTuples and write handle an absent relationship: error (the default) fails the operation, while ignore
     * skips that deletion and continues. The ignore mode requires OpenFGA 1.10.0 or later.
     */
    public void setOnMissing(OpenFgaWriteConflictMode onMissing) {
        this.onMissing = onMissing;
    }

    public Integer getPageSize() {
        return pageSize;
    }

    /**
     * How many entries a readTuples or readChanges page returns. Left unset, OpenFGA's own default applies. A page is
     * one request: this bounds the answer, not the number of requests a route makes.
     */
    public void setPageSize(Integer pageSize) {
        this.pageSize = pageSize;
    }

    public String getContinuationToken() {
        return continuationToken;
    }

    /**
     * The page to read from, for readTuples and readChanges. Evaluated as a Simple expression against the exchange, so
     * a route can feed back the token the previous page returned - ${header.CamelOpenFgaContinuationToken} - and page
     * through without the token being configured statically.
     */
    public void setContinuationToken(String continuationToken) {
        this.continuationToken = continuationToken;
    }

    public String getStartTime() {
        return startTime;
    }

    /**
     * The earliest change readChanges returns, as an ISO-8601 timestamp such as 2026-10-01T00:00:00Z. Without it,
     * reading starts at the beginning of the change log of the store. The consumer uses it only while the
     * checkpointRepository holds no position yet. A malformed value fails the endpoint when it starts.
     */
    public void setStartTime(String startTime) {
        this.startTime = startTime;
    }

    public OpenFgaClient getOpenFgaClient() {
        return openFgaClient;
    }

    /**
     * An existing OpenFgaClient to use instead of one built by the component. The client then sets the server, store,
     * credentials, TLS and HTTP timeouts, so apiUrl, storeId, the credentials, sslContextParameters, connectTimeout,
     * readTimeout and maxRetries do not configure it; the timeouts and maxRetries still bound how long the component
     * waits for an answer. No producer health check is registered. streamedListObjects also needs streamingClient,
     * storeId and a positive readTimeout.
     */
    public void setOpenFgaClient(OpenFgaClient openFgaClient) {
        this.openFgaClient = openFgaClient;
    }

    public OpenFgaConfiguration copy() {
        try {
            return (OpenFgaConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
