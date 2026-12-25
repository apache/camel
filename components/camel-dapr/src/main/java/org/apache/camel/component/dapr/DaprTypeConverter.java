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
package org.apache.camel.component.dapr;

import java.util.Locale;

import io.dapr.client.domain.HttpExtension;
import org.apache.camel.Converter;

@Converter(generateLoader = true)
public class DaprTypeConverter {

    public DaprTypeConverter() {
    }

    @Converter(allowNull = true)
    public static HttpExtension toHttpExtension(String verb) {
        if (verb == null) {
            return null;
        }
        switch (verb.trim().toUpperCase(Locale.ENGLISH)) {
            case "GET":
                return HttpExtension.GET;
            case "POST":
                return HttpExtension.POST;
            case "PUT":
                return HttpExtension.PUT;
            case "DELETE":
                return HttpExtension.DELETE;
            case "PATCH":
                return HttpExtension.PATCH;
            case "CONNECT":
                return HttpExtension.CONNECT;
            case "HEAD":
                return HttpExtension.HEAD;
            case "OPTIONS":
                return HttpExtension.OPTIONS;
            case "TRACE":
                return HttpExtension.TRACE;
            case "NONE":
                return HttpExtension.NONE;
            default:
                throw new IllegalArgumentException(
                        "Unknown HttpExtension: " + verb
                                                   + ". Use one of GET, POST, PUT, DELETE, PATCH, HEAD, CONNECT, OPTIONS, TRACE or NONE.");
        }
    }
}
