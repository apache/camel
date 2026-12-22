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
package org.apache.camel.component.aws2.mq;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.camel.BindToRegistry;
import org.apache.camel.EndpointInject;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.mq.model.BrokerState;
import software.amazon.awssdk.services.mq.model.ConfigurationId;
import software.amazon.awssdk.services.mq.model.CreateBrokerRequest;
import software.amazon.awssdk.services.mq.model.CreateBrokerResponse;
import software.amazon.awssdk.services.mq.model.DeleteBrokerResponse;
import software.amazon.awssdk.services.mq.model.DeploymentMode;
import software.amazon.awssdk.services.mq.model.DescribeBrokerRequest;
import software.amazon.awssdk.services.mq.model.DescribeBrokerResponse;
import software.amazon.awssdk.services.mq.model.EngineType;
import software.amazon.awssdk.services.mq.model.ListBrokersRequest;
import software.amazon.awssdk.services.mq.model.ListBrokersResponse;
import software.amazon.awssdk.services.mq.model.UpdateBrokerResponse;
import software.amazon.awssdk.services.mq.model.User;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

public class MQProducerTest extends CamelTestSupport {

    @BindToRegistry("amazonMqClient")
    AmazonMQClientMock clientMock = new AmazonMQClientMock();

    @EndpointInject("mock:result")
    private MockEndpoint mock;

    @Test
    public void mqListBrokersTest() throws Exception {

        mock.expectedMessageCount(1);
        Exchange exchange = template.request("direct:listBrokers", new Processor() {
            @Override
            public void process(Exchange exchange) {
                exchange.getIn().setHeader(MQ2Constants.OPERATION, MQ2Operations.listBrokers);
            }
        });

        MockEndpoint.assertIsSatisfied(context);

        ListBrokersResponse resultGet = (ListBrokersResponse) exchange.getIn().getBody();
        assertEquals(1, resultGet.brokerSummaries().size());
        assertEquals("mybroker", resultGet.brokerSummaries().get(0).brokerName());
        assertEquals(BrokerState.RUNNING.toString(), resultGet.brokerSummaries().get(0).brokerState().toString());
    }

    @Test
    public void mqListBrokersPojoTest() throws Exception {

        mock.expectedMessageCount(1);
        Exchange exchange = template.request("direct:listBrokersPojo", new Processor() {
            @Override
            public void process(Exchange exchange) {
                exchange.getIn().setHeader(MQ2Constants.OPERATION, MQ2Operations.listBrokers);
                exchange.getIn().setBody(ListBrokersRequest.builder().maxResults(10).build());
            }
        });

        MockEndpoint.assertIsSatisfied(context);

        ListBrokersResponse resultGet = (ListBrokersResponse) exchange.getIn().getBody();
        assertEquals(1, resultGet.brokerSummaries().size());
        assertEquals("mybroker", resultGet.brokerSummaries().get(0).brokerName());
        assertEquals(BrokerState.RUNNING.toString(), resultGet.brokerSummaries().get(0).brokerState().toString());
    }

    @Test
    public void mqCreateBrokerTest() throws Exception {

        mock.expectedMessageCount(1);
        Exchange exchange = template.request("direct:createBroker", new Processor() {
            @Override
            public void process(Exchange exchange) {
                exchange.getIn().setHeader(MQ2Constants.OPERATION, MQ2Operations.createBroker);
                exchange.getIn().setHeader(MQ2Constants.BROKER_NAME, "test");
                exchange.getIn().setHeader(MQ2Constants.BROKER_DEPLOYMENT_MODE, DeploymentMode.SINGLE_INSTANCE);
                exchange.getIn().setHeader(MQ2Constants.BROKER_INSTANCE_TYPE, "mq.t2.micro");
                exchange.getIn().setHeader(MQ2Constants.BROKER_ENGINE, EngineType.ACTIVEMQ.name());
                exchange.getIn().setHeader(MQ2Constants.BROKER_ENGINE_VERSION, "5.15.6");
                exchange.getIn().setHeader(MQ2Constants.BROKER_PUBLICLY_ACCESSIBLE, false);
                List<User> users = new ArrayList<>();
                User.Builder user = User.builder();
                user.username("camel");
                user.password("camelcamel12");
                users.add(user.build());
                exchange.getIn().setHeader(MQ2Constants.BROKER_USERS, users);
            }
        });

        MockEndpoint.assertIsSatisfied(context);

        CreateBrokerResponse resultGet = (CreateBrokerResponse) exchange.getIn().getBody();
        assertEquals("1", resultGet.brokerId());
        assertEquals("test", resultGet.brokerArn());
    }

    @Test
    void mqCreateBrokerWithoutEngineVersionAndUsersTest() {
        Exchange exchange = template.request("direct:createBroker", new Processor() {
            @Override
            public void process(Exchange exchange) {
                exchange.getIn().setHeader(MQ2Constants.BROKER_NAME, "test");
                exchange.getIn().setHeader(MQ2Constants.BROKER_DEPLOYMENT_MODE, DeploymentMode.SINGLE_INSTANCE);
                exchange.getIn().setHeader(MQ2Constants.BROKER_INSTANCE_TYPE, "mq.m7g.large");
                exchange.getIn().setHeader(MQ2Constants.BROKER_ENGINE, EngineType.RABBITMQ.name());
            }
        });

        assertNull(exchange.getException());
        assertEquals("1", exchange.getMessage().getHeader(MQ2Constants.BROKER_ID));
        CreateBrokerRequest request = clientMock.getLastCreateBrokerRequest();
        assertEquals("test", request.brokerName());
        assertEquals(EngineType.RABBITMQ, request.engineType());
        assertNull(request.engineVersion());
        assertFalse(request.hasUsers());
        assertEquals(Boolean.FALSE, request.publiclyAccessible());
    }

    @Test
    void mqCreateBrokerSendsEngineVersionAndUsersTest() {
        List<User> users = List.of(User.builder().username("camel").password("camelcamel12").build());
        template.requestBodyAndHeaders("direct:createBroker", "body",
                Map.of(
                        MQ2Constants.BROKER_NAME, "test",
                        MQ2Constants.BROKER_DEPLOYMENT_MODE, DeploymentMode.SINGLE_INSTANCE.toString(),
                        MQ2Constants.BROKER_INSTANCE_TYPE, "mq.t3.micro",
                        MQ2Constants.BROKER_ENGINE, EngineType.ACTIVEMQ.name(),
                        MQ2Constants.BROKER_ENGINE_VERSION, "5.18",
                        MQ2Constants.BROKER_USERS, users));

        CreateBrokerRequest request = clientMock.getLastCreateBrokerRequest();
        assertEquals("5.18", request.engineVersion());
        assertEquals(users, request.users());
    }

    @Test
    public void mqDeleteBrokerTest() throws Exception {

        mock.expectedMessageCount(1);
        Exchange exchange = template.request("direct:createBroker", new Processor() {
            @Override
            public void process(Exchange exchange) {
                exchange.getIn().setHeader(MQ2Constants.OPERATION, MQ2Operations.deleteBroker);
                exchange.getIn().setHeader(MQ2Constants.BROKER_ID, "1");
            }
        });

        MockEndpoint.assertIsSatisfied(context);

        DeleteBrokerResponse resultGet = (DeleteBrokerResponse) exchange.getIn().getBody();
        assertEquals("1", resultGet.brokerId());
    }

    @Test
    public void mqRebootBrokerTest() throws Exception {

        mock.expectedMessageCount(1);
        template.request("direct:rebootBroker", new Processor() {
            @Override
            public void process(Exchange exchange) {
                exchange.getIn().setHeader(MQ2Constants.OPERATION, MQ2Operations.rebootBroker);
                exchange.getIn().setHeader(MQ2Constants.BROKER_ID, "1");
            }
        });

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void mqUpdateBrokerTest() throws Exception {

        mock.expectedMessageCount(1);
        Exchange exchange = template.request("direct:updateBroker", new Processor() {
            @Override
            public void process(Exchange exchange) {
                exchange.getIn().setHeader(MQ2Constants.OPERATION, MQ2Operations.updateBroker);
                exchange.getIn().setHeader(MQ2Constants.BROKER_ID, "1");
                ConfigurationId.Builder cId = ConfigurationId.builder();
                cId.id("1");
                cId.revision(12);
                exchange.getIn().setHeader(MQ2Constants.CONFIGURATION_ID, cId.build());
            }
        });

        MockEndpoint.assertIsSatisfied(context);
        UpdateBrokerResponse resultGet = (UpdateBrokerResponse) exchange.getIn().getBody();
        assertEquals("1", resultGet.brokerId());
    }

    @Test
    void mqUpdateBrokerWithoutBrokerIdReportsThatParameter() {
        assertThatThrownBy(() -> template.requestBody("direct:updateBroker", "body"))
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasRootCauseMessage("Broker Id must be specified");
    }

    @Test
    void mqUpdateBrokerWithoutConfigurationIdReportsThatParameter() {
        // the broker id IS supplied, so the error must name the missing configuration id
        assertThatThrownBy(() -> template.requestBodyAndHeader("direct:updateBroker", "body",
                MQ2Constants.BROKER_ID, "1"))
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasRootCauseMessage("Configuration Id must be specified");
    }

    @Test
    public void mqDescribeBrokerTest() throws Exception {

        mock.expectedMessageCount(1);
        Exchange exchange = template.request("direct:describeBroker", new Processor() {
            @Override
            public void process(Exchange exchange) {
                exchange.getIn().setHeader(MQ2Constants.OPERATION, MQ2Operations.describeBroker);
                exchange.getIn().setHeader(MQ2Constants.BROKER_ID, "1");
                ConfigurationId.Builder cId = ConfigurationId.builder();
                cId.id("1");
                cId.revision(12);
                exchange.getIn().setHeader(MQ2Constants.CONFIGURATION_ID, cId.build());
            }
        });

        MockEndpoint.assertIsSatisfied(context);
        DescribeBrokerResponse resultGet = (DescribeBrokerResponse) exchange.getIn().getBody();
        assertEquals("1", resultGet.brokerId());
    }

    @Test
    void listBrokersWithPojoRequestAndWrongBodyTypeThrows() {
        assertThatThrownBy(() -> template.requestBody("direct:listBrokersPojo", "not a ListBrokersRequest"))
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasRootCauseMessage("listBrokers operation requires ListBrokersRequest in POJO mode");
    }

    @Test
    void createBrokerWithPojoRequestAndWrongBodyTypeThrows() {
        assertThatThrownBy(() -> template.requestBody("direct:createBrokerPojo", "not a CreateBrokerRequest"))
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasRootCauseMessage("createBroker operation requires CreateBrokerRequest in POJO mode");
    }

    @Test
    void deleteBrokerWithPojoRequestAndWrongBodyTypeThrows() {
        assertThatThrownBy(() -> template.requestBody("direct:deleteBrokerPojo", "not a DeleteBrokerRequest"))
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasRootCauseMessage("deleteBroker operation requires DeleteBrokerRequest in POJO mode");
    }

    @Test
    void rebootBrokerWithPojoRequestAndWrongBodyTypeThrows() {
        assertThatThrownBy(() -> template.requestBody("direct:rebootBrokerPojo", "not a RebootBrokerRequest"))
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasRootCauseMessage("rebootBroker operation requires RebootBrokerRequest in POJO mode");
    }

    @Test
    void updateBrokerWithPojoRequestAndWrongBodyTypeThrows() {
        assertThatThrownBy(() -> template.requestBody("direct:updateBrokerPojo", "not an UpdateBrokerRequest"))
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasRootCauseMessage("updateBroker operation requires UpdateBrokerRequest in POJO mode");
    }

    @Test
    void describeBrokerWithPojoRequestAndWrongBodyTypeThrows() {
        assertThatThrownBy(() -> template.requestBody("direct:describeBrokerPojo", "not a DescribeBrokerRequest"))
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasRootCauseMessage("describeBroker operation requires DescribeBrokerRequest in POJO mode");
    }

    @Test
    void noOperationReportsHowToSetIt() {
        assertThatThrownBy(() -> template.requestBody("direct:noOperation", "body"))
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasRootCauseMessage(
                        "Operation must be specified, either with the operation option or the CamelAwsMQOperation header");
    }

    @Test
    void createBrokerWithUsersAsStringsThrows() {
        assertThatThrownBy(() -> template.requestBodyAndHeaders("direct:createBroker", "body",
                Map.of(
                        MQ2Constants.BROKER_NAME, "test",
                        MQ2Constants.BROKER_DEPLOYMENT_MODE, DeploymentMode.SINGLE_INSTANCE.toString(),
                        MQ2Constants.BROKER_INSTANCE_TYPE, "mq.t2.micro",
                        MQ2Constants.BROKER_ENGINE, EngineType.ACTIVEMQ.name(),
                        MQ2Constants.BROKER_ENGINE_VERSION, "5.15.6",
                        MQ2Constants.BROKER_USERS, List.of("camel"))))
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasRootCauseMessage("The CamelAwsMQBrokerUsers header must be a List of " + User.class.getName()
                                     + ", but it contains a java.lang.String");
    }

    @Test
    void createBrokerWithUsersAsTextThrows() {
        assertThatThrownBy(() -> template.requestBodyAndHeaders("direct:createBroker", "body",
                Map.of(
                        MQ2Constants.BROKER_NAME, "test",
                        MQ2Constants.BROKER_DEPLOYMENT_MODE, DeploymentMode.SINGLE_INSTANCE.toString(),
                        MQ2Constants.BROKER_INSTANCE_TYPE, "mq.t2.micro",
                        MQ2Constants.BROKER_ENGINE, EngineType.ACTIVEMQ.name(),
                        MQ2Constants.BROKER_ENGINE_VERSION, "5.15.6",
                        MQ2Constants.BROKER_USERS, "camel")))
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasRootCauseMessage("The CamelAwsMQBrokerUsers header must be a List of " + User.class.getName()
                                     + ", but was a java.lang.String");
    }

    @Test
    public void mqUpdateBrokerWithConfigurationIdAsTextTest() {
        Exchange exchange = template.request("direct:updateBroker", new Processor() {
            @Override
            public void process(Exchange exchange) {
                exchange.getIn().setHeader(MQ2Constants.BROKER_ID, "1");
                exchange.getIn().setHeader(MQ2Constants.CONFIGURATION_ID, "c-123");
            }
        });

        UpdateBrokerResponse resultGet = (UpdateBrokerResponse) exchange.getIn().getBody();
        assertEquals("c-123", resultGet.configuration().id());
    }

    @Test
    void mqUpdateBrokerWithConfigurationIdOfWrongTypeThrows() {
        assertThatThrownBy(() -> template.requestBodyAndHeaders("direct:updateBroker", "body",
                Map.of(MQ2Constants.BROKER_ID, "1", MQ2Constants.CONFIGURATION_ID, 123)))
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasRootCauseMessage("The CamelAwsMQConfigurationID header must be a " + ConfigurationId.class.getName()
                                     + " or the id of the configuration as a String, but was java.lang.Integer");
    }

    @Test
    public void mqCreateBrokerPojoSetsHeadersTest() {
        Exchange exchange = template.request("direct:createBrokerPojo", new Processor() {
            @Override
            public void process(Exchange exchange) {
                exchange.getIn().setBody(CreateBrokerRequest.builder().brokerName("test").build());
            }
        });

        assertEquals("1", exchange.getMessage().getHeader(MQ2Constants.BROKER_ID));
        assertEquals("test", exchange.getMessage().getHeader(MQ2Constants.BROKER_ARN));
    }

    @Test
    public void mqDescribeBrokerPojoSetsHeadersTest() {
        Exchange exchange = template.request("direct:describeBrokerPojo", new Processor() {
            @Override
            public void process(Exchange exchange) {
                exchange.getIn().setBody(DescribeBrokerRequest.builder().brokerId("1").build());
            }
        });

        assertEquals("test", exchange.getMessage().getHeader(MQ2Constants.BROKER_ARN));
        assertEquals(BrokerState.RUNNING.toString(), exchange.getMessage().getHeader(MQ2Constants.BROKER_STATE));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:listBrokers").to("aws2-mq://test?amazonMqClient=#amazonMqClient&operation=listBrokers")
                        .to("mock:result");
                from("direct:listBrokersPojo")
                        .to("aws2-mq://test?amazonMqClient=#amazonMqClient&operation=listBrokers&pojoRequest=true")
                        .to("mock:result");
                from("direct:createBroker").to("aws2-mq://test?amazonMqClient=#amazonMqClient&operation=createBroker")
                        .to("mock:result");
                from("direct:deleteBroker").to("aws2-mq://test?amazonMqClient=#amazonMqClient&operation=deleteBroker")
                        .to("mock:result");
                from("direct:rebootBroker").to("aws2-mq://test?amazonMqClient=#amazonMqClient&operation=rebootBroker")
                        .to("mock:result");
                from("direct:updateBroker").to("aws2-mq://test?amazonMqClient=#amazonMqClient&operation=updateBroker")
                        .to("mock:result");
                from("direct:describeBroker").to("aws2-mq://test?amazonMqClient=#amazonMqClient&operation=describeBroker")
                        .to("mock:result");
                from("direct:noOperation").to("aws2-mq://test?amazonMqClient=#amazonMqClient");
                from("direct:createBrokerPojo")
                        .to("aws2-mq://test?amazonMqClient=#amazonMqClient&operation=createBroker&pojoRequest=true");
                from("direct:deleteBrokerPojo")
                        .to("aws2-mq://test?amazonMqClient=#amazonMqClient&operation=deleteBroker&pojoRequest=true");
                from("direct:rebootBrokerPojo")
                        .to("aws2-mq://test?amazonMqClient=#amazonMqClient&operation=rebootBroker&pojoRequest=true");
                from("direct:updateBrokerPojo")
                        .to("aws2-mq://test?amazonMqClient=#amazonMqClient&operation=updateBroker&pojoRequest=true");
                from("direct:describeBrokerPojo")
                        .to("aws2-mq://test?amazonMqClient=#amazonMqClient&operation=describeBroker&pojoRequest=true");
            }
        };
    }
}
