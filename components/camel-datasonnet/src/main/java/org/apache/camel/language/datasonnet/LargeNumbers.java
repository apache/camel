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
package org.apache.camel.language.datasonnet;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.datasonnet.document.DefaultDocument;
import com.datasonnet.document.Document;
import com.datasonnet.document.MediaType;
import com.datasonnet.jsonnet.Val;
import com.datasonnet.plugins.DefaultJSONFormatPlugin;
import com.datasonnet.plugins.DefaultPlainTextFormatPlugin;
import com.datasonnet.plugins.DefaultXMLFormatPlugin$;
import com.datasonnet.plugins.javaplugin.DefaultJavaFormatPlugin;
import com.datasonnet.spi.DataFormatPlugin;
import com.datasonnet.spi.PluginException;
import com.datasonnet.spi.ujsonUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import ujson.Value;

import static scala.jdk.javaapi.CollectionConverters.asJava;

/**
 * Keeps the numbers of a JSON document or a Java object that DataSonnet cannot hold.
 * <p>
 * A number in DataSonnet is a double, which has not all the integers from 2^53 on. When DataSonnet reads JSON it turns
 * every number of more than 15 digits, also one that a double can hold, into a text with an internal marker, which it
 * writes as is in JSON. When it reads a Java object it rounds every number to a double.
 * <p>
 * Here a number below 2^53 is read as a number (a decimal is rounded to the nearest double). Any other number of more
 * than 15 digits is carried through the script as a text: its digits between two characters that Unicode reserves for
 * internal use. When the result is written it is a number again, with all its digits, and in a longer text (such as
 * {@code 'id-' + body.id}) it is its digits. A script cannot calculate with such a number: that fails, instead of
 * giving a wrong number.
 */
final class LargeNumbers {

    private static final char START = '\uFDD0';
    private static final char END = '\uFDD1';
    // sorts before the decimal point, so 123 is less than 123.4; the % makes number % 10 fail, which formats a text in
    // DataSonnet, and would give the number itself
    private static final String END_OF_DIGITS = "!%";
    // the character for zero digits, see mark
    private static final char ZERO_LENGTH = '\u7000';

    // how DataSonnet marks an integer that it converts to a Long or BigInteger
    private static final String DATASONNET_MARKER = "__LARGE_INT__";

    // a double has all the digits of a number with up to 15 digits
    private static final int MAX_SAFE_DIGITS = 15;
    private static final BigDecimal MAX_SAFE_INTEGER = new BigDecimal(1L << 53);
    // the most zeros to add to the digits of a number with an exponent
    private static final int MAX_EXPONENT = 400;

    private static final String NUMBER = "-?\\d+(?:\\.\\d+)?";
    private static final Pattern MARKED
            = Pattern.compile(START + ".(?:\\d+(?=-))?(" + NUMBER + ")" + END_OF_DIGITS + END);
    private static final Pattern DATASONNET_MARKED = Pattern.compile(DATASONNET_MARKER + "(" + NUMBER + ")");
    private static final Pattern NUMERIC = Pattern.compile("[-+]?[\\d.]+(?:[eE][-+]?\\d+)?");

    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.USE_BIG_INTEGER_FOR_INTS)
            .build();

    private enum Target {
        JSON,
        /** Written from Java objects. */
        JAVA,
        /** Every value is written as text. */
        TEXT
    }

    private LargeNumbers() {
    }

    /**
     * Lets the data formats of DataSonnet keep large numbers.
     */
    static void extendPlugins(List<DataFormatPlugin> plugins) {
        plugins.replaceAll(plugin -> new LargeNumberPlugin(
                plugin.getClass() == DefaultJavaFormatPlugin.class ? new JavaFormatPlugin() : plugin));
    }

    /**
     * The large number that the text of a DataSonnet value stands for, or null when it is an ordinary text.
     */
    static BigDecimal valueOf(String text) {
        if (text.isEmpty() || text.charAt(0) != START) {
            return null;
        }
        Matcher matcher = MARKED.matcher(text);
        return matcher.matches() ? new BigDecimal(matcher.group(1)) : null;
    }

    /**
     * The DataSonnet value of a number: a number when it is below 2^53, else the text that keeps all its digits.
     */
    static Val toVal(BigDecimal number) {
        if (number.abs().compareTo(MAX_SAFE_INTEGER) < 0 || number.scale() < -MAX_EXPONENT
                || number.precision() > 2 * MAX_EXPONENT) {
            return new Val.Num(number.doubleValue());
        }
        return new Val.Str(mark(number.scale() < 0 ? number.setScale(0) : number));
    }

    private static Value read(String json) {
        try {
            JsonNode node = mark(MAPPER.readTree(json));
            return ujsonUtils.read(ujson.Readable.fromString(MAPPER.writeValueAsString(node)), false);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Failed to parse JSON: " + e.getMessage(), e);
        }
    }

    private static JsonNode mark(JsonNode node) {
        if (node instanceof ObjectNode object) {
            object.properties().forEach(e -> e.setValue(mark(e.getValue())));
        } else if (node instanceof ArrayNode array) {
            for (int i = 0; i < array.size(); i++) {
                array.set(i, mark(array.get(i)));
            }
        } else if (isLarge(node)) {
            return new TextNode(mark(node.decimalValue()));
        }
        return node;
    }

    private static boolean isLarge(JsonNode node) {
        // a double or float of a Java object is a number that DataSonnet can hold
        if (!node.isNumber() || node.isDouble() || node.isFloat()) {
            return false;
        }
        BigDecimal number = node.decimalValue();
        return number.precision() > MAX_SAFE_DIGITS && number.scale() >= -MAX_EXPONENT
                && number.precision() < ZERO_LENGTH - MAX_EXPONENT
                && number.abs().compareTo(MAX_SAFE_INTEGER) >= 0;
    }

    // The digits start with a character for the length of the integer part, so that the texts sort as the numbers: more
    // digits is greater, and for a negative number less. A negative number also has the nines' complement of its digits,
    // which sorts the other way around.
    private static String mark(BigDecimal number) {
        String digits = (number.scale() > 0 ? number.stripTrailingZeros() : number).toPlainString();
        int length = number.precision() - number.scale();
        StringBuilder answer = new StringBuilder().append(START);
        if (number.signum() < 0) {
            answer.append((char) (ZERO_LENGTH - length));
            digits.chars().skip(1).takeWhile(Character::isDigit).forEach(c -> answer.append((char) ('9' - c + '0')));
        } else {
            answer.append((char) (ZERO_LENGTH + length));
        }
        return answer.append(digits).append(END_OF_DIGITS).append(END).toString();
    }

    private static boolean isMarked(Value value) {
        if (value instanceof ujson.Str text) {
            return isMarked(text.value()) || text.value().startsWith(DATASONNET_MARKER);
        } else if (value instanceof ujson.Arr array) {
            for (Value item : asJava(array.value())) {
                if (isMarked(item)) {
                    return true;
                }
            }
        } else if (value instanceof ujson.Obj object) {
            for (var entry : asJava(object.value()).entrySet()) {
                if (isMarked(entry.getKey()) || isMarked(entry.getValue())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isMarked(String text) {
        return text.indexOf(START) >= 0 || text.indexOf(END) >= 0;
    }

    /**
     * The JSON document with the numbers in place of the marked texts.
     */
    private static String unmarkJson(String json, Target target) {
        StringBuilder answer = new StringBuilder(json.length());
        int pos = 0;
        int start = json.indexOf('"');
        while (start >= 0) {
            int end = start + 1;
            while (json.charAt(end) != '"') {
                end += json.charAt(end) == '\\' ? 2 : 1;
            }
            String text = json.substring(start + 1, end);
            answer.append(json, pos, start)
                    .append(isKey(json, end + 1) ? '"' + unmarkText(text, true) + '"' : unmark(text, target));
            pos = end + 1;
            start = json.indexOf('"', pos);
        }
        return answer.append(json, pos, json.length()).toString();
    }

    private static boolean isKey(String json, int pos) {
        int i = pos;
        while (i < json.length() && Character.isWhitespace(json.charAt(i))) {
            i++;
        }
        return i < json.length() && json.charAt(i) == ':';
    }

    private static String unmark(String text, Target target) {
        Matcher matcher = MARKED.matcher(text);
        if (!matcher.matches()) {
            matcher = DATASONNET_MARKED.matcher(text);
        }
        if (!matcher.matches()) {
            return "\"" + unmarkText(text, false) + "\"";
        }
        String number = matcher.group(1);
        return switch (target) {
            case JSON -> number;
            case TEXT -> "\"" + number + "\"";
            case JAVA -> {
                if (number.indexOf('.') >= 0) {
                    throw new PluginException("The number " + number + " has more digits than a double can hold");
                }
                yield "\"" + DATASONNET_MARKER + number + "\"";
            }
        };
    }

    private static String unmarkText(String text, boolean key) {
        if (!isMarked(text)) {
            return text;
        }
        String answer = MARKED.matcher(text).replaceAll("$1");
        if (isMarked(answer) || !key && NUMERIC.matcher(answer).matches()) {
            // such as body.id + 1, which appends the 1 to the digits
            throw new PluginException(
                    "DataSonnet cannot calculate with a number of 2^53 or more that has more than " + MAX_SAFE_DIGITS
                                      + " digits, or use a part of its digits."
                                      + " Use cml.toString to use the number as a text.");
        }
        return answer;
    }

    /**
     * Reads Java objects with large numbers (Long, BigInteger and BigDecimal), at any depth.
     */
    private static final class JavaFormatPlugin extends DefaultJavaFormatPlugin {

        @Override
        public Value ujsonFrom(JsonNode node) {
            return isLarge(node) ? new ujson.Str(mark(node.decimalValue())) : super.ujsonFrom(node);
        }
    }

    /**
     * A data format of DataSonnet that reads and writes large numbers.
     */
    private static final class LargeNumberPlugin implements DataFormatPlugin {

        private final DataFormatPlugin delegate;
        private final Target target;

        LargeNumberPlugin(DataFormatPlugin delegate) {
            this.delegate = delegate;
            if (delegate instanceof DefaultJSONFormatPlugin) {
                this.target = Target.JSON;
            } else if (delegate instanceof DefaultXMLFormatPlugin$ || delegate instanceof DefaultPlainTextFormatPlugin) {
                this.target = Target.TEXT;
            } else {
                this.target = Target.JAVA;
            }
        }

        @Override
        public boolean canRead(Document<?> doc) {
            return delegate.canRead(doc);
        }

        @Override
        public boolean canWrite(MediaType mediaType, Class<?> clazz) {
            return delegate.canWrite(mediaType, clazz);
        }

        @Override
        public Value read(Document<?> doc) throws PluginException {
            if (target == Target.JSON && doc.getContent() instanceof CharSequence json && !json.toString().isBlank()) {
                return LargeNumbers.read(json.toString());
            }
            return delegate.read(doc);
        }

        @Override
        public <T> Document<T> write(Value input, MediaType mediaType, Class<T> targetType) throws PluginException {
            if (!isMarked(input)) {
                return delegate.write(input, mediaType, targetType);
            }
            if (target == Target.JSON) {
                Document<String> json = delegate.write(input, mediaType, String.class);
                return new DefaultDocument<>(
                        convert(unmarkJson(json.getContent(), target), mediaType, targetType), json.getMediaType());
            }
            String json = unmarkJson(ujsonUtils.write(input, -1, false), target);
            return delegate.write(ujsonUtils.read(ujson.Readable.fromString(json), false), mediaType, targetType);
        }

        // the same types as DefaultJSONFormatPlugin writes
        private static <T> T convert(String json, MediaType mediaType, Class<T> type) {
            if (type.isAssignableFrom(String.class)) {
                return type.cast(json);
            }
            Charset charset = mediaType.getCharset() != null ? mediaType.getCharset() : Charset.defaultCharset();
            byte[] bytes = json.getBytes(charset);
            if (type.isAssignableFrom(ByteArrayOutputStream.class)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream(bytes.length);
                out.writeBytes(bytes);
                return type.cast(out);
            }
            return type.cast(type.isAssignableFrom(ByteBuffer.class) ? ByteBuffer.wrap(bytes) : bytes);
        }
    }
}
