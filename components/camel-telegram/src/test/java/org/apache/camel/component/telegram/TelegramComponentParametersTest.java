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
package org.apache.camel.component.telegram;

import java.util.Map;

import org.apache.camel.CatalogCamelContext;
import org.apache.camel.PropertyBindingException;
import org.apache.camel.component.telegram.util.TelegramTestSupport;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the usage of defaults in the component configuration
 */
public class TelegramComponentParametersTest extends TelegramTestSupport {
    @Test
    public void testDefaultsAndOverrides() throws Exception {
        TelegramComponent component = (TelegramComponent) context().getComponent("telegram");
        component.setAuthorizationToken("DEFAULT");

        TelegramEndpoint ep1 = (TelegramEndpoint) component.createEndpoint("telegram:bots");
        assertEquals("DEFAULT", ep1.getConfiguration().getAuthorizationToken());
        assertEquals(TelegramProxyType.HTTP, ep1.getConfiguration().getProxyType());

        TelegramEndpoint ep2 = (TelegramEndpoint) component.createEndpoint("telegram:bots?authorizationToken=CUSTOM");
        assertEquals("CUSTOM", ep2.getConfiguration().getAuthorizationToken());

        TelegramEndpoint ep3 = (TelegramEndpoint) component
                .createEndpoint("telegram:bots?authorizationToken=ANOTHER&chatId=123");
        assertEquals("ANOTHER", ep3.getConfiguration().getAuthorizationToken());
    }

    @Test
    public void testEndpointAuthorizationTokenIsNotRequiredAndHeadersHaveLabels() throws Exception {
        JsonObject json = (JsonObject) Jsoner.deserialize(
                ((CatalogCamelContext) context()).getComponentParameterJsonSchema("telegram"));
        Map<String, Object> properties = json.getMap("properties");
        Map<String, Object> headers = json.getMap("headers");

        // the component option authorizationToken is used when the endpoint does not set it
        assertEquals(Boolean.FALSE, ((Map<?, ?>) properties.get("authorizationToken")).get("required"));
        // proxyType has no effect (always an HTTP proxy), so it is deprecated
        assertEquals(Boolean.TRUE, ((Map<?, ?>) properties.get("proxyType")).get("deprecated"));

        assertEquals("producer", ((Map<?, ?>) headers.get(TelegramConstants.TELEGRAM_MEDIA_TYPE)).get("label"));
        assertEquals("producer", ((Map<?, ?>) headers.get(TelegramConstants.TELEGRAM_MEDIA_TITLE_CAPTION)).get("label"));
        assertEquals("producer", ((Map<?, ?>) headers.get(TelegramConstants.TELEGRAM_MEDIA_MARKUP)).get("label"));
        assertEquals("producer", ((Map<?, ?>) headers.get(TelegramConstants.TELEGRAM_PARSE_MODE)).get("label"));
        assertEquals("consumer", ((Map<?, ?>) headers.get(TelegramConstants.MESSAGE_TIMESTAMP)).get("label"));
    }

    @Test
    public void testNonDefaultConfig() {
        TelegramComponent component = (TelegramComponent) context().getComponent("telegram");
        component.setAuthorizationToken(null);

        assertThrows(IllegalArgumentException.class, () -> {
            component.createEndpoint("telegram:bots");
        });
    }

    @Test
    public void testWrongURI1() {
        TelegramComponent component = (TelegramComponent) context().getComponent("telegram");
        component.setAuthorizationToken("ANY");

        assertThrows(IllegalArgumentException.class, () -> {
            component.createEndpoint("telegram:bots/ ");
        });
    }

    @Test
    public void testWrongURI2() {
        TelegramComponent component = (TelegramComponent) context().getComponent("telegram");
        component.setAuthorizationToken("ANY");

        assertThrows(IllegalArgumentException.class, () -> {
            component.createEndpoint("telegram:bots/token/s");
        });
    }

    @Test
    public void testWrongTypeDoesNotShowTheAuthorizationToken() {
        TelegramComponent component = (TelegramComponent) context().getComponent("telegram");
        component.setAuthorizationToken(null);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> {
            component.createEndpoint("telegram:channels?authorizationToken=secret-bot-token");
        });
        assertFalse(e.getMessage().contains("secret-bot-token"), e.getMessage());
        assertTrue(e.getMessage().contains("authorizationToken=xxxxxx"), e.getMessage());
    }

    @Test
    public void testWrongURI3() {
        TelegramComponent component = (TelegramComponent) context().getComponent("telegram");
        component.setAuthorizationToken("ANY");

        assertThrows(PropertyBindingException.class, () -> {
            component.createEndpoint("telegram:bots?proxyType=ANY");
        });
    }

}
