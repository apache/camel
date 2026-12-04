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

import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;

import static org.junit.jupiter.api.Assertions.assertNotSame;

/**
 * doStop closes the client the endpoint created, so a restart must leave the endpoint with a usable client. It does,
 * because BaseService.init runs doInit again once the service is STOPPED. This test guards that pairing: moving the
 * creation out of doInit, or making it run only once, would leave a restarted endpoint holding a closed client.
 *
 * No client is bound in the registry here on purpose: an autowired one would be treated as user supplied, and the
 * endpoint would neither create nor close it.
 */
public class CwEndpointRestartTest extends CamelTestSupport {

    @Test
    public void aClientTheEndpointOwnsIsRecreatedOnRestart() throws Exception {
        Cw2Endpoint endpoint = context.getEndpoint(
                "aws2-cw://namespace?accessKey=key&secretKey=secret&region=eu-west-1", Cw2Endpoint.class);

        endpoint.start();
        CloudWatchClient beforeRestart = endpoint.getCloudWatchClient();
        endpoint.stop();

        endpoint.start();
        assertNotSame(beforeRestart, endpoint.getCloudWatchClient(),
                "doStop closed the first client, so the restart must leave a new one behind");
        endpoint.stop();
    }
}
