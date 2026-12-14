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

package org.apache.camel.test.infra.pulsar.common;

public final class PulsarProperties {
    public static final String PULSAR_BROKER_URL = "pulsar.broker.url";
    public static final String PULSAR_ADMIN_URL = "pulsar.admin.url";
    public static final String PULSAR_CONTAINER = "pulsar.container";

    /**
     * The host port of the admin (HTTP) port of the container in fixed port mode (camel infra run), so that it does
     * not clash with the other services that listen on 8080
     */
    public static final int DEFAULT_ADMIN_HOST_PORT = 8089;

    private PulsarProperties() {

    }
}
