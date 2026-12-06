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
package org.apache.camel.component.alibaba.fc;

import java.util.concurrent.atomic.AtomicReference;

import com.aliyun.fc_open20210406.Client;
import com.aliyun.teaopenapi.models.Config;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;

/**
 * Tests the readTimeout option: the endpoint creates its client with it, and a custom client does not use it. Each test
 * mocks the constructor of the client, so none builds a real client.
 */
class ReadTimeoutTest extends CamelTestSupport {

    private static final String URI = "alibaba-fc:invokeFunction?serviceName=demo-service&functionName=demo-func"
                                      + "&endpoint=12345.cn-hangzhou.fc.aliyuncs.com&accessKey=accessKey&secretKey=secretKey";

    @Test
    void theReadTimeoutOptionSetsTheReadTimeoutOfTheClient() throws Exception {
        FCEndpoint endpoint = context.getEndpoint(URI + "&readTimeout=60000", FCEndpoint.class);

        assertThat(configOfTheCreatedClient(endpoint).getReadTimeout()).isEqualTo(60000);
    }

    @Test
    void aReadTimeoutOfZeroReachesTheClient() throws Exception {
        FCEndpoint endpoint = context.getEndpoint(URI + "&readTimeout=0", FCEndpoint.class);

        // OkHttp takes 0 as no limit
        assertThat(configOfTheCreatedClient(endpoint).getReadTimeout()).isZero();
    }

    @Test
    void aNegativeReadTimeoutNamesTheOption() {
        FCEndpoint endpoint = context.getEndpoint(URI + "&readTimeout=-1", FCEndpoint.class);

        try (MockedConstruction<Client> construction = mockConstruction(Client.class)) {
            assertThatThrownBy(endpoint::initClient)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("The readTimeout option must be 0 or more, but it is -1");
            // the endpoint fails before it creates the client
            assertThat(construction.constructed()).isEmpty();
        }
    }

    @Test
    void aCustomClientDoesNotUseTheReadTimeoutOption() throws Exception {
        Client customClient = mock(Client.class);
        context.getRegistry().bind("customClient", customClient);
        FCEndpoint endpoint = context.getEndpoint(URI + "&readTimeout=60000&fcClient=#customClient", FCEndpoint.class);

        try (MockedConstruction<Client> construction = mockConstruction(Client.class)) {
            assertThat(endpoint.initClient()).isSameAs(customClient);
            // the endpoint creates no client of its own
            assertThat(construction.constructed()).isEmpty();
            // the endpoint does not set the read timeout of the custom client
            assertThat(customClient._readTimeout).isNull();
        }
    }

    /**
     * The config that the endpoint passes to the mocked constructor of its client.
     */
    private static Config configOfTheCreatedClient(FCEndpoint endpoint) throws Exception {
        AtomicReference<Config> config = new AtomicReference<>();
        try (MockedConstruction<Client> construction = mockConstruction(Client.class,
                (client, creation) -> config.set((Config) creation.arguments().get(0)))) {
            Client client = endpoint.initClient();
            assertThat(construction.constructed()).containsExactly(client);
        }
        return config.get();
    }
}
