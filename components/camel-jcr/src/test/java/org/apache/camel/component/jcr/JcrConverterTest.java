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
package org.apache.camel.component.jcr;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.Calendar;

import javax.jcr.PropertyType;
import javax.jcr.Value;

import org.apache.camel.TypeConverter;
import org.apache.camel.impl.converter.DefaultTypeConverter;
import org.apache.camel.spi.Injector;
import org.apache.camel.support.ObjectHelper;
import org.apache.camel.support.scan.DefaultPackageScanClassResolver;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.jackrabbit.value.BinaryValue;
import org.apache.jackrabbit.value.BooleanValue;
import org.apache.jackrabbit.value.DateValue;
import org.apache.jackrabbit.value.StringValue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for JCR type conversions ({@link JcrConverter})
 */
public class JcrConverterTest {

    protected TypeConverter converter;

    @BeforeEach
    public void init() {
        converter = new DefaultTypeConverter(
                new DefaultPackageScanClassResolver(),
                new Injector() {
                    @Override
                    public <T> T newInstance(Class<T> type) {
                        return newInstance(type, true);
                    }

                    @Override
                    public <T> T newInstance(Class<T> type, String factoryMethod) {
                        return null;
                    }

                    @Override
                    public <T> T newInstance(Class<T> type, Class<?> factoryClass, String factoryMethod) {
                        return null;
                    }

                    @Override
                    public <T> T newInstance(Class<T> type, boolean postProcessBean) {
                        return ObjectHelper.newInstance(type);
                    }

                    @Override
                    public boolean supportsAutoWiring() {
                        return false;
                    }
                }, true, false);
        ServiceHelper.startService(converter);
    }

    @Test
    public void testBooleanValueConverter() {
        assertJcrConverterAvailable(BooleanValue.class, Boolean.TRUE);
    }

    @Test
    public void testBinaryValueConverter() {
        assertJcrConverterAvailable(BinaryValue.class, new ByteArrayInputStream("test".getBytes()));
    }

    @Test
    public void testDateValueConverter() {
        assertJcrConverterAvailable(DateValue.class, Calendar.getInstance());
    }

    @Test
    public void testStringValueConverter() {
        assertJcrConverterAvailable(StringValue.class, "plain text");
    }

    @Test
    public void testLongValueConverter() throws Exception {
        Long expected = Long.MAX_VALUE;
        Value value = converter.convertTo(Value.class, expected);
        assertNotNull(value);
        assertEquals(PropertyType.LONG, value.getType());
        assertEquals(expected.longValue(), value.getLong());
        assertEquals(expected, converter.convertTo(Long.class, value));
    }

    @Test
    public void testIntegerValueConverter() throws Exception {
        Value value = converter.convertTo(Value.class, Integer.MIN_VALUE);
        assertNotNull(value);
        assertEquals(PropertyType.LONG, value.getType());
        assertEquals((long) Integer.MIN_VALUE, value.getLong());
        assertEquals(Long.valueOf(Integer.MIN_VALUE), converter.convertTo(Long.class, value));
    }

    @Test
    public void testDoubleValueConverter() throws Exception {
        Double expected = -1.25;
        Value value = converter.convertTo(Value.class, expected);
        assertNotNull(value);
        assertEquals(PropertyType.DOUBLE, value.getType());
        assertEquals(expected.doubleValue(), value.getDouble());
        assertEquals(expected, converter.convertTo(Double.class, value));
    }

    @Test
    public void testDecimalValueConverter() throws Exception {
        BigDecimal expected = new BigDecimal("1234567890.123456789");
        Value value = converter.convertTo(Value.class, expected);
        assertNotNull(value);
        assertEquals(PropertyType.DECIMAL, value.getType());
        assertEquals(expected, value.getDecimal());
        assertEquals(expected, converter.convertTo(BigDecimal.class, value));
    }

    private void assertJcrConverterAvailable(Class<?> expected, Object object) {
        Value value = converter.convertTo(Value.class, object);
        assertNotNull(value);
        assertTrue(expected.isAssignableFrom(value.getClass()));
    }

}
