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
package org.apache.camel.component.google.common;

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class GoogleApiRequestHelperTest {

    @Test
    void shouldSetTheParametersButNotTheCredentialOptions() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.start();
            Request request = new Request();

            GoogleApiRequestHelper.configureRequest(context, request,
                    Map.of("AccessToken", "atoken", "clientSecret", "secret", "fields", "id,name"));

            assertEquals("id,name", request.getFields());
            assertNull(request.getAccessToken());
            assertNull(request.getClientSecret());
        }
    }

    @Test
    void shouldNotSetTheOAuthTokenKeyQuotaUserUserIpOrCallbackWhateverTheirCase() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.start();
            Request request = new Request();

            GoogleApiRequestHelper.configureRequest(context, request,
                    Map.of("oauthToken", "otoken", "Key", "akey", "quotaUser", "user", "UserIp", "ip", "callback", "cb",
                            "fields", "id"));

            assertEquals("id", request.getFields());
            assertNull(request.getOauthToken());
            assertNull(request.getKey());
            assertNull(request.getQuotaUser());
            assertNull(request.getUserIp());
            assertNull(request.getCallback());
        }
    }

    public static class Request {

        private String accessToken;
        private String clientSecret;
        private String fields;
        private String oauthToken;
        private String key;
        private String quotaUser;
        private String userIp;
        private String callback;

        public String getAccessToken() {
            return accessToken;
        }

        public void setAccessToken(String accessToken) {
            this.accessToken = accessToken;
        }

        public String getClientSecret() {
            return clientSecret;
        }

        public void setClientSecret(String clientSecret) {
            this.clientSecret = clientSecret;
        }

        public String getFields() {
            return fields;
        }

        public void setFields(String fields) {
            this.fields = fields;
        }

        public String getOauthToken() {
            return oauthToken;
        }

        public void setOauthToken(String oauthToken) {
            this.oauthToken = oauthToken;
        }

        public String getKey() {
            return key;
        }

        public void setKey(String key) {
            this.key = key;
        }

        public String getQuotaUser() {
            return quotaUser;
        }

        public void setQuotaUser(String quotaUser) {
            this.quotaUser = quotaUser;
        }

        public String getUserIp() {
            return userIp;
        }

        public void setUserIp(String userIp) {
            this.userIp = userIp;
        }

        public String getCallback() {
            return callback;
        }

        public void setCallback(String callback) {
            this.callback = callback;
        }
    }
}
