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
package org.apache.camel.component.jasypt;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.main.Main;
import org.jasypt.encryption.pbe.StandardPBEStringEncryptor;
import org.jasypt.iv.RandomIvGenerator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.parallel.Isolated;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * CAMEL-22347: the camel.component.jasypt options from OS environment variables, where the options of more than one
 * word have underscores between the words (CAMEL_COMPONENT_JASYPT_RANDOM_IV_GENERATOR_ALGORITHM).
 */
@Isolated
@DisabledOnOs(OS.WINDOWS)
public class JasyptMainEnvTest {

    private final Map<String, String> previous = new HashMap<>();
    private Main main;

    @AfterEach
    public void tearDown() {
        if (main != null) {
            main.stop();
        }
        Map<String, String> env = getEditableEnv();
        previous.forEach((k, v) -> {
            if (v != null) {
                env.put(k, v);
            } else {
                env.remove(k);
            }
        });
    }

    @Test
    public void testOptionsOfMoreThanOneWord() {
        String algorithm = "PBEWITHHMACSHA256ANDAES_256";
        setEnv("CAMEL_COMPONENT_JASYPT_PASSWORD", "secret");
        setEnv("CAMEL_COMPONENT_JASYPT_ALGORITHM", algorithm);
        setEnv("CAMEL_COMPONENT_JASYPT_RANDOM_IV_GENERATOR_ALGORITHM", "SHA1PRNG");
        setEnv("CAMEL_COMPONENT_JASYPT_RANDOM_SALT_GENERATOR_ALGORITHM", "SHA1PRNG");
        setEnv("CAMEL_COMPONENT_JASYPT_EARLY_DECRYPTION_ENABLED", "false");

        main = new Main();
        main.addInitialProperty("camel.beans.myBean", "#class:" + JasyptMainBean.class.getName());
        main.addInitialProperty("camel.beans.myBean.placeholder", "{{my.secret}}");
        main.addInitialProperty("my.secret", encrypted(algorithm, "tiger"));
        String lion = encrypted(algorithm, "lion");
        main.addInitialProperty("camel.beans.myBean.secret", lion);
        main.start();

        CamelContext context = main.getCamelContext();
        JasyptMainBean bean = context.getRegistry().lookupByNameAndType("myBean", JasyptMainBean.class);
        assertEquals("tiger", bean.getPlaceholder());
        // early decryption is disabled
        assertEquals(lion, bean.getSecret());
    }

    private static String encrypted(String algorithm, String text) {
        StandardPBEStringEncryptor encryptor = new StandardPBEStringEncryptor();
        encryptor.setPassword("secret");
        encryptor.setAlgorithm(algorithm);
        encryptor.setIvGenerator(new RandomIvGenerator());
        return "ENC(" + encryptor.encrypt(text) + ")";
    }

    private void setEnv(String name, String value) {
        Map<String, String> env = getEditableEnv();
        previous.putIfAbsent(name, env.get(name));
        env.put(name, value);
    }

    private static Map<String, String> getEditableEnv() {
        Class<?> classOfMap = System.getenv().getClass();
        try {
            Field field = classOfMap.getDeclaredField("m");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<String, String> m = (Map<String, String>) field.get(System.getenv());
            return m;
        } catch (NoSuchFieldException | IllegalAccessException e) {
            throw new RuntimeException("Cannot access System.getenv() map", e);
        }
    }
}
