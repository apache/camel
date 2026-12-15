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

import javax.net.ssl.SSLContext;

import com.styra.opa.OPAClient;
import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Evaluate an Open Policy Agent (OPA) policy decision for each message and set the allow or deny verdict in headers.
 */
@UriEndpoint(firstVersion = "4.23.0", scheme = "opa", title = "OPA",
             syntax = "opa:policyPath", producerOnly = true, category = { Category.SECURITY },
             headersClass = OpaConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  byOption = @BodyType.When(option = "batch", value = "true", carriers = Carrier.LIST),
                                  description = "Not read unless includeBody=true: then a String, number, boolean, Map or"
                                                + " List goes into the input document as it is, and another body as its"
                                                + " string form (a POJO as its toString). With batch=true a List, one input"
                                                + " document per element: another body fails"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   description = "The body is kept: the verdict is in the CamelOpaDecisionAllow header and"
                                                 + " the decision document in CamelOpaDecision, or with batch=true a List"
                                                 + " of Boolean per element in CamelOpaBatchDecision"))
public class OpaEndpoint extends DefaultEndpoint {

    static final String WASM_MODE = "wasm";
    private static final String REST_MODE = "rest";

    private static final Logger LOG = LoggerFactory.getLogger(OpaEndpoint.class);

    @UriPath(description = "Path of the policy decision to evaluate, relative to the OPA data document: the package"
                           + " path and the rule name, separated by slashes. For a rule named allow in a policy with"
                           + " package authz.orders, this is authz/orders/allow; a leading slash is ignored. It is set on"
                           + " the endpoint only and never taken from a message header, so a message cannot choose the"
                           + " policy that judges it. In wasm mode it is also the default entrypoint.")
    @Metadata(required = true)
    private String policyPath;

    @UriParam
    private OpaConfiguration configuration;

    private OPAClient opaClient;
    private volatile OpaPolicyEvaluator evaluator;
    private volatile SSLContext sslContext;

    public OpaEndpoint(final String uri, final Component component, final OpaConfiguration configuration) {
        super(uri, component);
        this.configuration = configuration;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        if (configuration.getInputExpression() != null) {
            configuration.getInputExpression().init(getCamelContext());
        }
        String mode = configuration.getEvaluationMode();
        if (WASM_MODE.equalsIgnoreCase(mode)) {
            if (configuration.isBatch()) {
                throw new IllegalArgumentException(
                        "batch is not supported with evaluationMode=wasm: it saves the per-element HTTP round-trip via"
                                                   + " OPA's batch API, which has no meaning for in-process evaluation."
                                                   + " Use evaluationMode=rest.");
            }
            warnAboutIgnoredServerOptions();
            evaluator = createWasmEvaluator();
        } else if (!REST_MODE.equalsIgnoreCase(mode)) {
            // silently falling back to rest would leave a typo'd mode running against a server while quietly
            // ignoring policyBundle, which is a miserable thing to debug in production
            throw new IllegalArgumentException(
                    "Unknown evaluationMode '" + mode + "'; expected one of " + REST_MODE + ", " + WASM_MODE);
        } else {
            if (configuration.getOpaClient() != null) {
                opaClient = configuration.getOpaClient();
                evaluator = new OpaRestEvaluator(
                        opaClient, null, policyPath, configuration.getAllowKey(), configuration.getIncludeHeaders(),
                        configuration.getIncludeProperties(), configuration.isIncludeBody(),
                        configuration.isFailOpen(), configuration.getInputExpression());
            } else {
                sslContext = createSslContext();
                OpaHttpClient transport = OpaRestEvaluator.createTransport(
                        configuration.getBearerToken(),
                        configuration.getConnectionTimeout(), configuration.getRequestTimeout(),
                        sslContext);
                opaClient = OpaRestEvaluator.createClient(configuration.getServerUrl(), transport);
                evaluator = new OpaRestEvaluator(
                        opaClient, transport, policyPath, configuration.getAllowKey(),
                        configuration.getIncludeHeaders(),
                        configuration.getIncludeProperties(), configuration.isIncludeBody(),
                        configuration.isFailOpen(), configuration.getInputExpression());
            }
        }
    }

    /**
     * Resolves the endpoint's TLS configuration, falling back to the context's global one when the component opts in.
     */
    private SSLContext createSslContext() throws Exception {
        SSLContextParameters ssl = configuration.getSslContextParameters();
        if (ssl == null) {
            ssl = getComponent().retrieveGlobalSslContextParameters();
        }
        return ssl != null ? ssl.createSSLContext(getCamelContext()) : null;
    }

    /**
     * The TLS configuration the decision call resolved to, so the producer's readiness check probes the server the same
     * way rather than failing a handshake the decision call passes.
     */
    SSLContext getSslContext() {
        return sslContext;
    }

    /**
     * {@code opaClient}, {@code serverUrl} and {@code bearerToken} reach and authenticate to an OPA server, of which
     * there is none in {@code wasm} mode, so they are ignored - a startup warning is clearer than silence for an
     * operator who set one and expects it to take effect. {@code failOpen} is deliberately not among these: a
     * {@code wasm} pool can still stay busy past {@code borrowTimeout}, and {@code failOpen} governs that outcome as it
     * governs an unreachable server in {@code rest} mode, so it applies in both.
     * <p/>
     * Kept in step with {@code OpaSecurityPolicy.warnIgnoredServerOptions}: the two configure the same evaluators, so
     * an option that is silently dropped by one and warned about by the other is a trap for anyone moving a policy path
     * between the producer and {@code .policy(...)}.
     */
    private void warnAboutIgnoredServerOptions() {
        if (configuration.isHealthCheckBundles()) {
            LOG.warn("healthCheckBundles is ignored when evaluationMode=wasm: there is no server to probe");
        }
        if (configuration.getOpaClient() != null) {
            LOG.warn("opaClient is ignored when evaluationMode=wasm: the policy is evaluated in-process");
        }
        if (ObjectHelper.isNotEmpty(configuration.getBearerToken())) {
            LOG.warn("bearerToken is ignored when evaluationMode=wasm: there is no server to authenticate to");
        }
        if (ObjectHelper.isNotEmpty(configuration.getServerUrl())
                && !OpaConfiguration.DEFAULT_SERVER_URL.equals(configuration.getServerUrl())) {
            LOG.warn("serverUrl '{}' is ignored when evaluationMode=wasm: the policy is evaluated in-process",
                    configuration.getServerUrl());
        }
    }

    private OpaPolicyEvaluator createWasmEvaluator() throws Exception {
        OpaReloadableWasmEvaluator replacement = OpaReloadableWasmEvaluator.create(
                getCamelContext(), configuration.getPolicyBundle(), configuration.getEntrypoint(),
                configuration.getPoolSize(), configuration.getBorrowTimeout(), configuration.getPolicyReloadInterval(),
                policyPath, configuration.getAllowKey(),
                configuration.getIncludeHeaders(), configuration.getIncludeProperties(), configuration.isIncludeBody(),
                configuration.isFailOpen(), configuration.getInputExpression());
        try {
            replacement.startWatching();
            return replacement;
        } catch (RuntimeException e) {
            replacement.close();
            throw e;
        }
    }

    /** Explicitly reloads the configured WASM policy, retaining the active revision if validation fails. */
    public boolean reloadPolicy() throws Exception {
        if (evaluator instanceof OpaReloadableWasmEvaluator wasm) {
            return wasm.reload();
        }
        throw new IllegalStateException("A started WASM endpoint is required to reload its policy");
    }

    /** The reload status of the WASM policy, or {@code null} when this endpoint does not evaluate in WASM mode. */
    public OpaPolicyReloadStatus getPolicyReloadStatus() {
        return evaluator instanceof OpaReloadableWasmEvaluator wasm ? wasm.getReloadStatus() : null;
    }

    @Override
    protected void doStop() throws Exception {
        if (evaluator instanceof AutoCloseable closeable) {
            closeable.close();
        }
        evaluator = null;
        opaClient = null;
        super.doStop();
    }

    @Override
    public OpaComponent getComponent() {
        return (OpaComponent) super.getComponent();
    }

    @Override
    public Producer createProducer() throws Exception {
        return new OpaProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Consumer not supported");
    }

    public String getPolicyPath() {
        return policyPath;
    }

    /**
     * Path of the policy decision to evaluate, relative to the OPA data document: the package path and the rule name,
     * separated by slashes. For a rule named allow in a policy with package authz.orders, this is authz/orders/allow; a
     * leading slash is ignored. It is set on the endpoint only and never taken from a message header, so a message
     * cannot choose the policy that judges it. In wasm mode it is also the default entrypoint.
     */
    public void setPolicyPath(String policyPath) {
        this.policyPath = policyPath;
    }

    /**
     * The endpoint configuration.
     */
    public OpaConfiguration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(OpaConfiguration configuration) {
        this.configuration = configuration;
    }

    OpaPolicyEvaluator getEvaluator() {
        return evaluator;
    }
}
