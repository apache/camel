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

import org.apache.camel.spi.Metadata;

public interface RobotFrameworkCamelConstants {

    /**
     * The Robot Framework variables that the component passed to the test run, as name:value strings, created from the
     * message body, headers, exchange variables and (with allowContextMapAll) exchange properties.
     */
    @Metadata(description = "The Robot Framework variables that the component passed to the test run, as name:value strings,"
                            + " created from the message body, headers, exchange variables and (with allowContextMapAll)"
                            + " exchange properties.",
              javaType = "List<String>")
    String CAMEL_ROBOT_VARIABLES = "CamelRobotVariables";
    /**
     * The return code of the Robot Framework run: 0 when all test cases passed, otherwise the number of failed test
     * cases (at most 250), or 251 to 255 for errors, such as 252 for invalid test data or command line options. A
     * failed run does not fail the exchange.
     */
    @Metadata(description = "The return code of the Robot Framework run: 0 when all test cases passed, otherwise the number"
                            + " of failed test cases (at most 250), or 251 to 255 for errors, such as 252 for invalid test"
                            + " data or command line options. A failed run does not fail the exchange.",
              javaType = "Integer")
    String CAMEL_ROBOT_RETURN_CODE = "CamelRobotReturnCode";
    /**
     * The path of the test suite file or directory to run instead of the resourceUri of the endpoint. Only used when
     * allowTemplateFromHeader is enabled, and removed from the message then.
     */
    @Metadata(description = "The path of the test suite file or directory to run instead of the resourceUri of the endpoint."
                            + " Only used when allowTemplateFromHeader is enabled, and removed from the message then.",
              javaType = "String")
    String CAMEL_ROBOT_RESOURCE_URI = "CamelRobotResourceUri";

}
