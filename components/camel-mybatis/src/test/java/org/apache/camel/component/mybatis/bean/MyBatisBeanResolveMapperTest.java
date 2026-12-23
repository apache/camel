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
package org.apache.camel.component.mybatis.bean;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.mybatis.Account;
import org.apache.camel.component.mybatis.MyBatisTestSupport;
import org.apache.camel.impl.engine.DefaultClassResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The mapper class of mybatis-bean is resolved as a MyBatis typeAlias or class name first, and then with the Camel
 * class resolver.
 */
public class MyBatisBeanResolveMapperTest extends MyBatisTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext camelContext = super.createCamelContext();
        // a name that only the Camel class resolver knows, MyBatis cannot load it as a class
        camelContext.setClassResolver(new DefaultClassResolver(camelContext) {
            @Override
            public Class<?> resolveMandatoryClass(String name) throws ClassNotFoundException {
                if ("CamelOnlyAccountService".equals(name)) {
                    return AccountService.class;
                }
                return super.resolveMandatoryClass(name);
            }
        });
        return camelContext;
    }

    @Test
    public void testMapperResolvedByCamelClassResolver() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);
        mock.message(0).body().isInstanceOf(Account.class);

        template.sendBody("direct:camel", 456);

        MockEndpoint.assertIsSatisfied(context);

        Account account = mock.getReceivedExchanges().get(0).getIn().getBody(Account.class);
        assertEquals("Claus", account.getFirstName());
    }

    @Test
    public void testNoMapper() {
        // Account is a typeAlias of the MyBatis configuration, but not a mapper
        Exception e = assertThrows(CamelExecutionException.class, () -> template.sendBody("direct:noMapper", 456));

        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertEquals("No Mapper with typeAlias or class name: Account in MyBatis configuration.", cause.getMessage());
    }

    @Test
    public void testUnknownClass() {
        Exception e = assertThrows(CamelExecutionException.class, () -> template.sendBody("direct:unknown", 456));

        assertInstanceOf(ClassNotFoundException.class, e.getCause());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:camel")
                        .to("mybatis-bean:CamelOnlyAccountService:selectBeanAccountById")
                        .to("mock:result");

                from("direct:noMapper")
                        .to("mybatis-bean:Account:selectBeanAccountById")
                        .to("mock:result");

                from("direct:unknown")
                        .to("mybatis-bean:DoesNotExist:selectBeanAccountById")
                        .to("mock:result");
            }
        };
    }

}
