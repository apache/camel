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

import org.apache.camel.component.braintree.internal.BraintreeApiName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BraintreeComponentNpeTest {

    /**
     * CAMEL-27970: BraintreeComponent.getGateway() must throw a clear IllegalStateException (not an NPE from
     * ConcurrentHashMap) when neither accessToken nor merchantId is configured.
     */
    @Test
    void testGetGatewayNullMerchantIdThrowsIllegalStateException() {
        BraintreeConfiguration configuration = new BraintreeConfiguration();
        // accessToken is null, merchantId is null — both credentials missing

        BraintreeComponent component = new BraintreeComponent();
        component.createEndpoint("braintree:clientToken", "generate", BraintreeApiName.CLIENT_TOKEN, configuration);

        IllegalStateException ex = assertThrows(
                IllegalStateException.class,
                () -> component.getGateway(configuration),
                "Expected IllegalStateException when merchantId is null");
        assertTrue(ex.getMessage().contains("accessToken") || ex.getMessage().contains("merchantId"),
                "Exception message should mention required credentials, got: " + ex.getMessage());
    }
}
