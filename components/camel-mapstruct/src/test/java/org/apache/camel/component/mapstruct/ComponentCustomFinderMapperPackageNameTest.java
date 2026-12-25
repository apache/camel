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

import org.apache.camel.CamelContext;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mapstruct.dto.CarDto;
import org.apache.camel.component.mapstruct.dto.VehicleDto;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * A custom mapStructConverter without packages of its own uses the mapperPackageName of the component.
 */
public class ComponentCustomFinderMapperPackageNameTest extends CamelTestSupport {

    private final DefaultMapStructFinder finder = new DefaultMapStructFinder();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();

        MapstructComponent mc = context.getComponent("mapstruct", MapstructComponent.class);
        mc.setMapStructConverter(finder);
        mc.setMapperPackageName("org.apache.camel.component.mapstruct.mapper");

        return context;
    }

    @Test
    public void testConverter() {
        Assertions.assertEquals("org.apache.camel.component.mapstruct.mapper", finder.getMapperPackageName());
        Assertions.assertSame(context, finder.getCamelContext());

        VehicleDto v = new VehicleDto();
        v.setCompany("Volvo");
        v.setName("XC60");
        v.setYear(2018);
        v.setPower("false");

        CarDto car = template.requestBody("direct:component", v, CarDto.class);
        Assertions.assertNotNull(car);
        Assertions.assertEquals("Volvo", car.getBrand());
        Assertions.assertEquals("XC60", car.getModel());
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:component")
                        .to("mapstruct:" + CarDto.class.getName());
            }
        };
    }
}
