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
package org.apache.camel.component.file.remote;

import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.commons.net.ftp.FTPClientConfig;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * An ftpClientConfig.* parameter without an ftpClientConfig bean must not turn off the detection of the system type of
 * the server: Apache Commons Net only asks the server (SYST) when the system key of the FTPClientConfig is empty, and
 * new FTPClientConfig() is the UNIX system type.
 */
class FtpClientConfigParametersTest extends CamelTestSupport {

    @ParameterizedTest
    @ValueSource(strings = { "ftp", "ftps" })
    void clientConfigParametersKeepTheSystemTypeDetection(String scheme) throws Exception {
        FtpEndpoint<?> endpoint = context.getEndpoint(scheme + "://localhost/dir?ftpClientConfig.serverLanguageCode=fr",
                FtpEndpoint.class);
        endpoint.createRemoteFileOperations();

        FTPClientConfig config = endpoint.getFtpClientConfig();
        assertEquals("", config.getServerSystemKey());
        assertEquals("fr", config.getServerLanguageCode());
    }
}
