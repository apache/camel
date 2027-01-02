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
package org.apache.camel.component.azure.key.vault;

import com.azure.security.keyvault.secrets.SecretClient;
import com.azure.security.keyvault.secrets.models.KeyVaultSecret;
import org.apache.camel.RuntimeCamelException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class KeyVaultPropertiesFunctionTest {

    private KeyVaultPropertiesFunction functionReturning(String secret) {
        SecretClient client = mock(SecretClient.class);
        when(client.getSecret(any(), any())).thenReturn(new KeyVaultSecret("test", secret));
        return new KeyVaultPropertiesFunction(client);
    }

    @Test
    void aField() {
        assertEquals("camel", functionReturning("{\"username\":\"camel\"}").apply("test#username"));
    }

    @Test
    void aFieldOfASecretThatIsNotJsonFailsEvenWithADefault() {
        KeyVaultPropertiesFunction function = functionReturning("not-json");
        assertThrows(RuntimeCamelException.class, () -> function.apply("test#username"));
        assertThrows(RuntimeCamelException.class, () -> function.apply("test#username:fallback"));
    }

    @Test
    void aFieldThatIsANumberOrABooleanIsReadAsText() {
        assertEquals("5432", functionReturning("{\"port\":5432}").apply("test#port"));
        assertEquals("5432", functionReturning("{\"port\":5432}").apply("test#port:fallback"));
        assertEquals("2.5", functionReturning("{\"factor\":2.5}").apply("test#factor:fallback"));
        assertEquals("false", functionReturning("{\"ssl\":false}").apply("test#ssl:fallback"));
    }

    @Test
    void aFieldThatIsAnObjectOrAListIsReadAsJson() {
        assertEquals("{\"name\":\"camel\"}", functionReturning("{\"user\":{\"name\":\"camel\"}}").apply("test#user:fallback"));
        assertEquals("[1,2]", functionReturning("{\"ports\":[1,2]}").apply("test#ports:fallback"));
    }

    @Test
    void aFieldThatIsNullOrEmptyOrMissingGivesTheDefault() {
        assertEquals("fallback", functionReturning("{\"port\":null}").apply("test#port:fallback"));
        assertEquals("fallback", functionReturning("{\"port\":\"\"}").apply("test#port:fallback"));
        assertEquals("fallback", functionReturning("{\"port\":5432}").apply("test#host:fallback"));
    }
}
