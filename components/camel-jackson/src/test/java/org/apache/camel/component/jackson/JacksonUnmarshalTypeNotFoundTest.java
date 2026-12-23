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
package org.apache.camel.component.jackson;

import org.apache.camel.PropertyBindingException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.model.dataformat.JsonDataFormat;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An unknown unmarshalTypeName must tell the user that the class is not found (CAMEL-28729).
 */
public class JacksonUnmarshalTypeNotFoundTest {

    @Test
    public void testUnmarshalTypeNotFound() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    JsonDataFormat json = new JsonDataFormat();
                    json.setUnmarshalTypeName("Foo");
                    from("direct:start").unmarshal(json).to("mock:result");
                }
            });

            Exception e = assertThrows(Exception.class, context::start);

            PropertyBindingException pbe = ObjectHelper.getException(PropertyBindingException.class, e);
            assertNotNull(pbe);
            assertEquals("unmarshalType", pbe.getPropertyName());
            assertTrue(pbe.getMessage()
                    .endsWith(": Class 'Foo' not found on the classpath (use the fully qualified class name)"),
                    pbe.getMessage());
        }
    }
}
