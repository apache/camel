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
package org.apache.camel.component.file.remote.integration;

import org.apache.camel.FailedToStartRouteException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * streamDownload cannot be used with stepwise for ftp: the consumer fails at start, rather than failing to retrieve the
 * file at each poll.
 */
public class FtpSimpleConsumeStreamingStepwiseTrueIT extends FtpSimpleConsumeStreamingStepwiseFalseIT {

    @Override
    boolean isStepwise() {
        return true;
    }

    @Override
    @Test
    public void testFtpSimpleConsumeAbsolute() {
        Exception e = assertThrows(Exception.class, () -> context.getRouteController().startRoute("foo"));
        assertInstanceOf(FailedToStartRouteException.class, e);
        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertTrue(cause.getMessage().contains("streamDownload and stepwise cannot both be enabled"), cause.getMessage());
    }
}
