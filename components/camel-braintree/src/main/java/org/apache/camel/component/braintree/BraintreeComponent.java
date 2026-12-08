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
package org.apache.camel.component.braintree;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.braintreegateway.BraintreeGateway;
import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.component.braintree.internal.BraintreeApiCollection;
import org.apache.camel.component.braintree.internal.BraintreeApiName;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.component.AbstractApiComponent;

/**
 * Represents the component that manages {@link BraintreeEndpoint}.
 */
@Component("braintree")
public class BraintreeComponent extends AbstractApiComponent<BraintreeApiName, BraintreeConfiguration, BraintreeApiCollection> {

    private final Map<GatewayKey, BraintreeGateway> gateways;

    public BraintreeComponent() {
        super(BraintreeApiName.class, BraintreeApiCollection.getCollection());
        this.gateways = new ConcurrentHashMap<>();
    }

    public BraintreeComponent(CamelContext context) {
        super(context, BraintreeApiName.class, BraintreeApiCollection.getCollection());
        this.gateways = new ConcurrentHashMap<>();
    }

    @Override
    protected BraintreeApiName getApiName(String apiNameStr) {
        return getCamelContext().getTypeConverter().convertTo(BraintreeApiName.class, apiNameStr);
    }

    @Override
    protected Endpoint createEndpoint(
            String uri, String methodName, BraintreeApiName apiName, BraintreeConfiguration endpointConfiguration) {
        endpointConfiguration.setApiName(apiName);
        endpointConfiguration.setMethodName(methodName);
        return new BraintreeEndpoint(uri, this, apiName, methodName, endpointConfiguration);
    }

    /**
     * Returns the gateway for the given configuration. Endpoints share a gateway only when all the options the gateway
     * is created from are the same.
     */
    public BraintreeGateway getGateway(BraintreeConfiguration configuration) {
        return gateways.computeIfAbsent(GatewayKey.of(configuration), k -> configuration.newBraintreeGateway());
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        gateways.clear();
    }

    /**
     * The options a {@link BraintreeGateway} is created from, see {@link BraintreeConfiguration#newBraintreeGateway()}.
     */
    private record GatewayKey(
            String accessToken, String environment, String merchantId, String publicKey, String privateKey,
            String proxyHost, Integer proxyPort, Integer httpReadTimeout, String httpLogName, String httpLogLevel,
            boolean logHandlerEnabled) {

        static GatewayKey of(BraintreeConfiguration configuration) {
            String token = configuration.getAccessToken();
            // with an access token, the environment and merchant come from the token
            String environment = token == null && configuration.getEnvironment() != null
                    ? configuration.getEnvironment().toLowerCase(Locale.ROOT) : null;
            return new GatewayKey(
                    token, environment,
                    token == null ? configuration.getMerchantId() : null,
                    token == null ? configuration.getPublicKey() : null,
                    token == null ? configuration.getPrivateKey() : null,
                    configuration.getProxyHost(), configuration.getProxyPort(), configuration.getHttpReadTimeout(),
                    configuration.getHttpLogName(), configuration.getHttpLogLevel(), configuration.isLogHandlerEnabled());
        }

        @Override
        public String toString() {
            // do not expose the keys and the token
            return "GatewayKey[merchantId=" + merchantId + ", environment=" + environment + "]";
        }
    }
}
