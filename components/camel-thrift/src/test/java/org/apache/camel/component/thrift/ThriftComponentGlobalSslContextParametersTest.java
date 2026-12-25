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
package org.apache.camel.component.thrift;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The global SSL context parameters apply to an endpoint whose negotiationType SSL is set as an endpoint option.
 */
class ThriftComponentGlobalSslContextParametersTest {

    private static final String URI = "thrift://localhost:1101/org.apache.camel.component.thrift.generated.Calculator"
                                      + "?synchronous=true&method=ping";

    @Test
    void globalSslContextParametersApplyToSslEndpoint() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            SSLContextParameters global = new SSLContextParameters();
            context.setSSLContextParameters(global);
            context.getComponent("thrift", ThriftComponent.class).setUseGlobalSslContextParameters(true);

            ThriftEndpoint endpoint = context.getEndpoint(URI + "&negotiationType=SSL", ThriftEndpoint.class);

            assertSame(global, endpoint.getConfiguration().getSslParameters());
        }
    }

    @Test
    void endpointSslParametersWinOverGlobal() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            SSLContextParameters own = new SSLContextParameters();
            context.getRegistry().bind("ownSsl", own);
            context.setSSLContextParameters(new SSLContextParameters());
            context.getComponent("thrift", ThriftComponent.class).setUseGlobalSslContextParameters(true);

            ThriftEndpoint endpoint
                    = context.getEndpoint(URI + "&negotiationType=SSL&sslParameters=#ownSsl", ThriftEndpoint.class);

            assertSame(own, endpoint.getConfiguration().getSslParameters());
        }
    }

    @Test
    void globalSslContextParametersNotUsedWhenDisabled() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.setSSLContextParameters(new SSLContextParameters());

            ThriftEndpoint endpoint = context.getEndpoint(URI + "&negotiationType=SSL", ThriftEndpoint.class);

            assertNull(endpoint.getConfiguration().getSslParameters());
        }
    }

    @Test
    void globalSslContextParametersNotUsedWithoutSsl() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.setSSLContextParameters(new SSLContextParameters());
            context.getComponent("thrift", ThriftComponent.class).setUseGlobalSslContextParameters(true);

            ThriftEndpoint endpoint = context.getEndpoint(URI, ThriftEndpoint.class);

            assertNull(endpoint.getConfiguration().getSslParameters());
        }
    }
}
