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
package org.apache.camel.component.robotframework;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Regression tests for CAMEL-27867: six deprecated CLI options must not be passed to Robot Framework (they cause
 * rc=252), and the endpoint's {@code variables} option must be forwarded as {@code -v} arguments.
 */
class RobotFrameworkOptionsFixTest extends CamelTestSupport {

    /**
     * Verifies that setting deprecated options (runMode, splitOutputs, summaryTitle, monitorWidth, warnOnSkippedFiles)
     * does not cause rc=252. With the old code, any non-null value for these options was passed as a CLI flag that RF
     * 4.1.2 rejects with rc=252. Now they must be silently ignored, so the run succeeds (rc=0).
     */
    @Test
    void testDeprecatedOptionsDoNotCauseFailure() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:deprecatedResult");
        mock.expectedMessageCount(1);

        template.sendBody("direct:deprecated", "ignored");

        MockEndpoint.assertIsSatisfied(context);

        Exchange exchange = mock.getExchanges().get(0);
        int rc = (int) ObjectHelper.cast(Integer.class,
                exchange.getIn().getHeader(RobotFrameworkCamelConstants.CAMEL_ROBOT_RETURN_CODE));
        assertEquals(0, rc,
                "rc=252 means RF rejected an unrecognised option; the deprecated options must not be forwarded");
    }

    /**
     * End-to-end: static variables set via the endpoint {@code variables} option are passed as {@code -v} args to Robot
     * Framework and are available in the test suite.
     */
    @Test
    void testStaticVariablesPassedToRobotFramework() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:staticVarResult");
        mock.expectedMessageCount(1);

        template.sendBody("direct:staticVar", "ignored");

        MockEndpoint.assertIsSatisfied(context);

        Exchange exchange = mock.getExchanges().get(0);
        assertEquals(0, (int) ObjectHelper.cast(Integer.class,
                exchange.getIn().getHeader(RobotFrameworkCamelConstants.CAMEL_ROBOT_RETURN_CODE)),
                "Robot Framework must return 0 (all tests passed) when the static variable is correctly passed");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                RobotFrameworkComponent rf = context.getComponent("robotframework", RobotFrameworkComponent.class);
                rf.getConfiguration().setOutputDirectory("target/robot-options-fix");

                // All deprecated options set; none must be forwarded to RF (they would cause rc=252)
                from("direct:deprecated")
                        .to("robotframework:src/test/resources/org/apache/camel/component/robotframework/"
                            + "send_no_camel_exchnage_only_camel_configs.robot"
                            + "?runMode=dryrun"
                            + "&splitOutputs=1"
                            + "&summaryTitle=Summary"
                            + "&monitorWidth=100"
                            + "&warnOnSkippedFiles=true"
                            + "&xunitFile=target/out-deprecated.xml")
                        .to("mock:deprecatedResult");

                // variables=staticVar:staticValue must be forwarded as -v staticVar:staticValue
                from("direct:staticVar")
                        .to("robotframework:src/test/resources/org/apache/camel/component/robotframework/"
                            + "assert_static_variable.robot"
                            + "?variables=staticVar:staticValue"
                            + "&xunitFile=target/out-static-var.xml")
                        .to("mock:staticVarResult");
            }
        };
    }
}
