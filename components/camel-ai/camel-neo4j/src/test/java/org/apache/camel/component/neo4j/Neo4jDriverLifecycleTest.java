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
package org.apache.camel.component.neo4j;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.Producer;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The endpoint closes the driver it creates from databaseUrl and the credentials when it stops, and leaves a driver of
 * the option or the registry open. The driver connects lazily, so no Neo4j server is needed.
 */
class Neo4jDriverLifecycleTest {

    // nothing listens on this port: the driver does not connect before a query runs
    private static final String URL = "bolt://localhost:7999";

    private CamelContext context;

    @BeforeEach
    void startContext() {
        context = new DefaultCamelContext();
        context.start();
    }

    @AfterEach
    void stopContext() {
        context.stop();
    }

    @Test
    void theDriverTheEndpointCreatesIsClosedOnStop() throws Exception {
        Neo4jEndpoint endpoint = context.getEndpoint(
                "neo4j:test?databaseUrl=" + URL + "&username=neo4j&password=secret", Neo4jEndpoint.class);
        Producer producer = endpoint.createProducer();
        producer.start();
        Driver driver = endpoint.getDriver();
        try (Session session = driver.session()) {
            assertThat(session).isNotNull();
        }

        producer.stop();
        endpoint.stop();

        assertThatThrownBy(driver::session).isInstanceOf(IllegalStateException.class);

        // a restarted endpoint creates a new driver
        endpoint.start();
        assertThat(endpoint.getDriver()).isNotSameAs(driver);
        endpoint.stop();
    }

    @Test
    void theDriverOfTheRegistryIsNotClosed() throws Exception {
        AtomicInteger closed = new AtomicInteger();
        context.getRegistry().bind("myDriver", fakeDriver(closed));

        Neo4jEndpoint endpoint = context.getEndpoint("neo4j:test?driver=#myDriver", Neo4jEndpoint.class);
        Producer producer = endpoint.createProducer();
        producer.start();
        producer.stop();
        endpoint.stop();

        assertThat(closed).hasValue(0);
    }

    @Test
    void withoutCredentialsTheProducerStarts() throws Exception {
        Neo4jEndpoint endpoint = context.getEndpoint("neo4j:test?databaseUrl=" + URL, Neo4jEndpoint.class);
        Producer producer = endpoint.createProducer();

        assertThatCode(producer::start).doesNotThrowAnyException();
        assertThat(endpoint.getDriver()).isNotNull();

        producer.stop();
        endpoint.stop();
    }

    @Test
    void usernameWithoutPasswordFailsToStart() throws Exception {
        Neo4jEndpoint endpoint = context.getEndpoint("neo4j:test?databaseUrl=" + URL + "&username=neo4j",
                Neo4jEndpoint.class);
        Producer producer = endpoint.createProducer();

        assertThatThrownBy(producer::start)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Basic authentication needs both username and password, but only username is set");
    }

    private static Driver fakeDriver(AtomicInteger closed) {
        return (Driver) Proxy.newProxyInstance(Driver.class.getClassLoader(), new Class<?>[] { Driver.class },
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "close":
                            closed.incrementAndGet();
                            return null;
                        case "equals":
                            return proxy == args[0];
                        case "hashCode":
                            return System.identityHashCode(proxy);
                        case "toString":
                            return "Driver (test)";
                        default:
                            throw new UnsupportedOperationException(method.getName());
                    }
                });
    }
}
