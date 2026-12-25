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

import org.apache.camel.spi.BootstrapCloseable;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;

/**
 * camel-jasypt configuration (the camel.security.jasypt options), which decrypts the encrypted values, written as
 * ENC(...), of property placeholders and of the Camel options (requires camel-jasypt on the classpath).
 *
 * @since 4.25.0
 */
@Configurer(extended = true)
public class JasyptConfigurationProperties implements BootstrapCloseable {

    private MainConfigurationProperties parent;

    @Metadata(defaultValue = "true",
              description = "Whether to use camel-jasypt to decrypt the encrypted values (ENC(...)), when a"
                            + " camel.security.jasypt option is set.")
    private boolean enabled = true;

    @Metadata(secret = true,
              description = "The master password to decrypt the encrypted values with. It can be looked up from an OS"
                            + " environment variable (sysenv:NAME) or a JVM system property (sys:NAME), which is"
                            + " recommended, so the password is not in the configuration.")
    private String password;

    @Metadata(defaultValue = "PBEWithMD5AndDES",
              description = "The algorithm to decrypt with. The default with Spring Boot is PBEWITHHMACSHA256ANDAES_256;"
                            + " set this option when the same encrypted values are used on several runtimes.")
    private String algorithm;

    @Metadata(defaultValue = "SHA1PRNG",
              description = "The algorithm of the random salt generator.")
    private String randomSaltGeneratorAlgorithm;

    @Metadata(defaultValue = "SHA1PRNG",
              description = "The algorithm of the random initialization vector generator, which is used for the"
                            + " algorithms with AES (such as PBEWITHHMACSHA256ANDAES_256).")
    private String randomIvGeneratorAlgorithm;

    @Metadata(description = "The class name of a custom salt generator (org.jasypt.salt.SaltGenerator).")
    private String saltGeneratorClassName;

    @Metadata(description = "The class name of a custom initialization vector generator (org.jasypt.iv.IvGenerator).")
    private String ivGeneratorClassName;

    @Metadata(description = "The name of the security provider of the algorithm, when not the default provider of the"
                            + " JVM.")
    private String providerName;

    @Metadata(defaultValue = "true",
              description = "Whether to decrypt the encrypted values of the Camel options too (such as"
                            + " camel.component.kafka.sasl-jaas-config=ENC(...)), and not only the values used with"
                            + " property placeholders. The default with Spring Boot is false.")
    private boolean earlyDecryptionEnabled = true;

    public JasyptConfigurationProperties(MainConfigurationProperties parent) {
        this.parent = parent;
    }

    public MainConfigurationProperties end() {
        return parent;
    }

    @Override
    public void close() {
        parent = null;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Whether to use camel-jasypt to decrypt the encrypted values (ENC(...)), when a camel.security.jasypt option is
     * set.
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The master password to decrypt the encrypted values with. It can be looked up from an OS environment variable
     * (sysenv:NAME) or a JVM system property (sys:NAME), which is recommended, so the password is not in the
     * configuration.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getAlgorithm() {
        return algorithm;
    }

    /**
     * The algorithm to decrypt with. The default with Spring Boot is PBEWITHHMACSHA256ANDAES_256; set this option when
     * the same encrypted values are used on several runtimes.
     */
    public void setAlgorithm(String algorithm) {
        this.algorithm = algorithm;
    }

    public String getRandomSaltGeneratorAlgorithm() {
        return randomSaltGeneratorAlgorithm;
    }

    /**
     * The algorithm of the random salt generator.
     */
    public void setRandomSaltGeneratorAlgorithm(String randomSaltGeneratorAlgorithm) {
        this.randomSaltGeneratorAlgorithm = randomSaltGeneratorAlgorithm;
    }

    public String getRandomIvGeneratorAlgorithm() {
        return randomIvGeneratorAlgorithm;
    }

    /**
     * The algorithm of the random initialization vector generator, which is used for the algorithms with AES (such as
     * PBEWITHHMACSHA256ANDAES_256).
     */
    public void setRandomIvGeneratorAlgorithm(String randomIvGeneratorAlgorithm) {
        this.randomIvGeneratorAlgorithm = randomIvGeneratorAlgorithm;
    }

    public String getSaltGeneratorClassName() {
        return saltGeneratorClassName;
    }

    /**
     * The class name of a custom salt generator (org.jasypt.salt.SaltGenerator).
     */
    public void setSaltGeneratorClassName(String saltGeneratorClassName) {
        this.saltGeneratorClassName = saltGeneratorClassName;
    }

    public String getIvGeneratorClassName() {
        return ivGeneratorClassName;
    }

    /**
     * The class name of a custom initialization vector generator (org.jasypt.iv.IvGenerator).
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

    public boolean isEarlyDecryptionEnabled() {
        return earlyDecryptionEnabled;
    }

    /**
     * Whether to decrypt the encrypted values of the Camel options too (such as
     * camel.component.kafka.sasl-jaas-config=ENC(...)), and not only the values used with property placeholders. The
     * default with Spring Boot is false.
     */
    public void setEarlyDecryptionEnabled(boolean earlyDecryptionEnabled) {
        this.earlyDecryptionEnabled = earlyDecryptionEnabled;
    }

    // fluent builders
    // --------------------------------------------------------------

    /**
     * Whether to use camel-jasypt to decrypt the encrypted values (ENC(...)), when a camel.security.jasypt option is
     * set.
     */
    public JasyptConfigurationProperties withEnabled(boolean enabled) {
        this.enabled = enabled;
        return this;
    }

    /**
     * The master password to decrypt the encrypted values with. It can be looked up from an OS environment variable
     * (sysenv:NAME) or a JVM system property (sys:NAME), which is recommended, so the password is not in the
     * configuration.
     */
    public JasyptConfigurationProperties withPassword(String password) {
        this.password = password;
        return this;
    }

    /**
     * The algorithm to decrypt with. The default with Spring Boot is PBEWITHHMACSHA256ANDAES_256; set this option when
     * the same encrypted values are used on several runtimes.
     */
    public JasyptConfigurationProperties withAlgorithm(String algorithm) {
        this.algorithm = algorithm;
        return this;
    }

    /**
     * The algorithm of the random salt generator.
     */
    public JasyptConfigurationProperties withRandomSaltGeneratorAlgorithm(String randomSaltGeneratorAlgorithm) {
        this.randomSaltGeneratorAlgorithm = randomSaltGeneratorAlgorithm;
        return this;
    }

    /**
     * The algorithm of the random initialization vector generator, which is used for the algorithms with AES (such as
     * PBEWITHHMACSHA256ANDAES_256).
     */
    public JasyptConfigurationProperties withRandomIvGeneratorAlgorithm(String randomIvGeneratorAlgorithm) {
        this.randomIvGeneratorAlgorithm = randomIvGeneratorAlgorithm;
        return this;
    }

    /**
     * The class name of a custom salt generator (org.jasypt.salt.SaltGenerator).
     */
    public JasyptConfigurationProperties withSaltGeneratorClassName(String saltGeneratorClassName) {
        this.saltGeneratorClassName = saltGeneratorClassName;
        return this;
    }

    /**
     * The class name of a custom initialization vector generator (org.jasypt.iv.IvGenerator).
     */
    public JasyptConfigurationProperties withIvGeneratorClassName(String ivGeneratorClassName) {
        this.ivGeneratorClassName = ivGeneratorClassName;
        return this;
    }

    /**
     * The name of the security provider of the algorithm, when not the default provider of the JVM.
     */
    public JasyptConfigurationProperties withProviderName(String providerName) {
        this.providerName = providerName;
        return this;
    }

    /**
     * Whether to decrypt the encrypted values of the Camel options too (such as
     * camel.component.kafka.sasl-jaas-config=ENC(...)), and not only the values used with property placeholders. The
     * default with Spring Boot is false.
     */
    public JasyptConfigurationProperties withEarlyDecryptionEnabled(boolean earlyDecryptionEnabled) {
        this.earlyDecryptionEnabled = earlyDecryptionEnabled;
        return this;
    }
}
