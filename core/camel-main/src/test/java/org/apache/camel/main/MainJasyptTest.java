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

import org.apache.camel.CamelContext;
import org.apache.camel.PropertyBindingException;
import org.apache.camel.component.properties.DefaultPropertiesParser;
import org.apache.camel.component.properties.PropertiesLookup;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.util.OrderedLocationProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-22347: camel.component.jasypt options in camel-main. camel-jasypt is not on the test classpath of camel-main,
 * so the decryption is tested with a fake parser (camel-jasypt has the tests with the real one).
 */
class MainJasyptTest {

    @Test
    void testWithoutJasyptOnClasspath() {
        Main main = new Main();
        main.addInitialProperty("camel.component.jasypt.password", "secret");

        Exception e = assertThrows(Exception.class, main::start);
        assertTrue(hasMessage(e, "The options camel.component.jasypt.* need camel-jasypt on the classpath"),
                "Unexpected error: " + e);
        main.stop();
    }

    @Test
    void testDisabledWithoutJasyptOnClasspath() {
        Main main = new Main();
        main.addInitialProperty("camel.component.jasypt.enabled", "false");
        main.addInitialProperty("camel.component.jasypt.password", "secret");
        main.start();
        try {
            // not a component, so camel-main does not try to configure a component named jasypt
            assertNull(main.getCamelContext().hasComponent("jasypt"));
        } finally {
            main.stop();
        }
    }

    @Test
    void testDecryptedValueIsOnlySetOnTarget() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.getCamelContextExtension().addContextPlugin(MainPropertyValueDecryptor.class,
                    new MainPropertyValueDecryptor(new FakeParser()));

            MyBean bean = new MyBean();
            OrderedLocationProperties properties = new OrderedLocationProperties();
            properties.put("application.properties", "secret", "ENC(lion)");
            properties.put("application.properties", "name", "tiger");
            properties.put("application.properties", "unknown", "ENC(cheetah)");
            OrderedLocationProperties autoConfigured = new OrderedLocationProperties();

            MainHelper.setPropertiesOnTarget(context, bean, properties, "camel.beans.myBean.", false, true,
                    autoConfigured);

            assertEquals("lion", bean.getSecret());
            assertEquals("tiger", bean.getName());
            // the summary and the options left over (which are logged) have the encrypted value
            assertEquals("ENC(lion)", autoConfigured.getProperty("camel.beans.myBean.secret"));
            assertEquals("tiger", autoConfigured.getProperty("camel.beans.myBean.name"));
            assertEquals("ENC(cheetah)", properties.getProperty("unknown"));
            assertEquals("application.properties", properties.getLocation("unknown"));
        }
    }

    @Test
    void testBindingErrorDoesNotShowDecryptedValue() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.getCamelContextExtension().addContextPlugin(MainPropertyValueDecryptor.class,
                    new MainPropertyValueDecryptor(new FakeParser()));

            OrderedLocationProperties properties = new OrderedLocationProperties();
            properties.put("application.properties", "number", "ENC(cheetah)");

            PropertyBindingException e = assertThrows(PropertyBindingException.class,
                    () -> MainHelper.setPropertiesOnTarget(context, new MyBean(), properties, "camel.beans.myBean.", true,
                            true, new OrderedLocationProperties()));
            assertTrue(e.getMessage().contains("ENC(cheetah)"), e.getMessage());
            assertFalse(hasMessage(e, "=cheetah") || hasMessage(e, "'cheetah'") || hasMessage(e, " cheetah"),
                    "The decrypted value is in the error: " + e.getMessage());
        }
    }

    @Test
    void testBindingErrorOfNestedOptionDoesNotShowDecryptedValue() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.getCamelContextExtension().addContextPlugin(MainPropertyValueDecryptor.class,
                    new MainPropertyValueDecryptor(new FakeParser()));

            // an unknown option (a typo) and a value that does not convert, on a nested bean
            for (String key : new String[] { "inner.passwrd", "inner.number" }) {
                OrderedLocationProperties properties = new OrderedLocationProperties();
                properties.put("application.properties", key, "ENC(cheetah)");

                MyBean bean = new MyBean();
                bean.setInner(new MyBean());
                PropertyBindingException e = assertThrows(PropertyBindingException.class,
                        () -> MainHelper.setPropertiesOnTarget(context, bean, properties, "camel.beans.myBean.", true,
                                true, new OrderedLocationProperties()));
                assertTrue(e.getMessage().contains("ENC(cheetah)"), e.getMessage());
                assertFalse(hasMessage(e, "=cheetah") || hasMessage(e, "'cheetah'") || hasMessage(e, " cheetah")
                        || hasMessage(e, "\"cheetah\""),
                        "The decrypted value is in the error: " + e.getMessage());
            }
        }
    }

    private static boolean hasMessage(Throwable e, String text) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t.getMessage() != null && t.getMessage().contains(text)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Decrypts ENC(value) to value.
     */
    private static final class FakeParser extends DefaultPropertiesParser {
        @Override
        public String parseProperty(String key, String value, PropertiesLookup properties) {
            if (value != null && value.startsWith("ENC(") && value.endsWith(")")) {
                return value.substring(4, value.length() - 1);
            }
            return value;
        }
    }

    public static class MyBean {
        private String secret;
        private String name;
        private int number;
        private MyBean inner;

        public String getSecret() {
            return secret;
        }

        public void setSecret(String secret) {
            this.secret = secret;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public int getNumber() {
            return number;
        }

        public void setNumber(int number) {
            this.number = number;
        }

        public MyBean getInner() {
            return inner;
        }

        public void setInner(MyBean inner) {
            this.inner = inner;
        }
    }
}
