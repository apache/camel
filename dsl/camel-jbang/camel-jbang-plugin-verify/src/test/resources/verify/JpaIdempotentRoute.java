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

// E1 of design/verify.adoc, in the shape of the jpa-idempotent-repository example of camel-quarkus-examples:
// a Quarkus route whose idempotent repository is a CDI producer method in the same source. Read as text by the tests.

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Named;
import jakarta.persistence.EntityManagerFactory;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.processor.idempotent.jpa.JpaMessageIdRepository;
import org.apache.camel.spi.IdempotentRepository;

@ApplicationScoped
public class JpaIdempotentRoute extends RouteBuilder {

    @Produces
    @ApplicationScoped
    @Named("jpaIdempotentRepository")
    public IdempotentRepository jpaIdempotentRepository(EntityManagerFactory entityManagerFactory) {
        return new JpaMessageIdRepository(entityManagerFactory, "JpaIdempotentRoute");
    }

    @Override
    public void configure() {
        from("file:target/input-files")
                .log("Received ${body}")
                .idempotentConsumer(body()).idempotentRepository("jpaIdempotentRepository")
                .log("Calling the costly API with ${body}")
                .to("http:costly-api-call");
    }
}
