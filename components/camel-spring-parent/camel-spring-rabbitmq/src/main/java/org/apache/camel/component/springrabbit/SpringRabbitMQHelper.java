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
package org.apache.camel.component.springrabbit;

import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;

public final class SpringRabbitMQHelper {

    private SpringRabbitMQHelper() {
    }

    public static boolean isDefaultExchange(String exchangeName) {
        return exchangeName == null || exchangeName.isEmpty()
                || exchangeName.equalsIgnoreCase(SpringRabbitMQConstants.DEFAULT_EXCHANGE_NAME);
    }

    /**
     * Whether the connection factory is a {@link CachingConnectionFactory} in {@code CONNECTION} cache mode, which
     * opens a connection per consumer and per declaration instead of sharing one connection.
     */
    public static boolean isConnectionCacheMode(ConnectionFactory connectionFactory) {
        return connectionFactory instanceof CachingConnectionFactory ccf
                && ccf.getCacheMode() == CachingConnectionFactory.CacheMode.CONNECTION;
    }
}
