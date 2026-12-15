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
package org.apache.camel.component.mapstruct;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.ObjectHelper;

/**
 * Convert the message body to another Java type with the MapStruct mappers found on the classpath.
 */
@UriEndpoint(firstVersion = "3.19.0", scheme = "mapstruct", title = "MapStruct", syntax = "mapstruct:className",
             remote = false, producerOnly = true,
             category = { Category.TRANSFORMATION })
@BodyTypes(producerIn = @BodyType(value = { Carrier.POJO, Carrier.NULL },
                                  description = "A POJO that a mapper of the mapperPackageName packages maps to the className"
                                                + " type; a body of that type already is left as it is. Any other body fails"
                                                + " with an InvalidPayloadException, unless mandatory is false"),
           producerOut = @BodyType(value = { Carrier.POJO, Carrier.NULL }, javaTypeOption = "className",
                                   description = "The object of the className type the mapper returns, or null when there is"
                                                 + " no body. With mandatory=false, a body that no mapper converts becomes null"))
public class MapstructEndpoint extends DefaultEndpoint {

    @UriPath(description = "The fully qualified class name of the type to convert the message body to. The class is"
                           + " loaded when the endpoint is created. The body is converted with the Camel type converters,"
                           + " which include a converter for each mapping method of the MapStruct mappers that the"
                           + " component found; a body that already is of this type is left as it is.")
    @Metadata(required = true)
    private String className;
    private transient Class<?> clazz;
    @UriParam(defaultValue = "true",
              description = "Whether the message body must be converted. When true, a body that no type converter can"
                            + " convert to the className type fails the exchange with an InvalidPayloadException. When"
                            + " false, such a body is replaced with null. A null body is never converted.")
    private boolean mandatory = true;

    public MapstructEndpoint(String endpointUri, Component component) {
        super(endpointUri, component);
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new MapstructProducer(this, clazz, mandatory);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Consumer is not supported");
    }

    public String getClassName() {
        return className;
    }

    /**
     * The fully qualified class name of the type to convert the message body to. The class is loaded when the endpoint
     * is created. The body is converted with the Camel type converters, which include a converter for each mapping
     * method of the MapStruct mappers that the component found; a body that already is of this type is left as it is.
     */
    public void setClassName(String className) {
        this.className = className;
    }

    public boolean isMandatory() {
        return mandatory;
    }

    /**
     * Whether the message body must be converted. When true, a body that no type converter can convert to the className
     * type fails the exchange with an InvalidPayloadException. When false, such a body is replaced with null. A null
     * body is never converted.
     */
    public void setMandatory(boolean mandatory) {
        this.mandatory = mandatory;
    }

    @Override
    protected void doBuild() throws Exception {
        ObjectHelper.notNull(className, "className");
        clazz = getCamelContext().getClassResolver().resolveMandatoryClass(className);
    }
}
