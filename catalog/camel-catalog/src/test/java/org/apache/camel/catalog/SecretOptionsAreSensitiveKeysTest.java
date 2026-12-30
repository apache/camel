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
package org.apache.camel.catalog;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.apache.camel.tooling.model.BaseOptionModel;
import org.apache.camel.util.SensitiveUtils;
import org.apache.camel.util.URISupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every option flagged secret in the catalog must be a sensitive key, so its value is masked wherever Camel masks
 * sensitive keys (such as the Camel Main auto-configuration summary).
 */
class SecretOptionsAreSensitiveKeysTest {

    private static final CamelCatalog CATALOG = new DefaultCamelCatalog();

    // flagged secret, but no secret on their own, so they stay readable in a URI (see UpdateSensitizeHelper)
    private static final Set<String> NOT_MASKED_IN_URI = Set.of(
            "caCertData", "caCertFile", "certBytes", "certFile", "certUri", "clientCertData", "clientCertFile",
            "clientKeyAlgo", "clientKeyFile", "privacyProtocol", "publicKey", "ciphertextBlob", "securityName", "expireIn",
            "sdd", "se", "si", "sip", "sp", "spr", "sr", "srt", "ss", "st", "sv");

    @Test
    void everySecretMainOptionIsASensitiveKey() {
        Set<String> missing = new TreeSet<>();
        collectMissing("main", CATALOG.mainModel().getOptions(), missing);

        assertTrue(missing.isEmpty(), "Secret options missing from the sensitive keys: " + missing);
    }

    @Test
    void everySecretComponentDataFormatLanguageAndBeanOptionIsASensitiveKey() {
        Set<String> missing = new TreeSet<>();
        for (String name : CATALOG.findComponentNames()) {
            collectMissing("component:" + name, CATALOG.componentModel(name).getComponentOptions(), missing);
        }
        for (String name : CATALOG.findDataFormatNames()) {
            collectMissing("dataformat:" + name, CATALOG.dataFormatModel(name).getOptions(), missing);
        }
        for (String name : CATALOG.findLanguageNames()) {
            collectMissing("language:" + name, CATALOG.languageModel(name).getOptions(), missing);
        }
        for (String name : CATALOG.findBeansNames()) {
            collectMissing("bean:" + name, CATALOG.pojoBeanModel(name).getOptions(), missing);
        }

        assertTrue(missing.isEmpty(), "Secret options missing from the sensitive keys: " + missing);
    }

    @Test
    void everySecretEndpointOptionIsMaskedInAUri() {
        Set<String> missing = new TreeSet<>();
        for (String name : CATALOG.findComponentNames()) {
            for (BaseOptionModel option : CATALOG.componentModel(name).getEndpointParameterOptions()) {
                boolean secret = option.isSecret() || "secret".equals(option.getSecurity());
                if (secret && !NOT_MASKED_IN_URI.contains(option.getName())) {
                    String key = option.isMultiValue() ? option.getPrefix() + "foo" : option.getName();
                    String uri = name + ":foo?" + key + "=";
                    if (!(uri + "xxxxxx").equals(URISupport.sanitizeUri(uri + "bar"))) {
                        missing.add("component:" + name + " " + option.getName());
                    }
                }
            }
        }

        assertTrue(missing.isEmpty(), "Secret endpoint options that are not masked in a URI: " + missing);
    }

    @Test
    void booleanOptionWithTheNameOfASecretOptionStaysReadableInAUri() {
        Set<String> secrets = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String name : CATALOG.findComponentNames()) {
            for (BaseOptionModel option : CATALOG.componentModel(name).getEndpointParameterOptions()) {
                if (option.isSecret() || "secret".equals(option.getSecurity())) {
                    secrets.add(option.getName());
                }
            }
        }

        // the names do not depend on the component, so such an option must be in BOOLEAN_URI_KEYS of SensitiveUtils
        Set<String> masked = new TreeSet<>();
        for (String name : CATALOG.findComponentNames()) {
            for (BaseOptionModel option : CATALOG.componentModel(name).getEndpointParameterOptions()) {
                if ("boolean".equals(option.getType()) && secrets.contains(option.getName())) {
                    String uri = name + ":foo?" + option.getName() + "=true";
                    if (!uri.equals(URISupport.sanitizeUri(uri))) {
                        masked.add("component:" + name + " " + option.getName());
                    }
                }
            }
        }

        assertTrue(masked.isEmpty(), "Boolean endpoint options that are masked in a URI: " + masked);
    }

    private static void collectMissing(String owner, List<? extends BaseOptionModel> options, Set<String> missing) {
        for (BaseOptionModel option : options) {
            boolean secret = option.isSecret() || "secret".equals(option.getSecurity());
            if (secret && !SensitiveUtils.containsSensitive(option.getName())) {
                missing.add(owner + " " + option.getName());
            }
        }
    }
}
