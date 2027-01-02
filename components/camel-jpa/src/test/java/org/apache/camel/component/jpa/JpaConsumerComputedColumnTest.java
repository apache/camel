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
package org.apache.camel.component.jpa;

import java.util.ArrayList;
import java.util.List;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.examples.MultiSteps;
import org.apache.camel.processor.jpa.AbstractJpaTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A native query can give an entity other values than its row has. The entity must be routed with each JPA provider,
 * and once, as its method with {@link Consumed} marks it. JpaConsumerChangedEntityTest has more tests, only with
 * Hibernate.
 */
class JpaConsumerComputedColumnTest extends AbstractJpaTest {

    private final List<String> routed = new ArrayList<>();

    @Test
    void entitiesAreRoutedOnce() throws Exception {
        for (String address : List.of("a", "b", "c")) {
            saveEntityInDB(new MultiSteps(address));
        }
        JpaConsumer consumer = (JpaConsumer) context.getRoute("computed").getConsumer();

        consumer.poll();
        assertEquals(List.of("A", "B", "C"), routed);

        consumer.poll();
        assertEquals(List.of("A", "B", "C"), routed);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("jpa://" + MultiSteps.class.getName() + "?startScheduler=false&resultClass=" + MultiSteps.class.getName()
                     + "&nativeQuery=select id, upper(address) as address, step from MultiSteps where step = 1 order by address")
                        .routeId("computed")
                        .process(exchange -> routed.add(exchange.getMessage().getBody(MultiSteps.class).getAddress()));
            }
        };
    }

    @Override
    protected String routeXml() {
        return "org/apache/camel/processor/jpa/springJpaRouteTest.xml";
    }

    @Override
    protected String selectAllString() {
        return "select x from " + MultiSteps.class.getName() + " x";
    }
}
