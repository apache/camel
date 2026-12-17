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
package org.apache.camel.converter;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Iterator;

import org.apache.camel.CamelContext;
import org.apache.camel.Converter;
import org.apache.camel.Exchange;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.ObjectHelper;

/**
 * Some core java.lang based <a href="http://camel.apache.org/type-converter.html">Type Converters</a>
 */
@Converter(generateBulkLoader = true)
public final class ObjectConverter {

    /**
     * Utility classes should not have a public constructor.
     */
    private ObjectConverter() {
    }

    /**
     * Converts the given value to a boolean, handling strings or Boolean objects; otherwise returning false if the
     * value could not be converted to a boolean
     */
    @Converter(order = 1)
    public static boolean toBool(Object value) {
        Boolean answer = toBoolean(value);
        if (answer == null) {
            throw new IllegalArgumentException("Cannot convert type: " + value.getClass().getName() + " to boolean");
        }
        return answer;
    }

    /**
     * Converts the given value to a Boolean, handling strings or Boolean objects; otherwise returning null if the value
     * cannot be converted to a boolean
     */
    @Converter(order = 2)
    public static Boolean toBoolean(Object value) {
        return org.apache.camel.util.ObjectHelper.toBoolean(value);
    }

    /**
     * Creates an iterator over the value
     */
    @Converter(order = 3)
    public static Iterator<?> iterator(Object value) {
        return ObjectHelper.createIterator(value);
    }

    /**
     * Creates an iterable over the value
     */
    @Converter(order = 4)
    public static Iterable<?> iterable(Object value) {
        return ObjectHelper.createIterable(value);
    }

    /**
     * Returns the converted value, or null if the value is null
     */
    @Converter(order = 5, allowNull = true)
    public static Byte toByte(Number value) {
        if (org.apache.camel.util.ObjectHelper.isNaN(value)) {
            return null;
        }
        return value.byteValue();
    }

    @Converter(order = 6)
    public static Byte toByte(String value) {
        return Byte.valueOf(value);
    }

    @Converter(order = 7)
    public static Byte toByte(byte[] value, Exchange exchange) {
        String str = new String(value, ExchangeHelper.getCharset(exchange));
        return Byte.valueOf(str);
    }

    @Converter(order = 8)
    public static char[] toCharArray(String value) {
        return value.toCharArray();
    }

    @Converter(order = 9)
    public static char[] toCharArray(byte[] value, Exchange exchange) {
        String str = new String(value, ExchangeHelper.getCharset(exchange));
        return str.toCharArray();
    }

    @Converter(order = 10)
    public static Character toCharacter(String value) {
        return toChar(value);
    }

    @Converter(order = 11)
    public static Character toCharacter(byte[] value) {
        return toChar(value);
    }

    @Converter(order = 12)
    public static char toChar(String value) {
        // must be string with the length of 1
        if (value.length() != 1) {
            throw new IllegalArgumentException("String must have exactly a length of 1: " + value);
        }
        return value.charAt(0);
    }

    @Converter(order = 13)
    public static char toChar(byte[] value) {
        // must be string with the length of 1
        if (value.length != 1) {
            throw new IllegalArgumentException("byte[] must have exactly a length of 1: " + value.length);
        }
        // a byte is signed, so mask to avoid sign extension of values above 127
        return (char) (value[0] & 0xFF);
    }

    @Converter(order = 14)
    public static String fromCharArray(char[] value) {
        return new String(value);
    }

    /**
     * Returns the converted value, or null if the value is null
     */
    @Converter(order = 15)
    public static Class<?> toClass(String value, CamelContext camelContext) {
        // prefer to use class resolver API
        if (camelContext != null) {
            return camelContext.getClassResolver().resolveClass(value);
        } else {
            return org.apache.camel.util.ObjectHelper.loadClass(value);
        }
    }

    /**
     * Returns the converted value, or null if the value is null
     */
    @Converter(order = 16, allowNull = true)
    public static Short toShort(Number value) {
        if (org.apache.camel.util.ObjectHelper.isNaN(value)) {
            return null;
        }
        return value.shortValue();
    }

    @Converter(order = 17)
    public static Short toShort(String value) {
        return Short.valueOf(value);
    }

    @Converter(order = 18)
    public static Short toShort(byte[] value, Exchange exchange) {
        String str = new String(value, ExchangeHelper.getCharset(exchange));
        return Short.valueOf(str);
    }

    /**
     * Returns the converted value, or null if the value is null
     */
    @Converter(order = 19, allowNull = true)
    public static Integer toInteger(Number value) {
        if (org.apache.camel.util.ObjectHelper.isNaN(value)) {
            return null;
        }
        return value.intValue();
    }

    @Converter(order = 20)
    public static Integer toInteger(String value) {
        return Integer.valueOf(value);
    }

    @Converter(order = 21)
    public static Integer toInteger(byte[] value, Exchange exchange) {
        String str = new String(value, ExchangeHelper.getCharset(exchange));
        return Integer.valueOf(str);
    }

    /**
     * Returns the converted value, or null if the value is null
     */
    @Converter(order = 22, allowNull = true)
    public static Long toLong(Number value) {
        if (org.apache.camel.util.ObjectHelper.isNaN(value)) {
            return null;
        }
        return value.longValue();
    }

    @Converter(order = 23)
    public static Long toLong(String value) {
        return Long.valueOf(value);
    }

    @Converter(order = 24)
    public static Long toLong(byte[] value, Exchange exchange) {
        String str = new String(value, ExchangeHelper.getCharset(exchange));
        return Long.valueOf(str);
    }

    /**
     * Returns the converted value, or null if the value is null
     */
    @Converter(order = 25, allowNull = true)
    public static BigInteger toBigInteger(Object value) {
        if (org.apache.camel.util.ObjectHelper.isNaN(value)) {
            return null;
        }
        if (value instanceof String str) {
            return new BigInteger(str);
        }

        if (value instanceof BigInteger bi) {
            return bi;
        } else if (value instanceof BigDecimal bd) {
            return bd.toBigInteger();
        } else if (value instanceof Double || value instanceof Float) {
            // use big decimal to not lose precision for values larger than a long
            return new BigDecimal(((Number) value).doubleValue()).toBigInteger();
        } else if (value instanceof Number number) {
            return BigInteger.valueOf(number.longValue());
        } else {
            return null;
        }
    }

    /**
     * Returns the converted value, or null if the value is null
     */
    @Converter(order = 26)
    public static Float toFloat(Number value) {
        if (org.apache.camel.util.ObjectHelper.isNaN(value)) {
            return Float.NaN;
        }
        return value.floatValue();
    }

    @Converter(order = 27)
    public static Float toFloat(String value) {
        return Float.valueOf(value);
    }

    @Converter(order = 28)
    public static Float toFloat(byte[] value, Exchange exchange) {
        String str = new String(value, ExchangeHelper.getCharset(exchange));
        return Float.valueOf(str);
    }

    /**
     * Returns the converted value, or null if the value is null
     */
    @Converter(order = 29)
    public static Double toDouble(Number value) {
        if (org.apache.camel.util.ObjectHelper.isNaN(value)) {
            return Double.NaN;
        }
        return value.doubleValue();
    }

    @Converter(order = 30)
    public static Double toDouble(String value) {
        return Double.valueOf(value);
    }

    @Converter(order = 31)
    public static Double toDouble(byte[] value, Exchange exchange) {
        String str = new String(value, ExchangeHelper.getCharset(exchange));
        return Double.valueOf(str);
    }

    // add fast type converters from most common used

    @Converter(order = 32)
    public static String toString(Integer value) {
        return value.toString();
    }

    @Converter(order = 33)
    public static String toString(Long value) {
        return value.toString();
    }

    @Converter(order = 34)
    public static String toString(Boolean value) {
        return value.toString();
    }

    @Converter(order = 35)
    public static String toString(StringBuffer value) {
        return value.toString();
    }

    @Converter(order = 36)
    public static String toString(StringBuilder value) {
        return value.toString();
    }

    @Converter(order = 37)
    public static Boolean toBoolean(String value) {
        return org.apache.camel.util.ObjectHelper.toBoolean(value);
    }

    @Converter(order = 38)
    public static Boolean toBoolean(byte[] value, Exchange exchange) {
        String str = new String(value, ExchangeHelper.getCharset(exchange));
        return toBoolean(str);
    }

    @Converter(order = 39)
    public static Number toNumber(String text) {
        // what kind of numeric is it
        boolean decimal = text.indexOf('.') != -1 || text.indexOf('e') != -1 || text.indexOf('E') != -1;
        if (decimal) {
            return Double.parseDouble(text);
        } else {
            // its either a long or integer value (lets just avoid bytes)
            long lon = Long.parseLong(text);
            if (lon >= Integer.MIN_VALUE && lon <= Integer.MAX_VALUE) {
                return (int) lon;
            } else {
                return lon;
            }
        }
    }

    @Converter(order = 40)
    public static Number toNumber(byte[] value, Exchange exchange) {
        String str = new String(value, ExchangeHelper.getCharset(exchange));
        return toNumber(str);
    }

    /**
     * Returns the converted value, or null if the value is null
     */
    @Converter(order = 41, allowNull = true)
    public static BigDecimal toBigDecimal(Object value) {
        if (org.apache.camel.util.ObjectHelper.isNaN(value)) {
            return null;
        }
        if (value instanceof String str) {
            return new BigDecimal(str);
        }

        if (value instanceof BigDecimal bd) {
            return bd;
        } else if (value instanceof BigInteger bi) {
            return new BigDecimal(bi);
        } else if (value instanceof Double d) {
            return BigDecimal.valueOf(d);
        } else if (value instanceof Float f) {
            // Widening 0.1f to double would change its decimal representation.
            return new BigDecimal(f.toString());
        } else if (value instanceof Number number) {
            return BigDecimal.valueOf(number.longValue());
        } else {
            return null;
        }
    }

    @Converter(order = 42)
    public static StringBuffer toStringBuffer(String value) {
        return new StringBuffer(value);
    }

    @Converter(order = 43)
    public static StringBuilder toStringBuilder(String value) {
        return new StringBuilder(value);
    }

}
