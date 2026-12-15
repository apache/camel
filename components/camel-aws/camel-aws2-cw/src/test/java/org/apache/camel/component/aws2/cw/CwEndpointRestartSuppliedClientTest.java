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
package org.apache.camel.component.aws2.cw;

import org.apache.camel.BindToRegistry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * A client the user supplies is not owned by the endpoint: doStop must not close it, and a restart must keep using it.
 */
public class CwEndpointRestartSuppliedClientTest extends CamelTestSupport {

    @BindToRegistry("amazonCwClient")
    private final CloudWatchClientMock suppliedClient = new CloudWatchClientMock();

    @Test
    public void aClientTheUserSuppliedSurvivesARestart() throws Exception {
        Cw2Endpoint endpoint = context.getEndpoint(
                "aws2-cw://namespace?amazonCwClient=#amazonCwClient", Cw2Endpoint.class);

        endpoint.start();
        assertSame(suppliedClient, endpoint.getCloudWatchClient());
        endpoint.stop();
        assertFalse(suppliedClient.isClosed(), "doStop must not close a client the user supplied");

        endpoint.start();
        assertSame(suppliedClient, endpoint.getCloudWatchClient(),
                "a client the user supplied is never closed, and stays in use after a restart");
        endpoint.stop();
        assertFalse(suppliedClient.isClosed(), "doStop must not close a client the user supplied");
    }
}
