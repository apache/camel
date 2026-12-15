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
package org.apache.camel.component.jte;

import org.apache.camel.spi.Metadata;

public class JteConstants {

    /**
     * The URI of the template to use instead of the resourceUri of the endpoint, with the same syntax as resourceUri.
     * The producer removes the header and renders the message with the endpoint for this URI. Only read when
     * allowTemplateFromHeader=true.
     */
    @Metadata(description = "The URI of the template to use instead of the resourceUri of the endpoint, with the same"
                            + " syntax as resourceUri. The producer removes the header and renders the message with the"
                            + " endpoint for this URI. Only read when allowTemplateFromHeader=true.",
              javaType = "String")
    public static final String JTE_RESOURCE_URI = "CamelJteResourceUri";
    /**
     * The text of a jte template to render instead of the template of the endpoint. The producer removes the header.
     * Each distinct template text is compiled once and kept until the component stops. Only read when
     * allowTemplateFromHeader=true, and ignored when preCompile=true.
     */
    @Metadata(description = "The text of a jte template to render instead of the template of the endpoint. The producer"
                            + " removes the header. Each distinct template text is compiled once and kept until the component"
                            + " stops. Only read when allowTemplateFromHeader=true, and ignored when preCompile=true.",
              javaType = "String")
    public static final String JTE_TEMPLATE = "CamelJteTemplate";
    /**
     * The object to pass to the template as its parameter, instead of the org.apache.camel.component.jte.Model that the
     * producer builds from the message. Only read when allowTemplateFromHeader=true.
     */
    @Metadata(description = "The object to pass to the template as its parameter, instead of the"
                            + " org.apache.camel.component.jte.Model that the producer builds from the message. Only read"
                            + " when allowTemplateFromHeader=true.",
              javaType = "Object")
    public static final String JTE_DATA_MODEL = "CamelJteDataModel";

    private JteConstants() {
        // Utility class
    }

}
