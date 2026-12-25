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
package org.apache.camel.main.util;

/**
 * Versions of third-party libraries that camel run downloads, from the properties of the Camel build.
 */
public final class ThirdPartyVersions {

    /**
     * The version of the org.webjars:swagger-ui webjar that camel-platform-http-main serves Swagger UI from.
     */
    public static final String SWAGGER_UI_VERSION = "${swagger-ui-version}";

    private ThirdPartyVersions() {
    }
}
