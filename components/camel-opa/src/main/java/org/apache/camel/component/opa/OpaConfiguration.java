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
package org.apache.camel.component.opa;

import com.styra.opa.OPAClient;
import org.apache.camel.Expression;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.support.jsse.SSLContextParameters;

@UriParams
public class OpaConfiguration implements Cloneable {

    static final String DEFAULT_SERVER_URL = "http://localhost:8181";

    @UriParam(defaultValue = "http://localhost:8181",
              description = "The base URL of the OPA server, without the /v1/data suffix. Each policy decision is"
                            + " requested with a POST to this URL followed by /v1/data/ and the policy path, and the"
                            + " readiness check probes /health on it. Only used in rest mode, and not used when opaClient"
                            + " is set.")
    private String serverUrl = DEFAULT_SERVER_URL;

    @UriParam(defaultValue = "allow",
              description = "Where to read the allow or deny verdict when the policy decision is a JSON object rather"
                            + " than a boolean: the name of a top-level key, or a dotted path such as result.allow for a"
                            + " verdict nested in the object. A decision that is a boolean is the verdict itself. Only a"
                            + " JSON boolean counts as a verdict: when the key is missing or holds another value, the"
                            + " message is denied (CamelOpaDecisionAllow=false) and a warning is logged once.")
    private String allowKey = "allow";

    @UriParam(defaultValue = "*",
              description = "Comma-separated list of the message header names (case-insensitive) to send to OPA in"
                            + " input.headers of the input document. The default * sends every header except"
                            + " Authorization, Proxy-Authorization, Cookie and Set-Cookie, which carry a caller credential"
                            + " and are sent only when named in the list. The CamelOpa decision headers are never sent. A"
                            + " value that is not a string, number, boolean, Map or List is sent as its string form. Not"
                            + " used when inputExpression is set.")
    private String includeHeaders = "*";

    @UriParam(description = "Comma-separated list of the exchange property names (case-insensitive) to send to OPA in"
                            + " input.properties of the input document, or * for all custom exchange properties; the"
                            + " internal properties of Camel are never sent. Not set by default, so no properties are"
                            + " sent. Use it to give the policy the identity that an earlier authentication step stored"
                            + " as an exchange property, such as CamelKeycloakTokenSubject, rather than a header that the"
                            + " caller can set. Not used when inputExpression is set.")
    private String includeProperties;

    @UriParam(description = "Whether to send the message body to OPA in input.body of the input document. A string,"
                            + " number, boolean, Map or List is sent as it is, any other body as its string form. A"
                            + " stream body is read for this, so enable stream caching to keep it readable for the rest"
                            + " of the route. In batch mode each element of the List body is always sent as input.body,"
                            + " whatever this option. Not used when inputExpression is set.")
    private boolean includeBody;

    @UriParam(label = "advanced",
              description = "An expression that builds the complete OPA input document, in place of the default one"
                            + " (headers, properties, body, exchangeId and routeId), so includeHeaders, includeProperties"
                            + " and includeBody are not used. The result must convert to a JSON object: a Map, a JSON"
                            + " object node or a POJO. Any other result (null, a scalar, an array or a stream) fails the"
                            + " evaluation with OpaPolicyEvaluationException, also when failOpen is set. In batch mode"
                            + " the expression is evaluated once per element, on a copy of the exchange with the element"
                            + " as the body.")
    private Expression inputExpression;

    @UriParam(label = "security", security = "secret",
              description = "The bearer token for an OPA server that has API authentication enabled. It is sent in"
                            + " the Authorization header, after Bearer, with each policy decision request and with the readiness"
                            + " check. Only used in rest mode, and not used when opaClient is set.")
    private String bearerToken;

    @UriParam(defaultValue = "rest", enums = "rest,wasm",
              description = "How the policy is evaluated. rest sends each decision request to an OPA server over its"
                            + " REST Data API. wasm evaluates the policy compiled to WebAssembly (policyBundle)"
                            + " in-process, with no server: serverUrl, bearerToken, opaClient, connectionTimeout,"
                            + " requestTimeout, sslContextParameters and healthCheckBundles are not used, failOpen only"
                            + " applies to borrowTimeout, and batch is not supported (the endpoint fails to start).")
    private String evaluationMode = "rest";

    @UriParam(description = "The policy compiled to WebAssembly, for wasm mode: the location of the bundle.tar.gz that"
                            + " opa build -t wasm produces, or of a bare .wasm module, with a file:, classpath: (the"
                            + " default when there is no prefix), http: or https: prefix. Required when"
                            + " evaluationMode=wasm. A bundle also carries its data.json, which the policy reads as"
                            + " data; a bare module has no data.")
    private String policyBundle;

    @UriParam(description = "The entrypoint of the WebAssembly module to evaluate in wasm mode, as named with opa"
                            + " build -e when the bundle was built, such as authz/orders/allow. Defaults to the policy"
                            + " path, which is the name opa build gives it.")
    private String entrypoint;

    @UriParam(label = "advanced", defaultValue = "8",
              description = "How many WebAssembly policy instances to pool in wasm mode. An instance is not"
                            + " thread-safe, so each evaluation borrows one: this limits how many messages are evaluated"
                            + " at the same time. Must be at least 1.")
    private int poolSize = 8;
    @UriParam(label = "advanced", defaultValue = "30000", javaType = "java.time.Duration",
              description = "How long, in milliseconds, an evaluation in wasm mode waits for a free WebAssembly policy"
                            + " instance (see poolSize). When none is free in time, the evaluation fails with"
                            + " OpaPolicyEvaluationException, or the message proceeds when failOpen is set.")
    private long borrowTimeout = 30000;
    @UriParam(label = "advanced", defaultValue = "0", javaType = "java.time.Duration",
              description = "How often, in milliseconds, to read the policyBundle again in wasm mode, to pick up a"
                            + " changed policy or data. When the content changed, the new policy is loaded and replaces"
                            + " the active one; when it fails to load, the active policy stays. 0 disables the reload.")
    private long policyReloadInterval;

    @UriParam(label = "advanced", defaultValue = "10000", javaType = "java.time.Duration",
              description = "How long, in milliseconds, to wait for the connection to the OPA server to be established,"
                            + " in rest mode. When it runs out, the evaluation fails with OpaPolicyEvaluationException, or"
                            + " the message proceeds when failOpen is set. Not used when opaClient is set.")
    private long connectionTimeout = 10000;
    @UriParam(label = "advanced", defaultValue = "30000", javaType = "java.time.Duration",
              description = "How long, in milliseconds, to wait for the complete response of the OPA server to a"
                            + " decision request, in rest mode. When it runs out, the evaluation fails with"
                            + " OpaPolicyEvaluationException, or the message proceeds when failOpen is set. Not used when"
                            + " opaClient is set.")
    private long requestTimeout = 30000;

    @UriParam(label = "security",
              description = "TLS configuration for the HTTPS connection to the OPA server in rest mode, for example to"
                            + " trust a server certificate from a private CA, or to present a client certificate to a"
                            + " server that requires mutual TLS. Also used by the readiness check. When not set, the"
                            + " global SSL context parameters are used if useGlobalSslContextParameters is enabled,"
                            + " otherwise the JVM default. Not used when opaClient is set.")
    private SSLContextParameters sslContextParameters;

    @UriParam(label = "security", security = "insecure:dev",
              description = "Whether to let the message proceed when the policy decision point is unavailable: in rest"
                            + " mode the OPA server cannot be reached, connectionTimeout or requestTimeout runs out, or"
                            + " the server (or a gateway in front of it) answers 429, 502, 503 or 504; in wasm mode no"
                            + " policy instance is free within borrowTimeout. The message then proceeds with"
                            + " CamelOpaDecisionAllow=true and CamelOpaDecisionFailedOpen=true. It never applies when the"
                            + " decision point answered, nor to an input document that cannot be built: an undefined"
                            + " decision, a rejected request (400, or another 4xx such as for a wrong bearer token) and"
                            + " an error evaluating the policy (500) always fail the evaluation with"
                            + " OpaPolicyEvaluationException. Disabled by default, so an unavailable decision point fails"
                            + " the evaluation too. Do not enable this in production.")
    private boolean failOpen;

    @UriParam(label = "producer",
              description = "Whether to evaluate the elements of a List body in one call: one input document per"
                            + " element, with the element as input.body and the same headers and properties for all."
                            + " The verdicts are set in the CamelOpaBatchDecision header, a List of Boolean in the order"
                            + " of the body, and the details in CamelOpaBatchOutcomes; CamelOpaDecisionAllow is not set."
                            + " An element whose evaluation failed is denied, unless failOpen is set and its decision"
                            + " point was unavailable. Uses the OPA batch API (/v1/batch/data), and one request per"
                            + " element when the server answers 404 to it. A body that is not a List fails the exchange."
                            + " Only for rest mode: with evaluationMode=wasm the endpoint fails to start.")
    private boolean batch;

    @UriParam(label = "advanced", defaultValue = "false",
              description = "Whether the readiness check of the OPA server also requires that OPA has activated its"
                            + " configured bundles: it probes /health?bundles=true instead of /health. It does not enable"
                            + " the health check, change the policy evaluation or ensure a particular policy revision."
                            + " Not used in wasm mode or when opaClient is set.")
    private boolean healthCheckBundles;

    @UriParam(label = "advanced",
              description = "An OPAClient of the OPA Java SDK to send the policy decision requests with, in place of the"
                            + " client the endpoint creates. When set, serverUrl, bearerToken, connectionTimeout,"
                            + " requestTimeout and sslContextParameters are not used, and no readiness check is"
                            + " registered. When a single OPAClient is in the registry, it is used automatically. Not"
                            + " used in wasm mode.")
    @Metadata(autowired = true)
    private OPAClient opaClient;

    public Expression getInputExpression() {
        return inputExpression;
    }

    /**
     * An expression that builds the complete OPA input document, in place of the default one (headers, properties,
     * body, exchangeId and routeId), so includeHeaders, includeProperties and includeBody are not used. The result must
     * convert to a JSON object: a Map, a JSON object node or a POJO. Any other result (null, a scalar, an array or a
     * stream) fails the evaluation with OpaPolicyEvaluationException, also when failOpen is set. In batch mode the
     * expression is evaluated once per element, on a copy of the exchange with the element as the body.
     */
    public void setInputExpression(Expression inputExpression) {
        this.inputExpression = inputExpression;
    }

    public String getServerUrl() {
        return serverUrl;
    }

    /**
     * The base URL of the OPA server, without the /v1/data suffix. Each policy decision is requested with a POST to
     * this URL followed by /v1/data/ and the policy path, and the readiness check probes /health on it. Only used in
     * rest mode, and not used when opaClient is set.
     */
    public void setServerUrl(String serverUrl) {
        this.serverUrl = serverUrl;
    }

    public String getAllowKey() {
        return allowKey;
    }

    /**
     * Where to read the allow or deny verdict when the policy decision is a JSON object rather than a boolean: the name
     * of a top-level key, or a dotted path such as result.allow for a verdict nested in the object. A decision that is
     * a boolean is the verdict itself. Only a JSON boolean counts as a verdict: when the key is missing or holds
     * another value, the message is denied (CamelOpaDecisionAllow=false) and a warning is logged once.
     */
    public void setAllowKey(String allowKey) {
        this.allowKey = allowKey;
    }

    public String getIncludeHeaders() {
        return includeHeaders;
    }

    /**
     * Comma-separated list of the message header names (case-insensitive) to send to OPA in input.headers of the input
     * document. The default * sends every header except Authorization, Proxy-Authorization, Cookie and Set-Cookie,
     * which carry a caller credential and are sent only when named in the list. The CamelOpa decision headers are never
     * sent. A value that is not a string, number, boolean, Map or List is sent as its string form. Not used when
     * inputExpression is set.
     */
    public void setIncludeHeaders(String includeHeaders) {
        this.includeHeaders = includeHeaders;
    }

    public String getIncludeProperties() {
        return includeProperties;
    }

    /**
     * Comma-separated list of the exchange property names (case-insensitive) to send to OPA in input.properties of the
     * input document, or * for all custom exchange properties; the internal properties of Camel are never sent. Not set
     * by default, so no properties are sent. Use it to give the policy the identity that an earlier authentication step
     * stored as an exchange property, such as CamelKeycloakTokenSubject, rather than a header that the caller can set.
     * Not used when inputExpression is set.
     */
    public void setIncludeProperties(String includeProperties) {
        this.includeProperties = includeProperties;
    }

    public boolean isIncludeBody() {
        return includeBody;
    }

    /**
     * Whether to send the message body to OPA in input.body of the input document. A string, number, boolean, Map or
     * List is sent as it is, any other body as its string form. A stream body is read for this, so enable stream
     * caching to keep it readable for the rest of the route. In batch mode each element of the List body is always sent
     * as input.body, whatever this option. Not used when inputExpression is set.
     */
    public void setIncludeBody(boolean includeBody) {
        this.includeBody = includeBody;
    }

    public String getBearerToken() {
        return bearerToken;
    }

    /**
     * The bearer token for an OPA server that has API authentication enabled. It is sent in the Authorization header,
     * after Bearer, with each policy decision request and with the readiness check. Only used in rest mode, and not
     * used when opaClient is set.
     */
    public void setBearerToken(String bearerToken) {
        this.bearerToken = bearerToken;
    }

    public String getEvaluationMode() {
        return evaluationMode;
    }

    /**
     * How the policy is evaluated. rest sends each decision request to an OPA server over its REST Data API. wasm
     * evaluates the policy compiled to WebAssembly (policyBundle) in-process, with no server: serverUrl, bearerToken,
     * opaClient, connectionTimeout, requestTimeout, sslContextParameters and healthCheckBundles are not used, failOpen
     * only applies to borrowTimeout, and batch is not supported (the endpoint fails to start).
     */
    public void setEvaluationMode(String evaluationMode) {
        this.evaluationMode = evaluationMode;
    }

    public String getPolicyBundle() {
        return policyBundle;
    }

    /**
     * The policy compiled to WebAssembly, for wasm mode: the location of the bundle.tar.gz that opa build -t wasm
     * produces, or of a bare .wasm module, with a file:, classpath: (the default when there is no prefix), http: or
     * https: prefix. Required when evaluationMode=wasm. A bundle also carries its data.json, which the policy reads as
     * data; a bare module has no data.
     */
    public void setPolicyBundle(String policyBundle) {
        this.policyBundle = policyBundle;
    }

    public String getEntrypoint() {
        return entrypoint;
    }

    /**
     * The entrypoint of the WebAssembly module to evaluate in wasm mode, as named with opa build -e when the bundle was
     * built, such as authz/orders/allow. Defaults to the policy path, which is the name opa build gives it.
     */
    public void setEntrypoint(String entrypoint) {
        this.entrypoint = entrypoint;
    }

    public int getPoolSize() {
        return poolSize;
    }

    /**
     * How many WebAssembly policy instances to pool in wasm mode. An instance is not thread-safe, so each evaluation
     * borrows one: this limits how many messages are evaluated at the same time. Must be at least 1.
     */
    public void setPoolSize(int poolSize) {
        this.poolSize = poolSize;
    }

    public long getPolicyReloadInterval() {
        return policyReloadInterval;
    }

    /**
     * How often, in milliseconds, to read the policyBundle again in wasm mode, to pick up a changed policy or data.
     * When the content changed, the new policy is loaded and replaces the active one; when it fails to load, the active
     * policy stays. 0 disables the reload.
     */
    public void setPolicyReloadInterval(long policyReloadInterval) {
        this.policyReloadInterval = policyReloadInterval;
    }

    public long getBorrowTimeout() {
        return borrowTimeout;
    }

    /**
     * How long, in milliseconds, an evaluation in wasm mode waits for a free WebAssembly policy instance (see
     * poolSize). When none is free in time, the evaluation fails with OpaPolicyEvaluationException, or the message
     * proceeds when failOpen is set.
     */
    public void setBorrowTimeout(long borrowTimeout) {
        this.borrowTimeout = borrowTimeout;
    }

    public long getConnectionTimeout() {
        return connectionTimeout;
    }

    /**
     * How long, in milliseconds, to wait for the connection to the OPA server to be established, in rest mode. When it
     * runs out, the evaluation fails with OpaPolicyEvaluationException, or the message proceeds when failOpen is set.
     * Not used when opaClient is set.
     */
    public void setConnectionTimeout(long connectionTimeout) {
        this.connectionTimeout = connectionTimeout;
    }

    public long getRequestTimeout() {
        return requestTimeout;
    }

    /**
     * How long, in milliseconds, to wait for the complete response of the OPA server to a decision request, in rest
     * mode. When it runs out, the evaluation fails with OpaPolicyEvaluationException, or the message proceeds when
     * failOpen is set. Not used when opaClient is set.
     */
    public void setRequestTimeout(long requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * TLS configuration for the HTTPS connection to the OPA server in rest mode, for example to trust a server
     * certificate from a private CA, or to present a client certificate to a server that requires mutual TLS. Also used
     * by the readiness check. When not set, the global SSL context parameters are used if useGlobalSslContextParameters
     * is enabled, otherwise the JVM default. Not used when opaClient is set.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public boolean isFailOpen() {
        return failOpen;
    }

    /**
     * Whether to let the message proceed when the policy decision point is unavailable: in rest mode the OPA server
     * cannot be reached, connectionTimeout or requestTimeout runs out, or the server (or a gateway in front of it)
     * answers 429, 502, 503 or 504; in wasm mode no policy instance is free within borrowTimeout. The message then
     * proceeds with CamelOpaDecisionAllow=true and CamelOpaDecisionFailedOpen=true. It never applies when the decision
     * point answered, nor to an input document that cannot be built: an undefined decision, a rejected request (400, or
     * another 4xx such as for a wrong bearer token) and an error evaluating the policy (500) always fail the evaluation
     * with OpaPolicyEvaluationException. Disabled by default, so an unavailable decision point fails the evaluation
     * too. Do not enable this in production.
     */
    public void setFailOpen(boolean failOpen) {
        this.failOpen = failOpen;
    }

    public boolean isBatch() {
        return batch;
    }

    /**
     * Whether to evaluate the elements of a List body in one call: one input document per element, with the element as
     * input.body and the same headers and properties for all. The verdicts are set in the CamelOpaBatchDecision header,
     * a List of Boolean in the order of the body, and the details in CamelOpaBatchOutcomes; CamelOpaDecisionAllow is
     * not set. An element whose evaluation failed is denied, unless failOpen is set and its decision point was
     * unavailable. Uses the OPA batch API (/v1/batch/data), and one request per element when the server answers 404 to
     * it. A body that is not a List fails the exchange. Only for rest mode: with evaluationMode=wasm the endpoint fails
     * to start.
     */
    public void setBatch(boolean batch) {
        this.batch = batch;
    }

    public boolean isHealthCheckBundles() {
        return healthCheckBundles;
    }

    /**
     * Whether the readiness check of the OPA server also requires that OPA has activated its configured bundles: it
     * probes /health?bundles=true instead of /health. It does not enable the health check, change the policy evaluation
     * or ensure a particular policy revision. Not used in wasm mode or when opaClient is set.
     */
    public void setHealthCheckBundles(boolean healthCheckBundles) {
        this.healthCheckBundles = healthCheckBundles;
    }

    public OPAClient getOpaClient() {
        return opaClient;
    }

    /**
     * An OPAClient of the OPA Java SDK to send the policy decision requests with, in place of the client the endpoint
     * creates. When set, serverUrl, bearerToken, connectionTimeout, requestTimeout and sslContextParameters are not
     * used, and no readiness check is registered. When a single OPAClient is in the registry, it is used automatically.
     * Not used in wasm mode.
     */
    public void setOpaClient(OPAClient opaClient) {
        this.opaClient = opaClient;
    }

    public OpaConfiguration copy() {
        try {
            return (OpaConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
