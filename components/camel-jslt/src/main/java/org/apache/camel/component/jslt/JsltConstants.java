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
package org.apache.camel.component.jslt;

import org.apache.camel.spi.Metadata;

public final class JsltConstants {

    /**
     * The text of a JSLT expression that the producer applies in place of the one of resourceUri. Only used when
     * allowTemplateFromHeader is true. The producer compiles the expression for each message and does not cache it, and
     * removes the header.
     */
    @Metadata(description = "The text of a JSLT expression that the producer applies in place of the one of resourceUri."
                            + " Only used when allowTemplateFromHeader is true. The producer compiles the expression for"
                            + " each message and does not cache it, and removes the header.",
              javaType = "String")
    public static final String HEADER_JSLT_STRING = "CamelJsltString";
    /**
     * The URI of a JSLT expression that the producer applies in place of the one of resourceUri, in the same form as
     * resourceUri. Only used when allowTemplateFromHeader is true. The producer removes the header and hands the
     * exchange to the jslt endpoint of that URI, with the same options as this endpoint, which applies the text of a
     * CamelJsltString header instead if one is set.
     */
    @Metadata(description = "The URI of a JSLT expression that the producer applies in place of the one of resourceUri,"
                            + " in the same form as resourceUri. Only used when allowTemplateFromHeader is true. The"
                            + " producer removes the header and hands the exchange to the jslt endpoint of that URI, with"
                            + " the same options as this endpoint, which applies the text of a CamelJsltString header"
                            + " instead if one is set.",
              javaType = "String")
    public static final String HEADER_JSLT_RESOURCE_URI = "CamelJsltResourceUri";

    private JsltConstants() {
    }
}
