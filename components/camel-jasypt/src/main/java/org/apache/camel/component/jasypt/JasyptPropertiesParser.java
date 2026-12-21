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

import java.util.Locale;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.CamelContext;
import org.apache.camel.component.properties.DefaultPropertiesParser;
import org.apache.camel.component.properties.PropertiesLookup;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.annotations.JdkService;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.jasypt.encryption.StringEncryptor;
import org.jasypt.encryption.pbe.StandardPBEStringEncryptor;
import org.jasypt.iv.IvGenerator;
import org.jasypt.iv.RandomIvGenerator;
import org.jasypt.salt.RandomSaltGenerator;
import org.jasypt.salt.SaltGenerator;

/**
 * A {@link org.apache.camel.component.properties.PropertiesParser} which is using
 * &nbsp;<a href="http://www.jasypt.org/">Jasypt</a> to decrypt encrypted values.
 * <p/>
 * The parts of the values which should be decrypted must be enclosed in the prefix and suffix token.
 * <p/>
 * Camel Main (and the Camel CLI) configures this parser from the camel.component.jasypt options, the same options as
 * with Spring Boot.
 */
@JdkService(JasyptPropertiesParser.FACTORY)
@Configurer
public class JasyptPropertiesParser extends DefaultPropertiesParser {

    /**
     * The name of the factory of this parser, which Camel Main uses to find it.
     */
    public static final String FACTORY = "jasypt-properties-parser";

    public static final String JASYPT_PREFIX_TOKEN = "ENC(";
    public static final String JASYPT_SUFFIX_TOKEN = ")";

    private static final String JASYPT_REGEX
            = JASYPT_PREFIX_TOKEN.replace("(", "\\(") + "(.+?)" + JASYPT_SUFFIX_TOKEN.replace(")", "\\)");
    private static final Pattern PATTERN = Pattern.compile(JASYPT_REGEX);

    private final Lock lock = new ReentrantLock();
    private StringEncryptor encryptor;
    private String password;
    // the password as configured, such as sysenv:NAME, which getPassword returns instead of the password it resolves to
    private String configuredPassword;
    private String algorithm;
    private String randomSaltGeneratorAlgorithm;
    private String randomIvGeneratorAlgorithm;
    private String saltGeneratorClassName;
    private String ivGeneratorClassName;
    private String providerName;

    @Override
    public String parseProperty(String key, String value, PropertiesLookup properties) {
        log.trace("Parsing property '{}={}'", key, value);
        if (value != null) {
            Matcher matcher = PATTERN.matcher(value);
            while (matcher.find()) {
                // the encryptor (which needs the password) is only needed when there is an encrypted value
                initEncryptor();
                if (log.isTraceEnabled()) {
                    log.trace("Decrypting part '{}'", matcher.group(0));
                }
                String decrypted = encryptor.decrypt(matcher.group(1));
                value = value.replace(matcher.group(0), decrypted);
            }
        }
        return value;
    }

    private void initEncryptor() {
        lock.lock();
        try {
            if (encryptor == null) {
                StringHelper.notEmpty("password", password);
                StandardPBEStringEncryptor pbeStringEncryptor = new StandardPBEStringEncryptor();

                pbeStringEncryptor.setPassword(password);
                if (algorithm != null) {
                    pbeStringEncryptor.setAlgorithm(algorithm);
                    log.debug("Initialized encryptor using {} algorithm and provided password", algorithm);
                } else {
                    log.debug("Initialized encryptor using default algorithm and provided password");
                }
                if (providerName != null) {
                    pbeStringEncryptor.setProviderName(providerName);
                }

                if (saltGeneratorClassName != null) {
                    pbeStringEncryptor.setSaltGenerator(newInstance(saltGeneratorClassName, SaltGenerator.class));
                } else if (randomSaltGeneratorAlgorithm != null) {
                    pbeStringEncryptor.setSaltGenerator(new RandomSaltGenerator(randomSaltGeneratorAlgorithm));
                }
                if (ivGeneratorClassName != null) {
                    pbeStringEncryptor.setIvGenerator(newInstance(ivGeneratorClassName, IvGenerator.class));
                } else if (randomIvGeneratorAlgorithm != null) {
                    pbeStringEncryptor.setIvGenerator(new RandomIvGenerator(randomIvGeneratorAlgorithm));
                } else if (isIvNeeded(algorithm)) {
                    // as with Spring Boot, as these algorithms do not work without an initialization vector
                    pbeStringEncryptor.setIvGenerator(new RandomIvGenerator());
                }

                encryptor = pbeStringEncryptor;
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Whether the algorithm needs an initialization vector, which are the PBE algorithms with AES (such as
     * PBEWITHHMACSHA256ANDAES_256), as jasypt does not use one by default.
     */
    static boolean isIvNeeded(String algorithm) {
        return algorithm != null && algorithm.toUpperCase(Locale.ENGLISH).startsWith("PBEWITHHMAC")
                && algorithm.toUpperCase(Locale.ENGLISH).contains("ANDAES");
    }

    private <T> T newInstance(String className, Class<T> type) {
        CamelContext camelContext = getPropertiesComponent() != null ? getPropertiesComponent().getCamelContext() : null;
        if (camelContext != null) {
            Class<?> clazz = camelContext.getClassResolver().resolveClass(className);
            if (clazz == null) {
                throw new IllegalArgumentException("Cannot find class: " + className);
            }
            return type.cast(camelContext.getInjector().newInstance(clazz));
        }
        try {
            return type.cast(ObjectHelper.loadClass(className).getDeclaredConstructor().newInstance());
        } catch (Exception e) {
            throw new IllegalArgumentException("Cannot create an instance of class: " + className, e);
        }
    }

    public StringEncryptor getEncryptor() {
        return encryptor;
    }

    /**
     * A custom encryptor to use, instead of the one this parser creates from the other options.
     */
    public void setEncryptor(StringEncryptor encryptor) {
        this.encryptor = encryptor;
    }

    public String getAlgorithm() {
        return algorithm;
    }

    /**
     * The algorithm (PBEWithMD5AndDES, the default of jasypt, when not set).
     */
    public void setAlgorithm(String algorithm) {
        this.algorithm = algorithm;
    }

    public String getRandomSaltGeneratorAlgorithm() {
        return randomSaltGeneratorAlgorithm;
    }

    /**
     * The algorithm of the random salt generator (SHA1PRNG, the default of jasypt, when not set).
     */
    public void setRandomSaltGeneratorAlgorithm(String randomSaltGeneratorAlgorithm) {
        this.randomSaltGeneratorAlgorithm = randomSaltGeneratorAlgorithm;
    }

    public String getRandomIvGeneratorAlgorithm() {
        return randomIvGeneratorAlgorithm;
    }

    /**
     * The algorithm of the random initialization vector generator. When not set, a random generator with the default
     * algorithm (SHA1PRNG) is used for the algorithms with AES, and none for the others.
     */
    public void setRandomIvGeneratorAlgorithm(String randomIvGeneratorAlgorithm) {
        this.randomIvGeneratorAlgorithm = randomIvGeneratorAlgorithm;
    }

    public String getSaltGeneratorClassName() {
        return saltGeneratorClassName;
    }

    /**
     * The class name of a custom salt generator (org.jasypt.salt.SaltGenerator), instead of a random salt generator.
     */
    public void setSaltGeneratorClassName(String saltGeneratorClassName) {
        this.saltGeneratorClassName = saltGeneratorClassName;
    }

    public String getIvGeneratorClassName() {
        return ivGeneratorClassName;
    }

    /**
     * The class name of a custom initialization vector generator (org.jasypt.iv.IvGenerator), instead of a random
     * initialization vector generator.
     */
    public void setIvGeneratorClassName(String ivGeneratorClassName) {
        this.ivGeneratorClassName = ivGeneratorClassName;
    }

    public String getProviderName() {
        return providerName;
    }

    /**
     * The name of the security provider of the algorithm, when not the default provider of the JVM.
     */
    public void setProviderName(String providerName) {
        this.providerName = providerName;
    }

    /**
     * The master password as configured: a lookup (sysenv:NAME or sys:name) is returned as such, and not the password
     * it resolves to.
     */
    public String getPassword() {
        return configuredPassword;
    }

    /**
     * The master password, which can be looked up from an OS environment variable (sysenv:NAME) or a JVM system
     * property (sys:name).
     */
    public void setPassword(String password) {
        this.configuredPassword = password;
        // lookup password as either environment or JVM system property
        if (password.startsWith("sysenv:")) {
            password = System.getenv(StringHelper.after(password, "sysenv:"));
        }
        if (ObjectHelper.isNotEmpty(password) && password.startsWith("sys:")) {
            password = System.getProperty(StringHelper.after(password, "sys:"));
        }
        this.password = password;
    }
}
