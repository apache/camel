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

import java.util.Map;

import org.apache.camel.CamelContextAware;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.service.ServiceHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Component("mapstruct")
public class MapstructComponent extends DefaultComponent {

    private static final Logger LOG = LoggerFactory.getLogger(MapstructComponent.class);

    @Metadata(label = "advanced", autowired = true,
              description = "A custom MapStructMapperFinder that finds the MapStruct mappers and registers their mapping"
                            + " methods as Camel type converters, for example for a runtime where classpath scanning does"
                            + " not work. When set, the component does not create the default finder, and passes the"
                            + " mapperPackageName option on to the custom finder when it has no package name of its own.")
    private MapStructMapperFinder mapStructConverter;
    @Metadata(required = true,
              description = "The packages (separated by comma, sub packages included) that Camel scans on startup for"
                            + " MapStruct mappers: only the interfaces and abstract classes whose name ends with Mapper"
                            + " are used. For each one, Camel gets the generated implementation with Mappers.getMapper"
                            + " and registers every public mapping method with one parameter and a non-primitive return"
                            + " type as a Camel type converter from the parameter type to the return type.")
    private String mapperPackageName;

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        MapstructEndpoint answer = new MapstructEndpoint(uri, this);
        answer.setClassName(remaining);
        setProperties(answer, parameters);
        return answer;
    }

    public MapStructMapperFinder getMapStructConverter() {
        return mapStructConverter;
    }

    /**
     * A custom MapStructMapperFinder that finds the MapStruct mappers and registers their mapping methods as Camel type
     * converters, for example for a runtime where classpath scanning does not work. When set, the component does not
     * create the default finder, and passes the mapperPackageName option on to the custom finder when it has no package
     * name of its own.
     */
    public void setMapStructConverter(MapStructMapperFinder mapStructConverter) {
        this.mapStructConverter = mapStructConverter;
    }

    public String getMapperPackageName() {
        return mapperPackageName;
    }

    /**
     * The packages (separated by comma, sub packages included) that Camel scans on startup for MapStruct mappers: only
     * the interfaces and abstract classes whose name ends with Mapper are used. For each one, Camel gets the generated
     * implementation with Mappers.getMapper and registers every public mapping method with one parameter and a
     * non-primitive return type as a Camel type converter from the parameter type to the return type.
     */
    public void setMapperPackageName(String mapperPackageName) {
        this.mapperPackageName = mapperPackageName;
    }

    @Override
    protected void doStart() throws Exception {
        if (mapStructConverter == null) {
            mapStructConverter = new DefaultMapStructFinder();
            CamelContextAware.trySetCamelContext(mapStructConverter, getCamelContext());
            mapStructConverter.setMapperPackageName(mapperPackageName);
        } else {
            if (mapStructConverter instanceof CamelContextAware cca && cca.getCamelContext() == null) {
                cca.setCamelContext(getCamelContext());
            }
            // a custom finder without packages of its own uses the packages configured on the component
            if (mapStructConverter.getMapperPackageName() == null && mapperPackageName != null) {
                mapStructConverter.setMapperPackageName(mapperPackageName);
            }
        }
        ServiceHelper.startService(mapStructConverter);

        if (mapStructConverter.getMapperPackageName() == null) {
            LOG.warn("Cannot find MapStruct Mapper classes because mapperPackageName has not been configured");
        }
    }

    @Override
    protected void doStop() throws Exception {
        ServiceHelper.stopService(mapStructConverter);
    }
}
