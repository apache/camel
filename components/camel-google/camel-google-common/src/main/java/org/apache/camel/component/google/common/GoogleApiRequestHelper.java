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

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.apache.camel.CamelContext;
import org.apache.camel.spi.BeanIntrospection;
import org.apache.camel.support.PluginHelper;

/**
 * Sets the options and headers of an exchange on the request that a method of a Google API client builds, for the
 * components that are generated from a Google API client (Calendar, Drive, Mail, Sheets).
 */
public final class GoogleApiRequestHelper {

    /**
     * The options and standard parameters that are not set on the request.
     * <p>
     * The options that make up the credential of the client: the client sends the credential in the Authorization
     * header, so they are not set on the request, where accessToken would become the access_token query parameter.
     * p12FileName is the key file of a service account (Calendar).
     * <p>
     * The standard parameters of the Google API that identify the caller or change how the response is wrapped:
     * oauthToken (oauth_token) and key are an OAuth token and an API key other than the credential of the client,
     * quotaUser and userIp name the user the quota is charged to, and callback wraps the response for JSONP, which the
     * client cannot read. The client always calls the API with the credential of the endpoint.
     * <p>
     * The names are matched ignoring case, as a header such as CamelGoogleDrive.AccessToken sets the same property as
     * accessToken.
     */
    public static final Set<String> CREDENTIAL_OPTIONS;

    static {
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        names.addAll(List.of("clientId", "clientSecret", "accessToken", "refreshToken", "serviceAccountKey", "delegate",
                "p12FileName", "oauthToken", "key", "quotaUser", "userIp", "callback"));
        CREDENTIAL_OPTIONS = Collections.unmodifiableSet(names);
    }

    private GoogleApiRequestHelper() {
    }

    /**
     * Sets the given properties on the request, such as the optional parameters of the method and the standard
     * parameters of the Google API, except the options of the credential and the parameters that identify the caller
     * (see {@link #CREDENTIAL_OPTIONS}).
     *
     * @param camelContext the Camel context
     * @param request      the request built by the method of the API client
     * @param properties   the options of the endpoint and the headers of the exchange
     */
    public static void configureRequest(CamelContext camelContext, Object request, Map<String, Object> properties)
            throws Exception {
        BeanIntrospection beanIntrospection = PluginHelper.getBeanIntrospection(camelContext);
        for (Map.Entry<String, Object> p : properties.entrySet()) {
            if (!CREDENTIAL_OPTIONS.contains(p.getKey())) {
                beanIntrospection.setProperty(camelContext, request, p.getKey(), p.getValue());
            }
        }
    }
}
