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
package org.apache.camel.component.dapr;

import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DaprConfigurationOptionsProxyTest extends CamelTestSupport {

    @Test
    void testIfCorrectOptionsReturnedCorrectly() {
        final DaprConfiguration configuration = new DaprConfiguration();

        // first case: when exchange is set
        final Exchange exchange = new DefaultExchange(context);
        final DaprConfigurationOptionsProxy configurationOptionsProxy = new DaprConfigurationOptionsProxy(configuration);

        exchange.getIn().setHeader(DaprConstants.METHOD_TO_INVOKE, "exchangeMethod");
        configuration.setMethodToInvoke("configMethod");

        assertEquals("exchangeMethod", configurationOptionsProxy.getMethodToInvoke(exchange));

        // second class: exchange is empty
        exchange.getIn().setHeader(DaprConstants.METHOD_TO_INVOKE, null);

        assertEquals("configMethod", configurationOptionsProxy.getMethodToInvoke(exchange));

        // third class: if no option at all
        configuration.setMethodToInvoke(null);

        assertNull(configurationOptionsProxy.getMethodToInvoke(exchange));
    }

    @Test
    void getWorkflowIOOptionAppliesWhenTheHeaderIsMissing() {
        final DaprConfiguration configuration = new DaprConfiguration();
        final DaprConfigurationOptionsProxy configurationOptionsProxy = new DaprConfigurationOptionsProxy(configuration);
        final Exchange exchange = new DefaultExchange(context);

        assertFalse(configurationOptionsProxy.getWorkflowIO(exchange));

        configuration.setGetWorkflowIO(true);
        assertTrue(configurationOptionsProxy.getWorkflowIO(exchange));

        // the header still takes precedence, also when it is false
        exchange.getIn().setHeader(DaprConstants.GET_WORKFLOW_IO, false);
        assertFalse(configurationOptionsProxy.getWorkflowIO(exchange));

        configuration.setGetWorkflowIO(false);
        exchange.getIn().setHeader(DaprConstants.GET_WORKFLOW_IO, "true");
        assertTrue(configurationOptionsProxy.getWorkflowIO(exchange));
    }

    @Test
    void secretStoreAndKeyHeadersApplyToTheSecretOperationOnlyWhenAllowed() {
        final DaprConfiguration configuration = new DaprConfiguration();
        configuration.setSecretStore("configStore");
        configuration.setKey("configKey");
        final DaprConfigurationOptionsProxy configurationOptionsProxy = new DaprConfigurationOptionsProxy(configuration);

        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(DaprConstants.SECRET_STORE, "headerStore");
        exchange.getIn().setHeader(DaprConstants.KEY, "headerKey");

        // by default, the secret operation uses the endpoint, and the state operations still use the key header
        assertEquals("configStore", configurationOptionsProxy.getSecretStore(exchange));
        assertEquals("configKey", configurationOptionsProxy.getSecretKey(exchange));
        assertEquals("headerKey", configurationOptionsProxy.getKey(exchange));

        configuration.setAllowSecretStoreAndKeyFromHeaders(true);

        assertEquals("headerStore", configurationOptionsProxy.getSecretStore(exchange));
        assertEquals("headerKey", configurationOptionsProxy.getSecretKey(exchange));
    }

    @Test
    void metadataHeaderAppliesToTheSecretOperationOnlyWhenAllowed() {
        final DaprConfiguration configuration = new DaprConfiguration();
        configuration.setMetadata(Map.of("namespace", "config"));
        final DaprConfigurationOptionsProxy configurationOptionsProxy = new DaprConfigurationOptionsProxy(configuration);

        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(DaprConstants.METADATA, Map.of("namespace", "header"));

        // by default, the secret operation uses the endpoint, and the other operations still use the header
        assertEquals(Map.of("namespace", "config"), configurationOptionsProxy.getSecretMetadata(exchange));
        assertEquals(Map.of("namespace", "header"), configurationOptionsProxy.getMetadata(exchange));

        configuration.setAllowSecretStoreAndKeyFromHeaders(true);

        assertEquals(Map.of("namespace", "header"), configurationOptionsProxy.getSecretMetadata(exchange));

        // without a header, every operation uses the endpoint
        exchange.getIn().removeHeader(DaprConstants.METADATA);
        assertEquals(Map.of("namespace", "config"), configurationOptionsProxy.getMetadata(exchange));
    }
}
