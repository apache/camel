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
package org.apache.camel.component.camunda;

import java.net.URI;
import java.util.Map;

import io.camunda.client.CamundaClient;
import io.camunda.client.CamundaClientBuilder;
import io.camunda.client.impl.oauth.OAuthCredentialsProviderBuilder;
import org.apache.camel.Endpoint;
import org.apache.camel.component.camunda.internal.CamundaService;
import org.apache.camel.component.camunda.internal.OperationName;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;

@Component("camunda")
public class CamundaComponent extends DefaultComponent {

    @Metadata(label = "security",
              description = "The cluster ID of a Camunda 8 SaaS cluster. When set, the component connects to Camunda SaaS"
                            + " in the given region with clientId and clientSecret, and ignores grpcAddress, restAddress"
                            + " and oAuthAPI.")
    String clusterId;

    @Metadata(label = "security", description = "The region of the Camunda 8 SaaS cluster, such as bru-2. Only used with"
                                                + " clusterId.",
              defaultValue = "bru-2")
    String region = "bru-2";

    @Metadata(label = "security", security = "secret",
              description = "The OAuth client ID. With clusterId, the client ID of the Camunda SaaS API client. Without"
                            + " clusterId, it is used only together with oAuthAPI; otherwise the client connects without"
                            + " credentials.")
    String clientId;

    @Metadata(label = "security", security = "secret",
              description = "The OAuth client secret of clientId.")
    String clientSecret;

    @Metadata(label = "common",
              description = "The gRPC address of the Camunda gateway of a self-managed cluster, such as"
                            + " http://localhost:26500 (https:// for TLS). Ignored when clusterId is set. By default the"
                            + " Camunda client sends its commands over the REST API (restAddress) instead. With oAuthAPI,"
                            + " this address is also the audience of the token request, unless oAuthAudience is set.",
              defaultValue = "http://localhost:26500")
    String grpcAddress = "http://localhost:26500";

    @Metadata(label = "common",
              description = "The REST API address of a self-managed cluster, such as http://localhost:8080 (https://"
                            + " for TLS). Ignored when clusterId is set. By default the Camunda client sends its"
                            + " commands, and the job activation of the worker, over the REST API.",
              defaultValue = "http://localhost:8080")
    String restAddress = "http://localhost:8080";

    @Metadata(label = "security",
              description = "The URL of the token endpoint of the OAuth authorization server of a self-managed"
                            + " cluster, such as the token URL of the Keycloak realm. The client gets access tokens from"
                            + " it with the client credentials grant of clientId and clientSecret. Only used when clientId"
                            + " is also set and clusterId is not set.")
    String oAuthAPI;

    @Metadata(label = "security",
              description = "The audience of the token request to oAuthAPI, such as the client id of the Camunda API in"
                            + " the identity provider. By default the grpcAddress. Only used together with oAuthAPI.")
    String oAuthAudience;

    private CamundaService camundaService;

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        OperationName operationName = OperationName.fromValue(remaining);

        Endpoint endpoint = new CamundaEndpoint(uri, this, operationName);
        setProperties(endpoint, parameters);
        return endpoint;
    }

    public CamundaService getCamundaService() {
        return camundaService;
    }

    public String getClusterId() {
        return clusterId;
    }

    /**
     * The cluster ID of a Camunda 8 SaaS cluster. When set, the component connects to Camunda SaaS in the given region
     * with clientId and clientSecret, and ignores grpcAddress, restAddress and oAuthAPI.
     */
    public void setClusterId(String clusterId) {
        this.clusterId = clusterId;
    }

    public String getRegion() {
        return region;
    }

    /**
     * The region of the Camunda 8 SaaS cluster, such as bru-2. Only used with clusterId.
     */
    public void setRegion(String region) {
        this.region = region;
    }

    public String getClientId() {
        return clientId;
    }

    /**
     * The OAuth client ID. With clusterId, the client ID of the Camunda SaaS API client. Without clusterId, it is used
     * only together with oAuthAPI; otherwise the client connects without credentials.
     */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public String getClientSecret() {
        return clientSecret;
    }

    /**
     * The OAuth client secret of clientId.
     */
    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    public String getGrpcAddress() {
        return grpcAddress;
    }

    /**
     * The gRPC address of the Camunda gateway of a self-managed cluster, such as http://localhost:26500 (https:// for
     * TLS). Ignored when clusterId is set. By default the Camunda client sends its commands over the REST API
     * (restAddress) instead. With oAuthAPI, this address is also the audience of the token request, unless
     * oAuthAudience is set.
     */
    public void setGrpcAddress(String grpcAddress) {
        this.grpcAddress = grpcAddress;
    }

    public String getRestAddress() {
        return restAddress;
    }

    /**
     * The REST API address of a self-managed cluster, such as http://localhost:8080 (https:// for TLS). Ignored when
     * clusterId is set. By default the Camunda client sends its commands, and the job activation of the worker, over
     * the REST API.
     */
    public void setRestAddress(String restAddress) {
        this.restAddress = restAddress;
    }

    public String getOAuthAPI() {
        return oAuthAPI;
    }

    /**
     * The URL of the token endpoint of the OAuth authorization server of a self-managed cluster, such as the token URL
     * of the Keycloak realm. The client gets access tokens from it with the client credentials grant of clientId and
     * clientSecret. Only used when clientId is also set and clusterId is not set.
     */
    public void setOAuthAPI(String oAuthAPI) {
        this.oAuthAPI = oAuthAPI;
    }

    public String getOAuthAudience() {
        return oAuthAudience;
    }

    /**
     * The audience of the token request to oAuthAPI, such as the client id of the Camunda API in the identity provider.
     * By default the grpcAddress. Only used together with oAuthAPI.
     */
    public void setOAuthAudience(String oAuthAudience) {
        this.oAuthAudience = oAuthAudience;
    }

    /**
     * The audience of the token request to oAuthAPI: oAuthAudience, or else the gRPC address.
     */
    String tokenAudience() {
        return oAuthAudience != null ? oAuthAudience : grpcAddress;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (camundaService == null) {
            CamundaClient client = buildClient();
            camundaService = new CamundaService(client);
        }
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();

        if (camundaService != null) {
            camundaService.doStop();
            camundaService = null;
        }
    }

    private CamundaClient buildClient() {
        if (clusterId != null) {
            return CamundaClient.newCloudClientBuilder()
                    .withClusterId(clusterId)
                    .withClientId(clientId)
                    .withClientSecret(clientSecret)
                    .withRegion(region)
                    .build();
        }

        CamundaClientBuilder builder = CamundaClient.newClientBuilder()
                .grpcAddress(URI.create(grpcAddress))
                .restAddress(URI.create(restAddress));

        if (clientId != null && oAuthAPI != null) {
            builder.credentialsProvider(
                    new OAuthCredentialsProviderBuilder()
                            .authorizationServerUrl(oAuthAPI)
                            .audience(tokenAudience())
                            .clientId(clientId)
                            .clientSecret(clientSecret)
                            .build());
        }

        return builder.build();
    }
}
