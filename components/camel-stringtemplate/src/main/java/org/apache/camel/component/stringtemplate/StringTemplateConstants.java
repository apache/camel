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
package org.apache.camel.component.stringtemplate;

import org.apache.camel.spi.Metadata;

/**
 * StringTemplate constants.
 */
public final class StringTemplateConstants {

    /**
     * The URI of a template that the producer renders in place of the template of resourceUri, in the same form as
     * resourceUri. Only used when allowTemplateFromHeader is true. The producer removes the header and hands the
     * exchange to the string-template endpoint of that URI, with the options of this endpoint URI, which renders the
     * text of a CamelStringTemplateTemplate header instead if one is set. After rendering, the producer sets this
     * header to the resourceUri of the endpoint that rendered the message.
     */
    @Metadata(description = "The URI of a template that the producer renders in place of the template of resourceUri, in"
                            + " the same form as resourceUri. Only used when allowTemplateFromHeader is true. The producer"
                            + " removes the header and hands the exchange to the string-template endpoint of that URI, with"
                            + " the options of this endpoint URI, which renders the text of a CamelStringTemplateTemplate"
                            + " header instead if one is set. After rendering, the producer sets this header to the"
                            + " resourceUri of the endpoint that rendered the message.",
              javaType = "String")
    public static final String STRINGTEMPLATE_RESOURCE_URI = "CamelStringTemplateResourceUri";
    /**
     * A Map whose entries the producer adds to the template as its attributes, in place of the attributes that it
     * builds from the exchange (body, headers and the other entries). The key of an entry is the name of the attribute,
     * and must not contain a dot. Only used when allowTemplateFromHeader is true.
     */
    @Metadata(description = "A Map whose entries the producer adds to the template as its attributes, in place of the"
                            + " attributes that it builds from the exchange (body, headers and the other entries). The key of"
                            + " an entry is the name of the attribute, and must not contain a dot. Only used when"
                            + " allowTemplateFromHeader is true.",
              javaType = "Map<String, Object>")
    public static final String STRINGTEMPLATE_VARIABLE_MAP = "CamelStringTemplateVariableMap";
    /**
     * The text of a template that the producer renders in place of the template of resourceUri, with the delimiters of
     * delimiterStart and delimiterStop. Only used when allowTemplateFromHeader is true. The producer removes the header
     * after reading it.
     */
    @Metadata(description = "The text of a template that the producer renders in place of the template of resourceUri,"
                            + " with the delimiters of delimiterStart and delimiterStop. Only used when"
                            + " allowTemplateFromHeader is true. The producer removes the header after reading it.",
              javaType = "String")
    public static final String STRINGTEMPLATE_TEMPLATE = "CamelStringTemplateTemplate";

    private StringTemplateConstants() {
        // Utility class
    }
}
