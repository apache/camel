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
package org.apache.camel.component.bean.validator;

import jakarta.validation.ValidatorFactory;

import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.condition.OS.AIX;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

/**
 * Regression test for CAMEL-27870: a {@link ValidatorFactory} built by the endpoint must be closed when the producer
 * stops; a user-supplied factory must not be closed (the caller owns its lifecycle).
 */
@DisabledOnOs(AIX)
class ValidatorFactoryLeakTest extends CamelTestSupport {

    /**
     * When no validatorFactory is configured, the endpoint builds one and the producer owns it. The factory must be
     * closed when the producer stops.
     */
    @Test
    void producerOwnsAndClosesBuiltFactory() throws Exception {
        BeanValidatorEndpoint endpoint = context.getEndpoint("bean-validator:dummy", BeanValidatorEndpoint.class);
        BeanValidatorProducer producer = (BeanValidatorProducer) endpoint.createProducer();

        assertTrue(producer.isOwnedValidatorFactory(), "producer should own the built factory");

        ValidatorFactory factory = spy(producer.getValidatorFactory());
        producer.setValidatorFactory(factory);

        producer.start();
        producer.stop();

        verify(factory).close();
    }

    /**
     * When a validatorFactory is supplied by the user, the producer does not own it and must not close it on stop.
     */
    @Test
    void producerDoesNotCloseUserSuppliedFactory() throws Exception {
        ValidatorFactory userFactory = mock(ValidatorFactory.class);

        BeanValidatorEndpoint endpoint = context.getEndpoint("bean-validator:dummy", BeanValidatorEndpoint.class);
        endpoint.setValidatorFactory(userFactory);

        BeanValidatorProducer producer = (BeanValidatorProducer) endpoint.createProducer();

        assertFalse(producer.isOwnedValidatorFactory(), "producer must not own a user-supplied factory");

        producer.start();
        producer.stop();

        verify(userFactory, never()).close();
    }
}
