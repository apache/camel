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
package org.apache.camel.component.jte;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * With precompiled templates, the resource URI is the name of a precompiled template, so a scheme is refused at
 * startup.
 */
class JtePreCompileResourceUriTest {

    @Test
    void schemeIsRefusedWithPreCompile() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            JteComponent jte = new JteComponent();
            jte.setPreCompile(true);
            jte.setWorkDir("target/jte-precompile-resource-uri");
            context.addComponent("jte", jte);
            context.getRegistry().bind("mytemp", "Hello");
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:a").to("jte:ref:mytemp");
                }
            });

            Exception e = assertThrows(Exception.class, context::start);
            Throwable cause = e;
            while (cause.getCause() != null && !(cause instanceof IllegalArgumentException)) {
                cause = cause.getCause();
            }
            assertTrue(cause.getMessage().contains("ref:mytemp has a scheme"), cause.getMessage());
        }
    }
}
