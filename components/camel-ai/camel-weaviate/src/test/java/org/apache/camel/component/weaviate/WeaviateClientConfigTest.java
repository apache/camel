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
package org.apache.camel.component.weaviate;

import io.weaviate.client6.v1.api.Config;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-27796: the scheme, host and ports of the client built from the host, scheme and grpcPort options.
 */
class WeaviateClientConfigTest extends CamelTestSupport {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "localhost                | http  |       |       | http  | localhost | 8080 | localhost      | 50051",
            "localhost:7979           | http  |       |       | http  | localhost | 7979 | localhost      | 50051",
            "localhost                | https |       |       | https | localhost | 443  | localhost      | 443",
            "localhost:8443           | https |       |       | https | localhost | 8443 | localhost      | 443",
            "localhost                | https |       | 50052 | https | localhost | 443  | localhost      | 50052",
            "localhost                | http  | grpc  |       | http  | localhost | 8080 | grpc           | 50051",
            "https://localhost        | http  |       |       | https | localhost | 443  | localhost      | 443",
            "http://localhost:7979    | https |       |       | http  | localhost | 7979 | localhost      | 50051",
            "[::1]:7979               | http  |       |       | http  | [::1]     | 7979 | [::1]          | 50051",
            "[::1]                    | http  |       |       | http  | [::1]     | 8080 | [::1]          | 50051",
            "::1                      | http  |       |       | http  | [::1]     | 8080 | [::1]          | 50051",
            "https://[::1]:8443       | http  |       |       | https | [::1]     | 8443 | [::1]          | 443" })
    void clientConfig(
            String host, String schemeOption, String grpcHostOption, Integer grpcPortOption,
            String scheme, String httpHost, int httpPort, String grpcHost, int grpcPort) {
        WeaviateVectorDbEndpoint endpoint = context.getEndpoint("weaviate:Articles", WeaviateVectorDbEndpoint.class);
        endpoint.getConfiguration().setHost(host);
        endpoint.getConfiguration().setScheme(schemeOption);
        // only the options of the row, so that the others keep the defaults of the configuration
        if (grpcHostOption != null) {
            endpoint.getConfiguration().setGrpcHost(grpcHostOption);
        }
        if (grpcPortOption != null) {
            endpoint.getConfiguration().setGrpcPort(grpcPortOption);
        }

        Config config = endpoint.createClientConfig();

        assertThat(config.scheme()).isEqualTo(scheme);
        assertThat(config.httpHost()).isEqualTo(httpHost);
        assertThat(config.httpPort()).isEqualTo(httpPort);
        assertThat(config.grpcHost()).isEqualTo(grpcHost);
        assertThat(config.grpcPort()).isEqualTo(grpcPort);
    }
}
