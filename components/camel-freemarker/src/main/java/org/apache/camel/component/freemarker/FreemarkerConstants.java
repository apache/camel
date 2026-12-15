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
package org.apache.camel.component.freemarker;

import org.apache.camel.spi.Metadata;

/**
 * Freemarker Constants
 */
public final class FreemarkerConstants {

    /**
     * The URI of a template that the producer renders in place of the template of resourceUri, in the same form as
     * resourceUri (a path on the classpath, or a URI with a scheme such as file: or http:). Only used when
     * allowTemplateFromHeader is true. The producer removes the header and renders that template with the options of
     * this endpoint: the whole value is the name of the template, so it cannot set endpoint options. A URI with a
     * scheme is read on each exchange, without the content cache. The text of a CamelFreemarkerTemplate header is
     * rendered instead if one is set.
     */
    @Metadata(description = "The URI of a template that the producer renders in place of the template of resourceUri, in the"
                            + " same form as resourceUri (a path on the classpath, or a URI with a scheme such as file: or"
                            + " http:). Only used when allowTemplateFromHeader is true. The producer removes the header and renders"
                            + " that template with the options of this endpoint: the whole value is the name of the template, so"
                            + " it cannot set endpoint options. A URI with a scheme is read on each exchange, without the content"
                            + " cache. The text of a CamelFreemarkerTemplate header is rendered instead if one is set.",
              javaType = "String")
    public static final String FREEMARKER_RESOURCE_URI = "CamelFreemarkerResourceUri";
    /**
     * The text of a FreeMarker template that the producer renders in place of the template of resourceUri. Only used
     * when allowTemplateFromHeader is true. The producer parses it on each exchange, without caching, and removes the
     * header after reading it.
     */
    @Metadata(description = "The text of a FreeMarker template that the producer renders in place of the template of"
                            + " resourceUri. Only used when allowTemplateFromHeader is true. The producer parses it on each"
                            + " exchange, without caching, and removes the header after reading it.",
              javaType = "String")
    public static final String FREEMARKER_TEMPLATE = "CamelFreemarkerTemplate";
    /**
     * The data model that the template reads, in place of the Map that the producer builds from the exchange with the
     * body, the headers and the other entries: a java.util.Map with String keys or a JavaBean, whose entries or
     * properties are the top-level variables of the template. Only used when allowTemplateFromHeader is true. The
     * producer does not remove the header.
     */
    @Metadata(description = "The data model that the template reads, in place of the Map that the producer builds from the"
                            + " exchange with the body, the headers and the other entries: a java.util.Map with String keys or a JavaBean,"
                            + " whose entries or properties are the top-level variables of the template. Only used when"
                            + " allowTemplateFromHeader is true. The producer does not remove the header.",
              javaType = "Object")
    public static final String FREEMARKER_DATA_MODEL = "CamelFreemarkerDataModel";

    private FreemarkerConstants() {
        // Utility class
    }
}
