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
package org.apache.camel.language.xquery;

import java.util.Locale;
import java.util.Map;

import net.sf.saxon.Configuration;
import org.apache.camel.CamelContext;
import org.apache.camel.Expression;
import org.apache.camel.component.xquery.XQueryBuilder;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.PropertyConfigurer;
import org.apache.camel.spi.annotations.Language;
import org.apache.camel.support.SingleInputTypedLanguageSupport;
import org.apache.camel.support.component.PropertyConfigurerSupport;

@Language("xquery")
@BodyTypes(expressionIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.POJO },
                                    format = "xml", dependsOn = "source",
                                    description = "XML as text, bytes, a stream or a file, or a DOM or another"
                                                  + " javax.xml.transform.Source. A Map or no body fails"),
           expressionOut = @BodyType(value = Carrier.POJO, javaType = "org.w3c.dom.Document",
                                     javaTypeOption = "resultType",
                                     description = "The result of the query as a DOM Document. A query that gives text, a"
                                                   + " number or more than one element fails unless resultType is java.lang.String,"
                                                   + " java.util.List, org.w3c.dom.Document or javax.xml.transform.dom.DOMSource"))
public class XQueryLanguage extends SingleInputTypedLanguageSupport implements PropertyConfigurer {

    @Metadata(label = "advanced", description = "To use an existing Saxon configuration, instead of default settings.")
    private Configuration configuration;

    public Configuration getConfiguration() {
        return configuration;
    }

    /**
     * To use an existing Saxon configuration, instead of default settings.
     */
    public void setConfiguration(Configuration configuration) {
        this.configuration = configuration;
    }

    @Override
    public Expression createExpression(Expression source, String expression, Object[] properties) {
        expression = loadResource(expression);

        XQueryBuilder builder = XQueryBuilder.xquery(expression);
        configureBuilder(builder, properties, source);
        return builder;
    }

    protected void configureBuilder(XQueryBuilder builder, Object[] properties, Expression source) {
        builder.setSource(source);

        Class<?> clazz = property(Class.class, properties, 0, null);
        if (clazz != null) {
            builder.setResultType(clazz);
        }
        Map<String, String> ns = property(Map.class, properties, 2, null);
        if (ns != null && !ns.isEmpty()) {
            builder.setNamespaces(ns);
        }
        if (configuration != null) {
            builder.setConfiguration(configuration);
        }
    }

    @Override
    public boolean configure(CamelContext camelContext, Object target, String name, Object value, boolean ignoreCase) {
        if (target != this) {
            throw new IllegalStateException("Can only configure our own instance !");
        }
        switch (ignoreCase ? name.toLowerCase(Locale.ROOT) : name) {
            case "configuration":
            case "Configuration":
                setConfiguration(PropertyConfigurerSupport.property(camelContext, Configuration.class, value));
                return true;
            default:
                return false;
        }
    }

}
