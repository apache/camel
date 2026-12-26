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
package org.apache.camel.builder.endpoint;

import org.apache.camel.builder.EndpointConsumerBuilder;
import org.apache.camel.builder.EndpointProducerBuilder;
import org.apache.camel.builder.endpoint.dsl.JpaEndpointBuilderFactory;
import org.junit.jupiter.api.Test;

import static org.apache.camel.builder.endpoint.StaticEndpointBuilders.jpa;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The producer uses the parameters option too, so it must be on the producer builder, and not only on the consumer
 * builder.
 */
class JpaParametersTest {

    private static final String NAMED_QUERY = "findAllCustomersWithName";

    @Test
    void testParametersOnProducer() {
        // the declared types select the builder: this does not compile when parameters is only on another builder
        JpaEndpointBuilderFactory.JpaEndpointProducerBuilder producer = jpa("com.example.Customer").namedQuery(NAMED_QUERY);
        EndpointProducerBuilder builder = producer.advanced().parameters("custName", "${header.name}");

        assertEquals("jpa://com.example.Customer?namedQuery=findAllCustomersWithName&parameters.custName=${header.name}",
                builder.getRawUri());
    }

    @Test
    void testParametersOnConsumer() {
        JpaEndpointBuilderFactory.JpaEndpointConsumerBuilder consumer = jpa("com.example.Customer").namedQuery(NAMED_QUERY);
        EndpointConsumerBuilder builder = consumer.advanced().parameters("custName", "Willem");

        assertEquals("jpa://com.example.Customer?namedQuery=findAllCustomersWithName&parameters.custName=Willem",
                builder.getRawUri());
    }
}
