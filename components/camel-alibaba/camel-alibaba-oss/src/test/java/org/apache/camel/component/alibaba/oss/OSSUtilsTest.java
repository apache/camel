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
package org.apache.camel.component.alibaba.oss;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.models.ListBucketsRequest;
import org.apache.camel.component.alibaba.common.models.ServiceKeys;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OSSUtilsTest {

    @Test
    void createClientPrefersTheKeysOfTheEndpointOverTheServiceKeys() throws Exception {
        OSSEndpoint endpoint = new OSSEndpoint();
        endpoint.setAccessKey("access-key-of-the-endpoint");
        endpoint.setSecretKey("secret-key-of-the-endpoint");
        endpoint.setServiceKeys(new ServiceKeys("access-key-of-the-service-keys", "secret-key-of-the-service-keys"));

        assertThat(accessKeyIdOfOneRequest(endpoint)).isEqualTo("access-key-of-the-endpoint");
    }

    @Test
    void createClientPrefersTheKeysOfTheEndpointOverEmptyServiceKeys() throws Exception {
        OSSEndpoint endpoint = new OSSEndpoint();
        endpoint.setAccessKey("access-key-of-the-endpoint");
        endpoint.setSecretKey("secret-key-of-the-endpoint");
        endpoint.setServiceKeys(new ServiceKeys("", ""));

        assertThat(accessKeyIdOfOneRequest(endpoint)).isEqualTo("access-key-of-the-endpoint");
    }

    @Test
    void createClientTakesTheServiceKeysWhenTheEndpointHasNoKeys() throws Exception {
        OSSEndpoint endpoint = new OSSEndpoint();
        endpoint.setServiceKeys(new ServiceKeys("access-key-of-the-service-keys", "secret-key-of-the-service-keys"));

        assertThat(accessKeyIdOfOneRequest(endpoint)).isEqualTo("access-key-of-the-service-keys");
    }

    @Test
    void createClientMissingAccessKey() {
        OSSEndpoint endpoint = new OSSEndpoint();
        endpoint.setSecretKey("sk");
        endpoint.setRegion("cn-hangzhou");

        assertThatThrownBy(() -> OSSUtils.createClient(endpoint))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Authentication parameter 'access key (AK)' not found");
    }

    @Test
    void createClientMissingSecretKey() {
        OSSEndpoint endpoint = new OSSEndpoint();
        endpoint.setAccessKey("ak");
        endpoint.setRegion(FakeOssServer.REGION);

        assertThatThrownBy(() -> OSSUtils.createClient(endpoint))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Authentication parameter 'secret key (SK)' not found");
    }

    @Test
    void createClientMissingRegionAndEndpoint() {
        OSSEndpoint endpoint = new OSSEndpoint();
        endpoint.setAccessKey("ak");
        endpoint.setSecretKey("sk");

        assertThatThrownBy(() -> OSSUtils.createClient(endpoint))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Region is mandatory to create the client, also when the endpoint option is set");
    }

    /**
     * Points the endpoint to a local server and its region, and sends one request with the client that
     * OSSUtils.createClient creates. Returns the AccessKey ID of that request.
     */
    private static String accessKeyIdOfOneRequest(OSSEndpoint endpoint) throws Exception {
        try (FakeOssServer server = new FakeOssServer()) {
            endpoint.setEndpoint(server.address());
            endpoint.setRegion(FakeOssServer.REGION);
            try (OSSClient client = OSSUtils.createClient(endpoint)) {
                client.listBuckets(ListBucketsRequest.newBuilder().build());
            }
            assertThat(server.requests()).hasSize(1);
            return server.requests().get(0).accessKeyId();
        }
    }
}
