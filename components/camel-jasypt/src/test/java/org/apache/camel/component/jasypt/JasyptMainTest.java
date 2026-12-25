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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import org.apache.camel.CamelContext;
import org.apache.camel.component.properties.PropertiesComponent;
import org.apache.camel.component.properties.PropertiesParser;
import org.apache.camel.main.Main;
import org.jasypt.encryption.pbe.StandardPBEStringEncryptor;
import org.jasypt.iv.RandomIvGenerator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-22347: camel-jasypt configured with the camel.security.jasypt options (as with Spring Boot) in Camel Main.
 */
class JasyptMainTest {

    private Main main;

    @AfterEach
    public void stop() {
        if (main != null) {
            main.stop();
        }
    }

    @Test
    public void testDecryptPlaceholdersAndOptions() {
        main = newMain("secret");
        main.addInitialProperty("my.secret", encrypted("secret", null, "tiger"));
        main.addInitialProperty("camel.main.name", encrypted("secret", null, "myCamel"));
        main.addInitialProperty("camel.beans.myBean.secret", encrypted("secret", null, "lion"));
        main.start();

        CamelContext context = main.getCamelContext();
        assertInstanceOf(JasyptPropertiesParser.class, parser(context));
        assertEquals("tiger", context.resolvePropertyPlaceholders("{{my.secret}}"));
        // the options of camel-main, beans and components are decrypted too
        assertEquals("myCamel", context.getName());
        JasyptMainBean bean = context.getRegistry().lookupByNameAndType("myBean", JasyptMainBean.class);
        assertEquals("lion", bean.getSecret());
        assertEquals("tiger", bean.getPlaceholder());
    }

    @Test
    public void testEarlyDecryptionDisabled() {
        main = newMain("secret");
        main.addInitialProperty("camel.security.jasypt.early-decryption-enabled", "false");
        main.addInitialProperty("my.secret", encrypted("secret", null, "tiger"));
        String lion = encrypted("secret", null, "lion");
        main.addInitialProperty("camel.beans.myBean.secret", lion);
        main.start();

        CamelContext context = main.getCamelContext();
        assertEquals("tiger", context.resolvePropertyPlaceholders("{{my.secret}}"));
        JasyptMainBean bean = context.getRegistry().lookupByNameAndType("myBean", JasyptMainBean.class);
        // only the values of property placeholders are decrypted
        assertEquals(lion, bean.getSecret());
        assertEquals("tiger", bean.getPlaceholder());
    }

    @Test
    public void testDisabled() {
        main = new Main();
        main.addInitialProperty("camel.security.jasypt.enabled", "false");
        main.addInitialProperty("camel.security.jasypt.password", "secret");
        String tiger = encrypted("secret", null, "tiger");
        main.addInitialProperty("my.secret", tiger);
        main.start();

        CamelContext context = main.getCamelContext();
        assertFalse(parser(context) instanceof JasyptPropertiesParser);
        assertEquals(tiger, context.resolvePropertyPlaceholders("{{my.secret}}"));
    }

    @Test
    public void testAlgorithmOfSpringBoot() {
        // the default algorithm of camel-jasypt-starter, which needs an initialization vector
        String algorithm = "PBEWITHHMACSHA256ANDAES_256";
        main = newMain("secret");
        main.addInitialProperty("camel.security.jasypt.algorithm", algorithm);
        main.addInitialProperty("camel.security.jasypt.random-salt-generator-algorithm", "SHA1PRNG");
        main.addInitialProperty("my.secret", encrypted("secret", algorithm, "tiger"));
        main.addInitialProperty("camel.beans.myBean.secret", encrypted("secret", algorithm, "lion"));
        main.start();

        CamelContext context = main.getCamelContext();
        assertEquals("tiger", context.resolvePropertyPlaceholders("{{my.secret}}"));
        JasyptMainBean bean = context.getRegistry().lookupByNameAndType("myBean", JasyptMainBean.class);
        assertEquals("lion", bean.getSecret());
    }

    @Test
    public void testConfiguredInJava() {
        main = newMain(null);
        main.configure().securityConfig().jasypt().withPassword("secret");
        main.addInitialProperty("my.secret", encrypted("secret", null, "tiger"));
        main.addInitialProperty("camel.beans.myBean.secret", encrypted("secret", null, "lion"));
        main.start();

        CamelContext context = main.getCamelContext();
        assertInstanceOf(JasyptPropertiesParser.class, parser(context));
        assertEquals("tiger", context.resolvePropertyPlaceholders("{{my.secret}}"));
        JasyptMainBean bean = context.getRegistry().lookupByNameAndType("myBean", JasyptMainBean.class);
        assertEquals("lion", bean.getSecret());
    }

    @Test
    public void testWithOtherSecurityOptions() {
        // the camel.security.jasypt options are a group of their own in camel.security, so the other options of
        // camel.security still apply: the plain-text master password is allowed (see testProdProfilePlainTextPassword)
        main = newMain("secret");
        main.addInitialProperty("camel.main.profile", "prod");
        main.addInitialProperty("camel.security.secretPolicy", "allow");
        main.addInitialProperty("my.secret", encrypted("secret", null, "tiger"));
        main.start();

        assertEquals("tiger", main.getCamelContext().resolvePropertyPlaceholders("{{my.secret}}"));
    }

    @Test
    public void testPlainValuesNeedNoPassword() {
        // the password is only needed to decrypt
        main = new Main();
        main.addInitialProperty("camel.security.jasypt.algorithm", "PBEWithMD5AndDES");
        main.addInitialProperty("camel.beans.myBean", "#class:" + JasyptMainBean.class.getName());
        main.addInitialProperty("camel.beans.myBean.secret", "lion");
        main.start();

        JasyptMainBean bean = main.getCamelContext().getRegistry().lookupByNameAndType("myBean", JasyptMainBean.class);
        assertEquals("lion", bean.getSecret());
    }

    @Test
    public void testWrongPassword() {
        main = newMain("secret");
        main.addInitialProperty("camel.beans.myBean.secret", encrypted("other", null, "lion"));

        Exception e = assertThrows(Exception.class, main::start);
        assertTrue(hasMessage(e, "Cannot decrypt the value of the option camel.beans.myBean.secret"),
                "Unexpected error: " + e);
    }

    @Test
    public void testUnknownOption() {
        main = newMain("secret");
        main.addInitialProperty("camel.security.jasypt.unknown", "foo");

        Exception e = assertThrows(Exception.class, main::start);
        assertTrue(hasMessage(e, "camel.security.jasypt.unknown"), "Unexpected error: " + e);
    }

    @Test
    public void testPasswordFromFileConfigurations(@TempDir Path dir) throws Exception {
        // a mounted file, such as a Kubernetes secret
        Files.writeString(dir.resolve("jasypt.properties"), "camel.security.jasypt.password = secret\n");
        main = newMain(null);
        main.addInitialProperty("camel.main.fileConfigurations", dir + "/*.properties");
        main.addInitialProperty("my.secret", encrypted("secret", null, "tiger"));
        main.addInitialProperty("camel.beans.myBean.secret", encrypted("secret", null, "lion"));
        main.start();

        CamelContext context = main.getCamelContext();
        assertEquals("tiger", context.resolvePropertyPlaceholders("{{my.secret}}"));
        JasyptMainBean bean = context.getRegistry().lookupByNameAndType("myBean", JasyptMainBean.class);
        assertEquals("lion", bean.getSecret());
        assertEquals("tiger", bean.getPlaceholder());
    }

    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    public void testProdProfile() {
        String name = "camel.jasypt.test.password." + UUID.randomUUID();
        System.setProperty(name, "secret");
        try {
            // the master password from a JVM system property, and an encrypted secret option
            main = newMain("sys:" + name);
            main.addInitialProperty("camel.main.profile", "prod");
            main.addInitialProperty("camel.beans.myBean.password", encrypted("secret", null, "lion"));
            main.start();

            JasyptMainBean bean = main.getCamelContext().getRegistry().lookupByNameAndType("myBean", JasyptMainBean.class);
            assertEquals("lion", bean.getPassword());
        } finally {
            System.clearProperty(name);
        }
    }

    @Test
    public void testProdProfilePlainTextPassword() {
        // the master password as a plain literal is still a plain-text secret
        main = newMain("secret");
        main.addInitialProperty("camel.main.profile", "prod");

        Exception e = assertThrows(Exception.class, main::start);
        assertTrue(hasMessage(e, "[camel.security.jasypt.password]"), "Unexpected error: " + e);
    }

    private static Main newMain(String password) {
        Main main = new Main();
        if (password != null) {
            main.addInitialProperty("camel.security.jasypt.password", password);
        }
        main.addInitialProperty("camel.beans.myBean", "#class:" + JasyptMainBean.class.getName());
        main.addInitialProperty("camel.beans.myBean.placeholder", "{{?my.secret}}");
        return main;
    }

    private static PropertiesParser parser(CamelContext context) {
        return ((PropertiesComponent) context.getPropertiesComponent()).getPropertiesParser();
    }

    private static String encrypted(String password, String algorithm, String text) {
        StandardPBEStringEncryptor encryptor = new StandardPBEStringEncryptor();
        encryptor.setPassword(password);
        if (algorithm != null) {
            encryptor.setAlgorithm(algorithm);
            encryptor.setIvGenerator(new RandomIvGenerator());
        }
        return "ENC(" + encryptor.encrypt(text) + ")";
    }

    private static boolean hasMessage(Throwable e, String text) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t.getMessage() != null && t.getMessage().contains(text)) {
                return true;
            }
        }
        return false;
    }
}
