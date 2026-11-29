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
package org.apache.camel.test.infra.ibmmq.services;

import org.apache.camel.test.infra.common.services.InfrastructureService;
import org.apache.camel.test.infra.ibmmq.common.IbmMQProperties;

/**
 * Test infra service for IBM MQ.
 */
// Credentials are intentional test-only fixtures for testcontainer services — no security risk
@SuppressWarnings("java:S2068")
public interface IbmMQInfraService extends InfrastructureService {

    String channel();

    String queueManager();

    int listenerPort();

    default String host() {
        return "localhost";
    }

    default int port() {
        return listenerPort();
    }

    default String username() {
        return IbmMQProperties.DEFAULT_APP_USER;
    }

    default String password() {
        return IbmMQProperties.DEFAULT_APP_PASSWORD;
    }

    default String uiUrl() {
        return null;
    }
}
