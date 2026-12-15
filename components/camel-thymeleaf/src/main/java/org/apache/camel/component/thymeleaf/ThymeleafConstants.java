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
package org.apache.camel.component.thymeleaf;

import org.apache.camel.spi.Metadata;

public class ThymeleafConstants {

    /**
     * A resource URI to render instead of the one of the endpoint. Camel gets an endpoint with this resource URI and
     * the same options, and removes the header. Only read when allowTemplateFromHeader is true.
     */
    @Metadata(description = "A resource URI to render instead of the one of the endpoint. Camel gets an endpoint with this"
                            + " resource URI and the same options, and removes the header. Only read when"
                            + " allowTemplateFromHeader is true.",
              javaType = "String")
    public static final String THYMELEAF_RESOURCE_URI = "CamelThymeleafResourceUri";

    /**
     * The template to render instead of the resource of the endpoint, passed to the template engine as the template:
     * the template text with the STRING and DEFAULT resolvers, a template name with the other resolvers. Camel removes
     * the header. Only read when allowTemplateFromHeader is true.
     */
    @Metadata(description = "The template to render instead of the resource of the endpoint, passed to the template engine"
                            + " as the template: the template text with the STRING and DEFAULT resolvers, a template name"
                            + " with the other resolvers. Camel removes the header. Only read when allowTemplateFromHeader"
                            + " is true.",
              javaType = "String")
    public static final String THYMELEAF_TEMPLATE = "CamelThymeleafTemplate";

    /**
     * A Map of extra variables for the template context. Camel adds its own entries (body, header, headers, variable,
     * variables, exception and, with allowContextMapAll, the Exchange entries) to this Map, so they replace keys of the
     * same name. Read even when allowTemplateFromHeader is false; Camel removes the header after use.
     */
    @Metadata(description = "A Map of extra variables for the template context. Camel adds its own entries (body, header,"
                            + " headers, variable, variables, exception and, with allowContextMapAll, the Exchange entries)"
                            + " to this Map, so they replace keys of the same name. Read even when allowTemplateFromHeader"
                            + " is false; Camel removes the header after use.",
              javaType = "Map<String, Object>")
    public static final String THYMELEAF_VARIABLE_MAP = "CamelThymeleafVariableMap";

    /**
     * The ServletContext for a web application.
     */
    @Metadata(description = "The ServletContext for a web application.", javaType = "jakarta.servlet.ServletContext",
              deprecationNote = "Never read by the component: the web application template resolver is built from the"
                                + " JakartaServletWebApplication given to ThymeleafEndpoint.setJakartaServletWebApplication,"
                                + " which is not a URI option")
    @Deprecated
    public static final String THYMELEAF_SERVLET_CONTEXT = "CamelThymeleafServletContext";

    private ThymeleafConstants() {

    }

}
