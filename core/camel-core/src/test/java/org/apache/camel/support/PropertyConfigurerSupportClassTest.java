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
package org.apache.camel.support;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.NoTypeConversionAvailableException;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.support.component.PropertyConfigurerSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * An unknown class name in an option of type Class must say that the class is not found, and not that a type converter
 * is missing (CAMEL-28729).
 */
public class PropertyConfigurerSupportClassTest extends ContextTestSupport {

    @Test
    public void testUnknownClassName() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> PropertyConfigurerSupport.property(context, Class.class, "Foo"));
        assertEquals("Class 'Foo' not found on the classpath (use the fully qualified class name)", e.getMessage());
        // PropertyBindingException reports the message of the deepest cause, so a cause would hide this message
        assertNull(e.getCause());
    }

    @Test
    public void testKnownClassName() {
        assertEquals(ContextTestSupport.class,
                PropertyConfigurerSupport.property(context, Class.class, ContextTestSupport.class.getName()));
    }

    @Test
    public void testOtherTypeStillReportsMissingTypeConverter() {
        RuntimeCamelException e = assertThrows(RuntimeCamelException.class,
                () -> PropertyConfigurerSupport.property(context, ContextTestSupport.class, "Foo"));
        assertInstanceOf(NoTypeConversionAvailableException.class, e.getCause());
    }
}
