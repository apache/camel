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
package org.apache.camel.main;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.PropertyBindingException;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.properties.DefaultPropertiesParser;
import org.apache.camel.component.properties.PropertiesComponent;
import org.apache.camel.component.properties.PropertiesParser;
import org.apache.camel.util.OrderedLocationProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Decrypts the encrypted values of the options that Camel Main binds (camel.component.kafka.password=ENC(...)), with
 * the properties parser of camel-jasypt, configured from the camel.component.jasypt options.
 * <p>
 * The parser decrypts the values of property placeholders only, so without this an encrypted value has to be in a
 * property of its own, referred to with a property placeholder. Spring Boot (early decryption) and Quarkus decrypt the
 * options too.
 * <p>
 * The original (encrypted) values are what is reported in the summary of the configuration, logged and left over, so a
 * decrypted value is only set on its target.
 */
final class MainPropertyValueDecryptor {

    private static final Logger LOG = LoggerFactory.getLogger(MainPropertyValueDecryptor.class);

    private final PropertiesParser parser;

    MainPropertyValueDecryptor(PropertiesParser parser) {
        this.parser = parser;
    }

    /**
     * Sets the parser on the properties component, unless it has a parser of its own (the Camel CLI has one when
     * exporting), which is kept.
     *
     * @return whether the parser is set
     */
    static boolean installParser(CamelContext camelContext, PropertiesParser parser) {
        if (camelContext.getPropertiesComponent() instanceof PropertiesComponent pc
                && pc.getPropertiesParser().getClass() == DefaultPropertiesParser.class) {
            if (parser instanceof DefaultPropertiesParser dpp) {
                dpp.setPropertiesComponent(pc);
            }
            pc.setPropertiesParser(parser);
            LOG.debug("Jasypt properties parser set on the properties component");
            return true;
        }
        LOG.info("Jasypt is not used, as the properties component has a properties parser of its own");
        return false;
    }

    /**
     * The original (encrypted) and the decrypted value of an option.
     */
    record Decrypted(Object original, String decrypted) {
    }

    /**
     * Decrypts the values in place.
     *
     * @return the original and decrypted values of the decrypted options, by their key
     */
    Map<String, Decrypted> decrypt(OrderedLocationProperties properties, String optionPrefix) {
        Map<String, Decrypted> answer = new LinkedHashMap<>();
        for (String key : properties.stringPropertyNames()) {
            String value = properties.getProperty(key);
            String decrypted;
            try {
                decrypted = parser.parseProperty(key, value, null);
            } catch (Exception e) {
                // the message of jasypt does not tell which option, and the wrong password is the common reason
                throw new IllegalArgumentException(
                        "Cannot decrypt the value of the option " + fullKey(optionPrefix, key)
                                                   + ". Check the password and algorithm of camel.component.jasypt.",
                        e);
            }
            if (decrypted != null && !decrypted.equals(value)) {
                answer.put(key, new Decrypted(value, decrypted));
                properties.put(properties.getLocation(key), key, decrypted);
            }
        }
        return answer;
    }

    /**
     * Puts the original values back of the options that are left over (not bound), as they are logged.
     */
    static void restore(OrderedLocationProperties properties, Map<String, Decrypted> decrypted) {
        decrypted.forEach((key, value) -> {
            if (properties.containsKey(key)) {
                properties.put(properties.getLocation(key), key, value.original());
            }
        });
    }

    /**
     * The error with the original (encrypted) value, when the option that could not be bound has a decrypted value, as
     * the error is logged. The cause is hidden when its message has the decrypted value (a type conversion error).
     * <p>
     * The error has the name of the property on the bean it is bound to, which is the last part of the key of a nested
     * option (number for inner.number), so the option is found by the decrypted value, and by its name when more than
     * one option has that value.
     */
    static PropertyBindingException hideDecryptedValue(PropertyBindingException e, Map<String, Decrypted> decrypted) {
        Object value = e.getValue();
        if (value == null || decrypted.isEmpty()) {
            return e;
        }
        String text = value.toString();
        String name = e.getPropertyName();
        Decrypted match = null;
        for (Map.Entry<String, Decrypted> entry : decrypted.entrySet()) {
            boolean sameValue = text.equals(entry.getValue().decrypted());
            boolean sameName = isKeyOf(entry.getKey(), name);
            if (sameValue && sameName) {
                match = entry.getValue();
                break;
            }
            if (match == null && (sameValue || sameName)) {
                match = entry.getValue();
            }
        }
        if (match == null) {
            return e;
        }
        String original = match.original().toString();
        Throwable cause = e.getCause();
        if (cause != null && hasText(cause, text)) {
            cause = new RuntimeCamelException(
                    "Cannot bind the decrypted value (" + cause.getClass().getName()
                                              + ", the message is not shown as it has the decrypted value)");
        }
        return cause != null
                ? new PropertyBindingException(
                        e.getTarget(), e.getPropertyName(), original, e.getOptionPrefix(), e.getOptionKey(), cause)
                : new PropertyBindingException(e.getTarget(), e.getPropertyName(), original);
    }

    /**
     * Whether the key (inner.number) is the key of the property with the name (number).
     */
    private static boolean isKeyOf(String key, String name) {
        if (name == null) {
            return false;
        }
        return key.equalsIgnoreCase(name) || key.regionMatches(true, key.length() - name.length() - 1, "." + name, 0,
                name.length() + 1);
    }

    private static boolean hasText(Throwable cause, String text) {
        // bounded, as a cause chain may loop
        Throwable t = cause;
        for (int i = 0; t != null && i < 100; i++, t = t.getCause()) {
            if (t.getMessage() != null && t.getMessage().contains(text)) {
                return true;
            }
        }
        return false;
    }

    private static String fullKey(String optionPrefix, String key) {
        if (optionPrefix == null) {
            return key;
        }
        return optionPrefix.endsWith(".") ? optionPrefix + key : optionPrefix + "." + key;
    }
}
